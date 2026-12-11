// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Container;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.microproject.session.SessionFactory;
import com.microproject.util.Environment;

@Timeout(15)
class StartupFactoryColdEdtTest {
	private static final Duration WAIT = Duration.ofSeconds(5);

	@Test
	void interruptedColdCoordinatorCannotCreateTheFrameAfterReturning() throws Exception {
		AtomicInteger frames = new AtomicInteger();
		AtomicInteger startupActions = new AtomicInteger();
		StartupFactory factory = new StartupFactory() {
			@Override public void doLoadConfig() { }
			@Override public void doStartupAction(GraphicManager manager, String[] paths, boolean welcome) {
				startupActions.incrementAndGet();
			}
		};
		boolean previousClient = Environment.isClientSide();
		var previousManagers = GraphicManager.getGraphicManagers();
		var previousQueue = SessionFactory.getInstance().getJobQueue();
		CountDownLatch dispatcherBlocked = new CountDownLatch(1);
		CountDownLatch releaseDispatcher = new CountDownLatch(1);
		CountDownLatch configurationReady = new CountDownLatch(1);
		SwingUtilities.invokeLater(() -> {
			dispatcherBlocked.countDown();
			await(releaseDispatcher);
		});
		Coordinator<GraphicManager> coordinator = null;
		try {
			await(dispatcherBlocked);
			coordinator = coordinate(() -> factory.startNewDesktopSession(() -> {
				assertTrue(SwingUtilities.isEventDispatchThread());
				frames.incrementAndGet();
				// A leaked callback reaches this real frame-factory boundary.
				// Refuse to allocate a real window so a red stays isolated.
				throw new AssertionError("late frame factory");
			}, false, configurationReady::countDown));
			await(configurationReady);
			awaitColdUiWait(coordinator.thread());
			coordinator.thread().interrupt();
			Outcome<GraphicManager> cancelled = coordinator.result();
			assertInstanceOf(IllegalStateException.class, cancelled.error());
			assertInstanceOf(InterruptedException.class, cancelled.error().getCause());
			assertTrue(cancelled.interrupted());
			assertEquals(0, frames.get(), "the dispatcher is still blocked");
			releaseDispatcher.countDown();
			SwingUtilities.invokeAndWait(() -> { });
			assertEquals(0, frames.get(), "the cancelled callback cannot invoke the frame supplier later");
			assertEquals(0, startupActions.get());
			assertEquals(previousManagers, GraphicManager.getGraphicManagers());
			assertSame(previousQueue, SessionFactory.getInstance().getJobQueue());
		} finally {
			releaseDispatcher.countDown();
			if (coordinator != null) assertTrue(coordinator.thread().join(WAIT));
			Environment.setClientSide(previousClient);
		}
	}

	@Test
	void claimedColdStartupKeepsBothEdtTurnsAndReturnsTheSamePreparationAfterInterrupt() throws Exception {
		Object preparation = new Object();
		CountDownLatch constructing = new CountDownLatch(1);
		CountDownLatch finishConstruction = new CountDownLatch(1);
		CountDownLatch initializing = new CountDownLatch(1);
		CountDownLatch finishInitialization = new CountDownLatch(1);
		List<String> order = new ArrayList<>();
		Coordinator<Object> coordinator = coordinate(() -> StartupFactory.completeColdUiStartup(() -> {
			assertTrue(SwingUtilities.isEventDispatchThread());
			order.add("construct");
			SwingUtilities.invokeLater(() -> order.add("intervening EDT callback"));
			constructing.countDown();
			await(finishConstruction);
			return preparation;
		}, prepared -> {
			assertTrue(SwingUtilities.isEventDispatchThread());
			assertSame(preparation, prepared);
			order.add("initialize");
			initializing.countDown();
			await(finishInitialization);
		}));
		try {
			await(constructing);
			interruptAndCheckStillWaiting(coordinator);
			finishConstruction.countDown();
			await(initializing);
			interruptAndCheckStillWaiting(coordinator);
			finishInitialization.countDown();
			Outcome<Object> completed = coordinator.result();
			assertNull(completed.error());
			assertSame(preparation, completed.value());
			assertTrue(completed.interrupted(), "restore the coordinator's interrupt after terminal completion");
			assertEquals(List.of("construct", "intervening EDT callback", "initialize"), order);
		} finally {
			finishConstruction.countDown();
			finishInitialization.countDown();
			assertTrue(coordinator.thread().join(WAIT));
		}
	}

	@Test
	void existingUiFailuresPreserveTheirIdentityAndConstructionFailureDoesNotInitialize() {
		CompletionException constructorFailure = new CompletionException(new IllegalArgumentException("test constructor"));
		AtomicInteger initialization = new AtomicInteger();
		assertSame(constructorFailure, assertThrows(CompletionException.class,
			() -> StartupFactory.completeColdUiStartup(() -> { throw constructorFailure; },
				prepared -> initialization.incrementAndGet())));
		assertEquals(0, initialization.get());

		AssertionError initializerFailure = new AssertionError("test initialization");
		assertSame(initializerFailure, assertThrows(AssertionError.class,
			() -> StartupFactory.completeColdUiStartup(Object::new, prepared -> { throw initializerFailure; })));
		assertNotNull(StartupFactory.completeColdUiStartup(Object::new, prepared -> initialization.incrementAndGet()));
		assertEquals(1, initialization.get(), "a failed independent dispatch did not poison the queue");
	}

	@Test
	void alreadyInterruptedCoordinatorDoesNotPostAnotherColdFrame() throws Exception {
		AtomicInteger frames = new AtomicInteger();
		Coordinator<Object> coordinator = coordinate(() -> {
			Thread.currentThread().interrupt();
			return StartupFactory.completeColdUiStartup(() -> {
				frames.incrementAndGet();
				return new Object();
			}, prepared -> fail("unclaimed preparation must not initialize"));
		});
		Outcome<Object> cancelled = coordinator.result();
		SwingUtilities.invokeAndWait(() -> { });
		assertInstanceOf(InterruptedException.class, cancelled.error().getCause());
		assertTrue(cancelled.interrupted());
		assertEquals(0, frames.get());
	}

	private static void interruptAndCheckStillWaiting(Coordinator<?> coordinator) {
		awaitColdUiWait(coordinator.thread());
		coordinator.thread().interrupt();
		awaitCondition(() -> coordinator.done().getCount() == 0
			|| (coordinator.thread().getState() == Thread.State.WAITING && !coordinator.thread().isInterrupted()),
			"coordinator did not process the interruption");
		assertEquals(1, coordinator.done().getCount(), "claimed startup cannot return an early interruption");
	}

	private static void awaitColdUiWait(Thread thread) {
		awaitCondition(() -> thread.getState() == Thread.State.WAITING
			&& Arrays.stream(thread.getStackTrace()).anyMatch(frame ->
				(frame.getClassName().endsWith("StartupFactory$ColdUiStartup") && frame.getMethodName().equals("awaitResult"))
				|| (frame.getClassName().endsWith("SwingUiDispatcher") && frame.getMethodName().equals("callAndWait"))),
			"coordinator did not reach the cold UI wait");
	}

	private static void awaitCondition(BooleanSupplier condition, String message) {
		long deadline = System.nanoTime() + WAIT.toNanos();
		while (!condition.getAsBoolean() && System.nanoTime() < deadline)
			LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
		assertTrue(condition.getAsBoolean(), message);
	}

	private static void await(CountDownLatch latch) {
		try {
			assertTrue(latch.await(WAIT.toMillis(), TimeUnit.MILLISECONDS), "fixture latch timed out");
		} catch (InterruptedException failure) {
			Thread.currentThread().interrupt();
			throw new AssertionError("fixture latch interrupted", failure);
		}
	}

	private record Outcome<T>(T value, Throwable error, boolean interrupted) { }
	private record Coordinator<T>(Thread thread, AtomicReference<Outcome<T>> outcome, CountDownLatch done) {
		Outcome<T> result() {
			await(done);
			return outcome.get();
		}
	}

	private static <T> Coordinator<T> coordinate(Supplier<T> work) {
		AtomicReference<Outcome<T>> result = new AtomicReference<>();
		CountDownLatch done = new CountDownLatch(1);
		Thread thread = Thread.ofPlatform().name("cold-startup-test-coordinator").daemon(true).start(() -> {
			try {
				T value = work.get();
				result.set(new Outcome<>(value, null, Thread.currentThread().isInterrupted()));
			} catch (Throwable failure) {
				result.set(new Outcome<>(null, failure, Thread.currentThread().isInterrupted()));
			} finally {
				done.countDown();
			}
		});
		return new Coordinator<>(thread, result, done);
	}
}

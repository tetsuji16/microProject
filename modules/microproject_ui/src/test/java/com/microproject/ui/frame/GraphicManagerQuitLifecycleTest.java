/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.job.JobQueue;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.session.SessionFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;

class GraphicManagerQuitLifecycleTest {
	@Test
	void quitWaitReturnsWhenRemovalSignalsCompletion() throws Exception {
		Object monitor = new Object();
		AtomicBoolean completed = new AtomicBoolean();
		Thread signal = new Thread(() -> {
			synchronized (monitor) {
				completed.set(true);
				monitor.notifyAll();
			}
		}, "quit-test-signal");
		signal.start();

		assertTrue(QuitCompletionAwaiter.await(monitor, completed::get, 1000L));
		signal.join(1000L);
	}

	@Test
	void quitWaitIsBoundedWhenRemovalNeverSignals() throws Exception {
		long start = System.nanoTime();
		assertFalse(QuitCompletionAwaiter.await(new Object(), () -> false, 25L));
		long elapsedMillis = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
		assertTrue(elapsedMillis < 500L, "bounded quit wait exceeded test budget: " + elapsedMillis + "ms");
	}

	@Test
	void quitWaitPreservesInterruption() {
		Thread.currentThread().interrupt();
		try {
			org.junit.jupiter.api.Assertions.assertThrows(InterruptedException.class,
					() -> QuitCompletionAwaiter.await(new Object(), () -> false, 10_000L));
		} finally {
			Thread.interrupted();
		}
	}

	@Test
	void asyncQuitWaitDoesNotBlockTheEdt() throws Exception {
		Object monitor = new Object();
		AtomicBoolean completed = new AtomicBoolean();
		AtomicBoolean edtReturned = new AtomicBoolean();
		CountDownLatch callback = new CountDownLatch(1);
		AtomicBoolean result = new AtomicBoolean();
		SwingUtilities.invokeAndWait(() -> {
			QuitCompletionAwaiter.awaitAsync(monitor, completed::get, 1000L,
					value -> {
						result.set(value);
						callback.countDown();
					});
			edtReturned.set(true);
		});
		assertTrue(edtReturned.get(), "EDT did not return after starting quit wait");
		synchronized (monitor) {
			completed.set(true);
			monitor.notifyAll();
		}
		assertTrue(callback.await(1, java.util.concurrent.TimeUnit.SECONDS));
		assertTrue(result.get());
	}

	@Test
	void windowCloseRunsTheUnifiedExitOnceOnSuccess() throws Exception {
		withIsolatedPortfolio(factory -> {
			AtomicInteger recoveryFinalizations = new AtomicInteger();
			AtomicInteger terminations = new AtomicInteger();
			CountDownLatch terminated = new CountDownLatch(1);
			GraphicManager manager = new GraphicManager(new JPanel()) {
				@Override void finalizeRecoveryForExit() { recoveryFinalizations.incrementAndGet(); }
				@Override void terminateProcess() {
					terminations.incrementAndGet();
					terminated.countDown();
				}
			};
			SessionFactory.getInstance().setJobQueue(manager.getJobQueue());

			SwingUtilities.invokeAndWait(manager::closeApplication);

			assertTrue(terminated.await(15, TimeUnit.SECONDS),
				"window close did not reach the shared exit completion");
			assertEquals(1, recoveryFinalizations.get(), "recovery must be finalized exactly once");
			assertEquals(1, terminations.get(), "a successful window close must terminate once");
		});
	}

	@Test
	void cancelledQuitKeepsRecoveryAndDoesNotTerminate() throws Exception {
		withIsolatedPortfolio(factory -> {
			Project project = dirtyProject("cancel");
			factory.addProject(project, false, false);
			AtomicInteger recoveryFinalizations = new AtomicInteger();
			AtomicInteger terminations = new AtomicInteger();
			GraphicManager manager = new GraphicManager(new JPanel()) {
				@Override void finalizeRecoveryForExit() { recoveryFinalizations.incrementAndGet(); }
				@Override void terminateProcess() { terminations.incrementAndGet(); }
			};
			SessionFactory.getInstance().setJobQueue(manager.getJobQueue());

			boolean clientSide = Environment.isClientSide();
			Environment.setClientSide(true);
			Alert.setPresenter(new CancelAlerts());
			AtomicReference<Boolean> outcome = new AtomicReference<>();
			AtomicReference<Throwable> failure = new AtomicReference<>();
			try {
				Thread quit = new Thread(() -> {
					try {
						outcome.set(manager.quitApplication());
					} catch (Throwable thrown) {
						failure.set(thrown);
					}
				}, "quit-cancel-test");
				quit.start();
				quit.join(TimeUnit.SECONDS.toMillis(15));

				assertFalse(quit.isAlive(), "a cancelled quit must return instead of waiting for the timeout");
				assertNull(failure.get(), "quitApplication failed: " + failure.get());
				assertEquals(Boolean.FALSE, outcome.get(), "cancel must refuse the exit");
			} finally {
				Alert.setPresenter(null);
				Environment.setClientSide(clientSide);
			}

			assertEquals(0, recoveryFinalizations.get(),
				"cancelling must not discard the recovery data");
			assertEquals(0, terminations.get(), "cancelling must not terminate the application");
		});
	}

	private static Project dirtyProject(String name) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool(name, undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName(name);
		project.setLocal(true);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		task.setName("dirty");
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		project.setDirty(true);
		return project;
	}

	private static void withIsolatedPortfolio(ThrowingBody body) throws Exception {
		Field field = ProjectFactory.class.getDeclaredField("projectFactory");
		field.setAccessible(true);
		ProjectFactory original = ProjectFactory.getInstance();
		JobQueue previousQueue = SessionFactory.getInstance().getLocalSession().getJobQueue();
		field.set(null, ProjectFactory.createInstance());
		try {
			body.run(ProjectFactory.getInstance());
		} finally {
			SessionFactory.getInstance().setJobQueue(previousQueue);
			field.set(null, original);
		}
	}

	@FunctionalInterface
	private interface ThrowingBody {
		void run(ProjectFactory factory) throws Exception;
	}

	/** Answers "keep working" to every save prompt. */
	private static final class CancelAlerts implements AlertPresenter {
		@Override public void warn(Object message, Object parent) { }
		@Override public void error(Object message, Object parent) { }
		@Override public int confirmYesNo(Object message) { return Alert.CANCEL_OPTION; }
		@Override public int confirm(Object message) { return Alert.CANCEL_OPTION; }
		@Override public boolean okCancel(Object message) { return false; }
		@Override public String renameProject(String name, Set<String> projectNames, boolean saveAs) { return name; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
	}
}

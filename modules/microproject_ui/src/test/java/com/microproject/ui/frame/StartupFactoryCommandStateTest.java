/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.swing.AbstractButton;
import javax.swing.JPanel;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.microproject.ui.menu.MenuManager;

class StartupFactoryCommandStateTest {
	@RegisterExtension final GraphicManagerTestOwners owners = new GraphicManagerTestOwners();

	@Test
	void initializationWaitReturnsBeforeInitializationBegins() throws Exception {
		GraphicManager graphicManager = owners.own(new GraphicManager(new JPanel()));
		CountDownLatch returned = new CountDownLatch(1);
		Thread waiter = new Thread(() -> {
			graphicManager.waitInitialization();
			returned.countDown();
		}, "pre-initialization-wait-test");
		waiter.setDaemon(true);

		try {
			waiter.start();
			assertTrue(returned.await(2, TimeUnit.SECONDS),
				"a wait before beginInitialization must return immediately");
		} finally {
			waiter.interrupt();
			waiter.join(TimeUnit.SECONDS.toMillis(2));
		}
	}

	@Test
	void initializationWaitBlocksUntilFinishAndReturnsWhenNotified() throws Exception {
		GraphicManager graphicManager = owners.own(new GraphicManager(new JPanel()));
		javax.swing.SwingUtilities.invokeAndWait(graphicManager::beginInitialization);
		CountDownLatch returned = new CountDownLatch(1);
		Thread waiter = new Thread(() -> {
			graphicManager.waitInitialization();
			returned.countDown();
		}, "initialization-finish-wait-test");
		waiter.setDaemon(true);

		try {
			waiter.start();
			assertFalse(returned.await(250, TimeUnit.MILLISECONDS), "wait must remain blocked during initialization");
			javax.swing.SwingUtilities.invokeAndWait(graphicManager::finishInitialization);
			assertTrue(returned.await(2, TimeUnit.SECONDS), "finishInitialization must release waiters");
		} finally {
			waiter.interrupt();
			waiter.join(TimeUnit.SECONDS.toMillis(2));
		}
	}

	@Test
	void interruptedInitializationWaitReturnsAndRestoresInterruptStatus() throws Exception {
		GraphicManager graphicManager = owners.own(new GraphicManager(new JPanel()));
		javax.swing.SwingUtilities.invokeAndWait(graphicManager::beginInitialization);
		CountDownLatch returned = new CountDownLatch(1);
		AtomicBoolean interrupted = new AtomicBoolean();
		Thread waiter = new Thread(() -> {
			graphicManager.waitInitialization();
			interrupted.set(Thread.currentThread().isInterrupted());
			returned.countDown();
		}, "interrupted-initialization-wait-test");
		waiter.setDaemon(true);

		try {
			waiter.start();
			waiter.interrupt();
			assertTrue(returned.await(2, TimeUnit.SECONDS), "interrupt must stop the wait");
			assertTrue(interrupted.get(), "wait must restore the interrupt flag before returning");
		} finally {
			waiter.interrupt();
			waiter.join(TimeUnit.SECONDS.toMillis(2));
		}
	}

	@Test
	void buttonStateRefreshIsSafeBeforeTheFirstDocumentExists() {
		GraphicManager graphicManager = owners.own(new GraphicManager(new JPanel()));

		assertDoesNotThrow(() -> graphicManager.setButtonState(null, null));
	}

	@Test
	void localDesktopInitializationRestoresGlobalFileCommandsAfterStartupGate() {
		GraphicManager graphicManager = owners.own(new GraphicManager(new JPanel()));
		MenuManager menuManager = graphicManager.getMenuManager();
		createFileCommands(menuManager);

		graphicManager.setConnected(false);
		assertCommandsEnabled(menuManager, false);

		graphicManager.setConnected(true);

		assertCommandsEnabled(menuManager, true);
	}

	@Test
	void externalFileTabCommandsRemainEnabledWithoutAnOpenDocument() {
		GraphicManager graphicManager = owners.own(new GraphicManager(new JPanel()));
		MenuManager menuManager = graphicManager.getMenuManager();
		createFileCommands(menuManager);

		graphicManager.setConnected(true);
		for (String id : List.of("RibbonNewProject", "RibbonLocale", "RibbonMicroProjectDocumentation",
				"RibbonAboutMicroProject")) {
			AbstractButton button = menuManager.getToolButtonsFromId(id).stream()
				.map(AbstractButton.class::cast)
				.filter(candidate -> id.equals(candidate.getActionCommand()))
				.findFirst()
				.orElseThrow(() -> new AssertionError(id + " was not created"));
			assertTrue(button.isEnabled(), () -> id + " must remain enabled without a document");
		}
	}

	@Test
	void desktopOpenRequestsWaitForReadinessAndKeepOneOrderedQueueAcrossSources() {
		var attempts = new java.util.ArrayList<String>();
		var completion = new java.util.concurrent.atomic.AtomicReference<Runnable>();
		var chooserAttempts = new java.util.ArrayList<String>();
		DesktopProjectOpenQueue queue = new DesktopProjectOpenQueue((path, offerLegacyRepair) ->
			new DesktopProjectOpenQueue.OpenPlan(() -> null, completed -> {
			attempts.add(path);
			if (offerLegacyRepair) chooserAttempts.add(path);
			if (path.equals("bad.mpo")) return false;
			completion.set(completed);
			return true;
		}));
		queue.submit(List.of("early-a.mpo", "early-b.mpo"), false);
		queue.submit(List.of("./early-a.mpo", "bad.mpo"), true);
		queue.submit(List.of("cli.mpo", "./early-b.mpo"), false);
		assertTrue(queue.hasReceivedPaths());
		assertEquals(List.of(), attempts, "a document must not start loading before the desktop is ready");

		queue.ready();
		queue.ready();
		queue.submit(List.of("./early-a.mpo", "late-a.mpo", "late-b.mpo"), false);
		assertEquals(List.of("early-a.mpo"), attempts, "there must be only one open in flight");
		Runnable firstCompletion = completion.getAndSet(null);
		firstCompletion.run();
		firstCompletion.run(); // A stale completion may not interrupt the next request.
		assertEquals(List.of("early-a.mpo", "early-b.mpo"), attempts);
		completion.getAndSet(null).run();
		assertEquals(List.of("early-a.mpo", "early-b.mpo", "bad.mpo", "cli.mpo"), attempts,
			"a synchronous failure must advance without waiting for a callback");
		completion.getAndSet(null).run();
		queue.submit(List.of("./late-a.mpo", "./late-b.mpo"), true);
		completion.getAndSet(null).run();
		assertEquals(List.of("early-a.mpo", "early-b.mpo", "bad.mpo", "cli.mpo", "late-a.mpo", "late-b.mpo"), attempts);
		queue.close();
		queue.submit(List.of("after-dispose.mpo"), false);
		completion.getAndSet(null).run();
		assertEquals(List.of("bad.mpo"), chooserAttempts, "repair permission must not leak to native/CLI entries");
		assertEquals(6, attempts.size(), "a late completion cannot open anything on a disposed desktop");
	}

	@Test
	void pendingFirstCloseWorkspaceParksOnlyItsOwnOpenAndRetainsItsDuplicateKey() throws Exception {
		var a = new java.util.concurrent.CompletableFuture<Void>();
		var b = new java.util.concurrent.CompletableFuture<Void>();
		var blocker = new java.util.concurrent.atomic.AtomicReference<>(a);
		var prepared = new java.util.ArrayList<String>();
		var opened = new java.util.ArrayList<String>();
		var finish = new java.util.concurrent.atomic.AtomicReference<Runnable>();
		var queue = new DesktopProjectOpenQueue((path, chooser) -> {
			prepared.add(path);
			return new DesktopProjectOpenQueue.OpenPlan(
				() -> path.equals("held.mpo") ? blocker.get() : null, done -> {
					opened.add(path);
					finish.set(done);
					return true;
				});
		});
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			queue.ready();
			queue.submit(List.of("held.mpo"), false);
			queue.submit(List.of("./held.mpo", "free.mpo"), true);
			assertEquals(List.of("free.mpo"), opened);
			assertEquals(List.of("held.mpo", "free.mpo"), prepared);
			blocker.set(b);
			a.complete(null);
			finish.get().run();
		});
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			assertEquals(List.of("free.mpo"), opened, "a newer publication must remain a fence");
			blocker.set(null);
			b.complete(null);
		});
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			assertEquals(List.of("free.mpo", "held.mpo"), opened);
			assertEquals(List.of("held.mpo", "free.mpo"), prepared, "the selected identity must not be recaptured");
			finish.get().run();
			queue.close();
		});
	}

	@Test
	void aQueuedOpenFixesItsFileWhenAcceptedNotWhenItsTurnComes() throws Exception {
		// #2477: a link retargeted while a request waits behind another open must not
		// change the file that request opens; the load then refuses the changed target.
		var target = new java.util.concurrent.atomic.AtomicReference<>("A");
		var captured = new java.util.ArrayList<String>();
		var opened = new java.util.ArrayList<String>();
		var finish = new java.util.concurrent.atomic.AtomicReference<Runnable>();
		var queue = new DesktopProjectOpenQueue((path, chooser) -> {
			String selected = path.equals("link.mpo") ? target.get() : path;
			captured.add(selected);
			return new DesktopProjectOpenQueue.OpenPlan(() -> null, done -> {
				opened.add(selected);
				finish.set(done);
				return true;
			});
		});
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			queue.ready();
			queue.submit(List.of("first.mpo"), false);
			queue.submit(List.of("link.mpo"), false);
			assertEquals(List.of("first.mpo", "A"), captured, "the waiting request is fixed on acceptance");
			target.set("B");
			finish.get().run();
			assertEquals(List.of("first.mpo", "A"), opened);
			assertEquals(List.of("first.mpo", "A"), captured, "its turn must not recapture the retargeted link");
			finish.get().run();
			queue.close();
		});
	}

	private static void createFileCommands(MenuManager menuManager) {
		try {
			javax.swing.SwingUtilities.invokeAndWait(() -> {
				JPanel host = menuManager.createRibbonPanel(MenuManager.STANDARD_RIBBON, null);
				com.microproject.ui.menu.testsupport.MenuDefinitionSupport.visitBackstagePages(host, page -> { });
			});
		} catch (Exception exception) {
			throw new AssertionError("Unable to construct File commands", exception);
		}
	}

	private static void assertCommandsEnabled(MenuManager menuManager, boolean expected) {
		for (String id : List.of("RibbonNewProject", "RibbonOpenProject", "RibbonRecentProjects", "RibbonImportProject")) {
			AbstractButton button = menuManager.getToolButtonsFromId(id).stream()
				.map(AbstractButton.class::cast)
				.filter(candidate -> id.equals(candidate.getActionCommand()))
				.findFirst()
				.orElseThrow(() -> new AssertionError(id + " was not created"));
			if (expected) {
				assertTrue(button.isEnabled(), () -> id + " must be enabled after desktop initialization");
			} else {
				assertFalse(button.isEnabled(), () -> id + " must be disabled before desktop initialization");
			}
		}
	}
}

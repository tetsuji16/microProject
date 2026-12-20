/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.util;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;

import com.microproject.exchange.MpoFileImporter;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiDispatcher;

/**
 * A save holding the JVM-wide guard may hop to the EDT to commit merged
 * operations.  An EDT save waiting for that guard must keep dispatching events
 * instead of blocking, otherwise the two wait for each other forever.
 */
@Isolated("Temporarily installs the desktop dispatcher")
class MpoExportGuardEdtTest {
	@Test
	void edtSaveWaitingForTheGuardStillDispatchesTheHoldersEdtCommit(@TempDir Path directory) throws Exception {
		Field installed = UiDispatch.class.getDeclaredField("dispatcher");
		installed.setAccessible(true);
		UiDispatcher previous = (UiDispatcher) installed.get(null);
		UiDispatch.setDispatcher(new SwingUiDispatcher());
		try {
			verifySaveWhileGuardIsHeld(directory);
		} finally {
			UiDispatch.setDispatcher(previous);
		}
	}

	private void verifySaveWhileGuardIsHeld(Path directory) throws Exception {
		Field field = MpoFileImporter.class.getDeclaredField("EXPORT_LOCK_GUARD");
		field.setAccessible(true);
		Semaphore guard = (Semaphore) field.get(null);
		Path target = directory.resolve("edt-save.mpo");
		Project project = project();

		guard.acquire(); // this thread plays the background save that holds the guard
		AtomicReference<Throwable> edtFailure = new AtomicReference<>();
		CountDownLatch edtSaveDone = new CountDownLatch(1);
		try {
			SwingUtilities.invokeLater(() -> {
				try {
					MpoFileImporter writer = new MpoFileImporter();
					writer.setFileName(target.toString());
					writer.setProject(project);
					writer.exportFile();
				} catch (Throwable failure) {
					edtFailure.set(failure);
				} finally {
					edtSaveDone.countDown();
				}
			});
			assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
				while (!guard.hasQueuedThreads()) Thread.sleep(1);
			});
			assertTrue(edtSaveDone.getCount() == 1, "the EDT save must still be waiting for the permit");
			// The holder's commit step: must run even though the EDT is waiting for the guard.
			assertTimeoutPreemptively(Duration.ofSeconds(20),
					() -> assertDoesNotThrow(() -> SwingUtilities.invokeAndWait(() -> { })));
		} finally {
			guard.release();
			assertTrue(edtSaveDone.await(60, TimeUnit.SECONDS), "the EDT save must finish once the guard is free");
		}
		assertTrue(edtFailure.get() == null, "EDT save failed: " + edtFailure.get());
		assertTrue(Files.size(target) > 0);
	}

	private static Project project() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("guard-test", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("guarded save");
		project.recalculate();
		return project;
	}
}

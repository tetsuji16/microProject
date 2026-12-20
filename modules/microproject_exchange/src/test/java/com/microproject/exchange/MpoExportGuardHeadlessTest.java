/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.UiDispatch;

class MpoExportGuardHeadlessTest {
	@Test
	void saveWithoutDesktopStillWaitsForTheGuard(@TempDir Path directory) throws Exception {
		Thread caller = Thread.currentThread();
		UiDispatch.invokeAndWait(() -> assertSame(caller, Thread.currentThread(), "no desktop dispatcher"));
		var field = MpoFileImporter.class.getDeclaredField("EXPORT_LOCK_GUARD");
		field.setAccessible(true);
		Semaphore guard = (Semaphore) field.get(null);
		Path target = directory.resolve("headless-save.mpo");
		Project project = project();
		var failure = new AtomicReference<Throwable>();
		var finished = new CountDownLatch(1);

		guard.acquire();
		try {
			Thread.ofPlatform().daemon().start(() -> {
				try {
					var writer = new MpoFileImporter();
					writer.setFileName(target.toString());
					writer.setProject(project);
					writer.exportFile();
				} catch (Throwable error) {
					failure.set(error);
				} finally {
					finished.countDown();
				}
			});
			assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
				while (!guard.hasQueuedThreads()) Thread.sleep(1);
			});
			assertEquals(1, finished.getCount());
			assertTrue(Files.notExists(target), "no destination can be published while the permit is held");
		} finally {
			guard.release();
			assertTrue(finished.await(60, TimeUnit.SECONDS));
		}
		assertNull(failure.get(), () -> "Headless save failed: " + failure.get());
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

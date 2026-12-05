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
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.options.CalendarOption;
import com.microproject.schedule.ConstraintType;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/**
 * The "importing" flag belongs to the thread that runs the import, so an edit made
 * on another thread while an import runs keeps its normal behavior (issue #1890).
 */
class ImportingFlagThreadScopeTest {

	@Test
	void anEditOnAnotherThreadDuringAnImportStillSetsTheStartConstraint() throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		long laterStart = task.getEffectiveWorkCalendar().add(task.getStart(),
			CalendarOption.getInstance().getMillisPerDay(), false);

		ImportThread importer = ImportThread.start("import-during-edit");
		try {
			task.setStart(laterStart);
			assertEquals(ConstraintType.SNET, task.getConstraintType(),
				"the edit must set the start constraint as it does without an import");
			assertFalse(Environment.isImporting(), "an import on another thread must not mark this thread as importing");
		} finally {
			importer.finish();
		}
		assertTrue(importer.importingUntilItFinished.get(), "the importing thread keeps its own flag");
	}

	@Test
	void theImportThatFinishesFirstDoesNotEndTheOtherImport() throws Exception {
		ImportThread first = ImportThread.start("first-import");
		ImportThread second = ImportThread.start("second-import");
		try {
			first.finish();
		} finally {
			second.finish();
		}
		assertTrue(first.importingUntilItFinished.get());
		assertTrue(second.importingUntilItFinished.get(),
			"the second import must still be importing after the first one cleared its flag");
		assertFalse(Environment.isImporting());
	}

	/** Holds the importing flag on its own thread until {@link #finish()} is called. */
	private static final class ImportThread {
		private final CountDownLatch started = new CountDownLatch(1);
		private final CountDownLatch release = new CountDownLatch(1);
		private final CountDownLatch finished = new CountDownLatch(1);
		private final AtomicBoolean importingUntilItFinished = new AtomicBoolean();
		private Thread thread;

		static ImportThread start(String name) throws InterruptedException {
			ImportThread importer = new ImportThread();
			importer.thread = Thread.ofPlatform().name(name).start(importer::run);
			assertTrue(importer.started.await(5, TimeUnit.SECONDS));
			return importer;
		}

		private void run() {
			Environment.setImporting(true);
			try {
				started.countDown();
				release.await(5, TimeUnit.SECONDS);
				importingUntilItFinished.set(Environment.isImporting());
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} finally {
				Environment.setImporting(false);
				finished.countDown();
			}
		}

		void finish() throws InterruptedException {
			release.countDown();
			assertTrue(finished.await(5, TimeUnit.SECONDS));
			thread.join(5_000L);
		}
	}
}

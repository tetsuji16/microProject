/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import com.microproject.document.ObjectEvent;
import com.microproject.model.task.NormalTask;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheetModel;

/** A job can report a closed document from its own thread, also while the window of that document is being updated. */
@Isolated("headless document factory")
class DocumentCloseThreadTest {
	@Test
	void closingWhileATableTakesAnUpdateDoesNotBreakTheUpdate() throws Exception {
		try (var fixture = new HeadlessDocumentFixture("First", "Second")) {
			var closing = new AtomicReference<Thread>();
			var closeFailure = new AtomicReference<Throwable>();
			List<Object> shownDuringUpdate = new ArrayList<>();
			HeadlessDocumentFixture.onEdt(() -> {
				var model = (CommonSpreadSheetModel) fixture.frame.getActiveSpreadSheet().getModel();
				int rows = model.getRowCount();
				model.addTableModelListener(event -> {
					if (closing.get() != null) return;
					var worker = new Thread(() -> fixture.manager.objectChanged(
						ObjectEvent.getInstance(this, fixture.project, ObjectEvent.DELETE, null)));
					worker.setUncaughtExceptionHandler((thread, failure) -> closeFailure.set(failure));
					closing.set(worker);
					worker.start();
					try {
						worker.join(20_000L);
					} catch (InterruptedException interrupted) {
						throw new AssertionError(interrupted);
					}
					assertFalse(worker.isAlive(), "the job does not wait for the window");
					shownDuringUpdate.add(fixture.manager.getFrameForProject(fixture.project));
				});
				NormalTask added = fixture.project.createScriptedTask();
				added.setName("Third");
				model.getCache().getReference().update();
				assertTrue(model.getRowCount() >= rows);
			});
			assertNotNull(closing.get(), "the update reported its rows");
			HeadlessDocumentFixture.onEdt(() -> { });
			assertNull(closeFailure.get());
			assertSame(fixture.frame, shownDuringUpdate.getFirst(), "the window stays until the update is complete");
			HeadlessDocumentFixture.onEdt(() -> assertNull(fixture.manager.getFrameForProject(fixture.project)));
		}
	}
}

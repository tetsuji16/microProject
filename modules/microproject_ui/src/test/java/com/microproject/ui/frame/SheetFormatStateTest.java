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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.microproject.node.ProjectSummaryRow;
import com.microproject.ui.view.model.transform.NodeCacheTransformer;
import com.microproject.ui.view.views.GanttView;
import com.microproject.ui.view.views.UsageDetailView;
import com.microproject.workspace.SavableToWorkspace;
import com.microproject.workspace.WorkspaceSetting;

/** Sheet gridline command target state and Task Usage summary-task visibility persistence. */
class SheetFormatStateTest {
	@Test
	void sheetGridlinesCommandKeepsTheGanttViewStoredStateInSync() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			HeadlessDocumentFixture.onEdt(() -> {
				GanttView gantt = fx.frame.getGanttView();
				GraphicManager.applySheetGridVisibility(gantt, false);
				assertFalse(gantt.isSpreadsheetGridVisible());
				assertFalse(gantt.getSpreadSheet().isGridVisible());
				GraphicManager.applySheetGridVisibility(gantt, true);
				assertTrue(gantt.isSpreadsheetGridVisible());
				assertTrue(gantt.getSpreadSheet().isGridVisible());
			});
		}
	}

	@Test
	void sheetGridlinesCommandKeepsTheTaskUsageDetailViewStoredStateInSync() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			HeadlessDocumentFixture.onEdt(() -> {
				UsageDetailView view = fx.frame.getTaskUsageDetailView();
				GraphicManager.applySheetGridVisibility(view, false);
				assertFalse(view.isSpreadsheetGridVisible());
				assertFalse(view.getSpreadSheet().isGridVisible());
				GraphicManager.applySheetGridVisibility(view, true);
				assertTrue(view.isSpreadsheetGridVisible());
				assertTrue(view.getSpreadSheet().isGridVisible());
			});
		}
	}

	@Test
	void sheetGridlinesCommandKeepsTheResourceUsageDetailViewStoredStateInSync() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			HeadlessDocumentFixture.onEdt(() -> {
				UsageDetailView view = fx.frame.getResourceUsageDetailView();
				GraphicManager.applySheetGridVisibility(view, false);
				assertFalse(view.isSpreadsheetGridVisible());
				assertFalse(view.getSpreadSheet().isGridVisible());
				GraphicManager.applySheetGridVisibility(view, true);
				assertTrue(view.isSpreadsheetGridVisible());
				assertTrue(view.getSpreadSheet().isGridVisible());
			});
		}
	}

	@Test
	void sheetGridlinesCommandKeepsTheTaskUsageViewStoredStateInSync() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			HeadlessDocumentFixture.onEdt(() -> {
				UsageDetailView view = fx.frame.getTaskUsageView();
				GraphicManager.applySheetGridVisibility(view, false);
				assertFalse(view.isSpreadsheetGridVisible());
				assertFalse(view.getSpreadSheet().isGridVisible());
				GraphicManager.applySheetGridVisibility(view, true);
				assertTrue(view.isSpreadsheetGridVisible());
				assertTrue(view.getSpreadSheet().isGridVisible());
			});
		}
	}

	@Test
	void sheetGridlinesCommandKeepsTheResourceUsageViewStoredStateInSync() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			HeadlessDocumentFixture.onEdt(() -> {
				UsageDetailView view = fx.frame.getResourceUsageView();
				GraphicManager.applySheetGridVisibility(view, false);
				assertFalse(view.isSpreadsheetGridVisible());
				assertFalse(view.getSpreadSheet().isGridVisible());
				GraphicManager.applySheetGridVisibility(view, true);
				assertTrue(view.isSpreadsheetGridVisible());
				assertTrue(view.getSpreadSheet().isGridVisible());
			});
		}
	}

	@Test
	void usageDetailViewGridlinesRoundTripsThroughTheSerializedWorkspace() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			AtomicReference<UsageDetailView> view = new AtomicReference<>();
			AtomicReference<WorkspaceSetting> saved = new AtomicReference<>();
			HeadlessDocumentFixture.onEdt(() -> {
				view.set(fx.frame.getTaskUsageDetailView());
				// Ensure gridlines are visible before testing round-trip
				view.get().setSpreadsheetGridVisible(true);
				assertTrue(view.get().isSpreadsheetGridVisible());
				assertTrue(view.get().getSpreadSheet().isGridVisible());
				view.get().setSpreadsheetGridVisible(false);
				assertFalse(view.get().isSpreadsheetGridVisible());
				assertFalse(view.get().getSpreadSheet().isGridVisible());
				saved.set(view.get().createWorkspace(SavableToWorkspace.PERSIST));
			});
			assertEquals(Boolean.FALSE, ((UsageDetailView.Workspace) saved.get()).getGridLinesVisible());
			WorkspaceSetting loaded = serializeRoundTrip(saved.get());

			HeadlessDocumentFixture.onEdt(() -> {
				view.get().setSpreadsheetGridVisible(true);
				assertTrue(view.get().isSpreadsheetGridVisible());
				view.get().restoreWorkspace(loaded, SavableToWorkspace.PERSIST);
				assertFalse(view.get().isSpreadsheetGridVisible());
				assertFalse(view.get().getSpreadSheet().isGridVisible());
				// a workspace saved before the switch existed leaves gridlines visible
				view.get().restoreWorkspace(new UsageDetailView.Workspace(), SavableToWorkspace.PERSIST);
				assertTrue(view.get().isSpreadsheetGridVisible());
				assertTrue(view.get().getSpreadSheet().isGridVisible());
			});
		}
	}

	@Test
	void resourceUsageDetailViewGridlinesRoundTripsThroughTheSerializedWorkspace() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			AtomicReference<UsageDetailView> view = new AtomicReference<>();
			AtomicReference<WorkspaceSetting> saved = new AtomicReference<>();
			HeadlessDocumentFixture.onEdt(() -> {
				view.set(fx.frame.getResourceUsageDetailView());
				// Ensure gridlines are visible before testing round-trip
				view.get().setSpreadsheetGridVisible(true);
				assertTrue(view.get().isSpreadsheetGridVisible());
				assertTrue(view.get().getSpreadSheet().isGridVisible());
				view.get().setSpreadsheetGridVisible(false);
				assertFalse(view.get().isSpreadsheetGridVisible());
				assertFalse(view.get().getSpreadSheet().isGridVisible());
				saved.set(view.get().createWorkspace(SavableToWorkspace.PERSIST));
			});
			assertEquals(Boolean.FALSE, ((UsageDetailView.Workspace) saved.get()).getGridLinesVisible());
			WorkspaceSetting loaded = serializeRoundTrip(saved.get());

			HeadlessDocumentFixture.onEdt(() -> {
				view.get().setSpreadsheetGridVisible(true);
				assertTrue(view.get().isSpreadsheetGridVisible());
				view.get().restoreWorkspace(loaded, SavableToWorkspace.PERSIST);
				assertFalse(view.get().isSpreadsheetGridVisible());
				assertFalse(view.get().getSpreadSheet().isGridVisible());
				// a workspace saved before the switch existed leaves gridlines visible
				view.get().restoreWorkspace(new UsageDetailView.Workspace(), SavableToWorkspace.PERSIST);
				assertTrue(view.get().isSpreadsheetGridVisible());
				assertTrue(view.get().getSpreadSheet().isGridVisible());
			});
		}
	}

	@Test
	void taskUsageViewGridlinesRoundTripsThroughTheSerializedWorkspace() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			AtomicReference<UsageDetailView> view = new AtomicReference<>();
			AtomicReference<WorkspaceSetting> saved = new AtomicReference<>();
			HeadlessDocumentFixture.onEdt(() -> {
				view.set(fx.frame.getTaskUsageView());
				// Ensure gridlines are visible before testing round-trip
				view.get().setSpreadsheetGridVisible(true);
				assertTrue(view.get().isSpreadsheetGridVisible());
				assertTrue(view.get().getSpreadSheet().isGridVisible());
				view.get().setSpreadsheetGridVisible(false);
				assertFalse(view.get().isSpreadsheetGridVisible());
				assertFalse(view.get().getSpreadSheet().isGridVisible());
				saved.set(view.get().createWorkspace(SavableToWorkspace.PERSIST));
			});
			assertEquals(Boolean.FALSE, ((UsageDetailView.Workspace) saved.get()).getGridLinesVisible());
			WorkspaceSetting loaded = serializeRoundTrip(saved.get());

			HeadlessDocumentFixture.onEdt(() -> {
				view.get().setSpreadsheetGridVisible(true);
				assertTrue(view.get().isSpreadsheetGridVisible());
				view.get().restoreWorkspace(loaded, SavableToWorkspace.PERSIST);
				assertFalse(view.get().isSpreadsheetGridVisible());
				assertFalse(view.get().getSpreadSheet().isGridVisible());
				// a workspace saved before the switch existed leaves gridlines visible
				view.get().restoreWorkspace(new UsageDetailView.Workspace(), SavableToWorkspace.PERSIST);
				assertTrue(view.get().isSpreadsheetGridVisible());
				assertTrue(view.get().getSpreadSheet().isGridVisible());
			});
		}
	}

	@Test
	void resourceUsageViewGridlinesRoundTripsThroughTheSerializedWorkspace() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			AtomicReference<UsageDetailView> view = new AtomicReference<>();
			AtomicReference<WorkspaceSetting> saved = new AtomicReference<>();
			HeadlessDocumentFixture.onEdt(() -> {
				view.set(fx.frame.getResourceUsageView());
				// Ensure gridlines are visible before testing round-trip
				view.get().setSpreadsheetGridVisible(true);
				assertTrue(view.get().isSpreadsheetGridVisible());
				assertTrue(view.get().getSpreadSheet().isGridVisible());
				view.get().setSpreadsheetGridVisible(false);
				assertFalse(view.get().isSpreadsheetGridVisible());
				assertFalse(view.get().getSpreadSheet().isGridVisible());
				saved.set(view.get().createWorkspace(SavableToWorkspace.PERSIST));
			});
			assertEquals(Boolean.FALSE, ((UsageDetailView.Workspace) saved.get()).getGridLinesVisible());
			WorkspaceSetting loaded = serializeRoundTrip(saved.get());

			HeadlessDocumentFixture.onEdt(() -> {
				view.get().setSpreadsheetGridVisible(true);
				assertTrue(view.get().isSpreadsheetGridVisible());
				view.get().restoreWorkspace(loaded, SavableToWorkspace.PERSIST);
				assertFalse(view.get().isSpreadsheetGridVisible());
				assertFalse(view.get().getSpreadSheet().isGridVisible());
				// a workspace saved before the switch existed leaves gridlines visible
				view.get().restoreWorkspace(new UsageDetailView.Workspace(), SavableToWorkspace.PERSIST);
				assertTrue(view.get().isSpreadsheetGridVisible());
				assertTrue(view.get().getSpreadSheet().isGridVisible());
			});
		}
	}

	@Test
	void taskUsageHideSummaryTasksRoundTripsThroughTheSerializedWorkspace() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			AtomicReference<UsageDetailView> view = new AtomicReference<>();
			AtomicReference<WorkspaceSetting> saved = new AtomicReference<>();
			HeadlessDocumentFixture.onEdt(() -> {
				view.set(fx.frame.getTaskUsageDetailView());
				assertTrue(view.get().supportsSummaryTasksToggle());
				assertTrue(view.get().isSummaryTasksVisible());
				view.get().setSummaryTasksVisible(false);
				saved.set(view.get().createWorkspace(SavableToWorkspace.PERSIST));
			});
			assertEquals(Boolean.FALSE, ((UsageDetailView.Workspace) saved.get()).getSummaryTasksVisible());
			WorkspaceSetting loaded = serializeRoundTrip(saved.get());

			HeadlessDocumentFixture.onEdt(() -> {
				view.get().setSummaryTasksVisible(true);
				view.get().restoreWorkspace(loaded, SavableToWorkspace.PERSIST);
				assertFalse(view.get().isSummaryTasksVisible());
				// a workspace saved before the switch existed leaves summary tasks visible
				view.get().restoreWorkspace(new UsageDetailView.Workspace(), SavableToWorkspace.PERSIST);
				assertTrue(view.get().isSummaryTasksVisible());
			});
		}
	}

	@Test
	void ganttProjectSummaryTaskToggleRoundTripsThroughTheSerializedWorkspace() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			AtomicReference<GanttView> view = new AtomicReference<>();
			AtomicReference<WorkspaceSetting> saved = new AtomicReference<>();
			HeadlessDocumentFixture.onEdt(() -> {
				view.set(fx.frame.getGanttView());
				assertTrue(view.get().supportsProjectSummaryTaskToggle());
				assertFalse(view.get().isProjectSummaryTaskVisible());
				view.get().setProjectSummaryTaskVisible(true);
				assertTrue(view.get().isProjectSummaryTaskVisible());
				assertTrue(((NodeCacheTransformer) view.get().getCache().getVisibleNodes().getTransformer())
					.isShowProjectSummaryTask(), "the view state must drive the cache transform");
				assertTrue(view.get().getCache().getVisibleNodes().getElementAt(0).getNode() instanceof ProjectSummaryRow,
					"the project summary row must be the first visible row");
				saved.set(view.get().createWorkspace(SavableToWorkspace.PERSIST));
			});
			WorkspaceSetting loaded = serializeRoundTrip(saved.get());

			HeadlessDocumentFixture.onEdt(() -> {
				view.get().setProjectSummaryTaskVisible(false);
				assertFalse(view.get().isProjectSummaryTaskVisible());
				view.get().restoreWorkspace(loaded, SavableToWorkspace.PERSIST);
				assertTrue(view.get().isProjectSummaryTaskVisible(), "the saved project summary row must come back");
			});
		}
	}

	@Test
	void taskUsageProjectSummaryTaskToggleRoundTripsAndStaysHiddenForOlderWorkspaces() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			AtomicReference<UsageDetailView> view = new AtomicReference<>();
			AtomicReference<WorkspaceSetting> saved = new AtomicReference<>();
			HeadlessDocumentFixture.onEdt(() -> {
				view.set(fx.frame.getTaskUsageDetailView());
				assertTrue(view.get().supportsProjectSummaryTaskToggle());
				assertFalse(view.get().isProjectSummaryTaskVisible());
				view.get().setProjectSummaryTaskVisible(true);
				assertTrue(view.get().isProjectSummaryTaskVisible());
				assertTrue(view.get().getCache().getVisibleNodes().getElementAt(0).getNode() instanceof ProjectSummaryRow,
					"Task Usage must put the project summary row first");
				saved.set(view.get().createWorkspace(SavableToWorkspace.PERSIST));
			});
			WorkspaceSetting loaded = serializeRoundTrip(saved.get());
			assertEquals(Boolean.TRUE, ((UsageDetailView.Workspace) loaded).getProjectSummaryTaskVisible());

			HeadlessDocumentFixture.onEdt(() -> {
				view.get().setProjectSummaryTaskVisible(false);
				view.get().restoreWorkspace(loaded, SavableToWorkspace.PERSIST);
				assertTrue(view.get().isProjectSummaryTaskVisible());
				// a workspace saved before the switch existed leaves the project summary row hidden
				view.get().restoreWorkspace(new UsageDetailView.Workspace(), SavableToWorkspace.PERSIST);
				assertFalse(view.get().isProjectSummaryTaskVisible());
			});
		}
	}

	@Test
	void projectSummaryTaskToggleSurvivesAViewWorkspaceRestore() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			AtomicReference<GanttView> view = new AtomicReference<>();
			AtomicReference<WorkspaceSetting> saved = new AtomicReference<>();
			HeadlessDocumentFixture.onEdt(() -> {
				view.set(fx.frame.getGanttView());
				view.get().setProjectSummaryTaskVisible(true);
				saved.set(fx.frame.createWorkspace(SavableToWorkspace.VIEW));
			});
			WorkspaceSetting loaded = serializeRoundTrip(saved.get());
			HeadlessDocumentFixture.onEdt(() -> {
				view.get().setProjectSummaryTaskVisible(false);
				fx.frame.restoreWorkspace(loaded, SavableToWorkspace.VIEW);
				assertTrue(view.get().isProjectSummaryTaskVisible(),
					"returning to the view must restore the project summary row from its workspace");
			});
		}
	}

	private static WorkspaceSetting serializeRoundTrip(WorkspaceSetting workspace) throws Exception {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
			out.writeObject(workspace);
		}
		try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
			return (WorkspaceSetting) in.readObject();
		}
	}
}

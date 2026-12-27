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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JCheckBoxMenuItem;
import javax.swing.JPanel;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.node.ProjectSummaryRow;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.dialog.CalendarViewSettings;
import com.microproject.ui.dialog.ViewSettingsState;
import com.microproject.ui.frame.workspace.DefaultFrameManager;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.view.model.transform.NodeCacheTransformer;
import com.microproject.ui.view.views.DockableProjectToolView;
import com.microproject.ui.view.views.GanttView;
import com.microproject.ui.view.views.ResourceView;
import com.microproject.ui.view.views.UsageDetailView;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;
import com.microproject.workspace.SavableToWorkspace;
import com.microproject.workspace.WorkspaceSetting;

/** Sheet gridline command target state and Task Usage summary-task visibility persistence. */
class SheetFormatStateTest {
	@Test
	void sheetGridlinesCommandKeepsTheGanttViewStoredStateInSync() throws Exception {
		try (OwnedDocument fx = OwnedDocument.open("First")) {
			HeadlessDocumentFixture.onEdt(() -> {
				GanttView gantt = fx.frame.getGanttView();
				ChartStyleCommands.applySheetGridVisibility(gantt, false);
				assertFalse(gantt.isSpreadsheetGridVisible());
				assertFalse(gantt.getSpreadSheet().isGridVisible());
				ChartStyleCommands.applySheetGridVisibility(gantt, true);
				assertTrue(gantt.isSpreadsheetGridVisible());
				assertTrue(gantt.getSpreadSheet().isGridVisible());
			});
		}
	}

	@Test
	void sheetGridlinesCommandKeepsTheTaskUsageDetailViewStoredStateInSync() throws Exception {
		try (OwnedDocument fx = OwnedDocument.open("First")) {
			HeadlessDocumentFixture.onEdt(() -> {
				UsageDetailView view = fx.frame.getTaskUsageDetailView();
				ChartStyleCommands.applySheetGridVisibility(view, false);
				assertFalse(view.isSpreadsheetGridVisible());
				assertFalse(view.getSpreadSheet().isGridVisible());
				ChartStyleCommands.applySheetGridVisibility(view, true);
				assertTrue(view.isSpreadsheetGridVisible());
				assertTrue(view.getSpreadSheet().isGridVisible());
			});
		}
	}

	@Test
	void sheetGridlinesCommandKeepsTheResourceUsageDetailViewStoredStateInSync() throws Exception {
		try (OwnedDocument fx = OwnedDocument.open("First")) {
			HeadlessDocumentFixture.onEdt(() -> {
				UsageDetailView view = fx.frame.getResourceUsageDetailView();
				ChartStyleCommands.applySheetGridVisibility(view, false);
				assertFalse(view.isSpreadsheetGridVisible());
				assertFalse(view.getSpreadSheet().isGridVisible());
				ChartStyleCommands.applySheetGridVisibility(view, true);
				assertTrue(view.isSpreadsheetGridVisible());
				assertTrue(view.getSpreadSheet().isGridVisible());
			});
		}
	}

	@Test
	void sheetGridlinesCommandKeepsTheTaskUsageViewStoredStateInSync() throws Exception {
		try (OwnedDocument fx = OwnedDocument.open("First")) {
			HeadlessDocumentFixture.onEdt(() -> {
				UsageDetailView view = fx.frame.getTaskUsageView();
				ChartStyleCommands.applySheetGridVisibility(view, false);
				assertFalse(view.isSpreadsheetGridVisible());
				assertFalse(view.getSpreadSheet().isGridVisible());
				ChartStyleCommands.applySheetGridVisibility(view, true);
				assertTrue(view.isSpreadsheetGridVisible());
				assertTrue(view.getSpreadSheet().isGridVisible());
			});
		}
	}

	@Test
	void sheetGridlinesCommandKeepsTheResourceUsageViewStoredStateInSync() throws Exception {
		try (OwnedDocument fx = OwnedDocument.open("First")) {
			HeadlessDocumentFixture.onEdt(() -> {
				UsageDetailView view = fx.frame.getResourceUsageView();
				ChartStyleCommands.applySheetGridVisibility(view, false);
				assertFalse(view.isSpreadsheetGridVisible());
				assertFalse(view.getSpreadSheet().isGridVisible());
				ChartStyleCommands.applySheetGridVisibility(view, true);
				assertTrue(view.isSpreadsheetGridVisible());
				assertTrue(view.getSpreadSheet().isGridVisible());
			});
		}
	}

	@Test
	void usageDetailViewGridlinesRoundTripsThroughTheSerializedWorkspace() throws Exception {
		try (OwnedDocument fx = OwnedDocument.open("First")) {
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
		try (OwnedDocument fx = OwnedDocument.open("First")) {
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
		try (OwnedDocument fx = OwnedDocument.open("First")) {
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
		try (OwnedDocument fx = OwnedDocument.open("First")) {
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
	void resourceViewGridlinesRoundTripsThroughTheSerializedWorkspace() throws Exception {
		try (OwnedDocument fx = OwnedDocument.open("First")) {
			AtomicReference<ResourceView> view = new AtomicReference<>();
			AtomicReference<WorkspaceSetting> saved = new AtomicReference<>();
			HeadlessDocumentFixture.onEdt(() -> {
				view.set(fx.frame.getResourceView());
				ChartStyleCommands.applySheetGridVisibility(view.get(), false);
				assertFalse(view.get().isSpreadsheetGridVisible());
				assertFalse(view.get().getSpreadSheet().isGridVisible());
				saved.set(view.get().createWorkspace(SavableToWorkspace.PERSIST));
			});
			assertEquals(Boolean.FALSE, ((ResourceView.Workspace) saved.get()).getGridLinesVisible());
			WorkspaceSetting loaded = serializeRoundTrip(saved.get());

			HeadlessDocumentFixture.onEdt(() -> {
				view.get().setSpreadsheetGridVisible(true);
				assertTrue(view.get().isSpreadsheetGridVisible());
				view.get().restoreWorkspace(loaded, SavableToWorkspace.PERSIST);
				assertFalse(view.get().isSpreadsheetGridVisible());
				assertFalse(view.get().getSpreadSheet().isGridVisible());
				// a workspace saved before the switch existed leaves gridlines visible
				ResourceView.Workspace legacy = (ResourceView.Workspace) serializeRoundTrip(
						view.get().createWorkspace(SavableToWorkspace.PERSIST));
				legacy.setGridLinesVisible(null);
				assertNull(legacy.getGridLinesVisible());
				view.get().restoreWorkspace(legacy, SavableToWorkspace.PERSIST);
				assertTrue(view.get().isSpreadsheetGridVisible());
				assertTrue(view.get().getSpreadSheet().isGridVisible());
			});
		}
	}

	@Test
	void rowLinesPreferenceSeedsBothTheTaskAndResourceSheets() throws Exception {
		for (boolean visible : new boolean[] { false, true }) {
			try (OwnedDocument fx = OwnedDocument.open("First", rowLinesPreference(visible))) {
				HeadlessDocumentFixture.onEdt(() -> {
					assertNull(fx.frame.resourceView, "the resource sheet has not yet been opened");
					GanttView gantt = fx.frame.getGanttView();
					ResourceView resource = fx.frame.getResourceView();
					assertEquals(visible, resource.isSpreadsheetGridVisible());
					assertEquals(visible, resource.getSpreadSheet().isGridVisible());
					assertEquals(visible, gantt.isSpreadsheetGridVisible());
					assertEquals(visible, gantt.getSpreadSheet().isGridVisible());
				});
			}
		}
	}

	@Test
	void changingAnotherPreferenceKeepsTheChosenSheetGridlines() throws Exception {
		try (OwnedDocument fx = OwnedDocument.open("First")) {
			HeadlessDocumentFixture.onEdt(() -> {
				GlobalPreferences preferences = new GlobalPreferences();
				preferences.setShowRowLines(true);
				fx.frame.getGraphicManager().preferences = preferences;
				preferences.addObjectListener(fx.frame);
				GanttView gantt = fx.frame.getGanttView();
				ResourceView resource = fx.frame.getResourceView();
				ChartStyleCommands.applySheetGridVisibility(gantt, false);
				ChartStyleCommands.applySheetGridVisibility(resource, true);

				// An unrelated setting is changed from the Preferences dialog.
				preferences.setUserName("gridlines-owner");
				assertFalse(gantt.isSpreadsheetGridVisible(), "a chosen task sheet state must survive a preference change");
				assertFalse(gantt.getSpreadSheet().isGridVisible());
				assertTrue(resource.isSpreadsheetGridVisible(), "a chosen resource sheet state must survive a preference change");
				assertTrue(resource.getSpreadSheet().isGridVisible());
			});
		}
	}

	@Test
	void taskAndResourceSheetGridlinesToggleIndependently() throws Exception {
		try (OwnedDocument fx = OwnedDocument.open("First")) {
			HeadlessDocumentFixture.onEdt(() -> {
				fx.manager.preferences = rowLinesPreference(true);
				GanttView gantt = fx.frame.getGanttView();
				ResourceView resource = fx.frame.getResourceView();
				gantt.setSpreadsheetGridVisible(true);
				resource.setSpreadsheetGridVisible(true);
				ChartStyleCommands.applySheetGridVisibility(resource, false);
				assertFalse(resource.isSpreadsheetGridVisible());
				assertTrue(gantt.isSpreadsheetGridVisible(), "the task sheet must keep its own gridline state");
				ChartStyleCommands.applySheetGridVisibility(gantt, false);
				ChartStyleCommands.applySheetGridVisibility(resource, true);
				assertTrue(resource.isSpreadsheetGridVisible());
				assertFalse(gantt.isSpreadsheetGridVisible(), "the resource sheet must not change the task sheet");
			});
		}
	}

	@Test
	void taskUsageHideSummaryTasksRoundTripsThroughTheSerializedWorkspace() throws Exception {
		try (OwnedDocument fx = OwnedDocument.open("First")) {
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
		try (OwnedDocument fx = OwnedDocument.open("First")) {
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
		try (OwnedDocument fx = OwnedDocument.open("First")) {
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
		try (OwnedDocument fx = OwnedDocument.open("First")) {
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

	@Test
	void documentSummaryVisibilityAppliesOnlyToTheMatchingViewsAndDocument() throws Exception {
		try (OwnedDocument owner = OwnedDocument.open("owner"); OwnedDocument other = OwnedDocument.open("other")) {
			HeadlessDocumentFixture.onEdt(() -> {
				com.microproject.model.format.ProjectSummaryVisibility.restore(owner.frame.getProject(), java.util.Map.of(
					com.microproject.model.format.ProjectSummaryVisibility.View.GANTT, false,
					com.microproject.model.format.ProjectSummaryVisibility.View.TASK_SHEET, true,
					com.microproject.model.format.ProjectSummaryVisibility.View.TASK_USAGE, true));
				var gantt = owner.frame.getGanttView();
				gantt.restoreWorkspace(gantt.createWorkspace(SavableToWorkspace.VIEW), SavableToWorkspace.VIEW);
				assertFalse(gantt.isProjectSummaryTaskVisible());
				gantt.setTaskSheet(true);
				assertTrue(gantt.isProjectSummaryTaskVisible());
				assertTrue(owner.frame.getTaskUsageView().isProjectSummaryTaskVisible());
				assertFalse(other.frame.getGanttView().isProjectSummaryTaskVisible());
				assertFalse(other.frame.getTaskUsageView().isProjectSummaryTaskVisible());
			});
		}
	}

	@Test
	void allFourUsageSheetsStartFromTheConfiguredGridlinesPreference() throws Exception {
		for (boolean visible : new boolean[] { false, true }) {
			try (OwnedDocument fx = OwnedDocument.open("Usage")) {
				HeadlessDocumentFixture.onEdt(() -> {
					fx.manager.preferences = rowLinesPreference(visible);
					for (UsageDetailView view : usageViews(fx.frame)) {
						assertEquals(visible, view.isSpreadsheetGridVisible(), view.getViewName());
						assertEquals(visible, view.getSpreadSheet().isGridVisible(), view.getViewName());
					}
				});
			}
		}
	}

	@Test
	void savedUsageAndCalendarWorkspaceSurvivesAnIntermediateMpoSessionThatOnlyOpensGantt(@TempDir Path temp)
			throws Exception {
		Path mpo = temp.resolve("usage-gridlines.mpo");
		try (OwnedDocument fx = OwnedDocument.open("Usage")) {
			WorkspaceSetting first = snapshotUsageWorkspace(fx);
			try (var output = Files.newOutputStream(mpo)) {
				assertTrue(new MpoFileImporter().saveProject(fx.project, output));
			}
			assertTrue(new CollaborationSession(fx.project, mpo.toString(), "gridlines-user").saveWorkspace(first));

			Project intermediate = readMpo(mpo);
			CollaborationSession middleSession = new CollaborationSession(intermediate, mpo.toString(), "gridlines-user");
			WorkspaceSetting fromDisk = middleSession.loadWorkspace();
			assertNotNull(fromDisk, "the intermediate window must load the persisted workspace");
			AtomicReference<WorkspaceSetting> middle = new AtomicReference<>();
			HeadlessDocumentFixture.onEdt(() -> {
				DocumentFrame frame = fx.reopenFrame(intermediate, fromDisk);
				assertEquals(MenuActionConstants.ACTION_GANTT, frame.getTopViewId());
				assertNull(frame.taskUsageDetailView, "do not instantiate a saved usage view in this session");
				assertNull(frame.resourceUsageDetailView);
				assertNull(frame.taskUsageView);
				assertNull(frame.resourceUsageView);
				assertNull(frame.getEmbeddedCalendarDialog());
				middle.set(frame.createWorkspace(SavableToWorkspace.VIEW));
			});
			assertTrue(middleSession.saveWorkspace(middle.get()));

			Project reopened = readMpo(mpo);
			WorkspaceSetting afterResave = new CollaborationSession(reopened, mpo.toString(), "gridlines-user").loadWorkspace();
			assertNotNull(afterResave, "the final window must load the workspace from disk again");
			HeadlessDocumentFixture.onEdt(() -> {
				DocumentFrame frame = fx.reopenFrame(reopened, afterResave);
				UsageDetailView taskTop = frame.getTaskUsageDetailView();
				UsageDetailView taskSplit = frame.getTaskUsageView();
				UsageDetailView resourceSplit = frame.getResourceUsageView();
				frame.getGraphicManager().preferences = rowLinesPreference(false);
				UsageDetailView resourceTop = frame.getResourceUsageDetailView();
				assertFalse(taskTop.isSpreadsheetGridVisible(), "hidden task usage top view was lost");
				assertTrue(resourceTop.isSpreadsheetGridVisible(), "a pre-gridlines workspace still defaults to visible");
				assertTrue(taskSplit.isSpreadsheetGridVisible(), "the independent task usage split setting changed");
				assertFalse(resourceSplit.isSpreadsheetGridVisible(), "hidden resource usage split view was lost");
				CalendarViewSettings calendar = new CalendarViewSettings();
				WorkspaceSetting calendarWorkspace = (WorkspaceSetting) ((DocumentFrame.Workspace) afterResave)
						.getViews().get(MenuActionConstants.ACTION_CALENDAR_VIEW);
				assertNotNull(calendarWorkspace, "the dormant Calendar snapshot must still be in the reopened workspace");
				calendarProvider(reopened, calendar).restoreWorkspace(calendarWorkspace, SavableToWorkspace.VIEW);
				assertEquals(237, calendar.getRowHeight(), "the Calendar provider reads the retained snapshot");
				for (UsageDetailView view : List.of(taskTop, resourceTop, taskSplit, resourceSplit)) {
					assertEquals(view.isSpreadsheetGridVisible(), view.getSpreadSheet().isGridVisible(), view.getViewName());
				}
			});
		}
	}

	@Test
	void splitUsageGridlinesPopupTargetsOnlyTheContainingSheet() throws Exception {
		try (OwnedDocument fx = OwnedDocument.open("Usage")) {
			HeadlessDocumentFixture.onEdt(() -> {
				fx.manager.preferences = rowLinesPreference(true);
				fx.frame.getGanttView().setSpreadsheetGridVisible(true);
				fx.frame.activateView(MenuActionConstants.ACTION_TASK_USAGE);
				UsageDetailView task = (UsageDetailView) fx.frame.getActiveBottomView();
				JCheckBoxMenuItem taskGridlines = usageGridlinesItem(task);
				assertTrue(taskGridlines.isSelected());
				taskGridlines.doClick();
				assertFalse(task.getSpreadSheet().isGridVisible());
				assertTrue(fx.frame.getGanttView().getSpreadSheet().isGridVisible());

				fx.frame.activateView(MenuActionConstants.ACTION_RESOURCE_USAGE);
				UsageDetailView resource = (UsageDetailView) fx.frame.getActiveBottomView();
				JCheckBoxMenuItem resourceGridlines = usageGridlinesItem(resource);
				assertTrue(resourceGridlines.isSelected(), "task split changes must not affect the resource split");
				resourceGridlines.doClick();
				assertFalse(resource.getSpreadSheet().isGridVisible());
				assertFalse(task.getSpreadSheet().isGridVisible());
				assertTrue(fx.frame.getGanttView().getSpreadSheet().isGridVisible());

				ChartStyleCommands.applySheetGridVisibility(resource, true);
				assertTrue(usageGridlinesItem(resource).isSelected(), "popup follows subsequently restored view state");
			});
		}
	}

	private static GlobalPreferences rowLinesPreference(boolean visible) {
		return new GlobalPreferences() {
			@Override public boolean isShowRowLines() { return visible; }
		};
	}

	private static List<UsageDetailView> usageViews(DocumentFrame frame) {
		return List.of(frame.getTaskUsageDetailView(), frame.getResourceUsageDetailView(),
				frame.getTaskUsageView(), frame.getResourceUsageView());
	}

	private static WorkspaceSetting snapshotUsageWorkspace(OwnedDocument fx) throws Exception {
		AtomicReference<WorkspaceSetting> saved = new AtomicReference<>();
		HeadlessDocumentFixture.onEdt(() -> {
			List<UsageDetailView> views = usageViews(fx.frame);
			ChartStyleCommands.applySheetGridVisibility(views.get(0), false);
			ChartStyleCommands.applySheetGridVisibility(views.get(1), true);
			ChartStyleCommands.applySheetGridVisibility(views.get(2), true);
			ChartStyleCommands.applySheetGridVisibility(views.get(3), false);
			CalendarViewSettings calendar = new CalendarViewSettings();
			calendar.setRowHeight(237);
			// The actual Calendar uses the same adapter but creates a Swing dialog;
			// use its real state provider on a headless panel to exercise the snapshot.
			fx.frame.calendarView = calendarProvider(fx.project, calendar);
			DocumentFrame.Workspace workspace = (DocumentFrame.Workspace) fx.frame.createWorkspace(SavableToWorkspace.VIEW);
			UsageDetailView.Workspace old = (UsageDetailView.Workspace) workspace.getViews()
					.get(MenuActionConstants.ACTION_RESOURCE_USAGE_DETAIL);
			old.setGridLinesVisible(null); // the new field on a workspace produced before gridline persistence
			saved.set(workspace);
		});
		return saved.get();
	}

	private static DockableProjectToolView calendarProvider(Project project, CalendarViewSettings settings) {
		JPanel panel = new JPanel();
		panel.putClientProperty(ViewSettingsState.PROPERTY, settings);
		return new DockableProjectToolView(project, MenuActionConstants.ACTION_CALENDAR_VIEW, panel);
	}

	private static Project readMpo(Path mpo) throws Exception {
		try (var input = Files.newInputStream(mpo)) {
			return new MpoFileImporter().loadProject(input);
		}
	}

	/**
	 * Only this test's frames and workspaces belong to this fixture. The normal
	 * desktop-wide cleanup would delete extracted MPO files belonging to other
	 * documents in the same VM.
	 */
	@Test
	void wrapTextStylesUndoTargetsTheLiveFrameAfterAWorkspaceRebuild() throws Exception {
		try (OwnedDocument owner = OwnedDocument.open("wrap text style owner");
				OwnedDocument unrelated = OwnedDocument.open("unrelated")) {
			HeadlessDocumentFixture.onEdt(() -> {
				DocumentFrame old = owner.frame;
				var workspace = old.createWorkspace(SavableToWorkspace.VIEW);
				owner.manager.getFrameManager().removeFrame(old);
				owner.manager.cleanUpForWorkspaceRebuild();
				DocumentFrame reopened = owner.reopenFrame(owner.project, workspace);
				assertTrue(ChartStyleCommands.liveFramesForProject(owner.project).anyMatch(frame -> frame == reopened));
				assertFalse(ChartStyleCommands.liveFramesForProject(owner.project).anyMatch(frame -> frame == old || frame == unrelated.frame));
				assertTrue(ChartStyleCommands.liveFramesForProject(unrelated.project).anyMatch(frame -> frame == unrelated.frame));
			});
		}
	}

	private static final class OwnedDocument implements AutoCloseable {
		private final boolean previousNewLook = Environment.isNewLook();
		private record OwnedFrame(GraphicManager manager, Project model) {}

		private final List<OwnedFrame> frames = new ArrayList<>();
		private Project project;
		private GraphicManager manager;
		private DocumentFrame frame;

		static OwnedDocument open(String taskName) throws Exception {
			return open(taskName, null);
		}

		static OwnedDocument open(String taskName, GlobalPreferences preferences) throws Exception {
			OwnedDocument owner = new OwnedDocument();
			Environment.setNewLook(true);
			try {
				var undo = new DataFactoryUndoController();
				owner.project = Project.createProject(ResourcePool.createRourcePool("headless-fixture", undo), undo);
				owner.project.initialize(false, false);
				owner.project.createScriptedTask().setName(taskName);
				owner.project.recalculate();
				HeadlessDocumentFixture.onEdt(() -> {
					owner.frame = owner.openFrame(owner.project, preferences);
					owner.manager = owner.frames.getLast().manager();
					owner.frame.activateGanttView();
				});
				return owner;
			} catch (Exception | Error failure) {
				try {
					owner.close();
				} catch (Exception | Error cleanupFailure) {
					failure.addSuppressed(cleanupFailure);
				}
				throw failure;
			}
		}

		private DocumentFrame openFrame(Project model, GlobalPreferences preferences) {
			JPanel host = new JPanel();
			GraphicManager opened = new GraphicManager(host);
			// Register the owner before frame construction and activation.
			frames.add(new OwnedFrame(opened, model));
			if (preferences != null) opened.preferences = preferences;
			opened.setFrameManager(new DefaultFrameManager(host, new JPanel(), opened));
			return opened.addProjectFrame(model);
		}

		DocumentFrame reopenFrame(Project model, WorkspaceSetting workspace) {
			DocumentFrame reopened = openFrame(model, rowLinesPreference(true));
			reopened.restoreWorkspace(workspace, SavableToWorkspace.VIEW);
			return reopened;
		}

		@Override
		public void close() {
			try {
				// Normal EDT dispatch drains earlier queued frame activations before
				// disposing their views. All callers close from the JUnit thread.
				assertAll("release owned usage test windows", frames.reversed().stream()
						.<Executable>map(scope -> () -> HeadlessDocumentFixture.onEdt(() -> {
							GraphicManager owned = scope.manager();
							try {
								DocumentFrame document = owned.getFrameForProject(scope.model());
								if (document != null) owned.getFrameManager().removeFrame(document);
							} finally {
								// A Portfolio event can add another Project's view to this
								// manager. Dispose any such views without releasing its model.
								owned.cleanUpForWorkspaceRebuild();
							}
						})));
			} finally {
				Environment.setNewLook(previousNewLook);
			}
		}
	}

	private static JCheckBoxMenuItem usageGridlinesItem(UsageDetailView view) {
		var popup = view.getSpreadSheet().getPopup();
		assertNotNull(popup, "the split usage sheet must offer its own row popup");
		return Arrays.stream(popup.getComponents())
				.filter(component -> MenuActionConstants.ACTION_SHEET_GRIDLINES.equals(component.getName()))
				.map(JCheckBoxMenuItem.class::cast)
				.findFirst().orElseThrow(() -> new AssertionError("missing gridlines toggle on " + view.getViewName()));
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

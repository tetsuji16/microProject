/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.*;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.GraphicsEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.JComboBox;
import javax.swing.JComponent;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.configuration.ReportDefinition;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.ui.dialog.TeamPlannerDialogBox;
import com.microproject.ui.dialog.TeamPlannerViewSettings;
import com.microproject.ui.dialog.ViewSettingsState;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.report.ReportView;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.UiServices;
import com.microproject.workspace.SavableToWorkspace;

/** The portable MPO and the same-path local workspace have different ownership. */
class DeferredViewWorkspaceGuiAcceptanceTest {
    private record ReportValues(String report, String fields, float zoom) {}
    private record PlannerValues(TeamPlannerViewSettings.Timescale scale, boolean gridlines,
            boolean showUnassigned, int textLines) {}
    private static final PlannerValues FIRST = new PlannerValues(TeamPlannerViewSettings.Timescale.QUARTERS, false, true, 3);
    private static final PlannerValues SECOND = new PlannerValues(TeamPlannerViewSettings.Timescale.DAYS, true, false, 2);

    @Test
    void reportAndPlannerSettingsSurviveARealUnopenedSaveAndLaterEdits(@TempDir Path temp) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "a desktop is required");
        Path file = temp.resolve("deferred.mpo");
        var previousChooser = UiServices.getFileChooserProvider();
        try (GuiProjectWindow app = GuiProjectWindow.open(project())) {
            DocumentFrame original = onEdt(app.manager()::getCurrentFrame);
            Project originalModel = onEdt(original::getProject);
            ReportValues report = onEdt(() -> {
                ReportView view = showReport(original);
                choose(view, "Who Does What");
                view.zoomIn();
                view.zoomIn();
                ReportValues values = reportValues(view);
                assertEquals("Who Does What", values.report());
                assertEquals(1.21f, values.zoom(), 0.0001f);
                assertNotNull(values.fields());
                return values;
            });
            onEdt(() -> {
                var planner = showPlanner(original);
                setPlanner(planner, FIRST);
                assertEquals(FIRST, plannerValues(planner));
                original.activateGanttView();
                return null;
            });
            save(app, original, file, true, "First save");
            byte[] first = Files.readAllBytes(file);
            close(app, original.getProject());

            DocumentFrame hidden = open(app, file);
            assertNotSame(original, hidden, "fresh document frame");
            assertNotSame(originalModel, hidden.getProject(), "fresh model");
            onEdt(() -> {
                assertNull(hidden.reportView, "Report was not opened in this session");
                assertNull(hidden.teamPlannerView, "Team Planner was not opened in this session");
                assertNotNull(hidden.workspace.views.get(ACTION_REPORT), "initial save carried Report workspace");
                assertNotNull(hidden.workspace.views.get(ACTION_DELEGATE_TASKS), "initial save carried Planner workspace");
                return null;
            });
            save(app, hidden, file, false, "Hidden save");
            assertFalse(java.util.Arrays.equals(first, Files.readAllBytes(file)), "a real edit was saved to the archive");
            close(app, hidden.getProject());

            DocumentFrame reopened = open(app, file);
            onEdt(() -> {
                assertEquals("Hidden save", reopened.getProject().getName());
                assertAll("both actual saved tool settings",
                    () -> {
                        assertNotNull(reopened.workspace.views.get(ACTION_REPORT), "unopened re-save retained Report workspace");
                        assertEquals(report, reportValues(showReport(reopened)), "Report selection and zoom restored");
                    },
                    () -> {
                        assertNotNull(reopened.workspace.views.get(ACTION_DELEGATE_TASKS), "unopened re-save retained Planner workspace");
                        assertEquals(FIRST, plannerValues(showPlanner(reopened)), "Team Planner flags and timescale restored");
                    });
                return null;
            });
            ReportValues edited = onEdt(() -> {
                ReportView view = showReport(reopened);
                choose(view, "Task Information");
                view.zoomOut();
                ReportValues values = reportValues(view);
                assertEquals("Task Information", values.report());
                assertEquals(1.1f, values.zoom(), 0.0001f);
                var planner = showPlanner(reopened);
                setPlanner(planner, SECOND);
                assertEquals(SECOND, plannerValues(planner));
                reopened.activateGanttView();
                return values;
            });
            save(app, reopened, file, false, "Edited save");
            close(app, reopened.getProject());

            DocumentFrame changed = open(app, file);
            onEdt(() -> {
                assertEquals("Edited save", changed.getProject().getName());
                assertEquals(edited, reportValues(showReport(changed)), "opened edited report overrides prior state");
                assertEquals(SECOND, plannerValues(showPlanner(changed)), "opened edited planner overrides prior state");
                return null;
            });
            close(app, changed.getProject());

            Path portable = Files.copy(file, temp.resolve("portable.mpo"));
            DocumentFrame another = open(app, portable);
            onEdt(() -> {
                assertEquals(TeamPlannerViewSettings.DEFAULT_TIMESCALE, showPlanner(another).getTimescale(),
                    "per-user path-specific Planner preferences are not smuggled into MPO");
                return null;
            });
            close(app, another.getProject());
        } finally { UiServices.setFileChooserProvider(previousChooser); }
    }

    @Test
    void selectedReportRestoresImmediatelyAfterItsFirstSave(@TempDir Path temp) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "a desktop is required");
        Path file = temp.resolve("first-report.mpo");
        var previousChooser = UiServices.getFileChooserProvider();
        try (GuiProjectWindow app = GuiProjectWindow.open(project())) {
            DocumentFrame original = onEdt(app.manager()::getCurrentFrame);
            ReportValues expected = onEdt(() -> {
                ReportView view = showReport(original);
                choose(view, "Who Does What");
                view.zoomIn();
                ReportValues values = reportValues(view);
                assertEquals("Who Does What", values.report());
                assertEquals(1.1f, values.zoom(), 0.0001f);
                original.activateGanttView();
                return values;
            });
            save(app, original, file, true, "Initial report");
            close(app, original.getProject());
            DocumentFrame fresh = open(app, file);
            onEdt(() -> {
                assertNotNull(fresh.workspace.views.get(ACTION_REPORT), "Report workspace was really saved");
                assertNull(fresh.reportView, "the Report was lazy until asked for");
                assertEquals(expected, reportValues(showReport(fresh)),
                    "the canonical report key is independent of the localized projection name");
                return null;
            });
            close(app, fresh.getProject());
        } finally { UiServices.setFileChooserProvider(previousChooser); }
    }

    @Test
    void ccpmNetworkWorkspaceIsAnEmptyPresentationReceiptSeparateFromProjectSettings(@TempDir Path temp) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "a desktop is required");
        Path file = temp.resolve("ccpm-workspace.mpo");
        var previousChooser = UiServices.getFileChooserProvider();
        try (GuiProjectWindow app = GuiProjectWindow.open(project())) {
            DocumentFrame original = onEdt(app.manager()::getCurrentFrame);
            onEdt(() -> {
                var settings = new CriticalChainService().settings(original.getProject());
                settings.setEnabled(true);
                settings.setBufferFraction(0.4d);
                assertTrue(original.activateView(ACTION_CCPM_NETWORK));
                var view = original.getCriticalChainNetworkView();
                var content = assertInstanceOf(JComponent.class, view.getComponent(0));
                assertNull(content.getClientProperty(ViewSettingsState.PROPERTY),
                    "current CCPM network does not expose persisted display settings");
                assertNotNull(((DocumentFrame.Workspace) original.createWorkspace(SavableToWorkspace.VIEW)).views.get(ACTION_CCPM_NETWORK),
                    "an actual empty network view workspace exists after visiting it");
                original.activateGanttView();
                return null;
            });
            save(app, original, file, true, "First CCPM");
            close(app, original.getProject());
            DocumentFrame hidden = open(app, file);
            onEdt(() -> {
                assertNull(hidden.criticalChainNetworkView);
                assertNotNull(hidden.workspace.views.get(ACTION_CCPM_NETWORK));
                assertCcpmModel(hidden);
                return null;
            });
            save(app, hidden, file, false, "Hidden CCPM");
            close(app, hidden.getProject());
            DocumentFrame fresh = open(app, file);
            onEdt(() -> {
                assertCcpmModel(fresh);
                assertNull(fresh.criticalChainNetworkView);
                assertNotNull(fresh.workspace.views.get(ACTION_CCPM_NETWORK), "the deferred empty receipt is retained");
                assertTrue(fresh.activateView(ACTION_CCPM_NETWORK));
                assertNull(assertInstanceOf(JComponent.class, fresh.getCriticalChainNetworkView().getComponent(0))
                    .getClientProperty(ViewSettingsState.PROPERTY));
                return null;
            });
            close(app, fresh.getProject());
        } finally { UiServices.setFileChooserProvider(previousChooser); }
    }

    @Test
    void reportFilterStateSurvivesTheSameOwnersUnopenedSave(@TempDir Path temp) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "a desktop is required");
        Path file = temp.resolve("report-filter.mpo");
        var previousChooser = UiServices.getFileChooserProvider();
        try (GuiProjectWindow app = GuiProjectWindow.open(project())) {
            DocumentFrame original = onEdt(app.manager()::getCurrentFrame);
            String[] expected = onEdt(() -> {
                configureReportFilter(original);
                original.activateGanttView();
                var ws = (DocumentFrame.Workspace) original.createWorkspace(SavableToWorkspace.VIEW);
                String[] state = ws.viewFilters.get(ACTION_REPORT);
                assertNotNull(state, "the real Report filter was captured");
                assertEquals("Filter.IncompleteTasks", state[2]);
                return state.clone();
            });
            save(app, original, file, true, "Original filter");
            close(app, original.getProject());
            DocumentFrame hidden = open(app, file);
            onEdt(() -> {
                assertNull(hidden.reportView);
                assertArrayEquals(expected, hidden.workspace.viewFilters.get(ACTION_REPORT), "same-owner pre-save filter receipt");
                return null;
            });
            save(app, hidden, file, false, "Hidden filter save");
            close(app, hidden.getProject());
            DocumentFrame fresh = open(app, file);
            onEdt(() -> {
                assertArrayEquals(expected, fresh.workspace.viewFilters.get(ACTION_REPORT), "same-owner deferred receipt");
                var view = showReport(fresh);
                assertEquals("Task Information", reportValues(view).report());
                var liveCache = assertInstanceOf(com.microproject.ui.view.model.cache.ViewNodeModelCache.class, view.getCache());
                System.out.println("#4306 post-activation outer=" + fresh.workspace.projectId + " current="
                    + fresh.getProject().getUniqueId() + " view=" + view.getViewName()
                    + " stored=" + java.util.Arrays.toString(fresh.workspace.viewFilters.get(ACTION_REPORT))
                    + " live=" + java.util.Arrays.toString(liveCache.captureUserFilterState()));
                assertEquals("Filter.IncompleteTasks", reportFilterId(view), "actual restored owner-scoped Report filter");
                return null;
            });
            close(app, fresh.getProject());
        } finally { UiServices.setFileChooserProvider(previousChooser); }
    }

    @Test
    void foreignReportFilterCannotBeAdoptedBySavingAnUnopenedView(@TempDir Path temp) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "a desktop is required");
        Path sourceFile = temp.resolve("source.mpo");
        Path destinationFile = temp.resolve("destination.mpo");
        var previousChooser = UiServices.getFileChooserProvider();
        try (GuiProjectWindow app = GuiProjectWindow.open(project())) {
            DocumentFrame source = onEdt(app.manager()::getCurrentFrame);
            DocumentFrame.Workspace foreign = onEdt(() -> {
                configureReportFilter(source);
                source.activateGanttView();
                var ws = (DocumentFrame.Workspace) source.createWorkspace(SavableToWorkspace.VIEW);
                assertNotNull(ws.viewFilters.get(ACTION_REPORT));
                assertEquals("Filter.IncompleteTasks", ws.viewFilters.get(ACTION_REPORT)[2]);
                return ws;
            });
            String[] sourceFilter = foreign.viewFilters.get(ACTION_REPORT).clone();
            save(app, source, sourceFile, true, "Foreign source");
            close(app, source.getProject());

            Project destination = onEdt(DeferredViewWorkspaceGuiAcceptanceTest::project);
            GuiAcceptanceSupport.await(() -> onEdt(() -> app.manager().getFrameForProject(destination) != null
                && app.manager().getCurrentFrame() == app.manager().getFrameForProject(destination)), "destination frame did not open");
            DocumentFrame receiver = onEdt(app.manager()::getCurrentFrame);
            onEdt(() -> {
                assertNotEquals(foreign.projectId, destination.getUniqueId());
                receiver.restoreWorkspace(foreign, SavableToWorkspace.VIEW);
                assertNull(receiver.reportView, "foreign layout has not instantiated Report");
                assertArrayEquals(sourceFilter, foreign.viewFilters.get(ACTION_REPORT), "source receipt not mutated");
                return null;
            });
            save(app, receiver, destinationFile, true, "Foreign receiver");
            close(app, destination);
            DocumentFrame fresh = open(app, destinationFile);
            onEdt(() -> {
                var view = showReport(fresh);
                assertNotEquals("Filter.IncompleteTasks", reportFilterId(view),
                    "foreign filter cannot be adopted when the outer workspace is re-saved for another owner");
                return null;
            });
            close(app, fresh.getProject());
            assertArrayEquals(sourceFilter, foreign.viewFilters.get(ACTION_REPORT));
        } finally { UiServices.setFileChooserProvider(previousChooser); }
    }

    private static void configureReportFilter(DocumentFrame owner) {
        var view = showReport(owner);
        choose(view, "Task Information");
        var cache = assertInstanceOf(com.microproject.ui.view.model.cache.ViewNodeModelCache.class, view.getCache());
        assertTrue(cache.getViewTransformer().restoreUserFilterState(new String[] {"Filter.IncompleteTasks"}),
            "the Report supports the real configured filter");
        assertEquals("Filter.IncompleteTasks", reportFilterId(view));
    }

    private static String reportFilterId(ReportView view) {
        var cache = assertInstanceOf(com.microproject.ui.view.model.cache.ViewNodeModelCache.class, view.getCache());
        return cache.getViewTransformer().getUserFilterId();
    }

    private static void assertCcpmModel(DocumentFrame owner) {
        var settings = new CriticalChainService().findSettings(owner.getProject());
        assertNotNull(settings, "explicit project settings survive the portable file");
        assertTrue(settings.isEnabled());
        assertEquals(0.4d, settings.getBufferFraction());
    }

    private static Project project() {
        var undo = new DataFactoryUndoController();
        Project p = Project.createProject(ResourcePool.createRourcePool("Workspace", undo), undo);
        p.initialize(false, false);
        p.setName("Initial");
        var task = p.createScriptedTask();
        task.setName("Prepare report");
        var resource = p.getResourcePool().newResourceInstance();
        resource.setName("Engineer");
        AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, p);
        p.recalculate();
        ProjectFactory.getInstance().addProject(p, false, false);
        return p;
    }

    private static ReportView showReport(DocumentFrame frame) {
        assertTrue(frame.activateView(ACTION_REPORT));
        ReportView view = assertInstanceOf(ReportView.class, frame.getActiveTopView());
        assertNotNull(view.getPrintable());
        return view;
    }

    private static void choose(ReportView view, String name) {
        var selector = UiComponentWalker.flatten(view).stream().filter(JComboBox.class::isInstance)
            .map(JComboBox.class::cast).filter(box -> "reportChoice".equals(box.getName())).findFirst().orElseThrow();
        for (int i = 0; i < selector.getItemCount(); i++) {
            if (selector.getItemAt(i) instanceof ReportDefinition def && name.equals(def.getName())) {
                selector.setSelectedIndex(i);
                assertSame(def, selector.getSelectedItem());
                assertNotNull(view.getPrintable());
                assertEquals(def.getDisplayName(), view.getPrintable().model().title());
                return;
            }
        }
        fail("missing report: " + name);
    }

    private static ReportValues reportValues(ReportView view) {
        var ws = assertInstanceOf(ReportView.Workspace.class, view.createWorkspace(SavableToWorkspace.VIEW));
        assertNotNull(ws.getZoomRatio(), "actual report preview zoom");
        return new ReportValues(ws.getReportName(), ws.getFieldArrayName(), ws.getZoomRatio());
    }

    private static TeamPlannerDialogBox showPlanner(DocumentFrame frame) {
        assertTrue(frame.activateView(ACTION_DELEGATE_TASKS));
        return assertInstanceOf(TeamPlannerDialogBox.class, frame.getGraphicManager().getActiveTeamPlannerDialog());
    }

    private static void setPlanner(TeamPlannerDialogBox planner, PlannerValues expected) {
        planner.setTimescale(expected.scale());
        planner.getSettings().setGridlines(expected.gridlines());
        planner.getSettings().setShowUnassigned(expected.showUnassigned());
        planner.getSettings().setTextLines(expected.textLines());
        planner.settingsChanged();
    }

    private static PlannerValues plannerValues(TeamPlannerDialogBox planner) {
        return new PlannerValues(planner.getTimescale(), planner.getSettings().isGridlines(),
            planner.getSettings().isShowUnassigned(), planner.getSettings().getTextLines());
    }

    private static void save(GuiProjectWindow app, DocumentFrame owner, Path file, boolean saveAs, String name) throws Exception {
        UiServices.setFileChooserProvider((save, selected, parent) -> save ? file.toString() : null);
        onEdt(() -> {
            assertSame(owner, app.manager().getCurrentFrame());
            owner.getProject().setName(name);
            owner.getProject().setDirty(true);
            app.manager().saveLocalProject(saveAs);
            return null;
        });
        GuiAcceptanceSupport.await(() -> Files.isRegularFile(file) && onEdt(() ->
            !owner.getProject().isDirty() && !app.manager().getJobQueue().hasExecutingJobs()),
            "native save did not finish: " + name);
    }

    private static DocumentFrame open(GuiProjectWindow app, Path target) throws Exception {
        var manager = app.manager();
        onEdt(() -> { manager.openLocalProjectsSequentially(new String[] { target.toString() }); return null; });
        GuiAcceptanceSupport.await(() -> onEdt(() -> manager.findFrameForProjectFile(target.toString()) != null
            && manager.findFrameForProjectFile(target.toString()) == manager.getCurrentFrame()
            && !manager.getJobQueue().hasExecutingJobs()), "native file did not reopen: " + target);
        return onEdt(() -> manager.findFrameForProjectFile(target.toString()));
    }
    private static void close(GuiProjectWindow app, Project project) throws Exception {
        onEdt(() -> { app.manager().closeProject(project); return null; });
        GuiAcceptanceSupport.await(() -> onEdt(() -> app.manager().getFrameForProject(project) == null
            && !app.manager().getJobQueue().hasExecutingJobs()), "native file did not close");
    }
}

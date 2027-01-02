/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.job.JobQueue;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.session.SessionFactory;
import com.microproject.ui.frame.workspace.DefaultFrameManager;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiDispatcher;
import com.microproject.workspace.SavableToWorkspace;

/** Registered-owner restoration and missing-entry policy through the real frame-manager route.
 * Pending New admission is exercised separately by WarmPendingNewWorkspaceTest, not by a fake file loader. */
class WorkspaceRestoreTest {
    private final List<Project> loaded = new ArrayList<>();
    private final JobQueue previousQueue = SessionFactory.getInstance().getJobQueue();
    private final boolean previousClient = Environment.isClientSide();
    private Field factoryField, dispatcherField;
    private Object previousFactory, previousDispatcher;
    private static final long MISSING = 987654321L;

    @BeforeEach void isolatePortfolio() throws Exception {
        factoryField = ProjectFactory.class.getDeclaredField("projectFactory");
        factoryField.setAccessible(true);
        previousFactory = factoryField.get(null);
        factoryField.set(null, ProjectFactory.createInstance());
        dispatcherField = UiDispatch.class.getDeclaredField("dispatcher");
        dispatcherField.setAccessible(true);
        previousDispatcher = dispatcherField.get(null);
        UiDispatch.setDispatcher(new SwingUiDispatcher());
        Environment.setClientSide(true);
    }

    @AfterEach void closeLoaded() throws Exception {
        try {
            // These projects belong to an isolated portfolio, not to any other test's global queue.
            // Their frame fixtures have already closed; no background close job can outlive the test.
            HeadlessDocumentFixture.onEdt(() -> loaded.forEach(Project::dispose));
            HeadlessDocumentFixture.onEdt(() -> {});
        } finally {
            SessionFactory.getInstance().setJobQueue(previousQueue);
            UiDispatch.setDispatcher((UiDispatcher) previousDispatcher);
            factoryField.set(null, previousFactory);
            Environment.setClientSide(previousClient);
        }
    }

    private void register(Project project) {
        project.setLocal(true);
        ProjectFactory.getInstance().addProject(project, false, false);
        loaded.add(project);
        assertSame(project, ProjectFactory.getInstance().findFromId(project.getUniqueId()));
    }

    private Project secondProject() {
        var undo = new DataFactoryUndoController();
        Project project = Project.createProject(ResourcePool.createRourcePool("stored", undo), undo);
        project.initialize(false, false);
        project.setName("stored");
        project.createScriptedTask().setName("stored task");
        register(project);
        return project;
    }

    @Test
    void registeredDocumentsKeepTheirFramesViewsAndSelectedOwner() throws Exception {
        try (HeadlessDocumentFixture fixture = new HeadlessDocumentFixture("Task A")) {
            SessionFactory.getInstance().setJobQueue(fixture.manager.getJobQueue());
            HeadlessDocumentFixture.onEdt(() -> {
                register(fixture.project);
                Project stored = secondProject();
                DocumentFrame second = fixture.manager.getFrameForProject(stored);
                second.activateView(MenuActionConstants.ACTION_RESOURCES);
                String firstView = viewState(fixture.frame);
                String secondView = viewState(second);
                long firstId = fixture.project.getUniqueId();
                long secondId = stored.getUniqueId();
                List<?> frames = fixture.manager.getFrameManager().getAllFrames();
                assertEquals(2, frames.size());
                assertSame(fixture.frame, frames.get(0));
                assertSame(second, frames.get(1));

                restore(fixture, 1, firstId, secondId);
                assertEquals(frames, fixture.manager.getFrameManager().getAllFrames());
                assertSame(fixture.project, fixture.frame.getProject());
                assertSame(stored, second.getProject());
                assertEquals(firstView, viewState(fixture.frame));
                assertEquals(secondView, viewState(second));
                assertSame(second, selection(fixture));
                assertSame(second, fixture.manager.getCurrentFrame());

                restore(fixture, 0, firstId, secondId);
                assertEquals(frames, fixture.manager.getFrameManager().getAllFrames());
                assertSame(fixture.frame, selection(fixture));
                assertSame(fixture.frame, fixture.manager.getCurrentFrame());
                assertEquals(firstView, viewState(fixture.frame));
                assertEquals(secondView, viewState(second));
            });
        }
    }

    /** Saving a document whose Timeline was not opened must not drop the formats of its items (#4226). */
    @Test
    void timelineSettingsSurviveASessionThatNeverOpensTheTimeline() throws Exception {
        try (HeadlessDocumentFixture fixture = new HeadlessDocumentFixture("Task A")) {
            HeadlessDocumentFixture.onEdt(() -> {
                var settings = new com.microproject.ui.dialog.TimelineViewSettings();
                settings.restoreSettings("item." + fixture.task(0).getUniqueId() + ".bold=true\n");
                settings.setCallout(fixture.task(0).getUniqueId(), true);
                JPanel panel = new JPanel();
                panel.putClientProperty(com.microproject.ui.dialog.ViewSettingsState.PROPERTY, settings);
                fixture.frame.timelineView = new com.microproject.ui.view.views.DockableProjectToolView(
                    fixture.project, MenuActionConstants.ACTION_TIMELINE, panel);
                var saved = (DocumentFrame.Workspace) fixture.frame.createWorkspace(SavableToWorkspace.VIEW);
                assertNotNull(saved.views.get(MenuActionConstants.ACTION_TIMELINE));
                fixture.frame.timelineView = null;

                fixture.frame.restoreWorkspace(saved, SavableToWorkspace.VIEW);
                assertNull(fixture.frame.timelineView, "a hidden Timeline is not built");
                var next = (DocumentFrame.Workspace) fixture.frame.createWorkspace(SavableToWorkspace.VIEW);
                assertSame(saved.views.get(MenuActionConstants.ACTION_TIMELINE), next.views.get(MenuActionConstants.ACTION_TIMELINE));
            });
        }
    }

    @Test
    void missingEntriesAreSkippedWithoutSelectingAnUnrelatedOwner() throws Exception {
        try (HeadlessDocumentFixture fixture = new HeadlessDocumentFixture("Task A")) {
            SessionFactory.getInstance().setJobQueue(fixture.manager.getJobQueue());
            HeadlessDocumentFixture.onEdt(() -> {
                register(fixture.project);
                Project stored = secondProject();
                long firstId = fixture.project.getUniqueId();
                long secondId = stored.getUniqueId();
                assertNull(ProjectFactory.getInstance().findFromId(MISSING));
                assertNull(ProjectFactory.getInstance().findFromId(MISSING + 1));
                List<?> frames = fixture.manager.getFrameManager().getAllFrames();
                Object second = frames.get(1);
                restore(fixture, 2, MISSING, firstId, secondId);
                assertEquals(frames, fixture.manager.getFrameManager().getAllFrames());
                assertSame(second, selection(fixture));
                assertSame(second, fixture.manager.getCurrentFrame());

                restore(fixture, 0, MISSING, firstId, secondId);
                assertSame(fixture.frame, selection(fixture), "first document failed");
                assertSame(fixture.frame, fixture.manager.getCurrentFrame());

                restore(fixture, 1, firstId, MISSING, secondId);
                assertSame(fixture.frame, selection(fixture), "middle document failed");
                assertSame(fixture.frame, fixture.manager.getCurrentFrame());

                // Reapplying an all-missing snapshot does not remove already open frames.
                var empty = workspace(fixture, 0, MISSING, MISSING + 1);
                fixture.manager.getFrameManager().restoreWorkspace(empty, SavableToWorkspace.VIEW);
                assertNull(selection(fixture), "every restored document failed");
                assertEquals(frames, fixture.manager.getFrameManager().getAllFrames());
                assertNull(ProjectFactory.getInstance().findFromId(MISSING));
                assertNull(ProjectFactory.getInstance().findFromId(MISSING + 1));

                // The ordinary warm destination initially has no frames.
                JPanel host = new JPanel();
                GraphicManager fresh = new GraphicManager(host);
                try {
                    fresh.setFrameManager(new DefaultFrameManager(host, new JPanel(), fresh));
                    fresh.getFrameManager().restoreWorkspace(empty, SavableToWorkspace.VIEW);
                    assertTrue(fresh.getFrameManager().getAllFrames().isEmpty());
                    assertNull(fresh.getCurrentFrame());
                } finally {
                    fresh.cleanUpForWorkspaceRebuild();
                }
            });
        }
    }

    private static String viewState(DocumentFrame frame) {
        var workspace = (DocumentFrame.Workspace) frame.createWorkspace(SavableToWorkspace.VIEW);
        return workspace.getTopViewName() + "/" + workspace.getBottomViewName() + "/" + workspace.isTimelineVisible();
    }

    private static Object selection(HeadlessDocumentFixture fixture) {
        return ((JComboBox<?>) ((DefaultFrameManager) fixture.manager.getFrameManager()).getProjectComboPanel()
            .getComponent(0)).getSelectedItem();
    }

    private static DefaultFrameManager.FrameWorkspace workspace(HeadlessDocumentFixture fixture, int selected, long... ids) {
        var frames = (DefaultFrameManager) fixture.manager.getFrameManager();
        var workspace = (DefaultFrameManager.FrameWorkspace) frames.createWorkspace(SavableToWorkspace.VIEW);
        workspace.getList().clear();
        for (long id : ids) {
            var project = ProjectFactory.getInstance().findFromId(id);
            var frame = project == null ? fixture.frame : fixture.manager.getFrameForProject(project);
            var document = (DocumentFrame.Workspace) frame.createWorkspace(SavableToWorkspace.VIEW);
            document.projectId = id;
            workspace.getList().add(document);
        }
        workspace.setSelectedIndex(selected);
        return workspace;
    }

    private static void restore(HeadlessDocumentFixture fixture, int selected, long... ids) {
        fixture.manager.getFrameManager().restoreWorkspace(workspace(fixture, selected, ids), SavableToWorkspace.VIEW);
    }
}

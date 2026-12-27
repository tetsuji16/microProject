/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JPanel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

/** A genuine New command can show an unsaved owner before its admitted Swing registration runs. */
class WarmPendingNewWorkspaceTest {
    private final List<GraphicManager> managers = new ArrayList<>();
    private final List<Project> owned = new ArrayList<>();
    private final boolean priorClient = Environment.isClientSide();
    private final boolean priorLook = Environment.isNewLook();
    private final com.microproject.job.JobQueue priorQueue = SessionFactory.getInstance().getJobQueue();
    private Field factoryField, dispatcherField;
    private Object priorFactory, priorDispatcher;

    @BeforeEach void isolate() throws Exception {
        factoryField = ProjectFactory.class.getDeclaredField("projectFactory");
        factoryField.setAccessible(true);
        priorFactory = factoryField.get(null);
        factoryField.set(null, ProjectFactory.createInstance());
        dispatcherField = UiDispatch.class.getDeclaredField("dispatcher");
        dispatcherField.setAccessible(true);
        priorDispatcher = dispatcherField.get(null);
        UiDispatch.setDispatcher(new SwingUiDispatcher());
        Environment.setClientSide(true);
        Environment.setNewLook(true);
    }

    @AfterEach void cleanup() throws Exception {
        try {
            HeadlessDocumentFixture.onEdt(() -> {
                for (GraphicManager manager : managers)
                    if (manager.getFrameManager() != null) manager.cleanUpForWorkspaceRebuild();
                WorkspaceTransferStore.clear();
                for (Project project : owned) project.dispose();
            });
            HeadlessDocumentFixture.onEdt(() -> {});
        } finally {
            WorkspaceTransferStore.clear();
            SessionFactory.getInstance().setJobQueue(priorQueue);
            UiDispatch.setDispatcher((UiDispatcher) priorDispatcher);
            factoryField.set(null, priorFactory);
            Environment.setClientSide(priorClient);
            Environment.setNewLook(priorLook);
        }
    }

    private GraphicManager manager() {
        JPanel host = new JPanel();
        GraphicManager manager = new GraphicManager(host);
        managers.add(manager);
        SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
        manager.setFrameManager(new DefaultFrameManager(host, new JPanel(), manager));
        return manager;
    }

    private Project registered(String name) {
        var undo = new DataFactoryUndoController();
        Project owner = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
        owner.initialize(false, false);
        owner.setLocal(true);
        owner.setName(name);
        owner.createScriptedTask().setName("existing task");
        ProjectFactory.getInstance().addProject(owner, false, false);
        owned.add(owner);
        return owner;
    }

    private Project pendingNew(GraphicManager old) {
        assertTrue(old.doNewProjectNoDialog(null));
        Project pending = old.getCurrentFrame().getProject();
        assertNull(pending.getFileName());
        assertNull(ProjectFactory.getInstance().findFromId(pending.getUniqueId()),
            "same EDT turn holds the pending Swing registration until the warm handoff cancels the old queue");
        assertNotNull(old.getFrameForProject(pending));
        owned.add(pending);
        return pending;
    }

    /** Same EDT turn as StartupFactory.rebuild, excluding only native frame creation. */
    private GraphicManager rebuild(GraphicManager old) {
        old.encodeWorkspace();
        old.cleanUpForWorkspaceRebuild();
        GraphicManager next = manager();
        var workspace = next.decodeWorkspace();
        assertNotNull(workspace);
        next.restoreWorkspace(workspace, SavableToWorkspace.VIEW);
        WorkspaceTransferStore.clear();
        return next;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void unsavedPendingNewRetainsExactModelViewAndSelection(boolean besideExisting) throws Exception {
        HeadlessDocumentFixture.onEdt(() -> {
            GraphicManager old = manager();
            Project initial = besideExisting ? registered("Existing owner") : null;
            Project pending = pendingNew(old);
            var draft = pending.createScriptedTask();
            draft.setName("Unsaved draft");
            pending.setGroupDirty(true);
            old.getCurrentFrame().activateView(MenuActionConstants.ACTION_RESOURCES);
            assertTrue(old.getCurrentFrame().getActiveTopView().showsResources());
            assertEquals(besideExisting ? 2 : 1, old.getOpenDocumentFrames().size());
            GraphicManager next = rebuild(old);
            assertSame(pending, ProjectFactory.getInstance().findFromId(pending.getUniqueId()));
            assertSame(pending, next.getCurrentFrame().getProject());
            assertTrue(next.getCurrentFrame().getActiveTopView().showsResources());
            assertTrue(pending.getTaskList().stream().anyMatch(t -> t == draft));
            assertEquals("Unsaved draft", draft.getName());
            assertNull(pending.getFileName());
            assertTrue(pending.needsSaving());
            assertEquals(besideExisting ? 2 : 1, next.getOpenDocumentFrames().size());
            if (initial != null) assertSame(initial, next.getOpenDocumentFrames().getFirst().getProject());
            assertSame(pending, next.getOpenDocumentFrames().getLast().getProject());
        });
    }

    @Test void aSecondDecodedSnapshotCannotResurrectTheDetachedPendingOwner() throws Exception {
        HeadlessDocumentFixture.onEdt(() -> {
            GraphicManager old = manager();
            Project initial = registered("Existing owner");
            Project pending = pendingNew(old);
            pending.createScriptedTask().setName("Unsaved task");
            old.encodeWorkspace();
            old.cleanUpForWorkspaceRebuild();
            GraphicManager next = manager();
            GraphicManager.Workspace first = next.decodeWorkspace();
            GraphicManager.Workspace duplicate = next.decodeWorkspace();
            assertNotSame(first, duplicate);
            next.restoreWorkspace(first, SavableToWorkspace.VIEW);
            assertSame(pending, next.getCurrentFrame().getProject());
            assertEquals(2, next.getOpenDocumentFrames().size());

            // The accepted-close path removes this exact owner before publishing its
            // delete event. Exercise that boundary directly; asynchronous consent/save
            // and disk cleanup are independent of the one-shot workspace receipt.
            var portfolio = ProjectFactory.getInstance().getPortfolio();
            var node = portfolio.getNodeModel().search(pending);
            assertNotNull(node);
            assertSame(pending, node.getImpl());
            portfolio.getNodeModel().remove(node, com.microproject.node.model.NodeModel.SILENT);
            portfolio.getObjectEventManager().fireDeleteEvent(portfolio, pending);
            assertNull(ProjectFactory.getInstance().findFromId(pending.getUniqueId()));
            assertNull(next.getFrameForProject(pending));
            next.restoreWorkspace(duplicate, SavableToWorkspace.VIEW);
            assertNull(ProjectFactory.getInstance().findFromId(pending.getUniqueId()));
            assertNull(next.getFrameForProject(pending));
            assertEquals(1, next.getOpenDocumentFrames().size());
            assertSame(initial, next.getCurrentFrame().getProject());

            // A new registered model can later use the detached ID. Neither previously
            // decoded snapshot may treat it as the owner of the former unsaved document.
            next.cleanUpForWorkspaceRebuild();
            var undo = new DataFactoryUndoController();
            Project replacement = Project.createProject(ResourcePool.createRourcePool("Replacement", undo), undo);
            replacement.initialize(false, false);
            replacement.setName("Replacement");
            replacement.setUniqueId(pending.getUniqueId());
            owned.add(replacement);
            ProjectFactory.getInstance().addProject(replacement, false, false);
            GraphicManager replayDestination = manager();
            assertNull(replayDestination.getFrameForProject(replacement));
            for (var replay : List.of(duplicate, first)) {
                replayDestination.restoreWorkspace(replay, SavableToWorkspace.VIEW);
                assertSame(replacement, ProjectFactory.getInstance().findFromId(pending.getUniqueId()));
                assertNull(replayDestination.getFrameForProject(replacement));
                assertNull(replayDestination.getFrameForProject(pending));
                assertEquals(1, replayDestination.getOpenDocumentFrames().size());
                assertSame(initial, replayDestination.getCurrentFrame().getProject());
            }
            WorkspaceTransferStore.clear();
        });
    }

    @Test void aDifferentRegisteredOwnerWithTheCapturedIdIsNeverSubstituted() throws Exception {
        HeadlessDocumentFixture.onEdt(() -> {
            GraphicManager old = manager();
            Project initial = registered("Existing owner");
            Project pending = pendingNew(old);
            pending.createScriptedTask().setName("Pending task");
            long id = pending.getUniqueId();
            old.encodeWorkspace();
            old.cleanUpForWorkspaceRebuild();
            var undo = new DataFactoryUndoController();
            Project foreign = Project.createProject(ResourcePool.createRourcePool("Foreign", undo), undo);
            foreign.initialize(false, false);
            foreign.setName("Foreign");
            foreign.setUniqueId(id);
            owned.add(foreign);
            ProjectFactory.getInstance().addProject(foreign, false, false);
            GraphicManager next = manager();
            GraphicManager.Workspace first = next.decodeWorkspace();
            GraphicManager.Workspace duplicate = next.decodeWorkspace();
            assertNotSame(first, duplicate);
            next.restoreWorkspace(first, SavableToWorkspace.VIEW);
            assertSame(foreign, ProjectFactory.getInstance().findFromId(id));
            assertSame(initial, next.getCurrentFrame().getProject());
            assertNull(next.getFrameForProject(foreign));
            assertNull(next.getFrameForProject(pending));
            assertEquals(1, next.getOpenDocumentFrames().size());
            // Even after the receipt has been rejected, its ID is not authority for a bare-ID lookup.
            for (var replay : List.of(duplicate, first)) {
                next.restoreWorkspace(replay, SavableToWorkspace.VIEW);
                assertSame(foreign, ProjectFactory.getInstance().findFromId(id));
                assertSame(initial, next.getCurrentFrame().getProject());
                assertNull(next.getFrameForProject(foreign));
                assertNull(next.getFrameForProject(pending));
                assertEquals(1, next.getOpenDocumentFrames().size());
            }
            WorkspaceTransferStore.clear();
        });
    }
}

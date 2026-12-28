/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import javax.swing.JPanel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourceLevelingService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.session.SessionFactory;
import com.microproject.ui.frame.workspace.DefaultFrameManager;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

@Isolated("headless document factory and process-wide Swing error capture")
class DirectSharedPoolCloseTest {
    private static final long DAY = 8L * 3_600_000;
    @TempDir Path folder;

    @Test
    void acceptedDirectCloseRetiresVisibleLoadWithoutDeletingSavedTaskOrLiveHistory() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            assertEquals(2 * DAY, fixture.resource.getWork(null));
            assertEquals(2, fixture.rows().size());
            assertTrue(fixture.rows().stream().anyMatch(row -> row == fixture.firstAssignment));
            assertTrue(fixture.rows().stream().anyMatch(row -> row == fixture.secondAssignment));
            assertTrue(fixture.plan().affectedTasks().stream().anyMatch(task -> task == fixture.firstTask),
                "higher-priority live task makes the overlapping first booking the leveling candidate");
            byte[] saved = Files.readAllBytes(fixture.firstFile);
            boolean dirty = fixture.second.isGroupDirty();
            long revision = fixture.second.getMutationState().revision();
            var undo = fixture.second.getUndoController();
            assertTrue(undo.canUndo());
            long liveStart = fixture.secondTask.getStart(), liveEnd = fixture.secondTask.getEnd();

            fixture.close(fixture.first);
            assertArrayEquals(saved, Files.readAllBytes(fixture.firstFile));
            assertTrue(fixture.firstTask.getAssignments().contains(fixture.firstAssignment),
                "retiring the live pool projection must not delete the closed document's task");
            assertEquals(dirty, fixture.second.isGroupDirty());
            assertEquals(revision, fixture.second.getMutationState().revision());
            assertTrue(undo.canUndo());
            assertEquals(liveStart, fixture.secondTask.getStart());
            assertEquals(liveEnd, fixture.secondTask.getEnd());
            assertFalse(fixture.resource.getAssignments().contains(fixture.firstAssignment));
            assertEquals(List.of(fixture.secondAssignment), fixture.rows());
            assertEquals(DAY, fixture.resource.getWork(null));

            HeadlessDocumentFixture.onEdt(undo::undo);
            fixture.settle();
            assertFalse(fixture.resource.getAssignments().contains(fixture.firstAssignment));
            assertFalse(fixture.resource.getAssignments().contains(fixture.secondAssignment));
            assertTrue(undo.canRedo());
            HeadlessDocumentFixture.onEdt(undo::redo);
            fixture.settle();
            assertFalse(fixture.resource.getAssignments().contains(fixture.firstAssignment));
            assertTrue(fixture.resource.getAssignments().contains(fixture.secondAssignment));
            assertEquals(List.of(fixture.secondAssignment), fixture.rows());
            assertEquals(DAY, fixture.resource.getWork(null));

            var plan = fixture.plan();
            assertTrue(plan.affectedTasks().isEmpty());
            assertTrue(plan.isComplete());
            assertDoesNotThrow(() -> { plan.apply(); });
            byte[] bytes = fixture.save(fixture.second, fixture.secondFile);
            Project reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(bytes));
            try {
                var reloaded = ResourcePool.findResourceByName("Shared Engineer", reopened.getResourcePool());
                assertNotNull(reloaded);
                assertEquals(DAY, reloaded.getWork(null));
                assertEquals(List.of("Live booking"), reloaded.getAssignments().stream()
                    .map(Assignment.class::cast).map(value -> value.getTask().getName()).toList());
                assertArrayEquals(saved, Files.readAllBytes(fixture.firstFile));
            } finally { reopened.dispose(); }
        }
    }

    @Test
    void explicitlySavedPoolSharingRemainsOutsideDirectProjectionRetirement() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            // Use the actual Share Resources service and save the sharer metadata.
            SharedResourcePoolService.getInstance().share(fixture.first, fixture.second,
                SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
            fixture.save(fixture.first, fixture.firstFile);
            fixture.first.setGroupDirty(false);
            fixture.second.setGroupDirty(false);
            assertNotNull(fixture.first.getSharedResourcePoolFile());
            fixture.close(fixture.first);
            // This is a scope guard, not an assertion that every existing persisted-pool behavior is correct.
            assertSame(fixture.second, fixture.factory.findFromId(fixture.second.getUniqueId()));
            assertTrue(fixture.resource.getAssignments().contains(fixture.firstAssignment));
            assertTrue(fixture.resource.getAssignments().contains(fixture.secondAssignment));
            assertEquals(2 * DAY, fixture.resource.getWork(null));
        }
    }

    @Test
    void closedPoolOriginCannotReplayHistoryFromSurvivingResourceView() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            var retiredUndo = fixture.first.getUndoController();
            var liveUndo = fixture.second.getUndoController();
            HeadlessDocumentFixture.onEdt(() -> {
                assertSame(retiredUndo, fixture.manager.getCurrentFrame().getUndoController());
                assertTrue(retiredUndo.canUndo());
                assertTrue(liveUndo.canUndo());
            });
            // The save prompt is a refusal path: history remains attached until accepted close.
            var presenterField = com.microproject.util.Alert.class.getDeclaredField("presenter");
            presenterField.setAccessible(true);
            var previous = (com.microproject.util.AlertPresenter) presenterField.get(null);
            var answered = new java.util.concurrent.CountDownLatch(1);
            boolean previousBatch = Environment.isBatchMode();
            try {
                Environment.setBatchMode(false);
                fixture.first.setGroupDirty(true);
                com.microproject.util.Alert.setPresenter(new com.microproject.util.AlertPresenter() {
                    @Override public void warn(Object m, Object p) { }
                    @Override public void error(Object m, Object p) { }
                    @Override public int confirmYesNo(Object m) { return confirm(m); }
                    @Override public int confirm(Object m) {
                        answered.countDown(); return com.microproject.util.Alert.CANCEL_OPTION;
                    }
                    @Override public boolean okCancel(Object m) { return false; }
                    @Override public void warnWithOnceOption(Object m, String p, Object a) { }
                });
                HeadlessDocumentFixture.onEdt(() -> fixture.manager.closeProject(fixture.first));
                assertTrue(answered.await(30, java.util.concurrent.TimeUnit.SECONDS));
                long deadline = System.nanoTime() + 30_000_000_000L;
                while (fixture.factory.hasPendingClose(fixture.first) && System.nanoTime() < deadline) {
                    fixture.settle(); Thread.sleep(10);
                }
                assertFalse(fixture.factory.hasPendingClose(fixture.first));
                fixture.settle();
                assertSame(fixture.first, fixture.factory.findFromId(fixture.first.getUniqueId()));
                assertTrue(retiredUndo.canUndo());
            } finally {
                com.microproject.util.Alert.setPresenter(previous);
                Environment.setBatchMode(previousBatch);
            }
            fixture.first.setGroupDirty(false);
            fixture.close(fixture.first);
            boolean closedDirty = fixture.first.isGroupDirty();
            boolean liveDirty = fixture.second.isGroupDirty();
            long closedRevision = fixture.first.getMutationState().revision();
            long liveRevision = fixture.second.getMutationState().revision();
            HeadlessDocumentFixture.onEdt(() -> {
                DocumentFrame active = fixture.manager.getCurrentFrame();
                assertSame(fixture.second, active.getProject());
                assertSame(retiredUndo, active.getUndoController());
                assertFalse(retiredUndo.canUndo());
                assertFalse(retiredUndo.canRedo());
                var undo = fixture.manager.getAction(MenuActionConstants.ACTION_UNDO);
                var redo = fixture.manager.getAction(MenuActionConstants.ACTION_REDO);
                assertFalse(undo.isEnabled());
                assertFalse(redo.isEnabled());
                var dropDown = new RibbonDropDownLists(fixture.manager);
                assertTrue(dropDown.popupSnapshot("RibbonTopBarUndo").labels().isEmpty());
                assertTrue(dropDown.popupSnapshot("RibbonTopBarRedo").labels().isEmpty());
                undo.actionPerformed(new java.awt.event.ActionEvent(active, 0, "Undo"));
                redo.actionPerformed(new java.awt.event.ActionEvent(active, 0, "Redo"));
                assertFalse(fixture.manager.replayHistoryStep(active, true));
                assertFalse(fixture.manager.replayHistoryStep(active, false));
                active.doUndoRedo(true);
                retiredUndo.undo(); retiredUndo.redo();
                String expected = java.util.Locale.getDefault().getLanguage().equals("ja")
                    ? "共有リソースの履歴を所有していた文書は閉じています。現在の文書の履歴はタスクビューで使用できます。"
                    : "The shared resource history belongs to a closed project. Switch to a task view to use this project's own history.";
                assertEquals(expected, active.statusBar.historyFeedbackLabel().getText());
                assertSame(liveUndo, fixture.second.getUndoController());
                assertEquals(liveDirty, fixture.second.isGroupDirty());
                assertEquals(liveRevision, fixture.second.getMutationState().revision());
                assertTrue(active.activateView(MenuActionConstants.ACTION_GANTT));
            });
            fixture.settle();
            HeadlessDocumentFixture.onEdt(() -> {
                assertSame(liveUndo, fixture.manager.getCurrentFrame().getUndoController());
                assertTrue(fixture.manager.getAction(MenuActionConstants.ACTION_UNDO).isEnabled());
                assertNotEquals(com.microproject.i18n.Messages.getString("Message.sharedHistoryOwnerClosed"),
                    fixture.manager.getCurrentFrame().statusBar.historyFeedbackLabel().getText());
                fixture.manager.getAction(MenuActionConstants.ACTION_UNDO).actionPerformed(
                    new java.awt.event.ActionEvent(fixture.manager.getCurrentFrame(), 0, "Undo"));
                assertFalse(fixture.secondTask.getAssignments().contains(fixture.secondAssignment));
                fixture.manager.getAction(MenuActionConstants.ACTION_REDO).actionPerformed(
                    new java.awt.event.ActionEvent(fixture.manager.getCurrentFrame(), 0, "Redo"));
                assertTrue(fixture.secondTask.getAssignments().contains(fixture.secondAssignment));
            });
            fixture.settle();
            assertEquals(closedDirty, fixture.first.isGroupDirty());
            assertEquals(closedRevision, fixture.first.getMutationState().revision());
            assertTrue(fixture.firstTask.getAssignments().contains(fixture.firstAssignment));
        }
    }

    @Test
    void closedOriginRetainsPersistedAllocationButCannotAcceptActualWork() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            // The active project is explicitly linked to the first project's saved pool.
            SharedResourcePoolService.getInstance().share(fixture.second, fixture.first,
                SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
            fixture.save(fixture.second, fixture.secondFile);
            fixture.first.setGroupDirty(false);
            fixture.second.setGroupDirty(false);
            assertNotNull(fixture.second.getSharedResourcePoolFile());
            var old = fixture.first.getUndoController();
            byte[] saved = Files.readAllBytes(fixture.firstFile);
            fixture.close(fixture.first);
            assertTrue(old.isOwnerRetired());
            long liveRevision = fixture.second.getMutationState().revision();
            boolean liveDirty = fixture.second.needsSaving();
            assertTrue(fixture.rows().stream().anyMatch(row -> row == fixture.firstAssignment),
                "persisted allocation remains visible in surviving Resource Usage");
            HeadlessDocumentFixture.onEdt(() -> {
                var model = fixture.second.getResourceModel();
                assertSame(old, model.getUndoController(), "retired pool history at exact direct entry");
                var row = model.search(fixture.firstAssignment);
                assertNotNull(row);
                var assignment = fixture.firstAssignment;
                var context = new com.microproject.field.FieldContext();
                context.setInterval(new com.microproject.model.time.ImmutableInterval(assignment.getStart(), assignment.getEnd()));
                var field = com.microproject.configuration.Configuration.getFieldFromId("Field.actualWork");
                long before = assignment.getActualWork(context);
                long revision = fixture.first.getMutationState().revision();
                boolean dirty = fixture.first.needsSaving();
                Throwable refusal = null;
                try { model.setFieldValue(field, row, this, "1h", context, com.microproject.node.model.NodeModel.NORMAL); }
                catch (Throwable failure) { refusal = failure; }
                Throwable observed = refusal;
                assertAll(() -> {
                        var failure = assertInstanceOf(com.microproject.field.FieldParseException.class, observed);
                        assertEquals(com.microproject.i18n.Messages.getString("Message.actualWorkOwnerClosed"), failure.getMessage());
                    },
                    () -> assertEquals(before, assignment.getActualWork(context)),
                    () -> assertEquals(revision, fixture.first.getMutationState().revision()),
                    () -> assertEquals(dirty, fixture.first.needsSaving()),
                    () -> assertEquals(liveRevision, fixture.second.getMutationState().revision()),
                    () -> assertEquals(liveDirty, fixture.second.needsSaving()),
                    () -> assertFalse(old.canUndo()));
            });
            fixture.settle();
            assertArrayEquals(saved, Files.readAllBytes(fixture.firstFile));
        }
    }

    private static final class Fixture implements AutoCloseable {
        final boolean newLook = Environment.isNewLook(), batch = Environment.isBatchMode(), client = Environment.isClientSide();
        final com.microproject.job.JobQueue previousQueue = SessionFactory.getInstance().getJobQueue();
        final java.lang.reflect.Field globalPoolField;
        final Object previousGlobalPool;
        final Thread.UncaughtExceptionHandler previousHandler = Thread.getDefaultUncaughtExceptionHandler();
        final CopyOnWriteArrayList<Throwable> deferredFailures = new CopyOnWriteArrayList<>();
        final CopyOnWriteArrayList<String> severe = new CopyOnWriteArrayList<>();
        final Logger rootLogger = Logger.getLogger("");
        final Handler logGuard = new Handler() {
            @Override public void publish(LogRecord record) {
                if (record.getLevel().intValue() >= Level.SEVERE.intValue()) severe.add(record.getMessage());
            }
            @Override public void flush() { }
            @Override public void close() { }
        };
        ResourcePool pool;
        Project first, second;
        NormalTask firstTask, secondTask;
        ResourceImpl resource;
        Assignment firstAssignment, secondAssignment;
        final Path firstFile, secondFile;
        GraphicManager manager;
        ProjectFactory factory;

        Fixture(Path directory) throws Exception {
            globalPoolField = ResourcePool.class.getDeclaredField("globalPool");
            globalPoolField.setAccessible(true);
            previousGlobalPool = globalPoolField.get(null);
            firstFile = directory.resolve("shared-first.mpo"); secondFile = directory.resolve("shared-second.mpo");
        }

        void open() throws Exception {
            Environment.setNewLook(true); Environment.setClientSide(true); Environment.setBatchMode(true);
            Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
                if (thread.getName().startsWith("AWT-EventQueue")) deferredFailures.add(error);
                if (previousHandler != null) previousHandler.uncaughtException(thread, error);
            });
            rootLogger.addHandler(logGuard);
            var undo = new DataFactoryUndoController();
            pool = ResourcePool.createRourcePool("Shared", undo);
            first = project(undo, "Closed origin"); second = project(new DataFactoryUndoController(), "Surviving sharer");
            resource = (ResourceImpl) pool.createScriptedResource(); resource.setName("Shared Engineer");
            firstTask = task(first, "Closed booking", 100); secondTask = task(second, "Live booking", 900);
            firstAssignment = AssignmentService.getInstance().newAssignment(firstTask, resource, 1D, 0L, this);
            secondAssignment = AssignmentService.getInstance().newAssignment(secondTask, resource, 1D, 0L, this);
            first.recalculate(); second.recalculate();
            assertEquals(firstTask.getStart(), secondTask.getStart());
            assertEquals(firstTask.getEnd(), secondTask.getEnd());
            first.setFileName(firstFile.toString()); second.setFileName(secondFile.toString());
            save(first, firstFile); save(second, secondFile);
            first.setGroupDirty(false); second.setGroupDirty(false);
            HeadlessDocumentFixture.onEdt(() -> {
                var host = new JPanel();
                manager = new GraphicManager(host);
                ProjectFactory original = manager.getProjectFactory();
                original.getPortfolio().removeObjectListener(manager);
                original.getPortfolio().removeReplacementGuard(manager.documentClose.replacementGuard);
                factory = ProjectFactory.createInstance();
                manager.projectFactory = factory;
                factory.getPortfolio().addObjectListener(manager);
                factory.getPortfolio().addReplacementGuard(manager.documentClose.replacementGuard);
                manager.setFrameManager(new DefaultFrameManager(host, new JPanel(), manager));
                SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
                manager.setMeAsLastGraphicManager();
                assertTrue(factory.addProject(first, false, false));
            });
            settle();
            HeadlessDocumentFixture.onEdt(() -> assertTrue(factory.addProject(second, false, false)));
            settle();
            HeadlessDocumentFixture.onEdt(() ->
                assertTrue(manager.getFrameForProject(second).activateView(MenuActionConstants.ACTION_RESOURCE_USAGE_DETAIL)));
            settle();
        }

        Project project(DataFactoryUndoController undo, String name) {
            var p = Project.createProject(pool, undo);
            p.initialize(false, false); p.setLocal(true); p.setName(name);
            return p;
        }
        NormalTask task(Project project, String name, int priority) {
            var task = project.createScriptedTask();
            task.setName(name); task.setManuallyScheduled(false); task.setPriority(priority); task.setDuration(DAY);
            return task;
        }
        byte[] save(Project project, Path path) throws Exception {
            var out = new ByteArrayOutputStream();
            assertTrue(new MpoFileImporter().saveProject(project, out));
            byte[] bytes = out.toByteArray();
            Files.write(path, bytes); return bytes;
        }
        void settle() throws Exception {
            HeadlessDocumentFixture.onEdt(() -> {});
            HeadlessDocumentFixture.onEdt(() -> {});
        }
        List<Assignment> rows() throws Exception {
            List<Assignment> result = new ArrayList<>();
            HeadlessDocumentFixture.onEdt(() -> {
                var sheet = manager.getFrameForProject(second).getActiveSpreadSheet();
                sheet.expandAllOutlineLevels();
                for (int row = 0; row < sheet.getRowCount(); row++) {
                    var node = sheet.getNodeAtViewRow(row);
                    if (node != null && node.getImpl() instanceof Assignment assignment) result.add(assignment);
                }
            });
            settle(); return result;
        }
        ResourceLevelingService.Plan plan() {
            var options = new ResourceLevelingService.Options(ResourceLevelingService.Order.PRIORITY_STANDARD,
                false, true, Long.MIN_VALUE, Long.MAX_VALUE, false, ResourceLevelingService.Sensitivity.DAY, false, false);
            return new ResourceLevelingService().preview(second, List.of(resource), options);
        }
        void close(Project project) throws Exception {
            if (factory.findFromId(project.getUniqueId()) == null) return;
            HeadlessDocumentFixture.onEdt(() -> manager.closeProject(project));
            long deadline = System.nanoTime() + 30_000_000_000L;
            do {
                settle();
                if (factory.findFromId(project.getUniqueId()) == null && !factory.hasPendingClose(project)) break;
                Thread.sleep(10);
            } while (System.nanoTime() < deadline);
            assertNull(factory.findFromId(project.getUniqueId()));
            assertFalse(factory.hasPendingClose(project));
            HeadlessDocumentFixture.onEdt(() -> assertNull(manager.getFrameForProject(project)));
        }
        @Override public void close() throws Exception {
            try {
                try {
                    try {
                        if (first != null && factory != null) { first.setGroupDirty(false); close(first); }
                    } finally {
                        if (second != null && factory != null) { second.setGroupDirty(false); close(second); }
                    }
                } finally {
                    if (manager != null) HeadlessDocumentFixture.onEdt(manager::cleanUpForWorkspaceRebuild);
                    settle();
                }
            } finally {
                rootLogger.removeHandler(logGuard);
                Thread.setDefaultUncaughtExceptionHandler(previousHandler);
                SessionFactory.getInstance().setJobQueue(previousQueue);
                globalPoolField.set(null, previousGlobalPool);
                Environment.setNewLook(newLook); Environment.setClientSide(client); Environment.setBatchMode(batch);
            }
            assertTrue(deferredFailures.isEmpty(), () -> "Deferred EDT errors " + deferredFailures);
            assertTrue(severe.isEmpty(), () -> "Unexpected severe logs " + severe);
        }
    }
}

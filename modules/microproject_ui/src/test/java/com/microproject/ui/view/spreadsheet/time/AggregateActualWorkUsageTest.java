/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet.time;

import static com.microproject.view.configuration.SpreadSheetCategories.timeSpreadsheetCategory;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.time.ImmutableInterval;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.testsupport.SwingDispatchExtension;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetFieldArray;

/** #3709: the task usage aggregate is a total, not an amount repeated on every resource. */
@ExtendWith(SwingDispatchExtension.class)
class AggregateActualWorkUsageTest {
    private static final long HOUR = 3_600_000L;
    private static final long MONDAY = Instant.parse("2030-03-04T00:00:00Z").toEpochMilli();

    @ParameterizedTest(name = "second assignment={0} expected={1}/{2} hours")
    @CsvSource({"0.5,2,1", "1,1.5,1.5", "-1,3,0"})
    void actualAggregateIsApportionedAndUndoRedoRestoresItsExactPeriod(double secondUnits, double firstHours, double secondHours) throws Exception {
        try (Fixture f = fixture(secondUnits, false)) {
            var before = state(f);
            assertEquals(8 * HOUR, before.assignments.getFirst().periodWork());
            if (secondUnits >= 0) assertEquals((long) (8 * HOUR * secondUnits), before.assignments.get(1).periodWork());
            type(f, "3h");
            var accepted = state(f);
            assertEquals((long) (firstHours * HOUR), accepted.assignments.getFirst().periodActual());
            if (secondUnits >= 0) assertEquals((long) (secondHours * HOUR), accepted.assignments.get(1).periodActual());
            assertEquals(3 * HOUR, accepted.periodActual());
            assertEquals(3 * HOUR, accepted.totalActual());
            assertEquals(List.of(com.microproject.i18n.Messages.getString("Field.actualWork")), f.undo.getUndoNames(5));
            SwingUtilities.invokeAndWait(() -> {
                f.model().getValueAt(f.row, Math.min(f.column + 1, f.model().getColumnCount() - 1));
                f.undo.undo();
            });
            assertEquals(before, state(f));
            SwingUtilities.invokeAndWait(f.undo::redo);
            assertEquals(accepted, state(f));
            long revision = f.project.getMutationState().revision();
            type(f, "3h");
            assertEquals(accepted, state(f));
            assertEquals(revision, f.project.getMutationState().revision());
            assertEquals(1, f.undo.getUndoNames(5).size());
        }
    }

    @ParameterizedTest(name = "negative local IDs={0}")
    @CsvSource({"false", "true"})
    void aggregateSurvivesRealMpoSaveReloadAndUndo(boolean negativeIds, @TempDir Path folder) throws Exception {
        try (var identity = new NativeUsageSaveIdentity(negativeIds); Fixture f = fixture(0.5, false)) {
            var before = state(f);
            type(f, "3h");
            var accepted = state(f);
            assertEquals(3 * HOUR, accepted.periodActual());
            Path file = folder.resolve("aggregate-actual.mpo");
            long sourceTaskId = f.task.getUniqueId();
            assertEquals(negativeIds, sourceTaskId < 0, "local task ID generator");
            var exportedResources = com.microproject.exchange.serialize.MPXConverter.exportedResourceIdentities(f.project);
            List<Long> resourceIds = new ArrayList<>();
            for (Assignment source : f.assignments) {
                long sourceId = source.getResource().getUniqueId();
                assertEquals(negativeIds, sourceId < 0, "local resource ID generator");
                var exported = exportedResources.get(sourceId);
                assertNotNull(exported, "resource must have an export UID");
                assertTrue(exported > 0 && (!negativeIds || exported != sourceId));
                resourceIds.add(exported);
            }
            assertEquals(resourceIds.size(), resourceIds.stream().distinct().count());
            saveNativeProject(f.project, file);
            long taskId = NativeUsageSaveIdentity.savedTaskUid(file, sourceTaskId, resourceIds.getFirst());
            for (long resourceId : resourceIds)
                assertEquals(taskId, NativeUsageSaveIdentity.savedTaskUid(file, sourceTaskId, resourceId));
            assertTrue(!negativeIds || taskId != sourceTaskId, "local task ID is remapped");
            assertFalse(f.project.needsSaving());
            byte[] bytes = Files.readAllBytes(file);
            Project reloaded;
            try (var in = Files.newInputStream(file)) {
                reloaded = new com.microproject.exchange.MpoFileImporter().loadProject(in);
            }
            try {
                var task = (NormalTask) reloaded.getTaskList().stream().filter(t -> t.getUniqueId() == taskId).findFirst().orElseThrow();
                assertEquals(f.task.getName(), task.getName());
                assertEquals(f.assignments.size(), task.getAssignments().size());
                List<Assignment> ordered = new ArrayList<>();
                for (int i = 0; i < resourceIds.size(); i++) {
                    long resourceId = resourceIds.get(i);
                    var matches = task.getAssignments().stream().map(a -> (Assignment) a)
                        .filter(a -> a.getResource().getUniqueId() == resourceId).toList();
                    assertEquals(1, matches.size(), "saved resource has exactly one assignment");
                    var assignment = matches.getFirst();
                    assertEquals(f.assignments.get(i).getResource().getName(), assignment.getResource().getName());
                    ordered.add(assignment);
                }
                assertEquals(accepted, state(task, ordered, f.start, f.end));
            } finally { reloaded.dispose(); }
            SwingUtilities.invokeAndWait(f.undo::undo);
            assertEquals(before, state(f));
            assertTrue(f.project.needsSaving());
            assertArrayEquals(bytes, Files.readAllBytes(file));
            SwingUtilities.invokeAndWait(f.undo::redo);
            assertEquals(accepted, state(f));
        }
    }

    @Test
    void mixedMaterialAggregateRefusesWithoutWritingAnyAssignment() throws Exception {
        try (Fixture f = fixture(0.5, true)) {
            var before = state(f);
            long revision = f.project.getMutationState().revision();
            SwingUtilities.invokeAndWait(() -> {
                var model = f.model();
                model.getValueAt(f.row, f.column);
                var context = model.getFieldContext().copy();
                var node = model.getNode(f.row).getNode();
                assertThrows(com.microproject.field.FieldParseException.class, () -> model.getCache().getModel().setFieldValue(
                    Configuration.getFieldFromId("Field.actualWork"), node, this, "3h", context, NodeModel.NORMAL));
            });
            assertEquals(before, state(f));
            assertEquals(revision, f.project.getMutationState().revision());
            assertFalse(f.project.needsSaving());
            assertFalse(f.undo.canUndo());
        }
    }

    @Test
    void earlierPeriodFailsBeforeAnyWriteAndNoHistory() throws Exception {
        try (Fixture f = fixture(0.5, false)) {
            var before = state(f);
            long revision = f.project.getMutationState().revision();
            SwingUtilities.invokeAndWait(() -> {
                var context = new FieldContext();
                context.setInterval(new ImmutableInterval(MONDAY - 3*24*HOUR, MONDAY - 2*24*HOUR));
                assertEquals(0L, Duration.millis(f.task.getWork(context)));
                assertTrue(f.assignments.stream().allMatch(a -> Duration.millis(a.getWork(context)) == 0L));
                var field = Configuration.getFieldFromId("Field.actualWork");
                var node = f.model().getNode(f.row).getNode();
                var refusal = assertThrows(com.microproject.field.FieldParseException.class, () -> f.model().getCache().getModel().setFieldValue(
                    field, node, this, "3h", context, NodeModel.NORMAL));
                assertEquals(com.microproject.i18n.Messages.getString("Message.aggregateActualWorkNoWeights"), refusal.getMessage());
                assertDoesNotThrow(() -> f.model().getCache().getModel().setFieldValue(field, node, this, "0h", context, NodeModel.NORMAL));
            });
            assertEquals(before, state(f));
            assertEquals(revision, f.project.getMutationState().revision());
            assertFalse(f.project.needsSaving()); assertFalse(f.undo.canUndo());
        }
    }

    @Test
    void bareMutationBarrierRefusesBeforeWritingAndLeavesRealCommandUsable() throws Exception {
        try (Fixture f = fixture(0.5, false)) {
            var before = state(f);
            long revision = f.project.getMutationState().revision();
            long progressRevision = f.project.getMutationState().authoredProgressRevision();
            SwingUtilities.invokeAndWait(() -> {
                var context = new FieldContext();
                context.setInterval(new ImmutableInterval(f.start, f.end));
                // A public mutation scope alone has no rollback capture or scheduler settlement.
                try (var scope = f.project.getMutationState().begin()) {
                    assertDoesNotThrow(() -> f.task.setActualWork(0L, context));
                    var refusal = assertThrows(NormalTask.AggregateActualWorkRejection.class,
                        () -> f.task.setActualWork(3 * HOUR, context));
                    assertEquals(com.microproject.i18n.Messages.getString("Message.aggregateActualWorkUnsupported"), refusal.getMessage());
                    assertEquals(before, state(f.task, f.assignments, f.start, f.end),
                        "the barrier must not be mistaken for a rollback-capable command");
                    scope.commit(false);
                }
            });
            assertEquals(before, state(f)); // drains preceding EDT events too
            assertEquals(revision, f.project.getMutationState().revision());
            assertEquals(progressRevision, f.project.getMutationState().authoredProgressRevision());
            assertFalse(f.project.needsSaving()); assertFalse(f.undo.canUndo()); assertFalse(f.undo.canRedo());
            type(f, "3h");
            var accepted = state(f);
            assertEquals(2 * HOUR, accepted.assignments.getFirst().periodActual());
            assertEquals(HOUR, accepted.assignments.getLast().periodActual());
            SwingUtilities.invokeAndWait(f.undo::undo);
            assertEquals(before, state(f));
            SwingUtilities.invokeAndWait(f.undo::redo);
            assertEquals(accepted, state(f));
        }
    }

    @Test
    void clearingTheAcceptedAggregateIsOneUndoStep() throws Exception {
        try (Fixture f = fixture(0.5, false)) {
            type(f, "3h");
            var accepted = state(f); assertEquals(3 * HOUR, accepted.periodActual());
            type(f, "0h");
            var cleared = state(f); assertEquals(0L, cleared.periodActual());
            assertTrue(cleared.assignments.stream().allMatch(a -> a.periodActual() == 0L));
            assertEquals(2, f.undo.getUndoNames(5).size());
            SwingUtilities.invokeAndWait(f.undo::undo); assertEquals(accepted, state(f));
            SwingUtilities.invokeAndWait(f.undo::redo); assertEquals(cleared, state(f));
        }
    }

    @Test
    void settledCalculationFailureRollsBackEveryAllocatedShare() throws Exception {
        try (Fixture f = fixture(0.5, false)) {
            var before = state(f); long revision = f.project.getMutationState().revision();
            var original = f.project.getSchedulingAlgorithm();
            AtomicBoolean sawBoth = new AtomicBoolean();
            try {
                SwingUtilities.invokeAndWait(() -> {
                    var failing = (com.microproject.schedule.criticalpath.SchedulingAlgorithm)
                        java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                            new Class<?>[]{com.microproject.schedule.criticalpath.SchedulingAlgorithm.class}, (proxy, method, args) -> {
                                if (method.getName().equals("objectChanged") || method.getName().equals("scheduleChanged")) {
                                    var actual = state(f.task, f.assignments, f.start, f.end);
                                    if (actual.assignments.get(0).periodActual() == 2 * HOUR && actual.assignments.get(1).periodActual() == HOUR)
                                        sawBoth.set(true);
                                    throw new IllegalStateException("bounded aggregate settlement failure");
                                }
                                if (method.getName().equals("equals")) return proxy == args[0];
                                try { return method.invoke(original, args); }
                                catch (java.lang.reflect.InvocationTargetException failure) { throw failure.getCause(); }
                            });
                    f.project.setSchedulingAlgorithm(failing);
                });
                SwingUtilities.invokeAndWait(() -> {
                    var context = new FieldContext();
                    context.setInterval(new ImmutableInterval(f.start, f.end));
                    var failure = assertThrows(IllegalStateException.class, () -> f.model().getCache().getModel().setFieldValue(
                        Configuration.getFieldFromId("Field.actualWork"), f.model().getNode(f.row).getNode(), this, "3h", context, NodeModel.NORMAL));
                    assertEquals("bounded aggregate settlement failure", failure.getMessage());
                });
                assertTrue(sawBoth.get(), "both actual amounts were written before the bounded schedule failure");
            } finally { SwingUtilities.invokeAndWait(() -> f.project.setSchedulingAlgorithm(original)); }
            assertEquals(before, state(f)); assertEquals(revision, f.project.getMutationState().revision());
            assertFalse(f.project.needsSaving()); assertFalse(f.undo.canUndo());
        }
    }

    @Test
    void actualEditorDraftCancelKeepsAcceptedProfileAndHistory() throws Exception {
        try (Fixture f = fixture(0.5, false)) {
            type(f, "3h");
            var before = state(f); long revision = f.project.getMutationState().revision();
            f.project.markSaved();
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(f.sheet.editCellAt(f.row, f.sheet.convertColumnIndexToView(f.column), new MouseEvent(f.sheet, MouseEvent.MOUSE_CLICKED,
                    System.currentTimeMillis(), 0, 0, 0, 2, false)));
                ((JTextField) f.sheet.getEditorComponent()).setText("6h");
                assertTrue(f.sheet.isEditing());
                assertEquals(before, state(f.task, f.assignments, f.start, f.end));
                f.sheet.getCellEditor().cancelCellEditing();
                assertFalse(f.sheet.isEditing());
            });
            assertEquals(before, state(f)); assertEquals(revision, f.project.getMutationState().revision());
            assertFalse(f.project.needsSaving()); assertEquals(1, f.undo.getUndoNames(5).size());
        }
    }

    @Test
    void differingPriorAndLaterActualBucketsSurviveMiddleAggregateEdit() throws Exception {
        try (Fixture f = fixture(0.5, false, 32 * HOUR)) {
            long day = 24 * HOUR;
            SwingUtilities.invokeAndWait(() -> {
                for (int i = 0; i < f.assignments.size(); i++) {
                    Assignment a = f.assignments.get(i);
                    for (int offset : new int[]{0, 2, 3}) {
                        FieldContext c = new FieldContext();
                        c.setInterval(new ImmutableInterval(f.start + offset * day, f.end + offset * day));
                        a.setActualWork((i+offset+1) * HOUR / 2, c);
                    }
                }
                f.project.recalculate();
                f.undo.clear(); f.project.markSaved();
            });
            List<List<Long>> before = dailyActuals(f);
            assertEquals(List.of(HOUR/2, 0L, 3*HOUR/2, 2*HOUR), before.get(0));
            assertEquals(List.of(HOUR, 0L, 2*HOUR, 5*HOUR/2), before.get(1));
            SwingUtilities.invokeAndWait(() -> {
                var context = new FieldContext();
                context.setInterval(new ImmutableInterval(f.start+2*day, f.end+2*day));
                try {
                    f.model().getCache().getModel().setFieldValue(Configuration.getFieldFromId("Field.actualWork"),
                        f.model().getNode(f.row).getNode(), this, "3h", context, NodeModel.NORMAL);
                } catch (com.microproject.field.FieldParseException ex) { throw new AssertionError(ex); }
            });
            List<List<Long>> after = dailyActuals(f);
            for (int i=0;i<before.size();i++)
                for (int d: new int[]{0,1,3}) assertEquals(before.get(i).get(d), after.get(i).get(d));
            assertEquals(3*HOUR, after.get(0).get(2)+after.get(1).get(2));
            SwingUtilities.invokeAndWait(f.undo::undo); assertEquals(before, dailyActuals(f));
            SwingUtilities.invokeAndWait(f.undo::redo); assertEquals(after, dailyActuals(f));
        }
    }

    private static List<List<Long>> dailyActuals(Fixture f) throws Exception {
        java.util.concurrent.atomic.AtomicReference<List<List<Long>>> result = new java.util.concurrent.atomic.AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> result.set(f.assignments.stream().map(a -> java.util.stream.IntStream.range(0,4)
            .mapToObj(d -> a.actualWork(f.start+d*24*HOUR, f.end+d*24*HOUR)).toList()).toList()));
        return result.get();
    }

    @Test
    void inexactAggregateRejectionIsLocalizedAfterRollback() throws Exception {
        try (Fixture f = fixture(0.5, false)) {
            var before = state(f); long revision = f.project.getMutationState().revision();
            SwingUtilities.invokeAndWait(() -> {
                var context = new FieldContext();
                context.setInterval(new ImmutableInterval(f.start, f.end));
                var field = Configuration.getFieldFromId("Field.actualWork");
                var node = f.model().getNode(f.row).getNode();
                var refusal = assertThrows(com.microproject.field.FieldParseException.class, () ->
                    f.model().getCache().getModel().setFieldValue(field, node, this, new Duration(2L), context, NodeModel.NORMAL));
                assertEquals(com.microproject.i18n.Messages.getString("Message.aggregateActualWorkInexact"), refusal.getMessage());
            });
            assertEquals(before, state(f)); assertEquals(revision, f.project.getMutationState().revision());
            assertFalse(f.project.needsSaving()); assertFalse(f.undo.canUndo());
        }
    }

    private static void type(Fixture f, String text) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(f.sheet.editCellAt(f.row, f.sheet.convertColumnIndexToView(f.column), new MouseEvent(f.sheet, MouseEvent.MOUSE_CLICKED,
                System.currentTimeMillis(), 0, 0, 0, 2, false)), "actual aggregate editor");
            ((JTextField) f.sheet.getEditorComponent()).setText(text);
            assertTrue(f.sheet.getCellEditor().stopCellEditing());
        });
    }

    private record AssignmentState(long periodWork, long periodActual, long actual, long remaining, long start, long finish, long stop) { }
    private record State(long periodActual, long totalActual, long start, long finish, List<AssignmentState> assignments) { }
    private static State state(Fixture f) throws Exception {
        State[] value = new State[1];
        SwingUtilities.invokeAndWait(() -> value[0] = state(f.task, f.assignments, f.start, f.end));
        return value[0];
    }
    private static State state(NormalTask task, List<Assignment> assignments, long start, long end) {
        FieldContext c = new FieldContext(); c.setInterval(new ImmutableInterval(start, end));
        return new State(Duration.millis(task.getActualWork(c)), Duration.millis(task.getActualWork(null)), task.getStart(), task.getEnd(),
            assignments.stream().map(a -> new AssignmentState(Duration.millis(a.getWork(c)), Duration.millis(a.getActualWork(c)),
                Duration.millis(a.getActualWork(null)), Duration.millis(a.getRemainingWork(null)), a.getStart(), a.getEnd(), a.getStop())).toList());
    }

    private static Fixture fixture(double secondUnits, boolean material) throws Exception {
        return fixture(secondUnits, material, 16 * HOUR);
    }

    private static Fixture fixture(double secondUnits, boolean material, long duration) throws Exception {
        Fixture[] result = new Fixture[1];
        SwingUtilities.invokeAndWait(() -> {
            var undo = new DataFactoryUndoController();
            var pool = ResourcePool.createRourcePool("aggregate actual", undo);
            var project = Project.createProject(pool, undo);
            project.initialize(false, false);
            project.setStart(MONDAY + 8 * HOUR); project.setStartConstraint(MONDAY + 8 * HOUR);
            NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
            task.setName("Aggregate actual task"); task.setDuration(duration);
            var first = pool.createScriptedResource();first.setName("First labor");
            var a = AssignmentService.getInstance().newAssignment(task, first, 1D, 0L, project);
            List<Assignment> assignments = new ArrayList<>(); assignments.add(a);
            if (secondUnits >= 0) {
                var second = pool.createScriptedResource();second.setName("Second labor");
                assignments.add(AssignmentService.getInstance().newAssignment(task, second, secondUnits, 0L, project));
            }
            if (material) {
                var resource = pool.createScriptedResource();resource.setName("Material"); resource.setResourceTypeKind(ResourceType.Kind.MATERIAL);
                var m = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, project); m.setWork(16L, null); assignments.add(m);
            }
            project.recalculate();
            var reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
            var cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "TaskUsageDetail", null);
            cache.update();
            var sheet = new TimeSpreadSheet(project); sheet.setSpreadSheetCategory(timeSpreadsheetCategory);
            sheet.setCache(cache, new ArrayList<>(List.of(Configuration.getFieldFromId("Field.work"))),
                SpreadSheetFieldArray.getConfiguredFromId(timeSpreadsheetCategory,"Spreadsheet.TaskUsage.default").getCellStyle(), null);
            sheet.setCoord(new CoordinatesConverter(project)); sheet.createDefaultColumnsFromModel();
            var model = (TimeSpreadSheetModel) sheet.getModel();
            int row = 0; while (row < model.getRowCount() && model.getNode(row).getNode().getImpl() != task) row++;
            assertTrue(row < model.getRowCount());
            int column = 1; while (column < model.getColumnCount()) {
                Object value = model.getValueAt(row, column);
                if (value instanceof Duration d && Duration.millis(d.getEncodedMillis()) > 0L) break;
                column++;
            }
            assertTrue(column < model.getColumnCount());
            long start = model.getFieldContext().getStart(), end = model.getFieldContext().getEnd();
            model.setFieldArray(new ArrayList<>(List.of(Configuration.getFieldFromId("Field.actualWork"))));
            project.markSaved(); undo.clear();
            result[0] = new Fixture(project, task, List.copyOf(assignments), undo, reference, cache, sheet, row, column, start, end);
        }); return result[0];
    }

    private record Fixture(Project project, NormalTask task, List<Assignment> assignments, DataFactoryUndoController undo,
        ReferenceNodeModelCache reference, NodeModelCache cache, TimeSpreadSheet sheet, int row, int column, long start, long end) implements AutoCloseable {
        TimeSpreadSheetModel model() { return (TimeSpreadSheetModel) sheet.getModel(); }
        public void close() throws Exception { SwingUtilities.invokeAndWait(() -> { sheet.cleanUp(); cache.close(); reference.close(); project.dispose(); }); }
    }

    private static void saveNativeProject(Project project, Path file) throws Exception {
        var local = new com.microproject.session.LocalSession();
        local.setJobQueue(new com.microproject.job.JobQueue("aggregate actual work save", false));
        var completed = new CountDownLatch(1); var terminal = new CountDownLatch(1); var callback = new AtomicBoolean();
        var options = new com.microproject.session.SaveOptions(); options.setLocal(true); options.setSaveAs(true);
        options.setFileName(file.toString()); options.setImporter(com.microproject.session.LocalSession.MPO_PROJECT_IMPORTER);
        options.setPostSaving(value -> { callback.set(value == project && SwingUtilities.isEventDispatchThread() && Files.isRegularFile(file)); completed.countDown(); });
        var job = local.getSaveProjectJob(List.of(project), options); job.addCompletionRunnable(terminal::countDown); job.execute();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        assertTrue(completed.await(15, TimeUnit.SECONDS), "real native save completion");
        assertTrue(terminal.await(Math.max(0L, deadline - System.nanoTime()), TimeUnit.NANOSECONDS));
        assertTrue(callback.get());
    }
}

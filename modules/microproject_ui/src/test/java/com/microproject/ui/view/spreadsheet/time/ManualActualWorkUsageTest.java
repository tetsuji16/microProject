/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet.time;

import static com.microproject.view.configuration.SpreadSheetCategories.timeSpreadsheetCategory;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.event.MouseEvent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.SwingDispatchExtension;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetFieldArray;

/** #3710: entry permission depends on the task owning a period of Actual Work. */
@ExtendWith(SwingDispatchExtension.class)
class ManualActualWorkUsageTest {
    private static final long HOUR = 3_600_000L;
    private static final long MONDAY = Instant.parse("2030-03-04T00:00:00Z").toEpochMilli();

    static Stream<Arguments> blockedRoutes() {
        return Stream.of("task-parent", "task-assignment", "resource-assignment")
            .flatMap(row -> Stream.of("editor", "model", "field").map(route -> Arguments.of(row, route)));
    }

    @ParameterizedTest(name = "manual {0}: {1}")
    @MethodSource("blockedRoutes")
    void manualTimePhasedActualWorkCannotBeAuthored(String rowKind, String route) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try (Fixture f = fixture(rowKind, true, "Field.actualWork")) {
                Object value = f.model().getValueAt(f.row, f.column);
                var context = f.model().getFieldContext().copy();
                var before = snapshot(f);
                boolean editable = f.model().isCellEditable(f.row, f.column);
                boolean opened = false;
                switch (route) {
                    case "editor" -> opened = type(f, "3");
                    // A direct table-value write also reaches the same boundary as a cell commit.
                    case "model" -> f.model().setValueAt("3", f.row, f.column);
                    case "field" -> Configuration.getFieldFromId("Field.actualWork").setValue(f.target, f.sheet, "3", context);
                    default -> throw new AssertionError(route);
                }
                boolean didOpen = opened;
                assertAll(() -> assertFalse(editable, "manual period must be read-only"),
                    () -> assertFalse(didOpen, "manual period must not open an editor"),
                    () -> assertEquals(value, f.model().getValueAt(f.row, f.column), "displayed actual work"),
                    () -> assertEquals(before, snapshot(f), "task/assignment values, dates, history, revision and dirty unchanged"),
                    () -> assertFalse(f.undo.canUndo(), "refused entry has no Undo"),
                    () -> assertFalse(f.undo.canRedo(), "refused entry has no Redo"));
            } catch (Exception failure) { throw new AssertionError(failure); }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"task-parent", "task-assignment", "resource-assignment"})
    void automaticTimePhasedActualWorkRemainsEditable(String rowKind) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try (Fixture f = fixture(rowKind, false, "Field.actualWork")) {
                assertTrue(f.model().isCellEditable(f.row, f.column));
                assertTrue(type(f, "3"));
                assertEquals(3 * HOUR, millis(f.model().getValueAt(f.row, f.column)));
                assertEquals(3 * HOUR, Duration.millis(f.assignment.getActualWork(null)));
            }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"task-parent", "task-assignment", "resource-assignment"})
    void manualScalarActualWorkRemainsEditable(String rowKind) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try (Fixture f = fixture(rowKind, true, "Field.actualWork")) {
                var field = Configuration.getFieldFromId("Field.actualWork");
                assertFalse(field.isReadOnly(f.target, null));
                field.setValue(f.target, f.sheet, "3", null);
                assertEquals(3 * HOUR, Duration.millis(f.assignment.getActualWork(null)));
            } catch (Exception failure) { throw new AssertionError(failure); }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"task-parent", "task-assignment", "resource-assignment"})
    void editorOpenedBeforeManualModeCannotCommitAfterModeChanges(String rowKind) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try (Fixture f = fixture(rowKind, false, "Field.actualWork")) {
                assertTrue(type(f, "1"));
                assertEquals(HOUR, Duration.millis(f.assignment.getActualWork(null)));
                assertTrue(f.sheet.editCellAt(f.row, f.sheet.convertColumnIndexToView(f.column),
                    new MouseEvent(f.sheet, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 0, 0, 2, false)));
                ((JTextField) f.sheet.getEditorComponent()).setText("3");
                f.task.setManuallyScheduled(true);
                f.project.markSaved();
                f.undo.clear();
                var before = snapshot(f);
                assertFalse(f.model().isCellEditable(f.row, f.column));
                if (f.sheet.isEditing()) f.sheet.getCellEditor().stopCellEditing();
                assertEquals(before, snapshot(f), "commit after mode change cannot change recorded actuals or history");
            }
        });
    }

    private static boolean type(Fixture f, String text) {
        boolean opened = f.sheet.editCellAt(f.row, f.sheet.convertColumnIndexToView(f.column),
            new MouseEvent(f.sheet, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 0, 0, 2, false));
        if (opened) {
            ((JTextField) f.sheet.getEditorComponent()).setText(text);
            assertTrue(f.sheet.getCellEditor().stopCellEditing());
        }
        return opened;
    }

    private static Snapshot snapshot(Fixture f) {
        return new Snapshot(Duration.millis(f.task.getActualWork(null)), Duration.millis(f.assignment.getActualWork(null)),
            Duration.millis(f.task.getWork(null)), Duration.millis(f.assignment.getWork(null)),
            f.task.getStart(), f.task.getEnd(), f.task.getActualStart(), f.task.getActualFinish(),
            f.task.getPercentComplete(), f.project.getMutationState().revision(), f.project.isDirty(),
            f.project.isGroupDirty(), f.assignment.getStart(), f.assignment.getEnd(),
            f.assignment.getActualStart(), millis(f.model().getValueAt(f.row, f.column)),
            List.copyOf(f.undo.getEditNames()));
    }

    private record Snapshot(long taskActual, long assignmentActual, long taskWork, long assignmentWork,
            long start, long finish, long actualStart, long actualFinish, double percent,
            long revision, boolean dirty, boolean groupDirty, long assignmentStart, long assignmentFinish,
            long assignmentActualStart, long bucketActual, List<String> history) { }

    private static long millis(Object value) {
        return value == null ? 0L : Duration.millis(((Duration) value).getEncodedMillis());
    }

    private static Fixture fixture(String rowKind, boolean manual, String fieldId) {
        var undo = new DataFactoryUndoController();
        var pool = ResourcePool.createRourcePool("manual usage actual", undo);
        var project = Project.createProject(pool, undo);
        project.initialize(false, false);
        project.setStart(MONDAY + 8 * HOUR);
        project.setStartConstraint(MONDAY + 8 * HOUR);
        NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
        task.setDuration(16 * HOUR);
        var resource = pool.createScriptedResource();
        Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, project);
        project.recalculate();
        task.setManuallyScheduled(manual);
        boolean taskUsage = rowKind.startsWith("task-");
        var reference = taskUsage ? NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel())
            : NodeModelCacheFactory.createResourceNodeModelCache(pool, project.getResourceModel());
        var cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference,
            taskUsage ? "TaskUsageDetail" : "ResourceUsageDetail", null);
        cache.update();
        var sheet = new TimeSpreadSheet(project);
        sheet.setSpreadSheetCategory(timeSpreadsheetCategory);
        var work = Configuration.getFieldFromId("Field.work");
        var style = SpreadSheetFieldArray.getConfiguredFromId(timeSpreadsheetCategory, "Spreadsheet.TaskUsage.default").getCellStyle();
        sheet.setCache(cache, new ArrayList<>(List.of(work)), style, null);
        sheet.setCoord(new CoordinatesConverter(project));
        sheet.createDefaultColumnsFromModel();
        var model = (TimeSpreadSheetModel) sheet.getModel();
        Object target = rowKind.endsWith("parent") ? task : assignment;
        int row = 0;
        while (row < model.getRowCount() && model.getNode(row).getNode().getImpl() != target) row++;
        assertTrue(row < model.getRowCount(), "actual usage row must exist");
        int column = 1;
        while (column < model.getColumnCount() && millis(model.getValueAt(row, column)) == 0L) column++;
        assertTrue(column < model.getColumnCount(), "actual working period must exist");
        model.setFieldArray(new ArrayList<>(List.of(Configuration.getFieldFromId(fieldId))));
        project.markSaved();
        undo.clear();
        return new Fixture(project, task, assignment, target, undo, reference, cache, sheet, row, column);
    }

    private record Fixture(Project project, NormalTask task, Assignment assignment, Object target,
            DataFactoryUndoController undo, ReferenceNodeModelCache reference, NodeModelCache cache,
            TimeSpreadSheet sheet, int row, int column) implements AutoCloseable {
        TimeSpreadSheetModel model() { return (TimeSpreadSheetModel) sheet.getModel(); }
        @Override public void close() {
            sheet.cleanUp();
            cache.close();
            reference.close();
            project.dispose();
        }
    }
}

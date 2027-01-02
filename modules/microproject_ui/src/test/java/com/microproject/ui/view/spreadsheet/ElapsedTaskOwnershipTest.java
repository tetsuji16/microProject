/*
 * MIT License
 * Copyright (c) 2027 microProject
 */
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.FieldDictionary;
import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.field.Field;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

/** Baseline contract, not a claim of a completed elapsed implementation. */
class ElapsedTaskOwnershipTest {
    private static final long HOUR = 3_600_000L;
    private static final long START = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();

    @ParameterizedTest
    @CsvSource({"true,false,1ed,24,ELAPSED_DAYS","false,false,2ed,48,ELAPSED_DAYS",
                "false,true,2ed,48,ELAPSED_DAYS","true,false,12eh,12,ELAPSED_HOURS"})
    void durationCellHasOneElapsedSpanThroughUndoAndMpo(
            boolean manual, boolean assigned, String input, int hours, String unit) throws Exception {
        var undo = new DataFactoryUndoController();
        var pool = ResourcePool.createRourcePool("typed-elapsed", undo);
        pool.setLocal(true);
        var project = Project.createProject(pool, undo);
        project.initialize(false, false);
        project.setStart(START);
        project.setStartConstraint(START);
        var target = (NormalTask) project.createLocalTaskNode(null).getImpl();
        target.setName("Elapsed candidate");
        target.setDuration(8 * HOUR);
        if (manual) {
            target.setManuallyScheduled(true);
            target.setManualDates(START, START + 9 * HOUR);
        }
        if (assigned) AssignmentService.getInstance().newAssignment(target,
            pool.newResourceInstance(), 1.0D, 0L, this);
        var other = (NormalTask) project.createLocalTaskNode(null).getImpl();
        other.setName("Control");
        other.setDuration(8 * HOUR);
        project.recalculate();
        var otherBefore = snapshot(other);
        long targetStart = target.getStart();
        var before = snapshot(target);
        var sheet = sheet(project);
        undo.clear();
        try {
            edit(sheet, target, input);
            var after = snapshot(target);
            System.out.println("ELAPSED-DIAG before " + before);
            System.out.println("ELAPSED-DIAG after " + after);
            assertTrue(undo.canUndo(), "duration cell edit must be recorded");
            SwingUtilities.invokeAndWait(undo::undo);
            var undone = snapshot(target);
            SwingUtilities.invokeAndWait(undo::redo);
            var redone = snapshot(target);
            Project reopened = reopen(project);
            try {
                var loaded = (NormalTask) reopened.findByUniqueId(target.getUniqueId());
                assertNotNull(loaded);
                System.out.println("ELAPSED-DIAG reopened " + snapshot(loaded));
                int expectedUnit = unit.equals("ELAPSED_DAYS") ? TimeUnit.ELAPSED_DAYS : TimeUnit.ELAPSED_HOURS;
                assertAll(
                    () -> assertEquals(targetStart, target.getStart()),
                    () -> assertEquals(targetStart + hours * HOUR, target.getEnd()),
                    () -> assertEquals(hours * HOUR, taskDisplayMillis(target)),
                    () -> assertEquals(expectedUnit, target.getDurationDisplayUnit()),
                    () -> assertEquals(before, undone, "Undo restores authored type, span and labor"),
                    () -> assertEquals(after, redone, "Redo restores the same task and labor facts"),
                    () -> assertEquals(after, snapshot(loaded), "MPO preserves the same span/unit/labor facts"),
                    () -> assertEquals(otherBefore, snapshot(other), "other task unchanged"),
                    () -> assertEquals(otherBefore, snapshot((NormalTask) reopened.findByUniqueId(other.getUniqueId())), "other task reopens unchanged"),
                    () -> assertAssignmentBounds(target),
                    () -> assertAssignmentBounds(loaded));
            } finally { reopened.dispose(); }
        } finally { project.dispose(); }
    }

    @ParameterizedTest
    @CsvSource({"1d,8,9,false","0d,0,0,false","1d?,8,9,true"})
    void workingZeroAndEstimatedDurationKeepTheirMeaning(String input,int workingHours,int wallHours,boolean estimated) throws Exception {
        var undo = new DataFactoryUndoController();
        var project=Project.createProject(ResourcePool.createRourcePool("elapsed-control",undo),undo);
        project.initialize(false,false);
        project.setStart(START);
        project.setStartConstraint(START);
        var target=(NormalTask)project.createLocalTaskNode(null).getImpl();
        target.setDuration(8*HOUR);
        target.setManuallyScheduled(true);
        target.setManualDates(START,START+9*HOUR);
        project.recalculate();
        try {
            edit(sheet(project),target,input);
            assertAll(
                () -> assertEquals(START,target.getStart()),
                () -> assertEquals(START+wallHours*HOUR,target.getEnd()),
                () -> assertEquals(workingHours*HOUR,taskDisplayMillis(target)),
                () -> assertEquals(estimated,target.isEstimated()),
                () -> assertEquals(workingHours==0,target.isMilestone()));
        } finally { project.dispose(); }
    }

    @Test
    void genuineManualZeroLaborDoesNotTurnIntoSyntheticWorkAfterElapsedEdit() throws Exception {
        Path source = Path.of("..","microproject_exchange","testdata","mpxj","project2019","task-links-project2019-mpp14.mpp");
        if (!Files.isRegularFile(source))
            source = Path.of("modules","microproject_exchange","testdata","mpxj","project2019","task-links-project2019-mpp14.mpp");
        assertTrue(Files.isRegularFile(source), source.toString());
        byte[] original = Files.readAllBytes(source);
        Project project = new MspImporter().importProject(source.toAbsolutePath().toString(), (done,label) -> {});
        try {
            var target = (NormalTask) project.findByUniqueId(1L);
            assertNotNull(target);
            assertTrue(target.isManuallyScheduled());
            assertFalse(target.hasRealAssignments());
            assertEquals(0L, target.getWork(null));
            long start = target.getStart();
            var before = snapshot(target);
            var sheet = sheet(project);
            edit(sheet,target,"1ed");
            var after = snapshot(target);
            Project reopened = reopen(project);
            try {
                var row = (NormalTask) reopened.findByUniqueId(1L);
                assertNotNull(row);
                System.out.println("ELAPSED-DIAG genuine-before " + before);
                System.out.println("ELAPSED-DIAG genuine-after " + after);
                System.out.println("ELAPSED-DIAG genuine-reopen " + snapshot(row));
                assertAll(
                    () -> assertEquals(start, target.getStart()),
                    () -> assertEquals(start + 24*HOUR, target.getEnd()),
                    () -> assertEquals(24*HOUR, taskDisplayMillis(target)),
                    () -> assertEquals(TimeUnit.ELAPSED_DAYS, target.getDurationDisplayUnit()),
                    () -> assertEquals(0L, target.getWork(null)),
                    () -> assertEquals(0L, row.getWork(null)),
                    () -> assertEquals(0L, ((Assignment) row.getAssignments().getFirst()).getWork(null)),
                    () -> assertEquals(after, snapshot(row), "unassigned zero labor and span do not change on reload"),
                    () -> assertAssignmentBounds(target),
                    () -> assertAssignmentBounds(row));
            } finally { reopened.dispose(); }
            assertArrayEquals(original, Files.readAllBytes(source));
        } finally { project.dispose(); }
    }

    private static void assertAssignmentBounds(NormalTask task) {
        for (Object value : task.getAssignments()) {
            var row = (Assignment) value;
            assertTrue(row.getEnd() >= row.getStart());
            assertTrue(row.getStart() >= task.getStart(), "assignment begins before task: " + snapshot(task));
            assertTrue(row.getEnd() <= task.getEnd(), "assignment exceeds elapsed span: " + snapshot(task));
        }
    }

    private static long taskDisplayMillis(NormalTask task) {
        return Duration.millis(task.getDurationForDisplay().getEncodedMillis());
    }

    private static List<Object> snapshot(NormalTask task) {
        List<Object> r = new ArrayList<>(List.of(task.getStart(),task.getEnd(),task.getRawDuration(),
            taskDisplayMillis(task),task.getDurationDisplayUnit(),task.getWork(null),
            task.getActualWork(null),task.getRemainingWork(),task.getActualStart(),task.getActualFinish(),
            task.getPercentComplete(), task.getConstraintTypeKind(), task.isManuallyScheduled()));
        for (Object value : task.getAssignments()) {
            var row = (Assignment) value;
            r.add(List.of(row.getStart(),row.getEnd(),row.getDurationMillis(),row.getWork(null),
                row.getActualWork(null),row.getRemainingWork(),row.getActualStart(),row.getActualFinish()));
        }
        return r;
    }

    private static Project reopen(Project project) throws Exception {
        var bytes = new ByteArrayOutputStream();
        var io = new MpoFileImporter();
        assertTrue(io.saveProject(project, bytes));
        return io.loadProject(new ByteArrayInputStream(bytes.toByteArray()));
    }

    private static SpreadSheet sheet(Project project) throws Exception {
        SpreadSheet[] result = new SpreadSheet[1];
        SwingUtilities.invokeAndWait(() -> {
            var sheet = new SpreadSheet();
            sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
            NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
                NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "elapsed-contract", null);
            SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
                "Spreadsheet.Task.entry", true);
            var fields = new ArrayList<Field>();
            fields.add(FieldDictionary.getInstance().getFieldFromId("Field.name"));
            fields.add(FieldDictionary.getInstance().getFieldFromId("Field.duration"));
            fields.add(FieldDictionary.getInstance().getFieldFromId("Field.start"));
            fields.add(FieldDictionary.getInstance().getFieldFromId("Field.finish"));
            sheet.setFieldArray(fields);
            cache.update();
            result[0] = sheet;
        });
        return result[0];
    }

    private static void edit(SpreadSheet sheet, NormalTask target, String input) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var model=(SpreadSheetModel) sheet.getModel();
            var node=sheet.getCache().getModel().search(target);
            int row=model.findGraphicNodeRow(sheet.getCache().getGraphicNode(node));
            assertTrue(row>=0);
            int column=-1;
            for (int c=0;c<sheet.getColumnCount();c++)
                if (((Field)sheet.getColumnModel().getColumn(c).getIdentifier()).getId().equals("Field.duration"))
                    column=sheet.convertColumnIndexToModel(c);
            assertTrue(column>=0);
            model.setValueAt(input,row,column);
        });
    }
}

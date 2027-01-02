/*******************************************************************************
 * MIT License
 * Copyright (c) 2027 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

class NonworkingProjectStartImportTest {
    @RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
    @TempDir Path folder;

    @org.junit.jupiter.api.BeforeAll
    static void recordEnvironment() {
        String locale = java.util.Locale.getDefault().getLanguage();
        String expected = System.getProperty("qa.expectedLocale");
        if (expected != null) assertEquals(expected, locale);
        System.out.println("QA4270 locale=" + locale + " testTimeZone=" + System.getProperty("microproject.testTimeZone"));
    }

    @org.junit.jupiter.api.Test
    void aNewReversedScheduleCannotReplaceAValidMpo() throws Exception {
        long start = Instant.parse("2026-06-08T08:00:00Z").toEpochMilli();
        var undo = new DataFactoryUndoController();
        Project project = Project.createProject(ResourcePool.createRourcePool("protected", undo), undo);
        project.initialize(false, false);
        project.setStart(start);
        project.setStartConstraint(start);
        NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
        task.setUniqueId(101L);
        task.setName("Ordinary");
        task.setDuration(3_600_000L);
        project.recalculate();
        Path file = folder.resolve("protected.mpo");
        save(project, file);
        byte[] original = Files.readAllBytes(file);
        task.restoreMpoDates(start, start - 1);
        var stream = new java.io.ByteArrayOutputStream();
        assertThrows(java.io.IOException.class, () -> new MpoFileImporter().saveProject(project, stream));
        assertEquals(0, stream.size());
        var writer = new MpoFileImporter();
        writer.setProject(project);
        writer.setFileName(file.toString());
        assertThrows(java.io.IOException.class, writer::exportFile);
        assertArrayEquals(original, Files.readAllBytes(file));
        assertEquals(start + 3_600_000L, load(file).findByUniqueId(101L).getEnd());
    }

    // These two files were saved by the unmodified 3c57d4f writer, not manufactured by the repair.
    @ParameterizedTest
    @CsvSource({"assigned","unassigned"})
    void olderInvalidMpoReopens(String fixture) throws Exception {
        Path old = folder.resolve(fixture+".mpo");
        try (var in = getClass().getResourceAsStream("/legacy-zero-duration/"+fixture+".mpo")) {
            assertNotNull(in);
            Files.copy(in, old);
        }
        byte[] before = Files.readAllBytes(old);
        MpoFileImporter importer = new MpoFileImporter();
        importer.setProjectFactory(ProjectFactory.getInstance());
        importer.setFileName(old.toString());
        importer.importFile();
        NormalTask task = (NormalTask) opened.open(importer.getProject()).findByUniqueId(101L);
        assertEquals(Instant.parse("2026-06-05T17:30:00Z").toEpochMilli(), task.getStart());
        assertEquals(task.getStart(), task.getEnd());
        assertEquals(0L, task.getDurationMillis());
        assertEquals(0L, task.getActualWork(null));
        assertEquals(0L, task.getWork(null));
        assertRecoveredAssignmentPoint(task, fixture);
        Path repaired = folder.resolve("repaired-"+fixture+".mpo");
        save(task.getProject(), repaired);
        NormalTask reopened = (NormalTask) load(repaired).findByUniqueId(101L);
        assertEquals(task.getStart(), reopened.getStart());
        assertEquals(task.getEnd(), reopened.getEnd());
        assertEquals(0L, reopened.getDurationMillis());
        assertEquals(0L, reopened.getActualWork(null));
        assertEquals(0L, reopened.getWork(null));
        assertRecoveredAssignmentPoint(reopened, fixture);
        assertArrayEquals(before, Files.readAllBytes(old));
    }

    private static void assertRecoveredAssignmentPoint(NormalTask task, String fixture) {
        long point = Instant.parse("2026-06-05T17:30:00Z").toEpochMilli();
        assertEquals(1, task.getAssignments().size(), "one persisted assignment in each fixture");
        var row = (com.microproject.model.assignment.Assignment) task.getAssignments().iterator().next();
        assertEquals("unassigned".equals(fixture), row.isDefault());
        assertEquals(point, row.getStart(), fixture + " assignment start");
        assertEquals(point, row.getEnd(), fixture + " assignment end");
        assertEquals(point, row.getFinish(), fixture + " assignment finish");
        assertEquals(0L, row.getDurationMillis());
        assertEquals(0L, row.getWork(null));
        assertEquals(0L, row.getActualWork(null));
        assertEquals(0L, row.getActualStart());
        assertEquals(0L, row.getActualFinish());
        System.out.println("QA4270 legacy " + fixture + " task=" + point + " assignment=" + row.getStart() + "/" + row.getEnd());
    }

    @ParameterizedTest
    @CsvSource({"PT0H0M0S,false,true","PT1H0M0S,false,false","missing,false,false","PT0H0M0S,true,false"})
    void onlyExplicitZeroProjectionMayRepairAndSiblingIsPreserved(String duration, boolean historical, boolean accepted) throws Exception {
        long start = Instant.parse("2026-06-05T17:30:00Z").toEpochMilli();
        long oldFinish = Instant.parse("2026-06-05T17:00:00Z").toEpochMilli();
        var undo = new DataFactoryUndoController();
        Project project = Project.createProject(ResourcePool.createRourcePool("two", undo), undo);
        project.initialize(false, false);
        project.setStart(start);
        project.setStartConstraint(start);
        NormalTask zero = (NormalTask) project.createLocalTaskNode(null).getImpl();
        zero.setUniqueId(101L);
        zero.setName("Zero");
        zero.setDuration(0L);
        NormalTask ordinary = (NormalTask) project.createLocalTaskNode(null).getImpl();
        ordinary.setUniqueId(102L);
        ordinary.setName("Ordinary");
        ordinary.setDuration(3_600_000L);
        project.recalculate();
        long otherStart = ordinary.getStart(), otherFinish = ordinary.getEnd();
        byte[] xml = ("""
            <Project xmlns="http://schemas.microsoft.com/project"><Tasks><Task><UID>101</UID>
            <Start>2026-06-05T17:30:00</Start><Finish>2026-06-05T17:00:00</Finish>%s%s
            </Task></Tasks><Assignments><Assignment><UID>1</UID><TaskUID>101</TaskUID>
            <ResourceUID>-65535</ResourceUID><Start>2026-06-05T17:30:00</Start><Finish>2026-06-05T17:00:00</Finish>
            </Assignment></Assignments></Project>
            """.formatted("missing".equals(duration) ? "" : "<Duration>"+duration+"</Duration>",
                 historical ? "<ActualWork>PT1H0M0S</ActualWork>" : ""))
            .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] sidecar = ("""
            {"version":1,"tasks":[{"taskUid":101,"constraintType":0,"constraintDate":0,"start":%d,"finish":%d,"actualStart":0},
            {"taskUid":102,"constraintType":0,"constraintDate":0,"start":%d,"finish":%d,"actualStart":0}]}
            """.formatted(start, oldFinish, otherStart, otherFinish)).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (accepted) {
            MpoTaskSchedulesJson.restoreTaskSchedules(project, sidecar, xml);
            assertEquals(start, zero.getStart());
            assertEquals(start, zero.getEnd());
            Path file = folder.resolve("sibling.mpo");
            save(project, file);
            var reopened = load(file);
            assertEquals(start, reopened.findByUniqueId(101L).getEnd());
            assertEquals(otherStart, reopened.findByUniqueId(102L).getStart());
            assertEquals(otherFinish, reopened.findByUniqueId(102L).getEnd());
            assertEquals(3_600_000L, reopened.findByUniqueId(102L).getDurationMillis());
        } else {
            assertThrows(java.io.IOException.class, () -> MpoTaskSchedulesJson.restoreTaskSchedules(project, sidecar, xml));
        }
        assertEquals(otherStart, ordinary.getStart());
        assertEquals(otherFinish, ordinary.getEnd());
        assertEquals(3_600_000L, ordinary.getDurationMillis());
    }

    @ParameterizedTest
    @CsvSource({"false","true"})
    void importedAggregateOnZeroDurationKeepsActualsAndWork(boolean completed) throws Exception {
        long start = Instant.parse("2026-06-05T17:30:00Z").toEpochMilli();
        var undo = new DataFactoryUndoController();
        var pool = ResourcePool.createRourcePool("aggregate", undo);
        var project = Project.createProject(pool, undo);
        project.initialize(false, false);
        project.setStart(start);
        project.setStartConstraint(start);
        var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
        task.setUniqueId(101L);
        task.setName("Aggregate");
        task.setDuration(0L);
        var row = AssignmentService.getInstance().newAssignment(task, pool.newResourceInstance(), 1D, 0L, this, true);
        task.setDuration(0L);
        project.recalculate();
        assertEquals(0L, row.getDurationMillis());
        var recorded = new com.microproject.model.assignment.Assignment.ImportedAggregateWork(
            3_600_000L, completed ? 3_600_000L : 0L, completed ? 0L : 3_600_000L, 0,
            completed ? start : null, completed ? start : null);
        row.restoreImportedAggregateWork(recorded);
        assertEquals(recorded, row.getImportedAggregateWork());
        assertEquals(3_600_000L, row.getWork(null));
        assertEquals(completed ? 3_600_000L : 0L, row.getActualWork(null));
        project.recalculate();
        assertEquals(recorded, row.getImportedAggregateWork());
        assertEquals(start, task.getStart());
        assertEquals(start, task.getEnd());
        // This one-row aggregate shape is not the admitted native 11-row legacy format.
        // A refusal must be lossless instead of inventing a distribution or discarding actuals.
        var bytes = new java.io.ByteArrayOutputStream();
        assertThrows(java.io.IOException.class, () -> new MpoFileImporter().saveProject(project, bytes));
        assertEquals(0, bytes.size());
        assertEquals(recorded, row.getImportedAggregateWork());
        assertEquals(3_600_000L, row.getWork(null));
        assertEquals(completed ? 3_600_000L : 0L, row.getActualWork(null));
        assertEquals(completed ? start : 0L, row.getActualStart());
        assertEquals(completed ? start : 0L, row.getActualFinish());
    }

    @org.junit.jupiter.api.Test
    void dependentAndReverseZeroOffsetsUseTheirChosenAnchor() throws Exception {
        long start = Instant.parse("2026-06-05T17:30:00Z").toEpochMilli();
        long next = Instant.parse("2026-06-08T09:00:00Z").toEpochMilli();
        var undo = new DataFactoryUndoController();
        var project = Project.createProject(ResourcePool.createRourcePool("offset", undo), undo);
        project.initialize(false, false);
        project.setStart(start);
        project.setStartConstraint(start);
        var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
        task.setName("Zero");
        task.setDuration(0L);
        project.recalculate();
        assertEquals(next, task.calcOffsetFrom(start, next, true, true, true));
        assertEquals(-start, task.calcOffsetFrom(-start, -next, true, true, true));
        assertEquals(-start, task.calcOffsetFrom(-start, -next, false, false, false));
        var predecessor = (NormalTask) project.createLocalTaskNode(null).getImpl();
        predecessor.setName("Work");
        predecessor.setDuration(3_600_000L);
        com.microproject.model.dependency.DependencyService.getInstance().newDependency(predecessor, task,
            com.microproject.model.dependency.DependencyType.Kind.FS, 0L, project);
        project.recalculate();
        assertEquals(predecessor.getEnd(), task.getStart());
        assertEquals(task.getStart(), task.getEnd());
    }

    @ParameterizedTest
    @CsvSource({"3600000","28800000"})
    void delayedAssignmentRemainsAZeroPoint(long delay) throws Exception {
        long start = Instant.parse("2026-06-05T17:30:00Z").toEpochMilli();
        var undo = new DataFactoryUndoController();
        var pool = ResourcePool.createRourcePool("delay", undo);
        var project = Project.createProject(pool, undo);
        project.initialize(false, false);
        project.setStart(start);
        project.setStartConstraint(start);
        var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
        task.setDuration(0L);
        var row = AssignmentService.getInstance().newAssignment(task, pool.newResourceInstance(), 1D, 0L, this, true);
        task.setDuration(0L);
        row.setDelay(delay);
        project.recalculate();
        assertEquals(0L, row.getDurationMillis());
        assertEquals(row.getStart(), row.getEnd());
        assertEquals(0L, row.getWork(null));
        assertEquals(row.getEnd(), task.getEnd());
        assertTrue(task.getStart() <= task.getEnd());
    }

    @ParameterizedTest
    @CsvSource({"duplicateRawUid","duplicateSidecarUid","sidecarActualFinish","assignmentWork","assignmentActual","missingAssignment","assignmentTimephased","sidecarUnassignedWork"})
    void malformedOrHistoricalZeroProjectionIsNotRepaired(String variant) throws Exception {
        long start = Instant.parse("2026-06-05T17:30:00Z").toEpochMilli();
        long finish = Instant.parse("2026-06-05T17:00:00Z").toEpochMilli();
        var undo = new DataFactoryUndoController();
        var project = Project.createProject(ResourcePool.createRourcePool("malformed", undo), undo);
        project.initialize(false, false);
        project.setStart(start);
        project.setStartConstraint(start);
        var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
        task.setUniqueId(101L);
        task.setDuration(0L);
        project.recalculate();
        String taskXml = "<Task><UID>101</UID><Start>2026-06-05T17:30:00</Start><Finish>2026-06-05T17:00:00</Finish><Duration>PT0H0M0S</Duration></Task>";
        String assignment = "<Assignment><UID>1</UID><TaskUID>101</TaskUID><ResourceUID>-65535</ResourceUID>"
            + "<Start>2026-06-05T17:30:00</Start><Finish>2026-06-05T17:00:00</Finish>"
            + ("assignmentWork".equals(variant) ? "<Work>PT1H0M0S</Work>" : "")
            + ("assignmentActual".equals(variant) ? "<ActualFinish>2026-06-05T17:30:00</ActualFinish>" : "")
            + ("assignmentTimephased".equals(variant) ? "<TimephasedData/>" : "") + "</Assignment>";
        String xml = "<Project xmlns='http://schemas.microsoft.com/project'><Tasks>" + taskXml
            + ("duplicateRawUid".equals(variant) ? taskXml.replace("PT0H0M0S","PT1H0M0S") : "") + "</Tasks>"
            + ("missingAssignment".equals(variant) ? "" : "<Assignments>"+assignment+"</Assignments>") + "</Project>";
        String row = """
            {"taskUid":101,"constraintType":0,"constraintDate":0,"start":%d,"finish":%d,"actualStart":0%s}
            """.formatted(start, finish, "sidecarActualFinish".equals(variant) ? ",\"actualFinish\":"+start
                : "sidecarUnassignedWork".equals(variant) ? ",\"unassignedWork\":3600000" : "");
        String sidecar = "{\"version\":1,\"tasks\":["+row+("duplicateSidecarUid".equals(variant)? ","+row : "")+"]}";
        assertThrows(java.io.IOException.class, () -> MpoTaskSchedulesJson.restoreTaskSchedules(project,
            sidecar.getBytes(java.nio.charset.StandardCharsets.UTF_8), xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertEquals(start, task.getStart());
        assertEquals(start, task.getEnd());
    }

    @ParameterizedTest
    @CsvSource({"duration,500", "percentComplete,0.25", "delay,3600000", "levelingDelay,3600000"})
    void laterExactAssignmentEvidenceCannotContradictRecoveredMoment(String field, double value) throws Exception {
        Path source = folder.resolve("source.mpo");
        try (var in = getClass().getResourceAsStream("/legacy-zero-duration/assigned.mpo")) {
            assertNotNull(in);
            Files.copy(in, source);
        }
        byte[] before = Files.readAllBytes(source);
        byte[] raw;
        try (var zip = new java.util.zip.ZipFile(source.toFile())) {
            raw = zip.getInputStream(zip.getEntry(MpoAssignmentExactValues.ENTRY)).readAllBytes();
        }
        var root = (tools.jackson.databind.node.ObjectNode) MpoFileImporter.readTree(raw);
        var row = (tools.jackson.databind.node.ObjectNode) root.path("assignments").get(0);
        assertEquals(0D, row.path(field).doubleValue());
        if (field.equals("percentComplete")) row.put(field, value);
        else row.put(field, (long) value);
        Path corrupted = folder.resolve("contradictory.mpo");
        MpoArchives.rewrite(source, corrupted, MpoAssignmentExactValues.ENTRY, MpoFileImporter.jsonBytes(root));
        byte[] corruptedBefore = Files.readAllBytes(corrupted);
        var failure = assertThrows(Exception.class, () -> load(corrupted));
        boolean contradiction = false;
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause.toString().contains("Conflicting exact values")) { contradiction = true; break; }
        }
        assertTrue(contradiction, failure.toString());
        assertArrayEquals(before, Files.readAllBytes(source));
        assertArrayEquals(corruptedBefore, Files.readAllBytes(corrupted));
    }

    private static void save(Project project, Path file) throws Exception {
        try (var stream = new FileOutputStream(file.toFile())) {
            assertTrue(new MpoFileImporter().saveProject(project, stream));
        }
    }

    private Project load(Path file) throws Exception {
        MpoFileImporter importer = new MpoFileImporter();
        importer.setProjectFactory(ProjectFactory.getInstance());
        importer.setFileName(file.toString());
        importer.importFile();
        return opened.open(importer.getProject());
    }

    @ParameterizedTest
    @CsvSource({"2026-06-05T17:30:00Z,false","2026-06-05T17:30:00Z,true",
        "2026-06-07T18:00:00Z,false","2026-06-07T18:00:00Z,true","2026-06-08T08:00:00Z,false"})
    void zeroDurationAtProjectStartSurvivesSave(String text, boolean assigned) throws Exception {
        long start = Instant.parse(text).toEpochMilli();
        var undo = new DataFactoryUndoController();
        Project project = Project.createProject(ResourcePool.createRourcePool("zero", undo), undo);
        project.initialize(false, false);
        project.setStart(start);
        project.setStartConstraint(start);
        NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
        task.setName("Milestone");
        task.setUniqueId(101L);
        task.setDuration(0L);
        if (assigned) {
            var resource = project.getResourcePool().newResourceInstance();
            resource.setName("Worker");
            AssignmentService.getInstance().newAssignment(task, resource, 1.0d, 0L, this);
            task.setDuration(0L);
        }
        project.recalculate();
        Path out = folder.resolve("old.mpo");
        try (var stream = new FileOutputStream(out.toFile())) {
            assertTrue(new MpoFileImporter().saveProject(project, stream));
        }
        byte[] bytes = Files.readAllBytes(out);
        assertEquals(start, task.getStart());
        assertEquals(start, task.getEnd());
        assertEquals(0L, task.getDurationMillis());
        assertEquals(0L, task.getWork(null));
        for (Object row : task.getAssignments()) {
            var assignment = (com.microproject.model.assignment.Assignment) row;
            assertEquals(start, assignment.getStart());
            assertEquals(start, assignment.getEnd());
        }
        MpoFileImporter importer = new MpoFileImporter();
        importer.setProjectFactory(ProjectFactory.getInstance());
        importer.setFileName(out.toString());
        importer.importFile();
        var actual = (NormalTask) opened.open(importer.getProject()).findByUniqueId(101L);
        assertEquals(start, actual.getStart());
        assertEquals(start, actual.getEnd());
        assertEquals(0L, actual.getDurationMillis());
        assertEquals(0L, actual.getWork(null));
        for (Object row : actual.getAssignments()) {
            var assignment = (com.microproject.model.assignment.Assignment) row;
            assertEquals(start, assignment.getStart());
            assertEquals(start, assignment.getEnd());
        }
        assertArrayEquals(bytes, Files.readAllBytes(out));
    }
}

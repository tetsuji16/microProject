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
        Path repaired = folder.resolve("repaired-"+fixture+".mpo");
        save(task.getProject(), repaired);
        NormalTask reopened = (NormalTask) load(repaired).findByUniqueId(101L);
        assertEquals(task.getStart(), reopened.getStart());
        assertEquals(task.getEnd(), reopened.getEnd());
        assertEquals(0L, reopened.getDurationMillis());
        assertArrayEquals(before, Files.readAllBytes(old));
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
            </Task></Tasks></Project>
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

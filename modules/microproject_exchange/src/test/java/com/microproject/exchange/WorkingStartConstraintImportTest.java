/*******************************************************************************
 * MIT License
 * Copyright (c) 2027 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.schedule.ConstraintType;
import com.microproject.testsupport.OpenedProjectContext;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class WorkingStartConstraintImportTest {
    @RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
    @TempDir Path dir;

    @ParameterizedTest
    @EnumSource(value=ConstraintType.Kind.class, names={"ASAP","SNLT","FNLT"})
    void rawWorkingTaskAndAssignmentDatesArePreservedDespiteNonworkingProjectHeader(ConstraintType.Kind kind) throws Exception {
        String xml = OpenDocumentProbe.ownerXml()
            .replace("2026-03-02", "2026-06-08")
            .replace("<StartDate>2026-06-08T08:00:00</StartDate>", "<StartDate>2026-06-07T18:00:00</StartDate>")
            .replace("</Task>", "<ConstraintType>" + kind.code() + "</ConstraintType>"
                + (kind == ConstraintType.Kind.ASAP ? "" : "<ConstraintDate>2026-06-09T17:00:00</ConstraintDate>")
                + "</Task>");
        Path source = Files.writeString(dir.resolve("authored.xml"), xml);
        byte[] original = Files.readAllBytes(source);
        var independent = new org.mpxj.reader.UniversalProjectReader().read(source.toFile());
        var sourceTask = independent.getTaskByUniqueID(1);
        assertEquals(java.time.LocalDateTime.parse("2026-06-08T08:00"), sourceTask.getStart());
        assertEquals(java.time.LocalDateTime.parse("2026-06-08T17:00"), sourceTask.getFinish());
        assertEquals(sourceTask.getStart(), sourceTask.getResourceAssignments().getFirst().getStart());
        assertEquals(sourceTask.getFinish(), sourceTask.getResourceAssignments().getFirst().getFinish());

        var importer = new MicrosoftImporter();
        importer.setFileName(source.toString());
        importer.importFile();
        Project project = opened.open(importer.getProject());
        assertSchedule(project, kind);
        project.recalculate();
        assertSchedule(project, kind);

        Path target = dir.resolve("reopen.mpo");
        try (var out = Files.newOutputStream(target)) {
            assertTrue(new MpoFileImporter().saveProject(project, out));
        }
        var nativeImporter = new MpoFileImporter();
        nativeImporter.setProjectFactory(ProjectFactory.getInstance());
        nativeImporter.setFileName(target.toString());
        nativeImporter.importFile();
        Project reopened = opened.open(nativeImporter.getProject());
        assertSchedule(reopened, kind);
        assertArrayEquals(original, Files.readAllBytes(source));
    }

    private static void assertSchedule(Project project, ConstraintType.Kind kind) {
        long start = Instant.parse("2026-06-08T08:00:00Z").toEpochMilli();
        long finish = Instant.parse("2026-06-08T17:00:00Z").toEpochMilli();
        var task = (NormalTask) project.findByUniqueId(1L);
        assertNotNull(task);
        assertEquals(kind, task.getConstraintTypeKind());
        assertEquals(start, task.getStart());
        assertEquals(finish, task.getEnd());
        assertEquals(28_800_000L, task.getDurationMillis());
        assertEquals(0L, task.getActualStart());
        assertEquals(kind == ConstraintType.Kind.ASAP ? 0L : Instant.parse("2026-06-09T17:00:00Z").toEpochMilli(), task.getConstraintDate());
        var row = (Assignment) task.getAssignments().getFirst();
        assertEquals(start, row.getStart());
        assertEquals(finish, row.getEnd());
        assertEquals(28_800_000L, row.getWork(null));
    }
}

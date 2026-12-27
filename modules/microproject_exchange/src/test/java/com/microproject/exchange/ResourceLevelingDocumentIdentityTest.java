/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import com.microproject.datatype.Duration;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourceLevelingService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

/** Same document name does not mean the same document, including when saving changed files. */
class ResourceLevelingDocumentIdentityTest {
    @RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
    @TempDir Path temporary;

    private record Document(Project project, ResourceImpl resource, NormalTask blocker,
                            NormalTask delayed, Path file) {}

    private Document create(String directory, int day) throws Exception {
        var undo = new DataFactoryUndoController();
        var pool = ResourcePool.createRourcePool("Leveling " + directory, undo);
        Project project = opened.open(Project.createProject(pool, undo));
        project.initialize(false, false);
        pool.addProject(project);
        project.setName("Plan");
        project.setStartDate(com.microproject.util.DateTime.calendarInstance(
                2030, java.util.Calendar.JUNE, day).getTimeInMillis());
        Path file = Files.createDirectories(temporary.resolve(directory)).resolve("Plan.mpo");
        project.setFileName(file.toString());
        ResourceImpl resource = pool.newResourceInstance();
        resource.setName("Engineer " + directory);
        NormalTask blocker = task(project, "Blocker " + directory);
        NormalTask delayed = task(project, "Delayed " + directory);
        AssignmentService.getInstance().newAssignment(blocker, resource, 1D, 0L, this);
        AssignmentService.getInstance().newAssignment(delayed, resource, 1D, 0L, this);
        project.recalculate();
        assertEquals(blocker.getStart(), delayed.getStart());
        assertEquals(0L, delayed.getLevelingDelay());
        Document document = new Document(project, resource, blocker, delayed, file);
        save(document);
        return document;
    }

    private NormalTask task(Project project, String name) {
        NormalTask task = project.createScriptedTask();
        task.setName(name);
        task.setManuallyScheduled(false);
        task.getCurrentSchedule().setStart(project.getStart());
        task.setDuration(Math.round(project.getDurationDefaults().millisPerDay()));
        return task;
    }

    private void save(Document document) throws Exception {
        try (var output = Files.newOutputStream(document.file)) {
            assertTrue(new MpoFileImporter().saveProject(document.project, output));
        }
        document.project.markSaved();
        assertFalse(document.project.needsSaving());
    }

    private void saveIfDirty(Document document) throws Exception {
        if (document.project.needsSaving()) save(document);
    }

    private Project reopen(Document document) throws Exception {
        try (InputStream input = Files.newInputStream(document.file)) {
            return opened.open(new MpoFileImporter().loadProject(input));
        }
    }

    @Test
    void bothSameNameDocumentsAreMarkedForSaveAndRetainLevelingOnNativeReopen() throws Exception {
        Document a = create("A", 3);
        Document b = create("B", 10);
        assertNotSame(a.project, b.project);
        assertEquals(a.project, b.project, "the fixture deliberately collides by name");
        assertEquals(a.file.getFileName(), b.file.getFileName());
        assertNotEquals(a.file, b.file);
        assertNotEquals(a.delayed.getStart(), b.delayed.getStart());
        byte[] priorA = Files.readAllBytes(a.file);
        byte[] priorB = Files.readAllBytes(b.file);
        long firstStart = a.delayed.getStart();
        long secondStart = b.delayed.getStart();
        var options = new ResourceLevelingService.Options(ResourceLevelingService.Order.STANDARD,
                false, true, Long.MIN_VALUE, Long.MAX_VALUE, false,
                ResourceLevelingService.Sensitivity.DAY, false, false);
        ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(List.of(a.resource, b.resource), options);
        assertEquals(2, plan.changes().size());
        assertTrue(plan.changes().stream().anyMatch(change -> change.task() == a.delayed));
        assertTrue(plan.changes().stream().anyMatch(change -> change.task() == b.delayed));
        plan.apply(a.project.getUndoController().getEditSupport());

        // Each ordinary document is saved only when its own model reports changed.
        boolean dirtyA = a.project.needsSaving();
        boolean dirtyB = b.project.needsSaving();
        saveIfDirty(a);
        saveIfDirty(b);
        Project reopenedA = reopen(a);
        Project reopenedB = reopen(b);
        assertNotSame(reopenedA, reopenedB);
        report(a, reopenedA, dirtyA, firstStart);
        report(b, reopenedB, dirtyB, secondStart);
        assertAll(
                () -> assertTrue(dirtyA, "document A requires saving"),
                () -> assertTrue(dirtyB, "document B requires saving"),
                () -> assertFalse(Arrays.equals(priorA, Files.readAllBytes(a.file)), "document A was rewritten"),
                () -> assertFalse(Arrays.equals(priorB, Files.readAllBytes(b.file)), "document B was rewritten"),
                () -> assertReopened(a, reopenedA, firstStart),
                () -> assertReopened(b, reopenedB, secondStart));
    }

    private void report(Document original, Project reopened, boolean dirty, long beforeStart) {
        NormalTask delayed = (NormalTask) reopened.findByUniqueId(original.delayed.getUniqueId());
        assertNotNull(delayed);
        System.out.printf("%s dirty=%s before=%d live=%d reopened=%d delay=%d%n",
                original.file.getParent().getFileName(), dirty, beforeStart,
                original.delayed.getStart(), delayed.getStart(), Duration.millis(delayed.getLevelingDelay()));
    }

    private void assertReopened(Document original, Project reopened, long beforeStart) {
        NormalTask delayed = (NormalTask) reopened.findByUniqueId(original.delayed.getUniqueId());
        NormalTask blocker = (NormalTask) reopened.findByUniqueId(original.blocker.getUniqueId());
        assertNotNull(delayed);
        assertNotNull(blocker);
        assertSame(reopened, delayed.getOwningProject());
        assertEquals(original.delayed.getName(), delayed.getName());
        assertEquals(original.blocker.getName(), blocker.getName());
        String label = original.file.getParent().getFileName().toString();
        assertAll(label,
                () -> assertTrue(delayed.getStart() > beforeStart, label + " saved schedule moved"),
                () -> assertTrue(delayed.getStart() >= blocker.getEnd(), label + " saved capacity conflict resolved"),
                () -> assertEquals(Math.round(original.project.getDurationDefaults().millisPerDay()),
                        Duration.millis(delayed.getLevelingDelay()), label + " exact saved delay"),
                () -> assertEquals(original.delayed.getStart(), delayed.getStart(), label + " live/open start"),
                () -> assertEquals(original.delayed.getEnd(), delayed.getEnd(), label + " live/open finish"),
                () -> assertEquals(original.delayed.getDurationMillis(), delayed.getDurationMillis(), label + " duration"));
    }
}

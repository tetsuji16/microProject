/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.exchange;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.schedule.ScheduleInterval;
import com.microproject.undo.DataFactoryUndoController;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Date;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class MpoNativeAuthoredOriginTest {
    private static final long MONDAY = 1898841600000L;
    private static final long FRIDAY = 1898582400000L;
    private static final long HOUR = 3600000L;
    private static final int UID = 940021;
    @TempDir Path directory;

    private Project project(boolean actual) throws Exception {
        var undo = new DataFactoryUndoController();
        Project p = Project.createProject(ResourcePool.createRourcePool("Authored anchor", undo), undo);
        p.initialize(false, false);
        p.setLocal(true);
        p.setMaster(true);
        p.setName("Authored anchor");
        p.setUniqueId(980021);
        p.setDurationDefaults(DurationDefaults.PRODUCT_DEFAULTS);
        p.setStartDate(MONDAY);
        NormalTask task = p.createScriptedTask();
        task.setName("Friday task");
        task.setUniqueId(UID);
        task.setDuration(8 * HOUR);
        if (actual) {
            var resource = p.getResourcePool().newResourceInstance();
            resource.setName("Worker");
            var assignment = Assignment.getInstance(task, resource, 1.0, 0L);
            AssignmentService.getInstance().connect(assignment, this);
            assignment.setWork(8 * HOUR, null);
            p.recalculate();
            var context = new FieldContext();
            context.setInterval(new ScheduleInterval(FRIDAY, FRIDAY + HOUR));
            assignment.setActualWork(HOUR, context);
            p.recalculate();
        } else {
            var context = new FieldContext();
            context.setTaskSheetUpdate(true);
            Configuration.getFieldFromId("Field.start").setValue(task, this, new Date(FRIDAY), context);
        }
        return p;
    }

    private static NormalTask task(Project project) {
        return (NormalTask) project.findByUniqueId(UID);
    }

    private static void anchor(Project project) {
        assertEquals(MONDAY, project.getStart());
        assertEquals(MONDAY, project.getStartConstraint());
        assertEquals(Long.valueOf(MONDAY), project.getNativeScheduleInput());
    }

    private record State(long start, long end, long constraintDate, int constraintKind,
            long actualStart, long actualFinish, long work, long actualWork, long remaining,
            long duration, double percent, long assignmentStart, long assignmentEnd,
            long assignmentActualStart, long assignmentWork, long assignmentActualWork,
            long assignmentRemaining) {
        static State of(Project project) {
            var t = task(project);
            var a = (Assignment) t.getAssignments().iterator().next();
            return new State(t.getStart(), t.getEnd(), t.getConstraintDate(), t.getConstraintType(),
                    t.getActualStart(), t.getActualFinish(), t.getWork(null), t.getActualWork(null),
                    t.getRemainingWork(), t.getDurationMillis(), t.getPercentComplete(),
                    a.getStart(), a.getEnd(), a.getActualStart(), a.getWork(null),
                    a.getActualWork(null), a.getRemainingWork());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void authoredAnchorSurvivesTwoNativeSavesAndNormalRecalculation(boolean actual) throws Exception {
        Project source = project(actual);
        anchor(source);
        State before = State.of(source);
        assertEquals(FRIDAY, before.start());
        assertEquals(FRIDAY, before.constraintDate());
        assertEquals(actual ? 5 : 4, before.constraintKind());
        assertEquals(actual ? FRIDAY : 0, before.actualStart());
        assertEquals(actual ? HOUR : 0, before.actualWork());
        Path original = directory.resolve("original.mpo");
        save(source, original);
        byte[] bytes = Files.readAllBytes(original);
        Project reopened = open(original);
        anchor(reopened);
        assertEquals(before, State.of(reopened));
        byte[] content = entry(original, MpoFileImporter.PROJECT_ENTRY);
        assertEquals("1:" + MONDAY, MpoNativeOrigin.rawBoundary(content));
        byte[] marker = entry(original, MpoNativeOrigin.ENTRY);
        assertEquals(Long.valueOf(MONDAY), MpoNativeOrigin.activeInput(marker));
        var json = MpoFileImporter.readTree(marker);
        assertFalse(json.path("hasEarlierSuccessor").booleanValue());
        assertTrue(json.path("hasEarlierAuthoredTask").booleanValue());

        source.recalculate();
        reopened.recalculate();
        anchor(source);
        anchor(reopened);
        State recalculated = State.of(source);
        assertEquals(before, recalculated, "recalculation must preserve the authored schedule");
        assertEquals(recalculated, State.of(reopened));
        assertEquals(FRIDAY, recalculated.constraintDate());
        if (actual) {
            assertEquals(FRIDAY, recalculated.actualStart());
            assertEquals(HOUR, recalculated.actualWork());
        }
        Path copy = directory.resolve("second.mpo");
        save(reopened, copy);
        Project second = open(copy);
        anchor(second);
        assertEquals(recalculated, State.of(second));
        byte[] secondMarker = entry(copy, MpoNativeOrigin.ENTRY);
        assertEquals(Long.valueOf(MONDAY), MpoNativeOrigin.decode(secondMarker));
        assertEquals(recalculated.start() < MONDAY ? Long.valueOf(MONDAY) : null,
                MpoNativeOrigin.activeInput(secondMarker));
        second.recalculate();
        anchor(second);
        assertEquals(recalculated, State.of(second));
        Project external = new com.microproject.exchange.mpx.MspImporter()
                .importProject(new ByteArrayInputStream(content), "xml", (p, s) -> {});
        assertEquals(FRIDAY, external.getStart(), "standalone XML has no native provenance");
        assertNull(external.getNativeScheduleInput());
        assertArrayEquals(bytes, Files.readAllBytes(original));
    }

    @Test void negativeLocalTaskOriginRequiresCompleteUniquePositiveExportedUids() throws Exception {
        Project source = project(true);
        try {
            task(source).setUniqueId(-UID);
            var neutral = source.createScriptedTask();
            neutral.setUniqueId(-UID - 1L);
            neutral.setName("Neutral task");
            neutral.setDuration(8 * HOUR);
            source.recalculate();
            anchor(source);
            byte[] xml = MpoSidecarJson.serializeProject(source).xml();
            var mapping = MpoSidecarJson.readTaskIdentities(MpoSidecarJson.taskIdentitiesFor(source, xml)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            long earlierUid = mapping.get(-(long) UID);
            long neutralUid = mapping.get(-UID - 1L);
            assertTrue(earlierUid > 0L && neutralUid > 0L && earlierUid != neutralUid);
            assertEquals(Long.valueOf(MONDAY), MpoNativeOrigin.eligible(source, xml));
            for (String kind : java.util.List.of("absent", "zero", "nonNumeric", "duplicate")) {
                byte[] invalid = modifyExportedTaskUid(xml, neutralUid, earlierUid, kind);
                assertEquals("1:" + MONDAY, MpoNativeOrigin.rawBoundary(invalid), "only task UID projection changes");
                assertNull(MpoNativeOrigin.eligible(source, invalid), "invalid exported identity must not create an origin: " + kind);
            }
        } finally { source.dispose(); }
    }

    private static byte[] modifyExportedTaskUid(byte[] xml, long target, long other, String kind) {
        // Keep the real serializer's header bytes, including its authored boundary, exactly intact.
        String source = new String(xml, java.nio.charset.StandardCharsets.UTF_8);
        var rows = java.util.regex.Pattern.compile("<Task(?:\\s[^>]*)?>.*?</Task>", java.util.regex.Pattern.DOTALL).matcher(source);
        while (rows.find()) {
            String row = rows.group();
            var uid = java.util.regex.Pattern.compile("<UID>\\s*" + target + "\\s*</UID>").matcher(row);
            if (!uid.find()) continue;
            String replacement = "absent".equals(kind) ? "" : row.substring(0, uid.start()) + "<UID>" + switch (kind) {
                case "zero" -> "0";
                case "nonNumeric" -> "invalid";
                case "duplicate" -> Long.toString(other);
                default -> throw new AssertionError(kind);
            } + "</UID>" + row.substring(uid.end());
            return (source.substring(0, rows.start()) + replacement + source.substring(rows.end()))
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        }
        throw new AssertionError("Missing exact exported task UID " + target);
    }

    @Test void optionalMarkerKeepsOldPassiveMeaningAndDisallowsConflictingMeaning() throws Exception {
        var json = MpoFileImporter.JSON.createObjectNode();
        json.put("version", 1);
        json.put("forwardStartMillis", MONDAY);
        json.put("hasEarlierSuccessor", false);
        assertNull(MpoNativeOrigin.activeInput(MpoFileImporter.jsonBytes(json)));
        json.put("hasEarlierAuthoredTask", true);
        assertEquals(Long.valueOf(MONDAY), MpoNativeOrigin.activeInput(MpoFileImporter.jsonBytes(json)));
        json.put("hasEarlierSuccessor", true);
        assertThrows(java.io.IOException.class, () -> MpoNativeOrigin.decode(MpoFileImporter.jsonBytes(json)));
    }

    private static void save(Project project, Path path) throws Exception {
        var writer = new MpoFileImporter();
        writer.setProject(project);
        writer.setFileName(path.toString());
        writer.exportFile();
        assertTrue(writer.markSavedAfterConfirmation(project));
    }

    private static Project open(Path path) throws Exception {
        var reader = new MpoFileImporter();
        reader.setProjectFactory(ProjectFactory.getInstance());
        reader.setFileName(path.toString());
        reader.importFile();
        return reader.getProject();
    }

    private static byte[] entry(Path path, String key) throws Exception {
        try (var archive = new ZipFile(path.toFile())) {
            var value = archive.getEntry(key);
            assertNotNull(value, key);
            try (var input = archive.getInputStream(value)) {
                return input.readAllBytes();
            }
        }
    }
}

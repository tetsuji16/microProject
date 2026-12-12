/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.exchange;

import com.microproject.model.task.Project;
import com.microproject.model.task.NormalTask;
import com.microproject.model.assignment.Assignment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CcpmSampleImportTest {

    private record ExpectedAssignment(long taskId, long workHours, long actualHours, long remainingHours) { }

    // Values and IDs from the unmodified original English MSPDI snapshot. It
    // contains custom contours but no TimephasedData rows in content.xml.
    private static final Map<Long, ExpectedAssignment> LEGACY_ASSIGNMENTS = Map.ofEntries(
        Map.entry(1L, new ExpectedAssignment(1, 144, 0, 144)),
        Map.entry(2L, new ExpectedAssignment(2, 216, 54, 162)),
        Map.entry(3L, new ExpectedAssignment(3, 360, 180, 180)),
        Map.entry(4L, new ExpectedAssignment(4, 216, 162, 54)),
        Map.entry(5L, new ExpectedAssignment(5, 72, 18, 54)),
        Map.entry(6L, new ExpectedAssignment(6, 144, 72, 72)),
        Map.entry(7L, new ExpectedAssignment(7, 144, 108, 36)),
        Map.entry(8L, new ExpectedAssignment(8, 72, 72, 0)),
        Map.entry(9L, new ExpectedAssignment(9, 216, 54, 162)),
        Map.entry(10L, new ExpectedAssignment(10, 108, 54, 54)),
        Map.entry(11L, new ExpectedAssignment(11, 144, 108, 36)));

    private static void assertLegacyEnglishAssignmentValues(Project project) {
        java.util.Map<Long, Assignment> assignments = new java.util.HashMap<>();
        for (var task : project.getTaskList()) {
            if (task instanceof NormalTask normalTask) {
                for (var item : normalTask.getAssignments()) {
                    Assignment assignment = (Assignment) item;
                    assignments.put(assignment.getUniqueId(), assignment);
                }
            }
        }
        assertEquals(LEGACY_ASSIGNMENTS.keySet(), assignments.keySet(), "assignment identities");
        LEGACY_ASSIGNMENTS.forEach((id, expected) -> {
            Assignment assignment = assignments.get(id);
            assertEquals(expected.taskId(), assignment.getTask().getUniqueId(), "task ID for assignment " + id);
            assertEquals(expected.workHours() * 3_600_000L, assignment.getWork(null), "work for assignment " + id);
            assertEquals(expected.actualHours() * 3_600_000L, assignment.getActualWork(null), "actual work for assignment " + id);
            assertEquals(expected.remainingHours() * 3_600_000L, assignment.getRemainingWork(), "remaining work for assignment " + id);
        });
    }

    private static void assertAllOriginalAssignments(Project project, String resourceName) throws Exception {
        byte[] original;
        try (InputStream source = CcpmSampleImportTest.class.getResourceAsStream("/legacy-aggregate-work/" + resourceName + ".mpo")) {
            assertNotNull(source);
            original = source.readAllBytes();
        }
        var snapshot = LegacyCcpmAggregatePreview.inspect(original).orElseThrow();
        Map<Long, Assignment> assignments = new java.util.HashMap<>();
        for (var task : project.getTaskList()) {
            if (task instanceof NormalTask normal) {
                for (var item : normal.getAssignments()) {
                    Assignment assignment = (Assignment) item;
                    assertNull(assignments.put(assignment.getUniqueId(), assignment), "duplicate assignment UID");
                }
            }
        }
        assertEquals(snapshot.assignments().size(), assignments.size(), "assignment count");
        for (var row : snapshot.assignments()) {
            long id = Long.parseLong(row.id());
            Assignment assignment = assignments.get(id);
            assertNotNull(assignment, "assignment " + id);
            assertEquals(Long.parseLong(row.taskId()), assignment.getTask().getUniqueId(), "task UID " + id);
            if (!row.resourceId().isEmpty() && Long.parseLong(row.resourceId()) >= 0)
                assertEquals(Long.parseLong(row.resourceId()), assignment.getResource().getUniqueId(), "resource UID " + id);
            if (!row.units().isEmpty())
                assertEquals(Double.parseDouble(row.units()), assignment.getUnits(), 0.000001, "units " + id);
            if (row.work() != null) assertEquals(row.work().toMillis(), assignment.getWork(null), "work " + id);
            if (row.actual() != null) assertEquals(row.actual().toMillis(), assignment.getActualWork(null), "actual " + id);
            if (row.remaining() != null) assertEquals(row.remaining().toMillis(), assignment.getRemainingWork(), "remaining " + id);
            long expectedStart = row.actualStart().isEmpty() ? 0L : com.microproject.exchange.mpx.converter.MpxDates.toModelWallTime(java.time.LocalDateTime.parse(row.actualStart()));
            long expectedFinish = row.actualFinish().isEmpty() ? 0L : com.microproject.exchange.mpx.converter.MpxDates.toModelWallTime(java.time.LocalDateTime.parse(row.actualFinish()));
            assertEquals(expectedStart, assignment.getActualStart(), "actual start " + id);
            assertEquals(expectedFinish, assignment.getActualFinish(), "actual finish " + id);            var aggregate = assignment.getImportedAggregateWork();
            assertNotNull(aggregate, "unknown distribution must remain explicit for assignment " + id);
            assertEquals(row.work() == null ? null : Long.valueOf(row.work().toMillis()), aggregate.work(), "stored work " + id);
            assertEquals(row.actual() == null ? null : Long.valueOf(row.actual().toMillis()), aggregate.actualWork(), "stored actual " + id);
            assertEquals(row.remaining() == null ? null : Long.valueOf(row.remaining().toMillis()), aggregate.remainingWork(), "stored remaining " + id);
        }
    }
    @Test
    void localOpenIdentityChangesDoNotInvalidateAggregateWitness() throws Exception {
        Project project;
        try (InputStream original = getClass().getResourceAsStream("/legacy-aggregate-work/English.mpo")) {
            project = new MpoFileImporter().loadProject(original);
        }
        project.setFileName("C:/different/alias.mpo");
        project.setUniqueId(98237491L);
        project.setMaster(true);
        project.setLocal(true);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertTrue(new MpoFileImporter().saveProject(project, output));
        assertAllOriginalAssignments(new MpoFileImporter().loadProject(new ByteArrayInputStream(output.toByteArray())), "English");
    }
    @Test
    void originalCalendarsAndProjectReferenceSurviveSaveAs() throws Exception {
        for (String language : java.util.List.of("English", "Japanese")) {
            byte[] original;
            try (InputStream input = getClass().getResourceAsStream("/legacy-aggregate-work/" + language + ".mpo")) {
                original = input.readAllBytes();
            }
            var expected = LegacyCcpmAggregatePreview.inspect(original).orElseThrow();
            Project project = new MpoFileImporter().loadProject(new ByteArrayInputStream(original));
            byte[] sourceXml = null;
            try (var zip = new java.util.zip.ZipInputStream(new ByteArrayInputStream(original))) {
                for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
                    if (MpoFileImporter.PROJECT_ENTRY.equals(entry.getName())) sourceXml = zip.readAllBytes();
            }
            var sourceDocument = MspdiProjectBoundary.parseSecureDocument(sourceXml);
            var taskRows = sourceDocument.getElementsByTagNameNS("http://schemas.microsoft.com/project", "Task");
            for (int index = 0; index < taskRows.getLength(); index++) {
                var row = (org.w3c.dom.Element) taskRows.item(index);
                var uid = row.getElementsByTagNameNS("http://schemas.microsoft.com/project", "UID");
                var calendarId = row.getElementsByTagNameNS("http://schemas.microsoft.com/project", "CalendarUID");
                if (uid.getLength() == 0 || calendarId.getLength() == 0 || "-1".equals(calendarId.item(0).getTextContent())) continue;
                long taskId = Long.parseLong(uid.item(0).getTextContent());
                String sourceId = calendarId.item(0).getTextContent();
                String calendarName = expected.calendars().stream().filter(item -> item.id().equals(sourceId))
                    .map(LegacyCcpmAggregatePreview.CalendarRow::name).findFirst().orElseThrow();
                var task = project.getTaskList().stream().filter(item -> item.getUniqueId() == taskId).findFirst().orElseThrow();
                assertNotNull(task.getWorkCalendar(), language + " task calendar " + taskId);
                assertEquals(calendarName, task.getWorkCalendar().getName(), language + " source task calendar " + taskId);
				assertEquals(Long.parseLong(sourceId), ((com.microproject.model.calendar.WorkingCalendar) task.getWorkCalendar()).getId(), language + " source task calendar UID " + taskId);
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            assertTrue(new MpoFileImporter().saveProject(project, output));
            byte[] savedXml = null;
            try (var zip = new java.util.zip.ZipInputStream(new ByteArrayInputStream(output.toByteArray()))) {
                for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
                    if (MpoFileImporter.PROJECT_ENTRY.equals(entry.getName())) savedXml = zip.readAllBytes();
            }
            assertNotNull(savedXml);
            var saved = LegacyCcpmAggregatePreview.project(savedXml);
            String expectedProjectCalendar = expected.calendars().stream().filter(row -> row.id().equals(expected.projectCalendarId()))
                .map(LegacyCcpmAggregatePreview.CalendarRow::name).findFirst().orElseThrow();
            String savedProjectCalendar = saved.calendars().stream().filter(row -> row.id().equals(saved.projectCalendarId()))
                .map(LegacyCcpmAggregatePreview.CalendarRow::name).findFirst().orElseThrow();
            assertEquals(expectedProjectCalendar, savedProjectCalendar, language + " project calendar");
            var expectedRows = new java.util.ArrayList<String>();
            for (var row : expected.calendars()) {
                if (row.day().isEmpty()) continue;
                var from = java.time.LocalTime.parse(row.from());
                var until = java.time.LocalTime.parse(row.until());
                String prefix = row.name() + ":" + row.day() + ":";
                if (!until.equals(java.time.LocalTime.MIDNIGHT) && until.isBefore(from)) {
                    expectedRows.add(prefix + row.from() + ":00:00:00");
                    int nextDay = Integer.parseInt(row.day()) % 7 + 1;
                    expectedRows.add(row.name() + ":" + nextDay + ":00:00:00:" + row.until());
                } else expectedRows.add(prefix + row.from() + ":" + row.until());
            }
            java.util.Collections.sort(expectedRows);            var savedRows = saved.calendars().stream().filter(row -> !row.day().isEmpty()).map(row -> row.name() + ":" + row.day() + ":" + row.from() + ":" + row.until()).sorted().toList();
            assertEquals(expectedRows, savedRows, language + " calendar definitions");
            Project reloaded = new MpoFileImporter().loadProject(new ByteArrayInputStream(output.toByteArray()));
            for (var task : project.getTaskList()) {
                var restored = reloaded.getTaskList().stream().filter(value -> value.getUniqueId() == task.getUniqueId()).findFirst().orElseThrow();
                String beforeCalendar = task.getWorkCalendar() == null ? null : task.getWorkCalendar().getName();
                String afterCalendar = restored.getWorkCalendar() == null ? null : restored.getWorkCalendar().getName();
                assertEquals(beforeCalendar, afterCalendar, language + " task calendar " + task.getUniqueId());
				if (task.getWorkCalendar() != null) assertEquals(((com.microproject.model.calendar.WorkingCalendar) task.getWorkCalendar()).getId(), ((com.microproject.model.calendar.WorkingCalendar) restored.getWorkCalendar()).getId(), language + " task calendar UID " + task.getUniqueId());
            }
            for (var resource : project.getResourcePool().getResourceList()) {
                var restored = reloaded.getResourcePool().getResourceList().stream()
                    .filter(value -> value.getUniqueId() == resource.getUniqueId()).findFirst().orElseThrow();
                assertEquals(resource.getName(), restored.getName(), language + " resource name " + resource.getUniqueId());
                String beforeCalendar = resource.getWorkCalendar() == null ? null : resource.getWorkCalendar().getName();
                String afterCalendar = restored.getWorkCalendar() == null ? null : restored.getWorkCalendar().getName();
                assertEquals(beforeCalendar, afterCalendar, language + " resource calendar " + resource.getUniqueId());
				if (resource.getWorkCalendar() != null) assertEquals(((com.microproject.model.calendar.WorkingCalendar) resource.getWorkCalendar()).getId(), ((com.microproject.model.calendar.WorkingCalendar) restored.getWorkCalendar()).getId(), language + " resource calendar UID " + resource.getUniqueId());
            }
            ByteArrayOutputStream secondSave = new ByteArrayOutputStream();
            assertTrue(new MpoFileImporter().saveProject(reloaded, secondSave));
            byte[] secondXml = null;
            try (var zip = new java.util.zip.ZipInputStream(new ByteArrayInputStream(secondSave.toByteArray()))) {
                for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
                    if (MpoFileImporter.PROJECT_ENTRY.equals(entry.getName())) secondXml = zip.readAllBytes();
            }
            var sourceCalendarNames = expected.calendars().stream().map(LegacyCcpmAggregatePreview.CalendarRow::name).collect(java.util.stream.Collectors.toSet());
            var reloadedRows = LegacyCcpmAggregatePreview.project(secondXml).calendars().stream().filter(row -> sourceCalendarNames.contains(row.name()))
                .filter(row -> !row.day().isEmpty())
                .map(row -> row.name() + ":" + row.day() + ":" + row.from() + ":" + row.until()).sorted().toList();
            assertEquals(expectedRows, reloadedRows, language + " calendar definitions after reload");
        }
    }
    @Test
    void directMutationOfReadOnlyAggregateProjectCannotBeSaved() throws Exception {
        Project project;
        try (InputStream original = getClass().getResourceAsStream("/legacy-aggregate-work/English.mpo")) {
            project = new MpoFileImporter().loadProject(original);
        }
        assertTrue(project.isReadOnly());
        var task = (NormalTask) project.getTaskList().iterator().next();
        task.setName(task.getName() + " changed");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertThrows(java.io.IOException.class, () -> new MpoFileImporter().saveProject(project, output));
        assertEquals(0, output.size());
    }
    @Test
    void publisherOriginalCannotBeOverwrittenAndSaveAsPreservesIt(@TempDir Path directory) throws Exception {
        for (String language : java.util.List.of("English", "Japanese")) {
            Path original = directory.resolve(language + ".mpo");
            try (InputStream resource = getClass().getResourceAsStream("/legacy-aggregate-work/" + language + ".mpo")) {
                java.nio.file.Files.copy(resource, original);
            }
            byte[] before = java.nio.file.Files.readAllBytes(original);
            var modified = java.nio.file.Files.getLastModifiedTime(original);
            MpoFileImporter importer = new MpoFileImporter();
            Project project;
            try (InputStream input = java.nio.file.Files.newInputStream(original)) { project = importer.loadProject(input); }
            importer.setProject(project);
            importer.setFileName(original.toString());
            assertThrows(java.io.IOException.class, importer::exportFile);
            assertArrayEquals(before, java.nio.file.Files.readAllBytes(original));
            assertEquals(modified, java.nio.file.Files.getLastModifiedTime(original));
            Path occupied = directory.resolve(language + "-occupied.mpo");
            java.nio.file.Files.createFile(occupied);
            importer.setFileName(occupied.toString());
            assertThrows(java.io.IOException.class, importer::exportFile);
            assertEquals(0L, java.nio.file.Files.size(occupied), "existing empty file must not be replaced");
            Path copy = directory.resolve(language + "-copy.mpo");
            importer.setFileName(copy.toString());
            importer.exportFile();
            Project firstReload;
            try (InputStream input = java.nio.file.Files.newInputStream(copy)) {
                firstReload = new MpoFileImporter().loadProject(input);
                assertAllOriginalAssignments(firstReload, language);
            }
            Path secondCopy = directory.resolve(language + "-copy-again.mpo");
            MpoFileImporter secondImporter = new MpoFileImporter();
            secondImporter.setProject(firstReload);
            secondImporter.setFileName(secondCopy.toString());
            secondImporter.exportFile();
            try (InputStream input = java.nio.file.Files.newInputStream(secondCopy)) {
                assertAllOriginalAssignments(new MpoFileImporter().loadProject(input), language);
            }
            assertArrayEquals(before, java.nio.file.Files.readAllBytes(original));
            assertEquals(modified, java.nio.file.Files.getLastModifiedTime(original));
        }
    }
    @Test
    void aggregateSidecarRejectsMissingOrInconsistentData() throws Exception {
        byte[] archive;
        try (InputStream original = getClass().getResourceAsStream("/legacy-aggregate-work/English.mpo")) {
            Project project = new MpoFileImporter().loadProject(original);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            assertTrue(new MpoFileImporter().saveProject(project, out));
            archive = out.toByteArray();
        }
        Map<String, byte[]> entries = new java.util.HashMap<>();
        try (var zip = new java.util.zip.ZipInputStream(new ByteArrayInputStream(archive))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
                if (!entry.isDirectory()) entries.put(entry.getName(), zip.readAllBytes());
        }
        byte[] xml = entries.get(MpoFileImporter.PROJECT_ENTRY);
        byte[] sidecar = entries.get(MpoAggregateAssignments.ENTRY);
        assertNotNull(MpoAggregateAssignments.read(sidecar, xml));
        assertThrows(java.io.IOException.class, () -> MpoAggregateAssignments.read(null, xml));
        var node = (tools.jackson.databind.node.ObjectNode) MpoFileImporter.readTree(sidecar);
        var first = (tools.jackson.databind.node.ObjectNode) node.path("assignments").get(0);
        first.put("taskUid", "999999");
        assertThrows(java.io.IOException.class, () -> MpoAggregateAssignments.read(MpoFileImporter.jsonBytes(node), xml));
        first.put("taskUid", LegacyCcpmAggregatePreview.project(xml).assignments().get(0).taskId());
        first.put("resourceUid", "999999");
        assertThrows(java.io.IOException.class, () -> MpoAggregateAssignments.read(MpoFileImporter.jsonBytes(node), xml));
        var badTotals = (tools.jackson.databind.node.ObjectNode) MpoFileImporter.readTree(sidecar);
        ((tools.jackson.databind.node.ObjectNode) badTotals.path("assignments").get(0)).put("work", 123L);
        assertThrows(java.io.IOException.class, () -> MpoAggregateAssignments.read(MpoFileImporter.jsonBytes(badTotals), xml));
        var badUid = (tools.jackson.databind.node.ObjectNode) MpoFileImporter.readTree(sidecar);
        ((tools.jackson.databind.node.ObjectNode) badUid.path("assignments").get(0)).put("uid", 999999L);
        assertThrows(java.io.IOException.class, () -> MpoAggregateAssignments.read(MpoFileImporter.jsonBytes(badUid), xml));
        var phasedNode = (tools.jackson.databind.node.ObjectNode) MpoFileImporter.readTree(sidecar);
        String changedXml = new String(xml, java.nio.charset.StandardCharsets.UTF_8).replaceFirst("<!-- microproject:aggregate-only -->",
            "<TimephasedData><Type>2</Type></TimephasedData><!-- microproject:aggregate-only -->");
        assertNotEquals(new String(xml, java.nio.charset.StandardCharsets.UTF_8), changedXml);
        byte[] changedBytes = changedXml.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String normalized = changedXml.replaceAll("<CurrentDate>[^<]*</CurrentDate>", "");
        String digest = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
            .digest(normalized.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        phasedNode.put("xmlSha256", digest);
        String extraTask = new String(xml, java.nio.charset.StandardCharsets.UTF_8).replace("</Tasks>", "<Task><UID>999999</UID></Task></Tasks>");
        var extraNode = (tools.jackson.databind.node.ObjectNode) MpoFileImporter.readTree(sidecar);
        String extraNormalized = extraTask.replaceAll("<CurrentDate>[^<]*</CurrentDate>", "");
        extraNode.put("xmlSha256", java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
            .digest(extraNormalized.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        assertThrows(java.io.IOException.class, () -> MpoAggregateAssignments.read(MpoFileImporter.jsonBytes(extraNode), extraTask.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        String extraAssignment = new String(xml, java.nio.charset.StandardCharsets.UTF_8).replace("</Assignments>",
            "<Assignment><UID>999999</UID><TaskUID>1</TaskUID><ResourceUID>1</ResourceUID></Assignment></Assignments>");
        var assignmentNode = (tools.jackson.databind.node.ObjectNode) MpoFileImporter.readTree(sidecar);
        String assignmentNormalized = extraAssignment.replaceAll("<CurrentDate>[^<]*</CurrentDate>", "");
        assignmentNode.put("xmlSha256", java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
            .digest(assignmentNormalized.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        assertThrows(java.io.IOException.class, () -> MpoAggregateAssignments.read(MpoFileImporter.jsonBytes(assignmentNode),
            extraAssignment.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        String hugeUnits = new String(xml, java.nio.charset.StandardCharsets.UTF_8).replaceFirst("<Units>1</Units>", "<Units>1e999999999</Units>");
        assertNotEquals(new String(xml, java.nio.charset.StandardCharsets.UTF_8), hugeUnits);
        var unitsNode = (tools.jackson.databind.node.ObjectNode) MpoFileImporter.readTree(sidecar);
        ((tools.jackson.databind.node.ObjectNode) unitsNode.path("assignments").get(0)).put("units", "1e999999999");
        String unitsNormalized = hugeUnits.replaceAll("<CurrentDate>[^<]*</CurrentDate>", "");
        unitsNode.put("xmlSha256", java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
            .digest(unitsNormalized.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        assertThrows(java.io.IOException.class, () -> MpoAggregateAssignments.read(MpoFileImporter.jsonBytes(unitsNode),
            hugeUnits.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        String manifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), java.nio.charset.StandardCharsets.UTF_8);
        String withoutChecksum = manifest.replaceFirst("<entry path=\"microproject/aggregate-assignments\\.json\"[^>]*/>", "");
        assertNotEquals(manifest, withoutChecksum, "fixture must contain the sidecar checksum");
        entries.put(MpoFileImporter.MANIFEST_ENTRY, withoutChecksum.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        ByteArrayOutputStream tamperedArchive = new ByteArrayOutputStream();
        try (var zip = new java.util.zip.ZipOutputStream(tamperedArchive)) {
            for (var entry : entries.entrySet()) {
                zip.putNextEntry(new java.util.zip.ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        assertThrows(java.io.IOException.class, () -> new MpoFileImporter().loadProject(new ByteArrayInputStream(tamperedArchive.toByteArray())));
        byte[] modifiedSidecar = MpoFileImporter.jsonBytes(phasedNode);
        assertThrows(java.io.IOException.class, () -> MpoAggregateAssignments.read(modifiedSidecar, changedBytes));
    }
    @Test
    void importOldCcpmSampleEnglish_OriginalCommit(@TempDir Path tempDir) throws Exception {
        try (InputStream is = getClass().getResourceAsStream("/legacy-aggregate-work/English.mpo")) {
            assertNotNull(is, "Sample file must exist in test resources");
            
            MpoFileImporter importer = new MpoFileImporter();
            Project project = importer.loadProject(is);
            assertNotNull(project);
            assertEquals("CCPM Path Comparison Sample", project.getName());
            assertEquals(11, project.getTaskList().size());
            assertLegacyEnglishAssignmentValues(project);
            assertAllOriginalAssignments(project, "English");
            int assignmentCount = 0;
            for (var task : project.getTaskList()) {
                if (task instanceof NormalTask normalTask) {
                    for (var assignment : normalTask.getAssignments()) {
                        Assignment a = (Assignment) assignment;
                        assertTrue(a.getWork(null) >= 0);
                        assertTrue(a.getActualWork(null) >= 0);
                        assertTrue(a.getRemainingWork() >= 0);
                        assignmentCount++;
                    }
                }
            }
            assertEquals(11, assignmentCount, "Should have 11 assignments");
            
            // Test save/reload cycle
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            importer.saveProject(project, baos);
            
            try (InputStream reloadIs = new ByteArrayInputStream(baos.toByteArray())) {
                Project reloaded = importer.loadProject(reloadIs);
                assertNotNull(reloaded);
                assertEquals("CCPM Path Comparison Sample", reloaded.getName());
                assertEquals(11, reloaded.getTaskList().size());
                assertLegacyEnglishAssignmentValues(reloaded);
                assertAllOriginalAssignments(reloaded, "English");
                
                // Verify assignment values are preserved
                for (var task : reloaded.getTaskList()) {
                    if (task instanceof NormalTask normalTask) {
                        for (var assignment : normalTask.getAssignments()) {
                            Assignment a = (Assignment) assignment;
                            assertTrue(a.getWork(null) >= 0);
                            assertTrue(a.getActualWork(null) >= 0);
                            assertTrue(a.getRemainingWork() >= 0);
                        }
                    }
                }
            }
        }
    }

    @Test
    void importOldCcpmSampleJapanese_OriginalCommit(@TempDir Path tempDir) throws Exception {
        try (InputStream is = getClass().getResourceAsStream("/legacy-aggregate-work/Japanese.mpo")) {
            assertNotNull(is, "Sample file must exist in test resources");
            
            MpoFileImporter importer = new MpoFileImporter();
            Project project = importer.loadProject(is);
            assertNotNull(project);
            assertEquals("CCPM 経路比較サンプル", project.getName());
            assertLegacyJapaneseAssignmentValues(project);
            assertAllOriginalAssignments(project, "Japanese");
            assertEquals(11, project.getTaskList().size());
            int assignmentCount = 0;
            for (var task : project.getTaskList()) {
                if (task instanceof NormalTask normalTask) {
                    for (var assignment : normalTask.getAssignments()) {
                        Assignment a = (Assignment) assignment;
                        assertTrue(a.getWork(null) >= 0);
                        assertTrue(a.getActualWork(null) >= 0);
                        assertTrue(a.getRemainingWork() >= 0);
                        assignmentCount++;
                    }
                }
            }
            assertEquals(11, assignmentCount, "Should have 11 assignments");
            Path savedCopy = tempDir.resolve("japanese-copy.mpo");
            try (var output = java.nio.file.Files.newOutputStream(savedCopy)) {
                assertTrue(importer.saveProject(project, output));
            }
            try (var input = java.nio.file.Files.newInputStream(savedCopy)) {
                Project reloaded = importer.loadProject(input);
                assertLegacyJapaneseAssignmentValues(reloaded);
                assertAllOriginalAssignments(reloaded, "Japanese");
            }
        }
    }

    private static void assertLegacyJapaneseAssignmentValues(Project project) {
        Assignment assignment = project.getTaskList().stream().filter(t -> t.getUniqueId() == 4)
            .map(t -> (NormalTask) t).flatMap(t -> t.getAssignments().stream())
            .map(a -> (Assignment) a).findFirst().orElseThrow();
        assertEquals(4L, assignment.getUniqueId(), "Japanese assignment ID");
        assertEquals(648L * 3_600_000L, assignment.getWork(null), "Japanese assignment 4 work");
        assertEquals(486L * 3_600_000L, assignment.getActualWork(null), "Japanese assignment 4 actual");
        assertEquals(162L * 3_600_000L, assignment.getRemainingWork(), "Japanese assignment 4 remaining");
    }
    @Test
    void importCurrentCcpmSampleEnglish() throws Exception {
        try (InputStream is = getClass().getResourceAsStream("/CCPM path comparison English.mpo")) {
            assertNotNull(is, "Sample file must exist in test resources");
            
            MpoFileImporter importer = new MpoFileImporter();
            Project project = importer.loadProject(is);
            assertNotNull(project);
            assertEquals("CCPM Path Comparison Sample", project.getName());
            assertEquals(11, project.getTaskList().size());
        }
    }

    @Test
    void importCurrentCcpmSampleJapanese() throws Exception {
        try (InputStream is = getClass().getResourceAsStream("/CCPM path comparison 日本語.mpo")) {
            assertNotNull(is, "Sample file must exist in test resources");
            
            MpoFileImporter importer = new MpoFileImporter();
            Project project = importer.loadProject(is);
            assertNotNull(project);
            assertEquals("CCPM 経路比較サンプル", project.getName());
            assertEquals(11, project.getTaskList().size());
        }
    }
}

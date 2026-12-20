// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import com.microproject.model.format.ProjectSummaryVisibility;
import com.microproject.model.format.ProjectSummaryVisibility.View;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;

import java.nio.charset.StandardCharsets;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class MpoLayoutCategoryTest {
    @RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
    @TempDir Path temp;

    @Test
    void projectSummaryVisibilityRoundTripsAndDoesNotTouchTheOriginal() throws Exception {
        Path untouched = temp.resolve("original.mpo");
        try (var fixture = getClass().getResourceAsStream("/old-ccpm-samples/pre-history-standard-ja.mpo")) {
            Files.copy(fixture, untouched);
        }
        byte[] original = Files.readAllBytes(untouched);
        Project project = openMpo(untouched);
        assertEquals(Map.of(), ProjectSummaryVisibility.snapshot(project));
        ProjectSummaryVisibility.edit(project, View.GANTT, true);
        ProjectSummaryVisibility.edit(project, View.TASK_SHEET, false);
        ProjectSummaryVisibility.edit(project, View.TASK_USAGE, true);
        assertTrue(project.needsSaving());

        Path copy = temp.resolve("copy.mpo");
        var writer = exportMpo(project, copy);
        assertTrue(writer.markSavedAfterConfirmation(project));
        assertEquals(Map.of(View.GANTT, true, View.TASK_SHEET, false, View.TASK_USAGE, true),
            ProjectSummaryVisibility.snapshot(openMpo(copy)));
        assertArrayEquals(original, Files.readAllBytes(untouched));
    }

    @Test
    void absentSummaryFlagsWriteNoEntryAndALateToggleKeepsTheDocumentDirty() throws Exception {
        Project project = opened.open(newProject());
        Path file = temp.resolve("fresh.mpo");
        var writer = exportMpo(project, file);
        assertTrue(writer.markSavedAfterConfirmation(project));
        try (ZipFile zip = new ZipFile(file.toFile())) {
            assertNull(zip.getEntry(MpoProjectSummaryVisibility.ENTRY));
        }
        ProjectSummaryVisibility.edit(project, View.TASK_SHEET, true);
        assertFalse(writer.confirmSavedState());
        assertFalse(writer.markSavedAfterConfirmation(project));
        assertTrue(project.needsSaving());
        assertEquals(Map.of(), ProjectSummaryVisibility.snapshot(openMpo(file)));
        writer = exportMpo(project, file);
        assertTrue(writer.markSavedAfterConfirmation(project));
        assertEquals(Map.of(View.TASK_SHEET, true), ProjectSummaryVisibility.snapshot(openMpo(file)));
    }

    private Project openMpo(Path path) throws Exception {
        var reader = new MpoFileImporter();
        reader.setProjectFactory(ProjectFactory.getInstance());
        reader.setFileName(path.toString());
        reader.importFile();
        return opened.open(reader.getProject());
    }

    private static MpoFileImporter exportMpo(Project project, Path path) throws Exception {
        var writer = new MpoFileImporter();
        writer.setProject(project);
        writer.setFileName(path.toString());
        writer.exportFile();
        return writer;
    }

    @Test
    void existingLayoutInfersTaskCategoryWithoutWritingANewKey() throws Exception {
        // Captured layout contract: the task category is implicit, not a JSON property.
        var bytes = ("""
                {"fields":[{"id":"Field.name","width":240,"manual":true},{"id":"Field.duration","width":88,"manual":false}]}""")
                .getBytes(StandardCharsets.UTF_8);
        var project = newProject();
        MpoViewStateJson.restoreLayout(project, bytes);

        var fields = project.getFieldArray();
        assertEquals("taskSpreadsheet", fields.getCategory());
        assertEquals("Field.name", fields.get(0).getId());
        assertEquals("Field.duration", fields.get(1).getId());
        assertArrayEquals(bytes, MpoViewStateJson.layoutJson(project));
    }

    @Test
    void historicalLayoutKeepsTaskFieldsInTheirStoredOrder() throws Exception {
        var project = newProject();
        try (var archive = new ZipInputStream(getClass().getResourceAsStream(
                "/old-ccpm-samples/pre-history-standard-ja.mpo"))) {
            for (var entry = archive.getNextEntry(); entry != null; entry = archive.getNextEntry()) {
                if (!entry.getName().equals("layout.json")) continue;
                MpoViewStateJson.restoreLayout(project, archive.readAllBytes());
                var fields = project.getFieldArray();
                assertEquals("taskSpreadsheet", fields.getCategory());
                assertEquals(11, fields.size());
                assertEquals("Field.indicators", fields.get(1).getId());
                assertEquals("Field.resourceNames", fields.get(10).getId());
                assertEquals(22, fields.getWidth(1));
                return;
            }
        }
        throw new AssertionError("layout.json not found in historical fixture");
    }

    private static Project newProject() {
        var undo = new DataFactoryUndoController();
        var pool = ResourcePool.createRourcePool("layout", undo);
        var project = Project.createProject(pool, undo);
        project.initialize(false, false);
        return project;
    }
}

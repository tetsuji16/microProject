// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class MpoLayoutCategoryTest {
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

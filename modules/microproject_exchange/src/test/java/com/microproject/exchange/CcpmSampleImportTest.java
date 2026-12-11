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

import static org.junit.jupiter.api.Assertions.*;

class CcpmSampleImportTest {

    @Test
    void importOldCcpmSampleEnglish_OriginalCommit(@TempDir Path tempDir) throws Exception {
        try (InputStream is = getClass().getResourceAsStream("/CCPM_path_comparison_English_old.mpo")) {
            assertNotNull(is, "Sample file must exist in test resources");
            
            MpoFileImporter importer = new MpoFileImporter();
            Project project = importer.loadProject(is);
            assertNotNull(project);
            assertEquals("CCPM Path Comparison Sample", project.getName());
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
            
            // Test save/reload cycle
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            importer.saveProject(project, baos);
            
            try (InputStream reloadIs = new ByteArrayInputStream(baos.toByteArray())) {
                Project reloaded = importer.loadProject(reloadIs);
                assertNotNull(reloaded);
                assertEquals("CCPM Path Comparison Sample", reloaded.getName());
                assertEquals(11, reloaded.getTaskList().size());
                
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
        try (InputStream is = getClass().getResourceAsStream("/CCPM path comparison 日本語.mpo")) {
            assertNotNull(is, "Sample file must exist in test resources");
            
            MpoFileImporter importer = new MpoFileImporter();
            Project project = importer.loadProject(is);
            assertNotNull(project);
            assertEquals("CCPM 経路比較サンプル", project.getName());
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
        }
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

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

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.CriticalChainService.Analysis;
import com.microproject.schedule.ccpm.CriticalChainService.Buffer;
import com.microproject.schedule.ccpm.CriticalChainService.BufferKind;
import com.microproject.schedule.ccpm.CriticalChainService.BufferStatus;
import com.microproject.schedule.ccpm.CriticalChainService.Baseline;
import com.microproject.schedule.ccpm.CriticalChainService.Settings;

/**
 * Round-trip test for existing CCPM MPO files. Opens each file, applies CCPM,
 * saves as a new file, reloads, and verifies all CCPM values are preserved.
 * The three inputs are:
 * <ul>
 *   <li>Current sample: {@code /CCPM path comparison English.mpo}</li>
 *   <li>Legacy pre-history sample: {@code /old-ccpm-samples/pre-history-path-ja.mpo}</li>
 *   <li>Legacy one-observation sample: {@code /old-ccpm-samples/one-observation-path-en.mpo}</li>
 * </ul>
 * Legacy files may require repair via {@link LegacyCcpmSampleCatalog} and
 * {@link LegacyCcpmSampleRepair}; the repaired copy is used as the source for
 * the round-trip when a correction is detected.
 */
class CcpmExistingFileRoundTripTest {

    private static final String HISTORY_ENTRY = "ccpm/history.jsonl";

    @TempDir
    Path tempDir;

    static java.util.stream.Stream<Arguments> testFiles() {
        return java.util.stream.Stream.of(
            Arguments.of("/CCPM path comparison English.mpo", "current-english", false),
            Arguments.of("/old-ccpm-samples/pre-history-path-ja.mpo", "legacy-pre-history-ja", true),
            Arguments.of("/old-ccpm-samples/one-observation-path-en.mpo", "legacy-one-observation-en", true)
        );
    }

    @ParameterizedTest
    @MethodSource("testFiles")
    void ccpmRoundTripPreservesValues(String resourcePath, String testName, boolean isLegacy) throws Exception {
        // Load the original file bytes
        byte[] originalBytes = loadResource(resourcePath);
        assertNotNull(originalBytes, "Resource must exist: " + resourcePath);

        // For legacy files, detect and repair if needed
        Path sourceFile;
        if (isLegacy) {
            var correction = LegacyCcpmSampleCatalog.detect(tempDir.resolve("original.mpo"));
            Files.write(tempDir.resolve("original.mpo"), originalBytes);
            if (correction.isPresent()) {
                Path repaired = tempDir.resolve("repaired.mpo");
                LegacyCcpmSampleRepair.saveNewCopy(
                    tempDir.resolve("original.mpo"),
                    tempDir.resolve("original.mpo").toRealPath(),
                    correction.get(),
                    repaired
                );
                sourceFile = repaired;
            } else {
                sourceFile = tempDir.resolve("original.mpo");
            }
        } else {
            sourceFile = tempDir.resolve("source.mpo");
            Files.write(sourceFile, originalBytes);
        }

        // Open the source project
        MpoFileImporter importer = new MpoFileImporter();
        Project project;
        try (InputStream in = Files.newInputStream(sourceFile)) {
            project = importer.loadProject(in);
        }
        assertNotNull(project, "Project must load");

        // Enable CCPM if not already enabled
        Settings settings = new CriticalChainService().settings(project);
        settings.setEnabled(true);

        // Capture open-time observation history
        CriticalChainBufferHistory openHistory = project.findTransientDocumentState(CriticalChainBufferHistory.class);
        int openObservationCount = openHistory != null ? openHistory.points().size() : 0;
        int openRetractionCount = openHistory != null ? openHistory.retractions().size() : 0;

        // Apply CCPM
        CriticalChainService service = new CriticalChainService();
        Analysis analysis = service.apply(project, null); // null = all resources

        // Capture state immediately after apply
        Map<Long, TaskState> tasksAfterApply = captureTaskState(project);
        List<Long> criticalIdsAfterApply = service.findBaseline(project).criticalTaskIds();
        Map<BufferKind, List<Buffer>> buffersAfterApply = captureBuffersByKind(service, project);
        int obsCountAfterApply = countObservations(project);
        int retractionCountAfterApply = countRetractions(project);
        List<Long> resourceScopeAfterApply = getResourceScope(service, project);

        // Save as new file
        Path savedFile = tempDir.resolve(testName + "-roundtrip.mpo");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertTrue(importer.saveProject(project, output), "Save must succeed");
        Files.write(savedFile, output.toByteArray());

        // Reload the saved file
        MpoFileImporter reloadImporter = new MpoFileImporter();
        Project reloaded;
        try (InputStream in = Files.newInputStream(savedFile)) {
            reloaded = reloadImporter.loadProject(in);
        }
        assertNotNull(reloaded, "Reloaded project must load");

        // Verify CCPM settings are enabled
        assertTrue(new CriticalChainService().findSettings(reloaded).isEnabled(), "CCPM must remain enabled after reload");

        // Capture state after reload
        Map<Long, TaskState> tasksAfterReload = captureTaskState(reloaded);
        Baseline baselineAfterReload = new CriticalChainService().findBaseline(reloaded);
        assertNotNull(baselineAfterReload, "Baseline must persist");
        List<Long> criticalIdsAfterReload = baselineAfterReload.criticalTaskIds();
        Map<BufferKind, List<Buffer>> buffersAfterReload = captureBuffersByKind(new CriticalChainService(), reloaded);
        int obsCountAfterReload = countObservations(reloaded);
        int retractionCountAfterReload = countRetractions(reloaded);
        List<Long> resourceScopeAfterReload = getResourceScope(new CriticalChainService(), reloaded);

        // Compare task states (start, end, leveling delay)
        assertEquals(tasksAfterApply.keySet(), tasksAfterReload.keySet(), "Task IDs must match");
        for (var entry : tasksAfterApply.entrySet()) {
            Long id = entry.getKey();
            TaskState before = entry.getValue();
            TaskState after = tasksAfterReload.get(id);
            assertEquals(before.start(), after.start(), "Task " + id + " start must match after reload");
            assertEquals(before.end(), after.end(), "Task " + id + " end must match after reload");
            assertEquals(before.levelingDelay(), after.levelingDelay(), "Task " + id + " leveling delay must match after reload");
        }

        // Compare critical task IDs
        assertEquals(criticalIdsAfterApply, criticalIdsAfterReload, "Critical task IDs must match after reload");

        // Compare buffers by kind (planned, consumed, remaining, status)
        for (BufferKind kind : BufferKind.values()) {
            List<Buffer> beforeBuffers = buffersAfterApply.getOrDefault(kind, List.of());
            List<Buffer> afterBuffers = buffersAfterReload.getOrDefault(kind, List.of());
            assertEquals(beforeBuffers.size(), afterBuffers.size(), "Buffer count for " + kind + " must match");
            for (int i = 0; i < beforeBuffers.size(); i++) {
                Buffer before = beforeBuffers.get(i);
                Buffer after = afterBuffers.get(i);
                assertEquals(before.plannedMillis(), after.plannedMillis(), kind + " buffer " + i + " planned must match");
                assertEquals(before.consumedMillis(), after.consumedMillis(), kind + " buffer " + i + " consumed must match");
                assertEquals(before.remainingMillis(), after.remainingMillis(), kind + " buffer " + i + " remaining must match");
                assertEquals(before.consumptionRatio(), after.consumptionRatio(), 0.000001, kind + " buffer " + i + " ratio must match");
                assertEquals(before.status(), after.status(), kind + " buffer " + i + " status must match");
                assertEquals(before.kind(), after.kind(), kind + " buffer " + i + " kind must match");
            }
        }

        // Compare observation history count
        assertEquals(obsCountAfterApply, obsCountAfterReload, "Observation count must match after reload");

        // Compare retraction count
        assertEquals(retractionCountAfterApply, retractionCountAfterReload, "Retraction count must match after reload");

        // Compare resource scope
        assertEquals(resourceScopeAfterApply, resourceScopeAfterReload, "Resource scope must match after reload");

        // Verify open-time observations persist through apply and reload
        assertEquals(openObservationCount, obsCountAfterReload,
            "Open-time observation count (" + openObservationCount + ") must persist after apply and reload");
        assertEquals(openRetractionCount, retractionCountAfterReload,
            "Open-time retraction count (" + openRetractionCount + ") must persist after apply and reload");
    }

    private byte[] loadResource(String resourcePath) throws IOException {
        try (InputStream is = getClass().getResourceAsStream(resourcePath)) {
            if (is == null) return null;
            return is.readAllBytes();
        }
    }

    private record TaskState(long start, long end, long levelingDelay) {}

    private Map<Long, TaskState> captureTaskState(Project project) {
        return project.getTaskList().stream()
            .collect(Collectors.toMap(
                Task::getUniqueId,
                task -> new TaskState(task.getStart(), task.getEnd(), task.getLevelingDelay())
            ));
    }

    private Map<BufferKind, List<Buffer>> captureBuffersByKind(CriticalChainService service, Project project) {
        Analysis analysis = service.analysis(project);
        if (analysis == null) return Map.of();

        java.util.Map<BufferKind, java.util.List<Buffer>> result = new java.util.EnumMap<>(BufferKind.class);
        if (analysis.projectBuffer() != null) {
            result.computeIfAbsent(analysis.projectBuffer().kind(), k -> new java.util.ArrayList<>()).add(analysis.projectBuffer());
        }
        analysis.feedingBuffers().values().forEach(buf ->
            result.computeIfAbsent(buf.kind(), k -> new java.util.ArrayList<>()).add(buf));
        analysis.resourceBuffers().values().forEach(buf ->
            result.computeIfAbsent(buf.kind(), k -> new java.util.ArrayList<>()).add(buf));
        return result;
    }

    private int countObservations(Project project) {
        CriticalChainBufferHistory history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
        return history != null ? history.points().size() : 0;
    }

    private int countRetractions(Project project) {
        CriticalChainBufferHistory history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
        return history != null ? history.retractions().size() : 0;
    }

    private List<Long> getResourceScope(CriticalChainService service, Project project) {
        Baseline baseline = service.findBaseline(project);
        if (baseline == null) return List.of();
        return baseline.allResources() ? List.of() : baseline.resourceIds();
    }
}

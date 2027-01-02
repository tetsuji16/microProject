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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.schedule.ccpm.CriticalChainService;

/**
 * Applies CCPM to existing MPO files, saves a new copy, and checks that every CCPM value
 * survives the reload. The pre-history and one-observation samples take the legacy calendar
 * repair; the latter has its own correction, which keeps the recorded observation (#2168).
 */
class CcpmExistingFileRoundTripTest {

	@TempDir
	Path directory;

	@ParameterizedTest(name = "appliedCcpmValuesSurviveSavingAndReopening[{index}] {arguments}")
	@CsvSource({
		"/CCPM path comparison English.mpo, false, 0",
		"/old-ccpm-samples/pre-history-path-ja.mpo, true, 0",
		"/old-ccpm-samples/one-observation-path-en.mpo, true, 1"
	})
	void appliedCcpmValuesSurviveSavingAndReopening(String resource, boolean repaired, int openObservations)
			throws Exception {
		Path source = directory.resolve("source.mpo");
		try (var input = getClass().getResourceAsStream(resource)) {
			assertNotNull(input, resource);
			Files.copy(input, source);
		}
		var correction = LegacyCcpmSampleCatalog.detect(source);
		assertEquals(repaired, correction.isPresent(), "legacy calendar repair is offered");
		if (repaired) {
			Path copy = directory.resolve("repaired.mpo");
			LegacyCcpmSampleRepair.saveNewCopy(source, source.toRealPath(), correction.orElseThrow(), copy);
			source = copy;
		}

		Project project = open(source);
		var service = new CriticalChainService();
		History opened = history(project);
		assertEquals(openObservations, opened.points().size(), "observations recorded in the file");

		service.settings(project).setEnabled(true);
		service.apply(project, null);
		State applied = state(service, project);
		assertFalse(applied.tasks().isEmpty());
		assertFalse(applied.baseline().criticalTaskIds().isEmpty());
		assertTrue(applied.analysis().projectBuffer().plannedMillis() > 0);
		assertEquals(opened, applied.history(), "applying CCPM keeps the recorded observations");

		Path saved = directory.resolve("saved.mpo");
		try (var output = Files.newOutputStream(saved)) {
			assertTrue(new MpoFileImporter().saveProject(project, output));
		}
		Project reopened = open(saved);
		assertTrue(new CriticalChainService().findSettings(reopened).isEnabled());
		State reloaded = state(new CriticalChainService(), reopened);
		assertEquals(applied.tasks(), reloaded.tasks(), "task dates and leveling delays");
		assertEquals(applied.baseline(), reloaded.baseline(), "critical tasks and resource scope");
		assertEquals(applied.analysis().projectBuffer(), reloaded.analysis().projectBuffer(), "project buffer");
		assertEquals(applied.analysis().feedingBuffers(), reloaded.analysis().feedingBuffers(), "feeding buffers");
		assertEquals(applied.analysis().resourceBuffers(), reloaded.analysis().resourceBuffers(), "resource buffers");
		assertEquals(applied.history(), reloaded.history(), "observations and retractions");
	}

	private record TaskState(long start, long end, long levelingDelay) { }

	private record History(List<CriticalChainBufferHistory.Point> points,
			List<CriticalChainBufferHistory.Retraction> retractions) { }

	private record State(Map<Long, TaskState> tasks, CriticalChainService.Baseline baseline,
			CriticalChainService.Analysis analysis, History history) { }

	private static State state(CriticalChainService service, Project project) {
		Map<Long, TaskState> tasks = new LinkedHashMap<>();
		for (Task task : project.getTaskList())
			tasks.put(task.getUniqueId(), new TaskState(task.getStart(), task.getEnd(), task.getLevelingDelay()));
		return new State(tasks, service.findBaseline(project), service.analysis(project), history(project));
	}

	private static History history(Project project) {
		var history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
		return history == null ? new History(List.of(), List.of()) : new History(history.points(), history.retractions());
	}

	private static Project open(Path file) throws Exception {
		try (var input = Files.newInputStream(file)) {
			return new MpoFileImporter().loadProject(input);
		}
	}
}

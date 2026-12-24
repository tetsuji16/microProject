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

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.TreeMap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.options.CalendarOption;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.schedule.ccpm.CriticalChainService;

/**
 * Pins the schedule and CCPM buffer values of the downloadable samples, and keeps their
 * resource sheets free of the unused placeholder resource (#3153).
 * The digest covers every task start and finish (GMT-read milliseconds), the recorded
 * observations and the buffers after applying CCPM.
 */
class CcpmSampleContentTest {

	private CalendarOption previousOptions;

	@BeforeEach
	void rememberCalendarOptions() {
		previousOptions = CalendarOption.getInstance();
	}

	@AfterEach
	void restoreCalendarOptions() {
		CalendarOption.setInstance(previousOptions);
	}

	@ParameterizedTest(name = "{0}")
	@CsvSource({
		"CCPM path comparison English.mpo, tasks=11 observations=0 buffer=907200000/0 feeding=1, 9f419ae8ec406cc5cfc2dafbd77811abe0895c5f5559d5835eee2bce8da98a61",
		"CCPM path comparison 日本語.mpo, tasks=11 observations=0 buffer=2721600000/0 feeding=1, c950c47b579e295b902df4b28fb5e353aaa2d1b91e034dfcde8e57261454654a",
		"CCPM sample English.mpo, tasks=11 observations=0 buffer=907200000/0 feeding=1, 9f419ae8ec406cc5cfc2dafbd77811abe0895c5f5559d5835eee2bce8da98a61",
		"CCPM 標準システム導入 20タスク.mpo, tasks=20 observations=0 buffer=316800000/0 feeding=5, db9ce281f99e0d7d0d4558a14685637f93e499090089554b42dda560808387b2",
		"CCPM 標準システム導入 20タスク（履歴付き）.mpo, tasks=20 observations=4 buffer=316800000/0 feeding=5, fffc0c86001f7437003522f1d470613b8b4f2c797bc6aa1cc7e18f9a3af5b6d7"
	})
	void sampleKeepsScheduleAndBuffersAndHasNoResources(String name, String summary, String digest)
			throws Exception {
		MpoFileImporter reader = new MpoFileImporter();
		reader.setFileName(findSample(name).getAbsolutePath());
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.importFile();
		Project project = reader.getProject();
		// Opening a project in the application activates its calendar options.
		if (project.getCalendarOption() != null) CalendarOption.setInstance(project.getCalendarOption());
		var service = new CriticalChainService();
		StringBuilder values = new StringBuilder();
		appendTasks(values, project);
		var history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
		int observations = history == null ? 0 : history.points().size();
		values.append(history == null ? "" : history.points().toString()).append('\n');

		service.settings(project).setEnabled(true);
		service.apply(project, null);
		var analysis = service.analysis(project);
		appendTasks(values, project);
		// A resource with no assignments gets an empty buffer; it carries no schedule value.
		var resourceBuffers = new TreeMap<>(analysis.resourceBuffers());
		resourceBuffers.values().removeIf(buffer -> buffer.plannedMillis() == 0 && buffer.consumedMillis() == 0);
		values.append(analysis.criticalTaskIds()).append('\n')
			.append(analysis.projectBuffer()).append('\n')
			.append(new TreeMap<>(analysis.feedingBuffers())).append('\n')
			.append(resourceBuffers).append('\n');

		String actualSummary = "tasks=" + project.getTaskList().size() + " observations=" + observations
			+ " buffer=" + analysis.projectBuffer().plannedMillis() + "/" + analysis.projectBuffer().consumedMillis()
			+ " feeding=" + analysis.feedingBuffers().size();
		String actualDigest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
			.digest(values.toString().getBytes(StandardCharsets.UTF_8)));
		assertEquals(summary + " " + digest, actualSummary + " " + actualDigest, values.toString());
		assertEquals(0, project.getResourcePool().getResourceList().size(), "resources");
	}

	private static void appendTasks(StringBuilder values, Project project) {
		for (Task task : project.getTaskList())
			values.append(task.getUniqueId()).append(' ').append(task.getStart()).append(' ')
				.append(task.getEnd()).append('\n');
	}

	private static File findSample(String name) {
		for (String prefix : new String[] { "samples/", "../samples/", "../../samples/" }) {
			File sample = new File(prefix + name);
			if (sample.isFile()) return sample;
		}
		throw new AssertionError("Missing sample: " + name);
	}
}

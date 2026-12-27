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
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.TreeMap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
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
		"CCPM path comparison English.mpo, tasks=11 observations=0 buffer=907200000/0 feeding=1, d0ecfc1094e40b58be07221b4fc3c81b0a6b6a1140b31b557d6c56ae3dccb36b",
		"CCPM path comparison 日本語.mpo, tasks=11 observations=0 buffer=2721600000/0 feeding=1, 9eeab1c07af10a66e83433da3956b4fd5dff16772b2f25fc8670b5b21487d7b8",
		"CCPM sample English.mpo, tasks=11 observations=0 buffer=907200000/0 feeding=1, eb4d67e9297d4dab3d770693382c57389efc573d5688e8cbe7b030a3b27bb3aa",
		"CCPM 標準システム導入 20タスク.mpo, tasks=20 observations=0 buffer=316800000/0 feeding=5, db9ce281f99e0d7d0d4558a14685637f93e499090089554b42dda560808387b2",
		"CCPM 標準システム導入 20タスク（履歴付き）.mpo, tasks=20 observations=4 buffer=316800000/0 feeding=5, fffc0c86001f7437003522f1d470613b8b4f2c797bc6aa1cc7e18f9a3af5b6d7"
	})
	void sampleKeepsScheduleAndBuffersAndHasNoResources(String name, String summary, String digest)
			throws Exception {
		assertValuesAndNoResources(findSample(name), summary, digest);
	}

	/**
	 * The archives that replace a recognized old sample when it is opened. The two that are copies of
	 * the samples above are covered by their bytes. The two "77835ec9b" editions are not listed:
	 * their placeholder resource carries assignments.
	 */
	@ParameterizedTest(name = "{0}")
	@CsvSource({
		"english-path, tasks=11 observations=0 buffer=907200000/0 feeding=1, eb4d67e9297d4dab3d770693382c57389efc573d5688e8cbe7b030a3b27bb3aa",
		"japanese-path, tasks=11 observations=0 buffer=2721600000/0 feeding=1, 15b48c4b04255623e9488199d859aaf6524a299cd240591d2476ed74acb23da4",
		"one-observation-path-en, tasks=11 observations=1 buffer=907200000/0 feeding=1, 2df48c5ddb5b0138113044cbd80ef058a0fd56ea32defebc2085b26cce9f0eef",
		"one-observation-path-ja, tasks=11 observations=1 buffer=2721600000/0 feeding=1, c2bdf6b02aaa90cc6cdf0f56deea7699b2e0ab7c50ad359c9d31899925dc9aa2",
		"one-observation-standard-ja, tasks=20 observations=1 buffer=316800000/0 feeding=5, 0b6f6401acd73d576946ec459dad4f1c5395902dceca48ce165cdf44d04d681d",
		"path-en-ef4cde38e, tasks=11 observations=0 buffer=907200000/0 feeding=1, fc485c9ff80d5a2afc99a9890e251666d43ac3fbb72251cfc2805e54941c47b9",
		"path-ja-ef4cde38e, tasks=11 observations=0 buffer=2721600000/0 feeding=1, 3123a3bba3166b72ce6a5a038f1fbdd070eca7af88e02353ce035d6b6f0363ab",
		"standard-ja-838763ca1, tasks=20 observations=0 buffer=252000000/0 feeding=5, 168e454ddccbb3459fb6a3fa7cb7f1b388bc6a0844dc465ad9f4035cc22930a6",
		"standard-ja-d0f17a65b, tasks=20 observations=0 buffer=187200000/0 feeding=5, 9c8236b8e22ebe6039ea91a6a7b660190a866b17908e32edcb50564a22b1bc96"
	})
	void replacementArchiveKeepsScheduleAndBuffersAndHasNoResources(String name, String summary, String digest,
			@TempDir Path directory) throws Exception {
		Path archive = directory.resolve(name + ".mpo");
		try (var input = getClass().getResourceAsStream("legacy-ccpm/" + name + ".mpo")) {
			assertNotNull(input, name);
			Files.copy(input, archive);
		}
		assertValuesAndNoResources(archive.toFile(), summary, digest);
	}

	private static void assertValuesAndNoResources(File file, String summary, String digest) throws Exception {
		MpoFileImporter reader = new MpoFileImporter();
		reader.setFileName(file.getAbsolutePath());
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

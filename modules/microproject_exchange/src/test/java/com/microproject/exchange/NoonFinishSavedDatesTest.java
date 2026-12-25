/*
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
 */
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.InputStream;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;

/**
 * #3174: opening a file saved before work ending with the morning finished at noon
 * keeps the saved task dates. Assignment dates are computed and are not asserted.
 */
class NoonFinishSavedDatesTest {
	/** Saved without task-schedules.json, so its dates are recalculated on open. */
	@Test
	void fileWithoutTaskSchedulesKeepsItsSavedTaskDates() throws Exception {
		Project project = open("legacy-ccpm/path-en-77835ec9b.mpo");
		assertTask(project, 4, "2026-09-08T13:00:00Z", "2026-09-11T13:00:00Z");
		assertTask(project, 5, "2026-09-11T13:00:00Z", "2026-09-14T13:00:00Z");
		assertTask(project, 10, "2026-09-07T08:00:00Z", "2026-09-08T13:00:00Z");

		// Once the schedule is recalculated the new rule applies.
		project.recalculate();
		assertEquals(Instant.parse("2026-09-08T12:00:00Z"), Instant.ofEpochMilli(task(project, 10).getEnd()));
	}

	@Test
	void fileWithTaskSchedulesKeepsItsSavedTaskDates() throws Exception {
		Project project = open("legacy/native-noon-finish-before-3174.mpo");
		int tasks = 0;
		for (var iterator = project.getTaskOutlineIterator(); iterator.hasNext();) {
			if (iterator.next() instanceof NormalTask task) {
				assertEquals(Instant.parse("2030-06-07T13:00:00Z"), Instant.ofEpochMilli(task.getEnd()), task.getName());
				tasks++;
			}
		}
		assertEquals(2, tasks);
	}

	private Project open(String resource) throws Exception {
		try (InputStream input = NoonFinishSavedDatesTest.class.getResourceAsStream(resource)) {
			assertNotNull(input, resource);
			return new MpoFileImporter().loadProject(input);
		}
	}

	private static NormalTask task(Project project, long uniqueId) {
		return (NormalTask) project.findByUniqueId(uniqueId);
	}

	private static void assertTask(Project project, long uniqueId, String start, String finish) {
		NormalTask task = task(project, uniqueId);
		assertEquals(Instant.parse(start), Instant.ofEpochMilli(task.getStart()), "start of " + uniqueId);
		assertEquals(Instant.parse(finish), Instant.ofEpochMilli(task.getEnd()), "finish of " + uniqueId);
	}
}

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
package com.microproject.exchange.mpx.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import org.junit.jupiter.api.Test;
import org.mpxj.Duration;
import org.mpxj.ProjectFile;
import org.mpxj.TimeUnit;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Issue #1853: an imported task leveling delay used a 24-hour day and dropped the elapsed flag.
 * A working day follows the source project's MinutesPerDay; an elapsed day stays 24 wall-clock hours.
 */
class MpxTaskLevelingDelayTest {
	private static final long HOUR = 60L * 60L * 1000L;

	@Test
	void workingDayLevelingDelayUsesTheSourceProjectsMinutesPerDay() throws Exception {
		NormalTask task = importLevelingDelay(Duration.getInstance(2, TimeUnit.DAYS));

		assertEquals(16L * HOUR, task.getLevelingDelay());
		assertFalse(com.microproject.datatype.Duration.isElapsed(task.getLevelingDelay()));
		assertEquals(task.getLevelingDelay(), roundTrip(task).getLevelingDelay(),
			"saving and reopening must keep the leveling delay");
	}

	@Test
	void elapsedLevelingDelayStaysElapsed() throws Exception {
		NormalTask task = importLevelingDelay(Duration.getInstance(2, TimeUnit.ELAPSED_DAYS));

		assertTrue(com.microproject.datatype.Duration.isElapsed(task.getLevelingDelay()));
		assertEquals(48L * HOUR, com.microproject.datatype.Duration.millis(task.getLevelingDelay()));
		assertEquals(task.getLevelingDelay(), roundTrip(task).getLevelingDelay(),
			"saving and reopening must keep the elapsed leveling delay");
	}

	@Test
	void percentLevelingDelayDoesNotFailTheImport() {
		assertEquals(0L, importLevelingDelay(Duration.getInstance(50, TimeUnit.PERCENT)).getLevelingDelay());
		assertEquals(0L, importLevelingDelay(Duration.getInstance(50, TimeUnit.ELAPSED_PERCENT)).getLevelingDelay());
	}

	private static NormalTask importLevelingDelay(Duration delay) {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Delayed");
		ProjectFile file = new ProjectFile();
		file.getProjectProperties().setMinutesPerDay(Integer.valueOf(480));
		file.getProjectProperties().setMinutesPerWeek(Integer.valueOf(2400));
		org.mpxj.Task source = file.addTask();
		source.setLevelingDelay(delay);
		MpxImportState state = new MpxImportState();
		state.setMpxProjectFile(file);
		state.setProjectBaseCalendar(project.getWorkCalendar());
		new MpxTaskConverter().from(source, task, state);
		return task;
	}

	private static NormalTask roundTrip(NormalTask task) throws Exception {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(task.getProject(), bytes));
		Project reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(bytes.toByteArray()));
		return (NormalTask) reopened.getTaskList().stream().filter(t -> "Delayed".equals(t.getName()))
			.findFirst().orElseThrow();
	}
}

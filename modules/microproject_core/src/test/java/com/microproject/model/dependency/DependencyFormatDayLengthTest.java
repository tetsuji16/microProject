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
package com.microproject.model.dependency;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.resource.ResourcePool;
import com.microproject.node.NodeFactory;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Issue #1843: the Predecessors and Successors cells show and read a lag in the owning project's day length,
 * like the dependency dialog, instead of the application-wide eight-hour day.
 */
class DependencyFormatDayLengthTest {
	private static final long HOUR = 60L * 60L * 1000L;

	@ParameterizedTest(name = "estimated predecessor: {0}")
	@CsvSource({
		"1FS+10%,  2880000, 2026-06-09T08:48:00Z",
		"1FS-10%, -2880000, 2026-06-08T16:12:00Z",
		"1FS+50%, 14400000, 2026-06-09T13:00:00Z"
	})
	void percentageLagUsesWorkingTimeWithoutDurationMetadata(String input, long expectedLead,
			String expectedStart) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("percentage-lag", undo), undo);
		project.initialize(false, false);
		long monday = java.time.Instant.parse("2026-06-08T08:00:00Z").toEpochMilli();
		project.setStart(monday);
		project.setStartConstraint(monday);
		NormalTask predecessor = project.createScriptedTask();
		predecessor.setId(1L);
		predecessor.setDuration(8L * HOUR);
		NormalTask successor = project.createScriptedTask();
		successor.setId(2L);
		successor.setDuration(8L * HOUR);
		project.recalculate();
		predecessor.setEstimated(true);

		successor.setPredecessors(input);
		Dependency link = (Dependency) successor.getPredecessorList().iterator().next();
		assertEquals(expectedLead, link.getLeadValue(), "working lag must contain only signed milliseconds");
		project.recalculate();
		assertEquals(java.time.Instant.parse(expectedStart).toEpochMilli(), successor.getStart());
		predecessor.setEstimated(false);
		project.recalculate();
		assertEquals(expectedLead, link.getLeadValue());
		assertEquals(java.time.Instant.parse(expectedStart).toEpochMilli(), successor.getStart());
	}

	@ParameterizedTest(name = "{0}-hour day")
	@CsvSource({ "6", "8" })
	void dependencyCellsUseTheProjectDayLengthForLag(int hoursPerDay) throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("lag-day-length", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		DurationDefaults defaults = new DurationDefaults(hoursPerDay * 60.0D, hoursPerDay * 300.0D, 20.0D,
			TimeUnit.HOURS, TimeUnit.HOURS);
		project.setDurationDefaults(defaults);
		NormalTask predecessor = new NormalTask(project);
		NormalTask successor = new NormalTask(project);
		project.connectTask(predecessor);
		project.connectTask(successor);
		project.addToDefaultOutline(null, NodeFactory.getInstance().createNode(predecessor));
		project.addToDefaultOutline(null, NodeFactory.getInstance().createNode(successor));
		predecessor.setId(1L);
		successor.setId(2L);
		long oneProjectDay = hoursPerDay * HOUR;
		long oneDayLag = Duration.getInstance(1.0D, TimeUnit.DAYS, defaults);
		assertEquals(oneProjectDay, Duration.millis(oneDayLag));
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, oneDayLag, this);
		String id = String.valueOf(predecessor.getId());
		String successorId = String.valueOf(successor.getId());

		assertEquals(id + "FS+1 day", successor.getPredecessors());
		assertEquals(successorId + "FS+1 day", predecessor.getSuccessors());

		successor.setPredecessors(id + "FS+2 days");
		Dependency parsed = (Dependency) successor.getPredecessorList().iterator().next();
		assertEquals(2L * oneProjectDay, Duration.millis(parsed.getLag()),
			"a lag typed in days must use the project's day length");
		assertEquals(id + "FS+2 days", successor.getPredecessors());
	}

	/**
	 * Issue #1955: display uses the row task's project, as parsing does (a typed id resolves only inside that
	 * project), so a lag shown for a link to a project with another day length reads back as the same milliseconds.
	 */
	@Test
	void lagRoundTripsAcrossProjectsWithDifferentDayLengths() throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		DurationDefaults sixHour = new DurationDefaults(360.0D, 1800.0D, 20.0D, TimeUnit.HOURS, TimeUnit.HOURS);
		DurationDefaults eightHour = new DurationDefaults(480.0D, 2400.0D, 20.0D, TimeUnit.HOURS, TimeUnit.HOURS);
		NormalTask predecessor = taskIn("lag-p1", undoController, sixHour, 1L);
		NormalTask successor = taskIn("lag-p2", undoController, eightHour, 2L);
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS,
			Duration.getInstance(2.0D, TimeUnit.DAYS, eightHour), this);
		Dependency dependency = (Dependency) successor.getPredecessorList().iterator().next();
		assertEquals(2L * 8L * HOUR, Duration.millis(dependency.getLag()));
		assertEquals("1FS+2 days", successor.getPredecessors(), "display uses the row task's project day length");
	}

	private NormalTask taskIn(String name, DataFactoryUndoController undoController, DurationDefaults defaults, long id) {
		ResourcePool resourcePool = ResourcePool.createRourcePool(name, undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		project.setDurationDefaults(defaults);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		project.addToDefaultOutline(null, NodeFactory.getInstance().createNode(task));
		task.setId(id);
		return task;
	}
}

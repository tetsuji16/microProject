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
package com.microproject.model.assignment;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.field.FieldContext;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.SchedulingType;
import com.microproject.undo.DataFactoryUndoController;

/** Entering more actual work than work in a table cell raises the work to the actual work. */
class ActualWorkOverTotalTest {
	private static final long HOUR = 3_600_000L;

	@ParameterizedTest
	@CsvSource({ "TASK,0,0", "TASK,1,0", "TASK,1,0.5", "TASK,2,0", "TASK,1,1",
		"ASSIGNMENT,1,0", "ASSIGNMENT,1,0.5", "ASSIGNMENT,2,0", "ASSIGNMENT,1,1" })
	void actualWorkAboveWorkBecomesTheWork(String row, int resources, double percent) throws Exception {
		Project project = project(resources, percent);
		var task = (NormalTask) project.getTasks().getFirst();
		Object edited = "TASK".equals(row) ? task : task.getAssignments().getFirst();

		Configuration.getFieldFromId("Field.actualWork").setText(edited, "40h", new FieldContext());
		project.recalculate();

		assertEquals(40 * HOUR, actual(edited), "actual work");
		assertEquals(40 * HOUR, work(edited), "work");
		if (edited == task || resources < 2) assertEquals(1D, task.getPercentComplete(), "complete");
	}

	@ParameterizedTest
	@CsvSource({ "TASK,4", "TASK,16", "ASSIGNMENT,4", "ASSIGNMENT,16" })
	void actualWorkUpToTheWorkKeepsTheWork(String row, int hours) throws Exception {
		Project project = project(1, 0D);
		var task = (NormalTask) project.getTasks().getFirst();
		Object edited = "TASK".equals(row) ? task : task.getAssignments().getFirst();

		Configuration.getFieldFromId("Field.actualWork").setText(edited, hours + "h", new FieldContext());
		project.recalculate();

		assertEquals(hours * HOUR, actual(edited), "actual work");
		assertEquals(16 * HOUR, work(edited), "work");
	}

	@ParameterizedTest
	@CsvSource({ "FIXED_DURATION,TASK", "FIXED_DURATION,ASSIGNMENT", "FIXED_WORK,TASK", "FIXED_WORK,ASSIGNMENT" })
	void everyTaskTypeRaisesItsWork(SchedulingType.Kind type, String row) throws Exception {
		Project project = project(1, 0D);
		var task = (NormalTask) project.getTasks().getFirst();
		task.setSchedulingType(type.code());
		Object edited = "TASK".equals(row) ? task : task.getAssignments().getFirst();

		Configuration.getFieldFromId("Field.actualWork").setText(edited, "40h", new FieldContext());
		project.recalculate();

		assertEquals(40 * HOUR, actual(edited), "actual work");
		assertEquals(40 * HOUR, work(edited), "work");
	}

	@Test
	void theTaskShareFollowsTheWorkOfEachResource() throws Exception {
		Project project = project(2, 0D);
		var task = (NormalTask) project.getTasks().getFirst();
		var first = (Assignment) task.getAssignments().getFirst();
		var second = (Assignment) task.getAssignments().get(1);
		first.setWork(Duration.millis(first.getWork(null)) * 3, null);
		project.recalculate();
		long before = work(first);
		long total = work(task);

		Configuration.getFieldFromId("Field.actualWork").setText(task, "100h", new FieldContext());
		project.recalculate();

		assertEquals(100 * HOUR, actual(task), "actual work");
		assertEquals(100 * HOUR, work(first) + work(second), "work");
		assertEquals(100D * HOUR * before / total, work(first), 1D, "share of the first resource");
	}

	/** Cost and material resources do no work, also where no assignment has any work to share by. */
	@ParameterizedTest
	@CsvSource({ "COST,false", "COST,true", "MATERIAL,false", "MATERIAL,true" })
	void onlyWorkResourcesTakeTheActualWork(ResourceType.Kind kind, boolean noWork) throws Exception {
		Project project = project(0, 0D);
		var task = (NormalTask) project.getTasks().getFirst();
		ResourceImpl other = project.getResourcePool().newResourceInstance();
		other.setName("other");
		other.setResourceTypeKind(kind);
		var otherAssignment = AssignmentService.getInstance().newAssignment(task, other, 3D, 0L, this);
		ResourceImpl worker = project.getResourcePool().newResourceInstance();
		worker.setName("worker");
		var workerAssignment = AssignmentService.getInstance().newAssignment(task, worker, 1D, 0L, this);
		if (noWork) workerAssignment.setWork(0L, null);
		project.recalculate();
		double units = otherAssignment.getUnits();

		Configuration.getFieldFromId("Field.actualWork").setText(task, "40h", new FieldContext());
		project.recalculate();

		assertEquals(40 * HOUR, actual(workerAssignment), "actual work of the worker");
		assertEquals(40 * HOUR, actual(task), "actual work of the task");
		assertEquals(units, otherAssignment.getUnits(), "units of the other resource");
	}

	private Project project(int resources, double percent) {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("actual", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setDuration(2 * 8 * HOUR);
		for (int i = 0; i < resources; i++) {
			ResourceImpl resource = pool.newResourceInstance();
			resource.setName("worker" + i);
			AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		}
		project.recalculate();
		if (percent > 0D) {
			task.setPercentComplete(percent);
			project.recalculate();
		}
		return project;
	}

	private static long actual(Object row) {
		return Duration.millis(row instanceof NormalTask task ? task.getActualWork(null)
			: ((Assignment) row).getActualWork(null));
	}

	private static long work(Object row) {
		return Duration.millis(row instanceof NormalTask task ? task.getWork(null) : ((Assignment) row).getWork(null));
	}
}

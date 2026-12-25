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
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.configuration.Configuration;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.undo.FieldEdit;

/** Work progress entered on a task row and on its only assignment row gives the same task progress (#3359). */
class TaskRowProgressAgreementTest {
	private static final long HOUR = 3_600_000L;

	@ParameterizedTest
	@ValueSource(strings = { "actualWork=10h", "actualWork=40h", "actualWork=20h;remainingWork=0h",
		"percentComplete=100%;actualWork=4h", "percentWorkComplete=50%;actualWork=10h",
		"actualWork=30h;actualWork=0h", "actualWork=30h;actualWork=10h", "remainingWork=10h", "actualWork=10h;remainingWork=38h",
		"actualWork=40h;remainingWork=8h", "percentComplete=100%;remainingWork=8h", "actualWork=10h;remainingWork=0h" })
	void bothRowsAgree(String steps) throws Exception {
		assertEquals(progress(steps, false), progress(steps, true));
	}

	/** The Gantt progress bar and earned value read the task percentage, which Undo has to take back as well. */
	@Test
	void undoingAnActualWorkEntryTakesTheDurationProgressBack() throws Exception {
		NormalTask task = task();
		var field = Configuration.getFieldFromId("Field.actualWork");
		Object before = field.getValue(task, new FieldContext());
		field.setText(task, "10h", new FieldContext());
		Object after = field.getValue(task, new FieldContext());
		var edit = new FieldEdit(field, task, after, before, this, new FieldContext());

		edit.undo();
		assertEquals(0.0D, task.getPercentComplete(), "undo");
		edit.redo();
		assertEquals(0.25D, task.getPercentComplete(), "redo");
	}

	/** Remaining = work - actual: the entry changes the work, not the actual work (#3373). */
	@Test
	void remainingWorkIsDividedAmongWorkAssignmentsAndKeepsTheActualWork() throws Exception {
		NormalTask task = task();
		var second = assign(task, "second", ResourceType.WORK);
		var material = assign(task, "material", ResourceType.MATERIAL);
		var first = (Assignment) task.getAssignments().getFirst();
		set(task, "actualWork", "20h");
		long materialWork = material.getWork(null);
		long actual = task.getActualWork(null);
		long remaining = task.getRemainingWork();

		set(task, "remainingWork", (remaining / HOUR * 2) + "h");

		assertEquals(actual, task.getActualWork(null), "actual");
		assertEquals(actual + remaining * 2, task.getWork(null), "work");
		assertEquals(30 * HOUR, first.getWork(null), "first");
		assertEquals(30 * HOUR, second.getWork(null), "second");
		assertEquals(materialWork, material.getWork(null), "material");
	}

	/** A completed assignment keeps its zero while the other still has work left. */
	@Test
	void remainingWorkLeavesACompletedAssignmentAlone() throws Exception {
		NormalTask task = task();
		var second = assign(task, "second", ResourceType.WORK);
		var first = (Assignment) task.getAssignments().getFirst();
		set(first, "actualWork", "40h");
		task.getProject().recalculate();
		double units = first.getUnits();

		set(task, "remainingWork", "48h");

		assertEquals(40 * HOUR, first.getWork(null), "first");
		assertEquals(units, first.getUnits(), "units");
		assertEquals(48 * HOUR, second.getWork(null), "second");
	}

	@Test
	void undoingARemainingWorkEntryRestoresTheWork() throws Exception {
		NormalTask task = task();
		var second = assign(task, "second", ResourceType.WORK);
		set(task, "actualWork", "20h");
		List<Object> before = List.of(task.getWork(null), task.getActualWork(null), second.getWork(null),
				task.getPercentComplete(), task.getPercentWorkComplete(), task.getEnd());
		var field = Configuration.getFieldFromId("Field.remainingWork");
		Object oldValue = field.getValue(task, new FieldContext());
		set(task, "remainingWork", "90h");
		Object newValue = field.getValue(task, new FieldContext());
		var edit = new FieldEdit(field, task, newValue, oldValue, this, new FieldContext());
		long edited = task.getWork(null);

		edit.undo();
		task.getProject().recalculate();
		assertEquals(before, List.of(task.getWork(null), task.getActualWork(null), second.getWork(null),
				task.getPercentComplete(), task.getPercentWorkComplete(), task.getEnd()), "undo");
		edit.redo();
		task.getProject().recalculate();
		assertEquals(edited, task.getWork(null), "redo");
	}

	@Test
	void aSummaryRowDoesNotTakeRemainingWork() throws Exception {
		var project = task().getProject();
		var parent = (NormalTask) project.createLocalTaskNode(null).getImpl();
		var childNode = project.createLocalTaskNode(null);
		var child = (NormalTask) childNode.getImpl();
		assign(child, "child worker", ResourceType.WORK);
		child.setWbsParent(parent);
		parent.setWbsChildrenNodes(List.of(childNode));
		project.recalculate();
		var field = Configuration.getFieldFromId("Field.remainingWork");

		assertEquals(true, field.isReadOnly(parent, new FieldContext()));
	}

	private Assignment assign(NormalTask task, String name, int resourceType) {
		ResourceImpl resource = ((ResourcePool) task.getProject().getResourcePool()).newResourceInstance();
		resource.setName(name);
		resource.setResourceType(resourceType);
		var assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		task.getProject().recalculate();
		return assignment;
	}

	private void set(Object row, String field, String value) throws Exception {
		Configuration.getFieldFromId("Field." + field).setText(row, value, new FieldContext());
		var task = row instanceof NormalTask t ? t : (NormalTask) ((Assignment) row).getTask();
		task.getProject().recalculate();
	}

	private NormalTask task() throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("progress", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setDuration(5 * 8 * HOUR);
		ResourceImpl resource = pool.newResourceInstance();
		resource.setName("worker");
		AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		project.recalculate();
		return task;
	}

	private List<Object> progress(String steps, boolean onTaskRow) throws Exception {
		NormalTask task = task();
		var project = task.getProject();
		for (String step : steps.split(";")) {
			String[] parts = step.split("=");
			Object row = onTaskRow || "percentComplete".equals(parts[0]) ? task : task.getAssignments().getFirst();
			Configuration.getFieldFromId("Field." + parts[0]).setText(row, parts[1], new FieldContext());
			project.recalculate();
		}
		return List.of(task.getPercentComplete(), task.getPercentWorkComplete(), task.getActualFinish() != 0L,
				task.getWork(null), task.getActualWork(null), task.getDurationMillis(), task.getEnd());
	}
}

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
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.undo.FieldEdit;

/** Work progress entered on a task row and on its only assignment row gives the same task progress (#3359). */
class TaskRowProgressAgreementTest {
	private static final long HOUR = 3_600_000L;

	@ParameterizedTest
	@ValueSource(strings = { "actualWork=10h", "actualWork=40h", "actualWork=20h;remainingWork=0h",
		"percentComplete=100%;actualWork=4h", "percentWorkComplete=50%;actualWork=10h",
		"actualWork=30h;actualWork=0h", "actualWork=30h;actualWork=10h" })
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

	@Test
	void remainingWorkOnATaskRowMovesTheDurationProgress() throws Exception {
		NormalTask task = task();

		Configuration.getFieldFromId("Field.remainingWork").setText(task, "10h", new FieldContext());
		task.getProject().recalculate();

		assertEquals(0.75D, task.getPercentComplete());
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
		return List.of(task.getPercentComplete(), task.getPercentWorkComplete(), task.getActualFinish() != 0L);
	}
}

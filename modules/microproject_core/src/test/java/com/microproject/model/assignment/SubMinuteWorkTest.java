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

import com.microproject.configuration.Configuration;
import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.undo.FieldEdit;

/** A quantity under one minute that the program computes or restores is milliseconds, not hours (#3193). */
class SubMinuteWorkTest {
	private static final long HOUR = 60L * 60L * 1000L;
	private static final long HALF_MINUTE = 30_000L;

	private NormalTask task;
	private Assignment assignment;

	private void createAssignment() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(pool, undoController);
		project.initialize(false, false);
		task = project.createScriptedTask();
		project.connectTask(task);
		assignment = AssignmentService.getInstance().newAssignment(task, pool.newResourceInstance(), 1.0d, 0L, this);
		task.setStart(project.getStartDate());
		task.setDuration(CalendarOption.getInstance().getMillisPerDay());
		project.recalculate();
	}

	@Test
	void internallySetRemainingWorkUnderOneMinuteIsKept() {
		createAssignment();
		assignment.setActualWork(HOUR, null);

		assignment.setRemainingWork(HALF_MINUTE, null);

		assertEquals(HALF_MINUTE, assignment.getRemainingWork());
		assertEquals(HOUR, assignment.getActualWork(null));
	}

	@Test
	void internallySetWorkUnderOneMinuteIsKept() {
		createAssignment();

		assignment.setWork(HALF_MINUTE, null);

		assertEquals(HALF_MINUTE, assignment.getWork(null));
	}

	@Test
	void internallySetTaskWorkUnderOneMinuteIsKept() {
		createAssignment();

		task.setWork(HALF_MINUTE);

		assertEquals(HALF_MINUTE, task.getWork(null));
	}

	@Test
	void typedRemainingWorkWithoutUnitStillMeansHours() throws Exception {
		createAssignment();
		assignment.setActualWork(HOUR, null);

		Configuration.getFieldFromId("Field.remainingWork").setText(assignment, "3", null);

		assertEquals(3L * HOUR, assignment.getRemainingWork());
	}

	@Test
	void undoingARemainingWorkEditRestoresTheFraction() throws Exception {
		createAssignment();
		assignment.setActualWork(HOUR, null);
		Field field = Configuration.getFieldFromId("Field.remainingWork");
		field.setText(assignment, "0.5m", null);
		assertEquals(HALF_MINUTE, assignment.getRemainingWork());
		Object oldValue = field.getValue(assignment, null);
		field.setValue(assignment, this, "3h", null);

		new FieldEdit(field, assignment, "3h", oldValue, this, null).undo();

		assertEquals(HALF_MINUTE, assignment.getRemainingWork());
		assertEquals(HOUR, assignment.getActualWork(null));
	}
}

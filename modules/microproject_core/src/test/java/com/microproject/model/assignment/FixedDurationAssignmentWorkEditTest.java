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

import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.schedule.SchedulingType;
import com.microproject.undo.DataFactoryUndoController;

class FixedDurationAssignmentWorkEditTest {
	private static final long HOUR = 60L * 60L * 1000L;

	@Test
	void workEditOnFixedDurationAssignmentWithoutActualsKeepsDatesAndChangesWork() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(pool, undoController);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		project.connectTask(task);
		task.setSchedulingType(SchedulingType.Kind.FIXED_DURATION.code());
		ResourceImpl resource = pool.newResourceInstance();
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0d, 0L, this);
		task.setStart(project.getStartDate());
		task.setDuration(CalendarOption.getInstance().getMillisPerDay());
		project.recalculate();
		assertEquals(8L * HOUR, assignment.getWork(null));
		long start = task.getStart();
		long end = task.getEnd();

		assignment.setWork(3L * HOUR, null);
		project.recalculate();

		assertEquals(3L * HOUR, assignment.getWork(null), "work");
		assertEquals(start, task.getStart(), "task start");
		assertEquals(end, task.getEnd(), "task finish");
		assertEquals(start, assignment.getStart(), "assignment start");
		assertEquals(end, assignment.getEnd(), "assignment finish");
		assertEquals(3D / 8D, assignment.getUnits(), 1e-9, "revised work changes the units");

		// Undo and redo of a field edit set the previous and the new value again (FieldEdit).
		assignment.setWork(8L * HOUR, null);
		project.recalculate();
		assertEquals(8L * HOUR, assignment.getWork(null), "undo work");
		assertEquals(1D, assignment.getUnits(), 1e-9, "undo units");
		assertEquals(start, task.getStart(), "undo start");
		assertEquals(end, task.getEnd(), "undo finish");
		assignment.setWork(3L * HOUR, null);
		project.recalculate();
		assertEquals(3L * HOUR, assignment.getWork(null), "redo work");
		assertEquals(end, task.getEnd(), "redo finish");
	}

	@Test
	void workFieldEditOfOneFixedDurationAssignmentLeavesItsPeerAlone() throws Exception {
		// Both Usage views edit an assignment row's Work through the Work field.
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(pool, undoController);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		project.connectTask(task);
		task.setSchedulingType(SchedulingType.Kind.FIXED_DURATION.code());
		Assignment edited = AssignmentService.getInstance().newAssignment(task, pool.newResourceInstance(), 1.0d, 0L, this);
		Assignment peer = AssignmentService.getInstance().newAssignment(task, pool.newResourceInstance(), 1.0d, 0L, this);
		task.setStart(project.getStartDate());
		task.setDuration(CalendarOption.getInstance().getMillisPerDay());
		project.recalculate();
		long start = task.getStart();
		long end = task.getEnd();
		long peerWork = peer.getWork(null);
		long peerStart = peer.getStart();
		long peerEnd = peer.getEnd();
		double peerUnits = peer.getUnits();

		com.microproject.configuration.Configuration.getFieldFromId("Field.work").setValue(edited, this, "3h", null);
		project.recalculate();

		assertEquals(3L * HOUR, edited.getWork(null), "edited work");
		assertEquals(start, task.getStart(), "task start");
		assertEquals(end, task.getEnd(), "task finish");
		assertEquals(peerWork, peer.getWork(null), "peer work");
		assertEquals(peerStart, peer.getStart(), "peer start");
		assertEquals(peerEnd, peer.getEnd(), "peer finish");
		assertEquals(peerUnits, peer.getUnits(), 1e-9, "peer units");
	}

	@Test
	void unchangedWorkOnFixedDurationAssignmentIsANoOp() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(pool, undoController);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		project.connectTask(task);
		task.setSchedulingType(SchedulingType.Kind.FIXED_DURATION.code());
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, pool.newResourceInstance(), 1.0d, 0L, this);
		task.setStart(project.getStartDate());
		task.setDuration(CalendarOption.getInstance().getMillisPerDay());
		project.recalculate();
		long end = task.getEnd();

		assignment.setWork(8L * HOUR, null);
		project.recalculate();

		assertEquals(8L * HOUR, assignment.getWork(null));
		assertEquals(1D, assignment.getUnits(), 1e-9);
		assertEquals(end, task.getEnd());
	}
}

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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class AssignmentEntryTest {
	private final DataFactoryUndoController undoController = new DataFactoryUndoController();
	private final ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
	private final Project project = Project.createProject(resourcePool, undoController);

	@BeforeEach
	void initializeProject() {
		project.initialize(false, false);
	}

	@Test
	void setAssignmentsFromTaskListReplacesSelectionAndIgnoresUnassignedEntries() {
		NormalTask assignedTask = createTask(project);
		NormalTask unassignedTask = createTask(project);
		ResourceImpl resource = resourcePool.newResourceInstance();
		Assignment assignment = AssignmentService.getInstance().newAssignment(assignedTask, resource, 1.0d, 0L, this);
		Assignment stale = AssignmentService.getInstance().newAssignment(createTask(project), resource, 1.0d, 0L, this);
		AssignmentEntry entry = new AssignmentEntry(resource, new ArrayList<>(List.of(stale)), project);

		entry.setAssignmentsFromTaskList(List.of(assignedTask, "not a task", unassignedTask));

		assertEquals(1, entry.getAssignmentCount());
		assertSame(assignment, entry.assignments.getFirst());

		entry.setAssignmentsFromTaskList(List.of("not a task", unassignedTask));

		assertEquals(0, entry.getAssignmentCount());
		assertFalse(entry.isAssigned());
	}

	@Test
	void setRequestDemandKindUpdatesEveryAssignment() {
		NormalTask task = createTask(project);
		ResourceImpl resource = resourcePool.newResourceInstance();
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0d, 0L, this);
		Assignment second = AssignmentService.getInstance().newAssignment(createTask(project), resource, 1.0d, 0L, this);
		assignment.setRequestDemandKind(RequestDemandType.Kind.NONE);
		second.setRequestDemandKind(RequestDemandType.Kind.DEMAND);
		AssignmentEntry entry = new AssignmentEntry(resource, new ArrayList<>(List.of(assignment, second)), project);

		entry.setRequestDemandKind(RequestDemandType.Kind.REQUEST);

		assertEquals(RequestDemandType.Kind.REQUEST, entry.getRequestDemandKind());
		assertEquals(RequestDemandType.Kind.REQUEST, assignment.getRequestDemandKind());
		assertEquals(RequestDemandType.Kind.REQUEST.code(), assignment.getRequestDemandType());
		assertEquals(RequestDemandType.Kind.REQUEST, second.getRequestDemandKind());
	}

	@Test
	void legacyRequestDemandCodeRemainsReadableWithoutCoercion() {
		NormalTask task = createTask(project);
		ResourceImpl resource = resourcePool.newResourceInstance();
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0d, 0L, this);

		assignment.setRequestDemandType(99);

		assertEquals(99, assignment.getRequestDemandType());
		assertThrows(IllegalArgumentException.class, assignment::getRequestDemandKind);
	}

	@Test
	void setRateUpdatesEveryAssignment() throws Exception {
		NormalTask firstTask = createTask(project);
		NormalTask secondTask = createTask(project);
		ResourceImpl resource = resourcePool.newResourceInstance();
		Assignment first = AssignmentService.getInstance().newAssignment(firstTask, resource, 1.0d, 0L, this);
		Assignment second = AssignmentService.getInstance().newAssignment(secondTask, resource, 1.0d, 0L, this);
		AssignmentEntry entry = new AssignmentEntry(resource, new ArrayList<>(List.of(first, second)), project);
		Rate rate = new Rate(0.5d, TimeUnit.HOURS);

		entry.setRate(rate);

		assertEquals(rate.getValue(), first.getRate().getValue());
		assertEquals(rate.getValue(), second.getRate().getValue());
	}

	private NormalTask createTask(Project project) {
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		return task;
	}
}

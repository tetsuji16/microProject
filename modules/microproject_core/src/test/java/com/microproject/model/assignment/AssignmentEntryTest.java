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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourceType;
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
		assertFalse(AssignmentEntry.getRateField().isReadOnly(entry, null), "Work resources keep editable Units");
		assertTrue(AssignmentEntry.getCostAmountField().isReadOnly(entry, null), "Work resources do not accept Cost amounts");

		entry.setRate(rate);

		assertEquals(rate.getValue(), first.getRate().getValue());
		assertEquals(rate.getValue(), second.getRate().getValue());
	}

	@Test
	void costAmountEditsAssignmentAmountAndRejectsInvalidValues() {
		ResourceImpl resource = resourcePool.newResourceInstance();
		resource.setResourceType(ResourceType.Kind.COST.code());
		resource.setCostPerUse(1D);
		Assignment first = AssignmentService.getInstance().newAssignment(createTask(project), resource, 25D, 0L, this);
		Assignment second = AssignmentService.getInstance().newAssignment(createTask(project), resource, 25D, 0L, this);
		AssignmentEntry entry = new AssignmentEntry(resource, new ArrayList<>(List.of(first, second)), project);

		assertTrue(AssignmentEntry.getRateField().isReadOnly(entry, null), "Cost rows do not accept Units");
		assertFalse(AssignmentEntry.getCostAmountField().isReadOnly(entry, null), "Cost rows accept an amount");
		try {
			AssignmentEntry.getCostAmountField().setValue(entry, this, Double.valueOf(142.50D), null);
		} catch (com.microproject.field.FieldParseException failure) {
			throw new AssertionError("valid cost amount must be accepted", failure);
		}

		assertEquals(142.50D, entry.getCostAmount());
		assertEquals(142.50D, first.getCost(null), 0.005D);
		assertEquals(142.50D, second.getCost(null), 0.005D);
		assertThrows(IllegalArgumentException.class, () -> entry.setCostAmount(-1D));
		assertThrows(IllegalArgumentException.class, () -> entry.setCostAmount(Double.NaN));
	}

	@Test
	void costAmountEditingPreservesAnExistingNonstandardResourceRate() {
		ResourceImpl resource = resourcePool.newResourceInstance();
		resource.setResourceType(ResourceType.Kind.COST.code());
		resource.setStandardRate(new Rate(5D, TimeUnit.NON_TEMPORAL));
		Assignment assignment = AssignmentService.getInstance().newAssignment(createTask(project), resource, 2D, 0L, this);
		AssignmentEntry entry = new AssignmentEntry(resource, new ArrayList<>(List.of(assignment)), project);

		double originalCost = assignment.getCost(null);
		entry.setCostAmount(100D);
		entry.setCostAmount(entry.getCostAmount());
		project.getUndoController().undo();
		assertEquals(originalCost, assignment.getCost(null), 0.005D, "one undo must restore the original amount");
		project.getUndoController().redo();
		assertEquals(100D, assignment.getCost(null), 0.005D);
		assertEquals(5D, resource.getStandardRate().getValue(), 0.00001D);
		assertEquals(0D, resource.getCostPerUse(), 0.00001D);
	}

	@Test
	void separateCostAssignmentsKeepIndependentAmounts() {
		ResourceImpl resource = resourcePool.newResourceInstance();
		resource.setResourceType(ResourceType.Kind.COST.code());
		resource.setCostPerUse(1D);
		Assignment first = AssignmentService.getInstance().newAssignment(createTask(project), resource, 50D, 0L, this);
		Assignment second = AssignmentService.getInstance().newAssignment(createTask(project), resource, 75D, 0L, this);
		AssignmentEntry firstEntry = new AssignmentEntry(resource, new ArrayList<>(List.of(first)), project);
		AssignmentEntry secondEntry = new AssignmentEntry(resource, new ArrayList<>(List.of(second)), project);

		firstEntry.setCostAmount(125D);
		secondEntry.setCostAmount(360D);

		assertEquals(125D, first.getCost(null), 0.005D);
		assertEquals(360D, second.getCost(null), 0.005D);
		assertEquals(1D, resource.getCostPerUse(), 0.00001D, "editing one assignment must preserve the shared rate");
	}

	@Test
	void firstCostAmountUsesTheInternalPerUseEncodingOnlyForAResourceWithoutAssignments() {
		ResourceImpl resource = resourcePool.newResourceInstance();
		resource.setResourceType(ResourceType.Kind.COST.code());
		AssignmentEntry entry = new AssignmentEntry(resource, null, project);

		assertFalse(entry.isReadOnlyCostAmount());
		entry.assignCostAmount(42.75D, units -> assertEquals(42.75D, units, 0.00001D));
		assertEquals(0D, resource.getCostPerUse(), "rejected assignment must leave the rate untouched");
		assertThrows(IllegalStateException.class, () -> entry.assignCostAmount(42.75D, units -> {
			throw new IllegalStateException("assignment failed");
		}));
		assertEquals(0D, resource.getCostPerUse());
		assertEquals(0, resource.getAssignments().size());
		NormalTask task = createTask(project);
		entry.assignCostAmount(42.75D, units ->
			AssignmentService.getInstance().newAssignment(task, resource, units, 0L, this));
		assertEquals(1D, resource.getCostPerUse(), 0.00001D);
		assertEquals(42.75D, task.findAssignment(resource).getCost(null), 0.005D);
	}

	@Test
	void workAndMachineKeepUnitEditingWithoutCostAmountEditing() {
		for (var kind : List.of(ResourceType.Kind.WORK, ResourceType.Kind.MACHINE)) {
			ResourceImpl resource = resourcePool.newResourceInstance();
			resource.setResourceType(kind.code());
			AssignmentEntry entry = new AssignmentEntry(resource, null, project);
			assertFalse(AssignmentEntry.getRateField().isReadOnly(entry, null), kind.name());
			assertTrue(AssignmentEntry.getCostAmountField().isReadOnly(entry, null), kind.name());
		}
	}

	@Test
	void materialResourceKeepsItsQuantityRateEditorAndDoesNotShowCostAmountEditing() {
		ResourceImpl resource = resourcePool.newResourceInstance();
		resource.setResourceType(ResourceType.Kind.MATERIAL.code());
		resource.setMaterialLabel("tonnes");
		AssignmentEntry entry = new AssignmentEntry(resource, null, project);

		assertFalse(AssignmentEntry.getRateField().isReadOnly(entry, null));
		assertTrue(AssignmentEntry.getCostAmountField().isReadOnly(entry, null));
		assertEquals("tonnes", entry.getTimeUnitLabel());
	}

	@Test
	void zeroRateCostResourceWithExistingAssignmentsCannotBeEditedByChangingItsSharedRate() {
		ResourceImpl resource = resourcePool.newResourceInstance();
		resource.setResourceType(ResourceType.Kind.COST.code());
		Assignment assignment = AssignmentService.getInstance().newAssignment(createTask(project), resource, 1D, 0L, this);
		AssignmentEntry entry = new AssignmentEntry(resource, new ArrayList<>(List.of(assignment)), project);

		assertTrue(entry.isReadOnlyCostAmount());
		assertThrows(IllegalStateException.class, () -> entry.setCostAmount(100D));
		assertEquals(0D, resource.getCostPerUse(), 0.00001D);
		assertEquals(0D, assignment.getCost(null), 0.00001D);
	}

	private NormalTask createTask(Project project) {
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		return task;
	}
}

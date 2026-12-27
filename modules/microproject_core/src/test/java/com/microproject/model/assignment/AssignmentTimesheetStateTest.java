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
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ObjectStreamClass;
import java.util.Date;
import java.util.EnumSet;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.model.assignment.timesheet.AssignmentWorkflowState;
import com.microproject.model.assignment.timesheet.TimesheetStatus;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class AssignmentTimesheetStateTest {
	@Test
	void createdStateHasNoTimesheetDataAndTheNewWorkflowFlag() {
		AssignmentTimesheetState state = AssignmentTimesheetState.created();

		assertEquals(TimesheetStatus.Kind.NO_DATA, state.statusKind());
		assertEquals(0L, state.lastUpdate());
		assertEquals(EnumSet.of(AssignmentWorkflowState.Kind.NEW), state.workflowKinds());
		assertFalse(state.isTimesheetAssignment());
		assertFalse(state.hasHistory());
	}

	@Test
	void deserializedStateKeepsTheDefaultsTheFormerTransientFieldsHad() {
		AssignmentTimesheetState state = AssignmentTimesheetState.deserialized();

		assertEquals(TimesheetStatus.Kind.NO_DATA.code(), state.status());
		assertEquals(AssignmentWorkflowState.UNDEFINED, state.workflowMask());
		assertTrue(state.workflowKinds().isEmpty());
		assertFalse(state.hasHistory());
	}

	@Test
	void validatedStatusTurnsIntegratedWithTheUpdateTime() {
		AssignmentTimesheetState state = AssignmentTimesheetState.created();
		state.setStatus(TimesheetStatus.Kind.VALIDATED);
		assertTrue(state.isValidated());

		state.markIntegrated(1_717_504_800_000L);

		assertEquals(TimesheetStatus.Kind.INTEGRATED, state.statusKind());
		assertEquals(1_717_504_800_000L, state.lastUpdate());
		assertFalse(state.isValidated());
		assertTrue(state.hasHistory());
	}

	@Test
	void statusComparisonTreatsAnUnknownCodeAsDifferent() {
		AssignmentTimesheetState state = AssignmentTimesheetState.created();
		state.setStatus(TimesheetStatus.Kind.REJECTED);
		assertFalse(state.statusIsNot(TimesheetStatus.Kind.REJECTED));
		assertTrue(state.statusIsNot(TimesheetStatus.Kind.INTEGRATED));

		state.setStatus(99);
		assertNull(state.statusKind());
		assertTrue(state.statusIsNot(TimesheetStatus.Kind.NO_DATA));
		assertTrue(state.hasHistory());
		assertThrows(NullPointerException.class, () -> state.setStatus((TimesheetStatus.Kind) null));
	}

	@Test
	void workflowMaskAndKindsDescribeTheSameFlags() {
		AssignmentTimesheetState state = AssignmentTimesheetState.created();
		state.setWorkflowKinds(EnumSet.of(AssignmentWorkflowState.Kind.NOTIFIED, AssignmentWorkflowState.Kind.ACCEPTED));

		assertEquals(AssignmentWorkflowState.Kind.NOTIFIED.mask() | AssignmentWorkflowState.Kind.ACCEPTED.mask(),
			state.workflowMask());
		state.setWorkflowMask(AssignmentWorkflowState.Kind.REPLACED.mask());
		assertEquals(EnumSet.of(AssignmentWorkflowState.Kind.REPLACED), state.workflowKinds());
	}

	@Test
	void historyCountsTheTimesheetCopyAndAnIntegratedUpdate() {
		AssignmentTimesheetState copyFlag = AssignmentTimesheetState.created();
		copyFlag.setTimesheetAssignment(true);
		assertTrue(copyFlag.hasHistory());

		AssignmentTimesheetState updated = AssignmentTimesheetState.created();
		updated.setLastUpdate(1L);
		assertTrue(updated.hasHistory());
	}

	@Test
	void copyIsIndependentOfTheOriginal() {
		AssignmentTimesheetState original = AssignmentTimesheetState.created();
		original.setStatus(TimesheetStatus.Kind.ENTERED);
		AssignmentTimesheetState copy = original.copy();

		copy.markIntegrated(5L);

		assertNotSame(original, copy);
		assertEquals(TimesheetStatus.Kind.ENTERED, original.statusKind());
		assertEquals(0L, original.lastUpdate());
		assertEquals(TimesheetStatus.Kind.INTEGRATED, copy.statusKind());
	}

	@Test
	void timesheetDatesAreEmptyUntilTheTimesheetHasThem() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("timesheet dates", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, pool.createScriptedResource(), 1D, 0L, project);

		assertNull(assignment.getCachedStart());
		assertEquals(0L, assignment.getTimesheetStart());
		assertEquals(0L, assignment.getTimesheetFinish());
		for (String id : List.of("Field.timesheetStart", "Field.timesheetFinish"))
			assertEquals("", Configuration.getFieldFromId(id).getText(assignment, null), id);

		assignment.setCachedStart(new Date(1_000L));
		assignment.setCachedEnd(new Date(2_000L));
		assertEquals(1_000L, assignment.getTimesheetStart());
		assertEquals(2_000L, assignment.getTimesheetFinish());
	}

	@Test
	void assignmentSerializedFormKeepsOnlyDetailAndCreated() {
		ObjectStreamClass form = ObjectStreamClass.lookup(Assignment.class);

		assertEquals(56779404923241L, form.getSerialVersionUID());
		assertEquals(2, form.getFields().length);
		assertEquals("created", form.getFields()[0].getName());
		assertEquals("detail", form.getFields()[1].getName());
	}
}

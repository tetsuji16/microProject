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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.configuration.Configuration;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.node.model.NodeModel;
import com.microproject.undo.DataFactoryUndoController;

/** #2439: the task sheet's Complete column, its refusal of "No", and its Undo. */
class TaskSheetCompleteFieldTest {
	private static final long HOUR = 3_600_000L;

	@ParameterizedTest
	@ValueSource(doubles = { 0D, 0.25D })
	void completeUndoesExactlyAndNoIsRefusedWithoutHistory(double startingProgress) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("complete", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Work");
		var worker = project.getResourcePool().newResourceInstance();
		worker.setName("Worker");
		AssignmentService.getInstance().newAssignment(task, worker, 1D, 0L, this);
		task.setDuration(8L * HOUR);
		project.recalculate();
		if (startingProgress > 0D) {
			task.setPercentComplete(startingProgress);
			project.recalculate();
		}
		Assignment assignment = (Assignment) task.getRealAssignments().getFirst();
		List<Object> before = state(task, assignment);
		assertEquals(startingProgress, task.getPercentComplete(), 1e-9);
		undo.discardAllEdits();
		Field complete = Configuration.getFieldFromId("Field.complete");
		NodeModel model = project.getTaskModel();
		var node = model.search(task);

		model.setFieldValue(complete, node, this, Boolean.TRUE, sheet(), NodeModel.NORMAL);
		assertEquals(1D, task.getPercentComplete(), 1e-9);
		assertEquals(8L * HOUR, assignment.getActualWork(null));
		List<Object> completed = state(task, assignment);
		assertTrue(undo.canUndo());

		// Choosing the state the task already has changes nothing and adds no history.
		model.setFieldValue(complete, node, this, Boolean.TRUE, sheet(), NodeModel.NORMAL);
		// "No" would discard recorded actuals: it is refused with a reason, not ignored silently.
		FieldParseException refused = assertThrows(FieldParseException.class,
			() -> model.setFieldValue(complete, node, this, Boolean.FALSE, sheet(), NodeModel.NORMAL));
		assertFalse(refused.getMessage() == null || refused.getMessage().isBlank());
		assertEquals(completed, state(task, assignment), "the refused edit changes nothing");

		undo.undo();
		assertEquals(before, state(task, assignment), "one Undo restores progress, actual work and dates");
		assertFalse(undo.canUndo(), "the no-op and the refused edit left no history");
		undo.redo();
		assertEquals(completed, state(task, assignment));
		undo.undo();
		assertEquals(before, state(task, assignment));
	}

	private static List<Object> state(NormalTask task, Assignment assignment) {
		return List.of(task.getPercentComplete(), task.getActualWork(null), task.getActualStart(), task.getActualFinish(),
			task.getStart(), task.getEnd(), assignment.getActualWork(null), assignment.getPercentComplete(),
			assignment.getActualStart(), assignment.getActualFinish());
	}

	private static FieldContext sheet() {
		FieldContext context = new FieldContext();
		context.setTaskSheetUpdate(true);
		return context;
	}
}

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
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.lang.reflect.InvocationTargetException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ConstraintType;
import com.microproject.ui.view.graph.GraphZone;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Dragging the middle of a summary task bar must not edit anything. Summary dates are rolled up from
 * the subtasks, and Microsoft documents them as read-only: {@code Task.Start} and {@code Task.Finish}
 * are "Read-only for summary tasks"
 * (https://learn.microsoft.com/en-us/office/vba/api/project.task.start and
 * https://learn.microsoft.com/en-us/office/vba/api/project.task.finish), and the {@code Task.Summary}
 * page notes that assignments should not be made on summary tasks. This is a document-derived
 * compatibility decision: the drag is ignored, so no constraint, no dirty project and no undo entry
 * appear. The same drag on a leaf task is the control that proves the harness really drags.
 */
class GanttSummaryBarDragTest {
	private static final long DAY24 = 24L * 60L * 60L * 1000L;
	private final DataFactoryUndoController undoController = new DataFactoryUndoController();
	private final List<NodeModelCache> caches = new ArrayList<>();
	private final List<ReferenceNodeModelCache> references = new ArrayList<>();

	@AfterEach
	void closeCaches() {
		caches.forEach(NodeModelCache::close);
		references.forEach(ReferenceNodeModelCache::close);
	}

	@Test
	void draggingTheMiddleOfASummaryBarChangesNothing() {
		onEdt(() -> {
			Fixture f = fixture(false);
			List<String> before = f.snapshot();

			f.dragMiddleOf(f.summary, 5 * DAY24); // lands on Saturday, a non-working day

			assertEquals(before, f.snapshot());
			assertFalse(f.project.isDirty(), "the project must not become dirty");
			assertFalse(f.summary.isDirty());
			assertFalse(undoController.canUndo(), "no undo entry may be pushed");
			f.close();
		});
	}

	@Test
	void draggingTheMiddleOfASummaryBarThatHasItsOwnAssignmentChangesNothing() {
		onEdt(() -> {
			Fixture f = fixture(true);
			List<String> before = f.snapshot();

			f.dragMiddleOf(f.summary, 5 * DAY24);

			assertEquals(before, f.snapshot(), "neither the children nor the parent's own assignment may move");
			assertFalse(f.project.isDirty());
			assertFalse(f.summary.isDirty());
			assertFalse(undoController.canUndo());
			f.close();
		});
	}

	@Test
	void theSameDragOnALeafTaskMovesItAndPinsStartNoEarlierThan() {
		onEdt(() -> {
			Fixture f = fixture(false);
			long before = f.child1.getStart();

			f.dragMiddleOf(f.child1, 2 * DAY24);

			assertNotEquals(before, f.child1.getStart(), "control: the harness must really move a leaf bar");
			assertEquals(ConstraintType.Kind.SNET, f.child1.getConstraintTypeKind());
			assertEquals(ConstraintType.Kind.ASAP, f.summary.getConstraintTypeKind());
			assertTrue(undoController.canUndo(), "control: a leaf drag pushes an undo entry");
			assertTrue(f.child1.isDirty(), "control: a leaf drag marks the task dirty");
			f.close();
		});
	}

	private Fixture fixture(boolean assignedParent) {
		ResourcePool pool = ResourcePool.createRourcePool("summary-drag", undoController);
		Project project = Project.createProject(pool, undoController);
		project.initialize(false, false);
		long start = LocalDateTime.of(2030, 6, 3, 8, 0).toInstant(ZoneOffset.UTC).toEpochMilli();
		project.setStart(start);
		project.setStartConstraint(start);
		NormalTask summary = project.createScriptedTask();
		summary.setName("Summary");
		NormalTask child1 = project.createScriptedTask();
		child1.setName("Child 1");
		NormalTask child2 = project.createScriptedTask();
		child2.setName("Child 2");
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		child1.setDuration(3L * day);
		child2.setDuration(2L * day);
		com.microproject.node.model.NodeModel model = project.getTaskModel();
		model.indent(List.of(model.search(child1), model.search(child2)), 1,
			com.microproject.node.model.NodeModel.SILENT);
		Assignment assignment = null;
		if (assignedParent) {
			summary.setDuration(5L * day);
			assignment = AssignmentService.getInstance().newAssignment(summary, pool.newResourceInstance(), 1.0d, 0L, this);
			assignment.setDelay(day);
		}
		project.recalculate();
		undoController.discardAllEdits();
		project.setDirty(false);
		for (NormalTask task : List.of(summary, child1, child2))
			task.setDirty(false);
		return new Fixture(project, summary, child1, child2, assignment);
	}

	private final class Fixture {
		final Project project;
		final NormalTask summary;
		final NormalTask child1;
		final NormalTask child2;
		final Assignment assignment;
		final Gantt gantt;
		GraphicNode target;
		GanttInteractor interactor;
		final CoordinatesConverter coord;

		Fixture(Project project, NormalTask summary, NormalTask child1, NormalTask child2, Assignment assignment) {
			this.project = project;
			this.summary = summary;
			this.child1 = child1;
			this.child2 = child2;
			this.assignment = assignment;
			gantt = new TestGantt(project);
			ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			references.add(reference);
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "summary-drag", null);
			caches.add(cache);
			cache.update();
			gantt.setCache(cache);
			gantt.setRowHeight(24);
			coord = new CoordinatesConverter(project);
			gantt.setCoord(coord);
			TestUI ui = new TestUI(gantt, this);
			interactor = ui.testInteractor;
			((TestGantt) gantt).installUI(ui);
		}

		void dragMiddleOf(NormalTask task, long rawShift) {
			target = (GraphicNode) gantt.getCache().getGraphicNode(project.getTaskModel().search(task));
			assertEquals(task == summary, target.isSummary(), "the summary flag must follow the outline");
			int row = gantt.getCache().getVisibleNodes().getProjectionIndex().rowForNode(target);
			com.microproject.schedule.Schedule schedule = task;
			long middle = schedule.getStart() + (schedule.getEnd() - schedule.getStart()) / 2;
			int y = gantt.getRowHeights().yOf(row) + 12;
			int x0 = (int) coord.toX(middle);
			int x1 = (int) coord.toX(middle + rawShift);
			interactor.mousePressed(mouse(MouseEvent.MOUSE_PRESSED, x0, y));
			interactor.mouseDragged(mouse(MouseEvent.MOUSE_DRAGGED, (x0 + x1) / 2, y));
			interactor.mouseDragged(mouse(MouseEvent.MOUSE_DRAGGED, x1, y));
			interactor.mouseReleased(mouse(MouseEvent.MOUSE_RELEASED, x1, y));
		}

		private MouseEvent mouse(int id, int x, int y) {
			return new MouseEvent(gantt, id, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, x, y, 1, false,
				MouseEvent.BUTTON1);
		}

		List<String> snapshot() {
			List<String> state = new ArrayList<>();
			for (NormalTask task : List.of(summary, child1, child2))
				state.add(task.getName() + " start=" + task.getStart() + " end=" + task.getEnd() + " duration="
					+ task.getDurationMillis() + " work=" + task.getWork() + " constraint=" + task.getConstraintType() + "@" + task.getConstraintDate());
			if (assignment != null)
				state.add("assignment start=" + assignment.getStart() + " end=" + assignment.getEnd() + " delay="
					+ assignment.getDelay());
			return state;
		}

		void close() {
			gantt.cleanUp();
		}
	}

	private static final class TestGantt extends Gantt {
		private TestGantt(Project project) {
			super(project, "Gantt");
		}

		private void installUI(GanttUI ui) {
			setUI(ui);
		}
	}

	private static final class TestUI extends GanttUI {
		private final GanttInteractor testInteractor;
		private final Fixture fixture;

		private TestUI(Gantt gantt, Fixture fixture) {
			super(gantt);
			this.fixture = fixture;
			testInteractor = new GanttInteractor(this) {
				@Override
				protected void drawBarShadow(double x, double y, boolean alternate) {
					// no screen to draw on
				}
			};
			interactor = testInteractor;
		}

		@Override
		public GraphZone getObjectAt(double x, double y) {
			return new GraphZone(fixture.target);
		}
	}

	private static void onEdt(Runnable action) {
		if (SwingUtilities.isEventDispatchThread()) {
			action.run();
			return;
		}
		try {
			SwingUtilities.invokeAndWait(action);
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new AssertionError(interrupted);
		} catch (InvocationTargetException failure) {
			throw new AssertionError(failure.getCause());
		}
	}
}

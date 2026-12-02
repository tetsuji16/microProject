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
package com.microproject.undo;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.util.DateTime;

class NodeIndentEditTest {
	@Test
	void outdentMiddleChildKeepsRowAndMovesFollowingSiblingCohortWithMultipleSelection() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("outdent-row-order", undo), undo);
		project.initialize(false, false);
		NodeModel model = project.getTaskModel();
		Node first = createNode(project, model, "A");
		List<Node> children = new ArrayList<>();
		for (String name : List.of("B", "C", "D", "E", "F"))
			children.add(createNode(project, model, name));
		model.indent(children, 1, NodeModel.EVENT);
		undo.clear();
		List<Node> selected = List.of(children.get(1), children.get(3));
		List<Node> everyNode = new ArrayList<>();
		everyNode.add(first);
		everyNode.addAll(children);
		List<String> before = snapshot(everyNode);
		List<Long> uniqueIdsBefore = taskIds(everyNode, true);

		model.indent(selected, -1, NodeModel.EVENT | NodeModel.UNDO);

		assertEquals(List.of("A", "B", "C", "D", "E", "F"), project.getTaskList().stream()
			.map(task -> ((NormalTask) task).getName()).toList(), "outdent must preserve visible row order and IDs");
		assertEquals(List.of(1L, 2L, 3L, 4L, 5L, 6L), project.getTaskList().stream()
			.map(task -> task.getId()).toList(), "outline IDs must continue to follow the unchanged row order");
		assertEquals(uniqueIdsBefore, taskIds(everyNode, true), "outdent must preserve task identity");
		assertEquals(first, children.get(0).getParent());
		assertEquals(model.getHierarchy().getRoot(), children.get(1).getParent());
		assertEquals(children.get(1), children.get(2).getParent());
		assertEquals(model.getHierarchy().getRoot(), children.get(3).getParent());
		assertEquals(children.get(3), children.get(4).getParent());
		List<String> after = snapshot(everyNode);
		assertNotEquals(before, after);

		assertDoesNotThrow(undo::undo);
		assertEquals(before, snapshot(everyNode), "one Undo must restore the original hierarchy and sibling positions");
		assertDoesNotThrow(undo::redo);
		assertEquals(after, snapshot(everyNode), "one Redo must restore the same promoted cohorts and order");
	}

	@Test
	void outdentMixedDepthSelectionUsesThePlannedParentOfTheSelectedTaskParent() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("outdent-mixed-depth", undo), undo);
		project.initialize(false, false);
		NodeModel model = project.getTaskModel();
		Node a = createNode(project, model, "A");
		Node c = createNode(project, model, "C");
		Node d = createNode(project, model, "D");
		Node e = createNode(project, model, "E");
		Node f = createNode(project, model, "F");
		NormalTask promotedTask = (NormalTask) c.getImpl();
		long originalStart = project.getEffectiveWorkCalendar().adjustInsideCalendar(DateTime.midnightToday(), false);
		promotedTask.getCurrentSchedule().setStart(originalStart);
		promotedTask.setDuration(Duration.getInstance(6.0d, TimeUnit.HOURS, project.getDurationDefaults()));
		promotedTask.setPercentComplete(0.5d);
		model.indent(List.of(e, f), 1, NodeModel.EVENT);
		model.indent(List.of(c, d), 1, NodeModel.EVENT);
		undo.clear();
		List<Node> everyNode = List.of(a, c, d, e, f);
		List<String> before = snapshot(everyNode);
		long[] cLeafSchedule = leafSchedule(promotedTask);

		model.indent(List.of(c, e), -1, NodeModel.EVENT | NodeModel.UNDO);

		assertEquals(List.of("A", "C", "D", "E", "F"), project.getTaskList().stream()
			.map(task -> ((NormalTask) task).getName()).toList());
		assertEquals(model.getHierarchy().getRoot(), c.getParent());
		assertEquals(c, d.getParent());
		assertEquals(c, e.getParent());
		assertEquals(e, f.getParent());
		assertTrue(promotedTask.isWbsParent());
		List<String> after = snapshot(everyNode);
		assertDoesNotThrow(undo::undo);
		assertEquals(before, snapshot(everyNode));
		assertFalse(promotedTask.isWbsParent());
		assertArrayEquals(cLeafSchedule, leafSchedule(promotedTask), "Undo restores the promoted task's original leaf schedule");
		assertDoesNotThrow(undo::redo);
		assertEquals(after, snapshot(everyNode));
		assertTrue(promotedTask.isWbsParent());
	}

	@Test
	void outdentLastChildKeepsTheExistingRowOrder() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("outdent-last-child", undo), undo);
		project.initialize(false, false);
		NodeModel model = project.getTaskModel();
		Node parent = createNode(project, model, "Parent");
		Node first = createNode(project, model, "First");
		Node last = createNode(project, model, "Last");
		model.indent(List.of(first, last), 1, NodeModel.EVENT);

		model.indent(List.of(last), -1, NodeModel.EVENT);

		assertEquals(List.of("Parent", "First", "Last"), project.getTaskList().stream()
			.map(task -> ((NormalTask) task).getName()).toList());
		assertEquals(model.getHierarchy().getRoot(), last.getParent());
		assertEquals(parent, first.getParent());
	}

	@Test
	void outdentKeepsBothSummaryDatesAndValidFinishStartDependency() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("outdent-summary-dates", undo), undo);
		project.initialize(false, false);
		NodeModel model = project.getTaskModel();
		Node a = createNode(project, model, "A");
		Node b = createNode(project, model, "B");
		Node c = createNode(project, model, "C");
		Node d = createNode(project, model, "D");
		NormalTask taskB = (NormalTask) b.getImpl();
		NormalTask taskC = (NormalTask) c.getImpl();
		NormalTask taskD = (NormalTask) d.getImpl();
		model.indent(List.of(b, c, d), 1, NodeModel.EVENT);

		long start = project.getEffectiveWorkCalendar().adjustInsideCalendar(DateTime.midnightToday(), false);
		taskB.getCurrentSchedule().setStart(start);
		taskB.setDuration(Duration.getInstance(2.0d, TimeUnit.HOURS, project.getDurationDefaults()));
		taskC.getCurrentSchedule().setStart(project.getEffectiveWorkCalendar().add(start, 3L * 24 * 60 * 60 * 1000, false));
		taskC.setDuration(Duration.getInstance(6.0d, TimeUnit.HOURS, project.getDurationDefaults()));
		taskC.setPercentComplete(0.5d);
		taskD.getCurrentSchedule().setStart(project.getEffectiveWorkCalendar().add(start, 2L * 24 * 60 * 60 * 1000, false));
		taskD.setDuration(Duration.getInstance(3.0d, TimeUnit.HOURS, project.getDurationDefaults()));
		Dependency dependency = DependencyService.getInstance().newDependency(taskB, taskD,
			DependencyType.Kind.FS, 0L, this, project);
		project.recalculate();
		assertTrue(taskD.getStart() >= taskB.getEnd(), "the setup FS link must be calendar-valid");
		undo.clear();
		long[] cLeafSchedule = leafSchedule(taskC);

		model.indent(List.of(c), -1, NodeModel.EVENT | NodeModel.UNDO);

		assertSame(model.getHierarchy().getRoot(), c.getParent());
		assertSame(c, d.getParent());
		assertTrue(((NormalTask) a.getImpl()).isWbsParent());
		assertTrue(taskC.isWbsParent());
		assertEquals(taskB.getStart(), ((NormalTask) a.getImpl()).getStart(), "A's remaining-child summary start");
		assertEquals(taskB.getEnd(), ((NormalTask) a.getImpl()).getEnd(), "A's remaining-child summary finish");
		assertEquals(taskD.getStart(), taskC.getStart(), "C's promoted summary start");
		assertEquals(taskD.getEnd(), taskC.getEnd(), "C's promoted summary finish");
		assertSame(dependency, taskD.getPredecessorList().findLeft(taskB), "the valid FS dependency must remain linked");
		assertTrue(taskD.getStart() >= taskB.getEnd(), "the FS calendar constraint must remain satisfied");

		undo.undo();
		assertSame(a, c.getParent());
		assertSame(a, d.getParent());
		assertFalse(taskC.isWbsParent());
		assertArrayEquals(cLeafSchedule, leafSchedule(taskC), "Undo must restore C's original leaf dates and duration");
		assertEquals(Math.min(taskB.getStart(), Math.min(taskC.getStart(), taskD.getStart())),
			((NormalTask) a.getImpl()).getStart(), "Undo must recalculate A's start from its restored children");
		assertEquals(Math.max(taskB.getEnd(), Math.max(taskC.getEnd(), taskD.getEnd())),
			((NormalTask) a.getImpl()).getEnd(), "Undo must recalculate A's finish from its restored children");
		assertSame(dependency, taskD.getPredecessorList().findLeft(taskB), "Undo must preserve the valid FS dependency");
	}

	private static long[] leafSchedule(NormalTask task) {
		return new long[] {task.getStart(), task.getEnd(), Duration.millis(task.getRawDuration()),
			Double.doubleToLongBits(task.getPercentComplete())};
	}

	@Test
	void undoAndRedoRestoreEveryParentAndIndexAcrossTwoParents() {
		runScenario(12, new int[] {1, 3, 6});
	}

	@Test
	void undoWithThirtyTwoOrMorePositionsDoesNotThrowAndKeepsSiblingOrder() {
		int[] selected = new int[20];
		for (int i = 0; i < selected.length; i++)
			selected[i] = 2 * i + 1;
		runScenario(40, selected);
	}

	private static void runScenario(int childCount, int[] selectedIndexes) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("indent-edit", undo), undo);
		project.initialize(false, false);
		NodeModel model = project.getTaskModel();

		List<Node> everyNode = new ArrayList<>();
		List<List<Node>> selectedPerParent = new ArrayList<>();
		for (int parentNumber = 1; parentNumber <= 2; parentNumber++) {
			Node parent = createNode(project, model, "P" + parentNumber);
			everyNode.add(parent);
			List<Node> children = new ArrayList<>();
			for (int i = 0; i < childCount; i++) {
				Node child = createNode(project, model, "P" + parentNumber + "." + i);
				children.add(child);
				everyNode.add(child);
			}
			// Nest every child under its summary, as a plain selection indent would.
			model.indent(children, 1, NodeModel.EVENT);
			List<Node> selected = new ArrayList<>();
			for (int index : selectedIndexes)
				selected.add(children.get(index));
			selectedPerParent.add(selected);
		}
		undo.clear();
		// A ctrl-click order: parents interleaved, first parent descending, second ascending.
		List<Node> first = new ArrayList<>(selectedPerParent.get(0));
		java.util.Collections.reverse(first);
		List<Node> second = selectedPerParent.get(1);
		List<Node> selection = new ArrayList<>();
		for (int i = 0; i < first.size(); i++) {
			selection.add(first.get(i));
			selection.add(second.get(i));
		}
		List<String> before = snapshot(everyNode);

		model.indent(selection, 1, NodeModel.EVENT | NodeModel.UNDO);
		List<String> after = snapshot(everyNode);
		assertNotEquals(before, after, "the indent must change the hierarchy");

		assertDoesNotThrow(undo::undo);
		assertEquals(before, snapshot(everyNode), "undo restores every parent and index");
		assertDoesNotThrow(undo::redo);
		assertEquals(after, snapshot(everyNode), "redo restores the indented parents and indexes");
	}

	private static Node createNode(Project project, NodeModel model, String name) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		return model.search(task);
	}

	private static List<String> snapshot(List<Node> nodes) {
		List<String> result = new ArrayList<>();
		for (Node node : nodes) {
			Node parent = (Node) node.getParent();
			result.add(node + " -> " + (parent == null ? "null" : parent + "@" + parent.getIndex(node)));
		}
		return result;
	}

	private static List<Long> taskIds(List<Node> nodes, boolean unique) {
		return nodes.stream().map(node -> (NormalTask) node.getImpl())
			.map(task -> unique ? task.getUniqueId() : task.getId()).toList();
	}
}

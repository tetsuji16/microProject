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
package com.microproject.node.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.undo.DataFactoryUndoController;

/** Copy-paste duplicates only links among the copied tasks (Microsoft Project); cut-paste moves keep their links, and undo restores them exactly. */
class TaskCopyPasteLinksTest {
	private DataFactoryUndoController undoController;

	private Project createProject() {
		undoController = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("links", undoController), undoController);
		project.initialize(false, false);
		project.getTaskModel().getHierarchy().setNbEndVoidNodes(0);
		return project;
	}

	private NormalTask task(Project project, String name) {
		NormalTask task = new NormalTask(project);
		task.setName(name);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		return task;
	}

	private void link(NormalTask predecessor, NormalTask successor) throws Exception {
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, 0L, this);
	}

	private static void assertNoLinkLeavesTheProject(Project project) {
		List<?> tasks = project.getTaskList();
		for (Object value : tasks) {
			Task task = (Task) value;
			for (boolean predecessors : new boolean[] { true, false }) {
				for (Object dep : task.getDependencyList(predecessors)) {
					Dependency dependency = (Dependency) dep;
					assertTrue(dependency.getPredecessor() instanceof Task p && tasks.contains(p),
						task.getName() + " has a link whose predecessor is not a project task");
					assertTrue(dependency.getSuccessor() instanceof Task s && tasks.contains(s),
						task.getName() + " has a link whose successor is not a project task");
				}
			}
		}
	}

	@Test
	void copyingOneTaskAddsNoLinkToTasksOutsideTheCopyAndUndoLeavesNoDanglingLink() throws Exception {
		Project project = createProject();
		NormalTask t1 = task(project, "T1");
		NormalTask t2 = task(project, "T2");
		NormalTask t3 = task(project, "T3");
		NormalTask t4 = task(project, "T4");
		link(t2, t3);
		link(t3, t4);
		DefaultNodeModel model = (DefaultNodeModel) project.getTaskModel();
		Node root = (Node) model.getHierarchy().getRoot();
		undoController.clear();

		List<Node> copied = model.copy(List.of(model.search(t3)), NodeModel.SILENT);
		model.paste(root, copied, 0, NodeModel.NORMAL);

		assertEquals(1, t4.getPredecessorList().size(), "copying T3 must not add a predecessor to the unselected T4");
		assertSame(t3, ((Dependency) t4.getPredecessorList().iterator().next()).getPredecessor());
		assertEquals(1, t2.getSuccessorList().size(), "copying T3 must not add a successor to the unselected T2");

		undoController.undo();

		assertEquals(1, t4.getPredecessorList().size());
		assertEquals(1, t2.getSuccessorList().size());
		assertNoLinkLeavesTheProject(project);

		undoController.redo();
		assertEquals(1, t4.getPredecessorList().size());
		assertNoLinkLeavesTheProject(project);
		assertSame(t1, ((Node) root.getChildAt(1)).getImpl());
	}

	@Test
	void cuttingASummaryWithASuccessorAndUndoingPasteAndCutRestoresTheSingleLink() throws Exception {
		Project project = createProject();
		NormalTask summary = task(project, "Summary");
		NormalTask child = task(project, "Child");
		NormalTask after = task(project, "After");
		DefaultNodeModel model = (DefaultNodeModel) project.getTaskModel();
		Node root = (Node) model.getHierarchy().getRoot();
		model.move(model.search(summary), List.of(model.search(child)), 0, NodeModel.SILENT);
		link(summary, after);
		undoController.clear();

		List<Node> cut = model.cut(List.of(model.search(summary)), NodeModel.NORMAL);
		model.paste(root, cut, 1, NodeModel.NORMAL);
		assertEquals(1, after.getPredecessorList().size(), "a moved summary keeps its link to the unselected successor");

		undoController.undo(); // paste
		assertNoLinkLeavesTheProject(project);
		undoController.undo(); // cut

		assertEquals(1, after.getPredecessorList().size(), "undoing paste and cut must not duplicate the link");
		assertSame(summary, ((Dependency) after.getPredecessorList().iterator().next()).getPredecessor());
		assertNoLinkLeavesTheProject(project);

		undoController.redo(); // cut
		undoController.redo(); // paste
		assertEquals(1, after.getPredecessorList().size(), "redoing the cut and paste keeps the single link");
		assertNoLinkLeavesTheProject(project);
	}
}

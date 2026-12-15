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
package com.microproject.ui.view.model.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Dictionary;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.undo.DataFactoryUndoController;

/** Fixes the typed node-list contract of the view cache operations. */
class NodeModelCacheNodeListContractTest {
	/**
	 * The caches refresh on the EDT and run a refresh inline only when the change comes from the EDT.
	 * The application edits them there, so each case does too; driven from the test thread, a queued
	 * refresh could run on the EDT while the case was still editing or closing the cache.
	 */
	@Test
	void graphicNodeSelectionDrivesMoveNodes() throws Exception {
		onEdt(this::graphicNodeSelectionDrivesMoveNodesOnEdt);
	}

	private void graphicNodeSelectionDrivesMoveNodesOnEdt() {
		Dictionary.getInstance();
		Project project = createProject();
		NormalTask first = createTask(project, "First");
		NormalTask second = createTask(project, "Second");
		createTask(project, "Third");
		ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project,
				project.getTaskModel());
		ViewNodeModelCache view = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "node-list-contract-move", null);
		reference.update();
		try {
			List<GraphicNode> selection = List.of(reference.getGraphicNode((Node) project.getTaskModel().search(second)));
			assertTrue(view.canMoveNodes(selection, -1));
			assertTrue(view.moveNodes(selection, -1));
			Node firstNode = (Node) project.getTaskModel().search(first);
			Node secondNode = (Node) project.getTaskModel().search(second);
			assertTrue(secondNode.getParent().getIndex(secondNode) < firstNode.getParent().getIndex(firstNode),
					"moving up places the selected row before its previous sibling");
		} finally {
			view.close();
			reference.close();
		}
	}

	@Test
	void baseNodeListsDriveDeleteAndCut() throws Exception {
		onEdt(this::baseNodeListsDriveDeleteAndCutOnEdt);
	}

	private void baseNodeListsDriveDeleteAndCutOnEdt() {
		Dictionary.getInstance();
		Project project = createProject();
		NormalTask first = createTask(project, "First");
		createTask(project, "Second");
		NormalTask third = createTask(project, "Third");
		ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project,
				project.getTaskModel());
		ViewNodeModelCache view = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "node-list-contract-cut", null);
		reference.update();
		try {
			List<Node> rows = new ArrayList<>();
			rows.add((Node) project.getTaskModel().search(third));
			view.deleteNodes(rows);
			assertEquals(List.of("First", "Second"), taskNames(project));

			Node firstNode = (Node) project.getTaskModel().search(first);
			List<Node> clipboard = new ArrayList<>();
			clipboard.add(firstNode);
			view.cutNodes(clipboard);
			assertEquals(1, clipboard.size());
			assertNotSame(firstNode, clipboard.get(0), "the clipboard list keeps its identity and holds the cut copies");
			assertFalse(project.getTaskList().contains(first), "the cut removes the original task");
		} finally {
			view.close();
			reference.close();
		}
	}

	@Test
	void newNodeAcceptsAHeterogeneousSelection() throws Exception {
		onEdt(this::newNodeAcceptsAHeterogeneousSelectionOnEdt);
	}

	private void newNodeAcceptsAHeterogeneousSelectionOnEdt() {
		Dictionary.getInstance();
		Project project = createProject();
		NormalTask first = createTask(project, "First");
		ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project,
				project.getTaskModel());
		ViewNodeModelCache view = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "node-list-contract-new", null);
		reference.update();
		try {
			Node firstNode = (Node) project.getTaskModel().search(first);
			int childrenBefore = firstNode.getParent().getChildCount();
			List<Object> selection = new ArrayList<>();
			selection.add("not a node");
			selection.add(reference.getGraphicNode(firstNode));
			view.newNode(selection);
			assertEquals(childrenBefore + 1, firstNode.getParent().getChildCount(),
					"the wildcard selection inserts one row and skips the non-node element");
		} finally {
			view.close();
			reference.close();
		}
	}

	private static void onEdt(Runnable body) throws InterruptedException {
		try {
			SwingUtilities.invokeAndWait(body);
		} catch (InvocationTargetException failure) {
			if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
			if (failure.getCause() instanceof Error error) throw error;
			throw new IllegalStateException(failure.getCause());
		}
	}

	private Project createProject() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("node-list-contract", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		return project;
	}

	/** {@code createScriptedTask} already connects the task and adds it to the outline. */
	private NormalTask createTask(Project project, String name) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		return task;
	}

	private List<String> taskNames(Project project) {
		List<String> names = new ArrayList<>();
		for (Task task : project.getTaskList())
			names.add(task.getName());
		return names;
	}
}

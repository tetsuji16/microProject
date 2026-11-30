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

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;

import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.task.Task;
import javax.swing.tree.TreeNode;
import com.microproject.node.Node;
import com.microproject.node.hierarchy.HierarchyUtils;
import com.microproject.node.model.NodeModel;

/**
 *
 */
public class NodePasteEdit extends AbstractUndoableEdit{
	private static final long serialVersionUID = 4672206097736825472L;

	protected NodeModel model;
	protected Node parent;
	protected List<?> children;
	protected List<Node> roots;
	protected int position;
	/** Links between a pasted task and a task outside the paste, detached by undo and attached again by redo. */
	private final List<DetachedLink> detachedLinks = new ArrayList<>();

	private record DetachedLink(Task outsideTask, Dependency dependency, boolean outsideIsPredecessor) { }
	
	
	/**
	 * @param model
	 * @param parent
	 * @param children
	 * @param position
	 */
	public NodePasteEdit(NodeModel model, Node parent, List<?> children,
			int position) {
		super();
		this.model = model;
		this.parent = parent;
		this.children = children;
		this.position = position;
		roots=new ArrayList<>(children.size());
		HierarchyUtils.extractParents(children, roots);
	}
	public void redo() throws CannotRedoException {
		super.redo();
		model.paste(parent,roots,position,NodeModel.EVENT);
		for (DetachedLink link : detachedLinks) {
			// The pasted task kept the link when undo removed it, so the unselected task takes it back.
			var list = link.outsideIsPredecessor() ? link.outsideTask().getSuccessorList() : link.outsideTask().getPredecessorList();
			list.add(link.dependency());
			DependencyService.getInstance().updateSentinels(link.dependency());
			link.outsideTask().markTaskAsNeedingRecalculation();
		}
		detachedLinks.clear();
	}
	public void undo() throws CannotUndoException {
		super.undo();
		model.remove(roots,NodeModel.EVENT,false);
		detachLinksToTasksOutsideThePaste();
	}

	/** Undoing a paste must not leave a link in a task that was not pasted pointing at a task that is gone. */
	private void detachLinksToTasksOutsideThePaste() {
		Set<Task> pasted = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Node root : roots) collectTasks(root, pasted);
		detachedLinks.clear();
		for (Task task : pasted) {
			for (boolean predecessors : new boolean[] { true, false }) {
				for (Object value : new ArrayList<>(task.getDependencyList(predecessors))) {
					Dependency dependency = (Dependency) value;
					Object other = predecessors ? dependency.getPredecessor() : dependency.getSuccessor();
					if (!(other instanceof Task outside) || pasted.contains(outside)) continue;
					var list = predecessors ? outside.getSuccessorList() : outside.getPredecessorList();
					if (!list.remove(dependency)) continue;
					DependencyService.getInstance().updateSentinels(dependency);
					outside.markTaskAsNeedingRecalculation();
					detachedLinks.add(new DetachedLink(outside, dependency, predecessors));
				}
			}
		}
	}

	private static void collectTasks(Node node, Set<Task> tasks) {
		if (node.getImpl() instanceof Task task) tasks.add(task);
		for (var i = node.childrenIterator(); i.hasNext();) {
			TreeNode child = i.next();
			if (child instanceof Node childNode) collectTasks(childNode, tasks);
		}
	}	
	public String getPresentationName() {
		return "NodePaste";
	}
}

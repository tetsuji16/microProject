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
package com.microproject.node.hierarchy;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.microproject.model.task.Task;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.node.Node;

/** Pure, identity-based outline plan for task outdent and its following sibling cohorts. */
public final class TaskOutdentPlan {
	private final NodeHierarchy hierarchy;
	private final List<Move> moves;
	private final Map<Node, Node> resultingParents;
	private final List<Node> changedNodes;
	private final List<Task> changedTasks;
	private final List<Task> affectedTasks;
	private final Map<Task, Task> resultingTaskParents;
	private final String rejectionReason;

	private TaskOutdentPlan(NodeHierarchy hierarchy, List<Move> moves, Map<Node, Node> resultingParents,
		List<Node> changedNodes, List<Task> changedTasks, List<Task> affectedTasks, String rejectionReason) {
		this.hierarchy = hierarchy;
		this.moves = List.copyOf(moves);
		this.resultingParents = Collections.unmodifiableMap(new IdentityHashMap<>(resultingParents));
		this.changedNodes = List.copyOf(changedNodes);
		this.changedTasks = List.copyOf(changedTasks);
		this.affectedTasks = List.copyOf(affectedTasks);
		Map<Task, Task> taskParents = new IdentityHashMap<>();
		for (Move move : moves)
			if (move.node().getImpl() instanceof Task task)
				taskParents.put(task, move.parent().getImpl() instanceof Task parent ? parent : null);
		this.resultingTaskParents = Collections.unmodifiableMap(taskParents);
		this.rejectionReason = rejectionReason;
	}

	/** Returns the task-only outdent plan in original outline order. */
	public static TaskOutdentPlan create(NodeHierarchy hierarchy, Collection<Node> requested) {
		if (hierarchy == null || requested == null || requested.isEmpty())
			return empty(hierarchy);

		Set<Node> selected = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Node node : requested)
			if (node != null && node.getImpl() instanceof Task) selected.add(node);
		if (selected.isEmpty()) return empty(hierarchy);

		List<Node> ordered = new ArrayList<>(selected);
		ordered.sort(Comparator.comparing(TaskOutdentPlan::path, TaskOutdentPlan::comparePaths));
		List<Node> roots = new ArrayList<>();
		for (Node node : ordered) {
			boolean selectedAncestor = false;
			for (Node parent = hierarchy.getParent(node); parent != null; parent = hierarchy.getParent(parent)) {
				if (selected.contains(parent)) {
					selectedAncestor = true;
					break;
				}
			}
			if (!selectedAncestor) roots.add(node);
		}

		List<Move> moves = new ArrayList<>();
		Map<Node, Node> resultingParents = new IdentityHashMap<>();
		Set<Node> changedIdentity = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Node root : roots) {
			Node oldParent = hierarchy.getParent(root);
			if (oldParent == null || oldParent == hierarchy.getRoot() || oldParent.isLazyParent()
					|| !root.isIndentable(-1)) continue;
			Node destination = resultingParents.getOrDefault(oldParent, hierarchy.getParent(oldParent));
			if (destination == null) continue;
			List<Node> siblings = hierarchy.getChildren(oldParent);
			int index = siblings.indexOf(root);
			if (index < 0) continue;
			for (int before = index - 1; before >= 0 && siblings.get(before).isVoid(); before--)
				addMove(moves, resultingParents, changedIdentity, siblings.get(before), destination, oldParent);
			addMove(moves, resultingParents, changedIdentity, root, destination, oldParent);

			for (int after = index + 1; after < siblings.size(); after++) {
				Node sibling = siblings.get(after);
				if (selected.contains(sibling)) break;
				if (!(sibling.isVoid() || sibling.getImpl() instanceof Task)) continue;
				addMove(moves, resultingParents, changedIdentity, sibling, root, null);
			}
		}
		moves.sort(Comparator.comparing(move -> path(move.node()), TaskOutdentPlan::comparePaths));
		List<Node> changedNodes = moves.stream().map(Move::node).toList();

		List<Task> changedTasks = tasksIn(changedNodes, false, hierarchy);
		List<Task> affectedTasks = tasksIn(changedNodes, true, hierarchy);
		TaskOutdentPlan plan = new TaskOutdentPlan(hierarchy, moves, resultingParents,
			changedNodes, changedTasks, affectedTasks, "");
		for (Move move : moves)
			if (move.parent() != hierarchy.getRoot() && !move.node().canBeChildOf(move.parent()))
				return plan.withRejection("invalid-outdent-parent");
		Set<Dependency> dependencies = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Task task : affectedTasks)
			dependencies.addAll(DependencyService.getInstance().getIncidentDependencies(task));
		for (Dependency dependency : dependencies)
			if (dependency.getPredecessor() instanceof Task predecessor
					&& dependency.getSuccessor() instanceof Task successor
					&& plan.createsAncestorRelation(predecessor, successor))
				return plan.withRejection("outdent-creates-ancestor-dependency");
		return plan;
	}

	private static TaskOutdentPlan empty(NodeHierarchy hierarchy) {
		return new TaskOutdentPlan(hierarchy, List.of(), Map.of(), List.of(), List.of(), List.of(), "");
	}

	private TaskOutdentPlan withRejection(String reason) {
		return new TaskOutdentPlan(hierarchy, moves, resultingParents, changedNodes, changedTasks, affectedTasks, reason);
	}

	private static void addMove(List<Move> moves, Map<Node, Node> resultingParents, Set<Node> seen,
			Node node, Node parent, Node anchor) {
		if (!seen.add(node)) return;
		moves.add(new Move(node, parent, anchor));
		resultingParents.put(node, parent);
	}

	private static List<Task> tasksIn(List<Node> roots, boolean descendants, NodeHierarchy hierarchy) {
		List<Task> tasks = new ArrayList<>();
		Set<Node> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Node root : roots) {
			List<Node> pending = new ArrayList<>();
			pending.add(root);
			for (int index = 0; index < pending.size(); index++) {
				Node node = pending.get(index);
				if (!seen.add(node)) continue;
				if (node.getImpl() instanceof Task task) tasks.add(task);
				if (descendants) {
					List<Node> children = hierarchy.getChildren(node);
					if (children != null) pending.addAll(children);
				}
			}
		}
		return tasks;
	}

	private static List<Integer> path(Node node) {
		List<Integer> result = new ArrayList<>();
		for (Node current = node; current != null && current.getParent() != null; current = (Node) current.getParent())
			result.add(current.getParent().getIndex(current));
		Collections.reverse(result);
		return result;
	}

	private static int comparePaths(List<Integer> first, List<Integer> second) {
		for (int i = 0; i < Math.min(first.size(), second.size()); i++) {
			int comparison = Integer.compare(first.get(i), second.get(i));
			if (comparison != 0) return comparison;
		}
		return Integer.compare(first.size(), second.size());
	}

	public boolean isEmpty() { return changedNodes.isEmpty(); }
	public List<Node> changedNodes() { return changedNodes; }
	public List<Task> changedTasks() { return changedTasks; }
	public List<Task> affectedTasks() { return affectedTasks; }
	public Map<Node, Node> resultingParents() { return resultingParents; }
	public boolean isValid() { return rejectionReason.isEmpty(); }
	public String rejectionReason() { return rejectionReason; }

	public Node resultingParent(Node node) {
		return resultingParents.containsKey(node) ? resultingParents.get(node) : hierarchy.getParent(node);
	}

	public boolean createsAncestorRelation(Task first, Task second) {
		boolean before = isTaskAncestorOrSelf(first, second, false) || isTaskAncestorOrSelf(second, first, false);
		boolean after = isTaskAncestorOrSelf(first, second, true) || isTaskAncestorOrSelf(second, first, true);
		return after && !before;
	}

	private boolean isTaskAncestorOrSelf(Task ancestor, Task task, boolean planned) {
		if (ancestor == null || task == null) return false;
		for (Task current = task; current != null; current = planned
				? resultingTaskParents.getOrDefault(current, current.getWbsParentTask()) : current.getWbsParentTask())
			if (current == ancestor) return true;
		return false;
	}

	void apply(MutableNodeHierarchy mutableHierarchy) {
		if (!isValid()) return;
		Map<Node, List<Move>> appendByParent = new LinkedHashMap<>();
		Map<Node, Map<Node, List<Move>>> insertAfterByParent = new LinkedHashMap<>();
		for (Move move : moves) move.node().removeFromParent();
		for (Move move : moves) {
			if (move.anchor() == null)
				appendByParent.computeIfAbsent(move.parent(), ignored -> new ArrayList<>()).add(move);
			else
				insertAfterByParent.computeIfAbsent(move.parent(), ignored -> new LinkedHashMap<>())
					.computeIfAbsent(move.anchor(), ignored -> new ArrayList<>()).add(move);
		}
		appendByParent.forEach((parent, children) -> children.forEach(move -> {
			mutableHierarchy.setSubprojectLevelForMove(move.node(), parent);
			parent.add(move.node());
		}));
		insertAfterByParent.forEach((parent, anchors) -> anchors.forEach((anchor, children) -> {
			int insertion = parent.getIndex(anchor) + 1;
			for (Move move : children) {
				mutableHierarchy.setSubprojectLevelForMove(move.node(), parent);
				parent.insert(move.node(), insertion++);
			}
		}));
	}

	private record Move(Node node, Node parent, Node anchor) { }
}

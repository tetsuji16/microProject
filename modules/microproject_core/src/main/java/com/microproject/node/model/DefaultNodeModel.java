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

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import javax.swing.event.TreeModelListener;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeNode;
import javax.swing.undo.UndoableEdit;
import com.microproject.undo.EditSupport;

import com.microproject.association.Association;
import com.microproject.association.AssociationList;
import com.microproject.document.Document;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.node.VoidNodeImpl;
import com.microproject.node.hierarchy.HierarchyUtils;
import com.microproject.node.hierarchy.MutableNodeHierarchy;
import com.microproject.node.hierarchy.NodeHierarchy;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.assignment.HasAssignments;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.HasDependencies;
import com.microproject.model.resource.ResourceCalendarState;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.costing.CostRate;
import com.microproject.model.resource.ResourceFieldMutationService;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.ProjectTaskSnapshot;
import com.microproject.model.task.SubProj;
import com.microproject.model.task.Task;
import com.microproject.model.task.TaskLinkReference;
import com.microproject.model.task.TaskLinkReferenceImpl;
import com.microproject.model.task.TaskSheetScheduleWorkflow;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.undo.ModelFieldEdit;
import com.microproject.undo.TaskConstraintEdit;
import com.microproject.undo.NodeCreationEdit;
import com.microproject.undo.NodeDeletionEdit;
import com.microproject.undo.NodeImplChangeAndValueSetEdit;
import com.microproject.undo.NodeImplChangeEdit;
import com.microproject.undo.NodePasteEdit;
import com.microproject.undo.NodeRelocationEdit;
import com.microproject.undo.ScheduleEdit;
import com.microproject.undo.UndoController;
import com.microproject.util.Environment;

/**
 *
 */
public class DefaultNodeModel implements NodeModel {

	protected NodeHierarchy hierarchy;
	protected NodeModelDataFactory dataFactory = null;
	private transient Map<Object, Node> searchIndex = new IdentityHashMap<>();

	/**
	 *
	 */
	public DefaultNodeModel() {
		hierarchy=new MutableNodeHierarchy();
		rebuildSearchIndex();
	}

	public DefaultNodeModel(NodeModelDataFactory dataFactory) {
		this();
		this.dataFactory = dataFactory;
	}

	private <T> T runProjectMutation(int actionType, Function<Runnable, T> operation) {
		return runProjectMutation(actionType, operation, Boolean.TRUE::equals);
	}

	private boolean hasRetiredResourceHistory(int actionType) {
		return isUndo(actionType) && dataFactory instanceof com.microproject.model.resource.ResourcePool pool
			&& pool.hasRetiredHistoryOwner();
	}

	private void requireResourceHistory(int actionType) {
		if (hasRetiredResourceHistory(actionType))
			throw new IllegalStateException(com.microproject.i18n.Messages.getString("Message.sharedResourceEditUnavailable"));
	}

	private void requireResourceFieldHistory(int actionType, FieldContext context) throws FieldParseException {
		if (hasRetiredResourceHistory(actionType) && !FieldContext.isParseOnly(context))
			throw new FieldParseException(com.microproject.i18n.Messages.getString("Message.sharedResourceEditUnavailable"));
	}

	private <T> T runProjectMutation(int actionType, Function<Runnable, T> operation,
			java.util.function.Predicate<? super T> changedResult) {
		if (isUndo(actionType) && dataFactory instanceof com.microproject.model.resource.ResourcePool)
			return ProjectMutationState.coordinated(() -> {
				requireResourceHistory(actionType);
				return operation.apply(() -> { });
			});
		Project project = dataFactory instanceof Project currentProject ? currentProject : null;
		if (project != null && isEvent(actionType)) {
			return project.runModelCommand(operation::apply,
			changedResult, result -> result);
		}
		return operation.apply(() -> { });
	}

	//for clone()
	DefaultNodeModel(NodeHierarchy hierarchy, NodeModelDataFactory dataFactory) {
		this.hierarchy=hierarchy;
		this.dataFactory = dataFactory;
		rebuildSearchIndex();
	}

	public void addBefore(LinkedList<Node> siblings,Node newNode,int actionType){
		if (siblings.isEmpty()) return;
		ProjectMutationState.coordinated(() -> runProjectMutation(actionType, markApplied -> {
			markApplied.run();
			addBeforeWithinBoundary(siblings, newNode, actionType);
			return true;
		}));
	}

	private void addBeforeWithinBoundary(LinkedList<Node> siblings, Node newNode, int actionType) {
		Node previous,next,parent;
		boolean firstChild;
		if (siblings.size()==1){
			previous=null;
			next=siblings.removeLast();
			parent=null;
			firstChild=true;
		}else{
			previous=siblings.removeFirst();  //no need to clone, list used only here, see CommonSpreadSheetModel
			next=siblings.removeLast();
			parent=(Node)next.getParent();
			firstChild=(parent==previous);
			if (firstChild) parent=previous;
			else parent=(Node)previous.getParent();
			remove(siblings, actionType);
		}
		siblings.add(newNode);
		add(parent,siblings,(firstChild)?0:(parent.getIndex(previous)+1),actionType);

		getDataFactory().setGroupDirty(true);
	}

	public void addBefore(Node sibling,Node newNode,int actionType){
		Node parent=(Node)sibling.getParent();
		add(parent,newNode,parent.getIndex(sibling),actionType);
	}
	public void addBefore(Node sibling,List<Node> newNodes,int actionType){
		Node parent=(Node)sibling.getParent();
		add(parent,newNodes,parent.getIndex(sibling),actionType);
	}
	public void add(Node parent,Node child,int actionType){
		add(parent,child,-1,actionType);
	}
	public void add(Node parent,Node child,int position,int actionType){
		ArrayList<Node> children = new ArrayList<>(1);
		children.add(child);
		add(parent,children,position,actionType);
	}
	public void add(Node parent,List<Node> children,int actionType){
		add(parent,children,-1,actionType);
	}
	public void add(Node parent,List<Node> children,int position,int actionType){
		if (children.isEmpty()) return;
		runProjectMutation(actionType, markApplied -> {
			markApplied.run();
			hierarchy.add(parent,children,position,actionType);
			registerNodes(children);
			//Undo
			if (isUndo(actionType)) postEdit(new NodeCreationEdit(this,parent,children,position));
			return true;
		});

	}


	public void add(Node child,int actionType){
		add((Node)hierarchy.getRoot(),child,actionType);
	}

	public Node newNode(Node parent,int position,int actionType){
		return newNodes(parent, position, 1, actionType).get(0);

	}

	public List<Node> newNodes(Node parent,int position,int count,int actionType){
		if (count < 1) throw new IllegalArgumentException("count must be positive");
		int insertionPosition = position;
		if (position >= 0) {
			int index = 0;
			for (Enumeration<?> children = parent.children(); children.hasMoreElements(); index++) {
				Node child = (Node) children.nextElement();
				if (index < insertionPosition) continue;
				if (child.getImpl() instanceof Assignment) insertionPosition++;
				else break;
			}
		}
		ArrayList<Node> inserted = new ArrayList<>(count);
		for (int i = 0; i < count; i++) inserted.add(NodeFactory.getInstance().createVoidNode());
		add(parent, inserted, insertionPosition, actionType);
		return inserted;
	}

	public void paste(Node parent,List<Node> nodes,int position,int actionType){
		paste(parent, nodes, position, actionType, () -> { });
	}

	@Override
	public void paste(Node parent,List<Node> nodes,int position,int actionType,Runnable outerCommitted){
		if (nodes.isEmpty()) return;
		Function<Runnable, Boolean> paste = markApplied -> {
			boolean[] changed = {false};
			markApplied.run();
			hierarchy.paste(parent,nodes,position,this,actionType, accepted -> {
				IdentityHashMap<Object, Node> preparedSearchIndex = new IdentityHashMap<>(searchIndex);
				for (Node node : accepted) registerNodeSubtree(node, preparedSearchIndex);
				UndoableEdit history = isUndo(actionType) ? new NodePasteEdit(this,parent,accepted,position) : null;
				return () -> {
					changed[0] = true;
					outerCommitted.run();
					searchIndex = preparedSearchIndex;
					if (history != null) postEdit(history);
				};
			});
			return changed[0];
		};
		if (dataFactory instanceof Project project && isEvent(actionType)) {
			try {
				project.runModelCommand(paste::apply, Boolean.TRUE::equals, result -> result);
			} catch (RuntimeException | Error failure) {
				// The outline was restored; rows that never belonged to it must not point into it.
				for (Node node : nodes)
					if (node.getParent() instanceof Node owner && owner.getIndex(node) < 0) node.setParent(null);
				throw failure;
			}
		} else
			runProjectMutation(actionType, paste);
	}

	@Override
	public void indent(List<Node> nodes, int deltaLevel, int actionType) {
		if (nodes.isEmpty() || (deltaLevel != 1 && deltaLevel != -1)) return;
		runProjectMutation(actionType, markApplied -> {
			List<NodePosition> before = nodes.stream()
				.filter(java.util.Objects::nonNull)
				.map(DefaultNodeModel::positionOf)
				.toList();
			markApplied.run();
			hierarchy.indent(nodes, deltaLevel, this, actionType);
			return before.stream().anyMatch(position -> !position.equals(positionOf(position.node())));
		});
	}

	private static NodePosition positionOf(Node node) {
		Node parent = (Node) node.getParent();
		return new NodePosition(node, parent, parent == null ? -1 : parent.getIndex(node));
	}

	private record NodePosition(Node node, Node parent, int index) { }

	public boolean isAncestor(Node parent, Node child) {
		if (child == null)
			return false;
		if (parent == child)
			return true;
		return isAncestor(parent,getParent(child));
	}

	public boolean isAncestorOrDescendant(Node one, Node two) {
		return isAncestor(one,two) || isAncestor(two,one);
	}

	public boolean testAncestorOrDescendant(Node one, List<Node> nodes) {
		for (Node node : nodes) {
			if (isAncestorOrDescendant(one, node))
				return false;
		}
		return true;
	}

	public void move(Node parent,List<Node> nodes,int position,int actionType){
		if (nodes.isEmpty()) return;
		ProjectMutationState.coordinated(() -> runProjectMutation(actionType, markApplied -> {
			if (!testAncestorOrDescendant(parent,nodes)) // don't allow circular
				return false;
			markApplied.run();
			List<Node> cutNodes=cut(nodes,false,actionType);
			paste(parent,cutNodes,position,actionType);
			return true;
		}));
	}

	/**
	 * Moves a contiguous set of sibling outline branches while preserving the task
	 * instances, unique IDs, dependencies, assignments, baselines, and notes.
	 */
	public boolean canRelocate(List<Node> nodes,Node parent,int position){
		ArrayList<Node> branches=collectRelocationRoots(nodes);
		if (branches.isEmpty()) return false;
		Node sourceParent=(Node)branches.get(0).getParent();
		if (sourceParent==null||!areContiguousSiblings(branches,sourceParent)) return false;
		Node destination=(parent==null)?(Node)hierarchy.getRoot():parent;
		if (!canRelocateTo(branches,destination)) return false;
		int remainingChildren=destination.getChildCount();
		for (Node branch:branches)
			if (branch.getParent()==destination) remainingChildren--;
		int finalPosition=Math.max(0,Math.min(position,remainingChildren));
		return sourceParent!=destination||sourceParent.getIndex(branches.get(0))!=finalPosition;
	}

	public boolean relocate(List<Node> nodes,Node parent,int position,int actionType){
		Project project = dataFactory instanceof Project currentProject ? currentProject : null;
		if (project != null && isEvent(actionType))
			return project.runModelMutation(markApplied -> relocateWithinBoundary(nodes, parent, position, actionType, markApplied));
		return runProjectMutation(actionType, applied -> relocateWithinBoundary(nodes, parent, position, actionType, applied));
	}

	private boolean relocateWithinBoundary(List<Node> nodes, Node parent, int position, int actionType,
			Runnable markApplied) {
		if (!canRelocate(nodes,parent,position)) return false;
		ArrayList<Node> branches=collectRelocationRoots(nodes);
		Node sourceParent=(Node)branches.get(0).getParent();
		Node destination=(parent==null)?(Node)hierarchy.getRoot():parent;

		int beforeIndex=sourceParent.getIndex(branches.get(0));
		int remainingChildren=destination.getChildCount();
		for (Node branch:branches)
			if (branch.getParent()==destination) remainingChildren--;
		int finalPosition=Math.max(0,Math.min(position,remainingChildren));
		boolean doTransaction=getDocument()!=null&&isEvent(actionType);
		int transactionId=0;
		if (doTransaction) transactionId=getDocument().fireMultipleTransaction(0,true);
		boolean changed;
		try {
			markApplied.run();
			changed=hierarchy.relocate(destination,branches,finalPosition,actionType);
		} finally {
			if (doTransaction) getDocument().fireMultipleTransaction(transactionId,false);
		}
		if (!changed) return false;

		int afterIndex=destination.getIndex(branches.get(0));
		if (isUndo(actionType))
			postEdit(new NodeRelocationEdit(this,branches,sourceParent,beforeIndex,destination,afterIndex));
		if (dataFactory!=null) dataFactory.setGroupDirty(true);
		return true;
	}

	/**
	 * Permanently sorts task siblings with the supplied view sorter while preserving
	 * every task's outline level. The existing relocation edits keep this operation
	 * undoable and the hierarchy renumbers task IDs after each structural change.
	 */
	public boolean sortOutlineBy(Comparator<Object> sorter, int actionType) {
		Project project = dataFactory instanceof Project currentProject ? currentProject : null;
		if (project != null && isEvent(actionType))
			return project.runModelMutation(markApplied -> sortOutlineByWithinBoundary(sorter, actionType, markApplied));
		return runProjectMutation(actionType, applied -> sortOutlineByWithinBoundary(sorter, actionType, applied));
	}

	private boolean sortOutlineByWithinBoundary(Comparator<Object> sorter, int actionType, Runnable markApplied) {
		if (sorter == null || hierarchy == null) return false;
		List<OutlineSortPlan> plans = new ArrayList<>();
		collectOutlineSortPlans((Node) hierarchy.getRoot(), sorter, plans);
		if (plans.isEmpty()) return false;
		for (OutlineSortPlan plan : plans) {
			for (int offset = 0; offset < plan.sortedTasks().size(); offset++) {
				Node taskNode = plan.sortedTasks().get(offset);
				int targetIndex = plan.firstTaskIndex() + offset;
				if (plan.parent().getIndex(taskNode) != targetIndex
						&& !canRelocate(List.of(taskNode), plan.parent(), targetIndex)) return false;
			}
		}

		UndoController undo = getUndoController();
		boolean groupUndo = isUndo(actionType) && undo != null;
		if (groupUndo) undo.beginUpdate();
		boolean changed = false;
		try {
			for (OutlineSortPlan plan : plans) {
				for (int offset = 0; offset < plan.sortedTasks().size(); offset++) {
					Node taskNode = plan.sortedTasks().get(offset);
					int targetIndex = plan.firstTaskIndex() + offset;
					if (plan.parent().getIndex(taskNode) != targetIndex) {
						changed |= relocateWithinBoundary(List.of(taskNode), plan.parent(), targetIndex, actionType,
							markApplied);
					}
				}
			}
		} finally {
			if (groupUndo) undo.endUpdate();
		}
		return changed;
	}

	private void collectOutlineSortPlans(Node parent, Comparator<Object> sorter, List<OutlineSortPlan> plans) {
		List<Node> taskChildren = new ArrayList<>();
		int firstTaskIndex = -1;
		int previousTaskIndex = -2;
		for (int index = 0; index < parent.getChildCount(); index++) {
			Object childValue = parent.getChildAt(index);
			if (!(childValue instanceof Node child) || !(child.getImpl() instanceof Task)) continue;
			if (firstTaskIndex < 0) firstTaskIndex = index;
			if (!taskChildren.isEmpty() && index != previousTaskIndex + 1) {
				// Do not cross non-task rows (for example placeholders or linked projects).
				// Such mixed sibling blocks have no safe task-only permanent ordering.
				taskChildren.clear();
				firstTaskIndex = -1;
				break;
			}
			previousTaskIndex = index;
			taskChildren.add(child);
		}
		if (taskChildren.size() > 1) {
			List<Node> sorted = new ArrayList<>(taskChildren);
			sorted.sort(sorter);
			if (!sorted.equals(taskChildren)) plans.add(new OutlineSortPlan(parent, firstTaskIndex, sorted));
		}
		for (int index = 0; index < parent.getChildCount(); index++) {
			Object childValue = parent.getChildAt(index);
			if (childValue instanceof Node child && child.getImpl() instanceof Task)
				collectOutlineSortPlans(child, sorter, plans);
		}
	}

	private record OutlineSortPlan(Node parent, int firstTaskIndex, List<Node> sortedTasks) {
	}

	public boolean canMoveSelectedNodes(List<Node> nodes,int direction){
		if (direction!=-1&&direction!=1) return false;
		ArrayList<Node> branches=collectRelocationRoots(nodes);
		if (branches.isEmpty()) return false;
		Node parent=(Node)branches.get(0).getParent();
		if (parent==null||!areContiguousSiblings(branches,parent)) return false;
		int start=parent.getIndex(branches.get(0));
		int end=start+branches.size()-1;
		return direction<0?start>0:end<parent.getChildCount()-1;
	}

	public boolean moveSelectedNodes(List<Node> nodes,int direction,int actionType){
		if (!canMoveSelectedNodes(nodes,direction)) return false;
		ArrayList<Node> branches=collectRelocationRoots(nodes);
		Node parent=(Node)branches.get(0).getParent();
		int start=parent.getIndex(branches.get(0));
		return relocate(branches,parent,direction<0?start-1:start+1,actionType);
	}

	private ArrayList<Node> collectRelocationRoots(List<Node> nodes){
		ArrayList<Node> branches=new ArrayList<Node>(nodes == null ? 0 : nodes.size());
		if (nodes==null) return branches;
		HierarchyUtils.extractParents(nodes,branches);
		if (branches.isEmpty()) return branches;
		Node parent=(Node)branches.get(0).getParent();
		if (parent==null){
			branches.clear();
			return branches;
		}
		for (Node branch:branches){
			if (branch==null||branch.isRoot()||branch.getParent()!=parent){
				branches.clear();
				return branches;
			}
		}
		branches.sort((left,right)->parent.getIndex(left)-parent.getIndex(right));
		return branches;
	}

	private boolean areContiguousSiblings(List<Node> branches,Node parent){
		int expected=parent.getIndex(branches.get(0));
		for (Node branch:branches){
			if (parent.getIndex(branch)!=expected++) return false;
		}
		return true;
	}

	private boolean canRelocateTo(List<Node> branches,Node destination){
		if (destination==null||destination.isLazyParent()) return false;
		for (Node branch:branches){
			if (branch==destination||isAncestor(branch,destination)) return false;
			if (!destination.isRoot()&&!branch.canBeChildOf(destination)) return false;
		}
		return true;
	}


	/**
	 * Convenience method to add a collection of objects (not nodes) to the node model
	 * @param parent
	 * @param collection
	 */
	public void addImplCollection(Node parent, Collection<?> collection,int actionType) {
		if (collection.isEmpty()) return;
		runProjectMutation(actionType, markApplied -> {
			markApplied.run();
			for (Object implementation : collection) {
				Node child = NodeFactory.getInstance().createNode(implementation);
				add(parent,child,actionType);
			}
			return true;
		});

	}

	public void remove(Node node,int actionType){
		remove(node, actionType, true,true);
	}
	public void remove(Node node,int actionType,boolean removeDependencies){
		remove(node, actionType, true,removeDependencies);
	}
	public void remove(Node node,int actionType,boolean filterAssignments,boolean removeDependencies){
		ArrayList<Node> nodes = new ArrayList<>(1);
		nodes.add(node);
		remove(nodes,actionType,filterAssignments,removeDependencies);
		//it calls back removeApartFromHierarchy for each node to remove
	}
	public void remove(List<Node> nodes,int actionType){
		remove(nodes, actionType, true);
	}
	public void remove(List<Node> nodes,int actionType,boolean removeDependencies){
		remove(nodes, actionType, true,removeDependencies);
	}
	public void remove(List<Node> nodes,int actionType,boolean filterAssignments,boolean removeDependencies){
		runProjectMutation(actionType, markApplied -> removeWithinBoundary(nodes, actionType, filterAssignments, removeDependencies, markApplied));
	}

	private boolean removeWithinBoundary(List<Node> nodes, int actionType, boolean filterAssignments,
			boolean removeDependencies, Runnable markApplied) {
		beginUndoUpdate(actionType);
		try {
			List<Node> roots = collectRemovalRoots(nodes, filterAssignments);
			refuseProtectedRemovals(roots);
			RemovalSnapshot removalSnapshot = RemovalSnapshot.capture(roots);
			if (!confirmRemove(roots))
				return false;

			if (roots.isEmpty()) return false;
			markApplied.run();
			hierarchy.remove(roots,this,actionType,removeDependencies);
			unregisterNodes(roots);
			//it calls back removeApartFromHierarchy for each node to remove
			hierarchy.checkEndVoidNodes(actionType);

			//Undo
			if (undoController!=null&&isUndo(actionType))
				postEdit(new NodeDeletionEdit(this,removalSnapshot));
			return true;
		} finally{
			endUndoUpdate(actionType);
		}
	}
	public void removeAll(int actionType){
		runProjectMutation(actionType, markApplied -> {
			if (((Node) hierarchy.getRoot()).getChildCount() == 0) return false;
			markApplied.run();
			hierarchy.removeAll(this,actionType);
			return true;
		});
	}
	public boolean removeApartFromHierarchy(Node node,boolean cleanAssignment,int actionType,boolean removeDependencies){
		requireResourceHistory(actionType);
		if (!isEvent(actionType))
			return true;
		if (node.getImpl() instanceof Assignment assignment) {
			AssignmentService.getInstance().remove(assignment,cleanAssignment,this,isUndo(actionType)); // route assignment changes through the service
		} else if (dataFactory!=null&&!node.isVoid())
				dataFactory.remove(node.getImpl(),this,false,isUndo(actionType),removeDependencies);
		return true;
	}

	public List<Node> cut(List<Node> nodes,int actionType){
		return cut(nodes,true,actionType);
	}
	public List<Node> cut(List<Node> nodes,boolean clone,int actionType){
		if (nodes.isEmpty()) return List.of();
		CutResult result = runProjectMutation(actionType, markApplied -> {
			markApplied.run();
			List<Node> newNodes=copy(nodes,clone,true,actionType);
			boolean removed = removeWithinBoundary(nodes, actionType, true, true, markApplied);
			return new CutResult(newNodes, removed);
		}, CutResult::changed);
		return result.nodes();
	}

	private record CutResult(List<Node> nodes, boolean changed) { }


	public List<Node> copy(List<Node> nodes,int actionType){
		return copy(nodes,true,actionType);
	}

	/**
	 * Copies tasks that are about to be moved by a cut and paste: unlike {@link #copy(List, int)}, the copies
	 * keep their links to unselected tasks, because the cut removes the originals and the paste restores the links.
	 */
	@Override
	public List<Node> copyForMove(List<Node> nodes,int actionType){
		return copy(nodes,true,true,actionType);
	}

	public List<Node> copy(List<Node> nodes,boolean clone,int actionType){
		return copy(nodes,clone,false,actionType);
	}

	private List<Node> copy(List<Node> nodes,boolean clone,boolean keepExternalLinks,int actionType){
		ArrayList<Node> parentNodes = new ArrayList<>(nodes.size());
		HierarchyUtils.extractParents(nodes,parentNodes);
		if (!clone) return parentNodes;
		Set<Node> assignedNodes=new HashSet<>();
		Map<Object, Object> implMap=new HashMap<>();
		Set<Dependency> predecessors=new HashSet<>();
		Set<Dependency> successors=new HashSet<>();
		for (ListIterator<Node> i=parentNodes.listIterator();i.hasNext();){
			Node parent=i.next();
			Node newParent=cloneNode(parent,null,implMap,predecessors,successors);
			cloneBranch(parent,newParent,assignedNodes,implMap,predecessors,successors);
			i.remove();
			i.add(newParent);
		}

		rebuildCopiedDependencies(implMap, predecessors, successors, keepExternalLinks);

		for (Node assignedNode : assignedNodes) {
			addAssignments(assignedNode);
		}

		for (ListIterator<Node> i=parentNodes.listIterator();i.hasNext();){
			Node node=i.next();
			cleanBranch(node);
		}

		return parentNodes;
	}
	private void cloneBranch(Node parent,Node newParent,Set<Node> assignedNodes,Map<Object, Object> implMap,Set<Dependency> predecessors,Set<Dependency> successors){
		List<Node> children = getHierarchy().getChildren(parent);
		if (children == null)
			return;
		for (Node child : children){
			if (child.getImpl() instanceof Assignment){
				assignedNodes.add(newParent);
			}else{
				Node newChild=cloneNode(child,newParent,implMap,predecessors,successors);
				cloneBranch(child,newChild,assignedNodes,implMap,predecessors,successors);
			}
		}
	}
	private Node cloneNode(Node oldNode,Node newParent,Map<Object, Object> implMap,Set<Dependency> predecessors,Set<Dependency> successors){
		Object oldNodeImpl=oldNode.getImpl();
		Object newNodeImpl=cloneNodeImpl(oldNodeImpl);
		implMap.put(oldNodeImpl, newNodeImpl);
		if (oldNodeImpl instanceof Task task){
			addDependencies(predecessors, task.getDependencyList(true));
			addDependencies(successors, task.getDependencyList(false));
		}
		Object parentImpl = (newParent==null)?null:newParent.getImpl();
		NodeModelDataFactory factory = getFactory(parentImpl);

		factory.addUnvalidatedObject(newNodeImpl,this,parentImpl);

		Node newNode=NodeFactory.getInstance().createNode(newNodeImpl);
		if (newParent!=null) newParent.add(newNode);
		registerNodeSubtree(newNode);
		if (parentImpl instanceof Task parentTask)
			parentTask.setWbsChildrenNodes(getHierarchy().getChildren(newParent)); //rebuild children task's wbs cache
		return newNode;
	}
	private static void addDependencies(Set<Dependency> target, AssociationList source) {
		for (Association association : source) {
			if (association instanceof Dependency)
				target.add((Dependency) association);
		}
	}
	private Object cloneNodeImpl(Object impl){
				if (impl instanceof VoidNodeImpl){
					return new VoidNodeImpl();
				}else if (impl instanceof NormalTask task){
					return task.clone();
				}else if (impl instanceof ResourceImpl resource){
					return resource.clone();
				}//TOTO assignments
		return null;
	}

	private void cleanBranch(Node parent){
		List<Node> children = getHierarchy().getChildren(parent);
		if (children == null)
			return;
		for (Node child : children){
			cleanNodeImpl(child.getImpl());
			cleanBranch(child);
		}
	}
	private void cleanNodeImpl(Object impl){
		if (impl instanceof NormalTask task){
			task.cleanClone();
		}else if (impl instanceof ResourceImpl resource){
			resource.cleanClone();
		}
	}

	private void addAssignments(Node node){
		if (node.getImpl() instanceof HasAssignments hasAssignments){
			AssociationList assignments=hasAssignments.getAssignments();
			if (assignments==null) return;
			for (ListIterator<Association> i=assignments.listIterator(assignments.size());i.hasPrevious();){
				Assignment assignment=(Assignment)i.previous();
				if (assignment.isDefault()) continue;
				Node assignmentNode=NodeFactory.getInstance().createNode(assignment);
				node.insert(assignmentNode,0);
				registerNodeSubtree(assignmentNode);
			}
		}
	}







	public Object clone(){
		return new DefaultNodeModel((NodeHierarchy)hierarchy.clone(), dataFactory);
	}

	public Iterator<Node> iterator(){
		return hierarchy.iterator();
	}
	public Iterator<Node> iterator(Node rootNode){
		return hierarchy.iterator(rootNode);
	}
	public Iterator<Node> shallowIterator(int maxLevel,boolean returnRoot){
		return hierarchy.shallowIterator(maxLevel,returnRoot);
	}
	/**
	 * @return Returns the hierarchy.
	 */
	public NodeHierarchy getHierarchy() {
		return hierarchy;
	}



	/**
	 * @param hierarchy The hierarchy to set.
	 */
	public void setHierarchy(NodeHierarchy hierarchy) {
		this.hierarchy = hierarchy;
		rebuildSearchIndex();
	}

	public boolean hasChildren(Node node) {
		return !hierarchy.isLeaf(node);
	}
	public boolean isSummary(Node node){
		return hierarchy.isSummary(node);
	}
	/**
	 * @param key
	 * @param c
	 * @return
	 */
	public Node search(Object key, Comparator<Object> c) {
		return hierarchy.search(key, c);
	}



	private static ImplComparator implComparatorInstance = null;
	public static ImplComparator getImplComparatorInstance() {
		if (implComparatorInstance == null)
			implComparatorInstance = new ImplComparator();
		return implComparatorInstance;
	}

	public static class ImplComparator implements Comparator<Object> {
		ImplComparator() {}
		@Override
		public int compare(Object node, Object impl) {
			if (((Node)node).getImpl() == impl)
				return 0;
			else
				return 1;
		}
	}

	public Node search(Object key) {
		if (key == null) return null;
		Node node=searchIndex.get(key);
		if (node==null){
			node=hierarchy.search(key,getImplComparatorInstance());
			if (node!=null) searchIndex.put(key,node);
		}
		return node;
	}


	// Below is for tree model
	/**
	 * @param arg0
	 */
	public void addTreeModelListener(TreeModelListener arg0) {
		hierarchy.addTreeModelListener(arg0);
	}
	/**
	 * @param arg0
	 * @param arg1
	 * @return
	 */
	public Object getChild(Object arg0, int arg1) {
		return hierarchy.getChild(arg0, arg1);
	}
	/**
	 * @param arg0
	 * @return
	 */
	public int getChildCount(Object arg0) {
		return hierarchy.getChildCount(arg0);
	}
	/**
	 * @param arg0
	 * @param arg1
	 * @return
	 */
	public int getIndexOfChild(Object arg0, Object arg1) {
		return hierarchy.getIndexOfChild(arg0, arg1);
	}
	/**
	 * @return
	 */
	public Object getRoot() {
		return hierarchy.getRoot();
	}
	/**
	 * @param arg0
	 * @return
	 */
	public boolean isLeaf(Object arg0) {
		return hierarchy.isLeaf(arg0);
	}
	/**
	 * @param arg0
	 */
	public void removeTreeModelListener(TreeModelListener arg0) {
		hierarchy.removeTreeModelListener(arg0);
	}
	/**
	 * @param arg0
	 * @param arg1
	 */
	public void valueForPathChanged(TreePath arg0, Object arg1) {
		hierarchy.valueForPathChanged(arg0, arg1);
	}

	private static final String COMPLETE_FIELD_ID = "Field.complete";

	/** One field edit, with the dates and Undo step it causes, is one command of the project. */
	public void setFieldValue(Field field, Node node, Object eventSource, Object value, FieldContext context,int actionType) throws FieldParseException {
		rejectRetiredActualWorkOwner(field, node, context, actionType);
		boolean topLevelEntry = !ProjectMutationState.isCoordinatorHeldByCurrentThread();
		FieldContext admitted = context;
		// A modal EDT can dispatch an independent edit of another document. Ask before any
		// model-command capture, and carry only a consent for the exact original assignment.
		if (isUndo(actionType) && isEvent(actionType) && !FieldContext.isParseOnly(context)
				&& "Field.actualWork".equals(field.getId()) && FieldContext.hasInterval(context)
				&& node != null && node.getImpl() instanceof Assignment assignment
				&& assignment.needsEarlierActualWorkConsent(context)) {
			if (field.isReadOnly(node, this, context)) return;
			FieldContext fixed = fixedActualWorkContext(context);
			fixed.setDurationDefaults(context.getDurationDefaults());
			Long requestedMillis = field.parsedDurationMillis(assignment, value, fixed);
			if (requestedMillis != null && requestedMillis == 0L && assignment.getActualWork(fixed) == 0L) return;
			if (requestedMillis == null || requestedMillis <= 0L)
				throw new FieldParseException(com.microproject.i18n.Messages.getString("Message.earlierActualWorkUnsupported"));
			if (!topLevelEntry)
				throw new FieldParseException(com.microproject.i18n.Messages.getString("Message.earlierActualWorkSingleEdit"));
			if (!isLiveEarlierActualWorkOwner(node, assignment, assignment.getProject()))
				throw new FieldParseException(com.microproject.i18n.Messages.getString("Message.earlierActualWorkChanged"));
			if (!assignment.supportsEarlierActualWork(fixed, requestedMillis))
				throw new FieldParseException(com.microproject.i18n.Messages.getString("Message.earlierActualWorkUnsupported"));
			Assignment.EarlierActualWorkConsent consent;
			try { consent = assignment.confirmEarlierActualWork(fixed, requestedMillis); }
			catch (Assignment.EarlierActualWorkRejection changed) { throw new FieldParseException(changed.getMessage()); }
			if (consent == null) return;
			fixed.setEarlierActualWorkConsent(consent);
			validateEarlierActualWorkConsent(field, node, fixed);
			admitted = fixed;
		}
		Project project = dataFactory instanceof Project document ? document : null;
		if (FieldContext.hasInterval(admitted) && admitted.getEarlierActualWorkConsent() != null)
			project = admitted.getEarlierActualWorkConsent().owner();
		// An aggregate can never fall through to scalar history or a partial compound edit.
		if (isAggregateActualWork(field, node, context) && isEvent(actionType) && !FieldContext.isParseOnly(context)) {
			if (field.isReadOnly(node, this, context)) return;
			if (!topLevelEntry || ordinaryActualWorkOwner(field, node, context, actionType) == null)
				throw new FieldParseException(com.microproject.i18n.Messages.getString("Message.aggregateActualWorkUnsupported"));
		}
		// Resource Usage is backed by a ResourcePool. Ordinary actual work still belongs to the
		// assignment's exact document, and its schedule/history must settle or roll back together.
		NormalTask resourceOwner = project == null && topLevelEntry
			? ordinaryActualWorkOwner(field, node, context, actionType) : null;
		if (resourceOwner != null) project = resourceOwner.getOwningProject();
		final FieldContext editContext = resourceOwner != null || isAggregateActualWork(field, node, admitted)
			? fixedActualWorkContext(admitted) : admitted;
		if (project == null || !isEvent(actionType) || FieldContext.isParseOnly(editContext)) {
			rejectRetiredActualWorkOwner(field, node, context, actionType);
			requireResourceFieldHistory(actionType, context);
			setFieldValueWithinBoundary(field, node, eventSource, value, context, actionType, topLevelEntry);
			return;
		}
		Project.ModelCommand<Boolean, FieldParseException> edit = markApplied -> {
			rejectRetiredActualWorkOwner(field, node, editContext, actionType);
			validateEarlierActualWorkConsent(field, node, editContext);
			if (resourceOwner != null && ordinaryActualWorkOwner(field, node, editContext, actionType) != resourceOwner)
				throw new FieldParseException(com.microproject.i18n.Messages.getString("Message.progressHistoryKeptNewerEdits"));
			markApplied.run();
			setFieldValueWithinBoundary(field, node, eventSource, value, editContext, actionType, topLevelEntry);
			return false; // the facts of the edit say whether anything changed
		};
		try {
			if (node != null && node.getImpl() instanceof com.microproject.model.task.Task task && ROW_FIELDS.contains(field.getId()))
				project.runRowCommand(List.of(task), edit, Boolean.TRUE::equals, unchanged -> Boolean.TRUE);
			else
				project.runModelCommand(edit, Boolean.TRUE::equals, unchanged -> Boolean.TRUE);
		} catch (Assignment.EarlierActualWorkRejection refusal) {
			if (editContext == null || editContext.getEarlierActualWorkConsent() == null || refusal.getSuppressed().length != 0) throw refusal;
			throw new FieldParseException(refusal.getMessage());
		} catch (NormalTask.AggregateActualWorkRejection refusal) {
			// Schedule-settlement validation happens after the reflective field setter returns.
			// Project has already rolled the command back. Keep unrelated or failed rollback
			// errors visible rather than classifying them as an ordinary rejected value.
			if (!isAggregateActualWork(field, node, editContext) || refusal.getSuppressed().length != 0) throw refusal;
			throw new FieldParseException(refusal.getMessage());
		}
	}

	private void validateEarlierActualWorkConsent(Field field, Node node, FieldContext context) throws FieldParseException {
		if (context == null || context.getEarlierActualWorkConsent() == null) return;
		var consent = context.getEarlierActualWorkConsent();
		var owner = consent.owner();
		if (!"Field.actualWork".equals(field.getId()) || node == null || !(node.getImpl() instanceof Assignment assignment)
				|| !isLiveEarlierActualWorkOwner(node, assignment, owner) || !consent.stillMatches(assignment, context)
				|| field.isReadOnly(node, this, context))
			throw new FieldParseException(com.microproject.i18n.Messages.getString("Message.earlierActualWorkChanged"));
	}

	private boolean isLiveEarlierActualWorkOwner(Node node, Assignment assignment, Project owner) {
		return !node.isVoid() && !node.isVirtual() && node.getImpl() == assignment
			&& assignment.hasLiveEarlierActualWorkOwner(owner)
			&& (dataFactory == owner || dataFactory == owner.getResourcePool())
			&& getUndoController() == owner.getUndoController();
	}

	/** Frequent task fields whose edit writes the task and the dates that follow from it, but no other row. */
	private static final java.util.Set<String> ROW_FIELDS = java.util.Set.of("Field.name", "Field.notes", "Field.start",
		"Field.finish", "Field.duration", "Field.percentComplete", "Field.priority", "Field.deadline");

	/** A remaining persisted resource allocation is not a live task editor after its owner closes. */
	private void rejectRetiredActualWorkOwner(Field field, Node node, FieldContext context, int actionType)
			throws FieldParseException {
		if (!isEvent(actionType) || FieldContext.isParseOnly(context) || !FieldContext.hasInterval(context)
				|| !"Field.actualWork".equals(field.getId()) || node == null
				|| !(node.getImpl() instanceof Assignment assignment) || assignment.getTask() == null) return;
		Project owner = assignment.getTask().getOwningProject();
		if (assignment.hasRetiredOwningProject()
				|| owner != null && owner.getUndoController() != null && owner.getUndoController().isOwnerRetired())
			throw new FieldParseException(com.microproject.i18n.Messages.getString("Message.actualWorkOwnerClosed"));
	}

	private static FieldContext fixedActualWorkContext(FieldContext context) {
		FieldContext fixed = context.copy();
		fixed.setInterval(new com.microproject.model.time.ImmutableInterval(context.getStart(), context.getEnd()));
		return fixed;
	}

	private static boolean isAggregateActualWork(Field field, Node node, FieldContext context) {
		return "Field.actualWork".equals(field.getId()) && FieldContext.hasInterval(context)
			&& node != null && node.getImpl() instanceof NormalTask;
	}

	/** Exact, ordinary direct/aggregate owner; other actual-work routes retain their separate contracts. */
	private NormalTask ordinaryActualWorkOwner(Field field, Node node, FieldContext context, int actionType) {
		if (!isUndo(actionType) || !isEvent(actionType) || getUndoableEditSupport() == null || FieldContext.isParseOnly(context)
				|| !"Field.actualWork".equals(field.getId()) || !FieldContext.hasInterval(context) || node == null)
			return null;
		if (node.getImpl() instanceof NormalTask owner) {
			return dataFactory == owner.getProject()
				&& com.microproject.model.task.TaskProgressHistory.ownsOrdinaryActualWork(owner.getProject(), owner)
				&& getUndoController() == owner.getProject().getUndoController()
				&& context.getEnd() > context.getStart() ? owner : null;
		}
		if (!(node.getImpl() instanceof Assignment assignment)
				|| !(assignment.getTask() instanceof NormalTask owner)
				|| !com.microproject.model.task.TaskProgressHistory.ownsOrdinaryActualWork(owner.getProject(), owner)
				|| owner.getAssignments().stream().noneMatch(item -> item == assignment)
				|| (dataFactory != owner.getProject() && dataFactory != owner.getProject().getResourcePool())
				|| getUndoController() != owner.getProject().getUndoController()) return null;
		if (context.getEnd() <= context.getStart()) return null;
		var calendar = assignment.getEffectiveWorkCalendar();
		long start = calendar.adjustInsideCalendar(context.getStart(), false);
		long end = calendar.adjustInsideCalendar(context.getEnd(), true);
		var consent = context.getEarlierActualWorkConsent();
		if (consent != null)
			return consent.stillMatches(assignment, context) && assignment.supportsEarlierActualWork(context, consent.workMillis()) ? owner : null;
		return end > start && start >= owner.getProject().getStart() && start >= owner.getStart() ? owner : null;
	}

	private void setFieldValueWithinBoundary(Field field, Node node, Object eventSource, Object value, FieldContext context,
			int actionType, boolean topLevelEntry) throws FieldParseException {
		// A user-authored date must be representable; history replay restores a previously
		// stored value and is not a new request to enter that date at the edited schedule.
		if (isUndo(actionType) && isEvent(actionType) && node != null && node.getImpl() instanceof Assignment
				&& "Field.actualStart".equals(field.getId()))
			field.validateValue(node.getImpl(), value, context);
		ResourceImpl resource = node != null && node.getImpl() instanceof ResourceImpl direct ? direct : null;
		// A legacy rate repair in a dated cost table must publish to the owning resource,
		// not whichever resource or document is currently selected.
		if (resource == null && node != null && node.getImpl() instanceof CostRate row
			&& (value instanceof CostRate.LegacyRateReplay || CostRate.captureLegacyRepair(row, field.getId()) != null))
			resource = row.owningResource();
		if (isEvent(actionType) && resource != null) {
			UndoController controller = getUndoController();
			if (controller == null && node.getImpl() instanceof CostRate && resource.getResourcePool() != null)
				controller = resource.getResourcePool().getUndoController();
			if (isUndo(actionType) && !FieldContext.isParseOnly(context)
					&& controller instanceof com.microproject.undo.DataFactoryUndoController retired
					&& retired.isOwnerRetired())
				throw new FieldParseException(com.microproject.i18n.Messages.getString("Message.sharedResourceEditUnavailable"));
			EditSupport support = controller == null ? null : controller.getEditSupport();
			// Guarded replay is intentionally one rate correction per history step.
			// Refuse a grouped/paste correction before it could create un-replayable history.
			if (isUndo(actionType) && CostRate.captureLegacyRepair(node.getImpl(), field.getId()) != null
					&& (support == null || !support.mayStartGuardedCommand()
						|| !(controller instanceof com.microproject.undo.DataFactoryUndoController history)
						|| !(history.getDataFactory() instanceof Project)))
				throw new FieldParseException(com.microproject.i18n.Messages.getString("ResourceType.rateRepairSingleEdit"));
			final EditSupport rateUndoSupport = support;
			ResourceFieldMutationService.getInstance().execute(resource, rateUndoSupport,
				() -> field.getRestorableValue(node, this, context),
				() -> setFieldValueDirect(field, node, eventSource, value, context, actionType, true, rateUndoSupport, topLevelEntry), eventSource);
			return;
		}
		setFieldValueDirect(field, node, eventSource, value, context, actionType, false, getUndoableEditSupport(), topLevelEntry);
	}

	private void setFieldValueDirect(Field field, Node node, Object eventSource, Object value, FieldContext context,
		int actionType, boolean changedOnlyUndo, EditSupport undoSupport, boolean topLevelEntry) throws FieldParseException {
		if (value instanceof CostRate.LegacyRateReplay replay) {
			if (!isEvent(actionType) || isUndo(actionType) || node == null || FieldContext.isParseOnly(context))
				throw new FieldParseException(com.microproject.i18n.Messages.getString("ResourceType.rateHistoryChanged"));
			try { replay.apply(node.getImpl(), field.getId()); }
			catch (IllegalStateException stale) { throw new FieldParseException(stale.getMessage()); }
			markRateRepairOwnerDirty(node.getImpl(), context);
			field.fireEvent(node.getImpl(), eventSource, context);
			return;
		}
		if (value instanceof ResourceCalendarState.Replay replay) {
			if (!isEvent(actionType) || isUndo(actionType) || FieldContext.isParseOnly(context)
					|| node == null || !(node.getImpl() instanceof ResourceImpl resource))
				throw new FieldParseException(com.microproject.i18n.Messages.getString("Message.resourceHistoryOwnerChanged"));
			replay.apply(resource, plain -> field.restoreValue(resource, eventSource, plain, context));
			return;
		}
		// A constraint's type and date are one authored value. Scalar replay could
		// generate today's date when a dateless constraint had cleared the old date.
		// Reuse the same typed history edit as the dialog and Gantt constraint routes.
		if (isUndo(actionType) && undoSupport != null
				&& node != null && node.getImpl() instanceof com.microproject.model.task.Task task
				&& TaskConstraintEdit.isConstraintField(field.getId()) && !FieldContext.isParseOnly(context)) {
			var before = TaskConstraintEdit.State.capture(task);
			field.setValue(node, this, eventSource, value, context);
			TaskConstraintEdit.postIfChanged(undoSupport, task, before, eventSource);
			return;
		}
		// A Finish edit can change the schedule of other tasks and the rule for the next edit.
		// Capture the result after Field has published the update and the scheduler has run.
		if (isUndo(actionType) && getUndoableEditSupport() != null
				&& node != null && node.getImpl() instanceof NormalTask task && !task.isWbsParent()
				&& TaskSheetScheduleWorkflow.FINISH_FIELD_ID.equals(field.getId())
				&& FieldContext.isTaskSheetUpdate(context) && !FieldContext.isParseOnly(context)
				&& task.getProject() != null && task.getProject().getTasks().contains(task)) {
			Project project = task.getProject();
			ProjectTaskSnapshot before = ProjectTaskSnapshot.capture(project);
			var beforeStates = ProjectTaskSnapshot.captureCalculationStates(project);
			field.setValue(node, this, eventSource, value, context);
			ScheduleEdit.postExactProjectSnapshotEdit(project, before, beforeStates,
				ProjectTaskSnapshot.captureCalculationStates(project), eventSource, java.util.List.of(task));
			return;
		}
		if (node != null && node.getImpl() instanceof NormalTask task && COMPLETE_FIELD_ID.equals(field.getId())
				&& value instanceof Boolean complete && !FieldContext.isParseOnly(context)) {
			// #2439: Complete is a shortcut for 100% complete. Choosing the state the task already has
			// changes nothing and records no history. Clearing it would have to discard recorded actuals,
			// so it is refused with the way to change progress explicitly.
			if (complete.booleanValue() == task.isComplete())
				return;
			if (!complete.booleanValue())
				throw new FieldParseException(com.microproject.i18n.Messages.getString("Message.clearCompleteNeedsProgress"));
			Project project = task.getProject();
			if (isUndo(actionType) && getUndoableEditSupport() != null && project != null
					&& project.getTasks().contains(task)) {
				// Undo restores the planned and actual values of every task and assignment the change touched.
				ProjectTaskSnapshot before = ProjectTaskSnapshot.capture(project);
				var beforeStates = ProjectTaskSnapshot.captureCalculationStates(project);
				field.setValue(node, this, eventSource, value, context);
				ScheduleEdit.postExactProjectSnapshotEdit(project, before, beforeStates,
					ProjectTaskSnapshot.captureCalculationStates(project), eventSource);
				return;
			}
		}
		if (isUndo(actionType) && getUndoableEditSupport() != null
				&& node != null && node.getImpl() instanceof NormalTask task
				&& TaskSheetScheduleWorkflow.PERCENT_COMPLETE_FIELD_ID.equals(field.getId())
				&& FieldContext.isTaskSheetUpdate(context) && !FieldContext.isParseOnly(context)
				&& com.microproject.model.task.TaskProgressService.usesAuthoredPercent(task)) {
			Project project = task.getOwningProject();
			var tasks = java.util.List.of(task);
			var before = com.microproject.model.task.TaskProgressHistory.capture(project, tasks);
			field.setValue(node, this, eventSource, value, context);
			var after = com.microproject.model.task.TaskProgressHistory.capture(project, tasks);
			ScheduleEdit.postAuthoredProgressEdit(project,
				com.microproject.model.task.TaskProgressHistory.change(before, after), tasks);
			return;
		}
		// Direct time-phased actual work derives task dates, assignments and remaining work.
		// Preserve the exact ordinary owner, and do not retain the usage sheet's mutable interval.
		NormalTask actualOwner = topLevelEntry ? ordinaryActualWorkOwner(field, node, context, actionType) : null;
		if (isAggregateActualWork(field, node, context) && !FieldContext.isParseOnly(context)
				&& (actualOwner == null || field.isReadOnly(node, this, context)))
			throw new FieldParseException(com.microproject.i18n.Messages.getString("Message.aggregateActualWorkUnsupported"));
		if (context != null && context.getEarlierActualWorkConsent() != null && actualOwner == null)
			throw new FieldParseException(com.microproject.i18n.Messages.getString("Message.earlierActualWorkUnsupported"));
		if (actualOwner != null) {
			NormalTask owner = actualOwner;
			Object target = node.getImpl();
			Project project = owner.getProject();
			FieldContext fixed = fixedActualWorkContext(context);
			long current = target instanceof Assignment assignment ? assignment.getActualWork(fixed) : owner.getActualWork(fixed);
			if (field.matchesDurationMillis(target, value, fixed,
					com.microproject.datatype.Duration.millis(current))) return;
			long periodStart = fixed.getStart(), periodEnd = fixed.getEnd();
			var before = com.microproject.model.task.TaskProgressHistory.captureActualWork(project,
				java.util.List.of(owner), periodStart, periodEnd);
			var earlier = fixed.getEarlierActualWorkConsent();
			long plannedWork = earlier == null ? 0L : ((Assignment) target).getWork(null);
			long projectStart = project.getStart();
			Runnable record = () -> {
				if (earlier != null) {
					Assignment assignment = (Assignment) target;
					long accepted = earlier.workMillis();
					if (assignment.getActualWork(fixed) != accepted || assignment.getActualWork(null) != accepted
							|| assignment.getWork(null) != plannedWork || assignment.getRemainingWork(null) != plannedWork - accepted
							|| owner.getWork(null) != plannedWork || owner.getRemainingWork(null) != plannedWork - accepted
							|| owner.getStart() != earlier.start() || owner.getActualStart() != earlier.start()
							|| assignment.getStart() != earlier.start() || project.getStart() != projectStart)
						throw new Assignment.EarlierActualWorkRejection();
				}
				var after = com.microproject.model.task.TaskProgressHistory.captureActualWork(project,
					java.util.List.of(owner), periodStart, periodEnd);
				ScheduleEdit.postAuthoredProgressEdit(project,
					com.microproject.model.task.TaskProgressHistory.change(before, after), java.util.List.of(owner),
					() -> com.microproject.i18n.Messages.getString("Field.actualWork"));
			};
			if (!project.afterCurrentScheduleSettlement(record))
				throw new IllegalStateException("Actual work history requires its owner command");
			try { field.setValue(node, this, eventSource, value, fixed); }
			finally { fixed.setEarlierActualWorkConsent(null); }
			return;
		}
		if (isUndo(actionType) && getUndoableEditSupport() != null && !FieldContext.isParseOnly(context)
				&& ScheduleEdit.needsTaskSnapshot(field.getId())
				&& node != null && node.getImpl() instanceof NormalTask task
				&& task.getProject() != null && task.getProject().getTasks().contains(task)) {
			Project project = task.getProject();
			var entry = ScheduleEdit.beginTaskEntry(project, java.util.List.of(task));
			field.setValue(node, this, eventSource, value, context);
			entry.post(project, eventSource);
			return;
		}
		// Resource entry history is identity-owned by assignment edits and allocation snapshots.
		// Replaying historical display text after a rename or ambiguous lookup is unsafe.
		if (isUndo(actionType) && undoSupport != null && !FieldContext.isParseOnly(context)
				&& ("Field.resourceInitials".equals(field.getId()) || "Field.resourceNames".equals(field.getId()))
				&& node != null && node.getImpl() instanceof NormalTask task && task.getProject() != null
				&& task.getProject().getUndoController() == getUndoController()) {
			field.setValue(node, this, eventSource, value, context);
			return;
		}
		Object oldValue=field.getRestorableValue(node,this,context);
		ResourceImpl calendarUser = isUndo(actionType) && node.getImpl() instanceof ResourceImpl resource ? resource : null;
		ResourceCalendarState calendarBefore = calendarUser == null ? null : ResourceCalendarState.capture(calendarUser);
		// A rename fills blank initials without an edit of its own (#3368).
		ResourceImpl renamed = isUndo(actionType) && "Field.name".equals(field.getId())
			&& node.getImpl() instanceof ResourceImpl resource ? resource : null;
		String initialsBefore = renamed == null ? null : renamed.getInitials();
		var legacyRateRepair = isUndo(actionType) && !FieldContext.isParseOnly(context)
			? CostRate.captureLegacyRepair(node.getImpl(), field.getId()) : null;

		if (value == null && !isUndo(actionType))
			// #2442: Undo/Redo puts back a value that was not set; an ordinary entry cannot.
			field.restoreValue(node.getImpl(), eventSource, null, context);
		else
			field.setValue(node, this,eventSource, value, context);

		// Field notifications are handled by the field implementation.

		// Recorded before the name, so Undo renames first and then takes the initials back.
		if (renamed != null && (initialsBefore == null || initialsBefore.isEmpty())
				&& !java.util.Objects.equals(initialsBefore, renamed.getInitials()))
			postEdit(ModelFieldEdit.create(this, com.microproject.configuration.Configuration.getFieldFromId("Field.initials"),
				node, eventSource, renamed.getInitials(), initialsBefore, context, null));

		//Undo
		if (isUndo(actionType)) {
			if (!changedOnlyUndo || !java.util.Objects.deepEquals(oldValue, field.getRestorableValue(node, this, context))) {
				var repair = legacyRateRepair == null ? null : legacyRateRepair.completed();
				Object newValue = field.hasDynamicSelect() ? field.getRestorableValue(node, this, context) : value;
				if (calendarUser != null) {
					ResourceCalendarState calendarAfter = ResourceCalendarState.capture(calendarUser);
					oldValue = calendarBefore.undoValue(oldValue, calendarAfter);
					newValue = calendarAfter.redoValue(newValue, calendarBefore);
				}
				var edit = ModelFieldEdit.create(this,field,node,eventSource,newValue,oldValue,context,repair);
				if (repair != null && undoSupport != null) {
					markRateRepairOwnerDirty(node.getImpl(), context);
					undoSupport.postEdit(edit);
				}
				else postEdit(edit);
			}
		}

	}

	private static void markRateRepairOwnerDirty(Object object, FieldContext context) {
		if (context != null && context.isNoDirty()) return;
		ResourceImpl resource = object instanceof ResourceImpl direct ? direct
			: object instanceof CostRate row ? row.owningResource() : null;
		if (resource != null) {
			resource.setDirty(true);
			if (resource.getResourcePool() != null) resource.getResourcePool().setGroupDirty(true);
		}
	}

	public Node replaceImplAndSetFieldValue(Node node, LinkedList<Node> previous, Field field, Object eventSource, Object value,FieldContext context,int actionType) throws FieldParseException {
		return materializeAndSetFieldValue(node, previous, field, eventSource, value, context, actionType).node();
	}

	@Override
	public RowMaterialization materializeAndSetFieldValue(Node node, LinkedList<Node> previous, Field field,
			Object eventSource, Object value, FieldContext context, int actionType) throws FieldParseException {
		if (hasRetiredResourceHistory(actionType))
			throw new FieldParseException(com.microproject.i18n.Messages.getString("Message.sharedResourceEditUnavailable"));
		//the line following a subproject is connected to the main project
		if (previous!=null&&previous.size()>0){
			Node p=previous.getFirst();
			if (p!=null&&p.isInSubproject()&&node.getSubprojectLevel()<p.getSubprojectLevel()){
				while (node.getSubprojectLevel()<p.getSubprojectLevel()) p=(Node)p.getParent();
				LinkedList<Node> newPrevious=new LinkedList<>();
				newPrevious.add(p);
				Node vn,pvn;
				for (Node previousNode : previous) {
					vn=previousNode;
					pvn=(Node)vn.getParent();
					while(pvn!=null&&pvn!=p) pvn=(Node)pvn.getParent();
					if (pvn!=p) newPrevious.add(vn);
				}
				Object parentImpl = p.getImpl();
				NodeModelDataFactory factory = getFactory(parentImpl);
				Object created = factory.createUnvalidatedObject(this, parentImpl);
				return new RowMaterialization(replaceImplAndSetFieldValue(node, newPrevious, created, field,
					eventSource, value, context, actionType), created);

			}

		}

		Node parent=(Node)node.getParent();
		Object parentImpl = (parent==getHierarchy().getRoot())?null:parent.getImpl();
		NodeModelDataFactory factory = getFactory(parentImpl);
		Object created = factory.createUnvalidatedObject(this, parentImpl);
		return new RowMaterialization(replaceImplAndSetFieldValue(node, previous, created, field,
			eventSource, value, context, actionType), created);
	}

	private NodeModelDataFactory getFactory(Object parentImpl) {
		if (parentImpl == null)
			return dataFactory;
		else
			return dataFactory.getFactoryToUseForChildOfParent(parentImpl);
	}

	private void beginUndoUpdate(int actionType) {
		if (undoController!=null&&isUndo(actionType)){
			undoController.getEditSupport().beginUpdate();
		}
	}

	private void endUndoUpdate(int actionType) {
		if (undoController!=null&&isUndo(actionType)){
			undoController.getEditSupport().endUpdate();
		}
	}

	/** Drops nodes whose data factory refuses removal, and tells the user once. */
	private void refuseProtectedRemovals(List<Node> roots) {
		if (dataFactory == null)
			return;
		String refusal = null;
		for (java.util.Iterator<Node> i = roots.iterator(); i.hasNext();) {
			Node node = i.next();
			if (node.isVoid() || node.getImpl() instanceof Assignment)
				continue;
			String reason = dataFactory.removalRefusal(node.getImpl());
			if (reason != null) {
				refusal = reason;
				i.remove();
			}
		}
		if (refusal != null)
			com.microproject.util.Alert.error(refusal);
	}

	private List<Node> collectRemovalRoots(List<Node> nodes, boolean filterAssignments) {
		List<Node> roots = new ArrayList<>(nodes == null ? 0 : nodes.size());
		HierarchyUtils.extractParents(nodes, roots);
		if (filterAssignments)
			roots.removeIf(node -> node.getImpl() instanceof Assignment);
		return roots;
	}

	/** Immutable placement and subproject state captured before a deletion. */
	public static final class RemovalSnapshot {
		private final List<Entry> entries;
		private final List<SubprojectState> subprojects;

		private RemovalSnapshot(List<Entry> entries, List<SubprojectState> subprojects) {
			this.entries = java.util.Collections.unmodifiableList(entries);
			this.subprojects = java.util.Collections.unmodifiableList(subprojects);
		}

		static RemovalSnapshot capture(List<? extends Node> roots) {
			List<Entry> entries = new ArrayList<Entry>(roots.size());
			List<SubprojectState> subprojects = new ArrayList<SubprojectState>();
			for (Node node : roots) {
				Node parent = (Node) node.getParent();
				entries.add(new Entry(parent, node, parent.getIndex(node)));
				collectSubprojects(node, subprojects);
			}
			return new RemovalSnapshot(entries, subprojects);
		}

		private static void collectSubprojects(Node node, List<SubprojectState> subprojects) {
			Object implementation = node.getImpl();
			if (SubProj.isSubprojectReference(implementation)) {
				SubProj subproject = (SubProj) implementation;
				subprojects.add(new SubprojectState(node, subproject.getSubproject()));
			}
			for (Iterator<TreeNode> i = node.childrenIterator(); i.hasNext();)
				collectSubprojects((Node) i.next(), subprojects);
		}

		public List<Entry> getEntries() {
			return entries;
		}

		public List<SubprojectState> getSubprojects() {
			return subprojects;
		}

		public List<Node> getNodes() {
			List<Node> nodes = new ArrayList<>(entries.size());
			for (Entry entry : entries)
				nodes.add(entry.getNode());
			return nodes;
		}

		public static final class Entry {
			private final Node parent;
			private final Node node;
			private final int position;

			private Entry(Node parent, Node node, int position) {
				this.parent = parent;
				this.node = node;
				this.position = position;
			}

			public Node getParent() { return parent; }
			public Node getNode() { return node; }
			public int getPosition() { return position; }
		}

		public static final class SubprojectState {
			private final Node node;
			private final Project project;
			private long restoreGeneration;

			private SubprojectState(Node node, Project project) {
				this.node = node;
				this.project = project;
			}

			public Node getNode() { return node; }
			public Project getProject() { return project; }

			public synchronized void cancelRestore() {
				restoreGeneration++;
			}

			public void restoreAfterClose(Project parentProject) {
				if (project == null || parentProject == null)
					return;
				final long generation;
				synchronized (this) {
					generation = ++restoreGeneration;
				}
				ProjectFactory.getInstance().runAfterProjectClosed(project.getUniqueId(), () -> {
					synchronized (SubprojectState.this) {
						if (generation != restoreGeneration)
							return;
					}
					if (ProjectFactory.getInstance().findFromId(project.getUniqueId()) == null) {
						project.initializeProject();
						ProjectFactory.getInstance().addProject(project, false, false);
					}
					ProjectFactory.getInstance().openSubproject(parentProject, node, false);
				});
			}
		}
	}

	private void rebuildSearchIndex() {
		searchIndex = new IdentityHashMap<>();
		for (Iterator<Node> i = iterator(); i.hasNext();) {
			registerNodeSubtree(i.next());
		}
	}

	private void registerNodes(Collection<? extends Node> nodes) {
		for (Node node : nodes) {
			registerNodeSubtree(node);
		}
	}

	private void registerNodeSubtree(Node node) {
		registerNodeSubtree(node, searchIndex);
	}

	private static void registerNodeSubtree(Node node, Map<Object, Node> index) {
		if (node == null)
			return;
		index.put(node.getImpl(), node);
		for (Iterator<TreeNode> i = node.childrenIterator(); i.hasNext();) {
			registerNodeSubtree((Node)i.next(), index);
		}
	}

	private void unregisterNodes(Collection<? extends Node> nodes) {
		for (Node node : nodes) {
			unregisterNodeSubtree(node);
		}
	}

	private void unregisterNodeSubtree(Node node) {
		if (node == null)
			return;
		searchIndex.remove(node.getImpl());
		for (Iterator<TreeNode> i = node.childrenIterator(); i.hasNext();) {
			unregisterNodeSubtree((Node)i.next());
		}
	}

	private void rebuildCopiedDependencies(Map<Object, Object> implMap, Set<Dependency> predecessors, Set<Dependency> successors,
			boolean keepExternalLinks) {
		//rebuild dependencies; a plain copy duplicates only the links among the copied tasks, as Microsoft Project does
		if (keepExternalLinks && Environment.isKeepExternalLinks()){
			rebuildCopiedDependenciesWithExternalLinks(implMap, predecessors, successors);
		}else{
			rebuildCopiedDependenciesWithinProject(implMap, predecessors, successors);
		}
	}

	private void rebuildCopiedDependenciesWithExternalLinks(Map<Object, Object> implMap, Set<Dependency> predecessors,
			Set<Dependency> successors) {
		for (Dependency dependency : successors) {
			Dependency copy = recreateDependencyLink(dependency, implMap);
			predecessors.remove(copy);
		}
		for (Dependency dependency : predecessors) {
			recreateDependencyLink(dependency, implMap);
		}
	}

	private void rebuildCopiedDependenciesWithinProject(Map<Object, Object> implMap, Set<Dependency> predecessors,
			Set<Dependency> successors) {
		for (Dependency dependency : predecessors) {
			if (successors.contains(dependency)){
				Task predecessor=(Task)implMap.get(dependency.getPredecessor());
				Task successor=(Task)implMap.get(dependency.getSuccessor());
				if (predecessor!=null&&successor!=null){
					createAndAttachDependency(predecessor, successor, dependency);
				}
			}
		}
	}

	private Dependency recreateDependencyLink(Dependency dependency, Map<Object, Object> implMap) {
		TaskLinkReference pt=(TaskLinkReference)dependency.getPredecessor();
		TaskLinkReference st=(TaskLinkReference)dependency.getSuccessor();

		TaskLinkReference predecessor=(TaskLinkReference)implMap.get(pt);
		TaskLinkReference successor=(TaskLinkReference)implMap.get(st);

		if (predecessor==null) predecessor=new TaskLinkReferenceImpl(pt.getUniqueId(),pt.getProject());
		if (successor==null) successor=new TaskLinkReferenceImpl(st.getUniqueId(),st.getProject());
		return createAndAttachDependency(predecessor, successor, dependency);
	}

	private Dependency createAndAttachDependency(HasDependencies predecessor, HasDependencies successor,
			Dependency dependency) {
		Dependency d=Dependency.getInstance(predecessor, successor, dependency.getDependencyKind(), dependency.getLag());
		d.setDirty(true);
		predecessor.getDependencyList(false).add(d);
		successor.getDependencyList(true).add(d);
		return d;
	}

	public Node replaceImplAndSetFieldValue(Node node, LinkedList<Node> previous, Object newImpl, Field field, Object eventSource, Object value,FieldContext context,int actionType) throws FieldParseException {
		if (hasRetiredResourceHistory(actionType))
			throw new FieldParseException(com.microproject.i18n.Messages.getString("Message.sharedResourceEditUnavailable"));
		List<NodeImplChangeAndValueSetEdit.Position> previousPosition = repositionPreviousNodes(node, previous, actionType);

		Node parent=(Node)node.getParent();

		Object parentImpl = (parent==getHierarchy().getRoot())?null:parent.getImpl();
		NodeModelDataFactory factory = getFactory(parentImpl);
		factory.addUnvalidatedObject(newImpl,this, parentImpl);
		Object oldImpl=node.getImpl();
		unregisterNodeSubtree(node);
		node.setImpl(newImpl);
		registerNodeSubtree(node);
		try {
			field.setValue(node, this,null, value, context); // will throw if error
		} catch (FieldParseException e) {
			unregisterNodeSubtree(node);
			node.setImpl(oldImpl);
			registerNodeSubtree(node);
			factory.rollbackUnvalidated(this, newImpl); // in some cases, such as ValueObjectForInterval, some cleanup is needed
			throw e;
		}
		// if no exception was thrown, then validate the object and hook it into model
		factory.validateObject(newImpl, this, eventSource, null,true);

		hierarchy.renumber();

		hierarchy.checkEndVoidNodes(actionType^NodeModel.EVENT);
		fireNodeReplaced(node);

		//Undo
		if (isUndo(actionType)) postEdit(new NodeImplChangeAndValueSetEdit(this,node,previous,previousPosition,oldImpl,field,value,context,eventSource));
		return node;
	}
	public Node replaceImpl(Node node,Object newImpl, Object eventSource,int actionType){
		requireResourceHistory(actionType);
		Node parent = getParent(node);
		Object parentImpl = (parent==getHierarchy().getRoot())?null:parent.getImpl();
		NodeModelDataFactory factory = getFactory(parentImpl);

		factory.addUnvalidatedObject(newImpl,this, parentImpl);
		Object oldImpl=node.getImpl();
		unregisterNodeSubtree(node);
		node.setImpl(newImpl);
		factory.validateObject(newImpl, this, eventSource,null,false);
		registerNodeSubtree(node);

		hierarchy.renumber();

		fireNodeReplaced(node);

		hierarchy.checkEndVoidNodes(actionType);
		//Undo
		if (isUndo(actionType)) postEdit(new NodeImplChangeEdit(this,node,oldImpl,eventSource));
		return node;
	}


	public NodeModelDataFactory getDataFactory() {
		return dataFactory;
	}

	private void fireNodeReplaced(Node node) {
		getHierarchy().fireUpdate(new Node[]{node});
	}

	private List<NodeImplChangeAndValueSetEdit.Position> repositionPreviousNodes(Node node, LinkedList<Node> previous, int actionType) {
		if (previous == null)
			return null;
		return ProjectMutationState.coordinated(() -> {
			LinkedList<Node> p=new LinkedList<>(previous);
			Node sibling=p.removeFirst();
			Node parent=(Node)sibling.getParent();
			p.add(node);
			List<NodeImplChangeAndValueSetEdit.Position> previousPosition = null;
			if (getUndoableEditSupport()!=null&isUndo(actionType)){
				previousPosition=new ArrayList<>(p.size());
				for (Node n : p) {
					previousPosition.add(new NodeImplChangeAndValueSetEdit.Position((Node)n.getParent(),n,n.getParent().getIndex(n)));
				}
			}
			remove(p, NodeModel.SILENT);
			add(parent,p,parent.getIndex(sibling)+1,NodeModel.SILENT);
			return previousPosition;
		});
	}
	/**
	 * @param dataFactory The dataFactory to set.
	 */
	public void setDataFactory(NodeModelDataFactory dataFactory) {
		this.dataFactory = dataFactory;
	}

	public List<Node> getChildren(Node parent){
		return getHierarchy().getChildren(parent);
	}
	public Node getParent(Node child){
		return getHierarchy().getParent(child);
	}

    public Document getDocument() {
        return null;
    }

    public static boolean isEvent(int actionType){
    	return (actionType&NodeModel.EVENT)==NodeModel.EVENT;
    }
    public static boolean isUndo(int actionType){
    	return (actionType&NodeModel.UNDO)==NodeModel.UNDO;
    }


    protected UndoController undoController;



	public UndoController getUndoController() {
		return undoController;
	}

	public void setUndoController(UndoController undoController) {
		this.undoController = undoController;
	}

	public EditSupport getUndoableEditSupport() {
		if (undoController==null) return null;
		return undoController.getEditSupport();
	}

	public void postEdit(UndoableEdit edit){
		if (getUndoableEditSupport()!=null){
			getUndoableEditSupport().postEdit(edit);
		}

	}

	public boolean confirmRemove(List<Node> nodes) {
		return true;
	}


	protected boolean local,master=true;

	public boolean isLocal() {
		return local;
	}

	public void setLocal(boolean local) {
		this.local = local;
	}

	public boolean isMaster() {
		return master;
	}

	public void setMaster(boolean master) {
		this.master = master;
	}




}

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
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Set;

import javax.swing.event.TreeModelListener;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeNode;

import com.microproject.association.AssociationList;
import com.microproject.association.Association;
import com.microproject.configuration.Settings;
import com.microproject.node.LazyParent;
import com.microproject.node.Node;
import com.microproject.node.NodeBridge;
import com.microproject.node.NodeFactory;
import com.microproject.node.model.NodeModel;
import com.microproject.node.model.NodeModelUtil;
import com.microproject.schedule.Schedule;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.key.HasKey;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.model.task.Project;
import com.microproject.model.task.SubProj;
import com.microproject.model.task.Task;
import com.microproject.model.task.TaskLinkReference;
import com.microproject.model.task.TaskSnapshot;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.undo.NodeIndentEdit;
import com.microproject.undo.NodeUndoInfo;
import com.microproject.util.Alert;
import com.microproject.util.Environment;
import com.microproject.util.ListenerRegistry;

/**
 * A map that holds the parent-children relationship.  Also implements TreeModel so it can be used to generate
 * trees, such as in outline cells or popup trees.
 */
public class MutableNodeHierarchy extends AbstractMutableNodeHierarchy{
    public static int DEFAULT_NB_END_VOID_NODES=50;
    public static int DEFAULT_NB_MULTIPROJECT_END_VOID_NODES=1;

    private final Node root=NodeFactory.getInstance().createRootNode();
    /** True only after a full renumber or suffix append over a known-sequential prefix. */
    private boolean numberingKnownSequential;



    protected int nbEndVoidNodes = DEFAULT_NB_END_VOID_NODES;
    protected int nbMultiprojectEndVoidNodes = DEFAULT_NB_MULTIPROJECT_END_VOID_NODES;
    public MutableNodeHierarchy() {
    }

    @Override
    public void renumber() {
		super.renumber();
		numberingKnownSequential = true;
    }


    public static boolean isEvent(int actionType){
    	return (actionType&NodeModel.EVENT)==NodeModel.EVENT;
    }
    public static boolean isUndo(int actionType){
    	return (actionType&NodeModel.UNDO)==NodeModel.UNDO;
    }

    private void setSubprojectLevel(Node node,int level){
    	node.setSubprojectLevel(level);
    	int subprojectLevel=getChildrenSubprojectLevel(node);
            for (Enumeration<?> e=node.children();e.hasMoreElements();){
    		Node child=(Node)e.nextElement();
    		setSubprojectLevel(child, subprojectLevel);
    	}

    }

    private int getChildrenSubprojectLevel(Node parent){
    	if (parent==null||parent.isRoot()) return 0;
    	if (NodeModelUtil.nodeIsSubproject(parent))
    		return parent.getSubprojectLevel()+1;
    	else
    		return parent.getSubprojectLevel();
    }

    public void add(Node parent,List<Node> children,int position,int actionType){
        ProjectMutationState.coordinated(() -> addCoordinated(parent, children, position, actionType));
    }

    private void addCoordinated(Node parent,List<Node> children,int position,int actionType){
    	Node p=(parent==null)?root:parent;
		if (children.size()==0) return;
		int childCount=p.getChildCount();
		boolean append = position == -1 || position == childCount;
		boolean appendedDetachedLeaves = append && children.stream().allMatch(node ->
			node.getParent() == null && node.getChildCount() == 0);
		boolean appendedNumberedLeaves = appendedDetachedLeaves && children.stream().allMatch(Node::hasNumber);
		boolean appendedUnnumberedLeaves = appendedDetachedLeaves && children.stream().noneMatch(Node::hasNumber);
		boolean useSuffixRenumber = appendedNumberedLeaves && numberingKnownSequential;
		int precedingNumber = useSuffixRenumber ? lastNumberBeforeAppend(p) : 0;
		Map<Object, Object[]> previousParentChildren = new java.util.IdentityHashMap<>();
		if (isEvent(actionType)) for (Node child : children) {
			Node previousParent = getParent(child);
			if (previousParent != null) previousParentChildren.put(previousParent.getImpl(), getChildren(previousParent).toArray());
		}

    	int subprojectLevel=getChildrenSubprojectLevel(parent);

    	if (position>childCount){
    		NodeFactory nodeFactory=NodeFactory.getInstance();
    		for (int i=childCount;i<position;i++){
    			Node node=nodeFactory.createVoidNode();
    			setSubprojectLevel(node,subprojectLevel);
    			p.add(node);
    		}
    	}

    	int j=position;
        for (Node node : children){
			setSubprojectLevel(node,subprojectLevel);
    		if (position==-1) p.add(node);
			else p.insert(node,j++);
       	}
        if (isEvent(actionType)) {
            if (useSuffixRenumber) renumberFromSuffix(children.get(0), precedingNumber);
            else if (!appendedUnnumberedLeaves) renumber();
            fireNodesInserted(this, addDescendants(children/*trees*/), null, actionType, previousParentChildren);
        } else {
            // LOAD/SILENT additions can leave arbitrary IDs in the prefix. The next
            // event append must use the legacy full renumber until validity is restored.
            numberingKnownSequential = false;
        }
    }

	/** Finds the last numbered node before children appended to {@code parent}. */
	private int lastNumberBeforeAppend(Node parent) {
		Node current = parent.getChildCount() == 0 ? parent : (Node) parent.getChildAt(parent.getChildCount() - 1);
		while (current.getChildCount() > 0)
			current = (Node) current.getChildAt(current.getChildCount() - 1);
		while (current != null && current != root) {
			if (current.hasNumber()) return Math.toIntExact(((HasKey) current.getImpl()).getId());
			current = previousPreorderNode(current);
		}
		return 0;
	}

	private Node previousPreorderNode(Node current) {
		Node previousSibling = (Node) current.getPreviousSibling();
		if (previousSibling == null) return (Node) current.getParent();
		while (previousSibling.getChildCount() > 0)
			previousSibling = (Node) previousSibling.getChildAt(previousSibling.getChildCount() - 1);
		return previousSibling;
	}

	/** Reassigns IDs only from an appended leaf batch through the remaining outline suffix. */
	private void renumberFromSuffix(Node first, int precedingNumber) {
		int[] number = { precedingNumber };
		Node branch = first;
		while (branch != null && branch != root) {
			visitAll(branch, object -> {
				Node node = (Node) object;
				if (node.hasNumber()) ((HasKey) node.getImpl()).setId(++number[0]);
			});
			Node current = branch;
			while (current != null && current != root) {
				Node nextSibling = (Node) current.getNextSibling();
				if (nextSibling != null) {
					branch = nextSibling;
					break;
				}
				current = (Node) current.getParent();
			}
			if (current == null || current == root) branch = null;
		}
	}

    /** Compensation record for one paste: everything attached or registered before a failure can be undone. */
    private static final class PasteJournal {
    	/** An item and the document it was registered in (a subproject for tasks pasted under one). */
    	record Registration(Object item, Object owner) { }
    	final ArrayList<Node> attached = new ArrayList<>();
    	final ArrayList<Registration> registered = new ArrayList<>();
    	Node attachedTo;
    	int transactionId;
    	boolean transactionOpen;
    	/** Set once the model mutation is complete; listener failures after this point are not rolled back. */
    	boolean committed;
    }

    /**
     * Pastes the roots as one batch. If any step fails before the batch commits, the hierarchy,
     * registered tasks and multiple-transaction bracket are restored before the failure is rethrown,
     * so a rejected paste leaves neither a partial subtree nor an unbalanced transaction. Failures in
     * insertion listeners, after the batch committed and was announced, are rethrown without rollback
     * so views never keep rows for nodes that were silently detached.
     */
    public void paste(Node parent,List<Node> children,int position,NodeModel model,int actionType,java.util.function.Function<List<Node>, Runnable> prepareCommit){
        ProjectMutationState.coordinated(() -> pasteCoordinated(parent, children, position, model, actionType, prepareCommit));
    }

    private void pasteCoordinated(Node parent,List<Node> children,int position,NodeModel model,int actionType,java.util.function.Function<List<Node>, Runnable> prepareCommit){
    	java.util.Objects.requireNonNull(children, "children");
    	for (Node child : children) java.util.Objects.requireNonNull(child, "pasted node");
    	PasteJournal journal = new PasteJournal();
    	try {
        pasteBatch(parent, children, position, model, actionType, journal, prepareCommit);
    	} catch (RuntimeException | Error failure) {
    		if (!journal.committed) rollbackPaste(journal, model, failure);
    		throw failure;
    	}
    }

    private void rollbackPaste(PasteJournal journal, NodeModel model, Throwable failure) {
    	for (int i = journal.registered.size() - 1; i >= 0; i--) {
    		PasteJournal.Registration registration = journal.registered.get(i);
    		try {
    			// Only items that actually reached their document are removed, so no unmatched delete event is fired.
    			if (registration.owner() instanceof Project project && project.getTaskList().contains(registration.item()))
    				project.remove(registration.item(), model, false, false, true);
    			else if (registration.owner() instanceof ResourcePool pool && pool.getResourceList().contains(registration.item()))
    				pool.remove(registration.item(), model, false, false, true);
    		} catch (RuntimeException | Error compensationFailure) {
    			failure.addSuppressed(compensationFailure);
    		}
    	}
    	for (int i = journal.attached.size() - 1; i >= 0; i--) {
    		try {
    			journal.attached.get(i).removeFromParent();
    		} catch (RuntimeException | Error compensationFailure) {
    			failure.addSuppressed(compensationFailure);
    		}
    	}
    	if (journal.transactionOpen) {
    		try {
    			model.getDocument().fireMultipleTransaction(journal.transactionId, false);
    		} catch (RuntimeException | Error compensationFailure) {
    			failure.addSuppressed(compensationFailure);
    		}
    		journal.transactionOpen = false;
    	}
    }

    private void pasteBatch(Node parent,List<Node> children,int position,NodeModel model,int actionType,PasteJournal journal,java.util.function.Function<List<Node>, Runnable> prepareCommit){
    	Node p=(parent==null)?root:parent;
    	journal.attachedTo = p;

	Object dataFactory = model.getDataFactory();
	Project project = dataFactory instanceof Project projectFactory ? projectFactory : null;
	ResourcePool resourcePool = dataFactory instanceof ResourcePool poolFactory ? poolFactory : null;

        List<Node> accepted = new ArrayList<>();
        for (Node node : children) {
            Object impl = node.getImpl();
            if (node.isVoid() || (project != null && (impl instanceof Task || impl instanceof SubProj))
                    || (resourcePool != null && impl instanceof Resource)) accepted.add(node);
        }
        if (accepted.isEmpty()) return;
    	int subprojectLevel=getChildrenSubprojectLevel(parent);
		int childCount=p.getChildCount();
    	if (position>childCount){
    		NodeFactory nodeFactory=NodeFactory.getInstance();
    		for (int i=childCount;i<position;i++){
    			Node node=nodeFactory.createVoidNode();
    			setSubprojectLevel(node,subprojectLevel);
    			p.add(node);
    			journal.attached.add(node);
    		}
    	}



        int j = position;
        for (Node node : accepted) {
            setSubprojectLevel(node, subprojectLevel);
            if (position == -1) p.add(node);
            else p.insert(node, j++);
            journal.attached.add(node);
        }
        Node[] descendants = addDescendants(accepted);


		ArrayList<Dependency> dependencies = new ArrayList<>();

    	boolean doTransaction = model.getDocument() != null && descendants.length > 0;
        	int transactionId = 0;
    	if (doTransaction) {
    		transactionId = model.getDocument().fireMultipleTransaction(0,true);
    		journal.transactionId = transactionId;
    		journal.transactionOpen = true;
    	}


		ArrayList<Node> insertedNodes = new ArrayList<>(descendants.length);

    	if (project!=null){
			int resourceCount = project.getResourcePool().getResourceList().size();
			HashMap<Long, Resource> resourceMap = HashMap.newHashMap(resourceCount);
			for (Resource r : project.getResourcePool().getResourceList())
    			resourceMap.put(r.getUniqueId(),r);

    		HashMap<Long, Task> taskMap = null;
    		if (Environment.isKeepExternalLinks()){
				taskMap=HashMap.newHashMap(project.getTaskList().size());
    			for (Task t: project.getTaskList()) //use model instead?
    				taskMap.put(t.getUniqueId(),t);
    		}

    		Project owningProject;
    		if (parent!=null && parent.getImpl() instanceof Task task){
    			if (task.isSubproject()) owningProject=((SubProj)task).getSubproject();
    			else owningProject=task.getOwningProject();
    		}else owningProject=(Project)model.getDataFactory();

        	for (int i=0;i<descendants.length;i++){
        		if (descendants[i].getImpl() instanceof Task task){

        			Node parentSubproject=getParentSubproject((Node)descendants[i].getParent());
        			if (parentSubproject!=null) owningProject=((SubProj)parentSubproject.getImpl()).getSubproject();
        			journal.registered.add(new PasteJournal.Registration(task, owningProject));
        			if (!task.isExternal()) // fixes  subproject bug with external links
        				task.setProjectId(owningProject.getUniqueId()); //useful?
        			owningProject.validateObject(task,model,this,null,false);

					Set<Dependency> depsSet=new HashSet<>();
					AssociationList pdeps = task.getDependencyList(true);
    				if (pdeps!=null&&pdeps.size()>0){
    					if (Environment.isKeepExternalLinks()){
							for (Iterator<Association> k = pdeps.iterator(); k.hasNext();) {
								Dependency d = (Dependency) k.next();
    							if (!(d.getPredecessor() instanceof Task)){
    								TaskLinkReference ref=(TaskLinkReference)d.getPredecessor();
    								Task t=taskMap.get(ref.getUniqueId());
    								if (t==null){
    									k.remove();
    									continue;
    								} else{
    									d.setPredecessor(t);
    									t.getSuccessorList().add(d);
    								}
    							}
    							depsSet.add(d);
    						}
   						}
    				}
					AssociationList sdeps = task.getDependencyList(false);
    				if (sdeps!=null&&sdeps.size()>0){
    					if (Environment.isKeepExternalLinks()){
							for (Iterator<Association> k = sdeps.iterator(); k.hasNext();) {
								Dependency d = (Dependency) k.next();
    							if (!(d.getSuccessor() instanceof Task)){
    								TaskLinkReference ref=(TaskLinkReference)d.getSuccessor();
    								Task t=taskMap.get(ref.getUniqueId());
    								if (t==null){
    									k.remove();
    									continue;
    								} else{
    									d.setSuccessor(t);
    									t.getPredecessorList().add(d);
    								}
    							}
    							depsSet.add(d);
    						}
   						}
    				}
					dependencies.addAll(depsSet);

        			//check assignments, if resource not present change it to unassigned

        			for (int s=0;s<Settings.numBaselines();s++){
        				TaskSnapshot snapshot=(TaskSnapshot)task.getSnapshot(Integer.valueOf(s));
        		        if (snapshot==null) continue;
    			        AssociationList snapshotAssignments=snapshot.getHasAssignments().getAssignments();
    			        if (snapshotAssignments.size()>0){
			            for (ListIterator<Association> a = snapshotAssignments.listIterator(); a.hasNext();) {
			                Assignment assignment = (Assignment) a.next();
    			                Resource resource=assignment.getResource();
            					if (resource==ResourceImpl.getUnassignedInstance()) continue;
            					Resource destResource=resourceMap.get(resource.getUniqueId());
            					if (destResource!=null){
                					if (Snapshottable.CURRENT.equals(s)){
                						if (destResource!=resource){ // use destination resource
                							resource=destResource;
                							assignment.getDetail().setResource(resource);
                						}
                						resource.addAssignment(assignment);
                						NodeUndoInfo undo=new NodeUndoInfo(false);
                						((ResourcePool)assignment.getResource().getDocument()).getObjectEventManager().fireCreateEvent(this,assignment,undo);
                					}
            					}else{
            						assignment.getDetail().setResource(ResourceImpl.getUnassignedInstance());
            					}
    			            }


    			        }
        			}

					project.initializeId(task);
					project.addPastedTask(task);

					insertedNodes.add(descendants[i]);
				} else if (descendants[i].getImpl() instanceof SubProj) {
					insertedNodes.add(descendants[i]);
				}
        	}
    	}else if (resourcePool!=null){
        	for (int i=0;i<descendants.length;i++){
        		if (descendants[i].getImpl() instanceof Resource resource){
                			journal.registered.add(new PasteJournal.Registration(resource, resourcePool));
			model.getDataFactory().validateObject(resource,model,this,null,false);
        			resourcePool.initializeId(resource);
    	    		insertedNodes.add(descendants[i]);
        		}
        	}
    	}

    	 // added april 16 2008 in the hopes it cures the "Calendar value too large for accurate calculations" bug
    	if (project != null)
    		project.getSchedulingAlgorithm().markBoundsAsDirty();

        if (doTransaction) {
        	journal.transactionOpen = false; // the manager decrements depth before notifying, so never close twice
        	model.getDocument().fireMultipleTransaction(transactionId,false);
        }
        Runnable finish = prepareCommit.apply(accepted);
        journal.committed = true;

        // Complete the committed state and queue dependency facts even if a view or
        // Undo observer fails. Surface the first failure only after all steps ran.
        Throwable failure = afterPasteCommit(null, finish);
        if (isEvent(actionType)) {
            failure = afterPasteCommit(failure, this::renumber);
            for (Dependency dependency : dependencies) {
                failure = afterPasteCommit(failure, () -> DependencyService.getInstance().updateSentinels(dependency));
                failure = afterPasteCommit(failure, () -> dependency.fireCreateEvent(this));
            }
            failure = afterPasteCommit(failure, () -> fireNodesInserted(this, insertedNodes.toArray(Node[]::new)));
        } else {
            numberingKnownSequential = false;
        }
        if (failure instanceof RuntimeException runtime) throw runtime;
        if (failure instanceof Error error) throw error;
    }

    private static Throwable afterPasteCommit(Throwable first, Runnable step) {
        try {
            step.run();
        } catch (RuntimeException | Error failure) {
            if (first == null) return failure;
            if (first != failure) first.addSuppressed(failure);
        }
        return first;
    }

    private Node getParentSubproject(Node node){
    	if (node.isRoot()) return null;
    	else if (node.getImpl() instanceof SubProj) return node;
    	else return getParentSubproject((Node)node.getParent());
    }

    public void cleanVoidChildren(){
        ProjectMutationState.coordinated(() -> cleanVoidChildren(root));
    }
    private void cleanVoidChildren(Node node){
	for (Iterator<TreeNode> i=node.childrenIterator();i.hasNext();){
    		Node child=(Node)i.next();
    		if (child.isVoid()) i.remove();
    		else cleanVoidChildren(child);
    	}
    }


//utility
    public static void addDescendants(Node node,List<Node> descendants){
	for (Enumeration<?> e=((NodeBridge)node).preorderEnumeration();e.hasMoreElements();)
    		descendants.add((Node)e.nextElement());
    }
    //nodes are roots of trees
    public static  void addDescendants(List<Node> nodes,List<Node> descendants){
    	for (Iterator<Node> i=nodes.iterator();i.hasNext();)
    		addDescendants(i.next(),descendants);
    }

    //warning: modify nodes list
    private static Node[] addDescendants(List<Node> nodes){
		ArrayList<Node> descendants = new ArrayList<>(nodes.size());
       	for (ListIterator<Node> i=nodes.listIterator();i.hasNext();){
       		Node node=i.next();
       		extractSameProjectBranch(node,descendants);
       	}
		Node[] descendantsArray=descendants.toArray(Node[]::new);
    	return descendantsArray;
    }

    private static void extractSameProjectBranch(Node parent, ArrayList<Node> descendants){
    	descendants.add(parent);
            for (Enumeration<?> e=parent.children();e.hasMoreElements();){
	    		Node current=(Node)e.nextElement();
	    		extractSameProjectBranch(current,descendants);
	    	}
    }



 /**
  * Remove nodes.  This will wrap the call in a multiple transaction if there are many calls so as
  * not to recalculate each time.  In case end void nodes were removed, they will be put back
  *
  */
    public void remove(List<Node> nodes,NodeModel model,int actionType,boolean removeDependencies){
        ProjectMutationState.coordinated(() -> removeCoordinated(nodes, model, actionType, removeDependencies));
    }

    private void removeCoordinated(List<Node> nodes,NodeModel model,int actionType,boolean removeDependencies){
        if (nodes!=null) {

        	boolean doTransaction = model.getDocument() != null && nodes.size() > 0 && isEvent(actionType);
        	int transactionId = 0;
        	if (doTransaction)
        		transactionId = model.getDocument().fireMultipleTransaction(0,true);
			ArrayList<Node> removed = new ArrayList<>(nodes.size());
			for (Node node : nodes) {
				LinkedList<Node> toRemove = new LinkedList<>();
				removeSubTree(node, model, toRemove, actionType, removeDependencies);
				removed.addAll(toRemove);
	        }
            if (isEvent(actionType)) {
                renumber();
                fireNodesRemoved(this, removed.toArray());
            } else numberingKnownSequential = false;
	        if (doTransaction)
	        	model.getDocument().fireMultipleTransaction(transactionId,false);
        }
    }
    private void removeSubTree(Node node,NodeModel model,LinkedList<Node> toRemove,int actionType,boolean removeDependencies){
		if (getUpdateLevel()==0){
	    	try {
				node.removeFromParent();
	    		/*if (singleRemoval)*/ beginUpdate();
				Node current;
				int badCount = 0;
				LinkedList<Node> enumeratedNodes=new LinkedList<>();
				for (Enumeration<?> e=((NodeBridge)node).postorderEnumeration();e.hasMoreElements();){
					enumeratedNodes.add((Node)e.nextElement());
				}
				for (Iterator<Node> i=enumeratedNodes.iterator();i.hasNext();){
					current=i.next();
				    if (model.removeApartFromHierarchy(current,false,actionType,removeDependencies))
				    	toRemove.add(current);
				    else
				    	badCount++;
				}
				node.removeFromParent();
			} finally{
				/*if (singleRemoval)*/ endUpdate();
			}
		}
   }


	public void removeAll(NodeModel model,int actionType){
		remove(buildList(),model,actionType,true);
	}

    public void move(Node node,Node newParent,int actionType){
		ProjectMutationState.coordinated(() -> moveCoordinated(node, newParent, actionType));
    }

    private void moveCoordinated(Node node,Node newParent,int actionType){
		numberingKnownSequential = false;
		setSubprojectLevel(node,getChildrenSubprojectLevel(newParent));
    	newParent.add(node);
			ArrayList<Node> change = new ArrayList<>(1);
            for (Enumeration<?> e=((NodeBridge)node).preorderEnumeration();e.hasMoreElements();)
    		change.add((Node)e.nextElement());

    	if (isEvent(actionType)) fireNodesChanged(this,change.toArray());
    }

	/**
	 * Relocates existing outline branches without deleting, cloning, validating, or
	 * re-registering their model objects. The requested position is the final child
	 * index after the moving branches have been detached.
	 */
	public boolean relocate(Node parent,List<?> nodes,int position,int actionType){
		return ProjectMutationState.coordinated(() -> relocateCoordinated(parent, nodes, position, actionType));
	}

	private boolean relocateCoordinated(Node parent,List<?> nodes,int position,int actionType){
		if (nodes==null||nodes.isEmpty()) return false;
		Node destination=(parent==null)?root:parent;
		ArrayList<Node> branches=new ArrayList<Node>(nodes.size());
		Map<Object, Object[]> previousParentChildren = new java.util.IdentityHashMap<>();
		for (Object value:nodes){
			if (!(value instanceof Node node)) return false;
			if (node==root||node.getParent()==null) return false;
			branches.add(node);
			Node previousParent = getParent(node);
			if (isEvent(actionType) && previousParent != null)
				previousParentChildren.put(previousParent.getImpl(), getChildren(previousParent).toArray());
		}

		for (Node branch:branches) branch.removeFromParent();
		int insertion=Math.max(0,Math.min(position,destination.getChildCount()));
		int subprojectLevel=getChildrenSubprojectLevel(destination);
		for (Node branch:branches){
			setSubprojectLevel(branch,subprojectLevel);
			destination.insert(branch,insertion++);
		}

		if (isEvent(actionType)){
			renumber();
			fireNodesChanged(this,addDescendants(branches), null, actionType, previousParentChildren);
		} else numberingKnownSequential = false;
		return true;
	}



    public void indent(List<Node> nodes,int deltaLevel, NodeModel model,int actionType){
		ProjectMutationState.coordinated(() -> indentCoordinated(nodes, deltaLevel, model, actionType));
	}

	private void indentCoordinated(List<Node> nodes,int deltaLevel, NodeModel model,int actionType){
		TaskOutdentPlan taskOutdentPlan = isTaskSelection(nodes) && deltaLevel == -1
			? TaskOutdentPlan.create(this, nodes) : null;
    	boolean doTransaction = model.getDocument() != null;
    	int transactionId = 0;
	Map<Node, NodeIndentEdit.Position> beforePositions = null;
	Map<Schedule, Object> leafScheduleBackups = null;
	if (model.getUndoableEditSupport()!=null&&isUndo(actionType)) {
    		beforePositions = createPositionMap();
		leafScheduleBackups = backupFormerLeafSchedules(nodes, taskOutdentPlan);
	}
	Map<Object, Object[]> previousParentChildren = new java.util.IdentityHashMap<>();
	if (isEvent(actionType)) {
		List<Node> changedBefore = taskOutdentPlan == null ? nodes : taskOutdentPlan.changedNodes();
		for (Node node : changedBefore) {
			Node parent = node == null ? null : getParent(node);
			if (parent != null) previousParentChildren.put(parent.getImpl(), getChildren(parent).toArray());
		}
	}
    	if (doTransaction)
    		transactionId = model.getDocument().fireMultipleTransaction(0,true);
		List<Node> changedParents=internalIndent(nodes,deltaLevel,actionType,previousParentChildren,taskOutdentPlan);
		if (!isEvent(actionType)) numberingKnownSequential = false;
       	if (doTransaction)
    		model.getDocument().fireMultipleTransaction(transactionId,false);
		if (model.getUndoableEditSupport()!=null&isUndo(actionType)&&changedParents!=null&&changedParents.size()>0){
			model.getUndoableEditSupport().postEdit(new NodeIndentEdit(model,changedParents,deltaLevel,
					createPositions(changedParents, beforePositions), createPositions(changedParents, createPositionMap()),
					leafScheduleBackups));
		}
    }

	/**
	 * Captures the schedules of leaf tasks that an indent can turn into summaries: the
	 * parent and the preceding siblings of each node. A summary that becomes a leaf again
	 * takes its rolled-up span, so undo must put the original leaf schedule back.
	 */
	private Map<Schedule, Object> backupFormerLeafSchedules(List<Node> nodes, TaskOutdentPlan taskOutdentPlan) {
		Map<Schedule, Object> backups = new java.util.IdentityHashMap<>();
		for (Node node : nodes) {
			Node parent = node == null ? null : getParent(node);
			if (parent == null) continue;
			addLeafScheduleBackup(parent, backups);
			for (int i = parent.getIndex(node) - 1; i >= 0; i--)
				addLeafScheduleBackup((Node) parent.getChildAt(i), backups);
		}
		if (taskOutdentPlan != null)
			for (Node node : taskOutdentPlan.changedNodes())
				addLeafScheduleBackup(node, backups);
		return backups;
	}

	private boolean isTaskSelection(List<Node> nodes) {
		return nodes != null && !nodes.isEmpty()
			&& nodes.stream().allMatch(node -> node != null && node.getImpl() instanceof Task);
	}

	void setSubprojectLevelForMove(Node node, Node parent) {
		setSubprojectLevel(node, getChildrenSubprojectLevel(parent));
	}

	private void addLeafScheduleBackup(Node node, Map<Schedule, Object> backups) {
		if (node.getImpl() instanceof Task task && !task.isWbsParent() && !backups.containsKey(task))
			backups.put(task, task.backupDetail());
	}

    private Map<Node, NodeIndentEdit.Position> createPositionMap() {
	Map<Node, NodeIndentEdit.Position> positions = new HashMap<>();
	for (Iterator<?> i = iterator(); i.hasNext();) {
		Object current = i.next();
		if (!(current instanceof Node node))
			continue;
    		Node parent = (Node)node.getParent();
    		if (parent != null)
    			positions.put(node, new NodeIndentEdit.Position(parent, node, parent.getIndex(node)));
    	}
    	return positions;
    }

    private List<NodeIndentEdit.Position> createPositions(List<?> nodes,
		Map<Node, NodeIndentEdit.Position> positionsByNode) {
	if (nodes == null || positionsByNode == null)
		return new ArrayList<>();
	List<NodeIndentEdit.Position> positions = new ArrayList<>(nodes.size());
	for (Object node : nodes) {
		NodeIndentEdit.Position position = positionsByNode.get(node);
    		if (position != null)
    			positions.add(position);
    	}
    	return positions;
    }


	//nodes have to be ordered from first to last
    private List<Node> internalIndent(List<Node> nodes,int deltaLevel,int actionType,
			Map<Object, Object[]> previousParentChildren, TaskOutdentPlan taskOutdentPlan){
        if (deltaLevel!=1&&deltaLevel!=-1) return null;
		if (taskOutdentPlan != null) {
			if (taskOutdentPlan.isEmpty() || !taskOutdentPlan.isValid()) return List.of();
			taskOutdentPlan.apply(this);
			if (isEvent(actionType)) {
				renumber();
				fireNodesChanged(this, taskOutdentPlan.changedNodes().toArray(), null, actionType,
					previousParentChildren);
			}
			return taskOutdentPlan.changedNodes();
		}

        //Indent only parents
        LinkedList<Node> nodesToChange=new LinkedList<>();
        HierarchyUtils.extractParents(nodes,nodesToChange);

        List<Node> modifiedVoids=new ArrayList<>();

        //exclude Assignments and VoidNodes
        if (deltaLevel>0){
		for (ListIterator<Node> i=nodesToChange.listIterator();i.hasNext();){
			if (!internalIndent(i.next(),deltaLevel,actionType&NodeModel.UNDO,modifiedVoids))
	        		i.remove();
			for (Iterator<Node> j=modifiedVoids.iterator();j.hasNext();){
	        		i.add(j.next());
	        	}
	        	modifiedVoids.clear();
	        }
        }else{
		for (ListIterator<Node> i=nodesToChange.listIterator(nodesToChange.size());i.hasPrevious();){
			if (!internalIndent(i.previous(),deltaLevel,actionType&NodeModel.UNDO,modifiedVoids))
	        		i.remove();
			for (Iterator<Node> j=modifiedVoids.iterator();j.hasNext();){
	        		i.add(j.next());
	        	}
	        	modifiedVoids.clear();
	        }
        }

		if (isEvent(actionType)&&nodesToChange.size()>0) {
			// Task ID is the MSP-compatible row number. Indent/outdent changes
			// depth-first order, so refresh it before observers rebuild the sheet.
			renumber();
			fireNodesChanged(this,nodesToChange.toArray(), null, actionType, previousParentChildren);
		}
		return nodesToChange;
    }


   private boolean internalIndent(Node node,int deltaLevel,int actionType,List<Node> modifiedVoids){ //only +1 -1
    	if (node==null||node==root||!node.isIndentable(deltaLevel)) return false;
        if (deltaLevel==1){ //indent
       		Node parent=getParent(node);
        	int index=parent.getIndex(node);
        	if (index==0) return false;
        	Node sibling;
        	Node previous=null;

			for (ListIterator<TreeNode> i=parent.childrenIterator(index);i.hasPrevious();){
        			sibling=(Node)i.previous();
        			if (node.canBeChildOf(sibling)){
        				previous=sibling;
        				break;
        			} else if (sibling.isVoid()){
        				modifiedVoids.add(sibling);
        			}
        		}
        		if (previous==null||previous.getImpl() instanceof Assignment){

        			return false;
        		}
			for (ListIterator<Node> i=modifiedVoids.listIterator(modifiedVoids.size());i.hasPrevious();){
					previous.add(i.previous());
				}
				previous.add(node);
				if (isEvent(actionType)) fireNodesChanged(this,new Node[]{node});
        }else if (deltaLevel==-1){ //outdent
       		Node parent=getParent(node);
       		if (parent==null || parent==root) return false;
       		if (parent.isLazyParent()) // don't allow outdenting of subprojects' children
       			return false;
       		Node grandParent=getParent(parent);

       		//voids
       		int index=parent.getIndex(node);
       		if (index>0){
       			Node sibling;
			for (ListIterator<TreeNode> i=parent.childrenIterator(index);i.hasPrevious();){
            		sibling=(Node)i.previous();
            		if (sibling.isVoid()){
            			modifiedVoids.add(sibling);
            		} else break;
            	}
       		}

			index=grandParent.getIndex(parent)+1;
			grandParent.insert(node,index);
		for (Iterator<Node> i=modifiedVoids.iterator();i.hasNext();){
			grandParent.insert(i.next(),index);
        	}
    		if (isEvent(actionType)) fireNodesChanged(this,new Node[]{node});
    	}
    	return true;
    }


   public void fireUpdate(){
		fireStructureChanged(this);
   }
   public void fireUpdate(Node[] nodes){
   	fireNodesChanged(this,nodes);
   }
   public void fireInsertion(Node[] nodes){
   	fireNodesInserted(this,nodes);
   }
   public void fireRemoval(Node[] nodes){
   	fireNodesRemoved(this,nodes);
   	}














    public Node getParent(Node child){
    	if (child==null) return null;
        return (Node)child.getParent();
    }
    public List<Node> getChildren(Node parent){
           return (parent==null)?root.getChildren():parent.getChildren();
    }

    public int getLevel(Node node){
    	int level=0;
    	for (Node current=node;current!=null;current=getParent(current)) level++;
    	return level-1;
    }


    private List<Node> buildList() {
         return buildList(null);
   }
    private List<Node> buildList(Node parent) {
        List<Node> list=new ArrayList<>();
        buildList(parent,list);
        return list;
   }
    private void buildList(Node parent, List<Node> list) {
    	Node p=(parent==null)?root:parent;
        if (p!=root) list.add(p);
    	Collection<Node> children=getChildren(p);
    	if (children!=null) {
        	for (Node child : children) {
        		buildList(child,list);
        	}
    	}
    }

    private Node searchPrevious(Node node){
        if (node==null||node==root) return null;
        Node previous=getParent(node);
    	List<Node> children=getChildren(previous);
    	if (children == null)
    		return null;
        for (Node currentNode : children) {
        	if (currentNode.equals(node)) return previous;
        	previous=currentNode;
        }
        return null;
    }

    private Node searchLast(Node node){
        Node current=(node==null)?root:node;
        while (!isLeaf(current)){
            List<Node> children=getChildren(current);
            current=children.get(children.size()-1);
        }
        return current;
    }
    private Node searchLast(int level){
        Node current=null;
        for (int l=0;!isLeaf(current)&&l<level;l++){
            List<Node> children=getChildren(current);
            current=children.get(children.size()-1);
        }
        return current;
    }

	private boolean contains(Object node){
		Alert.error("contains not implemented");
		return false;
	}


    public Object clone(){
		Alert.error("clone not implemented");
		return null;
    }








    public Node search(Object key, Comparator<Object> c) {
    	return search(root,key,c);
    }

    private Node search(Node node, Object key, Comparator<Object> c) {
    	if (c.compare((node==null)?root:node,key) == 0)
    		return node;
    	List<Node> children = getChildren(node);
    	if (children == null)
    		return null;
    	for (Node child : children) {
    		Node found = search(child,key,c);
    		if (found != null)
    			return found;
    	}
    	return null;
    }














	public boolean isSummary(Node node){
		List<Node> children=getChildren(node);
		if (children==null) return false;
		for (Iterator<Node> i=children.iterator();i.hasNext();){
			if (!(i.next().getImpl() instanceof Assignment))
				return true;
		}
	    return false;
	}


// Below is TreeModel implementation
    public Object getRoot() {
		return root;
	}

	public boolean isLeaf(Object node) {
    	List<Node> children = getChildren((Node)node);
    	return (children == null || children.size() == 0);
	}

    protected transient ListenerRegistry<TreeModelListener> treeModelListeners = new ListenerRegistry<>();

    /**
     * Adds a listener for the TreeModelEvent posted after the tree changes.
     *
     * @see     #removeTreeModelListener
     * @param   l       the listener to add
     */
    public void addTreeModelListener(TreeModelListener l) {
        treeModelListeners.add(l);
    }

    /**
     * Removes a listener previously added with <B>addTreeModelListener()</B>.
     *
     * @see     #addTreeModelListener
     * @param   l       the listener to remove
     */
    public void removeTreeModelListener(TreeModelListener l) {
        treeModelListeners.remove(l);
    }

	public void valueForPathChanged(TreePath path, Object newValue) {
    	Node aNode = (Node)path.getLastPathComponent();
	}

	protected boolean checkSubprojectEndVoidNodes(Node parent,List<Node> inserted){
		Node node;
		int count=0;
		boolean found=false;
		for (Enumeration<?> e=parent.children();e.hasMoreElements();){
			node=(Node)e.nextElement();
			if (checkSubprojectEndVoidNodes(node,inserted)) found=true;
	    	if (NodeModelUtil.nodeIsSubproject(parent)) {
				if (node.isVoid()) count++;
				else count=0;
			}
		}
		if (NodeModelUtil.nodeIsSubproject(parent)){
			int nbEndVoids=nbMultiprojectEndVoidNodes;
			if (parent.getImpl() instanceof SubProj subproject){
				Project s=subproject.getSubproject();
				if (s!=null&&s.isReadOnly()) nbEndVoids=0; //don't add end void nodes for read-only subprojects
			}
			if ( count<nbEndVoids){
				LazyParent sub=(LazyParent)parent.getImpl();
				if (sub.isDataFetched()){
					int subprojectLevel=getChildrenSubprojectLevel(parent);
					for (int i=0;i<nbMultiprojectEndVoidNodes-count;i++){
						node=NodeFactory.getInstance().createVoidNode();
						setSubprojectLevel(node,subprojectLevel);
						parent.add(node);
						inserted.add(node);
					}
				}
			}
		}
		return found;
	}


	public void checkEndVoidNodes(int actionType){
		checkEndVoidNodes(false,actionType);
	}
	/**
	 * Check if void nodes have to be added to respect nbEndVoidNodes
	 * @param event
	 */
	public void checkEndVoidNodes(boolean subproject,int actionType){
		ProjectMutationState.coordinated(() -> checkEndVoidNodesCoordinated(subproject, actionType));
	}

	private void checkEndVoidNodesCoordinated(boolean subproject,int actionType){
		ArrayList<Node> inserted = new ArrayList<>();

		if (!subproject) checkSubprojectEndVoidNodes(root,inserted);
		int nbEndVoids=subproject?nbMultiprojectEndVoidNodes:nbEndVoidNodes;
		int count=0;
		Node node;
		for (ListIterator<TreeNode> i=root.childrenIterator(root.getChildCount());i.hasPrevious();){
			node=(Node)i.previous();
			if (node.isVoid()) count++;
			else break;
		}
		if (count<nbEndVoids){

			for (int i=0;i<nbEndVoids-count;i++){
				node=NodeFactory.getInstance().createVoidNode();
				root.add(node);
				inserted.add(node);
			}
		} else if (count > nbEndVoids) { // remove void nodes if they shouldt be there
			int removeCount = count -  nbEndVoids;
			for (ListIterator<TreeNode> i=root.childrenIterator(root.getChildCount());i.hasPrevious();){
				node=(Node)i.previous();
				if (node.isVoid()) {
					i.remove();
					removeCount--;
					if (removeCount == 0)
						break;
				} else {
					break;
				}
			}

		}
		if (isEvent(actionType)&&inserted.size()>0) fireNodesInserted(this,inserted.toArray()/*null*/);
	}

	/**
	 * @return Returns the nbEndVoidNodes.
	 */
	public int getNbEndVoidNodes() {
		return nbEndVoidNodes;
	}
	/**
	 * @param nbEndVoidNodes The nbEndVoidNodes to set.  If -1, then use default
	 */
	public void setNbEndVoidNodes(int nbEndVoidNodes) {
		if (nbEndVoidNodes == -1)
			nbEndVoidNodes = DEFAULT_NB_END_VOID_NODES;
		this.nbEndVoidNodes = nbEndVoidNodes;
	}


}

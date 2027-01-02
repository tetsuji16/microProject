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

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.SwingUtilities;

import com.microproject.association.AssociationList;
import com.microproject.association.Association;
import com.microproject.document.Document;
import com.microproject.document.DomainChangeSet;
import com.microproject.document.ObjectEvent;
import com.microproject.view.configuration.GraphicConfiguration;
import com.microproject.node.Node;
import com.microproject.node.event.HierarchyEvent;
import com.microproject.node.event.HierarchyListener;
import com.microproject.node.hierarchy.NodeHierarchy;
import com.microproject.node.model.NodeModel;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.dependency.HasDependencies;
import com.microproject.model.resource.Resource;
import com.microproject.schedule.ScheduleEvent;
import com.microproject.schedule.ScheduleEventListener;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.transaction.ProjectMutationState;
/**
 * This class lies between the SpreadSheet and the SpreadSheetModel.
 * It holds the states directly linked to the view.
 * The collapsed state and level of the nodes here.
 * The level is not a view state but it is calculated and cached for performance purposes.
 */

public class ReferenceNodeModelCache implements ObjectEvent.Listener, HierarchyListener, ScheduleEventListener {
	private static final Logger logger = Logger.getLogger(ReferenceNodeModelCache.class.getName());
	private NodeModel model;
	
	protected NodeCache nodeCache;
	protected DependencyCache edgeCache;
	protected Document document;
	private boolean closed;
	private volatile long bindingGeneration;
	private long lastInstalledRevision = -1L;
	/** Whether the running refresh knows which rows the current revision changed. */
	private boolean installingNotification;
	/** The change set examined last, whether or not it concerned this cache. */
	private DomainChangeSet lastExamined;
	private final CoalescedEdtDispatch<RefreshRequest> refreshDispatch =
			new CoalescedEdtDispatch<>(ReferenceNodeModelCache::mergeRefresh, this::runRefresh);
	
	protected int type;
		
	
	/**
	 * @param model
	 */
	public ReferenceNodeModelCache(NodeModel model, Document document, int type) {
		this.document = document;
		nodeCache=new NodeCache();
		edgeCache=new DependencyCache();
		setModel(model);
		this.type=type;
	}
	/**
	 * 
	 */

	public int getType() {
		return type;
	}
	public void setType(int type) {
		this.type = type;
	}
	
	public GraphicNode getGraphicNode(Node node) {
		return nodeCache.getElement(node);
	}
	public void bindView(VisibleNodes nodes,VisibleDependencies deps){
	    nodeCache.addVisibleElements(nodes);
	    edgeCache.addVisibleElements(deps);
	}
	public void unbindView(VisibleNodes nodes,VisibleDependencies deps){
	    nodeCache.removeVisibleElements(nodes);
	    edgeCache.removeVisibleElements(deps);
	}
	
	
	
	public void close(){
		if (closed)
			return;
		closed = true;
		bindingGeneration++;
		if (model != null)
			removeListeners();
		nodeCache.removeAllVisibleElements();
		nodeCache.clear();
		edgeCache.removeAllVisibleElements();
		edgeCache.clear();
	}
	
	private void removeListeners() {
		model.getHierarchy().removeHierarchyListener(this);
    	if (document!=null) document.removeObjectListener(this);
	    if (document!=null&&document instanceof Project) ((Project)document).removeScheduleListener(this);
	}
	
	
	public Document getDocument(){
	    return document;
	}
	
	
	
	public GraphicNode getParent(GraphicNode node){
		Node parent=getModel().getHierarchy().getParent(node.getNode()); //can be null
		return nodeCache.getElement(parent);
	}
	public List<Object> getChildren(GraphicNode node){
	    Collection<?> children=getModel().getHierarchy().getChildren((node==null)?null:node.getNode());
	    if (children==null) return null;
		List<Object> list=new ArrayList<>(children.size());
		for (Object value:children){
			Object child=nodeCache.getElement(value);
			if (child!=null) list.add(child);
		}
		return list;
	}
	public List<GraphicDependency> getEdges(){
		return edgeCache.getCache();
	}
	
	
	public Object getGraphicNode(Object base){
		return nodeCache.getElement(base);
	}
	public Object getGraphicDependency(Object base){
		return edgeCache.getElement(base);
	}
	
	
	
	// update
	public void update(){
		update(new HashSet<GraphicNode>(),false);
	}
	public void update(boolean reschedule){
		update(new HashSet<GraphicNode>(),reschedule);
	}
	public void update(Set<? super GraphicNode> change,boolean reschedule){
		if (closed)
			return;
		if (!installingNotification && currentModelRevision() > lastInstalledRevision)
			// A view asked for a refresh before the notification of a newer commit arrived. That
			// notification will find its revision installed, so every row is accounted for here.
			for (GraphicNode node : nodeCache.getCache()) node.setDirty(true);
		NodeCache newCache=new NodeCache();
		update(null,newCache,change,reschedule);
		
		nodeCache.copyContent(newCache);
		// One publication revision can contain several facts. Reconcile the entire
		// dependency graph from the committed model before notifying any view so the
		// first callback observes one coherent revision.
		Set<GraphicDependency> edgeChange=new HashSet<>();
		updateEdges(edgeChange);
		reconcileEdges();
		
		updateVisibleElements(change,edgeChange);
	}
	
	protected void updateVisibleElements(Set<?> change,Set<?> edgeChange){
		long revision = currentModelRevision();
		nodeCache.updateVisibleElements(change, revision);

		edgeCache.updateVisibleElements(edgeChange);

		// Both projections are installed. Fence synchronous listener re-entry before notifying.
		lastInstalledRevision = Math.max(lastInstalledRevision, revision);
		nodeCache.fireEvents(this);

	}
	protected void updateVisibleElements(VisibleNodes nodes){
		nodeCache.updateVisibleElements(nodes,new HashSet<GraphicNode>(), currentModelRevision());
		edgeCache.updateVisibleElements(nodes.getVisibleDependencies(),new HashSet<GraphicDependency>());
		nodeCache.fireEvents(this,nodes);
	}
	
	
	
	public void updateEdges(Set<? super GraphicDependency> change){
	    GraphicDependency current;
	    for (ListIterator<GraphicDependency> i=edgeCache.getCacheIterator();i.hasNext();){
	        current=i.next();
	        if (current.isDirty()){
	            current.setDirty(false);
	            change.add(current);
	        }
	    }
	}
	
	public void update(GraphicNode node,NodeCache newCache, Set<? super GraphicNode> change,boolean reschedule){
		int level=(node==null)?0:node.getLevel();
		
		int collapseLevel=GraphicConfiguration.getInstance().getCollapseLevel();
		
		GraphicNode current;
		List<Node> children=model.getHierarchy().getChildren((node==null)?null:node.getNode());
		boolean summary=false;
		if (children!=null){
			for (Node child : children){
				Object impl=child.getImpl();
				if (!(impl instanceof Assignment)) summary=true;
				current=nodeCache.getElement(child);
				if (current==null){
					current=createNode(child);
					if (collapseLevel!=-1&&level>=collapseLevel-1) current.setCollapsed(true);
				}
				newCache.insertElement(current,current.getNode());
				if (current.getLevel()!=level+1){
					current.setLevel(level+1);
				}
				if (current.isVoid()&&(!current.getNode().isVoid())){
					current.setVoid(false);
				}else if (!current.isVoid()&&(current.getNode().isVoid())){
					current.setVoid(true);
				}
				if (reschedule&&impl instanceof Task&&((Task)impl).isJustModified()){
					current.setDirty(true);
				}
				if (current.isDirty()){
					change.add(current);
					current.setDirty(false);
				}
				update(current,newCache,change,reschedule);
			}
		}
		
		if (node!=null){
			boolean composite=!(children==null||children.size()==0);
			if (node.isComposite()!=composite){
				node.setComposite(composite);
			}
			if (node.isSummary()!=summary){
				node.setSummary(summary);
			}
			
			
			if (node.isDirty()){
				change.add(node);
				node.setDirty(false);
			}
			
			node.updateScheduleCache();
		}

	}
		
		
		
	
	
	
	/**
	 * @return Returns the model.
	 */
	public NodeModel getModel() {
		return model;
	}
	/**
	 * @param model The model to set.
	 */
	public void setModel(NodeModel model) {
		if (closed)
			throw new IllegalStateException("A closed reference cache cannot be rebound");
		if (model == null)
			throw new IllegalArgumentException("model must not be null");
	    if (this.model!=null) {
	    	removeListeners();
	    }
		bindingGeneration++;
		lastExamined = null;
		this.model=model;
	    model.getHierarchy().addHierarchyListener(this);
	    if (document!=null) document.addObjectListener(this);
	    if (document!=null&&document instanceof Project) ((Project)document).addScheduleListener(this);
		buildCache();
	}
	
	/** Rebind an existing resource projection to the committed pool without losing its view subscriptions. */
	public void rebindResourcePool(com.microproject.model.resource.ResourcePool pool, NodeModel resourceModel) {
		if (closed || document == pool && model == resourceModel) return;
		if (!(document instanceof com.microproject.model.resource.ResourcePool) || pool == null || resourceModel == null)
			throw new IllegalArgumentException("Expected a live resource pool and its model");
		removeListeners();
		bindingGeneration++;
		lastExamined = null;
		lastInstalledRevision = -1L;
		document = pool;
		model = resourceModel;
		model.getHierarchy().addHierarchyListener(this);
		pool.addObjectListener(this);
		// Do not clear the old visible rows: the cache diff must notify their removal
		// as well as the new rows' insertion, even when the new pool is empty.
		model.getHierarchy().checkEndVoidNodes(NodeModel.SILENT);
		update();
	}

	private void buildCache(){
		nodeCache.clear();
		edgeCache.clear();
		getModel().getHierarchy().checkEndVoidNodes(NodeModel.SILENT);
		update();
	}
	

	
	public void changeCollapsedState(GraphicNode gnode){
		if (gnode.isComposite()) gnode.setCollapsed(!gnode.isCollapsed());
		update();
	}
	
	private void reconcileEdges(){
		int nodeCount=nodeCache.getCacheSize();
		Map<Object, GraphicNode> implMap = HashMap.newHashMap(nodeCount);
		List<GraphicNode> gnodes = new ArrayList<>(nodeCount);
		Set<Dependency> currentDependencies = new HashSet<>();
		for (GraphicNode gnode : nodeCache.getCache()) {
			if (gnode.isVoid()||gnode.isAssignment()) continue;
			if (!(gnode.getNode().getImpl() instanceof HasDependencies))
				continue; // only task-like nodes contribute dependency edges
			gnodes.add(gnode);
			implMap.put(gnode.getNode().getImpl(),gnode);
		}
		
		for (GraphicNode gnode : gnodes) {
			
			HasDependencies task=(HasDependencies)gnode.getNode().getImpl();			
			AssociationList dependencyList=task.getSuccessorList();
			for (Association association : dependencyList) {
				Dependency dep = (Dependency) association;
				HasDependencies pre=dep.getPredecessor();
				HasDependencies suc=dep.getSuccessor();
				GraphicNode preGNode=implMap.get(pre);
				GraphicNode sucGNode=implMap.get(suc);
				if (preGNode!=null&&sucGNode!=null){
					currentDependencies.add(dep);
					if (edgeCache.getElement(dep) == null)
						newGraphicDependency(preGNode,sucGNode,dep);
				} else {
					logger.log(Level.FINE, "no graphic node");
				}
			}
		}
		List<GraphicDependency> removed = new ArrayList<>();
		for (GraphicDependency edge : edgeCache.getCache()) {
			if (!currentDependencies.contains(edge.getDependency()))
				removed.add(edge);
		}
		for (GraphicDependency edge : removed)
			edgeCache.deleteElement(edge);
	}
	
	
	public GraphicDependency newGraphicDependency(GraphicNode preGNode,GraphicNode sucGNode,Dependency dep){
		GraphicDependency gdep = new GraphicDependency(preGNode,sucGNode,dep);
		edgeCache.insertElement(gdep,dep);
		return gdep;
	}
	
	
	public void removeEdge(GraphicDependency dep){
		if (dep==null) return;
		edgeCache.deleteElement(dep);
	}
	public void modifyEdge(GraphicDependency dep,DependencyType.Kind type){
		if (type!=null){
		}
	}
	

	
	
	
	protected int getLevel(Node node){
	    int level=0;
	    NodeHierarchy hierarchy=getModel().getHierarchy();
	    for(Node current=node;current!=null;current=hierarchy.getParent(current)) level++;
	    return level;
	}
	protected boolean isComposite(Node node){
	    return !getModel().getHierarchy().isLeaf(node);
	}
	protected boolean isSummary(Node node){
	    return getModel().getHierarchy().isSummary(node);
	}
	
	public GraphicNode createNode(Node node){
		GraphicNode graphicNode = new GraphicNode(node,-1);
		graphicNode.setScheduleCaching(true);
		return graphicNode;
	}

	private long currentModelRevision() {
		return document instanceof Project project ? project.getMutationState().revision() : -1L;
	}
	
	
	
	protected boolean receiveEvents=true;
	public boolean isReceiveEvents() {
		return receiveEvents;
	}
	public void setReceiveEvents(boolean receiveEvents) {
		this.receiveEvents = receiveEvents;
	}
	
	public void scheduleChanged(ScheduleEvent e){
		if (!receiveEvents) return;
		DomainChangeSet changeSet = e.getChangeSet();
		dispatchCacheRefresh(new RefreshRequest(bindingGeneration, e.getPublicationRevision(), true, changeSet,
			changeSet == null ? List.of() : changeSet.changes()));
	}


	public void objectChanged(ObjectEvent objectEvent) {
		if (!receiveEvents) return;
		DomainChangeSet changeSet = objectEvent.getChangeSet();
		dispatchCacheRefresh(new RefreshRequest(bindingGeneration, objectEvent.getPublicationRevision(),
			changeSet != null && changeSet.scheduleChanged(), changeSet, changeSet != null ? changeSet.changes()
				: List.of(new DomainChangeSet.Change(objectEvent.getObject(), objectEvent.getType(), objectEvent.getField()))));
	}

	private void dispatchCacheRefresh(RefreshRequest request) {
		if (SwingUtilities.isEventDispatchThread()) runRefresh(request);
		else refreshDispatch.submit(request);
	}

	/**
	 * Collapses an off-EDT burst into one refresh for the newest binding generation that accounts for
	 * every object the burst named. A request without a publication revision (legacy or structural
	 * event) keeps the batch unconditional, because its facts are not covered by the installed revision.
	 */
	private static RefreshRequest mergeRefresh(RefreshRequest pending, RefreshRequest request) {
		// An old binding's unconditional legacy event must not bypass the new
		// binding's revision fence, even if the older submission arrives last.
		if (pending.generation() != request.generation())
			return pending.generation() > request.generation() ? pending : request;
		long eventRevision = pending.eventRevision() < 0 || request.eventRevision() < 0 ? -1L
				: Math.max(pending.eventRevision(), request.eventRevision());
		List<DomainChangeSet.Change> changes = pending.changes();
		// Every notification of one command carries the same change set.
		if (changes != request.changes()) {
			changes = new ArrayList<>(changes);
			changes.addAll(request.changes());
		}
		return new RefreshRequest(request.generation(), eventRevision, true, null, changes);
	}

	private void runRefresh(RefreshRequest request) {
		if (isObsolete(request)) return;
		if (document instanceof Project project)
			// Read the committed model without opening a mutation scope: an edit made by one of the
			// notified views must still commit a revision of its own.
			ProjectMutationState.coordinated(() -> refreshProject(project, request));
		else if (document instanceof com.microproject.model.resource.ResourcePool)
			// Resource membership is edited under the same coordinator, even though
			// a pool is not itself a Project. Never install a half-edited tree.
			ProjectMutationState.coordinated(() -> {
				if (!isObsolete(request)) refresh(request.changes(), request.reschedule());
			});
		else
			refresh(request.changes(), request.reschedule());
	}

	private boolean isObsolete(RefreshRequest request) {
		return closed || request.generation() != bindingGeneration || !receiveEvents;
	}

	private void refreshProject(Project project, RefreshRequest request) {
		if (isObsolete(request)) return;
		long eventRevision = request.eventRevision();
		if (eventRevision < 0) {
			refresh(request.changes(), request.reschedule());
			return;
		}
		if (eventRevision <= lastInstalledRevision || request.changeSet() != null && request.changeSet() == lastExamined)
			return;
		lastExamined = request.changeSet();
		if (eventRevision < project.getMutationState().revision()) {
			// A newer mutation committed before this callback was installed. This refresh installs that
			// newer state, so its own notifications will be stale: account for every row here.
			for (GraphicNode node : nodeCache.getCache()) node.setDirty(true);
			update(true);
		} else {
			installingNotification = true;
			try {
				refresh(request.changes(), request.reschedule());
			} finally {
				installingNotification = false;
			}
		}
	}

	/** Installs one projection for all changes, unless none of them concerns this cache. */
	private void refresh(List<DomainChangeSet.Change> changes, boolean reschedule) {
		boolean relevant = reschedule || changes.isEmpty();
		for (DomainChangeSet.Change change : changes) relevant |= applyObjectChange(change);
		if (relevant) update(reschedule);
	}

	private boolean applyObjectChange(DomainChangeSet.Change change) {
		Object object=change.object();
		if (object instanceof Dependency) {
			Dependency dependency = ((Dependency)object);
			if (dependency.getDocument() == document || dependency.getMasterDocument() == document) { // links can come from other projects too, but successor should be in this project
				if (change.type() == ObjectEvent.CREATE) {
					Node preNode=model.search(dependency.getPredecessor());
					Node sucNode=model.search(dependency.getSuccessor());
					GraphicNode preGNode=nodeCache.getElement(preNode);
					GraphicNode sucGNode=nodeCache.getElement(sucNode);
					if (preGNode!=null&&sucGNode!=null){
						GraphicDependency edge=edgeCache.getElement(dependency);
						if (edge == null) { // for external tasks in subprojects, it's possible they already were created
							edge=newGraphicDependency(preGNode,sucGNode,dependency);
							return true;
						}
					}
				} else if (change.type() == ObjectEvent.DELETE) {
					GraphicDependency edge=edgeCache.getElement(dependency);
					if (edge!=null){
						removeEdge(edge);
						return true;
					}
				} else { //update
					GraphicDependency edge=edgeCache.getElement(dependency);
					if (edge!=null){
						modifyEdge(edge,dependency.getDependencyKind());
						return true;
					}
				}
			}
		}else{
			if (object!=null&&((object instanceof Task && (type&NodeModelCache.TASK_TYPE)==NodeModelCache.TASK_TYPE)||
				(object instanceof Resource && (type&NodeModelCache.RESOURCE_TYPE)==NodeModelCache.RESOURCE_TYPE)||
				(object instanceof Assignment && (type&NodeModelCache.ASSIGNMENT_TYPE)==NodeModelCache.ASSIGNMENT_TYPE)||
				(object instanceof Project && (type&NodeModelCache.PROJECT_TYPE)==NodeModelCache.PROJECT_TYPE))){
				if (object!=null&&change.type() != ObjectEvent.DELETE){ //because node is already deleted
					Node node=model.search(object);
					if (node !=null) {
						for(;!node.isRoot();node=model.getParent(node)){
						GraphicNode gnode=getGraphicNode(node);
						if (gnode != null) // on project list it is null
							gnode.setDirty(true);
						}
					}
				}
				return true;
			}
			return false;
		}
		return false;
	}

	
	
	public void nodesChanged(HierarchyEvent e) {
		hierarchyChanged(e);
	}
	public void nodesInserted(HierarchyEvent e) {
		hierarchyChanged(e);
	}
	public void nodesRemoved(HierarchyEvent e) {
		hierarchyChanged(e);
	}
	public void structureChanged(HierarchyEvent e) {
		hierarchyChanged(e);
	}

	private void hierarchyChanged(HierarchyEvent event) {
		if (!receiveEvents || event.isConsumed()) return;
		long generation = bindingGeneration;
		if (document instanceof Project project && project.deferHierarchyRefresh()) return;
		dispatchCacheRefresh(new RefreshRequest(generation, -1L, false, null, List.of()));
	}

	private record RefreshRequest(long generation, long eventRevision, boolean reschedule,
			DomainChangeSet changeSet, List<DomainChangeSet.Change> changes) { }
	
	
	
	
	
	
	
	
	
	
	
	
	
	
	
	
	
	
	protected GraphicNode root=null; 
	public Object getRoot() {
		if (root==null) root=new GraphicNode((Node)model.getRoot(),0); 
		return root;
	}
	
	
	
	
	public String toString(){
		return nodeCache.getVisibleElements().toString();
	}
	
	
	
	
	
	
	
	
	
	
}


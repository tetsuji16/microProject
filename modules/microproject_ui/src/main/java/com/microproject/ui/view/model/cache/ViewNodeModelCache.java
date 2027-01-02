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

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;

import javax.swing.event.EventListenerList;
import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;
import javax.swing.tree.TreePath;


import com.microproject.ui.view.model.event.CacheListener;
import com.microproject.ui.view.model.event.CompositeCacheEvent;
import com.microproject.ui.view.model.transform.NodeCacheTransformer;
import com.microproject.association.InvalidAssociationException;
import com.microproject.node.Node;
import com.microproject.node.hierarchy.HierarchyUtils;
import com.microproject.node.model.NodeModel;
import com.microproject.node.model.WalkersNodeModel;
import com.microproject.node.transform.TransformList;
import com.microproject.node.transform.ViewTransformerEvent;
import com.microproject.node.transform.ViewTransformerListener;
import com.microproject.model.task.Project;
import com.microproject.model.task.SubProj;
import com.microproject.model.task.Task;
import com.microproject.ui.view.spreadsheet.command.TaskCommandGateway;
import com.microproject.i18n.Messages;
import com.microproject.util.Alert;

/**
 *
 */
public class ViewNodeModelCache implements NodeModelCache, ViewTransformerListener, CacheListener {
    protected ReferenceNodeModelCache reference;
    protected VisibleNodes visibleNodes;
    protected VisibleDependencies visibleDependencies;
    protected String viewName;
    private final boolean ownsReference;
    private boolean closed;
    private RevisionedProjectionIndex rootChildrenProjection;
    private List<GraphicNode> rootChildren = List.of();


    ViewNodeModelCache(ReferenceNodeModelCache reference,String viewName,Consumer<Object> transformerClosure) {
        this(reference, viewName, transformerClosure, false);
    }

    ViewNodeModelCache(ReferenceNodeModelCache reference, String viewName, Consumer<Object> transformerClosure,
            boolean ownsReference) {
        this(reference,new VisibleNodes(viewName,new NodeCacheTransformer(viewName,reference,transformerClosure)),
                new VisibleDependencies(viewName), ownsReference);
        this.viewName=viewName;
    }
    public ViewNodeModelCache(ReferenceNodeModelCache reference, String viewName,
            Consumer<Object> transformerClosure, com.microproject.node.transform.ViewConfiguration configuration) {
        this(reference, new VisibleNodes(viewName, new NodeCacheTransformer(viewName, reference, transformerClosure, configuration)),
            new VisibleDependencies(viewName), false);
        this.viewName = viewName;
    }

    /**
     * @param reference
     * @param visibleNodes
     * @param visibleDependencies
     */
    private ViewNodeModelCache(ReferenceNodeModelCache reference,
            VisibleNodes visibleNodes, VisibleDependencies visibleDependencies, boolean ownsReference) {
        this.reference = reference;
        this.visibleNodes = visibleNodes;
        this.visibleDependencies = visibleDependencies;
        this.ownsReference = ownsReference;
        addNodeModelListener(this);
        visibleDependencies.setVisibleNodes(visibleNodes);
        visibleNodes.setVisibleDependencies(visibleDependencies);
        reference.bindView(visibleNodes,visibleDependencies);
        ((NodeCacheTransformer)visibleNodes.getTransformer()).getTransformer().addViewTransformerListener(this);

    }

    public NodeModel getModel() {
        return reference.getModel();
    }
    public void setModel(NodeModel model) {
        reference.setModel(model);
    }

	/** The view transform this cache displays through; no other view shares it. */
	public com.microproject.node.transform.ViewTransformer getViewTransformer() {
		return ((NodeCacheTransformer) visibleNodes.getTransformer()).getTransformer();
	}

    private Long filterWorkspaceFrameOwner;
    private boolean workspaceFilterRestoreAllowed = true;

    /** The outer document owns the view even when several documents share one resource pool. */
    public void bindFilterWorkspaceFrame(long projectId) {
        filterWorkspaceFrameOwner = projectId;
    }

    /** A mismatched outer workspace may restore legacy layout, but never its filter. */
    public void withWorkspaceFilterRestoreAllowed(boolean allowed, Runnable restore) {
        boolean previous = workspaceFilterRestoreAllowed;
        workspaceFilterRestoreAllowed = previous && allowed;
        try {
            restore.run();
        } finally {
            workspaceFilterRestoreAllowed = previous;
        }
    }

    /** A serialized workspace holds the logical view and document owner with the filter values. */
    public String[] captureUserFilterState() {
        String owner = filterWorkspaceOwner();
        if (owner == null || viewName == null) return null;
        String[] filter = getViewTransformer().captureUserFilterState();
        if (filter == null) return null;
        String[] result = new String[filter.length + 2];
        result[0] = owner;
        result[1] = viewName;
        System.arraycopy(filter, 0, result, 2, filter.length);
        return result;
    }

    public boolean restoreUserFilterState(String[] state) {
        String owner = filterWorkspaceOwner();
        if (!workspaceFilterRestoreAllowed || owner == null || viewName == null || state == null || state.length < 3
                || !owner.equals(state[0]) || !viewName.equals(state[1])) return false;
        return getViewTransformer().restoreUserFilterState(java.util.Arrays.copyOfRange(state, 2, state.length));
    }

    private String filterWorkspaceOwner() {
        var document = reference.getDocument();
        String logicalOwner = null;
        if (document instanceof Project project) logicalOwner = "project:" + project.getUniqueId();
        else if (document instanceof com.microproject.model.resource.ResourcePool pool) {
            // Several distinct documents may have the same shared pool membership.
            // The explicit outer frame owner, when available, distinguishes their filters.
            var owners = pool.getProjects().stream().map(Project::getUniqueId).sorted().map(String::valueOf).toList();
            if (!owners.isEmpty()) logicalOwner = "pool:" + String.join(",", owners);
        }
        if (logicalOwner == null) return null;
        return filterWorkspaceFrameOwner == null ? logicalOwner : "frame:" + filterWorkspaceFrameOwner + "/" + logicalOwner;
    }

	public WalkersNodeModel getWalkersModel(){
		NodeCacheTransformer transformer=(NodeCacheTransformer)visibleNodes.getTransformer();
		return transformer.getWalkersModel();
	}

	public void setType(int type){
		reference.setType(type);
	}
	public int getType(){
		return reference.getType();
	}


	public String getViewName() {
		return viewName;
	}

	public void transformerChanged(ViewTransformerEvent e) {
		update();
	}

    public void update(){
		if (closed)
			return;
		reference.updateVisibleElements(visibleNodes);
	}

	public ReferenceNodeModelCache getReference(){
		return reference;
	}

	public GraphicNode getElementAt(int i) {
	    return visibleNodes.getElementAt(i);
	}
	public ListIterator<GraphicNode> getIterator(){
	    return visibleNodes.getIterator();
	}
	public ListIterator<GraphicNode> getIterator(int i){
	    return visibleNodes.getIterator(i);
	}
	public ListIterator<GraphicDependency> getEdgesIterator(){
	    return visibleDependencies.getIterator();
	}
	public ListIterator<GraphicDependency> getEdgesIterator(int i){
	    return visibleDependencies.getIterator(i);
	}


	public int getMaxLevel(){
		int level=0;
		for (Iterator<GraphicNode> i = getIterator(); i.hasNext();){
			GraphicNode node = i.next();
			if (node.getLevel() > level) level = node.getLevel();
		}
		return level;
	}

    public List<Object> getElementsAt(int[] i) {
	    ArrayList<Object> list = new ArrayList<>(i.length);
	    for (int j=0;j<i.length;j++){
	        Object element=getElementAt(i[j]);
	        if (element!=null) list.add(element);
	    }
	    return list;
	}
	public List<Object> getNodesAt(int[] i) {
	    ArrayList<Object> list = new ArrayList<>(i.length);
	    for (int j=0;j<i.length;j++){
	        Object base=(getElementAt(i[j])).getNode();
	        if (base!=null) list.add(base);
	    }
	    return list;
	}

	public GraphicDependency getEdgeElementAt(int i) {
		return visibleDependencies.getElementAt(i);
	}

	public int getSize() {
		return visibleNodes.getSize();
	}
	public int getEdgesSize() {
		return visibleDependencies.getSize();
	}

	public int getRowAt(Object node){
	    return visibleNodes.getRow(node);
	}

	public Object getGraphicNode(Object base){
		return reference.getGraphicNode(base);
	}
	public Object getGraphicDependency(Object base){
		return reference.getGraphicDependency(base);
	}



    public GraphicNode getParent(GraphicNode node) {
        GraphicNode parent=reference.getParent(node);
        if (visibleNodes.getRow(node)>=0) return parent;
        else return null;
    }

    public List<Object> getChildren(GraphicNode node) {
        List<Object> children=reference.getChildren(node);
        if (children==null) return null;
        for (Iterator<Object> i=children.iterator();i.hasNext();){
            if (visibleNodes.getRow(i.next())<0) i.remove();
        }
        return children;
    }

    public void changeCollapsedState(GraphicNode node) {
        reference.changeCollapsedState(node);
    }


    public void createDependency(GraphicNode startNode, GraphicNode endNode)
            throws InvalidAssociationException {
        TaskCommandGateway.createDependency(this, startNode, endNode, this);

    }

    public void createHierarchyDependency(GraphicNode startNode,
            GraphicNode endNode) throws InvalidAssociationException {
        reference.getModel().getHierarchy().move(endNode.getNode(), startNode.getNode(), NodeModel.NORMAL);
    }
    public void addNodeModelListener(CacheListener l) {
       visibleNodes.addNodeModelListener(l);
    }
    public void removeNodeModelListener(CacheListener l) {
        visibleNodes.removeNodeModelListener(l);
    }
    public CacheListener[] getNodeModelListeners() {
        return visibleNodes.getNodeModelListeners();
    }


    public void close() {
		if (closed)
			return;
		closed = true;
		rootChildrenProjection = null;
		rootChildren = List.of();
		visibleNodes.removeNodeModelListener(this);
		((NodeCacheTransformer) visibleNodes.getTransformer()).getTransformer().removeViewTransformerListener(this);
		reference.unbindView(visibleNodes, visibleDependencies);
		visibleNodes.clear();
		visibleNodes.clearEvents();
		visibleDependencies.clear();
		visibleDependencies.clearEvents();
		if (ownsReference)
			reference.close();
    }

    private boolean isAllowedAction(Node node,boolean isParent){
		if (node!=null && (node.getImpl() instanceof Task)){
			boolean r=true;
			Task t=(Task)node.getImpl();
			if (t instanceof SubProj){
				Project p=isParent?((SubProj)t).getSubproject():t.getOwningProject();
				if (p!=null&&p.isReadOnly()) r=false;
			}
			else r=!t.isReadOnly();
			if (!r){
				Alert.error(MessageFormat.format(Messages.getString("Message.readOnlyTask"),new Object[]{t.getName()}));
			}
			return r;
		}
		return true;
    }
    private boolean isAllowedAction(List<?> nodes,boolean checkForROSubproject){
        if (nodes!=null){
	    	for (Object o:nodes){
	    		if (o==null) continue;
	    		if (o instanceof GraphicNode) o=((GraphicNode)o).getNode();
	    		if (!isAllowedAction((Node)o,checkForROSubproject)) return false;
	    	}
    	}
    	return true;
    }

	public void newNode(GraphicNode gnode){
		Node node=gnode.getNode();
		if (!isAllowedAction(node,false)) return;
		if (node!=null && (node.getImpl() instanceof Task) && ((Task)node.getImpl()).isReadOnly()) return; //read only subprojects
		Node parent=getModel().getParent(node);
		int index=parent.getIndex(node);
		getModel().newNode(parent,index,NodeModel.NORMAL);
	}

	@Override
	public Node newNodeBefore(Node node) {
		if (!isNodeEligibleForNew(node) || !isAllowedAction(node, false))
			return null;
		Node parent = getModel().getParent(node);
		if (parent == null)
			return null;
		return getModel().newNode(parent, parent.getIndex(node), NodeModel.NORMAL);
	}

	@Override
	public List<Node> newNodesBefore(Node node, int count) {
		if (node == null || count < 1 || !isNodeEligibleForNew(node) || !isAllowedAction(node, false))
			return List.of();
		Node parent = getModel().getParent(node);
		if (parent == null)
			return List.of();
		return getModel().newNodes(parent, parent.getIndex(node), count, NodeModel.NORMAL);
	}

	public void newNode(List<?> nodes) {
		if (nodes == null || nodes.isEmpty()) {
			return;
		}
		for (int i = nodes.size() - 1; i >= 0; i--) {
			Object candidate = nodes.get(i);
			if (!(candidate instanceof GraphicNode)) {
				continue;
			}
			GraphicNode gnode = (GraphicNode) candidate;
			Node node = gnode.getNode();
			if (!isNodeEligibleForNew(node)) {
				continue;
			}
			newNode(gnode);
			return;
		}
	}

	private boolean isNodeEligibleForNew(Node node) {
		if (node == null || !(node.getImpl() instanceof Task)) {
			return true;
		}
		Task task = (Task) node.getImpl();
		if (task instanceof SubProj) {
			Project project = task.getOwningProject();
			return project == null || !project.isReadOnly();
		}
		return !task.isReadOnly();
	}


	public void deleteNodes(List<Node> nodes){
		if (!isAllowedAction(nodes,false)) return;
		getModel().remove(nodes,NodeModel.NORMAL);
	}
	public void cutNodes(List<Node> nodes){
		if (!isAllowedAction(nodes,false)) return;
		List<Node> newNodes=getModel().cut(nodes,NodeModel.NORMAL);
		nodes.clear();
		nodes.addAll(newNodes);
	}
	public void copyNodes(List<Node> nodes){
		List<Node> newNodes=getModel().copy(nodes,NodeModel.NORMAL);
		nodes.clear();
		nodes.addAll(newNodes);
	}
	public boolean pasteNodes(Node parent,List<Node> nodes,int position){
		return pasteNodes(parent,nodes,position, () -> { });
	}
	@Override
	public boolean pasteNodes(Node parent,List<Node> nodes,int position,Runnable committed){
		if (getModel().getDataFactory() instanceof Project project && project.isReadOnly()) return false;
		if (!isAllowedAction(parent,true)) return false;
		getModel().paste(parent,nodes,position,NodeModel.NORMAL,committed);
		return true;
	}

	public void addNodes(Node sibling,List<Node> nodes){
		getModel().addBefore(sibling,nodes,NodeModel.NORMAL);
	}

	public boolean isTaskOrderEditable(){
		if (getModel().getDataFactory() instanceof Project project && project.isReadOnly()) return false;
		var transformer=((NodeCacheTransformer)visibleNodes.getTransformer()).getTransformer();
		return transformer.isNoneFilter()&&transformer.getColumnFilter()==null&&transformer.isNoneSorter()&&transformer.isNoneGrouper();
	}

	public boolean canMoveNodes(List<GraphicNode> nodes,int direction){
		if (!isTaskOrderEditable()||nodes==null||nodes.isEmpty()||!isAllowedActionQuietly(nodes,false)) return false;
		List<Node> validNodes=validBaseNodes(nodes);
		return !validNodes.isEmpty()&&getModel().canMoveSelectedNodes(validNodes,direction);
	}

	public boolean moveNodes(List<GraphicNode> nodes,int direction){
		if (!canMoveNodes(nodes,direction)||!isAllowedAction(nodes,false)) return false;
		return getModel().moveSelectedNodes(validBaseNodes(nodes),direction,NodeModel.NORMAL);
	}

	public boolean canRelocateNodes(List<GraphicNode> nodes,Node anchor,boolean after){
		return resolveRelocationTarget(nodes,anchor,after,false)!=null;
	}

	public boolean relocateNodes(List<GraphicNode> nodes,Node anchor,boolean after){
		RelocationTarget target=resolveRelocationTarget(nodes,anchor,after,true);
		return target!=null&&getModel().relocate(target.nodes,target.parent,target.position,NodeModel.NORMAL);
	}

	private RelocationTarget resolveRelocationTarget(List<GraphicNode> nodes,Node anchor,boolean after,boolean showReadOnlyAlert){
		if (!isTaskOrderEditable()||nodes==null||nodes.isEmpty()||anchor==null||anchor.getParent()==null) return null;
		if (!(showReadOnlyAlert?isAllowedAction(nodes,false):isAllowedActionQuietly(nodes,false))) return null;
		Node destination=(Node)anchor.getParent();
		if (!(showReadOnlyAlert?isAllowedAction(destination,true):isAllowedActionQuietly(destination,true))) return null;
		List<Node> validNodes=validBaseNodes(nodes);
		if (validNodes.isEmpty()) return null;
		List<Node> roots=new ArrayList<>(validNodes.size());
		HierarchyUtils.extractParents(validNodes,roots);
		Node sourceParent=(Node)roots.get(0).getParent();
		if (sourceParent==null||getModel().getHierarchy().getLevel(sourceParent)!=getModel().getHierarchy().getLevel(destination))
			return null;
		int position=destination.getIndex(anchor)+(after?1:0);
		for (Node node:roots){
			if (node.getParent()==destination&&destination.getIndex(node)<position) position--;
		}
		return getModel().canRelocate(validNodes,destination,position)
			?new RelocationTarget(validNodes,destination,position):null;
	}

	/** Returns the caller's graphic nodes as base nodes in the same order, without mutating the caller's list. */
	private List<Node> validBaseNodes(List<GraphicNode> nodes){
		List<Node> baseNodes=new ArrayList<>(nodes.size());
		for (GraphicNode node:nodes) baseNodes.add(node.getNode());
		return TransformList.getNotVoidFilter().filterList(baseNodes);
	}

	private boolean isAllowedActionQuietly(List<?> nodes,boolean checkForROSubproject){
		if (nodes==null) return true;
		for (Object value:nodes){
			if (value instanceof GraphicNode) value=((GraphicNode)value).getNode();
			if (value instanceof Node&&!isAllowedActionQuietly((Node)value,checkForROSubproject)) return false;
		}
		return true;
	}

	private boolean isAllowedActionQuietly(Node node,boolean isParent){
		if (node==null||!(node.getImpl() instanceof Task task)) return true;
		if (task instanceof SubProj subproject){
			Project project=isParent?subproject.getSubproject():task.getOwningProject();
			return project==null||!project.isReadOnly();
		}
		return !task.isReadOnly();
	}

	private static final class RelocationTarget{
		private final List<Node> nodes;
		private final Node parent;
		private final int position;
		private RelocationTarget(List<Node> nodes,Node parent,int position){
			this.nodes=nodes;
			this.parent=parent;
			this.position=position;
		}
	}


	public void expandNodes(List<GraphicNode> nodes, boolean expand){
		if (nodes == null) return;

		for (GraphicNode gnode : nodes) {
			if (expand && !gnode.isFetched()) // for subprojects
				gnode.fetch();

			if (gnode.isCollapsed() == expand)
				changeCollapsedState(gnode);
		}
	}

	public void indentNodes(List<GraphicNode> nodes){
		if (nodes==null) return;
		if (!isAllowedAction(nodes,false)) return;
		List<Node> validNodes=validBaseNodes(nodes);
		if (validNodes.size()>0) getModel().indent(validNodes,1,NodeModel.NORMAL);
	}

	public void outdentNodes(List<GraphicNode> nodes){
		if (nodes==null) return;
		if (!isAllowedAction(nodes,false)) return;
		List<Node> validNodes=validBaseNodes(nodes);
		if (validNodes.size()>0) getModel().indent(validNodes,-1,NodeModel.NORMAL);
	}

	public int getLevel(GraphicNode node){
		NodeCacheTransformer transformer=(NodeCacheTransformer)visibleNodes.getTransformer();
		return transformer.getDisplayLevel(node);
	}
	private int treeLevel(GraphicNode node) {
		return node == getRoot() ? 0 : getLevel(node);
	}
	public int getPertLevel(GraphicNode node){
		return node.getPertLevel();
	}
	public void setPertLevel(GraphicNode node,int level){
		node.setPertLevel(level);
	}




    public VisibleDependencies getVisibleDependencies() {
        return visibleDependencies;
    }
    public VisibleNodes getVisibleNodes() {
        return visibleNodes;
    }

    public boolean isReceiveEvents(){
    	return reference.isReceiveEvents();
    }
    public void setReceiveEvents(boolean receiveEvents){
    	reference.setReceiveEvents(receiveEvents);
    }




    //TreeModel
	private List<GraphicNode> rootChildren() {
		RevisionedProjectionIndex projection = visibleNodes.getProjectionIndex();
		if (rootChildrenProjection != projection) {
			List<GraphicNode> children = new ArrayList<>();
			for (GraphicNode node : projection.nodes()) {
				int level = treeLevel(node);
				if (level <= 0) break;
				if (level == 1) children.add(node);
			}
			rootChildren = children;
			rootChildrenProjection = projection;
		}
		return rootChildren;
	}
	/** Advances {@code i} past {@code target} and returns it (the root is returned without advancing), or {@code null}. */
	private GraphicNode findNode(ListIterator<GraphicNode> i, Object target) {
		if (target==getRoot()) return (GraphicNode)getRoot();
		while (i.hasNext()){
			GraphicNode node=i.next();
			if (node==target) return node;
		}
		return null;
	}
	public Object getChild(Object obj, int index) {
		if (obj == getRoot()) {
			List<GraphicNode> children = rootChildren();
			return index >= 0 && index < children.size() ? children.get(index) : null;
		}
		ListIterator<GraphicNode> i=visibleNodes.getProjectionIndex().nodes().listIterator();
		GraphicNode ref=findNode(i,obj);
		GraphicNode node;
		if (ref==null) return null;
		int count=0;
		while (i.hasNext()){
			node=i.next();
			if (treeLevel(node)<=treeLevel(ref)) break;
			else if (treeLevel(node)==treeLevel(ref)+1){
				if (count==index) return node;
				count++;
			}
		}
		return null;
	}
	public int getChildCount(Object obj) {
		if (obj == getRoot()) return rootChildren().size();
		ListIterator<GraphicNode> i=visibleNodes.getProjectionIndex().nodes().listIterator();
		GraphicNode ref=findNode(i,obj);
		GraphicNode node;
		int count=0;
		if (ref!=null)
		while (i.hasNext()){
			node=i.next();
			if (treeLevel(node)<=treeLevel(ref)) break;
			else if (treeLevel(node)==treeLevel(ref)+1) count++;
		}
		return count;
	}
	public int getIndexOfChild(Object parent, Object child) {
		if (parent == getRoot()) return rootChildren().indexOf(child);
		ListIterator<GraphicNode> i=visibleNodes.getProjectionIndex().nodes().listIterator();
		GraphicNode ref=findNode(i,parent);
		GraphicNode node;
		if (ref==null) return -1;
		int count=0;
		while (i.hasNext()){
			node=i.next();
			if (treeLevel(node)<=treeLevel(ref)) break;
			else if (treeLevel(node)==treeLevel(ref)+1){
				if (node==child) return count;
				count++;
			}
		}
		return -1;
	}
	public Object getRoot() {
		return reference.getRoot();
	}
	public boolean isLeaf(Object obj) {
		ListIterator<GraphicNode> i=visibleNodes.getProjectionIndex().nodes().listIterator();
		GraphicNode ref=findNode(i,obj);
		GraphicNode node;
		if (ref==null) return true;
		if (i.hasNext()){
			node=i.next();
			if (treeLevel(node)>treeLevel(ref)) return false;
			else return true;
		}
		return true;
	}
	public void valueForPathChanged(TreePath path, Object obj) {
	}

//TreeModel events
	protected EventListenerList treeModelListenerList = new EventListenerList();

	public void addTreeModelListener(TreeModelListener l) {
		treeModelListenerList.add(TreeModelListener.class, l);
	}
	public void removeTreeModelListener(TreeModelListener l) {
		treeModelListenerList.remove(TreeModelListener.class, l);
	}


	 protected void fireTreeModelUpdate(Object source) {
			Object[] listeners = treeModelListenerList.getListenerList();
			TreeModelEvent e = null;
			for (int i = listeners.length - 2; i >= 0; i -= 2) {
				if (listeners[i] == TreeModelListener.class) {
					if (e == null) {
						e = new TreeModelEvent(source,new Object[]{getRoot()});
					}
					((TreeModelListener) listeners[i + 1]).treeStructureChanged(e);
				}
			}
		}

	    public void graphicNodesCompositeEvent(CompositeCacheEvent e){
	    	fireTreeModelUpdate(this);
	    }



}


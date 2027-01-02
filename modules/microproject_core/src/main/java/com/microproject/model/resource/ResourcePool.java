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
package com.microproject.model.resource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.Collections;
import java.util.List;
import java.util.function.LongSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.microproject.configuration.Settings;
import com.microproject.document.Document;
import com.microproject.document.ObjectEvent;
import com.microproject.document.ObjectEventManager;
import com.microproject.document.ObjectSelectionEventManager;
import com.microproject.node.Node;
import com.microproject.node.NodeList;
import com.microproject.node.NodeFactory;
import com.microproject.node.hierarchy.NodeHierarchy;
import com.microproject.model.assignment.Assignment;
import com.microproject.transaction.ModelMemento;
import com.microproject.node.OutlineCollection;
import com.microproject.node.OutlineCollectionImpl;
import com.microproject.node.model.AssignmentNodeModel;
import com.microproject.node.model.NodeModel;
import com.microproject.node.model.NodeModelDataFactory;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.task.Project;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.transaction.MultipleTransactionManager;
import com.microproject.transaction.MultipleTransaction;
import com.microproject.undo.DataFactoryUndoController;


/**
 *
 */
public class ResourcePool implements Document, NodeModelDataFactory {
	private static final Logger logger = Logger.getLogger(ResourcePool.class.getName());
	private String name = "";
    private final ArrayList<Resource> resourceList = new ArrayList<>();
	private final List<Project> projects = new ArrayList<>();
	private ObjectEventManager objectEventManager = new ObjectEventManager();
	private transient MultipleTransactionManager multipleTransactionManager = new MultipleTransactionManager();
	private long resourceIdCounter = 0;
	private transient volatile long coordinationRevision;
	private WorkingCalendar defaultCalendar;
    private static volatile ResourcePool globalPool;
    private static final java.util.Set<TentativePool> tentativePools =
        java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    static synchronized void retireGlobalPool(ResourcePool retired, ResourcePool replacement) {
        if (globalPool == retired) globalPool = replacement;
        // A predecessor can close while a provisional import is current.
        // Never revive the retired owner on a later abort.
        for (TentativePool token : tentativePools)
            if (token.previous == retired) token.previous = replacement;
    }
	private static synchronized void setGlobalPool(ResourcePool pool) {
		globalPool = pool;
	}
	protected ResourcePool(String name,DataFactoryUndoController undo) {
		this(name, undo, true);
	}

	private ResourcePool(String name, DataFactoryUndoController undo, boolean publish) {
		this.name = name;
		if (publish) setGlobalPool(this);
		defaultCalendar = CalendarService.getInstance().getDefaultInstance();
		undoController=undo;
		
	}
	public static ResourcePool createRourcePool(String name,DataFactoryUndoController undo) {
		ResourcePool pool=new ResourcePool(name,undo);
		pool.initializeOutlines();
		return pool;
	}
	
	/**
	 * Scope a provisional importer pool that may be rejected before document
	 * admission. An abort restores the exact predecessor only while the
	 * provisional pool is still current. It cannot displace a later owner.
	 */
	public static TentativePool createTentativePool(String name, DataFactoryUndoController undo) {
		ResourcePool pool = new ResourcePool(name, undo, false);
		TentativePool token;
		synchronized (ResourcePool.class) {
			token = new TentativePool(pool, globalPool);
			tentativePools.add(token);
			globalPool = pool;
		}
		try {
			pool.initializeOutlines();
			return token;
		} catch (RuntimeException | Error failure) {
			token.close();
			throw failure;
		}
	}

	public static final class TentativePool implements AutoCloseable {
		private final ResourcePool pool;
		private ResourcePool previous;
		private boolean closed;
		private boolean committed;

		private TentativePool(ResourcePool pool, ResourcePool previous) {
			this.pool = pool;
			this.previous = previous;
		}

		public ResourcePool pool() { return pool; }

		public void commit() {
			synchronized (ResourcePool.class) {
				if (closed) throw new IllegalStateException("Tentative resource pool already closed");
				committed = true;
			}
		}

		@Override
		public void close() {
			synchronized (ResourcePool.class) {
				if (closed) return;
				closed = true;
				tentativePools.remove(this);
				if (!committed) {
					// Rewrite only live tokens; a closed token never leaves a
					// persistent retention chain in a retired model.
					for (TentativePool token : tentativePools)
						if (token.previous == pool) token.previous = previous;
					if (globalPool == pool) globalPool = previous;
				}
				previous = null;
			}
		}
	}

    private transient HashMap<Long,Resource> idMap = null;
	public Resource findById(long id) {
		return ProjectMutationState.coordinated(() -> {
			if (idMap == null) {
				idMap = HashMap.newHashMap(resourceList.size());
				for (Resource resource : resourceList)
					idMap.put(resource.getUniqueId(), resource);
			}
			return idMap.get(id);
		});
	}
	public void initializeId(Resource resource) {
		ProjectMutationState.coordinated(() -> {
			long id;
			do {
				id = ++resourceIdCounter;
			} while (containsResourceId(id, resource));
			resource.setId(id);
			idMap = null;
			advanceCoordinationRevisionCoordinated();
		});
	}

	private boolean containsResourceId(long id, Resource excluded) {
		for (Resource resource : resourceList) {
			if (resource != excluded && resource.getId() == id)
				return true;
		}
		return false;
	}
	
	public void initializeOutlines(){
		int count=Settings.numHierarchies();
		for (int i=0;i<count;i++){
			NodeModel model=(NodeModel) resourceOutlines.getOutline(i);
			if (model==null) continue;
			if (model instanceof AssignmentNodeModel aModel){
				aModel.setDocument(this);
			}
			initOutline(model);
		}
	}
	
	
	public void addAndInitializeId(Resource resource) {
		ProjectMutationState.coordinated(() -> {
			add(resource);
			initializeId(resource);
		});
	}
	public void add(Resource resource) {
		ProjectMutationState.coordinated(() -> {
			if (containsResourceIdentity(resource)) return;
			resourceList.add(resource);
			resourceIdCounter = Math.max(resourceIdCounter, resource.getId());
			idMap = null;
			advanceCoordinationRevisionCoordinated();
		});
	}

	/** Registers an imported resource ID without allowing a later allocation to reuse it. */
	public void setResourceUniqueId(Resource resource, long uniqueId) {
		if (resource == null || uniqueId < 1L) throw new IllegalArgumentException("Invalid resource unique ID");
		ProjectMutationState.coordinated(() -> {
			boolean changed = resource.getUniqueId() != uniqueId;
			if (changed) resource.setUniqueId(uniqueId);
			resourceIdCounter = Math.max(resourceIdCounter, uniqueId);
			if (changed) {
				idMap = null;
				advanceCoordinationRevisionCoordinated();
			}
		});
	}

	/**
	 * Old documents can hold negative resource UIDs, which a native file renumbers. A resource shared with an open
	 * document would then come back from its own file as another one (#4126).
	 */
	public void replaceUnsavableUniqueIds(LongSupplier newIds) {
		ProjectMutationState.coordinated(() -> {
			for (Resource resource : resourceList) {
				if (!(resource instanceof ResourceImpl implementation) || implementation.isDefault()
						|| resource.getUniqueId() >= 0L) continue;
				implementation.getGlobalResource().replaceUnsavableUniqueId(newIds.getAsLong());
				idMap = null;
			}
		});
	}
	public void remove(Resource resource) {
		ProjectMutationState.coordinated(() -> {
			if (removeResourceIdentity(resource)) {
				idMap = null;
				advanceCoordinationRevisionCoordinated();
			}
		});
	}
	
	public ResourceImpl newResourceInstance() {
		EnterpriseResource globalResource = new EnterpriseResource(isLocal(),this);
		ResourceImpl newOne = new ResourceImpl(globalResource);
		
		addAndInitializeId(newOne);
		return newOne;
	}
	
	public Resource createScriptedResource() {
		Resource res = newResourceInstance();
		resourceOutlines.addToAll(res,null); // update all node models 
		return res;
	}
	/**
	 * @return Returns the resourceList.
	 */
	public List<Resource> getResourceList() {
		return ProjectMutationState.coordinated(() -> List.copyOf(resourceList));
	}
	
	public static Resource findResourceByName(Object idObject, Object resourcePoolObject) {
		String id = (String)idObject;
		for (Resource resource : ((ResourcePool)resourcePoolObject).getResourceList()) {
			if (resource.getName().equals(id))
				return resource;
		}
		return null;
	}
	public static Resource findResourceByInitials(Object idObject, Object resourcePoolObject) {
		int id = ((Integer)idObject).intValue();
		for (Resource resource : ((ResourcePool)resourcePoolObject).getResourceList()) {
			if (resource.getId() == id)
				return resource;
		}
		return null;
	}
	
	private OutlineCollection resourceOutlines = new OutlineCollectionImpl(Settings.numHierarchies(),this); 
	
	public NodeModel getResourceOutline() {
		NodeModel model=(NodeModel) resourceOutlines.getOutline();
		return model;
	}
	public NodeModel getResourceOutline(int outlineNumber) {
		NodeModel model=(NodeModel) resourceOutlines.getOutline(outlineNumber);
		return model;
	}
	
	public void addToDefaultOutline(Node parentNode, Node childNode) {
		resourceOutlines.addToDefaultOutline(parentNode,childNode);
	}
	public void addToDefaultOutline(Node parentNode, Node childNode,int position,boolean event) {
		resourceOutlines.addToDefaultOutline(parentNode,childNode,position,event);
	}
	public Object createUnvalidatedObject(NodeModel nodeModel, Object parent) {
		EnterpriseResource globalResource = new EnterpriseResource(isLocal(),this);
		ResourceImpl newOne = new ResourceImpl(globalResource);
		newOne.getGlobalResource().setMaster(isMaster());
		newOne.getGlobalResource().setLocal(isLocal());
		addUnvalidatedObject(newOne,nodeModel,parent);
		return newOne;
	}
	public void addUnvalidatedObject(Object object, NodeModel nodeModel, Object parent) {
	}
	public void validateObject(Object newlyCreated, NodeModel nodeModel, Object eventSource, Object hierarchyInfo,boolean isNew) {
		if (!(newlyCreated instanceof Resource)) return;// avoids VoidNodes
		ProjectMutationState.coordinated(() -> {
			Resource resource=(Resource)newlyCreated;
			((ResourceImpl)resource).getGlobalResource().setResourcePool(this);
			add(resource);
			if (isNew) initializeId(resource);
			resourceOutlines.addToAll(newlyCreated,nodeModel); // update all node models except the one passed in
		});
	}
	public void remove(Object toRemove, NodeModel nodeModel,boolean deep,boolean undo,boolean removeDependencies){
		ProjectMutationState.coordinated(() -> {
			remove((Resource)toRemove);
			resourceOutlines.removeFromAll(toRemove,nodeModel); // update all node models except the one passed in
		});
	}

	public void addProject(Project project) {
		ProjectMutationState.coordinated(() -> {
			if (containsProjectIdentity(project)) return;
			projects.add(project);
			advanceCoordinationRevisionCoordinated();
		});
	}
	public void removeProject(Project project) {
		ProjectMutationState.coordinated(() -> {
			if (removeProjectIdentity(project)) advanceCoordinationRevisionCoordinated();
		});
	}
	/** Revision for shared-pool membership and assignment publication, independent of any project. */
	public long getCoordinationRevision() {
		return coordinationRevision;
	}
	public long advanceCoordinationRevision() {
		return ProjectMutationState.coordinated(this::advanceCoordinationRevisionCoordinated);
	}
	private long advanceCoordinationRevisionCoordinated() {
		return ProjectMutationState.coordinatedRevision(this, () -> ++coordinationRevision,
			value -> coordinationRevision = value);
	}

	/**
	 * Transfers the projection of the resources already moved in the authoritative list.
	 * The caller owns both pools and the rollback snapshot. Existing destination nodes keep
	 * their position; a replaced resource gets a new node, not an old history identity.
	 */
	void transferSharedResourceOutlines(ResourcePool source, Map<Resource, Resource> replacements) {
		Set<Resource> members = Collections.newSetFromMap(new IdentityHashMap<>());
		members.addAll(resourceList);
		for (int i = 0; i < Settings.numHierarchies(); i++) {
			NodeModel from = source.getResourceOutline(i), to = getResourceOutline(i);
			List<Node> oldSource = resourceNodes(from), oldDest = resourceNodes(to);
			for (Node node : oldDest) {
				Resource resource = (Resource) node.getImpl();
				Resource winner = replacements.get(resource);
				if (winner == null || winner == resource || members.contains(resource)) continue;
				Node parent = (Node) node.getParent();
				if (parent == null) continue;
				Node replacement = NodeFactory.getInstance().createNode(winner);
				to.add(parent, replacement, parent.getIndex(node), NodeModel.SILENT);
				for (Node child : childSnapshot(to, node))
					to.getHierarchy().move(child, replacement, NodeModel.SILENT);
				to.remove(node, NodeModel.SILENT, false);
			}
			for (Node node : oldSource) {
				Resource sourceResource = (Resource) node.getImpl();
				Resource winner = replacements.getOrDefault(sourceResource, sourceResource);
				if (!members.contains(winner) || to.search(winner) != null) continue;
				Node parent = null;
				if (node.getParent() instanceof Node oldParent && oldParent.getImpl() instanceof Resource parentResource)
					parent = to.search(replacements.getOrDefault(parentResource, parentResource));
				to.add(parent, NodeFactory.getInstance().createNode(winner), NodeModel.SILENT);
			}
			// Some importers register list entries before adding an outline row.
			for (Resource resource : resourceList)
				if (to.search(resource) == null) to.add(NodeFactory.getInstance().createNode(resource), NodeModel.SILENT);
			// Source is emptied by the completed list transfer. Descendant resources are
			// carried by their original relative parent above before removing source branches.
			for (Node node : oldSource)
				if (from.search(node.getImpl()) == node && node.getParent() != null
						&& !source.containsResourceIdentity((Resource) node.getImpl()))
					from.remove(node, NodeModel.SILENT, false);
			for (Node node : resourceNodes(to)) {
				Resource resource = (Resource) node.getImpl();
				Set<Assignment> expected = Collections.newSetFromMap(new IdentityHashMap<>());
				for (Object value : resource.getAssignments())
					if (value instanceof Assignment assignment && !assignment.isDefault()) expected.add(assignment);
				for (Node child : childSnapshot(to, node))
					if (child.getImpl() instanceof Assignment assignment && !expected.remove(assignment))
						to.remove(child, NodeModel.SILENT, false);
				int position = 0;
				for (Object value : resource.getAssignments())
					if (value instanceof Assignment assignment && expected.remove(assignment))
						to.add(node, NodeFactory.getInstance().createNode(assignment), position++, NodeModel.SILENT);
			}
		}
	}

	private static List<Node> childSnapshot(NodeModel model, Node node) {
		var children = model.getHierarchy().getChildren(node);
		return children == null ? List.of() : List.copyOf(children);
	}

	private static List<Node> resourceNodes(NodeModel model) {
		List<Node> result = new ArrayList<>();
		model.iterator().forEachRemaining(node -> { if (node.getImpl() instanceof Resource) result.add(node); });
		return result;
	}

	/** Removes the resource-outline row of a booking that no longer counts, leaving its task untouched. */
	public void retireAssignmentProjection(Assignment assignment, boolean notifyRemoval) {
		Set<NodeModel> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		for (int i = 0; i < Settings.numHierarchies(); i++) {
			NodeModel outline = getResourceOutline(i);
			if (!(outline instanceof AssignmentNodeModel projection) || !seen.add(outline)) continue;
			Node node = outline.search(assignment);
			if (node == null || node.getImpl() != assignment || node.getParent() == null) continue;
			// Projection-only removal: EVENT would invoke AssignmentService and mutate the retired task.
			projection.remove(node, NodeModel.SILENT, false, false);
			if (notifyRemoval) ProjectMutationState.publishAfterAllScopes(() -> outline.getHierarchy().fireRemoval(new Node[]{node}));
		}
	}

	/** Publish only after both owners and their projections have committed. */
	void publishResourceOutlineChange() {
		for (NodeModel model : ((OutlineCollectionImpl) resourceOutlines).getOutlines())
			if (model != null) model.getHierarchy().fireUpdate();
	}

	/** Captures the identity-preserving mutable state needed by a shared-pool transaction. */
	public PoolState captureSharedPoolState() {
		return ProjectMutationState.coordinated(() -> new PoolState(List.copyOf(resourceList), List.copyOf(projects),
			resourceIdCounter, coordinationRevision,
			ModelMemento.capture(java.util.Arrays.asList(((OutlineCollectionImpl) resourceOutlines).getOutlines()), value ->
				value instanceof NodeModel || value instanceof NodeHierarchy || value instanceof Node
				|| value instanceof java.util.Collection<?> || value instanceof java.util.Map<?, ?> || value.getClass().isArray())));
	}

	/** Restores a previously captured shared-pool state without publishing intermediate revisions. */
	public void restoreSharedPoolState(PoolState state) {
		ProjectMutationState.coordinated(() -> {
			resourceList.clear(); resourceList.addAll(state.resources());
			projects.clear(); projects.addAll(state.projects());
			state.outlineState().restore();
			resourceIdCounter = state.resourceIdCounter();
			coordinationRevision = state.coordinationRevision();
			idMap = null;
			for (Resource resource : resourceList)
				if (resource instanceof ResourceImpl implementation) implementation.getGlobalResource().setResourcePool(this);
		});
	}

	public record PoolState(List<Resource> resources, List<Project> projects, long resourceIdCounter,
		long coordinationRevision, ModelMemento outlineState) { }
	private boolean containsResourceIdentity(Resource expected) {
		for (Resource resource : resourceList)
			if (resource == expected) return true;
		return false;
	}
	private boolean removeResourceIdentity(Resource expected) {
		for (int index = 0; index < resourceList.size(); index++) {
			if (resourceList.get(index) == expected) {
				resourceList.remove(index);
				return true;
			}
		}
		return false;
	}
	private boolean containsProjectIdentity(Project expected) {
		for (Project project : projects)
			if (project == expected) return true;
		return false;
	}
	private boolean removeProjectIdentity(Project expected) {
		for (int index = 0; index < projects.size(); index++) {
			if (projects.get(index) == expected) {
				projects.remove(index);
				return true;
			}
		}
		return false;
	}
	
	/**
	 * @return Returns the projects.
	 */
	public List<Project> getProjects() {
		return ProjectMutationState.coordinated(() -> List.copyOf(projects));
	}
	/**
	 * @param listener
	 */
	public void addObjectListener(ObjectEvent.Listener listener) {
		objectEventManager.addListener(listener);
	}
	/**
	 * @param listener
	 */
	public void removeObjectListener(ObjectEvent.Listener listener) {
		objectEventManager.removeListener(listener);
	}	

	public ObjectEventManager getObjectEventManager() {
		return objectEventManager;
	}
	public void fireUpdateEvent(Object source, Object object) {
		objectEventManager.fireUpdateEvent(source,object);
	}
	
	
	public String toString() {
		return name;
	}	
	
	/**
	 * @return Returns the name.
	 */
	public String getName() {
		return name;
	}
	/**
	 * @param name The name to set.
	 */
	public void setName(String name) {
		this.name = name;
	}

	public int fireMultipleTransaction(int id, boolean begin) {
		if (multipleTransactionManager == null)
			multipleTransactionManager = new MultipleTransactionManager();
		return multipleTransactionManager.fire(this, id, begin);
	}

	/** Returns this pool's open multiple-transaction nesting depth. */
	public int getMultipleTransactionDepth() {
		return multipleTransactionManager == null ? 0 : multipleTransactionManager.getDepth();
	}

	public void addMultipleTransactionListener(MultipleTransaction.Listener listener) {
		if (multipleTransactionManager == null)
			multipleTransactionManager = new MultipleTransactionManager();
		multipleTransactionManager.addListener(listener);
	}

	public void removeMultipleTransactionListener(MultipleTransaction.Listener listener) {
		if (multipleTransactionManager != null)
			multipleTransactionManager.removeListener(listener);
	}
	
	

	
	
	
	/**
	 * @return Returns the defaultCalendar.
	 */
	public final WorkCalendar getDefaultCalendar() {
		return defaultCalendar;
	}
	
	public ArrayList<WorkingCalendar> extractCalendars() {
		return WorkingCalendar.extractCalendars(resourceList);
	}
	
	private transient boolean isDirty=false;
	public final boolean isGroupDirty() {
		return isDirty;
	}
	public final void setGroupDirty(boolean isDirty) {
		logger.log(Level.FINE, "ResourcePool.setGroupDirty({0})", isDirty);
		this.isDirty = isDirty;
		if (isDirty)
		for (Project project : getProjects()){
			project.setGroupDirty(true);
		}
	}
	
	protected boolean master;
	public boolean isMaster() {
		return master;
	}

	public void setMaster(boolean master) {
		this.master = master;
		updateOutlineTypes();
	}
	protected boolean local;
	public boolean isLocal() {
		return local;
	}

	public void setLocal(boolean local) {
		this.local = local;
		updateOutlineTypes();
	}
	
	
	public void updateOutlineTypes(){
		NodeModel[] models=((OutlineCollectionImpl) resourceOutlines).getOutlines();
		for (int i=0;i<models.length;i++){
			initOutline(models[i]);
		}
	}
	public void initOutline(NodeModel nodeModel){
		if (nodeModel!=null){
			nodeModel.setLocal(local);
			nodeModel.setMaster(master);			
		}
	}
	
	//Undo
	protected transient DataFactoryUndoController undoController;
	public DataFactoryUndoController getUndoController() {
		return undoController;
	}

	/** No new pool-owned user edit can be recorded after its exact history owner has closed. */
	public boolean hasRetiredHistoryOwner() {
		return undoController != null && undoController.isOwnerRetired();
	}

	public void setUndoController(DataFactoryUndoController undoController) {
		this.undoController = undoController;
	}

	/** After accepted close, detach the exact retired original history from the live pool.
	 * The closed document still owns its disabled controller and original edit identities. */
	public void detachClosedHistoryOwner(Project closed, DataFactoryUndoController expected,
			boolean formerDirectShareOwner) {
		ProjectMutationState.coordinated(() -> {
			if (expected == null || undoController != expected || !expected.isOwnerRetired()
					|| expected.getDataFactory() != closed || projects.isEmpty()
					|| projects.stream().anyMatch(project -> project == closed)) return;
			var boundary = DataFactoryUndoController.retiredPoolBoundary(formerDirectShareOwner);
			undoController = boundary;
			// Do not instantiate missing outlines or change any separately owned controller.
			for (NodeModel outline : ((OutlineCollectionImpl) resourceOutlines).getOutlines())
				if (outline != null && outline.getUndoController() == expected)
					outline.setUndoController(boundary);
		});
	}

	public void rollbackUnvalidated(NodeModel nodeModel, Object object) {
	}
	public NodeModelDataFactory getFactoryToUseForChildOfParent(Object impl) {
		return this;
	}

	public void setAllChildrenDirty(boolean dirty) {
	}

	
	public boolean containsAssignments(){return true;}

	public static final Object[] userResources() {
		ResourcePool pool = globalPool;
		if (pool == null) return new Object[0];
		List<Resource> resources = pool.getResourceList();
		ArrayList<Resource> result = new ArrayList<>(resources.size());
		for (Resource resource : resources) {
			if (resource.isUser())
				result.add(resource);
		}
		return result.toArray();
	}
	public static final Resource findResource(String name) {
		ResourcePool pool = globalPool;
		return pool == null ? null : findResourceByName(name, pool);
	}
	public List<Resource> getChildrenResoures(Resource parent) {
		NodeModel resourceModel = getResourceOutline();
		Node node = resourceModel.search(parent);
		List<?> children = NodeList.nodeListToImplList(resourceModel.getChildren(node));
		List<Resource> resources = new ArrayList<>(children.size());
		for (Object child : children) {
			resources.add((Resource) child);
		}
		return resources;
	}
	public Resource getRbsParentResource(Resource child) {
		NodeModel resourceModel = getResourceOutline();
		Node node = resourceModel.search(child);
		Node parent = resourceModel.getParent(node);
		if (parent == null || parent.isVoid())
			return null;
		return (Resource)parent.getImpl();
	}
	public void setLocalParent(Resource child, Resource parent) {
		Node childNode = getResourceOutline().search(child);
		Node parentNode = parent == null ? null : getResourceOutline().search(parent);
		setLocalParent(childNode,parentNode);
	}

	public void setLocalParent(Node childNode, Node parentNode) {
		Resource child = (Resource) childNode.getImpl();
		Resource parent = (Resource) (parentNode == null ? null : parentNode.getImpl());
		if (getRbsParentResource(child) == parent)
			return;
		ArrayList<Node> temp = new ArrayList<>(1);
		temp.add(childNode);
		getResourceOutline().move(parentNode, temp, -1,NodeModel.NORMAL);
	}
	public ObjectSelectionEventManager getObjectSelectionEventManager() {
		return null;
	}
}


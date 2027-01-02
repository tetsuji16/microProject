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
package com.microproject.model.task;

import java.util.ArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.Collection;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.function.Predicate;
import java.util.logging.Logger;

import com.microproject.document.Document;
import com.microproject.document.ObjectEventManager;
import com.microproject.document.ObjectSelectionEventManager;
import com.microproject.document.ObjectEvent.Listener;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.node.model.NodeModel;
import com.microproject.node.model.NodeModelDataFactory;
import com.microproject.node.model.NodeModelFactory;
import com.microproject.node.summaries.DeepChildSearcher;
import com.microproject.job.Job;
import com.microproject.job.JobRunnable;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.session.SessionFactory;
import com.microproject.i18n.Messages;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.UiDispatch;

/**
 *
 */
public class Portfolio implements Document, NodeModelDataFactory {
	private static final Logger logger = Logger.getLogger(Portfolio.class.getName());
	NodeModel nodeModel;
	ObjectEventManager objectEventManager;
	private transient ObjectSelectionEventManager objectSelectionEventManager = new ObjectSelectionEventManager();
	boolean creating = false;
	private transient boolean dirty;
	private Runnable afterProjectMembershipReplacement = () -> {};
	private Runnable afterExternalTaskRebinding = () -> {};
	private Runnable afterSharedResourcePoolResolution = () -> {};
	ProjectFactory projectFactory = null;
	private final List<ReplacementGuard> replacementGuards = new java.util.concurrent.CopyOnWriteArrayList<>();
	/**
	 *
	 */
	public Portfolio(ProjectFactory projectFactory) {
		super();
		this.projectFactory = projectFactory;
		objectEventManager = new ObjectEventManager();
		nodeModel = NodeModelFactory.getInstance().createNodeModel(this);
		nodeModel.getHierarchy().setNbEndVoidNodes(0);
	}

	public Project findByUniqueId(long uniqueId) {
		return (Project) DeepChildSearcher.searchForUniqueId(nodeModel,uniqueId);
	}

	private class ResourcePoolFinder implements Predicate<Object> {
		public boolean test(Object arg) {
			Project project = (Project)arg;
			if (project.isMaster() && !project.isReadOnly())
				return true;
			return false;
		};
	}

	public boolean isResourcePoolOpenAndWritable() {
		Project p = (Project) DeepChildSearcher.search(nodeModel,new ResourcePoolFinder());
		return (p != null);
	}


	/** @return false when an open project of the same name stays and {@code project} was therefore not added */
	boolean addProject(final Project project,boolean createJob,boolean verify) {
		return addProject(project, createJob, verify, java.util.Set.of());
	}

	/** A loaded child cannot replace a document that is displaying its enclosing linked branch. */
	boolean addLinkedProject(Project child, Project parent) {
		return addProject(child, false, true, linkedOwners(parent));
	}

	/** Exact owner identities, not Project.equals (which compares names). */
	private static java.util.Set<Project> linkedOwners(Project parent) {
		var owners = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Project, Boolean>());
		var pending = new java.util.ArrayDeque<Project>();
		if (parent != null) pending.add(parent);
		while (!pending.isEmpty()) {
			Project project = pending.removeFirst();
			if (!owners.add(project)) continue;
			for (Object value : project.getReferringSubprojectTasks()) {
				if (!(value instanceof Task task) || !(value instanceof SubProj reference)
						|| reference.getSubproject() != project) continue;
				Project displayed = task.getProject();
				Node attached = displayed == null ? null : displayed.getTaskOutline().search(task);
				if (attached == null || attached.getImpl() != task) continue;
				Project owner = task.getOwningProject();
				if (owner != null && !owners.contains(owner)) pending.add(owner);
				if (!owners.contains(displayed)) pending.add(displayed);
			}
		}
		return owners;
	}

	private boolean addProject(final Project project, boolean createJob, boolean verify,
			java.util.Set<Project> excludedOwners) {
		if (!verify){
			_addProject(project);
			return true;
		}
		if (creating)
			return true;
		Job close = null;
		Node oldNode=nodeModel.search(project, (node, candidate) -> node instanceof Node existing
				&& existing.getImpl() instanceof Project owner && excludedOwners.contains(owner)
				? 1 : sameDocument.compare(node, candidate));
		if (oldNode!=null){
			if (!shouldReplaceExistingProject(Alert.confirm(Messages.getString("Message.projectAlreadyExists")))
					|| !mayReplace((Project)oldNode.getImpl())){
				//TODO be sure all references are removed
				return false;
			}else{
				close=getReplacementCloseJob((Project)oldNode.getImpl());
				if (close==null) return false; // The open project stays, for example after "Cancel" at its save prompt.
			}
		}

		if (!createJob){
			openInsteadOf(project, close);
			return true;
		}

		Job replaced = close;
		Job addProjectJob=new Job(SessionFactory.getInstance().getLocalSession().getJobQueue(),"addProject","Adding project...",false);
	   	addProjectJob.addSwingRunnable(new JobRunnable("Local: addProject",1.0f){
    		public Object run() throws Exception{
    			try {
    				openInsteadOf(project, replaced);
    			} catch (RuntimeException | Error failure) {
    				if (distinctProjects().stream().noneMatch(open -> open == project)) {
    					DocumentAdmission.discard(project); // Nobody can open it again.
    					objectEventManager.fireDeleteEvent(Portfolio.this, project); // A new document already has a window.
    				}
    				throw failure;
    			}
    			setProgress(1.0f);
    			return null;
    		}
    	});
		// Another project can be waiting under the same job name; that must not swallow this one.
		addProjectJob.setQueueAdmissionKey("add-project:" + project.getUniqueId());
		SessionFactory.getInstance().getLocalSession().schedule(addProjectJob);
		return true;
	}

	/** A project that could not be opened leaves the one it was to replace open. */
	private void openInsteadOf(Project project, Job close) {
		_addProject(project);
		// Do not wait here; it deadlocks the shared job queue. The new project does not depend on the result
		// either: its window can already show, and late input can still keep the open project beside it.
		if (close != null) SessionFactory.getInstance().getLocalSession().schedule(close);
	}

	/** Registers only a newly imported ordinary native MPO requested by the File/Open chooser. */
	boolean addVerifiedChooserMpo(Project candidate, Job load, BooleanSupplier stillAvailable) {
		if (!com.microproject.util.UiDispatch.isDispatchThread() || creating || load.isCanceled()) return false;
		Node previous = nodeModel.search(candidate, sameDocument);
		Project oldOwner = previous != null && previous.getImpl() instanceof Project owner ? owner : null;
		Job acceptedClose = null;
		if (previous != null) {
			if (!isCurrentTopLevelReplacement(previous, oldOwner, candidate)
					|| !shouldReplaceExistingProject(Alert.confirm(Messages.getString("Message.projectAlreadyExists")))
					|| !mayReplace(oldOwner)
					|| load.isCanceled() || !isCurrentTopLevelReplacement(previous, oldOwner, candidate)) return false;
			acceptedClose = getReplacementCloseJob(oldOwner);
			if (acceptedClose == null || acceptedClose.getJobQueue() != load.getJobQueue()) return false;
		}
		Job close = acceptedClose;
		return ProjectMutationState.coordinated(() -> {
			if (load.isCanceled() || creating || (previous == null
					? nodeModel.search(candidate, sameDocument) != null
					: !isCurrentTopLevelReplacement(previous, oldOwner, candidate)) || !stillAvailable.getAsBoolean()) return false;
			Node node = NodeFactory.getInstance().createNode(candidate);
			if (!attach(candidate, () -> {
				nodeModel.add(node, NodeModel.SILENT);
				return isExactTopLevelNode(node, candidate);
			}, () -> removeIfPresent(node), relinked -> { })) return false;
			// No close was scheduled if the candidate could not be attached. The accepted close
			// still waits behind the existing load on the same queue, with its normal semantics.
			if (close != null) close.getJobQueue().schedule(close);
			objectEventManager.fireCreateEvent(this, candidate);
			return isExactTopLevelNode(node, candidate);
		});
	}

	Node exactAttachedProjectNode(Project project) {
		if (project == null) return null;
		Node node = nodeModel.search(project);
		if (node == null || node.getImpl() != project) return null;
		for (Node ancestor = nodeModel.getParent(node); ancestor != null; ancestor = nodeModel.getParent(ancestor))
			if (ancestor == nodeModel.getHierarchy().getRoot()) return node;
		return null;
	}

	private boolean isExactTopLevelNode(Node node, Project project) {
		return exactAttachedProjectNode(project) == node && nodeModel.getParent(node) == nodeModel.getHierarchy().getRoot();
	}

	private boolean isCurrentTopLevelReplacement(Node previous, Project oldOwner, Project candidate) {
		return !creating && isExactTopLevelNode(previous, oldOwner) && nodeModel.search(candidate, sameDocument) == previous;
	}

	/** A desktop that shows open projects, and so protects their input when another project of the same name replaces them. */
	public interface ReplacementGuard {
		/**
		 * Settles input that is not in the project yet, after the user agreed to the replacement and before the
		 * project is closed; false keeps the open project.
		 */
		boolean mayReplace(Project open);
		/** @return the checks of an ordinary close of {@code open}, or null when this desktop does not show it */
		ProjectFactory.CloseView closeView(Project open);
	}

	public void addReplacementGuard(ReplacementGuard guard) {
		replacementGuards.add(guard);
	}

	public void removeReplacementGuard(ReplacementGuard guard) {
		replacementGuards.remove(guard);
	}

	private boolean mayReplace(Project open) {
		return replacementGuards.stream().allMatch(guard -> guard.mayReplace(open));
	}

	/** The replaced project closes like any other: input typed until then keeps it open. */
	private Job getReplacementCloseJob(Project open) {
		ProjectFactory.CloseView view = replacementGuards.stream().map(guard -> guard.closeView(open))
			.filter(java.util.Objects::nonNull).findFirst().orElse(null);
		return projectFactory.getRemoveProjectJob(open, true, true, true, view);
	}

	static boolean shouldReplaceExistingProject(int confirmation) {
		return confirmation == Alert.YES_OPTION;
	}

	private void _addProject(Project project){
		ProjectMutationState.coordinated(() -> addProjectCoordinated(project));
	}
	private void addProjectCoordinated(Project project){
		Node node = NodeFactory.getInstance().createNode(project);
		attach(project, () -> {
			nodeModel.add(node, NodeModel.SILENT);
			return true;
		}, () -> removeIfPresent(node), relinked -> { });
		objectEventManager.fireCreateEvent(this, project);
	}

	private void removeIfPresent(Node node) {
		if (node.getParent() != null) nodeModel.remove(node, NodeModel.SILENT);
	}

	/**
	 * The one way for a project to become an open document: its node, its registrations, its external links and
	 * the shared resource pools. When a step fails, all of them are taken back, here and in every open project,
	 * so that the same file or the same {@code project} can be opened again. The caller tells the listeners
	 * afterwards, so none of them shows a document that is not open.
	 *
	 * @param insert puts the project into the node model, or returns false when it did not get there
	 * @param remove the inverse of {@code insert}, also of one that failed halfway
	 * @param relinked receives each project whose external links now lead to an open project
	 * @return false when {@code insert} did
	 */
	private boolean attach(Project project, BooleanSupplier insert, Runnable remove, Consumer<Project> relinked) {
		var mutations = ProjectMutationState.checkpoint();
		List<Project> participants = new ArrayList<>(distinctProjects());
		participants.add(project);
		var dirty = new java.util.IdentityHashMap<Project, Project.DirtyState>();
		for (Project participant : participants) dirty.put(participant, participant.captureDirtyState());
		ResourcePool pool = project.getResourcePool();
		List<ResourcePool> offeredPools = ResourcePoolFactory.getInstance().getResourcePools();
		boolean offered = offeredPools.contains(pool);
		boolean member = pool.getProjects().stream().anyMatch(owner -> owner == project);
		// Undone last to first. An inverse is noted before its step, which can fail halfway.
		var inverses = new java.util.ArrayDeque<Runnable>();
		try (var sharedPools = SharedResourcePoolService.getInstance().beginResolutionTransaction();
				var externalLinks = new ExternalTaskManager.Resolutions(participants)) {
			inverses.push(() -> ProjectMutationState.rollback(mutations));
			inverses.push(() -> dirty.forEach((participant, state) -> {
				if (!state.equals(participant.captureDirtyState())) participant.restoreDirtyState(state);
			}));
			try {
				inverses.push(remove);
				if (!insert.getAsBoolean()) {
					undo(inverses, null);
					return false;
				}
				inverses.push(DocumentAdmission.publish(project)::rollback);
				if (!offered) inverses.push(() -> offeredPools.remove(pool));
				ResourcePoolFactory.getInstance().registerPool(pool);
				if (!member) inverses.push(() -> pool.removeProject(project));
				pool.addProject(project);
				afterProjectMembershipReplacement.run();
				inverses.push(externalLinks::rollback);
				handleExternalTasks(project, true, false);
				afterExternalTaskRebinding.run();
				inverses.push(sharedPools::rollback);
				resolveSharedResourcePools();
				afterSharedResourcePoolResolution.run();
				externalLinks.changedProjects().forEach(relinked);
				sharedPools.commit();
				return true;
			} catch (RuntimeException | Error failure) {
				undo(inverses, failure);
				throw failure;
			}
		}
	}

	/** Runs every inverse, also after one failed; the failures join {@code cause}, or are thrown without one. */
	private static void undo(java.util.Deque<Runnable> inverses, Throwable cause) {
		RuntimeException failed = cause == null ? new IllegalStateException("The project could not be taken back") : null;
		while (!inverses.isEmpty()) {
			try { inverses.pop().run(); }
			catch (RuntimeException | Error failure) { (cause == null ? failed : cause).addSuppressed(failure); }
		}
		if (failed != null && failed.getSuppressed().length != 0) throw failed;
	}

	/**
	 * Atomically replaces an already-open linked child while retaining its
	 * portfolio node.  Keeping the node (and therefore its position below the
	 * master) prevents a discard/reload from becoming a second standalone
	 * document or from invalidating the master reference.
	 */
	boolean replaceProject(Project previous, Project replacement) {
		return replaceProject(previous, replacement, true);
	}
	boolean replaceProject(Project previous, Project replacement, boolean publishUpdate) {
		return ProjectMutationState.coordinated(
			() -> replaceProjectCoordinated(previous, replacement, publishUpdate));
	}
	void setAfterProjectMembershipReplacement(Runnable hook) {
		afterProjectMembershipReplacement = hook == null ? () -> {} : hook;
	}
	void setAfterExternalTaskRebinding(Runnable hook) {
		afterExternalTaskRebinding = hook == null ? () -> {} : hook;
	}
	void setAfterSharedResourcePoolResolution(Runnable hook) {
		afterSharedResourcePoolResolution = hook == null ? () -> {} : hook;
	}
	private boolean replaceProjectCoordinated(Project previous, Project replacement, boolean publishUpdate) {
		if (previous == null || replacement == null)
			return false;
		// Not by name: two linked files can hold projects of one name, and only this one is replaced.
		Node node = nodeModel.search(previous, com.microproject.node.model.DefaultNodeModel.getImplComparatorInstance());
		if (node == null)
			return false;
		// One entry per project, not per node: a project reachable through more than
		// one portfolio node must open exactly one mutation scope, or the extra scope
		// is never closed and the process-wide coordinator stays held.
		java.util.Collection<Project> open = distinctProjects();
		var scopes = new java.util.IdentityHashMap<Project, ProjectMutationState.Scope>();
		List<ProjectMutationState.Scope> openedScopes = new ArrayList<>(open.size());
		try {
			for (Project project : open) {
				var scope = project.getMutationState().begin();
				openedScopes.add(scope);
				scopes.put(project, scope);
			}
			attach(replacement, () -> {
				previous.getResourcePool().removeProject(previous);
				nodeModel.replaceImpl(node, replacement, this, NodeModel.SILENT);
				return true;
			}, () -> {
				nodeModel.replaceImpl(node, previous, this, NodeModel.SILENT);
				previous.getResourcePool().addProject(previous);
			}, relinked -> {
				var scope = scopes.get(relinked);
				if (scope != null) scope.commit(true);
			});
		} finally {
			ProjectMutationState.closeAll(openedScopes);
		}
		if (publishUpdate)
			publishProjectReplacement(replacement);
		return true;
	}
	void publishProjectReplacement(Project replacement) {
		objectEventManager.fireUpdateEvent(this, replacement);
	}

	private void resolveSharedResourcePools() {
		List<Project> projects = new ArrayList<>();
		forProjects(projects::add);
		for (Project project : projects)
			SharedResourcePoolService.getInstance().resolve(project, projects);
	}

	void handleExternalTasks(final Project project, final boolean opening, final boolean saving) {
		// external link handling
		forProjects(p -> {
			if (p != project)
				p.handleExternalTasks(project, opening, saving);
		});

	}
	public void addSubproject(final Project child, Project parent, Project owning) {
		// parent is no longer used.
		Node childNode = nodeModel.search(child);
		boolean modified = false;
		if (childNode == null) {
			addProject(child,false,true);
			childNode = nodeModel.search(child);
		} else {
			modified = true;
			objectEventManager.fireCreateEvent(this,child); // for mainframe to get rid of any open one
		}
		Node owningNode = nodeModel.search(owning);
		nodeModel.getHierarchy().move(childNode, owningNode, NodeModel.SILENT);

		objectEventManager.fireCreateEvent(this,child); // fire a second time too for projects view
	}




	public static final Comparator<Object> comparator = new ImplComparator();
	/**
	 * Projects compare by name, and two files with the same file name stay one document
	 * slot as in Microsoft Project. Two open documents bound to verified files with
	 * different file names are separate documents even when their project names match,
	 * such as an original reopened next to its Save As copy (issue #2226).
	 */
	private static final Comparator<Object> sameDocument = (node, impl) -> {
		int byName = comparator.compare(node, impl);
		if (byName != 0 || node == null)
			return byName;
		if (((Node) node).getImpl() instanceof Project existing && impl instanceof Project candidate
				&& existing != candidate) {
			var existingFile = existing.getOpenedFileIdentity();
			var candidateFile = candidate.getOpenedFileIdentity();
			if (existingFile != null && candidateFile != null && !existingFile.equals(candidateFile)
					&& !sameFileName(existingFile, candidateFile))
				return 1;
		}
		return 0;
	};

	private static boolean sameFileName(com.microproject.util.OpenProjectFileIdentity a,
			com.microproject.util.OpenProjectFileIdentity b) {
		var left = a.path().getFileName();
		var right = b.path().getFileName();
		return left != null && right != null && left.toString().equalsIgnoreCase(right.toString());
	}
	public static class ImplComparator implements Comparator<Object> {
		ImplComparator() {}
		@Override
		public int compare(Object node, Object impl) {
			if (node == null) // why  is node null?
				return impl == null ? 0 : 1;
			if (((Node)node).getImpl().equals(impl))
				return 0;
			else
				return 1;
		}
	}


	public Job getRemoveProjectJob(final Project project,boolean calledFromSwing) {
		return projectFactory.getRemoveProjectJob(project,true,true,calledFromSwing);
	}

	public Job getRemoveAllProjectsJob(JobRunnable exitRunnable,boolean calledFromSwing,boolean[] closeStatus){
		return getRemoveAllProjectsJob(exitRunnable, calledFromSwing, closeStatus, null);
	}

	public Job getRemoveAllProjectsJob(JobRunnable exitRunnable, boolean calledFromSwing, boolean[] closeStatus,
			ProjectFactory.CloseView closeView) {
		boolean exitOnClose=true;
		if (closeStatus!=null&&closeStatus.length>0) closeStatus[0]=true;
	final Job job=new Job(SessionFactory.getInstance().getLocalSession().getJobQueue(),"removeAllProjects","Removing projects...",true);
		List<Node> toRemove = new ArrayList<>();
		for (Iterator<Node> i=nodeModel.iterator(); i.hasNext();){
			Node node=i.next();
			if (!node.isRoot()) toRemove.add(node);
		}
		for (Node node : toRemove){
			Project p = (Project)node.getImpl();
			if (p.isOpenedAsSubproject()) // subprojects are saved with their parents
				continue;
			Job rJob = closeView == null ? getRemoveProjectJob(p, calledFromSwing)
				: projectFactory.getRemoveProjectJob(p, true, true, calledFromSwing, closeView);
			if (rJob==null) {
				if (calledFromSwing) exitOnClose=false; //close cancelled.
				if (closeStatus!=null&&closeStatus.length>0){
					logger.fine("Close cancelled");
					closeStatus[0]=false;
				}
			}
			else job.addJob(rJob);
		}
		if (exitOnClose) {
			// A prior single-document Close may have emptied the portfolio
			// while a detached first-save workspace writer is still running.
			job.addRunnable(new JobRunnable("Local: finish first native workspaces before exit") {
				@Override public Object run() {
					if (!LocalProjectClose.awaitFirstNativeWorkspacesBeforeExit()) {
						getJob().cancel();
						if (closeStatus != null && closeStatus.length > 0) closeStatus[0] = false;
						UiDispatch.invokeLater(() -> Alert.warn(Messages.getString("Message.closeCollaborationBusy")));
					}
					return null;
				}
			});
			job.addRunnable(exitRunnable,!calledFromSwing,false,calledFromSwing,false);
		}
		return job;
	}

	public void addObjectListener(Listener listener) {
		objectEventManager.addListener(listener);
	}
	public void removeObjectListener(Listener listener) {
		objectEventManager.removeListener(listener);
	}
	public ObjectEventManager getObjectEventManager() {
		return objectEventManager;
	}


	public Object createUnvalidatedObject(NodeModel nodeModel, Object parent) {
		creating = true;
		Project project = projectFactory.createProject();
		creating = false;
		return project;
	}
	public void addUnvalidatedObject(Object object,NodeModel nodeModel, Object parent) {
	}
	public void validateObject(Object newlyCreated, NodeModel nodeModel, Object eventSource, Object hierarchyInfo,boolean isNew) {
	}
	public void remove(Object toRemove, NodeModel nodeModel,boolean deep,boolean undo,boolean removeDependencies){
	}

	public NodeModel getNodeModel() {
		return nodeModel;
	}

	private java.util.Collection<Project> distinctProjects() {
		java.util.Set<Project> projects = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		List<Project> ordered = new ArrayList<>();
		forProjects(project -> { if (projects.add(project)) ordered.add(project); });
		return ordered;
	}

	public void forProjects(Consumer<? super Project> c){
		for (Iterator<Node> iterator = getNodeModel().iterator(); iterator.hasNext();) {
			if (iterator.next().getImpl() instanceof Project project)
				c.accept(project);
		}
	}

	public Collection<Project> getDirtyProjectList() {
		final ArrayList<Project> list = new ArrayList<>();
		forProjects(project -> {
			if (project.needsSaving())
				list.add(project);
		});
		return list;
	}

	public Collection<Project> getWritableProjectList() {
		final ArrayList<Project> list = new ArrayList<>();
		forProjects(project -> {
			if (!project.isReadOnly())
				list.add(project);
		});
		return list;
	}

	public void fireUpdateEvent(Object source, Object object) {
		objectEventManager.fireUpdateEvent(source,object);
	}

	public int fireMultipleTransaction(int id, boolean begin) {
		return 0;
	}

	public WorkCalendar getDefaultCalendar() {
		return CalendarService.getInstance().getDefaultInstance();
	}


	public final boolean isGroupDirty() {
		return dirty;
	}
	public final void setGroupDirty(boolean dirty) {
		this.dirty = dirty;
	}

	public ArrayList<WorkingCalendar> extractCalendars() {
		return WorkingCalendar.extractCalendars(nodeModel.getHierarchy());
	}

	public DataFactoryUndoController getUndoController() {
		return null;
	}
	public void rollbackUnvalidated(NodeModel nodeModel, Object object) {
	}

	public void initOutline(NodeModel nodeModel){}

	public NodeModelDataFactory getFactoryToUseForChildOfParent(Object impl) {
		return this;
	}

	public void setAllChildrenDirty(boolean dirty) {
		setGroupDirty(dirty);
		forProjects(project -> project.setGroupDirty(dirty));
	}

	public boolean containsAssignments(){
		if (nodeModel == null)
			return false;
		final boolean[] result = new boolean[] {false};
		forProjects(project -> result[0] |= project.containsAssignments());
		return result[0];
	}
	public boolean evaluate(Object arg0) {
		return false;
	}

	public ObjectSelectionEventManager getObjectSelectionEventManager() {
		if (objectSelectionEventManager == null)
			objectSelectionEventManager = new ObjectSelectionEventManager();
		return objectSelectionEventManager;
	}

}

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
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.session.SessionFactory;
import com.microproject.i18n.Messages;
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
		Node oldNode=nodeModel.search(project, (node, candidate) -> node instanceof Node existing
				&& existing.getImpl() instanceof Project owner && excludedOwners.contains(owner)
				? 1 : sameDocument.compare(node, candidate));
		Job acceptedClose = null;
		if (oldNode!=null){
			if (!shouldReplaceExistingProject(Alert.confirm(Messages.getString("Message.projectAlreadyExists")))
					|| !mayReplace((Project)oldNode.getImpl())){
				//TODO be sure all references are removed
				return false;
			}else{
				Job job=getReplacementCloseJob((Project)oldNode.getImpl());
				if (job==null) return false; // The open project stays, for example after "Cancel" at its save prompt.
				// Keep the close consent, but do not schedule the old owner until the new attachment commits.
				acceptedClose = job;
			}
		}

		Job close = acceptedClose;
		if (!createJob){
			_addProject(project, close);
			return true;
		}

		Job addProjectJob=new Job(SessionFactory.getInstance().getLocalSession().getJobQueue(),"addProject","Adding project...",false);
	   	addProjectJob.addSwingRunnable(new JobRunnable("Local: addProject",1.0f){
    		public Object run() throws Exception{
			_addProject(project, close);
    			setProgress(1.0f);
    			return null;
    		}
    	});
		// Another project can be waiting under the same job name; that must not swallow this one.
		addProjectJob.setQueueAdmissionKey("add-project:" + project.getUniqueId());
		SessionFactory.getInstance().getLocalSession().schedule(addProjectJob);
		return true;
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
		return com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			if (load.isCanceled() || creating || (previous == null
					? nodeModel.search(candidate, sameDocument) != null
					: !isCurrentTopLevelReplacement(previous, oldOwner, candidate)) || !stillAvailable.getAsBoolean()) return false;
			return attachProjectCoordinated(candidate, close);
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

	private void _addProject(Project project) { _addProject(project, null); }
	private void _addProject(Project project, Job close) {
		com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			if (!attachProjectCoordinated(project, close))
				throw new IllegalStateException("Project attachment failed");
		});
	}

	/** Admission, external-task binding and all shared-pool resolutions form one reversible operation. */
	private boolean attachProjectCoordinated(Project project, Job close) {
		var checkpoint = com.microproject.transaction.ProjectMutationState.checkpoint();
		var existing = new ArrayList<>(distinctProjects());
		var externalCheckpoints = new java.util.IdentityHashMap<Project, Integer>();
		var scopes = new java.util.IdentityHashMap<Project, com.microproject.transaction.ProjectMutationState.Scope>();
		var opened = new ArrayList<com.microproject.transaction.ProjectMutationState.Scope>();
		var originalPool = project.getResourcePool();
		var factory = com.microproject.model.resource.ResourcePoolFactory.getInstance();
		boolean wasOffered = factory.getResourcePools().stream().anyMatch(pool -> pool == originalPool);
		boolean wasMember = originalPool.getProjects().stream().anyMatch(member -> member == project);
		var transaction = SharedResourcePoolService.getInstance().beginResolutionTransaction();
		DocumentAdmission.Publication publication = null;
		Node node = NodeFactory.getInstance().createNode(project);
		try {
			for (Project peer : existing) {
				var scope = peer.getMutationState().begin();
				opened.add(scope);
				scopes.put(peer, scope);
				externalCheckpoints.put(peer, peer.beginExternalTaskResolutionTransaction());
			}
			nodeModel.add(node, NodeModel.SILENT);
			if (!isExactTopLevelNode(node, project))
				throw new IllegalStateException("Project node was not attached");
			publication = DocumentAdmission.publish(project);
			factory.registerPool(originalPool);
			originalPool.addProject(project);
			handleExternalTasks(project, true, false);
			resolveSharedResourcePools();
			for (Project peer : existing)
				if (peer.retainedExternalTaskResolutionCount() > externalCheckpoints.get(peer))
					scopes.get(peer).commit(true);
			for (Project peer : existing)
				peer.commitExternalTaskResolutionTransaction(externalCheckpoints.get(peer));
			transaction.commit();
		} catch (RuntimeException | Error failure) {
			try { transaction.rollback(); }
			catch (RuntimeException | Error rollback) { if (rollback != failure) failure.addSuppressed(rollback); }
			for (var entry : externalCheckpoints.entrySet()) {
				try { entry.getKey().rollbackExternalTaskResolutionTransaction(entry.getValue()); }
				catch (RuntimeException | Error rollback) { if (rollback != failure) failure.addSuppressed(rollback); }
			}
			try { if (!wasMember) originalPool.removeProject(project); }
			catch (RuntimeException | Error rollback) { if (rollback != failure) failure.addSuppressed(rollback); }
			try { if (exactAttachedProjectNode(project) == node) nodeModel.remove(node, NodeModel.SILENT); }
			catch (RuntimeException | Error rollback) { if (rollback != failure) failure.addSuppressed(rollback); }
			try { if (publication != null) publication.rollback(); }
			catch (RuntimeException | Error rollback) { if (rollback != failure) failure.addSuppressed(rollback); }
			try { if (!wasOffered) factory.getResourcePools().removeIf(pool -> pool == originalPool); }
			catch (RuntimeException | Error rollback) { if (rollback != failure) failure.addSuppressed(rollback); }
			try { com.microproject.transaction.ProjectMutationState.rollback(checkpoint); }
			catch (RuntimeException | Error rollback) { if (rollback != failure) failure.addSuppressed(rollback); }
			throw failure;
		} finally {
			try { transaction.close(); }
			finally { com.microproject.transaction.ProjectMutationState.closeAll(opened); }
		}
		// Publication is explicitly post-commit. Observers may fail, but cannot roll back an
		// attached document they may already have shown. The coordinator reports their errors
		// and still runs every independently queued callback, including the consented close.
		com.microproject.transaction.ProjectMutationState.publishAfterAllScopes(
			() -> objectEventManager.fireCreateEvent(this, project));
		if (close != null)
			com.microproject.transaction.ProjectMutationState.publishAfterAllScopes(
				() -> close.getJobQueue().schedule(close));
		return true;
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
		return com.microproject.transaction.ProjectMutationState.coordinated(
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
		com.microproject.transaction.ProjectMutationState.Checkpoint mutationCheckpoint =
			com.microproject.transaction.ProjectMutationState.checkpoint();
		// One entry per project, not per node: a project reachable through more than
		// one portfolio node must open exactly one mutation scope, or the extra scope
		// is never closed and the process-wide coordinator stays held.
		List<Project> projectsBeforeReplacement = new ArrayList<>(distinctProjects());
		java.util.IdentityHashMap<Project, Integer> externalResolutionCheckpoints = new java.util.IdentityHashMap<>();
		java.util.IdentityHashMap<Project, com.microproject.transaction.ProjectMutationState.Scope> externalMutationScopes = new java.util.IdentityHashMap<>();
		List<com.microproject.transaction.ProjectMutationState.Scope> openedScopes = new ArrayList<>(projectsBeforeReplacement.size());
		try {
			for (Project project : projectsBeforeReplacement) {
				externalResolutionCheckpoints.put(project, project.beginExternalTaskResolutionTransaction());
				com.microproject.transaction.ProjectMutationState.Scope scope = project.getMutationState().begin();
				openedScopes.add(scope);
				externalMutationScopes.put(project, scope);
			}
		} catch (RuntimeException | Error failure) {
			try { com.microproject.transaction.ProjectMutationState.closeAll(openedScopes); }
			catch (RuntimeException | Error closeFailure) { failure.addSuppressed(closeFailure); }
			throw failure;
		}
		com.microproject.model.resource.ResourcePoolFactory pools = com.microproject.model.resource.ResourcePoolFactory.getInstance();
		com.microproject.model.resource.SharedResourcePoolService.ResolutionScope sharedPoolTransaction =
			com.microproject.model.resource.SharedResourcePoolService.getInstance().beginResolutionTransaction();
		DocumentAdmission.Publication publication = null;
		boolean replacementPoolRegistered = pools.getResourcePools().contains(replacement.getResourcePool());
		try {
			previous.getResourcePool().removeProject(previous);
			nodeModel.replaceImpl(node, replacement, this, NodeModel.SILENT);
			publication = DocumentAdmission.publish(replacement);
			com.microproject.model.resource.ResourcePoolFactory.getInstance().registerPool(replacement.getResourcePool());
			replacement.getResourcePool().addProject(replacement);
			afterProjectMembershipReplacement.run();
			handleExternalTasks(replacement, true, false);
			afterExternalTaskRebinding.run();
			resolveSharedResourcePools();
			afterSharedResourcePoolResolution.run();
			sharedPoolTransaction.commit();
			for (Project project : projectsBeforeReplacement)
				if (project.retainedExternalTaskResolutionCount() > externalResolutionCheckpoints.get(project))
					externalMutationScopes.get(project).commit(true);
			for (Project project : projectsBeforeReplacement)
				project.commitExternalTaskResolutionTransaction(externalResolutionCheckpoints.get(project));
		} catch (RuntimeException | Error failure) {
			try { sharedPoolTransaction.rollback(); }
			catch (RuntimeException | Error rollbackFailure) { failure.addSuppressed(rollbackFailure); }
			for (Project project : projectsBeforeReplacement) {
				try { project.rollbackExternalTaskResolutionTransaction(externalResolutionCheckpoints.get(project)); }
				catch (RuntimeException | Error rollbackFailure) { failure.addSuppressed(rollbackFailure); }
			}
			try {
				replacement.getResourcePool().removeProject(replacement);
				nodeModel.replaceImpl(node, previous, this, NodeModel.SILENT);
				previous.getResourcePool().addProject(previous);
				if (!replacementPoolRegistered)
					pools.getResourcePools().remove(replacement.getResourcePool());
			} catch (RuntimeException | Error rollbackFailure) {
				failure.addSuppressed(rollbackFailure);
			}
			if (publication != null) {
				try { publication.rollback(); }
				catch (RuntimeException | Error rollbackFailure) { failure.addSuppressed(rollbackFailure); }
			}
			try { com.microproject.transaction.ProjectMutationState.rollback(mutationCheckpoint); }
			catch (RuntimeException | Error rollbackFailure) { failure.addSuppressed(rollbackFailure); }
			throw failure;
		} finally {
			try {
				sharedPoolTransaction.close();
			} finally {
				com.microproject.transaction.ProjectMutationState.closeAll(openedScopes);
			}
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

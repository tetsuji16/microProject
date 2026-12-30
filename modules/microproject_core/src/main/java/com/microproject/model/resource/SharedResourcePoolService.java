/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.resource;

import java.util.ArrayList;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.task.Project;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.util.FilePathUtils;
import static com.microproject.util.IdentityCollections.containsIdentity;

/**
 * Connects a sharer project to a separately saved resource-pool project.
 * Assignments are rewired to one resource identity so usage and over-allocation
 * are calculated across every connected sharer.
 */
public final class SharedResourcePoolService {
	/** Direct in-memory sharing has no persisted pool or linked-document ownership contract. */
	public static boolean isDirectShareOwner(Project project) {
		return !project.isResourcePoolProject() && project.getSharedResourcePoolFile() == null
			&& project.getSharedResourcePoolProjectId() == 0L && !project.isSharedResourcePoolUnresolved()
			&& !project.isOpenedAsSubproject() && project.getContainingSubprojectTask() == null
			&& project.getReferringSubprojectTasks().isEmpty();
	}

	public enum ConflictPolicy {
		POOL_TAKES_PRECEDENCE,
		SHARER_TAKES_PRECEDENCE
	}

	private static final SharedResourcePoolService INSTANCE = new SharedResourcePoolService();
	private static volatile Runnable afterFirstRewireForTest;
	private static final ThreadLocal<ResolutionTransaction> RESOLUTION_TRANSACTION = new ThreadLocal<>();

	public static SharedResourcePoolService getInstance() {
		return INSTANCE;
	}

	private SharedResourcePoolService() {
	}

	public void share(Project sharer, Project poolProject, ConflictPolicy policy) {
		ProjectMutationState.coordinated(() -> shareCoordinated(sharer, poolProject, policy, false));
	}

	public enum ShareAdmission { READY, STALE_OWNER, SOURCE_POOL_IN_USE, AMBIGUOUS_IDENTITIES, READ_ONLY_OWNER, SAVE_REQUIRED }

	/** Checks the user-selected exact owners without changing any document. */
	public ShareAdmission checkShare(Project sharer, Project poolProject, ResourcePool expectedSource, ResourcePool expectedTarget) {
		return ProjectMutationState.coordinated(() -> manualShareAdmission(sharer, poolProject, expectedSource, expectedTarget));
	}

	/** The UI must not move resources from a different pool if another command won the race. */
	public ShareAdmission shareIfCurrent(Project sharer, Project poolProject, ResourcePool expectedSource,
			ResourcePool expectedTarget, ConflictPolicy policy) {
		return ProjectMutationState.coordinated(() -> {
			ShareAdmission admission = manualShareAdmission(sharer, poolProject, expectedSource, expectedTarget);
			if (admission == ShareAdmission.READY && hasUnsavedPoolOwners(sharer, poolProject, expectedSource, expectedTarget))
				return ShareAdmission.SAVE_REQUIRED;
			if (admission == ShareAdmission.READY) shareCoordinated(sharer, poolProject, policy, false);
			return admission;
		});
	}

	private static boolean hasUnsavedPoolOwners(Project sharer, Project poolProject, ResourcePool source, ResourcePool destination) {
		var owners = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Project, Boolean>());
		owners.add(sharer);
		owners.add(poolProject);
		owners.addAll(source.getProjects());
		owners.addAll(destination.getProjects());
		return owners.stream().anyMatch(owner -> owner.isDirty() || owner.needsSaving());
	}

	private static ShareAdmission manualShareAdmission(Project sharer, Project poolProject, ResourcePool expectedSource,
			ResourcePool expectedTarget) {
		ShareAdmission admission = shareAdmission(sharer, poolProject, expectedSource, expectedTarget, false);
		if (admission != ShareAdmission.READY) return admission;
		// Only a manual operation needs writable owners. A persisted binding can still
		// be resolved when the application loads a read-only project.
		if (sharer.isReadOnly() || expectedSource != expectedTarget && poolProject.isReadOnly())
			return ShareAdmission.READ_ONLY_OWNER;
		return ShareAdmission.READY;
	}

	private static ShareAdmission shareAdmission(Project sharer, Project poolProject, ResourcePool expectedSource,
			ResourcePool expectedTarget, boolean resolving) {
		if (sharer == null || poolProject == null || sharer == poolProject || expectedSource == null || expectedTarget == null
				|| sharer.getResourcePool() != expectedSource || poolProject.getResourcePool() != expectedTarget)
			return ShareAdmission.STALE_OWNER;
		// This operation transfers the entire source pool, not just a sharer's assignments.
		// A different owner (including a retained persisted owner) must never lose its resources.
		if (expectedSource != expectedTarget && expectedSource.getProjects().stream().anyMatch(owner -> owner != sharer)
			&& !(resolving && matchesStoredPool(sharer, poolProject)
				&& expectedSource.getProjects().stream().allMatch(owner ->
					owner.getResourcePool() == expectedSource && matchesStoredPool(owner, poolProject))))
			return ShareAdmission.SOURCE_POOL_IN_USE;
		if (expectedSource != expectedTarget && (hasDuplicatePositiveResourceIds(expectedSource)
				|| hasDuplicatePositiveResourceIds(expectedTarget)))
			return ShareAdmission.AMBIGUOUS_IDENTITIES;
		return ShareAdmission.READY;
	}

	private static boolean matchesStoredPool(Project owner, Project poolProject) {
		return poolProject.getUniqueId() > 0 && owner.getSharedResourcePoolProjectId() == poolProject.getUniqueId()
			&& FilePathUtils.sameFileIdentity(owner.getSharedResourcePoolFile(), poolProject.getFileName());
	}

	private static boolean hasDuplicatePositiveResourceIds(ResourcePool pool) {
		var seen = new java.util.HashSet<Long>();
		for (Resource resource : pool.getResourceList()) {
			long id = resource.getUniqueId();
			if (id > 0 && !seen.add(id)) return true;
		}
		return false;
	}

	private void shareCoordinated(Project sharer, Project poolProject, ConflictPolicy policy, boolean resolving) {
		if (sharer == null || poolProject == null || sharer == poolProject)
			throw new IllegalArgumentException("A distinct sharer and resource-pool project are required");
		ResourcePool pool = poolProject.getResourcePool();
		ResourcePool sharerPool = sharer.getResourcePool();
		ConflictPolicy effectivePolicy = policy == null ? ConflictPolicy.POOL_TAKES_PRECEDENCE : policy;
		if (pool == null || sharerPool == null)
			throw new IllegalArgumentException("Both projects must have a resource pool");
		if (canonicalFileName(poolProject.getFileName()) == null)
			throw new IllegalStateException("Save the resource-pool project before sharing resources");
		ShareAdmission admission = shareAdmission(sharer, poolProject, sharerPool, pool, resolving);
		if (admission == ShareAdmission.SOURCE_POOL_IN_USE)
			throw new IllegalStateException(com.microproject.i18n.Messages.getString("SharedResourcePool.sourcePoolInUse"));
		if (admission == ShareAdmission.AMBIGUOUS_IDENTITIES)
			throw new IllegalStateException(com.microproject.i18n.Messages.getString("SharedResourcePool.ambiguousIdentities"));
		ArrayList<Project.AdditionalObjectEventManager> participants = new ArrayList<>();
		addEventParticipant(participants, sharerPool);
		addEventParticipant(participants, pool);
		ProjectMutationState.Checkpoint coordinatorCheckpoint = ProjectMutationState.checkpoint();
		var graph = com.microproject.transaction.ModelMemento.capture(java.util.List.of(sharer, poolProject, sharerPool, pool), 1024);
		SharedPoolSnapshot snapshot = SharedPoolSnapshot.capture(sharer, poolProject, sharerPool, pool,
			graph.captured(Project.class));
		ResolutionTransaction transaction = RESOLUTION_TRANSACTION.get();
		var persistence = transaction == null ? new ProjectMutationState.PersistenceReservation() : transaction.persistence;
		try {
			// The same reachable graph whose schedule can change must be unavailable to native writers.
			persistence.reserve(graph.captured(Project.class).stream().map(Project::getMutationState).toList());
			persistence.apply(() -> poolProject.runAtomicModelCommand(poolMarkApplied -> {
			poolMarkApplied.run();
			return sharer.runAtomicModelCommand(markApplied -> {
				markApplied.run();
				try {
					if (pool != sharerPool) {
						// Either side can be the reopened document: the merge also carries source bookings over.
						for (Project joining : java.util.List.of(sharer, poolProject))
							for (ResourcePool holder : java.util.List.of(sharerPool, pool))
								retireReopenedPoolReservations(joining, holder);
						var replacements = mergeResources(sharerPool, pool, effectivePolicy);
						pool.transferSharedResourceOutlines(sharerPool, replacements);
					}
					for (Project peer : snapshot.peers().keySet()) {
						sharerPool.removeProject(peer);
						peer.setResourcePool(pool);
						pool.addProject(peer);
						peer.setSharedResourcePoolUnresolved(false);
					}
					if (sharerPool != pool) sharerPool.removeProject(sharer);
					sharer.setResourcePool(pool);
					if (!containsIdentity(pool.getProjects(), poolProject)) pool.addProject(poolProject);
					if (!containsIdentity(pool.getProjects(), sharer)) pool.addProject(sharer);
					sharer.setSharedResourcePoolFile(canonicalFileName(poolProject.getFileName()));
					sharer.setSharedResourcePoolProjectId(poolProject.getUniqueId());
					sharer.setResourcePoolTakesPrecedence(effectivePolicy != ConflictPolicy.SHARER_TAKES_PRECEDENCE);
					sharer.setSharedResourcePoolUnresolved(false);
					return Boolean.TRUE;
				} catch (RuntimeException | Error failure) {
					try {
						snapshot.restore();
						ProjectMutationState.rollback(coordinatorCheckpoint);
					} catch (RuntimeException | Error rollbackFailure) { failure.addSuppressed(rollbackFailure); }
					throw failure;
				}
			}, Boolean.TRUE::equals, result -> result, participants);
			}, Boolean.TRUE::equals, result -> result, participants));
			if (transaction != null) {
				transaction.record(snapshot);
				transaction.snapshots.add(snapshot);
			}
			else {
				snapshot.publishBindings(java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>()));
				if (sharerPool != pool) publishOutlineChanges(java.util.List.of(snapshot));
			}
		} finally {
			if (transaction == null) persistence.close();
		}
	}

	/**
	 * A saved document that joins a shared pool again supersedes every booking retained for it, also those
	 * whose task or assignment it no longer has. A copy or another document keeps its bookings.
	 */
	private static void retireReopenedPoolReservations(Project reopened, ResourcePool pool) {
		String file = reopened.getFileName();
		if (reopened.getUniqueId() <= 0) return;
		for (Resource resource : pool.getResourceList()) {
			for (Object value : new ArrayList<>(resource.getAssignments())) {
				if (!(value instanceof Assignment reservation)) continue;
				var key = reservation.getRetainedPoolReservationIdentity();
				if (key == null || key.projectUid() != reopened.getUniqueId()
						|| !FilePathUtils.sameFileIdentity(file, key.canonicalFile())) continue;
				resource.removeAssignment(reservation);
				// PoolState restores the outline on failure. Publish only the committed outline update.
				pool.retireAssignmentProjection(reservation, false);
				pool.advanceCoordinationRevision();
			}
		}
	}

	/** Groups successful pool resolutions so an enclosing replacement can undo them as a unit. */
	public ResolutionScope beginResolutionTransaction() {
		if (RESOLUTION_TRANSACTION.get() != null) throw new IllegalStateException("A shared-pool resolution transaction is already active");
		ResolutionTransaction transaction = new ResolutionTransaction();
		RESOLUTION_TRANSACTION.set(transaction);
		return new ResolutionScope(transaction);
	}
	private static final class ResolutionTransaction {
		final java.util.ArrayList<SharedPoolSnapshot> snapshots = new java.util.ArrayList<>();
		final ProjectMutationState.PersistenceReservation persistence = new ProjectMutationState.PersistenceReservation();
		final java.util.IdentityHashMap<Project, Project.DirtyState> initialDirtyStates = new java.util.IdentityHashMap<>();
		final java.util.IdentityHashMap<Project, Long> expectedRevisions = new java.util.IdentityHashMap<>();
		final java.util.Set<Project> preserveDirtyStates = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		void record(SharedPoolSnapshot snapshot) {
			snapshot.projectDirtyStates().forEach((project, dirtyState) -> {
				initialDirtyStates.putIfAbsent(project, dirtyState);
				Long previousRevision = expectedRevisions.get(project);
				if (previousRevision != null && !previousRevision.equals(snapshot.projectRevisions().get(project)))
					preserveDirtyStates.add(project);
				expectedRevisions.put(project, project.getMutationState().revision());
			});
		}
		java.util.IdentityHashMap<Project, Long> revisionsAtRollback() {
			java.util.IdentityHashMap<Project, Long> revisions = new java.util.IdentityHashMap<>();
			initialDirtyStates.keySet().forEach(project -> revisions.put(project, project.getMutationState().revision()));
			return revisions;
		}
		void restoreDirtyStates(java.util.Map<Project, Long> revisionsAtRollback) {
			ProjectMutationState.coordinated(() -> initialDirtyStates.forEach((project, dirtyState) -> {
				if (!preserveDirtyStates.contains(project)
						&& java.util.Objects.equals(expectedRevisions.get(project), revisionsAtRollback.get(project)))
					project.restoreDirtyState(dirtyState);
			}));
		}
	}
	public static final class ResolutionScope implements AutoCloseable {
		private final ResolutionTransaction transaction;
		private boolean complete;
		private boolean committed;
		private boolean closed;
		private ResolutionScope(ResolutionTransaction transaction) { this.transaction = transaction; }
		public void commit() { complete = true; committed = true; }
		public void rollback() {
			committed = false;
			transaction.persistence.apply(() -> {
				var revisionsAtRollback = transaction.revisionsAtRollback();
				for (int i = transaction.snapshots.size() - 1; i >= 0; i--) transaction.snapshots.get(i).restore(false);
				transaction.restoreDirtyStates(revisionsAtRollback);
			});
			complete = true;
		}
		@Override public void close() {
			if (closed) return;
			closed = true;
			if (RESOLUTION_TRANSACTION.get() == transaction) RESOLUTION_TRANSACTION.remove();
			try { if (!complete) rollback(); }
			finally { transaction.persistence.close(); }
			if (committed) {
				// Multiple successful resolutions can change one owner. Publish only its final
				// binding, with the original pool, when enclosing replacement has succeeded.
				var seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Project, Boolean>());
				for (SharedPoolSnapshot snapshot : transaction.snapshots)
					snapshot.publishBindings(seen);
				publishOutlineChanges(transaction.snapshots);
			}
		}
	}

	private static void publishOutlineChanges(java.util.List<SharedPoolSnapshot> snapshots) {
		var affected = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<ResourcePool, Boolean>());
		for (SharedPoolSnapshot snapshot : snapshots)
			if (snapshot.sharerPool() != snapshot.pool()) {
				affected.add(snapshot.sharerPool());
				affected.add(snapshot.pool());
			}
		ProjectMutationState.coordinated(() -> ProjectMutationState.publishAfterAllScopes(() ->
			affected.forEach(ResourcePool::publishResourceOutlineChange)));
	}

	static void failAfterFirstRewireForTest(Runnable failure) { afterFirstRewireForTest = failure; }
	private static void addEventParticipant(ArrayList<Project.AdditionalObjectEventManager> participants, ResourcePool pool) {
		if (pool != null) participants.add(new Project.AdditionalObjectEventManager(pool.getObjectEventManager(), pool,
			pool, pool.getResourceList()));
	}

	/** Returns whether the project is the persisted resource-pool target of a sharer. */
	public boolean isPoolReference(Project sharer, Project poolProject) {
		return sharer != null && poolProject != null
			&& java.util.Objects.equals(canonicalFileName(sharer.getSharedResourcePoolFile()), canonicalFileName(poolProject.getFileName()));
	}

	public boolean resolve(Project candidate, Iterable<Project> openProjects) {
		if (candidate == null || candidate.getSharedResourcePoolFile() == null || openProjects == null)
			return false;
		String expected = canonicalFileName(candidate.getSharedResourcePoolFile());
		if (expected == null) {
			candidate.setSharedResourcePoolUnresolved(true);
			return false;
		}
		for (Project project : openProjects) {
			if (project != null && project != candidate && (expected.equals(canonicalFileName(project.getFileName()))
					|| candidate.getSharedResourcePoolProjectId() != 0L
							&& candidate.getSharedResourcePoolProjectId() == project.getUniqueId())) {
				ProjectMutationState.coordinated(() -> shareCoordinated(candidate, project,
					candidate.isResourcePoolTakesPrecedence() ? ConflictPolicy.POOL_TAKES_PRECEDENCE
						: ConflictPolicy.SHARER_TAKES_PRECEDENCE, true));
				return true;
			}
		}
		candidate.setSharedResourcePoolUnresolved(true);
		return false;
	}

	private java.util.Map<Resource, Resource> mergeResources(ResourcePool sharerPool, ResourcePool pool, ConflictPolicy policy) {
		var replacements = new java.util.IdentityHashMap<Resource, Resource>();
		var sourceResources = new ArrayList<Resource>(sharerPool.getResourceList());
		var sourceIdentities = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Resource, Boolean>());
		sourceIdentities.addAll(sourceResources);
		var claimedById = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Resource, Boolean>());
		var sourceNameCounts = new java.util.HashMap<String, Integer>();
		for (Resource resource : sourceResources) {
			if (resource.getName() != null) sourceNameCounts.merge(resource.getName(), 1, Integer::sum);
			Resource exact = findById(pool, resource.getUniqueId());
			if (exact != null) claimedById.add(exact);
		}
		for (Resource sharerResource : sourceResources) {
			Resource poolResource = findById(pool, sharerResource.getUniqueId());
			// A display name is only a legacy recovery key.  Two resources with
			// distinct persisted identities must remain distinct even when users
			// gave them the same name; otherwise their assignments are silently
			// merged and pool over-allocation becomes incorrect.
			if (poolResource == null && sharerResource.getUniqueId() <= 0L
					&& sourceNameCounts.getOrDefault(sharerResource.getName(), 0) == 1) {
				Resource byName = findByName(pool, sharerResource.getName());
				// Never consume a row already claimed by a different exact-ID source
				// or a source row transferred earlier in this same operation.
				if (byName != null && !claimedById.contains(byName) && !sourceIdentities.contains(byName))
					poolResource = byName;
			}
			if (poolResource == null) {
				moveResource(sharerPool, pool, sharerResource);
				continue;
			}
			if (policy == ConflictPolicy.SHARER_TAKES_PRECEDENCE) {
				rewireAssignments(poolResource, sharerResource);
				replacements.put(poolResource, sharerResource);
				pool.remove(poolResource);
				moveResource(sharerPool, pool, sharerResource);
			} else {
				rewireAssignments(sharerResource, poolResource);
				replacements.put(sharerResource, poolResource);
				sharerPool.remove(sharerResource);
			}
		}
		return replacements;
	}

	private Resource findByName(ResourcePool pool, String name) {
		if (name == null)
			return null;
		Resource match = null;
		for (Resource resource : pool.getResourceList()) {
			if (!name.equals(resource.getName()))
				continue;
			// A legacy display-name fallback is safe only when it identifies one
			// resource.  Picking the first of several homonyms would silently
			// transfer assignments to the wrong person.
			if (match != null)
				return null;
			match = resource;
		}
		return match;
	}

	private Resource findById(ResourcePool pool, long uniqueId) {
		if (uniqueId <= 0L)
			return null;
		for (Resource resource : pool.getResourceList())
			if (resource.getUniqueId() == uniqueId)
				return resource;
		return null;
	}

	private void moveResource(ResourcePool source, ResourcePool destination, Resource resource) {
		source.remove(resource);
		if (resource instanceof ResourceImpl implementation)
			implementation.getGlobalResource().setResourcePool(destination);
		destination.add(resource);
	}

	private void rewireAssignments(Resource source, Resource destination) {
		for (Object candidate : new ArrayList<Object>(source.getAssignments())) {
			Assignment assignment = (Assignment) candidate;
			AssignmentService.getInstance().rewireSharedPoolAssignment(assignment, destination, this);
			Runnable failure = afterFirstRewireForTest;
			if (failure != null) { afterFirstRewireForTest = null; failure.run(); }
		}
	}

	private record SharedPoolSnapshot(Project sharer, Project poolProject, Project.SharedPoolState sharerState,
		Project.SharedPoolState poolProjectState, ResourcePool sharerPool, ResourcePool.PoolState sharerPoolState,
		ResourcePool pool, ResourcePool.PoolState poolState,
		java.util.List<AssignmentService.SharedPoolAssignmentState> assignments,
		java.util.Map<Project, Project.DirtyState> projectDirtyStates,
		java.util.Map<Project, Long> projectRevisions, java.util.Map<Project, Project.SharedPoolState> peers) {
		static SharedPoolSnapshot capture(Project sharer, Project poolProject, ResourcePool sharerPool, ResourcePool pool,
			java.util.List<Project> affectedProjects) {
			java.util.IdentityHashMap<com.microproject.model.task.NormalTask, Object> tasks = new java.util.IdentityHashMap<>();
			java.util.ArrayList<AssignmentService.SharedPoolAssignmentState> assignments = new java.util.ArrayList<>();
			java.util.IdentityHashMap<Assignment, Boolean> seen = new java.util.IdentityHashMap<>();
			for (ResourcePool sourcePool : pool == sharerPool ? java.util.List.of(sharerPool) : java.util.List.of(sharerPool, pool))
			for (Resource resource : sourcePool.getResourceList())
				for (Object value : resource.getAssignments()) {
					Assignment assignment = (Assignment)value;
					if (seen.put(assignment, Boolean.TRUE) != null
							|| !(assignment.getTask() instanceof com.microproject.model.task.NormalTask task)) continue;
					tasks.computeIfAbsent(task, ignored -> task.backupDetail());
					assignments.add(new AssignmentService.SharedPoolAssignmentState(assignment, resource,
						assignment.backupDetail(), task, tasks.get(task)));
				}
			java.util.IdentityHashMap<Project, Project.DirtyState> dirtyStates = new java.util.IdentityHashMap<>();
			java.util.IdentityHashMap<Project, Long> revisions = new java.util.IdentityHashMap<>();
			for (Project project : affectedProjects) {
				dirtyStates.put(project, project.captureDirtyState());
				revisions.put(project, project.getMutationState().revision());
			}
			var peers = new java.util.IdentityHashMap<Project, Project.SharedPoolState>();
			if (sharerPool != pool)
				for (Project peer : sharerPool.getProjects())
					if (peer != sharer) peers.put(peer, peer.captureSharedPoolState());
			return new SharedPoolSnapshot(sharer, poolProject, sharer.captureSharedPoolState(), poolProject.captureSharedPoolState(),
				sharerPool, sharerPool.captureSharedPoolState(), pool, pool.captureSharedPoolState(), assignments, dirtyStates, revisions, peers);
		}
		void publishBindings(java.util.Set<Project> seen) {
			if (seen.add(sharer)) sharer.publishResourcePoolBindingChange(sharerPool, sharer.getResourcePool());
			for (Project peer : peers.keySet())
				if (seen.add(peer)) peer.publishResourcePoolBindingChange(sharerPool, peer.getResourcePool());
		}
		void restore() { restore(true); }
		void restore(boolean restoreDirtyStates) {
			sharerPool.restoreSharedPoolState(sharerPoolState);
			if (pool != sharerPool) pool.restoreSharedPoolState(poolState);
			peers.forEach(Project::restoreSharedPoolState);
			sharer.restoreSharedPoolState(sharerState);
			poolProject.restoreSharedPoolState(poolProjectState);
			AssignmentService.getInstance().restoreSharedPoolAssignments(assignments);
			if (restoreDirtyStates)
				ProjectMutationState.coordinated(() -> projectDirtyStates.forEach(Project::restoreDirtyState));
		}
	}

	private String canonicalFileName(String fileName) {
		String canonical = FilePathUtils.canonicalPath(fileName);
		return canonical == null || canonical.isBlank() ? null : canonical;
	}

}

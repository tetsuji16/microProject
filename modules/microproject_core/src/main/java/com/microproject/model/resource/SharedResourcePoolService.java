/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.resource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.assignment.AssignmentService.SharedPoolAssignmentState;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.transaction.ModelMemento;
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
		var owners = Collections.newSetFromMap(new IdentityHashMap<Project, Boolean>());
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
		return poolProject.isKnownByUniqueId(owner.getSharedResourcePoolProjectId())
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
		// Native saves and rollback must cover the same reachable projects.
		var affectedProjects = ModelMemento.capture(List.of(sharer, poolProject, sharerPool, pool), 1024)
			.captured(Project.class);
		var snapshot = SharedPoolSnapshot.capture(sharer, poolProject, sharerPool, pool, affectedProjects);
		ResolutionTransaction transaction = RESOLUTION_TRANSACTION.get();
		if (transaction != null) transaction.requireRestorable();
		var persistence = transaction == null ? new ProjectMutationState.PersistenceReservation() : transaction.persistence;
		try {
			persistence.reserve(affectedProjects.stream().map(Project::getMutationState).toList());
			persistence.apply(() -> poolProject.runAtomicModelCommand(poolMarkApplied -> {
				poolMarkApplied.run();
				return sharer.runAtomicModelCommand(markApplied -> {
					markApplied.run();
					try {
						applySharing(snapshot, effectivePolicy);
						return Boolean.TRUE;
					} catch (RuntimeException | Error failure) {
						try {
							snapshot.restore();
							ProjectMutationState.rollback(coordinatorCheckpoint);
						} catch (RuntimeException | Error rollbackFailure) {
							Throwable primary = Project.reportFailedModelRestore(affectedProjects, failure, rollbackFailure);
							if (transaction != null && transaction.failedRestore == null) transaction.failedRestore = primary;
							if (com.microproject.transaction.RestorationFailure.isFatal(primary)) throw (Error) primary;
						}
						throw failure;
					}
				}, Boolean.TRUE::equals, result -> result, participants);
			}, Boolean.TRUE::equals, result -> result, participants));
			if (transaction == null) publishChanges(List.of(snapshot));
			else transaction.record(snapshot);
		} finally {
			if (transaction == null) persistence.close();
		}
	}

	private void applySharing(SharedPoolSnapshot snapshot, ConflictPolicy policy) {
		Project sharer = snapshot.sharer();
		Project poolProject = snapshot.poolProject();
		ResourcePool source = snapshot.sharerPool();
		ResourcePool target = snapshot.pool();
		if (source != target) {
			// Either document may have reopened, and the merge transfers bookings from the source.
			for (Project joining : List.of(sharer, poolProject))
				for (ResourcePool holder : List.of(source, target))
					retireReopenedPoolReservations(joining, holder);
			var replacements = mergeResources(source, target, policy);
			target.transferSharedResourceOutlines(source, replacements);
			for (Project peer : snapshot.peers().keySet()) {
				source.removeProject(peer);
				peer.setResourcePool(target);
				target.addProject(peer);
				peer.setSharedResourcePoolUnresolved(false);
				// Only a reopened pool moves peers. Its next save records the UID it uses now.
				if (matchesStoredPool(peer, poolProject)) peer.setSharedResourcePoolProjectId(poolProject.getUniqueId());
			}
			source.removeProject(sharer);
		}
		sharer.setResourcePool(target);
		if (!containsIdentity(target.getProjects(), poolProject)) target.addProject(poolProject);
		if (!containsIdentity(target.getProjects(), sharer)) target.addProject(sharer);
		sharer.setSharedResourcePoolFile(canonicalFileName(poolProject.getFileName()));
		sharer.setSharedResourcePoolProjectId(poolProject.getUniqueId());
		sharer.setResourcePoolTakesPrecedence(policy != ConflictPolicy.SHARER_TAKES_PRECEDENCE);
		sharer.setSharedResourcePoolUnresolved(false);
	}

	/**
	 * A saved document that joins a shared pool again supersedes every booking retained for it, also those
	 * whose task or assignment it no longer has. A copy or another document keeps its bookings.
	 */
	private static void retireReopenedPoolReservations(Project reopened, ResourcePool pool) {
		String file = reopened.getFileName();
		for (Resource resource : pool.getResourceList()) {
			for (Object value : new ArrayList<>(resource.getAssignments())) {
				if (!(value instanceof Assignment reservation)) continue;
				var key = reservation.getRetainedPoolReservationIdentity();
				if (key == null || !reopened.isKnownByUniqueId(key.projectUid())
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

	private record ProjectCheckpoint(Project.DirtyState dirty, long revision) {
		static ProjectCheckpoint capture(Project project) {
			return new ProjectCheckpoint(project.captureDirtyState(), project.getMutationState().revision());
		}
	}

	private static final class ResolutionTransaction {
		private final List<SharedPoolSnapshot> snapshots = new ArrayList<>();
		private final ProjectMutationState.PersistenceReservation persistence = new ProjectMutationState.PersistenceReservation();
		private final Map<Project, DirtyRollback> rollback = new IdentityHashMap<>();
		private Throwable failedRestore;

		// Keep the first dirty state, but never undo an edit between two resolutions.
		private record DirtyRollback(Project.DirtyState initial, long expectedRevision, boolean edited) {
			DirtyRollback afterResolution(ProjectCheckpoint before, long revision) {
				return new DirtyRollback(initial, revision, edited || expectedRevision != before.revision());
			}
		}

		void requireRestorable() {
			if (failedRestore instanceof Error error) throw error;
			if (failedRestore instanceof RuntimeException failure) throw failure;
		}

		void record(SharedPoolSnapshot snapshot) {
			snapshot.checkpoints().forEach((project, before) -> {
				long revision = project.getMutationState().revision();
				var previous = rollback.get(project);
				rollback.put(project, previous == null ? new DirtyRollback(before.dirty(), revision, false)
					: previous.afterResolution(before, revision));
			});
			snapshots.add(snapshot);
		}

		void restore() {
			// Check revisions before restoring assignments, which can itself mark documents dirty.
			var restore = new IdentityHashMap<Project, Project.DirtyState>();
			rollback.forEach((project, state) -> {
				if (!state.edited() && state.expectedRevision() == project.getMutationState().revision())
					restore.put(project, state.initial());
			});
			for (var snapshot : snapshots.reversed()) snapshot.restoreModel();
			ProjectMutationState.coordinated(() -> restore.forEach(Project::restoreDirtyState));
		}
	}

	public static final class ResolutionScope implements AutoCloseable {
		private final ResolutionTransaction transaction;
		private boolean complete;
		private boolean committed;
		private boolean closed;
		private ResolutionScope(ResolutionTransaction transaction) { this.transaction = transaction; }
		public void commit() {
			transaction.requireRestorable();
			complete = true;
			committed = true;
		}
		/** Explicit rollback reports a failed restore; the caller must not treat it as successful. */
		public void rollback() {
			if (complete && !committed) { transaction.requireRestorable(); return; }
			committed = false;
			// Even a failed restoration is final: close must never retry it.
			complete = true;
			if (com.microproject.transaction.RestorationFailure.isFatal(transaction.failedRestore)) {
				abandonAfterFatalRestore();
				throw (Error) transaction.failedRestore;
			}
			try { transaction.persistence.apply(transaction::restore); }
			catch (RuntimeException | Error failure) {
				Throwable primary = Project.reportFailedModelRestore(transaction.rollback.keySet(), failure, failure);
				transaction.failedRestore = primary;
				if (primary instanceof Error error) throw error;
				throw (RuntimeException) primary;
			}
		}
		private void abandonAfterFatalRestore() {
			complete = true;
			committed = false;
			Project.reportFailedModelRestore(transaction.rollback.keySet(), transaction.failedRestore, transaction.failedRestore);
		}
		@Override public void close() {
			if (closed) return;
			closed = true;
			if (RESOLUTION_TRANSACTION.get() == transaction) RESOLUTION_TRANSACTION.remove();
			try {
				if (!complete) {
					// A failed share already propagated this exact fatal object. Throwing it again
					// during try-with-resources unwinding would attempt self-suppression.
					if (com.microproject.transaction.RestorationFailure.isFatal(transaction.failedRestore)) abandonAfterFatalRestore();
					else rollback();
				}
			}
			finally { transaction.persistence.close(); }
			if (committed) publishChanges(transaction.snapshots);
		}
	}

	private static void publishChanges(List<SharedPoolSnapshot> snapshots) {
		// Publish each owner's final binding once, using its original pool.
		var seen = Collections.newSetFromMap(new IdentityHashMap<Project, Boolean>());
		for (var snapshot : snapshots) snapshot.publishBindings(seen);
		var affected = Collections.newSetFromMap(new IdentityHashMap<ResourcePool, Boolean>());
		for (SharedPoolSnapshot snapshot : snapshots)
			if (snapshot.sharerPool() != snapshot.pool()) {
				affected.add(snapshot.sharerPool());
				affected.add(snapshot.pool());
			}
		if (affected.isEmpty()) return;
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

	private Map<Resource, Resource> mergeResources(ResourcePool sharerPool, ResourcePool pool, ConflictPolicy policy) {
		var replacements = new IdentityHashMap<Resource, Resource>();
		var sourceResources = new ArrayList<Resource>(sharerPool.getResourceList());
		var sourceIdentities = Collections.newSetFromMap(new IdentityHashMap<Resource, Boolean>());
		sourceIdentities.addAll(sourceResources);
		var claimedById = Collections.newSetFromMap(new IdentityHashMap<Resource, Boolean>());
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
		List<SharedPoolAssignmentState> assignments,
		Map<Project, ProjectCheckpoint> checkpoints, Map<Project, Project.SharedPoolState> peers) {
		static SharedPoolSnapshot capture(Project sharer, Project poolProject, ResourcePool sharerPool, ResourcePool pool,
			List<Project> affectedProjects) {
			var assignments = captureAssignments(sharerPool, pool);
			var checkpoints = new IdentityHashMap<Project, ProjectCheckpoint>();
			for (Project project : affectedProjects) checkpoints.put(project, ProjectCheckpoint.capture(project));
			var peers = new IdentityHashMap<Project, Project.SharedPoolState>();
			if (sharerPool != pool)
				for (Project peer : sharerPool.getProjects())
					if (peer != sharer) peers.put(peer, peer.captureSharedPoolState());
			return new SharedPoolSnapshot(sharer, poolProject, sharer.captureSharedPoolState(), poolProject.captureSharedPoolState(),
				sharerPool, sharerPool.captureSharedPoolState(), pool, pool.captureSharedPoolState(), assignments, checkpoints, peers);
		}

		private static List<SharedPoolAssignmentState> captureAssignments(ResourcePool source, ResourcePool target) {
			var tasks = new IdentityHashMap<NormalTask, Object>();
			var seen = Collections.newSetFromMap(new IdentityHashMap<Assignment, Boolean>());
			var assignments = new ArrayList<SharedPoolAssignmentState>();
			for (ResourcePool pool : source == target ? List.of(source) : List.of(source, target)) {
				for (Resource resource : pool.getResourceList()) {
					for (Object value : resource.getAssignments()) {
						Assignment assignment = (Assignment) value;
						if (!seen.add(assignment) || !(assignment.getTask() instanceof NormalTask task)) continue;
						Object taskDetail = tasks.computeIfAbsent(task, NormalTask::backupDetail);
						assignments.add(new SharedPoolAssignmentState(assignment, resource,
							assignment.backupDetail(), task, taskDetail));
					}
				}
			}
			return assignments;
		}

		void publishBindings(Set<Project> seen) {
			if (seen.add(sharer)) sharer.publishResourcePoolBindingChange(sharerPool, sharer.getResourcePool());
			for (Project peer : peers.keySet())
				if (seen.add(peer)) peer.publishResourcePoolBindingChange(sharerPool, peer.getResourcePool());
		}

		void restore() {
			restoreModel();
			ProjectMutationState.coordinated(() -> checkpoints.forEach((project, state) ->
				project.restoreDirtyState(state.dirty())));
		}

		void restoreModel() {
			sharerPool.restoreSharedPoolState(sharerPoolState);
			if (pool != sharerPool) pool.restoreSharedPoolState(poolState);
			peers.forEach(Project::restoreSharedPoolState);
			sharer.restoreSharedPoolState(sharerState);
			poolProject.restoreSharedPoolState(poolProjectState);
			AssignmentService.getInstance().restoreSharedPoolAssignments(assignments);
		}
	}

	private String canonicalFileName(String fileName) {
		String canonical = FilePathUtils.canonicalPath(fileName);
		return canonical == null || canonical.isBlank() ? null : canonical;
	}

}

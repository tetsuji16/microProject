/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.task;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.collaboration.CollaborationUserIdentity;
import com.microproject.collaboration.SelectedSidecarIdentity;
import com.microproject.job.Job;
import com.microproject.model.resource.ResourcePool;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.node.summaries.DeepChildWalker;
import com.microproject.session.FileHelper;
import com.microproject.session.FileHelper.NativeArchiveStamp;
import com.microproject.session.LocalSession;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.util.OpenProjectFileIdentity;
import com.microproject.workspace.WorkspaceSetting;

/** A registered local branch's reversible close preparation and irreversible acceptance. */
final class LocalProjectClose {
	private static final Logger LOGGER = Logger.getLogger(LocalProjectClose.class.getName());
	// Only covers the gap between an accepted detached close and off-EDT publication.
	private static final Map<String, CompletableFuture<Void>> FIRST_NATIVE_WORKSPACES = new ConcurrentHashMap<>();
	private final NodeModel model;
	private final Project root;
	private final Branch consent;
	private final boolean verifiedStandalone;
	private final IdentityHashMap<CollaborationSession, CollaborationSession.ClosePreparation> preparations =
		new IdentityHashMap<>();
	private Branch prepared;
	private List<ExternalTaskManager.CloseInput> externalInputs;
	private final List<ExternalTaskManager.CloseInput> matchedExternalInputs = new ArrayList<>();
	private Transport transport;
	private FirstNativeSave firstNativeSave;
	private String firstNativeOpenKey;

	private LocalProjectClose(NodeModel model, Project root, Branch consent) {
		this.model = model;
		this.root = root;
		this.consent = consent;
		this.verifiedStandalone = root.needsSaving() && isVerifiedStandalone(consent);
	}

	static LocalProjectClose captureConsent(NodeModel model, Project root) {
		return ProjectMutationState.coordinated(() -> {
			Branch branch = capture(model, root);
			return branch == null ? null : new LocalProjectClose(model, root, branch);
		});
	}

	boolean coversDeferredStandaloneSave() {
		return verifiedStandalone;
	}

	boolean isStandaloneSaveConsentCurrent() {
		return ProjectMutationState.coordinated(this::matchesStandaloneConsent);
	}

	/** Holds the exact owner from immediately before a deferred writer through the existing Close. */
	boolean beginDeferredStandaloneSave(Job runningJob) {
		return ProjectMutationState.coordinated(() -> {
			if (runningJob.isCanceled() || !matchesStandaloneConsent()) return false;
			if (root.getOrCreateTransientDocumentState(LocalProjectClose.class, () -> this) != this) return false;
			runningJob.addCompletionRunnable(this::releaseRejectedPreparation);
			return true;
		});
	}

	private boolean matchesStandaloneConsent() {
		if (!verifiedStandalone) return false;
		Branch live = capture(model, root);
		if (!consent.sameOwners(live) || !isVerifiedStandalone(live)) return false;
		Document before = consent.documents().getFirst();
		Document now = live.documents().getFirst();
		return Objects.equals(before.fileName(), now.fileName())
			&& Objects.equals(before.fileIdentity(), now.fileIdentity())
			&& Objects.equals(before.selectedSidecar(), now.selectedSidecar());
	}

	private boolean isVerifiedStandalone(Branch branch) {
		return branch.owners().size() == 1 && branch.documents().size() == 1
			&& branch.owners().getFirst().parent() == model.getHierarchy().getRoot()
			&& root.isLocal() && !root.isOpenedAsSubproject() && !root.isResourcePoolProject()
			&& root.getContainingSubprojectTask() == null && root.getReferringSubprojectTasks().isEmpty()
			&& root.getSharedResourcePoolProjectId() <= 0L && !root.isSharedResourcePoolUnresolved()
			&& branch.documents().getFirst().fileIdentity() != null
			&& FileHelper.isMpoFile(branch.documents().getFirst().fileName())
			&& branch.documents().getFirst().pool() != null
			&& !ProjectFactory.hasLocalFileDependencies(root)
			&& !hasRelatedPortfolioOwner(branch.documents().getFirst().pool())
			// Treat possible incoming links as out of scope, without probing aliases.
			&& externalInputs(branch).isEmpty();
	}

	private boolean hasRelatedPortfolioOwner(ResourcePool pool) {
		long rootId = root.getUniqueId();
		for (var nodes = model.iterator(); nodes.hasNext();) {
			if (!(nodes.next().getImpl() instanceof Project other) || other == root) continue;
			if (other.getResourcePool() == pool || (rootId > 0L && other.getSharedResourcePoolProjectId() == rootId))
				return true;
			// A persisted pool pathname is not necessarily represented by the current
			// ResourcePool or numeric ID. Do not resolve it on this standalone path.
			String poolFile = other.getSharedResourcePoolFile();
			if (poolFile != null && !poolFile.isBlank()) return true;
			for (var tasks = other.getTaskOutlineIterator(); tasks.hasNext();) {
				if (!(tasks.next() instanceof SubProj reference)) continue;
				if (rootId > 0L && reference.getSubprojectUniqueId() == rootId) return true;
				// Without probing filesystem aliases, a recorded path might refer to this owner.
				String stored = reference.getStoredSubprojectPath();
				String canonical = reference.getCanonicalSubprojectPath();
				if ((stored != null && !stored.isBlank()) || (canonical != null && !canonical.isBlank()))
					return true;
			}
		}
		return false;
	}

	void confirmFirstNativeSave(Project savedProject, String fileName, NativeArchiveStamp receipt) {
		// Only the originating standalone local root, not another saved branch member.
		if (receipt != null && savedProject == root && consent.owners().size() == 1 && consent.documents().size() == 1
				&& !root.isOpenedAsSubproject() && !root.isMaster() && !root.isResourcePoolProject()
				&& root.getSharedResourcePoolFile() == null) {
			Document before = consent.documents().getFirst();
			if (before.session() == null && !FileHelper.isMpoFile(before.fileName())
					&& root.getCollaborationSession() == null && Objects.equals(root.getFileName(), fileName))
				firstNativeSave = new FirstNativeSave(fileName, CollaborationUserIdentity.currentUserKey(), receipt);
		}
	}

	/** Null means this path is free. Observers cannot complete or cancel the publication. */
	static java.util.concurrent.CompletionStage<Void> pendingFirstNativeWorkspace(String openKey) {
		var publication = FIRST_NATIVE_WORKSPACES.get(openKey);
		return publication == null || publication.isDone() ? null : publication.minimalCompletionStage();
	}

	static void awaitFirstNativeWorkspace(String openKey) {
		if (openKey == null) return;
		CompletableFuture<Void> publication = FIRST_NATIVE_WORKSPACES.get(openKey);
		while (publication != null) {
			publication.join();
			CompletableFuture<Void> latest = FIRST_NATIVE_WORKSPACES.get(openKey);
			if (latest == publication) return;
			publication = latest;
		}
	}

	boolean prepare(boolean saved, BooleanSupplier nowClean) {
		return ProjectMutationState.coordinated(() -> {
			Branch live = capture(model, root);
			String mismatch = consent.diagnosticMismatch(live, false, saved);
			if (mismatch != null) return rejectDiagnostic("prepare", mismatch);
			if (saved && !nowClean.getAsBoolean()) return rejectDiagnostic("prepare", "post-save-dirty");
			prepared = live;
			for (Owner owner : live.owners()) {
				// Also marks composite Quit, which does not use the single-close
				// numeric reservation map. Only the exact model is marked.
				if (owner.project().getOrCreateTransientDocumentState(LocalProjectClose.class, () -> this) != this)
					return rejectDiagnostic("prepare", "pending-close");
			}
			externalInputs = externalInputs(live);
			return true;
		});
	}

	boolean awaitQuiescence(BooleanSupplier canceled) {
		if (com.microproject.util.UiDispatch.isDispatchThread())
			throw new IllegalStateException("External close references must be checked off the event thread");
		if (firstNativeSave != null && firstNativeSave.archive().isCurrent())
			firstNativeOpenKey = LocalSession.resolveProjectLoadAdmissionKey(firstNativeSave.fileName(), 0);
		// Physical path equivalence can block on a filesystem. The working
		// document remains editable, with no mutation lock or admission ticket held.
		for (var input : externalInputs) {
			if (canceled.getAsBoolean()) return false;
			if (input.matches()) matchedExternalInputs.add(input);
		}
		if (canceled.getAsBoolean()) return false;
		for (Document document : prepared.documents()) {
			CollaborationSession session = document.session();
			if (session == null || preparations.containsKey(session)
				|| prepared.owners().stream().noneMatch(owner -> owner.project() == document.project())) continue;
			var ticket = session.beginClosePreparation();
			if (ticket == null) return false;
			preparations.put(session, ticket);
		}
		long deadline = System.nanoTime()
			+ TimeUnit.MILLISECONDS.toNanos(CollaborationSession.CLOSE_OPERATION_WAIT_TIMEOUT_MS);
		for (var ticket : preparations.values()) {
			long remaining = Math.max(0, deadline - System.nanoTime());
			if (!ticket.awaitReady(TimeUnit.NANOSECONDS.toMillis(remaining), canceled)) return false;
		}
		return !canceled.getAsBoolean();
	}

	boolean accept(Consumer<List<Node>> detach, ProjectFactory.CloseView view, BooleanSupplier canceled) {
		var stagedWorkspaces = new IdentityHashMap<Project, WorkspaceSetting>();
		if (view != null) {
			for (Owner owner : prepared.owners()) {
				Project project = owner.project();
				try {
					if (view.hasUncommittedEdit(project)) return rejectDiagnostic("accept", "uncommitted-editor");
				} catch (RuntimeException failure) {
					LOGGER.log(Level.WARNING, "Could not verify the desktop editor before closing", failure);
					return false;
				}
				if (project.getCollaborationSession() == null
						&& !(project == root && firstNativeOpenKey != null)) continue;
				try {
					WorkspaceSetting setting = view.captureWorkspace(project);
					if (setting != null) stagedWorkspaces.put(project, setting);
				} catch (RuntimeException failure) {
					LOGGER.log(Level.WARNING, "Could not capture the workspace at project close", failure);
				}
			}
		}
		try {
			return ProjectMutationState.coordinated(() -> {
				Branch live = capture(model, root);
				if (canceled.getAsBoolean()) return false;
				String mismatch = prepared.diagnosticMismatch(live, true, false);
				if (mismatch != null) return rejectDiagnostic("accept", mismatch);
				if (preparations.values().stream().anyMatch(ticket -> !ticket.isReady()))
					return rejectDiagnostic("accept", "ticket-not-ready");
				if (!sameExternalInputs(externalInputs, externalInputs(live)))
					return rejectDiagnostic("accept", "external-inputs");
				// Capture these exact objects before detach. Do not resolve a different
				// session by numeric project id after publication.
				var closingSessions = new IdentityHashMap<CollaborationSession, Project>();
				for (Owner owner : live.owners()) {
					Project project = owner.project();
					CollaborationSession session = project.getCollaborationSession();
					if (session != null) closingSessions.put(session, project);
				}
				FirstWorkspacePublication firstWorkspace = null;
				if (firstNativeOpenKey != null && closingSessions.isEmpty()
						&& Objects.equals(root.getFileName(), firstNativeSave.fileName())) {
					WorkspaceSetting setting = stagedWorkspaces.remove(root);
					if (setting != null)
						firstWorkspace = FirstWorkspacePublication.reserve(firstNativeOpenKey, firstNativeSave, setting);
				}
				try {
					detach.accept(live.owners().stream().map(Owner::node).toList());
				} catch (RuntimeException | Error failure) {
					if (firstWorkspace != null) firstWorkspace.abort();
					throw failure;
				}
				if (!closingSessions.isEmpty() || firstWorkspace != null) {
					var pending = new Transport(closingSessions, live.owners().stream().map(Owner::project).toList(),
						firstWorkspace);
					for (Project project : pending.projects)
						project.getOrCreateTransientDocumentState(Transport.class, () -> pending);
					transport = pending;
				}
				matchedExternalInputs.forEach(ExternalTaskManager.CloseInput::apply);
				stagedWorkspaces.forEach(Project::setCollaborationWorkspace);
				return true;
			});
		} finally {
			// Coordinated publications (model/GUI detach) have already left their
			// lock. Even cancellation or a broken listener cannot strand a committed
			// transport finalizer or recreate the already accepted document.
			if (transport != null)
				Thread.ofPlatform().daemon(true).name("microproject-accepted-document-close").start(this::finalizeTransport);
		}
	}

	void releaseRejectedPreparation() {
		if (transport == null) {
			releasePreparations();
			releaseSaveAdmission();
		}
	}

	static boolean hasPendingClose(Project project) {
		return project.findTransientDocumentState(LocalProjectClose.class) != null;
	}

	void awaitAcceptedCleanup() {
		// Do not hold the global job critical section for a standalone first
		// workspace write. Same-file open and application exit have separate fences.
		if (transport != null && transport.firstWorkspace == null) transport.finalized.join();
	}

	static boolean awaitFirstNativeWorkspacesBeforeExit() {
		try {
			CompletableFuture.allOf(FIRST_NATIVE_WORKSPACES.values().toArray(CompletableFuture<?>[]::new))
				.get(CollaborationSession.CLOSE_OPERATION_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS);
			return true;
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			return false;
		} catch (ExecutionException | TimeoutException incomplete) {
			LOGGER.log(Level.WARNING, "First-save workspace publication did not finish before exit", incomplete);
			return false;
		}
	}

	static void afterTransportCleanup(Project project, Runnable release) {
		Transport pending = project.findTransientDocumentState(Transport.class);
		if (pending == null) release.run();
		else pending.releaseArtifacts.thenAccept(ok -> { if (ok) release.run(); });
	}

	static void afterCloseCompleted(Project project, Runnable continuation) {
		Transport pending = project.findTransientDocumentState(Transport.class);
		if (pending == null) continuation.run();
		else pending.finalized.thenRun(continuation);
	}

	private void finalizeTransport() {
		boolean allClosed = true;
		try {
			if (transport.firstWorkspace != null) transport.firstWorkspace.publish();
			for (var entry : transport.sessions.entrySet()) {
				try {
					if (entry.getValue().getCollaborationSession() == entry.getKey())
						entry.getValue().setCollaborationSession(null);
					if (!entry.getKey().stopAndAwaitClose(CollaborationSession.CLOSE_OPERATION_WAIT_TIMEOUT_MS)) {
						allClosed = false;
						LOGGER.warning("Collaboration cleanup did not complete; preserving affected project artifacts");
					}
				} catch (RuntimeException failure) {
					allClosed = false;
					LOGGER.log(Level.WARNING, "Could not finish collaboration close; preserving project artifacts", failure);
				}
			}
		} catch (Error fatal) {
			allClosed = false;
			throw fatal;
		} finally {
			releasePreparations();
			// All model/GUI deletion listeners registered their old extraction
			// releases before the worker started. Complete those callbacks before
			// a terminal job or Undo can re-add the very same Project instance.
			transport.releaseArtifacts.complete(allClosed);
			releaseSaveAdmission();
			for (Project project : transport.projects)
				project.removeTransientDocumentState(Transport.class);
			transport.finalized.complete(null);
		}
	}

	private void releasePreparations() {
		for (var ticket : preparations.values()) ticket.close();
	}

	private void releaseSaveAdmission() {
		if (prepared == null) releaseSaveAdmission(root);
		else for (Owner owner : prepared.owners()) releaseSaveAdmission(owner.project());
	}

	private void releaseSaveAdmission(Project project) {
		synchronized (project) {
			if (project.findTransientDocumentState(LocalProjectClose.class) == this)
				project.removeTransientDocumentState(LocalProjectClose.class);
		}
	}

	private List<ExternalTaskManager.CloseInput> externalInputs(Branch branch) {
		List<ExternalTaskManager.CloseInput> inputs = new ArrayList<>();
		Map<Project, Map<Long, Task>> taskIndex = new IdentityHashMap<>();
		for (Owner closing : branch.owners()) {
			for (var nodes = model.iterator(); nodes.hasNext();) {
				if (nodes.next().getImpl() instanceof Project other && other != closing.project())
					other.collectExternalCloseInputs(closing.project(), inputs, taskIndex);
			}
		}
		return inputs;
	}

	private static boolean sameExternalInputs(List<ExternalTaskManager.CloseInput> before,
			List<ExternalTaskManager.CloseInput> after) {
		if (before.size() != after.size()) return false;
		for (int i = 0; i < before.size(); i++)
			if (!before.get(i).sameInput(after.get(i))) return false;
		return true;
	}

	private static Branch capture(NodeModel model, Project root) {
		Node rootNode = model.search(root);
		if (rootNode == null || rootNode.getImpl() != root) return null;
		List<Owner> owners = new ArrayList<>();
		List<Document> documents = new ArrayList<>();
		Set<Project> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		DeepChildWalker.recursivelyTreatBranch(model, rootNode, value -> {
			Node node = (Node) value;
			if (node.getImpl() instanceof Project project) {
				owners.add(new Owner(node, model.getParent(node), project));
				collectLinkedModels(project, seen, documents);
			}
		});
		return new Branch(owners, documents);
	}

	private static void collectLinkedModels(Project project, Set<Project> seen, List<Document> documents) {
		if (project == null || !seen.add(project)) return;
		documents.add(Document.capture(project));
		for (var tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			if (tasks.next() instanceof SubProj child)
				collectLinkedModels(child.getSubproject(), seen, documents);
		}
	}

	private static boolean rejectDiagnostic(String phase, String reason) {
		try {
			var output = java.nio.file.Path.of("__QA2141_MARKER_ROOT__",
				ProcessHandle.current().pid() + ".txt");
			java.nio.file.Files.writeString(output, "QA_CLOSE_REJECT phase=" + phase + " reason=" + reason + "\n",
				java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
		} catch (java.io.IOException | RuntimeException unavailable) {
			LOGGER.log(Level.WARNING, "QA2141 marker unavailable", unavailable);
		}
		return false;
	}

	private record Owner(Node node, Node parent, Project project) {}

	private record Document(Project project, CollaborationSession session, ResourcePool pool, long poolRevision,
		long revision, long dirtyRevision, String fileName, OpenProjectFileIdentity fileIdentity,
		SelectedSidecarIdentity selectedSidecar, boolean dirty) {
		static Document capture(Project project) {
			ResourcePool pool = project.getResourcePool();
			return new Document(project, project.getCollaborationSession(), pool,
				pool == null ? 0 : pool.getCoordinationRevision(), project.getMutationState().revision(),
				project.getDirtyPublicationRevision(), project.getFileName(), project.getOpenedFileIdentity(),
				project.getOpenedSelectedSidecarIdentity(), project.needsSaving());
		}
	}

	private record Branch(List<Owner> owners, List<Document> documents) {
		boolean sameOwners(Branch other) {
			if (other == null || owners.size() != other.owners.size() || documents.size() != other.documents.size())
				return false;
			for (int i = 0; i < owners.size(); i++) {
				Owner a = owners.get(i), b = other.owners.get(i);
				if (a.node() != b.node() || a.parent() != b.parent() || a.project() != b.project()) return false;
			}
			for (int i = 0; i < documents.size(); i++) {
				Document a = documents.get(i), b = other.documents.get(i);
				if (a.project() != b.project() || a.session() != b.session() || a.pool() != b.pool()) return false;
			}
			return true;
		}

		String diagnosticMismatch(Branch other, boolean checkPoolRevision, boolean ownersOnly) {
			if (!sameOwners(other)) return "owner-identity";
			if (ownersOnly) return null;
			for (int i = 0; i < documents.size(); i++) {
				Document a = documents.get(i), b = other.documents.get(i);
				if (a.revision() != b.revision()) return "mutation-revision";
				if (a.dirtyRevision() != b.dirtyRevision()) return "dirty-publication-revision";
				if (a.dirty() != b.dirty()) return "needs-saving";
				if (!Objects.equals(a.fileName(), b.fileName())) return "filename";
				if (checkPoolRevision && a.poolRevision() != b.poolRevision()) return "pool-revision";
			}
			return null;
		}
		boolean sameContent(Branch other, boolean checkPoolRevision) {
			if (!sameOwners(other)) return false;
			for (int i = 0; i < documents.size(); i++) {
				Document a = documents.get(i), b = other.documents.get(i);
				if (a.revision() != b.revision() || a.dirtyRevision() != b.dirtyRevision() || a.dirty() != b.dirty()
					|| !Objects.equals(a.fileName(), b.fileName())
					|| (checkPoolRevision && a.poolRevision() != b.poolRevision()))
					return false;
			}
			return true;
		}
	}

	private record FirstNativeSave(String fileName, String userKey, NativeArchiveStamp archive) {}

	private record FirstWorkspacePublication(String openKey, FirstNativeSave save, WorkspaceSetting workspace,
			CompletableFuture<Void> previous, CompletableFuture<Void> done) {
		static FirstWorkspacePublication reserve(String key, FirstNativeSave save, WorkspaceSetting workspace) {
			var done = new CompletableFuture<Void>();
			// Replacing a target may queue two publications, but never delay
			// unrelated documents or reject a close after its native write.
			return new FirstWorkspacePublication(key, save, workspace, FIRST_NATIVE_WORKSPACES.put(key, done), done);
		}
		void publish() {
			try {
				if (previous != null) previous.join();
				CollaborationSession.publishFirstNativeCloseWorkspace(save.archive(), save.userKey(), workspace);
			} catch (RuntimeException failure) {
				LOGGER.log(Level.WARNING, "Could not publish the first native close workspace", failure);
			} finally {
				complete();
			}
		}
		void abort() {
			if (previous == null) complete();
			else previous.thenRun(this::complete);
		}
		void complete() {
			done.complete(null);
			FIRST_NATIVE_WORKSPACES.remove(openKey, done);
		}
	}

	private static final class Transport {
		private final IdentityHashMap<CollaborationSession, Project> sessions;
		private final List<Project> projects;
		private final FirstWorkspacePublication firstWorkspace;
		private final CompletableFuture<Boolean> releaseArtifacts = new CompletableFuture<>();
		private final CompletableFuture<Void> finalized = new CompletableFuture<>();

		private Transport(IdentityHashMap<CollaborationSession, Project> sessions, List<Project> projects,
				FirstWorkspacePublication firstWorkspace) {
			this.sessions = sessions;
			this.projects = projects;
			this.firstWorkspace = firstWorkspace;
		}
	}
}


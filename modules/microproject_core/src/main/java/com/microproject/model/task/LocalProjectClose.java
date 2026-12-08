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
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.model.resource.ResourcePool;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.node.summaries.DeepChildWalker;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.workspace.WorkspaceSetting;

/** A registered local branch's reversible close preparation and irreversible acceptance. */
final class LocalProjectClose {
	private static final Logger LOGGER = Logger.getLogger(LocalProjectClose.class.getName());
	private final NodeModel model;
	private final Project root;
	private final Branch consent;
	private final IdentityHashMap<CollaborationSession, CollaborationSession.ClosePreparation> preparations =
		new IdentityHashMap<>();
	private Branch prepared;
	private List<ExternalTaskManager.CloseInput> externalInputs;
	private final List<ExternalTaskManager.CloseInput> matchedExternalInputs = new ArrayList<>();
	private Transport transport;

	private LocalProjectClose(NodeModel model, Project root, Branch consent) {
		this.model = model;
		this.root = root;
		this.consent = consent;
	}

	static LocalProjectClose captureConsent(NodeModel model, Project root) {
		Branch branch = ProjectMutationState.coordinated(() -> capture(model, root));
		return branch == null ? null : new LocalProjectClose(model, root, branch);
	}

	boolean prepare(boolean saved, BooleanSupplier nowClean) {
		return ProjectMutationState.coordinated(() -> {
			Branch live = capture(model, root);
			if (!consent.sameOwners(live) || (saved ? !nowClean.getAsBoolean() : !consent.sameContent(live, false)))
				return false;
			prepared = live;
			for (Owner owner : live.owners()) {
				// Also marks composite Quit, which does not use the single-close
				// numeric reservation map. Only the exact model is marked.
				if (owner.project().getOrCreateTransientDocumentState(LocalProjectClose.class, () -> this) != this)
					return false;
			}
			externalInputs = externalInputs(live);
			return true;
		});
	}

	boolean awaitQuiescence(BooleanSupplier canceled) {
		if (com.microproject.util.UiDispatch.isDispatchThread())
			throw new IllegalStateException("External close references must be checked off the event thread");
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
					if (view.hasUncommittedEdit(project)) return false;
				} catch (RuntimeException failure) {
					LOGGER.log(Level.WARNING, "Could not verify the desktop editor before closing", failure);
					return false;
				}
				if (project.getCollaborationSession() == null) continue;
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
				if (canceled.getAsBoolean() || !prepared.sameContent(live, true)
					|| preparations.values().stream().anyMatch(ticket -> !ticket.isReady())
					|| !sameExternalInputs(externalInputs, externalInputs(live)))
					return false;
				// Capture these exact objects before detach. Do not resolve a different
				// session by numeric project id after publication.
				var closingSessions = new IdentityHashMap<CollaborationSession, Project>();
				for (Owner owner : live.owners()) {
					Project project = owner.project();
					CollaborationSession session = project.getCollaborationSession();
					if (session != null) closingSessions.put(session, project);
				}
				detach.accept(live.owners().stream().map(Owner::node).toList());
				matchedExternalInputs.forEach(ExternalTaskManager.CloseInput::apply);
				stagedWorkspaces.forEach(Project::setCollaborationWorkspace);
				if (!closingSessions.isEmpty()) {
					var pending = new Transport(closingSessions, live.owners().stream().map(Owner::project).toList());
					for (Project project : pending.projects)
						project.getOrCreateTransientDocumentState(Transport.class, () -> pending);
					transport = pending;
				}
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
		if (transport != null) transport.finalized.join();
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
		if (prepared == null) return;
		for (Owner owner : prepared.owners()) {
			Project project = owner.project();
			synchronized (project) {
				if (project.findTransientDocumentState(LocalProjectClose.class) == this)
					project.removeTransientDocumentState(LocalProjectClose.class);
			}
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

	private record Owner(Node node, Node parent, Project project) {}

	private record Document(Project project, CollaborationSession session, ResourcePool pool, long poolRevision,
		long revision, long dirtyRevision, String fileName, boolean dirty) {
		static Document capture(Project project) {
			ResourcePool pool = project.getResourcePool();
			return new Document(project, project.getCollaborationSession(), pool,
				pool == null ? 0 : pool.getCoordinationRevision(), project.getMutationState().revision(),
				project.getDirtyPublicationRevision(), project.getFileName(), project.needsSaving());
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

	private static final class Transport {
		private final IdentityHashMap<CollaborationSession, Project> sessions;
		private final List<Project> projects;
		private final CompletableFuture<Boolean> releaseArtifacts = new CompletableFuture<>();
		private final CompletableFuture<Void> finalized = new CompletableFuture<>();

		private Transport(IdentityHashMap<CollaborationSession, Project> sessions, List<Project> projects) {
			this.sessions = sessions;
			this.projects = projects;
		}
	}
}

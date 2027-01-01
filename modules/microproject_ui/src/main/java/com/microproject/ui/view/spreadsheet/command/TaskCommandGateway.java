/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet.command;

import java.awt.Component;
import java.util.Objects;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import com.microproject.task.commands.PastePreflight;
import com.microproject.task.commands.PastePreflight.Row;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import javax.swing.SwingUtilities;
import javax.swing.tree.TreeNode;
import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;

import com.microproject.collaboration.CollaborationLockUnavailableException;
import com.microproject.collaboration.CollaborationMetadataStore;
import com.microproject.configuration.Configuration;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.undo.EditSupport;

import com.microproject.ui.view.collaboration.CollaborationHelper;
import com.microproject.node.Node;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.datatype.DurationDefaults;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.node.model.NodeModel;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.TaskCellLinkPlan;
import com.microproject.model.dependency.TaskCellCommand;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.schedule.Schedule;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.NormalTask;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.model.task.ProjectOutlineSnapshot;
import com.microproject.model.task.ProjectTaskSnapshot;
import com.microproject.model.task.Task;
import com.microproject.node.hierarchy.TaskOutdentPlan;
import com.microproject.ui.view.model.cache.ProjectionRowKey;
import com.microproject.ui.view.model.cache.RevisionedProjectionIndex;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.association.AssociationList;
import com.microproject.association.InvalidAssociationException;
import com.microproject.i18n.Messages;
import com.microproject.util.Alert;
import com.microproject.util.ClassUtils;
import com.microproject.util.OpenProjectFileIdentity;

/** Resolves task edits against the current projection before entering the canonical field/Undo path. */
public final class TaskCommandGateway {
	private TaskCommandGateway() {
	}

	/** Resolves visible Gantt/Network endpoints to stable task keys before using the shared dependency command. */
	public static TaskCommandResult createDependency(NodeModelCache cache, GraphicNode startNode,
			GraphicNode endNode, Object eventSource) throws InvalidAssociationException {
		return createDependency(cache, startNode, endNode, eventSource, null);
	}

	public static TaskCommandResult createDependency(NodeModelCache cache, GraphicNode startNode,
			GraphicNode endNode, Object eventSource, Component dialogParent) throws InvalidAssociationException {
		return createDependencyInProject(cache, startNode, endNode, eventSource, dialogParent, LinkMode.SELECTED_TASKS);
	}

	/** Network link gestures explicitly name both endpoints; linked-project markers follow the single-edge policy. */
	public static TaskCommandResult createExplicitDependency(NodeModelCache cache, GraphicNode startNode,
			GraphicNode endNode, Object eventSource, Component dialogParent) throws InvalidAssociationException {
		return createDependencyInProject(cache, startNode, endNode, eventSource, dialogParent, LinkMode.EXPLICIT_PAIR);
	}

	private enum LinkMode { SELECTED_TASKS, EXPLICIT_PAIR }

	private static TaskCommandResult createDependencyInProject(NodeModelCache cache, GraphicNode startNode,
			GraphicNode endNode, Object eventSource, Component dialogParent, LinkMode mode) throws InvalidAssociationException {
		if (cache == null || !(cache.getModel().getDataFactory() instanceof Project))
			return new TaskCommandResult(TaskCommandResult.Status.INVALID_INTENT, "dependency-requires-project-model");
		if (startNode == null || endNode == null || startNode.getNode() == null
				|| endNode.getNode() == null || !(startNode.getNode().getImpl() instanceof Task)
				|| !(endNode.getNode().getImpl() instanceof Task))
			throw new InvalidAssociationException("Dependencies require two task rows");
		RevisionedProjectionIndex projection = cache.getVisibleNodes().getProjectionIndex();
		int startRow = projection.rowForNode(startNode);
		int endRow = projection.rowForNode(endNode);
		if (startRow < 0 || endRow < 0 || !(projection.keyAt(startRow) instanceof ProjectionRowKey.TaskRow startKey)
				|| !(projection.keyAt(endRow) instanceof ProjectionRowKey.TaskRow endKey))
			throw new InvalidAssociationException("Dependency tasks are not in the active projection");
		if (startKey.taskKey().equals(endKey.taskKey()))
			throw new InvalidAssociationException("A task cannot depend on itself");
		TaskCommandResult result = execute(cache, new TaskDependencyIntent(TaskDependencyIntent.Operation.LINK,
			List.of(startKey, endKey), projection.topologyRevision(), null), eventSource, dialogParent, mode);
		if (result.status() == TaskCommandResult.Status.LOCKED)
			return result;
		if (result.status() != TaskCommandResult.Status.CHANGED && result.status() != TaskCommandResult.Status.NO_CHANGE)
			throw new InvalidAssociationException("Unable to create task dependency: " + result.reason());
		return result;
	}

	/** The initiating document must own both concrete task objects for this local dialog command. */
	public static boolean hasLocalDependencyOwner(Project project, Task predecessor, Task successor) {
		return project != null && predecessor != null && successor != null
			&& predecessor.getProject() == project && successor.getProject() == project
			&& predecessor.getOwningProject() == project && successor.getOwningProject() == project;
	}

	private record LocalDependencyResult(Dependency dependency, boolean changed) { }

	/** Add is idempotent for the same typed link; differing properties belong to the edit command. */
	public static Dependency createLocalDependency(Project project, Task predecessor, Task successor,
			DependencyType.Kind type, long lag, Object eventSource) throws InvalidAssociationException {
		return localDependency(project, predecessor, successor, (service, before) -> {
			service.validateExplicitLinkEndpoints(predecessor, successor);
			if (before != null) {
				if (before.getLag() == lag && before.getDependencyKind() == type)
					return new LocalDependencyResult(before, false);
				throw new InvalidAssociationException(Messages.getString("Message.dependencyAlreadyExistsForEdit"));
			}
			return new LocalDependencyResult(service.newDependency(predecessor, successor, type, lag, eventSource, project), true);
		}, Objects::isNull, null).dependency();
	}

	/** The exact relationship visible to one local properties editor before any prompts. */
	public record DependencyEditTarget(Dependency edge, Task predecessor, Task successor,
			DependencyType.Kind type, long lag) {
		public static DependencyEditTarget capture(Dependency edge) {
			return new DependencyEditTarget(edge, (Task) edge.getPredecessor(), (Task) edge.getSuccessor(),
				edge.getDependencyKind(), edge.getLag());
		}
	}

	/** Exact live owners/edge for Properties over two file-backed ordinary documents. */
	public static final class CrossDocumentDependencyTarget {
		private final CrossDocumentPair pair;
		private final DependencyEditTarget expected;
		private final boolean disabled;
		private final String predecessorLabel;
		private final String successorLabel;
		private final DurationDefaults durationDefaults;

		private CrossDocumentDependencyTarget(CrossDocumentPair pair, Dependency edge) {
			this.pair = pair;
			expected = DependencyEditTarget.capture(edge);
			disabled = edge.isDisabled();
			predecessorLabel = edge.getQualifiedPredecessorName();
			successorLabel = edge.getQualifiedSuccessorName();
			durationDefaults = pair.predecessor.project().getDurationDefaults();
		}

		public String predecessorLabel() { return predecessorLabel; }
		public String successorLabel() { return successorLabel; }
		public DependencyType.Kind type() { return expected.type(); }
		public long lag() { return expected.lag(); }
		public DurationDefaults durationDefaults() { return durationDefaults; }
		public boolean isDisabled() { return disabled; }
		public boolean isReadOnly() { return pair.isReadOnly(); }
	}

	private record CrossDocumentEndpoint(Task task, Project project, OpenProjectFileIdentity file,
			CollaborationSession session) {
		boolean needsNativeLease() {
			// File/Open also records an identity for XML and POD, without starting collaboration.
			// Use the selected name (which can be an alias), not just the canonical suffix.
			String selected = project.getFileName();
			return session != null || CollaborationMetadataStore.isMpoCollaborationCandidate(
				selected == null || selected.isBlank() ? file.path().toString() : selected);
		}

		boolean isBound() {
			return session != null && file.equals(project.getOpenedFileIdentity())
				&& project.getCollaborationSession() == session && session.isActiveBindingFor(project, file);
		}
	}

	/**
	 * Classify file-backed ordinary relationships separately from live admission.
	 * A remaining Calendar row may refer to a recently closed endpoint; it must
	 * still enter the guarded route, never a legacy setter on the detached task.
	 */
	public static CrossDocumentDependencyTarget captureCrossDocumentDependency(Project initiating, Dependency edge) {
		return ProjectMutationState.coordinated(() -> {
			Task from = (Task) edge.getPredecessor(), to = (Task) edge.getSuccessor();
			var pair = crossDocumentPair(initiating, from, to, new IdentityHashMap<>());
			return pair == null ? null : new CrossDocumentDependencyTarget(pair, edge);
		});
	}

	private record CrossDocumentPair(ProjectFactory factory, Project initiating,
			CrossDocumentEndpoint predecessor, CrossDocumentEndpoint successor) {
		boolean isReadOnly() {
			return predecessor.project().isReadOnly() || successor.project().isReadOnly();
		}

		void validate() throws InvalidAssociationException {
			if (ProjectFactory.getInstance() != factory
					|| (initiating != predecessor.project() && initiating != successor.project())
					|| predecessor.file().equals(successor.file()) || predecessor.session() == successor.session()
					|| predecessor.project().getResourcePool() == successor.project().getResourcePool()
					|| !stillAllowed(factory, predecessor) || !stillAllowed(factory, successor))
				throw new InvalidAssociationException(Messages.getString("Message.dependencyChangedWhileEditing"));
		}
	}

	private static CrossDocumentPair crossDocumentPair(Project initiating, Task from, Task to,
			Map<Project, Boolean> standalone) {
		Project first = from.getProject(), second = to.getProject();
		if (first == null || second == null || first == second || first.getResourcePool() == second.getResourcePool()
				|| !standaloneTask(from) || !standaloneTask(to)
				|| !standalone.computeIfAbsent(first, TaskCommandGateway::standaloneProject)
				|| !standalone.computeIfAbsent(second, TaskCommandGateway::standaloneProject))
			return null;
		OpenProjectFileIdentity firstFile = first.getOpenedFileIdentity(), secondFile = second.getOpenedFileIdentity();
		if (firstFile == null || secondFile == null)
			return null; // Unsaved/unbound documents keep their existing separate route.
		return new CrossDocumentPair(ProjectFactory.getInstance(), initiating,
			new CrossDocumentEndpoint(from, first, firstFile, first.getCollaborationSession()),
			new CrossDocumentEndpoint(to, second, secondFile, second.getCollaborationSession()));
	}

	private static boolean standaloneTask(Task task) {
		return task instanceof NormalTask && !task.isSubproject() && !task.isExternal() && !task.isInSubproject();
	}

	private static boolean standaloneProject(Project project) {
		return project.isLocal() && !project.isOpenedAsSubproject() && !project.isResourcePoolProject()
			&& (project.getSharedResourcePoolFile() == null || project.getSharedResourcePoolFile().isBlank())
			&& project.getTaskList().stream().noneMatch(candidate -> candidate.isSubproject() || candidate.isInSubproject());
	}

	private static boolean stillAllowed(ProjectFactory factory, CrossDocumentEndpoint endpoint) {
		Project project = endpoint.project();
		Task task = endpoint.task();
		if (!standaloneProject(project) || !ordinaryLocalTask(project, task)
				|| task.getMasterDocument() != project || !endpoint.isBound()
				|| factory.hasPendingClose(project) || project.getTaskList().stream().noneMatch(candidate -> candidate == task))
			return false;
		NodeModel model = project.getTaskModel();
		Node node = model.search(task);
		if (node == null || node.getImpl() != task || !attachedToOutline(model, node))
			return false;
		// The file binding is already captured, so this performs no path or sidecar I/O.
		int[] owners = new int[1];
		boolean[] exact = new boolean[1];
		factory.getPortfolio().forProjects(open -> {
			if (endpoint.file().equals(open.getOpenedFileIdentity())) {
				owners[0]++;
				exact[0] |= open == project;
			}
		});
		return exact[0] && owners[0] == 1;
	}

	@FunctionalInterface
	public interface CrossDocumentCreation {
		Dependency create(DependencyType.Kind type, long lag, Object source) throws InvalidAssociationException;
	}

	/** Capture before any modal prompt; classify each project just once for large task lists. */
	public static Map<Task, CrossDocumentCreation> captureCrossDocumentCreations(Task current,
			List<Task> candidates, boolean predecessors) {
		return ProjectMutationState.coordinated(() -> {
			Map<Task, CrossDocumentCreation> result = new IdentityHashMap<>();
			Map<Project, Boolean> standalone = new IdentityHashMap<>();
			for (Task candidate : candidates) {
				Task from = predecessors ? candidate : current, to = predecessors ? current : candidate;
				var pair = crossDocumentPair(current.getProject(), from, to, standalone);
				if (pair != null && pair.predecessor.needsNativeLease() && pair.successor.needsNativeLease()
						&& ordinaryLocalTask(pair.predecessor.project(), from)
						&& ordinaryLocalTask(pair.successor.project(), to))
					result.put(candidate, (type, lag, source) -> createCrossDocumentDependency(pair, type, lag, source));
			}
			return result;
		});
	}

	private static Dependency createCrossDocumentDependency(CrossDocumentPair pair,
			DependencyType.Kind type, long lag, Object source) throws InvalidAssociationException {
		Task from = pair.predecessor.task(), to = pair.successor.task();
		var history = pair.initiating.getUndoController();
		if (history == null || Thread.holdsLock(history) || ProjectMutationState.isCoordinatorHeldByCurrentThread())
			throw new InvalidAssociationException(Messages.getString("Message.dependencyChangedWhileEditing"));
		return withCrossDocumentLocks(pair, execute -> {
			if (pair.isReadOnly())
				throw new InvalidAssociationException(Messages.getString("Message.dependencyReadOnly"));
			var outgoing = from.getSuccessorList().findRight(to);
			if (outgoing != to.getPredecessorList().findLeft(from))
				throw new InvalidAssociationException(Messages.getString("Message.dependencyChangedWhileEditing"));
			if (outgoing instanceof Dependency existing) {
				if (existing.getDependencyKind() == type && existing.getLag() == lag)
					return existing;
				throw new InvalidAssociationException(Messages.getString("Message.dependencyAlreadyExistsForEdit"));
			}
			// A prepared receipt cannot be replayed as one child of an ambient edit.
			if (history != pair.initiating.getUndoController() || history.getDataFactory() != pair.initiating
					|| !history.getEditSupport().mayStartGuardedCommand() || history.getEditSupport().hasPendingHistory()
					|| source == null || EditSupport.isUndoEditSource(source))
				throw new InvalidAssociationException(Messages.getString("Message.dependencyChangedWhileEditing"));
			return execute ? DependencyService.getInstance().newDependency(from, to, type, lag, source, pair.initiating,
				edge -> new CrossDocumentCreationEdit(pair, edge)) : null;
		}, () -> from.getSuccessorList().findRight(to) != null || to.getPredecessorList().findLeft(from) != null);
	}

	private static final class LockRefusal extends InvalidAssociationException {
		private static final long serialVersionUID = 1L;
		LockRefusal(String message) { super(message); }
	}

	/** Only native Add uses this receipt. It cannot follow a Close or Save As into another binding. */
	private static final class CrossDocumentCreationEdit extends AbstractUndoableEdit implements EditSupport.PreparedReplay {
		private static final long serialVersionUID = 1L;
		private final transient CrossDocumentPair pair;
		private final transient DependencyEditTarget target;
		private final transient DataFactoryUndoController history;
		private final long fromId;
		private final long toId;
		private final long fromProjectId;
		private final long toProjectId;
		private final transient DependencyHistoryFeedback feedback = new DependencyHistoryFeedback();
		private transient boolean acknowledging;

		CrossDocumentCreationEdit(CrossDocumentPair pair, Dependency edge) {
			this.pair = pair;
			target = DependencyEditTarget.capture(edge);
			history = pair.initiating.getUndoController();
			fromId = target.predecessor().getUniqueId();
			toId = target.successor().getUniqueId();
			fromProjectId = target.predecessor().getProjectId();
			toProjectId = target.successor().getProjectId();
		}

		@Override public String getPresentationName() { return "DependencyCreation"; }

		@Override public void die() {
			super.die();
			// Swing discards this particular Redo when a new branch is recorded.
			if (feedback != null) feedback.discarded();
		}

		@Override public void undo() {
			if (!acknowledging) throw new CannotUndoException();
			super.undo();
		}

		@Override public void redo() {
			if (!acknowledging) throw new CannotRedoException();
			super.redo();
		}

		private boolean current(DataFactoryUndoController.CellStep step) throws InvalidAssociationException {
			var edge = target.edge();
			var from = target.predecessor();
			var to = target.successor();
			var expected = step.undoing() ? edge : null;
			if (!step.current(history, this) || history != pair.initiating.getUndoController()
					|| history.getDataFactory() != pair.initiating || !history.getEditSupport().mayStartGuardedCommand()
					|| pair.isReadOnly() || from.isReadOnly() || to.isReadOnly()
					|| from.getProject().getSchedulingAlgorithm() == null || to.getProject().getSchedulingAlgorithm() == null
					|| from.getUniqueId() != fromId || to.getUniqueId() != toId
					|| from.getProjectId() != fromProjectId || to.getProjectId() != toProjectId
					|| edge.getPredecessor() != from || edge.getSuccessor() != to || edge.isDisabled()
					|| edge.getDependencyKind() != target.type() || edge.getLag() != target.lag()
					|| from.getSuccessorList().findRight(to) != expected
					|| to.getPredecessorList().findLeft(from) != expected) return false;
			if (!step.undoing()) edge.testValid(false);
			return true;
		}

		@Override public void replay(DataFactoryUndoController.CellStep step) {
			if (history == null || Thread.holdsLock(history) || ProjectMutationState.isCoordinatorHeldByCurrentThread()) return;
			boolean[] applied = { false };
			boolean locked = false;
			try {
				withCrossDocumentLocks(pair, execute -> {
					synchronized (history) {
						if (!current(step)) return false;
						if (!execute) return null;
						DependencyService.getInstance().replayCreation(target.edge(), step.undoing(), this, () -> {
							acknowledging = true;
							try {
								step.advance();
								applied[0] = true;
							} finally {
								acknowledging = false;
							}
						});
						return true;
					}
				}, () -> applied[0]);
			} catch (InvalidAssociationException denied) {
				// As with cell replay, leave the original step in place on refusal.
				if (applied[0]) throw new IllegalStateException("Dependency history was already applied", denied);
				locked = denied instanceof LockRefusal;
			} finally {
				if (applied[0]) feedback.applied(history, step.undoing());
			}
			if (!applied[0]) feedback.refused(history, step.undoing(), locked);
		}
	}

	public static boolean applyCrossDocumentDependencyProperties(CrossDocumentDependencyTarget target,
			DependencyType.Kind type, long lag, boolean remove, Object source) throws InvalidAssociationException {
		var expected = target.expected;
		Dependency edge = expected.edge();
		Task from = expected.predecessor(), to = expected.successor();
		BooleanSupplier changed = () -> edge.getDependencyKind() != expected.type() || edge.getLag() != expected.lag()
			|| from.getSuccessorList().findRight(to) != edge || to.getPredecessorList().findLeft(from) != edge;
		return withCrossDocumentLocks(target.pair, execute -> {
			if (edge.getPredecessor() != from || edge.getSuccessor() != to || changed.getAsBoolean()
					|| edge.isDisabled() != target.disabled)
				throw new InvalidAssociationException(Messages.getString("Message.dependencyChangedWhileEditing"));
			if (target.isReadOnly() || (!remove && target.disabled))
				throw new InvalidAssociationException(Messages.getString("Message.dependencyReadOnly"));
			if (!remove && type == expected.type() && lag == expected.lag())
				return false;
			if (!execute) return null;
			DependencyService service = DependencyService.getInstance();
			if (remove)
				service.remove(edge, source, true);
			else
				service.setFields(edge, lag, type, source);
			return changed.getAsBoolean();
		}, changed);
	}

	/** A non-null preflight result is an idempotent no-op; only mutations need both native leases. */
	@FunctionalInterface
	private interface CrossDocumentCommand<T> {
		T run(boolean execute) throws InvalidAssociationException;
	}

	private static <T> T runCrossDocumentCommand(CrossDocumentPair pair, CrossDocumentCommand<T> command,
			BooleanSupplier changed, java.util.concurrent.atomic.AtomicBoolean applied) {
		try {
			pair.validate();
			T result = command.run(false);
			if (applied == null || result != null) return result;
			try {
				return command.run(true);
			} finally {
				// Set the receipt before deferred listeners run, including a listener that throws.
				applied.set(changed.getAsBoolean());
			}
		} catch (InvalidAssociationException failure) {
			throw new LinkRefusal(failure);
		}
	}

	private static <T> T withCrossDocumentLocks(CrossDocumentPair pair, CrossDocumentCommand<T> command,
			BooleanSupplier changed) throws InvalidAssociationException {
		if (!SwingUtilities.isEventDispatchThread())
			throw new InvalidAssociationException(Messages.getString("Message.dependencyChangedWhileEditing"));
		CrossDocumentEndpoint left = pair.predecessor, right = pair.successor;
		boolean predecessorFirst = left.file().path().toString().compareTo(right.file().path().toString()) <= 0;
		CrossDocumentEndpoint first = predecessorFirst ? left : right, second = predecessorFirst ? right : left;
		var applied = new java.util.concurrent.atomic.AtomicBoolean();
		try {
			T result = ProjectMutationState.coordinated(() -> runCrossDocumentCommand(pair, command, changed, null));
			if (result != null) return result;
			return first.session().runWithTaskEditLocks(List.of(first.task()), () ->
				second.session().runWithTaskEditLocks(List.of(second.task()), () -> ProjectMutationState.coordinated(
					() -> runCrossDocumentCommand(pair, command, changed, applied)), ignored -> applied.get()), ignored -> applied.get());
		} catch (LinkRefusal refusal) {
			throw (InvalidAssociationException) refusal.getCause();
		} catch (CollaborationSession.TaskEditLockedException locked) {
			throw new LockRefusal(Messages.format("Message.dependencyTaskLocked", locked.task().getName(), locked.owner()));
		} catch (CollaborationLockUnavailableException busy) {
			throw new LockRefusal(Messages.getString("Message.dependencyLockBusy"));
		}
	}

	/** Edit/remove the exact edge and endpoints as loaded, not an edge rebound while the dialog was open. */
	public static boolean applyLocalDependencyProperties(Project project, DependencyEditTarget expected,
			DependencyType.Kind type, long lag, boolean remove, Object eventSource) throws InvalidAssociationException {
		return localDependency(project, expected.predecessor(), expected.successor(), (service, before) -> {
			if (remove)
				service.remove(before, eventSource, true, project);
			else
				service.setFields(before, lag, type, eventSource);
			return new LocalDependencyResult(before, true);
		}, before -> remove || before.getDependencyKind() != type || before.getLag() != lag, expected).changed();
	}

	@FunctionalInterface
	private interface LocalDependencyEdit {
		LocalDependencyResult apply(DependencyService service, Dependency before) throws InvalidAssociationException;
	}

	private static LocalDependencyResult localDependency(Project project, Task predecessor, Task successor,
			LocalDependencyEdit operation, Predicate<Dependency> needMutation,
			DependencyEditTarget expected) throws InvalidAssociationException {
		if (!hasLocalDependencyOwner(project, predecessor, successor))
			throw new InvalidAssociationException(Messages.getString("Message.dependencyChangedWhileEditing"));
		return project.runModelCommand(markApplied -> {
			if (project.isReadOnly())
				throw new InvalidAssociationException(Messages.getString("Message.dependencyReadOnly"));
			if (!hasLocalDependencyOwner(project, predecessor, successor)
					|| project.getTaskList().stream().noneMatch(task -> task == predecessor)
					|| project.getTaskList().stream().noneMatch(task -> task == successor))
				throw new InvalidAssociationException(Messages.getString("Message.dependencyChangedWhileEditing"));
			DependencyService service = DependencyService.getInstance();
			var incoming = successor.getPredecessorList().findLeft(predecessor);
			var outgoing = predecessor.getSuccessorList().findRight(successor);
			if (incoming != outgoing)
				throw new InvalidAssociationException(Messages.getString("Message.dependencyChangedWhileEditing"));
			Dependency before = (Dependency) incoming;
			long lagBefore = before == null ? 0L : before.getLag();
			DependencyType.Kind typeBefore = before == null ? null : before.getDependencyKind();
			if (expected != null && (before != expected.edge()
					|| before.getPredecessor() != predecessor || before.getSuccessor() != successor
					|| typeBefore != expected.type() || lagBefore != expected.lag()))
				throw new InvalidAssociationException(Messages.getString("Message.dependencyChangedWhileEditing"));
			if (!needMutation.test(before)) {
				// Add checks type/lag on duplicates; property acceptance is an actual no-op.
				return expected == null ? operation.apply(service, before) : new LocalDependencyResult(before, false);
			}
			BooleanSupplier changed = () -> {
				var found = successor.getPredecessorList().findLeft(predecessor);
				var converse = predecessor.getSuccessorList().findRight(successor);
				if (found != converse) return true;
				Dependency after = (Dependency) found;
				return after != before || (after != null && (after.getLag() != lagBefore || after.getDependencyKind() != typeBefore));
			};
			CollaborationSession session = project.getCollaborationSession();
			markApplied.run();
			try {
				if (session == null)
					return operation.apply(service, before);
				return session.runWithTaskEditLocks(List.of(predecessor, successor), () -> {
					try {
						return operation.apply(service, before);
					} catch (InvalidAssociationException failure) {
						throw new LinkRefusal(failure);
					}
				}, ignored -> changed.getAsBoolean());
			} catch (LinkRefusal refusal) {
				throw (InvalidAssociationException) refusal.getCause();
			} catch (CollaborationSession.TaskEditLockedException locked) {
				throw new InvalidAssociationException(Messages.format("Message.dependencyTaskLocked", locked.task().getName(), locked.owner()));
			} catch (CollaborationLockUnavailableException busy) {
				throw new InvalidAssociationException(Messages.getString("Message.dependencyLockBusy"));
			}
		}, LocalDependencyResult::changed, result -> result);
	}

	/** Capture only the two built-in text cells of a plain same-document task table. */
	public static DependencyCellEdit captureDependencyCellEdit(SpreadSheetModel model, int row, int column) {
		if (model == null || row < 0 || row >= model.getRowCount() || column <= 0 || column >= model.getColumnCount()
				|| model.getRowMultiple() != 1 || model.getCache() == null
				|| !(model.getCache().getModel().getDataFactory() instanceof Project project))
			return null;
		Field field = model.getFieldInColumn(column);
		boolean predecessors = field == Configuration.getFieldFromId("Field.predecessors");
		if (!predecessors && field != Configuration.getFieldFromId("Field.successors"))
			return null;
		return ProjectMutationState.coordinated(() -> {
			var outline = model.getCache().getModel();
			var projection = model.getCache().getVisibleNodes().getProjectionIndex();
			if (outline.getDataFactory() != project || row >= projection.size()
					|| !(projection.keyAt(row) instanceof ProjectionRowKey.TaskRow))
				return null;
			var node = projection.nodeAt(row).getNode();
			if (!(node.getImpl() instanceof NormalTask task) || !ordinaryLocalDependencyDocument(project, task)
					|| !attachedToOutline(outline, node))
				return null;
			var existing = orderedLocalDependencies(project, predecessors ? task.getPredecessorList() : task.getSuccessorList());
			return existing == null ? null
				: new DependencyCellEdit(project, outline, node, task, field, predecessors, projection.topologyRevision(), existing);
		});
	}

	private static boolean ordinaryLocalTask(Project project, Task task) {
		return standaloneTask(task) && task.getProject() == project && task.getOwningProject() == project;
	}

	private static boolean ordinaryLocalDependencyDocument(Project project, Task owner) {
		if (!project.isLocal() || project.isOpenedAsSubproject() || project.isReadOnly())
			return false;
		boolean ownerAttached = false;
		for (Task task : project.getTaskList()) {
			if (!ordinaryLocalTask(project, task))
				return false;
			ownerAttached |= task == owner;
		}
		return ownerAttached;
	}

	/** Unlike a cached projection or a task's project pointer, follows the current outline attachment. */
	private static boolean attachedToOutline(NodeModel outline, Node node) {
		Object root = outline.getRoot();
		for (TreeNode cursor = node.getParent(); cursor != null; cursor = cursor.getParent())
			if (cursor == root) return true;
		return false;
	}

	/** Private representation behind the opaque active-editor capture; never re-resolve through display IDs. */
	private record DependencyCellValue(Dependency edge, Task from, Task to, DependencyType.Kind kind, long lag) {
		boolean sameValue(DependencyCellValue other) {
			return from == other.from && to == other.to && kind == other.kind && lag == other.lag;
		}
	}

	public static final class DependencyCellEdit {
		private final Project project;
		private final NodeModel outline;
		private final Node node;
		private final Task task;
		private final Field field;
		private final boolean predecessors;
		private final long topologyRevision;
		private final List<DependencyCellValue> before;
		private final TaskCellLinkPlan.Capture captured;

		private DependencyCellEdit(Project project, NodeModel outline, Node node, Task task, Field field,
				boolean predecessors, long topologyRevision, List<DependencyCellValue> before) {
			this.project = project;
			this.outline = outline;
			this.node = node;
			this.task = task;
			this.field = field;
			this.predecessors = predecessors;
			this.topologyRevision = topologyRevision;
			this.before = before;
			captured = task.isWbsParent() || before.stream().anyMatch(edge -> edge.edge().isCrossProject()) ? null : TaskCellLinkPlan.capture(task, predecessors);
		}

		public boolean matchesCell(Node node, Field currentField) {
			return node == this.node && node.getImpl() == task && currentField == field;
		}

		private List<DependencyCellValue> currentDependencies() {
			return orderedLocalDependencies(project, predecessors ? task.getPredecessorList() : task.getSuccessorList());
		}
	}

	/** The exact field history is deliberately limited to editing existing, enabled links between attached leaf tasks. */
	private static boolean sameAttachedLeafPairs(DependencyCellEdit edit, List<DependencyCellValue> before,
			List<DependencyCellValue> after) {
		if (after == null || before.isEmpty() || before.size() != after.size())
			return false;
		for (int i = 0; i < before.size(); i++) {
			DependencyCellValue old = before.get(i), next = after.get(i);
			if (old.from() != next.from() || old.to() != next.to()
					|| old.from().isWbsParent() || old.to().isWbsParent()
					|| old.from().getSuccessorList().findRight(old.to()) != old.edge()
					|| old.to().getPredecessorList().findLeft(old.from()) != old.edge())
				return false;
			Node fromNode = edit.outline.search(old.from()), toNode = edit.outline.search(old.to());
			if (fromNode == null || fromNode.getImpl() != old.from() || !attachedToOutline(edit.outline, fromNode)
					|| toNode == null || toNode.getImpl() != old.to() || !attachedToOutline(edit.outline, toNode))
				return false;
		}
		return true;
	}

	private static final class DependencyCellFieldsEdit extends AbstractUndoableEdit implements EditSupport.ReplayPreflight {
		private static final long serialVersionUID = 1L;

		private final DependencyCellEdit target;
		private final List<DependencyCellValue> after;
		private final FieldContext context;

		private DependencyCellFieldsEdit(DependencyCellEdit target, List<DependencyCellValue> after, FieldContext context) {
			this.target = target;
			this.after = after;
			this.context = context;
		}

		@Override public String getPresentationName() { return target.field.getName(); }

		@Override public void undo() throws CannotUndoException {
			if (!canUndo()) throw new CannotUndoException();
			replay(after, target.before, true);
			super.undo();
		}

		@Override public void redo() throws CannotRedoException {
			if (!canRedo()) throw new CannotRedoException();
			replay(target.before, after, false);
			super.redo();
		}

		@Override
		public boolean permitsReplay(boolean undo) {
			return validHistoryState(undo ? after : target.before, undo ? target.before : after);
		}

		private boolean validHistoryState(List<DependencyCellValue> expected, List<DependencyCellValue> desired) {
			return expected != null && desired != null && target.outline.getDataFactory() == target.project
				&& target.node.getImpl() == target.task && attachedToOutline(target.outline, target.node)
				&& ordinaryLocalDependencyDocument(target.project, target.task) && target.project.getSchedulingAlgorithm() != null
				&& !target.field.isReadOnly(target.task, context)
				&& sameOrderedDependencyValues(expected, target.currentDependencies(), true)
				&& sameAttachedLeafPairs(target, expected, desired);
		}

		private void replay(List<DependencyCellValue> expected, List<DependencyCellValue> desired, boolean undo) {
			try {
				TaskCommandResult result = withProjectMutation(target.project, progress -> {
					if (!validHistoryState(expected, desired))
						return TaskCommandResult.of(TaskCommandResult.Status.STALE_VALUE);
					progress.markApplied();
					// Use the typed service for dirty/scheduling notifications. Passing this edit as source
					// suppresses a second history entry and does not re-resolve localized display IDs.
					for (var value : desired)
						DependencyService.getInstance().setFields(value.edge(), value.lag(), value.kind(), this);
					if (context == null || !context.isNoDirty()) target.task.setDirty(true);
					target.field.fireEvent(target.task, this, context);
					return TaskCommandResult.of(TaskCommandResult.Status.CHANGED);
				});
				if (result.status() != TaskCommandResult.Status.CHANGED) throw cannotReplay(undo, null);
			} catch (InvalidAssociationException failure) {
				throw cannotReplay(undo, failure);
			}
		}

		private static RuntimeException cannotReplay(boolean undo, Throwable cause) {
			RuntimeException failure = undo ? new CannotUndoException() : new CannotRedoException();
			if (cause != null) failure.initCause(cause);
			return failure;
		}
	}

	private static List<DependencyCellValue> orderedLocalDependencies(Project project,
			AssociationList links) {
		List<DependencyCellValue> ordered = new ArrayList<>();
		for (var association : links) {
			if (!(association instanceof Dependency edge) || edge.isDefault() || edge.isDisabled()
					|| !(edge.getPredecessor() instanceof Task from) || !(edge.getSuccessor() instanceof Task to)
					|| !ordinaryLocalTask(project, from) || !ordinaryLocalTask(project, to))
				return null;
			ordered.add(new DependencyCellValue(edge, from, to, edge.getDependencyKind(), edge.getLag()));
		}
		return List.copyOf(ordered);
	}

	private static boolean sameOrderedDependencyValues(List<DependencyCellValue> before,
			List<DependencyCellValue> after, boolean requireSameEdges) {
		if (after == null || before.size() != after.size())
			return false;
		for (int i = 0; i < before.size(); i++) {
			DependencyCellValue old = before.get(i), now = after.get(i);
			if (!old.sameValue(now) || (requireSameEdges && old.edge() != now.edge()))
				return false;
		}
		return true;
	}

	public static TaskCommandResult executeDependencyCellEdit(SpreadSheetModel model, TaskFieldEditIntent intent,
			Object eventSource, DependencyCellEdit edit) throws FieldParseException {
		if (model.getCache() == null || model.getCache().getModel() != edit.outline
				|| edit.outline.getDataFactory() != edit.project)
			return new TaskCommandResult(TaskCommandResult.Status.STALE_PROJECTION, "dependency-editor-document-changed");
		var undo = edit.outline.getUndoableEditSupport();
		boolean standaloneHistory = undo != null && undo.mayStartGuardedCommand();
		if (edit.captured != null) {
			if (!standaloneHistory || !(intent.value() instanceof String text))
				return new TaskCommandResult(TaskCommandResult.Status.STALE_VALUE, "dependency-requires-standalone-history");
			FieldContext context = model.getFieldContext();
			var controller = edit.project.getUndoController();
			BooleanSupplier current = () -> {
				if (model.getCache() == null || model.getCache().getModel() != edit.outline
						|| edit.outline.getDataFactory() != edit.project || edit.outline.getUndoableEditSupport() != undo
						|| controller == null || controller.getEditSupport() != undo || controller != edit.project.getUndoController()
						|| !ordinaryLocalDependencyDocument(edit.project,edit.task) || !attachedToOutline(edit.outline,edit.node)
						|| !sameOrderedDependencyValues(edit.before,edit.currentDependencies(),true)) return false;
				var projection = model.getCache().getVisibleNodes().getProjectionIndex();
				int row = projection.rowForKey(new ProjectionRowKey.TaskRow(intent.taskKey(),intent.occurrence()));
				return row >= 0 && projection.topologyRevision() == edit.topologyRevision
					&& intent.projectionRevision() == edit.topologyRevision && edit.matchesCell(projection.nodeAt(row).getNode(),intent.field())
					&& Objects.deepEquals(intent.expectedValue(),edit.field.getValue(edit.node,model.getCache().getWalkersModel(),context));
			};
			if (!ProjectMutationState.coordinated(current::getAsBoolean))
				return TaskCommandResult.of(!attachedToOutline(edit.outline,edit.node) || !ordinaryLocalDependencyDocument(edit.project,edit.task)
					? TaskCommandResult.Status.STALE_PROJECTION : TaskCommandResult.Status.STALE_VALUE);
			if (Objects.deepEquals(intent.expectedValue(),text)) return TaskCommandResult.of(TaskCommandResult.Status.NO_CHANGE);
			TaskCellLinkPlan plan;
			try {
				plan = ProjectMutationState.coordinated(() -> {
					try { return edit.captured.parse(text); }
					catch (FieldParseException failure) { throw new CellParseFailure(failure); }
				});
			} catch (CellParseFailure failed) { throw (FieldParseException)failed.getCause(); }
			if (plan.changedTasks().isEmpty()) return TaskCommandResult.of(TaskCommandResult.Status.NO_CHANGE);
			return TaskCommandResult.of(switch (new TaskCellCommand(plan,edit.field,context).commit(current)) {
				case CHANGED -> TaskCommandResult.Status.CHANGED;
				case STALE -> TaskCommandResult.Status.STALE_VALUE;
				case LOCKED -> TaskCommandResult.Status.LOCKED;
			});
		}
		return withProjectMutation(edit.project,
			progress -> executeFieldEditInProject(model, intent, eventSource, progress, edit, standaloneHistory));
	}

	private static final class CellParseFailure extends RuntimeException {
		private static final long serialVersionUID = 1L;
		private CellParseFailure(FieldParseException cause) { super(cause); }
	}

	public static TaskCommandResult execute(SpreadSheetModel sheetModel, TaskFieldEditIntent intent,
			Object eventSource) throws FieldParseException {
		Objects.requireNonNull(sheetModel, "sheetModel");
		Objects.requireNonNull(intent, "intent");
		if (sheetModel.getCache() == null)
			return new TaskCommandResult(TaskCommandResult.Status.MISSING_TASK, "missing-task-projection");
		if (!(sheetModel.getCache().getModel().getDataFactory() instanceof Project project))
			return new TaskCommandResult(TaskCommandResult.Status.INVALID_INTENT, "task-edit-requires-project-model");
		return withProjectMutation(project, progress -> executeFieldEditInProject(sheetModel, intent, eventSource, progress, null, false));
	}

	private static TaskCommandResult executeFieldEditInProject(SpreadSheetModel sheetModel, TaskFieldEditIntent intent,
			Object eventSource, MutationProgress progress, DependencyCellEdit edit, boolean standaloneHistory) throws FieldParseException {
		RevisionedProjectionIndex projection = sheetModel.getCache().getVisibleNodes().getProjectionIndex();
		if (projection.topologyRevision() != intent.projectionRevision())
			return new TaskCommandResult(TaskCommandResult.Status.STALE_PROJECTION, "projection-revision-changed");

		ProjectionRowKey.TaskRow taskRow = new ProjectionRowKey.TaskRow(intent.taskKey(), intent.occurrence());
		int modelRow = projection.rowForKey(taskRow);
		if (modelRow < 0)
			return new TaskCommandResult(TaskCommandResult.Status.MISSING_TASK, "task-not-visible");
		Node node = projection.nodeAt(modelRow).getNode();
		if (node == null || node.isVoid() || !(node.getImpl() instanceof Task))
			return new TaskCommandResult(TaskCommandResult.Status.MISSING_TASK, "task-not-editable");

		if (edit != null) {
			if (sheetModel.getCache().getModel() != edit.outline || edit.outline.getDataFactory() != edit.project
					|| projection.topologyRevision() != edit.topologyRevision || !edit.matchesCell(node, intent.field())
					|| !ordinaryLocalDependencyDocument(edit.project, edit.task) || !attachedToOutline(edit.outline, edit.node))
				return new TaskCommandResult(TaskCommandResult.Status.STALE_PROJECTION, "dependency-editor-scope-changed");
			if (!sameOrderedDependencyValues(edit.before, edit.currentDependencies(), true))
				return new TaskCommandResult(TaskCommandResult.Status.STALE_VALUE, "dependency-editor-list-changed");
		}

		Object currentValue = intent.field().getValue(node, sheetModel.getCache().getWalkersModel(),
			sheetModel.getFieldContext());
		if (!Objects.deepEquals(currentValue, intent.expectedValue()))
			return new TaskCommandResult(TaskCommandResult.Status.STALE_VALUE, "field-value-changed");
		if (intent.value() != null && Objects.deepEquals(currentValue, intent.value())
				&& !com.microproject.model.task.TaskSheetScheduleWorkflow.needsTaskPercentRepair(
					node.getImpl(), intent.field().getId(), sheetModel.getFieldContext(), intent.value()))
			return TaskCommandResult.of(TaskCommandResult.Status.NO_CHANGE);

		if (edit != null && intent.value() instanceof String text) {
			// The exact existing parser reports predictable errors before marking the model applied.
			var parsed = orderedLocalDependencies(edit.project, edit.task.previewTaskTableDependencyList(text, edit.predecessors));
			if (sameOrderedDependencyValues(edit.before, parsed, false))
				return TaskCommandResult.of(TaskCommandResult.Status.NO_CHANGE);
			FieldContext context = sheetModel.getFieldContext();
			EditSupport undo = edit.outline.getUndoableEditSupport();
			var controller = edit.project.getUndoController();
			if (standaloneHistory && undo != null && controller != null && controller.getDataFactory() == edit.project
					&& controller.getEditSupport() == undo
					&& !FieldContext.isParseOnly(context) && !edit.field.isReadOnly(edit.task, context)
					&& sameAttachedLeafPairs(edit, edit.before, parsed)) {
				// The normal field setter still owns validation, notifications and the forward write.
				// For in-place changes only, replace its display-text history with the raw values.
				edit.outline.setFieldValue(edit.field, edit.node, eventSource, text, context, NodeModel.EVENT);
				var after = edit.currentDependencies();
				if (!sameOrderedDependencyValues(edit.before, after, true))
					undo.postEdit(new DependencyCellFieldsEdit(edit, after, context));
				return TaskCommandResult.of(TaskCommandResult.Status.CHANGED);
			}
		}
		return applyTaskField(sheetModel, node, intent.field(), intent.value(), eventSource, progress);
	}

	/** Shared by the clipboard's dry run and the two in-transaction Task Sheet writes. */
	public static void validateResourceNames(Node node, Field field, Object value) throws FieldParseException {
		if (value instanceof String text && node != null && node.getImpl() instanceof NormalTask task)
			task.validateInitialResourceText(field.getId(), text);
	}

	private static TaskCommandResult applyTaskField(SpreadSheetModel model, Node node, Field field,
			Object value, Object source, MutationProgress progress) throws FieldParseException {
		// A document can become read-only after the editor or multi-cell target was resolved.
		if (model.getCache().getModel().getDataFactory() instanceof Project project && project.isReadOnly())
			return new TaskCommandResult(TaskCommandResult.Status.REJECTED, "document-read-only");
		validateResourceNames(node, field, value);
		// The outline announces the write itself, and knows whether it reaches more than this row.
		model.getCache().getModel().setFieldValue(field, node, source, value, model.getFieldContext(), NodeModel.NORMAL);
		return TaskCommandResult.of(TaskCommandResult.Status.CHANGED);
	}

	/**
	 * Applies a field edit to a task node that a multi-cell command resolved before its first write.
	 * Earlier writes in the same command can hide or re-sort the row, so the node identity, not a
	 * projection row, addresses the task; a task removed from the model since then is reported missing.
	 */
	public static TaskCommandResult executeOnResolvedTask(SpreadSheetModel sheetModel, Node node, Field field,
			Object value, Object eventSource) throws FieldParseException {
		Objects.requireNonNull(sheetModel, "sheetModel");
		Objects.requireNonNull(field, "field");
		if (sheetModel.getCache() == null)
			return new TaskCommandResult(TaskCommandResult.Status.MISSING_TASK, "missing-task-projection");
		if (!(sheetModel.getCache().getModel().getDataFactory() instanceof Project project))
			return new TaskCommandResult(TaskCommandResult.Status.INVALID_INTENT, "task-edit-requires-project-model");
		return withProjectMutation(project, progress -> {
			if (node == null || node.isVoid() || !(node.getImpl() instanceof Task task)
					|| sheetModel.getCache().getModel().search(task) == null)
				return new TaskCommandResult(TaskCommandResult.Status.MISSING_TASK, "task-not-editable");
			Object currentValue = field.getValue(node, sheetModel.getCache().getWalkersModel(),
				sheetModel.getFieldContext());
			if (value != null && Objects.deepEquals(currentValue, value)
					&& !com.microproject.model.task.TaskSheetScheduleWorkflow.needsTaskPercentRepair(
						task, field.getId(), sheetModel.getFieldContext(), value))
				return TaskCommandResult.of(TaskCommandResult.Status.NO_CHANGE);
			return applyTaskField(sheetModel, node, field, value, eventSource, progress);
		});
	}

	/** Applies move/row-drag edits only after resolving every task occurrence in the captured projection. */
	public static boolean canExecute(SpreadSheet sheet, TaskHierarchyEditIntent intent) {
		PreparedHierarchyEdit prepared = prepare(sheet, intent);
		return prepared.rejection() == null && prepared.possible();
	}

	public static TaskCommandResult execute(SpreadSheet sheet, TaskHierarchyEditIntent intent) {
		if (sheet == null || !(sheet.getModel() instanceof SpreadSheetModel sheetModel)
				|| sheetModel.getCache() == null
				|| !(sheetModel.getCache().getModel().getDataFactory() instanceof Project project))
			return new TaskCommandResult(TaskCommandResult.Status.INVALID_INTENT, "hierarchy-edit-requires-project-model");
		return withAtomicProjectMutation(project,
			progress -> executeHierarchyEditInProject(sheet, intent, project, progress));
	}

	private static TaskCommandResult executeHierarchyEditInProject(SpreadSheet sheet, TaskHierarchyEditIntent intent,
			Project project, MutationProgress progress) {
		PreparedHierarchyEdit prepared = prepare(sheet, intent);
		if (prepared.rejection() != null)
			return prepared.rejection();
		if (!prepared.possible() || isIndentOfFirstChildrenOnly(prepared, intent.operation()))
			return new TaskCommandResult(TaskCommandResult.Status.REJECTED, "hierarchy-transition-rejected");
		List<Node> locks = prepared.outdentPlan() == null
			? new ArrayList<>(prepared.nodes()) : new ArrayList<>(prepared.outdentPlan().changedNodes());
		if (prepared.anchor() != null && !locks.contains(prepared.anchor()))
			locks.add(prepared.anchor());
		if (!CollaborationHelper.tryLockNodes(null, locks, sheet, "move task"))
			return new TaskCommandResult(TaskCommandResult.Status.LOCKED, "collaboration-lock-denied");
		ProjectOutlineSnapshot before = ProjectOutlineSnapshot.capture(project);
		progress.markApplied();
		boolean changed;
		try {
			changed = switch (intent.operation()) {
				case MOVE -> prepared.cache().moveNodes(prepared.graphicNodes(), intent.direction());
				case RELOCATE -> prepared.cache().relocateNodes(prepared.graphicNodes(), prepared.anchor(), intent.after());
				case INDENT, OUTDENT -> applyOutlineLevelChange(prepared, intent.operation());
			};
		} catch (RuntimeException | Error failure) {
			// The hierarchy applies the move before it posts the relocation Undo entry,
			// so a listener failure in between leaves a changed outline with no edit.
			try {
				before.restore(project);
			} catch (RuntimeException | Error restoreFailure) {
				if (restoreFailure != failure) failure.addSuppressed(restoreFailure);
			}
			throw failure;
		}
		TaskCommandResult.Status status = changed ? TaskCommandResult.Status.CHANGED : TaskCommandResult.Status.REJECTED;
		if (prepared.outdentPlan() == null)
			return TaskCommandResult.of(changed ? status : TaskCommandResult.Status.REJECTED);
		List<Long> selectedIds = prepared.nodes().stream().filter(node -> node.getImpl() instanceof Task)
			.map(node -> ((Task) node.getImpl()).getUniqueId()).toList();
		List<Long> affectedIds = prepared.outdentPlan().changedTasks().stream().map(Task::getUniqueId).toList();
		return new TaskCommandResult(status, changed ? "" : "hierarchy-transition-rejected", "", selectedIds, affectedIds);
	}

	/**
	 * Reports an indent whose tasks are all first children: none has a previous
	 * sibling to become its parent, so the outline cannot change.  Rejecting it
	 * before the outline mutation keeps the mutation's transaction from ending in a
	 * schedule recalculation whose events would be reported as a change (#1889).
	 */
	private static boolean isIndentOfFirstChildrenOnly(PreparedHierarchyEdit prepared,
			TaskHierarchyEditIntent.Operation operation) {
		if (operation != TaskHierarchyEditIntent.Operation.INDENT)
			return false;
		for (Node node : prepared.nodes()) {
			if (!(node.getImpl() instanceof Task task))
				return false;
			Node modelNode = prepared.cache().getModel().search(task);
			if (modelNode == null || modelNode.getParent() == null
					|| modelNode.getParent().getIndex(modelNode) != 0)
				return false;
		}
		return !prepared.nodes().isEmpty();
	}

	/**
	 * Applies one indent/outdent through the outline model.  The outline mutation
	 * reports no result, so the outline parent is captured per task and compared
	 * afterwards; an indent of a first child changes nothing and must not report a
	 * change of its own.
	 */
	private static boolean applyOutlineLevelChange(PreparedHierarchyEdit prepared,
			TaskHierarchyEditIntent.Operation operation) {
		Map<Task, Node> parentsBefore = new IdentityHashMap<>();
		for (Node node : prepared.nodes()) {
			if (node.getImpl() instanceof Task task)
				parentsBefore.put(task, (Node) node.getParent());
		}
		// The outline mutators replace the entries of the list they receive with
		// base nodes, so hand them a copy instead of the prepared graphic nodes.
		List<GraphicNode> targets = new ArrayList<>(prepared.graphicNodes());
		if (operation == TaskHierarchyEditIntent.Operation.INDENT)
			prepared.cache().indentNodes(targets);
		else
			prepared.cache().outdentNodes(targets);
		for (Map.Entry<Task, Node> entry : parentsBefore.entrySet()) {
			Node node = prepared.cache().getModel().search(entry.getKey());
			if (node != null && node.getParent() != entry.getValue())
				return true;
		}
		return false;
	}

	/** Validates and applies one task-row paste against the captured projection and selection. */
	public static TaskCommandResult execute(SpreadSheet sheet, TaskPasteIntent intent) {
		Objects.requireNonNull(sheet, "sheet");
		Objects.requireNonNull(intent, "intent");
		if (!(sheet.getModel() instanceof SpreadSheetModel sheetModel) || sheetModel.getCache() == null
				|| !(sheetModel.getCache().getModel().getDataFactory() instanceof Project project))
			return new TaskCommandResult(TaskCommandResult.Status.INVALID_INTENT, "task-paste-requires-project-model");
		return project.runModelCommand(markApplied ->
			executePasteInProject(sheet, intent, sheetModel, project, new MutationProgress(markApplied)),
			result -> result.status() == TaskCommandResult.Status.CHANGED,
			result -> result.status() == TaskCommandResult.Status.CHANGED ? result
				: TaskCommandResult.of(TaskCommandResult.Status.CHANGED));
	}

	private static java.util.Optional<TaskCommandResult> checkPaste(SpreadSheetModel model, Project project,
			TaskPasteIntent intent, List<Node> anchors) {
		var projection = model.getCache().getVisibleNodes().getProjectionIndex();
		var identities = new IdentityHashMap<Node, Integer>();
		var roots = new ArrayList<PastePreflight.Root>();
		for (Node root : intent.copiedRoots()) {
			int id = identities.computeIfAbsent(root, ignored -> identities.size());
			roots.add(new PastePreflight.Root(id, root.isVoid() || root.getImpl() instanceof Task));
		}
		var rows = new ArrayList<Row>();
		for (ProjectionRowKey key : intent.selectedRows()) {
			int index = projection.rowForKey(key);
			if (index < 0) {
				rows.add(Row.INVISIBLE);
				continue;
			}
			GraphicNode graphic = projection.nodeAt(index);
			Node node = graphic == null ? null : graphic.getNode();
			if (node == null) rows.add(Row.MISSING);
			else if (!node.isVoid()) rows.add(Row.PRESENT);
			else rows.add(key instanceof ProjectionRowKey.SyntheticRow ? Row.SYNTHETIC_VOID : Row.VOID);
			anchors.add(node);
		}
		return PastePreflight.refusal(project.isReadOnly(), intent.projectionRevision(),
			projection.topologyRevision(), roots, rows);
	}

	private static TaskCommandResult executePasteInProject(SpreadSheet sheet, TaskPasteIntent intent,
		SpreadSheetModel sheetModel, Project project, MutationProgress progress) {
		List<Node> selectedNodes = new ArrayList<>(intent.selectedRows().size());
		var refusal = checkPaste(sheetModel, project, intent, selectedNodes);
		if (refusal.isPresent()) return refusal.get();
		if (!selectedNodes.isEmpty() && !CollaborationHelper.tryLockNodes(null, selectedNodes, sheet, "paste"))
			return new TaskCommandResult(TaskCommandResult.Status.LOCKED, "collaboration-lock-denied");
		// Collaboration can enter a nested event loop. Apply only to the identities we locked.
		List<Node> current = new ArrayList<>(selectedNodes.size());
		refusal = checkPaste(sheetModel, project, intent, current);
		if (refusal.isPresent()) return refusal.get();
		for (int i = 0; i < selectedNodes.size(); i++) {
			if (selectedNodes.get(i) != current.get(i))
				return new TaskCommandResult(TaskCommandResult.Status.STALE_PROJECTION, "projection-revision-changed");
		}
		List<Long> selectedTaskIds = intent.selectedRows().stream()
			.filter(ProjectionRowKey.TaskRow.class::isInstance)
			.map(ProjectionRowKey.TaskRow.class::cast)
			.map(row -> row.taskKey().taskUniqueId()).distinct().toList();
		Set<Task> tasksBeforePaste = Collections.newSetFromMap(new IdentityHashMap<>());
		tasksBeforePaste.addAll(project.getTaskList());

		Node anchor = selectedNodes.isEmpty() ? null : selectedNodes.getFirst();
		Node parent = anchor == null ? null : (Node) anchor.getParent();
		int position = anchor == null || parent == null ? 0 : ((com.microproject.node.NodeBridge) parent).getIndex(anchor);
		boolean pasted = sheetModel.getCache().pasteNodes(parent, new ArrayList<>(intent.copiedRoots()), position, progress::markApplied);
		List<Long> affectedTaskIds = pasted ? project.getTaskList().stream()
			.filter(task -> !tasksBeforePaste.contains(task)).map(Task::getUniqueId).distinct().toList() : List.of();
		return new TaskCommandResult(pasted ? TaskCommandResult.Status.CHANGED : TaskCommandResult.Status.REJECTED,
			"", intent.commandId(), selectedTaskIds, affectedTaskIds);
	}

	/** Validates the captured task projection and schedule values before a Gantt edit runs. */
	public static TaskCommandResult executeScheduleEdit(NodeModelCache cache, TaskScheduleEditIntent intent,
			Component lockParent, BooleanSupplier mutation) {
		Objects.requireNonNull(cache, "cache");
		Objects.requireNonNull(intent, "intent");
		Objects.requireNonNull(mutation, "mutation");
		if (!(cache.getModel().getDataFactory() instanceof Project project))
			return new TaskCommandResult(TaskCommandResult.Status.INVALID_INTENT, "schedule-edit-requires-project-model");
		return project.runAtomicModelCommand(
			markApplied -> executeScheduleEditInProject(cache, intent, lockParent, mutation, project,
				new MutationProgress(markApplied)),
			result -> result.status() == TaskCommandResult.Status.CHANGED,
			result -> result.status() == TaskCommandResult.Status.CHANGED ? result
				: TaskCommandResult.of(TaskCommandResult.Status.CHANGED));
	}

	private static TaskCommandResult executeScheduleEditInProject(NodeModelCache cache, TaskScheduleEditIntent intent,
			Component lockParent, BooleanSupplier mutation, Project project, MutationProgress progress) {
		if (project.isReadOnly())
			return new TaskCommandResult(TaskCommandResult.Status.REJECTED, "document-read-only");
		RevisionedProjectionIndex projection = cache.getVisibleNodes().getProjectionIndex();
		if (projection.topologyRevision() != intent.projectionRevision())
			return new TaskCommandResult(TaskCommandResult.Status.STALE_PROJECTION, "projection-revision-changed");
		int row = projection.rowForKey(intent.task());
		if (row < 0)
			return new TaskCommandResult(TaskCommandResult.Status.MISSING_TASK, "task-not-visible");
		GraphicNode graphicNode = projection.nodeAt(row);
		Node node = graphicNode == null ? null : graphicNode.getNode();
		if (node == null || node.isVoid() || !(node.getImpl() instanceof Task task)
				|| !(node.getImpl() instanceof Schedule schedule))
			return new TaskCommandResult(TaskCommandResult.Status.MISSING_TASK, "task-not-editable");
		if (task.isReadOnly() || task instanceof NormalTask normal && normal.hasHistoricalFlatSchedule())
			return new TaskCommandResult(TaskCommandResult.Status.REJECTED, "task-read-only");
		if (schedule.getStart() != intent.expectedScheduleStart()
				|| schedule.getEnd() != intent.expectedScheduleEnd()
				|| schedule.getCompletedThrough() != intent.expectedCompletedThrough()
				|| task.getConstraintType() != intent.expectedConstraintType()
				|| task.getConstraintDate() != intent.expectedConstraintDate())
			return new TaskCommandResult(TaskCommandResult.Status.STALE_VALUE, "schedule-value-changed");
		if ((intent.operation() == TaskScheduleEditIntent.Operation.MOVE
				|| intent.operation() == TaskScheduleEditIntent.Operation.RESIZE_START
				|| intent.operation() == TaskScheduleEditIntent.Operation.RESIZE_END)
				&& !containsScheduleInterval(schedule, intent.expectedIntervalStart(), intent.expectedIntervalEnd(),
					intent.expectedScheduleStart(), intent.expectedScheduleEnd()))
			return new TaskCommandResult(TaskCommandResult.Status.STALE_VALUE, "schedule-interval-changed");
		if (intent.operation() == TaskScheduleEditIntent.Operation.SPLIT
				&& (intent.requestedValue() < intent.expectedCompletedThrough()
					|| !containsSchedulePoint(schedule, intent.requestedValue())))
			return new TaskCommandResult(TaskCommandResult.Status.STALE_VALUE, "split-point-outside-current-work-interval");
		// A gesture that resolves to the value the view already renders is a no-op.
		// Rejecting it here keeps it out of the scheduling mutation, so it cannot
		// publish a revision, dirty state or an Undo entry even when the underlying
		// service would still recalculate and emit events for the same values.
		if (isNoOpScheduleEdit(intent))
			return TaskCommandResult.of(TaskCommandResult.Status.NO_CHANGE);
		if (!CollaborationHelper.tryLockNodes(null, List.of(node), lockParent, "edit"))
			return new TaskCommandResult(TaskCommandResult.Status.LOCKED, "collaboration-lock-denied");
		ProjectTaskSnapshot before = ProjectTaskSnapshot.captureWithScheduling(project);
		progress.markApplied();
		try {
			return TaskCommandResult.of(mutation.getAsBoolean()
				? TaskCommandResult.Status.CHANGED : TaskCommandResult.Status.NO_CHANGE);
		} catch (RuntimeException | Error failure) {
			try {
				before.restoreExact(project, lockParent == null ? TaskCommandGateway.class : lockParent);
			} catch (Throwable restoreFailure) {
				if (restoreFailure != failure) failure.addSuppressed(restoreFailure);
			}
			throw failure;
		}
	}

	/**
	 * Reports whether the captured gesture requests the state the task view already
	 * shows. Only the endpoint an operation actually edits is compared, because a
	 * resize keeps the opposite endpoint from the captured interval.
	 */
	private static boolean isNoOpScheduleEdit(TaskScheduleEditIntent intent) {
		return switch (intent.operation()) {
			case MOVE -> intent.requestedStart() == intent.expectedIntervalStart()
				&& intent.requestedEnd() == intent.expectedIntervalEnd();
			case RESIZE_START -> intent.requestedStart() == intent.expectedIntervalStart();
			case RESIZE_END -> intent.requestedEnd() == intent.expectedIntervalEnd();
			case PROGRESS -> intent.requestedValue() == intent.expectedCompletedThrough();
			// A split needs a non-empty nonworking gap; a click without a resume-date
			// drag must not reach the split mutation.
			case SPLIT -> intent.requestedEnd() <= intent.requestedStart();
		};
	}

	private static boolean containsScheduleInterval(Schedule schedule, long expectedStart, long expectedEnd,
			long expectedScheduleStart, long expectedScheduleEnd) {
		boolean[] found = { false };
		schedule.consumeIntervals(interval -> {
			if (interval.getStart() == expectedStart
					&& (interval.getEnd() == expectedEnd
						|| (expectedEnd >= interval.getEnd() && expectedStart == expectedScheduleStart
							&& interval.getEnd() == expectedScheduleEnd)))
				found[0] = true;
		});
		return found[0];
	}

	private static boolean containsSchedulePoint(Schedule schedule, long point) {
		boolean[] found = { false };
		schedule.consumeIntervals(interval -> {
			if (point >= interval.getStart() && point < interval.getEnd())
				found[0] = true;
		});
		return found[0];
	}

	/** Resolves a stable task selection before creating or removing dependencies. */
	public static TaskCommandResult execute(SpreadSheet sheet, TaskDependencyIntent intent, Object eventSource)
			throws InvalidAssociationException {
		Objects.requireNonNull(sheet, "sheet");
		if (!(sheet.getModel() instanceof SpreadSheetModel sheetModel) || sheetModel.getCache() == null)
			return new TaskCommandResult(TaskCommandResult.Status.INVALID_INTENT, "task-dependency-requires-project-model");
		return execute(sheetModel.getCache(), intent, eventSource, sheet, LinkMode.SELECTED_TASKS);
	}

	/** Applies dependency edits from any task projection through the same validated command path. */
	public static TaskCommandResult execute(NodeModelCache cache, TaskDependencyIntent intent, Object eventSource)
			throws InvalidAssociationException {
		return execute(cache, intent, eventSource, null, LinkMode.SELECTED_TASKS);
	}

	private static TaskCommandResult execute(NodeModelCache cache, TaskDependencyIntent intent, Object eventSource,
			Component lockParent, LinkMode mode) throws InvalidAssociationException {
		Objects.requireNonNull(cache, "cache");
		Objects.requireNonNull(intent, "intent");
		if (!(cache.getModel().getDataFactory() instanceof Project project))
			return new TaskCommandResult(TaskCommandResult.Status.INVALID_INTENT, "task-dependency-requires-project-model");
		return withProjectMutation(project, progress -> executeDependencyInProject(cache, intent, eventSource,
			lockParent, project, progress, mode));
	}

	private static TaskCommandResult executeDependencyInProject(NodeModelCache cache, TaskDependencyIntent intent,
			Object eventSource, Component lockParent, Project project, MutationProgress progress, LinkMode mode)
			throws InvalidAssociationException {
		if (project.isReadOnly())
			return new TaskCommandResult(TaskCommandResult.Status.REJECTED, "document-read-only");

		RevisionedProjectionIndex projection = cache.getVisibleNodes().getProjectionIndex();
		if (projection.topologyRevision() != intent.projectionRevision())
			return new TaskCommandResult(TaskCommandResult.Status.STALE_PROJECTION, "projection-revision-changed");

		List<Node> selectedNodes = new ArrayList<>(intent.tasks().size());
		List<Task> tasks = new ArrayList<>(intent.tasks().size());
		for (ProjectionRowKey.TaskRow key : intent.tasks()) {
			int row = projection.rowForKey(key);
			if (row < 0)
				return new TaskCommandResult(TaskCommandResult.Status.MISSING_TASK, "task-not-visible");
			GraphicNode graphicNode = projection.nodeAt(row);
			Node node = graphicNode == null ? null : graphicNode.getNode();
			if (node == null || node.isVoid() || !(node.getImpl() instanceof Task task))
				return new TaskCommandResult(TaskCommandResult.Status.MISSING_TASK, "task-not-editable");
			selectedNodes.add(node);
			tasks.add(task);
		}
		DependencyService service = DependencyService.getInstance();
		if (intent.operation() == TaskDependencyIntent.Operation.LINK)
			return createLinksWithApplicableTaskLeases(service, tasks, eventSource, lockParent, project, progress, mode);

		Dependency selectedDependency = null;
		if (intent.dependency() != null) {
			selectedDependency = tasks.stream().flatMap(task -> service.getIncidentDependencies(task).stream())
				.filter(intent.dependency()::matches).findFirst().orElse(null);
			if (selectedDependency == null)
				return new TaskCommandResult(TaskCommandResult.Status.MISSING_TASK, "dependency-not-found");
		}
		List<Object> lockTargets = new ArrayList<>(selectedNodes);
		if (selectedDependency != null) {
			if (selectedDependency.getPredecessor() instanceof Task predecessor
					&& tasks.stream().noneMatch(task -> task == predecessor))
				lockTargets.add(predecessor);
			if (selectedDependency.getSuccessor() instanceof Task successor
					&& tasks.stream().noneMatch(task -> task == successor))
				lockTargets.add(successor);
		}
		if (!CollaborationHelper.tryLockNodes(null, lockTargets, lockParent, "unlink"))
			return new TaskCommandResult(TaskCommandResult.Status.LOCKED, "collaboration-lock-denied");

		int before = incidentDependencies(service, tasks).size();
		EditSupport undoSupport = beginCompoundUndo(project, intent.dependency() == null ? before : 1);
		try {
			progress.markApplied();
			if (intent.dependency() != null)
				service.remove(selectedDependency, eventSource, true, project);
			else
				service.removeAnyDependencies(tasks, eventSource, project);
		} finally {
			if (undoSupport != null)
				undoSupport.endUpdate();
		}
		return TaskCommandResult.of(incidentDependencies(service, tasks).size() < before
			? TaskCommandResult.Status.CHANGED : TaskCommandResult.Status.NO_CHANGE);
	}

	private static TaskCommandResult createLinksWithApplicableTaskLeases(DependencyService service, List<Task> tasks,
			Object eventSource, Component lockParent, Project project, MutationProgress progress, LinkMode mode)
			throws InvalidAssociationException {
		if (mode == LinkMode.EXPLICIT_PAIR) {
			Task from = tasks.getFirst(), to = tasks.getLast();
			// Both visible keys were resolved under this project command. Check eligibility
			// before a duplicate: a now closed marker is still a refusal, not a successful edit.
			service.validateExplicitLinkEndpoints(from, to);
			if (to.getPredecessorList().findLeft(from) != null)
				return TaskCommandResult.of(TaskCommandResult.Status.NO_CHANGE);
		}
		Set<Dependency> before = incidentDependencies(service, tasks);
		// Match the existing task selection's collaboration owner. Cross-document
		// dependency ownership and removal are not changed by this creation path.
		Project owner = tasks.stream().map(Task::getProject).filter(Objects::nonNull).findFirst().orElse(null);
		CollaborationSession session = owner == null ? null : owner.getCollaborationSession();
		if (session == null)
			return createLinks(service, tasks, eventSource, project, progress, before, mode);
		// A repeated link on editable rows in this document cannot change the graph.
		// Do not borrow a peer's task lease merely to acknowledge an existing chain.
		// Keep the selected-row filtering and explicit linked-marker policies unchanged.
		if (mode == LinkMode.SELECTED_TASKS && tasks.stream().allMatch(task ->
				task.getProject() == project && task.getOwningProject() == project && !task.isReadOnly())
				&& adjacentLinksToCreate(tasks) == 0)
			return TaskCommandResult.of(TaskCommandResult.Status.NO_CHANGE);
		try {
			return session.runWithTaskEditLocks(tasks, () -> {
				try {
					return createLinks(service, tasks, eventSource, project, progress, before, mode);
				} catch (InvalidAssociationException refusal) {
					throw new LinkRefusal(refusal);
				}
			}, task -> hasNewIncidentDependency(service, task, before));
		} catch (LinkRefusal refusal) {
			throw (InvalidAssociationException) refusal.getCause();
		} catch (CollaborationSession.TaskEditLockedException refusal) {
			return reportLinkLeaseRefusal(lockParent, Messages.format("Collaboration.TaskNotChangedLocked",
				refusal.task().getName(), refusal.owner()));
		} catch (CollaborationLockUnavailableException unavailable) {
			return reportLinkLeaseRefusal(lockParent, Messages.getString("Collaboration.LockBusy"));
		}
	}

	private static TaskCommandResult reportLinkLeaseRefusal(Component parent, String warning) {
		// Return the semantic LOCKED result before a modal warning enters the EDT.
		SwingUtilities.invokeLater(() -> Alert.warn(warning, parent));
		return new TaskCommandResult(TaskCommandResult.Status.LOCKED, "collaboration-lock-denied");
	}

	private static TaskCommandResult createLinks(DependencyService service, List<Task> tasks, Object eventSource,
			Project project, MutationProgress progress, Set<Dependency> before, LinkMode mode) throws InvalidAssociationException {
		EditSupport undoSupport = beginCompoundUndo(project, adjacentLinksToCreate(tasks));
		boolean changed = false;
		progress.markApplied();
		try {
			// The service validates before writing and restores its dependency graph on failure.
			if (mode == LinkMode.EXPLICIT_PAIR)
				service.newDependency(tasks.getFirst(), tasks.getLast(), DependencyType.Kind.FS, 0L, eventSource, project);
			else
				service.connect(tasks, eventSource, null, project);
		} finally {
			// Inspect committed identities, not attempted tasks or the exception type.
			changed = tasks.stream().anyMatch(task -> hasNewIncidentDependency(service, task, before));
			if (undoSupport != null) undoSupport.endUpdate();
		}
		return TaskCommandResult.of(changed ? TaskCommandResult.Status.CHANGED : TaskCommandResult.Status.NO_CHANGE);
	}

	private static boolean hasNewIncidentDependency(DependencyService service, Task task, Set<Dependency> before) {
		return service.getIncidentDependencies(task).stream().anyMatch(dependency -> !before.contains(dependency));
	}

	private static Set<Dependency> incidentDependencies(DependencyService service, List<Task> tasks) {
		Set<Dependency> incident = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Task task : tasks) incident.addAll(service.getIncidentDependencies(task));
		return incident;
	}

	private static final class LinkRefusal extends RuntimeException {
		private static final long serialVersionUID = 1L;
		private LinkRefusal(InvalidAssociationException cause) { super(cause); }
	}

	private static int adjacentLinksToCreate(List<Task> tasks) {
		int count = 0;
		for (int index = 0; index + 1 < tasks.size(); index++) {
			Task predecessor = tasks.get(index);
			Task successor = tasks.get(index + 1);
			if (!ClassUtils.isObjectReadOnly(predecessor) && !ClassUtils.isObjectReadOnly(successor)
					&& successor.getPredecessorList().findLeft(predecessor) == null)
				count++;
		}
		return count;
	}

	private static EditSupport beginCompoundUndo(Project project, int editCount) {
		if (editCount <= 1 || project.getUndoController() == null)
			return null;
		EditSupport undoSupport = project.getUndoController().getEditSupport();
		if (undoSupport != null)
			undoSupport.beginUpdate();
		return undoSupport;
	}

	private static PreparedHierarchyEdit prepare(SpreadSheet sheet, TaskHierarchyEditIntent intent) {
		Objects.requireNonNull(sheet, "sheet");
		Objects.requireNonNull(intent, "intent");
		if (intent.tasks().stream().map(ProjectionRowKey.TaskRow::taskKey).distinct().count() != intent.tasks().size())
			return PreparedHierarchyEdit.rejected(new TaskCommandResult(TaskCommandResult.Status.INVALID_INTENT,
				"duplicate-task-identity"));
		if (intent.operation() == TaskHierarchyEditIntent.Operation.RELOCATE
				&& intent.tasks().stream().anyMatch(task -> task.taskKey().equals(intent.anchor().taskKey())))
			return PreparedHierarchyEdit.rejected(new TaskCommandResult(TaskCommandResult.Status.INVALID_INTENT,
				"anchor-is-selected-task"));
		if (!(sheet.getModel() instanceof SpreadSheetModel sheetModel) || sheetModel.getCache() == null)
			return PreparedHierarchyEdit.rejected(new TaskCommandResult(TaskCommandResult.Status.MISSING_TASK,
				"missing-task-projection"));
		NodeModelCache cache = sheetModel.getCache();
		RevisionedProjectionIndex projection = cache.getVisibleNodes().getProjectionIndex();
		if (projection.topologyRevision() != intent.projectionRevision())
			return PreparedHierarchyEdit.rejected(new TaskCommandResult(TaskCommandResult.Status.STALE_PROJECTION,
				"projection-revision-changed"));

		List<GraphicNode> graphicNodes = new ArrayList<>(intent.tasks().size());
		List<Node> nodes = new ArrayList<>(intent.tasks().size());
		for (ProjectionRowKey.TaskRow key : intent.tasks()) {
			int row = projection.rowForKey(key);
			if (row < 0)
				return PreparedHierarchyEdit.rejected(new TaskCommandResult(TaskCommandResult.Status.MISSING_TASK,
					"task-not-visible"));
			GraphicNode graphicNode = projection.nodeAt(row);
			Node node = graphicNode == null ? null : graphicNode.getNode();
			if (node == null || node.isVoid() || !(node.getImpl() instanceof Task))
				return PreparedHierarchyEdit.rejected(new TaskCommandResult(TaskCommandResult.Status.MISSING_TASK,
					"task-not-editable"));
			graphicNodes.add(graphicNode);
			nodes.add(node);
		}

		Node anchor = null;
		if (intent.operation() == TaskHierarchyEditIntent.Operation.RELOCATE) {
			int anchorRow = projection.rowForKey(intent.anchor());
			if (anchorRow < 0)
				return PreparedHierarchyEdit.rejected(new TaskCommandResult(TaskCommandResult.Status.MISSING_TASK,
					"anchor-not-visible"));
			GraphicNode anchorGraphicNode = projection.nodeAt(anchorRow);
			anchor = anchorGraphicNode == null ? null : anchorGraphicNode.getNode();
			if (anchor == null || !(anchor.getImpl() instanceof Task))
				return PreparedHierarchyEdit.rejected(new TaskCommandResult(TaskCommandResult.Status.MISSING_TASK,
					"anchor-not-editable"));
		}

		TaskOutdentPlan outdentPlan = null;
		TaskCommandResult hierarchyRejection = null;
		boolean possible = switch (intent.operation()) {
			case MOVE -> cache.canMoveNodes(graphicNodes, intent.direction());
			case RELOCATE -> cache.canRelocateNodes(graphicNodes, anchor, intent.after());
			// Indent and outdent follow the same rule as move: they are refused while a filter,
			// sort or group is active, because the outline parent would then be a hidden or
			// reordered task rather than the row shown above.  Microsoft: "My task won't indent or
			// outdent" https://support.microsoft.com/en-us/office/my-task-won-t-indent-or-outdent-what-s-happening-d4edbb52-75c1-47ed-a96a-66b41866e6b9
			// (filters are not documented; refusing them is a documentation-derived decision).
			// Beyond that the outline model refuses an indent itself; an outdent needs an outline parent.
			case INDENT -> cache.isTaskOrderEditable();
			case OUTDENT -> {
				if (!cache.isTaskOrderEditable()) yield false;
				outdentPlan = TaskOutdentPlan.create(cache.getModel().getHierarchy(), nodes);
				Project project = cache.getModel().getDataFactory() instanceof Project currentProject
					? currentProject : null;
				hierarchyRejection = validateOutdentPlan(project, outdentPlan);
				yield !outdentPlan.isEmpty();
			}
		};
		if (hierarchyRejection != null) return PreparedHierarchyEdit.rejected(hierarchyRejection);
		return new PreparedHierarchyEdit(cache, graphicNodes, nodes, anchor, null, possible, outdentPlan);
	}

	private static TaskCommandResult validateOutdentPlan(Project project, TaskOutdentPlan plan) {
		if (plan.isEmpty()) return null;
		if (project == null)
			return new TaskCommandResult(TaskCommandResult.Status.INVALID_INTENT, "hierarchy-edit-requires-project-model");
		if (project.isReadOnly())
			return new TaskCommandResult(TaskCommandResult.Status.REJECTED, "document-read-only");
		for (Task task : plan.changedTasks())
			if (task.isReadOnly())
				return new TaskCommandResult(TaskCommandResult.Status.REJECTED, "task-read-only");
		if (!plan.isValid())
			return new TaskCommandResult(TaskCommandResult.Status.REJECTED, plan.rejectionReason());
		return null;
	}

	private record PreparedHierarchyEdit(NodeModelCache cache, List<GraphicNode> graphicNodes, List<Node> nodes,
			Node anchor, TaskCommandResult rejection, boolean possible, TaskOutdentPlan outdentPlan) {
		private static PreparedHierarchyEdit rejected(TaskCommandResult rejection) {
		return new PreparedHierarchyEdit(null, List.of(), List.of(), null, rejection, false, null);
		}
	}

	@FunctionalInterface
	private interface ProjectMutation<T, E extends Exception> {
		T run(MutationProgress progress) throws E;
	}

	private static final class MutationProgress {
		private final Runnable marker;
		private MutationProgress(Runnable marker) { this.marker = marker; }
		private void markApplied() { marker.run(); }
	}

	/**
	 * Serializes one complete gateway command and publishes its events only after
	 * the project revision and detached event batch have committed. Preflight
	 * rejections do not advance the revision. If an apply callback throws,
	 * it conservatively commits an invalidation revision because these legacy paths
	 * do not expose a common rollback contract. Deferred facts are delivered through
	 * the existing event managers after the barrier is released.
	 */
	private static <E extends Exception> TaskCommandResult withProjectMutation(Project project,
			ProjectMutation<TaskCommandResult, E> command) throws E {
		return project.runModelCommand(markApplied -> command.run(new MutationProgress(markApplied)),
			result -> result.status() == TaskCommandResult.Status.CHANGED,
			result -> result.status() == TaskCommandResult.Status.CHANGED ? result
				: TaskCommandResult.of(TaskCommandResult.Status.CHANGED));
	}

	/**
	 * Runs a command whose model changes are restored by the callee when it fails.
	 * Discarding the pending event batch as well keeps a failed structural edit from
	 * publishing facts about a state that no longer exists, and leaves the project
	 * revision unchanged so bound views are not told a new revision was committed.
	 */
	private static <E extends Exception> TaskCommandResult withAtomicProjectMutation(Project project,
			ProjectMutation<TaskCommandResult, E> command) throws E {
		return project.runAtomicModelCommand(markApplied -> command.run(new MutationProgress(markApplied)),
			result -> result.status() == TaskCommandResult.Status.CHANGED,
			result -> result.status() == TaskCommandResult.Status.CHANGED ? result
				: TaskCommandResult.of(TaskCommandResult.Status.CHANGED));
	}
}

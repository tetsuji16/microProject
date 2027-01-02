/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.microproject.association.Association;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.dependency.Dependency;
import com.microproject.transaction.ModelMemento;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.transaction.RestorationFailure;
import com.microproject.util.Environment;

/**
 * What the commands running on one thread need to undo their writes: the model as it was before the
 * first write, taken once for the outermost command and all commands inside it (#410).
 *
 * <p>The mutation barrier belongs to one thread at a time, so there is one instance per thread and
 * no other writer between the capture and the restore.</p>
 */
final class CommandRollback {
	private static final ThreadLocal<CommandRollback> CURRENT = new ThreadLocal<>();

	private final Set<Project> covered = Collections.newSetFromMap(new IdentityHashMap<>());
	private final Set<Project> scheduleCovered = Collections.newSetFromMap(new IdentityHashMap<>());
	private final List<Runnable> restores = new ArrayList<>();
	private final Map<Project, List<Runnable>> settledCallbacks = new IdentityHashMap<>();
	/** Persisted owners of successfully written, projected task fields, by exact identity. */
	private final Set<Project> projectedOwners = Collections.newSetFromMap(new IdentityHashMap<>());
	/** Owners that already advanced their revision in a completed nested command of this transaction. */
	private final Set<Project> committedOwners = Collections.newSetFromMap(new IdentityHashMap<>());
	private final ProjectMutationState.Checkpoint coordination = ProjectMutationState.checkpoint();
	private final Object operation = ProjectMutationState.currentOperation();
	/** The ended command whose announcements started this one, for example from the event loop of a warning. */
	private final CommandRollback announcing = CURRENT.get();
	private int depth;
	private Throwable unrepairedFailure;
	/** Once set, nothing in this command is restored or written any more and no part of it succeeds (#4177). */
	private Error fatalRestoreFailure;

	private CommandRollback() { }

	/** Joins the rollback of the enclosing command, or starts one. */
	static CommandRollback open() {
		CommandRollback rollback = current();
		if (rollback == null) CURRENT.set(rollback = new CommandRollback());
		rollback.depth++;
		return rollback;
	}

	void close() {
		if (--depth > 0) return;
		if (announcing == null) CURRENT.remove();
		else CURRENT.set(announcing);
	}

	/**
	 * The rollback of the command that is still running. A command announces its result, and warns about a failed
	 * restore, after it ended but before it leaves the stack. An edit made from there is a command of its own (#4031).
	 */
	private static CommandRollback current() {
		CommandRollback rollback = CURRENT.get();
		return rollback != null && rollback.operation == ProjectMutationState.currentOperation() ? rollback : null;
	}

	boolean isOutermost() { return depth == 1; }

	/** Number of captures so far; a command restores the ones made since it started. */
	int position() { return restores.size(); }

	boolean hasCaptures() { return !restores.isEmpty(); }

	/**
	 * Captures the state that a write to the targets can change. No targets means any part of the
	 * document, which also covers every later command inside the outermost one.
	 */
	void capture(Project project, Collection<?> targets) {
		// A failed import discards the whole document, and views are not bound to it yet.
		if (covered.contains(project) || !project.isInitialized() || Environment.isImporting()) return;
		if (targets.isEmpty()) {
			ModelMemento memento = ModelMemento.capture(List.of(project), project.getTaskList().size() * 45);
			List<Project> captured = new ArrayList<>(memento.captured(Project.class));
			captured.add(project);
			captured.removeIf(document -> !covered.add(document));
			restores.add(() -> {
				captured.forEach(covered::remove); // the next command of an enclosing one starts from this state
				memento.restore();
			});
			return;
		}
		boolean first = scheduleCovered.add(project);
		ProjectTaskSnapshot schedule = first ? ProjectTaskSnapshot.captureWithScheduling(project) : null;
		Map<Task, Integer> generations = first ? ProjectTaskSnapshot.captureCalculationStates(project) : Map.of();
		List<Object> roots = new ArrayList<>(targets);
		roots.add(project); // its own fields only, such as the number counters and the unsaved mark
		ModelMemento memento = ModelMemento.capture(roots, CommandRollback::belongsToTarget);
		restores.add(() -> {
			if (first) scheduleCovered.remove(project);
			if (schedule != null) schedule.restoreExact(project, CommandRollback.class);
			generations.forEach(Task::setCalculationStateCount);
			memento.restore();
		});
	}

	/** A task owns its schedules, assignments and links, but not the other rows they lead to. */
	private static boolean belongsToTarget(Object object) {
		if (object instanceof Association) return object instanceof Assignment || object instanceof Dependency;
		return !(object instanceof Task || object instanceof Project
			|| object instanceof com.microproject.node.Node || object instanceof com.microproject.node.model.NodeModel
			|| object instanceof com.microproject.model.resource.Resource
			|| object instanceof com.microproject.model.resource.ResourcePool
			|| object instanceof com.microproject.model.calendar.WorkCalendar
			|| object instanceof com.microproject.schedule.criticalpath.CriticalPath);
	}

	/** Delays the additional document's dirty/revision update until the enclosing command has succeeded. */
	static boolean noteProjectedOwner(Project owner) {
		CommandRollback rollback = current();
		if (rollback == null) return false;
		if (rollback.projectedOwners.add(owner) && rollback.hasCaptures())
			rollback.restores.add(() -> rollback.projectedOwners.remove(owner));
		return true;
	}

	void noteCommittedOwner(Project owner) {
		if (committedOwners.add(owner) && hasCaptures())
			restores.add(() -> committedOwners.remove(owner));
	}

	boolean commitProjectedOwners(Project commandOwner) {
		for (Project owner : projectedOwners)
			owner.commitProjectedTaskFields(owner == commandOwner || committedOwners.contains(owner));
		return projectedOwners.contains(commandOwner);
	}

	/** Runs the action when the running command fails, before the state from its start is put back. */
	static void beforeRestore(Runnable action) {
		CommandRollback rollback = current();
		if (rollback != null && rollback.hasCaptures()) rollback.restores.add(action);
	}

	/** Captures a history receipt after the owning scheduler has consumed this command's facts. */
	static boolean afterSettlement(Project project, Runnable callback) {
		CommandRollback rollback = current();
		if (rollback == null || !rollback.hasCaptures()) return false;
		List<Runnable> callbacks = rollback.settledCallbacks.computeIfAbsent(project, ignored -> new ArrayList<>());
		callbacks.add(callback);
		rollback.restores.add(() -> {
			callbacks.remove(callback);
			if (callbacks.isEmpty() && rollback.settledCallbacks.get(project) == callbacks)
				rollback.settledCallbacks.remove(project);
		});
		return true;
	}

	void finishSettlement(Project project) {
		List<Runnable> callbacks = settledCallbacks.remove(project);
		if (callbacks != null)
			for (Runnable callback : List.copyOf(callbacks)) callback.run();
	}

	/** An inner command failed after a write that only the outermost command can take back. */
	void requireOutermostRollback(Throwable failure) {
		if (unrepairedFailure == null) unrepairedFailure = failure;
	}

	Throwable unrepairedFailure() { return unrepairedFailure; }

	boolean hasFatalRestoreFailure() { return fatalRestoreFailure != null; }

	/** Stops a command whose inner command could not be restored, whatever its caller made of that failure. */
	void requireNoFatalRestoreFailure() {
		if (fatalRestoreFailure != null) throw fatalRestoreFailure;
	}

	/** The caller must see the fatal error itself, not the edit failure that a refused input also gives. */
	void rethrowFatalRestoreFailure(Throwable editFailure) {
		if (fatalRestoreFailure == null) return;
		RestorationFailure.primary(editFailure, fatalRestoreFailure);
		throw fatalRestoreFailure;
	}

	/** Record failed restoration before its caller can catch it and continue the outer command. */
	Throwable recordFailedRestore(Throwable edit, Throwable restore) {
		if (fatalRestoreFailure == null && RestorationFailure.isFatal(restore)) fatalRestoreFailure = (Error) restore;
		if (fatalRestoreFailure != null) {
			RestorationFailure.primary(restore, fatalRestoreFailure);
			return RestorationFailure.primary(edit, fatalRestoreFailure);
		}
		requireOutermostRollback(edit);
		return RestorationFailure.primary(edit, restore);
	}

	static Throwable reportExternalRestoreFailure(Throwable edit, Throwable restore) {
		CommandRollback rollback = current();
		return rollback == null ? RestorationFailure.primary(edit, restore) : rollback.recordFailedRestore(edit, restore);
	}

	static Error pendingFatalRestoreFailure() {
		CommandRollback rollback = current();
		return rollback == null ? null : rollback.fatalRestoreFailure;
	}

	static Throwable pendingUnrepairedRestoreFailure() {
		CommandRollback rollback = current();
		return rollback == null ? null : rollback.unrepairedFailure;
	}

	/** Restores the captures made since the position, newest first. A fatal error ends that for the whole command. */
	void restoreSince(int position) {
		requireNoFatalRestoreFailure();
		Throwable failure = null;
		while (restores.size() > position) {
			try {
				restores.removeLast().run();
			} catch (Throwable current) {
				// Fatal JVM termination is not an independent recoverable restore failure.
				if (failure != null && RestorationFailure.isFatal(current)) RestorationFailure.primary(failure, current);
				throwIfFatal(current);
				if (failure == null) failure = current;
				else if (failure != current) failure.addSuppressed(current);
			}
		}
		if (failure != null) {
			if (failure instanceof RuntimeException runtimeException) throw runtimeException;
			if (failure instanceof Error error) throw error;
			throw new RuntimeException(failure);
		}
	}

	private void throwIfFatal(Throwable failure) {
		if (!RestorationFailure.isFatal(failure)) return;
		if (fatalRestoreFailure == null) fatalRestoreFailure = (Error) failure;
		else RestorationFailure.primary(failure, fatalRestoreFailure);
		throw fatalRestoreFailure;
	}

	/** Withdraws the revisions and notifications of the documents that already finished inside this command. */
	void withdrawCommitted() {
		try {
			ProjectMutationState.rollback(coordination);
		} catch (RuntimeException | Error failure) {
			throwIfFatal(failure);
			throw failure;
		}
	}

	/** The documents that a restore puts back; read before the restore, for the case that it fails. */
	Collection<Project> documents(Project owner) {
		Set<Project> documents = Collections.newSetFromMap(new IdentityHashMap<>());
		documents.add(owner);
		documents.addAll(covered);
		documents.addAll(scheduleCovered);
		// Targeted row captures do not traverse into the persisted owner Project.
		// It must nevertheless be protected if restoration or withdrawal proves uncertain.
		documents.addAll(projectedOwners);
		return documents;
	}
}

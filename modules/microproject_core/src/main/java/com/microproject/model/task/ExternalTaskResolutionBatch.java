/*******************************************************************************
 * MIT License
 * Copyright (c) 2027 microProject
 ******************************************************************************/
package com.microproject.model.task;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.transaction.RestorationFailure;

/** One portfolio admission owns the order of every external resolution across all managers. */
final class ExternalTaskResolutionBatch {
	private record Receipt(ExternalTaskManager manager, Task placeholder, int index, Runnable inverse) { }
	private record ScheduleState(Project owner, ProjectTaskSnapshot snapshot, Map<Task, Integer> generations) { }
	private final List<Receipt> receipts = new ArrayList<>();
	private final List<ScheduleState> schedules = new ArrayList<>();
	private final Set<Project> captured = Collections.newSetFromMap(new IdentityHashMap<>());
	private final Set<Project> affected = Collections.newSetFromMap(new IdentityHashMap<>());
	private final Set<Project> changedManagers = Collections.newSetFromMap(new IdentityHashMap<>());
	private boolean completed;
	private Error fatalRestoreFailure;

	/** Capture a document only before its first resolution, only if a matching link actually reaches it. */
	Set<Project> capture(Project owner, Task placeholder, Task real) {
		if (completed) throw new IllegalStateException("External resolution batch completed");
		var reachable = Collections.newSetFromMap(new IdentityHashMap<Project, Boolean>());
		captureOwner(owner, reachable);
		var visited = Collections.newSetFromMap(new IdentityHashMap<Task, Boolean>());
		var queue = new ArrayDeque<Task>(List.of(placeholder, real));
		while (!queue.isEmpty()) {
			Task task = queue.removeFirst();
			if (!visited.add(task)) continue;
			captureOwner(task.getProject(), reachable);
			captureOwner(task.getOwningProject(), reachable);
			for (Dependency edge : DependencyService.getInstance().getIncidentDependencies(task)) {
				// A directly rebound edge changes both owners even if disabled. More distant disabled edges do not schedule.
				if (edge.isDisabled() && task != placeholder && task != real) continue;
				if (edge.getPredecessor() instanceof Task from) queue.add(from);
				if (edge.getSuccessor() instanceof Task to) queue.add(to);
			}
		}
		return reachable;
	}

	private void captureOwner(Project owner, Set<Project> reachable) {
		if (owner == null) return;
		reachable.add(owner);
		if (captured.contains(owner)) return;
		if (owner.isInitialized()) schedules.add(new ScheduleState(owner, ProjectTaskSnapshot.captureWithScheduling(owner),
			ProjectTaskSnapshot.captureCalculationStates(owner)));
		captured.add(owner);
	}

	void record(ExternalTaskManager manager, Project owner, Task placeholder, int index, Runnable inverse, Set<Project> reachable) {
		receipts.add(new Receipt(manager, placeholder, index, inverse));
		manager.retainResolution();
		changedManagers.add(owner);
		affected.addAll(reachable);
	}

	void noteRestoreFailure(Set<Project> reachable, Throwable failure) {
		if (fatalRestoreFailure == null && RestorationFailure.isFatal(failure)) fatalRestoreFailure = (Error) failure;
		affected.addAll(reachable);
	}
	Error fatalRestoreFailure() { return fatalRestoreFailure; }

	boolean changed(Project owner) { return changedManagers.contains(owner); }
	List<Project> owners() { return List.copyOf(affected); }

	void commit() { discard(); }

	/** The inverse graph must be restored in exact reverse order, before restoring calculated dates once per owner. */
	void rollback() {
		if (completed) return;
		if (fatalRestoreFailure != null) { discard(); throw fatalRestoreFailure; }
		Throwable failure = null;
		try {
			for (Receipt receipt : receipts.reversed()) {
				try { receipt.inverse().run(); }
				catch (RuntimeException | Error restore) {
					failure = failure == null ? restore : RestorationFailure.primary(failure, restore);
					if (RestorationFailure.isFatal(restore)) break;
				}
				try { receipt.manager().restoreRegistration(receipt.placeholder(), receipt.index()); }
				catch (RuntimeException | Error restore) {
					failure = failure == null ? restore : RestorationFailure.primary(failure, restore);
					if (RestorationFailure.isFatal(restore)) break;
				}
			}
			if (!RestorationFailure.isFatal(failure)) for (ScheduleState state : schedules.reversed()) {
				if (!affected.contains(state.owner())) continue;
				try {
					state.snapshot().restoreExact(state.owner(), this);
					state.generations().forEach(Task::setCalculationStateCount);
				} catch (RuntimeException | Error restore) {
					failure = failure == null ? restore : RestorationFailure.primary(failure, restore);
					if (RestorationFailure.isFatal(restore)) break;
				}
			}
		} finally { discard(); }
		if (failure instanceof Error error) throw error;
		if (failure instanceof RuntimeException runtime) throw runtime;
	}

	/** Release receipts, never mutate the model. Used after a fatal restore has ended an enclosing rollback. */
	void discard() {
		if (completed) return;
		completed = true;
		for (Receipt receipt : receipts) receipt.manager().releaseResolution();
		receipts.clear(); schedules.clear(); changedManagers.clear(); captured.clear();
		// Keep the affected owner set available to the failed admission reporter until the batch is discarded by its caller.
	}
}

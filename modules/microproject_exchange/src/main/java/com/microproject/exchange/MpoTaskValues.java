/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import com.microproject.field.CustomFieldsImpl;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.transaction.ProjectMutationState;

/**
 * In-memory receipt for non-journaled task scalars. Never compare to XML: two
 * different raw inputs may have identical rounded projections. All reads of
 * live rows run under the mutation coordinator, as do the storage setters.
 */
final class MpoTaskValues {
	private record Row(NormalTask task, int priority, long priorityRevision,
			double physicalProgress, long physicalRevision, CustomFieldsImpl.ScalarSnapshot scalars) {
		Row(NormalTask task) {
			this(task, task.getPriority(), task.priorityRevision(),
				task.getPhysicalPercentComplete(), task.physicalPercentCompleteRevision(), fields(task).scalarSnapshot());
		}

		boolean sameValues(NormalTask live, boolean duringCapture) {
			return priority == live.getPriority() && Double.compare(physicalProgress, live.getPhysicalPercentComplete()) == 0
				&& (!duringCapture || (priorityRevision == live.priorityRevision()
					&& physicalRevision == live.physicalPercentCompleteRevision()))
				&& scalars.matches(fields(live), duringCapture);
		}

		private static CustomFieldsImpl fields(NormalTask task) {
			return (CustomFieldsImpl) task.getCustomFields();
		}
	}

	private final Project owner;
	private final Map<Long, Row> rows = new HashMap<>();

	private MpoTaskValues(Project project) {
		owner = project;
		for (var it = project.getTaskOutlineIterator(); it.hasNext();) {
			Task task = it.next();
			if (!owns(task)) continue;
			if (rows.put(task.getUniqueId(), new Row((NormalTask) task)) != null)
				throw new IllegalStateException("Ambiguous local task identity in MPO save");
		}
	}

	static MpoTaskValues capture(Project project) {
		return ProjectMutationState.coordinated(() -> new MpoTaskValues(project));
	}

	private boolean owns(Task task) {
		// A consolidated outline also exposes rows saved by linked documents.
		return !task.isExternal() && (!task.isInSubproject() || owner.isOpenedAsSubproject())
			&& (task.getOwningProject() == null ? task.getProject() : task.getOwningProject()) == owner;
	}

	boolean matches(Project project, boolean duringCapture) {
		if (owner != project) return false;
		int count = 0;
		for (var it = project.getTaskOutlineIterator(); it.hasNext();) {
			Task task = it.next();
			if (!owns(task)) continue;
			Row row = rows.get(task.getUniqueId());
			if (row == null || row.task() != task || !row.sameValues(row.task(), duringCapture)) return false;
			count++;
		}
		return count == rows.size();
	}

	/**
	 * Only identities actually added/removed by the isolated, accepted replay
	 * may change. A retained row keeps its original unrounded local witness.
	 */
	static final class Replay {
		private final Map<Long, Row> added = new HashMap<>();
		private final java.util.Set<Long> removed = new java.util.HashSet<>();

		Replay(MpoTaskValues before, MpoTaskValues after) {
			before.rows.forEach((id, old) -> {
				Row next = after.rows.get(id);
				if (next == null || next.task() != old.task()) removed.add(id);
			});
			after.rows.forEach((id, next) -> {
				if (!before.rows.containsKey(id) || removed.contains(id)) added.put(id, next);
			});
		}
	}

	MpoTaskValues afterReplay(Replay replay) throws IOException {
		if (replay == null || replay.added.isEmpty() && replay.removed.isEmpty()) {
			if (matches(owner, false)) return this;
		} else {
			var result = new MpoTaskValues(owner);
			Map<Long, Row> expected = new HashMap<>(rows);
			for (Long id : replay.removed)
				if (expected.remove(id) == null) throw new IOException("Unmapped MPO task removal");
			for (var entry : replay.added.entrySet()) {
				Row actual = result.rows.get(entry.getKey());
				if (actual == null || !entry.getValue().sameValues(actual.task(), false)
						|| expected.putIfAbsent(entry.getKey(), actual) != null)
					throw new IOException("Unexpected new MPO task values");
			}
			for (var entry : expected.entrySet()) {
				Row actual = result.rows.get(entry.getKey());
				Row prior = entry.getValue();
				if (actual == null || actual.task() != prior.task() || !prior.sameValues(actual.task(), false))
					throw new IOException("Retained MPO task changed during replay");
			}
			if (expected.size() == result.rows.size()) return result;
		}
		throw new IOException("Task changed during MPO operation replay");
	}
}

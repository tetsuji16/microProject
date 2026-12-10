/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import com.microproject.i18n.Messages;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.RequestDemandType;
import com.microproject.util.Alert;
import com.microproject.util.UiDispatch;

/**
 * History for authored percent progress. Actuals belong to the affected tasks;
 * dependent schedules are recalculated from the live project, not overwritten
 * with an old project-wide snapshot that predates collaboration updates.
 */
public final class TaskProgressHistory {
	private static final Logger LOGGER = Logger.getLogger(TaskProgressHistory.class.getName());
	private TaskProgressHistory() { }

	public static Snapshot capture(Project project, Collection<? extends Task> tasks) {
		Map<NormalTask, Entry> entries = new IdentityHashMap<>();
		for (Task task : tasks) {
			if (task instanceof NormalTask normal && owns(project, normal))
				entries.put(normal, new Entry((TaskBackup) normal.backupDetail(), witness(normal)));
		}
		return new Snapshot(project, entries);
	}

	public static ReversibleModelChange change(Snapshot before, Snapshot after) {
		if (before.project != after.project) throw new IllegalArgumentException("History owner changed");
		List<NormalTask> affected = before.entries.keySet().stream().filter(task -> after.entries.containsKey(task)
			&& !before.entries.get(task).witness().equals(after.entries.get(task).witness())).toList();
		if (affected.isEmpty()) return ReversibleModelChange.unchanged();
		Replay replay = new Replay(affected, after);
		return ReversibleModelChange.changed(() -> replay.restore(before), () -> replay.restore(after));
	}

	private static final class Replay {
		// Accessed only under the owning project's mutation barrier. A canonical
		// recalculation may normalize its own dates, so the next direction must
		// compare to this operation's observed result, not a historical date.
		private final Map<NormalTask, Witness> expected = new IdentityHashMap<>();

		private Replay(Collection<NormalTask> affected, Snapshot initial) {
			for (NormalTask task : affected) expected.put(task, initial.entries.get(task).witness());
		}

		private void restore(Snapshot desired) {
			Project project = desired.project;
			boolean[] foundNewerEdits = { false };
			project.runModelMutation(markApplied -> {
				int count = expected.size();
				expected.entrySet().removeIf(entry -> !owns(project, entry.getKey())
					|| !entry.getValue().equals(witness(entry.getKey())));
				if (expected.size() != count) {
					foundNewerEdits[0] = true;
					LOGGER.warning("Progress history left newer changes to affected tasks intact");
				}
				if (expected.isEmpty()) return false;
				markApplied.run();
				for (NormalTask task : expected.keySet())
					task.restoreDetail(TaskProgressHistory.class, desired.entries.get(task).detail().copyForProgressReplay(), true);
				project.recalculate(); // use current successor/summary inputs, including later actuals
				for (var entry : expected.entrySet()) {
					entry.getKey().setDirty(true);
					entry.setValue(witness(entry.getKey()));
				}
				project.setDirty(true);
				project.getMutationState().noteAuthoredProgressChange();
				return true;
			});
			// Present after dispatch, never while showing a warning could hold document/Undo locks.
			if (foundNewerEdits[0])
				UiDispatch.invokeLater(() -> {
					// Undo clears its batch mode before this UI turn. Alert still
					// applies the normal client, headless and batch-mode policy.
					Alert.warn(Messages.getString("Message.progressHistoryKeptNewerEdits"));
				});
		}
	}

	private static boolean owns(Project project, NormalTask task) {
		return task.getOwningProject() == project && project.getTasks().contains(task);
	}

	private static Witness witness(NormalTask task) {
		List<AssignmentWitness> assignments = task.getAssignments().stream().map(a -> (Assignment) a).map(a ->
			new AssignmentWitness(a, a.getResourceId(), a.getStart(), a.getEnd(), a.getStop(), canonicalResume(a),
				a.getActualStart(), a.getActualFinish(), a.getActualWork(null), a.getRemainingWork(), a.getWork(null),
				a.getPercentComplete(), a.getWorkContourType(), a.getTimesheetStatus(),
				a.isTimesheetAssignment(), a.hasImportedTimephasedWork(), a.getUnits(), a.getDelay(), a.getDetail().getOvertimeWork(),
				a.getRequestDemandKind(), a.getCostRateIndex(), a.getLastTimesheetUpdate(), a.getNotes())).toList();
		return new Witness(task.getStart(), canonicalFinish(task, assignments), task.getStop(),
			task.getActualStart(), task.getActualFinish(),
			task.getDurationMillis(), task.getRemainingDuration(), task.getWork(null), task.getPercentComplete(),
			task.getPercentWorkComplete(), task.getImportedPercentCompleteOverride(),
			task.getImportedPercentWorkCompleteOverride(), task.getConstraintType(), task.getConstraintDate(),
			task.isManuallyScheduled(), task.isInactiveTask(), task.getLevelingDelay(),
			List.copyOf(task.getTaskSplitIntervals()), assignments);
	}

	// The first scheduler publication can fill the missing Resume of an
	// unstarted assignment with its already-known planned Start. This is not
	// a newer progress edit and never matches a real Stop or recorded actuals.
	private static long canonicalResume(Assignment assignment) {
		long resume = assignment.getResume();
		return resume == 0L && assignment.getStop() == 0L && assignment.getActualStart() == 0L
			&& assignment.getActualWork(null) == 0L ? assignment.getStart() : resume;
	}

	// A newly created automatic task may still report a placeholder Finish
	// equal to its Start before the first event publication, although its
	// unsplit assignments already hold the derived Finish. Compare the same
	// derived value before and after publication, without coarsening real dates.
	private static long canonicalFinish(NormalTask task, List<AssignmentWitness> assignments) {
		long finish = task.getEnd();
		if (finish != task.getStart() || task.getDurationMillis() <= 0L
				|| task.isManuallyScheduled() || task.getActualStart() != 0L || task.getStop() != 0L
				|| !task.getTaskSplitIntervals().isEmpty()) return finish;
		long plannedFinish = finish;
		for (AssignmentWitness assignment : assignments) {
			if (assignment.start() != task.getStart() || assignment.stop() != 0L
					|| assignment.actualStart() != 0L || assignment.actual() != 0L) return finish;
			plannedFinish = Math.max(plannedFinish, assignment.finish());
		}
		return plannedFinish;
	}

	public static final class Snapshot {
		private final Project project;
		private final Map<NormalTask, Entry> entries;

		private Snapshot(Project project, Map<NormalTask, Entry> entries) {
			this.project = project;
			this.entries = entries;
		}
	}

	private record Entry(TaskBackup detail, Witness witness) { }
	private record Witness(long start, long finish, long stop, long actualStart, long actualFinish,
			long duration, long remainingDuration, long work, double fraction, double workFraction,
			Double fractionOverride, Double workOverride, int constraintType, long constraintDate,
			boolean manual, boolean inactive, long levelingDelay, List<TaskSplitInterval> splits,
			List<AssignmentWitness> assignments) { }
	// Model scheduling can clone an identical AssignmentDetail while dispatching.
	// Compare the durable progress/configuration that replay may restore, not clone identity.
	private record AssignmentWitness(Assignment assignment, String resourceId,
			long start, long finish, long stop, long resume, long actualStart, long actualFinish, long actual,
			long remaining, long work, double fraction, int contour, int timesheetStatus, boolean isTimesheet,
			boolean importedProfiles, double units, long delay, long overtime, RequestDemandType.Kind requestDemand, int costTable,
			long timesheetUpdate, String notes) { }
}

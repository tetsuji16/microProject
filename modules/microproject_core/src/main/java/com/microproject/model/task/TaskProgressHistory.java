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
import com.microproject.model.assignment.HasTimeDistributedData;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.field.FieldContext;
import com.microproject.model.time.ImmutableInterval;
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
		return capture(project, tasks, null);
	}

	/** Working-period actual history guards the entire affected task profile, not the mutable table column. */
	public static Snapshot captureActualWork(Project project, Collection<? extends Task> tasks, long start, long end) {
		if (end <= start) throw new IllegalArgumentException("An actual work period must be nonempty");
		return capture(project, tasks, new Period(start, end));
	}

	private static Snapshot capture(Project project, Collection<? extends Task> tasks, Period period) {
		Map<NormalTask, Entry> entries = new IdentityHashMap<>();
		for (Task task : tasks) {
			if (task instanceof NormalTask normal && owns(project, normal))
				entries.put(normal, new Entry((TaskBackup) normal.backupDetail(), witness(normal, period)));
		}
		return new Snapshot(project, entries, period);
	}

	public static ReversibleModelChange change(Snapshot before, Snapshot after) {
		if (before.project != after.project || !java.util.Objects.equals(before.period, after.period))
			throw new IllegalArgumentException("History owner or interval changed");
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
		private final Period period;

		private Replay(Collection<NormalTask> affected, Snapshot initial) {
			period = initial.period;
			for (NormalTask task : affected) expected.put(task, initial.entries.get(task).witness());
		}

		private void restore(Snapshot desired) {
			Project project = desired.project;
			boolean[] foundNewerEdits = { false };
			project.runModelMutation(markApplied -> {
				int count = expected.size();
				expected.entrySet().removeIf(entry -> !(period == null ? owns(project, entry.getKey())
					: ownsOrdinaryActualWork(project, entry.getKey()))
					|| !entry.getValue().equals(witness(entry.getKey(), period)));
				if (expected.size() != count) {
					foundNewerEdits[0] = true;
					LOGGER.warning("Progress history left newer changes to affected tasks intact");
				}
				if (expected.isEmpty()) return false;
				markApplied.run();
				if (period != null) {
					var prior = new IdentityHashMap<>(expected);
					project.beforeRestore(() -> { expected.clear(); expected.putAll(prior); });
				}
				for (NormalTask task : expected.keySet())
					task.restoreDetail(TaskProgressHistory.class, desired.entries.get(task).detail().copyForProgressReplay(), true);
				project.recalculate(); // use current successor/summary inputs, including later actuals
				for (var entry : expected.entrySet()) entry.getKey().setDirty(true);
				Runnable refreshed = () -> expected.replaceAll((task, previous) -> witness(task, period));
				if (period == null || !project.afterCurrentScheduleSettlement(refreshed)) refreshed.run();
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

	/** Shared direct-edit and replay admission; stale permissions/ownership cannot replay a prior snapshot. */
	public static boolean ownsOrdinaryActualWork(Project project, NormalTask task) {
		return project != null && task.getProject() == project && owns(project, task)
			&& (project.getUndoController() == null || !project.getUndoController().isOwnerRetired())
			&& !task.isInSubproject() && !task.isReadOnly() && !task.isManuallyScheduled()
			&& task.getAssignments().stream().allMatch(item -> item instanceof Assignment a
				&& a.getTask() == task && a.isLabor() && !a.isBaselineAssignment() && !a.hasImportedTimephasedWork()
				&& !a.isReadOnly() && a.getImportedAggregateWork() == null && !a.hasHistoricalFlatWork());
	}

	private static boolean owns(Project project, NormalTask task) {
		return task.getOwningProject() == project && project.getTasks().stream().anyMatch(candidate -> candidate == task);
	}

	private static Witness witness(NormalTask task, Period period) {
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
			List.copyOf(task.getTaskSplitIntervals()), assignments,
			period == null ? null : RestoreWitness.of((TaskBackup) task.backupDetail()),
			period == null ? List.of() : profiles(task, period));
	}

	// The first scheduler publication can fill the missing Resume of an
	// unstarted assignment with its already-known planned Start. This is not
	// a newer progress edit and never matches a real Stop or recorded actuals.
	private static long canonicalResume(Assignment assignment) {
		long resume = assignment.getResume();
		if (assignment.getStop() != 0L || assignment.getActualStart() != 0L || assignment.getActualWork(null) != 0L)
			return resume;
		// Until that publication an unstarted assignment may also name the end of the previous working period,
		// which is the same point in working time as its Start (behind a finished predecessor).
		return resume == 0L || assignment.getEffectiveWorkCalendar().adjustInsideCalendar(resume, false)
			== assignment.getStart() ? assignment.getStart() : resume;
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
		private final Period period;

		private Snapshot(Project project, Map<NormalTask, Entry> entries, Period period) {
			this.project = project;
			this.entries = entries;
			this.period = period;
		}
	}

	private record Entry(TaskBackup detail, Witness witness) { }
	private record Witness(long start, long finish, long stop, long actualStart, long actualFinish,
			long duration, long remainingDuration, long work, double fraction, double workFraction,
			Double fractionOverride, Double workOverride, int constraintType, long constraintDate,
			boolean manual, boolean inactive, long levelingDelay, List<TaskSplitInterval> splits,
			List<AssignmentWitness> assignments, RestoreWitness restore, List<Profile> profiles) { }

	/** Exactly the task-owned authored facts that restoreDetail can replace, in addition to the ordinary progress witness. */
	private record RestoreWitness(boolean estimated, int durationUnit, int snapshotUnit,
			long manualStart, long manualFinish, Long importedUnassignedWork, double workOverride,
			List<TaskSplitInterval> manualSplits, List<TaskSplitInterval> levelingSplits,
			List<TaskSplitInterval> importedSplits, NormalTask.SplitRelocation relocation,
			long earlyStart, long earlyFinish, long lateStart, long lateFinish,
			long rawDuration, double schedulePercent, long scheduleStart, long scheduleFinish) {
		static RestoreWitness of(TaskBackup backup) {
			var schedule = backup.snapshot.getCurrentSchedule();
			return new RestoreWitness(backup.estimated, backup.durationDisplayUnit, backup.snapshotDurationDisplayUnit,
				backup.manualStart, backup.manualFinish, backup.importedUnassignedWork, backup.percentWorkCompleteOverride,
				List.copyOf(backup.manualTaskSplitIntervals), List.copyOf(backup.levelingTaskSplitIntervals),
				List.copyOf(backup.importedTaskSplitIntervals), backup.splitRelocation,
				backup.windowEarlyStart, backup.windowEarlyFinish, backup.windowLateStart, backup.windowLateFinish,
				schedule.getRawDuration(), schedule.getPercentComplete(), schedule.getStart(), schedule.getFinish());
		}
	}
	private record Period(long start, long end) { }

	private static List<Profile> profiles(NormalTask task, Period period) {
		var context = new FieldContext();
		context.setInterval(new ImmutableInterval(period.start(), period.end()));
		return task.getAssignments().stream().map(item -> (Assignment) item).map(assignment ->
			new Profile(assignment, assignment.storedValues(), assignment.storedWorkContour(),
				assignment.getDetail().actualWorkReplayOwnership(),
				assignment.getImportedAggregateWork(), assignment.hasHistoricalFlatWork(),
				leveling(assignment.getLevelingSplitState()),
				assignment.getWork(context), assignment.getActualWork(context),
				assignment.getRemainingWork(context), buckets(assignment, HasTimeDistributedData.WORK),
				buckets(assignment, HasTimeDistributedData.ACTUAL_WORK), buckets(assignment, HasTimeDistributedData.REMAINING_WORK),
				assignment.getCostContour().getTypeKind(), buckets(assignment, HasTimeDistributedData.COST),
				new CalendarWitness((WorkingCalendar) assignment.getEffectiveWorkCalendar()))).toList();
	}

	private static List<Bucket> buckets(Assignment assignment, Object kind) {
		return java.util.Arrays.stream(assignment.getContour(kind))
			.map(bucket -> new Bucket(bucket.getBucketDuration(assignment.getDurationMillis()), bucket.getUnits(), bucket.isFiller()))
			.toList();
	}

	private record Bucket(long duration, double units, boolean filler) { }
	private record Profile(Assignment assignment, Assignment.StoredValues stored,
			com.microproject.model.assignment.BaselineAssignmentProfile.Contour storedContour,
			com.microproject.model.assignment.AssignmentDetail.ActualWorkReplayOwnership ownership,
			Assignment.ImportedAggregateWork importedTotals, boolean historicalFlat, LevelingWitness leveling,
			long work, long actual, long remaining, List<Bucket> planned, List<Bucket> actualProfile,
			List<Bucket> remainingProfile, com.microproject.model.assignment.contour.ContourTypes.Kind costType,
			List<Bucket> costs, CalendarWitness calendar) { }

	private record LevelingWitness(long beforeDuration,
			com.microproject.model.assignment.BaselineAssignmentProfile.Contour before,
			long generatedDuration, com.microproject.model.assignment.BaselineAssignmentProfile.Contour generated,
			List<TaskSplitInterval> gaps) { }
	private static LevelingWitness leveling(com.microproject.model.assignment.AssignmentLevelingSplitState state) {
		return state == null ? null : new LevelingWitness(state.beforeDuration(), state.beforeContourSnapshot(),
			state.generatedDuration(), state.generatedContourSnapshot(), state.generatedGaps());
	}

	/** A frozen value witness, never installed as a live calendar or registered. */
	private static final class CalendarWitness {
		private final WorkingCalendar definition;
		CalendarWitness(WorkingCalendar calendar) { definition = calendar.copyForBaselineSnapshot(); }
		@Override public boolean equals(Object other) {
			return other instanceof CalendarWitness value && definition.hasSameDefinition(value.definition);
		}
		@Override public int hashCode() { return 0; } // equality is structural; witnesses are never hash keys
	}

	// Model scheduling can clone an identical AssignmentDetail while dispatching.
	// Compare the durable progress/configuration that replay may restore, not clone identity.
	private record AssignmentWitness(Assignment assignment, String resourceId,
			long start, long finish, long stop, long resume, long actualStart, long actualFinish, long actual,
			long remaining, long work, double fraction, int contour, int timesheetStatus, boolean isTimesheet,
			boolean importedProfiles, double units, long delay, long overtime, RequestDemandType.Kind requestDemand, int costTable,
			long timesheetUpdate, String notes) { }
}

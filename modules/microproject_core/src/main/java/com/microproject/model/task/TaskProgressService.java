/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.assignment.timesheet.TimesheetStatus;

/** Small, deterministic core operations used by the MSP status commands. */
public final class TaskProgressService {
	/** Changes the project status date and returns its reversible model change. */
	public Result setStatusDate(Project project, long date) {
		Objects.requireNonNull(project, "project");
		if (date <= 0L) throw new IllegalArgumentException("Status date must be positive");
		long before = project.isStatusDateSet() ? project.getStatusDate() : 0L;
		project.setStatusDate(date);
		long after = project.getStatusDate();
		return new Result(0, after, statusDateChange(project, before, after));
	}

	/** Clears the explicit status date, matching MSP's NA entry in the dialog. */
	public Result clearStatusDate(Project project) {
		Objects.requireNonNull(project, "project");
		long before = project.isStatusDateSet() ? project.getStatusDate() : 0L;
		project.clearStatusDate();
		return new Result(0, project.getStatusDate(), statusDateChange(project, before, 0L));
	}

	private static ReversibleModelChange statusDateChange(Project project, long before, long after) {
		if (before == after) return ReversibleModelChange.unchanged();
		return ReversibleModelChange.changed(() -> restoreStatusDate(project, before),
			() -> restoreStatusDate(project, after));
	}

	private static void restoreStatusDate(Project project, long value) {
		project.restoreStatusDate(value);
	}

	/** Marks selected tasks on track through the project's status date. */
	public Result markOnTrack(Project project, List<? extends Task> tasks) {
		Objects.requireNonNull(project, "project");
		Objects.requireNonNull(tasks, "tasks");
		long statusDate = project.getStatusDate();
		List<Task> selected = leafTasks(tasks);
		double[] before = selected.stream().mapToDouble(Task::getPercentComplete).toArray();
		return applyProgressBatch(project, selected, statusDate, task -> {
			long start = task.getStart();
			long end = task.getEnd();
			double target;
			if (end <= start) {
				target = statusDate >= end ? 1D : 0D;
			} else if (statusDate <= start) {
				target = 0D;
			} else if (statusDate >= end) {
				target = 1D;
			} else {
				long scheduledDuration = task.getEffectiveWorkCalendar().compare(end, start, false);
				long scheduledThroughDate = task.getEffectiveWorkCalendar().compare(statusDate, start, false);
				target = scheduledDuration <= 0L ? 0D
					: Math.max(0D, Math.min(1D, (double) scheduledThroughDate / scheduledDuration));
			}
			return target;
		}, before);
	}

	/**
	 * Sets the selected leaf tasks to a fixed percent complete (Task &gt; Schedule
	 * 0/25/50/75/100% Complete). Summary tasks are skipped because their progress
	 * is derived from their subtasks, matching {@link #markOnTrack}.
	 *
	 * @param fraction progress as a fraction in [0, 1]
	 */
	public Result setPercentComplete(Project project, List<? extends Task> tasks, double fraction) {
		Objects.requireNonNull(project, "project");
		Objects.requireNonNull(tasks, "tasks");
		if (Double.isNaN(fraction) || fraction < 0D || fraction > 1D)
			throw new IllegalArgumentException("Percent complete must be within 0..1");
		return project.runAtomicModelCommand(markApplied -> {
			long statusDate = project.isStatusDateSet() ? project.getStatusDate() : 0L;
			if (!canApplyFixedPercent(project, tasks, fraction))
				return new Result(0, statusDate, ReversibleModelChange.unchanged(), List.of(), true);
			List<Task> targets = fixedPercentChanges(tasks, fraction);
			if (targets.isEmpty()) return new Result(0, statusDate, ReversibleModelChange.unchanged());

			// Capture failure rollback after acquiring the same mutation barrier
			// used for the writes. Never roll a previously committed peer edit back.
			ProjectTaskSnapshot rollback = ProjectTaskSnapshot.capture(project);
			var rollbackCalculationStates = ProjectTaskSnapshot.captureCalculationStates(project);
			var historyBefore = TaskProgressHistory.capture(project, targets);
			List<Long> affected = new ArrayList<>();
			try {
				for (Task task : targets) {
					NormalTask normal = (NormalTask) task;
					var prior = TaskSheetScheduleWorkflow.actualProgress(normal);
					markApplied.run();
					normal.setAuthoredPercentComplete(fraction);
					if (!prior.equals(TaskSheetScheduleWorkflow.actualProgress(normal))) {
						normal.setDirty(true);
						project.setDirty(true);
						project.getMutationState().noteAuthoredProgressChange();
						affected.add(task.getUniqueId());
					}
				}
			} catch (RuntimeException | Error failure) {
				try {
					rollback.restoreExact(project, TaskProgressService.class);
					rollbackCalculationStates.forEach(Task::setCalculationStateCount);
				} catch (RuntimeException | Error restoreFailure) {
					failure.addSuppressed(restoreFailure);
				}
				throw failure;
			}
			var historyAfter = TaskProgressHistory.capture(project, targets);
			return new Result(affected.size(), statusDate, TaskProgressHistory.change(historyBefore, historyAfter), affected);
		}, result -> result.changedCount() != 0, result -> result);
	}

	/** Preflight all leaves before the UI takes a collaboration lease; never partially update unsupported selections. */
	public static boolean canApplyFixedPercent(Project project, List<? extends Task> tasks, double fraction) {
		return !project.isReadOnly() && leafTasks(tasks).stream().allMatch(task ->
			task instanceof NormalTask normal && task.getOwningProject() == project
			&& (usesAuthoredPercent(normal) || canApplyMilestonePercent(normal, fraction)));
	}

	/** The preflighted leaves which actually need mutation and a collaboration lease. */
	public static List<Task> fixedPercentChanges(List<? extends Task> tasks, double fraction) {
		return leafTasks(tasks).stream().distinct().filter(task -> task instanceof NormalTask normal
			&& (Double.compare(task.getPercentComplete(), fraction) != 0
				|| needsAuthoredPercentRepair(normal, fraction))).toList();
	}

	private static boolean canApplyMilestonePercent(NormalTask task, double fraction) {
		return (fraction == 0D || fraction == 1D) && task.isMilestone() && task.getDurationMillis() == 0L
			&& com.microproject.datatype.Duration.millis(task.getWork(null)) == 0L
			&& ownsSafeAssignments(task);
	}

	/** Ordinary local leaf actuals can follow the task's duration progress command. */
	public static boolean usesAuthoredPercent(NormalTask task) {
		return task.isNormal() && ownsSafeAssignments(task);
	}

	private static boolean ownsSafeAssignments(NormalTask task) {
		Project owner = task.getOwningProject();
		if (owner == null || owner.isReadOnly() || !owner.getTasks().contains(task)
				|| task.isReadOnly() || task.isInactiveTask() || task.isExternal()
				|| task.isSubproject() || task.isManuallyScheduled())
			return false;
		for (var association : task.getAssignments()) {
			Assignment assignment = (Assignment) association;
			if (!assignment.isLabor() || assignment.isTimesheetAssignment()
					|| assignment.getTimesheetStatusKind() != TimesheetStatus.Kind.NO_DATA
					|| assignment.getWorkContourType() != ContourTypes.Kind.FLAT.code()
					|| assignment.hasImportedTimephasedWork())
				return false;
		}
		return true;
	}

	static boolean needsAuthoredPercentRepair(NormalTask task, double target) {
		if (!(target > 0D) || task.getImportedPercentCompleteOverride() == null
				|| Double.compare(task.getPercentComplete(), target) != 0
				|| task.getActualStart() != 0L || task.getStop() > 0L || task.getActualWork(null) != 0L)
			return false;
		// Existing independently recorded actuals are not a stale display scalar.
		for (var association : task.getAssignments()) {
			Assignment assignment = (Assignment) association;
			if (assignment.getActualStart() != 0L || assignment.getStop() != 0L
					|| assignment.getActualWork(null) != 0L || assignment.getPercentComplete() != 0D)
				return false;
		}
		return true;
	}

	/** Summary tasks are skipped: their progress is derived from their subtasks. */
	private static List<Task> leafTasks(List<? extends Task> tasks) {
		return tasks.stream().filter(Objects::nonNull).map(task -> (Task) task)
			.filter(task -> !task.isWbsParent()).toList();
	}

	private static Result applyProgressBatch(Project project, List<Task> selected, long statusDate,
		java.util.function.ToDoubleFunction<Task> targetForTask, double[] before) {
		ProjectTaskSnapshot snapshot = ProjectTaskSnapshot.capture(project);
		Object[] taskDetails = new Object[selected.size()];
		boolean[] taskDirty = new boolean[selected.size()];
		Double[] importedOverrides = new Double[selected.size()];
		for (int i = 0; i < selected.size(); i++) {
			Task task = selected.get(i);
			taskDetails[i] = task.backupDetail();
			taskDirty[i] = task.isDirty();
			if (task instanceof NormalTask normal) importedOverrides[i] = normal.getImportedPercentCompleteOverride();
		}
		int[] changed = { 0 };
		project.runAtomicModelCommand(markApplied -> {
			try {
				for (Task task : selected) {
					double target = targetForTask.applyAsDouble(task);
					if (Double.compare(task.getPercentComplete(), target) != 0) {
						markApplied.run();
						setProgress(task, target);
						changed[0]++;
					}
				}
			} catch (RuntimeException | Error failure) {
				try {
					snapshot.restore(project, TaskProgressService.class);
				} catch (RuntimeException | Error compensationFailure) {
					failure.addSuppressed(compensationFailure);
				}
				for (int i = 0; i < selected.size(); i++) {
					Task task = selected.get(i);
					try {
						task.restoreDetail(TaskProgressService.class, taskDetails[i], true);
						if (task instanceof NormalTask normal) normal.restoreImportedPercentCompleteOverride(importedOverrides[i]);
						task.setDirty(taskDirty[i]);
					} catch (RuntimeException | Error compensationFailure) { failure.addSuppressed(compensationFailure); }
				}
				throw failure;
			}
			return null;
		}, ignored -> changed[0] > 0, ignored -> null);
		double[] after = selected.stream().mapToDouble(Task::getPercentComplete).toArray();
		ReversibleModelChange change = changed[0] == 0 ? ReversibleModelChange.unchanged()
			: ReversibleModelChange.changed(() -> restoreProgress(selected, before),
				() -> restoreProgress(selected, after));
		return new Result(changed[0], statusDate, change);
	}

	private static void restoreProgress(List<Task> tasks, double[] values) {
		for (int i = 0; i < tasks.size(); i++) setProgress(tasks.get(i), values[i]);
	}

	private static void setProgress(Task task, double value) {
		// Mark on Track keeps its separate status-date-only projection.
		if (task instanceof NormalTask normal)
			normal.setImportedPercentComplete(value);
		else
			task.setPercentComplete(value);
	}

	public record Result(int changedCount, long statusDate, ReversibleModelChange change, List<Long> affectedTaskIds,
			boolean unsupportedSelection) {
		public Result {
			affectedTaskIds = List.copyOf(affectedTaskIds);
		}

		public Result(int changedCount, long statusDate, ReversibleModelChange change, List<Long> affectedTaskIds) {
			this(changedCount, statusDate, change, affectedTaskIds, false);
		}

		public Result(int changedCount, long statusDate, ReversibleModelChange change) {
			this(changedCount, statusDate, change, List.of(), false);
		}
	}
}

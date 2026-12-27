/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import java.util.IdentityHashMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import com.microproject.schedule.ScheduleEvent;

/** Captures the project-wide task state needed to roll back a schedule mutation. */
public final class ProjectTaskSnapshot {
	private final Project project;
	private final Map<Task, TaskState> tasks;
	private final Project.DirtyState projectDirtyState;
	private final long projectEnd;
	private final Runnable schedulingRollback;

	private ProjectTaskSnapshot(Project project, Runnable schedulingRollback) {
		this(project, schedulingRollback, project.getTaskList());
	}

	private ProjectTaskSnapshot(Project project, Runnable schedulingRollback, Iterable<? extends Task> targets) {
		this.schedulingRollback = schedulingRollback;
		this.project = project;
		Map<Task, TaskState> result = new IdentityHashMap<>();
		for (Task task : targets) {
			Double override = task instanceof NormalTask normal
				? normal.getImportedPercentCompleteOverride() : null;
			result.put(task, new TaskState(task.backupDetail(), override, task.isInactiveTask(), task.isDirty(),
				task.isManuallyScheduled(), task.manualStart, task.manualFinish, task.getLevelingDelay(), task.getLevelingManualDateState(), task.isIgnoreWarnings(),
				task.durationPinnedByScheduleEdit, task.getConstraintType()));
		}
		tasks = Collections.unmodifiableMap(result);
		projectDirtyState = project.captureDirtyState();
		projectEnd = project.getEnd();
	}

	public static ProjectTaskSnapshot capture(Project project) {
		return new ProjectTaskSnapshot(java.util.Objects.requireNonNull(project, "project"), null);
	}

	/** Capture both authored schedule details and exact calculated state for a date-only command. */
	public static ProjectTaskSnapshot captureWithScheduling(Project project) {
		java.util.Objects.requireNonNull(project, "project");
		if (!(project.getSchedulingAlgorithm() instanceof com.microproject.schedule.criticalpath.CriticalPath scheduler))
			return capture(project);
		return new ProjectTaskSnapshot(project, scheduler.captureSchedulingRollback());
	}

	/**
	 * Captures only the given tasks, for an entry in one row (#3357): a whole-project snapshot costs megabytes in a
	 * large plan. {@link #restore} recalculates the other tasks from the restored ones; never restore it exactly.
	 */
	public static ProjectTaskSnapshot captureTasks(Project project, java.util.Collection<? extends Task> targets) {
		java.util.Objects.requireNonNull(project, "project");
		// A summary entry reaches its subtasks.
		if (targets.stream().anyMatch(Task::isWbsParent)) return capture(project);
		return new ProjectTaskSnapshot(project, null, List.copyOf(targets));
	}

	/** The present state of the same tasks as this snapshot. */
	public ProjectTaskSnapshot captureAgain() {
		if (schedulingRollback != null) return captureWithScheduling(project);
		return new ProjectTaskSnapshot(project, null, tasks.keySet());
	}

	public boolean includesSchedulingState() { return schedulingRollback != null; }

	/** Captures calculation generations for the same project-wide schedule edit. */
	public static Map<Task, Integer> captureCalculationStates(Project project) {
		Map<Task, Integer> states = new IdentityHashMap<>();
		if (project != null)
			for (Task task : project.getTaskList()) states.put(task, task.getCalculationStateCount());
		return states;
	}

	public void restore(Project project, Object eventSource) {
		restore(project, eventSource, true, () -> {});
	}

	/** Restores a previously calculated state verbatim without rescheduling it. */
	public void restoreExact(Project project, Object eventSource) {
		restoreExact(project, eventSource, () -> {});
	}

	/** Restores caller-prepared authored details before the captured calculation state. */
	public void restoreExact(Project project, Object eventSource, Runnable restorePreparedDetail) {
		restore(project, eventSource, false, restorePreparedDetail);
	}

	private void restore(Project project, Object eventSource, boolean recalculate, Runnable restorePreparedDetail) {
		for (Map.Entry<Task, TaskState> entry : tasks.entrySet()) {
			Task task = entry.getKey();
			TaskState state = entry.getValue();
			if (task.isInactiveTask() != state.inactiveTask()) task.setInactiveTask(state.inactiveTask());
			task.restoreDetail(eventSource, state.detail(), true);
			// The detail backup restores the constraint windows without recalculating them.
			task.constraintType = state.constraintType();
			task.restoreManualSchedulingState(state.manuallyScheduled(), state.manualStart(), state.manualFinish());
			task.setLevelingDelay(state.levelingDelay());
			task.setLevelingManualDateState(state.levelingManualDateState());
			task.setIgnoreWarnings(state.ignoreWarnings());
			task.durationPinnedByScheduleEdit = state.durationPinnedByScheduleEdit();
			if (task instanceof NormalTask normal)
				normal.restoreImportedPercentCompleteOverride(state.importedPercentCompleteOverride());
		}
		restorePreparedDetail.run();
		if (recalculate) project.recalculate();
		else {
			if (schedulingRollback != null) schedulingRollback.run();
			else project.setEnd(projectEnd);
			project.fireScheduleChanged(eventSource, ScheduleEvent.SCHEDULE);
		}
		for (Map.Entry<Task, TaskState> entry : tasks.entrySet())
			entry.getKey().setDirty(entry.getValue().dirty());
		project.restoreDirtyState(projectDirtyState);
	}

	public Map<Task, TaskState> taskStates() { return tasks; }

	/** Whether this snapshot belongs to the specified project. */
	public boolean belongsTo(Project owner) {
		return project == owner;
	}

	/** Whether this snapshot can roll back the supplied task in the specified project. */
	public boolean owns(Project owner, Task task) {
		return project == owner && tasks.containsKey(task);
	}

	public record TaskState(Object detail, Double importedPercentCompleteOverride, boolean inactiveTask, boolean dirty,
		boolean manuallyScheduled, long manualStart, long manualFinish, long levelingDelay,
		Task.LevelingManualDateState levelingManualDateState, boolean ignoreWarnings,
		boolean durationPinnedByScheduleEdit, int constraintType) { }
}

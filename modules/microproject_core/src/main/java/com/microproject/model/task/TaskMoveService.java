/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import java.util.List;
import java.util.Objects;

import com.microproject.model.calendar.WorkCalendar;
import com.microproject.schedule.ConstraintType;
import com.microproject.util.DateTime;

/**
 * Task &gt; Move &gt; forward/back by a number of working days. A manually scheduled task keeps its
 * duration and its start and finish are shifted; an automatically scheduled task gets a
 * Start No Earlier Than constraint at the shifted start, as Microsoft Project does. Summary
 * tasks are skipped because their dates are derived from their subtasks.
 */
public final class TaskMoveService {
	/** Working days of one Move menu step: a day, a week (5 working days) and four weeks. */
	public static final int DAY = 1;
	public static final int WEEK = 5;
	public static final int FOUR_WEEKS = 20;
	private static final long MAX_SEARCH_MILLIS = 3660L * 24L * 60L * 60L * 1000L;

	/**
	 * @param days working days to move; positive moves later, negative earlier
	 */
	/**
	 * Moves a date by whole working days of the task's effective calendar. "One working day" means the same
	 * time into the next working day: the working time elapsed since the start of the day is kept, so Monday
	 * 09:00 moves to Tuesday 09:00 and Monday 15:00 (six working hours in) to Tuesday 15:00, whatever the
	 * hours of the days in between. Days without working time are skipped and not counted. When the target
	 * day has less working time than the elapsed offset (for example a four-hour day), the date lands at the
	 * start of that day's working time, so it always stays on the Nth working day. A week of {@link #WEEK}
	 * days moves five working days.
	 */
	public static long moveWorkingDays(WorkCalendar calendar, long start, int days) {
		long date = calendar.adjustInsideCalendar(start, false);
		long offset = calendar.compare(date, DateTime.dayFloor(date), false);
		int step = days > 0 ? 1 : -1;
		long day = DateTime.dayFloor(date);
		for (int moved = 0; moved != days; moved += step) {
			do {
				day = step > 0 ? DateTime.nextDay(day) : DateTime.dayFloor(day - 1L);
				if (Math.abs(day - date) > MAX_SEARCH_MILLIS)
					throw new IllegalStateException("No working day found near " + date);
			} while (calendar.getConcreteInstance().getWorkDay(day).getDuration() <= 0L);
		}
		long dayLength = calendar.getConcreteInstance().getWorkDay(day).getDuration();
		if (offset >= dayLength)
			offset = 0L;
		return calendar.adjustInsideCalendar(calendar.add(day, offset, false), false);
	}

	public Result moveByWorkingDays(Project project, List<? extends Task> tasks, int days) {
		Objects.requireNonNull(project, "project");
		Objects.requireNonNull(tasks, "tasks");
		List<Task> selected = tasks.stream().filter(Objects::nonNull).map(task -> (Task) task)
			.filter(task -> !task.isWbsParent() && !task.isInactiveTask()).toList();
		if (days == 0 || selected.isEmpty())
			return new Result(0, ReversibleModelChange.unchanged());
		ProjectTaskSnapshot before = ProjectTaskSnapshot.capture(project);
		long[] startsBefore = selected.stream().mapToLong(Task::getStart).toArray();
		int[] constraintsBefore = selected.stream().mapToInt(Task::getConstraintType).toArray();
		try {
			for (Task task : selected) {
				WorkCalendar calendar = task.getEffectiveWorkCalendar();
				long start = task.getStart();
				long newStart = moveWorkingDays(calendar, start, days);
				if (newStart <= 0L || newStart == start)
					continue;
				if (task.isManuallyScheduled()) {
					long duration = Math.max(0L, calendar.compare(task.getEnd(), start, false));
					task.setManualDates(newStart, calendar.add(newStart, duration, true));
				} else {
					task.setScheduleConstraint(ConstraintType.Kind.SNET, newStart);
				}
			}
			project.recalculate();
		} catch (RuntimeException | Error failure) {
			try {
				restore(project, before, selected, constraintsBefore);
			} catch (RuntimeException | Error compensationFailure) {
				failure.addSuppressed(compensationFailure);
			}
			throw failure;
		}
		int changed = 0;
		for (int i = 0; i < selected.size(); i++)
			if (selected.get(i).getStart() != startsBefore[i])
				changed++;
		if (changed == 0)
			return new Result(0, ReversibleModelChange.unchanged());
		ProjectTaskSnapshot after = ProjectTaskSnapshot.capture(project);
		int[] constraintsAfter = selected.stream().mapToInt(Task::getConstraintType).toArray();
		return new Result(changed, ReversibleModelChange.changed(
			() -> restore(project, before, selected, constraintsBefore),
			() -> restore(project, after, selected, constraintsAfter)));
	}

	/** The task snapshot does not carry the constraint type, so it is put back before the snapshot recalculates. */
	private static void restore(Project project, ProjectTaskSnapshot snapshot, List<Task> tasks, int[] constraintTypes) {
		for (int i = 0; i < tasks.size(); i++)
			tasks.get(i).constraintType = constraintTypes[i];
		snapshot.restore(project, TaskMoveService.class);
	}

	public record Result(int changedCount, ReversibleModelChange change) { }
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.taskboard;

import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ScheduleTrial;
import com.microproject.model.task.Task;
import com.microproject.schedule.ccpm.CriticalChainService;

/**
 * The rules of the task board that need no window (issue #4069): whether a column still takes a card
 * and what a delay of one task would do to the project. Nothing here changes the document.
 */
public final class BoardLimits {
	private BoardLimits() { }

	public static final int MAX_LIMIT = 999;
	public static final int MAX_DELAY_DAYS = 999;

	public enum Level { FREE, REACHED, EXCEEDED }

	/**
	 * Whether a column takes a card. A card that is already in the column may always stay; a column
	 * at or above its limit takes no other. A null limit is no limit. The count includes every card of
	 * the column, also the ones a filter hides.
	 */
	public static boolean admits(Integer limit, int cardsInColumn, boolean alreadyThere) {
		return limit == null || alreadyThere || cardsInColumn < limit.intValue();
	}

	public static Level level(Integer limit, int cardsInColumn) {
		if (limit == null || cardsInColumn < limit.intValue()) return Level.FREE;
		return cardsInColumn == limit.intValue() ? Level.REACHED : Level.EXCEEDED;
	}

	/** Why a delay cannot be tried for a task. */
	public enum TrialBlock { NONE, UNSUPPORTED, COMPLETED }

	public static TrialBlock trialBlock(Project project, Task task) {
		if (!(task instanceof NormalTask normal) || normal.isSummary() || normal.isExternal() || normal.isSubproject()
				// A delay is counted in working days, which an elapsed duration does not have.
				|| Duration.isElapsed(normal.getRawDuration())
				// An entry such as "2ed" is kept as the display unit, not in the raw value.
				|| Duration.isElapsed(Duration.setAsTimeUnit(0L, normal.getDurationDisplayUnit()))
				|| !project.isInitialized()) return TrialBlock.UNSUPPORTED;
		return normal.getActualFinish() > 0L || normal.getPercentComplete() >= 1D ? TrialBlock.COMPLETED : TrialBlock.NONE;
	}

	/** The project buffer of an applied CCPM plan, in working milliseconds. */
	public record ProjectBuffer(long plannedMillis, long consumedMillis, long remainingMillis) { }

	/**
	 * The project dates now and with the delay. The moved time is working time of the project calendar.
	 * The buffers are null while the document has no applied CCPM plan.
	 */
	public record DelayTrial(long start, long finish, long trialStart, long trialFinish, long movedMillis,
			ProjectBuffer buffer, ProjectBuffer trialBuffer) { }

	/**
	 * Extends the remaining work of the task by whole working days, lets the scheduler compute the
	 * result and puts the document back. Throws when the schedule cannot be tried.
	 */
	public static DelayTrial tryDelay(Project project, Task task, int workingDays) {
		if (workingDays < 1 || workingDays > MAX_DELAY_DAYS)
			throw new IllegalArgumentException("A delay is 1 to " + MAX_DELAY_DAYS + " working days");
		if (trialBlock(project, task) != TrialBlock.NONE)
			throw new IllegalArgumentException("A delay cannot be tried for this task");
		NormalTask normal = (NormalTask) task;
		long delay = Duration.millis(Duration.getInstance(workingDays, TimeUnit.DAYS));
		// Both sides come from the same calculation, so the difference is the delay alone.
		Dates now = ScheduleTrial.evaluate(project, project::recalculate, () -> dates(project));
		Dates then = ScheduleTrial.evaluate(project, () -> {
			// Adding the plain time keeps the unit the duration was entered in.
			normal.setDuration(normal.getDuration() + delay);
			project.recalculate();
		}, () -> dates(project));
		return new DelayTrial(now.start(), now.finish(), then.start(), then.finish(),
				project.getEffectiveWorkCalendar().compare(then.finish(), now.finish(), false), now.buffer(), then.buffer());
	}

	private record Dates(long start, long finish, ProjectBuffer buffer) { }

	private static Dates dates(Project project) {
		return new Dates(project.getStart(), project.getEnd(), projectBuffer(project));
	}

	private static ProjectBuffer projectBuffer(Project project) {
		for (var applied : new CriticalChainService().appliedBuffers(project)) {
			var value = applied.buffer();
			if (value.kind() == CriticalChainService.BufferKind.PROJECT)
				return new ProjectBuffer(value.plannedMillis(), value.consumedMillis(), value.remainingMillis());
		}
		return null;
	}
}

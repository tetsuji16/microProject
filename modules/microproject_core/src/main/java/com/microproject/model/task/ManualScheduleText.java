/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

/**
 * Text that stands in Start, Finish and Duration of a manually scheduled task instead of a value (#4211), for
 * example "after approval". Microsoft Project allows it while the schedule uses stand-in dates, which are never
 * derived from the text.
 *
 * <p>For each field, {@code null} says that the field holds a real value, {@code ""} that the other program left
 * it blank, and anything else is the text as typed. An entry in a field ends its text. Two known values give the
 * third, so the last text goes with the second entry.
 */
public final class ManualScheduleText {
	public static final ManualScheduleText NONE = new ManualScheduleText(null, null, null, 0L, 0L);

	private final String start;
	private final String finish;
	private final String duration;
	/** The task dates while the text was current; a date that has changed since is known. */
	private final long boundStart;
	private final long boundFinish;

	private ManualScheduleText(String start, String finish, String duration, long boundStart, long boundFinish) {
		this.start = start;
		this.finish = finish;
		this.duration = duration;
		this.boundStart = boundStart;
		this.boundFinish = boundFinish;
	}

	public static ManualScheduleText of(String start, String finish, String duration) {
		return start == null && finish == null && duration == null ? NONE
			: new ManualScheduleText(start, finish, duration, 0L, 0L);
	}

	public String start() { return start; }
	public String finish() { return finish; }
	public String duration() { return duration; }

	public boolean isNone() {
		return start == null && finish == null && duration == null;
	}

	/** The text of a task-sheet field, or null for a field that holds a value or is none of the three. */
	public String forField(String fieldId) {
		if (TaskSheetScheduleWorkflow.START_FIELD_ID.equals(fieldId)) return start;
		if (TaskSheetScheduleWorkflow.FINISH_FIELD_ID.equals(fieldId)) return finish;
		if (TaskSheetScheduleWorkflow.DURATION_FIELD_ID.equals(fieldId)) return duration;
		return null;
	}

	/** What is left after a value was entered in the field. */
	ManualScheduleText afterEntry(String fieldId) {
		if (isNone()) return this;
		if (TaskSheetScheduleWorkflow.START_FIELD_ID.equals(fieldId)) return left(null, finish, duration);
		if (TaskSheetScheduleWorkflow.FINISH_FIELD_ID.equals(fieldId)) return left(start, null, duration);
		if (TaskSheetScheduleWorkflow.DURATION_FIELD_ID.equals(fieldId)) return left(start, finish, null);
		return this;
	}

	private ManualScheduleText left(String start, String finish, String duration) {
		int known = (start == null ? 1 : 0) + (finish == null ? 1 : 0) + (duration == null ? 1 : 0);
		return known > 1 ? NONE : new ManualScheduleText(start, finish, duration, boundStart, boundFinish);
	}

	ManualScheduleText boundTo(long start, long finish) {
		return new ManualScheduleText(this.start, this.finish, duration, start, finish);
	}

	/** What is still current at the given task dates: any route that moved a date has given it a value. */
	ManualScheduleText at(long start, long finish) {
		ManualScheduleText current = this;
		if (start != boundStart) current = current.afterEntry(TaskSheetScheduleWorkflow.START_FIELD_ID);
		if (finish != boundFinish) current = current.afterEntry(TaskSheetScheduleWorkflow.FINISH_FIELD_ID);
		return current;
	}

	@Override public boolean equals(Object other) {
		return other instanceof ManualScheduleText text && java.util.Objects.equals(start, text.start)
			&& java.util.Objects.equals(finish, text.finish) && java.util.Objects.equals(duration, text.duration);
	}

	@Override public int hashCode() {
		return java.util.Objects.hash(start, finish, duration);
	}

	@Override public String toString() {
		return "ManualScheduleText[" + start + ", " + finish + ", " + duration + "]";
	}
}

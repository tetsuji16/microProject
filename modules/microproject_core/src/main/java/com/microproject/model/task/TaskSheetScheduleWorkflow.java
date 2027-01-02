/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.model.task;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.microproject.datatype.Duration;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.schedule.ConstraintType;
import com.microproject.undo.ScheduleEdit;
import com.microproject.util.DateTime;

public final class TaskSheetScheduleWorkflow {
	public static final String START_FIELD_ID = "Field.start";
	public static final String FINISH_FIELD_ID = "Field.finish";
	public static final String DURATION_FIELD_ID = "Field.duration";
	public static final String PERCENT_COMPLETE_FIELD_ID = "Field.percentComplete";

	private TaskSheetScheduleWorkflow() {
	}

	public static boolean isScheduleField(String fieldId) {
		return START_FIELD_ID.equals(fieldId) || FINISH_FIELD_ID.equals(fieldId) || DURATION_FIELD_ID.equals(fieldId);
	}

	public static boolean usesSummaryDisplay(Object object, boolean summaryNode, FieldContext context, String fieldId) {
		if (!FieldContext.isTaskSheetUpdate(context) || !isScheduleField(fieldId))
			return false;
		if (object instanceof Project)
			return true;
		return summaryNode && object instanceof Task;
	}

	public static Long getDisplayValue(Object object, String fieldId) {
		if (object instanceof Project)
			return getProjectDisplayValue((Project) object, fieldId);
		if (object instanceof Task)
			return getTaskDisplayValue((Task) object, fieldId);
		return null;
	}

	public static boolean apply(Object object, String fieldId, long value) {
		if (object instanceof NormalTask historical && historical.hasHistoricalFlatSchedule()) return false;
		if (object instanceof Project project) {
			if (START_FIELD_ID.equals(fieldId)) {
				applyProjectStart(project, value);
				return true;
			}
			if (FINISH_FIELD_ID.equals(fieldId)) {
				applyProjectFinish(project, value);
				return true;
			}
			if (DURATION_FIELD_ID.equals(fieldId)) {
				applyProjectDuration(project, value);
				return true;
			}
			return false;
		}
		if (object instanceof NormalTask normalTask && DURATION_FIELD_ID.equals(fieldId)) {
			applyDuration(normalTask, value);
			return true;
		}
		if (object instanceof Task task) {
			if (START_FIELD_ID.equals(fieldId)) {
				applyStart(task, value);
				return true;
			}
			if (FINISH_FIELD_ID.equals(fieldId)) {
				applyFinish(task, value);
				return true;
			}
		}
		return false;
	}

	/** Applies an explicit task-sheet percent entry while retaining task-duration semantics. */
	public static boolean applyTaskPercentComplete(Object object, String fieldId, FieldContext context, Object value) {
		if (!FieldContext.isTaskSheetUpdate(context) || !PERCENT_COMPLETE_FIELD_ID.equals(fieldId)
				|| !(object instanceof NormalTask task) || !(value instanceof Number percent))
			return false;
		if (task.hasHistoricalFlatSchedule()) return false;
		double enteredPercent = percent.doubleValue();
		if (!Double.isFinite(enteredPercent))
			throw new IllegalArgumentException("Percent complete must be finite");
		Project owner = task.getOwningProject();
		if (owner == null || !owner.getTasks().contains(task)) {
			applyTaskPercentComplete(task, enteredPercent);
			return true;
		}
		owner.runRowCommand(List.of(task), markApplied -> {
			ActualProgress before = actualProgress(task);
			markApplied.run();
			applyTaskPercentComplete(task, enteredPercent);
			boolean actualChanged = !before.equals(actualProgress(task));
			if (actualChanged) owner.getMutationState().noteAuthoredProgressChange();
			return actualChanged;
		}, Boolean.TRUE::equals, unchanged -> Boolean.TRUE);
		return true;
	}

	private static void applyTaskPercentComplete(NormalTask task, double enteredPercent) {
		if (TaskProgressService.usesAuthoredPercent(task)) {
			task.setAuthoredPercentComplete(Math.max(0D, Math.min(1D, enteredPercent)));
			return;
		}
		// The special, protected and summary task-sheet behavior is outside this leaf command.
		task.setPercentComplete(enteredPercent);
		if (!task.isWbsParent())
			task.setImportedPercentComplete(enteredPercent);
	}

	/**
	 * Whether explicit Task Sheet input must reach the task although it equals the value the field already has:
	 * it repairs display-only progress, or it replaces text that stood in place of that value (#4211).
	 */
	public static boolean writesEqualValue(Object task, String fieldId, FieldContext context, Object value) {
		return needsTaskPercentRepair(task, fieldId, context, value)
			|| FieldContext.isTaskSheetUpdate(context) && !FieldContext.isParseOnly(context)
				&& task instanceof Task scheduled && scheduled.getManualScheduleText().forField(fieldId) != null;
	}

	/** An entry ends the text of its own field; the other two keep theirs while they are still unknown. */
	private static void endReplacedText(Task task, ManualScheduleText before, String fieldId) {
		if (!before.isNone()) task.setManualScheduleText(before.afterEntry(fieldId));
	}

	/** Only explicit Task Sheet input may repair equal display-only progress. */
	private static boolean needsTaskPercentRepair(Object task, String fieldId, FieldContext context, Object value) {
		return FieldContext.isTaskSheetUpdate(context) && !FieldContext.isParseOnly(context)
			&& PERCENT_COMPLETE_FIELD_ID.equals(fieldId) && task instanceof NormalTask normal
			&& value instanceof Number percent && TaskProgressService.usesAuthoredPercent(normal)
			&& TaskProgressService.needsAuthoredPercentRepair(normal, percent.doubleValue());
	}

	public static ActualProgress actualProgress(NormalTask task) {
		List<AssignmentProgress> assignments = new ArrayList<>();
		for (var association : task.getAssignments()) {
			Assignment assignment = (Assignment) association;
			assignments.add(new AssignmentProgress(assignment, assignment.getActualStart(),
				assignment.getStop(), assignment.getActualWork(null), assignment.getPercentComplete()));
		}
		return new ActualProgress(task.getPercentComplete(), task.getActualStart(), task.getActualFinish(),
			task.getStop(), task.getActualDuration(), task.getActualWork(null), List.copyOf(assignments));
	}

	public record ActualProgress(double fraction, long start, long finish, long stop, long duration, long work,
			List<AssignmentProgress> assignments) { }

	public record AssignmentProgress(Assignment assignment, long start, long stop, long work,
			double fraction) { }

	private static Long getTaskDisplayValue(Task task, String fieldId) {
		return displayValue(task.calculateRollupSpan(), task.getSummaryEnvelope(), fieldId);
	}

	private static Long getProjectDisplayValue(Project project, String fieldId) {
		return displayValue(project.calculateRollupSpan(), project.getSummaryEnvelope(), fieldId);
	}

	private static Long displayValue(RollupSpan rollup, SummaryEnvelope envelope, String fieldId) {
		if (START_FIELD_ID.equals(fieldId)) {
			return envelope.hasManualStart() ? envelope.getManualStart() : Long.valueOf(rollup.getStart());
		}
		if (FINISH_FIELD_ID.equals(fieldId)) {
			return envelope.hasManualFinish() ? envelope.getManualFinish() : Long.valueOf(rollup.getFinish());
		}
		if (DURATION_FIELD_ID.equals(fieldId)) {
			return envelope.hasManualDuration() ? envelope.getManualDuration() : Long.valueOf(rollup.getDuration());
		}
		return null;
	}

	static void applyStart(Task task, long start) {
		Project project = task.getProject();
		ProjectTaskSnapshot before = project == null ? null : ProjectTaskSnapshot.capture(project);
		Map<Task, Integer> beforeCalculationStates = ProjectTaskSnapshot.captureCalculationStates(project);
		runAtomicScheduleEdit(task, () -> {
			ManualScheduleText text = task.getManualScheduleText();
			applyStartMutation(task, start);
			endReplacedText(task, text, START_FIELD_ID);
			if (project != null && project.getTasks().contains(task))
				ScheduleEdit.postProjectSnapshotEdit(project, before, beforeCalculationStates,
					ProjectTaskSnapshot.captureCalculationStates(project), TaskSheetScheduleWorkflow.class);
		});
	}

	private static void runAtomicScheduleEdit(Task task, Runnable edit) {
		if (task instanceof NormalTask historical && historical.hasHistoricalFlatSchedule()) return;
		Project project = task.getProject();
		if (project == null) {
			edit.run();
			return;
		}
		ProjectTaskSnapshot snapshot = ProjectTaskSnapshot.capture(project);
		Map<Task, Integer> calculationStates = ProjectTaskSnapshot.captureCalculationStates(project);
		project.runAtomicModelCommand(markApplied -> {
			markApplied.run();
			try {
				edit.run();
			} catch (RuntimeException | Error failure) {
				try {
					snapshot.restore(project, TaskSheetScheduleWorkflow.class);
					calculationStates.forEach(Task::setCalculationStateCount);
				} catch (RuntimeException | Error rollbackFailure) {
					failure.addSuppressed(rollbackFailure);
				}
				throw failure;
			}
			return null;
		}, ignored -> project.getTasks().contains(task), ignored -> null);
	}

	private static void applyStartMutation(Task task, long start) {
		if (task.isWbsParent()) {
			task.getSummaryEnvelope().setManualStart(task.getEffectiveWorkCalendar().adjustInsideCalendar(start, false));
			return;
		}
		if (!(task instanceof NormalTask normalTask))
			return;
		boolean started = normalTask.getActualStart() != 0L;

		WorkCalendar calendar = task.getEffectiveWorkCalendar();
		// a date entered without a time starts at the default start time of that day
		long normalizedStart = calendar.adjustInsideCalendar(task.calculationContext().makeValidStart(start, false), false);
		long duration = Duration.millis(task.getDuration());
		// Rule (documented on #1699): the start of a started task is its actual start, so a typed Start
		// corrects the actual start and the start together and keeps the duration.  The scheduler
		// anchors a started task at its actual start; the start constraint set below only records the entry.
		if (started)
			normalTask.setActualStart(normalizedStart);
		if (!normalTask.isManuallyScheduled() && task.getProject() != null) {
			// Document-derived compatibility rule (Microsoft Project, "Change a task duration"):
			// a typed Start is a Start No Earlier Than constraint, so a predecessor link that
			// allows only a later start still wins.  The dates come from the schedule calculation.
			// https://support.microsoft.com/en-us/project/change-a-task-duration
			updateStartConstraint(task, normalizedStart);
			normalTask.durationPinnedByScheduleEdit = false;
			task.getProject().recalculate();
			normalTask.markAllDependentTasksAsNeedingRecalculation(true);
			return;
		}
		// the finish is the end of the last working period, not the start of the next one
		long normalizedEnd = (duration == 0L) ? normalizedStart : calendar.add(normalizedStart, duration, true);
		if (!hasAssignedWork(normalTask)) {
			normalTask.setManualDates(normalizedStart, normalizedEnd);
			normalTask.setRawDuration(Duration.setAsEstimated(duration, normalTask.isEstimated()));
			normalTask.markAllDependentTasksAsNeedingRecalculation(true);
			normalTask.assignParentActualDatesFromChildren();
		} else {
			// The constraint must be in place before the move: the move recalculates, and a
			// recalculation under the old constraint would restore the old start.
			updateStartConstraint(task, normalizedStart);
			normalTask.moveScheduleKeepingAssignmentDelays(task, normalizedStart, normalizedEnd);
			normalTask.durationPinnedByScheduleEdit = false;
			return;
		}
		normalTask.durationPinnedByScheduleEdit = false;
		updateStartConstraint(task, normalizedStart);
	}

	static void applyFinish(Task task, long finish) {
		runAtomicScheduleEdit(task, () -> {
			ManualScheduleText text = task.getManualScheduleText();
			applyFinishMutation(task, finish);
			endReplacedText(task, text, FINISH_FIELD_ID);
		});
	}

	private static void applyFinishMutation(Task task, long finish) {
		if (task.isWbsParent()) {
			task.getSummaryEnvelope().setManualFinish(DateTime.closestDate(finish));
			return;
		}
		if (!(task instanceof NormalTask normalTask))
			return;

		WorkCalendar calendar = task.getEffectiveWorkCalendar();
		// a date entered without a time finishes at the default end time of that day
		// (Project Options > Schedule > Default end time), not at midnight before it
		long enteredFinish = task.calculationContext().makeValidEnd(DateTime.closestDate(finish), false);
		// a finish entered in non-working time ends at the previous working period
		long normalizedFinish = calendar.adjustInsideCalendar(enteredFinish, true);
		// Document-derived compatibility rule (Microsoft Project, "Change a task duration"):
		// when the last two fields edited were Finish and Duration, Duration is kept and Start
		// moves; otherwise Start is kept and Duration is recalculated from Start to the new
		// Finish, flowing through the Duration-edit path so assignments and Work follow the
		// task type. https://support.microsoft.com/en-us/project/change-a-task-duration
		if (!normalTask.durationPinnedByScheduleEdit) {
			long currentStart = task.getStart();
			long recalculatedDuration = normalizedFinish > currentStart
					? calendar.compare(normalizedFinish, currentStart, false) : 0L;
			if (recalculatedDuration > 0L) {
				// a finish constraint left by an earlier Finish edit would anchor the
				// Duration change at the old Finish and move Start; it is replaced below
				ConstraintType.Kind kind = task.getConstraintTypeKind();
				if (kind == ConstraintType.Kind.FNET || kind == ConstraintType.Kind.FNLT)
					task.setConstraintDate(0L);
				// a started task keeps its percent complete; the work done grows with the new duration
				boolean started = normalTask.getActualStart() != 0L;
				double percentComplete = normalTask.getPercentComplete();
				applyDurationMutation(normalTask, Duration.setAsEstimated(recalculatedDuration, normalTask.isEstimated()));
				if (started)
					normalTask.setPercentComplete(percentComplete);
				normalTask.durationPinnedByScheduleEdit = false;
				// constrain the finish the task actually got, so the entry cannot violate its own constraint
				updateFinishConstraint(task, task.getEnd());
				return;
			}
		}
		// the pin covers one Finish edit: a following Finish edit recalculates Duration again
		normalTask.durationPinnedByScheduleEdit = false;
		long duration = Duration.millis(task.getDuration());
		long normalizedStart = (duration == 0L) ? normalizedFinish : calculateStartFromFinish(calendar, normalizedFinish, duration);
		if (!hasAssignedWork(normalTask)) {
			if (normalTask.isManuallyScheduled()) {
				normalTask.setManualDates(normalizedStart, normalizedFinish);
				normalTask.setRawDuration(Duration.setAsEstimated(duration, normalTask.isEstimated()));
				normalTask.markAllDependentTasksAsNeedingRecalculation(true);
				normalTask.assignParentActualDatesFromChildren();
			} else {
				updateFinishConstraint(task, normalizedFinish);
				normalTask.markAllDependentTasksAsNeedingRecalculation(true);
				task.getProject().recalculate();
				return;
			}
		} else {
			updateFinishConstraint(task, normalizedFinish);
			normalTask.moveScheduleKeepingAssignmentDelays(task, normalizedStart, normalizedFinish);
			return;
		}
		updateFinishConstraint(task, normalizedFinish);
		// Resolve the dependent schedule before a caller records the edit.
		// The task-table command may defer the field's update notification.
		normalTask.recalculate(TaskSheetScheduleWorkflow.class);
	}

	static void applyDuration(NormalTask task, long duration) {
		Project project = task.getProject();
		ProjectTaskSnapshot before = project == null ? null : ProjectTaskSnapshot.capture(project);
		Map<Task, Integer> beforeCalculationStates = ProjectTaskSnapshot.captureCalculationStates(project);
		runAtomicScheduleEdit(task, () -> {
			ManualScheduleText text = task.getManualScheduleText();
			applyDurationMutation(task, duration);
			endReplacedText(task, text, DURATION_FIELD_ID);
			if (project != null && project.getTasks().contains(task))
				ScheduleEdit.postProjectSnapshotEdit(project, before, beforeCalculationStates,
					ProjectTaskSnapshot.captureCalculationStates(project), TaskSheetScheduleWorkflow.class);
		});
	}

	private static void applyDurationMutation(NormalTask task, long duration) {
		if (task.isWbsParent()) {
			task.getSummaryEnvelope().setManualDuration(Duration.millis(duration));
			return;
		}
		task.setDuration(duration);
		task.durationPinnedByScheduleEdit = true;
		// A newly entered manual task has no real assignments.  Its raw duration
		// is updated by setDuration(), but the manual schedule can subsequently
		// retain its old zero-length interval.  Keep the task-table fields as one
		// atomic schedule edit: Duration changes Finish from the current Start.
		if (!hasAssignedWork(task) && task.isManuallyScheduled()) {
			WorkCalendar calendar = task.getEffectiveWorkCalendar();
			long start = task.getCurrentSchedule().getStart();
			if (start == 0L)
				start = task.getProject().getStart();
			start = calendar.adjustInsideCalendar(start, false);
			long normalizedDuration = Duration.millis(duration);
			// the finish is the end of the last working period, not the start of the next one
			task.setManualDates(start, normalizedDuration == 0L ? start : calendar.add(start, normalizedDuration, true));
			task.markAllDependentTasksAsNeedingRecalculation(true);
			task.assignParentActualDatesFromChildren();
			task.getProject().recalculate();
		} else {
			// setDuration updates the assigned task's own schedule, but it does not
			// necessarily invalidate linked successors. Recalculate the dependency
			// network so Finish changes propagate through automatic assignments.
			task.markAllDependentTasksAsNeedingRecalculation(true);
			task.getProject().recalculate();
		}
	}

	/** A task without assignments is as directly editable as one with only the unassigned placeholder. */
	private static boolean hasAssignedWork(NormalTask task) {
		return !task.getAssignments().isEmpty() && task.hasRealAssignments();
	}

	static void applyProjectStart(Project project, long start) {
		project.getSummaryEnvelope().setManualStart(project.getEffectiveWorkCalendar().adjustInsideCalendar(start, false));
	}

	static void applyProjectFinish(Project project, long finish) {
		project.getSummaryEnvelope().setManualFinish(DateTime.closestDate(finish));
	}

	static void applyProjectDuration(Project project, long duration) {
		project.getSummaryEnvelope().setManualDuration(Duration.millis(duration));
	}

	private static long calculateStartFromFinish(WorkCalendar calendar, long finish, long duration) {
		long start = calendar.add(finish, -duration, true);
		for (int i = 0; i < 5; i++) {
			long scheduledDuration = calendar.compare(finish, start, false);
			long difference = scheduledDuration - duration;
			if (difference == 0L)
				break;
			start += difference;
		}
		// the start is the first moment of working time, not the end of the previous working day
		return calendar.adjustInsideCalendar(start, false);
	}

	private static void updateStartConstraint(Task task, long start) {
		// Document-derived compatibility rule (Microsoft Project, "Start fields"): a typed Start on
		// an automatic task is Start No Earlier Than in a forward project and Start No Later Than in
		// a backward one.  The project start date does not choose the kind.
		// https://support.microsoft.com/en-us/project/start-fields
		task.setScheduleConstraint(task.getProject().isForward()
				? ConstraintType.Kind.SNET : ConstraintType.Kind.SNLT, start);
	}

	private static void updateFinishConstraint(Task task, long finish) {
		if (!task.isManuallyScheduled()) {
			task.setScheduleConstraint(task.getProject().isForward()
					? ConstraintType.Kind.FNET : ConstraintType.Kind.FNLT, finish);
			return;
		}
		long projectFinish = task.getProject().getEnd();
		task.setScheduleConstraint(projectFinish != 0L && projectFinish < finish
				? ConstraintType.Kind.FNET : ConstraintType.Kind.FNLT, finish);
	}

}

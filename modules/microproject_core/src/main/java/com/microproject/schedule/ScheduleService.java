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
package com.microproject.schedule;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import com.microproject.configuration.Configuration;
import com.microproject.association.Association;
import com.microproject.schedule.IntervalConsumer;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.Task;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectTaskSnapshot;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.TaskSplitInterval;
import com.microproject.undo.EditSupport;
import com.microproject.undo.TaskConstraintEdit;
import com.microproject.undo.ScheduleEdit;
import com.microproject.undo.SplitEdit;
import com.microproject.util.ClassUtils;
import com.microproject.util.DateTime;

/**
 * Singleton service for manipulating a schedule, such as by gantt chart modifications
 */
public class ScheduleService {
	private boolean consuming = false;

	private static ScheduleService instance = null;

	/**
	 * @return Returns the singleton instance.
	 */
	public static ScheduleService getInstance() {
		if (instance == null)
			instance = new ScheduleService();
		return instance;
	}
	
	
	/**
	 * Private constructor 
	 */
	ScheduleService() {
		super();
	}
	
	public long getCompleted(Schedule schedule) {
		// this is used for drawing completion on the gantt also. see GanttUI
		return schedule.getCompletedThrough();
	}
	
	public boolean setCompleted(Object eventSource, Schedule schedule, long completed,EditSupport undoableEditSupport) {
		if (isReadOnly(schedule))
			return false;
		// The Gantt progress handle can be dragged beyond either end of the bar.
		// A completion instant outside the planned interval produces negative or
		// greater-than-100% progress before the renderer has a chance to clamp it.
		// Keep the model valid at the service boundary used by every caller.
		completed = Math.max(schedule.getStart(), Math.min(completed, schedule.getEnd()));
		long oldCompleted = schedule.getCompletedThrough();
		if (completed == oldCompleted) {
			return false;
		}
		boolean recordUndo = undoableEditSupport != null && !EditSupport.isUndoEditSource(eventSource);
		Object beforeDetailBackup = recordUndo
			? schedule.backupDetail() : null;
		schedule.setCompletedThrough(completed);
		if (schedule.getCompletedThrough() == oldCompleted) {
			return false;
		}
		if (beforeDetailBackup != null) {
			Object afterDetailBackup = schedule.backupDetail();
			undoableEditSupport.postEdit(new ScheduleEdit(schedule, beforeDetailBackup, afterDetailBackup, eventSource));
		}
		return true;
	}

	public boolean setConstraint(Object eventSource, Task task, int constraintType, long constraintDate, EditSupport undoableEditSupport) {
		if (task == null || isReadOnly(task)) {
			return false;
		}

		int oldConstraintType = task.getConstraintType();
		long oldConstraintDate = task.getConstraintDate();
		if (oldConstraintType == constraintType && oldConstraintDate == constraintDate) {
			return false;
		}

		try {
			task.setScheduleConstraint(constraintType, constraintDate);
		} catch (RuntimeException | Error failure) {
			try {
				task.setScheduleConstraint(oldConstraintType, oldConstraintDate);
			} catch (RuntimeException | Error rollbackFailure) {
				failure.addSuppressed(rollbackFailure);
			}
			throw failure;
		}
		if (undoableEditSupport != null && !EditSupport.isUndoEditSource(eventSource)) {
			undoableEditSupport.postEdit(new TaskConstraintEdit(task, oldConstraintType, oldConstraintDate, constraintType, constraintDate, eventSource));
		}
		task.getDocument().getObjectEventManager().fireUpdateEvent(task, task,
			Configuration.getFieldFromId("Field.constraintType"));
		return true;
	}

	public boolean setConstraint(Object eventSource, Task task, ConstraintType.Kind constraintType, long constraintDate,
			EditSupport undoableEditSupport) {
		return setConstraint(eventSource, task, java.util.Objects.requireNonNull(constraintType, "constraintType").code(),
			constraintDate, undoableEditSupport);
	}
	
	public static boolean isReadOnly(Schedule schedule){
		return ClassUtils.isObjectReadOnly(schedule);
	}
	
	/**
	 * Set the start or the end of the schedule and fire field event which will cause the critical path to run.  The method
	 * checks to see which of the two - start or end, was modified and only updates the modified one
	 * @param eventSource - the object which is the event source, such as GanttModel
	 * @param schedule - the task or assignment
	 * @param start - start date millis
	 * @param end - end date millis	 * 
	 * @param oldStart is the prior start for the bar.  It will be used to identify what bar changed
	 */
	public boolean setInterval(Object eventSource, Schedule schedule, long start, long end, ScheduleInterval interval,EditSupport undoableEditSupport) {
		return setInterval(eventSource, schedule, start, end, interval, undoableEditSupport, null, null);
	}

	/** Applies a Gantt drag described by an explicit {@link IntervalDragRequest}. */
	public boolean setInterval(Object eventSource, Schedule schedule, long start, long end, ScheduleInterval interval,
			EditSupport undoableEditSupport, IntervalDragRequest request) {
		return setInterval(eventSource, schedule, start, end, interval, undoableEditSupport, null, request);
	}

	/** Applies a no-gesture edit using a detail snapshot captured before related constraint preparation. */
	public boolean setInterval(Object eventSource, Schedule schedule, long start, long end, ScheduleInterval interval,
			EditSupport undoableEditSupport, Object beforeEditDetailBackup) {
		return setInterval(eventSource, schedule, start, end, interval, undoableEditSupport, beforeEditDetailBackup, null);
	}

	/** Snapshot of all dates and calculation generations a dependency closure may change. */
	private record IntervalRollback(ProjectTaskSnapshot snapshot, Map<Task, Integer> calculationStates) {
		static IntervalRollback capture(Project project) {
			return new IntervalRollback(ProjectTaskSnapshot.captureWithScheduling(project),
				ProjectTaskSnapshot.captureCalculationStates(project));
		}
		void restore(Project project, Object source) {
			restore(project, source, () -> {});
		}
		void restore(Project project, Object source, Runnable restorePreparedDetail) {
			snapshot.restoreExact(project, source, restorePreparedDetail);
			if (!snapshot.includesSchedulingState()) calculationStates.forEach(Task::setCalculationStateCount);
		}
	}

	/**
	 * Applies an interval edit using a detail snapshot captured before any related
	 * constraint preparation. Gantt start drags may temporarily set a constraint
	 * before moving the interval; its undo must restore the state from before both
	 * mutations. A null {@code request} is an edit with no gesture (undo replay, direct
	 * model calls); the task then derives the operation from the dates.
	 */

	public boolean setInterval(Object eventSource, Schedule schedule, long start, long end, ScheduleInterval interval,
			EditSupport undoableEditSupport, Object beforeEditDetailBackup, IntervalDragRequest request) {
		if (isReadOnly(schedule))
			return false;
		Object detailBackup=beforeEditDetailBackup;
		start = DateTime.hourFloor(start);
		end = DateTime.hourFloor(end);
		if (interval.getStart() == start && interval.getEnd() == end) // if no move do nothing
			return false;
		if (detailBackup == null && undoableEditSupport != null && !EditSupport.isUndoEditSource(eventSource)) {
			detailBackup=schedule.backupDetail();
		}
		if (schedule instanceof NormalTask task) {
			Project project = task.getProject();
			final long targetStart = start;
			final long targetEnd = end;
			final Object editDetail = detailBackup;
			runAtomicIntervalEdit(project, schedule, eventSource, targetStart, targetEnd, interval, editDetail,
				undoableEditSupport, request, () -> {
					IntervalRollback rollback = IntervalRollback.capture(project);
					return () -> {
						rollback.restore(project, eventSource, () -> {
							// A supplied snapshot predates only the caller's constraint preparation.
							// Restore its authored details before, never after, the engine checkpoint.
							if (beforeEditDetailBackup != null)
								task.restoreDetail(eventSource, beforeEditDetailBackup, true);
						});
					};
				});
			return true;
		}
		if (schedule instanceof Assignment assignment && assignment.getTask() instanceof NormalTask task) {
			Project project = task.getProject();
			final long targetStart = start;
			final long targetEnd = end;
			final Object editDetail = detailBackup;
			runAtomicIntervalEdit(project, schedule, eventSource, targetStart, targetEnd, interval, editDetail,
				undoableEditSupport, null, () -> {
					IntervalRollback rollback = IntervalRollback.capture(project);
					boolean assignmentDirty = assignment.isDirty();
					return () -> {
						rollback.restore(project, eventSource, () -> {
							if (beforeEditDetailBackup != null) assignment.restoreDetail(beforeEditDetailBackup);
						});
						assignment.setDirty(assignmentDirty);
					};
				});
			return true;
		}
		applyInterval(schedule, eventSource, start, end, interval, request);
		//Undo
		if (detailBackup!=null){
			undoableEditSupport.postEdit(new ScheduleEdit(schedule,detailBackup,start,end,interval,false,eventSource));
		}
		return true;

	}

	void applyInterval(Schedule schedule, Object eventSource, long start, long end, ScheduleInterval interval) {
		schedule.moveInterval(eventSource, start, end, interval, false);
	}

	private void applyInterval(Schedule schedule, Object eventSource, long start, long end, ScheduleInterval interval,
			IntervalDragRequest request) {
		if (request != null && schedule instanceof NormalTask task) {
			if (request.movesWholeTask())
				task.moveIntervalPreservingDuration(eventSource, start, end, interval, false, request);
			else
				task.moveInterval(eventSource, start, end, interval, false, request);
		} else
			applyInterval(schedule, eventSource, start, end, interval);
	}

	private void runAtomicIntervalEdit(Project project, Schedule schedule, Object eventSource, long start, long end,
			ScheduleInterval interval, Object editDetail, EditSupport undoableEditSupport, IntervalDragRequest request,
			Supplier<Runnable> rollbackFactory) {
		project.runAtomicModelCommand(markApplied -> {
			Runnable rollback = rollbackFactory.get();
			try {
				markApplied.run();
				long previousStart = schedule.getStart();
				applyInterval(schedule, eventSource, start, end, interval, request);
				if (editDetail != null) {
					boolean restoreResolvedSource = schedule instanceof NormalTask task
						&& task.hasResolvedStartHistory(previousStart);
					undoableEditSupport.postEdit(new ScheduleEdit(schedule, editDetail, start, end, interval, false, eventSource,
						request, restoreResolvedSource));
				}
			} catch (RuntimeException | Error failure) {
				try { rollback.run(); }
				catch (RuntimeException | Error rollbackFailure) { failure.addSuppressed(rollbackFailure); }
				throw failure;
			}
			return null;
		}, ignored -> true, ignored -> null);
	}

	/**
	 * Split a task/assignment by adding a nonworking interval.  If there is actual work during the split,
	 * only the nonworking part will be moved.  Unlike other products, we don't let you move actuals.
	 * @param eventSource- the object which is the event source, such as GanttModel
	 * @param schedule - the task or assignment
	 * @param from - beginning of nonwork interval
	 * @param to - end of nonwork interval
	 */
	public boolean split(Object eventSource, Schedule schedule, long from, long to,EditSupport undoableEditSupport) {
		return split(eventSource, schedule, from, to, undoableEditSupport, false);
	}

	public boolean splitForLeveling(Object eventSource, Schedule schedule, long from, long to) {
		return split(eventSource, schedule, from, to, null, true);
	}

	private boolean split(Object eventSource, Schedule schedule, long from, long to,
		EditSupport undoableEditSupport, boolean levelingGenerated) {
		if (isReadOnly(schedule))
			return false;
		boolean recordUndo = undoableEditSupport != null && !EditSupport.isUndoEditSource(eventSource);
		Object detailBackup = schedule instanceof NormalTask || schedule instanceof Assignment
			|| recordUndo ? schedule.backupDetail() : null;
		List<String> intervalsBefore = splitIntervalState(schedule);
		long roundedFrom = DateTime.hourFloor(from);
		long roundedTo = DateTime.hourFloor(to);
		if (!levelingGenerated && schedule instanceof NormalTask task) {
			Project project = task.getProject();
			return project.runAtomicModelCommand(markApplied -> {
				IntervalRollback rollback = IntervalRollback.capture(project);
				try {
					markApplied.run();
					task.split(eventSource, roundedFrom, roundedTo);
					boolean changed = didSplitChangeSchedule(task, detailBackup, intervalsBefore);
					if (!changed && detailBackup != null)
						// No visible or authored split changed; restoring the detail must not
						// run a new scheduling pass or manufacture a committed observer event.
						task.restoreDetail(eventSource, detailBackup, true);
					if (changed && recordUndo)
						undoableEditSupport.postEdit(new SplitEdit(task, detailBackup, from, to, eventSource,
							task.hasResolvedSplitHistory()));
					return changed;
				} catch (RuntimeException | Error failure) {
					try {
						rollback.restore(project, eventSource);
					} catch (RuntimeException | Error rollbackFailure) {
						failure.addSuppressed(rollbackFailure);
					}
					throw failure;
				}
			}, Boolean.TRUE::equals, ignored -> Boolean.TRUE);
		}
		if (!levelingGenerated && schedule instanceof Assignment assignment
				&& assignment.getTask() instanceof NormalTask task) {
			Project project = task.getProject();
			Object taskDetailBackup = task.backupDetail();
			return project.runAtomicModelCommand(markApplied -> {
				IntervalRollback rollback = IntervalRollback.capture(project);
				boolean assignmentDirty = assignment.isDirty();
				try {
					markApplied.run();
					applyOrdinarySplit(assignment, eventSource, roundedFrom, roundedTo);
					boolean changed = didSplitChangeSchedule(assignment, detailBackup, intervalsBefore);
					if (!changed && detailBackup != null) {
						assignment.restoreDetail(eventSource, detailBackup, false);
						task.restoreDetail(eventSource, taskDetailBackup, false);
					}
					if (changed && recordUndo)
						undoableEditSupport.postEdit(new SplitEdit(assignment, detailBackup, from, to, eventSource));
					return changed;
				} catch (RuntimeException | Error failure) {
					try {
						rollback.restore(project, eventSource);
						assignment.setDirty(assignmentDirty);
					} catch (RuntimeException | Error rollbackFailure) {
						failure.addSuppressed(rollbackFailure);
					}
					throw failure;
				}
			}, Boolean.TRUE::equals, ignored -> Boolean.TRUE);
		}
		if (levelingGenerated && schedule instanceof NormalTask normalTask)
			normalTask.splitForLeveling(eventSource, roundedFrom, roundedTo);
		else if (levelingGenerated && schedule instanceof Assignment assignment)
			assignment.splitForLeveling(eventSource, roundedFrom, roundedTo);
		else
			schedule.split(eventSource, roundedFrom, roundedTo);
		boolean changed = didSplitChangeSchedule(schedule, detailBackup, intervalsBefore);
		if (!changed && detailBackup != null) {
			schedule.restoreDetail(eventSource, detailBackup, false);
		}
		if (changed && recordUndo) {
			undoableEditSupport.postEdit(new SplitEdit(schedule,detailBackup,from,to,eventSource));
		}
		return changed;
	}

	void applyOrdinarySplit(Schedule schedule, Object eventSource, long from, long to) {
		schedule.split(eventSource, from, to);
	}

	private boolean didSplitChangeSchedule(Schedule schedule, Object detailBackup, List<String> intervalsBefore) {
		if (!(schedule instanceof Project) || !(detailBackup instanceof Project.ProjectBackup)) {
			return !intervalsBefore.equals(splitIntervalState(schedule));
		}
		Project project = (Project) schedule;
		Project.ProjectBackup backup = (Project.ProjectBackup) detailBackup;
		return project.getStart() != backup.getStart() || project.getEnd() != backup.getEnd();
	}

	private List<String> splitIntervalState(Schedule schedule) {
		List<String> state = new ArrayList<>();
		appendSplitIntervals(state, "schedule", schedule);
		if (schedule instanceof Assignment assignment && assignment.getLevelingSplitState() != null) {
			for (com.microproject.model.task.TaskSplitInterval interval : assignment.getLevelingSplitState().generatedGaps())
				state.add("leveling:" + interval.startOffset() + ":" + interval.endOffset());
		}
		if (schedule instanceof NormalTask task) {
			for (TaskSplitInterval interval : task.getManualTaskSplitIntervals())
				state.add("manual:" + interval.startOffset() + ":" + interval.endOffset());
			for (TaskSplitInterval interval : task.getLevelingTaskSplitIntervals())
				state.add("leveling:" + interval.startOffset() + ":" + interval.endOffset());
			int index = 0;
			for (Association association : task.getAssignments()) {
				appendSplitIntervals(state, "assignment-" + index++, (Assignment) association);
			}
		}
		return List.copyOf(state);
	}

	private void appendSplitIntervals(List<String> state, String owner, Schedule schedule) {
		int previousSize = state.size();
		schedule.consumeIntervals(interval -> state.add(owner + ":" + interval.getStart() + ":" + interval.getEnd()));
		if (state.size() == previousSize)
			state.add(owner + ":<no-intervals>");
	}
	
	/**
	 * Calls back the consumer for each interval in the schedule.  Currently in only treats splits due to
	 * stop/resume. In the future it will also call back for splits in the work contour itself
	 * @param schedule
	 * @param consumer
	 */
	public void consumeIntervals(Schedule schedule, IntervalConsumer consumer) {
		if (consuming)
			return;
		consuming = true;
		try {
			schedule.consumeIntervals(consumer);
		} finally {
			consuming = false;
		}
	}
}

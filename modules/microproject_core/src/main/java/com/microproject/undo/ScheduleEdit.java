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
package com.microproject.undo;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;

import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectTaskSnapshot;
import com.microproject.model.task.Task;
import com.microproject.schedule.IntervalDragRequest;
import com.microproject.schedule.Schedule;
import com.microproject.schedule.ScheduleInterval;
import com.microproject.schedule.ScheduleService;

/**
 *
 */
public class ScheduleEdit extends AbstractUndoableEdit{
	private static final long serialVersionUID = -251395343673336047L;

	protected Schedule schedule;
	protected ScheduleInterval interval;
	protected long start,end;
	protected boolean isChild;
	protected Object source,detailBackup,afterDetailBackup;
	/** The gesture the edit came from; replayed on redo so that a segment of a split task is not guessed from dates. */
	private IntervalDragRequest request;
	private boolean restoreResolvedSource;
	
	/**
	 * @param interval
	 * @param oldInterval
	 * @param source
	 */
	public ScheduleEdit(Schedule schedule, Object detailBackup,long start,long end, ScheduleInterval interval, boolean isChild,
			Object source) {
		super();
		this.schedule=schedule;
		this.start=start;
		this.end=end;
		this.interval = interval;
		this.isChild=isChild;
		this.source = source;
		this.detailBackup=detailBackup;
	}

	/** An interval edit that remembers the drag request it was applied with. */
	public ScheduleEdit(Schedule schedule, Object detailBackup,long start,long end, ScheduleInterval interval, boolean isChild,
			Object source, IntervalDragRequest request) {
		this(schedule, detailBackup, start, end, interval, isChild, source, request, false);
	}

	public ScheduleEdit(Schedule schedule, Object detailBackup,long start,long end, ScheduleInterval interval, boolean isChild,
			Object source, IntervalDragRequest request, boolean restoreResolvedSource) {
		this(schedule, detailBackup, start, end, interval, isChild, source);
		this.request = request;
		this.restoreResolvedSource = restoreResolvedSource;
	}

	/** Creates one schedule edit from exact before and after detail snapshots. */
	public ScheduleEdit(Schedule schedule, Object beforeDetailBackup, Object afterDetailBackup, Object source) {
		super();
		this.schedule = schedule;
		this.detailBackup = beforeDetailBackup;
		this.afterDetailBackup = afterDetailBackup;
		this.source = source;
	}

	/** Posts an already applied schedule change. The name is looked up when the history reads it. */
	public static void postChange(EditSupport editSupport, Supplier<String> presentationName,
			Runnable undoAction, Runnable redoAction) {
		editSupport.postEdit(new AbstractUndoableEdit() {
			private static final long serialVersionUID = 1L;

			@Override
			public String getPresentationName() {
				return presentationName.get();
			}

			@Override
			public void undo() {
				super.undo();
				undoAction.run();
			}

			@Override
			public void redo() {
				super.redo();
				redoAction.run();
			}
		});
	}

	/** Posts one project-wide task-state edit through the normal compound/suppression path. */
	public static void postProjectSnapshotEdit(Project project, ProjectTaskSnapshot before,
			Map<Task, Integer> beforeCalculationStates, Map<Task, Integer> afterCalculationStates, Object source) {
		postProjectSnapshotEdit(project, before, beforeCalculationStates, afterCalculationStates, source, false, null);
	}

	/** Posts a project snapshot edit whose undo/redo must restore exact calculated states. */
	public static void postExactProjectSnapshotEdit(Project project, ProjectTaskSnapshot before,
			Map<Task, Integer> beforeCalculationStates, Map<Task, Integer> afterCalculationStates, Object source) {
		postProjectSnapshotEdit(project, before, beforeCalculationStates, afterCalculationStates, source, true, null);
	}

	/** As above, for an edit of the given tasks: Undo and Redo take their shared-edit locks (#2450). */
	public static void postExactProjectSnapshotEdit(Project project, ProjectTaskSnapshot before,
			Map<Task, Integer> beforeCalculationStates, Map<Task, Integer> afterCalculationStates, Object source,
			java.util.Collection<?> targets) {
		postProjectSnapshotEdit(project, before, beforeCalculationStates, afterCalculationStates, source, true, targets);
	}

	/**
	 * Task entries that also change progress, each assignment and the dates that follow (#3357). Writing the old
	 * value back cannot restore those. Start, finish, duration and percent complete have edits of their own.
	 */
	private static final java.util.Set<String> DERIVING_FIELD_IDS = java.util.Set.of("Field.actualFinish",
		"Field.actualWork", "Field.work", "Field.remainingWork", "Field.percentWorkComplete");

	public static boolean needsTaskSnapshot(String fieldId) {
		return fieldId != null && DERIVING_FIELD_IDS.contains(fieldId); // Set.of refuses null
	}

	/** The same for the dates of an assignment: they are offsets in the task and not values of their own (#4118). */
	private static final java.util.Set<String> DERIVING_ASSIGNMENT_FIELD_IDS = java.util.Set.of("Field.start",
		"Field.actualStart", "Field.actualFinish");

	public static boolean needsAssignmentSnapshot(String fieldId) {
		return fieldId != null && DERIVING_ASSIGNMENT_FIELD_IDS.contains(fieldId);
	}

	/** Captures the tasks of an entry that needs a snapshot, before it is made. */
	public static TaskEntry beginTaskEntry(Project project, java.util.Collection<? extends Task> tasks) {
		return new TaskEntry(ProjectTaskSnapshot.captureTasks(project, tasks), generations(tasks), List.copyOf(tasks));
	}

	private static Map<Task, Integer> generations(java.util.Collection<? extends Task> tasks) {
		Map<Task, Integer> states = new java.util.IdentityHashMap<>();
		for (Task task : tasks) states.put(task, task.getCalculationStateCount());
		return states;
	}

	/** An entry in progress; {@link #post} records it as one Undo step once it has been accepted. */
	public record TaskEntry(ProjectTaskSnapshot before, Map<Task, Integer> calculationStates, List<Task> tasks) {
		public void post(Project project, Object source) {
			postProjectSnapshotEdit(project, before, calculationStates, generations(tasks), source, false, tasks);
		}

		/** The accepted entry as an edit for a history step that has an owner of its own. */
		public javax.swing.undo.UndoableEdit toEdit(Project project, Object source) {
			return new ProjectTaskSnapshotEdit(project, before, calculationStates, generations(tasks), source, false, tasks);
		}
	}

	/** Posts one exact authored progress edit instead of replaying an old fraction. */
	public static void postAuthoredProgressEdit(Project project, com.microproject.model.task.ReversibleModelChange change) {
		postAuthoredProgressEdit(project, change, null);
	}

	/** As above, for a progress edit of the given tasks: Undo and Redo take their shared-edit locks (#2450). */
	public static void postAuthoredProgressEdit(Project project, com.microproject.model.task.ReversibleModelChange change,
			java.util.Collection<?> targets) {
		postAuthoredProgressEdit(project, change, targets, null);
	}

	/** A typed progress step can supply its field's localized presentation name. */
	public static void postAuthoredProgressEdit(Project project, com.microproject.model.task.ReversibleModelChange change,
			java.util.Collection<?> targets, Supplier<String> presentationName) {
		DataFactoryUndoController controller = project.getUndoController();
		if (!change.hasChanged() || controller == null || controller.getEditSupport() == null) return;
		controller.getEditSupport().postEdit(new TargetedEdit(targets) {
			@Override public String getPresentationName() {
				return presentationName == null ? super.getPresentationName() : presentationName.get();
			}
			@Override public void undo() throws CannotUndoException {
				super.undo();
				change.undo();
			}
			@Override public void redo() throws CannotRedoException {
				super.redo();
				change.redo();
			}
		});
	}

	private static void postProjectSnapshotEdit(Project project, ProjectTaskSnapshot before,
			Map<Task, Integer> beforeCalculationStates, Map<Task, Integer> afterCalculationStates, Object source,
			boolean exactRestore, java.util.Collection<?> targets) {
		DataFactoryUndoController undoController = project.getUndoController();
		EditSupport editSupport = undoController == null ? null : undoController.getEditSupport();
		if (editSupport != null) {
			editSupport.postEdit(new ProjectTaskSnapshotEdit(project, before,
				beforeCalculationStates, afterCalculationStates, source, exactRestore, targets));
		}
	}

	/** An edit that names the tasks it writes, or none (unknown) when built without them. */
	private abstract static class TargetedEdit extends AbstractUndoableEdit implements UndoEditTargets.Targeted {
		private static final long serialVersionUID = 1L;
		private final transient java.util.Collection<?> targets;

		TargetedEdit(java.util.Collection<?> targets) {
			this.targets = targets == null ? null : java.util.List.copyOf(targets);
		}

		@Override
		public java.util.Collection<?> editTargets() {
			return targets;
		}
	}

	private static final class ProjectTaskSnapshotEdit extends TargetedEdit {
		private static final long serialVersionUID = -421733110395251983L;

		private final Project project;
		private final ProjectTaskSnapshot before;
		private final Map<Task, Integer> beforeCalculationStates;
		private final ProjectTaskSnapshot after;
		private final Map<Task, Integer> afterCalculationStates;
		private final Object source;
		private final boolean exactRestore;

		private ProjectTaskSnapshotEdit(Project project, ProjectTaskSnapshot before,
				Map<Task, Integer> beforeCalculationStates, Map<Task, Integer> afterCalculationStates, Object source,
				boolean exactRestore, java.util.Collection<?> targets) {
			super(targets);
			this.project = project;
			this.before = before;
			this.beforeCalculationStates = beforeCalculationStates;
			this.after = before.captureAgain();
			this.afterCalculationStates = afterCalculationStates;
			this.source = source;
			this.exactRestore = exactRestore;
		}

		@Override public void undo() throws CannotUndoException {
			super.undo();
			restore(before, beforeCalculationStates);
		}

		@Override public void redo() throws CannotRedoException {
			super.redo();
			restore(after, afterCalculationStates);
		}

		private void restore(ProjectTaskSnapshot snapshot, Map<Task, Integer> calculationStates) {
			if (exactRestore)
				snapshot.restoreExact(project, source);
			else
				snapshot.restore(project, source);
			calculationStates.forEach(Task::setCalculationStateCount);
		}
	}

	public boolean canRedo() {
		return super.canRedo();
	}
	public boolean canUndo() {
		return super.canUndo();
	}
	public String getPresentationName() {
		return UndoEditPresentationName.forSchedule("Schedule", schedule);
	}
	public void redo() throws CannotRedoException {
		super.redo();
		if (afterDetailBackup != null) {
			schedule.restoreDetail(this, afterDetailBackup, false);
		} else {
			ScheduleService.getInstance().setInterval(this, schedule, start, end, interval, null, request);
		}
	}
	public void undo() throws CannotUndoException {
		super.undo();
		if (restoreResolvedSource && schedule instanceof NormalTask task)
			task.restoreResolvedIntervalDetail(this, detailBackup);
		else
			schedule.restoreDetail(this,detailBackup,false);
		
	}
}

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
package com.microproject.model.resource;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.microproject.schedule.ConstraintType;
import com.microproject.datatype.Duration;
import com.microproject.options.CalendarOption;
import com.microproject.model.availability.Availability;
import com.microproject.model.availability.DatedResourceCapacity;
import com.microproject.interval.ValueObjectForInterval;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.HasTimeDistributedData;
import com.microproject.model.assignment.contour.AbstractContourBucket;
import com.microproject.model.assignment.contour.ContourBucketIntervalGenerator;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.TaskSplitInterval;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.model.calendar.CalendarRules;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.task.ProjectTaskSnapshot;
import com.microproject.schedule.ScheduleService;
import com.microproject.i18n.Messages;
import com.microproject.transaction.ModelTransaction;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.undo.EditSupport;
import com.microproject.undo.ScheduleEdit;
import static com.microproject.util.IdentityCollections.addIdentity;

/**
 * Deterministic resource-leveling engine. It delays lower-ranked, unstarted
 * tasks until concurrent assignment units fit the resource's capacity. The
 * result is a previewable plan; no model state changes until {@link Plan#apply()}.
 */
public final class ResourceLevelingService {
	public static final class StalePreviewException extends IllegalStateException {
		private static final long serialVersionUID = 1L;

		private StalePreviewException(String message) {
			super(message);
		}
	}

	private static final int MAX_PREVIEW_PERIODS = 100_000;
	private final boolean reuseRejectedPeriods;
	private int examinedPeriods;

	public ResourceLevelingService() {
		this(true);
	}

	/** Tests compare both settings to show that reusing rejected periods never changes a plan. */
	ResourceLevelingService(boolean reuseRejectedPeriods) {
		this.reuseRejectedPeriods = reuseRejectedPeriods;
	}

	/** Start positions this instance has tried for an assignment; tests compare them instead of elapsed time. */
	int examinedPeriods() {
		return examinedPeriods;
	}

	public enum Order {
		ID_ONLY,
		STANDARD,
		PRIORITY_STANDARD
	}

	/**
	 * Period used to compare task assignment work with calendar-backed resource
	 * availability. Microsoft lists all five bases; its support pages conflict on
	 * the default, so the product currently defaults to Day.
	 */
	public enum Sensitivity {
		MINUTE,
		HOUR,
		DAY,
		WEEK,
		MONTH
	}

	public record Options(Order order, boolean onlyWithinAvailableSlack, boolean allowTaskSplits,
		long rangeStart, long rangeEnd, boolean includeProposedResources, Sensitivity sensitivity,
		boolean levelAssignments, boolean levelManuallyScheduledTasks) {
		public Options(Order order, boolean onlyWithinAvailableSlack, long rangeStart, long rangeEnd) {
			this(order, onlyWithinAvailableSlack, true, rangeStart, rangeEnd, false, Sensitivity.DAY, true, false);
		}
		public Options(Order order, boolean onlyWithinAvailableSlack, boolean allowTaskSplits,
			long rangeStart, long rangeEnd) {
			this(order, onlyWithinAvailableSlack, allowTaskSplits, rangeStart, rangeEnd, false, Sensitivity.DAY, true, false);
		}
		public Options(Order order, boolean onlyWithinAvailableSlack, boolean allowTaskSplits,
			long rangeStart, long rangeEnd, boolean includeProposedResources) {
			this(order, onlyWithinAvailableSlack, allowTaskSplits, rangeStart, rangeEnd,
				includeProposedResources, Sensitivity.DAY, true, false);
		}
		public Options(Order order, boolean onlyWithinAvailableSlack, boolean allowTaskSplits,
			long rangeStart, long rangeEnd, boolean includeProposedResources, Sensitivity sensitivity) {
			this(order, onlyWithinAvailableSlack, allowTaskSplits, rangeStart, rangeEnd,
				includeProposedResources, sensitivity, true, false);
		}
		public Options {
			Objects.requireNonNull(order, "order");
			Objects.requireNonNull(sensitivity, "sensitivity");
			if (rangeStart > rangeEnd) {
				throw new IllegalArgumentException("rangeStart must not be after rangeEnd");
			}
		}

		public static Options defaults() {
			return new Options(Order.STANDARD, false, true, Long.MIN_VALUE, Long.MAX_VALUE, false);
		}
	}

	public record Change(Task task, long oldDelay, long newDelay, long oldStart, long projectedStart,
		String limitingResource) {
		public long addedDelayMillis() {
			return Duration.millis(newDelay) - Duration.millis(oldDelay);
		}
	}

	/** Why leveling leaves a conflict unresolved; the UI owns the wording. */
	public enum ConflictReason {
		PREVIEW_BOUND_EXCEEDED,
		NO_LATER_CAPACITY,
		UNKNOWN_REMAINING_DISTRIBUTION,
		INSUFFICIENT_SLACK,
		STILL_OVERALLOCATED,
		PRIORITY_1000,
		IN_PROGRESS,
		/** The dates come from a constraint that leveling must keep; see {@link #constraintPreventsLeveling}. */
		FIXED_BY_CONSTRAINT,
		/** A manually scheduled task while the option to level those is off. */
		MANUALLY_SCHEDULED
	}

	public record Conflict(Resource resource, Task task, ConflictReason reason) {
	}
	public record Split(Task task, long from, long to, String limitingResource) { }
	public record AssignmentSplit(Assignment assignment, long from, long to, String limitingResource) { }
	public record AssignmentChange(Assignment assignment, long oldDelay, long newDelay) { }
	/** A user-entered assignment delay that clear keeps at the same absolute start. */
	private record ManualDelayChange(Assignment assignment, long oldDelay, long newDelay) { }

	public static final class Plan {
		private final List<Change> changes;
		private final List<Conflict> unresolved;
		private final List<Split> splits;
		private final List<AssignmentSplit> assignmentSplits;
		private final List<AssignmentChange> assignmentChanges;
		private final List<NormalTask> clearGeneratedSplits;
		private final List<Assignment> clearGeneratedAssignmentSplits;
		private final Map<Task, Object> detailBackups;
		private final Map<Task, ManualDates> manualDateChanges = new IdentityHashMap<>();
		private record ManualDates(long oldStart, long oldFinish, long newStart, long newFinish,
			Task.LevelingManualDateState oldState, Task.LevelingManualDateState newState, boolean changeDates) { }
		private final Map<Assignment, Object> assignmentDetailBackups;
		private final List<ManualDelayChange> manualDelayChanges = new ArrayList<>();
		private final PlanSourceState sourceState;
		private final ReplayState replay;
		private final Object eventSourceToken = new Object();

		private Plan(List<Change> changes, List<Conflict> unresolved, List<Split> splits) {
			this(changes, unresolved, splits, List.of(), List.of(), List.of(), List.of(), null);
		}

		private Plan(List<Change> changes, List<Conflict> unresolved, List<Split> splits,
			List<NormalTask> clearGeneratedSplits) {
			this(changes, unresolved, splits, List.of(), List.of(), clearGeneratedSplits, List.of(), null);
		}

		private Plan(List<Change> changes, List<Conflict> unresolved, List<Split> splits,
			List<AssignmentChange> assignmentChanges, List<NormalTask> clearGeneratedSplits) {
			this(changes, unresolved, splits, List.of(), assignmentChanges, clearGeneratedSplits, List.of(), null);
		}

		private Plan(List<Change> changes, List<Conflict> unresolved, List<Split> splits,
			List<AssignmentSplit> assignmentSplits, List<AssignmentChange> assignmentChanges,
			List<NormalTask> clearGeneratedSplits, List<Assignment> clearGeneratedAssignmentSplits,
			PlanSourceState sourceState) {
			this.changes = List.copyOf(changes);
			this.unresolved = List.copyOf(unresolved);
			this.splits = List.copyOf(splits);
			this.assignmentSplits = List.copyOf(assignmentSplits);
			this.assignmentChanges = List.copyOf(assignmentChanges);
			this.clearGeneratedSplits = List.copyOf(clearGeneratedSplits);
			this.clearGeneratedAssignmentSplits = List.copyOf(clearGeneratedAssignmentSplits);
			this.detailBackups = new IdentityHashMap<>(splits.size() + clearGeneratedSplits.size()
				+ assignmentChanges.size() + assignmentSplits.size() + clearGeneratedAssignmentSplits.size());
			this.assignmentDetailBackups = new IdentityHashMap<>(assignmentSplits.size() + clearGeneratedAssignmentSplits.size());
			this.sourceState = sourceState;
			for (Change change : changes) {
				Task task = change.task();
				Task.LevelingManualDateState oldState = task.getLevelingManualDateState();
				if (change.oldDelay() != change.newDelay()
					|| (change.newDelay() == 0L && oldState != null)) {
					long oldStart = task.getManualStart();
					long oldFinish = task.getManualFinish();
					if (change.newDelay() == 0L) {
						boolean restoreDates = task.isManuallyScheduled() && oldState != null && oldStart == oldState.generatedStart()
							&& oldFinish == oldState.generatedFinish();
						manualDateChanges.put(task, new ManualDates(oldStart, oldFinish,
							restoreDates ? oldState.originalStart() : oldStart,
							restoreDates ? oldState.originalFinish() : oldFinish, oldState, null, restoreDates));
					} else if (task.isManuallyScheduled()) {
						long shift = Math.subtractExact(change.projectedStart(), change.oldStart());
						boolean continuing = oldState != null && oldStart == oldState.generatedStart()
							&& oldFinish == oldState.generatedFinish();
						long originalStart = continuing ? oldState.originalStart() : oldStart;
						long originalFinish = continuing ? oldState.originalFinish() : oldFinish;
						long generatedStart = Math.addExact(oldStart, shift);
						long generatedFinish = Math.addExact(oldFinish, shift);
						Task.LevelingManualDateState newState = shift == 0L || oldStart <= 0L || oldFinish < oldStart ? oldState
							: new Task.LevelingManualDateState(originalStart, originalFinish, generatedStart, generatedFinish);
						manualDateChanges.put(task, new ManualDates(oldStart, oldFinish, generatedStart,
							generatedFinish, oldState, newState, newState != oldState && oldStart > 0L && oldFinish >= oldStart));
					} else if (oldState != null) {
						manualDateChanges.put(task, new ManualDates(oldStart, oldFinish, oldStart, oldFinish,
							oldState, null, false));
					}
				}
			}
			this.replay = new ReplayState(this);
		}

		public List<Change> changes() {
			return changes;
		}

		public List<Conflict> unresolved() {
			return unresolved;
		}
		/** Every task the plan moves or splits, directly or through an assignment, without repeats. */
		public List<Task> affectedTasks() {
			Set<Task> tasks = new LinkedHashSet<>();
			changes.forEach(change -> tasks.add(change.task()));
			splits.forEach(split -> tasks.add(split.task()));
			assignmentChanges.forEach(change -> tasks.add(change.assignment().getTask()));
			assignmentSplits.forEach(split -> tasks.add(split.assignment().getTask()));
			return List.copyOf(tasks);
		}
		public List<Split> splits() { return splits; }
		public List<AssignmentSplit> assignmentSplits() { return assignmentSplits; }
		public List<AssignmentChange> assignmentChanges() { return assignmentChanges; }
		public boolean hasChanges() { return hasMutations(); }

		public boolean isComplete() {
			return unresolved.isEmpty();
		}

		/** Revalidates preview inputs without mutating the model. */
		public void assertCurrent() {
			ProjectMutationState.coordinated(() -> {
				if (sourceState != null) sourceState.assertUnchanged();
			});
		}

		public void apply() {
			apply(null);
		}

		public void apply(EditSupport editSupport) {
			apply(editSupport, null);
		}

		/** Completes related document state after a successful change, before schedule listeners see it. */
		public void apply(EditSupport editSupport, Runnable beforePublication) {
			ProjectMutationState.coordinated(() -> applyAtomicallyCoordinated(
				editSupport, List.of(), null, null, beforePublication));
		}

		private void applyAtomically(EditSupport editSupport, Collection<? extends Task> requiredTasks,
			Runnable validationCheck, Runnable invariantCheck) {
			ProjectMutationState.coordinated(() -> applyAtomicallyCoordinated(
				editSupport, requiredTasks, validationCheck, invariantCheck, null));
		}

		private void applyAtomicallyCoordinated(EditSupport editSupport, Collection<? extends Task> requiredTasks,
			Runnable validationCheck, Runnable invariantCheck, Runnable beforePublication) {
			List<Project> projects = affectedProjects(requiredTasks);
			if (!hasMutations()) {
				if (sourceState != null) sourceState.assertUnchanged();
				if (validationCheck != null) validationCheck.run();
				return;
			}
			if (projects.isEmpty()) throw new IllegalStateException("Leveling plan has no owning project");
			List<ProjectMutationState.Scope> scopes = new ArrayList<>(projects.size());
			List<Project> openedScopes = new ArrayList<>(projects.size());
			List<Project> openedBatches = new ArrayList<>(projects.size());
			List<Project.PendingEventBatch> pendingBatches = new ArrayList<>(projects.size());
			Map<Task, Object> originalBackups = new IdentityHashMap<>(detailBackups);
			Map<Assignment, Object> originalAssignmentBackups = new IdentityHashMap<>(assignmentDetailBackups);
			try {
				for (Project project : projects) {
					scopes.add(project.getMutationState().begin());
					openedScopes.add(project);
					project.beginEventBatch();
					openedBatches.add(project);
				}
				ModelTransaction.execute(new ModelTransaction.Steps<Map<Project, ProjectTaskSnapshot>, Boolean>() {
					@Override public void validate() {
						if (sourceState != null) sourceState.assertUnchanged();
						if (validationCheck != null) validationCheck.run();
						for (Task task : mutatedTasks(requiredTasks)) {
							if (task.getOwningProject() == null || task.isReadOnly())
								throw new IllegalStateException("A leveling task is no longer editable");
						}
					}
					@Override public void authorize() {
						for (Project project : projects)
							if (project.isReadOnly()) throw new IllegalStateException("Cannot level a read-only project");
					}
					@Override public Map<Project, ProjectTaskSnapshot> capture() {
						Map<Project, ProjectTaskSnapshot> snapshots = new IdentityHashMap<>();
						for (Project project : projects) snapshots.put(project, ProjectTaskSnapshot.capture(project));
						return snapshots;
					}
					@Override public ModelTransaction.Mutation<Boolean> apply() {
						applyChanges(true);
						return ModelTransaction.Mutation.changed(Boolean.TRUE);
					}
					@Override public void schedule() { }
					@Override public void checkInvariants() {
						if (invariantCheck != null) invariantCheck.run();
					}
					@Override public void restore(Map<Project, ProjectTaskSnapshot> snapshots) {
						for (Project project : projects) {
							ProjectTaskSnapshot snapshot = snapshots.get(project);
							if (snapshot != null) snapshot.restore(project, Plan.this);
						}
						for (Map.Entry<Assignment, Object> backup : assignmentDetailBackups.entrySet())
							backup.getKey().restoreDetail(backup.getValue());
						for (Project project : projects) project.recalculate();
						detailBackups.clear();
						detailBackups.putAll(originalBackups);
						assignmentDetailBackups.clear();
						assignmentDetailBackups.putAll(originalAssignmentBackups);
					}
					@Override public void commit(Boolean changed) {
						for (int index = projects.size() - 1; index >= 0; index--) {
							Project project = projects.get(index);
							Project.PendingEventBatch pending = project.commitEventBatch(scopes.get(index), changed);
							openedBatches.removeIf(opened -> opened == project);
							openedScopes.removeIf(opened -> opened == project);
							pendingBatches.add(pending);
						}
					}
				}, Project.modelRestoreBoundary(projects));
				// The one edit belongs to the history that was asked for. The batches are in reverse project
				// order, and the group of another project's history would keep the edit out of this one.
				Project.PendingEventBatch undoBatch = null;
				if (editSupport != null) {
					for (int index = 0; index < projects.size(); index++) {
						var controller = projects.get(index).getUndoController();
						if (controller != null && controller.getEditSupport() == editSupport)
							undoBatch = pendingBatches.get(projects.size() - index - 1);
					}
				}
				if (editSupport != null && undoBatch != null && undoBatch.undoGroup() != null) {
					try (EditSupport.Activation _ = editSupport.activatePublication(undoBatch.undoGroup())) {
						postUndoEdit(editSupport);
					}
				} else {
					postUndoEdit(editSupport);
				}
				if (beforePublication != null) beforePublication.run();
				for (int index = 0; index < projects.size(); index++)
					projects.get(index).publishEventBatch(pendingBatches.get(projects.size() - index - 1));
			} catch (ModelTransaction.ModelTransactionException failure) {
				rollbackBatches(openedScopes, openedBatches, scopes, failure);
				if (failure.getCause() instanceof StalePreviewException stale) throw stale;
				throw new IllegalStateException("Apply leveling failed during " + failure.failedStage(), failure);
			} catch (RuntimeException | Error failure) {
				rollbackBatches(openedScopes, openedBatches, scopes, failure);
				throw failure;
			}
		}

		private List<Project> affectedProjects(Collection<? extends Task> requiredTasks) {
			// Projects compare by name: a list by identity keeps two of one name apart.
			List<Project> result = new ArrayList<>();
			for (Task task : mutatedTasks(requiredTasks)) {
				Project project = task.getOwningProject();
				if (project != null) addIdentity(result, project);
			}
			return List.copyOf(result);
		}

		private List<Task> mutatedTasks(Collection<? extends Task> requiredTasks) {
			List<Task> result = new ArrayList<>();
			if (requiredTasks != null) for (Task task : requiredTasks) addIdentity(result, task);
			for (Change change : changes) addIdentity(result, change.task());
			for (Split split : splits) addIdentity(result, split.task());
			for (NormalTask task : clearGeneratedSplits) addIdentity(result, task);
			for (AssignmentChange change : assignmentChanges) addIdentity(result, change.assignment().getTask());
			for (AssignmentSplit split : assignmentSplits) addIdentity(result, split.assignment().getTask());
			for (Assignment assignment : clearGeneratedAssignmentSplits) addIdentity(result, assignment.getTask());
			return List.copyOf(result);
		}

		private static void rollbackBatches(List<Project> openedScopes, List<Project> openedBatches,
			List<ProjectMutationState.Scope> scopes, Throwable failure) {
			for (int index = openedScopes.size() - 1; index >= 0; index--) {
				Project project = openedScopes.get(index);
				if (openedBatches.stream().anyMatch(opened -> opened == project)) {
					try { project.endEventBatch(false); }
					catch (Throwable closeFailure) { failure.addSuppressed(closeFailure); }
				}
				try { scopes.get(index).close(); }
				catch (Throwable closeFailure) { failure.addSuppressed(closeFailure); }
			}
		}

		private void postUndoEdit(EditSupport editSupport) {
			if (editSupport != null && hasMutations()) {
				ReplayState replayState = replay;
				ScheduleEdit.postChange(editSupport, () -> Messages.getString("ResourceLevelingService.PresentationName"),
					() -> replayState.applyChanges(false), () -> replayState.applyChanges(true));
			}
		}

		private void applyChanges(boolean forward) {
			replay.applyChanges(forward);
		}

		private boolean hasMutations() {
			return replay.hasMutations();
		}

		public void revert() {
			applyChanges(false);
		}

	}

	/** Undo payload without preview-only inputs, conflicts, or project revision snapshots. */
	private static final class ReplayState {
		private final List<Change> changes;
		private final List<Split> splits;
		private final List<AssignmentSplit> assignmentSplits;
		private final List<AssignmentChange> assignmentChanges;
		private final List<NormalTask> clearGeneratedSplits;
		private final List<Assignment> clearGeneratedAssignmentSplits;
		private final Map<Task, Object> detailBackups;
		private final Map<Task, Plan.ManualDates> manualDateChanges;
		private final Map<Assignment, Object> assignmentDetailBackups;
		private final List<ManualDelayChange> manualDelayChanges;
		private final Object eventSourceToken;

		private ReplayState(Plan plan) {
			this.changes = plan.changes;
			this.splits = plan.splits;
			this.assignmentSplits = plan.assignmentSplits;
			this.assignmentChanges = plan.assignmentChanges;
			this.clearGeneratedSplits = plan.clearGeneratedSplits;
			this.clearGeneratedAssignmentSplits = plan.clearGeneratedAssignmentSplits;
			this.detailBackups = plan.detailBackups;
			this.manualDateChanges = plan.manualDateChanges;
			this.assignmentDetailBackups = plan.assignmentDetailBackups;
			this.manualDelayChanges = plan.manualDelayChanges;
			this.eventSourceToken = plan.eventSourceToken;
		}

		private void applyChanges(boolean forward) {
			List<Project> projects = new ArrayList<>(2);
			if (forward) {
				for (Split split : splits) {
					detailBackups.computeIfAbsent(split.task(), Task::backupDetail);
					ScheduleService.getInstance().splitForLeveling(eventSourceToken, split.task(), split.from(), split.to());
					addIdentity(projects, split.task().getOwningProject());
				}
				for (NormalTask task : clearGeneratedSplits) {
					detailBackups.computeIfAbsent(task, Task::backupDetail);
					task.clearLevelingGeneratedSplits(eventSourceToken);
					addIdentity(projects, task.getOwningProject());
				}
				for (AssignmentSplit split : assignmentSplits) {
					assignmentDetailBackups.computeIfAbsent(split.assignment(), Assignment::backupDetail);
					if (!ScheduleService.getInstance().splitForLeveling(eventSourceToken, split.assignment(), split.from(), split.to()))
						throw new IllegalStateException("The planned assignment-level split could not be applied");
					addIdentity(projects, split.assignment().getTask().getOwningProject());
				}
				for (Assignment assignment : clearGeneratedAssignmentSplits) {
					assignmentDetailBackups.computeIfAbsent(assignment, Assignment::backupDetail);
					assignment.clearLevelingGeneratedSplits(eventSourceToken);
					addIdentity(projects, assignment.getTask().getOwningProject());
				}
			} else {
				for (Map.Entry<Task, Object> backup : detailBackups.entrySet()) {
					backup.getKey().restoreDetail(eventSourceToken, backup.getValue(), false);
					addIdentity(projects, backup.getKey().getOwningProject());
				}
				for (Map.Entry<Assignment, Object> backup : assignmentDetailBackups.entrySet()) {
					backup.getKey().restoreDetail(backup.getValue());
					addIdentity(projects, backup.getKey().getTask().getOwningProject());
				}
			}
			for (Change change : changes) {
				Task task = change.task();
				task.setLevelingDelay(forward ? change.newDelay() : change.oldDelay());
				Plan.ManualDates manualDates = manualDateChanges.get(task);
				if (manualDates != null) {
					if (manualDates.changeDates()) {
						task.setManualDates(forward ? manualDates.newStart() : manualDates.oldStart(),
							forward ? manualDates.newFinish() : manualDates.oldFinish());
					}
					task.setLevelingManualDateState(forward ? manualDates.newState() : manualDates.oldState());
				}
				task.setDirty(true);
				addIdentity(projects, task.getOwningProject());
			}
			for (AssignmentChange change : assignmentChanges) {
				change.assignment().setLevelingDelay(forward ? change.newDelay() : change.oldDelay());
				Task task = change.assignment().getTask();
				task.setDirty(true);
				addIdentity(projects, task.getOwningProject());
			}
			for (ManualDelayChange change : manualDelayChanges) {
				change.assignment().setDelay(forward ? change.newDelay() : change.oldDelay());
				Task task = change.assignment().getTask();
				task.setDirty(true);
				addIdentity(projects, task.getOwningProject());
			}
			for (Project project : projects) {
				project.recalculate();
				project.setGroupDirty(true);
			}
		}

		private boolean hasMutations() {
			return !changes.isEmpty() || !assignmentChanges.isEmpty() || !manualDelayChanges.isEmpty() || !splits.isEmpty()
				|| !assignmentSplits.isEmpty() || !clearGeneratedSplits.isEmpty()
				|| !clearGeneratedAssignmentSplits.isEmpty();
		}

	}

	/** Captures the mutable scheduling inputs used by a preview so Apply cannot commit a stale plan. */
	private static final class PlanSourceState {
		private final List<ProjectRevision> projectRevisions;
		private final List<ResourcePoolRevision> resourcePoolRevisions;
		private final List<ResourceInput> resources;
		private final List<AssignmentInput> assignments;
		private final List<TaskInput> tasks;
		private final Map<WorkCalendar, CalendarRules> calendars;
		private final int weekStartsOn;

		private PlanSourceState(List<ProjectRevision> projectRevisions, List<ResourcePoolRevision> resourcePoolRevisions,
			List<ResourceInput> resources,
			List<AssignmentInput> assignments, List<TaskInput> tasks, Map<WorkCalendar, CalendarRules> calendars) {
			this.projectRevisions = List.copyOf(projectRevisions);
			this.resourcePoolRevisions = List.copyOf(resourcePoolRevisions);
			this.resources = List.copyOf(resources);
			this.assignments = List.copyOf(assignments);
			this.tasks = List.copyOf(tasks);
			this.calendars = calendars;
			this.weekStartsOn = firstWeekday();
		}

		private static PlanSourceState capture(Collection<? extends Resource> sourceResources) {
			Map<Project, Long> revisions = new IdentityHashMap<>();
			Map<ResourcePool, Long> resourcePoolRevisions = new IdentityHashMap<>();
			List<ResourceInput> resourceInputs = new ArrayList<>();
			List<AssignmentInput> assignmentInputs = new ArrayList<>();
			List<TaskInput> taskInputs = new ArrayList<>();
			Map<WorkCalendar, CalendarRules> calendars = new IdentityHashMap<>();
			Set<Resource> seenResources = Collections.newSetFromMap(new IdentityHashMap<>());
			Set<Assignment> seenAssignments = Collections.newSetFromMap(new IdentityHashMap<>());
			Set<Task> seenTasks = Collections.newSetFromMap(new IdentityHashMap<>());
			for (Resource resource : sourceResources) {
				if (resource == null || !seenResources.add(resource)) continue;
				List<Assignment> resourceAssignments = new ArrayList<>();
				for (Object value : resource.getAssignments()) {
					if (!(value instanceof Assignment assignment)) continue;
					resourceAssignments.add(assignment);
					if (seenAssignments.add(assignment)) {
						assignmentInputs.add(AssignmentInput.capture(assignment));
						captureCalendar(calendars, assignment.getEffectiveWorkCalendar());
					}
					Task task = assignment.getTask();
					if (task != null && seenTasks.add(task)) {
						taskInputs.add(TaskInput.capture(task));
						captureCalendar(calendars, task.getEffectiveWorkCalendar());
					}
					Project project = task == null ? null : task.getOwningProject();
					if (project != null) {
						revisions.putIfAbsent(project, project.getMutationState().revision());
						ResourcePool pool = project.getResourcePool();
						resourcePoolRevisions.putIfAbsent(pool, pool.getCoordinationRevision());
					}
				}
				List<AvailabilityInput> availability = captureAvailability(resource);
				captureCalendar(calendars, resource.getEffectiveWorkCalendar());
				resourceInputs.add(new ResourceInput(resource, resource.getUniqueId(), resource.getName(),
					legacyCapacity(resource, availability), resource.getBookingTypeKind(), resource.isLabor(),
					resource.getEffectiveWorkCalendar(), List.copyOf(resourceAssignments), availability));
			}
			return new PlanSourceState(projectRevisions(revisions), poolRevisions(resourcePoolRevisions),
				resourceInputs, assignmentInputs, taskInputs, calendars);
		}

		private static void captureCalendar(Map<WorkCalendar, CalendarRules> calendars, WorkCalendar calendar) {
			if (calendar != null && !calendars.containsKey(calendar)) calendars.put(calendar, CalendarRules.capture(calendar));
		}

		private int firstWeekday() {
			// A shared pool has no unique owner. Preserve its existing common grid.
			return projectRevisions.size() == 1
				? projectRevisions.get(0).project().context().weekStartsOn()
				: CalendarOption.getInstance().getWeekStartsOn();
		}

		private void assertUnchanged() {
			if (weekStartsOn != firstWeekday())
				throw new StalePreviewException("Leveling preview is stale because the first weekday changed");
			for (var entry : calendars.entrySet()) {
				String difference = entry.getValue().differenceFrom(CalendarRules.capture(entry.getKey()));
				if (difference != null)
					throw new StalePreviewException("Leveling preview is stale because calendar rules changed: "
						+ entry.getKey().getName() + ", " + difference);
			}
			for (ProjectRevision revision : projectRevisions)
				if (revision.project().getMutationState().revision() != revision.revision())
					throw new StalePreviewException("Leveling preview is stale because the project changed");
			for (ResourcePoolRevision revision : resourcePoolRevisions)
				if (revision.pool().getCoordinationRevision() != revision.revision())
					throw new StalePreviewException("Leveling preview is stale because the shared resource pool changed");
			for (ResourceInput input : resources)
				if (!input.matches()) throw new StalePreviewException("Leveling preview is stale because resource capacity changed");
			for (AssignmentInput input : assignments)
				if (!input.matches()) throw new StalePreviewException("Leveling preview is stale because an assignment changed");
			for (TaskInput input : tasks)
				if (!input.matches()) throw new StalePreviewException("Leveling preview is stale because a task schedule changed");
		}

		private static List<ProjectRevision> projectRevisions(Map<Project, Long> revisions) {
			List<ProjectRevision> result = new ArrayList<>(revisions.size());
			revisions.forEach((project, revision) -> result.add(new ProjectRevision(project, revision)));
			return result;
		}
		private static List<ResourcePoolRevision> poolRevisions(Map<ResourcePool, Long> revisions) {
			List<ResourcePoolRevision> result = new ArrayList<>(revisions.size());
			revisions.forEach((pool, revision) -> result.add(new ResourcePoolRevision(pool, revision)));
			return result;
		}
		private record ProjectRevision(Project project, long revision) { }
		private record ResourcePoolRevision(ResourcePool pool, long revision) { }
		private record AvailabilityInput(long start, long end, double units) { }

		private static List<AvailabilityInput> captureAvailability(Resource resource) {
			var table = resource.getAvailabilityTable();
			if (table == null || table.getList().isEmpty()) return List.of();
			List<AvailabilityInput> rows = new ArrayList<>();
			for (ValueObjectForInterval interval : table.getList())
				rows.add(new AvailabilityInput(interval.getStart(), interval.getEnd(),
					((Availability) interval).getMaximumUnits()));
			return List.copyOf(rows);
		}

		/* Explicit rows are compared directly, not by whichever row is current today. */
		private static double legacyCapacity(Resource resource, List<AvailabilityInput> availability) {
			return availability.isEmpty() ? new DatedResourceCapacity(resource).maximumPossibleUnits() : 0D;
		}

		private record ResourceInput(Resource resource, long uniqueId, String name, double legacyCapacity, BookingType.Kind bookingType,
			boolean labor, WorkCalendar calendar, List<Assignment> assignments, List<AvailabilityInput> availability) {
			private boolean matches() {
				if (resource.getUniqueId() != uniqueId || !Objects.equals(resource.getName(), name)
					|| resource.getBookingTypeKind() != bookingType
					|| resource.isLabor() != labor || resource.getEffectiveWorkCalendar() != calendar) return false;
				List<Assignment> currentAssignments = new ArrayList<>();
				for (Object value : resource.getAssignments())
					if (value instanceof Assignment assignment) currentAssignments.add(assignment);
				if (!sameIdentitySequence(assignments, currentAssignments)) return false;
				List<AvailabilityInput> currentAvailability = captureAvailability(resource);
				return availability.equals(currentAvailability)
					&& PlanSourceState.legacyCapacity(resource, currentAvailability) == legacyCapacity;
			}
		}
		private record AssignmentInput(Assignment assignment, Task task, long start, long end, long delay,
			double units, long duration, WorkCalendar calendar, String contour) {
			private static AssignmentInput capture(Assignment assignment) {
				return new AssignmentInput(assignment, assignment.getTask(), assignment.getStart(), assignment.getEnd(),
					assignment.getLevelingDelay(), assignment.getUnits(), assignment.getDurationMillis(),
					assignment.getEffectiveWorkCalendar(),
					assignment.getWorkContour().toString(assignment.getDurationMillis()));
			}
			private boolean matches() {
				return assignment.getTask() == task && assignment.getStart() == start && assignment.getEnd() == end
					&& assignment.getLevelingDelay() == delay && Double.compare(assignment.getUnits(), units) == 0
					&& assignment.getDurationMillis() == duration && assignment.getEffectiveWorkCalendar() == calendar
					&& contour.equals(assignment.getWorkContour().toString(assignment.getDurationMillis()));
			}
		}
		private record TaskInput(Task task, Project project, long id, long uniqueId, boolean summary, boolean milestone,
			List<TaskSplitInterval> splits, long start, long end, long delay, long totalSlack,
			long actualStart, double percentComplete, int priority, boolean manuallyScheduled, boolean inactive,
			boolean complete, boolean readOnly, boolean levelingCanSplit, boolean levelAssignments,
			WorkCalendar calendar) {
			private static TaskInput capture(Task task) {
				WorkCalendar calendar = task.getEffectiveWorkCalendar();
				return new TaskInput(task, task.getOwningProject(), task.getId(), task.getUniqueId(), task.isSummary(), task.isMilestone(),
					task instanceof NormalTask normal ? List.copyOf(normal.getTaskSplitIntervals()) : List.of(),
					task.getStart(), task.getEnd(), task.getLevelingDelay(),
					task.getTotalSlack(), task.getActualStart(), task.getPercentComplete(), task.getPriority(),
					task.isManuallyScheduled(), task.isInactiveTask(), task.isComplete(), task.isReadOnly(),
					task.isLevelingCanSplit(), task.isLevelAssignments(), calendar);
			}
			private boolean matches() {
				return task.getOwningProject() == project && task.getId() == id && task.getUniqueId() == uniqueId
					&& task.isSummary() == summary && task.isMilestone() == milestone
					&& (task instanceof NormalTask normal ? normal.getTaskSplitIntervals() : List.of()).equals(splits)
					&& task.getStart() == start && task.getEnd() == end
					&& task.getLevelingDelay() == delay && task.getTotalSlack() == totalSlack
					&& task.getActualStart() == actualStart && Double.compare(task.getPercentComplete(), percentComplete) == 0
					&& task.getPriority() == priority && task.isManuallyScheduled() == manuallyScheduled
					&& task.isInactiveTask() == inactive && task.isComplete() == complete && task.isReadOnly() == readOnly
					&& task.isLevelingCanSplit() == levelingCanSplit && task.isLevelAssignments() == levelAssignments
					&& task.getEffectiveWorkCalendar() == calendar;
			}
		}
	}

	private static boolean sameIdentitySequence(List<?> expected, List<?> actual) {
		if (expected.size() != actual.size()) return false;
		for (int index = 0; index < expected.size(); index++)
			if (expected.get(index) != actual.get(index)) return false;
		return true;
	}

	private record Scheduled(Assignment assignment, Task task, long start, long end, double units) {
	}

	private static final class LevelingScratch {
		private final int weekStartsOn;

		private LevelingScratch(int weekStartsOn) {
			this.weekStartsOn = weekStartsOn;
		}

		private final ArrayList<Assignment> assignments = new ArrayList<>();
		private final ArrayList<Scheduled> accepted = new ArrayList<>();
		private final Map<Long, Double> bucketLoads = new HashMap<>();
		private final Map<Long, Double> bucketCapacities = new HashMap<>();
		private DatedResourceCapacity capacity;
		private final Map<Long, Scheduled> firstBucketAssignments = new HashMap<>();
		private final Map<Assignment, List<WorkSegment>> workProfiles = new IdentityHashMap<>();
		private final Map<Assignment, Assignment> virtualAssignments = new IdentityHashMap<>();
		private final Map<Long, Long> periodEnds = new HashMap<>();
		private Sensitivity periodSensitivity;

		/** {@link ResourceLevelingService#nextPeriodStart} without building a calendar for a known period. */
		private long nextPeriodStart(long bucketStart, Sensitivity sensitivity) {
			if (sensitivity != periodSensitivity) {
				periodEnds.clear();
				periodSensitivity = sensitivity;
			}
			Long cached = periodEnds.get(bucketStart);
			if (cached != null) return cached.longValue();
			long next = ResourceLevelingService.nextPeriodStart(bucketStart, sensitivity);
			periodEnds.put(bucketStart, next);
			return next;
		}

		private void reset(int assignmentCount, DatedResourceCapacity capacity) {
			this.capacity = capacity;
			assignments.ensureCapacity(assignmentCount);
			accepted.ensureCapacity(assignmentCount * 2);
			assignments.clear();
			accepted.clear();
			bucketLoads.clear();
			bucketCapacities.clear();
			firstBucketAssignments.clear();
			workProfiles.clear();
			periodEnds.clear();
		}
	}

	private record OverallocatedBucket(long start, long end, double candidateLoad, double available) { }

	/** Where leveling stopped an assignment whose rejected periods the next assignment can reuse. */
	private record LevelingPath(PathKey key, long added, int attempts, long lastOverallocatedBucket) { }

	/**
	 * Everything leveling reads about an assignment while it rejects periods. Two assignments with
	 * equal keys take the same steps through the same periods, as long as nothing changed there.
	 */
	private record PathKey(WorkCalendar taskCalendar, WorkCalendar assignmentCalendar, long start, long end,
		long initialAdded, List<WorkSegment> profile, boolean levelAssignment, boolean splittable,
		boolean movable, long slack) {

		static PathKey of(Task task, Assignment assignment, boolean levelAssignment, long initialAdded,
			Options options, LevelingScratch scratch) {
			if (task instanceof NormalTask normalTask && !normalTask.getTaskSplitIntervals().isEmpty()) return null;
			List<WorkSegment> profile = scratch.workProfiles.computeIfAbsent(assignment,
				ignored -> workProfile(assignment));
			boolean splittable = options.allowTaskSplits() && task.isLevelingCanSplit()
				&& !task.isMilestone() && !task.inProgress();
			boolean movable = !(task instanceof NormalTask normalTask && normalTask.getPriority() >= 1000)
				&& !task.inProgress();
			long slack = options.onlyWithinAvailableSlack() ? Math.max(0L, Duration.millis(task.getTotalSlack())) : 0L;
			return new PathKey(task.getEffectiveWorkCalendar(), assignment.getEffectiveWorkCalendar(),
				assignment.getStart(), assignment.getEnd(), initialAdded, profile, levelAssignment, splittable,
				movable, slack);
		}

		@Override
		public boolean equals(Object other) {
			return other instanceof PathKey key && taskCalendar == key.taskCalendar
				&& assignmentCalendar == key.assignmentCalendar && start == key.start && end == key.end
				&& initialAdded == key.initialAdded && profile.equals(key.profile)
				&& levelAssignment == key.levelAssignment && splittable == key.splittable
				&& movable == key.movable && slack == key.slack;
		}

		@Override
		public int hashCode() {
			return Objects.hash(System.identityHashCode(taskCalendar), start, end, initialAdded);
		}
	}

	private record WorkSegment(long start, long end, double units) { }

	public Plan preview(Project project, Collection<? extends Resource> selectedResources, Options options) {
		Objects.requireNonNull(project, "project");
		Collection<? extends Resource> resources = selectedResources == null
			? project.getResourcePool().getResourceList() : selectedResources;
		return preview(resources, options);
	}

	/**
	 * Previews MSP-style Level Selection. Selected tasks are the only tasks that
	 * receive leveling delays or splits; assignments on other tasks are fixed
	 * capacity constraints while the leveling plan is calculated. Recalculation
	 * may still move dependent tasks through ordinary schedule logic.
	 */
	public Plan previewSelectedTasks(Project project, Collection<? extends Resource> selectedResources,
		Options options, Collection<? extends Task> selectedTasks) {
		Objects.requireNonNull(project, "project");
		Objects.requireNonNull(options, "options");
		Objects.requireNonNull(selectedTasks, "selectedTasks");
		if (selectedTasks.isEmpty()) {
			return new Plan(List.of(), List.of(), List.of());
		}
		Set<Task> selected = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Task task : selectedTasks) {
			if (task == null || task.getOwningProject() != project) {
				throw new IllegalArgumentException("selectedTasks must belong to the supplied project");
			}
			selected.add(task);
		}
		Collection<? extends Resource> resources = selectedResources == null
			? project.getResourcePool().getResourceList() : selectedResources;
		return preview(resources, options, selected);
	}

	public Plan preview(Collection<? extends Resource> resources, Options options) {
		return preview(resources, options, null);
	}

	private Plan preview(Collection<? extends Resource> resources, Options options, Set<Task> selectedTasks) {
		Objects.requireNonNull(resources, "resources");
		Objects.requireNonNull(options, "options");
		PlanSourceState sourceState = PlanSourceState.capture(resources);
		Map<Task, Long> addedDelay = new IdentityHashMap<>();
		Map<Assignment, Long> assignmentAddedDelay = new IdentityHashMap<>();
		Map<Task, String> limitingResource = new IdentityHashMap<>();
		Map<Task, Split> splits = new IdentityHashMap<>();
		Map<Assignment, List<AssignmentSplit>> assignmentSplits = new IdentityHashMap<>();
		List<Conflict> unresolved = new ArrayList<>(Math.max(4, resources.size()));
		LevelingScratch scratch = new LevelingScratch(sourceState.weekStartsOn);

		boolean changed;
		int pass = 0;
		do {
			changed = false;
			for (Resource resource : resources) {
				changed |= levelResource(resource, options, selectedTasks, addedDelay, assignmentAddedDelay,
					limitingResource, splits, assignmentSplits, unresolved, scratch);
			}
		} while (changed && ++pass < Math.max(8, resources.size() * 4));

		Map<Task, Change> result = new LinkedHashMap<>(Math.max(4, resources.size() * 2));
		for (Map.Entry<Task, Long> entry : addedDelay.entrySet()) {
			Task task = entry.getKey();
			long extra = entry.getValue();
			if (extra <= 0L) {
				continue;
			}
			long oldDelay = task.getLevelingDelay();
			long newDelay = Duration.millis(oldDelay) + extra;
			long projectedStart = task.getEffectiveWorkCalendar().add(task.getStart(), extra, false);
			result.put(task, new Change(task, oldDelay, newDelay, task.getStart(), projectedStart,
				limitingResource.get(task)));
		}
		for (Split split : splits.values()) result.putIfAbsent(split.task(), new Change(split.task(), split.task().getLevelingDelay(), split.task().getLevelingDelay(), split.task().getStart(), split.task().getStart(), split.limitingResource()));
		List<AssignmentChange> assignmentChanges = new ArrayList<>(assignmentAddedDelay.size());
		for (Map.Entry<Assignment, Long> entry : assignmentAddedDelay.entrySet()) {
			Assignment assignment = entry.getKey();
			assignmentChanges.add(new AssignmentChange(assignment, assignment.getLevelingDelay(),
				Duration.millis(assignment.getLevelingDelay()) + entry.getValue()));
		}
		assignmentChanges = shareCommonAssignmentDelay(assignmentChanges, result, limitingResource);
		sourceState.assertUnchanged();
		List<AssignmentSplit> assignmentSplitChanges = new ArrayList<>();
		for (List<AssignmentSplit> values : assignmentSplits.values()) assignmentSplitChanges.addAll(values);
		return new Plan(new ArrayList<>(result.values()), deduplicate(unresolved), new ArrayList<>(splits.values()),
			assignmentSplitChanges, assignmentChanges, List.of(), List.of(), sourceState);
	}

	/**
	 * Assignment starts are derived from the task start plus the assignment delays, and the task start is
	 * the scheduled base start. When every assignment of a task carries a leveling delay, the task would
	 * otherwise start before all of its work (issue #2352). Move the leveling delay that all assignments
	 * share to the task so the task start equals the earliest assignment start; each assignment keeps only
	 * its own remainder. The planner measures assignment delays on the task calendar, so the sum is kept.
	 * A manually scheduled task keeps its user-entered dates, so its assignments keep their own delays.
	 */
	private static List<AssignmentChange> shareCommonAssignmentDelay(List<AssignmentChange> assignmentChanges,
		Map<Task, Change> taskChanges, Map<Task, String> limitingResource) {
		if (assignmentChanges.isEmpty()) return assignmentChanges;
		Map<Assignment, Long> planned = new IdentityHashMap<>();
		Map<Task, List<Assignment>> byTask = new LinkedHashMap<>();
		for (AssignmentChange change : assignmentChanges) {
			planned.put(change.assignment(), Duration.millis(change.newDelay()));
			byTask.computeIfAbsent(change.assignment().getTask(), _ -> new ArrayList<>()).add(change.assignment());
		}
		Map<Assignment, AssignmentChange> adjusted = new IdentityHashMap<>();
		List<AssignmentChange> added = new ArrayList<>();
		for (Map.Entry<Task, List<Assignment>> entry : byTask.entrySet()) {
			if (!(entry.getKey() instanceof NormalTask task) || task.getActualStart() != 0L
				|| task.isManuallyScheduled()) continue;
			List<Assignment> assignments = new ArrayList<>();
			for (Object value : task.getAssignments()) assignments.add((Assignment) value);
			if (assignments.isEmpty()) continue;
			long shared = Long.MAX_VALUE;
			for (Assignment assignment : assignments)
				shared = Math.min(shared, planned.getOrDefault(assignment, Duration.millis(assignment.getLevelingDelay())));
			if (shared <= 0L) continue;
			for (Assignment assignment : assignments) {
				long remainder = planned.getOrDefault(assignment, Duration.millis(assignment.getLevelingDelay())) - shared;
				AssignmentChange change = new AssignmentChange(assignment, assignment.getLevelingDelay(), remainder);
				boolean noOp = remainder == Duration.millis(assignment.getLevelingDelay());
				if (planned.containsKey(assignment)) adjusted.put(assignment, noOp ? null : change);
				else if (!noOp) added.add(change);
			}
			Change existing = taskChanges.get(task);
			long oldDelay = existing == null ? task.getLevelingDelay() : existing.oldDelay();
			long newDelay = Duration.millis(existing == null ? oldDelay : existing.newDelay()) + shared;
			long projectedStart = task.getEffectiveWorkCalendar().add(task.getStart(),
				newDelay - Duration.millis(oldDelay), false);
			taskChanges.put(task, new Change(task, oldDelay, newDelay, task.getStart(), projectedStart,
				existing == null ? limitingResource.get(task) : existing.limitingResource()));
		}
		if (adjusted.isEmpty()) return assignmentChanges;
		List<AssignmentChange> result = new ArrayList<>(assignmentChanges.size() + added.size());
		for (AssignmentChange change : assignmentChanges) {
			if (!adjusted.containsKey(change.assignment())) result.add(change);
			else if (adjusted.get(change.assignment()) != null) result.add(adjusted.get(change.assignment()));
		}
		result.addAll(added);
		return result;
	}

	public void clear(Project project) {
		clear(project, null);
	}

	public void clear(Project project, EditSupport editSupport) {
		clear(project, null, editSupport);
	}

	/** Returns the schedulable tasks that own leveling delays or generated gaps in the requested scope. */
	public List<Task> tasksWithLevelingState(Project project, Collection<? extends Task> selectedTasks) {
		Objects.requireNonNull(project, "project");
		Set<Task> selected = null;
		if (selectedTasks != null) {
			selected = Collections.newSetFromMap(new IdentityHashMap<>());
			for (Task task : selectedTasks) {
				if (task == null || task.getOwningProject() != project)
					throw new IllegalArgumentException("selectedTasks must belong to the supplied project");
				selected.add(task);
			}
		}
		List<Task> affected = new ArrayList<>();
		for (Object value : project.getTaskList()) {
			Task task = (Task) value;
			if (selected != null && !selected.contains(task)) continue;
			if (hasLevelingState(task)) affected.add(task);
		}
		return List.copyOf(affected);
	}

	private static boolean hasLevelingState(Task task) {
		if (Duration.millis(task.getLevelingDelay()) != 0L
			|| task.getLevelingManualDateState() != null
			|| task instanceof NormalTask normalTask && !normalTask.getLevelingTaskSplitIntervals().isEmpty()) return true;
		if (task instanceof NormalTask normalTask) for (Object value : normalTask.getAssignments())
			if (Duration.millis(((Assignment) value).getLevelingDelay()) != 0L
				|| ((Assignment) value).getLevelingSplitState() != null) return true;
		return false;
	}

	/** Clears leveling state for all tasks, or only the supplied project tasks. */
	public List<Task> clear(Project project, Collection<? extends Task> selectedTasks, EditSupport editSupport) {
		List<Task> affected = tasksWithLevelingState(project, selectedTasks);
		if (project.isReadOnly()) throw new IllegalStateException("Cannot clear leveling in a read-only project");
		for (Task task : affected) {
			if (task.isReadOnly()) throw new IllegalStateException("Cannot clear leveling on a read-only task: " + task.getName());
		}
		if (affected.isEmpty()) return List.of();
		List<Change> changes = new ArrayList<>(affected.size());
		List<AssignmentChange> assignmentChanges = new ArrayList<>();
		List<NormalTask> generatedSplits = new ArrayList<>();
		List<Assignment> generatedAssignmentSplits = new ArrayList<>();
		List<ManualDelayChange> manualDelayChanges = new ArrayList<>();
		for (Task task : affected) {
			if (Duration.millis(task.getLevelingDelay()) != 0L || task.getLevelingManualDateState() != null) {
				changes.add(new Change(task, task.getLevelingDelay(), 0L, task.getStart(), task.getStart(), ""));
			}
			long taskDelay = Duration.millis(task.getLevelingDelay());
			// An assignment delay entered by the user is relative to the leveled task start. Keep that
			// assignment where the user put it when the task's leveling delay is removed.
			if (taskDelay > 0L && task instanceof NormalTask normalTask) for (Object value : normalTask.getAssignments()) {
				Assignment assignment = (Assignment) value;
				long manualDelay = Duration.millis(assignment.getDelay());
				if (manualDelay > 0L)
					manualDelayChanges.add(new ManualDelayChange(assignment, assignment.getDelay(), manualDelay + taskDelay));
			}
			if (task instanceof NormalTask normalTask && !normalTask.getLevelingTaskSplitIntervals().isEmpty()) {
				generatedSplits.add(normalTask);
			}
			if (task instanceof NormalTask normalTask) for (Object value : normalTask.getAssignments()) {
				Assignment assignment = (Assignment) value;
				if (Duration.millis(assignment.getLevelingDelay()) != 0L)
					assignmentChanges.add(new AssignmentChange(assignment, assignment.getLevelingDelay(), 0L));
				if (assignment.getLevelingSplitState() != null) generatedAssignmentSplits.add(assignment);
			}
		}
		Plan clearPlan = new Plan(changes, List.of(), List.of(), List.of(), assignmentChanges,
			generatedSplits, generatedAssignmentSplits, null);
		clearPlan.manualDelayChanges.addAll(manualDelayChanges);
		clearPlan.applyAtomically(editSupport, affected, () -> {
			for (Task task : affected)
				if (task.getOwningProject() != project || task.isReadOnly())
					throw new IllegalStateException("A leveling task is no longer editable in this project");
		}, () -> {
			for (Task task : affected)
				if (hasLevelingState(task)) throw new IllegalStateException("Leveling state remains after clear");
		});
		return List.copyOf(affected);
	}


	private boolean levelResource(Resource resource, Options options, Set<Task> selectedTasks, Map<Task, Long> addedDelay,
		Map<Assignment, Long> assignmentAddedDelay,
		Map<Task, String> limitingResource, Map<Task, Split> splits,
		Map<Assignment, List<AssignmentSplit>> assignmentSplits, List<Conflict> unresolved,
		LevelingScratch scratch) {
		// The shared unassigned placeholder has no capacity to level against (#4251).
		if (resource == null || TeamPlannerService.isUnassignedPlaceholder(resource) || !resource.isLabor()
				|| (!options.includeProposedResources()
				&& resource.getBookingTypeKind() == BookingType.Kind.PROPOSED)) {
			return false;
		}
		DatedResourceCapacity capacity = new DatedResourceCapacity(resource);
		// There is no future placement to search. This is an empty plan, not a successful
		// resolution, if selected assignments still need work within the requested window.
		if (capacity.maximumPossibleUnits() <= 0D) {
			for (Object value : resource.getAssignments()) {
				if (!(value instanceof Assignment a) || !eligible(a.getTask(), a, options)
						|| selectedTasks != null && !selectedTasks.contains(a.getTask())) continue;
				var work = a.knownRemainingWorkIn(options.rangeStart(), options.rangeEnd());
				if (work.isEmpty())
					unresolved.add(new Conflict(resource, a.getTask(), ConflictReason.UNKNOWN_REMAINING_DISTRIBUTION));
				else if (work.getAsLong() > 0L)
					unresolved.add(new Conflict(resource, a.getTask(), ConflictReason.NO_LATER_CAPACITY));
			}
			return false;
		}
		scratch.reset(resource.getAssignments().size(), capacity);
		List<Assignment> assignments = scratch.assignments;
		for (Object value : resource.getAssignments()) {
			Assignment assignment = (Assignment) value;
			Task task = assignment.getTask();
			if (eligible(task, assignment, options)) {
				assignments.add(assignment);
			}
		}
		for (Assignment assignment : assignments) {
			if (exceedsBucketLimit(assignment.getStart(), assignment.getEnd(), options.sensitivity(), scratch.weekStartsOn)) {
				unresolved.add(new Conflict(resource, assignment.getTask(),
					ConflictReason.PREVIEW_BOUND_EXCEEDED));
				return false;
			}
		}
		Comparator<Assignment> assignmentOrder = assignmentComparator(options.order());
		assignments.sort(Comparator
			.comparing((Assignment assignment) -> !isFixedConstraint(assignment.getTask(), resource, selectedTasks, options))
			.thenComparing(assignmentOrder));
		List<Scheduled> accepted = scratch.accepted;
		boolean changed = false;
		int attemptLimit = assignments.size() + 2;
		LevelingPath previousPath = null;
		int fixedCount = 0;
		for (Assignment assignment : assignments) {
			if (!isFixedConstraint(assignment.getTask(), resource, selectedTasks, options)) break;
			Scheduled scheduled = new Scheduled(assignment, assignment.getTask(), assignment.getStart(), assignment.getEnd(),
				Math.max(0D, assignment.getUnits()));
			accepted.add(scheduled);
			addBucketLoads(scheduled, options.sensitivity(), scratch);
			fixedCount++;
		}
		reportFixedOverloads(accepted, resource, options, selectedTasks, unresolved, scratch);
		for (Assignment assignment : assignments.subList(fixedCount, assignments.size())) {
			Task task = assignment.getTask();
			Assignment virtualAssignment = scratch.virtualAssignments.get(assignment);
			LevelingPath sharedPath = previousPath;
			previousPath = null;
			boolean levelAssignment = options.levelAssignments() && task.isLevelAssignments();
			long existingAdded = levelAssignment
				? assignmentAddedDelay.getOrDefault(assignment, 0L)
				: addedDelay.getOrDefault(task, 0L);
			Assignment schedule = virtualAssignment == null ? assignment : virtualAssignment;
			long duration = Math.max(0L, schedule.getEnd() - schedule.getStart());
			long start = shiftedStart(task, assignment.getStart(), existingAdded);
			long end = start + duration;
			Split proposedSplit = null;
			int attempts = 0;
			PathKey pathKey = reuseRejectedPeriods && virtualAssignment == null
				? PathKey.of(task, assignment, levelAssignment, existingAdded, options, scratch) : null;
			long lastOverallocatedBucket = Long.MIN_VALUE;
			if (pathKey != null && sharedPath != null && sharedPath.key().equals(pathKey)) {
				// The previous assignment had the same shape, start and calendar, and its placement
				// only added load at or after the place it ended. Every period it rejected is
				// therefore rejected again in the same way, so continue from where it stopped (#2542).
				existingAdded = sharedPath.added();
				attempts = sharedPath.attempts();
				lastOverallocatedBucket = sharedPath.lastOverallocatedBucket();
				start = shiftedStart(task, assignment.getStart(), existingAdded);
				end = start + duration;
			}
			boolean fits = false;
			while (true) {
				examinedPeriods++;
				OverallocatedBucket overallocated = firstOverallocatedBucket(start, end, assignment, resource,
					options.sensitivity(), scratch);
				if (overallocated == null) {
					fits = true;
					break;
				}
				if (!(attempts++ < attemptLimit)) {
					break;
				}
				Scheduled blocker = scratch.firstBucketAssignments.get(overallocated.start());
				if (!levelAssignment && options.allowTaskSplits() && task.isLevelingCanSplit()
					&& blocker != null && blocker.start() > start && blocker.end() < end
					&& !task.isMilestone() && !task.inProgress()) {
					proposedSplit = new Split(task, blocker.start(), blocker.end(), resource.getName());
					Split previous = splits.put(task, proposedSplit);
					limitingResource.put(task, resource.getName());
					changed |= !proposedSplit.equals(previous);
					break;
				}
				if (levelAssignment && options.allowTaskSplits() && task.isLevelingCanSplit()
					&& blocker != null && blocker.start() > start && blocker.end() < end
					&& !task.isMilestone() && !task.inProgress()) {
					virtualAssignment = scratch.virtualAssignments.computeIfAbsent(assignment,
						Assignment::copyForLevelingProjection);
					if (virtualAssignment.splitLevelingProjection(blocker.start(), blocker.end())) {
						scratch.workProfiles.remove(assignment);
						pathKey = null;
						AssignmentSplit split = new AssignmentSplit(assignment, blocker.start(), blocker.end(), resource.getName());
						assignmentSplits.computeIfAbsent(assignment, ignored -> new ArrayList<>()).add(split);
						limitingResource.put(task, resource.getName());
						changed = true;
						start = shiftedStart(task, virtualAssignment.getStart(), existingAdded);
						end = start + Math.max(0L, virtualAssignment.getEnd() - virtualAssignment.getStart());
						continue;
					}
					break;
				}
				if (!canMove(task, options, existingAdded, unresolved, resource)) {
					break;
				}
				long next = overallocated.candidateLoad() > overallocated.available() + 1D
					? Long.MAX_VALUE : overallocated.end();
				if (next == Long.MAX_VALUE || next <= start) {
					unresolved.add(new Conflict(resource, task, ConflictReason.NO_LATER_CAPACITY));
					break;
				}
				long incremental = Math.max(0L,
					Duration.millis(task.getEffectiveWorkCalendar().compare(next, start, false)));
				if (incremental == 0L) {
					incremental = next - start;
				}
				existingAdded += incremental;
				if (options.onlyWithinAvailableSlack()
					&& existingAdded > Math.max(0L, Duration.millis(task.getTotalSlack()))) {
					unresolved.add(new Conflict(resource, task, ConflictReason.INSUFFICIENT_SLACK));
					existingAdded = levelAssignment
						? assignmentAddedDelay.getOrDefault(assignment, 0L)
						: addedDelay.getOrDefault(task, 0L);
					start = shiftedStart(task, assignment.getStart(), existingAdded);
					end = start + duration;
					break;
				}
				start = shiftedStart(task, assignment.getStart(), existingAdded);
				end = start + duration;
				lastOverallocatedBucket = Math.max(lastOverallocatedBucket, overallocated.start());
			}
			long previousAdded = levelAssignment
				? assignmentAddedDelay.getOrDefault(assignment, 0L)
				: addedDelay.getOrDefault(task, 0L);
			if (existingAdded > previousAdded) {
				if (levelAssignment) assignmentAddedDelay.put(assignment, existingAdded);
				else addedDelay.put(task, existingAdded);
				limitingResource.put(task, resource.getName());
				changed = true;
			}
			if (proposedSplit == null && !fits && isOverallocated(start, end, assignment, resource, options.sensitivity(), scratch)) {
				unresolved.add(new Conflict(resource, task, ConflictReason.STILL_OVERALLOCATED));
			}
			if (proposedSplit == null) {
				Scheduled scheduled = new Scheduled(assignment, task, start, end, Math.max(0D, assignment.getUnits()));
				accepted.add(scheduled);
				addBucketLoads(scheduled, options.sensitivity(), scratch);
				if (pathKey != null && fits
					&& lastOverallocatedBucket < periodStart(start, options.sensitivity(), scratch.weekStartsOn)) {
					previousPath = new LevelingPath(pathKey, existingAdded, attempts, lastOverallocatedBucket);
				}
			} else {
				Scheduled first = new Scheduled(assignment, task, start, proposedSplit.from(), Math.max(0D, assignment.getUnits()));
				Scheduled second = new Scheduled(assignment, task, proposedSplit.to(), proposedSplit.to() + (end - proposedSplit.from()), Math.max(0D, assignment.getUnits()));
				accepted.add(first);
				accepted.add(second);
				addBucketLoads(first, options.sensitivity(), scratch);
				addBucketLoads(second, options.sensitivity(), scratch);
			}
		}
		return changed;
	}

	private static boolean eligible(Task task, Assignment assignment, Options options) {
		return task != null && !task.isSummary() && !task.isComplete() && !task.isInactiveTask()
			&& (!task.isReadOnly() || isRetainedExternalReservation(task, assignment.getResource()))
			&& assignment.getEnd() > options.rangeStart() && assignment.getStart() < options.rangeEnd();
	}

	private static boolean isFixedConstraint(Task task, Resource resource, Set<Task> selectedTasks, Options options) {
		return (task instanceof NormalTask normal && normal.hasHistoricalFlatSchedule())
			|| isRetainedExternalReservation(task, resource)
			|| (selectedTasks != null && !selectedTasks.contains(task))
			|| (task.isManuallyScheduled() && !options.levelManuallyScheduledTasks())
			|| constraintPreventsLeveling(task);
	}

	/**
	 * Leveling cannot separate fixed tasks that overload the resource among themselves, so it has to say so (#4221).
	 * Only the loads of fixed work are known here; the movable tasks are placed around them afterwards.
	 */
	private static void reportFixedOverloads(List<Scheduled> fixed, Resource resource, Options options,
		Set<Task> selectedTasks, List<Conflict> unresolved, LevelingScratch scratch) {
		for (Scheduled scheduled : fixed) {
			ConflictReason reason = fixedReason(scheduled.task(), resource, selectedTasks, options);
			if (reason != null && overloadsRemainingWork(scheduled, resource, options, scratch))
				unresolved.add(new Conflict(resource, scheduled.task(), reason));
		}
	}

	/** Why this request cannot move a fixed task; null for work outside the request, which only takes up capacity. */
	private static ConflictReason fixedReason(Task task, Resource resource, Set<Task> selectedTasks, Options options) {
		if (isRetainedExternalReservation(task, resource) || selectedTasks != null && !selectedTasks.contains(task)) return null;
		if (task instanceof NormalTask normal && normal.hasHistoricalFlatSchedule())
			return ConflictReason.UNKNOWN_REMAINING_DISTRIBUTION;
		return task.isManuallyScheduled() && !options.levelManuallyScheduledTasks()
			? ConflictReason.MANUALLY_SCHEDULED : ConflictReason.FIXED_BY_CONSTRAINT;
	}

	/** Whether a period of the requested range exceeds the capacity while this assignment still has work in it. */
	private static boolean overloadsRemainingWork(Scheduled scheduled, Resource resource, Options options, LevelingScratch scratch) {
		long start = scheduled.start(), end = Math.min(scheduled.end(), options.rangeEnd());
		Sensitivity sensitivity = options.sensitivity();
		for (long bucketStart = periodStart(Math.max(start, options.rangeStart()), sensitivity, scratch.weekStartsOn); bucketStart < end;) {
			long bucketEnd = scratch.nextPeriodStart(bucketStart, sensitivity);
			if (scratch.bucketLoads.getOrDefault(bucketStart, 0D) > bucketCapacity(resource, bucketStart, bucketEnd, scratch) + 1D
				&& assignmentLoad(scheduled.assignment(), start, scheduled.end(), bucketStart, bucketEnd, scratch) > 0D) {
				var remaining = scheduled.assignment().knownRemainingWorkIn(bucketStart, bucketEnd);
				if (remaining.isEmpty() || remaining.getAsLong() > 0L) return true;
			}
			bucketStart = bucketEnd;
		}
		return false;
	}

	/** A saved pool can retain bookings for documents that are no longer open pool owners. */
	private static boolean isRetainedExternalReservation(Task task, Resource resource) {
		Project project = task.getOwningProject();
		if (project == null) return false;
		return resource.getDocument() instanceof ResourcePool && project.getSchedulingAlgorithm() == null;
	}

	/**
	 * Microsoft Project leveling never delays a task whose constraint fixes its dates (#1902):
	 * <pre>
	 * constraint   scheduled from start   scheduled from finish
	 * MSO / MFO    not delayed            not delayed
	 * ALAP         not delayed            may be delayed
	 * ASAP         may be delayed         not delayed
	 * other        may be delayed         may be delayed
	 * </pre>
	 * Priority 1000 is handled by {@link #canMove}. Such a task is placed first, like other fixed
	 * work, so the overlapping tasks are delayed around it; giving it no leveling delay is enough
	 * because the scheduler then keeps resolving its dates from the constraint alone.
	 * Source: https://support.microsoft.com/en-us/office/resource-leveling-dialog-box-8b8f7b28-0d6b-4c24-a7d6-ae1d6ef4a4c4
	 */
	static boolean constraintPreventsLeveling(Task task) {
		ConstraintType.Kind kind = task.getConstraintTypeKind();
		if (kind == ConstraintType.Kind.MSO || kind == ConstraintType.Kind.MFO)
			return true;
		boolean forward = task.getProject() == null || task.getProject().isForward();
		return forward ? kind == ConstraintType.Kind.ALAP : kind == ConstraintType.Kind.ASAP;
	}

	private static boolean canMove(Task task, Options options, long existingAdded,
		List<Conflict> unresolved, Resource resource) {
		if (task instanceof NormalTask normalTask && normalTask.getPriority() >= 1000) {
			unresolved.add(new Conflict(resource, task, ConflictReason.PRIORITY_1000));
			return false;
		}
		if (task.inProgress()) {
			unresolved.add(new Conflict(resource, task, ConflictReason.IN_PROGRESS));
			return false;
		}
		return !options.onlyWithinAvailableSlack() || existingAdded <= Math.max(0L, Duration.millis(task.getTotalSlack()));
	}

	private static Comparator<Assignment> assignmentComparator(Order order) {
		Comparator<Assignment> byId = Comparator.comparingLong(value -> value.getTask().getId());
		Comparator<Assignment> byStart = Comparator.comparingLong(Assignment::getStart).thenComparing(byId);
		if (order == Order.ID_ONLY) {
			return byId;
		}
		if (order == Order.PRIORITY_STANDARD) {
			return Comparator.<Assignment>comparingInt(value -> priority(value.getTask())).reversed()
				.thenComparing(byStart);
		}
		return Comparator.<Assignment>comparingInt(value -> priority(value.getTask())).reversed()
			.thenComparingLong(value -> Math.max(0L, Duration.millis(value.getTask().getTotalSlack())))
			.thenComparing(byStart);
	}

	private static int priority(Task task) {
		return task instanceof NormalTask normalTask ? normalTask.getPriority() : 500;
	}

	private static long shiftedStart(Task task, long originalStart, long addedDelay) {
		return addedDelay == 0L ? originalStart : task.getEffectiveWorkCalendar().add(originalStart, addedDelay, false);
	}

	private static boolean isOverallocated(long start, long end, Assignment candidate,
		Resource resource, Sensitivity sensitivity, LevelingScratch scratch) {
		return firstOverallocatedBucket(start, end, candidate, resource, sensitivity, scratch) != null;
	}

	/** Returns the first bucket whose load exceeds the resource capacity, or {@code null}. */
	private static OverallocatedBucket firstOverallocatedBucket(long start, long end, Assignment candidate,
		Resource resource, Sensitivity sensitivity, LevelingScratch scratch) {
		for (long bucketStart = periodStart(start, sensitivity, scratch.weekStartsOn); bucketStart < end;) {
			long bucketEnd = scratch.nextPeriodStart(bucketStart, sensitivity);
			double candidateLoad = assignmentLoad(candidate, start, end, bucketStart, bucketEnd, scratch);
			double load = candidateLoad + scratch.bucketLoads.getOrDefault(bucketStart, 0D);
			double available = bucketCapacity(resource, bucketStart, bucketEnd, scratch);
			if (load > available + 1D) return new OverallocatedBucket(bucketStart, bucketEnd, candidateLoad, available);
			bucketStart = bucketEnd;
		}
		return null;
	}

	static boolean exceedsBucketLimit(long start, long end, Sensitivity sensitivity) {
		return exceedsBucketLimit(start, end, sensitivity, CalendarOption.getInstance().getWeekStartsOn());
	}

	private static boolean exceedsBucketLimit(long start, long end, Sensitivity sensitivity, int firstDay) {
		long bucket = periodStart(start, sensitivity, firstDay);
		for (int count = 0; bucket < end; count++) {
			if (count >= MAX_PREVIEW_PERIODS) return true;
			long next = nextPeriodStart(bucket, sensitivity);
			if (next <= bucket) return true;
			bucket = next;
		}
		return false;
	}

	private static double assignmentLoad(Assignment assignment, long start, long end, long bucketStart, long bucketEnd,
		LevelingScratch scratch) {
		long overlapStart = Math.max(start, bucketStart);
		long overlapEnd = Math.min(end, bucketEnd);
		if (overlapStart >= overlapEnd) return 0D;
		Assignment profileAssignment = scratch.virtualAssignments.getOrDefault(assignment, assignment);
		List<WorkSegment> profile = scratch.workProfiles.computeIfAbsent(assignment,
			ignored -> workProfile(profileAssignment));
		long shift = start - profileAssignment.getStart();
		double work = 0D;
		// The profile already leaves the gaps of a split task empty.
		for (WorkSegment segment : profile) {
			long from = Math.max(overlapStart, segment.start() + shift);
			long to = Math.min(overlapEnd, segment.end() + shift);
			if (from < to) work += segment.units()
				* Math.max(0L, assignment.getEffectiveWorkCalendar().compare(to, from, false));
		}
		return work;
	}

	private static List<WorkSegment> workProfile(Assignment assignment) {
		ArrayList<WorkSegment> profile = new ArrayList<>();
		ContourBucketIntervalGenerator generator = assignment.contourGeneratorInstance(HasTimeDistributedData.WORK);
		while (generator.hasNext() && generator.test(null)) {
			AbstractContourBucket bucket = (AbstractContourBucket) generator.current();
			if (bucket == null) continue;
			double units = Math.max(0D, bucket.getEffectiveUnits(assignment.getUnits()));
			if (units > 0D && generator.currentStart() < generator.currentEnd()) {
				profile.add(new WorkSegment(generator.currentStart(), generator.currentEnd(), units));
			}
		}
		return profile;
	}

	private static double bucketCapacity(Resource resource, long bucketStart, long bucketEnd, LevelingScratch scratch) {
		return scratch.bucketCapacities.computeIfAbsent(bucketStart, ignored -> {
			// Keep work integrated over the selected period, using the same dated
			// capacity intervals as the instantaneous Team Planner/Graph checks.
			WorkCalendar calendar = resource.getEffectiveWorkCalendar();
			long[] from = { bucketStart };
			double[] available = { 0D };
			scratch.capacity.forEachChange(bucketStart, bucketEnd, boundary -> {
				available[0] += workingCapacity(calendar, scratch.capacity, from[0], boundary);
				from[0] = boundary;
			});
			return available[0] + workingCapacity(calendar, scratch.capacity, from[0], bucketEnd);
		});
	}

	private static double workingCapacity(WorkCalendar calendar, DatedResourceCapacity capacity, long start, long end) {
		return Math.max(0L, calendar.compare(end, start, false)) * capacity.unitsAt(start);
	}

	private static void addBucketLoads(Scheduled scheduled, Sensitivity sensitivity, LevelingScratch scratch) {
		for (long bucketStart = periodStart(scheduled.start(), sensitivity, scratch.weekStartsOn); bucketStart < scheduled.end();) {
			long bucketEnd = scratch.nextPeriodStart(bucketStart, sensitivity);
			double load = assignmentLoad(scheduled.assignment(), scheduled.start(), scheduled.end(), bucketStart, bucketEnd, scratch);
			if (load > 0D) {
				scratch.bucketLoads.merge(bucketStart, load, Double::sum);
				scratch.firstBucketAssignments.merge(bucketStart, scheduled,
					(first, next) -> first.start() <= next.start() ? first : next);
			}
			bucketStart = bucketEnd;
		}
	}

	static long periodStart(long time, Sensitivity sensitivity) {
		return periodStart(time, sensitivity, CalendarOption.getInstance().getWeekStartsOn());
	}

	static long periodStart(long time, Sensitivity sensitivity, int firstDay) {
		// Project bucket boundaries use the shared UTC calendar basis; week starts
		// additionally honor CalendarOption's configured first day of week.
		GregorianCalendar calendar = com.microproject.util.DateTime.calendarInstance();
		calendar.setTimeInMillis(time);
		if (sensitivity == Sensitivity.MINUTE) {
			calendar.set(GregorianCalendar.SECOND, 0);
			calendar.set(GregorianCalendar.MILLISECOND, 0);
			return calendar.getTimeInMillis();
		}
		if (sensitivity == Sensitivity.HOUR) {
			calendar.set(GregorianCalendar.MINUTE, 0);
			calendar.set(GregorianCalendar.SECOND, 0);
			calendar.set(GregorianCalendar.MILLISECOND, 0);
			return calendar.getTimeInMillis();
		}
		calendar.set(GregorianCalendar.HOUR_OF_DAY, 0);
		calendar.set(GregorianCalendar.MINUTE, 0);
		calendar.set(GregorianCalendar.SECOND, 0);
		calendar.set(GregorianCalendar.MILLISECOND, 0);
		if (sensitivity == Sensitivity.WEEK) {
			int distance = Math.floorMod(calendar.get(GregorianCalendar.DAY_OF_WEEK) - firstDay, 7);
			calendar.add(GregorianCalendar.DAY_OF_MONTH, -distance);
		} else if (sensitivity == Sensitivity.MONTH) {
			calendar.set(GregorianCalendar.DAY_OF_MONTH, 1);
		}
		return calendar.getTimeInMillis();
	}

	static long nextPeriodStart(long time, Sensitivity sensitivity) {
		GregorianCalendar calendar = com.microproject.util.DateTime.calendarInstance();
		calendar.setTimeInMillis(time);
		if (sensitivity == Sensitivity.MINUTE) {
			calendar.add(GregorianCalendar.MINUTE, 1);
			return calendar.getTimeInMillis();
		}
		if (sensitivity == Sensitivity.HOUR) {
			calendar.add(GregorianCalendar.HOUR_OF_DAY, 1);
			return calendar.getTimeInMillis();
		}
		calendar.add(GregorianCalendar.DAY_OF_MONTH, sensitivity == Sensitivity.DAY ? 1
			: sensitivity == Sensitivity.WEEK ? 7 : 0);
		if (sensitivity == Sensitivity.MONTH) calendar.add(GregorianCalendar.MONTH, 1);
		return calendar.getTimeInMillis();
	}

	/** The passes repeat a conflict. Tasks of different documents stay apart even with one unique ID. */
	private static List<Conflict> deduplicate(List<Conflict> values) {
		return new ArrayList<>(new LinkedHashSet<>(values));
	}
}

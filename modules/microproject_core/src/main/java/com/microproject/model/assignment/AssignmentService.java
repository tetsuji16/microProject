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
package com.microproject.model.assignment;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import com.microproject.undo.EditSupport;

import com.microproject.association.Association;
import com.microproject.association.AssociationList;
import com.microproject.collaboration.CollaborationLockUnavailableException;
import com.microproject.datatype.TimeUnit;
import com.microproject.i18n.Messages;
import com.microproject.node.Node;
import com.microproject.model.costing.CostRate;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.schedule.SchedulingType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.model.task.TaskSnapshot;
import com.microproject.undo.AssignmentCreationEdit;
import com.microproject.undo.AssignmentDeletionEdit;
import com.microproject.undo.AssignmentDetailStateEdit;
import com.microproject.undo.NodeUndoInfo;
import com.microproject.undo.ScheduleBackupEdit;

/**
 * Manages the creation and deleting of assignments as well as events
 */
public class AssignmentService {
	
	private static AssignmentService instance = null;
	private static final ThreadLocal<Boolean> suppressNestedUndo = ThreadLocal.withInitial(() -> false);
	// A legacy handover that cannot use the exact Replace window is still
	// unsafe below this limit. The exact path validates native representation.
	private static final long MINIMUM_MPO_ASSIGNMENT_WORK = 60_000L;
	public static AssignmentService getInstance() {
		if (instance == null)
			instance = new AssignmentService();
		return instance;
	}
	
	
	public void newAssignments(Collection<?> tasks, Collection<?> resources, double units, long delay, Object eventSource,boolean undo) {
		if (tasks.isEmpty() || resources.isEmpty()) {
			return;
		}
		List<?> taskSnapshot = new ArrayList<>(tasks);
		for (Object value : taskSnapshot)
			if (value instanceof NormalTask task && task.hasHistoricalFlatSchedule()) return;
		List<?> resourceSnapshot = new ArrayList<>(resources);
		if (!(taskSnapshot.get(0) instanceof NormalTask firstTask)) {
			newAssignmentsInternal(taskSnapshot, resourceSnapshot, units, delay, eventSource, undo, null);
			return;
		}
		Project commandProject = firstTask.getProject();
		ResourcePool commandPool = commandProject.getResourcePool();
		if (commandProject != null && commandPool != null) {
			int schedulingTransaction = commandProject.fireMultipleTransaction(0, true);
			Throwable commandFailure = null;
			try {
				commandProject.runAtomicModelCommand(markApplied -> newAssignmentsInternal(taskSnapshot, resourceSnapshot,
					units, delay, eventSource, undo, markApplied), Boolean.TRUE::equals, ignored -> Boolean.TRUE,
					List.of(new Project.AdditionalObjectEventManager(commandPool.getObjectEventManager(), commandPool, commandPool,
						resourceRefreshObjects(resourceSnapshot))));
			} catch (RuntimeException | Error failure) {
				commandFailure = failure;
				throw failure;
			} finally {
				// Keep the scheduler suspended through publication of the atomic command's
				// event batch. BatchUpdate's inner transaction closes before that publication.
				try {
					commandProject.fireMultipleTransaction(schedulingTransaction, false);
				} catch (RuntimeException | Error cleanupFailure) {
					if (commandFailure == null) throw cleanupFailure;
					if (cleanupFailure != commandFailure) commandFailure.addSuppressed(cleanupFailure);
				}
			}
			return;
		}
		newAssignmentsInternal(taskSnapshot, resourceSnapshot, units, delay, eventSource, undo, null);
	}

	private boolean newAssignmentsInternal(Collection<?> tasks, Collection<?> resources, double units, long delay,
			Object eventSource, boolean undo, Runnable markApplied) {
		Project transactionProject = null;
		ResourcePool transactionResourcePool = null;
		for (Object taskObject : tasks) {
			if (!(taskObject instanceof NormalTask))
				throw new IllegalArgumentException("Assignments require normal tasks");
			Project taskProject = ((NormalTask) taskObject).getProject();
			if (transactionProject == null)
				transactionProject = taskProject;
			else if (transactionProject != taskProject)
				throw new IllegalArgumentException("A batch assignment must belong to one project");
		}
		for (Object resourceObject : resources) {
			if (!(resourceObject instanceof Resource))
				throw new IllegalArgumentException("Assignments require resources");
			ResourcePool resourcePool = resourcePoolOf((Resource) resourceObject);
			if (resourcePool != null) {
				if (transactionResourcePool == null)
					transactionResourcePool = resourcePool;
				else if (transactionResourcePool != resourcePool)
					throw new IllegalArgumentException("A batch assignment must use one resource pool");
			}
		}
		BatchUpdate batchUpdate = new BatchUpdate();
		AssignmentModelState before = AssignmentModelState.capture(tasks);
		boolean changed = false;
		try {
			for (Object taskObject : tasks) {
				NormalTask task = (NormalTask) taskObject;
				Set<Resource> assignedResources = getAssignedResources(task);
				boolean hasUnassignedResource = resources.stream()
					.anyMatch(resourceObject -> !assignedResources.contains((Resource) resourceObject));
				if (!hasUnassignedResource)
					continue;
				batchUpdate.beginIfNeeded(task, tasks, transactionResourcePool, this, undo);
				changed |= batchAssignResources(task, resources, units, delay, eventSource, undo, markApplied);
			}
		} catch (RuntimeException | Error failure) {
			before.restore(failure);
			throw failure;
		} finally {
			batchUpdate.endIfNeeded();
		}
		return changed;
	}

	/**
	 * Replaces one resource assignment as a single model and Undo transaction.
	 *
	 * <p>Microsoft Project keeps the source assignment when it contains actual
	 * work and gives the selected replacement resources the source's remaining
	 * work.  A source without actual work is removed, which preserves the legacy
	 * remove-then-assign behavior without exposing that two-step implementation
	 * to callers.</p>
	 *
	 * @return assignments created for replacement resources; empty when no
	 *         usable replacement was supplied
	 */
	public List<Assignment> replaceAssignment(Assignment source,
			Collection<? extends Resource> replacementResources, Object eventSource, boolean undo) {
		if (source == null) throw new IllegalArgumentException("A replacement requires a normal-task assignment");
		return replaceAssignments(List.of(source), replacementResources, eventSource, undo);
	}

	/** Indicates an ordinary replacement could not preserve the work and scheduling information. */
	public static final class ReplacementCannotPreserveException extends IllegalArgumentException {
		private static final long serialVersionUID = 1L;
		ReplacementCannotPreserveException(String message) { super(message); }
	}

	/** Checks the whole selection before the dialog acquires any collaboration locks. */
	public boolean canReplaceAssignments(Collection<? extends Assignment> sources,
			Collection<? extends Resource> replacements) {
		if (sources.isEmpty()) return false;
		if (!(sources.iterator().next().getTask() instanceof NormalTask first))
			throw new IllegalArgumentException("A replacement requires a normal-task assignment");
		return !prepareOrdinaryReplacements(first.getProject(), sources, replacements).isEmpty();
	}

	/** Applies the selected tasks' ordinary Replace as one transaction, or leaves them all unchanged. */
	public List<Assignment> replaceAssignments(Collection<? extends Assignment> sources,
			Collection<? extends Resource> replacementResources, Object eventSource, boolean undo) {
		if (sources.isEmpty()) return List.of();
		if (!(sources.iterator().next().getTask() instanceof NormalTask first))
			throw new IllegalArgumentException("A replacement requires a normal-task assignment");
		Project project = first.getProject();
		ResourcePool pool = project.getResourcePool();
		if (project.isSharedResourcePoolUnresolved()) return List.of();
		var initialPlans = prepareOrdinaryReplacements(project, sources, replacementResources);
		if (initialPlans.isEmpty()) return List.of();
		// Limit the authorized selection to the plans the lock request covers.
		var selected = initialPlans.stream().map(OrdinaryAssignmentReplacement::source).toList();
		var committed = new LinkedHashMap<NormalTask, List<Assignment>>();
		Supplier<List<Assignment>> edit = () -> runOrdinaryReplacement(project, pool, selected, replacementResources,
			eventSource, undo, committed, null);
		var session = project.getCollaborationSession();
		if (session == null) return edit.get();

		try {
			var tasks = initialPlans.stream().map(OrdinaryAssignmentReplacement::task).toList();
			return session.runWithTaskEditLocks(tasks, edit, task ->
				committed.getOrDefault(task, List.of()).stream()
					.anyMatch(assignment -> ((NormalTask) task).findAssignment(assignment.getResource()) == assignment));
		} catch (CollaborationLockUnavailableException unavailable) {
			throw new ReplacementCannotPreserveException(Messages.getString("Message.replaceCollaborationLockBusy"));
		}
	}

	private List<Assignment> runOrdinaryReplacement(Project project, ResourcePool pool, List<Assignment> selected,
			Collection<? extends Resource> replacementResources, Object eventSource, boolean undo,
			Map<NormalTask, List<Assignment>> committed, Consumer<Assignment> validateBeforePublication) {
		List<Object> refresh = resourceRefreshObjects(replacementResources);
		for (Assignment source : selected) refresh.add(source.getResource());
		return project.runAtomicModelCommand(markApplied -> {
			var plans = prepareOrdinaryReplacements(project, selected, replacementResources);
			var tasks = plans.stream().map(OrdinaryAssignmentReplacement::task).toList();
			return Task.withStagedAssignmentDirtyMarks(tasks, () -> {
				var created = applyOrdinaryReplacements(project, pool, tasks, plans, eventSource, undo, markApplied,
					validateBeforePublication);
				// Exact identities, recorded after model validation but before observer publication.
				for (Assignment assignment : created)
					committed.computeIfAbsent((NormalTask) assignment.getTask(), ignored -> new ArrayList<>()).add(assignment);
				return created;
			});
		}, answer -> !answer.isEmpty(), answer -> answer,
			List.of(new Project.AdditionalObjectEventManager(pool.getObjectEventManager(), pool, pool, refresh)));
	}

	private List<OrdinaryAssignmentReplacement> prepareOrdinaryReplacements(Project project,
			Collection<? extends Assignment> sources, Collection<? extends Resource> replacements) {
		List<OrdinaryAssignmentReplacement> plans = new ArrayList<>();
		Set<NormalTask> tasks = new LinkedHashSet<>();
		for (Assignment source : sources) {
			if (!(source.getTask() instanceof NormalTask task) || task.getProject() != project)
				throw new IllegalArgumentException("Replace accepts one project at a time");
			if (!task.isAssignable()) continue;
			if (task.findAssignment(source.getResource()) != source)
				throw new IllegalArgumentException("The source assignment is no longer attached to its task");
			var targets = replacementResourcesFor(source, replacements, false);
			var plan = OrdinaryAssignmentReplacement.prepare(source, targets);
			if (plan == null) continue;
			if (!tasks.add(task)) throw new IllegalArgumentException("Replace accepts one source per task");
			plans.add(plan);
		}
		return plans;
	}

	private List<Assignment> applyOrdinaryReplacements(Project project, ResourcePool pool, List<NormalTask> tasks,
			List<OrdinaryAssignmentReplacement> plans, Object eventSource, boolean undo, Runnable markApplied,
			Consumer<Assignment> validateBeforePublication) {
		if (plans.isEmpty()) return List.of();
		AssignmentModelState before = AssignmentModelState.capture(tasks);
		Map<Assignment, Object> details = new LinkedHashMap<>();
		for (var plan : plans) {
			details.put(plan.source(), plan.source().backupDetail());
			for (var peer : plan.peers()) details.put(peer.assignment(), peer.detail());
		}
		List<Assignment> result = new ArrayList<>();
		BatchUpdate batch = new BatchUpdate();
		try {
			try {
				batch.beginIfNeeded(plans.getFirst().task(), tasks, pool, this, undo, false);
				if (undo) batch.postAssignmentDetailBefore(details);
				markApplied.run();
				for (var plan : plans) {
					var task = plan.task();
					var source = plan.source();
					if (plan.effortDriven()) task.setEffortDriven(false);
					try {
						if (plan.actualWork() > 0L) source.retainOnlyRecordedWorkForResourceMove();
						else if (!source.isDefault()) removeInternal(source, true, eventSource, new NodeUndoInfo(undo));
						for (var allocation : plan.allocations()) {
							Assignment replacement = newAssignment(task, allocation.resource(), allocation.units(), 0L,
								eventSource, new NodeUndoInfo(undo));
							if (replacement == null) throw OrdinaryAssignmentReplacement.cannotPreserve();
							allocation.apply(replacement);
							result.add(replacement);
						}
						for (var peer : plan.peers()) peer.assignment().restoreDetail(peer.detail());
					} finally {
						if (plan.effortDriven()) task.setEffortDriven(true);
					}
				}
				if (undo) {
					List<Assignment> all = new ArrayList<>(details.keySet());
					all.addAll(result);
					batch.queueAssignmentDetailAfter(all);
				}
			} finally {
				batch.endIfNeeded();
			}
			project.recalculate();
			for (var plan : plans) plan.verify();
			// Validate the settled schedule before observers see the staged replacement.
			if (validateBeforePublication != null && !result.isEmpty()) validateBeforePublication.accept(result.getFirst());
		} catch (RuntimeException | Error failure) {
			try {
				// Generic assignment snapshots restore the graph but do not own these task switches.
				// Restore the scheduling policy before reattaching and recalculating the old graph.
				for (var plan : plans) {
					NormalTask task = plan.task();
					task.setSchedulingType(plan.schedulingType());
					task.setEffortDriven(plan.effortDriven());
					task.setIgnoreResourceCalendar(plan.ignoreResourceCalendar());
				}
				before.restore(failure);
				try {
					project.recalculate();
				} finally {
					before.restoreAssignmentDirtyFlags();
				}
			} catch (RuntimeException | Error rollbackFailure) {
				if (rollbackFailure != failure) failure.addSuppressed(rollbackFailure);
			}
			throw failure;
		}
		return List.copyOf(result);
	}

	/**
	 * Moves one assignment between Team Planner rows while retaining its allocation
	 * settings before work begins and leaving other assignees' allocations alone.
	 * Actual and remaining work follow the same rules as Assign Resources → Replace.
	 */
	public Assignment moveAssignmentToResource(Assignment source, Resource replacement, Object eventSource,
			Consumer<Assignment> validateBeforePublication) {
		if (!resourceMoveIsApplicable(source, replacement)) return source;
		var created = replaceAssignment(source, List.of(replacement), eventSource, true, true, validateBeforePublication);
		return created.isEmpty() ? source : created.getFirst();
	}

	/**
	 * Applies a row-only drop with no implicit date search. Reuse the ordinary
	 * command's exact remaining-work window when it can carry the recorded
	 * assignment; keep Team Planner's independent shapes on the existing path.
	 * The Team Planner caller owns the task lease and any outer Undo session.
	 */
	public Assignment moveAssignmentBetweenResourceRows(Assignment source, Resource replacement, Object eventSource) {
		return moveAssignmentBetweenResourceRows(source, replacement, eventSource, null);
	}

	/**
	 * Same as {@link #moveAssignmentBetweenResourceRows(Assignment, Resource, Object)}, and runs
	 * {@code validateBeforePublication} on the settled destination before observers see it. A
	 * rejection rolls the whole move back.
	 */
	public Assignment moveAssignmentBetweenResourceRows(Assignment source, Resource replacement, Object eventSource,
			Consumer<Assignment> validateBeforePublication) {
		if (!resourceMoveIsApplicable(source, replacement, true)) return source;
		if (!canUseOrdinaryRecordedWorkWindow(source, replacement))
			return moveAssignmentToResource(source, replacement, eventSource, validateBeforePublication);

		Project project = ((NormalTask) source.getTask()).getProject();
		var created = runOrdinaryReplacement(project, project.getResourcePool(), List.of(source),
			List.of(replacement), eventSource, true, new LinkedHashMap<>(), validateBeforePublication);
		return created.isEmpty() ? source : created.getFirst();
	}

	private static boolean canUseOrdinaryRecordedWorkWindow(Assignment source, Resource replacement) {
		if (source.getActualWork(null) <= 0L || source.isDefault()
				|| replacement == ResourceImpl.getUnassignedInstance()) return false;
		try {
			return OrdinaryAssignmentReplacement.prepare(source, List.of(replacement)) != null;
		} catch (ReplacementCannotPreserveException notRepresentableByReplace) {
			return false;
		}
	}

	/**
	 * Validates a planned single-resource move without editing task or lock state.
	 * Returns false for an already satisfied destination or no transferable work.
	 */
	public boolean resourceMoveIsApplicable(Assignment source, Resource replacement) {
		return resourceMoveIsApplicable(source, replacement, false);
	}

	/** Row-only callers may use the native-representable ordinary work window. */
	public boolean resourceMoveIsApplicable(Assignment source, Resource replacement, boolean rowOnly) {
		if (source == null || replacement == null || !(source.getTask() instanceof NormalTask task)
				|| !task.isAssignable() || task.findAssignment(source.getResource()) != source
				|| task.getOwningProject() == null || task.getOwningProject().isSharedResourcePoolUnresolved())
			throw new IllegalArgumentException("The selected assignment cannot be changed");
		if (replacement.equals(source.getResource()) || task.findAssignment(replacement) != null) return false;
		Resource unassigned = ResourceImpl.getUnassignedInstance();
		long actualWork = source.getActualWork(null);
		boolean hasHistory = actualWork > 0L || source.getActualCost(null) != 0D
			|| source.getActualStart() > 0L || source.getActualFinish() > 0L
			|| source.hasOrdinaryReplacementTimesheetHistory();
		if (replacement == unassigned) {
			if (hasHistory || task.getAssignments().size() != 1)
				throw new IllegalArgumentException("A task with recorded work or other assignees cannot be moved to Unassigned");
			requireSimplePlannedAllocation(source, replacement);
			return true;
		}
		ResourcePool pool = resourcePoolOf(replacement);
		if (pool == null || pool != task.getProject().getResourcePool())
			throw new IllegalArgumentException("Replacement resources must belong to the task project resource pool");
		if (hasHistory && (source.isDefault() || actualWork == 0L))
			throw new IllegalArgumentException("This assignment's recorded history cannot be transferred safely");
		long workToMove = source.getRemainingWork();
		if (hasHistory && workToMove <= 0L) return false;
		if (source.isDefault() && task.getWork(null) != source.getWork(null))
			throw new IllegalArgumentException(Messages.getString("Message.teamPlannerUnassignedWorkMismatch"));
		if (workToMove > 0L && workToMove < MINIMUM_MPO_ASSIGNMENT_WORK
				&& !(rowOnly && canUseOrdinaryRecordedWorkWindow(source, replacement)))
			throw new IllegalArgumentException(Messages.getString("Message.teamPlannerSubMinuteHandover"));
		if (hasHistory && !source.supportsRecordedCostHandover())
			throw new IllegalArgumentException("This assignment's recorded costs would change after a handover");
		if (!hasHistory) requireSimplePlannedAllocation(source, replacement);
		return true;
	}

	private void requireSimplePlannedAllocation(Assignment source, Resource replacement) {
		if (!source.supportsPlannedWorkHandover() || !replacement.isLabor())
			throw new IllegalArgumentException("This assignment's planned work profile cannot be transferred safely");
	}

	private List<Assignment> replaceAssignment(Assignment source,
			Collection<? extends Resource> replacementResources, Object eventSource, boolean undo,
			boolean preserveAllocations, Consumer<Assignment> validateBeforePublication) {
		if (source == null || !(source.getTask() instanceof NormalTask))
			throw new IllegalArgumentException("A replacement requires a normal-task assignment");
		NormalTask task = (NormalTask) source.getTask();
		Project commandProject = task.getProject();
		ResourcePool commandPool = commandProject.getResourcePool();
		if (commandProject != null && commandPool != null) {
			List<Object> refreshObjects = resourceRefreshObjects(replacementResources);
			refreshObjects.add(source.getResource());
			AssignmentMutationResult result = commandProject.runAtomicModelCommand(
				markApplied -> replaceAssignmentInternal(source, replacementResources, eventSource, undo,
					preserveAllocations, validateBeforePublication, markApplied),
				AssignmentMutationResult::changed, AssignmentMutationResult::withFacts,
				List.of(new Project.AdditionalObjectEventManager(commandPool.getObjectEventManager(), commandPool, commandPool,
					refreshObjects)));
			return result.assignments();
		}
		return replaceAssignmentInternal(source, replacementResources, eventSource, undo, preserveAllocations,
			validateBeforePublication, null).assignments();
	}


	private AssignmentMutationResult replaceAssignmentInternal(Assignment source,
			Collection<? extends Resource> replacementResources, Object eventSource, boolean undo,
			boolean preserveAllocations, Consumer<Assignment> validateBeforePublication, Runnable markApplied) {
		NormalTask task = (NormalTask) source.getTask();
		if (task.findAssignment(source.getResource()) != source)
			throw new IllegalArgumentException("The source assignment is no longer attached to its task");
		if (!task.isAssignable() || (preserveAllocations
				&& !resourceMoveIsApplicable(source, replacementResources.iterator().next())))
			return new AssignmentMutationResult(List.of(), false);
		List<Resource> replacements = replacementResourcesFor(source, replacementResources, preserveAllocations);
		if (replacements.isEmpty())
			return new AssignmentMutationResult(List.of(), false);

		if (preserveAllocations)
			return task.withStagedAssignmentDirtyMarks(() -> replaceValidatedAssignment(source, replacements,
				eventSource, undo, true, validateBeforePublication, markApplied));
		return replaceValidatedAssignment(source, replacements, eventSource, undo, false, null, markApplied);
	}

	private AssignmentMutationResult replaceValidatedAssignment(Assignment source, List<Resource> replacements,
			Object eventSource, boolean undo, boolean preserveAllocations, Consumer<Assignment> validateBeforePublication,
			Runnable markApplied) {
		NormalTask task = (NormalTask) source.getTask();
		ResourcePool resourcePool = resourcePoolOf(replacements.get(0));
		BatchUpdate batchUpdate = new BatchUpdate();
		List<Assignment> created = new ArrayList<Assignment>(replacements.size());
		int detailCapacity = undo ? replacements.size() + 1 : 0;
		Map<Assignment, Object> detailBefore = LinkedHashMap.newLinkedHashMap(detailCapacity);
		if (undo) {
			detailBefore.put(source, source.backupDetail());
			if (preserveAllocations) {
				// The structural edits recalculate on Undo/Redo under the user's
				// scheduling settings. Restore the unaffected allocations last as well.
				for (Object value : task.getAssignments()) {
					Assignment current = (Assignment) value;
					if (current != source) detailBefore.put(current, current.backupDetail());
				}
			}
		}
		AssignmentModelState modelBefore = AssignmentModelState.capture(List.of(task));
		boolean sourceHasActualWork = source.getActualWork(null) > 0L;
		long sourceActualWork = source.getActualWork(null);
		long sourceActualStart = preserveAllocations && sourceHasActualWork ? source.getActualStart() : 0L;
		long sourceStop = preserveAllocations && sourceHasActualWork ? source.getStop() : 0L;
		boolean hasImportedActualProfile = preserveAllocations && source.hasImportedTimephasedWork();
		double sourceActualCost = preserveAllocations && sourceHasActualWork ? source.getActualCost(null) : 0D;
		long sourceRemainingWork = source.getRemainingWork();
		long sourceRemainingDuration = preserveAllocations ? source.getRemainingDuration() : 0L;
		var sourcePlannedContour = preserveAllocations && !sourceHasActualWork ? source.getWorkContourTypeKind() : null;
		double replacementUnits = preserveAllocations && !sourceHasActualWork ? source.getUnits() : 1.0D;
		long replacementDelay = preserveAllocations && !sourceHasActualWork ? source.getDelay() : 0L;
		boolean effortDriven = task.isEffortDriven();
		boolean changed = false;
		boolean recalculating = false;
		try {
			try {
				// Assignment detail state is authoritative for replacement; the generic
				// task snapshot would overwrite it during undo.
				batchUpdate.beginIfNeeded(task, List.of(task), resourcePool, this, undo, false);
				if (undo)
					batchUpdate.postAssignmentDetailBefore(detailBefore);
				if (markApplied != null) markApplied.run();
				changed = true;
				if (preserveAllocations && effortDriven) task.setEffortDriven(false);
				// A clean default assignment is promoted by addAssignment itself,
				// which inherits its dates and planned work before removing it.
				if (!sourceHasActualWork && !(preserveAllocations && source.isDefault()))
					removeInternal(source, true, eventSource, new NodeUndoInfo(undo));
				for (int index = 0; index < replacements.size(); index++) {
					Resource target = replacements.get(index);
					Assignment replacement;
					if (preserveAllocations && target == ResourceImpl.getUnassignedInstance()) {
						// Removing the last real assignment creates the standard
						// default assignment. Reuse it instead of replacing it again.
						replacement = task.findAssignment(target);
						if (replacement == null) throw new IllegalStateException("Missing default assignment after resource move");
						replacement.forceUnits(replacementUnits);
						replacement.setDelay(replacementDelay);
					} else {
						replacement = newAssignment(task, target, replacementUnits, replacementDelay, eventSource, new NodeUndoInfo(undo));
					}
					if (replacement == null) {
						if (preserveAllocations) throw new IllegalArgumentException("The destination could not be assigned");
						continue;
					}
					if (undo)
						detailBefore.put(replacement, replacement.backupDetail());
					if (sourceHasActualWork) {
						// A replacement starts at zero actuals, so its planned work is also total Work.
						long share = replacementWorkShare(sourceRemainingWork, replacements.size(), index);
						if (preserveAllocations) replacement.setPlannedWorkForResourceHandover(share);
						else replacement.setWork(share, null);
					} else if (preserveAllocations) {
						// A short allocation can have larger units than its peer on the same task.
						// Reusing those units with the whole task span would multiply its planned work.
						replacement.adjustRemainingDuration(sourceRemainingDuration, false);
						if (replacement.getWorkContourTypeKind() != sourcePlannedContour)
							replacement.setWorkContourTypeKind(sourcePlannedContour);
					}
					created.add(replacement);
				}
				if (sourceHasActualWork) {
					if (preserveAllocations) {
						source.retainOnlyRecordedWorkForResourceMove();
					} else {
						// Keep the ordinary Replace contract unchanged for other callers.
						source.setWork(sourceActualWork, null);
					}
				}
				if (undo)
					batchUpdate.queueAssignmentDetailAfter(detailBefore.keySet());
			} finally {
				if (preserveAllocations && changed && effortDriven) task.setEffortDriven(true);
				batchUpdate.endIfNeeded();
			}
			if (preserveAllocations) {
				// Validate the settled schedule, not the transient assignment fields while
				// effort-driven redistribution and scheduler updates are suspended.
				recalculating = true;
				task.getOwningProject().recalculate();
				Assignment destination = created.getFirst();
				if (sourceHasActualWork) {
					if (source.getActualWork(null) != sourceActualWork || source.getRemainingWork() != 0L
							|| (sourceActualStart > 0L && source.getActualStart() != sourceActualStart)
							|| (!hasImportedActualProfile && source.getStop() != sourceStop)
							|| destination.getActualWork(null) != 0L || destination.getRemainingWork() != sourceRemainingWork)
						throw new IllegalArgumentException("The move could not preserve recorded and remaining work");
					if (Double.compare(source.getActualCost(null), sourceActualCost) != 0
							|| destination.getActualCost(null) != 0D)
						throw new IllegalArgumentException("This assignment's recorded costs would change after a handover");
				} else if (destination.getRemainingWork() != sourceRemainingWork
						|| destination.getRemainingDuration() != sourceRemainingDuration
						|| Double.compare(destination.getUnits(), replacementUnits) != 0
						|| destination.getDelay() != replacementDelay) {
					throw new IllegalArgumentException("The move could not preserve the planned allocation");
				}
				if (validateBeforePublication != null) validateBeforePublication.accept(destination);
			}
		} catch (RuntimeException | Error failure) {
			try {
				modelBefore.restore(failure);
				if (recalculating) task.getOwningProject().recalculate();
			} catch (RuntimeException | Error rollbackFailure) {
				if (rollbackFailure != failure) failure.addSuppressed(rollbackFailure);
			}
			throw failure;
		}
		return new AssignmentMutationResult(List.copyOf(created), changed);
	}

	private List<Object> resourceRefreshObjects(Collection<?> resources) {
		List<Object> refreshObjects = new ArrayList<>();
		if (resources != null)
			for (Object resource : resources)
				if (resource instanceof Resource) refreshObjects.add(resource);
		return refreshObjects;
	}

	private record AssignmentMutationResult(List<Assignment> assignments, boolean changed) {
		AssignmentMutationResult withFacts() {
			return new AssignmentMutationResult(assignments, true);
		}
	}

	private List<Resource> replacementResourcesFor(Assignment source,
			Collection<? extends Resource> replacementResources, boolean preserveAllocations) {
		if (replacementResources == null)
			return List.of();
		Project sourceProject = ((NormalTask) source.getTask()).getProject();
		ResourcePool resourcePool = null;
		Set<Resource> unique = LinkedHashSet.newLinkedHashSet(replacementResources.size());
		for (Resource resource : replacementResources) {
			if (resource == null || resource == source.getResource()
					|| ((NormalTask) source.getTask()).findAssignment(resource) != null)
				continue;
			if (preserveAllocations && resource == ResourceImpl.getUnassignedInstance())
				return List.of(resource); // validated as a single eligible destination inside the project command
			if (resourcePoolOf(resource) == null || resourcePoolOf(resource) != sourceProject.getResourcePool())
				throw new IllegalArgumentException("Replacement resources must belong to the task project resource pool");
			if (resourcePool == null)
				resourcePool = resourcePoolOf(resource);
			else if (resourcePool != resourcePoolOf(resource))
				throw new IllegalArgumentException("A replacement must use one resource pool");
			unique.add(resource);
		}
		return List.copyOf(unique);
	}

	private long replacementWorkShare(long totalRemainingWork, int replacementCount, int replacementIndex) {
		long base = totalRemainingWork / replacementCount;
		long remainder = totalRemainingWork % replacementCount;
		return base + (replacementIndex < remainder ? 1L : 0L);
	}

	private ResourcePool resourcePoolOf(Resource resource) {
		return resource.getDocument() instanceof ResourcePool ? (ResourcePool) resource.getDocument() : null;
	}

	private boolean batchAssignResources(NormalTask task, Collection<?> resources, double units, long delay,
			Object eventSource, boolean undo, Runnable markApplied) {
		boolean taskHadNoRealAssignments = !task.hasRealAssignments() || !task.hasLaborAssignment();
		TaskState taskState = preserveTaskState(task, taskHadNoRealAssignments);
		Set<Resource> assignedResources = getAssignedResources(task);
		boolean changed = false;
		try {
			for (Object resourceObject : resources) {
				Resource resource = (Resource) resourceObject;
				if (assignedResources.contains(resource)) {
					continue;
				}
				if (markApplied != null) markApplied.run();
				Assignment assignment = newAssignment(task, resource, units, delay, eventSource,
					new NodeUndoInfo(undo));
				if (assignment != null) {
					changed = true;
					if (!resource.isLabor()) {
						assignment.setRateUnit(TimeUnit.NON_TEMPORAL);
					}
					assignedResources.add(resource);
				}
			}
		} finally {
			taskState.restore(task);
		}
		return changed;
	}

	private Set<Resource> getAssignedResources(NormalTask task) {
		Set<Resource> assignedResources = new HashSet<Resource>(task.getAssignments().size());
		for (Object existing : task.getAssignments()) {
			assignedResources.add(((Assignment) existing).getResource());
		}
		return assignedResources;
	}

	private TaskState preserveTaskState(NormalTask task, boolean batchWillTouchScheduling) {
		if (!batchWillTouchScheduling) {
			return TaskState.noop();
		}
		TaskState state = new TaskState(task.getSchedulingType(), task.isEffortDriven());
		task.setSchedulingType(SchedulingType.Kind.FIXED_DURATION);
		task.setEffortDriven(false);
		return state;
	}

	private static final class BatchUpdate {
		private Project transactionProject;
		private int transactionId;
		private ResourcePool transactionResourcePool;
		private int resourceTransactionId;
		private Collection<Assignment> queuedDetailAssignments;

		void beginIfNeeded(NormalTask task, Collection<?> tasks, ResourcePool resourcePool, AssignmentService service, boolean undo) {
			beginIfNeeded(task, tasks, resourcePool, service, undo, true);
		}

		void beginIfNeeded(NormalTask task, Collection<?> tasks, ResourcePool resourcePool, AssignmentService service,
				boolean undo, boolean captureScheduleBackup) {
			if (!undo) {
				return;
			}
			if (transactionId != 0) {
				return;
			}
			transactionProject = task.getProject();
			transactionProject.beginUndoUpdate();
			try {
				transactionId = transactionProject.fireMultipleTransaction(0, true);
			} catch (RuntimeException | Error failure) {
				transactionProject.endUndoUpdate();
				transactionProject = null;
				throw failure;
			}
			transactionResourcePool = resourcePool;
			if (transactionResourcePool != null)
				resourceTransactionId = transactionResourcePool.fireMultipleTransaction(0, true);
			if (captureScheduleBackup)
				transactionProject.getUndoController().getEditSupport().postEdit(new ScheduleBackupEdit(tasks, service));
		}

		void endIfNeeded() {
			if (transactionId == 0) {
				return;
			}
			if (transactionResourcePool != null)
				transactionResourcePool.fireMultipleTransaction(resourceTransactionId, false);
			transactionProject.fireMultipleTransaction(transactionId, false);
			if (queuedDetailAssignments != null) {
				Map<Assignment, Object> after = new LinkedHashMap<>();
				for (Assignment assignment : queuedDetailAssignments) {
					after.put(assignment, assignment.backupDetail());
				}
				postAssignmentDetailAfter(after);
			}
			transactionProject.endUndoUpdate();
		}

		void postAssignmentDetailBefore(Map<Assignment, Object> before) {
			if (transactionId != 0 && !before.isEmpty())
				transactionProject.getUndoController().getEditSupport()
					.postEdit(new AssignmentDetailStateEdit(before, Map.of()));
		}

		void postAssignmentDetailAfter(Map<Assignment, Object> after) {
			if (transactionId != 0 && !after.isEmpty())
				transactionProject.getUndoController().getEditSupport()
					.postFinalEdit(new AssignmentDetailStateEdit(Map.of(), after));
		}

		void queueAssignmentDetailAfter(Collection<Assignment> assignments) {
			queuedDetailAssignments = assignments;
		}
	}

	private static final class TaskState {
		private final int schedulingType;
		private final boolean effortDriven;

		private TaskState(int schedulingType, boolean effortDriven) {
			this.schedulingType = schedulingType;
			this.effortDriven = effortDriven;
		}

		static TaskState noop() {
			return new TaskState(-1, false);
		}

		void restore(NormalTask task) {
			if (schedulingType == -1) {
				return;
			}
			task.setSchedulingType(schedulingType);
			task.setEffortDriven(effortDriven);
		}
	}

	/** Captures the assignment graph and task state needed to compensate a failed batch. */
	private static final class AssignmentModelState {
		private final Map<NormalTask, AssignmentTaskState> tasks = new java.util.IdentityHashMap<>();
		private final Map<Assignment, AssignmentRollbackState> assignmentDetails = new java.util.IdentityHashMap<>();
		private final List<Assignment> originalAssignments = new ArrayList<>();
		private final Set<Assignment> originalAssignmentIdentities = java.util.Collections.newSetFromMap(
			new java.util.IdentityHashMap<>());

		static AssignmentModelState capture(Collection<?> taskObjects) {
			AssignmentModelState state = new AssignmentModelState();
			for (Object value : taskObjects) {
				NormalTask task = (NormalTask) value;
				state.tasks.computeIfAbsent(task, current -> new AssignmentTaskState(current.backupDetail(),
					(TaskSnapshot) current.getCurrentSnapshot(), List.copyOf(current.getAssignments())));
				for (Object assignmentObject : task.getAssignments()) {
					Assignment assignment = (Assignment) assignmentObject;
					if (state.originalAssignmentIdentities.add(assignment)) state.originalAssignments.add(assignment);
					state.assignmentDetails.putIfAbsent(assignment,
						new AssignmentRollbackState(assignment.backupDetail(), assignment.isDirty()));
				}
			}
			return state;
		}

		void restoreAssignmentDirtyFlags() {
			assignmentDetails.forEach((assignment, saved) -> assignment.restoreDirtyAfterRollback(saved.dirty()));
		}

		void restore(Throwable failure) {
			Throwable rollbackFailure = null;
			for (NormalTask task : tasks.keySet()) {
				List<Assignment> current = new ArrayList<>();
				for (Object value : task.getAssignments()) current.add((Assignment) value);
				for (Assignment assignment : current) {
					if (originalAssignmentIdentities.contains(assignment)) continue;
					Resource resource = assignment.getResource();
					try { if (task.findAssignment(resource) == assignment) task.removeAssignment(assignment); }
					catch (RuntimeException | Error problem) { rollbackFailure = appendFailure(rollbackFailure, problem); }
					try { if (resource.findAssignment(task) == assignment) resource.removeAssignment(assignment); }
					catch (RuntimeException | Error problem) { rollbackFailure = appendFailure(rollbackFailure, problem); }
				}
			}
			for (Assignment assignment : originalAssignments) {
				NormalTask task = (NormalTask) assignment.getTask();
				Resource resource = assignment.getResource();
				try {
					if (task.findAssignment(resource) != assignment || resource.findAssignment(task) != assignment)
						assignment.setTaskAndResource(task, resource);
					if (task.findAssignment(resource) != assignment) task.addAssignment(assignment);
				} catch (RuntimeException | Error problem) { rollbackFailure = appendFailure(rollbackFailure, problem); }
				try { if (resource.findAssignment(task) != assignment) resource.addAssignment(assignment); }
				catch (RuntimeException | Error problem) { rollbackFailure = appendFailure(rollbackFailure, problem); }
			}
			for (Map.Entry<Assignment, AssignmentRollbackState> entry : assignmentDetails.entrySet()) {
				try {
					entry.getKey().restoreDetail(entry.getValue().detail());
					entry.getKey().restoreDirtyAfterRollback(entry.getValue().dirty());
				} catch (RuntimeException | Error problem) { rollbackFailure = appendFailure(rollbackFailure, problem); }
			}
			for (Map.Entry<NormalTask, AssignmentTaskState> entry : tasks.entrySet()) {
				try {
					NormalTask task = entry.getKey();
					AssignmentTaskState saved = entry.getValue();
					AssociationList assignments = task.getAssignments();
					// Restoring a removed assignment appends it. The snapshot then restores detail
					// by list position, so restore the original order before that replay.
					assignments.clear();
					assignments.addAll(saved.assignmentOrder());
					task.restoreDetail(null, saved.detail(), true, saved.snapshot());
				} catch (RuntimeException | Error problem) { rollbackFailure = appendFailure(rollbackFailure, problem); }
			}
			if (rollbackFailure != null) appendFailure(failure, rollbackFailure);
		}
	}

	private record AssignmentRollbackState(Object detail, boolean dirty) { }

	private record AssignmentTaskState(Object detail, TaskSnapshot snapshot,
			List<Association> assignmentOrder) { }


/**
 * When importing, we don't update or recalculate duration
 * @param task
 * @param resource
 * @param units
 * @param delay
 * @param eventSource
 * @return
 */	
	public Assignment newAssignment(NormalTask task, Resource resource, double units, long delay, Object eventSource,boolean undo) {
		if (task == null || resource == null) throw new IllegalArgumentException("A task and resource are required");
		Project project = task.getProject();
		ResourcePool pool = resourcePoolOf(resource);
		return runAssignmentCommand(project, pool, List.of(task), List.of(resource), project != null && project.isInitialized() || eventSource != null, markApplied -> {
			if (!task.isAssignable()) return null;
			markApplied.run();
			Assignment assignment = newAssignment(task, resource, units, delay, eventSource, new NodeUndoInfo(undo));
			if (assignment != null && eventSource == null && project != null && project.isInitialized())
				publishSilentAssignmentRefresh(project, task, pool, resource);
			return assignment;
		}, java.util.Objects::nonNull, result -> result);
	}
	private Assignment newAssignment(NormalTask task, Resource resource, double units, long delay, Object eventSource, NodeUndoInfo undoInfo) {
		Assignment assignment = Assignment.getInstance(task, resource, units, delay);
		if (!connectInternal(assignment,eventSource,undoInfo))
			return null;
		// NormalTask.addAssignment may copy the default assignment's fields. Apply
		// the caller-provided delay after that normalization so it is not lost.
		if (delay != 0L)
			assignment.setDelay(delay);
		return assignment;
	}
	public Assignment newAssignment(NormalTask task, Resource resource, double units, long delay, Object eventSource) {
		return newAssignment(task,resource,units,delay,eventSource,true);
	}
		
	public boolean connect(Assignment assignment, Object eventSource) {
		return connect(assignment, eventSource,true);
	}
	public boolean connect(Assignment assignment, Object eventSource,boolean undo) {
		if (!connect(assignment,eventSource,new NodeUndoInfo(undo)))
			return false;
		return true;
	}
	public boolean connect(Node node, Object eventSource, boolean undo) {
		return connect((Assignment)node.getImpl(),eventSource,new NodeUndoInfo(node,undo));
	}
	public boolean connect(Assignment assignment, Object eventSource, NodeUndoInfo undo) {
		if (assignment == null) return false;
		NormalTask task = (NormalTask)assignment.getTask();
		Project project = task.getProject();
		Resource resource = assignment.getResource();
		ResourcePool pool = resourcePoolOf(resource);
		return runAssignmentCommand(project, pool, List.of(task), List.of(resource), project != null && project.isInitialized() || eventSource != null, markApplied -> {
			if (!task.isAssignable()) return false;
			markApplied.run();
			boolean connected = connectInternal(assignment, eventSource, undo);
			if (eventSource == null && project != null && project.isInitialized()) publishSilentAssignmentRefresh(project, task, pool, resource);
			return connected;
		}, Boolean.TRUE::equals, result -> result);
	}

	/** Preflight a single Resource Names edit against the still-connected implicit assignment. */
	static boolean canTransferRecordedWork(NormalTask task, Assignment prior, Assignment target) {
		long actual = prior.getActualWork(null);
		long remaining = prior.getRemainingWork();
		double units = target.getUnits();
		if (!task.isNormal() || task.isManuallyScheduled() || task.isReverseScheduled() || task.isInactiveTask()
				|| !task.getTaskSplitIntervals().isEmpty() || task.getAssignments().size() != 1
				|| !target.isInitialized() || !target.isLabor() || !target.isTemporal()
				|| !prior.isFlatOrdinaryReplacementSource() || prior.getImportedAggregateWork() != null
				|| prior.hasOrdinaryReplacementTimesheetHistory() || prior.getDelay() != 0L
				|| prior.getUnits() != 1D || prior.getActualCost(null) != 0D
				|| actual <= 0L || remaining <= 0L || actual != prior.getActualDuration()
				|| actual != task.getActualWork(null) || remaining != task.getRemainingWork(null)
				|| actual + remaining != task.getWork(null)
				|| !(units > 0D) || !Double.isFinite(units) || units != Math.round(units * 10_000D) / 10_000D)
			return false;

		// PersonalContourBucket.adjustWork scales the duration and divides the old rate by
		// the same multiplier. Check both operations, including rounding to native seconds.
		double multiplier = 1D / units;
		long duration = (long) (remaining * multiplier);
		if (duration <= 0L || duration % 1000L != 0L || (long) (duration * (1D / multiplier)) != remaining
				|| remaining % 1000L != 0L || actual % 1000L != 0L || prior.getStart() % 1000L != 0L
				|| prior.getStop() % 1000L != 0L) return false;

		if (!target.isDefault()) {
			for (Object entry : target.getResource().getCostRateTable(prior.getCostRateIndexKind()).getList()) {
				if (entry instanceof CostRate rate && rate.getStart() < prior.getStop() && rate.getEnd() > prior.getStart()
						&& (rate.getCostPerUse() != 0D || rate.getStandardRate().getValue() != 0D)) return false;
			}
		}
		// The live assignment resolver may turn on Ignore Resource Calendar and
		// issue a warning. A preview must only check the intersection, including
		// for a prospective new resource using the pool's default calendar.
		var resourceCalendar = target.isDefault() ? task.getProject().getResourcePool().getDefaultCalendar()
				: target.getResource().getEffectiveWorkCalendar();
		try {
			var destination = OrdinaryAssignmentReplacement.destinationCalendar(task, resourceCalendar);
			long start = prior.getStart();
			long stop = prior.getStop();
			return destination != null && destination.adjustInsideCalendar(start, false) == start
					&& destination.compare(stop, start, false) == actual
					&& (destination.add(start, actual, true) == stop || destination.add(start, actual, false) == stop);
		} catch (ReplacementCannotPreserveException incompatible) {
			return false;
		}
	}

	// The Resource Names editor replaces a task's implicit assignment. A native
	// unassigned task can carry an explicit Work scalar different from the implicit
	// rate; read the authoritative quantity before addAssignment clears the scalar.
	// A started fixed-duration task keeps its recorded prefix as well, and its remainder follows the
	// requested rate exactly as when the rate of an existing assignment is edited.
	private static Assignment initialResourceNameSource(NormalTask task, Assignment target, Object source) {
		int type = task.getSchedulingType();
		if (source != task.getAssignments() || !target.isInitialized() || !task.isNormal()
				|| type != SchedulingType.Kind.FIXED_WORK.code() && type != SchedulingType.Kind.FIXED_DURATION.code()
				|| target.isDefault() || !target.isLabor() || !target.isTemporal()
				|| !(target.getUnits() > 0D) || !Double.isFinite(target.getUnits())) return null;
		Assignment prior = task.findAssignment(ResourceImpl.getUnassignedInstance());
		if (prior == null || !prior.isFlatOrdinaryReplacementSource() || prior.getImportedAggregateWork() != null
				|| (prior.getActualDuration() != 0L && prior.getActualWork(null) == 0L)
				|| type == SchedulingType.Kind.FIXED_DURATION.code() && prior.getActualWork(null) <= 0L) return null;
		return prior;
	}

	private boolean connectInternal(Assignment assignment, Object eventSource, NodeUndoInfo undo) {
		if (!assignment.getTask().isAssignable())
			return false;
		NormalTask task = (NormalTask) assignment.getTask();
		Assignment prior = initialResourceNameSource(task, assignment, eventSource);
		boolean started = prior != null && prior.getActualWork(null) > 0L;
		Long work = prior != null && !started ? task.getWork(null) : null;
		if (undo != null && undo.isUndo() && !suppressNestedUndo.get()
				&& (started || work != null && work != prior.getWork(null))) {
			// Reconnecting alone will not restore the implicit scalar or the original recorded contour.
			EditSupport edits = getEditSupport(assignment);
			if (edits != null) edits.postEdit(new ScheduleBackupEdit(task, eventSource));
		}
		// Inherit the actual prefix at its original rate. Apply the new rate to the remaining work
		// just like an edit of an existing assignment, without changing independent task progress.
		double requested = assignment.getUnits();
		Double progress = started ? task.getImportedPercentCompleteOverride() : null;
		if (started && requested != prior.getUnits()) assignment.forceUnits(prior.getUnits());
		withNestedUndoSuppressed(undo == null || !undo.isUndo(), () -> task.addAssignment(assignment));
		if (started && requested != assignment.getUnits()) {
			assignment.adjustRemainingUnits(requested, 0, true, false);
			assignment.forceUnits(requested);
			task.updateCachedDuration();
			task.restoreImportedPercentCompleteOverride(progress);
		}
		if (work != null && assignment.getWork(null) != work)
			assignment.setPlannedWorkForResourceHandover(work);
		assignment.getResource().addAssignment(assignment);
		if (undo != null && undo.isUndo() && !suppressNestedUndo.get()) {
			EditSupport editSupport = getEditSupport(assignment);
			if (editSupport != null) {
				if (undo.getNode() == null) editSupport.postEdit(new AssignmentCreationEdit(assignment));
				else editSupport.postEdit(new AssignmentCreationEdit(undo.getNode()));
			}
		}
		if (eventSource != null){
			NodeUndoInfo observerInfo = new NodeUndoInfo(undo == null ? null : undo.getNode(), false);
			assignment.getDocument().getObjectEventManager().fireCreateEvent(eventSource,assignment,observerInfo);
			ResourcePool pool = resourcePoolOf(assignment.getResource());
			if (pool != null) pool.getObjectEventManager().fireCreateEvent(eventSource,assignment,observerInfo);
		}
		return true;
	}
	public void remove(Node node, Object eventSource,boolean undo) {
		remove((Assignment)node.getImpl(),true,eventSource,new NodeUndoInfo(node,undo));
	}
	public void remove(Assignment assignment, Object eventSource, boolean undo) {
		remove(assignment,true,eventSource,new NodeUndoInfo(undo));
	}
	
	public void remove(Assignment assignment, boolean cleanTaskLink, Object eventSource, boolean undo) {
		remove(assignment,cleanTaskLink,eventSource,new NodeUndoInfo(undo));
	}

	/** Reconnects an assignment across resource pools as one task-owned publication. */
	public void rewireSharedPoolAssignment(Assignment assignment, Resource replacement, Object eventSource) {
		if (assignment == null || replacement == null)
			throw new IllegalArgumentException("An assignment and replacement resource are required");
		com.microproject.transaction.ProjectMutationState.coordinated(
			() -> rewireSharedPoolAssignmentWithinCoordinator(assignment, replacement, eventSource));
	}

	private void rewireSharedPoolAssignmentWithinCoordinator(Assignment assignment, Resource replacement,
			Object eventSource) {
		if (!(assignment.getTask() instanceof NormalTask task))
			throw new IllegalArgumentException("A shared-pool assignment requires a normal task");
		Project project = task.getProject();
		Resource source = assignment.getResource();
		if (source == replacement) return;
		ResourcePool sourcePool = resourcePoolOf(source);
		ResourcePool replacementPool = resourcePoolOf(replacement);
		boolean retained = assignment.getRetainedPoolReservationIdentity() != null;
		if ((!retained && !task.isAssignable()) || task.findAssignment(source) != assignment || source.findAssignment(task) != assignment)
			throw new IllegalStateException("Shared-pool assignment is not attached to its source task and resource");
		if (replacementPool == null || replacementPool.getResourceList().stream().noneMatch(resource -> resource == replacement))
			throw new IllegalArgumentException("Replacement resource is not a member of a resource pool");
		Assignment existingDestination = replacement.findAssignment(task);
		if (existingDestination != null && existingDestination != assignment)
			throw new IllegalStateException("Replacement resource already has an assignment for this task");
		List<Project.AdditionalObjectEventManager> additionalManagers = new ArrayList<>();
		if (retained) {
			moveRetainedBooking(assignment, replacement);
			return;
		}
		addPoolRefreshParticipant(additionalManagers, sourcePool, source);
		addPoolRefreshParticipant(additionalManagers, replacementPool, replacement);
		project.runAtomicModelCommand(markApplied -> {
			Object assignmentDetail = assignment.backupDetail();
			Object taskDetail = task.backupDetail();
			markApplied.run();
			try {
				removeInternal(assignment, true, null, new NodeUndoInfo(false));
				if (source.findAssignment(task) == assignment || task.findAssignment(source) == assignment)
					throw new IllegalStateException("Could not detach assignment from its previous resource");
				assignment.setTaskAndResource(task, replacement);
				if (!connectForSharedPoolRewire(assignment))
					throw new IllegalStateException("Could not reconnect assignment to the shared resource pool");
				if (replacement.findAssignment(task) != assignment || task.findAssignment(replacement) != assignment)
					throw new IllegalStateException("Shared-pool assignment reverse links were not updated");
			} catch (RuntimeException | Error failure) {
				try {
					if (task.findAssignment(replacement) == assignment || replacement.findAssignment(task) == assignment)
						removeInternal(assignment, true, null, new NodeUndoInfo(false));
					assignment.setTaskAndResource(task, source);
					if ((task.findAssignment(source) != assignment || source.findAssignment(task) != assignment)
							&& !connectInternal(assignment, null, new NodeUndoInfo(false)))
						throw new IllegalStateException("Could not restore assignment to its source resource");
					if (task.findAssignment(source) != assignment || source.findAssignment(task) != assignment)
						throw new IllegalStateException("Assignment source reverse links were not restored");
					task.restoreDetail(eventSource, taskDetail, true, (TaskSnapshot)task.getCurrentSnapshot());
					assignment.restoreDetail(assignmentDetail);
				} catch (RuntimeException | Error rollbackFailure) {
					failure.addSuppressed(rollbackFailure);
				}
				throw failure;
			}
			publishSharedPoolRefreshes(project, eventSource, task, additionalManagers);
			return Boolean.TRUE;
		}, Boolean.TRUE::equals, result -> result, additionalManagers);
	}

	protected boolean connectForSharedPoolRewire(Assignment assignment) {
		return connectInternal(assignment, null, new NodeUndoInfo(false));
	}

	/** Restores one assignment and its task baseline/detail after a shared-pool transaction aborts. */
	public void restoreSharedPoolAssignment(Assignment assignment, Resource originalResource,
			Object assignmentDetail, Object taskDetail) {
		restoreSharedPoolAssignments(java.util.List.of(new SharedPoolAssignmentState(assignment, originalResource,
			assignmentDetail, (NormalTask) assignment.getTask(), taskDetail)));
	}

	private static void moveRetainedBooking(Assignment assignment, Resource target) {
		// A detached booking already belongs to a read-only task. Reconnecting the task
		// as a new assignment would reject it and could recalculate its saved contour.
		Resource source = assignment.getResource();
		var task = assignment.getTask();
		if (source != target) {
			if (source.findAssignment(task) == assignment) source.removeAssignment(assignment);
			assignment.setTaskAndResource(task, target);
		}
		if (target.findAssignment(task) != assignment) target.addAssignment(assignment);
	}

	/** Restores a set of rewired assignments, restoring each task snapshot only once. */
	public void restoreSharedPoolAssignments(java.util.List<SharedPoolAssignmentState> states) {
		java.util.IdentityHashMap<NormalTask, Object> taskDetails = new java.util.IdentityHashMap<>();
		for (SharedPoolAssignmentState state : states) {
			Assignment assignment = state.assignment();
			if (assignment.getRetainedPoolReservationIdentity() != null) continue;
			NormalTask task = state.task();
			Resource resource = assignment.getResource();
			if (task.findAssignment(resource) == assignment || resource.findAssignment(task) == assignment)
				removeInternal(assignment, true, null, new NodeUndoInfo(false));
			taskDetails.putIfAbsent(task, state.taskDetail());
		}
		for (SharedPoolAssignmentState state : states) {
			if (state.assignment().getRetainedPoolReservationIdentity() != null) {
				moveRetainedBooking(state.assignment(), state.resource());
				continue;
			}
			state.assignment().setTaskAndResource(state.task(), state.resource());
			if (!connectInternal(state.assignment(), null, new NodeUndoInfo(false)))
				throw new IllegalStateException("Could not restore assignment after shared-pool rollback");
		}
		taskDetails.forEach((task, detail) -> task.restoreDetail(this, detail, true,
			(TaskSnapshot) task.getCurrentSnapshot()));
		for (SharedPoolAssignmentState state : states)
			state.assignment().restoreDetail(state.assignmentDetail());
	}

	public record SharedPoolAssignmentState(Assignment assignment, Resource resource, Object assignmentDetail,
		NormalTask task, Object taskDetail) { }

	private void publishSharedPoolRefreshes(Project project, Object eventSource, NormalTask task,
			List<Project.AdditionalObjectEventManager> additionalManagers) {
		project.fireUpdateEvent(eventSource, task);
		for (Project.AdditionalObjectEventManager participant : additionalManagers)
			for (Object refreshObject : participant.refreshObjects())
				participant.manager().fireUpdateEvent(eventSource, refreshObject);
	}

	private void addPoolRefreshParticipant(List<Project.AdditionalObjectEventManager> participants,
			ResourcePool pool, Resource resource) {
		if (pool == null) return;
		for (int index = 0; index < participants.size(); index++) {
			Project.AdditionalObjectEventManager participant = participants.get(index);
			if (participant.manager() != pool.getObjectEventManager()) continue;
			List<Object> refreshObjects = new ArrayList<>(participant.refreshObjects());
			if (refreshObjects.stream().noneMatch(existing -> existing == resource)) refreshObjects.add(resource);
			participants.set(index, new Project.AdditionalObjectEventManager(participant.manager(), pool,
				participant.source(), refreshObjects));
			return;
		}
		participants.add(new Project.AdditionalObjectEventManager(pool.getObjectEventManager(), pool, pool, List.of(resource)));
	}
	public void remove(Collection<?> assignments, Object eventSource,boolean undo) {
		removeCollection(assignments, eventSource, undo, true);
	}

	public void remove(Assignment assignment, boolean cleanTaskLink, Object eventSource, NodeUndoInfo undo) {
		if (assignment == null || cleanTaskLink && assignment.hasHistoricalFlatWork()) return;
		NormalTask task = (NormalTask)assignment.getTask();
		Resource resource = assignment.getResource();
		Project project = task.getProject();
		ResourcePool pool = resourcePoolOf(resource);
		runAssignmentCommand(project, pool, List.of(task), List.of(resource), project != null && project.isInitialized() || eventSource != null, markApplied -> {
			if (task.findAssignment(resource) == null) return false;
			markApplied.run();
			removeInternal(assignment, cleanTaskLink, eventSource, undo);
			if (eventSource == null && project != null && project.isInitialized()) publishSilentAssignmentRefresh(project, task, pool, resource);
			return true;
		}, Boolean.TRUE::equals, result -> result);
	}

	private void removeInternal(Assignment assignment, boolean cleanTaskLink, Object eventSource, NodeUndoInfo undo) {
		NormalTask task = (NormalTask)assignment.getTask();
		Resource resource = assignment.getResource();
		if (task.findAssignment(resource) == null) return;
		if (cleanTaskLink)
			withNestedUndoSuppressed(undo == null || !undo.isUndo(), () -> task.removeAssignment(assignment));
		resource.removeAssignment(assignment);
		if (cleanTaskLink && undo != null && undo.isUndo() && !suppressNestedUndo.get()) {
			EditSupport editSupport = getEditSupport(assignment);
			if (editSupport != null) {
				if (undo.getNode() == null) editSupport.postEdit(new AssignmentDeletionEdit(assignment));
				else editSupport.postEdit(new AssignmentDeletionEdit(undo.getNode()));
			}
		}
		if (eventSource != null) {
			NodeUndoInfo observerInfo = new NodeUndoInfo(undo == null ? null : undo.getNode(), false);
			if (cleanTaskLink) assignment.getDocument().getObjectEventManager().fireDeleteEvent(eventSource, assignment, observerInfo);
			if (resource.getDocument() != null)
				((ResourcePool)resource.getDocument()).getObjectEventManager().fireDeleteEvent(eventSource, assignment, observerInfo);
		}
	}

	private void withNestedUndoSuppressed(boolean suppress, Runnable mutation) {
		boolean previousSuppression = suppressNestedUndo.get();
		if (suppress) suppressNestedUndo.set(true);
		try {
			mutation.run();
		} finally {
			if (previousSuppression) suppressNestedUndo.set(true);
			else suppressNestedUndo.remove();
		}
	}

	public void remove(Collection assignmentList, Object eventSource) {
		removeCollection(assignmentList, eventSource, false, false);
	}

	private void removeCollection(Collection<?> assignments, Object eventSource, boolean undo, boolean batchUndo) {
		List<Assignment> snapshot = new ArrayList<>();
		Set<Assignment> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		for (Object value : assignments) {
			if (!(value instanceof Assignment assignment))
				throw new IllegalArgumentException("Assignment removal requires assignments");
			if (assignment.hasHistoricalFlatWork()) return;
			if (seen.add(assignment)) snapshot.add(assignment);
		}
		if (snapshot.isEmpty()) return;
		List<AssignmentRemovalGroup> groups = new ArrayList<>();
		for (Assignment assignment : snapshot) {
			NormalTask task = requireNormalTask(assignment);
			Project project = task.getProject();
			AssignmentRemovalGroup group = groups.stream().filter(existing -> existing.project == project).findFirst().orElse(null);
			if (group == null) {
				group = new AssignmentRemovalGroup(project);
				groups.add(group);
			}
			group.assignments.add(assignment);
		}
		com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			for (AssignmentRemovalGroup group : groups)
				removeCollectionGroup(group, eventSource, undo, batchUndo);
		});
	}

	private static final class AssignmentRemovalGroup {
		final Project project;
		final List<Assignment> assignments = new ArrayList<>();
		AssignmentRemovalGroup(Project project) { this.project = project; }
	}

	private void removeCollectionGroup(AssignmentRemovalGroup group, Object eventSource, boolean undo, boolean batchUndo) {
		List<Project.AdditionalObjectEventManager> participants = new ArrayList<>();
		for (Assignment assignment : group.assignments)
			addPoolRefreshParticipant(participants, resourcePoolOf(assignment.getResource()), assignment.getResource());
		boolean published = group.project != null && group.project.isInitialized() || eventSource != null;
		java.util.function.Function<Runnable, Boolean> operation = markApplied -> {
			List<Assignment> attached = group.assignments.stream().filter(assignment -> {
				NormalTask task = (NormalTask) assignment.getTask();
				return task.findAssignment(assignment.getResource()) == assignment
					&& assignment.getResource().findAssignment(task) == assignment;
			}).toList();
			if (attached.isEmpty()) return false;
			Set<ResourcePool> pools = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
			for (Assignment assignment : attached) {
				ResourcePool pool = resourcePoolOf(assignment.getResource());
				if (pool != null) pools.add(pool);
			}
			boolean undoGroup = batchUndo && undo && group.project != null;
			AssignmentModelState modelBefore = AssignmentModelState.capture(
				attached.stream().map(Assignment::getTask).toList());
			Map<Assignment, Object> assignmentDetailsBefore = new LinkedHashMap<>();
			for (Assignment assignment : attached)
				assignmentDetailsBefore.put(assignment, modelBefore.assignmentDetails.get(assignment).detail());
			int projectTransaction = 0;
			List<ResourcePool> transactionPools = new ArrayList<>();
			List<Integer> poolTransactions = new ArrayList<>();
			boolean undoUpdateStarted = false;
			Throwable commandFailure = null;
			try {
				if (undoGroup) {
					group.project.beginUndoUpdate();
					undoUpdateStarted = true;
					projectTransaction = group.project.fireMultipleTransaction(0, true);
					for (ResourcePool pool : pools) {
						int transaction = pool.fireMultipleTransaction(0, true);
						transactionPools.add(pool);
						poolTransactions.add(transaction);
					}
					group.project.getUndoController().getEditSupport().postEdit(
						new AssignmentDetailStateEdit(assignmentDetailsBefore, Map.of()));
				}
				markApplied.run();
				for (Assignment assignment : attached)
					removeInternal(assignment, true, eventSource, new NodeUndoInfo(undo));
				if (eventSource == null && group.project != null && group.project.isInitialized()) {
					for (Assignment assignment : attached)
						publishSilentAssignmentRefresh(group.project, (NormalTask) assignment.getTask(),
							resourcePoolOf(assignment.getResource()), assignment.getResource());
				}
				return true;
			} catch (RuntimeException | Error failure) {
				commandFailure = failure;
				modelBefore.restore(failure);
				throw failure;
			} finally {
				Throwable cleanupFailure = null;
				for (int index = transactionPools.size() - 1; index >= 0; index--) {
					try { transactionPools.get(index).fireMultipleTransaction(poolTransactions.get(index), false); }
					catch (RuntimeException | Error failure) { cleanupFailure = appendFailure(cleanupFailure, failure); }
				}
				if (projectTransaction != 0) {
					try { group.project.fireMultipleTransaction(projectTransaction, false); }
					catch (RuntimeException | Error failure) { cleanupFailure = appendFailure(cleanupFailure, failure); }
				}
				if (undoUpdateStarted) {
					try { group.project.endUndoUpdate(); }
					catch (RuntimeException | Error failure) { cleanupFailure = appendFailure(cleanupFailure, failure); }
				}
				if (cleanupFailure != null) {
					if (commandFailure != null) appendFailure(commandFailure, cleanupFailure);
					else modelBefore.restore(cleanupFailure);
					if (commandFailure == null && cleanupFailure instanceof Error error) throw error;
					else if (commandFailure == null) throw (RuntimeException) cleanupFailure;
				}
			}
		};
		if (group.project == null || !published) {
			operation.apply(() -> {});
		} else {
			group.project.runAtomicModelCommand(operation::apply, Boolean.TRUE::equals, result -> result, participants);
		}
	}

	private NormalTask requireNormalTask(Assignment assignment) {
		if (!(assignment.getTask() instanceof NormalTask task))
			throw new IllegalArgumentException("Assignments require a normal task");
		return task;
	}

	private static Throwable appendFailure(Throwable current, Throwable next) {
		if (current == null) return next;
		if (current != next) current.addSuppressed(next);
		return current;
	}

	private <T> T runAssignmentCommand(Project project, ResourcePool pool, Collection<? extends NormalTask> affectedTasks,
			Collection<?> refreshObjects, boolean published,
			Function<Runnable, T> operation, Predicate<? super T> changed, UnaryOperator<T> resultWhenFactsExist) {
		List<Project.AdditionalObjectEventManager> participants = pool == null ? List.of()
			: List.of(new Project.AdditionalObjectEventManager(pool.getObjectEventManager(), pool, pool,
				List.copyOf(refreshObjects)));
		java.util.function.Function<Runnable, T> compensatingOperation = markApplied -> {
			AssignmentModelState before = AssignmentModelState.capture(affectedTasks);
			try {
				return operation.apply(markApplied);
			} catch (RuntimeException | Error failure) {
				before.restore(failure);
				throw failure;
			}
		};
		if (project == null || !published)
			return compensatingOperation.apply(() -> {});
		return project.runAtomicAssignmentGraphCommand(compensatingOperation::apply, changed, resultWhenFactsExist, participants);
	}

	private void publishSilentAssignmentRefresh(Project project, NormalTask task, ResourcePool pool, Resource resource) {
		if (project != null) project.fireUpdateEvent(null, task);
		if (pool != null) pool.getObjectEventManager().fireUpdateEvent(null, resource);
	}
	
	//fix
	public void remove(Collection<?> assignmentList, Collection<? super Assignment> toRemove) {
		for (Object assignment : assignmentList)
			toRemove.add((Assignment) assignment);
	}
	
	
	//undo
	public EditSupport getEditSupport(Assignment assignment) {
		if (assignment.getTask()==null) return null;
		else return assignment.getTask().getProject().getUndoController().getEditSupport();
	}
	
}	
	
	

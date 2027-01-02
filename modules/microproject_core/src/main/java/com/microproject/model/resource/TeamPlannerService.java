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
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import com.microproject.collaboration.CollaborationLockUnavailableException;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.availability.DatedResourceCapacity;
import com.microproject.model.calendar.CalendarDefinition;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkRange;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectHierarchyQueries;
import com.microproject.model.task.Task;
import com.microproject.model.time.HasStartAndEnd;
import com.microproject.schedule.ConstraintType;
import com.microproject.schedule.ScheduleService;
import com.microproject.undo.UndoController;
import com.microproject.util.DateTime;
import static com.microproject.util.IdentityCollections.containsIdentity;

/** Model operations used by the interactive Team Planner timeline. */
public final class TeamPlannerService {
	private static final int MAX_SHIFT_DAYS = 400;
	private static final double CAPACITY_TOLERANCE = 0.000001D;
	private static final long ONE_DAY = 24L * 60L * 60L * 1000L;

	public record Slot(Task task, Resource resource, Assignment assignment, long start, long end,
		double units, boolean overallocated) {
	}

	public List<Slot> slots(Project project) {
		List<Slot> slots = collectSlots(project);
		slots.sort(Comparator.comparing((Slot value) -> displayName(value.resource()))
			.thenComparingLong(Slot::start).thenComparingLong(value -> value.task().getId()));
		return List.copyOf(slots);
	}

	/** Returns overallocated tasks in the active project's outline order. */
	public List<Task> overallocatedTasks(Project project) {
		Objects.requireNonNull(project, "project");
		Set<Task> overallocated = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		for (Slot slot : collectSlots(project)) {
			if (slot.overallocated() && slot.task().getOwningProject() == project)
				overallocated.add(slot.task());
		}
		return ProjectHierarchyQueries.outline(project).stream().filter(overallocated::contains).toList();
	}

	private List<Slot> collectSlots(Project project) {
		Objects.requireNonNull(project, "project");
		List<Project> sourceProjects = projectsFor(project);
		long expectedTaskCount = 0L;
		for (Project sourceProject : sourceProjects) {
			expectedTaskCount += sourceProject.getTaskList().size();
		}
		int initialCapacity = (int) Math.min(expectedTaskCount, Integer.MAX_VALUE - 8L);
		List<Slot> slots = new ArrayList<>(initialCapacity);
		Set<Task> seenTasks = java.util.Collections.newSetFromMap(new IdentityHashMap<Task, Boolean>());
		for (Project sourceProject : sourceProjects) {
			for (Task task : ProjectHierarchyQueries.outline(sourceProject)) {
				if (!seenTasks.add(task) || !(task instanceof NormalTask normalTask) || task.isSummary()) {
					continue;
				}
				for (Object value : normalTask.getAssignments()) {
					Assignment assignment = (Assignment) value;
					Resource resource = assignment.getResource();
					boolean overloaded = isOverallocated(resource, assignment);
					slots.add(new Slot(task, resource, assignment, assignment.getStart(), assignment.getEnd(),
						assignment.getUnits(), overloaded));
				}
			}
		}
		return slots;
	}

	/** Returns the current project plus every document connected to its resource pool. */
	private static List<Project> projectsFor(Project project) {
		ResourcePool pool = project.getResourcePool();
		if (pool == null)
			return List.of(project);
		List<Project> poolProjects = pool.getProjects();
		if (poolProjects.isEmpty()) return List.of(project);
		List<Project> projects = new ArrayList<Project>(poolProjects.size() + 1);
		projects.add(project);
		for (Project candidate : poolProjects)
			if (candidate != null && !containsIdentity(projects, candidate))
				projects.add(candidate);
		return projects;
	}


	public void reschedule(Task task, long newStart, Object eventSource) {
		requireReschedulable(task);
		ScheduleService.getInstance().setConstraint(eventSource, task, ConstraintType.Kind.SNET, newStart,
			task.getOwningProject().getUndoController().getEditSupport());
		task.setDirty(true);
		task.getOwningProject().recalculate();
	}

	private static void requireReschedulable(Task task) {
		Objects.requireNonNull(task, "task");
		if (task.isReadOnly() || task.inProgress()) {
			throw new IllegalArgumentException("The selected task cannot be rescheduled");
		}
	}

	/** Whether any assignment of the task is overallocated at its current schedule. */
	public boolean isOverallocated(Task task) {
		Objects.requireNonNull(task, "task");
		if (!(task instanceof NormalTask normalTask))
			return false;
		for (Object value : normalTask.getAssignments()) {
			Assignment assignment = (Assignment) value;
			if (isOverallocated(assignment.getResource(), assignment))
				return true;
		}
		return false;
	}

	/**
	 * Reschedules like {@link #reschedule}, then moves the task later one day at a time until none
	 * of its assignments is overallocated. When no free slot exists within {@code MAX_SHIFT_DAYS}
	 * the original constraint and start are restored and an {@link IllegalArgumentException} is thrown.
	 */
	public void reschedulePreventingOverallocation(Task task, long newStart, Object eventSource) {
		reschedulePreventingOverallocation(task, newStart, () -> isOverallocated(task), eventSource);
	}

	private void reschedulePreventingOverallocation(Task task, long newStart, BooleanSupplier conflict,
			Object eventSource) {
		int originalConstraint = task.getConstraintType();
		long originalConstraintDate = task.getConstraintDate();
		long candidate = newStart;
		for (int day = 0; day <= MAX_SHIFT_DAYS; day++) {
			reschedule(task, candidate, eventSource);
			if (!conflict.getAsBoolean())
				return;
			candidate += ONE_DAY;
		}
		// Restore the original constraint (an ASAP task must not stay SNET), then the original start.
		ScheduleService.getInstance().setConstraint(eventSource, task, originalConstraint, originalConstraintDate,
			task.getOwningProject().getUndoController().getEditSupport());
		task.setDirty(true);
		task.getOwningProject().recalculate();
		throw new IllegalArgumentException("No slot without overallocation was found for the task");
	}

	/** Tasks without any resource assignment, in outline order of the active project. */
	public List<Task> unassignedTasks(Project project) {
		Objects.requireNonNull(project, "project");
		List<Task> result = new ArrayList<>();
		for (Task task : ProjectHierarchyQueries.outline(project)) {
			if (task instanceof NormalTask normalTask && !task.isSummary() && !task.isInactiveTask()
				// Normal tasks carry a default assignment for the unassigned lane.
				// Only a real resource, regardless of its type, excludes the task.
				&& normalTask.getAssignments().stream().map(Assignment.class::cast)
					.noneMatch(assignment -> !assignment.isDefault() && assignment.getResource() != null))
				result.add(task);
		}
		return List.copyOf(result);
	}

	/** Manually scheduled tasks that have no start or finish yet. */
	public List<Task> unscheduledTasks(Project project) {
		Objects.requireNonNull(project, "project");
		List<Task> result = new ArrayList<>();
		for (Task task : ProjectHierarchyQueries.outline(project)) {
			if (!task.isSummary() && task.isManuallyScheduled() && (task.getStart() <= 0L || task.getEnd() <= 0L))
				result.add(task);
		}
		return List.copyOf(result);
	}

	/**
	 * Applies one Team Planner drag as a single undo step: an optional reassignment to {@code target}
	 * ({@code null} keeps the resource), then an optional reschedule to {@code newStart} ({@code null}
	 * keeps the dates). With {@code preventOverallocation} the task moves later until it no longer
	 * overallocates; a resource-only drag is rescheduled only when the new resource is overallocated.
	 * When the drag cannot be applied every edit is undone, so the original assignment, task detail and
	 * constraint come back, and the {@link IllegalArgumentException} is rethrown.
	 *
	 * @return the assignment that now carries the dragged work
	 */
	public Assignment applyDrag(Assignment assignment, Resource target, Long newStart, boolean preventOverallocation,
			Object eventSource) {
		Objects.requireNonNull(assignment, "assignment");
		Task task = assignment.getTask();
		boolean changingResource = target != null && !target.equals(assignment.getResource());
		AssignmentService service = AssignmentService.getInstance();
		// A resource-only drop uses the row-move window; preventing overallocation may then move the dates.
		boolean rowOnly = newStart == null;
		if (changingResource && !service.resourceMoveIsApplicable(assignment, target, rowOnly)) return assignment;
		// A deterministically disallowed date move must not publish an assignment
		// update or acquire a collaboration lease before failing.
		if (newStart != null) requireReschedulable(task);
		Supplier<Assignment> edit = () -> applyEligibleDrag(
			assignment, target, newStart, preventOverallocation, eventSource);
		return changingResource ? withHandoverLock(assignment, target, edit) : edit.get();
	}

	private Assignment applyEligibleDrag(Assignment assignment, Resource target, Long newStart,
			boolean preventOverallocation, Object eventSource) {
		Task task = assignment.getTask();
		boolean changingResource = target != null && !target.equals(assignment.getResource());
		AssignmentService service = AssignmentService.getInstance();
		UndoController undo = task.getOwningProject().getUndoController();
		// A bounded slot search can post hundreds of edits; keep them all so rollback and the single-step
		// merge never depend on edits the undo limit would otherwise evict.
		int limit = undo.getLimit();
		undo.setLimit(-1);
		UndoController.Session session = undo.beginSession();
		UndoController.enterDialogEditScope();
		boolean applied = false;
		try {
			Consumer<Assignment> validateHandover = preventOverallocation ? proposed -> {
				Resource destination = proposed.getResource();
				if (!isOverallocated(destination, proposed)) return;
				// Reject before publishing only if the assignment exceeds the capacity of every row.
				// A different date may fit even if the resource has less capacity today.
				if (proposed.getUnits() > new DatedResourceCapacity(destination).maximumPossibleUnits() + CAPACITY_TOLERANCE)
					throw new IllegalArgumentException("No slot without overallocation was found for the task");
				// The selected task or the exact capacity conflict may have changed since preflight.
				// Validate before publishing the staged reassignment.
				requireReschedulable(task);
			} : null;
			Assignment result;
			if (!changingResource) result = assignment;
			else if (newStart == null)
				result = service.moveAssignmentBetweenResourceRows(assignment, target, eventSource, validateHandover);
			else result = service.moveAssignmentToResource(assignment, target, eventSource, validateHandover);
			if (changingResource && result == assignment) {
				// A rejected/no-op resource destination must not silently turn a
				// diagonal gesture into a date-only edit.
				applied = true;
				return assignment;
			}
			if (newStart != null) {
				if (preventOverallocation) reschedulePreventingOverallocation(task, newStart, eventSource);
				else reschedule(task, newStart, eventSource);
			} else if (result != assignment && preventOverallocation && isOverallocated(result.getResource(), result)) {
				// Only the moved assignment's destination decides a resource-only drag; other resources of
				// the task that are already overallocated must not move its dates.
				reschedulePreventingOverallocation(task, task.getStart(),
					() -> isOverallocated(result.getResource(), result), eventSource);
			}
			applied = true;
			return result;
		} finally {
			UndoController.exitDialogEditScope();
			try {
				if (applied) {
					session.commit();
				} else {
					boolean hadEdits = session.hasEdits();
					session.rollback();
					if (hadEdits) {
						task.setDirty(true);
						task.getOwningProject().recalculate();
					}
				}
			} finally {
				undo.setLimit(limit);
			}
		}
	}

	public Assignment reassign(Assignment assignment, Resource target, Object eventSource) {
		AssignmentService service = AssignmentService.getInstance();
		Resource normalizedTarget = target == null ? ResourceImpl.getUnassignedInstance() : target;
		if (!service.resourceMoveIsApplicable(assignment, normalizedTarget, true)) return assignment;
		return withHandoverLock(assignment, normalizedTarget,
			() -> service.moveAssignmentBetweenResourceRows(assignment, normalizedTarget, eventSource));
	}

	private static Assignment withHandoverLock(Assignment original, Resource target, Supplier<Assignment> edit) {
		NormalTask task = (NormalTask) original.getTask();
		var collaboration = task.getOwningProject().getCollaborationSession();
		if (collaboration == null) return edit.get();
		try {
			// Membership must be checked after the entire drag, including a failed slot search
			// and Undo compensation, not just after the inner assignment replacement.
			return collaboration.runWithTaskEditLock(task, edit, () -> task.findAssignment(target) != null);
		} catch (CollaborationLockUnavailableException unavailable) {
			throw new IllegalArgumentException("The collaboration lock is busy. Please try again.", unavailable);
		}
	}

	/** Whether any working span is booked above that resource's dated availability. */
	public static boolean isOverallocated(Resource resource) {
		return isOverallocated(Objects.requireNonNull(resource, "resource"), null);
	}

	private record WorkingEvent(long time, Assignment assignment, int change) { }

	static boolean isOverallocated(Resource resource, Assignment candidate) {
		// The shared unassigned placeholder row has no capacity: its work never overloads anything (#4251).
		// A real resource with the same name is still checked against its own capacity.
		if (resource == null || resource == ResourceImpl.getUnassignedInstance() || !resource.isLabor()
				|| candidate != null && candidate.getTask().isInactiveTask())
			return false;
		long from = candidate == null ? Long.MIN_VALUE : candidate.getStart();
		long to = candidate == null ? Long.MAX_VALUE : candidate.getEnd();
		if (to <= from) return false;

		List<WorkingEvent> events = new ArrayList<>();
		Set<Assignment> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Object value : resource.getAssignments()) {
			Assignment assignment = (Assignment) value;
			if (seen.add(assignment)) addWorkingEvents(assignment, from, to, events);
		}
		if (candidate != null && seen.add(candidate)) addWorkingEvents(candidate, from, to, events);
		if (events.isEmpty()) return false;

		long firstTime = Long.MAX_VALUE;
		long lastTime = Long.MIN_VALUE;
		for (WorkingEvent event : events) {
			firstTime = Math.min(firstTime, event.time());
			lastTime = Math.max(lastTime, event.time());
		}
		var capacity = new DatedResourceCapacity(resource);
		capacity.forEachChange(firstTime, lastTime, time -> events.add(new WorkingEvent(time, null, 0)));
		events.sort(Comparator.comparingLong(WorkingEvent::time));

		var active = new IdentityHashMap<Assignment, Integer>();
		double load = 0D;
		for (int i = 0; i < events.size(); ) {
			long time = events.get(i).time();
			// Apply assignments ending or starting together before testing the following nonempty span.
			do {
				WorkingEvent event = events.get(i++);
				Assignment assignment = event.assignment();
				if (assignment != null) {
					int was = active.getOrDefault(assignment, 0);
					int now = was + event.change();
					double units = Math.max(0D, assignment.getUnits());
					if (now == 0) {
						active.remove(assignment);
						load -= units;
					} else {
						active.put(assignment, now);
						if (was == 0) load += units;
					}
				}
			} while (i < events.size() && events.get(i).time() == time);
			if (active.isEmpty()) load = 0D;
			if (i < events.size() && (candidate == null || active.containsKey(candidate))
					&& load > capacity.unitsAt(time) + CAPACITY_TOLERANCE)
				return true;
		}
		return false;
	}

	private static void addWorkingEvents(Assignment assignment, long from, long to, List<WorkingEvent> events) {
		if (assignment.getTask().isInactiveTask()) return;
		long start = Math.max(from, assignment.getStart());
		long end = Math.min(to, assignment.getEnd());
		if (end <= start) return;
		var calendar = assignment.getEffectiveWorkCalendar();
		if (calendar == null) return;
		CalendarDefinition definition = calendar.getConcreteInstance();
		assignment.forEachWorkingInterval(value -> {
			if (!(value instanceof HasStartAndEnd interval)) return;
			long first = Math.max(start, interval.getStart());
			long last = Math.min(end, interval.getEnd());
			if (last <= first) return;
			// The contour can bridge ordinary nonworking hours; only the calendar's working slices
			// consume capacity, while the contour still excludes explicit assignment split gaps.
			for (long day = DateTime.dayFloor(first); day < last; day = DateTime.nextDay(day)) {
				WorkDay workDay = definition.getWorkDay(day);
				if (workDay == null) workDay = WorkDay.getDefaultWorkDay();
				for (WorkRange range : workDay.getWorkingHours().getIntervals()) {
					if (range == null) continue;
					long workingStart = Math.max(first, day + range.getStart());
					long workingEnd = Math.min(last, day + range.getEnd());
					if (workingStart >= workingEnd) continue;
					events.add(new WorkingEvent(workingStart, assignment, 1));
					events.add(new WorkingEvent(workingEnd, assignment, -1));
				}
			}
		}, true, calendar);
	}

	/**
	 * Whether a pool resource is only the saved copy of the unassigned placeholder, which earlier versions wrote
	 * into the resource list. It stands for the same work as the unassigned row.
	 */
	public static boolean isUnassignedPlaceholder(Resource resource) {
		return resource == ResourceImpl.getUnassignedInstance() || resource.getAssignments().isEmpty()
			&& Messages.getString("Text.Unassigned").equals(resource.getName());
	}

	public static String displayName(Resource resource) {
		if (resource == null || resource == ResourceImpl.getUnassignedInstance()) {
			return Messages.getString("Text.Unassigned");
		}
		String name = resource.getName();
		return name == null || name.isBlank() ? Messages.getString("Text.UnnamedResource") : name;
	}
}

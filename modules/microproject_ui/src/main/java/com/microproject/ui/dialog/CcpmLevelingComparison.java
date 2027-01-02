/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceLevelingService;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.schedule.ccpm.CriticalChainService;

/** What one Critical Chain proposal changes, task by task. The dates are the ones the apply will give. */
record CcpmLevelingComparison(CriticalChainService.Analysis analysis, List<Row> rows, int conflictsBefore,
		int conflictsAfter, long finishDelta) {

	/** Names stay raw here; the table masks them when it draws. Delays are signed working time. */
	record Row(Task task, long start, long finish, long proposedStart, long proposedFinish, long delay,
			boolean direct, List<String> resources, List<Resource> blockedResources, List<Task> movedPredecessors,
			String constraint, List<ResourceLevelingService.ConflictReason> reasons) {
		boolean changed() { return direct || start != proposedStart || finish != proposedFinish; }
	}

	static CcpmLevelingComparison of(Project project, CriticalChainService.Analysis analysis,
			List<CriticalChainService.Movement> movements) {
		ResourceLevelingService.Plan plan = analysis.levelingPlan();
		Set<Task> moved = new LinkedHashSet<>();
		for (var movement : movements)
			if (movement.moved())
				// A link from a summary task moves with any of the tasks under it.
				for (Task task = movement.task(); task != null; task = task.getWbsParentTask()) moved.add(task);
		List<Row> rows = new ArrayList<>(movements.size());
		long finish = 0L;
		long proposedFinish = 0L;
		for (var movement : movements) {
			Task task = movement.task();
			WorkCalendar calendar = task.getEffectiveWorkCalendar();
			long delay = working(calendar, movement.finish(), movement.proposedFinish());
			if (delay == 0L) delay = working(calendar, movement.start(), movement.proposedStart());
			Set<String> resources = new LinkedHashSet<>();
			plan.changes().stream().filter(change -> change.task() == task)
				.forEach(change -> add(resources, change.limitingResource()));
			plan.splits().stream().filter(split -> split.task() == task)
				.forEach(split -> add(resources, split.limitingResource()));
			plan.assignmentSplits().stream().filter(split -> split.assignment().getTask() == task)
				.forEach(split -> add(resources, split.limitingResource()));
			plan.assignmentChanges().stream().filter(change -> change.assignment().getTask() == task)
				.forEach(change -> add(resources, change.assignment().getResource().getName()));
			var conflicts = plan.unresolved().stream().filter(conflict -> conflict.task() == task).toList();
			List<Task> predecessors = movement.moved() ? movedPredecessors(task, moved) : List.of();
			rows.add(new Row(task, movement.start(), movement.finish(), movement.proposedStart(),
				movement.proposedFinish(), delay, movement.direct(), List.copyOf(resources),
				conflicts.stream().map(ResourceLevelingService.Conflict::resource).filter(java.util.Objects::nonNull)
					.distinct().toList(),
				predecessors, constraint(task),
				conflicts.stream().map(ResourceLevelingService.Conflict::reason).distinct().toList()));
			finish = Math.max(finish, movement.finish());
			proposedFinish = Math.max(proposedFinish, movement.proposedFinish());
		}
		Set<Task> after = new LinkedHashSet<>();
		plan.unresolved().forEach(conflict -> after.add(conflict.task()));
		Set<Task> before = new LinkedHashSet<>(plan.affectedTasks());
		before.addAll(after);
		return new CcpmLevelingComparison(analysis, List.copyOf(rows), before.size(), after.size(),
			working(project.getEffectiveWorkCalendar(), finish, proposedFinish));
	}

	long changedTasks() {
		return rows.stream().filter(Row::changed).count();
	}

	private static void add(Set<String> resources, String name) {
		if (name != null && !name.isBlank()) resources.add(name);
	}

	private static long working(WorkCalendar calendar, long from, long to) {
		if (from == to) return 0L;
		long span = Math.abs(Duration.millis(calendar.compare(Math.max(from, to), Math.min(from, to), false)));
		return to > from ? span : -span;
	}

	/** Includes the links into the summary tasks above, which the task follows as well. */
	private static List<Task> movedPredecessors(Task task, Set<Task> moved) {
		Set<Task> result = new LinkedHashSet<>();
		for (Task current = task; current != null; current = current.getWbsParentTask())
			for (Object value : current.getPredecessorList())
				if (value instanceof Dependency link && !link.isDisabled()
						&& link.getPredecessor() instanceof Task previous && moved.contains(previous))
					result.add(previous);
		return List.copyOf(result);
	}

	private static String constraint(Task task) {
		if (task.getConstraintType() == com.microproject.schedule.ConstraintType.ASAP) return "";
		return Configuration.getFieldFromId("Field.constraintType").getText(task, null);
	}
}

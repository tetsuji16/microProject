/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.schedule.ccpm;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.microproject.datatype.Duration;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectHierarchyQueries;
import com.microproject.model.task.Task;

/** Only the active plan follows live actuals. Closed generations retain their evidence. */
public record PlanGenerations(Plan active, List<Archive> archived)
		implements com.microproject.transaction.ModelMemento.DocumentContent {
	public PlanGenerations {
		archived = List.copyOf(archived);
	}

	public record Link(long predecessor, int type, long lag) { }

	public record Activity(long id, String name, long start, long finish, long durationMillis,
			int constraintType, long constraintDate, long slack, FrozenCalendar calendar,
			List<Link> dependencies, List<Long> resourcePredecessors) {
		public Activity {
			dependencies = List.copyOf(dependencies);
			resourcePredecessors = List.copyOf(resourcePredecessors);
		}
	}

	public record Plan(UUID id, CriticalChainService.Baseline baseline, FrozenCalendar calendar,
			Map<Long, Activity> activities, Set<UUID> priorObservations) {
		public Plan {
			activities = Map.copyOf(activities);
			priorObservations = Set.copyOf(priorObservations);
		}
	}

	public record Actual(long start, long finish) { }

	public record Archive(Plan plan, Map<Long, Actual> actuals,
			List<CriticalChainBufferHistory.Point> observations,
			List<CriticalChainBufferHistory.Retraction> retractions) {
		public Archive {
			actuals = Map.copyOf(actuals);
			observations = List.copyOf(observations);
			retractions = List.copyOf(retractions);
		}
	}

	public static PlanGenerations read(Project project) {
		var state = project.findTransientDocumentState(PlanGenerations.class);
		return state == null ? new PlanGenerations(null, List.of()) : state;
	}

	/** Captures only actual date fields for activities in the supplied frozen generation. */
	public static Map<Long, Actual> captureActuals(Project project, Plan plan) {
		Map<Long, Actual> actuals = new LinkedHashMap<>();
		for (var entry : tasks(project).entrySet()) {
			if (plan.activities().containsKey(entry.getKey())) {
				Task task = entry.getValue();
				actuals.put(entry.getKey(), new Actual(task.getActualStart(), task.getActualFinish()));
			}
		}
		return Map.copyOf(actuals);
	}

	public void restore(Project project) {
		project.removeTransientDocumentState(PlanGenerations.class);
		if (active != null || !archived.isEmpty())
			project.getOrCreateTransientDocumentState(PlanGenerations.class, () -> this);
	}

	private static Map<Long, Task> tasks(Project project) {
		Map<Long, Task> tasks = new LinkedHashMap<>();
		for (Task task : project.getTaskList()) tasks.put(task.getUniqueId(), task);
		for (Task task : ProjectHierarchyQueries.outline(project)) tasks.put(task.getUniqueId(), task);
		return tasks;
	}

	PlanGenerations start(Project project, CriticalChainService.Baseline baseline,
			CriticalChainService.Analysis analysis) {
		var calendars = new IdentityHashMap<WorkCalendar, FrozenCalendar>();
		var calendar = calendars.computeIfAbsent(project.getEffectiveWorkCalendar(), FrozenCalendar::capture);
		Map<Long, Activity> activities = new LinkedHashMap<>();
		for (Task task : tasks(project).values()) {
			if (task.isSummary() || task.isSubproject()) continue;
			var links = new ArrayList<Link>();
			for (Object value : task.getPredecessorList()) {
				Dependency link = (Dependency) value;
				if (link.getPredecessor() instanceof Task previous)
					links.add(new Link(previous.getUniqueId(), link.getDependencyType(), link.getLag()));
			}
			long id = task.getUniqueId();
			activities.put(id, new Activity(id, task.getName(), task.getStart(), task.getEnd(),
				Duration.millis(task.getDuration()), task.getConstraintType(), task.getConstraintDate(),
				task.getTotalSlack(), calendars.computeIfAbsent(task.getEffectiveWorkCalendar(), FrozenCalendar::capture),
				links, analysis.resourcePredecessors().getOrDefault(id, List.of())));
		}
		var history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
		Set<UUID> prior = history == null ? Set.of() : history.points().stream()
			.map(CriticalChainBufferHistory.Point::observationId).collect(java.util.stream.Collectors.toSet());
		if (history != null) history.retractions().forEach(r -> prior.add(r.observationId()));
		return new PlanGenerations(new Plan(UUID.randomUUID(), baseline, calendar, activities, prior), archived);
	}

	public Archive snapshot(Project project) {
		if (active == null) return null;
		Map<Long, Actual> actuals = captureActuals(project, active);
		var history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
		if (history == null) return new Archive(active, actuals, List.of(), List.of());
		var previous = active.priorObservations();
		var points = history.points().stream().filter(p -> !previous.contains(p.observationId())).toList();
		var retractions = history.retractions().stream().filter(r -> !previous.contains(r.observationId())).toList();
		return new Archive(active, actuals, points, retractions);
	}

	PlanGenerations close(Project project) {
		if (active == null) return this;
		var generations = new ArrayList<>(archived);
		generations.add(snapshot(project));
		return new PlanGenerations(null, generations);
	}
}

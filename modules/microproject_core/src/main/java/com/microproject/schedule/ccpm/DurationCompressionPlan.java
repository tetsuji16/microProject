/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.schedule.ccpm;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectHierarchyQueries;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Task;
import com.microproject.schedule.ConstraintType;
import com.microproject.schedule.SchedulingType;

/** Immutable result of a duration-compression calculation over a captured task graph. */
public record DurationCompressionPlan(Map<Long, Long> proposedDurations, List<Long> criticalTaskIds,
	long originalFinishOffsetMillis, long projectedFinishOffsetMillis,
	long safetyExtractedMillis, long projectBufferMillis, double aggregationFraction) {
	public static final long NO_EARLIEST_BOUND = Long.MIN_VALUE;
	public static final long NO_LATEST_BOUND = Long.MAX_VALUE;
	public static final long WORKING_MINUTE_MILLIS = 60_000L;

	public DurationCompressionPlan {
		proposedDurations = Map.copyOf(proposedDurations);
		criticalTaskIds = List.copyOf(criticalTaskIds);
	}

	/** Dependency relationship using DependencyType.Kind codes FF=0, FS=1, SF=2 and SS=3. */
	public record Link(long predecessorId, int type, long lagMillis) { }

	/**
	 * Task inputs contain only immutable schedule facts. Offset bounds share one project origin and are expressed in
	 * scheduled working milliseconds. Unbounded values use the public sentinels. Callers translate date constraints to
	 * these bounds before calculation.
	 */
	public record Activity(long id, long durationMillis, boolean summary, boolean started,
		boolean milestone, boolean editable, long earliestStartOffsetMillis,
		long earliestFinishOffsetMillis, long latestStartOffsetMillis,
		long latestFinishOffsetMillis, List<Link> links, boolean fixedWork) {
		public Activity {
			links = List.copyOf(links);
		}

		public Activity(long id, long durationMillis, boolean summary, boolean started, boolean milestone,
				boolean editable, long earliestStartOffsetMillis, long earliestFinishOffsetMillis,
				long latestStartOffsetMillis, long latestFinishOffsetMillis, List<Link> links) {
			this(id, durationMillis, summary, started, milestone, editable, earliestStartOffsetMillis,
				earliestFinishOffsetMillis, latestStartOffsetMillis, latestFinishOffsetMillis, links, false);
		}
	}

	/** User supplied values. Exclusions take precedence over per-task and uniform compression. */
	public record Options(double uniformCompressionFraction, Map<Long, Long> shortenedDurationsMillis,
		Set<Long> excludedTaskIds, double aggregationFraction) {
		public Options {
			shortenedDurationsMillis = Map.copyOf(shortenedDurationsMillis);
			excludedTaskIds = Set.copyOf(excludedTaskIds);
		}
	}

	public static DurationCompressionPlan calculate(Collection<Activity> source, Options options) {
		Objects.requireNonNull(source, "source");
		Objects.requireNonNull(options, "options");
		validateFraction(options.uniformCompressionFraction(), false, "uniformCompressionFraction");
		validateFraction(options.aggregationFraction(), true, "aggregationFraction");
		Map<Long, Activity> activities = new LinkedHashMap<>();
		for (Activity activity : source) {
			Objects.requireNonNull(activity, "activity");
			if (activity.id() == 0L || activity.durationMillis() < 0L)
				throw new IllegalArgumentException("Activity id must be nonzero and duration cannot be negative");
			if (activities.putIfAbsent(activity.id(), activity) != null)
				throw new IllegalArgumentException("Duplicate activity id " + activity.id());
		}
		for (long id : options.excludedTaskIds())
			if (!activities.containsKey(id)) throw new IllegalArgumentException("Unknown excluded task id " + id);
		for (long id : options.shortenedDurationsMillis().keySet())
			if (!activities.containsKey(id)) throw new IllegalArgumentException("Unknown shortened task id " + id);

		List<Long> order = topologicalOrder(activities);
		Map<Long, Long> proposed = new LinkedHashMap<>();
		Map<Long, Long> safety = new HashMap<>();
		for (Activity activity : activities.values()) {
			long duration = activity.durationMillis();
			long scheduledDuration = activity.summary() ? 0L : duration;
			boolean eligible = !activity.summary() && !activity.started() && !activity.milestone() && activity.editable()
				&& !activity.fixedWork();
			Long individual = options.shortenedDurationsMillis().get(activity.id());
			long next = duration;
			if (eligible && !options.excludedTaskIds().contains(activity.id())) {
				if (individual != null) {
					if (individual.longValue() <= 0L || individual.longValue() >= duration)
						throw new IllegalArgumentException("Individual duration must be positive and shorter than its task");
					next = roundUpMinute(individual.longValue(), duration);
				} else if (options.uniformCompressionFraction() > 0D && duration > 0L) {
					next = uniformlyShortened(duration, options.uniformCompressionFraction());
				}
			}
			proposed.put(activity.id(), Long.valueOf(next));
			safety.put(activity.id(), Long.valueOf(scheduledDuration - (activity.summary() ? 0L : next)));
		}

		Schedule original = schedule(activities, order, scheduleDurations(activities, durations(activities)));
		Schedule compressed = schedule(activities, order, scheduleDurations(activities, proposed));
		List<Long> critical = compressed.criticalTaskIds();
		long extracted = maximumCriticalPathSavings(compressed, safety);
		long buffer = roundUpMinute(BigDecimal.valueOf(extracted)
			.multiply(BigDecimal.valueOf(options.aggregationFraction()))
			.setScale(0, RoundingMode.CEILING).longValueExact(), Long.MAX_VALUE);
		return new DurationCompressionPlan(proposed, critical, original.finishOffsetMillis(),
			compressed.finishOffsetMillis(), extracted, buffer, options.aggregationFraction());
	}

	/** Captures live task values as immutable inputs and calculates without changing the project. */
	public static DurationCompressionPlan calculate(Project project, CriticalChainService.Analysis analysis,
		Options options) {
		return calculate(captureActivities(project, analysis), options);
	}

	/** Captures all project outline tasks and dependency/resource ordering as detached values. */
	public static List<Activity> captureActivities(Project project, CriticalChainService.Analysis analysis) {
		Objects.requireNonNull(project, "project");
		Map<Long, Task> tasks = new LinkedHashMap<>();
		List<Task> source = new ArrayList<>(project.getTaskList());
		source.addAll(ProjectHierarchyQueries.outline(project));
		for (Task task : source) {
			Task previous = tasks.putIfAbsent(Long.valueOf(task.getUniqueId()), task);
			if (previous != null && previous != task)
				throw new IllegalArgumentException("Duplicate task unique id " + task.getUniqueId());
		}
		long origin = project.getStart();
		FrozenCalendar clock = FrozenCalendar.capture(project.getEffectiveWorkCalendar());
		Map<Long, List<Long>> resourcePredecessors = analysis == null ? Map.of() : analysis.resourcePredecessors();
		var durationField = Configuration.getFieldFromId("Field.duration");
		List<Activity> result = new ArrayList<>(tasks.size());
		for (Task task : tasks.values()) {
			if (task.isWbsParent() && (task.isManuallyScheduled()
					|| task.getConstraintTypeKind() != ConstraintType.Kind.ASAP))
				throw new IllegalArgumentException("Duration preview does not support manually scheduled or constrained summary tasks: "
						+ task.getUniqueId());
			if (task instanceof NormalTask normal && normal.getTaskCalendar() != null
					&& normal.getTaskCalendar() != project.getWorkCalendar())
				throw new IllegalArgumentException("Duration preview does not support task-specific calendars: " + task.getUniqueId());
			List<Link> links = new ArrayList<>();
			Set<Link> unique = new HashSet<>();
			for (Object value : task.getPredecessorList()) {
				if (!(value instanceof Dependency dependency) || dependency.isDisabled()) continue;
				if (Duration.isPercent(dependency.getLag()))
					throw new IllegalArgumentException("Duration preview does not support percentage dependency lags");
				if (!(dependency.getPredecessor() instanceof Task predecessor)
						|| !tasks.containsKey(Long.valueOf(predecessor.getUniqueId()))) continue;
				if (task.isWbsParent() || predecessor.isWbsParent())
					throw new IllegalArgumentException("Duration preview does not support dependencies on summary tasks");
				Link link = new Link(predecessor.getUniqueId(), dependency.getDependencyType(),
					Duration.millis(dependency.getLag()));
				if (unique.add(link)) links.add(link);
			}
			for (long predecessor : resourcePredecessors.getOrDefault(Long.valueOf(task.getUniqueId()), List.of())) {
				Link link = new Link(predecessor, DependencyType.Kind.FS.code(), 0L);
				if (tasks.containsKey(Long.valueOf(predecessor)) && unique.add(link)) links.add(link);
			}
			long[] bounds = constraintBounds(task, origin, clock);
			boolean started = task.getActualStart() != 0L || task.isComplete() || task.getPercentComplete() > 0D;
			result.add(new Activity(task.getUniqueId(), Math.max(0L, Duration.millis(task.getDuration())),
				task.isSummary(), started, task.isMilestone(), !durationField.isReadOnly(task, null),
				bounds[0], bounds[1], bounds[2], bounds[3], links, needsMoreUnitsWhenShorter(task)));
		}
		return List.copyOf(result);
	}

	/** With fixed work, a shorter duration raises the units of the assigned resources instead of saving time. */
	private static boolean needsMoreUnitsWhenShorter(Task task) {
		return task instanceof NormalTask normal && normal.hasRealAssignments()
				&& SchedulingType.Kind.fromCode(normal.getSchedulingType()) == SchedulingType.Kind.FIXED_WORK;
	}

	private static long[] constraintBounds(Task task, long origin, FrozenCalendar clock) {
		long earliestStart = NO_EARLIEST_BOUND;
		long earliestFinish = NO_EARLIEST_BOUND;
		long latestStart = NO_LATEST_BOUND;
		long latestFinish = NO_LATEST_BOUND;
		if (task.isManuallyScheduled()) {
			long start = clock.workingMillis(origin, task.getStart());
			earliestStart = start;
			latestStart = start;
		}
		ConstraintType.Kind kind = task.getConstraintTypeKind();
		if (kind == null) throw new IllegalArgumentException("Unsupported task constraint type " + task.getConstraintType());
		long date = clock.workingMillis(origin, task.getConstraintDate());
		switch (kind) {
			case ASAP -> { }
			case ALAP -> earliestStart = Math.max(earliestStart, clock.workingMillis(origin, task.getLateStart()));
			case MSO -> { earliestStart = date; latestStart = date; }
			case MFO -> { earliestFinish = date; latestFinish = date; }
			case SNET -> earliestStart = Math.max(earliestStart, date);
			case SNLT -> latestStart = Math.min(latestStart, date);
			case FNET -> earliestFinish = date;
			case FNLT -> latestFinish = date;
			default -> throw new IllegalArgumentException("Unsupported task constraint type " + kind);
		}
		return new long[]{earliestStart, earliestFinish, latestStart, latestFinish};
	}

	private static void validateFraction(double value, boolean allowOne, String name) {
		if (!Double.isFinite(value) || value < 0D || value > (allowOne ? 1D : Math.nextDown(1D)))
			throw new IllegalArgumentException(name + " is out of range");
	}

	private static long roundUpMinute(long value, long maximum) {
		if (value <= 0L) return 0L;
		long remainder = value % WORKING_MINUTE_MILLIS;
		long rounded = remainder == 0L ? value : Math.addExact(value, WORKING_MINUTE_MILLIS - remainder);
		return Math.min(rounded, maximum);
	}

	private static long uniformlyShortened(long duration, double fraction) {
		BigDecimal remaining = BigDecimal.ONE.subtract(BigDecimal.valueOf(fraction));
		long raw = BigDecimal.valueOf(duration).multiply(remaining).setScale(0, RoundingMode.CEILING).longValueExact();
		return roundUpMinute(raw, duration);
	}

	private static Map<Long, Long> durations(Map<Long, Activity> activities) {
		Map<Long, Long> result = new HashMap<>();
		activities.forEach((id, activity) -> result.put(id, Long.valueOf(activity.durationMillis())));
		return result;
	}

	private static Map<Long, Long> scheduleDurations(Map<Long, Activity> activities, Map<Long, Long> proposed) {
		Map<Long, Long> result = new HashMap<>(proposed);
		activities.forEach((id, activity) -> {
			if (activity.summary()) result.put(id, Long.valueOf(0L));
		});
		return result;
	}

	private static List<Long> topologicalOrder(Map<Long, Activity> activities) {
		Map<Long, Integer> indegree = new HashMap<>();
		Map<Long, List<Long>> successors = new HashMap<>();
		for (Activity activity : activities.values()) {
			Set<Long> predecessors = new HashSet<>();
			Set<Link> uniqueLinks = new HashSet<>();
			for (Link link : activity.links()) {
				if (link.predecessorId() == 0L || link.predecessorId() == activity.id()
						|| !activities.containsKey(link.predecessorId()) || link.type() < 0 || link.type() > 3
						|| !uniqueLinks.add(link))
					throw new IllegalArgumentException("Invalid or duplicate dependency on task " + activity.id());
				if (predecessors.add(link.predecessorId()))
					successors.computeIfAbsent(link.predecessorId(), ignored -> new ArrayList<>()).add(activity.id());
			}
			indegree.put(activity.id(), Integer.valueOf(predecessors.size()));
			validateBounds(activity);
		}
		ArrayDeque<Long> ready = new ArrayDeque<>();
		activities.keySet().stream().filter(id -> indegree.get(id).intValue() == 0).sorted().forEach(ready::addLast);
		List<Long> order = new ArrayList<>(activities.size());
		while (!ready.isEmpty()) {
			long id = ready.removeFirst();
			order.add(Long.valueOf(id));
			for (long successor : successors.getOrDefault(id, List.of())) {
				int left = indegree.compute(successor, (ignored, count) -> Integer.valueOf(count.intValue() - 1)).intValue();
				if (left == 0) ready.addLast(Long.valueOf(successor));
			}
		}
		if (order.size() != activities.size()) throw new IllegalArgumentException("Task graph contains a cycle");
		return order;
	}

	private static void validateBounds(Activity activity) {
		if (activity.earliestStartOffsetMillis() != NO_EARLIEST_BOUND
				&& activity.latestStartOffsetMillis() != NO_LATEST_BOUND
				&& activity.earliestStartOffsetMillis() > activity.latestStartOffsetMillis())
			throw new IllegalArgumentException("Inconsistent start constraints for task " + activity.id());
		if (activity.earliestFinishOffsetMillis() != NO_EARLIEST_BOUND
				&& activity.latestFinishOffsetMillis() != NO_LATEST_BOUND
				&& activity.earliestFinishOffsetMillis() > activity.latestFinishOffsetMillis())
			throw new IllegalArgumentException("Inconsistent finish constraints for task " + activity.id());
	}

	private static Schedule schedule(Map<Long, Activity> activities, List<Long> order, Map<Long, Long> durations) {
		Map<Long, Long> starts = new HashMap<>();
		Map<Long, Long> finishes = new HashMap<>();
		Map<Long, List<Long>> tightPredecessors = new HashMap<>();
		for (long id : order) {
			Activity activity = activities.get(id);
			long duration = durations.get(id).longValue();
			long start = activity.earliestStartOffsetMillis() == NO_EARLIEST_BOUND ? 0L : activity.earliestStartOffsetMillis();
			if (activity.earliestFinishOffsetMillis() != NO_EARLIEST_BOUND)
				start = Math.max(start, Math.subtractExact(activity.earliestFinishOffsetMillis(), duration));
			for (Link link : activity.links()) {
				long predecessorStart = starts.get(link.predecessorId()).longValue();
				long predecessorDuration = durations.get(link.predecessorId()).longValue();
				long bound = dependencyStartBound(link.type(), predecessorStart, predecessorDuration, duration, link.lagMillis());
				if (bound > start) start = bound;
			}
			long finish = Math.addExact(start, duration);
			if (activity.latestStartOffsetMillis() != NO_LATEST_BOUND && start > activity.latestStartOffsetMillis()
					|| activity.latestFinishOffsetMillis() != NO_LATEST_BOUND && finish > activity.latestFinishOffsetMillis())
				throw new IllegalArgumentException("Compressed plan violates a latest-date constraint for task " + id);
			starts.put(id, Long.valueOf(start));
			finishes.put(id, Long.valueOf(finish));
			List<Long> tight = new ArrayList<>();
			for (Link link : activity.links()) {
				long bound = dependencyStartBound(link.type(), starts.get(link.predecessorId()).longValue(),
					durations.get(link.predecessorId()).longValue(), duration, link.lagMillis());
				if (bound == start) tight.add(Long.valueOf(link.predecessorId()));
			}
			tightPredecessors.put(id, List.copyOf(tight));
		}
		long finish = finishes.isEmpty() ? 0L : finishes.values().stream().mapToLong(Long::longValue).max().orElseThrow();
		Set<Long> critical = new LinkedHashSet<>();
		List<Long> reverse = new ArrayList<>(order);
		java.util.Collections.reverse(reverse);
		for (long id : reverse) {
			if (finishes.get(id).longValue() == finish) critical.add(Long.valueOf(id));
			if (critical.contains(id)) critical.addAll(tightPredecessors.get(id));
		}
		List<Long> criticalOrder = order.stream().filter(critical::contains)
			.sorted(Comparator.comparingLong((Long id) -> starts.get(id).longValue()).thenComparingLong(Long::longValue)).toList();
		return new Schedule(finish, Map.copyOf(starts), Map.copyOf(finishes), Map.copyOf(tightPredecessors),
			criticalOrder, List.copyOf(order));
	}

	private static long dependencyStartBound(int type, long predecessorStart, long predecessorDuration,
		long successorDuration, long lag) {
		return switch (type) {
			case 0 -> Math.subtractExact(Math.addExact(Math.addExact(predecessorStart, predecessorDuration), lag), successorDuration); // FF
			case 1 -> Math.addExact(Math.addExact(predecessorStart, predecessorDuration), lag); // FS
			case 2 -> Math.subtractExact(Math.addExact(predecessorStart, lag), successorDuration); // SF
			case 3 -> Math.addExact(predecessorStart, lag); // SS
			default -> throw new IllegalArgumentException("Unsupported dependency type " + type);
		};
	}

	private static long maximumCriticalPathSavings(Schedule schedule, Map<Long, Long> saving) {
		Map<Long, Long> through = new HashMap<>();
		long maximum = 0L;
		Set<Long> critical = Set.copyOf(schedule.criticalTaskIds());
		for (long id : schedule.topologicalOrder()) {
			if (!critical.contains(id)) continue;
			long prior = 0L;
			for (long predecessor : schedule.tightPredecessors().get(id))
				prior = Math.max(prior, through.getOrDefault(predecessor, 0L));
			long total = Math.addExact(prior, saving.get(id).longValue());
			through.put(id, Long.valueOf(total));
			if (schedule.finishes().get(id).longValue() == schedule.finishOffsetMillis()) maximum = Math.max(maximum, total);
		}
		return maximum;
	}

	private record Schedule(long finishOffsetMillis, Map<Long, Long> starts, Map<Long, Long> finishes,
		Map<Long, List<Long>> tightPredecessors, List<Long> criticalTaskIds,
		List<Long> topologicalOrder) { }
}

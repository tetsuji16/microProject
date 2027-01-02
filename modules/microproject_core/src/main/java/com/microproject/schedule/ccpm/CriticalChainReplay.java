/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.schedule.ccpm;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeMap;

import com.microproject.datatype.Duration;
import com.microproject.model.calendar.CalendarDefinition;
import com.microproject.model.dependency.DependencyType;
import com.microproject.schedule.ConstraintType;

/** Reconstructs project-buffer measurements from a frozen plan and actual finish dates. */
public final class CriticalChainReplay {
	private CriticalChainReplay() { }

	/** Stable cause of a missing measurement, for callers that show it in their own words. */
	public enum Reason {
		ACTUALS_MISSING, INVALID_ACTUAL_DATES, TASK_NOT_IN_PLAN, NO_BUFFER, NO_CHAIN_DURATION,
		MISSING_PLAN_TASK, DEPENDENCY_CYCLE, INVALID_PLAN_DATA, MISSING_ACTUAL_START,
		UNSUPPORTED_CONSTRAINT, CONSTRAINT_CONFLICT, OTHER
	}

	/** The cause and, when one task is to blame, its unique id. */
	public record Missing(Reason reason, Long taskId) { }

	/** One completion-time forecast. Nullable measurements mean the evidence was insufficient. */
	public record Point(Instant observedAt, Double progressPercent, Long forecastFinishMillis,
		Long rawDelayMillis, Long consumedMillis, Long remainingMillis, Long overrunMillis,
		Long deltaConsumedMillis, Double consumptionPercent, Set<Long> completedTaskIds,
		String missingReason, Missing missing) {
		public Point {
			Objects.requireNonNull(observedAt, "observedAt");
			completedTaskIds = Set.copyOf(completedTaskIds);
		}
		public boolean measurable() { return missingReason == null; }
	}

	/** Generation-level replay result when no individual completion point can report failure. */
	public record Replay(List<Point> points, String missingReason, Missing missing) {
		public Replay { points = List.copyOf(points); }
		public boolean available() { return missingReason == null; }
	}

	private record Dates(long start, long finish) { }
	private record Event(long finish, long id, PlanGenerations.Actual actual) { }

	/** Replays only immutable plan data and actuals captured for that plan generation. */
	public static Replay replay(PlanGenerations.Plan plan, Map<Long, PlanGenerations.Actual> actuals) {
		Objects.requireNonNull(plan, "plan");
		Objects.requireNonNull(actuals, "actuals");
		if (plan.activities().isEmpty()) return new Replay(List.of(), "Plan has no activities", new Missing(Reason.INVALID_PLAN_DATA, null));
		for (Long id : plan.activities().keySet()) {
			if (!actuals.containsKey(id) || actuals.get(id) == null)
				return new Replay(List.of(), "Actual state is missing for task " + id,
					new Missing(Reason.ACTUALS_MISSING, id));
		}
		List<Event> events = new ArrayList<>();
		String invalidWithoutDate = null;
		Missing invalidWithoutDateCode = null;
		for (var entry : actuals.entrySet()) {
			var actual = entry.getValue();
			if (actual == null) continue;
			if (actual.finish() > 0L) events.add(new Event(actual.finish(), entry.getKey(), actual));
			else if (actual.finish() < 0L || actual.start() < 0L) {
				invalidWithoutDate = "Invalid actual dates without a replay date for task " + entry.getKey();
				invalidWithoutDateCode = new Missing(Reason.INVALID_ACTUAL_DATES, entry.getKey());
			}
		}
		events.sort(Comparator.comparingLong(Event::finish).thenComparingLong(Event::id));
		if (events.isEmpty()) return new Replay(List.of(), invalidWithoutDate, invalidWithoutDateCode);

		TreeMap<Long, List<Event>> groups = new TreeMap<>();
		for (Event event : events) groups.computeIfAbsent(event.finish(), ignored -> new ArrayList<>()).add(event);
		List<Point> points = new ArrayList<>(groups.size());
		Long previousConsumed = null;
		Map<Long, PlanGenerations.Actual> throughDate = new HashMap<>();
		String invalidThroughDate = null;
		Missing invalidThroughDateCode = null;
		for (var group : groups.entrySet()) {
			Set<Long> thisGroup = new LinkedHashSet<>();
			for (Event event : group.getValue()) {
				throughDate.put(event.id(), event.actual());
				thisGroup.add(event.id());
			}
			if (invalidThroughDate == null) {
				for (Long id : thisGroup) {
					PlanGenerations.Actual actual = throughDate.get(id);
					if (!plan.activities().containsKey(id)) {
						invalidThroughDate = "Actual task is not part of this plan generation: " + id;
						invalidThroughDateCode = new Missing(Reason.TASK_NOT_IN_PLAN, id);
						break;
					}
					if (actual.start() < 0L || (actual.start() != 0L && actual.start() > actual.finish())) {
						invalidThroughDate = "Invalid actual dates for task " + id;
						invalidThroughDateCode = new Missing(Reason.INVALID_ACTUAL_DATES, id);
						break;
					}
				}
			}
			Set<Long> completed = new LinkedHashSet<>(throughDate.keySet());
			if (invalidThroughDate != null) {
				points.add(missing(Instant.ofEpochMilli(group.getKey()), thisGroup, invalidThroughDate,
					invalidThroughDateCode));
				previousConsumed = null;
				continue;
			}
			try {
				long forecastFinish = forecastFinish(plan, throughDate, group.getKey());
				Double progress = progress(plan, completed);
				long rawDelay = plan.calendar().workingMillis(plan.baseline().projectFinishMillis(), forecastFinish);
				if (plan.baseline().projectBufferMillis() <= 0L) {
					points.add(new Point(Instant.ofEpochMilli(group.getKey()), progress, forecastFinish, rawDelay,
						null, null, null, null, null, thisGroup, "Project buffer is zero or missing",
						new Missing(Reason.NO_BUFFER, null)));
					previousConsumed = null;
					continue;
				}
				long positiveDelay = Math.max(0L, rawDelay);
				long consumed = Math.min(plan.baseline().projectBufferMillis(), positiveDelay);
				long remaining = plan.baseline().projectBufferMillis() - consumed;
				long overrun = Math.max(0L, positiveDelay - plan.baseline().projectBufferMillis());
				long delta = previousConsumed == null ? consumed : consumed - previousConsumed.longValue();
				String missingReason = progress == null ? "Critical-chain duration is zero or missing" : null;
				points.add(new Point(Instant.ofEpochMilli(group.getKey()), progress, forecastFinish, rawDelay,
					consumed, remaining, overrun, delta,
					100D * consumed / plan.baseline().projectBufferMillis(), thisGroup, missingReason,
					progress == null ? new Missing(Reason.NO_CHAIN_DURATION, null) : null));
				previousConsumed = Long.valueOf(consumed);
			} catch (ReplayFailure failure) {
				points.add(missing(Instant.ofEpochMilli(group.getKey()), completed, failure.getMessage(), failure.missing()));
				previousConsumed = null;
			} catch (RuntimeException failure) {
				String reason = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
				points.add(missing(Instant.ofEpochMilli(group.getKey()), completed, "Could not replay dates: " + reason,
					new Missing(Reason.OTHER, null)));
				previousConsumed = null;
			}
		}
		return new Replay(points, invalidWithoutDate, invalidWithoutDateCode);
	}

	private static Point missing(Instant at, Set<Long> completed, String reason, Missing code) {
		return new Point(at, null, null, null, null, null, null, null, null, completed, reason, code);
	}

	static Double progress(PlanGenerations.Plan plan, Set<Long> completed) {
		long total = 0L;
		long done = 0L;
		for (Long id : plan.baseline().criticalTaskIds()) {
			var activity = plan.activities().get(id);
			if (activity == null) return null;
			long duration = Math.max(0L, activity.durationMillis());
			total = Math.addExact(total, duration);
			if (completed.contains(id)) done = Math.addExact(done, duration);
		}
		return total == 0L ? null : 100D * done / total;
	}

	private static long forecastFinish(PlanGenerations.Plan plan,
		Map<Long, PlanGenerations.Actual> completed, long asOf) throws ReplayFailure {
		Map<Long, Dates> scheduled = new HashMap<>();
		long finish = asOf;
		for (Long id : topologicalOrder(plan)) {
			Dates dates = scheduleActivity(plan, id.longValue(), completed, asOf, scheduled);
			scheduled.put(id, dates);
			finish = Math.max(finish, dates.finish());
		}
		return finish;
	}

	private static List<Long> topologicalOrder(PlanGenerations.Plan plan) throws ReplayFailure {
		List<Long> ids = new ArrayList<>(plan.activities().keySet());
		ids.sort(Long::compareTo);
		Map<Long, List<Long>> successors = new HashMap<>();
		Map<Long, Integer> indegrees = new HashMap<>();
		for (Long id : ids) {
			PlanGenerations.Activity activity = plan.activities().get(id);
			Set<Long> before = new LinkedHashSet<>();
			for (PlanGenerations.Link link : activity.dependencies()) before.add(link.predecessor());
			before.addAll(activity.resourcePredecessors());
			for (Long predecessor : before) {
				if (!plan.activities().containsKey(predecessor))
					throw new ReplayFailure(Reason.MISSING_PLAN_TASK, predecessor, "Plan link references missing task " + predecessor);
				successors.computeIfAbsent(predecessor, ignored -> new ArrayList<>()).add(id);
			}
			indegrees.put(id, Integer.valueOf(before.size()));
		}
		PriorityQueue<Long> ready = new PriorityQueue<>();
		for (Long id : ids) if (indegrees.get(id).intValue() == 0) ready.add(id);
		List<Long> order = new ArrayList<>(ids.size());
		while (!ready.isEmpty()) {
			Long id = ready.remove();
			order.add(id);
			for (Long successor : successors.getOrDefault(id, List.of())) {
				int remaining = indegrees.get(successor).intValue() - 1;
				indegrees.put(successor, Integer.valueOf(remaining));
				if (remaining == 0) ready.add(successor);
			}
		}
		if (order.size() != ids.size()) throw new ReplayFailure(Reason.DEPENDENCY_CYCLE, null, "Plan contains a dependency cycle");
		return order;
	}

	private static Dates scheduleActivity(PlanGenerations.Plan plan, long id,
		Map<Long, PlanGenerations.Actual> completed, long asOf, Map<Long, Dates> scheduled) throws ReplayFailure {
		PlanGenerations.Activity activity = plan.activities().get(id);
		if (activity == null) throw new ReplayFailure(Reason.MISSING_PLAN_TASK, id, "Plan references missing task " + id);
		if (activity.durationMillis() < 0L)
			throw new ReplayFailure(Reason.INVALID_PLAN_DATA, id, "Negative fixed duration for task " + id);
		if (activity.start() <= 0L || activity.finish() <= 0L)
			throw new ReplayFailure(Reason.INVALID_PLAN_DATA, id, "Fixed plan dates are missing for task " + id);
		PlanGenerations.Actual actual = completed.get(id);
		if (actual != null) {
			long start = actual.start() == 0L ? activity.start() : actual.start();
			return new Dates(start, actual.finish());
		}
		CalendarDefinition calendar = activity.calendar().copyDefinition();
		long start = activity.finish() <= asOf ? asOf : activity.start();
		List<Long> startAnchors = new ArrayList<>();
		List<Long> finishAnchors = new ArrayList<>();
		for (PlanGenerations.Link link : activity.dependencies()) {
			Dates predecessor = scheduled.get(link.predecessor());
			if (predecessor == null) throw new ReplayFailure(Reason.MISSING_PLAN_TASK, id, "Plan predecessor was not scheduled for task " + id);
			DependencyType.Kind kind;
			try { kind = DependencyType.Kind.fromCode(link.type()); }
			catch (IllegalArgumentException invalid) { throw new ReplayFailure(Reason.INVALID_PLAN_DATA, id, "Unknown dependency type for task " + id); }
			long anchor;
			if (kind.predecessorUsesFinish()) anchor = predecessor.finish();
			else {
				if (completed.containsKey(link.predecessor())
					&& completed.get(link.predecessor()).start() == 0L)
					throw new ReplayFailure(Reason.MISSING_ACTUAL_START, id,
						"Actual start is missing for start-based link to task " + id);
				anchor = predecessor.start();
			}
			long lag = lagMillis(link.lag(), plan.activities().get(link.predecessor()).durationMillis());
			if (lag != 0L) anchor = calendar.add(anchor, lag, kind == DependencyType.Kind.FF);
			if (kind == DependencyType.Kind.SF && !Duration.isElapsed(link.lag()))
				anchor = calendar.adjustInsideCalendar(anchor, true);
			if (kind.successorUsesFinish()) finishAnchors.add(anchor); else startAnchors.add(anchor);
		}
		for (Long predecessorId : activity.resourcePredecessors()) {
			Dates predecessor = scheduled.get(predecessorId);
			if (predecessor == null) throw new ReplayFailure(Reason.MISSING_PLAN_TASK, id, "Resource predecessor was not scheduled for task " + id);
			startAnchors.add(predecessor.finish());
		}
		for (Long bound : startAnchors) start = Math.max(start, bound.longValue());
		for (Long bound : finishAnchors) start = Math.max(start, calendar.add(bound.longValue(), -activity.durationMillis(), true));
		start = Math.max(start, constraintStart(activity, calendar, start));
		start = calendar.adjustInsideCalendar(start, false);
		long finish = calendar.add(start, activity.durationMillis(), true);
		validateConstraints(activity, start, finish);
		return new Dates(start, finish);
	}

	private static long constraintStart(PlanGenerations.Activity activity, CalendarDefinition calendar,
		long start) throws ReplayFailure {
		ConstraintType.Kind type = ConstraintType.Kind.fromCodeOrNull(activity.constraintType());
		long date = activity.constraintDate();
		if (type == null) throw new ReplayFailure(Reason.UNSUPPORTED_CONSTRAINT, activity.id(),
			"Unsupported constraint type " + activity.constraintType() + " for task " + activity.id());
		return switch (type) {
			case ASAP -> start;
			case ALAP -> throw new ReplayFailure(Reason.UNSUPPORTED_CONSTRAINT, activity.id(),
				"ALAP needs a project deadline for task " + activity.id());
			case MSO, SNET -> Math.max(start, date);
			case MFO -> calendar.add(date, -activity.durationMillis(), true);
			case FNET -> Math.max(start, calendar.add(date, -activity.durationMillis(), true));
			case SNLT, FNLT -> start;
			case HAMM -> throw new ReplayFailure(Reason.UNSUPPORTED_CONSTRAINT, activity.id(),
				"HAMM constraint cannot be replayed for task " + activity.id());
		};
	}

	private static void validateConstraints(PlanGenerations.Activity activity, long start, long finish) throws ReplayFailure {
		ConstraintType.Kind type = ConstraintType.Kind.fromCodeOrNull(activity.constraintType());
		if (type == null) throw new ReplayFailure(Reason.UNSUPPORTED_CONSTRAINT, activity.id(),
			"Unsupported constraint type " + activity.constraintType() + " for task " + activity.id());
		long date = activity.constraintDate();
		switch (type) {
			case SNET -> { if (start < date) throw new ReplayFailure(Reason.CONSTRAINT_CONFLICT, activity.id(),
				"Start constraint cannot be met for task " + activity.id()); }
			case FNET -> { if (finish < date) throw new ReplayFailure(Reason.CONSTRAINT_CONFLICT, activity.id(),
				"Finish constraint cannot be met for task " + activity.id()); }
			case SNLT -> { if (start > date) throw new ReplayFailure(Reason.CONSTRAINT_CONFLICT, activity.id(),
				"Start constraint cannot be met for task " + activity.id()); }
			case FNLT -> { if (finish > date) throw new ReplayFailure(Reason.CONSTRAINT_CONFLICT, activity.id(),
				"Finish constraint cannot be met for task " + activity.id()); }
			case MSO -> { if (start != date) throw new ReplayFailure(Reason.CONSTRAINT_CONFLICT, activity.id(),
				"Must-start constraint conflicts for task " + activity.id()); }
			case MFO -> { if (finish != date) throw new ReplayFailure(Reason.CONSTRAINT_CONFLICT, activity.id(),
				"Must-finish constraint conflicts for task " + activity.id()); }
			default -> { }
		}
	}

	private static long lagMillis(long encoded, long predecessorDuration) throws ReplayFailure {
		if (!Duration.isPercent(encoded)) return Duration.millis(encoded);
		long percent = Duration.millis(encoded);
		double fraction = Double.parseDouble(Float.toString(Duration.getPercentAsDecimal(percent)));
		long millis = Math.round(Duration.millis(predecessorDuration) * fraction);
		return Duration.isElapsed(encoded) ? Duration.setAsElapsed(millis) : millis;
	}

	private static final class ReplayFailure extends Exception {
		private static final long serialVersionUID = 1L;
		private final Reason reason;
		private final Long taskId;

		ReplayFailure(Reason reason, Long taskId, String message) {
			super(message);
			this.reason = reason;
			this.taskId = taskId;
		}

		Missing missing() { return new Missing(reason, taskId); }
	}
}

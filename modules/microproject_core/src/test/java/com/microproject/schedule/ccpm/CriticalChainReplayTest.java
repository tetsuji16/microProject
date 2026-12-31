/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.schedule.ccpm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.calendar.WorkingHours;
import com.microproject.model.dependency.DependencyType;

class CriticalChainReplayTest {
	private static final long DAY = 24L * 60L * 60L * 1000L;
	private static final long START = DAY;

	@Test
	void replaysPlanDeltaAndRecoveryFromOnlyCompletedActuals() {
		PlanGenerations.Plan plan = plan(new long[]{DAY, DAY, DAY, DAY, 5 * DAY},
			new int[]{0, 1, 2, 3}, 5 * DAY);
		Map<Long, PlanGenerations.Actual> actuals = new LinkedHashMap<>();
		actuals.put(1L, actual(START, START + DAY));
		actuals.put(2L, actual(START + DAY, START + 2 * DAY + DAY));
		actuals.put(3L, actual(START + 2 * DAY, START + 3 * DAY + 2 * DAY));
		actuals.put(4L, actual(START + 3 * DAY, START + 4 * DAY + 3 * DAY));
		actuals.put(5L, actual(START + 4 * DAY, START + 9 * DAY + DAY));

		List<CriticalChainReplay.Point> points = replay(plan, actuals).points();

		assertEquals(List.of(0D, 20D, 40D, 60D, 20D),
			points.stream().map(CriticalChainReplay.Point::consumptionPercent).toList());
		assertEquals(List.of(0L, DAY, 2 * DAY, 3 * DAY, DAY),
			points.stream().map(CriticalChainReplay.Point::consumedMillis).toList());
		assertEquals(List.of(0L, DAY, DAY, DAY, -2 * DAY),
			points.stream().map(CriticalChainReplay.Point::deltaConsumedMillis).toList());
		assertEquals(List.of(25D, 50D, 75D, 100D, 100D),
			points.stream().map(CriticalChainReplay.Point::progressPercent).toList());
		assertEquals(points.getFirst(), replay(plan,
			Map.of(1L, actual(START, START + DAY))).points().getFirst());
	}

	@Test
	void repeatedInheritedTwoDayDelayIsCountedOnce() {
		PlanGenerations.Plan plan = plan(new long[]{DAY, DAY, DAY, DAY}, new int[]{0, 1, 2, 3}, 4 * DAY);
		Map<Long, PlanGenerations.Actual> actuals = Map.of(
			1L, actual(START, START + 3 * DAY),
			2L, actual(START + DAY, START + 4 * DAY),
			3L, actual(START + 2 * DAY, START + 5 * DAY),
			4L, actual(START + 3 * DAY, START + 6 * DAY));

		List<CriticalChainReplay.Point> points = replay(plan, actuals).points();

		assertEquals(List.of(50D, 50D, 50D, 50D),
			points.stream().map(CriticalChainReplay.Point::consumptionPercent).toList());
	}

	@Test
	void parallelBranchSlackAndMergeExcessUseTheWorkingLinks() {
		WorkingCalendar calendar = calendar();
		Map<Long, PlanGenerations.Activity> activities = new LinkedHashMap<>();
		activities.put(1L, activity(1, START, START + 4 * DAY, 4 * DAY, calendar, List.of(), List.of()));
		activities.put(2L, activity(2, START, START + 5 * DAY, 5 * DAY, calendar, List.of(), List.of()));
		activities.put(3L, activity(3, START + 5 * DAY, START + 6 * DAY, DAY, calendar,
			List.of(new PlanGenerations.Link(1, DependencyType.Kind.FS.code(), 0), new PlanGenerations.Link(2, DependencyType.Kind.FS.code(), 0)), List.of()));
		PlanGenerations.Plan plan = makePlan(calendar, activities, List.of(1L, 2L, 3L), DAY);
		var insideSlack = replay(plan, Map.of(
			1L, actual(START, START + 5 * DAY), 2L, actual(START, START + 5 * DAY),
			3L, actual(START + 5 * DAY, START + 6 * DAY))).points().getFirst();
		assertEquals(0D, insideSlack.consumptionPercent());
		var overMerge = replay(plan, Map.of(
			1L, actual(START, START + 6 * DAY), 2L, actual(START, START + 5 * DAY),
			3L, actual(START + 6 * DAY, START + 8 * DAY))).points().getLast();
		assertEquals(100D, overMerge.consumptionPercent());
		assertEquals(DAY, overMerge.overrunMillis());
	}

	@Test
	void unfinishedIndependentBranchKeepsItsPlanAndProtectsItsMergeSlack() {
		WorkingCalendar calendar = calendar();
		Map<Long, PlanGenerations.Activity> activities = new LinkedHashMap<>();
		activities.put(1L, activity(1, START, START + 2 * DAY, 2 * DAY, calendar, List.of(), List.of()));
		activities.put(2L, activity(2, START, START + 5 * DAY, 5 * DAY, calendar, List.of(), List.of()));
		activities.put(3L, activity(3, START + 5 * DAY, START + 6 * DAY, DAY, calendar,
			List.of(new PlanGenerations.Link(1, DependencyType.Kind.FS.code(), 0),
				new PlanGenerations.Link(2, DependencyType.Kind.FS.code(), 0)), List.of()));
		PlanGenerations.Plan plan = makePlan(calendar, activities, List.of(1L, 3L), DAY);

		var point = replay(plan, Map.of(1L, actual(START, START + 3 * DAY))).points().getFirst();

		assertEquals(0D, point.consumptionPercent());
		assertEquals(0L, point.rawDelayMillis());
	}

	@Test
	void sameInstantCompletionsAreGroupedAndInputOrderDoesNotChangeReplay() {
		PlanGenerations.Plan plan = plan(new long[]{DAY, DAY}, new int[]{0, 1}, DAY);
		Map<Long, PlanGenerations.Actual> one = new LinkedHashMap<>();
		one.put(1L, actual(START, START + DAY));
		one.put(2L, actual(START + DAY, START + DAY));
		Map<Long, PlanGenerations.Actual> reversed = new LinkedHashMap<>();
		List<Map.Entry<Long, PlanGenerations.Actual>> entries = new ArrayList<>(one.entrySet());
		java.util.Collections.reverse(entries);
		entries.forEach(entry -> reversed.put(entry.getKey(), entry.getValue()));

		var forward = replay(plan, one).points();
		var reverse = replay(plan, reversed).points();

		assertEquals(1, forward.size());
		assertEquals(Set.of(1L, 2L), forward.getFirst().completedTaskIds());
		assertEquals(forward, reverse);
	}

	@Test
	void missingEvidenceIsExplicitAndReplayDoesNotModifyItsInputs() {
		PlanGenerations.Plan plan = plan(new long[]{DAY, DAY}, new int[]{0, 1}, DAY);
		Map<Long, PlanGenerations.Actual> actuals = new LinkedHashMap<>();
		actuals.put(1L, actual(START, START + DAY));
		var before = new LinkedHashMap<>(actuals);
		var zeroBuffer = makePlan(calendar(), plan.activities(), List.of(1L, 2L), 0L);

		var unavailable = replay(zeroBuffer, actuals).points().getFirst();
		assertEquals("Project buffer is zero or missing", unavailable.missingReason());
		assertNull(unavailable.consumedMillis());
		assertNull(unavailable.consumptionPercent());
		assertFalse(unavailable.measurable());
		assertEquals(before, actuals);
		assertTrue(plan.activities().containsKey(2L));
		var incomplete = CriticalChainReplay.replay(plan, Map.of(1L, actual(START, START + DAY)));
		assertFalse(incomplete.available());
		assertEquals("Actual state is missing for task 2", incomplete.missingReason());
	}

	@Test
	void deletedActualsRemoveTheCorrespondingReplayPoint() {
		PlanGenerations.Plan plan = plan(new long[]{DAY, DAY, DAY}, new int[]{0, 1, 2}, DAY);
		Map<Long, PlanGenerations.Actual> all = Map.of(1L, actual(START, START + DAY),
			2L, actual(START + DAY, START + 2 * DAY), 3L, actual(START + 2 * DAY, START + 3 * DAY));
		Map<Long, PlanGenerations.Actual> edited = Map.of(1L, actual(START, START + DAY),
			2L, actual(START + DAY, START + 3 * DAY), 3L, actual(START + 2 * DAY, START + 4 * DAY));
		Map<Long, PlanGenerations.Actual> corrected = Map.of(1L, actual(START, START + DAY),
			3L, actual(START + 2 * DAY, START + 3 * DAY));
		var originalPoints = replay(plan, all).points();
		var editedPoints = replay(plan, edited).points();
		assertEquals(3, originalPoints.size());
		assertEquals(originalPoints.getFirst(), editedPoints.getFirst());
		assertNotEquals(originalPoints.getLast(), editedPoints.getLast());
		assertEquals(2, replay(plan, corrected).points().size());
	}

	@Test
	void futureInvalidActualDoesNotChangeEarlierReplayPoints() {
		PlanGenerations.Plan plan = plan(new long[]{DAY, DAY, DAY}, new int[]{0, 1, 2}, DAY);
		Map<Long, PlanGenerations.Actual> beforeInvalid = Map.of(1L, actual(START, START + DAY));
		Map<Long, PlanGenerations.Actual> futureInvalid = Map.of(
			1L, actual(START, START + DAY), 2L, actual(START + 4 * DAY, START + 3 * DAY),
			3L, actual(START + 2 * DAY, START + 5 * DAY));

		var baselinePoint = replay(plan, beforeInvalid).points().getFirst();
		var points = replay(plan, futureInvalid).points();

		assertEquals(baselinePoint, points.getFirst());
		assertEquals("Invalid actual dates for task 2", points.get(1).missingReason());
		assertEquals("Invalid actual dates for task 2", points.getLast().missingReason());
	}

	@Test
	void weekendAndShortWorkPeriodsUseFrozenWorkingTime() {
		long friday = Instant.parse("2026-12-25T08:00:00Z").toEpochMilli();
		long monday = Instant.parse("2026-12-28T08:00:00Z").toEpochMilli();
		WorkingCalendar calendar = shortWeekCalendar();
		Map<Long, PlanGenerations.Activity> activities = new LinkedHashMap<>();
		activities.put(1L, activity(1, friday, friday + 4 * 60 * 60 * 1000L,
			4 * 60 * 60 * 1000L, calendar, List.of(), List.of()));
		activities.put(2L, activity(2, friday + 4 * 60 * 60 * 1000L, monday + 4 * 60 * 60 * 1000L,
			4 * 60 * 60 * 1000L, calendar, List.of(new PlanGenerations.Link(1, DependencyType.Kind.FS.code(), 0)), List.of()));
		PlanGenerations.Plan plan = makePlan(calendar, activities, List.of(1L, 2L), 4 * 60 * 60 * 1000L);

		var point = replay(plan,
			Map.of(1L, actual(friday, monday + 60 * 60 * 1000L))).points().getFirst();

		assertEquals(monday + 25 * 60 * 60 * 1000L, point.forecastFinishMillis());
		assertEquals(25D, point.consumptionPercent());
	}

	@Test
	void resourcePredecessorIsReplayedAsAWorkingFinishStartLink() {
		WorkingCalendar calendar = calendar();
		Map<Long, PlanGenerations.Activity> activities = new LinkedHashMap<>();
		activities.put(1L, activity(1, START, START + DAY, DAY, calendar, List.of(), List.of()));
		activities.put(2L, activity(2, START, START + DAY, DAY, calendar, List.of(), List.of(1L)));
		PlanGenerations.Plan plan = makePlan(calendar, activities, List.of(1L, 2L), DAY);

		var point = replay(plan,
			Map.of(1L, actual(START, START + 2 * DAY), 2L, actual(START + 2 * DAY, START + 3 * DAY))).points().getLast();

		assertEquals(100D, point.consumptionPercent());
		assertEquals(DAY, point.overrunMillis());
	}

	@Test
	void positiveWorkingLagIsAppliedAfterTheActualPredecessorFinish() {
		WorkingCalendar calendar = calendar();
		Map<Long, PlanGenerations.Activity> activities = new LinkedHashMap<>();
		activities.put(1L, activity(1, START, START + DAY, DAY, calendar, List.of(), List.of()));
		activities.put(2L, activity(2, START + 2 * DAY, START + 3 * DAY, DAY, calendar,
			List.of(new PlanGenerations.Link(1, DependencyType.Kind.FS.code(), DAY)), List.of()));
		PlanGenerations.Plan plan = makePlan(calendar, activities, List.of(1L, 2L), DAY);

		var point = replay(plan, Map.of(1L, actual(START, START + 2 * DAY),
			2L, actual(START + 2 * DAY, START + 4 * DAY))).points().getFirst();

		assertEquals(START + 4 * DAY, point.forecastFinishMillis());
		assertEquals(100D, point.consumptionPercent());
	}

	@Test
	void longDependencyChainDoesNotUseRecursiveScheduling() {
		int taskCount = 1_500;
		long[] durations = new long[taskCount];
		java.util.Arrays.fill(durations, DAY);
		PlanGenerations.Plan plan = plan(durations, new int[]{0}, DAY);

		var point = replay(plan, Map.of(1L, actual(START, START + DAY))).points().getFirst();

		assertTrue(point.measurable());
		assertEquals(100D, point.progressPercent());
	}

	private static PlanGenerations.Plan plan(long[] durations, int[] chain, long buffer) {
		WorkingCalendar calendar = calendar();
		Map<Long, PlanGenerations.Activity> activities = new LinkedHashMap<>();
		List<Long> ids = new ArrayList<>();
		for (int i = 0; i < durations.length; i++) {
			long id = i + 1L;
			List<PlanGenerations.Link> links = i == 0 ? List.of()
				: List.of(new PlanGenerations.Link(id - 1, DependencyType.Kind.FS.code(), 0));
			long start = START + sum(durations, i);
			activities.put(id, activity(id, start, start + durations[i], durations[i], calendar, links, List.of()));
			ids.add(id);
		}
		List<Long> critical = new ArrayList<>();
		for (int index : chain) critical.add(index + 1L);
		return makePlan(calendar, activities, critical, buffer);
	}

	private static PlanGenerations.Plan makePlan(WorkingCalendar calendar,
		Map<Long, PlanGenerations.Activity> activities, List<Long> criticalIds, long buffer) {
		long finish = activities.values().stream().mapToLong(PlanGenerations.Activity::finish).max().orElse(0L);
		var baseline = new CriticalChainService.Baseline(finish, buffer, 0.5D, criticalIds, Map.of(), Map.of());
		return new PlanGenerations.Plan(UUID.randomUUID(), baseline, FrozenCalendar.capture(calendar), activities, Set.of());
	}

	private static PlanGenerations.Activity activity(long id, long start, long finish, long duration,
		WorkingCalendar calendar, List<PlanGenerations.Link> links, List<Long> resourcePredecessors) {
		return new PlanGenerations.Activity(id, "Task " + id, start, finish, duration, 0, 0, 0,
			FrozenCalendar.capture(calendar), links, resourcePredecessors);
	}

	private static PlanGenerations.Actual actual(long start, long finish) {
		return new PlanGenerations.Actual(start, finish);
	}

	private static CriticalChainReplay.Replay replay(PlanGenerations.Plan plan,
		Map<Long, PlanGenerations.Actual> actuals) {
		Map<Long, PlanGenerations.Actual> complete = new LinkedHashMap<>();
		for (Long id : plan.activities().keySet()) complete.put(id, actual(0L, 0L));
		complete.putAll(actuals);
		return CriticalChainReplay.replay(plan, complete);
	}

	private static long sum(long[] values, int count) {
		long sum = 0L;
		for (int i = 0; i < count; i++) sum += values[i];
		return sum;
	}

	private static WorkingCalendar calendar() {
		try {
			WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
			WorkingHours hours = new WorkingHours();
			hours.setInterval(0, WorkingHours.hourTime(0), WorkingHours.hourTime(0));
			WorkDay day = new WorkDay();
			day.setWorkingHours(hours);
			calendar.setWeekDays(day);
			calendar.setWeekends(day);
			return calendar;
		} catch (Exception failure) {
			throw new IllegalStateException(failure);
		}
	}

	private static WorkingCalendar shortWeekCalendar() {
		try {
			WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
			WorkingHours hours = new WorkingHours();
			hours.setInterval(0, 8L * 60L * 60L * 1000L, 12L * 60L * 60L * 1000L);
			WorkDay day = new WorkDay();
			day.setWorkingHours(hours);
			calendar.setWeekDays(day);
			WorkDay off = new WorkDay();
			off.setWorkingHours(new WorkingHours());
			calendar.setWeekDay(java.util.Calendar.SATURDAY - 1, off);
			calendar.setWeekDay(java.util.Calendar.SUNDAY - 1, off);
			return calendar;
		} catch (Exception failure) {
			throw new IllegalStateException(failure);
		}
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.schedule.ccpm;

import static com.microproject.schedule.ccpm.CriticalChainReplayTest.actual;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class CriticalChainTrendTest {
	private static final long DAY = 24L * 60L * 60L * 1000L;
	private static final long START = DAY;

	private final PlanGenerations.Plan plan = CriticalChainReplayTest.plan(
		new long[]{DAY, DAY, DAY, DAY, 5 * DAY}, new int[]{0, 1, 2, 3}, 5 * DAY);

	private Map<Long, PlanGenerations.Actual> actuals() {
		Map<Long, PlanGenerations.Actual> actuals = new LinkedHashMap<>();
		actuals.put(1L, actual(START, START + DAY));
		actuals.put(2L, actual(START + DAY, START + 3 * DAY));
		actuals.put(3L, actual(START + 2 * DAY, START + 5 * DAY));
		actuals.put(4L, actual(START + 3 * DAY, START + 7 * DAY));
		actuals.put(5L, actual(START + 4 * DAY, START + 10 * DAY));
		return actuals;
	}

	private CriticalChainBufferHistory.Point observation(double consumption, String baselineId) {
		return new CriticalChainBufferHistory.Point(Instant.ofEpochMilli(START + 2 * DAY), "a", "a", 10D,
			consumption, "GREEN", baselineId);
	}

	private CriticalChainTrend trend(boolean active, CriticalChainService.Buffer current,
			List<CriticalChainBufferHistory.Point> observations,
			List<CriticalChainBufferHistory.Retraction> retractions) {
		return CriticalChainTrend.build(new PlanGenerations.Archive(plan, actuals(), observations, retractions),
			active, current, Instant.ofEpochMilli(START + 40 * DAY), DAY, ZoneOffset.UTC);
	}

	@Test
	void fiveDayBufferShowsConsumptionThenRecovery() {
		var trend = trend(false, null, List.of(), List.of());

		assertEquals(Arrays.asList(0D, 20D, 40D, 60D, 20D),
			trend.reconstructed().stream().map(CriticalChainTrend.Sample::ratePercent).toList());
		assertEquals(Arrays.asList(0L, DAY, DAY, DAY, -2 * DAY),
			trend.reconstructed().stream().map(CriticalChainTrend.Sample::changeMillis).toList());
		assertEquals(4 * DAY, trend.reconstructed().getLast().remainingMillis());
		assertEquals(List.of(5L), trend.reconstructed().getLast().taskIds());
		assertEquals("Task 5", trend.taskNames().get(5L));
		assertNull(trend.forecast(), "an archived generation has no forecast");
	}

	@Test
	void forecastMarksOverrunAboveOneHundredPercent() {
		var buffer = new CriticalChainService.Buffer(5 * DAY, 6 * DAY, 0L, 1.2D, CriticalChainService.BufferStatus.RED);

		var forecast = trend(true, buffer, List.of(), List.of()).forecast();

		assertNotNull(forecast);
		assertEquals(120D, forecast.ratePercent());
		assertEquals(DAY, forecast.overrunMillis());
		assertEquals(5 * DAY, forecast.consumedMillis());
		assertEquals(5 * DAY, forecast.changeMillis(), "the overrun day is consumed as well");
		assertEquals(100D, forecast.progressPercent());
	}

	@Test
	void changesCountTheOverrunDays() {
		// The first three completions leave the plan 5, then 7, then 5 days late on a 5 day buffer.
		var longer = CriticalChainReplayTest.plan(
			new long[]{DAY, DAY, 3 * DAY, DAY, 5 * DAY}, new int[]{0, 1, 2, 3}, 5 * DAY);
		Map<Long, PlanGenerations.Actual> late = new LinkedHashMap<>();
		late.put(1L, actual(START, START + 6 * DAY));
		late.put(2L, actual(START + 6 * DAY, START + 9 * DAY));
		late.put(3L, actual(START + 9 * DAY, START + 10 * DAY));
		late.put(4L, actual(0L, 0L));
		late.put(5L, actual(0L, 0L));

		var points = CriticalChainTrend.build(new PlanGenerations.Archive(longer, late, List.of(), List.of()),
			false, null, Instant.ofEpochMilli(START), DAY, ZoneOffset.UTC).reconstructed();

		assertEquals(Arrays.asList(100D, 140D, 100D),
			points.stream().map(CriticalChainTrend.Sample::ratePercent).toList());
		assertEquals(Arrays.asList(5 * DAY, 2 * DAY, -2 * DAY),
			points.stream().map(CriticalChainTrend.Sample::changeMillis).toList());
	}

	@Test
	void observationsKeepTheirBaselineAndRetractionsHaveNoValues() {
		var retraction = new CriticalChainBufferHistory.Retraction(UUID.randomUUID(),
			Instant.ofEpochMilli(START + 3 * DAY), "a", "a", "wrong day");

		var observed = trend(false, null,
			List.of(observation(40D, plan.baseline().id()), observation(60D, "other")), List.of(retraction))
			.observations();

		assertEquals(2 * DAY, observed.get(0).consumedMillis());
		assertTrue(observed.get(1).otherBaseline());
		assertNull(observed.get(1).consumedMillis(), "days of another baseline are unknown");
		assertEquals(CriticalChainTrend.Basis.RETRACTED, observed.get(2).basis());
		assertNull(observed.get(2).ratePercent());
		assertEquals("wrong day", observed.get(2).retractionReason());
	}

	@Test
	void aMissingMeasurementCarriesItsCauseAsACode() {
		var broken = actuals();
		broken.put(3L, actual(START + 9 * DAY, START + 5 * DAY));

		var trend = CriticalChainTrend.build(new PlanGenerations.Archive(plan, broken, List.of(), List.of()),
			false, null, Instant.ofEpochMilli(START), DAY, ZoneOffset.UTC);

		var missing = trend.reconstructed().get(2);
		assertNull(missing.ratePercent());
		assertEquals(new CriticalChainReplay.Missing(CriticalChainReplay.Reason.INVALID_ACTUAL_DATES, 3L),
			missing.missing());
	}

	@Test
	void bucketsHoldTheLastValueAndStayEmptyBeforeTheFirstPoint() {
		var early = new CriticalChainBufferHistory.Point(Instant.ofEpochMilli(START - DAY), "a", "a", 0D, 0D,
			"GREEN", plan.baseline().id());
		var trend = trend(false, null, List.of(early), List.of());

		var days = trend.buckets(CriticalChainTrend.Period.DAY, DayOfWeek.MONDAY);
		assertNull(days.getFirst().value());
		assertEquals(Arrays.asList(null, null, 0D, 0D, 20D, 20D, 40D, 40D, 60D, 60D, 60D, 20D),
			days.stream().map(bucket -> bucket.value() == null ? null : bucket.value().ratePercent()).toList());
		var months = trend.buckets(CriticalChainTrend.Period.MONTH, DayOfWeek.MONDAY);
		assertEquals(20D, months.getLast().value().ratePercent());
		assertEquals(3, trend.buckets(CriticalChainTrend.Period.WEEK, DayOfWeek.MONDAY).size());
	}
}

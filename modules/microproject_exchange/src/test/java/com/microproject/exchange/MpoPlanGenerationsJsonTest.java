/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.calendar.WorkDay;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.FrozenCalendar;
import com.microproject.schedule.ccpm.PlanGenerations;

class MpoPlanGenerationsJsonTest {
	private static final long DAY = 86_400_000L;
	private static final long HOUR = 3_600_000L;

	@Test
	void roundTripsSignedTaskIdsFrozenCalendarsActualsAndObservationAudit() throws Exception {
		UUID generation = UUID.fromString("4757da62-2699-41b3-989e-ff05b2489983");
		UUID observation = UUID.fromString("1157da62-2699-41b3-989e-ff05b2489984");
		UUID priorObservation = UUID.fromString("3157da62-2699-41b3-989e-ff05b2489986");
		var sourceCalendar = WorkingCalendar.getStandardBasedInstance();
		sourceCalendar.addOrReplaceException(new WorkDay(5 * DAY));
		var calendar = FrozenCalendar.capture(sourceCalendar);
		var baseline = new CriticalChainService.Baseline(20 * DAY, 3 * DAY, 0.25,
			List.of(-2L), Map.of(), Map.of(), true, List.of(-8L));
		var activity = new PlanGenerations.Activity(-2L, "Work", 4 * DAY + 8 * HOUR, 6 * DAY + 17 * HOUR, 16 * HOUR,
			0, 0L, DAY, calendar, List.of(), List.of());
		var plan = new PlanGenerations.Plan(generation, baseline, calendar, Map.of(-2L, activity), Set.of(priorObservation));
		var point = new CriticalChainBufferHistory.Point(observation, Instant.parse("2030-01-02T08:00:00Z"),
			"actor", "Reviewer", 35, 20, "GREEN", generation.toString());
		var retraction = new CriticalChainBufferHistory.Retraction(UUID.fromString("2157da62-2699-41b3-989e-ff05b2489985"),
			Instant.parse("2030-01-03T08:00:00Z"), "actor", "Reviewer", "entered twice");
		var source = new PlanGenerations(null, List.of(new PlanGenerations.Archive(plan,
			Map.of(-2L, new PlanGenerations.Actual(4 * DAY + 8 * HOUR, 6 * DAY + 17 * HOUR)), List.of(point), List.of(retraction))));

		byte[] encoded = MpoPlanGenerationsJson.write(source);
		assertArrayEquals(encoded, MpoPlanGenerationsJson.write(source));
		String duplicateObservation = new String(encoded, java.nio.charset.StandardCharsets.UTF_8)
			.replace("2157da62-2699-41b3-989e-ff05b2489985", observation.toString());
		assertThrows(IOException.class, () -> MpoPlanGenerationsJson.read(
			duplicateObservation.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
		var restored = MpoPlanGenerationsJson.read(encoded);
		var archive = restored.archived().getFirst();
		assertEquals(generation, archive.plan().id());
		assertEquals(baseline, archive.plan().baseline());
		assertEquals(Set.of(priorObservation), archive.plan().priorObservations());
		assertEquals(-2L, archive.plan().activities().get(-2L).id());
		assertEquals(16 * HOUR, archive.plan().activities().get(-2L).calendar().workingMillis(4 * DAY + 8 * HOUR, 6 * DAY + 17 * HOUR));
		assertEquals(new PlanGenerations.Actual(4 * DAY + 8 * HOUR, 6 * DAY + 17 * HOUR), archive.actuals().get(-2L));
		assertEquals(point, archive.observations().getFirst());
		assertEquals(retraction, archive.retractions().getFirst());
	}

	@Test
	void rejectsEmptyAndDanglingGenerationData() throws Exception {
		assertThrows(IOException.class, () -> MpoPlanGenerationsJson.read(new byte[0]));
		assertThrows(IOException.class, () -> MpoPlanGenerationsJson.write(new PlanGenerations(null, List.of())));
		byte[] bytes = MpoPlanGenerationsJson.write(new PlanGenerations(null, List.of(new PlanGenerations.Archive(
			new PlanGenerations.Plan(UUID.randomUUID(), new CriticalChainService.Baseline(DAY, DAY, 0.25,
				List.of(), Map.of(), Map.of(), true, List.of()), FrozenCalendar.capture(WorkingCalendar.getStandardBasedInstance()), Map.of(), Set.of()),
			Map.of(), List.of(), List.of()))));
		String malformed = new String(bytes, java.nio.charset.StandardCharsets.UTF_8).replaceFirst("\\\"calendarRef\\\":0", "\\\"calendarRef\\\":9");
		assertThrows(IOException.class, () -> MpoPlanGenerationsJson.read(malformed.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.schedule;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class IntervalIdentityTest {
	@Test
	void singleIntervalIsFirstAndSingle() {
		IntervalIdentity identity = IntervalIdentity.of(0, 1);
		assertEquals(IntervalRole.SINGLE, identity.role());
		assertTrue(identity.isFirst());
	}

	@Test
	void assignedIdentitiesFollowGenerationOrder() {
		List<ScheduleInterval> intervals = List.of(new ScheduleInterval(1, 2), new ScheduleInterval(3, 4),
				new ScheduleInterval(5, 6));
		List<IntervalIdentity> seen = new ArrayList<>();
		List<ScheduleInterval> order = new ArrayList<>();
		IntervalIdentity.assign(intervals, (interval, identity) -> {
			order.add(interval);
			seen.add(identity);
		});
		assertEquals(intervals, order);
		assertEquals(List.of(new IntervalIdentity(0, IntervalRole.FIRST), new IntervalIdentity(1, IntervalRole.MIDDLE),
				new IntervalIdentity(2, IntervalRole.LAST)), seen);
		assertFalse(seen.get(1).isFirst());
	}

	@Test
	void generatorDefaultAttachesIdentityToEachInterval() {
		ScheduleIntervalGenerator generator = (object, consumer) -> {
			consumer.consumeInterval(new ScheduleInterval(1, 2));
			consumer.consumeInterval(new ScheduleInterval(3, 4));
		};
		List<IntervalIdentity> seen = new ArrayList<>();
		generator.consumeIdentifiedIntervals(new Object(), (interval, identity) -> seen.add(identity));
		assertEquals(List.of(new IntervalIdentity(0, IntervalRole.FIRST), new IntervalIdentity(1, IntervalRole.LAST)), seen);
	}

	@Test
	void rejectsInvalidArguments() {
		assertThrows(IllegalArgumentException.class, () -> new IntervalIdentity(-1, IntervalRole.FIRST));
		assertThrows(IllegalArgumentException.class, () -> IntervalIdentity.of(1, 1));
	}
}

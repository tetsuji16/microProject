/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.interval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.TimeZone;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.availability.AvailabilityTable;
import com.microproject.model.costing.CostRateTable;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.DateTime;

/** "Now" is the user's own date and time, also while the UTC date is a different day (#3034). */
class CurrentRowLocalDateTest {
	private static final long CHANGE = Instant.parse("2026-12-24T00:00:00Z").toEpochMilli();

	@ParameterizedTest
	@CsvSource({
		"2026-12-23T23:00:00Z, Asia/Tokyo, true",       // 08:00 on the 24th
		"2026-12-23T14:59:00Z, Asia/Tokyo, false",      // 23:59 on the 23rd
		"2026-12-24T01:00:00Z, America/New_York, false", // 20:00 on the 23rd
		"2026-12-24T05:00:00Z, America/New_York, true"  // 00:00 on the 24th
	})
	void theRowStartingTodayIsCurrentFromLocalMidnight(String instant, String zone, boolean changed) throws Exception {
		Clock clock = Clock.fixed(Instant.parse(instant), ZoneId.of(zone));
		for (ValueObjectForIntervalTable table : new ValueObjectForIntervalTable[] { new CostRateTable("A"), new AvailabilityTable("Units") }) {
			ValueObjectForInterval later = table.newValueObject(CHANGE);
			ValueObjectForInterval expected = changed ? later : table.getList().getFirst();
			assertEquals(expected, table.findCurrent(clock), table.getClass().getSimpleName());
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "Asia/Tokyo", "America/New_York" })
	void lateAndSoonStartingTasksAreJudgedByTheLocalTime(String zone) {
		TimeZone original = TimeZone.getDefault();
		try {
			TimeZone.setDefault(TimeZone.getTimeZone(zone));
			var undo = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("now", undo), undo);
			project.initialize(false, false);
			NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			long hour = 3_600_000L;
			task.getCurrentSchedule().setStart(DateTime.localNow() - hour);
			assertTrue(task.isLateStarting());
			assertFalse(task.isStartingWithinOneWeek());
			task.getCurrentSchedule().setStart(DateTime.localNow() + hour);
			assertFalse(task.isLateStarting());
			assertTrue(task.isStartingWithinOneWeek());
		} finally {
			TimeZone.setDefault(original);
		}
	}
}

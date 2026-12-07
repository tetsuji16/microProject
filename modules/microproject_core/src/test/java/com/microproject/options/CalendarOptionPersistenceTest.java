/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.options;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.GregorianCalendar;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.datatype.Duration;
import com.microproject.model.calendar.WorkCalendar;

class CalendarOptionPersistenceTest {

	private Preferences store;

	@BeforeEach
	void setUp() {
		store = Preferences.userNodeForPackage(CalendarOption.class).node("calendar");
		// Clear any existing test data - remove only our keys
		store.remove("weekStartsOn");
		store.remove("fiscalYearStartsIn");
		store.remove("defaultStartHour");
		store.remove("defaultEndHour");
		store.remove("hoursPerDay");
		store.remove("hoursPerWeek");
		store.remove("daysPerMonth");
		store.remove("addedCalendarTimeIsNonStop");
		store.remove("showTimeInDates");
		store.remove("calendarDefaultsSaved");
		// Ensure fresh instances for each test
		CalendarOption.resetToHardcodedDefaults();
		CalendarOption.resetInstances();
	}

	@AfterEach
	void tearDown() {
		// Clean up after test
		store.remove("weekStartsOn");
		store.remove("fiscalYearStartsIn");
		store.remove("defaultStartHour");
		store.remove("defaultEndHour");
		store.remove("hoursPerDay");
		store.remove("hoursPerWeek");
		store.remove("daysPerMonth");
		store.remove("addedCalendarTimeIsNonStop");
		store.remove("showTimeInDates");
		store.remove("calendarDefaultsSaved");
		CalendarOption.resetToHardcodedDefaults();
		CalendarOption.resetInstances();
	}

	@Test
	void hardcodedDefaultsUsedWhenNoSavedPreferences() {
		CalendarOption defaults = CalendarOption.getDefaultInstance();
		CalendarOption instance = CalendarOption.getInstance();

		assertEquals(GregorianCalendar.SUNDAY, defaults.getWeekStartsOn());
		assertEquals(GregorianCalendar.JANUARY, defaults.getFiscalYearStartsIn());
		assertEquals(8, defaults.getDefaultStartHour());
		assertEquals(17, defaults.getDefaultEndHour());
		assertEquals(8.0D, defaults.getHoursPerDay(), 0.001);
		assertEquals(40.0D, defaults.getHoursPerWeek(), 0.001);
		assertEquals(20.0D, defaults.getDaysPerMonth(), 0.001);
		assertFalse(defaults.isAddedCalendarTimeIsNonStop());
		assertFalse(defaults.isShowTimeInDates());

		// getInstance and getDefaultInstance should have same values
		assertEquals(defaults.getWeekStartsOn(), instance.getWeekStartsOn());
		assertEquals(defaults.getHoursPerDay(), instance.getHoursPerDay(), 0.001);
	}

	@Test
	void savedDefaultsPersistAcrossNewInstances() {
		// Modify and save defaults
		CalendarOption defaults = CalendarOption.getDefaultInstance();
		defaults.setWeekStartsOn(GregorianCalendar.MONDAY);
		defaults.setFiscalYearStartsIn(GregorianCalendar.JULY);
		defaults.setDefaultStartHour(9);
		defaults.setDefaultEndHour(18);
		defaults.setHoursPerDay(7.5D);
		defaults.setHoursPerWeek(37.5D);
		defaults.setDaysPerMonth(21.0D);
		defaults.setAddedCalendarTimeIsNonStop(true);
		defaults.setShowTimeInDates(true);
		CalendarOption.saveDefaults();

		// Reset static instances to simulate application restart
		CalendarOption.resetInstances();

		// New instances should load saved values
		CalendarOption newDefaults = CalendarOption.getDefaultInstance();
		CalendarOption newInstance = CalendarOption.getInstance();

		assertEquals(GregorianCalendar.MONDAY, newDefaults.getWeekStartsOn());
		assertEquals(GregorianCalendar.JULY, newDefaults.getFiscalYearStartsIn());
		assertEquals(9, newDefaults.getDefaultStartHour());
		assertEquals(18, newDefaults.getDefaultEndHour());
		assertEquals(7.5D, newDefaults.getHoursPerDay(), 0.001);
		assertEquals(37.5D, newDefaults.getHoursPerWeek(), 0.001);
		assertEquals(21.0D, newDefaults.getDaysPerMonth(), 0.001);
		assertTrue(newDefaults.isAddedCalendarTimeIsNonStop());
		assertTrue(newDefaults.isShowTimeInDates());

		// Both getDefaultInstance and getInstance should return same values
		assertEquals(newDefaults.getWeekStartsOn(), newInstance.getWeekStartsOn());
		assertEquals(newDefaults.getHoursPerDay(), newInstance.getHoursPerDay(), 0.001);
	}

	@Test
	void getInstanceAndGetDefaultInstanceConsistentAfterSave() {
		CalendarOption defaults = CalendarOption.getDefaultInstance();
		defaults.setWeekStartsOn(GregorianCalendar.TUESDAY);
		defaults.setHoursPerDay(7.0D);
		CalendarOption.saveDefaults();

		CalendarOption.resetInstances();

		CalendarOption d = CalendarOption.getDefaultInstance();
		CalendarOption i = CalendarOption.getInstance();

		assertEquals(d.getWeekStartsOn(), i.getWeekStartsOn());
		assertEquals(d.getHoursPerDay(), i.getHoursPerDay(), 0.001);
		assertEquals(d.getDefaultStartHour(), i.getDefaultStartHour());
		assertEquals(d.getDefaultEndHour(), i.getDefaultEndHour());
		assertEquals(d.getFiscalYearStartsIn(), i.getFiscalYearStartsIn());
		assertEquals(d.getDaysPerMonth(), i.getDaysPerMonth(), 0.001);
		assertEquals(d.isAddedCalendarTimeIsNonStop(), i.isAddedCalendarTimeIsNonStop());
		assertEquals(d.isShowTimeInDates(), i.isShowTimeInDates());
	}

	@Test
	void projectSpecificOptionsUnaffectedByDefaultChanges() {
		// Create a project-specific copy
		CalendarOption projectOption = CalendarOption.getDefaultInstance().copy();
		projectOption.setHoursPerDay(6.0D);
		projectOption.setWeekStartsOn(GregorianCalendar.WEDNESDAY);

		// Change and save global defaults
		CalendarOption defaults = CalendarOption.getDefaultInstance();
		defaults.setHoursPerDay(9.0D);
		defaults.setWeekStartsOn(GregorianCalendar.THURSDAY);
		CalendarOption.saveDefaults();

		// Project-specific option should retain its values
		assertEquals(6.0D, projectOption.getHoursPerDay(), 0.001);
		assertEquals(GregorianCalendar.WEDNESDAY, projectOption.getWeekStartsOn());

		// New defaults should have saved values
		CalendarOption.resetInstances();
		CalendarOption newDefaults = CalendarOption.getDefaultInstance();
		assertEquals(9.0D, newDefaults.getHoursPerDay(), 0.001);
		assertEquals(GregorianCalendar.THURSDAY, newDefaults.getWeekStartsOn());
	}

	@Test
	void resetToHardcodedDefaultsClearsSavedPreferences() {
		// Save some custom defaults
		CalendarOption defaults = CalendarOption.getDefaultInstance();
		defaults.setWeekStartsOn(GregorianCalendar.FRIDAY);
		defaults.setHoursPerDay(5.0D);
		CalendarOption.saveDefaults();

		// Verify they're saved
		assertEquals("true", store.get("calendarDefaultsSaved", "false"));

		// Reset
		CalendarOption.resetToHardcodedDefaults();

		// Preferences should be cleared
		assertEquals("false", store.get("calendarDefaultsSaved", "false"));

		// New instances should get hardcoded defaults
		CalendarOption.resetInstances();
		CalendarOption newDefaults = CalendarOption.getDefaultInstance();
		assertEquals(GregorianCalendar.SUNDAY, newDefaults.getWeekStartsOn());
		assertEquals(8.0D, newDefaults.getHoursPerDay(), 0.001);
	}

	@Test
	void defaultDurationRecalculatedFromHoursPerDay() {
		CalendarOption defaults = CalendarOption.getDefaultInstance();
		defaults.setHoursPerDay(6.0D);
		CalendarOption.saveDefaults();

		CalendarOption.resetInstances();
		CalendarOption newDefaults = CalendarOption.getDefaultInstance();

		long expectedDuration = Duration.setAsEstimated((long) (WorkCalendar.MILLIS_IN_HOUR * 6.0D), true);
		assertEquals(expectedDuration, newDefaults.getDefaultDuration());
	}

	@Test
	void defaultStartEndTimeSyncedWithHours() {
		CalendarOption defaults = CalendarOption.getDefaultInstance();
		defaults.setDefaultStartHour(10);
		defaults.setDefaultEndHour(19);
		CalendarOption.saveDefaults();

		CalendarOption.resetInstances();
		CalendarOption newDefaults = CalendarOption.getDefaultInstance();

		assertEquals(10, newDefaults.getDefaultStartTime().get(GregorianCalendar.HOUR_OF_DAY));
		assertEquals(19, newDefaults.getDefaultEndTime().get(GregorianCalendar.HOUR_OF_DAY));
	}
}
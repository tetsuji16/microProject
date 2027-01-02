/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Date;
import java.util.stream.Collectors;

import javax.swing.JCheckBox;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.ui.dialog.TimelineViewSettings;

class TimelineTeamPlannerFormatDialogsTest {
	@Test
	void manualRangeUsesTheProjectDateForTypedInputAndApply() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			TimelineViewSettings settings = new TimelineViewSettings();
			long oldStart = instant("2030-03-13T08:00:00Z");
			long oldEnd = instant("2030-03-13T17:00:00Z");
			var panel = TimelineTeamPlannerFormatDialogs.dateRange(settings, new long[] { oldStart, oldEnd }, key -> key);
			JCheckBox auto = (JCheckBox) panel.getComponent(0);
			assertTrue(auto.isSelected(), "an unset range remains automatic");
			auto.doClick();
			var start = (JSpinner) panel.getComponent(2);
			var finish = (JSpinner) panel.getComponent(4);
			text(start).setText("2030-03-13");
			text(finish).setText("2030-05-02");
			assertTrue(panel.validateInput(), "OK commits both typed dates even before focus leaves the editor");
			panel.apply();
			assertEquals(instant("2030-03-13T00:00:00Z"), settings.getRangeStart());
			assertEquals(instant("2030-05-02T00:00:00Z"), settings.getRangeEnd());

			text(start).setText("2030-02-30");
			assertFalse(panel.validateInput(), "an invalid manual date must not replace the active range");
			assertEquals(instant("2030-03-13T00:00:00Z"), settings.getRangeStart());
		});
	}

	@Test
	void dateStepKeepsTheUtcDayAcrossBothHostDstBoundaries() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			TimelineViewSettings settings = new TimelineViewSettings();
			long spring = instant("2030-03-10T00:00:00Z");
			long fall = instant("2030-11-03T00:00:00Z");
			var panel = TimelineTeamPlannerFormatDialogs.dateRange(settings, new long[] { spring, fall }, key -> key);
			JSpinner start = (JSpinner) panel.getComponent(2);
			JSpinner finish = (JSpinner) panel.getComponent(4);
			assertEquals(new Date(instant("2030-03-11T00:00:00Z")), start.getNextValue());
			assertEquals(new Date(instant("2030-11-04T00:00:00Z")), finish.getNextValue());
			start.setValue(start.getNextValue());
			finish.setValue(finish.getNextValue());
			assertEquals(new Date(spring), start.getPreviousValue());
			assertEquals(new Date(fall), finish.getPreviousValue());
		});
	}

	@Test
	void restoringAndConfirmingAnUneditedLegacyRangeKeepsItsExactPersistedValues() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			long rawStart = instant("2030-03-12T15:00:00Z");
			long rawFinish = instant("2030-05-01T15:00:00Z");
			String legacy = "rangeStart=" + rawStart + "\nrangeEnd=" + rawFinish + "\n";
			TimelineViewSettings settings = new TimelineViewSettings();
			settings.restoreSettings(legacy);
			var panel = TimelineTeamPlannerFormatDialogs.dateRange(settings, new long[] { rawStart, rawFinish }, key -> key);
			assertFalse(((JCheckBox) panel.getComponent(0)).isSelected());
			assertEquals(com.microproject.ui.util.ScheduleDateDisplay.tableDate(rawStart), text((JSpinner) panel.getComponent(2)).getText());
			assertEquals(com.microproject.ui.util.ScheduleDateDisplay.tableDate(rawFinish), text((JSpinner) panel.getComponent(4)).getText());
			assertTrue(panel.validateInput());
			panel.apply();
			assertEquals(payload(legacy), payload(settings.saveSettings()), "leave the old raw values and wire keys intact");
		});
	}

	@Test void sharedAutomaticAndFixedAxesRemainDistinctAndReversedDatesRefuse() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			long from=instant("2030-03-13T00:00:00Z"),to=instant("2030-05-02T00:00:00Z");
			var inherited=new TimelineViewSettings.BarRange(from,to);
			var committed=new java.util.ArrayList<TimelineViewSettings.BarRange>();
			var panel=TimelineTeamPlannerFormatDialogs.barDateRange(null,inherited,
				new long[]{from,to},committed::add,key->key);
			var auto=(JCheckBox)panel.getComponent(0);var shared=(JCheckBox)panel.getComponent(5);
			var start=(JSpinner)panel.getComponent(2);var finish=(JSpinner)panel.getComponent(4);
			assertTrue(shared.isSelected());assertFalse(auto.isEnabled());assertFalse(start.isEnabled());
			assertTrue(panel.validateInput());panel.apply();assertEquals(1,committed.size());
			org.junit.jupiter.api.Assertions.assertNull(committed.getFirst());
			shared.doClick();assertTrue(auto.isEnabled());
			auto.doClick();assertFalse(start.isEnabled());
			assertTrue(panel.validateInput());panel.apply();assertEquals(TimelineViewSettings.BarRange.AUTO,committed.getLast());
			auto.doClick();assertTrue(start.isEnabled());
			text(start).setText("2030-05-02");text(finish).setText("2030-03-13");
			assertFalse(panel.validateInput());assertEquals(2,committed.size());
			text(start).setText("2030-03-13");text(finish).setText("2030-05-02");
			assertTrue(panel.validateInput());panel.apply();assertEquals(inherited,committed.getLast());
			shared.doClick();assertTrue(panel.validateInput());panel.apply();
			org.junit.jupiter.api.Assertions.assertNull(committed.getLast());
		});
	}

	private static javax.swing.JFormattedTextField text(JSpinner spinner) {
		return ((JSpinner.DateEditor) spinner.getEditor()).getTextField();
	}

	private static long instant(String date) {
		return Instant.parse(date).toEpochMilli();
	}

	// Properties emits a fresh timestamp comment on save; compare the actual stored records.
	private static String payload(String state) {
		return state.lines().filter(line -> !line.startsWith("#")).sorted().collect(Collectors.joining("\n"));
	}
}

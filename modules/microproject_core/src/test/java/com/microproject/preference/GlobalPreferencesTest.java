/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.preference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Date;
import java.util.Locale;

import org.junit.jupiter.api.Test;

import com.microproject.options.CalendarOption;
import com.microproject.options.EditOption;

class GlobalPreferencesTest {
	@Test
	void displayDateDefaultsAndTextualOverridesUseFormatLocaleWithoutChangingSchedulerFormat() {
		Locale overall = Locale.getDefault();
		Locale display = Locale.getDefault(Locale.Category.DISPLAY);
		Locale format = Locale.getDefault(Locale.Category.FORMAT);
		String unchangedZone = java.util.TimeZone.getDefault().getID();
		GlobalPreferences prefs = new GlobalPreferences();
		String oldDate = prefs.getDatePattern();
		String oldDateTime = prefs.getDateTimePattern();
		com.microproject.options.CalendarOption calendar = com.microproject.options.CalendarOption.getInstance();
		boolean oldShowTime = calendar.isShowTimeInDates();
		try {
			Locale.setDefault(Locale.US);
			Locale.setDefault(Locale.Category.FORMAT, Locale.GERMANY);
			Locale.setDefault(Locale.Category.DISPLAY, Locale.JAPAN);
			calendar.setShowTimeInDates(true);
			prefs.setDatePattern("");
			prefs.setDateTimePattern("");
			prefs.applyFormatPreferences();
			Date example = new Date(0);
			EditOption edit = EditOption.getInstance();
			java.text.DateFormat expectedFull = java.text.DateFormat.getDateTimeInstance(
				java.text.DateFormat.DEFAULT, java.text.DateFormat.DEFAULT, Locale.GERMANY);
			java.text.DateFormat expectedShort = java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT, Locale.GERMANY);
			expectedFull.setTimeZone(java.util.TimeZone.getTimeZone("GMT"));
			expectedShort.setTimeZone(java.util.TimeZone.getTimeZone("GMT"));
			assertEquals(expectedFull.format(example), edit.getDateFormat().format(example));
			assertEquals(expectedShort.format(example), edit.getShortDateFormat().format(example));
			assertEquals("GMT", edit.getDateFormat().getTimeZone().getID());
			assertEquals("GMT", edit.getShortDateFormat().getTimeZone().getID());

			String textualPattern = "EEEE MMMM";
			prefs.setDatePattern(textualPattern);
			prefs.setDateTimePattern(textualPattern);
			prefs.applyFormatPreferences();
			java.text.SimpleDateFormat expectedGerman = new java.text.SimpleDateFormat(textualPattern, Locale.GERMANY);
			expectedGerman.setTimeZone(java.util.TimeZone.getTimeZone("GMT"));
			assertEquals(expectedGerman.format(example), edit.getDateFormat().format(example));
			assertEquals(expectedGerman.format(example), edit.getShortDateFormat().format(example));
			assertEquals("GMT", edit.getDateFormat().getTimeZone().getID());
			assertEquals("GMT", edit.getShortDateFormat().getTimeZone().getID());
			assertEquals("Thursday January", com.microproject.util.DateTime.dateFormatInstance(textualPattern).format(example));
			assertEquals(unchangedZone, java.util.TimeZone.getDefault().getID());
		} finally {
			calendar.setShowTimeInDates(oldShowTime);
			Locale.setDefault(overall);
			Locale.setDefault(Locale.Category.DISPLAY, display);
			Locale.setDefault(Locale.Category.FORMAT, format);
			prefs.setDatePattern(oldDate);
			prefs.setDateTimePattern(oldDateTime);
			prefs.applyFormatPreferences();
		}
	}

	@Test
	void taskDiagnosticIndicatorTogglesPersistAndAreReadableStatically() {
		GlobalPreferences preferences = new GlobalPreferences();
		boolean originalWarnings = preferences.isShowTaskWarnings();
		boolean originalSuggestions = preferences.isShowTaskSuggestions();
		try {
			preferences.setShowTaskWarnings(false);
			preferences.setShowTaskSuggestions(true);
			assertFalse(GlobalPreferences.isTaskWarningsShown());
			assertTrue(GlobalPreferences.isTaskSuggestionsShown());
			assertFalse(new GlobalPreferences().isShowTaskWarnings());
			assertTrue(new GlobalPreferences().isShowTaskSuggestions());
		} finally {
			preferences.setShowTaskWarnings(originalWarnings);
			preferences.setShowTaskSuggestions(originalSuggestions);
		}
	}

	@Test
	void taskBarTooltipDefaultsOnAndPersists() {
		java.util.prefs.Preferences store = java.util.prefs.Preferences.userNodeForPackage(GlobalPreferences.class).node("ui");
		org.junit.jupiter.api.Assumptions.assumeTrue(store.get("showTaskBarTooltip", null) == null,
			"a stored user choice overrides the default");
		GlobalPreferences preferences = new GlobalPreferences();
		assertTrue(preferences.isShowTaskBarTooltip(), "the task bar ScreenTip is on by default");
		try {
			preferences.setShowTaskBarTooltip(false);
			assertFalse(GlobalPreferences.isTaskBarTooltipShown());
			assertFalse(new GlobalPreferences().isShowTaskBarTooltip());
			assertFalse(store.getBoolean("showTaskBarTooltip", true));
			preferences.setShowTaskBarTooltip(true);
			assertTrue(GlobalPreferences.isTaskBarTooltipShown());
			assertTrue(store.getBoolean("showTaskBarTooltip", false));
		} finally {
			store.remove("showTaskBarTooltip");
			preferences.setShowTaskBarTooltip(true);
			store.remove("showTaskBarTooltip");
		}
	}

	@Test
	void taskBarTooltipPreferenceKeepsTheChoiceStoredUnderTheCalendarOnlyKey() {
		java.util.prefs.Preferences store = java.util.prefs.Preferences.userNodeForPackage(GlobalPreferences.class)
			.node("ui").node("taskBarTooltipTest");
		try {
			store.remove("showTaskBarTooltip");
			store.remove("showCalendarBarTooltip");
			assertTrue(GlobalPreferences.readTaskBarTooltip(store), "the task bar ScreenTip is on by default");
			store.putBoolean("showCalendarBarTooltip", false);
			assertFalse(GlobalPreferences.readTaskBarTooltip(store),
				"a choice stored before the ScreenTip covered Gantt bars must survive the rename");
			store.putBoolean("showTaskBarTooltip", true);
			assertTrue(GlobalPreferences.readTaskBarTooltip(store), "the current key wins over the legacy key");
		} finally {
			store.remove("showTaskBarTooltip");
			store.remove("showCalendarBarTooltip");
			try {
				store.removeNode();
			} catch (java.util.prefs.BackingStoreException stale) {
				// The node is already gone; the assertions above already ran.
			}
		}
	}

	@Test
	void screenTipStyleDefaultsToDescriptionsAndSurvivesARestart() {
		java.util.prefs.Preferences store = java.util.prefs.Preferences.userNodeForPackage(GlobalPreferences.class)
			.node("ui");
		GlobalPreferences preferences = new GlobalPreferences();
		GlobalPreferences.ScreenTipStyle original = preferences.getScreenTipStyle();
		String stored = store.get("screenTipStyle", null);
		try {
			store.remove("screenTipStyle");
			assertEquals(GlobalPreferences.ScreenTipStyle.DESCRIPTION, GlobalPreferences.readScreenTipStyle(store));
			for (GlobalPreferences.ScreenTipStyle style : GlobalPreferences.ScreenTipStyle.values()) {
				preferences.setScreenTipStyle(style);
				if (store.get("screenTipStyle", null) != null)
					assertEquals(style, GlobalPreferences.readScreenTipStyle(store), "the next start reads " + style);
			}
			store.put("screenTipStyle", "unknown");
			assertEquals(GlobalPreferences.ScreenTipStyle.DESCRIPTION, GlobalPreferences.readScreenTipStyle(store));
		} finally {
			preferences.setScreenTipStyle(original);
			if (stored == null) store.remove("screenTipStyle");
			else store.put("screenTipStyle", stored);
		}
	}

	@Test
	void userSettingsAreNormalizedAndExposeStableDefaults() {
		GlobalPreferences preferences = new GlobalPreferences();
		String originalName = preferences.getUserName();
		boolean originalRows = preferences.isShowRowLines();
		String originalFamily = preferences.getFontFamily();
		int originalSize = preferences.getFontSize();
		Integer originalGridColor = preferences.getGridLineColor();
		Integer originalBarColor = preferences.getDefaultGanttBarColor();
		String originalMilestoneShape = preferences.getDefaultMilestoneShape();
		String originalGanttBarText = preferences.getDefaultGanttBarText();
		String originalGanttBarTextPosition = preferences.getDefaultGanttBarTextPosition();
		boolean originalDarkTheme = preferences.isDarkTheme();
		String originalDatePattern = preferences.getDatePattern();
		String originalDateTimePattern = preferences.getDateTimePattern();
		String originalCurrencyCode = preferences.getCurrencyCode();
		boolean originalShowTime = CalendarOption.getInstance().isShowTimeInDates();
		Locale originalLocale = Locale.getDefault();
		String originalActiveCurrencyCode = com.microproject.datatype.Money.getPreferredCurrencyCode();
		try {
			preferences.setUserName("  editor  ");
			preferences.setShowRowLines(false);
			preferences.setFontFamily("  SansSerif ");
			preferences.setFontSize(100);
			assertEquals("editor", preferences.getUserName());
			assertFalse(preferences.isShowRowLines());
			assertEquals("SansSerif", preferences.getFontFamily());
			assertEquals(32, preferences.getFontSize());
			preferences.setFontSize(1);
			assertEquals(8, preferences.getFontSize());
			preferences.setFontFamily(null);
			assertEquals("", preferences.getFontFamily());
			preferences.setGridLineColor(Integer.valueOf(0x12345678));
			assertEquals(Integer.valueOf(0x345678), preferences.getGridLineColor());
			preferences.setGridLineColor(null);
			assertEquals(null, preferences.getGridLineColor());
			preferences.setDefaultGanttBarColor(Integer.valueOf(0xAA123456));
			assertEquals(Integer.valueOf(0x123456), preferences.getDefaultGanttBarColor());
			preferences.setDefaultGanttBarColor(null);
			assertEquals(null, preferences.getDefaultGanttBarColor());
			preferences.setDefaultMilestoneShape("DIAMOND");
			assertEquals("DIAMOND", new GlobalPreferences().getDefaultMilestoneShape());
			preferences.setDefaultMilestoneShape("unsupported");
			assertEquals(null, preferences.getDefaultMilestoneShape());
			preferences.setDefaultGanttBarText(GlobalPreferences.GANTT_BAR_TEXT_TASK_NAME);
			assertEquals(GlobalPreferences.GANTT_BAR_TEXT_TASK_NAME, preferences.getDefaultGanttBarText());
			preferences.setDefaultGanttBarText("unsupported");
			assertEquals(GlobalPreferences.GANTT_BAR_TEXT_RESOURCE_NAMES, preferences.getDefaultGanttBarText());
			preferences.setDefaultGanttBarTextPosition(GlobalPreferences.GANTT_BAR_TEXT_POSITION_LEFT);
			assertEquals(GlobalPreferences.GANTT_BAR_TEXT_POSITION_LEFT, preferences.getDefaultGanttBarTextPosition());
			preferences.setDefaultGanttBarTextPosition("unsupported");
			assertEquals(GlobalPreferences.GANTT_BAR_TEXT_POSITION_AUTO, preferences.getDefaultGanttBarTextPosition());
			preferences.setDarkTheme(!originalDarkTheme);
			assertEquals(!originalDarkTheme, preferences.isDarkTheme());
			preferences.setDatePattern("yyyy-MM-dd");
			preferences.setDateTimePattern("yyyy-MM-dd HH:mm");
			assertEquals("yyyy-MM-dd", new GlobalPreferences().getDatePattern());
			assertEquals("yyyy-MM-dd HH:mm", new GlobalPreferences().getDateTimePattern());
			assertFalse(GlobalPreferences.isValidDatePattern("yyyy-MM-dd '"));
			assertThrows(IllegalArgumentException.class, () -> preferences.setDatePattern("yyyy-MM-dd '"));
			preferences.setCurrencyCode("eur");
			assertEquals("EUR", new GlobalPreferences().getCurrencyCode());
			assertFalse(GlobalPreferences.isValidCurrencyCode("NOT-A-CURRENCY"));
			assertThrows(IllegalArgumentException.class, () -> preferences.setCurrencyCode("NOT-A-CURRENCY"));
			Locale.setDefault(Locale.US);
			preferences.applyFormatPreferences();
			CalendarOption.getInstance().setShowTimeInDates(false);
			assertEquals("1970-01-01", EditOption.getInstance().getDateFormat().format(new Date(0)));
			CalendarOption.getInstance().setShowTimeInDates(true);
			assertEquals("1970-01-01 00:00", EditOption.getInstance().getDateFormat().format(new Date(0)));
			preferences.applyFormatPreferences();
			assertEquals("1970-01-01 00:00", EditOption.getInstance().getDateFormat().format(new Date(0)),
				"Applying the same formats twice must give the same result");
			assertTrue(com.microproject.datatype.Money.getMoneyFormatInstance().format(1).contains("\u20ac"));
			preferences.setDatePattern("");
			preferences.setDateTimePattern("");
			preferences.setCurrencyCode("");
			preferences.applyFormatPreferences();
			assertEquals(com.microproject.util.DateTime.utcDateFormatInstance().format(new Date(0)),
				EditOption.getInstance().getDateFormat().format(new Date(0)),
				"Empty formats must return to the locale defaults");
			assertFalse(com.microproject.datatype.Money.getMoneyFormatInstance().format(1).contains("\u20ac"));
		} finally {
			preferences.setUserName(originalName);
			preferences.setShowRowLines(originalRows);
			preferences.setFontFamily(originalFamily);
			preferences.setFontSize(originalSize);
			preferences.setGridLineColor(originalGridColor);
			preferences.setDefaultGanttBarColor(originalBarColor);
			preferences.setDefaultMilestoneShape(originalMilestoneShape);
			preferences.setDefaultGanttBarText(originalGanttBarText);
			preferences.setDefaultGanttBarTextPosition(originalGanttBarTextPosition);
			preferences.setDarkTheme(originalDarkTheme);
			preferences.setDatePattern(originalDatePattern);
			preferences.setDateTimePattern(originalDateTimePattern);
			preferences.setCurrencyCode(originalCurrencyCode);
			CalendarOption.getInstance().setShowTimeInDates(originalShowTime);
			Locale.setDefault(originalLocale);
			preferences.applyFormatPreferences();
			com.microproject.datatype.Money.setPreferredCurrencyCode(originalActiveCurrencyCode);
		}
		assertTrue(preferences.getFontSize() >= 0);
	}

	@Test
	void resourceFilterPreferenceUsesRequestedValue() {
		GlobalPreferences preferences = new GlobalPreferences();
		boolean original = preferences.isShowProjectResourcesOnly();
		try {
			preferences.setShowProjectResourcesOnly(!original);
			assertEquals(!original, preferences.isShowProjectResourcesOnly());
		} finally {
			preferences.setShowProjectResourcesOnly(original);
		}
	}

	@Test
	void followingTheSelectedTaskIsOffUntilSwitchedOnAndIsStored() throws Exception {
		var node = java.util.prefs.Preferences.userNodeForPackage(GlobalPreferences.class).node("ui");
		GlobalPreferences preferences = new GlobalPreferences();
		boolean original = preferences.isFollowSelectedTask();
		String stored = node.get("followSelectedTask", null);
		try {
			if (stored == null) assertFalse(original, "off by default");
			preferences.setFollowSelectedTask(!original);
			assertEquals(!original, new GlobalPreferences().isFollowSelectedTask());
			assertEquals(!original, GlobalPreferences.isSelectedTaskFollowed());
		} finally {
			preferences.setFollowSelectedTask(original);
		}
	}
}

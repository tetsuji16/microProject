/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.UIManager;
import javax.swing.event.MenuKeyEvent;
import javax.swing.event.MenuKeyListener;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.github.lgooddatepicker.components.CalendarPanel;
import com.github.lgooddatepicker.components.DatePickerSettings;

class MicroProjectDateFieldTest {
	private static final Date GMT_DEC_10 = Date.from(Instant.parse("2026-12-10T00:00:00Z"));
	private static final Date GMT_DEC_15 = Date.from(Instant.parse("2026-12-15T00:00:00Z"));
	private static final LocalDate DEC_15 = LocalDate.of(2026, 12, 15);

	@ParameterizedTest
	@ValueSource(strings = { "Asia/Tokyo", "UTC", "America/New_York" })
	void clickingADayEntersThatDayRegardlessOfTheDefaultTimeZone(String zone) {
		TimeZone original = TimeZone.getDefault();
		try {
			TimeZone.setDefault(TimeZone.getTimeZone(zone));
			MicroProjectDateField field = new MicroProjectDateField();
			field.setValue(GMT_DEC_10);
			JLabel day15 = dayLabel(field.createCalendarPanel(new JPopupMenu()), "15");
			assertNotNull(day15);
			click(day15);
			assertEquals(field.getDateFormat().format(GMT_DEC_15), field.getFormattedTextField().getText());
			assertEquals(GMT_DEC_15, field.getDateValue());
		} finally {
			TimeZone.setDefault(original);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "Asia/Tokyo", "UTC", "America/New_York" })
	void openingTheCalendarSelectsTheStoredGmtDay(String zone) {
		TimeZone original = TimeZone.getDefault();
		try {
			TimeZone.setDefault(TimeZone.getTimeZone(zone));
			MicroProjectDateField field = new MicroProjectDateField();
			field.setValue(GMT_DEC_15);
			CalendarPanel calendar = calendarPanel(field.createCalendarPanel(new JPopupMenu()));
			assertEquals(DEC_15, calendar.getSelectedDate());
			assertEquals(YearMonth.of(2026, 12), calendar.getDisplayedYearMonth());
		} finally {
			TimeZone.setDefault(original);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "Asia/Tokyo", "GMT" })
	void arrowKeysMoveTheMarkedDayAndEnterChoosesIt(String zone) {
		TimeZone original = TimeZone.getDefault();
		try {
			TimeZone.setDefault(TimeZone.getTimeZone(zone));
			MicroProjectDateField field = new MicroProjectDateField();
			field.setValue(GMT_DEC_10);
			String before = field.getFormattedTextField().getText();
			JPopupMenu popup = new JPopupMenu();
			CalendarPanel calendar = calendarPanel(field.createCalendarPanel(popup));
			int[] keys = { KeyEvent.VK_LEFT, KeyEvent.VK_UP, KeyEvent.VK_PAGE_UP, KeyEvent.VK_PAGE_DOWN, KeyEvent.VK_DOWN,
				KeyEvent.VK_DOWN };
			String[] days = { "2026-12-09", "2026-12-02", "2026-11-02", "2026-12-02", "2026-12-09", "2026-12-16" };
			for (int index = 0; index < keys.length; index++) {
				pressMenuKey(popup, keys[index]);
				assertEquals(LocalDate.parse(days[index]), calendar.getSelectedDate());
				assertEquals(before, field.getFormattedTextField().getText(), "moving must not change the value yet");
			}
			pressMenuKey(popup, KeyEvent.VK_LEFT);
			pressMenuKey(popup, KeyEvent.VK_ENTER);
			assertEquals(GMT_DEC_15, field.getDateValue());
		} finally {
			TimeZone.setDefault(original);
		}
	}

	private static void pressMenuKey(JPopupMenu popup, int key) {
		MenuKeyEvent event = new MenuKeyEvent(popup, KeyEvent.KEY_PRESSED, 0, 0, key, KeyEvent.CHAR_UNDEFINED,
			new MenuElement[] { popup }, MenuSelectionManager.defaultManager());
		for (MenuKeyListener listener : popup.getMenuKeyListeners()) listener.menuKeyPressed(event);
	}

	@Test
	void openingThePopupDoesNotChangeTheStoredValue() {
		MicroProjectDateField field = new MicroProjectDateField();
		field.setValue(GMT_DEC_10);
		field.createCalendarPanel(new JPopupMenu());
		assertEquals(GMT_DEC_10, field.getDateValue());
	}

	@Test
	void calendarPopupShowsEveryDayOfTheSelectedMonth() {
		MicroProjectDateField field = new MicroProjectDateField();
		field.setValue(GMT_DEC_15);
		JPanel panel = field.createCalendarPanel(new JPopupMenu());
		List<String> days = new ArrayList<>();
		for (Component component : descendants(panel)) {
			if (component instanceof JLabel label && label.getText() != null && !label.getText().isBlank()) {
				days.add(label.getText());
			}
		}
		assertTrue(days.contains("1"));
		assertTrue(days.contains("31"), "December must show all 31 days, saw " + days);
	}

	@Test
	void selectingADayLabelWritesTheDateBackToTheField() {
		MicroProjectDateField field = new MicroProjectDateField();
		JPanel panel = field.createCalendarPanel(new JPopupMenu());
		JLabel dayOne = dayLabel(panel, "1");
		assertNotNull(dayOne);
		click(dayOne);
		assertNotNull(field.getDateValue());
	}

	@Test
	void monthNavigationMovesTheCalendarMonth() {
		MicroProjectDateField field = new MicroProjectDateField();
		field.setValue(GMT_DEC_15);
		CalendarPanel calendar = calendarPanel(field.createCalendarPanel(new JPopupMenu()));
		calendar.getNextMonthButton().doClick();
		assertEquals(YearMonth.of(2027, 1), calendar.getDisplayedYearMonth());
	}

	@Test
	void weekNumbersAreShownOnlyWhenTheConstructorAsksForThem() {
		MicroProjectDateField plain = new MicroProjectDateField();
		assertFalse(calendarPanel(plain.createCalendarPanel(new JPopupMenu()))
			.getSettings().getWeekNumbersDisplayed());

		MicroProjectDateField withWeekNumbers = new MicroProjectDateField(true);
		assertTrue(calendarPanel(withWeekNumbers.createCalendarPanel(new JPopupMenu()))
			.getSettings().getWeekNumbersDisplayed());
	}

	@Test
	void everyCalendarLabelFollowsTheApplicationColors() {
		DatePickerSettings settings = calendarPanel(new MicroProjectDateField().createCalendarPanel(new JPopupMenu()))
			.getSettings();
		assertEquals(UIManager.getColor("Panel.background"),
			settings.getColor(DatePickerSettings.DateArea.CalendarBackgroundNormalDates));
		assertEquals(UIManager.getColor("Label.foreground"),
			settings.getColor(DatePickerSettings.DateArea.CalendarTextNormalDates));
		assertEquals(UIManager.getColor("Label.foreground"),
			settings.getColor(DatePickerSettings.DateArea.CalendarTextWeekdays));
		assertEquals(UIManager.getColor("Label.foreground"),
			settings.getColor(DatePickerSettings.DateArea.CalendarTextWeekNumbers));
	}

	@Test
	void darkThemeHeadersUseThePanelBackground() {
		Color darkBackground = new Color(60, 63, 65);
		Color originalBackground = UIManager.getColor("Panel.background");
		Color originalForeground = UIManager.getColor("Label.foreground");
		try {
			UIManager.put("Panel.background", darkBackground);
			UIManager.put("Label.foreground", new Color(221, 221, 221));
			DatePickerSettings settings = calendarPanel(new MicroProjectDateField().createCalendarPanel(new JPopupMenu()))
				.getSettings();
			assertEquals(darkBackground, settings.getColorBackgroundWeekdayLabels());
			assertEquals(darkBackground, settings.getColorBackgroundWeekNumberLabels());
		} finally {
			restoreColor("Panel.background", originalBackground);
			restoreColor("Label.foreground", originalForeground);
		}
	}

	@Test
	void lightThemeKeepsTheLibraryHeaderBackgrounds() {
		Color originalBackground = UIManager.getColor("Panel.background");
		try {
			UIManager.put("Panel.background", new Color(242, 242, 242));
			DatePickerSettings settings = calendarPanel(new MicroProjectDateField().createCalendarPanel(new JPopupMenu()))
				.getSettings();
			assertEquals(new Color(184, 207, 229), settings.getColorBackgroundWeekdayLabels());
			assertEquals(new Color(184, 207, 229), settings.getColorBackgroundWeekNumberLabels());
		} finally {
			restoreColor("Panel.background", originalBackground);
		}
	}

	private static void restoreColor(String key, Color value) {
		if (value == null) {
			UIManager.getDefaults().remove(key);
		} else {
			UIManager.put(key, value);
		}
	}

	private static CalendarPanel calendarPanel(Container root) {
		for (Component component : descendants(root)) {
			if (component instanceof CalendarPanel calendar) {
				return calendar;
			}
		}
		throw new AssertionError("the date popup must contain a calendar panel");
	}

	private static JLabel dayLabel(Container root, String text) {
		CalendarPanel calendar = calendarPanel(root);
		for (Component component : descendants(calendar)) {
			if (component instanceof JLabel label && text.equals(label.getText())
				&& label.getMouseListeners().length > 0) {
				return label;
			}
		}
		return null;
	}

	private static List<Component> descendants(Container root) {
		List<Component> found = new ArrayList<>();
		for (Component component : root.getComponents()) {
			found.add(component);
			if (component instanceof Container container) {
				found.addAll(descendants(container));
			}
		}
		return found;
	}

	private static void click(Component component) {
		long when = System.currentTimeMillis();
		for (int id : new int[] { MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED }) {
			component.dispatchEvent(new MouseEvent(component, id, when, 0, 1, 1, 1, false,
				MouseEvent.BUTTON1));
		}
	}
}

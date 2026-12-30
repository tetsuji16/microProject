/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog.calendar;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.TreeSet;

import javax.swing.SwingUtilities;

import com.microproject.ui.util.AlternativeCalendarDisplay;
import com.microproject.ui.util.CalendarDisplayPreference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@ResourceLock(Resources.LOCALE)
class CalendarViewRenderingTest {
	private Locale previousLocale;
	private Locale previousDisplay;
	private Locale previousFormat;

	@BeforeEach
	void pinLocale() {
		previousLocale = Locale.getDefault();
		previousDisplay = Locale.getDefault(Locale.Category.DISPLAY);
		previousFormat = Locale.getDefault(Locale.Category.FORMAT);
		Locale.setDefault(Locale.US);
	}

	@AfterEach
	void restoreLocale() {
		Locale.setDefault(previousLocale);
		Locale.setDefault(Locale.Category.DISPLAY, previousDisplay);
		Locale.setDefault(Locale.Category.FORMAT, previousFormat);
	}

	@Test
	void languageSwitchUpdatesTheExplanationsButNotTheDates() throws Exception {
		GregorianCalendar month = new GregorianCalendar(2026, Calendar.DECEMBER, 1);
		CalendarView[] created = new CalendarView[1];
		SwingUtilities.invokeAndWait(() -> {
			created[0] = new CalendarView(month.getTimeInMillis());
			created[0].setSize(665, 420);
		});
		// The resize event, queued by now, changes the font and moves the days; this runs after it.
		SwingUtilities.invokeAndWait(() -> verifyLanguageSwitch(created[0], month));
	}

	private static void verifyLanguageSwitch(CalendarView calendar, GregorianCalendar month) {
		var previous = CalendarDisplayPreference.current();
		try {
			long value = month.getTimeInMillis();
			Point day = dayPoint(calendar);
			MouseEvent hover = new MouseEvent(calendar, MouseEvent.MOUSE_MOVED, 0L, 0, day.x, day.y, 0, false);
			java.util.Date primary = new java.util.Date(value);
			var renderer = new java.text.SimpleDateFormat("yyyy-MM-dd");

			CalendarDisplayPreference.select(CalendarDisplayPreference.GREGORIAN);
			assertTrue(calendar.getToolTipText(hover).startsWith("Gregorian date: "));
			String dateBefore = renderer.format(primary);
			String primaryText = java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT, Locale.US).format(primary);

			CalendarDisplayPreference.select(CalendarDisplayPreference.THAI_BUDDHIST);
			assertTrue(calendar.getToolTipText(hover).contains(" / Selected calendar: "));
			assertEquals(primaryText, AlternativeCalendarDisplay.gregorianPrimary(
				java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT, Locale.US), Locale.US, false).format(primary));
			Locale.setDefault(Locale.forLanguageTag("th-TH-u-ca-gregory"));
			assertTrue(calendar.getToolTipText(hover).startsWith("วันที่เกรกอเรียน: "));
			assertTrue(calendar.getToolTipText(hover).contains(" / ปฏิทินที่เลือก: "));
			Locale.setDefault(Locale.US);

			CalendarDisplayPreference.select(CalendarDisplayPreference.GREGORIAN);
			assertTrue(calendar.getToolTipText(hover).startsWith("Gregorian date: "));
			assertEquals(dateBefore, renderer.format(primary));
			assertEquals(value, month.getTimeInMillis());
			assertEquals(day, dayPoint(calendar));
		} finally {
			CalendarDisplayPreference.select(previous);
		}
	}

	private static Point dayPoint(CalendarView calendar) {
		for (int y = 0; y < calendar.getHeight(); y += 8)
			for (int x = 0; x < calendar.getWidth(); x += 8)
				if (calendar.getDayAt(x, y) > 0) return new Point(x, y);
		throw new AssertionError("no day cell");
	}

	@Test
	void calendarUsesHiDpiTextRendering() {
		CalendarView calendar = new CalendarView(0L);

		assertTrue(calendar.getAntialiased(),
				"the legacy month view must opt into antialiased text for HiDPI displays");
	}

	@Test
	void calendarKeepsOneReadableMonthWhenItsContainerIsLarge() {
		GregorianCalendar expectedMonth = new GregorianCalendar(2026, Calendar.SEPTEMBER, 1);
		CalendarView calendar = new CalendarView(expectedMonth.getTimeInMillis());
		calendar.setSize(665, 420);

		GregorianCalendar lastVisible = new GregorianCalendar();
		lastVisible.setTimeInMillis(calendar.getLastDisplayedDate());
		assertTrue(lastVisible.get(Calendar.YEAR) == 2026
				&& lastVisible.get(Calendar.MONTH) == Calendar.SEPTEMBER,
			"a large dialog must not shrink calendar text by packing extra months");
	}

	@Test
	void workingTimeCalendarUsesDistinctWeekdaysForChineseFormatLocales() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			long june = Instant.parse("2030-06-01T00:00:00Z").toEpochMilli();
			String[] weekdays = { "日", "一", "二", "三", "四", "五", "六" };
			for (String tag : new String[] { "zh-Hant-TW", "zh-TW", "zh-HK", "zh-CN", "zh-Hans-CN" }) {
				Locale.setDefault(Locale.forLanguageTag(tag));
				CalendarView calendar = new CalendarView();
				calendar.setFirstDisplayedDate(june);
				calendar.setSize(665, 420);
				calendar.doLayout();
				renderOffscreen(calendar);
				assertArrayEquals(weekdays, calendar.getDaysOfTheWeek(), tag);

				// The process can use different locales for display and date formatting.
				Locale.setDefault(Locale.Category.FORMAT, Locale.US);
				calendar.updateUI();
				renderOffscreen(calendar);
				assertArrayEquals(new String[] { "S", "M", "T", "W", "T", "F", "S" },
					calendar.getDaysOfTheWeek(), tag + " with English dates");
				assertEquals(june, calendar.getFirstDisplayedDate(), tag);
			}
		});
	}

	@Test
	void calendarUsesOfficeStyleWeekdayColors() {
		assertTrue(com.microproject.ui.util.FlatUiSupport.errorForeground().equals(CalendarView.weekDayColor(Calendar.SUNDAY)));
		assertTrue(com.microproject.ui.util.FlatUiSupport.accentColor().equals(CalendarView.weekDayColor(Calendar.SATURDAY)));
		assertTrue(com.microproject.ui.util.FlatUiSupport.labelForeground().equals(CalendarView.weekDayColor(Calendar.MONDAY)));
	}

	@Test
	void calendarAddsAlternativeCalendarLabelsWithoutChangingPrimaryDates() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Locale previousFormatLocale = Locale.getDefault(Locale.Category.FORMAT);
			TimeZone previousTimeZone = TimeZone.getDefault();
			try {
				Locale.setDefault(Locale.Category.FORMAT,
					Locale.forLanguageTag("en-US-u-ca-islamic-umalqura"));
				class InspectableCalendarView extends CalendarView {
					String monthTitle(long millis, String primary) {
						return getCalendarMonthTitle(millis, primary);
					}
					String dayLabel(long millis) {
						return getSecondaryDayLabel(millis);
					}
				}
				GregorianCalendar gregorianDate = new GregorianCalendar(TimeZone.getTimeZone("GMT"));
				gregorianDate.clear();
				gregorianDate.set(2024, Calendar.MARCH, 11);
				long dateMillis = gregorianDate.getTimeInMillis();
				GregorianCalendar marchStart = new GregorianCalendar(TimeZone.getTimeZone("GMT"));
				marchStart.clear();
				marchStart.set(2024, Calendar.MARCH, 1);
				long marchStartMillis = marchStart.getTimeInMillis();
				LocalDate targetDate = LocalDate.of(2024, 3, 11);
				String expectedMonth = "March 2024 ("
					+ AlternativeCalendarDisplay.companionMonth(YearMonth.of(2024, 3),
						Locale.getDefault(Locale.Category.FORMAT)) + ")";
				String expectedDay = AlternativeCalendarDisplay.companionDay(targetDate,
					Locale.getDefault(Locale.Category.FORMAT));
				for (String zoneId : new String[] { "UTC", "America/Los_Angeles", "Asia/Tokyo" }) {
					TimeZone.setDefault(TimeZone.getTimeZone(zoneId));
					InspectableCalendarView calendar = new InspectableCalendarView();
					calendar.setFirstDisplayedDate(dateMillis);
					calendar.setSize(665, 420);
					calendar.doLayout();
					renderOffscreen(calendar);

					String actualMonth = calendar.monthTitle(marchStartMillis, "March 2024");
					String actualDay = calendar.dayLabel(dateMillis);
					assertEquals(expectedMonth, actualMonth,
						"the Gregorian March title must use the same March dates in " + zoneId);
					assertEquals(expectedDay, actualDay,
						"the secondary day must use the same Gregorian date in " + zoneId);

					String tooltip = null;
					Long tooltipCellMillis = null;
					Point tooltipPoint = null;
					for (int y = 0; y < calendar.getHeight() && tooltip == null; y++) {
						for (int x = 0; x < calendar.getWidth(); x++) {
							long cellDate = calendar.getDayAt(x, y);
							if (cellDate > 0 && LocalDate.ofInstant(Instant.ofEpochMilli(cellDate), ZoneId.of("GMT"))
								.equals(targetDate)) {
								tooltipCellMillis = cellDate;
								tooltipPoint = new Point(x, y);
								tooltip = calendar.getToolTipText(new MouseEvent(calendar, MouseEvent.MOUSE_MOVED,
									0L, 0, x, y, 0, false));
								break;
							}
						}
					}
					String tooltipDiagnostics = "tooltip=" + tooltip
						+ ", FORMAT=" + Locale.getDefault(Locale.Category.FORMAT)
						+ ", DISPLAY=" + Locale.getDefault(Locale.Category.DISPLAY)
						+ ", systemZone=" + ZoneId.systemDefault()
						+ ", targetDate=" + targetDate + ", cellMillis=" + tooltipCellMillis
						+ ", cellDateGMT=" + (tooltipCellMillis == null ? null
							: LocalDate.ofInstant(Instant.ofEpochMilli(tooltipCellMillis), ZoneId.of("GMT")))
						+ ", point=" + tooltipPoint;
					assertTrue(tooltip != null && tooltip.contains("Gregorian date:")
						&& tooltip.contains("March 11, 2024") && tooltip.contains("Selected calendar:"),
						"a per-day tooltip must show both full dates while preserving Gregorian as primary; "
							+ tooltipDiagnostics);
					gregorianDate.setTimeInMillis(dateMillis);
					assertTrue(gregorianDate.get(Calendar.YEAR) == 2024
							&& gregorianDate.get(Calendar.MONTH) == Calendar.MARCH
							&& gregorianDate.get(Calendar.DAY_OF_MONTH) == 11,
						"the primary Gregorian date remains unchanged in " + zoneId);
				}
			} finally {
				Locale.setDefault(Locale.Category.FORMAT, previousFormatLocale);
				TimeZone.setDefault(previousTimeZone);
			}
		});
	}

	/** #3588: the month stood in the lower right quarter until something else laid it out again, and its last week was cut off. */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void everyDayIsInsideTheViewWhateverTheFont(boolean fontAfterSize) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			long august = Instant.parse("2026-08-01T00:00:00Z").toEpochMilli(); // starts on a Saturday, so it needs six weeks
			Set<Long> days = new TreeSet<>();
			for (int day = 0; day < 31; day++) days.add(august + day * 24L * 60 * 60 * 1000);
			for (int size = 8; size <= 24; size++) {
				CalendarView calendar = new CalendarView(august);
				Font font = calendar.getFont().deriveFont((float) size);
				if (!fontAfterSize) calendar.setFont(font);
				if (fontAfterSize) {
					calendar.getPreferredSize();
					calendar.setSize(800, 700);
					calendar.setFont(font);
				} else {
					calendar.setSize(800, 700);
				}
				Set<Long> found = new TreeSet<>();
				Rectangle area = null;
				for (int x = 0; x < calendar.getWidth(); x += 2) {
					for (int y = 0; y < calendar.getHeight(); y += 2) {
						long day = calendar.getDayAt(x, y);
						if (day == -1) continue;
						if (area == null) area = new Rectangle(x, y, 0, 0);
						else area.add(x, y);
						if (days.contains(day)) found.add(day);
					}
				}
				Dimension month = calendar.getPreferredSize();
				assertEquals(days, found, "font size " + size);
				assertEquals(calendar.getWidth() / 2.0, area.getCenterX(), 3, "centred with font size " + size);
				assertTrue(area.height <= month.height, "one month with font size " + size);
			}
		});
	}

	@Test
	void theMonthBecomesNarrowAgainWithASmallerFont() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			CalendarView calendar = new CalendarView(Instant.parse("2026-08-01T00:00:00Z").toEpochMilli());
			Font font = calendar.getFont();
			Dimension small = calendar.getPreferredSize();
			calendar.setFont(font.deriveFont(font.getSize2D() * 2));
			assertTrue(calendar.getPreferredSize().width > small.width);
			calendar.setFont(font);
			assertEquals(small, calendar.getPreferredSize());
		});
	}

	@Test
	void calendarTooltipSupportsDatesBeforeUnixEpoch() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			GregorianCalendar date = new GregorianCalendar(TimeZone.getTimeZone("GMT"));
			date.clear();
			date.set(1969, Calendar.DECEMBER, 31);
			CalendarView calendar = new CalendarView(date.getTimeInMillis());
			calendar.setFirstDisplayedDate(date.getTimeInMillis());
			calendar.setSize(665, 420);
			calendar.doLayout();
			renderOffscreen(calendar);
			String tooltip = null;
			for (int y = 0; y < calendar.getHeight() && tooltip == null; y++) {
				for (int x = 0; x < calendar.getWidth(); x++) {
					long cellDate = calendar.getDayAt(x, y);
					if (cellDate < -106) {
						tooltip = calendar.getToolTipText(new MouseEvent(calendar, MouseEvent.MOUSE_MOVED,
							0L, 0, x, y, 0, false));
						break;
					}
				}
			}
			assertTrue(tooltip != null && tooltip.contains("1969"),
				"a date before the Unix epoch must still produce a Gregorian date tooltip");
		});
	}

	private static void renderOffscreen(CalendarView calendar) {
		BufferedImage image = new BufferedImage(calendar.getWidth(), calendar.getHeight(), BufferedImage.TYPE_INT_ARGB);
		Graphics2D graphics = image.createGraphics();
		try {
			calendar.printAll(graphics);
		} finally {
			graphics.dispose();
		}
	}
}

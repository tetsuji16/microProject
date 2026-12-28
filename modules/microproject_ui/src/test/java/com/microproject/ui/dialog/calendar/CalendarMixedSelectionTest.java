/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog.calendar;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Calendar;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkingCalendar;

/** User-equivalent Swing hit testing, event dispatch and working-time model application. */
class CalendarMixedSelectionTest {
	private static final int WIDTH = 450, HEIGHT = 300;
	private static final long DAY = 86_400_000L;
	private static final long MONDAY = LocalDate.of(2030, 6, 3).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void combinedDateAndWeekdaySelectionRetainsUncoveredDates(boolean weekdayFirst) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var view = calendar();
			if (weekdayFirst) click(view, -101L, 0);
			click(view, MONDAY, weekdayFirst ? InputEvent.CTRL_DOWN_MASK : 0);
			click(view, MONDAY + 2 * DAY, InputEvent.SHIFT_DOWN_MASK);
			if (!weekdayFirst) click(view, -101L, InputEvent.CTRL_DOWN_MASK);

			assertTrue(view.getSelectedWeekDays()[Calendar.MONDAY - 1]);
			var ranges = view.getSelectedFixedIntervals();
			assertFalse(ranges.containsDate(MONDAY), "covered Monday has no duplicate explicit exception");
			assertTrue(ranges.containsDate(MONDAY + DAY), "Tuesday from range survives");
			assertTrue(ranges.containsDate(MONDAY + 2 * DAY), "Wednesday from range survives");
			assertFalse(ranges.containsDate(MONDAY + 3 * DAY));

			WorkingCalendar scratch = CalendarService.getInstance().getStandardInstance().makeScratchCopy();
			assertTrue(CalendarService.getInstance().getDay(scratch, MONDAY + DAY).isWorking());
			assertTrue(CalendarService.getInstance().getDay(scratch, MONDAY + 2 * DAY).isWorking());
			try {
				CalendarService.getInstance().setDaysNonWorking(scratch, ranges, view.getSelectedWeekDays());
			} catch (Exception failure) {
				throw new AssertionError(failure);
			}
			assertFalse(CalendarService.getInstance().getWeekDay(scratch, Calendar.MONDAY).isWorking());
			assertFalse(CalendarService.getInstance().getDay(scratch, MONDAY + DAY).isWorking());
			assertFalse(CalendarService.getInstance().getDay(scratch, MONDAY + 2 * DAY).isWorking());
			assertTrue(CalendarService.getInstance().getDay(scratch, MONDAY + 3 * DAY).isWorking());
			assertTrue(CalendarService.getInstance().getDay(scratch, MONDAY + 8 * DAY).isWorking(), "unselected future Tuesday unchanged");
		});
	}

	@Test
	void selectedInteriorWeekdaySplitsTheExplicitRangeWithoutLosingEitherSide() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var view = calendar();
			click(view, MONDAY, 0);
			click(view, MONDAY + 2 * DAY, InputEvent.SHIFT_DOWN_MASK);
			click(view, -102L, InputEvent.CTRL_DOWN_MASK);
			var ranges = view.getSelectedFixedIntervals();
			assertEquals(2, ranges.size());
			assertTrue(ranges.containsDate(MONDAY));
			assertFalse(ranges.containsDate(MONDAY + DAY));
			assertTrue(ranges.containsDate(MONDAY + 2 * DAY));
			var scratch = CalendarService.getInstance().getStandardInstance().makeScratchCopy();
			try {
				CalendarService.getInstance().setDaysNonWorking(scratch, ranges, view.getSelectedWeekDays());
			} catch (Exception failure) {
				throw new AssertionError(failure);
			}
			assertFalse(CalendarService.getInstance().getWeekDay(scratch, Calendar.TUESDAY).isWorking());
			assertFalse(CalendarService.getInstance().getDay(scratch, MONDAY).isWorking());
			assertFalse(CalendarService.getInstance().getDay(scratch, MONDAY + 2 * DAY).isWorking());
			assertTrue(CalendarService.getInstance().getDay(scratch, MONDAY + 7 * DAY).isWorking());
			view.clearSelection();
			assertTrue(view.getSelectedFixedIntervals().isEmpty());
			for (boolean selected : view.getSelectedWeekDays()) assertFalse(selected);
		});
	}

	private static CalendarView calendar() {
		var view = new CalendarView(MONDAY);
		var parent = new JPanel(null);
		parent.add(view);
		view.setBounds(0, 0, WIDTH, HEIGHT);
		var image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
		var graphics = image.createGraphics();
		try { view.paint(graphics); } finally { graphics.dispose(); }
		return view;
	}

	private static void click(CalendarView view, long dateOrWeekday, int modifiers) {
		for (int y = 0; y < HEIGHT; y++) {
			for (int x = 0; x < WIDTH; x++) {
				if (view.getDayAt(x, y) != dateOrWeekday) continue;
				view.dispatchEvent(new MouseEvent(view, MouseEvent.MOUSE_PRESSED, 0, modifiers,
						x, y, 1, false, MouseEvent.BUTTON1));
				view.dispatchEvent(new MouseEvent(view, MouseEvent.MOUSE_RELEASED, 0, modifiers,
						x, y, 1, false, MouseEvent.BUTTON1));
				return;
			}
		}
		throw new AssertionError("Calendar hit region not found: " + dateOrWeekday);
	}
}

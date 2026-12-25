/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog.calendar;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.ui.theme.ThemeManager;
import com.microproject.ui.util.ColorLuminance;
import com.microproject.ui.util.FlatLafSupport;
import com.microproject.util.DateTime;

/** Issue #3258: the month calendar follows the theme, and every day state stays readable. */
@ResourceLock(Resources.LOCALE)
class CalendarViewThemeTest {
	private static final long DAY = 24L * 60 * 60 * 1000;
	private static final int WIDTH = 320;
	private static final int HEIGHT = 300;

	private Locale previousLocale;
	private boolean originalDark;

	@BeforeEach
	void setUp() {
		previousLocale = Locale.getDefault();
		Locale.setDefault(Locale.US);
		FlatLafSupport.initialize();
		originalDark = ThemeManager.isDark();
	}

	@AfterEach
	void restore() throws Exception {
		SwingUtilities.invokeAndWait(() -> ThemeManager.applyTheme(originalDark));
		Locale.setDefault(previousLocale);
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void everyDayStateIsReadable(boolean dark) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ThemeManager.applyTheme(dark);
			Month month = new Month();
			Color surface = month.background(month.plain);
			assertEquals(dark, ColorLuminance.isDark(surface), () -> "surface " + surface);
			assertEquals(surface.getRGB(), month.image.getRGB(2, 2), "month view background");

			List<Executable> checks = new ArrayList<>();
			checks.add(() -> month.assertText("month title", month.title(), 4.5));
			for (Map.Entry<Long, Rectangle> header : month.headers.entrySet())
				checks.add(() -> month.assertText("weekday header " + header.getKey(), header.getValue(), 4.5));
			checks.add(() -> month.assertText("plain day", month.cells.get(month.plain), 4.5));
			checks.add(() -> month.assertText("today", month.cells.get(month.today), 4.5));
			checks.add(() -> month.assertText("non-working day", month.cells.get(month.nonWorking), 4.5));
			// Pure red on white and on light grey is what the light theme has always shown.
			if (dark) {
				checks.add(() -> month.assertText("exception day", month.cells.get(month.exception), 4.5));
				checks.add(() -> month.assertText("non-working exception day", month.cells.get(month.closed), 4.5));
			}
			checks.add(() -> month.assertText("selected day", inset(month.cells.get(month.selected), 4), 4.5));
			checks.add(() -> {
				Rectangle cell = month.cells.get(month.selected);
				Color background = month.background(month.selected);
				double edge = 0;
				for (int x = cell.x; x < cell.x + cell.width; x++)
					for (int y = cell.y; y < cell.y + 4; y++)
						edge = Math.max(edge, ColorLuminance.contrast(background, new Color(month.image.getRGB(x, y))));
				double contrast = edge;
				assertTrue(contrast >= 3.0, () -> "selection outline " + contrast);
			});
			checks.add(() -> assertTrue(
					ColorLuminance.contrast(surface, month.background(month.nonWorking)) >= 1.2,
					"a non-working day must be told apart from a working day"));
			assertAll(dark ? "dark" : "light", checks);

			// Non-working weekday headings and a non-working today stand on the fill.
			month.view.setColorWeekDates(new boolean[] { true, false, false, false, false, false, true });
			long[] filled = { month.today, month.nonWorking };
			java.util.Arrays.sort(filled);
			month.view.setColorDates(filled);
			month.paint();
			month.assertText("non-working today", month.cells.get(month.today), 4.5);
			// The light theme's red and green headings on grey are unchanged.
			if (dark)
				for (Map.Entry<Long, Rectangle> header : month.headers.entrySet())
					month.assertText("non-working weekday header " + header.getKey(), header.getValue(), 4.5);
		});
	}

	@Test
	void lightThemeKeepsItsColours() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ThemeManager.applyTheme(false);
			Month month = new Month();
			assertEquals(Color.WHITE, month.background(month.plain));
			assertEquals(Color.LIGHT_GRAY, month.background(month.nonWorking));
			assertTrue(month.contains(month.today, Color.BLUE), "today stays blue");
			assertTrue(month.contains(month.exception, Color.RED), "an exception stays red");
		});
	}

	@Test
	void switchingTheThemeRepaintsAnOpenCalendar() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ThemeManager.applyTheme(false);
			Month month = new Month();
			ThemeManager.applyTheme(true);
			SwingUtilities.updateComponentTreeUI(month.parent);
			month.paint();
			assertTrue(ColorLuminance.isDark(month.background(month.plain)), "dark after the switch");
			assertTrue(ColorLuminance.isDark(month.background(month.nonWorking)), "dark non-working fill");
			assertTrue(ColorLuminance.isDark(month.dominant(month.title())), "dark month title background");

			ThemeManager.applyTheme(false);
			SwingUtilities.updateComponentTreeUI(month.parent);
			month.paint();
			assertEquals(Color.WHITE, month.background(month.plain));
			assertEquals(Color.LIGHT_GRAY, month.background(month.nonWorking));
			assertEquals(Color.WHITE, month.dominant(month.title()));
		});
	}

	/** The light theme's grey secondary date is unchanged; only the dark theme has its own colour. */
	@Test
	void secondaryDatesAreReadableInTheDarkTheme() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ThemeManager.applyTheme(true);
			Month month = new Month();
			Color text = month.view.getSecondaryDayForeground(Color.BLACK);
			for (long day : new long[] { month.plain, month.nonWorking }) {
				double contrast = ColorLuminance.contrast(text, month.background(day));
				assertTrue(contrast >= 4.5, () -> "secondary date " + contrast);
			}
		});
	}

	private static Rectangle inset(Rectangle cell, int margin) {
		Rectangle result = new Rectangle(cell);
		result.grow(-margin, -margin);
		return result;
	}

	/** The current month with one day in each state, painted and mapped back to its cells. */
	private static final class Month {
		private final JPanel parent = new JPanel(null);
		private final CalendarView view = new CalendarView(DateTime.midnightToday());
		private final long today = DateTime.midnightToday();
		private final Map<Long, Rectangle> cells = new HashMap<>();
		private final Map<Long, Rectangle> headers = new HashMap<>();
		private final long plain;
		private final long nonWorking;
		private final long exception;
		private final long closed;
		private final long selected;
		private BufferedImage image;

		private Month() {
			parent.add(view);
			view.setBounds(0, 0, WIDTH, HEIGHT);
			paint();
			for (int x = 0; x < WIDTH; x++) {
				for (int y = 0; y < HEIGHT; y++) {
					long day = view.getDayAt(x, y);
					if (day == -1) continue;
					Map<Long, Rectangle> target = day <= -100 && day >= -106 ? headers : cells;
					Rectangle cell = target.get(day);
					if (cell == null) target.put(day, new Rectangle(x, y, 1, 1));
					else cell.add(x + 1, y + 1);
				}
			}
			List<Long> free = cells.keySet().stream().filter(day -> Math.abs(day - today) >= DAY).sorted().toList();
			plain = free.get(8);
			nonWorking = free.get(9);
			exception = free.get(10);
			closed = free.get(11);
			selected = free.get(19);
			view.setColorDates(new long[] { nonWorking, closed });
			view.setFlaggedDates(new long[] { exception, closed });
			view.getSelectedIntervals().add(new CalendarInterval(selected, selected));
			paint();
		}

		private void paint() {
			image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
			Graphics2D graphics = image.createGraphics();
			try {
				view.paint(graphics);
			} finally {
				graphics.dispose();
			}
		}

		private Rectangle title() {
			int bottom = headers.values().stream().mapToInt(cell -> cell.y).min().orElseThrow();
			Rectangle header = headers.values().iterator().next();
			int left = headers.values().stream().mapToInt(cell -> cell.x).min().orElseThrow();
			int right = headers.values().stream().mapToInt(cell -> cell.x + cell.width).max().orElseThrow();
			return new Rectangle(left, Math.max(0, bottom - header.height), right - left, Math.min(bottom, header.height));
		}

		private Color dominant(Rectangle area) {
			Map<Integer, Integer> counts = new HashMap<>();
			for (int x = area.x; x < area.x + area.width; x++)
				for (int y = area.y; y < area.y + area.height; y++)
					counts.merge(image.getRGB(x, y), 1, Integer::sum);
			return new Color(counts.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey());
		}

		private Color background(long day) {
			return dominant(inset(cells.get(day), 2));
		}

		/** Whether a pixel of the day leans to one primary colour; antialiasing keeps glyphs from being pure. */
		private boolean contains(long day, Color primary) {
			Rectangle area = inset(cells.get(day), 1);
			for (int x = area.x; x < area.x + area.width; x++) {
				for (int y = area.y; y < area.y + area.height; y++) {
					Color pixel = new Color(image.getRGB(x, y));
					int lead = primary.equals(Color.BLUE) ? pixel.getBlue() - pixel.getRed() : pixel.getRed() - pixel.getBlue();
					if (lead > 150) return true;
				}
			}
			return false;
		}

		/** The strongest pixel of the text against the colour it mostly stands on. */
		private void assertText(String name, Rectangle cell, double minimum) {
			Rectangle area = inset(cell, 2);
			Color background = dominant(area);
			double best = 1;
			for (int x = area.x; x < area.x + area.width; x++)
				for (int y = area.y; y < area.y + area.height; y++)
					best = Math.max(best, ColorLuminance.contrast(background, new Color(image.getRGB(x, y))));
			double contrast = best;
			assertTrue(contrast >= minimum, () -> name + " " + contrast + " on " + background);
		}
	}
}

/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.dialog.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.image.BufferedImage;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.contrib.calendar.JXXMonthView;

/** Month headings of the date chooser and working time calendar put year and month in the language's order (issue #3237). */
class CalendarMonthTitleOrderTest {
	@Test
	void japaneseHeadingStartsWithTheYear() throws Exception {
		assertEquals("2026年12月", heading(Locale.JAPAN));
	}

	@Test
	void englishHeadingStartsWithTheMonth() throws Exception {
		assertEquals("December 2026", heading(Locale.US));
	}

	private static String heading(Locale locale) throws Exception {
		Locale original = Locale.getDefault();
		AtomicReference<String> title = new AtomicReference<>();
		try {
			Locale.setDefault(locale);
			SwingUtilities.invokeAndWait(() -> {
				JXXMonthView view = new JXXMonthView(LocalDate.of(2026, 12, 15)
						.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()) {
					private static final long serialVersionUID = 1L;

					@Override protected String getCalendarMonthTitle(long firstDayOfMonth, String primaryTitle) {
						if (primaryTitle.contains("12") || primaryTitle.startsWith("December"))
							title.compareAndSet(null, primaryTitle);
						return primaryTitle;
					}
				};
				view.setSize(view.getPreferredSize());
				BufferedImage image = new BufferedImage(view.getWidth(), view.getHeight(), BufferedImage.TYPE_INT_ARGB);
				var graphics = image.createGraphics();
				view.paint(graphics);
				graphics.dispose();
			});
		} finally {
			Locale.setDefault(original);
		}
		return title.get();
	}
}

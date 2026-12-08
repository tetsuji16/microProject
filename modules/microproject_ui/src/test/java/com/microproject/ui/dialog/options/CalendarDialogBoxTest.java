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
package com.microproject.ui.dialog.options;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.microproject.options.CalendarOption;

class CalendarDialogBoxTest {
	@Test
	void applyFormToDefaultCopiesTheEditedCalendarSettingsWithoutMutatingOtherReferences() {
		CalendarOption original = CalendarOption.getDefaultInstance();
		CalendarOption previousGlobal = CalendarOption.getInstance();
		CalendarOption saved = original.copy();
		try {
			CalendarOption source = CalendarOption.getNewInstance();
			source.setHoursPerDay(6.5);
			source.setHoursPerWeek(32.0);
			source.setDaysPerMonth(18.0);
			source.setShowTimeInDates(true);
			source.setDefaultStartHour(9);
			source.setDefaultEndHour(16);
			var form = new CalendarDialogBox.Form(source);
			form.setStartTime("9:30:25");
			CalendarDialogBox.applyFormToDefault(form);

			CalendarOption edited = CalendarOption.getDefaultInstance();
			org.junit.jupiter.api.Assertions.assertNotSame(original, edited);
			assertEquals(6.5, edited.getHoursPerDay());
			assertEquals(32.0, edited.getHoursPerWeek());
			assertEquals(18.0, edited.getDaysPerMonth());
			assertTrue(edited.isShowTimeInDates());
			assertEquals(9, edited.getDefaultStartHour());
			assertEquals(30, edited.getDefaultStartTime().get(java.util.Calendar.MINUTE));
			assertEquals(25, edited.getDefaultStartTime().get(java.util.Calendar.SECOND));
			assertEquals(16, edited.getDefaultEndHour());
			assertEquals(saved.getHoursPerDay(), original.getHoursPerDay());
			assertEquals(saved.getDefaultStartTime(), original.getDefaultStartTime());
			assertEquals(saved.getDefaultEndTime(), original.getDefaultEndTime());
		} finally {
			CalendarOption.setDefaultInstance(original);
			CalendarOption.setInstance(previousGlobal);
		}
	}

	/** DurationDefaults throws for a zero conversion value, so the spinner must not offer 0 (issue #984 d). */
	@Test
	void durationConversionSpinnersRejectZeroAndAcceptTheDurationDefaultsContract() {
		javax.swing.SpinnerNumberModel model = CalendarDialogBox.positiveSpinnerModel(0.0, 24.0, 0.5);
		assertEquals(CalendarDialogBox.MIN_POSITIVE, ((Number) model.getValue()).doubleValue(), "stored 0 is lifted");
		assertEquals(CalendarDialogBox.MIN_POSITIVE, ((Number) model.getMinimum()).doubleValue());
		double minimum = ((Number) model.getMinimum()).doubleValue();
		org.junit.jupiter.api.Assertions.assertDoesNotThrow(() ->
			new com.microproject.datatype.DurationDefaults(minimum * 60.0D, minimum * 60.0D, minimum));
		org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
			() -> new com.microproject.datatype.DurationDefaults(0.0D, 60.0D, 1.0D));
		assertEquals(24.0, ((Number) CalendarDialogBox.positiveSpinnerModel(99.0, 24.0, 0.5).getValue()).doubleValue());
	}
}

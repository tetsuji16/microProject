/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.util;

import java.text.DateFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Locale;
import javax.swing.text.DateFormatter;
import javax.swing.text.DefaultFormatterFactory;
import java.util.Calendar;
import java.util.Date;

import javax.swing.JFormattedTextField;
import javax.swing.JSpinner;
import javax.swing.SpinnerDateModel;

/** A date field whose value is in the time that schedules are stored in, whatever the time zone of the computer is. */
public final class ProjectDateSpinner {
	private static final String ISO_PATTERN = "yyyy-MM-dd";

	private ProjectDateSpinner() {
	}

	public static JSpinner create(long value) {
		JSpinner spinner = new JSpinner(new SpinnerDateModel(new Date(value), null, null, Calendar.DAY_OF_MONTH) {
			private static final long serialVersionUID = 1L;

			@Override public Object getNextValue() { return step(1); }
			@Override public Object getPreviousValue() { return step(-1); }

			private Date step(int amount) {
				// SpinnerDateModel defaults to the JVM's local calendar, even if its editor uses UTC.
				var date = ScheduleDateDisplay.atProjectClock(getDate().getTime());
				return Date.from(switch (getCalendarField()) {
					case Calendar.YEAR -> date.plusYears(amount).toInstant();
					case Calendar.MONTH -> date.plusMonths(amount).toInstant();
					default -> date.plusDays(amount).toInstant();
				});
			}
		});
		DateFormat table = ScheduleDateDisplay.tableDateFormat();
		JSpinner.DateEditor editor = new JSpinner.DateEditor(spinner,
				table instanceof SimpleDateFormat pattern ? pattern.toPattern() : ISO_PATTERN);
		SimpleDateFormat shown = editor.getFormat();
		ScheduleDateDisplay.inPlanZone(shown).setLenient(false);
		editor.getTextField().setFormatterFactory(new DefaultFormatterFactory(new TypedDateFormatter(shown)));
		editor.getTextField().setFocusLostBehavior(JFormattedTextField.PERSIST);
		editor.getTextField().setValue(spinner.getValue());
		spinner.setEditor(editor);
		return spinner;
	}

	/** Reads the shown format, and also the year-month-day form that the field asked for before. */
	private static final class TypedDateFormatter extends DateFormatter {
		private static final long serialVersionUID = 1L;

		TypedDateFormatter(DateFormat shown) {
			super(shown);
		}

		@Override public Object stringToValue(String text) throws ParseException {
			String typed = text == null ? "" : text.trim();
			if (typed.matches("\\d{4}-\\d{1,2}-\\d{1,2}")) {
				DateFormat iso = ScheduleDateDisplay.inPlanZone(new SimpleDateFormat(ISO_PATTERN, Locale.ROOT));
				iso.setLenient(false);
				return iso.parse(typed);
			}
			return super.stringToValue(text);
		}
	}
}

/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.util;

import java.util.Calendar;
import java.util.Date;

import javax.swing.JFormattedTextField;
import javax.swing.JSpinner;
import javax.swing.SpinnerDateModel;

/** A date field whose value is in the time that schedules are stored in, whatever the time zone of the computer is. */
public final class ProjectDateSpinner {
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
		JSpinner.DateEditor editor = new JSpinner.DateEditor(spinner, "yyyy-MM-dd");
		ScheduleDateDisplay.inPlanZone(editor.getFormat()).setLenient(false);
		editor.getTextField().setFocusLostBehavior(JFormattedTextField.PERSIST);
		editor.getTextField().setValue(spinner.getValue());
		spinner.setEditor(editor);
		return spinner;
	}
}

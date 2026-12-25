/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.Date;
import java.util.TimeZone;

import javax.swing.JSpinner;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import com.microproject.util.DateTime;

/** A date typed into the calendar editors is the day the calendar stores, in any PC zone (#3262). */
@ResourceLock(Resources.TIME_ZONE)
class CalendarDateSpinnerTest {
	@Test
	void aTypedDayIsTheStoredDayEastAndWestOfGreenwich() throws Exception {
		TimeZone zone = TimeZone.getDefault();
		try {
			for (String id : new String[] { "Asia/Tokyo", "America/New_York" }) {
				TimeZone.setDefault(TimeZone.getTimeZone(id));
				JSpinner spinner = CalendarEditorSupport.dateSpinner(Date.from(Instant.parse("2026-01-05T00:00:00Z")));
				((JSpinner.DateEditor) spinner.getEditor()).getTextField().setText("2026-02-03");
				spinner.commitEdit();
				assertEquals(Instant.parse("2026-02-03T00:00:00Z").toEpochMilli(),
						DateTime.dayFloor(((Date) spinner.getValue()).getTime()), id);
			}
		} finally {
			TimeZone.setDefault(zone);
		}
	}
}

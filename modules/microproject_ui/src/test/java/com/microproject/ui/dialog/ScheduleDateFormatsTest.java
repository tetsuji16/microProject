/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.text.DateFormat;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import javax.swing.JSpinner;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import com.microproject.options.EditOption;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.util.ProjectDateSpinner;

/** File > Info, the levelling list and date inputs show a date as the sheet does (#3262). */
@ResourceLock(Resources.LOCALE)
@ResourceLock(Resources.TIME_ZONE)
class ScheduleDateFormatsTest {
	/** 17:00 on 5 January: already the next day on a Japanese PC clock. */
	private static final long EVENING = Instant.parse("2026-01-05T17:00:00Z").toEpochMilli();

	@Test
	void everyScreenShowsTheSheetsDateInEveryZone() throws Exception {
		TimeZone zone = TimeZone.getDefault();
		Locale locale = Locale.getDefault();
		DateFormat previous = EditOption.getInstance().getShortDateFormat();
		try {
			for (Locale current : List.of(Locale.JAPAN, Locale.US)) {
				for (String id : List.of("Asia/Tokyo", "GMT", "America/New_York")) {
					Locale.setDefault(current);
					TimeZone.setDefault(TimeZone.getTimeZone(id));
					EditOption.getInstance().setShortDateFormat(GlobalPreferences.dateDisplayFormat(false, ""));
					String sheet = EditOption.getInstance().getShortDateFormat().format(new Date(EVENING));
					String where = current + " " + id;
					assertEquals(sheet, infoDate(EVENING), "File > Info " + where);
					assertEquals(sheet, ResourceLevelingDialogBox.ChangeTableModel.startText(EVENING).split(" ")[0], "levelling " + where);
					JSpinner spinner = ProjectDateSpinner.create(EVENING);
					var field = ((JSpinner.DateEditor) spinner.getEditor()).getTextField();
					assertEquals(sheet, field.getText(), "input " + where);
					// What users typed before stays accepted, and so does the shown format.
					for (String typed : List.of("2026-02-03", EditOption.getInstance().getShortDateFormat()
							.format(new Date(Instant.parse("2026-02-03T00:00:00Z").toEpochMilli())))) {
						field.setText(typed);
						spinner.commitEdit();
						assertEquals(Instant.parse("2026-02-03T00:00:00Z"), ((Date) spinner.getValue()).toInstant(),
							typed + " " + where);
					}
				}
			}
		} finally {
			Locale.setDefault(locale);
			TimeZone.setDefault(zone);
			EditOption.getInstance().setShortDateFormat(previous);
		}
	}

	private static String infoDate(long millis) throws Exception {
		var method = Class.forName("com.microproject.ui.ribbon.ModernRibbonPanel")
			.getDeclaredMethod("infoDate", long.class, String.class);
		method.setAccessible(true);
		return (String) method.invoke(null, millis, "-");
	}
}

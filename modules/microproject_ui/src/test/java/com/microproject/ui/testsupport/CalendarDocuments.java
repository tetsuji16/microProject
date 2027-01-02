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
package com.microproject.ui.testsupport;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;

/** Documents read from project XML whose calendars share a UID or a name and close different days (#4111, #4114). */
public final class CalendarDocuments {
	public static final long TASK_UID = 9L;

	private CalendarDocuments() {
	}

	/** A weekday calendar of the file; {@code closed} is its MSPDI day type (2 is Monday), 0 closes no weekday. */
	public record FileCalendar(int uid, String name, int closed) {
		private String xml() {
			StringBuilder days = new StringBuilder();
			for (int day = 1; day <= 7; day++) {
				boolean working = day > 1 && day < 7 && day != closed;
				days.append("<WeekDay><DayType>").append(day).append("</DayType><DayWorking>").append(working ? 1 : 0)
					.append("</DayWorking>").append(working ? """
						<WorkingTimes><WorkingTime><FromTime>08:00:00</FromTime><ToTime>12:00:00</ToTime></WorkingTime>
						<WorkingTime><FromTime>13:00:00</FromTime><ToTime>17:00:00</ToTime></WorkingTime></WorkingTimes>
						""" : "").append("</WeekDay>");
			}
			return """
				<Calendar><UID>%d</UID><Name>%s</Name><IsBaseCalendar>1</IsBaseCalendar>
				<BaseCalendarUID>-1</BaseCalendarUID><WeekDays>%s</WeekDays></Calendar>
				""".formatted(uid, name, days);
		}
	}

	/**
	 * Reads a document that starts on Monday 2026-10-12 and holds one sixteen-hour task. The first calendar is the
	 * project's; {@code taskCalendar} is the UID of the task's calendar, or -1 for that of the project.
	 */
	public static Project open(int taskCalendar, FileCalendar... calendars) throws Exception {
		StringBuilder definitions = new StringBuilder();
		for (FileCalendar calendar : calendars) definitions.append(calendar.xml());
		String xml = """
			<Project xmlns="http://schemas.microsoft.com/project"><Name>Calendars</Name>
			<ScheduleFromStart>1</ScheduleFromStart><StartDate>2026-10-12T08:00:00</StartDate>
			<CalendarUID>%d</CalendarUID><Calendars>%s</Calendars>
			<Tasks><Task><UID>%d</UID><ID>1</ID><Name>Shift</Name><Start>2026-10-12T08:00:00</Start>
			<Duration>PT16H0M0S</Duration><DurationFormat>7</DurationFormat><CalendarUID>%d</CalendarUID></Task></Tasks></Project>
			""".formatted(calendars[0].uid(), definitions, TASK_UID, taskCalendar);
		Project project = new MspImporter().importProject(
			new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), "xml", (value, label) -> { });
		project.recalculate();
		return project;
	}

	/** Saves the document in the native format and reads it again. */
	public static Project reopen(Project project) throws Exception {
		var bytes = new ByteArrayOutputStream();
		if (!new MpoFileImporter().saveProject(project, bytes)) throw new AssertionError("The document was not saved");
		Project reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(bytes.toByteArray()));
		reopened.recalculate();
		return reopened;
	}

	public static NormalTask task(Project project) {
		return (NormalTask) project.findByUniqueId(TASK_UID);
	}

	public static WorkingCalendar projectCalendar(Project project) {
		return (WorkingCalendar) project.getWorkCalendar();
	}

	/** An hour of a day of October 2026, as the schedule stores it. */
	public static long october(int day, int hour) {
		return Instant.parse("2026-10-%02dT%02d:00:00Z".formatted(day, hour)).toEpochMilli();
	}

	/** Whether the calendar works on a day of October 2026. */
	public static boolean works(WorkingCalendar calendar, int day) {
		return calendar.compare(october(day, 17), october(day, 8), false) != 0L;
	}
}

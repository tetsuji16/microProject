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
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.task.Project;

/**
 * Issue #1894: MSPDI BaseCalendarUID names the parent calendar by UID, so a derived calendar listed
 * before its parent must still inherit it. Source: Microsoft Learn, BaseCalendarUID Element,
 * https://learn.microsoft.com/en-us/office-project/xml-data-interchange/basecalendaruid-element?view=project-client-2016
 */
class MspdiCalendarForwardReferenceTest {
	private static final long THURSDAY_NINE = Instant.parse("2026-12-10T09:00:00Z").toEpochMilli();
	private static final long THURSDAY_NOON = Instant.parse("2026-12-10T12:00:00Z").toEpochMilli();
	private static final String CHILD_OVERRIDE = "<WeekDays><WeekDay><DayType>5</DayType><DayWorking>1</DayWorking>"
		+ "<WorkingTimes><WorkingTime><FromTime>08:00:00</FromTime><ToTime>17:00:00</ToTime></WorkingTime>"
		+ "</WorkingTimes></WeekDay></WeekDays>";

	@ParameterizedTest(name = "child first={0}, child works Thursday={1}")
	@CsvSource({ "false, false", "true, false", "false, true", "true, true" })
	void derivedCalendarInheritsItsParentInEitherOrder(boolean childFirst, boolean childWorksThursday) throws Exception {
		Project project = importCalendars(childFirst, childWorksThursday);
		WorkingCalendar site = (WorkingCalendar) project.getWorkCalendar();
		assertEquals("Site calendar", site.getName(), "CalendarUID 20 selects the project calendar");
		assertEquals("Plant calendar", site.getBaseCalendar().getName(), "BaseCalendarUID 10 is the parent");
		long expected = childWorksThursday ? 3L * 60L * 60L * 1000L : 0L;
		assertEquals(expected, workOnThursdayMorning(project.getWorkCalendar()));

		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, bytes));
		Project reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(bytes.toByteArray()));
		assertEquals(expected, workOnThursdayMorning(reopened.getWorkCalendar()),
			"saving and reopening must keep the effective working time");
	}

	@org.junit.jupiter.api.Test
	void derivedCalendarWithAMissingParentKeepsTheStandardFallback() throws Exception {
		String xml = "<Project xmlns=\"http://schemas.microsoft.com/project\">"
			+ "<Name>Missing parent</Name><ScheduleFromStart>1</ScheduleFromStart>"
			+ "<StartDate>2026-12-09T08:00:00</StartDate><CalendarUID>20</CalendarUID>"
			+ "<Calendars><Calendar><UID>20</UID><Name>Site calendar</Name><IsBaseCalendar>0</IsBaseCalendar>"
			+ "<BaseCalendarUID>99</BaseCalendarUID></Calendar></Calendars></Project>";
		Project project = new MspImporter().importProject(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)),
			"xml", (progress, label) -> { });
		WorkingCalendar site = (WorkingCalendar) project.getWorkCalendar();
		assertEquals("Site calendar", site.getName());
		assertEquals(WorkingCalendar.getStandardBasedInstance().getBaseCalendar().getName(), site.getBaseCalendar().getName(),
			"an unresolved parent falls back to the standard calendar");
		assertEquals(3L * 60L * 60L * 1000L, workOnThursdayMorning(project.getWorkCalendar()));
	}

	private static long workOnThursdayMorning(WorkCalendar calendar) {
		return calendar.compare(THURSDAY_NOON, THURSDAY_NINE, false);
	}

	private static Project importCalendars(boolean childFirst, boolean childWorksThursday) throws Exception {
		String child = "<Calendar><UID>20</UID><Name>Site calendar</Name><IsBaseCalendar>0</IsBaseCalendar>"
			+ "<BaseCalendarUID>10</BaseCalendarUID>" + (childWorksThursday ? CHILD_OVERRIDE : "") + "</Calendar>";
		String parent = "<Calendar><UID>10</UID><Name>Plant calendar</Name><IsBaseCalendar>1</IsBaseCalendar>"
			+ "<BaseCalendarUID>-1</BaseCalendarUID>"
			+ "<WeekDays><WeekDay><DayType>5</DayType><DayWorking>0</DayWorking></WeekDay></WeekDays></Calendar>";
		String xml = "<Project xmlns=\"http://schemas.microsoft.com/project\">"
			+ "<Name>Calendar order regression</Name><ScheduleFromStart>1</ScheduleFromStart>"
			+ "<StartDate>2026-12-09T08:00:00</StartDate><CalendarUID>20</CalendarUID>"
			+ "<Calendars>" + (childFirst ? child + parent : parent + child) + "</Calendars></Project>";
		return new MspImporter().importProject(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), "xml",
			(progress, label) -> { });
	}
}

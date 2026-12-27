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
package com.microproject.model.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.List;
import java.util.ArrayList;
import java.util.TimeZone;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CalendarExceptionImporterTest {
	@Test
	void aCsvDayThatDoesNotExistIsRefusedInsteadOfMovedToTheMonthEnd() {
		for (String day : new String[] { "2026/2/30", "4/31/2026" })
			assertThrows(IOException.class,
				() -> CalendarExceptionImporter.readNonWorkingDates(new StringReader("Date\n" + day + "\n")), day);
	}

	@Test
	void readsCsvHolidayDatesFromTheFirstColumn() throws Exception {
		assertEquals(Set.of(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 11)),
			CalendarExceptionImporter.readNonWorkingDates(new StringReader("""
				Date,Name
				2026-01-01,New Year
				2/11/2026,National Foundation Day
				""")));
	}

	@Test
	void importsExcelCsvFromUtf8FileWithBomAndQuotedMultilineDescription(@TempDir Path directory) throws Exception {
		Path file = directory.resolve("holidays.csv");
		Files.writeString(file, "\uFEFF  \"Start Date\" , holiday\r\n"
			+ "  # explanatory row,ignored\r\n"
			+ "\r\n"
			+ " ,2026-03-09\r\n"
			+ "\"2026/3/9\",\"祝日, with \"\"quotes\"\"\r\nsecond line\"\r\n"
			+ "3/10/2026,Holiday\r\n"
			+ "2026-03-09,Duplicate\r\n");
		WorkingCalendar calendar = CalendarService.getInstance().getDefaultInstance().makeScratchCopy();
		try (var reader = Files.newBufferedReader(file)) {
			var dates = CalendarExceptionImporter.readNonWorkingDates(reader);
			assertEquals(List.of(LocalDate.of(2026, 3, 9), LocalDate.of(2026, 3, 10)), new ArrayList<>(dates));
			assertEquals(2, CalendarExceptionImporter.applyNonWorkingDates(calendar, dates));
		}
		assertEquals(2, calendar.getExceptionDays().length);
		assertEquals(gmtMidnight(LocalDate.of(2026, 3, 9)), calendar.getExceptionDays()[0].getStart());
		assertEquals(gmtMidnight(LocalDate.of(2026, 3, 10)), calendar.getExceptionDays()[1].getStart());
		assertTrue(CalendarService.getInstance().getDay(calendar, gmtMidnight(LocalDate.of(2026, 3, 11))).isWorking());
	}

	@Test
	void malformedQuotedRecordRejectsTheWholeFileWithoutStagingValidEarlierDates(@TempDir Path directory) throws Exception {
		Path file = directory.resolve("invalid.csv");
		Files.writeString(file, "Date,Name\n2026-03-09,Fine\n\n2026-03-10,\"unclosed\ntext");
		WorkingCalendar calendar = CalendarService.getInstance().getDefaultInstance().makeScratchCopy();
		IOException error = assertThrows(IOException.class, () -> {
			try (var reader = Files.newBufferedReader(file)) {
				CalendarExceptionImporter.applyNonWorkingDates(calendar, CalendarExceptionImporter.readNonWorkingDates(reader));
			}
		});
		assertTrue(error.getMessage().contains("line 4"), error::getMessage);
		assertEquals(0, calendar.getExceptionDays().length);
		assertTrue(CalendarService.getInstance().getDay(calendar, gmtMidnight(LocalDate.of(2026, 3, 9))).isWorking());
	}

	@Test
	void invalidDateReportsPhysicalStartingLineAfterMultilineDescriptions() {
		IOException error = assertThrows(IOException.class, () -> CalendarExceptionImporter.readNonWorkingDates(
			new StringReader("Date,Name\n2026-03-09,\"first\nsecond\"\n\nwrong,Name\n")));
		assertTrue(error.getMessage().contains("line 5"), error::getMessage);
	}

	@Test
	void readsOutlookIcalendarAllDayEventsAndExpandsDateRanges() throws Exception {
		String calendar = """
			BEGIN:VCALENDAR
			BEGIN:VEVENT
			DTSTART;VALUE=DATE:20260810
			DTEND;VALUE=DATE:20260813
			SUMMARY:Summer leave
			END:VEVENT
			END:VCALENDAR
			""";
		assertEquals(Set.of(LocalDate.of(2026, 8, 10), LocalDate.of(2026, 8, 11), LocalDate.of(2026, 8, 12)),
			CalendarExceptionImporter.readNonWorkingDates(new StringReader(calendar)));
	}

	@Test
	void importedDatesBecomeCalendarNonWorkingExceptions() {
		WorkingCalendar calendar = CalendarService.getInstance().getDefaultInstance().makeScratchCopy();
		LocalDate holiday = LocalDate.of(2026, 5, 6);

		assertEquals(1, CalendarExceptionImporter.applyNonWorkingDates(calendar, Set.of(holiday)));
		assertFalse(CalendarService.getInstance().getDay(calendar, gmtMidnight(holiday)).isWorking());
	}

	@Test
	void importRegistersGmtMidnightWhateverTheDefaultTimeZoneIs() {
		TimeZone original = TimeZone.getDefault();
		TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
		try {
			WorkingCalendar calendar = CalendarService.getInstance().getDefaultInstance().makeScratchCopy();
			LocalDate holiday = LocalDate.of(2026, 5, 6);

			assertEquals(1, CalendarExceptionImporter.applyNonWorkingDates(calendar, Set.of(holiday)));

			assertFalse(CalendarService.getInstance().getDay(calendar, gmtMidnight(holiday)).isWorking());
			assertTrue(CalendarService.getInstance().getDay(calendar, gmtMidnight(holiday.minusDays(1))).isWorking());
			assertTrue(CalendarService.getInstance().getDay(calendar, gmtMidnight(holiday.plusDays(1))).isWorking());
			WorkDay[] exceptions = calendar.getExceptionDays();
			assertEquals(1, exceptions.length);
			assertEquals(gmtMidnight(holiday), exceptions[0].getStart());
		} finally {
			TimeZone.setDefault(original);
		}
	}

	private static long gmtMidnight(LocalDate date) {
		return date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
	}
}

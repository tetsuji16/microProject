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
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.CalendarDocuments.october;
import static com.microproject.ui.testsupport.CalendarDocuments.open;
import static com.microproject.ui.testsupport.CalendarDocuments.projectCalendar;
import static com.microproject.ui.testsupport.CalendarDocuments.reopen;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.model.calendar.DocumentCalendars;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.RecurringTaskSpec;
import com.microproject.node.Node;
import com.microproject.ui.testsupport.CalendarDocuments.FileCalendar;

/** #4111: a series is scheduled on the calendar chosen in its own document, whatever other documents hold. */
class RecurringTaskDocumentCalendarTest {
	private static final int MONDAY = 2;
	private static final long HOURS_2 = 2L * 3_600_000L;

	@ParameterizedTest
	@CsvSource({
		"Plant A 4111,Plant B 4111,false,false", // one UID, two names
		"Plant A 4111 r,Plant B 4111 r,true,false",
		"Plant 4111,Plant 4111,false,false", // one UID and one name
		"Plant 4111 r,Plant 4111 r,true,false",
		"Plant A 4111 c,Plant B 4111 c,false,true",
		"Plant 4111 c,Plant 4111 c,false,true" })
	void seriesUsesTheCalendarOfItsOwnDocument(String openName, String closedName, boolean closedFirst,
			boolean closeOther) throws Exception {
		Project first = open(-1, closedFirst ? new FileCalendar(1, closedName, MONDAY) : new FileCalendar(1, openName, 0));
		Project second = open(-1, closedFirst ? new FileCalendar(1, openName, 0) : new FileCalendar(1, closedName, MONDAY));
		if (closeOther) {
			first.getResourcePool().removeProject(first);
			first.dispose();
			insertAndCheck(second, true);
			return;
		}
		// Switching between the documents must not change what either of them resolves.
		insertAndCheck(second, !closedFirst);
		insertAndCheck(first, closedFirst);
		insertAndCheck(second, !closedFirst);
	}

	private static void insertAndCheck(Project project, boolean mondayClosed) throws Exception {
		WorkingCalendar chosen = projectCalendar(project);
		RecurringTaskSpec spec = new RecurringTaskSpec("Series", october(12, 8), HOURS_2,
			RecurringTaskSpec.PatternType.WEEKLY, RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES, 0L, 2,
			Set.of(Calendar.MONDAY), chosen);
		Node summary = new RecurringTaskInsertionService().insertRecurringTasks(project, project.getTaskModel(), null,
			project.getUndoController() == null ? null : project.getUndoController().getEditSupport(), spec);
		List<NormalTask> series = new ArrayList<>();
		for (Object child : project.getTaskModel().getChildren(summary)) series.add((NormalTask) ((Node) child).getImpl());
		// A start on a closed Monday first moves to Tuesday the 13th, so the first Monday after it is the 19th.
		long[] starts = mondayClosed ? new long[] { october(20, 8), october(27, 8) }
			: new long[] { october(12, 8), october(19, 8) };
		assertSeries(series, starts, chosen, "inserted");
		project.recalculate();
		assertSeries(series, starts, chosen, "recalculated");

		Project reopened = reopen(project);
		List<NormalTask> reloaded = new ArrayList<>();
		for (NormalTask task : series) {
			NormalTask again = (NormalTask) reopened.findByUniqueId(task.getUniqueId());
			assertNotNull(again, "the task keeps its identity in the saved document");
			reloaded.add(again);
		}
		assertSeries(reloaded, starts, projectCalendar(reopened), "reopened");

		// The reopened document offers the calendar that its tasks use, so another series does not add a second one.
		WorkingCalendar offered = DocumentCalendars.named(reopened, chosen.getName()).get(0);
		assertSame(projectCalendar(reopened), offered);
		assertTrue(DocumentCalendars.offers(reopened, offered));
	}

	private static void assertSeries(List<NormalTask> series, long[] starts, WorkingCalendar calendar, String when) {
		assertEquals(starts.length, series.size(), when);
		for (int i = 0; i < starts.length; i++) {
			assertSame(calendar, series.get(i).getTaskCalendar(), when + ", calendar of occurrence " + (i + 1));
			assertEquals(new Date(starts[i]), new Date(series.get(i).getStart()), when + ", start " + (i + 1));
			assertEquals(new Date(starts[i] + HOURS_2), new Date(series.get(i).getEnd()), when + ", finish " + (i + 1));
		}
	}
}

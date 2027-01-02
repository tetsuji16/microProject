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

import static com.microproject.ui.testsupport.CalendarDocuments.projectCalendar;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import javax.swing.JComboBox;

import org.junit.jupiter.api.Test;

import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.CalendarDocuments;
import com.microproject.ui.testsupport.CalendarDocuments.FileCalendar;
import com.microproject.ui.testsupport.HeadlessDialogPanels;

/** #4114: the working time dialogs list the calendars of their document, not a namesake of another one. */
class CalendarDialogDocumentChoicesTest {
	private static final String NAME = "Working time 4114";

	@Test
	void bothListsOfferTheCalendarOfTheDocument() throws Exception {
		CalendarDocuments.open(-1, new FileCalendar(1, NAME, 0));
		Project project = CalendarDocuments.open(-1, new FileCalendar(1, NAME, 3));

		ChangeWorkingTimeDialogBox dialog = HeadlessDialogPanels.allocate(ChangeWorkingTimeDialogBox.class);
		HeadlessDialogPanels.set(dialog, "project", project);
		HeadlessDialogPanels.set(dialog, "projectCalendars", new ArrayList<>());
		dialog.calendarType = new JComboBox<>();
		dialog.fillInCalendarNames();
		assertEquals(List.of(projectCalendar(project)), namesakes(dialog.calendarType));

		NewBaseCalendarDialog copy = HeadlessDialogPanels.allocate(NewBaseCalendarDialog.class);
		copy.document = project;
		copy.calendarToCopy = new JComboBox<>();
		copy.bind(true);
		assertEquals(List.of(projectCalendar(project)), namesakes(copy.calendarToCopy));
	}

	private static List<Object> namesakes(JComboBox<Object> list) {
		List<Object> found = new ArrayList<>();
		for (int i = 0; i < list.getItemCount(); i++)
			if (NAME.equals(String.valueOf(list.getItemAt(i)))) found.add(list.getItemAt(i));
		return found;
	}
}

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
package com.microproject.ui.dialog.util;

import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.ListCellRenderer;

import com.microproject.configuration.Configuration;
import com.microproject.model.calendar.WorkingCalendar;

/** The text of a calendar in a list of choices, which tells calendars of an equal name apart. */
public final class CalendarLabels {
	private CalendarLabels() {
	}

	/** The name, with the UID when another calendar of {@code choices} has the same name. */
	public static String label(WorkingCalendar calendar, Iterable<?> choices) {
		for (Object other : choices)
			if (other != calendar && other instanceof WorkingCalendar namesake
					&& java.util.Objects.equals(namesake.getName(), calendar.getName()))
				return withUid(calendar);
		return calendar.getName();
	}

	/** The items that a list component shows, for {@link #label}. */
	static java.util.List<Object> items(JList<?> list) {
		java.util.List<Object> items = new java.util.ArrayList<>();
		for (int i = 0; i < list.getModel().getSize(); i++)
			items.add(list.getModel().getElementAt(i));
		return items;
	}

	/** Shows the calendars in the list of {@code choices} with their {@link #label}. */
	public static void install(JComboBox<?> choices) {
		ListCellRenderer<Object> original = (ListCellRenderer<Object>) choices.getRenderer();
		((JComboBox<Object>) choices).setRenderer((list, item, index, selected, focused) -> original
			.getListCellRendererComponent(list, item instanceof WorkingCalendar calendar ? label(calendar, items(list)) : item,
				index, selected, focused));
	}

	static String withUid(WorkingCalendar calendar) {
		return calendar + " (" + Configuration.getFieldFromId("Field.taskCalendar").getName() + " #" + calendar.getUniqueId() + ")";
	}
}

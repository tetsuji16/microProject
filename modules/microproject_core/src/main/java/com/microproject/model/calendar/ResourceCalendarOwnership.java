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

import java.util.Collection;
import java.util.function.Predicate;

import com.microproject.model.resource.Resource;
import com.microproject.model.task.Project;

/**
 * Decides whose calendar a resource refers to, and gives a resource one of its own before it is edited (#4117, #4120).
 *
 * <p>A file may let a resource refer to the very calendar of its project, and then both hold one object. That keeps
 * a later change of the calendar common to both, as long as only the calendar is edited. A change of the resource
 * itself, such as its base calendar or its name, must not reach the calendar's other users.
 */
public final class ResourceCalendarOwnership {
	private ResourceCalendarOwnership() {
	}

	/**
	 * The calendar to change for an edit of one resource: {@code calendar} when nothing else uses it, otherwise a new
	 * one with the same working days that the caller must assign to the resource. A calendar that stands on its own
	 * becomes the base of the new one; a calendar that only resources share is copied with its exceptions.
	 *
	 * @param owner tells the objects that represent the edited resource from other users of the calendar
	 * @param documents the documents of the resource's pool
	 */
	public static WorkingCalendar forEdit(WorkingCalendar calendar, Predicate<HasCalendar> owner, Collection<Project> documents) {
		Collection<HasCalendar> users = calendar.getObjectsUsing();
		if (users.isEmpty() && !isBase(calendar)) return calendar; // the calendar that a new resource starts with
		Collection<HasCalendar> others = users.stream()
			.filter(user -> user.getWorkCalendar() == calendar && !owner.test(user)).toList();
		if (standsAlone(calendar, others, documents)) return WorkingCalendar.getInstanceBasedOn(calendar);
		return others.isEmpty() ? calendar : copy(calendar);
	}

	/**
	 * The calendar for a copy of a resource that uses {@code calendar}: a copy when the calendar is only that of
	 * resources, otherwise the same one.
	 */
	public static WorkingCalendar forCopy(WorkingCalendar calendar, Collection<Project> documents) {
		return standsAlone(calendar, calendar.getObjectsUsing(), documents) ? calendar : copy(calendar);
	}

	private static WorkingCalendar copy(WorkingCalendar calendar) {
		WorkingCalendar copy = calendar.makeScratchCopy();
		CalendarService.getInstance().registerDerivedCalendar(copy);
		return copy;
	}

	/** Whether the calendar is more than the calendar of resources: a base calendar, or that of a project or task. */
	private static boolean standsAlone(WorkingCalendar calendar, Collection<HasCalendar> users, Collection<Project> documents) {
		return isBase(calendar)
			|| users.stream().anyMatch(user -> !(user instanceof Resource) && user.getWorkCalendar() == calendar)
			|| documents.stream().anyMatch(document -> isUsedByTask(document, calendar)) // imported tasks are not registered as users
			|| DocumentCalendars.isOffered(documents, calendar)
			|| CalendarService.getInstance().isBaseOfAnother(calendar);
	}

	private static boolean isUsedByTask(Project document, WorkingCalendar calendar) {
		return document.getTaskList().stream().anyMatch(task -> task.getWorkCalendar() == calendar);
	}

	/** Whether the calendar defines its days without a calendar of the document behind it. */
	private static boolean isBase(WorkingCalendar calendar) {
		return calendar.isBaseCalendar() || calendar.getBaseCalendar() == null;
	}
}

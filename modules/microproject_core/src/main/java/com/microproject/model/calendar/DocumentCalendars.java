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

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import static com.microproject.util.IdentityCollections.addIdentity;
import static com.microproject.util.IdentityCollections.containsIdentity;

/**
 * The base calendars that a document offers, and what a calendar name means in it (#4111, #4114, #4271).
 *
 * <p>A calendar's name and UID are unique within one document only, so every choice and every lookup starts from the
 * edited object. A name means, in this order, a calendar that the document's file defines, the document's project
 * calendar, or a calendar that all documents share through {@link CalendarService#getBaseCalendars()}. The first of
 * these that knows the name hides the others, so a calendar of another document never stands in for an own one.
 * A calendar that was already chosen is passed on as the object, never as its UID or name.
 * Documents can share their resources. The names then belong to the document that holds the resource pool.
 */
public final class DocumentCalendars {
	/** Every calendar that came with the document's file, whether or not anything uses it. */
	private final List<WorkingCalendar> declared = new ArrayList<>();
	/** The named base calendars among them, each represented by the object that the document's tasks use. */
	private final List<WorkingCalendar> offered = new ArrayList<>();
	/** The exact objects of a saved document among the declared ones. */
	private final List<WorkingCalendar> restored = new ArrayList<>();

	private DocumentCalendars() {
	}

	/** Records a calendar that the file of {@code document} defines. Importers call this for each one they read. */
	public static void declare(Project document, WorkingCalendar calendar) {
		DocumentCalendars own = document.getOrCreateTransientDocumentState(DocumentCalendars.class, DocumentCalendars::new);
		synchronized (own) {
			addIdentity(own.declared, calendar);
			if (isNamedBase(calendar))
				addIdentity(own.offered, calendar);
		}
	}

	/**
	 * Records the exact object that a saved document restores for a calendar its file also {@linkplain #declare
	 * declares}. From then on the document offers that object, so that a newly chosen calendar is the one which the
	 * other tasks already use and not a second definition with the same identity.
	 *
	 * @param read the calendar that the project or task got from the file's own definition and that {@code calendar}
	 *        replaces there. Only this pair tells calendars of an equal name apart, because the definition is stored
	 *        under a UID of its own.
	 */
	public static void restore(Project document, WorkCalendar read, WorkingCalendar calendar) {
		DocumentCalendars own = document.getOrCreateTransientDocumentState(DocumentCalendars.class, DocumentCalendars::new);
		synchronized (own) {
			int place = own.offered.indexOf(read);
			if (place >= 0 && Objects.equals(read.getName(), calendar.getName())) own.replace(place, calendar);
			addIdentity(own.declared, calendar);
			addIdentity(own.restored, calendar);
		}
	}

	/**
	 * Records an exact object that only other restored calendars are based on. Call this after the pairs are known: it
	 * takes the place of the one calendar of its name that is left, and of none when several are left.
	 */
	public static void restoreBase(Project document, WorkingCalendar calendar) {
		DocumentCalendars own = document.getOrCreateTransientDocumentState(DocumentCalendars.class, DocumentCalendars::new);
		synchronized (own) {
			if (containsIdentity(own.restored, calendar)) return;
			List<WorkingCalendar> left = own.offered.stream().filter(offered -> !containsIdentity(own.restored, offered)
				&& Objects.equals(offered.getName(), calendar.getName())).toList();
			if (left.size() == 1) own.replace(own.offered.indexOf(left.get(0)), calendar);
			addIdentity(own.declared, calendar);
			addIdentity(own.restored, calendar);
		}
	}

	private void replace(int place, WorkingCalendar calendar) {
		if (containsIdentity(offered, calendar)) offered.remove(place);
		else offered.set(place, calendar);
	}

	/**
	 * The base calendars to offer for {@code target}, each once. Several entries share a name only when the document
	 * itself holds several calendars of that name.
	 *
	 * @param target the edited project, task or resource, or the pool for a new resource; anything else, or null, gets
	 *        the calendars that all documents share
	 */
	public static List<WorkingCalendar> choices(Object target) {
		List<WorkingCalendar> choices = new ArrayList<>();
		byName(documentOf(target)).values().forEach(choices::addAll);
		return choices;
	}

	/** Whether this very calendar is one of the {@link #choices} for {@code target}. */
	public static boolean offers(Object target, WorkCalendar calendar) {
		return calendar instanceof WorkingCalendar working && containsIdentity(choices(target), working);
	}

	/**
	 * The calendars that {@code name} can mean for {@code target}: none when it is unknown and several when it is
	 * ambiguous, which the caller must refuse. The name of the calendar that the target already uses keeps that
	 * calendar, provided the document owns it.
	 */
	public static List<WorkingCalendar> named(Object target, String name) {
		if (name == null)
			return List.of();
		Project document = documentOf(target);
		if (currentOf(target) instanceof WorkingCalendar current && name.equals(current.getName()) && owns(document, current))
			return List.of(current);
		return List.copyOf(byName(document).getOrDefault(name, List.of()));
	}

	/** Whether {@code calendar} is defined by the document's file, is a private task copy of it, or is its project calendar. */
	public static boolean owns(Project document, WorkCalendar calendar) {
		return document != null && calendar instanceof WorkingCalendar working
			&& (working == document.getWorkCalendar() || working.isTaskCopyFor(document)
				|| containsIdentity(ofFile(document, own -> own.declared), working));
	}

	/** Whether all documents or one of {@code documents} define this very object as a base calendar, even behind a namesake. */
	static boolean isOffered(Collection<Project> documents, WorkingCalendar calendar) {
		return containsIdentity(CalendarService.getInstance().getBaseCalendars(), calendar)
			|| documents.stream().anyMatch(document -> containsIdentity(ofFile(document, own -> own.offered), calendar));
	}

	/** Later sources replace the calendars of an equal name and keep their place in the list. */
	private static Map<String, List<WorkingCalendar>> byName(Project document) {
		Map<String, List<WorkingCalendar>> names = new LinkedHashMap<>(grouped(CalendarService.getInstance().getBaseCalendars()));
		if (document != null) {
			if (document.getWorkCalendar() instanceof WorkingCalendar calendar && isNamedBase(calendar))
				names.put(calendar.getName(), List.of(calendar));
			names.putAll(grouped(ofFile(document, own -> own.offered)));
		}
		return names;
	}

	private static Map<String, List<WorkingCalendar>> grouped(List<WorkingCalendar> calendars) {
		Map<String, List<WorkingCalendar>> names = new LinkedHashMap<>();
		for (WorkingCalendar calendar : calendars)
			names.computeIfAbsent(calendar.getName(), name -> new ArrayList<>()).add(calendar);
		return names;
	}

	/** What {@link CalendarService#add} accepts as a choice. */
	private static boolean isNamedBase(WorkingCalendar calendar) {
		return calendar.isBaseCalendar() && calendar.getName() != null && !calendar.getName().isBlank();
	}

	private static List<WorkingCalendar> ofFile(Project document, Function<DocumentCalendars, List<WorkingCalendar>> list) {
		DocumentCalendars own = document.findTransientDocumentState(DocumentCalendars.class);
		if (own == null)
			return List.of();
		synchronized (own) {
			return List.copyOf(list.apply(own));
		}
	}

	private static Project documentOf(Object target) {
		if (target instanceof Project project)
			return project;
		if (target instanceof Resource resource)
			return documentOf(resource.getCalendarOwnerDocument());
		if (target instanceof ResourcePool pool)
			return SharedResourcePoolService.getInstance().documentOf(pool);
		if (!(target instanceof Task task))
			return null;
		return task.getOwningProject() == null ? task.getProject() : task.getOwningProject();
	}

	private static WorkCalendar currentOf(Object target) {
		if (target instanceof Project project)
			return project.getWorkCalendar();
		if (target instanceof Resource resource)
			return resource.getBaseCalendar();
		return target instanceof Task task ? task.getWorkCalendar() : null;
	}
}

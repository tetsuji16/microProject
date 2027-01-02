/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.calendar;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.microproject.model.task.DocumentAdmission;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.util.WeakIdentityReference;

/**
 * The calendars of a document that is not open, and the uses it has of calendars that others share.
 * They are no choice for anybody, but an edit of a base calendar still has to reach what derives from it.
 */
final class CalendarAdmission implements DocumentAdmission.Registrations {
	private record Use(WorkingCalendar calendar, HasCalendar user) { }

	/** Weak, because an unopened document lives only as long as its reader keeps it. */
	private static final Set<WeakIdentityReference<CalendarAdmission>> PENDING = new LinkedHashSet<>();

	final List<WorkingCalendar> bases = new ArrayList<>();
	private final Set<WeakIdentityReference<WorkingCalendar>> derived = new LinkedHashSet<>();
	private final List<Use> uses = new ArrayList<>();

	/** @return null outside an admission */
	static CalendarAdmission current() {
		return DocumentAdmission.registrations(CalendarAdmission.class, CalendarAdmission::create);
	}

	private static CalendarAdmission create() {
		CalendarAdmission created = new CalendarAdmission();
		ProjectMutationState.coordinated(() -> {
			PENDING.removeIf(reference -> reference.get() == null);
			PENDING.add(new WeakIdentityReference<>(created, null));
		});
		return created;
	}

	/** Derived calendars of every unopened document. Called in a coordinated section. */
	static List<WorkingCalendar> pendingDerived() {
		List<WorkingCalendar> result = new ArrayList<>();
		for (WeakIdentityReference<CalendarAdmission> reference : PENDING)
			if (reference.get() instanceof CalendarAdmission admission) result.addAll(admission.derived());
		return result;
	}

	List<WorkingCalendar> derived() {
		List<WorkingCalendar> result = new ArrayList<>();
		derived.removeIf(reference -> {
			WorkingCalendar calendar = reference.get();
			if (calendar != null) result.add(calendar);
			return calendar == null;
		});
		return result;
	}

	void addDerived(WorkingCalendar calendar) {
		derived.add(new WeakIdentityReference<>(calendar, null));
	}

	static List<CalendarAdmission> visible() {
		return DocumentAdmission.visible(CalendarAdmission.class);
	}

	static void recordUse(WorkingCalendar calendar, HasCalendar user) {
		CalendarAdmission admission = current();
		if (admission != null) admission.uses.add(new Use(calendar, user));
	}

	@Override
	public Runnable publish() {
		CalendarService service = CalendarService.getInstance();
		List<WorkingCalendar> addedBases = new ArrayList<>();
		List<WorkingCalendar> addedDerived = new ArrayList<>();
		for (WorkingCalendar calendar : bases) {
			int before = service.baseCalendars.size();
			service.add(calendar); // A name that is already open keeps its calendar.
			if (service.baseCalendars.size() > before) addedBases.add(calendar);
		}
		for (WorkingCalendar calendar : derived()) {
			if (service.hasDerivedCalendar(calendar)) continue;
			service.addDerivedCalendar(calendar);
			addedDerived.add(calendar);
		}
		setPending(false);
		return () -> {
			setPending(true);
			service.baseCalendars.removeIf(calendar -> addedBases.stream().anyMatch(added -> added == calendar));
			addedDerived.forEach(service::removeDerivedCalendar);
		};
	}

	private void setPending(boolean pending) {
		WeakIdentityReference<CalendarAdmission> reference = new WeakIdentityReference<>(this, null);
		if (pending) PENDING.add(reference);
		else PENDING.remove(reference);
	}

	@Override
	public void discard() {
		setPending(false);
		for (Use use : uses) use.calendar().removeObjectUsing(use.user());
	}
}

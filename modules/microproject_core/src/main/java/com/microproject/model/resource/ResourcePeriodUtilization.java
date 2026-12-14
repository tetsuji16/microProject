/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.resource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.availability.DatedResourceCapacity;
import com.microproject.model.calendar.WorkCalendar;

/** Read-only resource-row snapshot. Periods are half-open in the native schedule clock. */
public final class ResourcePeriodUtilization {
	public enum State { IDLE, UNDER, AT, OVER, CLOSED, BOOKED_CLOSED, UNKNOWN }
	public record Usage(long workMillis, long capacityMillis, State state) {}
	private final WorkCalendar calendar;
	private final DatedResourceCapacity capacity;
	private final List<Assignment> assignments = new ArrayList<>();

	public ResourcePeriodUtilization(Resource resource) {
		calendar = resource.getEffectiveWorkCalendar();
		capacity = new DatedResourceCapacity(resource);
		Set<Assignment> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Object value : resource.getAssignments()) {
			if (value instanceof Assignment a && seen.add(a) && !a.getTask().isInactiveTask() && !a.getTask().isSummary())
				assignments.add(a);
		}
		assignments.sort(Comparator.comparingLong(Assignment::getStart));
	}

	public Usage period(long start, long end) {
		if (start >= end) throw new IllegalArgumentException("Empty resource period");
		if (calendar == null) return new Usage(0, 0, State.UNKNOWN);
		long[] boundary = {start};
		double[] available = {0D};
		capacity.forEachChange(start, end, next -> {
			available[0] += workingCapacity(boundary[0], next);
			boundary[0] = next;
		});
		// Scheduled work is stored in milliseconds. Round only after integrating every dated span.
		long max = Math.round(available[0] + workingCapacity(boundary[0], end));
		long work = 0;
		for (Assignment a : assignments) {
			if (a.getStart() >= end) break;
			if (a.getEnd() <= start) continue;
			// A scalar imported total cannot be spread across arbitrary days or hours.
			if (a.getImportedAggregateWork() != null) return new Usage(0, max, State.UNKNOWN);
			work += a.work(start, end);
		}
		return new Usage(work, max, max == 0 ? (work > 0 ? State.BOOKED_CLOSED : State.CLOSED)
			: work == 0 ? State.IDLE : work < max ? State.UNDER : work == max ? State.AT : State.OVER);
	}

	private double workingCapacity(long from, long to) {
		return Math.max(0L, calendar.compare(to, from, false)) * capacity.unitsAt(from);
	}
}

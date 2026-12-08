/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.serialize;

import java.util.ArrayList;
import java.util.List;

import org.mpxj.AssignmentField;
import org.mpxj.ResourceAssignment;
import org.mpxj.TimephasedWork;

import com.microproject.exchange.mpx.converter.MpxDates;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.resource.EnterpriseResource;
import com.microproject.model.task.NormalTask;

/**
 * Writes the active periods of a flat, unstarted task-owned split as ordinary
 * MSPDI remaining-work rows. Leaving WorkContour flat retains the native
 * default assignment on import, while the rows carry the Task's gaps.
 */
final class MspdiSplitWorkProjection {
	private static final long MILLIS_PER_SECOND = 1000L;

	private MspdiSplitWorkProjection() { }

	private record Span(long start, long finish, long duration) { }

	static boolean apply(ResourceAssignment target, Assignment source) {
		if (!(source.getTask() instanceof NormalTask task) || !task.isNormal() || task.isWbsParent()
				|| task.isSubproject() || task.hasRealAssignments() || !source.isDefault()
				|| !Integer.valueOf(EnterpriseResource.UNASSIGNED_ID).equals(target.getResourceUniqueID())
				|| task.getTaskSplitIntervals().isEmpty() || task.isManuallyScheduled()
				|| source.getWorkContourTypeKind() != ContourTypes.Kind.FLAT || source.hasImportedTimephasedWork()
				|| source.getActualWork(null) != 0L || task.getActualStart() != 0L || task.getStop() != 0L
				|| task.getPercentComplete() != 0D || task.getPercentWorkComplete() != 0D)
			return false;
		long work = source.getWork(null);
		// The standalone writer still uses whole seconds for Task/Work. Do
		// not project a precise contour that would disagree with that scalar.
		if (work <= 0L || work % MILLIS_PER_SECOND != 0L
				|| work != source.getRemainingWork() || work != task.getWork(null))
			return false;
		var calendar = source.getEffectiveWorkCalendar();
		List<Span> spans = new ArrayList<>();
		task.consumeIntervals(interval -> {
			long start = calendar.adjustInsideCalendar(interval.getStart(), false);
			long finish = calendar.adjustInsideCalendar(interval.getEnd(), true);
			if (finish > start) {
				long duration = calendar.compare(finish, start, false);
				if (duration > 0L) spans.add(new Span(start, finish, duration));
			}
		});
		long duration = spans.stream().mapToLong(Span::duration).sum();
		if (spans.size() < 2 || duration != task.getDurationMillis()
				|| spans.getFirst().start() != task.getStart() || spans.getLast().finish() != task.getEnd())
			return false;
		List<TimephasedWork> remaining = new ArrayList<>();
		long cumulative = 0L;
		long allocated = 0L;
		for (Span span : spans) {
			cumulative += span.duration();
			long through = cumulative == duration ? work : Math.round(work * (cumulative / (double) duration));
			if (through <= allocated) return false; // Work of zero cannot encode an active bar.
			MPXConverter.appendDailyTimephasedWork(remaining, span.start(), span.finish(), through - allocated, calendar);
			allocated = through;
		}
		if (remaining.stream().anyMatch(row -> row.getTotalAmount().getDuration() * 3_600D < 1D
				|| row.getStart().getNano() != 0 || row.getFinish().getNano() != 0)) return false;
		// Mutate only the detached export DTO. Native MPO still uses its task
		// extension, and real or previously imported contours need no projection.
		target.setStart(MpxDates.fromModelWallTime(task.getStart()));
		target.setFinish(MpxDates.fromModelWallTime(task.getEnd()));
		target.set(AssignmentField.RAW_TIMEPHASED_REMAINING_REGULAR_WORK, List.copyOf(remaining));
		return true;
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.serialize;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.mpxj.AssignmentField;
import org.mpxj.ResourceAssignment;
import org.mpxj.TimephasedWork;

import com.microproject.exchange.mpx.converter.MpxDates;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.resource.EnterpriseResource;
import com.microproject.model.task.NormalTask;
import com.microproject.util.DateTime;

/**
 * Writes the active periods of a flat, unstarted task-owned split as ordinary
 * MSPDI remaining-work rows. Leaving WorkContour flat retains the native
 * assignment type on import, while the rows carry the Task's gaps.
 */
final class MspdiSplitWorkProjection {
	private static final long MILLIS_PER_SECOND = 1000L;

	private MspdiSplitWorkProjection() { }

	private record Span(long start, long finish, long duration) { }

	static void applyAll(Map<ResourceAssignment, Assignment> exported, Set<ResourceAssignment> projected) {
		Map<NormalTask, List<Map.Entry<ResourceAssignment, Assignment>>> groups = new IdentityHashMap<>();
		for (var entry : exported.entrySet()) {
			if (entry.getValue().getTask() instanceof NormalTask task && task.isNormal() && !task.isWbsParent()
					&& !task.isSubproject() && !task.isManuallyScheduled() && !task.getTaskSplitIntervals().isEmpty())
				groups.computeIfAbsent(task, ignored -> new ArrayList<>()).add(entry);
		}
		groups.forEach((task, group) -> {
			// Import reconstructs gaps from the union of assignments. Never project
			// one worker if another could still put work inside the same gap.
			if (group.size() != task.getAssignments().size()) return;
			Map<ResourceAssignment, List<TimephasedWork>> prepared = new IdentityHashMap<>();
			long total = 0L;
			for (var entry : group) {
				Assignment source = entry.getValue();
				ResourceAssignment target = entry.getKey();
				Integer uid = target.getResourceUniqueID();
				if (uid == null || source.isDefault() != (uid.intValue() == EnterpriseResource.UNASSIGNED_ID)
						|| source.isDefault() == task.hasRealAssignments()) return;
				if (!source.isDefault() && !alignedWorker(task, source)) return;
				var rows = rows(task, source);
				if (rows.isEmpty()) return;
				prepared.put(target, rows);
				total += source.getWork(null);
			}
			if (total != task.getWork(null)) return;
			prepared.forEach((target, rows) -> {
				target.setStart(MpxDates.fromModelWallTime(task.getStart()));
				target.setFinish(MpxDates.fromModelWallTime(task.getEnd()));
				target.set(AssignmentField.RAW_TIMEPHASED_REMAINING_REGULAR_WORK, rows);
				projected.add(target);
			});
		});
	}

	private static boolean alignedWorker(NormalTask task, Assignment source) {
		return task.getLevelingTaskSplitIntervals().isEmpty() && source.isLabor() && source.getUnits() == 1D
			&& source.getDelay() == 0L && source.getLevelingDelay() == 0L && source.getLevelingSplitState() == null
			&& !source.hasOvertimeWork() && !source.hasHistoricalFlatWork() && source.getImportedAggregateWork() == null
			&& source.getStart() == task.getStart() && source.getDurationMillis() == task.getDurationMillis()
			&& source.getWork(null) == task.getDurationMillis()
			&& sameWorkingHours(task, source);
	}

	private static boolean sameWorkingHours(NormalTask task, Assignment source) {
		// Equal total hours are not sufficient: a worker's day off could be
		// balanced by extra hours later, moving work to another date.
		var plan = task.getEffectiveWorkCalendar().getConcreteInstance();
		var worker = source.getEffectiveWorkCalendar().getConcreteInstance();
		var project = task.getProject().getEffectiveWorkCalendar().getConcreteInstance();
		if (plan == worker && plan == project) return true;
		for (long day = DateTime.dayFloor(task.getStart()); day < task.getEnd(); day = DateTime.nextDay(day)) {
			var planned = plan.getWorkDay(day);
			if (!planned.hasSameWorkHours(worker.getWorkDay(day)) || !planned.hasSameWorkHours(project.getWorkDay(day)))
				return false;
		}
		return true;
	}

	private static List<TimephasedWork> rows(NormalTask task, Assignment source) {
		if (source.getWorkContourTypeKind() != ContourTypes.Kind.FLAT || source.hasImportedTimephasedWork()
				|| source.getActualWork(null) != 0L || task.getActualStart() != 0L || task.getStop() != 0L
				|| task.getPercentComplete() != 0D || task.getPercentWorkComplete() != 0D)
			return List.of();
		long work = source.getWork(null);
		// The standalone writer still uses whole seconds for Task/Work. Do
		// not project a precise contour that would disagree with that scalar.
		if (work <= 0L || work % MILLIS_PER_SECOND != 0L
				|| work != source.getRemainingWork())
			return List.of();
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
			return List.of();
		List<TimephasedWork> remaining = new ArrayList<>();
		long cumulative = 0L;
		long allocated = 0L;
		for (Span span : spans) {
			cumulative += span.duration();
			long through = cumulative == duration ? work : Math.round(work * (cumulative / (double) duration));
			if (through <= allocated) return List.of(); // Work of zero cannot encode an active bar.
			MPXConverter.appendDailyTimephasedWork(remaining, span.start(), span.finish(), through - allocated, calendar);
			allocated = through;
		}
		if (remaining.stream().anyMatch(row -> row.getTotalAmount().getDuration() * 3_600D < 1D
				|| row.getStart().getNano() != 0 || row.getFinish().getNano() != 0)) return List.of();
		return List.copyOf(remaining);
	}
}

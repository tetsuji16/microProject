/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.mpxj.AssignmentField;
import org.mpxj.Duration;
import org.mpxj.ResourceAssignment;
import org.mpxj.TimeUnit;
import org.mpxj.TimephasedWork;

import com.microproject.exchange.mpx.converter.MpxDates;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.NormalTask;

/** Translate manual and leveling gaps into working-time blocks for unstarted, flat assignments. */
final class Mpp14Splits {
	private Mpp14Splits() {}

	static boolean apply(Assignment source, ResourceAssignment target) throws IOException {
		if (!(source.getTask() instanceof NormalTask task) || task.getTaskSplitIntervals().isEmpty()) return false;
		if (source.getActualWork(null) != 0 || source.hasImportedTimephasedWork()
				|| source.getWorkContourTypeKind() != com.microproject.model.assignment.contour.ContourTypes.Kind.FLAT)
			throw new IOException("Cannot redistribute non-flat or started work across edited splits on task " + task.getUniqueId());
		var start = target.getStart();
		var finish = target.getTask().getFinish();
		var calendar = target.getEffectiveCalendar();
		if (start == null || finish == null || calendar == null || target.getRemainingWork() == null)
			throw new IOException("Missing dates, calendar or remaining work on split task " + task.getUniqueId());
		var periods = new ArrayList<TimephasedWork>();
		var cursor = start;
		for (var gap : task.getTaskSplitIntervals()) {
			var from = MpxDates.fromModelWallTime(Math.addExact(task.getStart(), gap.startOffset()));
			var to = MpxDates.fromModelWallTime(Math.addExact(task.getStart(), gap.endOffset()));
			if (!to.isAfter(cursor) || !from.isBefore(finish)) continue;
			if (from.isAfter(cursor)) add(target, periods, cursor, from);
			cursor = to;
		}
		if (cursor.isBefore(finish)) add(target, periods, cursor, finish);
		double minutes = periods.stream().mapToDouble(p -> p.getTotalAmount().getDuration()).sum();
		double work = target.getRemainingWork().convertUnits(TimeUnit.MINUTES, target.getParentFile().getProjectProperties()).getDuration();
		if (!(minutes > 0) || !(work > 0)) throw new IOException("No working interval on split task " + task.getUniqueId());
		for (var period : periods) {
			period.setTotalAmount(Duration.getInstance(work * period.getTotalAmount().getDuration() / minutes, TimeUnit.MINUTES));
		}
		target.setFinish(finish);
		target.setResume(start);
		target.set(AssignmentField.RAW_TIMEPHASED_REMAINING_REGULAR_WORK, periods);
		return true;
	}

	private static void add(ResourceAssignment target, List<TimephasedWork> periods, LocalDateTime start, LocalDateTime finish) {
		var duration = target.getEffectiveCalendar().getWork(start, finish, TimeUnit.MINUTES);
		if (duration.getDuration() <= 0) return;
		var period = new TimephasedWork();
		period.setStart(start);
		period.setFinish(finish);
		period.setTotalAmount(duration);
		periods.add(period);
	}
}

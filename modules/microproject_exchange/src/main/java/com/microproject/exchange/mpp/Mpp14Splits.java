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
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.task.NormalTask;

/** Translate task gaps into working-time blocks, retaining completed work and contour weights. */
final class Mpp14Splits {
	private Mpp14Splits() {}

	static boolean apply(Assignment source, ResourceAssignment target) throws IOException {
		if (!(source.getTask() instanceof NormalTask task) || task.getTaskSplitIntervals().isEmpty()) return false;
		var start = target.getStart();
		var finish = target.getTask().getFinish();
		var calendar = target.getEffectiveCalendar();
		if (start == null || finish == null || calendar == null || target.getRemainingWork() == null)
			throw new IOException("Missing dates, calendar or remaining work on split task " + task.getUniqueId());
		long actual = source.getActualWork(null);
		var resume = actual > 0 ? MpxDates.fromModelWallTime(source.getStop()) : start;
		if (resume == null || resume.isBefore(start) || resume.isAfter(finish))
			throw new IOException("Invalid resume on split task " + task.getUniqueId());
		var original = List.copyOf(target.getRawTimephasedRemainingRegularWork());
		boolean shaped = source.hasImportedTimephasedWork()
			|| source.getWorkContourTypeKind() != ContourTypes.Kind.FLAT;
		if (shaped && original.isEmpty())
			throw new IOException("Missing contour intervals on split task " + task.getUniqueId());
		var periods = new ArrayList<TimephasedWork>();
		var cursor = resume;
		for (var gap : task.getTaskSplitIntervals()) {
			var from = MpxDates.fromModelWallTime(Math.addExact(task.getStart(), gap.startOffset()));
			var to = MpxDates.fromModelWallTime(Math.addExact(task.getStart(), gap.endOffset()));
			if (!to.isAfter(cursor) || !from.isBefore(finish)) continue;
			if (from.isAfter(cursor)) add(target, periods, cursor, from);
			cursor = to;
		}
		if (cursor.isBefore(finish)) add(target, periods, cursor, finish);
		if (shaped) periods = reshape(target, periods, original);
		double weight = periods.stream().mapToDouble(p -> p.getTotalAmount().getDuration()).sum();
		double work = target.getRemainingWork().convertUnits(TimeUnit.MINUTES, target.getParentFile().getProjectProperties()).getDuration();
		if (!Double.isFinite(weight) || !Double.isFinite(work) || weight <= 0 || work < 0)
			throw new IOException("No working interval on split task " + task.getUniqueId());
		for (var period : periods)
			period.setTotalAmount(Duration.getInstance(work * period.getTotalAmount().getDuration() / weight, TimeUnit.MINUTES));
		if (actual > 0 && target.getRawTimephasedActualRegularWork().isEmpty()) {
			var actualPeriods = new ArrayList<TimephasedWork>();
			add(target, actualPeriods, start, resume);
			if (actualPeriods.isEmpty()) throw new IOException("Missing actual work interval on split task " + task.getUniqueId());
			actualPeriods.getFirst().setTotalAmount(Duration.getInstance(actual / 60000d, TimeUnit.MINUTES));
			target.set(AssignmentField.RAW_TIMEPHASED_ACTUAL_REGULAR_WORK, actualPeriods);
		}
		target.setFinish(finish);
		target.setResume(resume);
		target.set(AssignmentField.RAW_TIMEPHASED_REMAINING_REGULAR_WORK, periods);
		return true;
	}

	// Map the original contour onto working time, excluding the new gaps.
	private static ArrayList<TimephasedWork> reshape(ResourceAssignment target, List<TimephasedWork> windows,
			List<TimephasedWork> original) throws IOException {
		var calendar = target.getEffectiveCalendar();
		var result = new ArrayList<TimephasedWork>();
		double available = windows.stream().mapToDouble(w -> w.getTotalAmount().getDuration()).sum();
		var blocks = original.stream().filter(p -> p.getTotalAmount() != null && p.getTotalAmount().getDuration() > 0).toList();
		double span = blocks.stream().mapToDouble(p -> calendar.getWork(p.getStart(), p.getFinish(), TimeUnit.MINUTES).getDuration()).sum();
		if (!(span > 0 && available > 0)) throw new IOException("Empty split contour");
		int index = 0;
		double used = 0;
		for (var item : blocks) {
			double length = calendar.getWork(item.getStart(), item.getFinish(), TimeUnit.MINUTES).getDuration() * available / span;
			if (!(length > 0)) throw new IOException("Invalid split contour interval");
			double amount = item.getTotalAmount().convertUnits(TimeUnit.MINUTES, target.getParentFile().getProjectProperties()).getDuration();
			double left = length;
			while (left > 1e-6) {
				if (index >= windows.size()) throw new IOException("Split contour exceeds remaining schedule");
				var window = windows.get(index);
				double capacity = window.getTotalAmount().getDuration();
				double take = Math.min(left, capacity - used);
				var part = new TimephasedWork();
				part.setStart(used == 0 ? window.getStart() : calendar.getNextWorkStart(
					calendar.getDate(window.getStart(), Duration.getInstance(used, TimeUnit.MINUTES))));
				used += take;
				boolean full = capacity - used < 1e-6;
				part.setFinish(full ? window.getFinish() : calendar.getDate(window.getStart(), Duration.getInstance(used, TimeUnit.MINUTES)));
				part.setTotalAmount(Duration.getInstance(amount * take / length, TimeUnit.MINUTES));
				result.add(part);
				left -= take;
				if (full) {
					used = 0;
					index++;
				}
			}
		}
		return result;
	}

	private static void add(ResourceAssignment target, List<TimephasedWork> periods, LocalDateTime start,
			LocalDateTime finish) {
		var duration = target.getEffectiveCalendar().getWork(start, finish, TimeUnit.MINUTES);
		if (duration.getDuration() <= 0) return;
		var period = new TimephasedWork();
		period.setStart(start);
		period.setFinish(finish);
		period.setTotalAmount(duration);
		periods.add(period);
	}
}

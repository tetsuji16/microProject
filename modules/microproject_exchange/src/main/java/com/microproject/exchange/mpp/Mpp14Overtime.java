/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;

import org.mpxj.AssignmentField;
import org.mpxj.Duration;
import org.mpxj.ResourceAssignment;
import org.mpxj.TimeUnit;
import org.mpxj.TimephasedWork;

import com.microproject.exchange.mpx.converter.MpxDates;
import com.microproject.model.assignment.Assignment;

/** Actual overtime has its own records. Remaining overtime follows the remaining regular profile. */
record Mpp14Overtime(Duration total, Duration actual, Duration remaining, Duration work, Duration actualWork,
		Duration remainingWork, Number actualCost, Number remainingCost, List<TimephasedWork> intervals) {
	static Mpp14Overtime capture(ResourceAssignment source) {
		if (source.getOvertimeWork() == null || source.getOvertimeWork().getDuration() == 0) return null;
		return new Mpp14Overtime(source.getOvertimeWork(), source.getActualOvertimeWork(), source.getRemainingOvertimeWork(),
			source.getWork(), source.getActualWork(), source.getRemainingWork(), source.getActualOvertimeCost(),
			source.getRemainingOvertimeCost(), source.getRawTimephasedActualOvertimeWork().stream().map(TimephasedWork::new).toList());
	}

	void restore(ResourceAssignment target) {
		target.setWork(work);
		target.setActualWork(actualWork);
		target.setRemainingWork(remainingWork);
		target.setOvertimeWork(total);
		target.setActualOvertimeWork(actual);
		target.setRemainingOvertimeWork(remaining);
		target.setActualOvertimeCost(actualCost);
		target.setRemainingOvertimeCost(remainingCost);
		target.set(AssignmentField.RAW_TIMEPHASED_ACTUAL_OVERTIME_WORK, intervals);
	}

	void restoreAfterSplit(ResourceAssignment target) throws IOException {
		restore(target);
		double regular = amount(remainingWork, target) - amount(remaining, target);
		if (regular < 0) throw new IOException("Negative remaining regular work");
		target.set(AssignmentField.RAW_TIMEPHASED_REMAINING_REGULAR_WORK, distribute(
			target.getRawTimephasedRemainingRegularWork(), target.getResume(), target.getFinish(), Math.round(regular * 60000), target));
	}

	static void fromModel(Assignment source, ResourceAssignment target) throws IOException {
		long total = source.getWork(null);
		long overtime = source.getDetail().getOvertimeWork();
		long actual = source.getActualWork(null);
		if (total <= 0 || overtime < 0 || overtime > total || actual < 0 || actual > total)
			throw new IOException("Invalid assignment overtime totals");
		long completed = Math.round((double) actual * overtime / total);
		target.setOvertimeWork(minutes(overtime));
		target.setActualOvertimeWork(minutes(completed));
		target.setRemainingOvertimeWork(minutes(overtime - completed));
		target.setRegularWork(minutes(total - overtime));
		var resume = target.getResume();
		if (resume == null) resume = actual == 0 ? target.getStart() : MpxDates.fromModelWallTime(source.getStop());
		target.setResume(resume);
		if (actual > 0) {
			var regular = distribute(target.getRawTimephasedActualRegularWork(), target.getStart(), resume, actual - completed, target);
			target.set(AssignmentField.RAW_TIMEPHASED_ACTUAL_REGULAR_WORK, regular);
			target.set(AssignmentField.RAW_TIMEPHASED_ACTUAL_OVERTIME_WORK,
				distribute(regular, target.getStart(), resume, completed, target));
		}
		target.set(AssignmentField.RAW_TIMEPHASED_REMAINING_REGULAR_WORK, distribute(
			target.getRawTimephasedRemainingRegularWork(), resume, target.getFinish(), total - actual - overtime + completed, target));
	}

	private static Duration minutes(long millis) {
		return Duration.getInstance(millis / 60000d, TimeUnit.MINUTES);
	}

	private static List<TimephasedWork> distribute(List<TimephasedWork> periods, LocalDateTime start,
			LocalDateTime finish, long millis, ResourceAssignment target) throws IOException {
		if (millis == 0) return List.of();
		if (periods.isEmpty()) {
			if (start == null || finish == null || !start.isBefore(finish)) throw new IOException("Missing overtime period");
			var item = new TimephasedWork();
			item.setStart(start);
			item.setFinish(finish);
			item.setTotalAmount(minutes(millis));
			setRate(item, target);
			return List.of(item);
		}
		double sum = periods.stream().mapToDouble(item -> amount(item.getTotalAmount(), target)).sum();
		if (!(sum > 0)) throw new IOException("Missing overtime work weights");
		var result = new java.util.ArrayList<TimephasedWork>();
		for (var item : periods) {
			var copy = new TimephasedWork(item);
			copy.setTotalAmount(Duration.getInstance(amount(item.getTotalAmount(), target) * millis / 60000d / sum, TimeUnit.MINUTES));
			setRate(copy, target);
			result.add(copy);
		}
		return result;
	}

	private static void setRate(TimephasedWork item, ResourceAssignment target) throws IOException {
		double hours = target.getEffectiveCalendar().getWork(item.getStart(), item.getFinish(), TimeUnit.HOURS).getDuration();
		if (!(hours > 0)) throw new IOException("Overtime interval has no working time");
		item.setAmountPerHour(Duration.getInstance(amount(item.getTotalAmount(), target) / hours, TimeUnit.MINUTES));
	}

	private static double amount(Duration value, ResourceAssignment source) {
		return value == null ? 0 : value.convertUnits(TimeUnit.MINUTES, source.getParentFile().getProjectProperties()).getDuration();
	}

	static void verify(ResourceAssignment source, ResourceAssignment saved) throws IOException {
		if (Math.abs(amount(source.getOvertimeWork(), source) - amount(saved.getOvertimeWork(), saved)) > 0.001
			|| Math.abs(amount(source.getActualOvertimeWork(), source) - amount(saved.getActualOvertimeWork(), saved)) > 0.001
			|| Math.abs(amount(source.getRemainingOvertimeWork(), source) - amount(saved.getRemainingOvertimeWork(), saved)) > 0.001)
			throw new IOException("Overtime changed for assignment " + source.getUniqueID());
	}
}

/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.model.assignment;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.microproject.i18n.Messages;
import com.microproject.model.calendar.InvalidCalendarIntersectionException;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.Resource;
import com.microproject.model.task.NormalTask;
import com.microproject.util.DateTime;

/** Prepared flat, calendar-compatible allocations for the ordinary Assign Resources command. */
record OrdinaryAssignmentReplacement(Assignment source, List<Allocation> allocations, long actualWork,
		long actualStart, long stop, double actualCost, double sourceUnits, long taskStart, long taskFinish,
		long taskDuration, int schedulingType, boolean effortDriven, boolean ignoreResourceCalendar,
		List<Peer> peers) {
	private static final long SECOND = 1000L;
	// Existing MSPDI (including embedded native MPO) stores an assignment Delay
	// in tenths of a minute. Work, start and finish are written at second precision.
	private static final long NATIVE_DELAY_TICK = 6000L;
	private static final long MAX_CALENDAR_DAYS_TO_COMPARE = 36_600L;

	record Allocation(Resource resource, long start, long finish, long duration, long work, double units) {
		void apply(Assignment assignment) {
			assignment.applyOrdinaryReplacementAllocation(start, duration, units);
		}

		void verify(Assignment assignment) {
			if (assignment == null || assignment.getStart() != start || assignment.getEnd() != finish
					|| assignment.getRemainingWork() != work || assignment.getWork(null) != work
					|| assignment.getActualWork(null) != 0L || assignment.getActualCost(null) != 0D
					|| assignment.getDelay() % NATIVE_DELAY_TICK != 0L
					|| Double.compare(assignment.getUnits(), units) != 0)
				throw cannotPreserve();
		}
	}

	record Peer(Assignment assignment, Object detail, long work, long actual, long remaining,
			long start, long finish, long stop, double units, double actualCost) {
		static Peer capture(Assignment assignment) {
			return new Peer(assignment, assignment.backupDetail(), assignment.getWork(null), assignment.getActualWork(null),
				assignment.getRemainingWork(), assignment.getStart(), assignment.getEnd(), assignment.getStop(),
				assignment.getUnits(), assignment.getActualCost(null));
		}

		void verify(NormalTask task) {
			if (task.findAssignment(assignment.getResource()) != assignment || assignment.getWork(null) != work
					|| assignment.getActualWork(null) != actual || assignment.getRemainingWork() != remaining
					|| assignment.getStart() != start || assignment.getEnd() != finish || assignment.getStop() != stop
					|| Double.compare(assignment.getUnits(), units) != 0
					|| Double.compare(assignment.getActualCost(null), actualCost) != 0)
				throw cannotPreserve();
		}
	}

	static OrdinaryAssignmentReplacement prepare(Assignment source, List<Resource> targets) {
		NormalTask task = (NormalTask) source.getTask();
		long actual = source.getActualWork(null);
		long remaining = source.getRemainingWork();
		boolean history = actual != 0L || source.getActualCost(null) != 0D || source.getActualStart() != 0L
			|| source.getActualFinish() != 0L || source.getStop() != 0L
			|| source.hasOrdinaryReplacementTimesheetHistory();
		if (targets.isEmpty() || (actual > 0L && remaining == 0L)) return null;
		double units = source.getUnits();
		long start = history ? Math.max(source.getStop(), source.getResume()) : source.getStart();
		long finish = source.getEnd();
		if (!source.isFlatOrdinaryReplacementSource() || remaining < 0L || actual < 0L
				|| !Double.isFinite(units) || units < 0D || units != Math.round(units * 10_000D) / 10_000D
				|| start <= 0L || finish < start || start % SECOND != 0L || finish % SECOND != 0L
				|| (history && (actual == 0L || !source.supportsRecordedCostHandover()
					|| source.getActualStart() % SECOND != 0L || source.getStop() % SECOND != 0L
					|| source.getDelay() % NATIVE_DELAY_TICK != 0L
					|| nativeWork(source.getActualDuration(), units) != actual)))
			throw cannotPreserve();

		WorkCalendar calendar = source.getEffectiveWorkCalendar();
		long duration = calendar.compare(finish, start, false);
		if (duration < 0L || duration % SECOND != 0L || nativeWork(duration, units) != remaining
				|| (remaining == 0L && targets.size() > 1))
			throw cannotPreserve();

		List<Allocation> allocations = new ArrayList<>(targets.size());
		long work = 0L;
		long offset = 0L;
		long anchor = task.startsBeforeProject() ? task.getStart()
			: Math.max(task.getStart(), task.getCurrentSchedule().getDependencyDate());
		for (int index = 0; index < targets.size(); index++) {
			Resource target = targets.get(index);
			if (!target.isLabor()) throw cannotPreserve();
			long nextOffset = splitOffset(offset, duration, index, targets.size());
			long segmentDuration = nextOffset - offset;
			long segmentWork = nativeWork(segmentDuration, units);
			// The last instant of the previous working interval (e.g. noon) is
			// not the start of the next. Add from the original start so the calendar
			// chooses the later boundary without consuming a millisecond of Work.
			long segmentStart = index == 0 ? start : calendar.add(start, offset, false);
			long segmentFinish = segmentDuration == 0L ? segmentStart : calendar.add(segmentStart, segmentDuration, true);
			long offsetFromTask = calendar.compare(segmentStart, anchor, false);
			if ((remaining > 0L && segmentWork <= 0L)
					|| offsetFromTask < 0L || offsetFromTask % NATIVE_DELAY_TICK != 0L
					|| !sameWorkingDays(calendar, destinationCalendar(task, target.getEffectiveWorkCalendar()), task.getStart(), segmentFinish))
				throw cannotPreserve();
			allocations.add(new Allocation(target, segmentStart, segmentFinish, segmentDuration, segmentWork, units));
			work = Math.addExact(work, segmentWork);
			offset = nextOffset;
		}
		if (work != remaining || allocations.getLast().finish() != finish) throw cannotPreserve();

		List<Peer> peers = new ArrayList<>();
		for (Object value : task.getAssignments()) {
			Assignment assignment = (Assignment) value;
			if (assignment != source) peers.add(Peer.capture(assignment));
		}
		return new OrdinaryAssignmentReplacement(source, List.copyOf(allocations), actual, source.getActualStart(),
			source.getStop(), source.getActualCost(null), units, task.getStart(), task.getEnd(), task.getDurationMillis(),
			task.getSchedulingType(), task.isEffortDriven(), task.isIgnoreResourceCalendar(), List.copyOf(peers));
	}

	/** Balances whole windows in selection order, using only start offsets the native format can store. */
	private static long splitOffset(long previous, long duration, int index, int count) {
		if (index == count - 1) return duration;
		long earliest = previous + NATIVE_DELAY_TICK;
		long otherStarts = (long) (count - index - 2) * NATIVE_DELAY_TICK;
		long latest = Math.floorDiv(duration - SECOND - otherStarts, NATIVE_DELAY_TICK) * NATIVE_DELAY_TICK;
		if (latest < earliest) throw cannotPreserve();
		long ideal = Math.round((double) duration * (index + 1) / count / NATIVE_DELAY_TICK) * NATIVE_DELAY_TICK;
		return Math.max(earliest, Math.min(ideal, latest));
	}

	private static long nativeWork(long duration, double units) {
		if (duration == 0L) return 0L;
		if (units <= 0D) throw cannotPreserve();
		long work = (long) (duration * units);
		if (work % SECOND != 0L || (long) (work / units) != duration) throw cannotPreserve();
		return work;
	}

	/** Read-only destination check: never choose to ignore a resource calendar on the user's behalf. */
	static WorkCalendar destinationCalendar(NormalTask task, WorkCalendar resourceCalendar) {
		if (task.isIgnoreResourceCalendar() || resourceCalendar == null) return task.getEffectiveWorkCalendar();
		if (task.getWorkCalendar() == null) return resourceCalendar;
		if (task.getEffectiveWorkCalendar() instanceof WorkingCalendar taskCalendar
				&& resourceCalendar instanceof WorkingCalendar resourceWorkingCalendar) {
			try {
				return taskCalendar.intersectWith(resourceWorkingCalendar);
			} catch (InvalidCalendarIntersectionException unsupported) {
				throw cannotPreserve();
			}
		}
		throw cannotPreserve();
	}

	private static boolean sameWorkingDays(WorkCalendar source, WorkCalendar target, long start, long finish) {
		if (source == target) return true;
		long first = DateTime.dayFloor(start);
		long last = DateTime.dayFloor(finish);
		if (last - first > MAX_CALENDAR_DAYS_TO_COMPARE * WorkCalendar.MILLIS_IN_DAY) return false;
		var left = source.getConcreteInstance();
		var right = target.getConcreteInstance();
		for (long day = first; day <= last; day += WorkCalendar.MILLIS_IN_DAY) {
			if (!Objects.equals(left.getWorkDay(day).getWorkingHours(), right.getWorkDay(day).getWorkingHours()))
				return false;
		}
		return true;
	}

	NormalTask task() { return (NormalTask) source.getTask(); }

	void verify() {
		var task = task();
		if (task.getStart() != taskStart || task.getEnd() != taskFinish || task.getDurationMillis() != taskDuration
				|| task.getSchedulingType() != schedulingType || task.isEffortDriven() != effortDriven
				|| task.isIgnoreResourceCalendar() != ignoreResourceCalendar)
			throw cannotPreserve();
		if (actualWork > 0L) {
			if (task.findAssignment(source.getResource()) != source || source.getActualWork(null) != actualWork
					|| source.getRemainingWork() != 0L || source.getActualStart() != actualStart || source.getStop() != stop
					|| Double.compare(source.getActualCost(null), actualCost) != 0
					|| Double.compare(source.getUnits(), sourceUnits) != 0)
				throw cannotPreserve();
		} else if (task.findAssignment(source.getResource()) != null) throw cannotPreserve();
		for (Peer peer : peers) peer.verify(task);
		for (Allocation allocation : allocations) allocation.verify(task.findAssignment(allocation.resource()));
	}

	static AssignmentService.ReplacementCannotPreserveException cannotPreserve() {
		return new AssignmentService.ReplacementCannotPreserveException(Messages.getString("Message.replaceCannotPreserveAllocation"));
	}
}

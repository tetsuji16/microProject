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
package com.microproject.model.assignment;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.contour.AbstractContour;
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.task.NormalTask;
import com.microproject.schedule.SchedulingType;

/**
 * The transient profile values an assignment read from MSPDI or MPO and keeps until the user edits it
 * (#2597, part of #1872): the assignment-only baseline scalars per baseline slot, and whether a running
 * schedule edit must keep the imported timephased work instead of dropping it. The class owns the rules
 * for how these values are restored, kept and dropped; {@link Assignment} only delegates.
 * The imported timephased profiles and aggregate totals stay in {@link AssignmentDetail}, so that
 * assignment snapshots carry them. Nothing here is serialized, so the POD wire shape does not change.
 */
final class AssignmentImportedProfile {
	private Map<Integer, Assignment.BaselineValues> baselineValues;
	private boolean preservingTimephasedWork;

	AssignmentImportedProfile copy() {
		AssignmentImportedProfile copy = new AssignmentImportedProfile();
		copy.baselineValues = baselineValues == null ? null : new HashMap<>(baselineValues);
		copy.preservingTimephasedWork = preservingTimephasedWork;
		return copy;
	}

	/** Keeps the baseline scalars read from a file for {@code slot}, replacing any earlier ones. */
	void putBaselineValues(int slot, Long start, Long finish, Long work) {
		if (baselineValues == null)
			baselineValues = new HashMap<>();
		baselineValues.put(Integer.valueOf(slot), new Assignment.BaselineValues(start, finish, work));
	}

	/** The baseline scalars read from a file for {@code slot}, or null when none are kept. */
	Assignment.BaselineValues baselineValues(int slot) {
		return baselineValues == null ? null : baselineValues.get(Integer.valueOf(slot));
	}

	/** Drops the baseline scalars of {@code slot}, as when a task snapshot replaces that baseline. */
	void dropBaselineValues(int slot) {
		if (baselineValues == null)
			return;
		baselineValues.remove(Integer.valueOf(slot));
		if (baselineValues.isEmpty())
			baselineValues = null;
	}

	/** True while no edit asked to keep them: a schedule edit then drops the imported timephased work. */
	boolean dropsTimephasedWorkOnEdit() {
		return !preservingTimephasedWork;
	}

	/** Runs {@code mutation} so that the schedule edits inside it keep the imported timephased work. */
	void preserveTimephasedWorkDuring(Runnable mutation) {
		boolean previous = preservingTimephasedWork;
		preservingTimephasedWork = true;
		try {
			mutation.run();
		} finally {
			preservingTimephasedWork = previous;
		}
	}

	void initializeBounds(Assignment assignment, long start, long finish) {
		if (Duration.millis(assignment.getWork(null)) != 0L || assignment.getActualWork(null) != 0L
				|| assignment.getRemainingWork(null) != 0L)
			throw new IllegalStateException("Imported assignment bounds must be initialized before work and progress");
		if (start != 0L && start != assignment.getTask().getStart())
			assignment.setStart(start);
		if (finish != 0L && assignment.getUnits() == 0.0D) {
			long effectiveStart = start == 0L ? assignment.getStart() : start;
			long duration = assignment.getEffectiveWorkCalendar().compare(finish, effectiveStart, false);
			if (duration < 0L)
				throw new IllegalArgumentException("Imported assignment finish precedes its start");
			assignment.detail.setDuration(duration);
		}
	}

	void initializeFixedMaterial(Assignment assignment, long start, long finish, double quantity) {
		if (assignment.getResource().getResourceTypeKind() != com.microproject.model.resource.ResourceType.Kind.MATERIAL
				|| !Double.isFinite(quantity) || quantity < 0D || assignment.getUnits() != 0D)
			throw new IllegalArgumentException("Invalid imported fixed-material assignment");
		assignment.initializeImportedBounds(start, finish);
		assignment.detail.setRateUnit(TimeUnit.NON_TEMPORAL);
		assignment.detail.setUnits(quantity);
	}

	static boolean canRepresentFixedMaterialDates(long start, long finish, long actualStart, long actualFinish, long stop) {
		if (start == 0L || finish == 0L || finish < start) return false;
		if (actualStart == 0L) return actualFinish == 0L && stop == 0L;
		if (actualStart != start) return false;
		// An explicitly entered actual start may have no completed duration. At 100%,
		// the finish is the assignment end, while the elapsed prefix stops at whole seconds.
		return actualFinish == 0L ? stop == 0L || stop > start && stop <= finish
			: actualFinish == finish && stop >= start && stop <= finish;
	}

	void restoreFixedMaterialBounds(Assignment assignment, long start, long finish, long actualStart,
			long actualFinish, long stop) {
		if (assignment.isLabor())
			throw new IllegalArgumentException("Invalid imported fixed-material dates");
		WorkCalendar calendar = assignment.getEffectiveWorkCalendar();
		if (assignment.getStart() != start) {
			assignment.detail.setDelay(0L);
			long offset = fixedMaterialScheduleDelta(calendar, start, assignment.getStart());
			if (offset < 0L) throw new IllegalArgumentException("Material assignment starts before its effective task date");
			assignment.detail.setDelay(offset);
		}
		if (assignment.getEnd() != finish) {
			long duration = Math.addExact(assignment.getDurationMillis(),
				fixedMaterialScheduleDelta(calendar, finish, assignment.getEnd()));
			if (duration < 0L) throw new IllegalArgumentException("Material assignment has a negative duration");
			assignment.detail.setDuration(duration);
		}
		if (actualStart == 0L) {
			if (assignment.getActualStart() != 0L) assignment.detail.setPercentComplete(0D);
		} else if (actualFinish != 0L) {
			assignment.detail.setPercentComplete(1D);
		} else if (stop == 0L) {
			if (assignment.getActualStart() == 0L || assignment.getStop() != 0L) {
				assignment.detail.setPercentComplete(0D);
				assignment.detail.setActualStart(actualStart);
			}
		} else if (assignment.getStop() != stop || assignment.getActualFinish() != 0L) {
			assignment.detail.setStop(stop);
		}
		// A leveling delay is rounded in the file, so the span can be off by less than the second the file's
		// dates are written in; the saved delay, restored afterwards, removes the difference.
		if (!withinASecond(assignment.getStart(), start) || !withinASecond(assignment.getEnd(), finish)
				|| !withinASecond(assignment.getActualStart(), actualStart)
				|| !withinASecond(assignment.getActualFinish(), actualFinish)
				|| actualStart != 0L && !withinASecond(assignment.getStop(), stop))
			throw new IllegalArgumentException("MPO material dates are inconsistent with the restored task calendar");
	}

	private static boolean withinASecond(long first, long second) {
		return Math.abs(first - second) < 1000L;
	}

	private static long fixedMaterialScheduleDelta(WorkCalendar calendar, long to, long from) {
		// Calendar.compare compares whole seconds. Calendar.add accepts millisecond spans.
		return calendar.compare(to, from, false) + Math.floorMod(to, 1000L) - Math.floorMod(from, 1000L);
	}

	void restoreAggregateWork(Assignment assignment, Assignment.ImportedAggregateWork aggregateWork) {
		if (!assignment.isLabor() || assignment.isBaselineAssignment() || assignment.hasImportedTimephasedWork())
			throw new IllegalStateException("Aggregate-only work requires a current labor assignment without work profiles");
		AssignmentDetail restored = assignment.cloneDetail();
		restored.importedAggregateWork = Objects.requireNonNull(aggregateWork, "aggregateWork");
		if (assignment.getProject() != null) assignment.getProject().markImportedAggregateWork();
		if (assignment.getResource() instanceof ResourceImpl resource && resource.getGlobalResource() != null)
			resource.getGlobalResource().markImportedAggregateWork();
		assignment.detail = restored;
	}

	void setTimephasedWork(Assignment assignment, AbstractContour actual, AbstractContour remaining) {
		if (assignment.recordedTotals() != null)
			throw new IllegalStateException("Aggregate-only work has no timephased profiles");
		assignment.detail.setImportedTimephasedWork(actual, remaining);
	}

	/**
	 * Keeps the span read from a file when it already accounts for the imported Work, resizing it only
	 * from the rate or the saved bounds. Returns false when the Work must be applied as a schedule edit.
	 */
	boolean fitStoredSpanToImportedWork(Assignment assignment, long workMillis, boolean customWorkContour) {
		// Explicit bounds, units and a standard contour may already reproduce the
		// stored Work. Resizing that span applies the contour a second time and,
		// after importing actuals, can also turn it into a personal profile.
		// A custom plan is provisionally flat until its intervals are installed.
		if (!customWorkContour && !assignment.isDefault()
				&& assignment.getTaskSchedulingType() == SchedulingType.Kind.FIXED_WORK.code()
				&& assignment.getUnits() > 0D && Double.isFinite(assignment.getUnits())
				&& assignment.isOrdinaryStandardWork()) {
			// MSPDI stores Work and the bounds in whole seconds. A fractional rate can leave the
			// rebuilt span a fraction of a second away from the stored Work; that span is the source.
			long current = assignment.getWork(null);
			if (current == workMillis || workMillis % 1000L == 0L && Math.abs(current - workMillis) < 1000L)
				return true;
			// Only flat allocations can be resized here from their rate alone.
			if (assignment.getWorkContourTypeKind() == ContourTypes.Kind.FLAT) {
				assignment.setPlannedWorkForResourceHandover(workMillis);
				return true;
			}
			if (workMillis % 1000L == 0L && restoreSecondRoundedStandardSpan(assignment, workMillis)) return true;
		}
		return false;
	}

	/**
	 * A shaped standard contour spreads Work over calendar buckets, so a span that MSPDI
	 * rounded to whole seconds can integrate to a visibly different Work. The saved span
	 * was within a second of the stored bounds: find that span again instead of
	 * reinterpreting Work as a duration. Leaves the bounds unchanged when none matches.
	 */
	private static boolean restoreSecondRoundedStandardSpan(Assignment assignment, long workMillis) {
		long remainingDuration = assignment.getDurationMillis() - assignment.getActualDuration();
		if (remainingDuration <= 0L) return false;
		for (long offset = 0L; offset <= 1000L; offset++) {
			for (long candidate : new long[] { remainingDuration - offset, remainingDuration + offset }) {
				if (candidate <= 0L || offset == 0L && candidate != remainingDuration - offset) continue;
				assignment.adjustRemainingDuration(candidate, false);
				if (Math.abs(assignment.getWork(null) - workMillis) < 1000L) return true;
			}
		}
		assignment.adjustRemainingDuration(remainingDuration, false);
		return false;
	}

	/**
	 * Restores the implicit actual prefix of an unassigned native flat assignment. Returns false and
	 * leaves the assignment unchanged when the saved dates and totals cannot be reproduced exactly.
	 */
	boolean restoreMpoFlatImplicitActualPrefix(Assignment assignment, long start, long finish, long stop,
			long work, long actualWork, double units) {
		if (!(assignment.getTask() instanceof NormalTask task)
				|| assignment.getResource() != ResourceImpl.getUnassignedInstance()
				|| !assignment.isLabor() || assignment.getWorkContourTypeKind() != ContourTypes.Kind.FLAT
				|| assignment.recordedTotals() != null || assignment.hasImportedTimephasedWork()
				|| assignment.getLevelingSplitState() != null || assignment.getDelay() != 0L
				|| assignment.getLevelingDelay() != 0L || assignment.detail.getOvertimeWork() != 0L
				|| assignment.getPercentComplete() != 0D || assignment.getActualWork(null) != 0L
				|| start <= 0L || start != assignment.getStart() || finish != assignment.getEnd()
				|| stop <= start || stop > finish || !Double.isFinite(units) || units <= 0D
				|| work <= 0L || actualWork <= 0L || actualWork > work)
			return false;

		long taskWork = task.getWork(null);
		AssignmentDetail before = assignment.detail;
		boolean restored = false;
		try {
			assignment.detail = assignment.cloneDetail();
			assignment.detail.setUnits(units);
			if (assignment.getWork(null) != work || assignment.getRemainingWork(null) != work
					|| assignment.work(start, stop) != actualWork)
				return false;
			restored = assignment.detail.restoreNativeFlatStop(stop)
				&& assignment.getWork(null) == work && assignment.getActualWork(null) == actualWork
				&& assignment.getRemainingWork(null) == work - actualWork && assignment.getActualStart() == start
				&& assignment.getStop() == stop && assignment.getEnd() == finish && task.getWork(null) == taskWork;
			return restored;
		} finally {
			if (!restored) assignment.detail = before;
		}
	}

	boolean restoreMpoFullRateDefaultWork(Assignment assignment, long work) {
		if (!assignment.isDefault() || !assignment.isLabor() || work <= 0L || assignment.getDurationMillis() != work
				|| assignment.getWorkContourTypeKind() != ContourTypes.Kind.FLAT || assignment.recordedTotals() != null
				|| assignment.hasImportedTimephasedWork()
				|| assignment.getLevelingSplitState() != null || assignment.getDelay() != 0L
				|| assignment.getLevelingDelay() != 0L
				|| assignment.getPercentComplete() != 0D || assignment.getStop() != 0L
				|| assignment.getActualStart() != 0L || assignment.getActualDuration() != 0L
				|| assignment.getActualWork(null) != 0L
				|| assignment.detail.getOvertimeWork() != 0L || !Double.isFinite(assignment.getUnits())
				|| assignment.getUnits() <= 0D)
			return false;

		AssignmentDetail before = assignment.detail;
		if (assignment.getUnits() != 1D) {
			assignment.detail = assignment.cloneDetail();
			assignment.detail.setUnits(1D);
		}
		if (assignment.getWork(null) == work && assignment.getRemainingWork(null) == work)
			return true;
		assignment.detail = before;
		return false;
	}

	/** Runs a schedule edit and then rescales the imported timephased work to the new totals. */
	void keepTimephasedWorkThroughEdit(Assignment assignment, Runnable edit) {
		AssignmentDetail imported = assignment.detail.hasImportedTimephasedWork() ? assignment.cloneDetail() : null;
		long importedActualWork = imported == null ? 0L : assignment.getActualWork(null);
		preserveTimephasedWorkDuring(edit);
		if (imported != null)
			rescaleTimephasedWork(assignment, imported, importedActualWork, assignment.getWork(null));
	}

	/**
	 * Applies a remaining-work edit. Unless the edit targets an interval, imported timephased work is
	 * kept and rescaled to the requested total rather than to the total the edit produced.
	 */
	void applyRemainingWork(Assignment assignment, long remainingWork, FieldContext fieldContext, Runnable edit) {
		if (assignment.detail.hasImportedTimephasedWork() && !FieldContext.hasInterval(fieldContext)) {
			AssignmentDetail imported = assignment.cloneDetail();
			long importedActualWork = assignment.getActualWork(null);
			long targetWork = Math.addExact(importedActualWork, Duration.millis(remainingWork));
			preserveTimephasedWorkDuring(edit);
			rescaleTimephasedWork(assignment, imported, importedActualWork, targetWork);
			return;
		}
		edit.run();
	}

	private static void rescaleTimephasedWork(Assignment assignment, AssignmentDetail imported, long actualWork,
			long totalWork) {
		if (totalWork < actualWork)
			throw new IllegalArgumentException("Schedule edit reduced total work below imported actual work");
		assignment.detail.restoreImportedTimephasedWorkScaledFrom(imported, actualWork, totalWork - actualWork,
			assignment.getDuration());
		assignment.detail.rebuildImportedTotalWorkContour(assignment.getDuration());
	}
}

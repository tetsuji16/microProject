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
package com.microproject.exchange.mpx.converter;

import java.util.Date;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

import org.mpxj.Duration;
import org.mpxj.AssignmentField;
import org.mpxj.TimephasedWork;
import com.microproject.core.time.TimeUtil;
import com.microproject.exchange.mpxj.MpxjApi;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.TimeDistributedConstants;
import com.microproject.model.assignment.contour.AbstractContour;
import com.microproject.model.assignment.contour.AbstractContourBucket;
import com.microproject.model.assignment.contour.PersonalContour;
import com.microproject.model.assignment.contour.PersonalContourBucket;
import com.microproject.model.costing.CostRateIndex;
import com.microproject.model.resource.EnterpriseResource;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.task.Task;
import com.microproject.model.task.NormalTask;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkingHours;
import com.microproject.model.task.TaskSplitInterval;
import com.microproject.util.DateTime;

/**
 * Converts an MPXJ ResourceAssignment into a microproject Assignment.
 * Only fields carried by the microproject Assignment model are mapped. Standard
 * contours and custom contours represented by complete timephased work buckets
 * are imported, together with scalar baseline values.
 * @author Laurent Chretienneau
 */
public class MpxAssignmentConverter {

	public void from(org.mpxj.ResourceAssignment mpxAssignment, Assignment assignment, MpxImportState state, Task task, int snapshotId) {
			Resource resource = resolveResource(mpxAssignment, state);
		if (resource == null) {
			throw new IllegalStateException("Unable to resolve resource for assignment " + mpxAssignment.getResourceUniqueID());
		}
		if (state.isNativeMpoSnapshot() && resource.getResourceTypeKind()
				== com.microproject.model.resource.ResourceType.Kind.MATERIAL) {
			fromFixedMaterial(mpxAssignment, assignment, task, resource, state);
			return;
		}
		if (snapshotId == 0 && mpxAssignment.getParentFile().getProjectProperties().getMppFileType() != null) {
			com.microproject.exchange.mpp.MppAssignmentFields.capture(task.getProject(), assignment, mpxAssignment);
		}
		if (resource.getResourceTypeKind() == com.microproject.model.resource.ResourceType.Kind.MATERIAL) {
			fromExternalMaterial(mpxAssignment, assignment, task, resource, state);
			return;
		}
		boolean customWorkContour = MpxjApi.hasCustomWorkContour(mpxAssignment);
		int workContourType = customWorkContour ? 0 : MpxjApi.workContourId(mpxAssignment);
		MpxImportState.RawMspdiAssignmentWork rawWork = customWorkContour || state.isNativeMpoSnapshot()
			? state.getRawMspdiAssignmentWork(mpxAssignment.getUniqueID() == null ? null
				: Long.valueOf(mpxAssignment.getUniqueID().longValue())) : null;
		boolean hasSourceRemainingWork = rawWork != null ? rawWork.remainingWork() != null
			: mpxAssignment.getCachedValue(AssignmentField.REMAINING_WORK) != null;
		long sourceWork = rawWork != null && rawWork.work() != null ? rawWork.work().longValue()
			: toLong(mpxAssignment.getWork(), state);
		long sourceActualWork = rawWork != null && rawWork.actualWork() != null ? rawWork.actualWork().longValue()
				: toLong(mpxAssignment.getActualWork(), state);
		long sourceRemainingWork = rawWork != null && rawWork.remainingWork() != null
				? rawWork.remainingWork().longValue() : hasSourceRemainingWork ? toLong(mpxAssignment.getRemainingWork(), state)
				: Math.max(0L, sourceWork - sourceActualWork);
		// The domain adds overtime to its regular contour. The totals of MPP and MSPDI already include it.
		long overtime = snapshotId == 0 ? toLong(mpxAssignment.getOvertimeWork(), state) : 0;
		long actualOvertime = overtime == 0 ? 0 : toLong(mpxAssignment.getActualOvertimeWork(), state);
		if (!overtimeFitsTotals(overtime, actualOvertime, sourceWork, sourceActualWork, sourceRemainingWork)) {
			// Contradictory overtime must not stop the file from opening: keep its total work.
			state.addIgnoredOvertime(task.getName() + " (" + resource.getName() + ")");
			overtime = 0;
		} else if (overtime != 0 && overtime >= sourceWork) {
			// The model spreads overtime over the regular work, so work that is all overtime stays regular work.
			state.addOvertimeNotKept(assignment);
			overtime = 0;
		}
		if (overtime != 0) {
			sourceWork -= overtime;
			sourceActualWork = Math.max(0L, sourceActualWork - actualOvertime);
			sourceRemainingWork = Math.max(0L, sourceRemainingWork - (overtime - actualOvertime));
		}
		// More actual work than work raises the work, as an edit does; setting it on the smaller work would
		// discard the progress (#3299). Timephased contours are checked against their own rows instead.
		if (!customWorkContour && sourceActualWork > sourceWork)
			sourceWork = Math.addExact(sourceActualWork, sourceRemainingWork);
		CustomWorkPlan customWorkPlan = customWorkContour
				? customWorkPlan(mpxAssignment, sourceWork, sourceActualWork, sourceRemainingWork, rawWork,
					overtime - actualOvertime, actualOvertime, assignment, state) : null;
		// The plan has checked that its actual and remaining rows add up to Work exactly.
		if (customWorkPlan != null) sourceRemainingWork = sourceWork - sourceActualWork;
		assignment.setTaskAndResource(task, resource);
		if (customWorkPlan != null) {
			SortedMap<Long, Boolean> days = actualWorkDays(customWorkPlan, assignment.getEffectiveWorkCalendar(),
				state.isNativeMpoSnapshot());
			if (!days.isEmpty()) {
				assignment.restoreActualWorkDays(days);
				// An MPO restores the saved calendars of its tasks later, so base the days on those.
				state.addPostScheduleValidation(() -> assignment.restoreActualWorkDays(days));
			}
		}
		boolean restoreNativeStandardActualPrefix = state.isNativeMpoSnapshot() && !customWorkContour
			&& workContourType != com.microproject.model.assignment.contour.ContourTypes.Kind.FLAT.code()
			&& workContourType != com.microproject.model.assignment.contour.ContourTypes.Kind.CONTOURED.code()
			&& task instanceof com.microproject.model.task.NormalTask normalTask
			&& normalTask.getSchedulingType() == com.microproject.schedule.SchedulingType.Kind.FIXED_WORK.code()
			&& sourceActualWork > 0L && sourceActualWork < sourceWork && sourceRemainingWork > 0L;
		assignment.setNotes(mpxAssignment.getNotes());
		// Import current schedule values here; scalar baseline slots are imported
		// separately by importBaselines after this current assignment is attached.
		long assignmentStart = rawWork != null && rawWork.start() != null ? rawWork.start().longValue()
			: toLong(mpxAssignment.getStart());
		Long assignmentFinish = rawWork != null && rawWork.finish() != null ? rawWork.finish()
			: mpxAssignment.getFinish() == null ? null : Long.valueOf(toLong(mpxAssignment.getFinish()));
		if (assignmentFinish == null && sourceWork == 0L && sourceActualWork == 0L && sourceRemainingWork == 0L
				&& assignment.getUnits() == 0.0D)
			assignmentFinish = Long.valueOf(task.getEnd());
		// AssignmentDetail stores a start as a delay relative to the task. During
		// import the task's schedule can still be uninitialised, so feeding the
		// identical task date through setStart turns it into an epoch-sized delay.
		assignment.initializeImportedBounds(assignmentStart,
			assignmentFinish == null ? 0L : assignmentFinish.longValue());
		// The units of a cost resource, a location or another resource have no time unit, as when it is assigned.
		if (!resource.isLabor() && !resource.isMaterial())
			assignment.setRateUnit(com.microproject.datatype.TimeUnit.NON_TEMPORAL);
		// MSPDI stores assignment units as a percentage (100 = 1.0 in the
		// microProject model). Initialize date bounds first: applying nonzero units
		// against an uninitialized assignment can derive work from the task span,
		// violating initializeImportedBounds' zero-work precondition. Units still
		// precede the explicit source work and progress values below.
		if (mpxAssignment.getUnits() != null)
			assignment.forceUnits(mpxAssignment.getUnits().doubleValue() / 100.0D);
		// Install the source profile before applying Work. A standard contour's
		// inverse maps the scalar to the assignment span; applying Work as flat
		// first would shrink the span and reinterpret ActualWork later.
		assignment.setWorkContourType(workContourType);
		assignment.setImportedWorkMillis(sourceWork, customWorkContour);
		// MSPDI assignment PercentWorkComplete is work-based, while the model's
		// PercentComplete is elapsed-duration based. ActualWork below determines
		// the completion stop under the imported contour.
		// These setters edit the schedule and completion state; an absent date
		// must not be imported as an actual finish at the Unix epoch.
		if (mpxAssignment.getActualStart() != null)
			assignment.setActualStart(toLong(mpxAssignment.getActualStart()));
		if (mpxAssignment.getActualFinish() != null)
			assignment.setActualFinish(toLong(mpxAssignment.getActualFinish()));
		// Capture before mutating actuals: MPXJ can derive/cache RemainingWork from
		// the assignment's current state when the source field is absent.
		// A complete custom timephased plan (all work actual) installs ActualWork
		// itself after the source bounds are restored. Applying it here first
		// completes the provisional flat assignment before its finish is widened
		// to the source finish, and widening a complete assignment adds remaining
		// work after the stop (a Project MPP9 split task at 100% doubled its work).
		boolean completeCustomWorkPlan = customWorkContour && customWorkPlan != null
			&& sourceRemainingWork == 0L && sourceActualWork > 0L;
		// Units are written with four decimals, so the span rebuilt for finished work can hold slightly less than
		// the actual work. Setting that actual work on the span would discard all of it (#3278).
		boolean completeStandardWork = !customWorkContour && sourceRemainingWork == 0L
			&& mpxAssignment.getActualFinish() != null && sourceActualWork > assignment.getWork(null);
		if (completeStandardWork) {
			assignment.setPercentComplete(1D);
			if (sourceActualWork - assignment.getWork(null)
					> 1_000L + (long) (assignment.getDurationMillis() * 0.00005D))
				state.addImportWarning("Actual work exceeds the finished span of assignment " + mpxAssignment.getUniqueID());
		} else if (!restoreNativeStandardActualPrefix && !completeCustomWorkPlan
				&& !(customWorkPlan != null && exceedsFlatSpan(assignment, customWorkPlan, sourceWork))) {
			assignment.setActualWork(sourceActualWork, null);
			assignment.setImportedRemainingWorkMillis(sourceRemainingWork, customWorkContour);
		}
		// Apply the source contour after progress setters, which may intentionally
			// convert a standard profile to a personal one. Do not call setWork again:
			// that setter represents a user scheduling edit and may convert an imported
			// standard contour into a personal profile when actuals are present.
			if (!customWorkContour || customWorkPlan == null) {
				assignment.setWorkContourType(workContourType);
			} else {
				// Timephased intervals are relative to the explicit source bounds. Restore
				// those bounds immediately before installing the imported profile; for
				// standard contours the scalar work/progress values determine the finish.
				if (assignmentStart != 0L)
					assignment.setStart(assignmentStart);
				if (assignmentFinish != null)
					assignment.setEnd(assignmentFinish.longValue());
				importCustomTimephasedWork(customWorkPlan, assignment, sourceWork, sourceActualWork,
					sourceRemainingWork, state);
				// The provisional flat pass rescales a fixed-duration rate to fit the work. The installed
				// intervals carry the work themselves, so the explicit source rate stands as written.
				if (mpxAssignment.getUnits() != null)
					assignment.forceUnits(mpxAssignment.getUnits().doubleValue() / 100.0D);
			}
		restoreScheduleDelays(mpxAssignment, assignment, state);
		// A file with a table that does not exist still opens, with table A.
		CostRateIndex.Kind costRateTable = CostRateIndex.Kind.fromCodeOrNull(mpxAssignment.getCostRateTableIndex());
		if (costRateTable != null && costRateTable != CostRateIndex.Kind.A)
			assignment.setCostRateIndex(costRateTable);
		if (restoreNativeStandardActualPrefix) {
			// On a standard shaped contour, setting RemainingWork after ActualWork
			// converts the prefix to a personal contour. Reinstalling the standard
			// contour then reinterprets Stop and changes the saved ActualWork. Work
			// already determines RemainingWork, so restore the prefix only after the
			// final contour and bounds are in place.
			if (rawWork != null && rawWork.stop() != null)
				assignment.setStop(rawWork.stop().longValue());
			else
				assignment.setActualWork(sourceActualWork, null);
		}
		if (overtime != 0) assignment.setOvertimeWork(overtime);
		// A cost resource has no work to give its assignment a span or to carry its progress, which its actual
		// cost follows. A native file has both in assignment-exact-values.json.
		if (!state.isNativeMpoSnapshot()
				&& resource.getResourceTypeKind() == com.microproject.model.resource.ResourceType.Kind.COST) {
			if (assignmentFinish != null) assignment.setEnd(assignmentFinish.longValue());
			if (mpxAssignment.getActualFinish() != null) assignment.setPercentComplete(1D);
			else if (mpxAssignment.getStop() != null) assignment.setStop(toLong(mpxAssignment.getStop()));
		}
		if (mpxAssignment.getUniqueID() != null)
			assignment.setUniqueId(mpxAssignment.getUniqueID().longValue());
	}

	/**
	 * Whether the timephased rows hold more work between their bounds than a flat allocation at these units
	 * can. A provisional flat pass would then stretch the assignment past its source finish (#3278).
	 */
	private static boolean exceedsFlatSpan(Assignment assignment, CustomWorkPlan plan, long sourceWork) {
		long span = assignment.getEffectiveWorkCalendar().compare(plan.finish(), plan.start(), false);
		return sourceWork > (long) (span * assignment.getUnits()) + 1_000L;
	}

	/** Initializes identity and bounds without fabricating a work distribution. */
	public void fromLegacyAggregate(org.mpxj.ResourceAssignment source, Assignment target,
			MpxImportState state, Task task) {
		Resource resource = resolveResource(source, state);
		if (resource == null) throw new IllegalStateException("Unresolved aggregate resource");
		target.setTaskAndResource(task, resource);
		target.setNotes(source.getNotes());
		target.initializeImportedBounds(toLong(source.getStart()), toLong(source.getFinish()));
		if (source.getUnits() != null) target.forceUnits(source.getUnits().doubleValue() / 100D);
		if (source.getUniqueID() != null) target.setUniqueId(source.getUniqueID().longValue());
	}
	private void fromFixedMaterial(org.mpxj.ResourceAssignment source, Assignment target,
			Task task, Resource resource, MpxImportState state) {
		var raw = state.getRawMpoMaterialAssignment(source.getUniqueID());
		if (raw == null
				|| source.getPercentageWorkComplete() != null && source.getPercentageWorkComplete().doubleValue() != 0D
				|| toLong(source.getActualWork(), state) != 0L || toLong(source.getOvertimeWork(), state) != 0L
				|| MpxjApi.hasCustomWorkContour(source))
			throw new IllegalArgumentException("Unsupported MPO material assignment schedule or quantity");
		double quantity = raw.quantity();
		// With a consumption per time, Units is the rate and Work the total it adds up to over the duration.
		org.mpxj.TimeUnit per = source.getVariableRateUnits();
		if (per == null && (!matchesFixedMaterialQuantity(source.getMaterial(), quantity)
				|| !matchesFixedMaterialQuantity(source.getRemainingMaterial(), quantity)))
			throw new IllegalArgumentException("MPO fixed material quantities disagree");
		long start = raw.start();
		long finish = raw.finish();
		long actualStart = raw.actualStart();
		long actualFinish = raw.actualFinish();
		long stop = raw.stop();
		if (!Assignment.canRepresentFixedMaterialDates(start, finish, actualStart, actualFinish, stop))
			throw new IllegalArgumentException("Unsupported MPO fixed material actual dates");
		target.setTaskAndResource(task, resource);
		target.setNotes(source.getNotes());
		target.initializeImportedFixedMaterial(start, finish, quantity);
		if (per != null) {
			int unit = MpxUtils.toProjectTimeUnit(per);
			target.forceUnits(quantity / com.microproject.datatype.Duration.timeUnitFactor(unit, task.getProject().getDurationDefaults()));
			target.setRateUnit(unit);
		}
		target.setWorkContourType(MpxjApi.workContourId(source));
		target.setCostRateIndex(source.getCostRateTableIndex());
		restoreScheduleDelays(source, target, state);
		if (actualStart != 0L) {
			if (actualFinish != 0L) target.setPercentComplete(1D);
			else if (stop == 0L) target.setActualStart(actualStart);
			else target.setStop(stop);
		}
		if (source.getUniqueID() != null)
			target.setUniqueId(source.getUniqueID().longValue());
	}

	/**
	 * A material assignment of another program's file. Work holds the consumed quantity, one unit an hour; with a
	 * consumption per time, Units is that rate and is derived again from the quantity so that the cost stays.
	 */
	private void fromExternalMaterial(org.mpxj.ResourceAssignment source, Assignment target, Task task,
			Resource resource, MpxImportState state) {
		var rawWork = state.isMspdi() && source.getUniqueID() != null
			? state.getRawMspdiAssignmentWork(Long.valueOf(source.getUniqueID().longValue())) : null;
		double units = source.getUnits() == null ? 0D : source.getUnits().doubleValue() / 100.0D;
		double quantity = (rawWork != null && rawWork.work() != null ? rawWork.work().longValue()
			: toLong(source.getWork(), state)) / 3_600_000D;
		// Units is exact where it is the quantity itself; Work is written to the second.
		org.mpxj.TimeUnit per = state.isMspdi() && (source.getUniqueID() == null
			|| !state.declaresVariableRate(Long.valueOf(source.getUniqueID().longValue())))
				? null : source.getVariableRateUnits();
		if (per == null && matchesFixedMaterialQuantity(units, quantity) || quantity <= 0D)
			quantity = Math.max(0D, units);
		long start = rawWork != null && rawWork.start() != null ? rawWork.start().longValue()
			: source.getStart() == null ? task.getStart() : toLong(source.getStart());
		long finish = rawWork != null && rawWork.finish() != null ? rawWork.finish().longValue()
			: source.getFinish() == null ? task.getEnd() : toLong(source.getFinish());
		target.setTaskAndResource(task, resource);
		target.setNotes(source.getNotes());
		target.initializeImportedFixedMaterial(start, Math.max(start, finish), quantity);
		if (per != null && target.getDurationMillis() > 0L) {
			target.forceUnits(quantity / target.getDurationMillis());
			target.setRateUnit(MpxUtils.toProjectTimeUnit(per));
		}
		if (MpxjApi.hasCustomWorkContour(source))
			state.addLostAmount(resource.getName() + " (" + task.getName() + "): "
				+ com.microproject.i18n.Messages.getString("Text.materialDistribution"));
		else
			target.setWorkContourType(MpxjApi.workContourId(source));
		target.setCostRateIndex(source.getCostRateTableIndex());
		restoreScheduleDelays(source, target, state);
		if (source.getActualFinish() != null) target.setPercentComplete(1D);
		else if (source.getStop() != null) target.setStop(toLong(source.getStop()));
		else if (source.getActualStart() != null) target.setActualStart(toLong(source.getActualStart()));
		if (source.getUniqueID() != null)
			target.setUniqueId(source.getUniqueID().longValue());
	}

	private static boolean matchesFixedMaterialQuantity(Number declared, double quantity) {
		// Units is the exact quantity. The Work fields carry it in an ISO duration rounded to seconds.
		return declared == null || Math.abs(declared.doubleValue() - quantity) <= 1D / 3_600D;
	}

	/**
	 * Imports custom MSPDI contours from the normalized actual/remaining work
	 * intervals MPXJ exposes. A custom contour without a complete, consistent
	 * timephased representation is rejected instead of being flattened.
	 */
	private CustomWorkPlan customWorkPlan(org.mpxj.ResourceAssignment source, long sourceWork,
			long sourceActualWork, long sourceRemainingWork, MpxImportState.RawMspdiAssignmentWork rawWork,
			long remainingOvertime, long actualOvertime, Assignment target, MpxImportState state) {
		List<WorkInterval> actual = rawWork == null ? readIntervals(source.getRawTimephasedActualRegularWork(), state)
				: readRawIntervals(rawWork, 2);
		List<WorkInterval> remaining = rawWork == null ? readIntervals(source.getRawTimephasedRemainingRegularWork(), state)
				: readRawIntervals(rawWork, 1);
		if (actualOvertime != 0L || remainingOvertime != 0L) {
			// Another program may write rows of the whole work; the profile holds the regular work only.
			List<WorkInterval> regularActual = withoutOvertime(actual, sourceActualWork, actualOvertime,
				rawWork == null ? List.of() : readRawIntervals(rawWork, 3));
			List<WorkInterval> regularRemaining = withoutOvertime(remaining, sourceRemainingWork, remainingOvertime,
				List.of());
			if (regularActual != actual || regularRemaining != remaining)
				state.addOvertimeNotKept(target);
			actual = regularActual;
			remaining = regularRemaining;
		}
		long actualTotal = sumWork(actual);
		long remainingTotal = sumWork(remaining);
		// The model truncates RemainingWork to a whole millisecond on its own, so the stated value can be
		// 1 ms away from the rows that complete ActualWork to Work (#3278).
		boolean incomplete = actualTotal != sourceActualWork
				|| !withinRoundingTolerance(remainingTotal, sourceRemainingWork)
				|| Math.addExact(actualTotal, remainingTotal) != sourceWork
				|| actual.isEmpty() && remaining.isEmpty();
		if (incomplete)
			throw new IllegalArgumentException("Custom MSPDI work contour has incomplete timephased work data");
		long assignmentStart = rawWork != null && rawWork.start() != null ? rawWork.start().longValue()
			: toLong(source.getStart());
		long assignmentFinish = rawWork != null && rawWork.finish() != null ? rawWork.finish().longValue()
			: toLong(source.getFinish());
		for (WorkInterval interval : concat(actual, remaining)) {
			if (interval.start() < assignmentStart || interval.end() > assignmentFinish)
				throw new IllegalArgumentException("Custom MSPDI work interval " + interval.start() + ".."
					+ interval.end() + " work=" + interval.work() + " falls outside assignment bounds "
					+ assignmentStart + ".." + assignmentFinish);
		}
		return new CustomWorkPlan(assignmentStart, assignmentFinish, actual, remaining);
	}

	/**
	 * Rows that hold the regular work are returned as they are. Rows that also hold the overtime lose it: by the
	 * rows of actual overtime where those account for it, and otherwise in proportion.
	 */
	private List<WorkInterval> withoutOvertime(List<WorkInterval> rows, long regular, long overtime,
			List<WorkInterval> overtimeRows) {
		long total = sumWork(rows);
		if (overtime == 0L || withinRoundingTolerance(total, regular)
				|| !withinRoundingTolerance(total, Math.addExact(regular, overtime)))
			return rows;
		List<WorkInterval> result = new ArrayList<>(rows.size());
		for (WorkInterval row : rows) {
			long inRow = 0L;
			for (WorkInterval extra : overtimeRows)
				if (extra.start() >= row.start() && extra.end() <= row.end())
					inRow += extra.work();
			if (inRow <= row.work())
				result.add(new WorkInterval(row.start(), row.end(), row.work() - inRow));
		}
		if (result.size() == rows.size() && sumWork(result) == regular)
			return result;
		result.clear();
		long before = 0L, shared = 0L, cumulative = 0L;
		for (WorkInterval row : rows) {
			cumulative += row.work();
			// Shares of the running total add up to the regular work without a rounding remainder.
			shared = Math.round((double) cumulative / total * regular);
			result.add(new WorkInterval(row.start(), row.end(), shared - before));
			before = shared;
		}
		return result;
	}

	/** Whether the finished assignment holds other work or actual overtime than the file states. */
	public boolean overtimeChanged(org.mpxj.ResourceAssignment source, Assignment target, MpxImportState state) {
		return target.hasOvertimeWork()
			&& (Math.abs(target.getActualOvertimeWork() - toLong(source.getActualOvertimeWork(), state)) > 60_000L
				|| Math.abs(target.getWork(null) - toLong(source.getWork(), state)) > 60_000L);
	}

	private List<WorkInterval> readRawIntervals(MpxImportState.RawMspdiAssignmentWork rawWork, int type) {
		List<WorkInterval> result = new ArrayList<>();
		for (MpxImportState.RawMspdiWorkInterval interval : rawWork.intervals())
			if (interval.type() == type)
				result.add(new WorkInterval(interval.start(), interval.finish(), interval.work()));
		return List.copyOf(result);
	}

	private List<WorkInterval> readIntervals(List<TimephasedWork> sourceIntervals, MpxImportState state) {
		List<WorkInterval> result = new ArrayList<>();
		if (sourceIntervals == null)
			return result;
		for (TimephasedWork interval : sourceIntervals) {
			if (interval.getStart() == null || interval.getFinish() == null)
				throw new IllegalArgumentException("Custom MSPDI work interval is missing a bound");
			long start = toLong(interval.getStart());
			long end = toLong(interval.getFinish());
			long work = toLong(interval.getTotalAmount(), state);
			if (end <= start || work < 0L)
				throw new IllegalArgumentException("Custom MSPDI work interval has invalid bounds or value: "
					+ start + ".." + end + " work=" + work + " raw=" + interval);
			result.add(new WorkInterval(start, end, work));
		}
		return result;
	}

	private List<WorkInterval> concat(List<WorkInterval> first, List<WorkInterval> second) {
		List<WorkInterval> result = new ArrayList<>(first.size() + second.size());
		result.addAll(first);
		result.addAll(second);
		return result;
	}

	private long sumWork(List<WorkInterval> intervals) {
		long total = 0L;
		for (WorkInterval interval : intervals)
			total = Math.addExact(total, interval.work());
		return total;
	}

	/**
	 * The days without working time that the rows use anyway, because actual work was entered on them (#4046).
	 * The rows of an MPO cover exactly the working time of the assignment, so each of them counts; another file
	 * must state actual work there. A day that works in part keeps its hours.
	 */
	private static SortedMap<Long, Boolean> actualWorkDays(CustomWorkPlan plan, WorkCalendar calendar,
			boolean nativeMpo) {
		SortedMap<Long, long[]> used = new TreeMap<>();
		List<WorkInterval> rows = new ArrayList<>(plan.actual());
		if (nativeMpo) rows.addAll(plan.remaining());
		for (WorkInterval row : rows) {
			if (row.end() <= row.start() || !nativeMpo && row.work() == 0L
					|| calendar.compare(row.end(), row.start(), false) > 0L) continue;
			for (long day = DateTime.dayFloor(row.start()); day < row.end(); day = DateTime.nextDay(day)) {
				long next = DateTime.nextDay(day);
				if (calendar.compare(next, day, false) > 0L) continue;
				used.merge(day, new long[] { Math.max(day, row.start()), Math.min(next, row.end()) },
					(left, right) -> new long[] { Math.min(left[0], right[0]), Math.max(left[1], right[1]) });
			}
		}
		var hours = WorkingHours.getDefault().getIntervals().stream().filter(Objects::nonNull).toList();
		SortedMap<Long, Boolean> days = new TreeMap<>();
		used.forEach((day, span) -> days.put(day, span[0] < day + hours.getFirst().getStart()
			|| span[1] > day + hours.getLast().getEnd() || hours.stream().noneMatch(range ->
				day + range.getStart() < span[1] && day + range.getEnd() > span[0])));
		return days;
	}

	private void importCustomTimephasedWork(CustomWorkPlan plan, Assignment target, long sourceWork,
			long sourceActualWork, long sourceRemainingWork, MpxImportState state) {
		List<Long> boundaries = new ArrayList<>();
		boundaries.add(plan.start());
		boundaries.add(plan.finish());
		for (WorkInterval interval : concat(plan.actual(), plan.remaining())) {
			boundaries.add(interval.start());
			boundaries.add(interval.end());
		}
		boundaries.sort(Long::compare);
		List<WorkSegment> segments = new ArrayList<>();
		var calendar = target.getEffectiveWorkCalendar();
		validateNoWorkingOverlap(plan.actual(), calendar, "actual");
		validateNoWorkingOverlap(plan.remaining(), calendar, "remaining");
		for (int index = 0; index < boundaries.size() - 1; index++) {
			long start = boundaries.get(index);
			long end = boundaries.get(index + 1);
			if (start == end)
				continue;
			long duration = calendar.compare(end, start, false);
			if (duration == 0L)
				continue;
			long actual = segmentWork(plan.actual(), start, end, calendar);
			long remaining = segmentWork(plan.remaining(), start, end, calendar);
			segments.add(new WorkSegment(start, end, actual, remaining));
		}
		long finish = plan.finish();
		// A native snapshot already states positions in the profile; other files state dates (#3338).
		if (!state.isNativeMpoSnapshot() && target.getTask() instanceof com.microproject.model.task.NormalTask task
				&& !task.getImportedTaskSplitIntervals().isEmpty()) {
			List<TaskSplitInterval> gaps = task.getImportedTaskSplitIntervals();
			for (TaskSplitInterval gap : gaps) {
				if (segments.stream().anyMatch(segment -> segment.totalWork() > 0L
						&& overlapsWorkingGap(segment.start(), segment.end(), task.getStart(), gap, calendar)))
					throw new IllegalArgumentException("Custom work contradicts a retained inferred task split: " + task.getName());
			}
			segments = withoutSplitGaps(segments, plan.start(), task.getStart(), gaps, calendar);
			finish = positionDate(finish, plan.start(), task.getStart(), gaps, calendar);
		}
		long mappedActual = 0L;
		long mappedRemaining = 0L;
		for (WorkSegment segment : segments) {
			mappedActual = Math.addExact(mappedActual, segment.actualWork());
			mappedRemaining = Math.addExact(mappedRemaining, segment.remainingWork());
		}
		if (segments.isEmpty() || mappedActual != sourceActualWork || mappedRemaining != sourceRemainingWork)
			throw new IllegalArgumentException("Custom MSPDI work intervals cannot be mapped to assignment calendar: actual="
				+ mappedActual + "/" + sourceActualWork + ", remaining="
				+ mappedRemaining + "/" + sourceRemainingWork
				+ ", segments=" + segments);

		// Rebuild the source contour in place so zero-work buckets and bounds remain intact.
		target.setInterval(Assignment.WORK, plan.start(), finish, 0L);
		for (WorkSegment segment : segments) {
			target.setInterval(Assignment.WORK, segment.start(), segment.end(), segment.totalWork());
		}
		target.setActualWork(sourceActualWork, null);
		// Task schedules can still be provisional while assignments are imported.
		// Keep this immutable source plan in the per-import state and validate only
		// after the project has completed its final initialize/recalculate pass.
		List<WorkSegment> importedSegments = List.copyOf(segments);
		state.addPostScheduleValidation(() -> {
			var scheduled = target.getEffectiveWorkCalendar();
			long actualFinish = importedSegments.stream().filter(segment -> segment.actualWork() > 0L)
				.mapToLong(WorkSegment::end).max().orElse(0L);
			if (actualFinish > 0L)
				target.setStop(scheduled.add(plan.start(), target.offsetWithSplitGaps(
					scheduled.compare(actualFinish, plan.start(), false), true), true));
			target.setImportedTimephasedWork(workProfile(target, importedSegments, true),
				workProfile(target, importedSegments, false));
			validateAppliedCustomWorkPlan(target, plan, importedSegments, sourceWork,
				sourceActualWork, sourceRemainingWork);
		});
	}

	private AbstractContour workProfile(Assignment target, List<WorkSegment> segments, boolean actual) {
		List<AbstractContourBucket> buckets = new ArrayList<>(segments.size());
		var calendar = target.getEffectiveWorkCalendar();
		for (WorkSegment segment : segments) {
			long duration = calendar.compare(segment.end(), segment.start(), false);
			long work = actual ? segment.actualWork() : segment.remainingWork();
			if (duration <= 0L)
				throw new IllegalArgumentException("Custom MSPDI work segment has no working duration: " + segment);
			buckets.add(PersonalContourBucket.getInstance(duration, (double) work / duration));
		}
		return PersonalContour.getInstance(buckets);
	}

	/** Resolve inferred gaps against every raw labor row before mapping any assignment profile. */
	List<TaskSplitInterval> reconcileInferredTaskGaps(org.mpxj.Task source, NormalTask target,
			MpxImportState state, List<TaskSplitInterval> inferred) {
		if (state.isNativeMpoSnapshot() || inferred.isEmpty()) return inferred;
		record LaborRows(Assignment calendarProbe, List<WorkInterval> intervals) {}
		List<LaborRows> laborRows = new ArrayList<>();
		for (org.mpxj.ResourceAssignment row : source.getResourceAssignments()) {
			Resource resource = resolveResource(row, state);
			if (resource == null || !resource.isLabor()) continue;
			var raw = state.getRawMspdiAssignmentWork(row.getUniqueID() == null ? null : row.getUniqueID().longValue());
			List<WorkInterval> intervals = new ArrayList<>();
			if (raw != null) {
				for (int type : new int[] {1, 2, 3}) intervals.addAll(readRawIntervals(raw, type));
			} else {
				for (List<TimephasedWork> rows : List.of(row.getRawTimephasedActualRegularWork(),
						row.getRawTimephasedRemainingRegularWork(), row.getRawTimephasedActualOvertimeWork(),
						row.getRawTimephasedRemainingOvertimeWork())) {
					intervals.addAll(readIntervals(rows.stream()
							.filter(item -> toLong(item.getTotalAmount(), state) > 0L).toList(), state));
				}
			}
			List<WorkInterval> positive = intervals.stream().filter(interval -> interval.work() > 0L).toList();
			if (!positive.isEmpty()) {
				// Detached probe uses the same task/resource calendar resolution as the later row.
				Assignment probe = Assignment.getInstance(target, resource, 0D, 0L);
				probe.getEffectiveWorkCalendar();
				laborRows.add(new LaborRows(probe, positive));
			}
		}
		// Resolve again after every probe: calendar fallback may have changed the task's ignore flag.
		List<TaskSplitInterval> retained = inferred.stream().filter(gap -> laborRows.stream()
				.noneMatch(row -> row.intervals().stream().anyMatch(interval -> overlapsWorkingGap(
						interval.start(), interval.end(), target.getStart(), gap, row.calendarProbe().getEffectiveWorkCalendar())))).toList();
		if (retained.size() != inferred.size())
			state.addImportWarning("Ignored inferred task split contradicted by recorded labor work: " + target.getName());
		return retained;
	}

	private static boolean overlapsWorkingGap(long start, long end, long taskStart,
			TaskSplitInterval gap, WorkCalendar calendar) {
		long from = Math.max(start, taskStart + gap.startOffset());
		long to = Math.min(end, taskStart + gap.endOffset());
		return to > from && calendar.compare(to, from, false) > 0L;
	}

	/** The segments on the positions of the profile, which does not hold the gaps of its task. */
	private static List<WorkSegment> withoutSplitGaps(List<WorkSegment> segments, long start, long taskStart,
			List<TaskSplitInterval> gaps, com.microproject.model.calendar.WorkCalendar calendar) {
		List<WorkSegment> result = new ArrayList<>(segments.size());
		for (WorkSegment segment : segments) {
			long from = positionDate(segment.start(), start, taskStart, gaps, calendar);
			long to = positionDate(segment.end(), start, taskStart, gaps, calendar);
			if (calendar.compare(to, from, false) > 0L)
				result.add(new WorkSegment(from, to, segment.actualWork(), segment.remainingWork()));
		}
		return result;
	}

	private static long positionDate(long date, long start, long taskStart, List<TaskSplitInterval> gaps,
			com.microproject.model.calendar.WorkCalendar calendar) {
		long gapTime = 0L;
		for (TaskSplitInterval gap : gaps) {
			long from = Math.max(start, taskStart + gap.startOffset());
			long to = Math.min(date, taskStart + gap.endOffset());
			if (to > from) gapTime += calendar.compare(to, from, false);
		}
		return gapTime == 0L ? date : calendar.add(start, calendar.compare(date, start, false) - gapTime, true);
	}

	private void validateAppliedCustomWorkPlan(Assignment target, CustomWorkPlan plan, List<WorkSegment> segments,
			long sourceWork, long sourceActualWork, long sourceRemainingWork) {
		// The source rows are regular work; the check can run after the overtime has been set.
		long work = target.regularWork(target.getStart(), target.getEnd());
		long actual = target.regularActualWork(target.getStart(), target.getEnd());
		long remaining = target.hasOvertimeWork() ? work - actual : target.getRemainingWork();
		if (work != sourceWork || actual != sourceActualWork
				|| !withinRoundingTolerance(remaining, sourceRemainingWork)) {
			throw new IllegalArgumentException("Custom MSPDI work intervals do not preserve assignment totals: "
				+ "work=" + work + "/" + sourceWork
				+ ", actual=" + actual + "/" + sourceActualWork
				+ ", remaining=" + remaining + "/" + sourceRemainingWork
				+ ", bounds=" + plan.start() + ".." + plan.finish()
				+ ", current=" + target.getStart() + ".." + target.getEnd() + "/" + target.getDuration()
				+ ", contour=" + target.getWorkContour().getContourBuckets());
		}
		var calendar = target.getEffectiveWorkCalendar();
		for (WorkSegment segment : segments) {
			// A split task moves the work of the profile past the gaps that the source rows do not contain.
			long from = target.offsetWithSplitGaps(calendar.compare(segment.start(), plan.start(), false), false);
			long to = target.offsetWithSplitGaps(calendar.compare(segment.end(), plan.start(), false), true);
			long segmentActual = target.regularActualWork(calendar.add(plan.start(), from, false),
				calendar.add(plan.start(), to, true));
			long segmentRemaining = target.regularRemainingWork(calendar.add(plan.start(), from, false),
				calendar.add(plan.start(), to, true));
			if (!withinRoundingTolerance(segmentActual, segment.actualWork())
					|| !withinRoundingTolerance(segmentRemaining, segment.remainingWork())) {
				throw new IllegalArgumentException("Custom MSPDI work interval cannot be represented by the assignment profile "
					+ "after project scheduling: "
					+ "segment=" + segment + ", actual=" + segmentActual
					+ ", remaining=" + segmentRemaining + ", task=" + target.getTask());
			}
		}
	}

	private boolean withinRoundingTolerance(long actual, long expected) {
		return Math.abs(actual - expected) <= 1L;
	}

	private void validateNoWorkingOverlap(List<WorkInterval> intervals,
		com.microproject.model.calendar.WorkCalendar calendar, String kind) {
		for (int first = 0; first < intervals.size(); first++) {
			WorkInterval left = intervals.get(first);
			if (left.work() == 0L)
				continue;
			for (int second = first + 1; second < intervals.size(); second++) {
				WorkInterval right = intervals.get(second);
				if (right.work() == 0L)
					continue;
				long overlapStart = Math.max(left.start(), right.start());
				long overlapEnd = Math.min(left.end(), right.end());
				if (overlapEnd > overlapStart && calendar.compare(overlapEnd, overlapStart, false) > 0L)
					throw new IllegalArgumentException("Custom MSPDI " + kind + " work intervals overlap in working time");
			}
		}
	}

	private long segmentWork(List<WorkInterval> intervals, long segmentStart, long segmentEnd,
			com.microproject.model.calendar.WorkCalendar calendar) {
		long result = 0L;
		for (WorkInterval interval : intervals) {
			long overlapStart = Math.max(segmentStart, interval.start());
			long overlapEnd = Math.min(segmentEnd, interval.end());
			if (overlapEnd <= overlapStart)
				continue;
			long intervalDuration = calendar.compare(interval.end(), interval.start(), false);
			long overlapDuration = calendar.compare(overlapEnd, overlapStart, false);
			if (intervalDuration <= 0L || overlapDuration <= 0L)
				throw new IllegalArgumentException("Custom MSPDI work interval has no working-calendar duration");
			long before = calendar.compare(overlapStart, interval.start(), false);
			long through = calendar.compare(overlapEnd, interval.start(), false);
			long workAtStart = Math.round(interval.work() * (before / (double) intervalDuration));
			long workAtEnd = Math.round(interval.work() * (through / (double) intervalDuration));
			result = Math.addExact(result, workAtEnd - workAtStart);
		}
		return result;
	}

	private record WorkInterval(long start, long end, long work) {
	}

	private record CustomWorkPlan(long start, long finish, List<WorkInterval> actual, List<WorkInterval> remaining) {
		private CustomWorkPlan {
			actual = List.copyOf(actual);
			remaining = List.copyOf(remaining);
		}
	}

	private record WorkSegment(long start, long end, long actualWork, long remainingWork) {
		long totalWork() {
			return Math.addExact(actualWork, remainingWork);
		}
	}

	/**
	 * Restores the independent MSPDI assignment Delay and LevelingDelay values.
	 * Assignment bounds may include both offsets, and attaching the assignment can
	 * copy default details, so call this after attachment and final recalculation.
	 */
	public void restoreScheduleDelays(org.mpxj.ResourceAssignment mpxAssignment, Assignment assignment,
			MpxImportState state) {
		// Assignment Start can already include both manual Delay and LevelingDelay.
		// Keep the independently published MSPDI fields authoritative instead of
		// retaining their combined offset as the manual delay.
		if (mpxAssignment.getDelay() != null) {
			assignment.setDelay(toLong(mpxAssignment.getDelay(), state));
		} else if (mpxAssignment.getLevelingDelay() != null
				&& toLong(mpxAssignment.getLevelingDelay(), state) != 0L) {
			// MSPDI Start already includes LevelingDelay. If its independent Delay
			// field is absent, discard the offset inferred from Start rather than
			// recording the same leveling offset as a manual Delay as well.
			assignment.setDelay(0L);
		}
		assignment.setLevelingDelay(toLong(mpxAssignment.getLevelingDelay(), state));
	}

	/** Imports scalar MSPDI assignment baseline values, preserving absent fields. */
	public void importBaselines(org.mpxj.ResourceAssignment mpxAssignment, Assignment assignment,
		MpxImportState state) {
		Long assignmentUid = mpxAssignment.getUniqueID() == null ? null
			: Long.valueOf(mpxAssignment.getUniqueID().longValue());
		boolean hasRawMspdiBaselines = state.hasRawMspdiAssignmentBaselines(assignmentUid);
		Map<Integer, MpxImportState.RawMspdiAssignmentBaseline> scalarBaselines = new HashMap<>();
		for (int snapshotId = 0; snapshotId <= 10; snapshotId++) {
			MpxImportState.RawMspdiAssignmentBaseline rawBaseline = hasRawMspdiBaselines
				? state.getRawMspdiAssignmentBaseline(assignmentUid, snapshotId) : null;
			if (hasRawMspdiBaselines && rawBaseline == null)
				continue;
			boolean hasBaselineStart = mpxAssignment.getCachedValue(baselineStartField(snapshotId)) != null;
			boolean hasBaselineFinish = mpxAssignment.getCachedValue(baselineFinishField(snapshotId)) != null;
			boolean hasBaselineWork = mpxAssignment.getCachedValue(baselineWorkField(snapshotId)) != null;
			if (rawBaseline == null && !hasBaselineStart && !hasBaselineFinish && !hasBaselineWork)
				continue;
			Long start = rawBaseline != null ? rawBaseline.start()
				: hasBaselineStart ? MpxDates.toModelWallTime(snapshotId == 0 ? mpxAssignment.getBaselineStart()
					: mpxAssignment.getBaselineStart(snapshotId)) : null;
			Long finish = rawBaseline != null ? rawBaseline.finish()
				: hasBaselineFinish ? MpxDates.toModelWallTime(snapshotId == 0 ? mpxAssignment.getBaselineFinish()
					: mpxAssignment.getBaselineFinish(snapshotId)) : null;
			Long work = rawBaseline != null ? rawBaseline.work()
				: hasBaselineWork ? Long.valueOf(toLong(snapshotId == 0 ? mpxAssignment.getBaselineWork()
					: mpxAssignment.getBaselineWork(snapshotId), state)) : null;
			scalarBaselines.put(Integer.valueOf(snapshotId),
				new MpxImportState.RawMspdiAssignmentBaseline(start, finish, work));
		}
		List<MpxImportState.RawMspdiWorkInterval> intervals;
		for (int slot = 0; slot <= 10; slot++) {
			intervals = state.getRawMspdiAssignmentBaselineWork(
				mpxAssignment.getUniqueID() == null ? null : Long.valueOf(mpxAssignment.getUniqueID().longValue()), slot);
			if (intervals != null) {
				Object field = baselineTimephasedWorkField(slot);
				for (MpxImportState.RawMspdiWorkInterval interval : intervals)
					assignment.setInterval(field, interval.start(), interval.finish(), interval.work());
			}
			List<MpxImportState.RawMspdiCostInterval> costIntervals = state.getRawMspdiAssignmentBaselineCost(
				assignmentUid, slot);
			if (costIntervals != null) {
				Object costField = baselineTimephasedCostField(slot);
				for (MpxImportState.RawMspdiCostInterval interval : costIntervals)
					assignment.setInterval(costField, interval.start(), interval.finish(), interval.cost());
			}
		}
		// Apply nullable source scalars after interval imports; baseline setters intentionally
		// invalidate previously imported source metadata when a user edits a baseline.
		for (Map.Entry<Integer, MpxImportState.RawMspdiAssignmentBaseline> entry : scalarBaselines.entrySet()) {
			MpxImportState.RawMspdiAssignmentBaseline values = entry.getValue();
			Long start = values.start(), finish = values.finish(), work = values.work();
			// Earlier versions saved the baseline of a task without duration that started outside working hours with a
			// finish at the working time before it (#4270).
			if (start != null && finish != null && finish < start && work != null && work == 0L)
				finish = start;
			assignment.importBaselineValues(entry.getKey().intValue(), start, finish, work);
		}
	}

	private static Object baselineTimephasedWorkField(int slot) {
		return switch (slot) {
			case 0 -> TimeDistributedConstants.BASELINE_WORK;
			case 1 -> TimeDistributedConstants.BASELINE1_WORK;
			case 2 -> TimeDistributedConstants.BASELINE2_WORK;
			case 3 -> TimeDistributedConstants.BASELINE3_WORK;
			case 4 -> TimeDistributedConstants.BASELINE4_WORK;
			case 5 -> TimeDistributedConstants.BASELINE5_WORK;
			case 6 -> TimeDistributedConstants.BASELINE6_WORK;
			case 7 -> TimeDistributedConstants.BASELINE7_WORK;
			case 8 -> TimeDistributedConstants.BASELINE8_WORK;
			case 9 -> TimeDistributedConstants.BASELINE9_WORK;
			case 10 -> TimeDistributedConstants.BASELINE10_WORK;
			default -> throw new IllegalArgumentException("Invalid baseline slot: " + slot);
		};
	}

	private static Object baselineTimephasedCostField(int slot) {
		return switch (slot) {
			case 0 -> TimeDistributedConstants.BASELINE_COST;
			case 1 -> TimeDistributedConstants.BASELINE1_COST;
			case 2 -> TimeDistributedConstants.BASELINE2_COST;
			case 3 -> TimeDistributedConstants.BASELINE3_COST;
			case 4 -> TimeDistributedConstants.BASELINE4_COST;
			case 5 -> TimeDistributedConstants.BASELINE5_COST;
			case 6 -> TimeDistributedConstants.BASELINE6_COST;
			case 7 -> TimeDistributedConstants.BASELINE7_COST;
			case 8 -> TimeDistributedConstants.BASELINE8_COST;
			case 9 -> TimeDistributedConstants.BASELINE9_COST;
			case 10 -> TimeDistributedConstants.BASELINE10_COST;
			default -> throw new IllegalArgumentException("Invalid baseline slot: " + slot);
		};
	}

	private static AssignmentField baselineStartField(int slot) {
		return switch (slot) {
			case 0 -> AssignmentField.BASELINE_START;
			case 1 -> AssignmentField.BASELINE1_START;
			case 2 -> AssignmentField.BASELINE2_START;
			case 3 -> AssignmentField.BASELINE3_START;
			case 4 -> AssignmentField.BASELINE4_START;
			case 5 -> AssignmentField.BASELINE5_START;
			case 6 -> AssignmentField.BASELINE6_START;
			case 7 -> AssignmentField.BASELINE7_START;
			case 8 -> AssignmentField.BASELINE8_START;
			case 9 -> AssignmentField.BASELINE9_START;
			case 10 -> AssignmentField.BASELINE10_START;
			default -> throw new IllegalArgumentException("Invalid baseline slot: " + slot);
		};
	}

	private static AssignmentField baselineFinishField(int slot) {
		return switch (slot) {
			case 0 -> AssignmentField.BASELINE_FINISH;
			case 1 -> AssignmentField.BASELINE1_FINISH;
			case 2 -> AssignmentField.BASELINE2_FINISH;
			case 3 -> AssignmentField.BASELINE3_FINISH;
			case 4 -> AssignmentField.BASELINE4_FINISH;
			case 5 -> AssignmentField.BASELINE5_FINISH;
			case 6 -> AssignmentField.BASELINE6_FINISH;
			case 7 -> AssignmentField.BASELINE7_FINISH;
			case 8 -> AssignmentField.BASELINE8_FINISH;
			case 9 -> AssignmentField.BASELINE9_FINISH;
			case 10 -> AssignmentField.BASELINE10_FINISH;
			default -> throw new IllegalArgumentException("Invalid baseline slot: " + slot);
		};
	}

	private static AssignmentField baselineWorkField(int slot) {
		return switch (slot) {
			case 0 -> AssignmentField.BASELINE_WORK;
			case 1 -> AssignmentField.BASELINE1_WORK;
			case 2 -> AssignmentField.BASELINE2_WORK;
			case 3 -> AssignmentField.BASELINE3_WORK;
			case 4 -> AssignmentField.BASELINE4_WORK;
			case 5 -> AssignmentField.BASELINE5_WORK;
			case 6 -> AssignmentField.BASELINE6_WORK;
			case 7 -> AssignmentField.BASELINE7_WORK;
			case 8 -> AssignmentField.BASELINE8_WORK;
			case 9 -> AssignmentField.BASELINE9_WORK;
			case 10 -> AssignmentField.BASELINE10_WORK;
			default -> throw new IllegalArgumentException("Invalid baseline slot: " + slot);
		};
	}

	private static Resource resolveResource(org.mpxj.ResourceAssignment mpxAssignment, MpxImportState state) {
		Integer resourceUniqueID = mpxAssignment.getResourceUniqueID();
		if (resourceUniqueID == null || resourceUniqueID.intValue() == EnterpriseResource.UNASSIGNED_ID)
			return ResourceImpl.getUnassignedInstance();
		org.mpxj.Resource mpxResource = mpxAssignment.getResource();
		return mpxResource != null ? state.getResource(mpxResource) : null;
	}

	private static long toLong(java.time.LocalDateTime d) {
		return toLong(MpxDates.toDate(d));
	}

	private static long toLong(Date d) {
		if (d == null)
			return 0L;
		return TimeUtil.addTimeZoneOffset(d.getTime());
	}

	private static long toLong(org.mpxj.Duration d, MpxImportState state) {
		if (d == null) return 0L;
		org.mpxj.TimeUnitDefaultsContainer defaults = state.getMpxProjectFile() == null ? null
			: state.getMpxProjectFile().getProjectProperties();
		return com.microproject.datatype.Duration.millis(MpxUtils.toDelayMillis(d, defaults));
	}

	/** Whether overtime can be separated from the totals that include it. */
	static boolean overtimeFitsTotals(long overtime, long actualOvertime, long work, long actualWork, long remainingWork) {
		// Files state minutes, so parts that were rounded on their own can be up to a minute apart.
		long slack = 60_000L;
		return overtime == 0 || overtime > 0 && actualOvertime >= 0 && actualOvertime <= overtime + slack
			&& actualOvertime <= actualWork + slack && overtime - actualOvertime <= remainingWork + slack
			&& overtime <= work + slack;
	}
}

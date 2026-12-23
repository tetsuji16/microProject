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



import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Collection;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.Comparator;
import java.util.Date;
import java.util.Collections;
import java.util.List;


import com.microproject.algorithm.CollectionIntervalGenerator;
import com.microproject.algorithm.DoubleValue;
import com.microproject.algorithm.InstantIntervalGenerator;
import com.microproject.algorithm.IntervalGeneratorSet;
import com.microproject.algorithm.Merge;
import com.microproject.algorithm.Query;
import com.microproject.algorithm.RangeIntervalGenerator;
import com.microproject.algorithm.ReverseQuery;
import com.microproject.algorithm.SelectFrom;
import com.microproject.algorithm.TimeIteratorGenerator;
import com.microproject.algorithm.buffer.CalculatedValues;
import com.microproject.association.Association;
import com.microproject.association.AssociationList;
import com.microproject.association.InvalidAssociationException;
import com.microproject.configuration.Configuration;
import com.microproject.datatype.CanSupplyRateUnit;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationFormat;
import com.microproject.datatype.ImageLink;
import com.microproject.datatype.Rate;
import com.microproject.datatype.RateFormat;
import com.microproject.datatype.TimeUnit;
import com.microproject.document.Document;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.schedule.IntervalConsumer;
import com.microproject.options.AdvancedOption;
import com.microproject.model.assignment.contour.AbstractContour;
import com.microproject.model.assignment.contour.AbstractContourBucket;
import com.microproject.model.assignment.contour.ContourBucketIntervalGenerator;
import com.microproject.model.assignment.contour.ContourFactory;
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.assignment.contour.PersonalContour;
import com.microproject.model.assignment.contour.StandardContour;
import com.microproject.model.assignment.functor.AssignmentFieldClosureCollection;
import com.microproject.model.assignment.functor.AssignmentFieldFunctor;
import com.microproject.model.assignment.functor.CalculatedValuesFunctor;
import com.microproject.model.assignment.functor.CostFunctor;
import com.microproject.model.assignment.functor.DateAtValueFunctor;
import com.microproject.model.assignment.functor.FixedCostFunctor;
import com.microproject.model.assignment.functor.PercentAllocFunctor;
import com.microproject.model.assignment.functor.PersonalContourMaker;
import com.microproject.model.assignment.functor.PrintValueFunctor;
import com.microproject.model.assignment.functor.ResourceAvailabilityFunctor;
import com.microproject.model.assignment.functor.ValueAtInstant;
import com.microproject.model.assignment.functor.WorkComparator;
import com.microproject.model.assignment.functor.WorkFunctor;
import com.microproject.model.assignment.functor.ZeroFunctor;
import com.microproject.model.assignment.timesheet.AssignmentWorkflowState;
import com.microproject.model.assignment.timesheet.TimesheetHelper;
import com.microproject.model.assignment.timesheet.TimesheetStatus;
import com.microproject.model.assignment.timesheet.UpdatesFromTimesheet;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.costing.Accrual;
import com.microproject.model.costing.EarnedValueCalculator;
import com.microproject.model.costing.EarnedValueFields;
import com.microproject.model.costing.EarnedValueValues;
import com.microproject.model.costing.HasCostRateIndex;
import com.microproject.model.costing.CostRate;
import com.microproject.model.costing.CostRateIndex;
import com.microproject.schedule.criticalpath.TaskSchedule;
import com.microproject.model.key.HasKey;
import com.microproject.model.key.HasKeyImpl;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.schedule.BarClosure;
import com.microproject.schedule.ConstraintType;
import com.microproject.schedule.Delayable;
import com.microproject.schedule.FixedDuration;
import com.microproject.schedule.Schedule;
import com.microproject.schedule.ScheduleInterval;
import com.microproject.schedule.ScheduleUtil;
import com.microproject.schedule.SchedulingType;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.model.task.BelongsToDocument;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.model.time.HasStartAndEnd;
import com.microproject.model.time.ImmutableInterval;
import com.microproject.model.time.Interval;
import com.microproject.model.time.MutableInterval;
import com.microproject.persistence.data.DataObject;
import com.microproject.i18n.Messages;
import com.microproject.util.Alert;
import com.microproject.util.DateTime;
import com.microproject.util.Environment;
/**
 * Class representing resource assignments
 * @stereotype thing
 */
public final class Assignment implements Schedule, Association, Allocation, Delayable, HasTimeDistributedData, TimeDistributedFields, UsageDetailFields, EarnedValueValues, EarnedValueFields, AssignmentSpecificFields, HasKey, BelongsToDocument, HasRequestDemandType,UpdatesFromTimesheet, CanSupplyRateUnit, HasCostRateIndex, Cloneable, DataObject  {
	static final long serialVersionUID = 56779404923241L;
	AssignmentDetail detail = null;
	private transient AssignmentImportedProfile importedProfile = new AssignmentImportedProfile();
	private transient HasKeyImpl hasKey = new HasKeyImpl(true,this); //local ids only for assignments
	/**
	 * Issue #227: created timestamp persisted on the object (not the transient
	 * hasKey) so it survives load/save round-trips. See com.microproject.model.task.Task#created.
	 */
	protected Date created = new Date();

	private static Field unitsFieldInstance = null;

	private transient Date cachedStart = null;
	private transient Date cachedEnd = null;
	private transient AssignmentTimesheetState timesheet = AssignmentTimesheetState.created();
	private transient TimeFacade timeFacade = new TimeFacade();
	private transient CostFacade costFacade = new CostFacade();
	private transient ContourFacade contourFacade = new ContourFacade();
	private transient SnapshotFacade snapshotFacade = new SnapshotFacade();


	public static Field getUnitsField() {
		if (unitsFieldInstance == null)
			unitsFieldInstance = Configuration.getFieldFromId("Field.assignmentUnits");
		return unitsFieldInstance;
	}
	private static Field rateFieldInstance = null;
	public static Field getRateField() {
		if (rateFieldInstance == null)
			rateFieldInstance = Configuration.getFieldFromId("Field.rate");
		return rateFieldInstance;
	}

	private static Field requestDemandTypeInstance = null;
	public static Field getRequestDemandTypeField() {
		if (requestDemandTypeInstance == null)
			requestDemandTypeInstance = Configuration.getFieldFromId("Field.requestDemandType");
		return requestDemandTypeInstance;
	}


	public static Assignment getInstance(Task task, Resource resource, double units, int requestDemandType) {
		return new Assignment(task, resource, units, requestDemandType);
	}
	public static Assignment getInstance(Task task,	Resource resource,	double units, long delay) {
		return new Assignment(task, resource, units, delay);
	}
	/**
	 * Construct an assignment.  The arguments are those that are presented in the assign resource dialog
	 * @param task
	 * @param resource
	 * @param units
	 * @param requestDemandType  -Normally empty
	 */
	private Assignment(Task task,
					Resource resource,
					double units,
					int requestDemandType) {
		detail = new AssignmentDetail(task,resource,units,requestDemandType,0);
	}


	public Assignment(Assignment from) {
		detail = from.detail;
	}
	public Assignment(AssignmentDetail detail) {
		this.detail = detail;
	}

	public boolean isReadOnly() {
		return recordedTotals() != null || getTask().isReadOnly();
	}

	/** Assignment-specific notes; copied with the assignment detail for undo. */
	public String getNotes() { return detail.getNotes(); }

	public void setNotes(String notes) {
		if (!java.util.Objects.equals(detail.getNotes(), notes)) newDetail().setNotes(notes);
	}
	public boolean isExternal() {
		return getTask().isExternal();
	}

	public static Predicate<Object> instanceofPredicate() {
		return Assignment.class::isInstance;
	}

/**
 * Copy the properies from another assignment.  This also includes the contour. However, it does NOT
 * include the resource or the units.  This is called in the context of replacing an assignment.
 * @param from Assignment to copy from
 */
	public void usePropertiesOf(Assignment from) {
		boolean compatibleTypes = isLabor() == from.isLabor();
		double units = getUnits();
		Rate r = getRate();
		Resource resource = getResource();
		detail = (AssignmentDetail) from.detail.clone();
		detail.clearImportedTimephasedWork();
		detail.importedAggregateWork = null;
	    detail.replaceResourceAndUnits(units,resource);

		if (!compatibleTypes) // don't want to set units if not compatible
			detail.setRate(r);
		clearImportedBaselineValuesForBaselineMutation();
	}

	public void setStart(long start) {
		requireEditableSchedule();
		detail.setStart(start);
		clearImportedBaselineValuesForBaselineMutation();
	}

	/**
	 * Initializes imported assignment bounds before work and progress are applied.
	 * Standard assignments with positive units derive their finish from imported
	 * quantities. At zero units a finish can be stored directly without deriving
	 * work from the span.
	 */
	public void initializeImportedBounds(long start, long finish) {
		if (Duration.millis(getWork(null)) != 0L || getActualWork(null) != 0L || getRemainingWork(null) != 0L)
			throw new IllegalStateException("Imported assignment bounds must be initialized before work and progress");
		if (start != 0L && start != getTask().getStart())
			setStart(start);
		if (finish != 0L && getUnits() == 0.0D) {
			long effectiveStart = start == 0L ? getStart() : start;
			long duration = getEffectiveWorkCalendar().compare(finish, effectiveStart, false);
			if (duration < 0L)
				throw new IllegalArgumentException("Imported assignment finish precedes its start");
			detail.setDuration(duration);
		}
	}


	/** Whether the assignment has separately recorded overtime work. */
	public boolean hasOvertimeWork() {
		return detail.getOvertimeWork() != 0L;
	}

	/** Installs a fixed quantity independently of the saved working span. */
	public void initializeImportedFixedMaterial(long start, long finish, double quantity) {
		if (getResource().getResourceTypeKind() != com.microproject.model.resource.ResourceType.Kind.MATERIAL
				|| !Double.isFinite(quantity) || quantity < 0D || getUnits() != 0D)
			throw new IllegalArgumentException("Invalid imported fixed-material assignment");
		initializeImportedBounds(start, finish);
		detail.setRateUnit(TimeUnit.NON_TEMPORAL);
		detail.setUnits(quantity);
	}

	/** Checks that the fixed-material model can represent this native assignment date shape. */
	public static boolean canRepresentFixedMaterialDates(long start, long finish, long actualStart, long actualFinish, long stop) {
		if (start == 0L || finish == 0L || finish < start) return false;
		if (actualStart == 0L) return actualFinish == 0L && stop == 0L;
		if (actualStart != start) return false;
		// An explicitly entered actual start may have no completed duration. At 100%,
		// the finish is the assignment end, while the elapsed prefix stops at whole seconds.
		return actualFinish == 0L ? stop == 0L || stop > start && stop <= finish
			: actualFinish == finish && stop >= start && stop <= finish;
	}

	/** Restores native material's stored span after the task's effective schedule is available. */
	public void restoreImportedFixedMaterialBounds(long start, long finish, long actualStart, long actualFinish, long stop) {
		if (isLabor() || isTemporal() || getLevelingDelay() != 0L)
			throw new IllegalArgumentException("Invalid imported fixed-material dates");
		WorkCalendar calendar = getEffectiveWorkCalendar();
		if (getStart() != start) {
			detail.setDelay(0L);
			long offset = fixedMaterialScheduleDelta(calendar, start, getStart());
			if (offset < 0L) throw new IllegalArgumentException("Material assignment starts before its effective task date");
			detail.setDelay(offset);
		}
		if (getEnd() != finish) {
			long duration = Math.addExact(getDurationMillis(), fixedMaterialScheduleDelta(calendar, finish, getEnd()));
			if (duration < 0L) throw new IllegalArgumentException("Material assignment has a negative duration");
			detail.setDuration(duration);
		}
		if (actualStart == 0L) {
			if (getActualStart() != 0L) detail.setPercentComplete(0D);
		} else if (actualFinish != 0L) {
			detail.setPercentComplete(1D);
		} else if (stop == 0L) {
			if (getActualStart() == 0L || getStop() != 0L) {
				detail.setPercentComplete(0D);
				detail.setActualStart(actualStart);
			}
		} else if (getStop() != stop || getActualFinish() != 0L) {
			detail.setStop(stop);
		}
		if (getStart() != start || getEnd() != finish || getActualStart() != actualStart
				|| getActualFinish() != actualFinish || actualStart != 0L && getStop() != stop)
			throw new IllegalArgumentException("MPO material dates are inconsistent with the restored task calendar");
	}

	private static long fixedMaterialScheduleDelta(WorkCalendar calendar, long to, long from) {
		// Calendar.compare compares whole seconds. Calendar.add accepts millisecond spans.
		return calendar.compare(to, from, false) + Math.floorMod(to, 1000L) - Math.floorMod(from, 1000L);
	}

	/** @deprecated use {@link #getRequestDemandKind()} for domain logic. */
	@Deprecated
	public int getRequestDemandType() {
		return detail.getRequestDemandType();
	}

	/** @deprecated use {@link #setRequestDemandKind(RequestDemandType.Kind)} for domain logic. */
	@Deprecated
	public void setRequestDemandType(int requestDemandType) {
		newDetail().setRequestDemandType(requestDemandType);
	}

	public AbstractContourBucket[] getContour(Object type) {
		return contourFacade.getContour(type);
	}

	/** Imported current work totals whose distribution over time was not recorded. */
	public record ImportedAggregateWork(Long work, Long actualWork, Long remainingWork, int sourceContourCode,
			Long actualStart, Long actualFinish) {
		public ImportedAggregateWork(Long work, Long actualWork, Long remainingWork, int sourceContourCode) {
			this(work, actualWork, remainingWork, sourceContourCode, null, null);
		}
		public ImportedAggregateWork {
			if ((work != null && work < 0L) || (actualWork != null && actualWork < 0L)
					|| (remainingWork != null && remainingWork < 0L))
				throw new IllegalArgumentException("Imported work totals cannot be negative");
			if (work != null && ((actualWork != null && actualWork > work)
					|| (remainingWork != null && remainingWork > work)))
				throw new IllegalArgumentException("Imported actual or remaining work exceeds total work");
			if (actualWork != null && remainingWork != null) {
				if (actualWork > Long.MAX_VALUE - remainingWork
						|| (work != null && actualWork.longValue() != work - remainingWork))
					throw new IllegalArgumentException("Imported work totals disagree");
			}
		}

		public long workMillis() {
			if (work != null) return work.longValue();
			return actualWork != null && remainingWork != null ? actualWork + remainingWork : NO_VALUE_LONG;
		}

		public long actualWorkMillis() {
			if (actualWork != null) return actualWork.longValue();
			return work != null && remainingWork != null ? work - remainingWork : NO_VALUE_LONG;
		}

		public long remainingWorkMillis() {
			if (remainingWork != null) return remainingWork.longValue();
			return work != null && actualWork != null ? work - actualWork : NO_VALUE_LONG;
		}
	}

	public ImportedAggregateWork getImportedAggregateWork() {
		return detail.importedAggregateWork;
	}

	// These native flat assignments have recorded dates and totals but no
	// reproducible calendar allocation. They retain the flat XML representation;
	// the custom contour archive contract and document-wide lock do not apply.
	record HistoricalFlatWork(long start, long finish, ImportedAggregateWork totals) { }

	public boolean hasHistoricalFlatWork() {
		return detail.historicalFlatWork != null;
	}

	private ImportedAggregateWork recordedTotals() {
		return hasHistoricalFlatWork() ? detail.historicalFlatWork.totals() : getImportedAggregateWork();
	}

	public void restoreHistoricalFlatWork(long start, long finish, ImportedAggregateWork totals) {
		if (start >= finish || !isLabor() || isBaselineAssignment() || totals == null
				|| totals.sourceContourCode() != ContourTypes.Kind.FLAT.code()
				|| getWorkContourTypeKind() != ContourTypes.Kind.FLAT || recordedTotals() != null
				|| hasImportedTimephasedWork() || getLevelingSplitState() != null)
			throw new IllegalArgumentException("Invalid historical flat assignment");
		AssignmentDetail restored = cloneDetail();
		restored.historicalFlatWork = new HistoricalFlatWork(start, finish, totals);
		detail = restored;
	}

	private void requireEditableSchedule() {
		if (hasHistoricalFlatWork())
			throw new IllegalStateException(Messages.getString("HistoricalFlat.protectedSchedule"));
	}

	/** Restores saved totals after the assignment's dates and allocation have been loaded. */
	public void restoreImportedAggregateWork(ImportedAggregateWork aggregateWork) {
		if (!isLabor() || isBaselineAssignment() || hasImportedTimephasedWork())
			throw new IllegalStateException("Aggregate-only work requires a current labor assignment without work profiles");
		AssignmentDetail restored = cloneDetail();
		restored.importedAggregateWork = java.util.Objects.requireNonNull(aggregateWork, "aggregateWork");
		if (getProject() != null) getProject().markImportedAggregateWork();
		if (getResource() instanceof ResourceImpl resource && resource.getGlobalResource() != null) resource.getGlobalResource().markImportedAggregateWork();
		detail = restored;
	}

	/**
	 * Installs separate actual and remaining profiles for imported timephased data.
	 * The profiles are transient and are preserved by assignment snapshots; native
	 * MPO persistence writes them through the existing MSPDI timephased rows.
	 */
	public void setImportedTimephasedWork(AbstractContour actual, AbstractContour remaining) {
		if (recordedTotals() != null)
			throw new IllegalStateException("Aggregate-only work has no timephased profiles");
		detail.setImportedTimephasedWork(actual, remaining);
	}

	public boolean hasImportedTimephasedWork() {
		return detail.hasImportedTimephasedWork();
	}

	/**
	 * Verifies that imported actual and remaining profiles account for the persisted
	 * leveling contour's total work and the current assignment's work total.
	 */
	public boolean importedProfilesMatchWorkTotal(AbstractContour persistedContour, long persistedDuration) {
		if (!detail.hasImportedTimephasedWork() || persistedContour == null || persistedDuration < 0L) return false;
		long importedWork;
		try {
			importedWork = Math.addExact(getActualWork(null), getRemainingWork());
			return persistedContour.calcTotalWork(persistedDuration) == importedWork
				&& getWork(null) == importedWork
				&& detail.getWorkContour().calcTotalWork(getDurationMillis()) == importedWork;
		} catch (ArithmeticException exception) {
			return false;
		}
	}

/**
 * Constructor adapted to mpx
 * @param task
 * @param resource
 * @param units
 * @param delay
 */
	private Assignment(Task task,
			Resource resource,
			double units,
			long delay) {
		detail = new AssignmentDetail(task,resource,units,RequestDemandType.Kind.NONE.code(),delay);
	}

	/**
	 * Accessor for units (value of work)
	 * @return units
	 */
	public final double getUnits() {
		return detail.getUnits();
	}

	public final double getLaborUnits() {
		if (isLabor())
			return getUnits();
		return 0.0D;
	}


	public void setOvertimeWork(long overtimeWork) {
		newDetail().setOvertimeWork(overtimeWork);
	}

/**
 * For use in sharing with external systems such as salesforce. Uniquely identifies object
 * @return
 */
	public String toExternalId() {
		return getResourceId() + "." + getTaskId();
	}

	public String toString() {
		return getTask() + "/" + getResource(); //super.toString();
	}

	/**
	 * @return Returns the contour.
	 */
	public AbstractContour getWorkContour() {
		return contourFacade.getWorkContour();
	}

	/**
	 * @return the assignment's cost contour, including imported baseline cost profiles.
	 */
	public AbstractContour getCostContour() {
		return detail.getCostContour();
	}

	/**
	 * Accessor for the assignment's delay
	 * @return delay
	 */
	public long getDelay(){
		return detail.getDelay();
	}

	public void setDelay(long delay) {
		newDetail().setDelay(delay);
	}

	public long getLevelingDelay(){
		return detail.getLevelingDelay();
	}

	public void setLevelingDelay(long levelingDelay){
		newDetail().setLevelingDelay(levelingDelay);
	}


	/**
	 * @return Returns the duration.
	 */
	public long getDurationMillis() {
		return detail.getDuration();
	}

	private void setDurationMillis(long durationMillis) {
		newDetail().setDuration(durationMillis);
	}

	public void setDuration(long duration) {
		timeFacade.setDuration(duration);
		clearImportedBaselineValuesForBaselineMutation();
	}
	/**
	 * @param duration The duration to set.
	 */
	public void adjustRemainingDuration(long newRemainingDuration, boolean doChildren) {
		timeFacade.adjustRemainingDuration(newRemainingDuration, doChildren);
	}

	public void adjustRemainingDurationIfWorkingAtTaskEnd(long newRemainingDuration) {
		if (getEnd() >= getTask().getEnd() || !isInitialized())
			adjustRemainingDuration(newRemainingDuration,false);
	}
	public void adjustRemainingWork(double multiplier, boolean doChildren) {
		timeFacade.adjustRemainingWork(multiplier, doChildren);
	}

	/**
	 * @param units The units to set.
	 */
	public void adjustRemainingUnits(double newRemainingUnits, double oldRemainingUnits, boolean doChildren, boolean conserveTotalUnits) {
		requireEditableSchedule();
		AssignmentDetail importedProfiles = detail.hasImportedTimephasedWork() ? cloneDetail() : null;
		long importedActualWork = importedProfiles == null ? 0L : getActualWork(null);
		withImportedProfilesPreserved(() -> timeFacade.adjustRemainingUnits(newRemainingUnits, oldRemainingUnits,
			doChildren, conserveTotalUnits));
		restoreImportedProfilesAfterScheduleEdit(importedProfiles, importedActualWork);
	}

	private void requireKnownWorkDistribution() {
		requireEditableSchedule();
		if (getImportedAggregateWork() != null)
			throw new IllegalStateException("Cannot edit work with an unknown time distribution");
	}
	public void setWork(long work, FieldContext context) {
		requireKnownWorkDistribution();
		timeFacade.setWork(work, context);
		clearImportedBaselineValuesForBaselineMutation();
	}

	/** Applies an imported work quantity already normalized to milliseconds, not user input. */
	public void setImportedWorkMillis(long workMillis) {
		setImportedWorkMillis(workMillis, false);
	}

	/** A custom source contour is provisionally flat until its intervals are installed. */
	public void setImportedWorkMillis(long workMillis, boolean customWorkContour) {
		requireKnownWorkDistribution();
		applyImportedWorkMillis(workMillis, customWorkContour);
		clearImportedBaselineValuesForBaselineMutation();
	}

	private void applyImportedWorkMillis(long workMillis, boolean customWorkContour) {
		// Explicit bounds, units and a standard contour may already reproduce the
		// stored Work. Resizing that span applies the contour a second time and,
		// after importing actuals, can also turn it into a personal profile.
		// A custom plan is provisionally flat until its intervals are installed.
		if (!customWorkContour && !isDefault() && getTaskSchedulingType() == SchedulingType.Kind.FIXED_WORK.code()
				&& getUnits() > 0D && Double.isFinite(getUnits()) && isOrdinaryStandardWork()) {
			// MSPDI stores Work and the bounds in whole seconds. A fractional rate can leave the
			// rebuilt span a fraction of a second away from the stored Work; that span is the source.
			long current = getWork(null);
			if (current == workMillis || workMillis % 1000L == 0L && Math.abs(current - workMillis) < 1000L) return;
			// Only flat allocations can be resized here from their rate alone.
			if (getWorkContourTypeKind() == ContourTypes.Kind.FLAT) {
				setPlannedWorkForResourceHandover(workMillis);
				return;
			}
			if (workMillis % 1000L == 0L && restoreSecondRoundedStandardSpan(workMillis)) return;
		}
		timeFacade.setWorkMillis(workMillis, null);
	}

	/**
	 * A shaped standard contour spreads Work over calendar buckets, so a span that MSPDI
	 * rounded to whole seconds can integrate to a visibly different Work. The saved span
	 * was within a second of the stored bounds: find that span again instead of
	 * reinterpreting Work as a duration. Leaves the bounds unchanged when none matches.
	 */
	private boolean restoreSecondRoundedStandardSpan(long workMillis) {
		long remainingDuration = getDurationMillis() - getActualDuration();
		if (remainingDuration <= 0L) return false;
		for (long offset = 0L; offset <= 1000L; offset++) {
			for (long candidate : new long[] { remainingDuration - offset, remainingDuration + offset }) {
				if (candidate <= 0L || offset == 0L && candidate != remainingDuration - offset) continue;
				adjustRemainingDuration(candidate, false);
				if (Math.abs(getWork(null) - workMillis) < 1000L) return true;
			}
		}
		adjustRemainingDuration(remainingDuration, false);
		return false;
	}

	/** Sizes the new allocation's working span without a legacy task-type rule or UI hour conversion. */
	void setPlannedWorkForResourceHandover(long millis) {
		adjustRemainingDuration(detail.calcRemainingDurationForTotalWork(millis), false);
	}

	boolean hasOrdinaryReplacementTimesheetHistory() {
		return timesheet.hasHistory() || getTimesheetAssignment() != null;
	}

	/** A flat, ordinary implicit assignment can recover its nominal rate on explicit Work edits. */
	public boolean hasFlatLaborScheduleShape() {
		return isDefault() && recordedTotals() == null && isFlatOrdinaryReplacementSource();
	}

	boolean isFlatOrdinaryReplacementSource() {
		return isOrdinaryStandardWork() && getWorkContourTypeKind() == ContourTypes.Kind.FLAT;
	}

	private boolean isOrdinaryStandardWork() {
		return hasOrdinaryLaborProfile() && getWorkContour() instanceof StandardContour;
	}

	private boolean hasOrdinaryLaborProfile() {
		return isLabor() && isTemporal() && !hasImportedTimephasedWork()
			&& getLevelingSplitState() == null && getLevelingDelay() == 0L && detail.getOvertimeWork() == 0L;
	}

	/** Sets an explicit working window; neither task scheduling rules nor numeric UI setters participate. */
	void applyOrdinaryReplacementAllocation(long start, long duration, double units) {
		AssignmentDetail planned = newDetail();
		planned.setUnits(units);
		planned.setLevelingDelay(0L);
		planned.setDelay(0L);
		long delay = getEffectiveWorkCalendar().compare(start, getStart(), false);
		if (delay < 0L) throw OrdinaryAssignmentReplacement.cannotPreserve();
		planned.setDelay(delay);
		planned.adjustRemainingDuration(duration);
	}

	boolean supportsPlannedWorkHandover() {
		return isLabor() && !hasImportedTimephasedWork()
			&& getWorkContourTypeKind() != ContourTypes.Kind.CONTOURED;
	}

	private boolean addWorkingTimeIfRequired(long work,FieldContext context, boolean actual) {
		return timeFacade.addWorkingTimeIfRequired(work, context, actual);
	}

	public void makeFlatIfPossible() {
		timeFacade.makeFlatIfPossible();

	}

	public void setActualWork(long actualWork, FieldContext fieldContext) {
		requireKnownWorkDistribution();
		timeFacade.setActualWork(actualWork, fieldContext);

	}


	public boolean isInitialized() {
		return getProject().isInitialized();
	}

	/**
	 * Allow setting of working duration. MSProject displays working duration (excludes non-work intervals) except when
	 * task type is fixed duration, in which case it shows duration with non-work intervals
	 * @param newWorkingDuration
	 */
	public void adjustWorkingDuration(long newWorkingDuration) {
		newDetail().adjustWorkingDuration(newWorkingDuration);
	}


	public WorkCalendar getEffectiveWorkCalendar() {
		return detail.getEffectiveWorkCalendar();
	}
	/**
	 * @return Returns the task.
	 */
	public Task getTask() {
		return detail.getTask();
	}

	public String getTaskName() {
		return getTask().getName();
	}

	public String getTaskId() {
		return ""+getTask().getId();
	}

	public String getResourceName() {
		return getResource().getName();
	}

	public String getResourceId() {
		return ""+getResource().getId();
	}

	public long getStart() {
		return hasHistoricalFlatWork() ? detail.historicalFlatWork.start() : detail.getStart();
	}

	public long getFinish() {
		return hasHistoricalFlatWork() ? detail.historicalFlatWork.finish() : detail.getFinish();
	}

/**
 * Offset a date by its duration or remaining duration
 * @param date
 * @param ahead - true if we want to add duraiton, false otherwise
 * @param remainingOnly - true if use remaining duration, otherwise all duration
 * @param useSooner - Used for end/beginning of day issues
 * @return new date
 */

	/** Where this assignment starts, after its own delay, when its task starts at the given date. */
	public long computeStart(long startDate, long dependencyDate) {
		long delay = this.calcTotalDelay();
		long s = startDate;
		if (getPercentComplete() == 0) { // if no completion, use task dependency date if needed
			if (dependencyDate > s)
				s = dependencyDate;
		}
		if (delay > 0)
			s = getEffectiveWorkCalendar().add(s,delay,true);
		return s;
	}



	public long calcOffsetFrom(long startDate, long dependencyDate, boolean ahead, boolean remainingOnly, boolean useSooner) {
		long start;
		if (ahead)
			start = computeStart(startDate,dependencyDate);
		else
			start = startDate;
		// A forward remaining-pass finish includes the actual prefix as well as the
		// remaining work. Use the assignment's stored span once, as getEnd() does.
		// The two progress-reporting durations are rounded independently to seconds;
		// adding them can make the containing task finish before its own assignment.
		if (ahead && remainingOnly) {
			WorkCalendar calendar = getEffectiveWorkCalendar();
			long finish = calendar.add(start, detail.getDuration(), useSooner);
			double complete = getPercentComplete();
			if (complete > 0D && complete < 1D && dependencyDate > 0L) {
				// #2457: a predecessor of a started task delays its remaining work, from where
				// the actual work stopped, as the assignment's own finish does.
				long stop = calendar.add(start, getActualDuration(), true);
				if (dependencyDate > stop)
					finish = calendar.add(finish, calendar.compare(dependencyDate, stop, false), true);
			}
			return finish;
		}
		if (getPercentComplete() > 0)
			start=getEffectiveWorkCalendar().add(start,getActualDuration(),useSooner);

		long duration = remainingOnly ? detail.getRemainingDuration() : detail.getDuration();
		long amount = (ahead ? duration : -duration);
		return  getEffectiveWorkCalendar().add(start,amount, useSooner);
	}


	boolean isInRange(long start, long finish) {
		long s = getStart();
		return (finish > s && start < getEffectiveWorkCalendar().add(s,detail.getDuration(),true));
	}

	/**
	 * @return Returns the resource.
	 */
	public Resource getResource() {
		return detail.getResource();
	}


	public Consumer<Object> forResource(Consumer<Object> visitor) {
		return value -> visitor.accept(((Assignment) value).getResource());
	}

	public Consumer<Object> forTask(Consumer<Object> visitor) {
		return value -> visitor.accept(((Assignment) value).getTask());
	}

	/**
	 * @return
	 */
	public long calcWork() {
		if (!isLabor())
			return 0;
		return detail.calcWork();
	}

	/**
	 * @return
	 */
	public long calcTotalDelay() {
		return detail.calcTotalDelay();
	}

	/**
	 * @return Returns the detail.
	 */
	public AssignmentDetail getDetail() {
		return detail;
	}



	/**
	 * Gets an instance of a generator that acts on the cost contour
	 * @return instance of generator
	 */
	public ContourBucketIntervalGenerator contourGeneratorInstance(Object type)   {
		return contourGeneratorInstance(type,getStart());

	}

	/**
	 * Gets an instance of a generator that acts on the cost contour
	 * @return instance of generator
	 */
	public ContourBucketIntervalGenerator contourGeneratorInstance(Object type, long start)   {
		return ContourBucketIntervalGenerator.getInstance(this,type);//getEffectiveWorkCalendar(), detail.getContour(type), detail.getDurationMillis(), getStart());
	}

	/**
	 * Fills in a SelectFrom clause with "select work from contour"
	 * @param clause to fill in
	 * @return work field functor
	 */
	AssignmentFieldFunctor work(SelectFrom clause) {
		return work(clause, WORK);
	}

	private AssignmentFieldFunctor work(SelectFrom clause, Object type) {
		ContourBucketIntervalGenerator contour = contourGeneratorInstance(type);
		double overtimeUnits = detail.hasImportedTimephasedWork() && type != WORK ? 0.0D : detail.calcOvertimeUnits();
		WorkFunctor workF = WorkFunctor.getInstance(this, contour.getWorkCalendar(), contour, overtimeUnits);
		clause.select(workF).from(contour);
		return workF;
	}



	private AssignmentFieldFunctor percentAlloc(SelectFrom clause, boolean threshold) {
		ContourBucketIntervalGenerator contour = contourGeneratorInstance(WORK);
		PercentAllocFunctor functor = PercentAllocFunctor.getInstance(this, contour.getWorkCalendar(), contour,threshold);
		clause.select(functor).from(contour);
		return functor;
	}

	private AssignmentFieldFunctor fixedCost(SelectFrom clause) {
		ContourBucketIntervalGenerator contour = contourGeneratorInstance(COST);
		FixedCostFunctor functor = FixedCostFunctor.getInstance(this);
		clause.select(functor).from(contour);
		return functor;
	}

	private AssignmentFieldFunctor availability(SelectFrom clause) {
		ResourceAvailabilityFunctor functor = ResourceAvailabilityFunctor.getInstance(this);
		CollectionIntervalGenerator availability = CollectionIntervalGenerator.getInstance(((ResourceImpl)detail.getResource()).getAvailabilityTable().getList());
		clause.select(functor)
				.from(availability); //use range?
		return functor;
	}

	/** This version does not depend on the assignment
	 *
	 * @param clause
	 * @param resource
	 * @return
	 */
	private static AssignmentFieldFunctor resourceAvailability(SelectFrom clause, Resource resource) {
		ResourceAvailabilityFunctor functor = ResourceAvailabilityFunctor.getInstance(resource);
		CollectionIntervalGenerator availability = CollectionIntervalGenerator.getInstance(resource.getAvailabilityTable().getList());
		clause.select(functor)
				.from(availability); //use range?
		return functor;
	}

	/**
	 * Convenience function to fill in the SelectFrom clause and return the cost functor.
	 * One particularity of this function is that if the cost has been saved in the cost contour, then the cost contour is used.
	 * This is the usual case in baselines.
	 * If the cost contour is not personal, then the cost is calculated from costRate and work; however, the resource accrual settings
	 * determine how the data is grouped: If accrual is not PRORATED, then the entire cost is calculated, and the result is then put
	 * in a special ConstantCost functor which will return the value if and only if the current group by range encloses the value.
	 * @param clause: SelectFrom clause to populate
	 * @return The functor to use to calculate cost
	 */
	private AssignmentFieldFunctor cost(SelectFrom clause, boolean all) {
		return cost(clause, all, false);
	}

	private AssignmentFieldFunctor cost(SelectFrom clause, boolean all, boolean overtimeOnly) {
		if (detail.getCostContour().isPersonal()) { // in the case where a cost contour has already been saved, use it
			ContourBucketIntervalGenerator costContour = contourGeneratorInstance(COST);
			// A personal cost contour stores absolute cost; overtime is already represented there.
			WorkFunctor workF = WorkFunctor.getInstance(this, getEffectiveWorkCalendar(), costContour, 0.0D);
			clause.select(workF).from(costContour);
			return workF;
		} else {
			boolean prorated = isProratedCost();
			// if prorated, or if calculating a total, then treat as prorated
			if (all || prorated) {
				return costBreakdown(clause, prorated);
			} else { // accrue start or end
				Accrual.Kind accrueAt = Accrual.Kind.fromCodeOrNull(detail.getResource().getAccrueAt());
				long triggerDate = accrueAt == Accrual.Kind.START ? getStart() : getFinish();// use start or end
				double total = overtimeOnly ? totalRatedOvertimeCost() : calcAll(COST);
				AssignmentFieldFunctor constantCost = ValueAtInstant.getInstance(triggerDate, total);
				clause.select(constantCost).from(InstantIntervalGenerator.getInstance(triggerDate)); // just one instant
				return constantCost;
			}
		}
	}

	// The same contour/rate intersection backs total cost and its overtime component.
	private CostFunctor costBreakdown(SelectFrom clause, boolean prorated) {
		ContourBucketIntervalGenerator workContour = contourGeneratorInstance(WORK);
		CollectionIntervalGenerator costRate = CollectionIntervalGenerator.getInstance(
			detail.getResource().getCostRateTable(detail.getCostRateIndexKind()).getList());
		clause.from(costRate).from(workContour);
		CostFunctor result = CostFunctor.getInstance(this, getEffectiveWorkCalendar(), workContour,
			detail.calcOvertimeUnits(), costRate, getStart(), prorated);
		clause.select(result);
		return result;
	}

	private double totalRatedOvertimeCost() {
		SelectFrom clause = SelectFrom.getInstance();
		CostFunctor total = costBreakdown(clause, false);
		Query.getInstance().selectFrom(clause).execute();
		return total.getOvertimeValue();
	}

	/** Rated overtime remaining under the same accrual rules as total and actual cost. */
	public double getRemainingOvertimeCost() {
		// A personal cost contour only stores absolute amounts, not an overtime breakdown.
		if (!isLabor() || !hasOvertimeWork() || detail.getCostContour().isPersonal()) return 0D;
		long start = FieldContext.start(null);
		long end = FieldContext.end(null);
		return cost(start, end, true) - actualCost(start, end, true);
	}

	public boolean isProratedCost() {
		return Accrual.Kind.fromCodeOrNull(detail.getResource().getAccrueAt()) == Accrual.Kind.PRORATED;
	}

	public AssignmentFieldFunctor getDataSelect(Object type, SelectFrom clause, boolean all) {
		if (type == PERCENT_ALLOC) {
			return percentAlloc(clause,false);
		} else if (type == AVAILABILITY) {
			return availability(clause);
		} else if (type == COST) {
			return cost(clause,all);
		} else if (type == OVERALLOCATED) {
			return work(clause);
		} else if (type == WORK || type == THIS_PROJECT) {
			return work(clause);
		} else if (type == ACTUAL_WORK) {
			clause.whereInRange(detail.getStart(), detail.hasImportedTimephasedWork() ? detail.getFinish() : getStop());
			return work(clause, ACTUAL_WORK);
		} else if (type == REMAINING_WORK) {
			clause.whereInRange(detail.hasImportedTimephasedWork() ? detail.getStart() : getResume(), detail.getFinish());
			return work(clause, REMAINING_WORK);
		} else if (type == ACTUAL_COST) {
			clause.whereInRange(detail.getStart(),getStop());
			return cost(clause,all);
		} else if (type == FIXED_COST) {
			clause.whereInRange(detail.getStart(),getEnd());
			return fixedCost(clause);
		} else if (type == ACTUAL_FIXED_COST) {
			clause.whereInRange(detail.getStart(),getStop());
			return fixedCost(clause);
		} else if (type == REMAINING_COST) {
			clause.whereInRange(getResume(),detail.getFinish());
			return cost(clause,all);
		} else if (type == BASELINE_COST) {
			return baselineData(COST,clause);
		} else if (type == BASELINE_WORK) {
			return baselineData(WORK,clause);
		} else if (type == ACWP) {
			clause.whereInRange(detail.effectiveBaselineStart(),getCompletedOrStatusDate());
			return cost(clause,all);
		} else if (type == BCWP) {
			clause.whereInRange(detail.getStart(),getStatusDate());
			AssignmentFieldFunctor costF = cost(clause,all);
			costF.setMultiplier(efficiency());
			return costF;
		} else if (type == BCWS) {
			clause.whereInRange(detail.effectiveBaselineStart(),getStatusDate());
			return baselineData(COST,clause);
		}  else if (type instanceof Field) { // treat all baselines
			Field field = (Field)type;
			if (field.isIndexed()) {
				Integer index = Integer.valueOf(field.getIndex());
				if (field.isWork())
					return baselineData(WORK,clause,index);
				else
					return baselineData(COST,clause,index);
			}
		}

		throw new IllegalArgumentException("Unknown assignment data type: " + type);
	}


	public void calcDataBetween(Object type, long start, long end) {
		SelectFrom clause = SelectFrom.getInstance().whereInRange(start,end); // automatically also adds a generator to limit range
		AssignmentFieldFunctor dataFunctor = getDataSelect(type,clause,false);

		RangeIntervalGenerator dailyInRange = RangeIntervalGenerator.getInstance(start, end, 1000*60*60*24);
		PrintValueFunctor print = PrintValueFunctor.getInstance(dataFunctor);
		Query.getInstance().selectFrom(clause)
		.groupBy(dailyInRange)
		.action(print)
		.execute();
	}

	/**
	 * Calculate the total cost
	 * @return
	 */
	public double calcAll(Object type) {
		SelectFrom clause = SelectFrom.getInstance();
		AssignmentFieldFunctor dataFunctor = getDataSelect(type,clause,true);
		Query.getInstance().selectFrom(clause)
		.execute();
		return dataFunctor.getValue();
	}

	public void buildReverseQuery(ReverseQuery reverseQuery) {
		SelectFrom clause = SelectFrom.getInstance();
		reverseQuery.addField(getDataSelect(reverseQuery.getType(),clause,false));
		reverseQuery.addGroupBy(IntervalGeneratorSet.extractUnshared(clause.getFromIntervalGenerators()));
		reverseQuery.addSelectFrom(clause);
	}



/**
 * calls back on for all "gantt bar" intervals having matching rates.  Matching is determined by a comparator.
 * @param visitor : callback
 * @param mergeWorking : if true, then matching occurs if the periods hava non-zero work, otherwise the work
 * must be an exact match.
 */
	public void forEachWorkingInterval(Consumer<Object> visitor, boolean mergeWorking, WorkCalendar workCalendar) {
		Comparator<Object> comparator = (mergeWorking ? null : WorkComparator.getInstance()); 	// if a value of null is used , then the bars will be grouped based on time only
		Merge merge =  Merge.getInstance(visitor, comparator);
		Query.getInstance().groupBy(contourGeneratorInstance(WORK))
							.action(merge)
							.execute();
	}

	public void consumeIntervals(IntervalConsumer consumer) {
		// per-call closure: a shared static one let concurrent callers redirect each other's intervals
		BarClosure barClosureInstance = new BarClosure();
		barClosureInstance.initialize(consumer,this);
		boolean inProgress = getPercentComplete() > 0.0D;
		MutableInterval bounds = null;
		if (inProgress) {
			bounds = new MutableInterval(getStart(),getStop());
			barClosureInstance.setBounds(bounds);
		}
		forEachWorkingInterval(barClosureInstance,true,getEffectiveWorkCalendar());
		if (inProgress) {
			bounds.setStart(bounds.getEnd()); // shift for second half
			bounds.setEnd(getEnd());

			forEachWorkingInterval(barClosureInstance,true,getEffectiveWorkCalendar());
		}
		barClosureInstance.setBounds(null);
	}

	public void moveInterval(Object eventSource, long start, long end, ScheduleInterval oldInterval, boolean isChild) {
		long startShiftDuration = getEffectiveWorkCalendar().compare(start,oldInterval.getStart(),false);
		long endShiftDuration = getEffectiveWorkCalendar().compare(end,oldInterval.getEnd(),false);
		boolean shifting = startShiftDuration != 0L && endShiftDuration != 0L;
		long stop = getStop(); // Store old completion
		if (shifting) {
			shift(oldInterval.getStart(),oldInterval.getEnd(),startShiftDuration);
		} else {
			if (endShiftDuration != 0)
				extend(oldInterval.getStart(),oldInterval.getEnd(),endShiftDuration);
			else
				extendBefore(oldInterval.getStart(),oldInterval.getEnd(),startShiftDuration);
		}

		setStop(stop); // put back old completion
		//Need to update schedule if the assignment bar was moved
		if (!isChild) {
			getTask().updateCachedDuration();
			getTask().recalculate(eventSource);
		}
	}

	/**
	 * This function will calculate the exact date/time when the value is achieved
	 * @param type
	 * @param value
	 * @return
	 */
	public long getDateAtValue(Object type, double value) {
		SelectFrom clause = SelectFrom.getInstance();
		AssignmentFieldFunctor dataFunctor = (type==COST) ? cost(clause, true) : work(clause);

		DateAtValueFunctor dateAtValue = DateAtValueFunctor.getInstance(value, AssignmentFieldClosureCollection.getInstance(dataFunctor));
		clause.select(dateAtValue); // override existing select

		Query.getInstance().selectFrom(clause)
		.execute();
		return dateAtValue.getDate();
	}

	public long getDateAtWorkFraction(double workFraction) {
		return getDateAtValue(WORK,calcAll(WORK) * workFraction);
	}


	private AssignmentFieldFunctor baselineData(Object type, SelectFrom baselineSelectFrom) {
		// A detached baseline assignment is already the saved profile. Resolving its
		// baseline again by resource ID can select a sibling profile when several
		// assignments share one resource, which silently repeats the first contour.
		if (detail.isBaseline())
			return getDataSelect(type, baselineSelectFrom, false);
		Assignment baselineAssignment = detail.getBaselineAssignment();
		AssignmentFieldFunctor baselineFunctor;
		if (baselineAssignment == null) {
			baselineFunctor = ZeroFunctor.getInstance();
			baselineSelectFrom.select(baselineFunctor).from(RangeIntervalGenerator.empty());
		} else {
			baselineFunctor = baselineAssignment.getDataSelect(type,baselineSelectFrom, false);
		}
		return baselineFunctor;
	}

	public Assignment getBaselineAssignment(Object baseline, boolean createIfDoesntExist) {
		return detail.getBaselineAssignment(baseline, createIfDoesntExist);
	}

	private AssignmentFieldFunctor baselineData(Object type, SelectFrom baselineSelectFrom, Object baseline) {
		if (detail.isBaseline())
			return getDataSelect(type, baselineSelectFrom, false);
		Assignment baselineAssignment = detail.getBaselineAssignment(baseline, false);
		AssignmentFieldFunctor baselineFunctor;
		if (baselineAssignment == null) {
			baselineFunctor = ZeroFunctor.getInstance();
			baselineSelectFrom.select(baselineFunctor).from(RangeIntervalGenerator.empty());
		} else {
			baselineFunctor = baselineAssignment.getDataSelect(type,baselineSelectFrom, false);
		}
		return baselineFunctor;
	}

	private long getStatusDate() {
		return getProject().getStatusDate();
	}
	private long getCompletedOrStatusDate() {
		return Math.min(getStatusDate(),detail.getStop());
	}


	public double getCost() {
		return costFacade.getCost();
	}

	/**
	 * Set the total delay for the assignment.  Priority is given to changing the assignment delay over the
	 * leveling delay.
	 * @param newDelay
	 */
	void setTotalDelay(long newDelay) {

		/*
		 *   DDDDDDDLLLLLL
		 *   NNNNNNNNNN
		 */

		setDelay(newDelay);
		setLevelingDelay(0);
	}

	/**
	 * This treats just a single interval to merge in
	 * @param type - WORK or COST. can also be a time distributed field
	 * @param start - start of interval
	 * @param end - end of interval
	 * @param value - value of interval
	 */
	public void setInterval(Object type, long start, long end, double value) {
		if (type == ACTUAL_WORK || type == WORK || type == REMAINING_WORK) {
			if (value != 0 && !verifyBounds(start,end))
				return;
			if (Environment.isImporting()) {
				WorkCalendar cal = getEffectiveWorkCalendar();
				start = cal.adjustInsideCalendar(start,false);
				end = cal.adjustInsideCalendar(end,true);
			}

			setWorkInterval(start,end,value);
			if (type == ACTUAL_WORK && end > getStop() && value > 0.0D) // bug fix - actuals were lost
				setStop(end);
		} else {
			if (TimeDistributedHelper.isWork(type)) {
				Object baseline = TimeDistributedHelper.baselineForData(type);
				Assignment baselineAssignment = getBaselineAssignment(baseline, true); // get or create baseline assignment

				// update the task schedule too
				TaskSchedule schedule = baselineAssignment.getTaskScheduleOfAssignment();
				long baselineStart = schedule.getStart();
				long baselineFinish = schedule.getFinish();
				if (baselineStart == 0 || baselineStart > start)
					schedule.setStart(start);
				if (baselineFinish == 0 || baselineFinish < end)
					schedule.setEnd(end);

				baselineAssignment.setWorkInterval(start,end,value);
			} else if (TimeDistributedHelper.isCost(type)) {
				Object baseline = TimeDistributedHelper.baselineForData(type);
				boolean newBaselineSnapshot = detail.getTask().getSnapshot(baseline) == null;
				Assignment baselineAssignment = getBaselineAssignment(baseline, true);
				if (newBaselineSnapshot) {
					// An assignment-only baseline must not turn the current task schedule copied by
					// Task.getBaselineAssignment into a fabricated task-level baseline.
					TaskSchedule snapshotSchedule = baselineAssignment.getTaskScheduleOfAssignment();
					snapshotSchedule.setStart(0L);
					snapshotSchedule.setEnd(0L);
				}
				Assignment.BaselineValues values = getBaselineValues(((Number) baseline).intValue());
				long baselineStart = values != null && values.start() != null
					? values.start().longValue() : baselineAssignment.getStart();
				long baselineFinish = values != null && values.finish() != null
					? values.finish().longValue() : baselineAssignment.getFinish();
				if (baselineStart == 0L || baselineStart > start) baselineStart = start;
				if (baselineFinish == 0L || baselineFinish < end) baselineFinish = end;
				TaskSchedule assignmentSchedule = new TaskSchedule(detail.getTask(), TaskSchedule.Kind.CURRENT);
				assignmentSchedule.setStart(baselineStart);
				assignmentSchedule.setEnd(baselineFinish);
				baselineAssignment.setTaskSchedule(assignmentSchedule);
				long baselineDuration = baselineAssignment.getEffectiveWorkCalendar()
					.compare(baselineFinish, baselineStart, false);
				baselineAssignment.setDurationMillis(baselineDuration);
				baselineAssignment.setCostInterval(start, end, value);
			}
		}
	}
	TaskSchedule getTaskScheduleOfAssignment() {
		return detail.getTaskSchedule();
	}

	public boolean verifyBounds(long start, long end) {
		if (Environment.isImporting()) // always accept time distributed edits when importing
			return true;
		if (getProject().getStart() > start) // if setting before project start
			return Alert.okCancel(Messages.getString("Message.allowDistrbutedStartBeforeProjectStart"));
		else if (start < getTask().getStart())
			return Alert.okCancel(Messages.getString("Message.allowDistrbutedStartBeforeTaskStart"));
		else
			return true;

	}
	/**
	 * This treats just a single interval to merge in
	 * @param type - WORK or COST
	 * @param start - start of interval
	 * @param end - end of interval
	 * @param value - value of interval (an wmount of work (duration), not units)
	 */
	private void setWorkInterval(long start, long end, double value) {
		timeFacade.setWorkInterval(start, end, value);
	}

	private void setCostInterval(long start, long end, double value) {
		if (!detail.isBaseline())
			throw new IllegalStateException("Baseline cost intervals can only be applied to a baseline assignment");
		if (!Double.isFinite(value) || value < 0.0D || end <= start)
			throw new IllegalArgumentException("Invalid baseline cost interval");
		WorkCalendar calendar = getEffectiveWorkCalendar();
		long assignmentStart = getStart();
		long startOffset = calendar.compare(start, assignmentStart, false);
		long endOffset = calendar.compare(end, assignmentStart, false);
		if (startOffset < 0L || endOffset <= startOffset || endOffset > getDurationMillis())
			throw new IllegalArgumentException("Baseline cost interval is outside the assignment baseline span");
		PersonalContour personal = PersonalContour.makePersonal(detail.getCostContour(), getDurationMillis());
		PersonalContour updated = personal.setInterval(startOffset, endOffset,
			value / (double) (endOffset - startOffset));
		newDetail().setContour(COST, updated.getContourBuckets());
	}

	/**
	 * Move remaining work to the date given.  It will either be moved later or sooner.  Also, if at the date, there
	 * is a gap in the work, the gap is reduced so that the work begins on the date
	 * @param date
	 */
	public void moveRemainingToDate(long date) {
		timeFacade.moveRemainingToDate(date);
	}

	public void shift(long start, long end, long shiftDuration) {
		timeFacade.shift(start, end, shiftDuration);
	}

	private MutableInterval getRangeThatIntervalCanBeMoved(long start, long startOffset, long endOffset) {
		MutableInterval range = getRangeThatIntervalCanBeMoved(startOffset,endOffset);
		if (getEffectiveWorkCalendar().compare(getStart(),start,false) == 0)
			range.setStart(range.getStart() - calcTotalDelay());
		return range;

	}
	public MutableInterval getRangeThatIntervalCanBeMoved(long startOffset, long endOffset) {
		return detail.getRangeThatIntervalCanBeMoved(startOffset,endOffset);
	}

	public void extend(long start, long end, long extendDuration) {
		timeFacade.extend(start, end, extendDuration);
	}


	public void split(Object eventSource, long from, long to) {
		detail.split(eventSource, from, to);
	}

	/** Adds a leveling-owned split while retaining the contour state needed by Clear Leveling. */
	public boolean splitForLeveling(Object eventSource, long from, long to) {
		boolean changed = detail.splitForLeveling(eventSource, from, to);
		if (changed && getTask() != null)
			getTask().recalculate(eventSource);
		return changed;
	}

	/** Copies scheduling inputs while reserving split mutations for the detached projection. */
	public Assignment copyForLevelingProjection() {
		Assignment projection = (Assignment) clone();
		projection.levelingProjection = true;
		return projection;
	}

	private transient boolean levelingProjection;

	/** Splits only the projection's contour and never recalculates its live owning task. */
	public boolean splitLevelingProjection(long from, long to) {
		if (!levelingProjection)
			throw new IllegalStateException("Not a detached leveling projection");
		if (isReadOnly()) return false; // preserve ScheduleService's assignment preflight
		AssignmentDetail before = cloneDetail();
		boolean changed = detail.splitForLeveling(this, DateTime.hourFloor(from), DateTime.hourFloor(to));
		if (!changed) detail = before;
		return changed;
	}

	public AssignmentLevelingSplitState getLevelingSplitState() {
		return detail.getLevelingSplitState();
	}

	public void restoreLevelingSplitState(AssignmentLevelingSplitState state) {
		detail.restoreLevelingSplitState(state);
	}

	public boolean clearLevelingGeneratedSplits(Object eventSource) {
		boolean changed = detail.clearLevelingGeneratedSplits();
		if (changed && getTask() != null) getTask().recalculate(eventSource);
		return changed;
	}

	public void extendBefore(long start, long end, long extendDuration) {
		timeFacade.extendBefore(start, end, extendDuration);

	}



	public void addCalendarTime(long start, long end) {
		timeFacade.addCalendarTime(start, end);
	}
	/** @deprecated use {@link #getWorkContourTypeKind()} for typed access. */
	@Deprecated
	public int getWorkContourType() {
		return contourFacade.getWorkContourType();
	}
	public ContourTypes.Kind getWorkContourTypeKind() {
		return contourFacade.getWorkContourTypeKind();
	}

	/** @deprecated use {@link #setWorkContourTypeKind(ContourTypes.Kind)} for typed access. */
	@Deprecated
	public void setWorkContourType(int workContourType) {
		contourFacade.setWorkContourType(workContourType);
	}
	public void setWorkContourTypeKind(ContourTypes.Kind workContourType) {
		contourFacade.setWorkContourType(workContourType);
	}
	public final double getRemainingUnits() {
		return timeFacade.getRemainingUnits();

	}

	public final double getRemainingLaborUnits() {
		return timeFacade.getRemainingLaborUnits();
	}
	public Object getLeft() {
		return getTask();
	}


	public Object getRight() {
		return getResource();
	}


	public void testValid(boolean allowDuplicate) throws InvalidAssociationException {
	}


	public void copyPrincipalFieldsFrom(Association from) {
		Assignment fromAssignment = (Assignment)from;
		double units = fromAssignment.getUnits();
		if (fromAssignment.isLabor()) {
			// Redo may replay the original spelling (e.g. full-width digits) on the
			// reconnected assignment. Reapplying an identical rate would discard
			// independent task progress even if it left the amounts unchanged.
			if (getTaskSchedulingType() == SchedulingType.Kind.FIXED_WORK.code() && units == getUnits()
					&& hasOrdinaryLaborProfile() && getActualWork(null) > 0L && units == getRemainingUnits()
					&& (getWorkContourTypeKind() == ContourTypes.Kind.FLAT
						|| getWorkContourTypeKind() == ContourTypes.Kind.CONTOURED))
				return;
			adjustRemainingUnits(fromAssignment.getUnits(), 0, true, false);
			detail.setUnits(units);
		} else {
			detail.rate = fromAssignment.detail.getRate();
			detail.setDuration(getDuration()); // reset duration
		}

		getTask().updateCachedDuration(); // needed for checking if milestone

	}


	/**
	 * Restores an explicitly saved flat implicit assignment's actual prefix during
	 * native import. This is hydration, not an edit: restore the saved rate
	 * and stop together without clearing baseline data or dirtying the task.
	 */
	public boolean restoreMpoFlatImplicitActualPrefix(long start, long finish, long stop,
			long work, long actualWork, double units) {
		if (!(getTask() instanceof NormalTask task) || getResource() != ResourceImpl.getUnassignedInstance()
				|| !isLabor() || getWorkContourTypeKind() != ContourTypes.Kind.FLAT
				|| recordedTotals() != null || hasImportedTimephasedWork() || getLevelingSplitState() != null
				|| getDelay() != 0L || getLevelingDelay() != 0L || detail.getOvertimeWork() != 0L
				|| getPercentComplete() != 0D || getActualWork(null) != 0L
				|| start <= 0L || start != getStart() || finish != getEnd()
				|| stop <= start || stop > finish || !Double.isFinite(units) || units <= 0D
				|| work <= 0L || actualWork <= 0L || actualWork > work)
			return false;

		long taskWork = task.getWork(null);
		AssignmentDetail before = detail;
		boolean restored = false;
		try {
			detail = cloneDetail();
			detail.setUnits(units);
			if (getWork(null) != work || getRemainingWork(null) != work || work(start, stop) != actualWork)
				return false;
			restored = detail.restoreNativeFlatStop(stop)
				&& getWork(null) == work && getActualWork(null) == actualWork
				&& getRemainingWork(null) == work - actualWork && getActualStart() == start
				&& getStop() == stop && getEnd() == finish && task.getWork(null) == taskWork;
			return restored;
		} finally {
			if (!restored) detail = before;
		}
	}

	/**
	 * Rehydrates the implicit full-rate assignment behind an ordinary native task without recording an edit.
	 * Return false rather than changing contours, actual work, or a span that cannot account for the exact Work.
	 */
	public boolean restoreMpoFullRateDefaultWork(long work) {
		if (!isDefault() || !isLabor() || work <= 0L || getDurationMillis() != work
				|| getWorkContourTypeKind() != ContourTypes.Kind.FLAT || recordedTotals() != null
				|| hasImportedTimephasedWork()
				|| getLevelingSplitState() != null || getDelay() != 0L || getLevelingDelay() != 0L
				|| getPercentComplete() != 0D || getStop() != 0L
				|| getActualStart() != 0L || getActualDuration() != 0L || getActualWork(null) != 0L
				|| detail.getOvertimeWork() != 0L || !Double.isFinite(getUnits()) || getUnits() <= 0D)
			return false;

		AssignmentDetail before = detail;
		if (getUnits() != 1D) {
			detail = cloneDetail();
			detail.setUnits(1D);
		}
		if (getWork(null) == work && getRemainingWork(null) == work)
			return true;
		detail = before;
		return false;
	}

	/** Resizes the window of a zero-rate implicit assignment; its Work stays 0. */
	public void setZeroWorkPlaceholderDuration(long duration) {
		if (!hasFlatLaborScheduleShape() || getUnits() != 0D)
			throw new IllegalStateException("Only a zero-work placeholder can be resized");
		setDurationMillis(duration);
	}

	/**
	 * Edits the Work of a flat, unstarted manual placeholder without moving its window.
	 * The calendar evaluator can truncate a quotient's rounded product by one millisecond.
	 */
	public void setExactFlatPlaceholderWork(long work) {
		requireEditableSchedule();
		if (!applyExactFlatPlaceholderWork(work, true))
			throw new IllegalArgumentException("Work cannot be represented in the manual assignment window");
	}

	/** Restores a native scalar without marking the document or assignment dirty. */
	public boolean restoreMpoFlatPlaceholderWork(long work) {
		return applyExactFlatPlaceholderWork(work, false);
	}

	private boolean applyExactFlatPlaceholderWork(long work, boolean edit) {
		long duration = getDurationMillis();
		if (work < 0L || duration <= 0L || !hasFlatLaborScheduleShape() || getActualWork(null) != 0L)
			return false;
		if (getWork(null) == work && getRemainingWork(null) == work) return true;

		AssignmentDetail before = detail;
		double rate = (double) work / duration;
		boolean exact = false;
		try {
			detail = cloneDetail();
			// A flat contour uses one rate. Try adjacent floating point values
			// against its real Work evaluator, without committing a trial edit.
			for (int attempt = 0; attempt < 8; attempt++) {
				detail.setUnits(rate);
				long actual = getRemainingWork(null);
				if (actual == work) {
					exact = getWork(null) == work;
					break;
				}
				rate = actual < work ? Math.nextUp(rate) : Math.nextDown(rate);
				if (rate < 0D || !Double.isFinite(rate)) break;
			}
		} finally {
			if (!exact || edit) detail = before;
		}
		if (exact && edit) forceUnits(rate);
		return exact;
	}

	public void forceUnits(double units) {
		requireKnownWorkDistribution();
		AssignmentDetail importedProfiles = detail.hasImportedTimephasedWork() ? cloneDetail() : null;
		long importedActualWork = importedProfiles == null ? 0L : getActualWork(null);
		withImportedProfilesPreserved(() -> newDetail().setUnits(units));
		restoreImportedProfilesAfterScheduleEdit(importedProfiles, importedActualWork);
	}
	public void doAddService(Object eventSource) {
		AssignmentService.getInstance().connect(this,eventSource);
	}

	public void doRemoveService(Object eventSource) {
		AssignmentService.getInstance().remove(this,eventSource,true);
	}
	public void doUpdateService(Object eventSource) {
		getUnitsField().fireEvent(this,this,null); // need to update

	}
	@Override
	public Collection<AssociationList> getAssociationLists() {
		return List.of(((NormalTask) getTask()).getAssignments(), getResource().getAssignments());
	}
	public  boolean isDefault() {
		return getTask() == NormalTask.getUnassignedInstance()
		|| getResource() == ResourceImpl.getUnassignedInstance();
	}
	public boolean isReadOnlyUnits(FieldContext fieldContext) {
		return hasHistoricalFlatWork();
	}


	//Costs and earned value
	public double acwp(long start, long end) {
		if (!isInRange(start,end))
			return NO_VALUE_DOUBLE;
		Query query = Query.getInstance();
		SelectFrom clause = SelectFrom.getInstance().whereInRange(Math.max(start,detail.effectiveBaselineStart()),Math.min(end,getCompletedOrStatusDate()));
		query.selectFrom(clause)
			.action(cost(clause,false))
			.execute();
		return ((DoubleValue)query.getActionVisitor()).getValue();
	}

	public double bcws(long start, long end) {
		if (!isInRange(start,end))
			return NO_VALUE_DOUBLE;

		if (AdvancedOption.getInstance().isEarnedValueFieldsCumulative())
			start = getStart(); // start from the beginning of the task and ignore the range start

		Query query = Query.getInstance();
		SelectFrom clause = SelectFrom.getInstance().whereInRange(Math.max(start,detail.effectiveBaselineStart()),Math.min(end,getStatusDate()));
		query.selectFrom(clause)
			.action(baselineData(COST,clause))
			.execute();
		return ((DoubleValue)query.getActionVisitor()).getValue();
	}

	public double efficiency() {
		Assignment baselineAssignment = detail.getBaselineAssignment();
		if (baselineAssignment == null)
			return 0.0D;

		long baselineWork = baselineAssignment.work();
		if (baselineWork == 0)
			return 0.0;
		long work = work();
		if (work == 0.0D)
			return 1.0D;
		return ((double)baselineWork)/work;

	}
	//[(Actual % of completion / Expected % of completion) of an activity for a given period] * Actual cost of activity
	public double bcwp(long start, long end) {
		if (!isInRange(start,end))
			return NO_VALUE_DOUBLE;
		end = Math.min(end,getStatusDate());
		if (end == 0)
			return 0.0D;
		if (AdvancedOption.getInstance().isEarnedValueFieldsCumulative())
			start = getStart(); // start from the beginning of the task and ignore the range start
		double cost = actualCost(start,end);
		if (cost == 0)
			return 0;
		return efficiency() * cost;
	}

	public double bac(long start, long end) {
		if (!isInRange(start,end))
			return NO_VALUE_DOUBLE;
		Query query = Query.getInstance();
		SelectFrom clause = SelectFrom.getInstance().whereInRange(start,end);
		query.selectFrom(clause)
			.action(baselineData(COST,clause))
			.execute();
		return ((DoubleValue)query.getActionVisitor()).getValue();
	}

	public double cost(long start, long end) {
		return cost(start, end, false);
	}

	private double cost(long start, long end, boolean overtimeOnly) {
		if (!isInRange(start, end))
			return NO_VALUE_DOUBLE;
		return evaluateCost(SelectFrom.getInstance().whereInRange(start, end), overtimeOnly);
	}

	private double evaluateCost(SelectFrom clause, boolean overtimeOnly) {
		AssignmentFieldFunctor component = cost(clause, false, overtimeOnly);
		Query.getInstance().selectFrom(clause).action(component).execute();
		// Prorated amounts come from each rated work interval. Non-prorated amounts
		// use the same ValueAtInstant/window evaluation for either component.
		return overtimeOnly && component instanceof CostFunctor breakdown
			? breakdown.getOvertimeValue() : component.getValue();
	}

	public long work(long start, long end) {
		ImportedAggregateWork aggregate = recordedTotals();
		if (aggregate != null)
			return FieldContext.isScalar(start, end) ? aggregate.workMillis() : NO_VALUE_LONG;
		if (!isInRange(start,end))
			return NO_VALUE_LONG;
		Query query = Query.getInstance();
		SelectFrom clause = SelectFrom.getInstance().whereInRange(start,end);
		query.selectFrom(clause)
			.action(work(clause))
			.execute();
		return (long) ((DoubleValue)query.getActionVisitor()).getValue();

	}
	public double actualCost(long start, long end) {
		return actualCost(start, end, false);
	}

	private double actualCost(long start, long end, boolean overtimeOnly) {
		if (!isInRange(start, end))
			return NO_VALUE_DOUBLE;
		return evaluateCost(SelectFrom.getInstance().whereInRange(
			Math.max(start, detail.getStart()), Math.min(end, getStop())), overtimeOnly);
	}

	public long actualWork(long start, long end) {
		ImportedAggregateWork aggregate = recordedTotals();
		if (aggregate != null)
			return FieldContext.isScalar(start, end) ? aggregate.actualWorkMillis() : NO_VALUE_LONG;
		if (!isInRange(start,end))
			return NO_VALUE_LONG;
		if (!isLabor())
			return 0;
		Query query = Query.getInstance();
		long queryStart = Math.max(start, detail.getStart());
		long queryEnd = Math.min(end, detail.hasImportedTimephasedWork() ? detail.getFinish() : getStop());
		SelectFrom clause = SelectFrom.getInstance().whereInRange(queryStart, queryEnd);
		query.selectFrom(clause)
			.action(work(clause, ACTUAL_WORK))
			.execute();
		return (long) ((DoubleValue)query.getActionVisitor()).getValue();
	}

	public long remainingWork(long start, long end) {
		ImportedAggregateWork aggregate = recordedTotals();
		if (aggregate != null)
			return FieldContext.isScalar(start, end) ? aggregate.remainingWorkMillis() : NO_VALUE_LONG;
		if (!isInRange(start,end))
			return NO_VALUE_LONG;
		if (!isLabor())
			return 0;
		Query query = Query.getInstance();
		long queryStart = Math.max(start, detail.hasImportedTimephasedWork() ? detail.getStart() : detail.getStop());
		SelectFrom clause = SelectFrom.getInstance().whereInRange(queryStart, Math.min(end, getEnd()));
		query.selectFrom(clause)
			.action(work(clause, REMAINING_WORK))
			.execute();
		return (long) ((DoubleValue)query.getActionVisitor()).getValue();
	}

	public double baselineCost(long start, long end) {

		Query query = Query.getInstance();
		SelectFrom clause = SelectFrom.getInstance().whereInRange(start,end);
		query.selectFrom(clause)
			.action(baselineData(COST,clause))
			.execute();
		return ((DoubleValue)query.getActionVisitor()).getValue();
	}


	public long baselineWork(long start, long end) {
		if (!isLabor())
			return 0;
		Query query = Query.getInstance();
		SelectFrom clause = SelectFrom.getInstance().whereInRange(start,end);
		query.selectFrom(clause)
			.action(baselineData(WORK,clause))
			.execute();
		return (long) ((DoubleValue)query.getActionVisitor()).getValue();
	}


	private boolean isFieldHidden(FieldContext fieldContext) {
		return fieldContext != null && !isInRange(fieldContext.getStart(),fieldContext.getEnd());
	}

	private boolean isEarnedValueFieldHidden(FieldContext fieldContext) {
		if (isFieldHidden(fieldContext))
			return true;
		return getStatusDate() < fieldContext.getStart();
	}

	private boolean isBaselineFieldHidden(int numBaseline,FieldContext fieldContext) {
		 Assignment baselineAssignment = getBaselineAssignment(Integer.valueOf(numBaseline), false);
		 if (baselineAssignment == null)
			 return true;

		 if (fieldContext == null) // the baseline exists, but no time range
			 return false;
		 return (fieldContext.getStart() >= baselineAssignment.getFinish() || fieldContext.getEnd() <= baselineAssignment.getStart());
	}

	/***************************************************************************************
	 * Time Distributed Fields
	 **************************************************************************************/


	public boolean fieldHideCost(FieldContext fieldContext) {
		return isFieldHidden(fieldContext);
	}
	public boolean fieldHideWork(FieldContext fieldContext) {
		ImportedAggregateWork aggregate = recordedTotals();
		return isFieldHidden(fieldContext) || aggregate != null && (FieldContext.hasInterval(fieldContext)
			|| aggregate.work() == null && (aggregate.actualWork() == null || aggregate.remainingWork() == null));
	}
	public boolean fieldHideActualCost(FieldContext fieldContext) {
		return isFieldHidden(fieldContext);
	}
	public boolean fieldHideActualWork(FieldContext fieldContext) {
		ImportedAggregateWork aggregate = recordedTotals();
		return isFieldHidden(fieldContext) || aggregate != null && (FieldContext.hasInterval(fieldContext)
			|| aggregate.actualWork() == null && (aggregate.work() == null || aggregate.remainingWork() == null));
	}
	public boolean fieldHideRemainingWork(FieldContext fieldContext) {
		ImportedAggregateWork aggregate = recordedTotals();
		return aggregate != null && (isFieldHidden(fieldContext) || FieldContext.hasInterval(fieldContext)
			|| aggregate.remainingWork() == null && (aggregate.work() == null || aggregate.actualWork() == null));
	}
	public boolean fieldHideBaselineCost(int numBaseline, FieldContext fieldContext) {
		return isBaselineFieldHidden(numBaseline,fieldContext);
	}
	public boolean fieldHideBaselineWork(int numBaseline, FieldContext fieldContext) {
		return isBaselineFieldHidden(numBaseline,fieldContext);
	}
	public boolean fieldHideAcwp(FieldContext fieldContext) {
		return isFieldHidden(fieldContext);
	}
	public boolean fieldHideBac(FieldContext fieldContext) {
		return isFieldHidden(fieldContext);
	}
	public boolean fieldHideBcwp(FieldContext fieldContext) {
		return isEarnedValueFieldHidden(fieldContext);
	}
	public boolean fieldHideBcws(FieldContext fieldContext) {
		return isEarnedValueFieldHidden(fieldContext);
	}
	public boolean fieldHideCv(FieldContext fieldContext) {
		return isFieldHidden(fieldContext);
	}
	public boolean fieldHideSv(FieldContext fieldContext) {
		return isFieldHidden(fieldContext);
	}
	public boolean fieldHideEac(FieldContext fieldContext) {
		return isFieldHidden(fieldContext);
	}
	public boolean fieldHideVac(FieldContext fieldContext) {
		return isFieldHidden(fieldContext);
	}
	public boolean fieldHideCpi(FieldContext fieldContext) {
		return isFieldHidden(fieldContext);
	}
	public boolean fieldHideSpi(FieldContext fieldContext) {
		return isFieldHidden(fieldContext);
	}
	public boolean fieldHideCvPercent(FieldContext fieldContext) {
		return isFieldHidden(fieldContext);
	}
	public boolean fieldHideSvPercent(FieldContext fieldContext) {
		return isFieldHidden(fieldContext);
	}
	public boolean fieldHideTcpi(FieldContext fieldContext) {
		return isFieldHidden(fieldContext);
	}


	public double getCost(FieldContext fieldContext) {
		return costFacade.getCost(fieldContext);
	}
	public long work() {
		return work(FieldContext.defaultStart,FieldContext.defaultEnd);
	}
	public long getWork(FieldContext fieldContext) {
		return timeFacade.getWork(fieldContext);
	}

	@Override
	public long getCumulativeWork(FieldContext fieldContext) {
		return timeFacade.getCumulativeWork(fieldContext);
	}
	public double getActualCost(FieldContext fieldContext) {
		return actualCost(FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public long getActualWork(FieldContext fieldContext) {
		return actualWork(FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public long getRemainingWork(FieldContext fieldContext) {
		return timeFacade.getRemainingWork(fieldContext);
	}

	public long getRemainingWork() {
		return timeFacade.getRemainingWork();
	}
	public double getBaselineCost(int numBaseline, FieldContext fieldContext) {
		return baselineCost(FieldContext.start(fieldContext),FieldContext.end(fieldContext));	}
	public long getBaselineWork(int numBaseline, FieldContext fieldContext) {
		return baselineWork(FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
/***************************************************************************************
 * Earned Value Fields
 **************************************************************************************/
	public double getAcwp(FieldContext fieldContext) {
		return acwp(FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public double getBac(FieldContext fieldContext) {
		return bac(FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public double getBcwp(FieldContext fieldContext) {
		return bcwp(FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public double getBcws(FieldContext fieldContext) {
		return bcws(FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public double getCv(FieldContext fieldContext) {
		return EarnedValueCalculator.getInstance().cv(this,FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public double getSv(FieldContext fieldContext) {
		return EarnedValueCalculator.getInstance().sv(this,FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public double getEac(FieldContext fieldContext) {
		return EarnedValueCalculator.getInstance().eac(this,FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public double getVac(FieldContext fieldContext) {
		return EarnedValueCalculator.getInstance().vac(this,FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public double getCpi(FieldContext fieldContext) {
		return EarnedValueCalculator.getInstance().cpi(this,FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public double getSpi(FieldContext fieldContext) {
		return EarnedValueCalculator.getInstance().spi(this,FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public double getCsi(FieldContext fieldContext) {
		return EarnedValueCalculator.getInstance().csi(this,FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public double getCvPercent(FieldContext fieldContext) {
		return EarnedValueCalculator.getInstance().cvPercent(this,FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public double getSvPercent(FieldContext fieldContext) {
		return EarnedValueCalculator.getInstance().svPercent(this,FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public double getTcpi(FieldContext fieldContext) {
		return EarnedValueCalculator.getInstance().tcpi(this,FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}

	/**
	 * @return
	 */
	public Date getCreated() {
		return created;
	}
	/**
	 * @return
	 */
	public long getId() {
		return hasKey.getId();
	}
	/**
	 * @return
	 */
	public String getName() {
		return "" + getLeft() + " " + getRight();
	}
	/**
	 * @param context
	 * @return
	 */
	public String getName(FieldContext context) {
		if (context==null) return "???"; //fix
		if (context.isLeftAssociation())
			return getRight().toString();
		else
			return getLeft().toString();
	}
	/**
	 * @return
	 */
	public long getUniqueId() {
		return hasKey.getUniqueId();
	}
	/**
	 * @param created
	 */
	public void setCreated(Date created) {
		this.created = created;
		if (hasKey != null) hasKey.setCreated(created);
	}
	/**
	 * @param id
	 */
	public void setId(long id) {
		hasKey.setId(id);
	}
	/**
	 * @param name
	 */
	public void setName(String name) {
		hasKey.setName(name);
	}
	/**
	 * @param id
	 */
	public void setUniqueId(long id) {
		hasKey.setUniqueId(id);
	}
	public Document getDocument() {
		return getProject();
	}
	public Document getDocument(boolean leftObject) {
		return (leftObject)?getTask().getDocument():getResource().getDocument();
	}

	public Query workQuery() {
		Query query = Query.getInstance();
		SelectFrom clause = SelectFrom.getInstance();
		query.selectFrom(clause)
			.action(work(clause));
		return query;
	}

	public void calcDataBetween(Object type, HasStartAndEnd generator, CalculatedValues values) {
		SelectFrom clause = SelectFrom.getInstance();
		AssignmentFieldFunctor dataFunctor = getDataSelect(type,clause,false);
		calcDataBetween(dataFunctor,clause,generator,values);
	}

	public static void calcResourceAvailabilityBetween(Resource resource, HasStartAndEnd generator, CalculatedValues values) {
		SelectFrom clause = SelectFrom.getInstance();
		AssignmentFieldFunctor dataFunctor = resourceAvailability(clause,resource);
		calcDataBetween(dataFunctor,clause,generator,values);
	}

	public static void calcDataBetween(AssignmentFieldFunctor dataFunctor, SelectFrom clause, HasStartAndEnd generator, CalculatedValues values) {
		if (generator != null)
			clause.whereInRange(generator.getStart(),generator.getEnd()); // automatically also adds a generator to limit range

		CalculatedValuesFunctor visitor = CalculatedValuesFunctor.getInstance(dataFunctor,values, (TimeIteratorGenerator)generator);

		Query query = Query.getInstance();
		query.selectFrom(clause);
		if (generator instanceof TimeIteratorGenerator iteratorGenerator) {
			query.groupBy(iteratorGenerator)
				 .action(visitor);
		} else {
			clause.select(visitor); // replaces other one
		}
		query.execute();
	}

	public long getResourceAvailability() {
		return detail.getResourceAvailability();
	}


	public Collection childrenToRollup() {
		return Collections.emptyList();
	}
	public double getMostLoadedAssignmentUnits() {
		return getUnits();
	}

	/**
	 * @return
	 */

	public void makeContourPersonal() {
		Object type = WORK;
		ContourBucketIntervalGenerator contourGenerator = contourGeneratorInstance(type); //contour
		PersonalContourMaker contourBuilder = PersonalContourMaker.getInstance(this, contourGenerator);
		Query.getInstance()
			.selectFrom(SelectFrom.getInstance()
						.select(contourBuilder)
						.from(contourGenerator)
						.all())
			.execute();

		newDetail().setContour(type,contourBuilder.getList());
		detail.recalculateDuration();
	}


/**
 * Clone the detail and set it
 * @return cloned assignment detail
 */	private AssignmentDetail newDetail() {
			requireEditableSchedule();
			detail = cloneDetail();
			if (importedProfile.dropsTimephasedWorkOnEdit())
				detail.clearImportedTimephasedWork();
			if (getTask() != null)
				getTask().setDirty(true);
			setDirty(true);
				return detail;
		}

	private AssignmentDetail cloneDetail() {
		return (AssignmentDetail) detail.clone();
	}


	public long getElapsedDuration() {
		return detail.getElapsedDuration();
	}
	public long getDuration() {
		return detail.getDuration();
	}
	public double getPercentComplete() {
		if (hasHistoricalFlatWork()) {
			ImportedAggregateWork totals = recordedTotals();
			return totals.workMillis() > 0L ? (double) totals.actualWorkMillis() / totals.workMillis() : 0D;
		}
		return detail.getPercentComplete();
	}
	public void setPercentComplete(double percentComplete) {
		requireKnownWorkDistribution();
		newDetail().setPercentComplete(percentComplete);
	}
	public long getEnd() {
		return hasHistoricalFlatWork() ? detail.historicalFlatWork.finish() : detail.getEnd();
	}
	public void setEnd(long end) {
		requireEditableSchedule();
		detail.setEnd(end);
		clearImportedBaselineValuesForBaselineMutation();
	}
	public long getActualStart() {
		ImportedAggregateWork aggregate = recordedTotals();
		return aggregate == null ? detail.getActualStart() : aggregate.actualStart() == null ? 0L : aggregate.actualStart();
	}
	public void setActualStart(long actualStart) {
		requireKnownWorkDistribution();
		newDetail().setActualStart(actualStart);
	}
	public void setRemainingDuration(long remainingDuration) {
		newDetail().setRemainingDuration(remainingDuration);
	}
	public long getActualFinish() {
		ImportedAggregateWork aggregate = recordedTotals();
		return aggregate == null ? detail.getActualFinish() : aggregate.actualFinish() == null ? 0L : aggregate.actualFinish();
	}
	public void setActualFinish(long actualFinish) {
		requireKnownWorkDistribution();
		newDetail().setActualFinish(actualFinish);
	}
	public long getResume() {
		return detail.getResume();
	}
	public long getActualDuration() {
		return detail.getActualDuration();
	}
	public void setActualDuration(long actualDuration) {
		newDetail().setActualDuration(actualDuration);
	}

	public long getRemainingDuration() {
		return detail.getRemainingDuration();
	}

	public void setResume(long resume) {
		newDetail().setResume(resume);
	}
	public long getStop() {
		return detail.getStop();
	}
	public void setStop(long stop) {
		requireEditableSchedule();
		if (stop < getStart()) // make sure in assignment's range
			stop = getStart();
		else if (stop > getEnd())
			stop = getEnd();
		long currentStop = getStop();
		if (currentStop == stop)
			return;
		if (stop < currentStop) // if uncompleting
			newDetail().removeFillerAfter(stop);
		if (currentStop > 0 && getDependencyStart() > currentStop && getDependencyStart() < stop) {// if setting stop incorporates split due to dependency
			makeContourPersonal();

		}
		newDetail().setStop(stop);
		clearImportedBaselineValuesForBaselineMutation();
	}
	public void clearDuration() {
		newDetail().clearDuration();
	}


	public long getDependencyStart() {
		return detail.getDependencyStart();
	}
	public void setDependencyStart(long dependencyStart) {
		detail.setDependencyStart(dependencyStart);
	}

	//for gantt bar formula
	//probably to add in a common interface with task
	public boolean isNormal() {
		return false;
	}
	public boolean isCritical() {
		return false;
	}
	public boolean isSummary() {
		return false;
	}
	public boolean isMilestone() {
		return false;
	}
	public boolean isAssignment() {
		return true;
	}

	public void setTaskSchedule(TaskSchedule taskSchedule) {
		newDetail().setTaskSchedule(taskSchedule);
	}

	public boolean inProgress() {
		double percentComplete = getPercentComplete();
		return (percentComplete > 0.0D
				&& percentComplete < 1.0D);
	}

	public boolean isComplete() {
		return getPercentComplete() == 1.0D;
	}
	public boolean isUnstarted() {
		return getPercentComplete() == 0.0D;
	}
	public boolean isMine() {
		return getResource().isMe();
	}

	private void writeObject(ObjectOutputStream s) throws IOException {
	    s.defaultWriteObject();
	    hasKey.serialize(s);
	}
	private void readObject(ObjectInputStream s) throws IOException, ClassNotFoundException  {
	    s.defaultReadObject();
	    hasKey=HasKeyImpl.deserialize(s,this);
	    initializeFacades();
	    importedProfile = new AssignmentImportedProfile();
	    timesheet = AssignmentTimesheetState.deserialized();
	    // Issue #227: old .pod files deserialize `created` as null; keep the
	    // previous regenerated behavior so they still load.
	    if (created == null) created = new Date();
	    if (hasKey != null) hasKey.setCreated(created);
	}
	private void initializeFacades() {
		timeFacade = new TimeFacade();
		costFacade = new CostFacade();
		contourFacade = new ContourFacade();
		snapshotFacade = new SnapshotFacade();
	}

	public Object clone(){
		try {
			Assignment a=(Assignment)super.clone();
			a.hasKey=new HasKeyImpl(true,a);
			a.initializeFacades();
			a.timesheet = timesheet.copy();
			a.setName(getName());
			a.importedProfile = importedProfile.copy();
			a.detail=a.cloneDetail();
			a.levelingProjection = false;
			return a;
		} catch (CloneNotSupportedException e) {
			throw new InternalError();
		}
	}
	public Object cloneWithTask(Task task){
		Assignment a=(Assignment)clone();
		a.detail.setTask(task);
		return a;
	}
	public Object cloneWithResource(Resource resource){
		Assignment a=(Assignment)clone();
		a.detail.setResource(resource);
		return a;
	}
	public Object cloneWithResourceAndTask(Resource resource,Task task){
		Assignment a=(Assignment)clone();
		a.detail.setResource(resource);
		a.detail.setTask(task);
		return a;
	}

	public void convertToBaselineAssignment(boolean useDefaultCalendar) {
		detail.convertToBaselineAssignment(useDefaultCalendar);
	}

	/** Returns whether this assignment is a detached baseline assignment profile. */
	public boolean isBaselineAssignment() {
		return detail.isBaseline();
	}

	/**
	 * Imports scalar values into a baseline assignment without applying the
	 * current task's scheduling rule to its baseline work.
	 */
	public void importBaselineValues(Long start, Long finish, Long work) {
		if (!detail.isBaseline())
			throw new IllegalStateException("Baseline values can only be imported into a baseline assignment");
		if (start != null && finish != null && finish.longValue() < start.longValue())
			throw new IllegalArgumentException("Invalid baseline assignment dates");
		AssignmentDetail candidate = (AssignmentDetail) detail.clone();
		candidate.importBaselineValues(start, finish, work);
		detail = candidate;
	}

	/** Scalar baseline values kept separately when the source has no task-level baseline anchor. */
	public record BaselineValues(Long start, Long finish, Long work) {
	}

	/**
	 * Imports an assignment baseline in the model representation supported by its task.
	 * The transient values retain the source's nullable scalar fields, while an existing
	 * task snapshot also receives a baseline assignment for scheduling calculations.
	 */
	public void importBaselineValues(int slot, Long start, Long finish, Long work) {
		checkBaselineSlot(slot);
		validateBaselineValues(start, finish, work);
		if (start == null && finish == null && work == null) {
			clearBaselineValues(slot);
			return;
		}
		Integer baselineId = Integer.valueOf(slot);
		if (detail.getTask().getSnapshot(baselineId) == null) {
			storeImportedBaselineValues(baselineId, start, finish, work);
			return;
		}
		Assignment baseline = detail.getTask().getBaselineAssignment(getResource(), baselineId, true);
		com.microproject.model.task.TaskSnapshot snapshot =
			(com.microproject.model.task.TaskSnapshot) detail.getTask().getSnapshot(baselineId);
		TaskSchedule snapshotSchedule = snapshot.getCurrentSchedule();
		if (snapshotSchedule != null && (snapshotSchedule.getStart() != 0L || snapshotSchedule.getEnd() != 0L))
			baseline.setTaskSchedule(snapshotSchedule);
		baseline.importBaselineValues(start, finish, work);
		storeImportedBaselineValues(baselineId, start, finish, work);
	}

	private void storeImportedBaselineValues(Integer baselineId, Long start, Long finish, Long work) {
		importedProfile.putBaselineValues(baselineId.intValue(), start, finish, work);
	}

	/** Returns the anchored baseline assignment values or assignment-only imported scalar values. */
	public BaselineValues getBaselineValues(int slot) {
		checkBaselineSlot(slot);
		Integer baselineId = Integer.valueOf(slot);
		BaselineValues imported = importedProfile.baselineValues(slot);
		if (imported != null)
			return imported;
		Assignment baseline = detail.getTask().getBaselineAssignment(getResource(), baselineId, false);
		if (baseline != null) {
			Long start = baseline.getStart() == 0L ? null : Long.valueOf(baseline.getStart());
			Long finish = baseline.getFinish() == 0L ? null : Long.valueOf(baseline.getFinish());
			long work = baseline.getWork(null);
			if (start == null && finish == null && work == 0L)
				return null;
			return new BaselineValues(start,
				finish, Long.valueOf(work));
		}
		return null;
	}

	/** Returns the imported scalar values independently of the anchored snapshot. */
	public BaselineValues getImportedBaselineValues(int slot) {
		checkBaselineSlot(slot);
		return importedProfile.baselineValues(slot);
	}

	/** Restores imported scalar metadata without changing the anchored task snapshot. */
	public void restoreImportedBaselineValues(int slot, BaselineValues values) {
		checkBaselineSlot(slot);
		if (values == null) clearImportedBaselineValues(slot);
		else storeImportedBaselineValues(Integer.valueOf(slot), values.start(), values.finish(), values.work());
	}

	/** Removes imported scalar presence data after a task snapshot replaces that slot. */
	public void clearImportedBaselineValues(int slot) {
		checkBaselineSlot(slot);
		importedProfile.dropBaselineValues(slot);
	}

	private void clearImportedBaselineValuesForBaselineMutation() {
		if (!detail.isBaseline() || !(detail.getTask() instanceof com.microproject.model.task.NormalTask task))
			return;
		com.microproject.model.resource.Resource resource = getResource();
		for (int slot = 0; slot <= 10; slot++) {
			com.microproject.model.task.TaskSnapshot snapshot =
				(com.microproject.model.task.TaskSnapshot) task.getSnapshot(Integer.valueOf(slot));
			if (snapshot != null && snapshot.findAssignment(resource) == this) {
				Assignment current = task.findAssignment(resource);
				if (current != null && current != this)
					current.clearImportedBaselineValues(slot);
			}
		}
	}

	/** Clears the values for one baseline slot without creating a task snapshot. */
	public void clearBaselineValues(int slot) {
		checkBaselineSlot(slot);
		Integer baselineId = Integer.valueOf(slot);
		clearImportedBaselineValues(slot);
		com.microproject.model.task.TaskSnapshot snapshot =
			(com.microproject.model.task.TaskSnapshot) detail.getTask().getSnapshot(baselineId);
		if (snapshot != null) {
			Assignment baseline = snapshot.findAssignment(getResource());
			if (baseline != null)
				snapshot.removeAssignment(baseline);
		}
	}

	private static void checkBaselineSlot(int slot) {
		if (slot < 0 || slot > 10)
			throw new IllegalArgumentException("Baseline slot must be between 0 and 10");
	}

	private static void validateBaselineValues(Long start, Long finish, Long work) {
		if (start != null && finish != null && finish.longValue() < start.longValue())
			throw new IllegalArgumentException("Invalid baseline assignment dates");
		if (work != null && work.longValue() < 0L)
			throw new IllegalArgumentException("Baseline work must be nonnegative");
	}


	/**
	 * See if assignment duration is empty
	 * @return
	 */
    public boolean hasDuration() {
    	return detail.hasDuration();
    }

    public void setRemainingWork(long remainingWork, FieldContext fieldContext) {
		requireKnownWorkDistribution();
		applyRemainingWork(remainingWork, fieldContext, () -> timeFacade.setRemainingWork(remainingWork, fieldContext));
	}

	/** Applies imported remaining milliseconds on top of the restored actual work. */
	public void setImportedRemainingWorkMillis(long remainingWorkMillis) {
		setImportedRemainingWorkMillis(remainingWorkMillis, false);
	}

	/** Uses the same source contour as the preceding imported work pass. */
	public void setImportedRemainingWorkMillis(long remainingWorkMillis, boolean customWorkContour) {
		requireKnownWorkDistribution();
		applyRemainingWork(remainingWorkMillis, null,
			() -> applyImportedWorkMillis(Math.addExact(getActualWork(null), remainingWorkMillis), customWorkContour));
	}

	private void applyRemainingWork(long remainingWork, FieldContext fieldContext, Runnable edit) {
		if (detail.hasImportedTimephasedWork() && !FieldContext.hasInterval(fieldContext)) {
			AssignmentDetail importedProfiles = cloneDetail();
			long importedActualWork = getActualWork(null);
			long targetWork = Math.addExact(importedActualWork, Duration.millis(remainingWork));
			withImportedProfilesPreserved(edit);
			restoreImportedProfilesAfterScheduleEdit(importedProfiles, importedActualWork, targetWork);
			return;
		}
		edit.run();
	}

	/** Duration-dependent one-time charges cannot be recomputed as recorded hourly cost. */
	boolean supportsRecordedCostHandover() {
		if (detail.getCostContour().isPersonal()) return false;
		// The actual-cost calculation uses the native work contour over the actual window,
		// not the separate imported actual profile. A paid imported profile can overlap
		// planned work in that window; recomputing it can rewrite the amount already charged.
		if (hasImportedTimephasedWork() && getActualCost(null) != 0D) return false;
		if ((!isTemporal() || !isProratedCost()) && getCost(null) != 0D) return false;
		CostRateIndex.Kind table = getCostRateIndexKind();
		if (table == null) return false;
		long start = getStart();
		long end = getEnd();
		for (Object entry : getResource().getCostRateTable(table).getList()) {
			if (entry instanceof CostRate rate && rate.getCostPerUse() != 0D
					&& rate.getStart() < end && start < rate.getEnd()) return false;
		}
		return true;
	}

	/** Leaves the source allocation as history when its remaining work moves elsewhere. */
	void retainOnlyRecordedWorkForResourceMove() {
		if (detail.hasImportedTimephasedWork()) {
			withImportedProfilesPreserved(() -> newDetail().retainOnlyImportedActualWork());
		} else {
			// Keep the actual rate and existing work contour up to Stop. A fixed-duration
			// setWork(actual) would try to resize remaining work with a zero multiplier.
			AssignmentDetail historical = newDetail();
			historical.adjustRemainingDuration(0L);
			historical.setPercentComplete(1D);
		}
	}

	private void restoreImportedProfilesAfterScheduleEdit(AssignmentDetail importedProfiles, long actualWork) {
		if (importedProfiles == null) return;
		long totalWork = getWork(null);
		restoreImportedProfilesAfterScheduleEdit(importedProfiles, actualWork, totalWork);
	}

	private void restoreImportedProfilesAfterScheduleEdit(AssignmentDetail importedProfiles, long actualWork, long totalWork) {
		if (importedProfiles == null) return;
		if (totalWork < actualWork)
			throw new IllegalArgumentException("Schedule edit reduced total work below imported actual work");
		detail.restoreImportedTimephasedWorkScaledFrom(importedProfiles, actualWork, totalWork - actualWork, getDuration());
		detail.rebuildImportedTotalWorkContour(getDuration());
	}

	private void withImportedProfilesPreserved(Runnable mutation) {
		importedProfile.preserveTimephasedWorkDuring(mutation);
	}
	public boolean isReadOnlyWork(FieldContext fieldContext) {
		if (recordedTotals() != null) return true;
		if (fieldContext == null) {
			return isMaterial(); //// material resource assignments cannot have their total work modified
		}
		// see if there is some calendar time
		return !isActiveBetween(fieldContext.getStart(),fieldContext.getEnd());
	}

	public boolean isActiveBetween(long start, long end) {
		return getEffectiveWorkCalendar().compare(end,start,false) > 0;

	}
	public boolean isReadOnlyActualWork(FieldContext fieldContext) {
		return recordedTotals() != null;
	}
	public boolean isReadOnlyRemainingWork(FieldContext fieldContext) {
		return isReadOnlyWork(fieldContext);
	}


	public double getFixedCost(FieldContext fieldContext) {
		return 0;
	}
	public double getActualFixedCost(FieldContext fieldContext) {
		return 0;
	}
	public boolean fieldHideActualFixedCost(FieldContext fieldContext) {
		return true;
	}

	public double fixedCost(long start, long end) {
		return (getTask()).fixedCost(start,end);
	}

	public double actualFixedCost(long start, long end) {
		return (getTask()).actualFixedCost(start,end);
	}

	public void setFixedCost(double fixedCost, FieldContext fieldContext) {
	}


	public boolean isReadOnlyFixedCost(FieldContext fieldContext) {
		return true;
	}

	public boolean isLabor() {
		return getResource().isLabor();
	}
	public boolean isTemporal() {
		return detail.isTemporal();
	}

	/**
	 * @param timeUnit
	 */
	public void setRateUnit(int timeUnit) {
		detail.setRateUnit(timeUnit);
		getTask().updateCachedDuration(); // needed for checking if milestone - happens when changing units in dialog
	}

	public final Rate getRate() {
		return detail.getRate();
	}
	private int getTaskSchedulingType() {
		return ((NormalTask)getTask()).getSchedulingType();
	}

	public String valuesString() {
		return "Duration=" + DurationFormat.format(getDuration())
		+ " Work=" + DurationFormat.format(getWork(null))
		+ " Units=" + getUnits() + " contour=" + getWorkContour().toString(getDuration());

	}
	public final void setRate(Rate rate) {

		if (rate.isNonTemporal() == getRate().isNonTemporal()) { // normal case.  If a material resource is modified from temporal to non (or vice versa), just set the rate
			double old = getRate().getValue();
			if (rate.getValue() == old) // if no change
				return;
			long oldRemaining = getRemainingDuration();
			newDetail();
			double multiplier = rate.getValue() / old;
			if (getPercentComplete() > 0)
				makeContourPersonal();
			detail.adjustRemainingUnits(rate.getValue());
			if (SchedulingType.Kind.fromCode(getTaskSchedulingType()) != SchedulingType.Kind.FIXED_DURATION)
				detail.adjustRemainingDuration((long) (oldRemaining / multiplier));
		}
		detail.setRate(rate);

		getTask().updateCachedDuration(); // needed for checking if milestone

	}
	public double getRemainingCost(FieldContext fieldContext) {
		return costFacade.getRemainingCost(fieldContext);
	}

	public void invalidateAssignmentCalendar() {
		detail.invalidateAssignmentCalendar();
	}

	public boolean isSubproject() {
		return false;
	}

	public boolean isJustModified(){
		Task task=getTask();
		if (task==null) return false;
		else return task.isJustModified();
	}
	public boolean isInvalidIntersectionCalendar() {
		return detail.isInvalidIntersectionCalendar();
	}

	private void moveDelayToContour() {
		// Remove delay and add at beginning of contour
		long oldDelay = calcTotalDelay();
		if (oldDelay == 0)
			return;
		makeContourPersonal();
		setTotalDelay(0);
		setDurationMillis(getDurationMillis() + oldDelay);
		AbstractContour contour = PersonalContour.addEmptyBucket(getWorkContour(), oldDelay,false); // add empty space before
		newDetail().setWorkContour(contour);
	}
	private void extractDelayFromContour(PersonalContour newContour) {
		long delay = newContour.extractDelay(); // the case when adding 0 units at start
		if (delay > 0) {
			newDetail();
			detail.setDelay(delay);
		}
	}


	public void setComplete(boolean complete) {
		ScheduleUtil.setComplete(this,complete);
	}


	public String getProjectName() {
		return getOwningProject().getName();
	}


	public Project getProject() {
		return getTask().getProject();
	}


	public Project getOwningProject() {
		Project p = getTask().getOwningProject();
		if (p == null)
			p = getProject();
		return p;
	}


	/** The timesheet copy's state when there is one, otherwise this assignment's own state. */
	private AssignmentTimesheetState effectiveTimesheetState() {
		Assignment ts = getTimesheetAssignment();
		return ts != null ? ts.timesheet : timesheet;
	}

	public final int getTimesheetStatus() {
		return effectiveTimesheetState().status();
	}
	public final TimesheetStatus.Kind getTimesheetStatusKind() {
		return effectiveTimesheetState().statusKind();
	}
	public final void setTimesheetStatus(int timesheetStatus) {
		timesheet.setStatus(timesheetStatus);
	}
	public final void setTimesheetStatus(TimesheetStatus.Kind timesheetStatus) {
		timesheet.setStatus(timesheetStatus);
	}
	public final long getLastTimesheetUpdate() {
		return timesheet.lastUpdate();
	}
	public final void setLastTimesheetUpdate(long lastTimesheetUpdate) {
		timesheet.setLastUpdate(lastTimesheetUpdate);
	}
	public boolean isPendingTimesheetUpdate() {
		return effectiveTimesheetState().isValidated();
	}
	public String getTimesheetStatusName() {
		return TimesheetHelper.getStatusName(getTimesheetStatusKind());
	}

	public final boolean isTimesheetAssignment() {
		return timesheet.isTimesheetAssignment();
	}
	public final void setTimesheetAssignment(boolean timesheetAssignment) {
		timesheet.setTimesheetAssignment(timesheetAssignment);
	}

	public Assignment getTimesheetAssignment() {
		if (isTimesheetAssignment())
			return this;
		return detail.getBaselineAssignment(Snapshottable.TIMESHEET, false);
	}

	public long getTimesheetStart() {
		return getCachedStart().getTime();
	}

	public long getTimesheetFinish() {
		return getCachedEnd().getTime();
	}

	public boolean isTimesheetEditable() {
		return isTimesheetStatusNot(TimesheetStatus.Kind.INTEGRATED);
	}

	public boolean isTimesheetEntered() {
		return isTimesheetStatusNot(TimesheetStatus.Kind.ENTERED);
	}
	public boolean isTimesheetValidated() {
		return isTimesheetStatusNot(TimesheetStatus.Kind.VALIDATED);
	}
	public boolean isTimesheetRejected() {
		return isTimesheetStatusNot(TimesheetStatus.Kind.REJECTED);
	}

	@SuppressWarnings("unchecked")
	public boolean copyFieldsFromTimesheet(Collection<?> fieldArray) {
		Assignment ts = getTimesheetAssignment();
		if (!isValidatedTimesheetAssignment(ts)) // only incorporate validated data
			return false;
		Field.copyData((Collection<Field>) fieldArray,this,ts);
		return true;
	}

	public boolean applyTimesheet(Collection<?> fieldArray, long timesheetUpdateDate) {
		boolean updated = copyFieldsFromTimesheet(fieldArray);
		if (updated) {
			integrateTimesheetUpdate(timesheetUpdateDate);
		}
		return updated;
	}

	private void integrateTimesheetUpdate(long timesheetUpdateDate) {
		Assignment ts = getTimesheetAssignment();
		timesheet.markIntegrated(timesheetUpdateDate);
		ts.timesheet.markIntegrated(timesheetUpdateDate);
	}

	private boolean isTimesheetStatusNot(TimesheetStatus.Kind expectedStatus) {
		return effectiveTimesheetState().statusIsNot(expectedStatus);
	}

	private boolean isValidatedTimesheetAssignment(Assignment assignment) {
		return assignment != null && assignment.effectiveTimesheetState().isValidated();
	}
	public String getTimesheetStatusStyle() { // used for display style in web
		return TimesheetHelper.getTimesheetStatusStyle(getTimesheetStatusKind());
	}

	private transient boolean dirty=true;
	public boolean isDirty() {
		return dirty;
	}
	void restoreDirtyAfterRollback(boolean dirty) {
		this.dirty = dirty;
	}

	public void setDirty(boolean dirty) {
		this.dirty = dirty;
		if (dirty){
			Task task=getTask();
			if (task!=null) task.setDirty(true);
		}
	}


	public final Date getCachedEnd() {
		return cachedEnd;
	}


	public final void setCachedEnd(Date savedEnd) {
		this.cachedEnd = savedEnd;
	}


	public final Date getCachedStart() {
		return cachedStart;
	}


	public final void setCachedStart(Date savedStart) {
		this.cachedStart = savedStart;
	}


	public final int getWorkflowState() {
		return timesheet.workflowMask();
	}

	public final java.util.EnumSet<AssignmentWorkflowState.Kind> getWorkflowStateKinds() {
		return timesheet.workflowKinds();
	}


	public final void setWorkflowState(int workflowState) {
		timesheet.setWorkflowMask(workflowState);
	}

	public final void setWorkflowStateKinds(java.util.Set<AssignmentWorkflowState.Kind> workflowStateKinds) {
		timesheet.setWorkflowKinds(workflowStateKinds);
	}

	public void setTaskAndResource(Task task, Resource resource) {
		detail.setTask(task);
		detail.setResource(resource);
	}

	public long getDeadline() { // needed for indicators
		return 0;
	}


	public final long getEarliestStop() {
		return detail.getEarliestStop();
	}

	public final long getCompletedThrough() {
		return detail.getCompletedThrough();
	}


	public void setCompletedThrough(long completedThrough) {
		setStop(completedThrough);
	}
	public void replace(Object newOne, boolean leftObject) {
		if (leftObject)
			newDetail().setTask((Task) newOne);
		else
			newDetail().setResource((Resource)newOne);
	}
	public long getFinishOffset() {
		return EarnedValueCalculator.getInstance().getFinishOffset(this);
	}

	public long getStartOffset() {
		return EarnedValueCalculator.getInstance().getStartOffset(this);
	}


	public String getTimeUnitLabel() {
		return getResource().getTimeUnitLabel();
	}


	public boolean isMaterial() {
		return getResource().isMaterial();
	}

	public RateFormat getRateFormat() {
		return getResource().getRateFormat();
	}


	public ImageLink getBudgetStatusIndicator() {
		return EarnedValueCalculator.getInstance().getBudgetStatusIndicator(getCpi(null));
	}

	public ImageLink getScheduleStatusIndicator() {
		return EarnedValueCalculator.getInstance().getScheduleStatusIndicator(getSpi(null));
	}


	public Object backupDetail() {
		return snapshotFacade.backupDetail();
	}

	//use when updating only this assignment
	public void restoreDetail(Object source,Object detail,boolean isChild) {
		snapshotFacade.restoreDetail(source, detail, isChild);
	}

	public void restoreDetail(Object detail) {
		this.detail=(AssignmentDetail)detail;
	}

	public String getDelegatedToName() {
		return getTask().getDelegatedToName();
	}



	public boolean isLocal() {
		return true;
	}

	public void setLocal(boolean local) {
	}

	public boolean renumber(boolean localOnly){
		return hasKey.renumber(localOnly);
	}
    public int getCostRateIndex() {
    	return detail.getCostRateIndex();
    }

    @Override
    public CostRateIndex.Kind getCostRateIndexKind() {
		return detail.getCostRateIndexKind();
    }

    public void setCostRateIndex(int val) {
		newDetail().setCostRateIndex(val);
    }

    @Override
    public void setCostRateIndex(CostRateIndex.Kind val) {
		newDetail().setCostRateIndex(val);
    }

    public String getUniqueIdString() {
    	return getTask().getUniqueId() + "." + getResource().getUniqueId();
    }


	private final class TimeFacade {
		long getWork(FieldContext fieldContext) {
			long w = work(FieldContext.start(fieldContext), FieldContext.end(fieldContext));
			if (!isLabor()) {
				w = Duration.setAsNonTemporal(w);
			}
			return w;
		}

		long getCumulativeWork(FieldContext fieldContext) {
			long w = UsageDetailValues.cumulativeWork(Assignment.this, FieldContext.end(fieldContext));
			return isLabor() ? w : Duration.setAsNonTemporal(w);
		}

		long getRemainingWork(FieldContext fieldContext) {
			return remainingWork(FieldContext.start(fieldContext), FieldContext.end(fieldContext));
		}

		long getRemainingWork() {
			return getRemainingWork(null);
		}

		void setDuration(long duration) {
			adjustRemainingDuration(duration - getActualDuration(), false);
		}

		void adjustRemainingDuration(long newRemainingDuration, boolean doChildren) {
			newRemainingDuration = Duration.millis(newRemainingDuration);
			if (getUnits() == 0) {
				newRemainingDuration = 0;
			}
			newDetail().adjustRemainingDuration(newRemainingDuration);
		}

		void adjustRemainingWork(double multiplier, boolean doChildren) {
			if (getPercentComplete() > 0.0D) {
				makeContourPersonal();
			}
			newDetail().adjustRemainingWork(multiplier);
		}

		void adjustRemainingUnits(double newRemainingUnits, double oldRemainingUnits, boolean doChildren, boolean conserveTotalUnits) {
			if (!isTemporal()) {
				return;
			}
			oldRemainingUnits = getRemainingUnits();
			NormalTask task = (NormalTask) getTask();
			if (doChildren) {
				task.getSchedulingRule().adjustRemainingUnits(Assignment.this, newRemainingUnits,
					oldRemainingUnits, false, false);
			} else {
				if (getPercentComplete() > 0.0D) {
					makeContourPersonal();
				}
				newDetail().adjustRemainingUnits(newRemainingUnits);
			}
		}

		void setWork(long work, FieldContext context) {
			setWorkMillis(enteredWorkMillis(work), context);
		}

		private long enteredWorkMillis(long work) {
			int inputUnit = Duration.getType(work);
			work = Duration.millis(work);
			if (isLabor() && work < 60000 && (inputUnit == TimeUnit.NONE || inputUnit == TimeUnit.NON_TEMPORAL)) {
				work = (long) (work * Duration.timeUnitFactor(TimeUnit.HOURS));
			}
			return work;
		}

		void setWorkMillis(long work, FieldContext context) {
			long remainingWork = work - getActualWork(null);
			WorkCalendar cal = getEffectiveWorkCalendar();
			if (!FieldContext.hasInterval(context)) {
				long currentRemainingWork = Duration.millis(getWork(context)) - Duration.millis(getActualWork(context));
				boolean zeroWorkNoOp = work == 0L && currentRemainingWork == 0L
						&& Duration.millis(getActualWork(context)) == 0L;
				if (currentRemainingWork == 0 && remainingWork == 0 && !zeroWorkNoOp)
					adjustRemainingUnits(0, 0, true, false);
				else if (!zeroWorkNoOp) {
					if (SchedulingType.Kind.fromCode(getTaskSchedulingType()) == SchedulingType.Kind.FIXED_UNITS)
						adjustRemainingDuration(detail.calcRemainingDurationForTotalWork(work), false);
					else if (SchedulingType.Kind.fromCode(getTaskSchedulingType()) == SchedulingType.Kind.FIXED_DURATION && currentRemainingWork > 0)
						// A fixed-duration task keeps its dates: revised work changes the units (#2487).
						// adjustRemainingWork would scale the duration and the units inversely and keep the work.
						FixedDuration.getInstance().adjustRemainingWork(Assignment.this, remainingWork, currentRemainingWork, false);
					else
						newDetail().adjustRemainingDuration(remainingWork);
				}
			} else {
				long start = cal.adjustInsideCalendar(context.getStart(), false);
				long end = cal.adjustInsideCalendar(context.getEnd(), true);
				if (end > start)
					setWorkInterval(start, end, work);
				if (getRate().getValue() == 0.0D) {
					double rate = ((double) work) / cal.compare(end, start, false);
					forceUnits(rate);
				}
			}
		}

		void setRemainingWork(long remainingWork, FieldContext fieldContext) {
			if (!FieldContext.hasInterval(fieldContext)) {
				setWorkMillis(Math.addExact(getActualWork(null), enteredWorkMillis(remainingWork)), fieldContext);
			} else {
				setActualWork(getWork(fieldContext) - Duration.millis(remainingWork), fieldContext);
			}
		}

		boolean addWorkingTimeIfRequired(long work, FieldContext context, boolean actual) {
			WorkCalendar cal = getEffectiveWorkCalendar();
			long start = cal.adjustInsideCalendar(context.getStart(), false);
			long end = cal.adjustInsideCalendar(context.getEnd(), true);
			if (work != 0 && !verifyBounds(start, end))
				return false;

			if (end <= start && work != 0) {
				start = context.getStart();
				end = context.getEnd();
				addCalendarTime(start, end);
				cal = getEffectiveWorkCalendar();
				if (actual && getTask().getActualStart() == 0) {
					long taskStart = cal.adjustInsideCalendar(start, false);
					((NormalTask) getTask()).setActualStartNoEvent(taskStart);
				}
				long addedDuration = cal.compare(end, start, false);
				shift(start, end, addedDuration);
				getTask().recalculateLater(this);
			}
			return true;
		}

		void makeFlatIfPossible() {
			if (getWorkContour().isPersonal()) {
				detail.recalculateDuration();
				detail.setWorkContour(((PersonalContour) getWorkContour()).convertToFlatIfPossible());
			}
		}

		void setActualWork(long actualWork, FieldContext fieldContext) {
			long workValue = Duration.millis(actualWork);

			if (FieldContext.hasInterval(fieldContext)) {
				boolean isComplete = getPercentComplete() == 1.0D;
				long oldWork = work();

				if (!addWorkingTimeIfRequired(actualWork, fieldContext, true))
					return;

				if (getTask().getActualStart() == 0 && actualWork != 0) {
					long s = getEffectiveWorkCalendar().adjustInsideCalendar(fieldContext.getStart(), false);
					getTask().setActualStart(s);
				}

				long stop = getStop();
				setWork(actualWork, fieldContext);

				if (fieldContext.getStart() > stop) {
					FieldContext empty = new FieldContext();
					empty.setInterval(new ImmutableInterval(stop == 0 ? getStart() : stop, fieldContext.getStart()));
					setWork(0L, empty);
				}
				if (workValue > 0) {
					if (fieldContext.getEnd() > stop)
						setStop(fieldContext.getEnd());
					else
						setStop(stop);
				} else {
					if (fieldContext.getStart() < stop && fieldContext.getEnd() >= stop) {
						setStop(fieldContext.getStart());
					} else {
						if (stop != 0)
							setStop(stop);
					}
				}

				long remainingWork = oldWork - getActualWork(null);
				if (!isComplete) {
					((NormalTask) getTask()).getSchedulingRule().adjustRemainingWork(Assignment.this, remainingWork, false);
				}
				getTask().recalculateLater(this);
			} else {
				if (workValue == 0) {
					setPercentComplete(0);
					return;
				}
				long date = ReverseQuery.getDateAtValue(WORK, Assignment.this, workValue, false);
				setStop(date);
			}
		}

		void setWorkInterval(long start, long end, double value) {
			moveDelayToContour();
			long assignmentStart = getStart();
			WorkCalendar cal = getEffectiveWorkCalendar();

			if (end > getFinish()) {
				if (value == 0) {
					Assignment.this.setEnd(start);
					return;
				}
				makeContourPersonal();
				long extraDuration = cal.compare(end, getFinish(), false);
				setDurationMillis(getDurationMillis() + extraDuration);
				AbstractContour contour = PersonalContour.addEmptyBucket(getWorkContour(), extraDuration, true);
				newDetail().setWorkContour(contour);
				if (!detail.isBaseline() && end > getTask().getEnd())
					getTask().setEnd(end);
			} else if (start < assignmentStart) {
				long taskStart = getTask().getStart();
				if (start < taskStart) {
					long shiftAmount = cal.compare(taskStart, start, false);
					setDurationMillis(getDurationMillis() + shiftAmount);
					if (!getWorkContour().isPersonal())
						makeContourPersonal();
					newDetail().setWorkContour(PersonalContour.addEmptyBucket(getWorkContour(), shiftAmount, false));
					if (!detail.isBaseline()) {
						getTask().setScheduleConstraintAndUpdate(ConstraintType.Kind.SNLT, start);
						taskStart = getTask().getStart();
					}
				}
				assignmentStart = taskStart;
			}

			long startDuration = cal.compare(start, assignmentStart, false);
			long endDuration = cal.compare(end, assignmentStart, false);
			if (startDuration == endDuration)
				return;

			if (!getWorkContour().isPersonal())
				makeContourPersonal();

			value /= (endDuration - startDuration);
			PersonalContour newContour = ((PersonalContour) getWorkContour()).setInterval(startDuration, endDuration, value);
			extractDelayFromContour(newContour);
			newDetail().setWorkContour(newContour);
			newDetail().recalculateDuration();
			if (!detail.isBaseline())
				getTask().updateCachedDuration();
		}

		void moveRemainingToDate(long date) {
			long resume = getResume();
			long end = getEnd();
			long shiftDuration = getEffectiveWorkCalendar().compare(date, resume, false);
			shift(resume, end, shiftDuration);

			long duration = getEffectiveWorkCalendar().compare(date, getStart(), false);
			if (duration > 0)
				newDetail().removeEmptyBucketAtDuration(duration);
		}

		void shift(long start, long end, long shiftDuration) {
			WorkCalendar cal = getEffectiveWorkCalendar();

			if (getTask().inProgress() && cal.compare(getStop(), start, false) > 0) {
				return;
			}
			long taskStart = getTask().getStart();
			start = Math.max(start, getStop());
			start = Math.max(start, taskStart);
			long startOffset = cal.compare(start, taskStart, false);
			long endOffset = cal.compare(end, taskStart, false);

			if (getResume() != 0 && start >= getResume()) {
				long splitDuration = detail.getSplitDuration();
				startOffset -= splitDuration;
				endOffset -= splitDuration;
			}

			if (startOffset >= endOffset)
				return;
			boolean firstBar = (cal.compare(getStart(), start, false) == 0);
			MutableInterval range = getRangeThatIntervalCanBeMoved(start, startOffset, endOffset);
			if (firstBar)
				range.setStart(range.getStart() - calcTotalDelay());
			if (shiftDuration > 0)
				shiftDuration = Math.min(shiftDuration, range.getEnd() - endOffset);
			else {
				shiftDuration = Math.max(shiftDuration, range.getStart() - startOffset);
			}
			if (firstBar) {
				setTotalDelay(calcTotalDelay() + shiftDuration);
			} else {
				newDetail().shift(startOffset, endOffset, shiftDuration);
			}
		}

		void extend(long start, long end, long extendDuration) {
			if (end < getStop())
				return;
			WorkCalendar cal = getEffectiveWorkCalendar();
			long startOffset = cal.compare(start, getStart(), false);
			long endOffset = cal.compare(end, getStart(), false);
			Interval range = getRangeThatIntervalCanBeMoved(start, startOffset, endOffset);
			if (extendDuration > 0)
				extendDuration = Math.min(extendDuration, range.getEnd() - endOffset);
			else
				extendDuration = Math.max(extendDuration, startOffset - endOffset);
			newDetail().extend(endOffset, extendDuration);
		}

		void extendBefore(long start, long end, long extendDuration) {
			if (start < getStop())
				return;
			WorkCalendar cal = getEffectiveWorkCalendar();
			boolean firstBar = (cal.compare(getStart(), start, false) == 0);
			long startOffset = cal.compare(start, getStart(), false);
			long endOffset = cal.compare(end, getStart(), false);
			Interval range = getRangeThatIntervalCanBeMoved(start, startOffset, startOffset);

			if (extendDuration > 0)
				extendDuration = Math.min(extendDuration, endOffset - startOffset);
			else
				extendDuration = Math.max(extendDuration, range.getStart() - startOffset);

			if (firstBar)
				setTotalDelay(calcTotalDelay() + extendDuration);
			newDetail().extendBefore(startOffset, extendDuration);
		}

		void addCalendarTime(long start, long end) {
			newDetail().addCalendarTime(start, end);
		}

		double getRemainingUnits() {
			if (!isLabor())
				return 1.0D;
			long duration = getRemainingDuration();
			if (duration == 0.0)
				return getWorkContour().getLastBucketUnits();
			long work = getRemainingWork();
			if (work == 0)
				return 1.0;
			return ((double) work) / duration;
		}

		double getRemainingLaborUnits() {
			if (isLabor())
				return getRemainingUnits();
			return 0.0D;
		}
	}

	private final class CostFacade {
		double getCost() {
			return calcAll(COST);
		}

		double getCost(FieldContext fieldContext) {
			return cost(FieldContext.start(fieldContext), FieldContext.end(fieldContext));
		}

		double getRemainingCost(FieldContext fieldContext) {
			return getCost(fieldContext) - getActualCost(fieldContext);
		}
	}

	private final class ContourFacade {
		AbstractContourBucket[] getContour(Object type) {
			return detail.getContour(type);
		}

		AbstractContour getWorkContour() {
			return detail.getWorkContour();
		}

		int getWorkContourType() {
			return getWorkContourTypeKind().code();
		}

		ContourTypes.Kind getWorkContourTypeKind() {
			return getWorkContour().getTypeKind();
		}

		void setWorkContourType(int workContourType) {
			newDetail().setWorkContour(ContourFactory.getInstance(ContourTypes.Kind.fromCode(workContourType)));
		}

		void setWorkContourType(ContourTypes.Kind workContourType) {
			newDetail().setWorkContour(ContourFactory.getInstance(workContourType));
		}
	}

	private final class SnapshotFacade {
		Object backupDetail() {
			return detail.backupDetail();
		}

		void restoreDetail(Object source, Object snapshotDetail, boolean isChild) {
			Assignment.this.restoreDetail(snapshotDetail);
			getTask().recalculate(source);
			getTask().updateCachedDuration();
		}
	}


}

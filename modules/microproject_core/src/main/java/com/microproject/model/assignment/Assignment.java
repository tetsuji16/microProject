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
import com.microproject.model.resource.EnterpriseResource;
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
import com.microproject.util.FilePathUtils;
/**
 * Class representing resource assignments
 * @stereotype thing
 */
public final class Assignment implements Schedule, Association, Allocation, Delayable, HasTimeDistributedData, TimeDistributedFields, UsageDetailFields, EarnedValueValues, EarnedValueFields, AssignmentSpecificFields, HasKey, BelongsToDocument, HasRequestDemandType,UpdatesFromTimesheet, CanSupplyRateUnit, HasCostRateIndex, Cloneable, DataObject  {
	static final long serialVersionUID = 56779404923241L;
	/** Stable source identity for an in-memory retained shared-pool booking. */
	public record RetainedPoolReservationIdentity(String canonicalFile, long projectUid, long taskUid, long resourceUid) {
		public RetainedPoolReservationIdentity {
			canonicalFile = FilePathUtils.canonicalPath(canonicalFile);
		}
	}
	private transient RetainedPoolReservationIdentity retainedPoolReservationIdentity;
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
		return recordedTotals() != null || getTask().isReadOnly() || hasRetiredOwningProject()
			|| retainedPoolReservationIdentity != null;
	}

	/** Stable source keys for reconciling this detached booking when its document is reopened. */
	public RetainedPoolReservationIdentity getRetainedPoolReservationIdentity() {
		return retainedPoolReservationIdentity;
	}

	/** Rebinds this saved booking to a small read-only owner after its document closes. */
	public void retainAsPoolReservation(Project closedOwner, Project reservationOwner, Task reservationTask) {
		if (closedOwner == null || reservationOwner == null || reservationTask == null || getOwningProject() != closedOwner)
			throw new IllegalArgumentException("A retained pool reservation requires its exact closed owner");
		if (retainedPoolReservationIdentity != null)
			throw new IllegalStateException("Assignment is already a retained pool reservation");
		Task task = getTask();
		Resource resource = getResource();
		if (reservationTask.getUniqueId() != task.getUniqueId() || !(reservationTask instanceof NormalTask normalTask))
			throw new IllegalArgumentException("A retained pool reservation requires a matching normal task snapshot");
		var taskAssignments = normalTask.getAssignments();
		var copiedAssociation = taskAssignments.find(false, resource);
		if (!(copiedAssociation instanceof Assignment copiedAssignment))
			throw new IllegalStateException("The reservation task snapshot does not contain its resource assignment");
		int position = taskAssignments.indexOf(copiedAssignment);
		retainedPoolReservationIdentity = new RetainedPoolReservationIdentity(closedOwner.getFileName(),
			closedOwner.getUniqueId(), task.getUniqueId(), resource.getUniqueId());
		taskAssignments.remove(copiedAssignment);
		detail.rebindTaskForRetainedPoolReservation(reservationTask);
		reservationTask.setProject(reservationOwner);
		reservationTask.setOwningProject(reservationOwner);
		taskAssignments.add(position, this);
	}

	/** A persisted shared-pool booking still occupies capacity after its document closes,
	 * but it is no longer an editable row in a surviving document. */
	public boolean hasRetiredOwningProject() {
		if (retainedPoolReservationIdentity != null) return true;
		Project owner = getOwningProject();
		return owner != null && owner.getUndoController() != null && owner.getUndoController().isOwnerRetired();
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
		importedProfile.initializeBounds(this, start, finish);
	}


	/** Whether the assignment has separately recorded overtime work. */
	public boolean hasOvertimeWork() {
		return detail.getOvertimeWork() != 0L;
	}

	/** Installs a fixed quantity independently of the saved working span. */
	public void initializeImportedFixedMaterial(long start, long finish, double quantity) {
		importedProfile.initializeFixedMaterial(this, start, finish, quantity);
	}

	/** Checks that the fixed-material model can represent this native assignment date shape. */
	public static boolean canRepresentFixedMaterialDates(long start, long finish, long actualStart, long actualFinish, long stop) {
		return AssignmentImportedProfile.canRepresentFixedMaterialDates(start, finish, actualStart, actualFinish, stop);
	}

	/** Restores native material's stored span after the task's effective schedule is available. */
	public void restoreImportedFixedMaterialBounds(long start, long finish, long actualStart, long actualFinish, long stop) {
		importedProfile.restoreFixedMaterialBounds(this, start, finish, actualStart, actualFinish, stop);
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

	ImportedAggregateWork recordedTotals() {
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
		importedProfile.restoreAggregateWork(this, aggregateWork);
	}

	/**
	 * Installs separate actual and remaining profiles for imported timephased data.
	 * The profiles are transient and are preserved by assignment snapshots; native
	 * MPO persistence writes them through the existing MSPDI timephased rows.
	 */
	public void setImportedTimephasedWork(AbstractContour actual, AbstractContour remaining) {
		importedProfile.setTimephasedWork(this, actual, remaining);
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
		return getTask() + "/" + getResource();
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
	/** The stored values that dates, work and cost are computed from. */
	public record StoredValues(double units, long duration, long delay, long levelingDelay, double percentComplete) { }

	public StoredValues storedValues() {
		return new StoredValues(detail.rate.getValue(), detail.duration, detail.getDelay(), detail.getLevelingDelay(),
			detail.percentComplete);
	}

	/** Puts back the values of a reopened assignment as they were saved; nothing is rescheduled (#3224). */
	public void restoreStoredValues(StoredValues values) {
		detail.rate = new Rate(values.units(), detail.rate.getTimeUnit());
		detail.duration = values.duration();
		detail.setDelay(values.delay());
		detail.setLevelingDelay(values.levelingDelay());
		detail.percentComplete = values.percentComplete();
	}

	/** The work contour as a value, with its buckets when it is a personal one. */
	public BaselineAssignmentProfile.Contour storedWorkContour() {
		return BaselineAssignmentProfile.contourSnapshot(detail.getWorkContour(), detail.getDuration());
	}

	/** Puts a saved work contour back without rescheduling. */
	public void restoreStoredWorkContour(BaselineAssignmentProfile.Contour contour) {
		detail.setWorkContour(BaselineAssignmentProfile.restoreContour(contour));
	}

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
		importedProfile.keepTimephasedWorkThroughEdit(this, () -> timeFacade.adjustRemainingUnits(newRemainingUnits,
			oldRemainingUnits, doChildren, conserveTotalUnits));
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
		if (!importedProfile.fitStoredSpanToImportedWork(this, workMillis, customWorkContour))
			timeFacade.setWorkMillis(workMillis, null);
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

	boolean isOrdinaryStandardWork() {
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
		// Work that has not started also waits for its delay, so the task starts that much earlier than the
		// work. Going ahead, computeStart has already added the delay (#3079).
		if (!ahead && getPercentComplete() == 0)
			duration += Math.max(0L, calcTotalDelay());
		long amount = (ahead ? duration : -duration);
		return  getEffectiveWorkCalendar().add(start,amount, useSooner);
	}


	/** Working time of the gaps of a candidate task schedule that the work profile does not contain. */
	public long splitGapTime(long taskStart, long assignmentStart,
			java.util.List<com.microproject.model.task.TaskSplitInterval> gaps) {
		return detail.splitPositions(taskStart, assignmentStart, gaps).total();
	}

	/** A profile with the gaps of the split task that it does not contain. */
	public AbstractContourBucket[] withSplitGaps(AbstractContourBucket[] buckets) {
		return withSplitGaps(buckets, new java.util.IdentityHashMap<>());
	}

	public AbstractContourBucket[] withSplitGaps(AbstractContourBucket[] buckets,
			java.util.Map<AbstractContourBucket, AbstractContourBucket> sources) {
		return detail.splitPositions().insert(buckets, getDurationMillis(), getUnits(), sources);
	}

	/** The finish without the gaps of the split task, which the duration of the task does not include. */
	public long getEndWithoutSplitGaps() {
		return detail.getEndWithoutSplitGaps();
	}

	/**
	 * The date that has the same working time before it when the gaps of the split task are left out. A native
	 * file holds the gaps with the task only, so that its assignment dates and rows are profile positions.
	 */
	public long dateWithoutSplitGaps(long date) {
		if (date == 0L || detail.splitPositions().isEmpty()) return date;
		WorkCalendar calendar = getEffectiveWorkCalendar();
		return calendar.add(getStart(),
			detail.splitPositions().positionOf(calendar.compare(date, getStart(), false)), true);
	}

	/**
	 * Working time from the assignment start to a profile position, with the gaps of the split task that the
	 * profile does not contain. At the start of a gap it is either the end of the work before the gap or the
	 * start of the work after it.
	 */
	public long offsetWithSplitGaps(long position, boolean endOfWork) {
		return detail.splitPositions().offsetOf(position, endOfWork);
	}

	boolean isInRange(long start, long finish) {
		long s = getStart();
		return (finish > s && start < getEffectiveWorkCalendar().add(s, offsetWithSplitGaps(detail.getDuration(), true), true));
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
		return ContourBucketIntervalGenerator.getInstance(this,type);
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
		// An imported actual or remaining profile holds regular work, so overtime is spread over its periods too (#3360).
		double overtimeUnits = detail.calcOvertimeUnits();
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
				double total = overtimeOnly ? totalRatedOvertimeCost() : ratedCalcAll(COST);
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

	public boolean hasUnavailableCostTrace(Object type) {
		return usesManualActualCost() && (type == COST || type == ACTUAL_COST || type == ACWP);
	}

	public AssignmentFieldFunctor getDataSelect(Object type, SelectFrom clause, boolean all) {
		if (!all && hasUnavailableCostTrace(type))
			throw new UnsupportedOperationException("Manual actual cost has no timephased distribution");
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
		if (usesManualActualCost()) {
			if (type == COST) return cost(FieldContext.defaultStart, FieldContext.defaultEnd);
			if (type == ACTUAL_COST) return manualAmount();
			if (type == ACWP) return acwp(FieldContext.defaultStart, FieldContext.defaultEnd);
			if (type == REMAINING_COST) return ratedCost(FieldContext.defaultStart, FieldContext.defaultEnd, false)
				- ratedActualCost(FieldContext.defaultStart, FieldContext.defaultEnd, false);
		}
		return ratedCalcAll(type);
	}

	private double ratedCalcAll(Object type) {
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
	/** Earlier, positive actual-work entry may ask consent, but never while a model command is open. */
	public boolean needsEarlierActualWorkConsent(FieldContext context) {
		if (Environment.isImporting() || !FieldContext.hasInterval(context) || getTask() == null || getProject() == null) return false;
		long start = getEffectiveWorkCalendar().adjustInsideCalendar(context.getStart(), false);
		return start < getProject().getStart() || start < getTask().getStart();
	}

	/** Exact live assignment and history owner, independent of the view which presents it. */
	public boolean hasLiveEarlierActualWorkOwner(Project owner) {
		return owner != null && getTask() instanceof NormalTask task && task.getOwningProject() == owner
			&& getProject() == owner && owner.getTasks().stream().anyMatch(item -> item == task)
			&& task.getAssignments().stream().anyMatch(item -> item == this)
			&& !owner.isReadOnly() && !task.isReadOnly() && !isReadOnly()
			&& owner.getUndoController() != null && !owner.getUndoController().isOwnerRetired();
	}

	/** Supported earlier working-period entry: one unstarted, ordinary, unsplit labor assignment. */
	public boolean supportsEarlierActualWork(FieldContext context, long workMillis) {
		if (!(getTask() instanceof NormalTask task) || !FieldContext.hasInterval(context)) return false;
		Project owner = getProject();
		if (!hasLiveEarlierActualWorkOwner(owner)
				|| !com.microproject.model.task.TaskProgressHistory.ownsOrdinaryActualWork(owner, task)
				|| !owner.isForward() || task.isSummary() || task.getAssignments().size() != 1
				|| task.getActualStart() != 0L || getActualWork(null) != 0L || getDelay() != 0L
				|| !task.getTaskSplitIntervals().isEmpty() || !hasOrdinaryLaborProfile()
				|| getStart() != task.getStart() || workMillis <= 0L || workMillis > getWork(null)) return false;
		WorkCalendar calendar = getEffectiveWorkCalendar();
		long start = calendar.adjustInsideCalendar(context.getStart(), false);
		long end = calendar.adjustInsideCalendar(context.getEnd(), true);
		return end > start && start < task.getStart() && end <= task.getStart();
	}

	public static final class EarlierActualWorkRejection extends IllegalArgumentException {
		private static final long serialVersionUID = 1L;
		public EarlierActualWorkRejection() { super(Messages.getString("Message.earlierActualWorkUnsupported")); }
	}

	/** Prompts before capturing a model command. Cancellation yields no admission and makes no writes. */
	public EarlierActualWorkConsent confirmEarlierActualWork(FieldContext context, long workMillis) {
		if (com.microproject.transaction.ProjectMutationState.isCoordinatorHeldByCurrentThread())
			throw new IllegalStateException("Earlier Actual Work consent requires an independent command");
		if (!needsEarlierActualWorkConsent(context) || !supportsEarlierActualWork(context, workMillis)) throw new EarlierActualWorkRejection();
		var consent = new EarlierActualWorkConsent(this, context, workMillis);
		return verifyBounds(consent.start, consent.end) ? consent : null;
	}

	/** The approval is not a global flag: another assignment, owner, date or edit invalidates it. */
	public static final class EarlierActualWorkConsent {
		private final Assignment assignment;
		private final NormalTask task;
		private final Project owner;
		private final com.microproject.undo.DataFactoryUndoController history;
		private final WorkCalendar calendar;
		private final long periodStart, periodEnd, start, end, projectStart, taskStart, revision, workMillis;

		private EarlierActualWorkConsent(Assignment assignment, FieldContext context, long workMillis) {
			this.assignment = assignment;
			this.workMillis = workMillis;
			task = (NormalTask) assignment.getTask();
			owner = assignment.getProject();
			history = owner.getUndoController();
			periodStart = context.getStart();
			periodEnd = context.getEnd();
			calendar = assignment.getEffectiveWorkCalendar();
			start = calendar.adjustInsideCalendar(periodStart, false);
			end = calendar.adjustInsideCalendar(periodEnd, true);
			projectStart = owner.getStart();
			taskStart = task.getStart();
			revision = owner.getMutationState().revision();
		}

		public Project owner() { return owner; }
		public long workMillis() { return workMillis; }
		public long start() { return start; }

		public boolean stillMatches(Assignment candidate, FieldContext context) {
			if (candidate != assignment || candidate.getTask() != task || !candidate.hasLiveEarlierActualWorkOwner(owner)
					|| owner.getUndoController() != history || owner.getMutationState().revision() != revision
					|| owner.getStart() != projectStart || task.getStart() != taskStart
					|| periodStart != context.getStart() || periodEnd != context.getEnd()
					|| calendar != candidate.getEffectiveWorkCalendar()) return false;
			return start == calendar.adjustInsideCalendar(periodStart, false)
				&& end == calendar.adjustInsideCalendar(periodEnd, true);
		}
	}

	/**
	 * This treats just a single interval to merge in
	 * @param type - WORK or COST
	 * @param start - start of interval
	 * @param end - end of interval
	 * @param value - value of interval (an wmount of work (duration), not units)
	 */
	private void setWorkInterval(long start, long end, double value) {
		// The importer states the positions of the profile itself.
		timeFacade.setWorkInterval(start, end, value, false);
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
		// An amount of nothing outside working time has no position to keep.
		if (value == 0.0D && endOffset <= startOffset)
			return;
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

	/** Whether actual work gave this assignment working time that its plan calendars do not have. */
	public boolean hasActualWorkCalendar() {
		return detail.getActualExceptionsCalendar() != null;
	}

	/**
	 * Replaces the working time that actual work added to the plan calendars. The keys are midnights, and the
	 * value says whether the whole day works instead of the default hours (#4046).
	 */
	public void restoreActualWorkDays(java.util.Map<Long, Boolean> days) {
		detail.setWorkCalendar(null);
		detail.invalidateAssignmentCalendar();
		days.forEach((day, nonStop) -> detail.addCalendarTime(day, DateTime.nextDay(day), nonStop));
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
		return importedProfile.restoreMpoFlatImplicitActualPrefix(this, start, finish, stop, work, actualWork, units);
	}

	/**
	 * Rehydrates the implicit full-rate assignment behind an ordinary native task without recording an edit.
	 * Return false rather than changing contours, actual work, or a span that cannot account for the exact Work.
	 */
	public boolean restoreMpoFullRateDefaultWork(long work) {
		return importedProfile.restoreMpoFullRateDefaultWork(this, work);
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
		importedProfile.keepTimephasedWorkThroughEdit(this, () -> newDetail().setUnits(units));
	}

	/** Membership is by identity: a copied resource's assignment points at the source task but is not in it. */
	public boolean isOwnedByCurrentTask() {
		return getTask() instanceof NormalTask task && task.getAssignments().stream().anyMatch(row -> row == this);
	}

	/**
	 * Changes only the assignment detail of a detached resource copy. Its task is merely the original
	 * scheduling context carried by the snapshot; editing the copy must not dirty or recalculate that task.
	 * The actual resource type conversion validates all rows under the project mutation coordinator first.
	 */
	public void setDetachedResourceTypeUnits(EnterpriseResource owner, double units, int timeUnit) {
		if (!com.microproject.transaction.ProjectMutationState.isCoordinatorHeldByCurrentThread()
				|| getResource() != owner || isOwnedByCurrentTask())
			throw new IllegalStateException("Detached resource conversion requires the owned copied assignment");
		requireKnownWorkDistribution();
		if (hasImportedTimephasedWork())
			throw new IllegalStateException(Messages.getString("ResourceType.protectedAssignment"));
		if (!Double.isFinite(units) || units < 0D)
			throw new IllegalArgumentException(Messages.getString("ResourceType.invalidQuantity"));
		AssignmentDetail replacement = cloneDetail();
		replacement.setUnits(units);
		replacement.setRateUnit(timeUnit);
		detail = replacement;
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
		// A source scalar is not a timephased actual-cost distribution. Only an
		// all-time query whose status date includes recorded progress can use it.
		if (usesManualActualCost())
			return FieldContext.isScalar(start, end) && getOwningProject().getStatusDate() >= Math.max(getStart(), getStop())
				? manualAmount() : NO_VALUE_DOUBLE;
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
		// Preserve the pre-existing BCWP estimator independently of manual actual cost.
		double cost = ratedActualCost(start,end,false);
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
		if (usesManualActualCost() && !overtimeOnly) {
			if (FieldContext.isScalar(start, end))
				return ratedCost(start, end, false) - ratedActualCost(start, end, false) + manualAmount();
			return NO_VALUE_DOUBLE;
		}
		return ratedCost(start, end, overtimeOnly);
	}

	private double ratedCost(long start, long end, boolean overtimeOnly) {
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
		double value = ((DoubleValue) query.getActionVisitor()).getValue();
		// A detached unassigned baseline stores work as duration * rate. Recover an
		// integer millisecond lost solely to binary64 arithmetic (for example
		// 1ms over 8h), without changing genuine fractional quantities or the
		// ordinary live/partial-period work conversion. Long.MAX_VALUE is
		// also used by the exchange layer as a full-range query.
		if (isBaselineAssignment() && isDefault() && isLabor() && start <= getStart() && end >= getEnd()
				&& Double.isFinite(value)) {
			double nearest = Math.rint(value);
			if (Math.abs(value - nearest) <= Math.min(0.25D, 4.0D * Math.ulp(value)))
				return (long) nearest;
		}
		return (long) value;

	}
	/** Returns the source scalar, or null when it was not supplied. */
	public Double getManualActualCost() { return detail.manualActualCost; }

	public void setManualActualCost(Double amount) {
		if (amount != null && !Double.isFinite(amount))
			throw new IllegalArgumentException("Non-finite actual cost");
		if (!java.util.Objects.equals(detail.manualActualCost, amount))
			newDetail().manualActualCost = amount;
	}

	public boolean usesManualActualCost() {
		return !isBaselineAssignment() && getTask() != null && getOwningProject() != null
			&& getOwningProject().isManualActualCostMode();
	}

	private double manualAmount() {
		return detail.manualActualCost == null ? 0D : detail.manualActualCost;
	}

	private double ratedActualCost(long start, long end, boolean overtimeOnly) {
		if (!isInRange(start, end)) return NO_VALUE_DOUBLE;
		return evaluateCost(SelectFrom.getInstance().whereInRange(
			Math.max(start, detail.getStart()), Math.min(end, getStop())), overtimeOnly);
	}

	public double actualCost(long start, long end) {
		return actualCost(start, end, false);
	}

	private double actualCost(long start, long end, boolean overtimeOnly) {
		if (usesManualActualCost())
			return !overtimeOnly && FieldContext.isScalar(start, end) ? manualAmount() : NO_VALUE_DOUBLE;
		return ratedActualCost(start, end, overtimeOnly);
	}

	public long actualWork(long start, long end) {
		ImportedAggregateWork aggregate = recordedTotals();
		if (aggregate != null)
			return FieldContext.isScalar(start, end) ? aggregate.actualWorkMillis() : NO_VALUE_LONG;
		if (!isInRange(start,end))
			return NO_VALUE_LONG;
		if (!isLabor())
			return 0;
		return (long) actualWorkFunctor(start, end).getValue();
	}

	private WorkFunctor actualWorkFunctor(long start, long end) {
		Query query = Query.getInstance();
		long queryStart = Math.max(start, detail.getStart());
		long queryEnd = Math.min(end, detail.hasImportedTimephasedWork() ? detail.getFinish() : getStop());
		SelectFrom clause = SelectFrom.getInstance().whereInRange(queryStart, queryEnd);
		WorkFunctor functor = (WorkFunctor) work(clause, ACTUAL_WORK);
		query.selectFrom(clause)
			.action(functor)
			.execute();
		return functor;
	}

	private WorkFunctor remainingWorkFunctor(long start, long end) {
		Query query = Query.getInstance();
		long queryStart = Math.max(start, detail.hasImportedTimephasedWork() ? detail.getStart() : detail.getStop());
		SelectFrom clause = SelectFrom.getInstance().whereInRange(queryStart, Math.min(end, getEnd()));
		WorkFunctor functor = (WorkFunctor) work(clause, REMAINING_WORK);
		query.selectFrom(clause)
			.action(functor)
			.execute();
		return functor;
	}

	/** Remaining work between the two dates without the overtime (#3360). */
	public long regularRemainingWork(long start, long end) {
		return isLabor() ? regular(remainingWorkFunctor(start, end)) : 0;
	}

	/** Work between the two dates without the overtime, which the contour alone describes (#3360). */
	public long regularWork(long start, long end) {
		Query query = Query.getInstance();
		SelectFrom clause = SelectFrom.getInstance().whereInRange(start, end);
		WorkFunctor functor = (WorkFunctor) work(clause, WORK);
		query.selectFrom(clause)
			.action(functor)
			.execute();
		return regular(functor);
	}

	/** Work done between the two dates without the overtime (#3360). */
	public long regularActualWork(long start, long end) {
		if (!isLabor())
			return 0;
		WorkFunctor functor = actualWorkFunctor(start, end);
		return regular(functor);
	}

	/** Truncates like the total does when there is no overtime, and otherwise removes the float error. */
	private static long regular(WorkFunctor functor) {
		return functor.getOvertimeValue() == 0D ? (long) functor.getValue()
			: Math.round(functor.getValue() - functor.getOvertimeValue());
	}

	/** The part of the actual work that is overtime, spread over the working time like the overtime itself. */
	public long getActualOvertimeWork() {
		if (!isLabor() || !hasOvertimeWork())
			return 0L;
		return Math.round(actualWorkFunctor(FieldContext.start(null), FieldContext.end(null)).getOvertimeValue());
	}

	public double getOvertimeCost() {
		return cost(FieldContext.start(null), FieldContext.end(null), true);
	}

	public double getActualOvertimeCost() {
		return actualCost(FieldContext.start(null), FieldContext.end(null), true);
	}

	/** Imported scalar totals cannot locate positive remaining effort within a narrower window. */
	public java.util.OptionalLong knownRemainingWorkIn(long start, long end) {
		long from = Math.max(start, getStart()), to = Math.min(end, getEnd());
		if (to <= from) return java.util.OptionalLong.of(0L);
		var totals = recordedTotals();
		if (totals == null) return java.util.OptionalLong.of(remainingWork(from, to));
		boolean amountKnown = totals.remainingWork() != null || (totals.work() != null && totals.actualWork() != null);
		if (Long.valueOf(0L).equals(totals.work())) return java.util.OptionalLong.of(0L);
		if (!amountKnown) return java.util.OptionalLong.empty();
		long remaining = totals.remainingWorkMillis();
		return remaining == 0L || (from == getStart() && to == getEnd())
			? java.util.OptionalLong.of(remaining) : java.util.OptionalLong.empty();
	}

	public long remainingWork(long start, long end) {
		ImportedAggregateWork aggregate = recordedTotals();
		if (aggregate != null)
			return FieldContext.isScalar(start, end) ? aggregate.remainingWorkMillis() : NO_VALUE_LONG;
		if (!isInRange(start,end))
			return NO_VALUE_LONG;
		if (!isLabor())
			return 0;
		return (long) remainingWorkFunctor(start, end).getValue();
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
		return isFieldHidden(fieldContext) || hasUnknownManualCost(fieldContext, false);
	}
	public boolean fieldHideRemainingCost(FieldContext fieldContext) {
		return fieldHideCost(fieldContext);
	}
	public boolean hasUnknownManualCost(FieldContext context, boolean earnedValue) {
		return usesManualActualCost() && (FieldContext.hasInterval(context)
			|| earnedValue && getOwningProject().getStatusDate() < Math.max(getStart(), getStop()));
	}
	@Override
	public boolean fieldHideAcwp(FieldContext context) {
		return isFieldHidden(context) || hasUnknownManualCost(context, true);
	}
	public boolean fieldHideWork(FieldContext fieldContext) {
		ImportedAggregateWork aggregate = recordedTotals();
		return isFieldHidden(fieldContext) || aggregate != null && (FieldContext.hasInterval(fieldContext)
			|| aggregate.work() == null && (aggregate.actualWork() == null || aggregate.remainingWork() == null));
	}
	public boolean fieldHideActualCost(FieldContext fieldContext) {
		return isFieldHidden(fieldContext) || hasUnknownManualCost(fieldContext, false);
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
	@Override
	public boolean hideEarnedValueFields(FieldContext context) {
		return isFieldHidden(context);
	}

	public boolean fieldHideBcwp(FieldContext fieldContext) {
		return isEarnedValueFieldHidden(fieldContext);
	}
	public boolean fieldHideBcws(FieldContext fieldContext) {
		return isEarnedValueFieldHidden(fieldContext);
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
		// The stored profile stays without the gaps of a split task (#3366).
		ContourBucketIntervalGenerator contourGenerator = ContourBucketIntervalGenerator.profileInstance(this, type);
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

	AssignmentDetail cloneDetail() {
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
	/**
	 * Whether an authored instant survives the assignment's working-time offset representation.
	 * A file import or a historical receipt has its own validation; neither is a sheet edit.
	 */
	public boolean canEnterActualStart(long instant) {
		if (instant == getActualStart()) return true;
		long origin = detail.getTaskStart();
		WorkCalendar calendar = getEffectiveWorkCalendar();
		if (instant < origin || calendar.adjustInsideCalendar(instant, false) != instant) return false;
		// setStart only replaces the delay for dates strictly after the task start.
		if (instant == origin) return calcTotalDelay() == 0L;
		long offset = calendar.compare(instant, origin, false);
		return offset > 0L && calendar.add(origin, offset, false) == instant;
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
	/** A recorded task start also bounds an unstarted assignment on the usage sheet. */
	public long actualStartForFinishEntry() {
		long actual = getActualStart();
		return actual != 0L || getTask() == null ? actual : getTask().getActualStart();
	}

	/** Finishing nonzero work needs a positive working span on this assignment's own calendar. */
	public boolean refusesActualFinish(long finish, long start) {
		long boundary = start != 0L ? start : getStart();
		return finish > 0L && boundary != 0L && (getDurationMillis() > 0L || Duration.millis(getWork(null)) > 0L)
			&& (finish <= boundary || getEffectiveWorkCalendar().compare(finish, boundary, false) <= 0L);
	}

	public void setActualFinish(long actualFinish) {
		if (refusesActualFinish(actualFinish, actualStartForFinishEntry()))
			throw new IllegalArgumentException(com.microproject.i18n.Messages.getString("Message.assignmentFinishNotAfterStart"));
		writeActualFinish(actualFinish);
	}

	/** Restores a recorded actual from an external project file, not a newly authored sheet date.
	 * The source work and contour can be applied *after* the finish. Do not judge that historical
	 * value against the provisional working calendar or discard it at this point. */
	public void restoreRecordedActualFinish(long sourceStart, long sourceFinish) {
		if (sourceStart > 0 && sourceFinish > 0 && sourceFinish < sourceStart)
			throw new IllegalArgumentException("Recorded assignment finish is before its recorded start");
		writeActualFinish(sourceFinish);
	}

	private void writeActualFinish(long actualFinish) {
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
		importedProfile.applyRemainingWork(this, remainingWork, fieldContext, edit);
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
			importedProfile.preserveTimephasedWorkDuring(() -> newDetail().retainOnlyImportedActualWork());
		} else {
			// Keep the actual rate and existing work contour up to Stop. A fixed-duration
			// setWork(actual) would try to resize remaining work with a zero multiplier.
			AssignmentDetail historical = newDetail();
			historical.adjustRemainingDuration(0L);
			historical.setPercentComplete(1D);
		}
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
		return recordedTotals() != null
			|| (FieldContext.hasInterval(fieldContext) && getTask().isManuallyScheduled());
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
	int getTaskSchedulingType() {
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
		return cachedStart == null ? 0L : cachedStart.getTime();
	}

	public long getTimesheetFinish() {
		return cachedEnd == null ? 0L : cachedEnd.getTime();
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
			// A split placeholder without units follows its task, see AssignmentDetail.
			if (getUnits() == 0 && detail.splitPositions().isEmpty()) {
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

		/** Takes milliseconds: a typed number gets its unit where DurationFormat parses it, not here (#3193). */
		void setWork(long work, FieldContext context) {
			setWorkMillis(Duration.millis(work), context);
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
					setWorkInterval(start, end, work, true);
				if (getRate().getValue() == 0.0D) {
					double rate = ((double) work) / cal.compare(end, start, false);
					forceUnits(rate);
				}
			}
		}

		void setRemainingWork(long remainingWork, FieldContext fieldContext) {
			if (!FieldContext.hasInterval(fieldContext)) {
				setWorkMillis(Math.addExact(getActualWork(null), Duration.millis(remainingWork)), fieldContext);
			} else {
				setActualWork(getWork(fieldContext) - Duration.millis(remainingWork), fieldContext);
			}
		}

		boolean addWorkingTimeIfRequired(long work, FieldContext context, boolean actual) {
			WorkCalendar cal = getEffectiveWorkCalendar();
			long start = cal.adjustInsideCalendar(context.getStart(), false);
			long end = cal.adjustInsideCalendar(context.getEnd(), true);
			if (work != 0) {
				EarlierActualWorkConsent consent = actual ? context.getEarlierActualWorkConsent() : null;
				if (consent != null) {
					if (!consent.stillMatches(Assignment.this, context) || Duration.millis(work) != consent.workMillis()
							|| !supportsEarlierActualWork(context, consent.workMillis()))
						throw new EarlierActualWorkRejection();
				} else {
					// Legacy or nested field callers must not let a modal dialog join an open command.
					if (actual && needsEarlierActualWorkConsent(context) && Alert.allowPopups()
							&& com.microproject.transaction.ProjectMutationState.isCoordinatorHeldByCurrentThread())
						throw new IllegalStateException(Messages.getString("Message.earlierActualWorkSingleEdit"));
					if (!verifyBounds(start, end)) return false;
				}
			}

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
				EarlierActualWorkConsent earlier = fieldContext.getEarlierActualWorkConsent();
				if (earlier != null) {
					// Schedule notifications settle after the enclosing command. Rebase the original
					// profile and current start now, so Friday's actual work has a nonnegative offset.
					long shift = getEffectiveWorkCalendar().compare(getStart(), earlier.start(), false);
					if (shift <= 0L) throw new EarlierActualWorkRejection();
					if (!getWorkContour().isPersonal()) makeContourPersonal();
					AbstractContour shifted = PersonalContour.addEmptyBucket(getWorkContour(), shift, false);
					setDurationMillis(Math.addExact(getDurationMillis(), shift));
					newDetail().setWorkContour(shifted);
					getTask().getCurrentSchedule().setStart(earlier.start());
					getTask().setScheduleConstraintAndUpdate(ConstraintType.Kind.SNLT, earlier.start());
				}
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
				// No date holds more than the work, so an edit to that much actual work raises the work and finishes it
				// (#3299). A file that is still loading keeps its own values.
				if (workValue > work() && isInitialized()) {
					// Work added to a finished assignment comes on top of the old total, so reopen it first.
					if (getPercentComplete() >= 1.0D)
						setPercentComplete(0);
					Assignment.this.setWork(workValue, null);
					setStop(getEnd());
					return;
				}
				long date = ReverseQuery.getDateAtValue(WORK, Assignment.this, workValue, false);
				setStop(date);
			}
		}

		/** With taskDates the dates are on the timeline of a split task, whose gaps the profile does not hold. */
		void setWorkInterval(long start, long end, double value, boolean taskDates) {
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
			if (taskDates) {
				SplitPositions positions = detail.splitPositions();
				startDuration = positions.positionOf(startDuration);
				endDuration = positions.positionOf(endDuration);
			}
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

		/** The position in the work profile of a date on the timeline of the task. */
		private long profilePosition(long date) {
			return detail.splitPositions().positionOf(getEffectiveWorkCalendar().compare(date, getStart(), false));
		}

		void moveRemainingToDate(long date) {
			long resume = getResume();
			long end = getEnd();
			long shiftDuration = getEffectiveWorkCalendar().compare(date, resume, false);
			shift(resume, end, shiftDuration);

			long duration = profilePosition(date);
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
			long delayOffset = cal.compare(getStart(), taskStart, false);
			long startOffset = profilePosition(start) + delayOffset;
			long endOffset = profilePosition(end) + delayOffset;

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
			long startOffset = profilePosition(start);
			long endOffset = profilePosition(end);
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
			long startOffset = profilePosition(start);
			long endOffset = profilePosition(end);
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
			return usesManualActualCost() ? cost(FieldContext.defaultStart, FieldContext.defaultEnd) : calcAll(COST);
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

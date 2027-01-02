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
package com.microproject.model.task;


import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Collection;
import java.util.Date;
import java.util.function.Consumer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;


import com.microproject.algorithm.ReverseQuery;
import com.microproject.algorithm.TimeIteratorGenerator;
import com.microproject.algorithm.buffer.CalculatedValues;
import com.microproject.association.Association;
import com.microproject.association.AssociationFormatParameters;
import com.microproject.association.AssociationList;
import com.microproject.association.AssociationListFormat;
import com.microproject.configuration.Configuration;
import com.microproject.configuration.Settings;
import com.microproject.datatype.Duration;
import com.microproject.datatype.ImageLink;
import com.microproject.datatype.TimeUnit;
import com.microproject.document.Document;
import com.microproject.field.CustomFieldsImpl;
import com.microproject.transaction.ModelMemento.CommandState;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.schedule.IntervalConsumer;
import com.microproject.schedule.IntervalDragRequest;
import com.microproject.schedule.IntervalIdentity;
import com.microproject.schedule.IntervalRole;
import com.microproject.field.IndicatorSource;
import com.microproject.node.Node;
import com.microproject.node.summaries.DeepChildWalker;
import com.microproject.options.CalculationOption;
import com.microproject.options.ScheduleOption;
import com.microproject.model.assignment.Allocation;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.TimeDistributedFieldVisibility;
import com.microproject.model.assignment.AssignmentFormat;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.assignment.HasAssignments;
import com.microproject.model.assignment.HasTimeDistributedData;
import com.microproject.model.assignment.TimeDistributedDataConsolidator;
import com.microproject.model.assignment.TimeDistributedFields;
import com.microproject.model.assignment.UsageDetailFields;
import com.microproject.model.assignment.timesheet.TimesheetHelper;
import com.microproject.model.assignment.timesheet.TimesheetStatus;
import com.microproject.model.calendar.CalendarDefinition;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.costing.Accrual;
import com.microproject.model.costing.EarnedValueCalculator;
import com.microproject.model.costing.EarnedValueFields;
import com.microproject.model.costing.EarnedValueValues;
import com.microproject.schedule.criticalpath.TaskSchedule;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.key.HasKeyImpl;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourceType;
import com.microproject.schedule.BarClosure;
import com.microproject.schedule.ConstraintType;
import com.microproject.schedule.Schedule;
import com.microproject.schedule.ScheduleEvent;
import com.microproject.schedule.ScheduleInterval;
import com.microproject.schedule.ScheduleUtil;
import com.microproject.schedule.SchedulingFields;
import com.microproject.schedule.SchedulingRule;
import com.microproject.schedule.SchedulingType;
import com.microproject.model.snapshot.BaselineScheduleFields;
import com.microproject.model.snapshot.DataSnapshot;
import com.microproject.model.snapshot.SnapshottableImpl;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.util.ErrorLogger;
import com.microproject.i18n.Messages;
import com.microproject.util.DateTime;
import com.microproject.util.DisplayMath;
import com.microproject.util.Environment;

/**
 * @stereotype thing
 */
public class NormalTask extends Task implements Allocation, TaskSpecificFields,
		SchedulingFields, HasAssignments, EarnedValueValues,
		EarnedValueFields, TimeDistributedFields, UsageDetailFields, BaselineScheduleFields,
		IndicatorSource {
	private static final Logger logger = Logger.getLogger(NormalTask.class.getName());
	static final long serialVersionUID = 273898992929L;

	boolean estimated = true;
	int priority = 500;
	private double percentWorkCompleteOverride = Double.NaN;
	// Display-unit metadata is reconstructed from MSPDI's per-task DurationFormat.
	// Transient keeps the frozen POD serialization descriptor unchanged.
	private transient int durationDisplayUnit = TimeUnit.NONE;
	public NormalTask(Project project) {
		this(project == null || project.isLocal(),project);
	}
	public NormalTask(boolean local,Project project) {
		super(local);
		this.project = project;
		if (project != null) {
			initializeDates();
			addDefaultAssignment();
		}

	}
	public NormalTask() {
		super();
	}

	/**
	 * Used when creating a task to set initial date and duration conditions
	 *
	 */
	void initializeDates() {
		setRawConstraintType(project == null ? ConstraintType.Kind.ASAP : project.getDefaultConstraintTypeKind());
		long duration = Duration.setAsEstimated(Duration.getInstance(1.0D, TimeUnit.DAYS,
			project.getDurationDefaults()), true); // MS uses 1 day estimated
		setRawDuration(duration);
		setWorkCalendar(null);

		// initialize start and end to avoid 0 dates in calculations
		long start = project.getStart();
		currentSchedule.setStart(start);
		currentSchedule.setFinish(start);

		if (ScheduleOption.getInstance().isNewTasksStartToday()) {
			ProjectContext context = calculationContext();
			setWindowEarlyStart(context.makeValidStart(context.today(), true));
		}
	}

	/**
	 * This constructor is used to create dummy tasks, such as the UNASSIGNED
	 * instance. We do not want to perform standard initialization on it.
	 *
	 * @param dummy
	 */
	private NormalTask(boolean dummy) {
		super(true);
	}

	private static NormalTask UNASSIGNED = null;
	/** Task-level completion imported separately from assignment work completion. */
	private Double importedPercentComplete;
	/** Imported task work completion, distinct from assignment work completion. */
	private Double importedPercentWorkComplete;
	/** Scalar task work retained from MPO when no real assignment owns the work. */
	private transient Long importedUnassignedWork;
	/** Task-owned gaps; assignment contours remain the independent work record. */
	private ArrayList<TaskSplitInterval> taskSplitIntervals = new ArrayList<>();
	private transient ArrayList<TaskSplitInterval> manualTaskSplitIntervals;
	private transient ArrayList<TaskSplitInterval> levelingTaskSplitIntervals;
	private transient ArrayList<TaskSplitInterval> importedTaskSplitIntervals;
	private transient List<ImportedBaselinePeriod> importedBaselinePeriods;
	// Retain the endpoint side of an off-time break across in-memory scheduling/Undo.
	private transient SplitRelocation splitRelocation;
	/** Session-only: a failed command must not take it back, and a copy starts without it (#4043). */
	@CommandState private transient boolean invalidCalendarWarningClaimed;

	record SplitRelocation(long originStart, long appliedStart, TaskSplitIntervalSet origin,
			CalendarDefinition calendar) { }

	public static NormalTask getUnassignedInstance() {
		if (UNASSIGNED == null) {
			UNASSIGNED = new NormalTask(true);
			UNASSIGNED.setName(Messages.getString("Text.Unassigned"));
		}
		return UNASSIGNED;
	}

	private Assignment newDefaultAssignment() {
		return Assignment.getInstance(this, ResourceImpl
				.getUnassignedInstance(), 1.0, 0);
	}
	public boolean isNormal() {
		return !isSummary() && !isMilestone() && !isExternal();
	}


	public boolean isCritical() {
		if (isComplete() || isInactiveTask())
			return false;

		ConstraintType.Kind constraintType = getConstraintTypeKind();
		if (constraintType == ConstraintType.Kind.MSO || constraintType == ConstraintType.Kind.MFO)
			return true;
		if (currentSchedule.isForward() && constraintType == ConstraintType.Kind.ALAP)
			return true;
		if (!currentSchedule.isForward() && constraintType == ConstraintType.Kind.ASAP)
			return true;
		if (getDeadline() != 0L && getEnd() >= getDeadline())
			return true;

		return getTotalSlack() <= CalculationOption.getInstance().getCriticalSlackThreshold();
	}

	public boolean isMilestone() {
		return Duration.millis(getRawDuration()) == 0 || isMarkTaskAsMilestone();
	}
	/**
	 * The percentage of an active local summary is derived, not an independent edit.
	 * Manual scheduling owns its dates but does not change how progress is calculated.
	 */
	public boolean isPercentCompleteDerivedFromChildren() {
		return isWbsParent() && !isInactiveTask() && !isExternal() && !isSubproject();
	}

	public double getPercentComplete() {
		if (isPercentCompleteDerivedFromChildren())
			return super.getPercentComplete();
		if (importedPercentComplete != null)
			return importedPercentComplete.doubleValue();
		if (isZeroDuration()) { // special case for completion on milestones
			int count = 0;
			double pc = 0;
			for (Association association : getAssignments()) {
				Assignment ass = (Assignment) association;
				pc += ass.getPercentComplete();
				count++;
			}
			if (count == 0)
				return 0.0D;
			return pc / count;
		} else {
			return super.getPercentComplete();
		}
	}

/****************************************************************************************
 * Schedule
 ****************************************************************************************/
	/**
	 * @return
	 */
	public long getDuration() {
		
		long duration;
		if (isWbsParent() || isExternal() || isSubproject()) {
			long raw = getRawDuration();
			if (raw >=0)
				duration = Duration.millis(raw);
			else {
				project.addRepaired(this);
				ErrorLogger.logOnce("raw parent", "repaired bad raw duration" + this,null);
				duration = 0;
			}
		} else {
			AssociationList assignments =getAssignments();
			if (!hasRealAssignments()) {
				duration = Duration.millis(getRawDuration());
			} else if (assignments.size() == 1) {
				Assignment row = (Assignment) assignments.getFirst();
				// Historical flat totals do not define a daily working-time contour.
				duration = row.hasHistoricalFlatWork() ? Duration.millis(getRawDuration()) : row.getDurationMillis();
			} else {
				long end = 0;
				// get the latest ending assignment; the gaps of a split are not part of the duration
				for (Association association : assignments)
					end = Math.max(end, ((Assignment) association).getEndWithoutSplitGaps());
				// duration is calendar time between assignment end and task start
				duration = getEffectiveWorkCalendar().compare(end,getStart(),false);
			}
		}
		duration = Duration.setAsEstimated(duration,estimated);
		return duration;
	}

	/** Unit used to display this task's duration when it was explicitly entered or imported. */
	public int getDurationDisplayUnit() {
		return durationDisplayUnit;
	}

	/** Duration value carrying its display unit without changing stored schedule millis. */
	public Duration getDurationForDisplay() {
		long duration = getDuration();
		return durationDisplayUnit == TimeUnit.NONE ? new Duration(duration)
			: new Duration(Duration.setAsTimeUnit(duration, durationDisplayUnit));
	}

	void initializeLeafScheduleFromSummarySpan(RollupSpan summarySpan, double percentComplete) {
		if (summarySpan == null || summarySpan.getFinish() < summarySpan.getStart())
			throw new IllegalArgumentException("A summary-to-leaf schedule requires a valid captured summary span");
		TaskSchedule schedule = getCurrentSchedule();
		long start = summarySpan.getStart();
		long finish = summarySpan.getFinish();
		schedule.setStart(start);
		schedule.setFinish(finish);
		schedule.setRawDuration(getEffectiveWorkCalendar().compare(finish, start, false));
		setPercentComplete(percentComplete);
	}

	/** Quickly check to see if a task has a duration without actually calculating it
	 *
	 * @return true if duration > 0
	 */
	public boolean hasDuration() {
		if (isWbsParent()) {
			return getRawDuration() != 0;
		} else {
			AssociationList assignments =getAssignments();
			if (assignments.size() == 1)
				return ((Assignment)assignments.getFirst()).hasDuration();
			for (Association association : assignments) {
				if (((Assignment) association).hasDuration())
					return true;
			}
		}
		return false;

	}




	/**
	 * @param duration
	 */
	public void setDuration(long duration) {
		requireEditableSchedule();
		Project project = getProject();
		if (project == null) {
			applyDuration(duration);
			return;
		}
		if (canUseTaskLocalDurationRollback(project)) {
			setDurationWithTaskLocalRollback(project, duration);
			return;
		}
		ProjectTaskSnapshot taskSnapshot = ProjectTaskSnapshot.capture(project);
		Map<Task, Integer> calculationStates = new IdentityHashMap<>();
		for (Task task : project.getTaskList())
			calculationStates.put(task, task.getCalculationStateCount());
		boolean priorEstimated = estimated;
		int priorDisplayUnit = durationDisplayUnit;
		int priorSnapshotDisplayUnit = ((TaskSnapshot) getCurrentSnapshot()).getDurationDisplayUnit();
		Long priorImportedUnassignedWork = importedUnassignedWork;
		project.runAtomicModelCommand(markApplied -> {
			markApplied.run();
			try {
				applyDuration(duration);
			} catch (RuntimeException | Error failure) {
				try {
					estimated = priorEstimated;
					durationDisplayUnit = priorDisplayUnit;
					((TaskSnapshot) getCurrentSnapshot()).setDurationDisplayUnit(priorSnapshotDisplayUnit);
					importedUnassignedWork = priorImportedUnassignedWork;
					taskSnapshot.restore(project, NormalTask.class);
					for (Map.Entry<Task, Integer> entry : calculationStates.entrySet())
						entry.getKey().setCalculationStateCount(entry.getValue());
				} catch (RuntimeException | Error compensationFailure) {
					failure.addSuppressed(compensationFailure);
				}
				throw failure;
			}
			return null;
		}, ignored -> project.getTasks().contains(this), ignored -> null);
	}

	private boolean canUseTaskLocalDurationRollback(Project project) {
		return project.isInitialized() && getOwningProject() == project && !isReadOnly() && !isExternal()
			&& !isSubproject() && getWbsParentTask() == null && !isWbsParent() && !hasRealAssignments()
			&& project.getSchedulingAlgorithm() != null
			&& project.getSchedulingAlgorithm().hasOnlySentinelDependencies(this);
	}

	private void setDurationWithTaskLocalRollback(Project project, long duration) {
		Object priorDetail = backupDetail();
		boolean priorEstimated = estimated;
		int priorDisplayUnit = durationDisplayUnit;
		int priorSnapshotDisplayUnit = ((TaskSnapshot) getCurrentSnapshot()).getDurationDisplayUnit();
		Long priorImportedUnassignedWork = importedUnassignedWork;
		boolean priorDirty = isDirty();
		int priorCalculationState = getCalculationStateCount();
		Project.DirtyState priorProjectDirtyState = project.captureDirtyState();
		project.runAtomicModelCommand(markApplied -> {
			markApplied.run();
			try {
				applyDuration(duration);
			} catch (RuntimeException | Error failure) {
				try { restoreDetail(this, priorDetail, true); }
				catch (Throwable rollbackFailure) { addRollbackFailure(failure, rollbackFailure); }
				try { estimated = priorEstimated; }
				catch (Throwable rollbackFailure) { addRollbackFailure(failure, rollbackFailure); }
				try { durationDisplayUnit = priorDisplayUnit; }
				catch (Throwable rollbackFailure) { addRollbackFailure(failure, rollbackFailure); }
				try { ((TaskSnapshot) getCurrentSnapshot()).setDurationDisplayUnit(priorSnapshotDisplayUnit); }
				catch (Throwable rollbackFailure) { addRollbackFailure(failure, rollbackFailure); }
				try { importedUnassignedWork = priorImportedUnassignedWork; }
				catch (Throwable rollbackFailure) { addRollbackFailure(failure, rollbackFailure); }
				try { setDirty(priorDirty); }
				catch (Throwable rollbackFailure) { addRollbackFailure(failure, rollbackFailure); }
				try { setCalculationStateCount(priorCalculationState); }
				catch (Throwable rollbackFailure) { addRollbackFailure(failure, rollbackFailure); }
				try { project.restoreDirtyState(priorProjectDirtyState); }
				catch (Throwable rollbackFailure) { addRollbackFailure(failure, rollbackFailure); }
				throw failure;
			}
			return null;
		}, ignored -> getOwningProject() == project, ignored -> null);
	}

	private static void addRollbackFailure(Throwable failure, Throwable rollbackFailure) {
		if (failure != rollbackFailure) failure.addSuppressed(rollbackFailure);
	}

	private void applyDuration(long duration) {
		applyDuration(duration, true);
	}

	void applyDurationForBatch(long duration) {
		applyDuration(duration, false);
	}

	private void applyDuration(long duration, boolean invalidateDependents) {
		importedUnassignedWork = null;
		boolean elapsed = Duration.isElapsed(duration);
		rememberDurationDisplayUnit(duration);
		estimated = Duration.isEstimated(duration);
		duration = Duration.millis(duration);
		if (isWbsParent()) {
			setRawDuration(duration);
			markTaskAsNeedingRecalculation();
			return;
		}
		long actualDurationMillis = Duration.millis(getActualDuration());
		setRawDuration(duration); // set the schedule duration, primariy for use when reading a file
		if (duration < actualDurationMillis) // if reducing duration to shorter than the current actual duration
			setPercentComplete(1);
		long remainingDuration = duration - actualDurationMillis;
		Assignment zeroWorkPlaceholder = elapsed || duration <= 0L ? null : manualZeroWorkPlaceholder();
		getSchedulingRule().adjustRemainingDuration(this, remainingDuration, true);
		// A rate of 0 collapses the assignment above, but a manual placeholder still spans its task.
		if (zeroWorkPlaceholder != null)
			zeroWorkPlaceholder.setZeroWorkPlaceholderDuration(duration);
		applyDurationToCurrentDates(duration);
		if (isInitialized() && invalidateDependents)
			markAllDependentTasksAsNeedingRecalculation(true);
	}

	/** Must be read after the raw duration is set: a task returning from 0 is a milestone until then. */
	private Assignment manualZeroWorkPlaceholder() {
		if (!isManuallyScheduled() || Environment.isImporting())
			return null;
		Assignment placeholder = manualUnassignedWorkEditPlaceholder();
		return placeholder != null && placeholder.getUnits() == 0D && placeholder.getDelay() == 0L
				? placeholder : null;
	}

	public void setDuration(long duration, FieldContext fieldContext) {
		if (FieldContext.isTaskSheetUpdate(fieldContext)) {
			TaskSheetScheduleWorkflow.applyDuration(this, duration);
			return;
		}
		setDuration(duration);
	}

	@Override
	public void setRemainingDuration(long remainingDuration) {
		long remaining = DateTime.closestDate(Duration.millis(remainingDuration));
		if (remaining <= getDurationMillis() - Duration.millis(getActualDuration()) || isWbsParent() || getProject() == null) {
			super.setRemainingDuration(remainingDuration);
			return;
		}
		// More is left than before: the task takes longer, and what has been done stays.
		long done = Duration.millis(getActualDuration());
		long started = getActualStart();
		if (getPercentComplete() >= 1D)
			setPercentComplete(0D);
		TaskSheetScheduleWorkflow.applyDurationMutation(this,
			Duration.useTimeUnitOfInNone(done + remaining, getDuration()));
		// The stand-in assignment of a manual task may end before the task does and is then not lengthened with it.
		if (isManuallyScheduled() && !hasRealAssignments()) {
			for (Association association : getAssignments())
				((Assignment) association).adjustRemainingDuration(remaining, false);
		}
		// A new duration alone keeps what has been done only for some tasks.
		if (Duration.millis(getActualDuration()) != done)
			setPercentComplete((double) done / (done + remaining));
		if (started != 0L && done != 0L && getActualStart() != started)
			setActualStart(started);
	}

	private void applyDurationToCurrentDates(long duration) {
		if (duration == 0) {
			if (isFinishAnchored())
				getCurrentSchedule().setStart(getEnd());
			else
				getCurrentSchedule().setEnd(getStart());
			return;
		}
		if (isFinishAnchored()) {
			long start = calculateStartFromFinish(duration);
			getCurrentSchedule().setStart(start);
		} else {
			long end = getEffectiveWorkCalendar().add(getStart(), duration, false);
			getCurrentSchedule().setEnd(end);
		}
	}

	private long calculateStartFromFinish(long duration) {
		WorkCalendar calendar = getEffectiveWorkCalendar();
		long finish = getEnd();
		long start = calendar.add(finish, -duration, true);
		for (int i = 0; i < 5; i++) {
			long scheduledDuration = calendar.compare(finish, start, false);
			long difference = scheduledDuration - duration;
			if (difference == 0)
				break;
			start += difference;
		}
		return start;
	}

	private boolean isFinishAnchored() {
		ConstraintType.Kind constraintType = getConstraintTypeKind();
		return !getCurrentSchedule().isForward()
			|| constraintType == ConstraintType.Kind.ALAP
			|| constraintType == ConstraintType.Kind.MFO
			|| constraintType == ConstraintType.Kind.FNET
			|| constraintType == ConstraintType.Kind.FNLT;
	}

/********************************************************************************
 * Calendars
 ***********************************************************************************/

	private WorkCalendar workCalendar = null;

	/**
	 * @return
	 */
	public WorkCalendar getWorkCalendar() {
		return workCalendar;
	}

	public WorkCalendar getEffectiveWorkCalendar() {
		if (workCalendar == null) {
			if (getProject() == null) {
				logger.warning("------No project in getting calendar for task " + getUniqueId() + " " + getName());
				return CalendarService.getInstance().getDefaultInstance();
			}
			return getProject().getEffectiveWorkCalendar();
		}
		return workCalendar;
	}

	/**
	 * @param workCalendar
	 */
	public void setWorkCalendar(WorkCalendar workCalendar) {
		this.workCalendar = workCalendar;
	}


	/**
	 * @return
	 */
	public DataSnapshot getCurrentSnapshot() {
		return snapshots.getCurrentSnapshot();
	}

	/**
	 * @param i
	 * @return
	 */
	public DataSnapshot getSnapshot(Object snapshotId) {
		return snapshots.getSnapshot(snapshotId);
	}

	/**
	 * @param i
	 */
	public void saveCurrentToSnapshot(Object snapshotId) {
		TaskSnapshot snapshot = (TaskSnapshot) cloneSnapshot(getSnapshot(CURRENT));
		if (snapshotId instanceof Integer slot && slot.intValue() >= 0
				&& slot.intValue() < Snapshottable.CURRENT.intValue()) {
			snapshot.setFixedCostCalendar(getEffectiveWorkCalendar());
			snapshot.setRolledUpFixedCostProfiles(captureCurrentDescendantFixedCosts());
		}
		setSnapshot(snapshotId, snapshot);
		markTaskAsNeedingRecalculation(); // for redraw purpooses, not for recalc.
		setDirty(true);
	}
	/**
	 * @param snapshot
	 */
	public void setCurrentSnapshot(DataSnapshot snapshot) {

		snapshots.setCurrentSnapshot(snapshot);
		if (snapshot instanceof TaskSnapshot taskSnapshot)
			durationDisplayUnit = taskSnapshot.getDurationDisplayUnit();
	}

	/**
	 * @param i
	 * @param snapshot
	 */
	public void setSnapshot(Object snapshotId, DataSnapshot snapshot) {
		snapshots.setSnapshot(snapshotId, snapshot);
		clearDetachedAssignmentBaselineValues(snapshotId, snapshot);
	}

	/**
	 * @param i
	 */
	public void clearSnapshot(Object snapshotId) {
		snapshots.clearSnapshot(snapshotId);
		clearDetachedAssignmentBaselineValues(snapshotId, null);
		markTaskAsNeedingRecalculation(); // for redraw purpooses, not for recalc.
		setDirty(true);
	}

	private void clearDetachedAssignmentBaselineValues(Object snapshotId, DataSnapshot replacement) {
		if (!(snapshotId instanceof Integer slot) || slot.intValue() < 0 || slot.intValue() > 10)
			return;
		for (Object value : getAssignments())
			((Assignment) value).clearImportedBaselineValues(slot.intValue());
		if (replacement instanceof TaskSnapshot taskSnapshot) {
			for (Object value : taskSnapshot.getAssignments())
				((Assignment) value).clearImportedBaselineValues(slot.intValue());
		}
		clearImportedBaselinePeriods(slot.intValue());
	}

	/** Baseline periods a file stated on this task itself; kept for saving, never added to any value. */
	public List<ImportedBaselinePeriod> getImportedBaselinePeriods() {
		return importedBaselinePeriods == null ? List.of() : importedBaselinePeriods;
	}

	public void setImportedBaselinePeriods(List<ImportedBaselinePeriod> periods) {
		importedBaselinePeriods = List.copyOf(periods);
	}

	/** A baseline that is saved again or cleared makes the periods stated for it stale. */
	private void clearImportedBaselinePeriods(int slot) {
		setImportedBaselinePeriods(ImportedBaselinePeriod.replaceSlot(getImportedBaselinePeriods(), slot, List.of()));
		for (Object value : getAssignments())
			if (((Assignment) value).getResource() instanceof ResourceImpl resource)
				resource.setImportedBaselinePeriods(
					ImportedBaselinePeriod.replaceSlot(resource.getImportedBaselinePeriods(), slot, List.of()));
	}

	/** The authenticated historical schedule has no editable allocation behind its totals. */
	public boolean hasHistoricalFlatSchedule() {
		if (snapshots == null || getCurrentSnapshot() == null) return false;
		var rows = getAssignments();
		return rows != null && rows.size() == 1 && rows.getFirst() instanceof Assignment row && row.hasHistoricalFlatWork();
	}

	@Override
	public boolean isAssignable() {
		return super.isAssignable() && !hasHistoricalFlatSchedule();
	}

	// Reject low-level edits before modifying any progress overrides, task
	// dates or links. Field editors and commands check eligibility up front.
	private void requireEditableSchedule() {
		if (hasHistoricalFlatSchedule())
			throw new IllegalStateException(Messages.getString("HistoricalFlat.protectedSchedule"));
	}

	/** Preserve descriptive edits; changes that can move the recorded work are not representable. */
	public boolean isReadOnly(com.microproject.field.Field field) {
		if (!hasHistoricalFlatSchedule()) return false;
		String id = field == null ? null : field.getId();
		return id == null || !("Field.name".equals(id) || "Field.notes".equals(id) || id.startsWith("Field.text"));
	}

	public boolean hasRealAssignments() {
		return (null == findAssignment(ResourceImpl.getUnassignedInstance()));
	}
	/**
	 * @return
	 */
	public AssociationList getAssignments() {
		return ((TaskSnapshot) getCurrentSnapshot()).getAssignments();
	}

	public AssociationList getRealAssignments() {
		if (hasRealAssignments())
			return getAssignments();
		else
			return new AssociationList(); //empty list
	}

	public boolean isAssignedToMe(){
		for (Association association : getAssignments()) {
			Assignment assignment = (Assignment) association;
			if (assignment.isMine()) return true;
		}
		return false;
	}

	/**
	 * Add an assignment to the task.  A task always has at least one assignment, whether or not
	 * it has any true assignments.  This is because a default assignment is always present.  This
	 * greatly facilitates other calculations.  This method takes care to either create or delete
	 * the default assignment.
	 *
	 * @param assignment
	 */
	public Assignment addDefaultAssignment(){
		Assignment ass = newDefaultAssignment();
		addAssignment(ass);
		return ass;
	}
	public void addAssignment(Assignment assignment) {
		requireEditableSchedule();
		importedUnassignedWork = null;
		boolean recalculateDuration = !assignment.isDefault()
				&& assignment.isInitialized() && assignment.isLabor();
		Assignment defaultAssignment = findAssignment(ResourceImpl
				.getUnassignedInstance());

		if (!assignment.isDefault()) {
			// get rid of any default
			if (defaultAssignment != null ) { //Remove any default assignment
				if (assignment.isInitialized())
					assignment.usePropertiesOf(defaultAssignment); // interactive replacement inherits task properties
				AssignmentService.getInstance().remove(defaultAssignment, null,true);
			} else if (assignment.isInitialized() && !getAssignments().isEmpty()) {
				// Redo reconnects the original assignment after removing the implicit one.
				// Only an existing peer can supply a remaining duration; the transient
				// empty set has no finish and must not resize the saved allocation.
				// Imported assignments already carry their saved work and dates.
				// if the task is started already, then only apply to remaining duration.  This means added delay to new assignment
				if (getActualStart() != 0L)
					assignment.setDelay(Duration.millis(getActualDuration()));
				assignment.adjustRemainingDuration(Duration.millis(getRemainingDuration()),false);
			}
		} else {
			if (defaultAssignment != null) //Remove any default assignment.  This happens importing if the imported task just has no assignments
				AssignmentService.getInstance().remove(defaultAssignment, null,true);

			// use default task duration for the default assignment duraiton
			assignment.setDuration(getRawDuration());
		}

		// must calculate these two values before adding assignment!
		double mostLoadedAssignmentUnits = getMostLoadedAssignmentUnits();
		// Get details of current assignments before change
		double assignedRate = getRemainingUnits();

		// add assignment
		((TaskSnapshot) getCurrentSnapshot()).addAssignment(assignment);

		if (!assignment.isInitialized()) // if reading in, then don't recalc duration
			return;

		// if effort driven then set duration
		if (recalculateDuration && isEffortDriven()) {
			if (assignedRate != 0) {//
				if (SchedulingType.Kind.fromCode(getSchedulingType()) == SchedulingType.Kind.FIXED_DURATION) // fixed duration effort driven has complicated rule - a new assignment is weighted the same as the most loaded assignment, unless that assignment is over 100%
					assignment.adjustRemainingUnits(Math.min(1.0,mostLoadedAssignmentUnits), 1, false, false);
				double newRemainingUnits = assignedRate + assignment.getRemainingLaborUnits();

				getSchedulingRule().adjustRemainingUnits(this,
						newRemainingUnits, assignedRate,
						true, true); // conserve total units
			}
		}
		setDirty(true);

	}


	/**
	 * @param assignment
	 */
	public void removeAssignment(Assignment assignment) {
		requireEditableSchedule();
		importedUnassignedWork = null;
		boolean recalculateDuration = !assignment.isDefault()
				&& assignment.isInitialized();
		// Get details of current assignments before change

		double assignedRate = getRemainingUnits();
		((TaskSnapshot) getCurrentSnapshot()).removeAssignment(assignment);

		if (!assignment.isDefault()) {

			// Redo reconnects the unassigned placeholder before removing the last resource.
			// It already carries that resource's work and is not a peer to redistribute it to.
			if (recalculateDuration && isEffortDriven() && findAssignment(ResourceImpl.getUnassignedInstance()) == null) {
				double newUnits = assignedRate - assignment.getLaborUnits();
				if (newUnits != 0) {
					getSchedulingRule().adjustRemainingUnits(this,
							newUnits, assignedRate,
							true, true); // conserve total units
				}
			}
			if (getAssignments().isEmpty()) {
				Assignment newDefault = newDefaultAssignment();
				newDefault.usePropertiesOf(assignment); // the default assignment must take on properties of the removed assignment
				AssignmentService.getInstance().connect(newDefault, null);
			}
		}
		setDirty(true);

	}

	public DataSnapshot cloneSnapshot(DataSnapshot snapshot) {
		return (DataSnapshot) ((TaskSnapshot) snapshot).clone();
	}

	public TaskSnapshot getBaselineSnapshot() {
		return (TaskSnapshot) getSnapshot(CalculationOption.getInstance()
				.getEarnedValueBaselineId());
	}
	public void buildReverseQuery(ReverseQuery reverseQuery) {
		//Do this ones assignments
		((TaskSnapshot) getCurrentSnapshot()).buildReverseQuery(reverseQuery);
		Collection<Node> children = getWbsChildrenNodes();
		if (children != null) { //  do for all children as well
			for (Node childNode : children) {
				if (childNode.getImpl() instanceof NormalTask child)
					child.buildReverseQuery(reverseQuery);
			}
		}

	}

	public long getBaselineStartOrZero() {
		TaskSnapshot baseline = getBaselineSnapshot();
		if (baseline == null)
			return 0L;
		return getBaselineStart();
	}

	public long getBaselineFinishOrZero() {
		TaskSnapshot baseline = getBaselineSnapshot();
		if (baseline == null)
			return 0L;
		return getBaselineFinish();
	}
	
	public long getBaselineStart() {
		TaskSnapshot baseline = getBaselineSnapshot();
		if (baseline == null)
			return getStart();

		return baseline.getCurrentSchedule().getStart();

	}
	public long getBaselineFinish() {
		TaskSnapshot baseline = getBaselineSnapshot();
		if (baseline == null)
			return getEnd();

		return baseline.getCurrentSchedule().getFinish();

	}

	public int getSchedulingType() {
		return ((TaskSnapshot) getCurrentSnapshot()).getSchedulingType();
	}

	public void setSchedulingType(int schedulingType) {
		((TaskSnapshot) getCurrentSnapshot()).setSchedulingType(schedulingType);
	}

	public void setSchedulingType(SchedulingType.Kind schedulingType) {
		setSchedulingType(java.util.Objects.requireNonNull(schedulingType, "schedulingType").code());
	}

	public boolean isEffortDriven() {
		return ((TaskSnapshot) getCurrentSnapshot()).isEffortDriven();
	}

	public void setEffortDriven(boolean effortDriven) {
		((TaskSnapshot) getCurrentSnapshot()).setEffortDriven(effortDriven);

	}

	public boolean isReadOnlyEffortDriven(FieldContext fieldContext) {
		return ((TaskSnapshot) getCurrentSnapshot()).isReadOnlyEffortDriven(fieldContext);
	}

	public static Consumer<Object> forAllAssignments(Consumer<Object> visitor) {
		return value -> visitor.accept(((TaskSnapshot) ((Task) value).getCurrentSnapshot())
				.getHasAssignments());
	}

	public double getFixedCost() {
		return ((TaskSnapshot) getCurrentSnapshot()).getFixedCost();
	}
	public void setFixedCost(double fixedCost) {
		((TaskSnapshot) getCurrentSnapshot()).setFixedCost(fixedCost);
	}

	/**
	 * @return Returns the fixedCostAccrual.
	 */
	public final int getFixedCostAccrual() {
		return ((TaskSnapshot) getCurrentSnapshot()).getFixedCostAccrual();
	}
	/** Type-safe view of the persisted fixed-cost accrual code. */
	public final Accrual.Kind getFixedCostAccrualKind() {
		return Accrual.Kind.fromCode(getFixedCostAccrual());
	}
	/**
	 * @param fixedCostAccrual The fixedCostAccrual to set.
	 */
	public final void setFixedCostAccrual(int fixedCostAccrual) {
		((TaskSnapshot) getCurrentSnapshot()).setFixedCostAccrual(fixedCostAccrual);
	}
	/** Stores the enum's stable compatibility code. */
	public final void setFixedCostAccrual(Accrual.Kind fixedCostAccrual) {
		if (fixedCostAccrual == null) throw new IllegalArgumentException("fixedCostAccrual must not be null");
		setFixedCostAccrual(fixedCostAccrual.code());
	}

	public int getPriority() {
		return priority;
	}

	public void setPriority(int priority) {
		int next = HasPriority.clampPriority(priority);
		ProjectMutationState.coordinated(() -> {
			if (this.priority != next) priorityRevision++;
			this.priority = next;
		});
	}

	private transient long priorityRevision;

	/** Changes, including a change and reversal inside a single serialization pass. */
	public long priorityRevision() {
		return priorityRevision;
	}

	public Assignment findAssignment(Resource resource) {
		return ((TaskSnapshot) getCurrentSnapshot()).findAssignment(resource);
	}

	public Assignment findAssignment(Task task) {
		return ((TaskSnapshot) getCurrentSnapshot()).findAssignment(task);
	}

	public void updateAssignment(Assignment modified) {
		((TaskSnapshot) getCurrentSnapshot()).updateAssignment(modified);

	}

	public void forEachWorkingInterval(Consumer<Object> visitor, boolean mergeWorking, WorkCalendar workCalendarToUse) {
		((TaskSnapshot) getCurrentSnapshot()).forEachWorkingInterval(visitor,
				mergeWorking, workCalendarToUse);
	}

	/**
	 * @return
	 */
	public boolean isEstimated() {
		return estimated;
	}

/**
 * Set estimated status of flag. First level parents will have their status set by the CP.  Higher levels
 * will need to be set recursively. Note that a parent will only be asked to updated its estimated
 * status if one of its children has had its estimated status change.
 */
	public void setEstimated(boolean estimated) {
		boolean changed = this.estimated != estimated;
		this.estimated = estimated;
		if (changed && isWbsParent()) { // only deal with parents already since CP handles children and sets first parent level
			NormalTask parent = (NormalTask) this.getWbsParentTask();
			if (parent != null)
				parent.updateEstimatedStatus();
		}

	}

	private void updateEstimatedStatus() {
		Collection<Node> children = getWbsChildrenNodes();
		boolean childEstimated = false;
		for (Node childNode : children) {
			if (childNode.getImpl() instanceof NormalTask child)
				childEstimated |= child.isEstimated();
		}
		setEstimated(childEstimated);
	}

	/**
	 * set actual start and competion date for parents
	 *
	 */
	protected void assignParentActualDatesFromChildren() {
		NormalTask parent = this;
		while ((parent = (NormalTask) parent.getWbsParentTask()) != null) {
			parent.assignActualDatesFromChildren();
			parent.assignScheduledDatesFromChildren();
		}

	}

	/**
	 * Assigns the actual start and completed date fields of parents based on
	 * children values
	 *
	 */
	public void assignActualDatesFromChildren() {
		SummaryActualDateSpan actualSpan = SummaryActualDateSpan.from(getWbsChildrenNodes());
		long oldActualDuration = Duration.millis(getActualDuration());
		long actualDuration = 0;
		if (actualSpan.start() != 0L && actualSpan.finish() != 0L)
			actualDuration = getEffectiveWorkCalendar().compare(actualSpan.finish(), actualSpan.start(), false);
		setActualStartNoEvent(actualSpan.start());
		
		if (actualDuration != oldActualDuration) {
			double percentComplete =((double)actualDuration) / getDurationMillis();
			currentSchedule.setPercentComplete(percentComplete);
			markTaskAsNeedingRecalculation(); // so it redraws
		}

	}

	/**
	 * Updates the stored scheduled span for an automatically scheduled summary.
	 * Manual/top-down/constraint edits are represented by the envelope and must
	 * not be overwritten by actual-progress propagation.
	 */
	private void assignScheduledDatesFromChildren() {
		if (!isWbsParent() || isManuallyScheduled() || Environment.isImporting())
			return;
		SummaryEnvelope envelope = getSummaryEnvelope();
		RollupSpan span = calculateRollupSpan();
		if (span.getStart() == 0L && span.getFinish() == 0L)
			return;
		if (!envelope.hasManualStart())
			setCurrentScheduleStart(span.getStart());
		if (!envelope.hasManualFinish())
			setCurrentScheduleFinish(span.getFinish());
		markTaskAsNeedingRecalculation();
	}


	public WorkCalendar getTaskCalendar() {
		return getWorkCalendar();
	}

	public void setTaskCalendar(WorkCalendar taskCalendar) {
		if (workCalendar == taskCalendar)
			return;
		CalendarService.getInstance().reassignCalendar(this,workCalendar,taskCalendar);
		setWorkCalendar(taskCalendar);
		invalidateAssignmentCalendars(); // assignments intersection calendars need to be recalculated
	}

	public long getBaselineStart(int numBaseline) {
		TaskSnapshot snapshot = ((TaskSnapshot) getSnapshot(Integer.valueOf(
				numBaseline)));
		if (snapshot == null)
			return 0;
		return snapshot.getCurrentSchedule().getStart();
	}

	public long getBaselineFinish(int numBaseline) {
		TaskSnapshot snapshot = ((TaskSnapshot) getSnapshot(Integer.valueOf(
				numBaseline)));
		if (snapshot == null)
			return 0;
		return snapshot.getCurrentSchedule().getEnd();
	}

	public long getBaselineDuration(int numBaseline) {
		TaskSnapshot snapshot = ((TaskSnapshot) getSnapshot(Integer.valueOf(
				numBaseline)));
		if (snapshot == null)
			return 0;
		return snapshot.getCurrentSchedule().getRawDuration();
	}

	public double getBaselineCost(int numBaseline, long start, long end) {
		TaskSnapshot snapshot = ((TaskSnapshot) getSnapshot(Integer.valueOf(
				numBaseline)));
		if (snapshot == null)
			return 0;
		return snapshot.baselineCost(start, end);
	}

	private List<TaskSnapshot.FixedCostProfile> captureCurrentDescendantFixedCosts() {
		ArrayList<TaskSnapshot.FixedCostProfile> profiles = new ArrayList<>();
		collectCurrentDescendantFixedCosts(this, profiles);
		return List.copyOf(profiles);
	}

	private static void collectCurrentDescendantFixedCosts(NormalTask task,
		List<TaskSnapshot.FixedCostProfile> profiles) {
		Collection<Node> children = task.getWbsChildrenNodes();
		if (children == null || children.isEmpty()) return;
		for (Node node : children) {
			if (!(node.getImpl() instanceof NormalTask child)) continue;
			if (child.getCurrentSnapshot() instanceof TaskSnapshot childSnapshot) {
				TaskSnapshot.FixedCostProfile profile = childSnapshot.captureOwnFixedCostProfile(
					child.getEffectiveWorkCalendar());
				if (profile != null) profiles.add(profile);
			}
			collectCurrentDescendantFixedCosts(child, profiles);
		}
	}

	public double getBaselineWork(int numBaseline, long start, long end) {
		TaskSnapshot snapshot = ((TaskSnapshot) getSnapshot(Integer.valueOf(
				numBaseline)));
		if (snapshot == null)
			return 0;
		return snapshot.work(start, end);
	}

	private AssignmentFormat resourceInitialsFormat() {
		return AssignmentFormat.getInstance(AssociationFormatParameters.getInstance(
				this, true, Configuration.getFieldFromId("Field.initials"), false, false));
	}

	public String getResourceInitials() {
		return AssociationListFormat.getInstance(resourceInitialsFormat()).format(getAssignments());
	}

	public void setResourceInitials(String resourceInitials) throws FieldParseException {
		setResourceText(resourceInitials, resourceInitialsFormat());
	}

	public String getResourcePhonetics() {
		return AssociationListFormat.getInstance(
				AssignmentFormat
						.getInstance(AssociationFormatParameters.getInstance(
								this, true, Configuration
										.getFieldFromId("Field.phonetics"),
								false, true))).format(getAssignments());

	}

	public String getResourceGroup() {
		return AssociationListFormat.getInstance(
				AssignmentFormat.getInstance(AssociationFormatParameters
						.getInstance(this, true, Configuration
								.getFieldFromId("Field.group"), false, false)))
				.format(getAssignments());
	}

	private AssignmentFormat resourceNamesFormat() {
		return AssignmentFormat.getInstance(AssociationFormatParameters.getInstance(
				this, true, Configuration.getFieldFromId("Field.name"), true, true));
	}

	public String getResourceNames() {
		return AssociationListFormat.getInstance(resourceNamesFormat()).format(getAssignments());
	}

	/** Read-only check for Task Sheet commands before they mark a write as applied. */
	public void validateInitialResourceText(String fieldId, String text) throws FieldParseException {
		if ("Field.resourceNames".equals(fieldId))
			resourceNamesFormat().validateInitialRecordedWork(text);
		else if ("Field.resourceInitials".equals(fieldId))
			resourceInitialsFormat().validateInitialRecordedWork(text);
	}

	public void setResourceNames(String resourceNames) throws FieldParseException {
		setResourceText(resourceNames, resourceNamesFormat());
	}

	private void setResourceText(String text, AssignmentFormat format) throws FieldParseException {
		if (hasHistoricalFlatSchedule())
			throw new FieldParseException(Messages.getString("HistoricalFlat.protectedSchedule"));
		// The setter owns validation even when reached without a Task Sheet preview.
		format.validateInitialRecordedWork(text);
		var edits = getProject() == null || getProject().getUndoController() == null ? null
			: getProject().getUndoController().getEditSupport();
		if (edits == null) {
			getAssignments().setAssociations(text, format);
			return;
		}
		// Replacing several assignments resizes the ones that stay; their own
		// connect/remove edits do not restore that.  Bracket the change with exact
		// snapshots so one Undo and one Redo return the whole allocation (#2399).
		edits.beginUpdate();
		try {
			var before = AllocationSnapshotEdit.before(this, this);
			edits.postEdit(before);
			getAssignments().setAssociations(text, format);
			edits.postFinalEdit(AllocationSnapshotEdit.after(this, this, before, format.getParameters().isAllowDetailsEntry()));
		} finally {
			edits.endUpdate();
		}
	}

	public double getUnits() {
		if (getAssignments().isEmpty())
			return 0;
		long duration = getDurationMillis();
		if (duration == 0.0)
			return 1.0D; // degeneratate case
		if (!isInitialized()) // the case when reading a file, don't boether to
							  // calculate
			return 1.0;
		long work = calcWork();
		if (work == 0) // degenerate case with no work yet
			return 1.0;
		return ((double) work) / duration;
	}

	public double getRemainingUnits() {
		if (getAssignments().isEmpty())
			return 0;
		long duration = Duration.millis(getRemainingDuration());
		if (duration == 0.0)
			return 1.0D; // degeneratate case
		if (!isInitialized()) // the case when reading a file, don't boether to
							  // calculate
			return 1.0;
		long work = getRemainingWork(null);
		return ((double) work) / duration;

	}


	public void setWork(long work, FieldContext context) {

		if (FieldContext.hasInterval(context)) {
			for (Association association : getAssignments()) {
				Assignment assignment = (Assignment) association;
				assignment.setWork(work,context);
			}
		} else {
			setWork(work);
		}
	}

	public void setWork(long work) {
		requireEditableSchedule();
		work = Duration.millis(work);
		long remainingWork = work - getActualWork(null);
		if (isManuallyScheduled() && remainingWork >= 0L) {
			Assignment placeholder = manualUnassignedWorkEditPlaceholder();
			if (placeholder != null) {
				long duration = Duration.millis(placeholder.getDuration());
				if (duration > 0L) {
					// Manual dates are authoritative. Work changes only the internal
					// placeholder's rate, never its scheduled working window.
					placeholder.setExactFlatPlaceholderWork(remainingWork);
					importedUnassignedWork = null;
					return;
				}
			}
		}
		importedUnassignedWork = null;
		getSchedulingRule().adjustRemainingWork(this, remainingWork, true);
	}

	private Assignment manualUnassignedWorkEditPlaceholder() {
		if (!isNormal() || isSubproject() || hasRealAssignments() || isInactiveTask()
				|| isReverseScheduled() || getActualStart() != 0L || getPercentComplete() != 0D
				|| Duration.isElapsed(getRawDuration())
				|| !taskSplitIntervals.isEmpty() || getAssignments().size() != 1
				|| getPercentWorkComplete() != 0D || getActualWork(null) != 0L
				|| getSchedulingType() != SchedulingType.Kind.FIXED_UNITS.code())
			return null;
		Assignment assignment = (Assignment) getAssignments().getFirst();
		return assignment.hasFlatLaborScheduleShape() ? assignment : null;
	}

	public long calcWork() {
		if (!hasRealAssignments()) // avoid treating dummy assignment
			return 0;

		return getWork(null);
	}

	public double getMostLoadedAssignmentUnits() {
		return TaskAssignmentRollup.mostLoadedLaborUnits(getAssignments());
	}
	public void adjustRemainingDuration(long newDuration, boolean doChildren) {
		long newRemainingDuration = Duration.millis(newDuration); // - getActualDuration(); // assignments dont treqt
													// units
		for (Association association : getAssignments())
			((Assignment) association).adjustRemainingDurationIfWorkingAtTaskEnd(newRemainingDuration);

	}

	/**
	 * Called when an assignment value is modified. We want the task details to
	 * be modified without changing the assignment details
	 *
	 * @param deltaAdded
	 */
	public void adjustUnitsDelta(double deltaAdded) {
		getSchedulingRule().adjustRemainingUnits(this, getRemainingUnits() + deltaAdded,
				getRemainingUnits(), false, false);
	}

	public void adjustRemainingUnits(double newRemainingUnits, double oldRemainingUnits, boolean doChildren, boolean conserveTotalUnits) {

		if (!doChildren)
			return;
		double multiplier = 1;
		if (conserveTotalUnits) {
			multiplier= oldRemainingUnits / newRemainingUnits;
		}

		double u = newRemainingUnits;
		double remaining = getRemainingUnits();
		double factor= u/remaining;
		for (Association association : getAssignments()) {
			Assignment assignment = (Assignment) association;
			double r = assignment.getLaborUnits();
			if (conserveTotalUnits)
				getSchedulingRule().adjustRemainingUnits(assignment, assignment.getRemainingLaborUnits() * multiplier, assignment.getRemainingLaborUnits(), false, false);
			else {
				getSchedulingRule().adjustRemainingUnits(assignment,factor*r,r, false, false);
			}
		}

	}

	public void adjustRemainingWork(double multiplier, boolean doChildren) {
		//need to always do children regardless of doChildren flag
		for (Association association : getAssignments()) {
			Assignment assignment = (Assignment) association;
			if (!assignment.isLabor())
				continue;
			getSchedulingRule().adjustRemainingWork(assignment,(long) (assignment.getRemainingWork()*multiplier),false);
		}
	}

	/**
	 * Gets a (singleton) instance of the scheduling rule to use for the task
	 *
	 * @return scheduling rule to use in adjust...() calculations
	 */
	public SchedulingRule getSchedulingRule() {
		return SchedulingType.getSchedulingRuleInstance(SchedulingType.Kind.fromCode(getSchedulingType()));

	}

	public boolean isReadOnlyUnits(FieldContext fieldContext) {
		return true;
	}
	public long getCompletedThrough() {
		long start = getStart();
		if (start == 0)
			return 0;
		long actualDuration = DateTime.closestDate(getDurationMillis() * getPercentComplete());
		// The same distinction as getStop(): a contour that already contains the gaps must not get them twice.
		if (actualDuration > 0L && !taskSplitIntervals.isEmpty() && !isWbsParent() && !isSubproject()
				&& !Duration.isElapsed(getRawDuration()))
			return addWorkAroundAnchoredGaps(start, start, actualDuration, true, taskSplitIntervals);
		return getEffectiveWorkCalendar().add(start, actualDuration, true);
	}



	/**
	 * Stop is the earliest completion date of the assignments
	 * @return
	 */
	public long getStop() {
		return getEarliestStop();
	}

	//Used when an assignment advancement changes
	public void adjustActualStartFromAssignments() {
		importedPercentComplete = null;
		importedPercentWorkComplete = null;
		long start = 0L;
		for (Association association : getAssignments()) {
			Assignment assignment = (Assignment) association;
			if (assignment.getPercentComplete() > 0.0D ) {
				start= getStart();
				break;
			}
		}
		setActualStart(start);
		assignParentActualDatesFromChildren();

	}

	/**
	 * @param stop
	 */
	public void setStop(long stop) {
		requireEditableSchedule();
		if (stop == getStop())
			return;
		stop = DateTime.closestDate(stop);
		stop = Math.min(stop,getEnd());
		long updatedStop = stop;
		updateAssignmentCompletionBoundary(assignment -> assignment.setStop(updatedStop));

	}
	/**
	 * @return
	 */
	public long getResume() {
		long earliest = Long.MAX_VALUE;
		for (Association association : getAssignments()) {
			long resume = ((Assignment) association).getResume();
			earliest = Math.min(earliest, resume);
		}
		return earliest;
	}

	private static boolean hasFlatContour(Assignment assignment) {
		return !assignment.getWorkContour().isPersonal() && !assignment.hasImportedTimephasedWork();
	}

	/** Whether the task alone holds its gaps: it has no resource, or no assignment contour repeats them. */
	private boolean keepsSplitGapsOnTaskOnly() {
		if (!hasRealAssignments()) return true;
		for (Association association : getAssignments()) {
			Assignment assignment = (Assignment) association;
			if (!hasFlatContour(assignment) && repeatsSplitGaps(assignment)) return false;
		}
		return true;
	}

	/**
	 * Whether the work profile of the assignment leaves any part of the task gaps empty. An imported profile
	 * can already contain the gaps, but a gap made on the task afterwards is only held by the task (#3337).
	 */
	private boolean repeatsSplitGaps(Assignment assignment) {
		WorkCalendar calendar = assignment.getEffectiveWorkCalendar();
		long start = getStart();
		long gapTime = 0L;
		for (TaskSplitInterval gap : taskSplitIntervals)
			gapTime += calendar.compare(start + gap.endOffset(), start + gap.startOffset(), false);
		return assignment.splitGapTime(start, assignment.getStart(), taskSplitIntervals) < gapTime;
	}


	/**
	 * @param resume
	 */
	public void setResume(long resume) {
		requireEditableSchedule();
		for (Association association : getAssignments()) {
			Assignment assignment = (Assignment) association;
			assignment.setResume(resume);
		}
	}




	/***************************************************************************
	 * TimeDistributedData T********
	 **************************************************************************/
	/**
	 * For parent tasks, we don't want to count their one day of work
	 */
	private boolean isParentWithoutAssignments() {
		return (isWbsParent() && !hasRealAssignments());
	}

	public double cost(long start, long end) {
		if (isParentWithoutAssignments())
			return TimeDistributedDataConsolidator.cost(start, end, activeRollupValues());
		return ((TaskSnapshot) getCurrentSnapshot()).cost(start, end);
	}

	public long work(long start, long end) {
		if (importedUnassignedWork != null && isNormal() && !hasRealAssignments()
				&& com.microproject.field.FieldContext.isScalar(start, end))
			return importedUnassignedWork.longValue();
		if (isParentWithoutAssignments())
			return TimeDistributedDataConsolidator.work(start, end, activeRollupValues(), false);
		return ((TaskSnapshot) getCurrentSnapshot()).work(start, end);
	}

	public double actualCost(long start, long end) {
		if (isParentWithoutAssignments())
			return TimeDistributedDataConsolidator.actualCost(start, end, rollupValues());

		return ((TaskSnapshot) getCurrentSnapshot()).actualCost(start, end);
	}

	public long actualWork(long start, long end) {
		if (isParentWithoutAssignments())
			return TimeDistributedDataConsolidator.actualWork(start, end, rollupValues(), false);
		return ((TaskSnapshot) getCurrentSnapshot()).actualWork(start, end);
	}
	public long remainingWork(long start, long end) {
		if (isParentWithoutAssignments())
			return TimeDistributedDataConsolidator.remainingWork(start, end, activeRollupValues(), false);
		return ((TaskSnapshot) getCurrentSnapshot()).remainingWork(start, end);
	}

	public double baselineCost(long start, long end) {
		if (isParentWithoutAssignments()) {
			TaskSnapshot snapshot = getBaselineSnapshot();
			if (snapshot != null && snapshot.getImportedBaselineCost() != null
					&& FieldContext.isScalar(start, end))
				return snapshot.getImportedBaselineCost().doubleValue();
			return TimeDistributedDataConsolidator.baselineCost(start, end, rollupValues())
				+ (snapshot == null ? 0.0D : snapshot.fixedCost(start, end));
		}
		if (getBaselineSnapshot() == null)
			return 0;

		return getBaselineSnapshot().baselineCost(start, end);
	}

	public long baselineWork(long start, long end) {
		if (isParentWithoutAssignments())
			return TimeDistributedDataConsolidator.baselineWork(start, end, rollupValues(), false);
		if (getBaselineSnapshot() == null)
			return 0;
		return getBaselineSnapshot().work(start, end);
	}

	/***************************************************************************
	 * EarnedValueValues
	 **************************************************************************/

	public double acwp(long start, long end) {
		if (isParentWithoutAssignments())
			return TimeDistributedDataConsolidator.acwp(start, end, earnedValueRollupValues());
		return ((TaskSnapshot) getCurrentSnapshot()).acwp(start, end);
	}

	public double bac(long start, long end) {
		if (isParentWithoutAssignments())
			return TimeDistributedDataConsolidator.bac(start, end, earnedValueRollupValues());
		return ((TaskSnapshot) getCurrentSnapshot()).bac(start, end);
	}

	public double bcwp(long start, long end) {
		if (isParentWithoutAssignments())
			return TimeDistributedDataConsolidator.bcwp(start, end, earnedValueRollupValues());
		return ((TaskSnapshot) getCurrentSnapshot()).bcwp(start, end);
	}

	public double bcws(long start, long end) {
		if (isParentWithoutAssignments())
			return TimeDistributedDataConsolidator.bcws(start, end, earnedValueRollupValues());
		return ((TaskSnapshot) getCurrentSnapshot()).bcws(start, end);
	}

	boolean isInRange(long start, long finish) {
		long s = getStart();
		return (finish > s && start < getEnd());
	}

	private boolean isFieldHidden(FieldContext fieldContext) {
		return fieldContext != null && !isInRange(fieldContext.getStart(),fieldContext.getEnd());
	}

	private boolean isBaselineFieldHidden(int numBaseline,FieldContext fieldContext) {
		TaskSnapshot baseline = (TaskSnapshot) getSnapshot(Integer.valueOf(numBaseline));
		if (baseline == null)
			return true;

		 if (fieldContext == null) // the baseline exists, but no time range
			 return false;
		 return (fieldContext.getStart() >= baseline.getCurrentSchedule().getFinish() || fieldContext.getEnd() <= baseline.getCurrentSchedule().getStart());
	}

	private boolean isEarnedValueFieldHidden(FieldContext fieldContext) {
		if (isFieldHidden(fieldContext))
			return true;
		if (fieldContext == null)
			return false;
		return project.getStatusDate() < fieldContext.getStart();
	}

	/***************************************************************************
	 * Time Distributed Fields
	 **************************************************************************/
	public boolean fieldHideCost(FieldContext fieldContext) {
		return isFieldHidden(fieldContext) || TimeDistributedFieldVisibility.hasUnknownManualCost(java.util.List.of(this), fieldContext, false, false);
	}
	public boolean fieldHideRemainingCost(FieldContext fieldContext) {
		return fieldHideCost(fieldContext);
	}
	@Override
	public boolean fieldHideAcwp(FieldContext context) {
		return isFieldHidden(context) || TimeDistributedFieldVisibility.hasUnknownManualCost(java.util.List.of(this), context, true, true);
	}
	public boolean fieldHideWork(FieldContext fieldContext) {
		return isFieldHidden(fieldContext) || getProject() != null && getProject().hasImportedAggregateWork() && TimeDistributedFieldVisibility.hasUnknownAggregate(java.util.List.of(this), fieldContext, false);
	}
	public boolean fieldHideActualCost(FieldContext fieldContext) {
		return isFieldHidden(fieldContext) || TimeDistributedFieldVisibility.hasUnknownManualCost(java.util.List.of(this), fieldContext, true, false);
	}
	public boolean fieldHideActualWork(FieldContext fieldContext) {
		return isFieldHidden(fieldContext) || getProject() != null && getProject().hasImportedAggregateWork() && TimeDistributedFieldVisibility.hasUnknownAggregate(java.util.List.of(this), fieldContext, true);
	}
	public boolean fieldHideRemainingWork(FieldContext fieldContext) {
		return getProject() != null && getProject().hasImportedAggregateWork() && (isFieldHidden(fieldContext) || TimeDistributedFieldVisibility.hasUnknownRemaining(java.util.List.of(this), fieldContext));
	}
	public boolean fieldHideBaselineCost(int numBaseline,FieldContext fieldContext) {
		return isBaselineFieldHidden(numBaseline,fieldContext);
	}
	public boolean fieldHideBaselineWork(int numBaseline,FieldContext fieldContext) {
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
		return getFixedCost(fieldContext)
				+ cost(FieldContext.start(fieldContext), FieldContext
						.end(fieldContext));
	}

	public long getWork(FieldContext fieldContext) {
		return work(FieldContext.start(fieldContext), FieldContext
				.end(fieldContext));
	}
	public double getActualFixedCost(FieldContext fieldContext) {
		return fixedCost(FieldContext.start(fieldContext), Math.min(getStop(),FieldContext // only up to completion
				.end(fieldContext)));
	}
	public double getFixedCost(FieldContext fieldContext) {
		if (!FieldContext.hasInterval(fieldContext))
			return ((TaskSnapshot) getCurrentSnapshot()).getFixedCost();

		return fixedCost(FieldContext.start(fieldContext), FieldContext
				.end(fieldContext));
	}

	public double actualFixedCost(long start, long end) {
		return fixedCost(start,Math.min(getStop(),end));
	}

	/** Calculate the fixed cost for the task given its accrual type and percent complete
	 */
	public double fixedCost(long start, long end) {
		if (isParentWithoutAssignments()) {
			return TimeDistributedDataConsolidator.fixedCost(start, end, activeRollupValues());
		}
		return FixedCostAccrualCalculator.calculate(Accrual.Kind.fromCodeOrNull(getFixedCostAccrual()),
			getFixedCost(), getStart(), getEnd(), getDurationMillis(), getEffectiveWorkCalendar(), start, end);
	}
	public boolean fieldHideActualFixedCost(FieldContext fieldContext) {
		return false;
	}



	public double getActualCost(FieldContext fieldContext) {
		return getActualFixedCost(fieldContext) + actualCost(FieldContext.start(fieldContext), FieldContext
				.end(fieldContext));
	}

	public long getActualWork(FieldContext fieldContext) {
		return actualWork(FieldContext.start(fieldContext), FieldContext
				.end(fieldContext));
	}
	public long getRemainingWork(FieldContext fieldContext) {
		return remainingWork(FieldContext.start(fieldContext),FieldContext.end(fieldContext));
	}
	public long getRemainingWork() {
		return getRemainingWork(null);
	}
	public double getRemainingCost(FieldContext fieldContext) {
		return getCost(fieldContext) - getActualCost(fieldContext);
	}


	//Baseline versions
	public double getBaselineCost(int numBaseline, FieldContext fieldContext) {
		TaskSnapshot snapshot = (TaskSnapshot) getSnapshot(Integer.valueOf(
				numBaseline));
		if (snapshot == null)
			return 0.0D;
		return getBaselineCost(numBaseline, FieldContext.start(fieldContext), FieldContext.end(fieldContext));
	}

	public long getBaselineWork(int numBaseline, FieldContext fieldContext) {
		TaskSnapshot snapshot = (TaskSnapshot) getSnapshot(Integer.valueOf(
				numBaseline));
		if (snapshot == null)
			return 0L;
		return ((TaskSnapshot) getSnapshot(Integer.valueOf(numBaseline))).work(
				FieldContext.start(fieldContext), FieldContext
						.end(fieldContext));
	}

	public void calcDataBetween(Object type, TimeIteratorGenerator generator,
			CalculatedValues values) {
		((TaskSnapshot) getCurrentSnapshot()).calcDataBetween(type, generator,
				values);

	}


	public void setPercentComplete(double percentComplete) {
		requireEditableSchedule();
		if (percentComplete > 1.0) {
			logger.warning("percent complete more than 100%");
			percentComplete = 1.0;
		} else if (percentComplete < 0){
			logger.warning("percent complete less than 0%");
			percentComplete = 0.0;
		}
		importedPercentComplete = null;
		importedPercentWorkComplete = null;
		updateInactivePercentComplete(percentComplete);
		updateAssignmentPercentComplete(percentComplete);
		if (!isZeroDuration()) {
			long actualDuration = DateTime.closestDate(getDurationMillis() * percentComplete);
			setActualDuration(actualDuration);
			// MS Project records the planned start as the actual start as soon
			// as work begins. Assignment-driven tasks get this through
			// setStop(), but tasks without assignments otherwise remained with
			// an empty Actual Start even after Actual Finish/100% was entered.
			if (percentComplete > 0.0D && getActualStart() == 0L && !isWbsParent() && getStart() != 0L)
				setActualStart(getStart());
			long stop = getEffectiveWorkCalendar().add(getStart(), actualDuration, false);
			DeepChildWalker.recursivelyTreatBranch(getProject().getTaskOutline(),
					this, new java.util.function.Consumer<Object>() {
						public void accept(Object arg0) {
							if (arg0 == null) {
								return;
							}
							Object nodeObject = ((Node) arg0).getImpl();
							if (nodeObject instanceof NormalTask task) { // do not treat assignments
								task.setStop(Math.min(stop,task.getEnd())); // do within range of task
							}
						}
					});
		}
	}

	/**
	 * Restores an external task-level percentage without overwriting the
	 * independently imported assignment percentages.
	 */
	public void setImportedPercentComplete(double percentComplete) {
		if (Double.isNaN(percentComplete) || Double.isInfinite(percentComplete))
			throw new IllegalArgumentException("Percent complete must be finite");
		setTaskPercentDisplayOverride(percentComplete);
	}

	/** Explicit Task Sheet or Ribbon duration progress, not import or Mark on Track. */
	void setAuthoredPercentComplete(double fraction) {
		setPercentComplete(fraction);
		// Keep exact display for a legitimate authored fraction after assignment/calendar rounding.
		if (Math.abs(getPercentComplete() - fraction) > 1e-10D)
			setTaskPercentDisplayOverride(fraction);
	}

	private void setTaskPercentDisplayOverride(double fraction) {
		importedPercentComplete = Math.max(0.0D, Math.min(1.0D, fraction));
		getCurrentSchedule().setPercentComplete(importedPercentComplete.doubleValue());
	}

	/** Returns the task-level percentage override, if any. */
	public Double getImportedPercentCompleteOverride() {
		return importedPercentComplete;
	}

	/** Restores imported task-level progress metadata without touching assignment progress. */
	public void restoreImportedPercentCompleteOverride(Double percentComplete) {
		importedPercentComplete = percentComplete;
		if (percentComplete != null) getCurrentSchedule().setPercentComplete(percentComplete.doubleValue());
	}

	private void updateAssignmentPercentComplete(double percentComplete) {
		final double pc = percentComplete;
		for (Association association : getAssignments())
			((Assignment) association).setPercentComplete(pc);
	}

	public double getPercentWorkComplete() {
		if (isWbsParent())
			return PercentWorkCompleteService.aggregate(this);
		if (importedPercentWorkComplete != null)
			return importedPercentWorkComplete.doubleValue();
		long work = Duration.millis(getWork(null));
		if (work == 0)
			return Double.isNaN(percentWorkCompleteOverride) ? 0.0d : percentWorkCompleteOverride;
		else
			return ((double) Duration.millis(getActualWork(null))) / work;
	}

	public void setPercentWorkComplete(double percentWorkComplete) {
		requireEditableSchedule();
		if (percentWorkComplete < 0)
			percentWorkComplete = 0;
		if (percentWorkComplete > 1)
			percentWorkComplete = 1;
		if (isWbsParent()) {
			PercentWorkCompleteService.distribute(this, percentWorkComplete);
			return;
		}
		importedPercentWorkComplete = null;
		long work = Duration.millis(getWork(null));
		if (work == 0L) {
			percentWorkCompleteOverride = percentWorkComplete;
			return;
		}
		percentWorkCompleteOverride = Double.NaN;
		double durationPercentComplete = getPercentComplete();
		// Actual Finish is derived from duration completion. Complete the task at
		// 100% work and reopen it when work is withdrawn from a finished task.
		// Otherwise preserve independently recorded duration progress (#371).
		boolean reopening = durationPercentComplete == 1d && getPercentWorkComplete() == 1d;
		updateAssignmentPercentComplete(percentWorkComplete);
		setImportedPercentComplete(percentWorkComplete == 1d || reopening
			? percentWorkComplete : durationPercentComplete);
	}

	Double getImportedPercentWorkCompleteOverride() {
		return importedPercentWorkComplete;
	}

	/** Restores external task work completion without rewriting assignments. */
	public void setImportedPercentWorkComplete(double percentWorkComplete) {
		if (Double.isNaN(percentWorkComplete) || Double.isInfinite(percentWorkComplete))
			throw new IllegalArgumentException("Percent work complete must be finite");
		importedPercentWorkComplete = Math.max(0.0D, Math.min(1.0D, percentWorkComplete));
	}

	void applyPercentWorkCompleteOverride(double percentWorkComplete) {
		setPercentWorkComplete(DisplayMath.clampProgressValue(percentWorkComplete));
	}

	public boolean hasPercentWorkCompleteOverride() {
		return !Double.isNaN(percentWorkCompleteOverride);
	}

	/**
	 * Cleans up all links to and form this task and removes all assignments,
	 * including baseline ones.
	 *
	 * @param eventSource -
	 *            if not null, then events will be sent indicating the removal
	 *            of links and assignments
	 */
	void cleanUp(Object eventSource,boolean deep,boolean undo,boolean cleanDependencies) {
		super.cleanUp(eventSource,deep,undo,cleanDependencies); // gets rid of dependencies

		// for all snapshots
		if (deep){
			TaskSnapshot snapshot;
			for (int i = 0; i < Settings.numBaselines(); i++) {
				Integer snapshotId = Integer.valueOf(i);
				snapshot = (TaskSnapshot) getSnapshot(snapshotId);
				if (snapshot != null) {
					// send events only for current snapshot
					Object useEventSource = (getCurrentSnapshot() == snapshot) ? eventSource
							: null;

					ArrayList<Assignment> toRemove = new ArrayList<>(snapshot.getAssignments().size());
					AssignmentService.getInstance().remove(
						snapshot.getAssignments(), toRemove);
					AssignmentService.getInstance().remove(toRemove, useEventSource,false);
					for (Assignment assignment : toRemove)
						snapshot.removeAssignment(assignment);

					if (snapshot != getCurrentSnapshot())
						getProject().fireBaselineChanged(eventSource, this,
								snapshotId, false);
				}

			}
		}
	}

	public Collection childrenToRollup() {
		Collection<?> assignments = ((TaskSnapshot) getCurrentSnapshot()).getHasAssignments().childrenToRollup();
		if (assignments != null)
			for (Object value : assignments)
				if (value instanceof Assignment assignment && !assignment.isDefault()) return assignments;
		Collection<Node> nodes = getWbsChildrenNodes();
		if (nodes == null || nodes.isEmpty()) return java.util.Collections.emptyList();
		java.util.ArrayList<Task> children = new java.util.ArrayList<>(nodes.size());
		for (Object value : nodes)
			if (value instanceof Node node && node.getImpl() instanceof Task child) children.add(child);
		return children;
	}

	@SuppressWarnings("unchecked")
	private Collection<? extends HasTimeDistributedData> rollupValues() {
		// childrenToRollup returns either assignments or WBS tasks; both implement
		// HasTimeDistributedData, preserving the existing unfiltered summary rollup.
		return (Collection<? extends HasTimeDistributedData>) childrenToRollup();
	}

	/** Values that contribute to the corresponding work rollup. */
	public Collection<?> aggregateVisibilityChildren(boolean actual) {
		if (isParentWithoutAssignments()) return actual ? rollupValues() : activeRollupValues();
		return getAssignments();
	}
	private Collection<? extends HasTimeDistributedData> activeRollupValues() {
		if (isInactiveTask()) return rollupValues(); // retain historical task-row totals
		return rollupValues().stream()
			.filter(value -> !(value instanceof Task child) || !child.isInactiveTask()).toList();
	}

	@SuppressWarnings("unchecked")
	private Collection<? extends EarnedValueValues> earnedValueRollupValues() {
		// The same rollup children are NormalTask instances or assignments, both of
		// which expose earned-value data.
		return (Collection<? extends EarnedValueValues>) childrenToRollup();
	}

	// some functions useful for API
	public double getCost() {
		return getCost(null);
	}

	public double getBaselineCost() {
		return getBaselineCost(0, null);
	}

	public double getBaselineCost(int number) {
		return getBaselineCost(number, null);
	}

	public double getWork() {
		return getWork(null);
	}

	public double getBaselineWork() {
		return getBaselineWork(0, null);
	}

	public double getBaselineWork(int number) {
		return getBaselineWork(number, null);
	}


/**
 *  Useful for drawing bars
 */
	public long getTotalSlackStart() {
		return (getConstraintTypeKind() == ConstraintType.Kind.ALAP) ? getEarlyStart() : getEarlyFinish();

	}
/**
 *  Useful for drawing bars
 */	public long getTotalSlackEnd() {
		return (getConstraintTypeKind() == ConstraintType.Kind.ALAP) ? getLateStart() : getLateFinish();
	}

	/** Adds work around the gaps projected onto this candidate schedule start. */
	private long addWorkAroundSplits(long start, long duration, boolean useSooner) {
		return addWorkAroundAnchoredGaps(start, start, duration, useSooner, splitGapsAt(start));
	}

	private List<TaskSplitInterval> splitGapsAt(long start) {
		long currentStart = getStart();
		if (currentStart == start || !translatesSplitGaps()) return taskSplitIntervals;
		WorkCalendar calendar = getEffectiveWorkCalendar();
		SplitRelocation origin = currentSplitRelocation(currentStart, calendar);
		return origin == null ? translateSplitGaps(taskSplitIntervals, currentStart, start, calendar)
			: translateSplitGaps(origin.origin().intervals(), origin.originStart(), start, calendar);
	}

	/**
	 * Whether the offset from this date is the span of the task with its gaps. That holds for late dates, which
	 * the backward pass keeps negative, and for a start taken from a required finish (FNET, FNLT, FF, SF).
	 * A started task keeps its start, so a required finish only measures its remaining work.
	 */
	private boolean offsetsBySplitSpan(long date, boolean ahead) {
		if (taskSplitIntervals.isEmpty() || getStart() <= 0L) return false;
		return date < 0L || !ahead && getPercentComplete() == 0.0d;
	}

	/**
	 * Moves a date by the span of the task from its current start to the given finish. The gaps keep their
	 * working time wherever the task starts, so the span from the current start applies to every date.
	 */
	private long offsetBySplitSpan(WorkCalendar calendar, long date, long finish, boolean ahead, boolean useSooner) {
		long span = calendar.compare(finish, getStart(), false);
		return calendar.add(date, ahead ? span : -span, useSooner);
	}

	/** The finish of a flat assignment contour once the gaps held by the task are added to it. */
	private long finishAroundSplits(Assignment assignment, long startDate, long dependencyDate, boolean useSooner) {
		WorkCalendar calendar = assignment.getEffectiveWorkCalendar();
		List<TaskSplitInterval> gaps = splitGapsAt(startDate);
		long start = assignment.computeStart(startDate, dependencyDate);
		long duration = assignment.getDuration();
		double complete = assignment.getPercentComplete();
		if (complete > 0D && complete < 1D && dependencyDate > 0L) {
			// A predecessor of a started task delays only the remaining work.
			long actual = assignment.getActualDuration();
			long stop = addWorkAroundAnchoredGaps(calendar, startDate, start, actual, true, gaps);
			if (dependencyDate > stop)
				return addWorkAroundAnchoredGaps(calendar, startDate, dependencyDate, duration - actual, useSooner, gaps);
		}
		return addWorkAroundAnchoredGaps(calendar, startDate, start, duration, useSooner, gaps);
	}

	/** The working cursor can advance independently; gap offsets always belong to the task start. */
	private long addWorkAroundAnchoredGaps(long anchor, long position, long remaining, boolean useSooner,
			List<TaskSplitInterval> gaps) {
		return addWorkAroundAnchoredGaps(getEffectiveWorkCalendar(), anchor, position, remaining, useSooner, gaps);
	}

	private static long addWorkAroundAnchoredGaps(WorkCalendar calendar, long anchor, long position, long remaining,
			boolean useSooner, List<TaskSplitInterval> gaps) {
		for (TaskSplitInterval split : gaps) {
			long gapStart = anchor + split.startOffset();
			long gapEnd = anchor + split.endOffset();
			if (gapStart <= position) {
				position = Math.max(position, gapEnd);
				continue;
			}
			long segment = calendar.compare(gapStart, position, false);
			if (segment >= remaining) break;
			remaining -= segment;
			position = calendar.adjustInsideCalendar(gapEnd, false);
		}
		return calendar.add(position, remaining, useSooner);
	}

	/**
	 * Commit the same gap projection used to calculate the finish before the scheduler replaces
	 * the current start. Keep the existing elapsed offsets in the task and MPO compatibility
	 * layer; only the relocation from one scheduled start to another uses working positions.
	 */
	public void relocateSplitGaps(long newStart) {
		if (taskSplitIntervals.isEmpty() && splitRelocation == null) return;
		long oldStart = getStart();
		if (oldStart <= 0L || newStart <= 0L || oldStart == newStart || !translatesSplitGaps()) return;
		WorkCalendar calendar = getEffectiveWorkCalendar();
		SplitRelocation anchor = currentSplitRelocation(oldStart, calendar);
		if (anchor == null) {
			initializeSplitProvenance();
			anchor = new SplitRelocation(oldStart, oldStart, splitIntervals(), calendar.getConcreteInstance());
		}
		TaskSplitIntervalSet origin = anchor.origin();
		long originStart = anchor.originStart();
		applySplitIntervals(TaskSplitIntervalSet.of(
			translateSplitGaps(origin.manual(), originStart, newStart, calendar),
			translateSplitGaps(origin.levelingGenerated(), originStart, newStart, calendar),
			translateSplitGaps(origin.imported(), originStart, newStart, calendar)));
		if (newStart != originStart && !origin.intervals().isEmpty()) {
			splitRelocation = new SplitRelocation(originStart, newStart, origin, anchor.calendar());
		}
	}

	private SplitRelocation currentSplitRelocation(long currentStart, WorkCalendar calendar) {
		SplitRelocation anchor = splitRelocation;
		// Explicit schedule edits or changes to the effective calendar must use the
		// current visible gaps as their starting point, not an obsolete projection.
		return anchor != null && anchor.appliedStart() == currentStart
			&& anchor.calendar() == calendar.getConcreteInstance() ? anchor : null;
	}

	private boolean translatesSplitGaps() {
		return keepsSplitGapsOnTaskOnly() && !isWbsParent() && !isSubproject()
			&& !isManuallyScheduled() && !isInactiveTask()
			&& getActualStart() == 0L && getPercentComplete() == 0.0d
			&& !Duration.isElapsed(getRawDuration());
	}

	private static List<TaskSplitInterval> translateSplitGaps(List<TaskSplitInterval> original, long oldStart,
			long newStart, WorkCalendar calendar) {
		if (original.isEmpty() || oldStart <= 0L || newStart <= 0L || oldStart == newStart) return original;
		List<TaskSplitInterval> translated = new ArrayList<>(original.size());
		for (TaskSplitInterval gap : original) {
			long from = translateSplitBoundary(oldStart + gap.startOffset(), oldStart, newStart, calendar);
			long to = translateSplitBoundary(oldStart + gap.endOffset(), oldStart, newStart, calendar);
			// A purely nonworking gap may map into a continuous work interval. It has no capacity
			// to withhold there; all positive-working gaps keep their original work length.
			if (to > from) translated.add(new TaskSplitInterval(from - newStart, to - newStart));
		}
		return translated;
	}

	private static long translateSplitBoundary(long boundary, long oldStart, long newStart, WorkCalendar calendar) {
		long workOffset = calendar.compare(boundary, oldStart, false);
		// A close and the next open can have the same working position. Prefer the
		// original boundary side when the destination also has a nonworking break.
		boolean useSooner = boundary <= calendar.add(oldStart, workOffset, true);
		return calendar.add(newStart, workOffset, useSooner);
	}

	/**
	 * A legacy started, unmarked zero-effort task may own an explicitly saved
	 * positive wall-clock window (e.g. POD actual start and scheduled finish).
	 * That window is not an instantaneous milestone and is not performed work.
	 * An explicit Duration=0 edit sets start/finish equal, so does not create
	 * this history shape. Never apply it to real assignments or recorded work.
	 */
	public boolean hasStartedZeroEffortWindow() {
		if (isWbsParent() || isExternal() || isSubproject() || isManuallyScheduled() || isMarkTaskAsMilestone()
				|| hasRealAssignments() || Duration.millis(getRawDuration()) != 0L
				|| getActualStart() <= 0L || getActualStart() != getCurrentSchedule().getStart()
				|| getCurrentSchedule().getFinish() <= getCurrentSchedule().getStart()
				|| getPercentComplete() != 0D || !taskSplitIntervals.isEmpty() || splitRelocation != null
				|| importedUnassignedWork != null && importedUnassignedWork != 0L)
			return false;
		for (Association value : getAssignments()) {
			Assignment row = (Assignment) value;
			var stored = row.storedValues();
			if (!row.isDefault() || stored.duration() != 0L || stored.delay() != 0L
					|| stored.levelingDelay() != 0L || stored.percentComplete() != 0D
					|| row.getImportedAggregateWork() != null || row.hasHistoricalFlatWork()
					|| row.hasImportedTimephasedWork() || row.getLevelingSplitState() != null)
				return false;
		}
		return true;
	}

	public long calcOffsetFrom(long startDate, long dependencyDate, boolean ahead, boolean remainingOnly, boolean useSooner) {

		//		This is a task based implementation- for parents dont use their assignments
		if (isWbsParent()) {
			long d = remainingOnly ? Duration.millis(getRemainingDuration()) : getDurationMillis();
			if (!ahead)
				d = -d;
			return getEffectiveWorkCalendar().add(startDate,d,useSooner);
		}
		// A task without assignments is scheduled directly from its task
		// duration. Returning the empty-assignment sentinel (0/Long.MAX_VALUE)
		// makes finish-based dependencies retain stale successor dates.
		if (!hasRealAssignments()) {
			long d = remainingOnly ? Duration.millis(getRemainingDuration()) : getDurationMillis();
			if (!ahead)
				d = -d;
			// The recorded positive span of a started zero-effort task is independent
			// of the working calendar. Preserve it through the signed schedule projection.
			if (hasStartedZeroEffortWindow()) {
				if (startDate == 0L || startDate == Long.MAX_VALUE || startDate == Long.MIN_VALUE) return startDate;
				long span = getCurrentSchedule().getFinish() - getCurrentSchedule().getStart();
				return ahead ? startDate + span : startDate - span;
			}
			// An instantaneous task has no calendar span to normalize. Keep its authored boundary.
			if (!isManuallyScheduled() && Duration.millis(getRawDuration()) == 0L
					&& taskSplitIntervals.isEmpty() && splitRelocation == null
					&& Duration.millis(getActualDuration()) == 0L
					&& (getActualStart() == 0L || getCurrentSchedule().getStart() == getCurrentSchedule().getFinish()))
				return ahead && getPercentComplete() == 0D ? Math.max(startDate, dependencyDate) : startDate;
			long start = startDate;
			// A progressed split has a fixed actual prefix and gaps relative to
			// the actual start. Advancing the prefix on a continuous calendar skips its
			// historical interruptions; anchoring gaps at the resume cursor applies the
			// wrong interruptions to the remaining work.
			if (ahead && remainingOnly && startDate == getActualStart() && hasProgressedSplit()) {
				long actualEnd = addWorkAroundAnchoredGaps(startDate, startDate,
					Duration.millis(getActualDuration()), true, taskSplitIntervals);
				if (d == 0L) return actualEnd;
				return addWorkAroundAnchoredGaps(startDate, Math.max(actualEnd, dependencyDate),
					d, useSooner, taskSplitIntervals);
			}
			if (ahead && getPercentComplete() == 0.0d && dependencyDate > start)
				start = dependencyDate;
			if (getPercentComplete() > 0.0d)
				start = getEffectiveWorkCalendar().add(start, Duration.millis(getActualDuration()), useSooner);
			if (ahead && startDate >= 0 && (!taskSplitIntervals.isEmpty() || splitRelocation != null))
				return addWorkAroundSplits(start, d, useSooner);
			if (offsetsBySplitSpan(startDate, ahead)) {
				WorkCalendar calendar = getEffectiveWorkCalendar();
				long finish = addWorkAroundAnchoredGaps(getStart(), getStart(), getDurationMillis(), true, taskSplitIntervals);
				return offsetBySplitSpan(calendar, startDate, finish, ahead, useSooner);
			}
			return getEffectiveWorkCalendar().add(start, d, useSooner);
		}
//
//
//		This is an assignment based implementation

		long result;
		if (startDate < 0)
			result = ahead ? Long.MIN_VALUE : 0;
		else
			result = ahead ? 0 : Long.MAX_VALUE;
		boolean holdsSplitGaps = (!taskSplitIntervals.isEmpty() || splitRelocation != null)
			&& !isSubproject() && !Duration.isElapsed(getRawDuration());
		boolean bySplitSpan = holdsSplitGaps && offsetsBySplitSpan(startDate, ahead);
		for (Association association : getAssignments()) {
			Assignment assignment = (Assignment) association;
			long offsetDate;
			if (bySplitSpan && hasFlatContour(assignment))
				offsetDate = offsetBySplitSpan(assignment.getEffectiveWorkCalendar(), startDate,
					finishAroundSplits(assignment, getStart(), getStart(), true), ahead, useSooner);
			else if (bySplitSpan && assignment.splitGapTime(getStart(), assignment.getStart(), taskSplitIntervals) > 0L)
				offsetDate = offsetBySplitSpan(assignment.getEffectiveWorkCalendar(), startDate,
					assignment.getEffectiveWorkCalendar().add(
						assignment.calcOffsetFrom(getStart(), getStart(), true, true, true),
						assignment.splitGapTime(getStart(), assignment.getStart(), taskSplitIntervals), true),
					ahead, useSooner);
			else if (ahead && remainingOnly && startDate >= 0L && holdsSplitGaps && hasFlatContour(assignment))
				offsetDate = finishAroundSplits(assignment, startDate, dependencyDate, useSooner);
			else {
				offsetDate = assignment.calcOffsetFrom(startDate,dependencyDate,ahead,remainingOnly,useSooner);
				if (ahead && startDate >= 0L && holdsSplitGaps && !hasFlatContour(assignment))
					offsetDate = assignment.getEffectiveWorkCalendar().add(offsetDate, assignment.splitGapTime(
						startDate, assignment.computeStart(startDate, dependencyDate), splitGapsAt(startDate)), useSooner);
			}
			result = ahead ? Math.max(result,offsetDate) : Math.min(result,offsetDate);
		}
		return result;
	}

	public long calcActiveAssignmentDuration(WorkCalendar workCalendarToUse) {
		return ((TaskSnapshot) getCurrentSnapshot()).calcActiveAssignmentDuration(workCalendarToUse);
	}

	public void moveRemainingToDate(long date) {
		date = getEffectiveWorkCalendar().adjustInsideCalendar(date,false);
		if (getActualStart() == 0L)
			setStart(date); // if not started, change start
		else if (inProgress()) {
			for (Association association : getAssignments()) {
				Assignment assignment = (Assignment) association;
				assignment.moveRemainingToDate(date);
			}
		} // do nothing for completed tasks
	}
	/**
	 * Moves the task-level start and finish of a task that has real assignments, keeping its
	 * duration. An assignment's start is the task schedule start plus its own delay, so the
	 * assignments follow the task by themselves; shifting them as well (as the Gantt bar move
	 * in {@link #moveInterval} does for an assignment-driven bar) would apply the move twice.
	 */
	void moveScheduleKeepingAssignmentDelays(Object eventSource, long start, long end) {
		shiftScheduleKeepingAssignmentDelays(start, end);
		finishIntervalMove(eventSource, TaskIntervalMove.Kind.TASK_SHIFT, false);
	}

	private void shiftScheduleKeepingAssignmentDelays(long start, long end) {
		WorkCalendar cal = getEffectiveWorkCalendar();
		setCurrentScheduleStart(start);
		setCurrentScheduleFinish(end);
		setRawDuration(Duration.setAsEstimated(cal.compare(end, start, false), estimated));
	}

	/**
	 * The one post-processing stage of an interval move: what is invalidated, recalculated and
	 * propagated to the parents follows from the kind of move that was applied, in this fixed order.
	 */
	private void finishIntervalMove(Object eventSource, TaskIntervalMove.Kind kind, boolean startMoved) {
		if (isManuallyScheduled() && kind != TaskIntervalMove.Kind.ASSIGNMENT_DRAG)
			setManualDates(getStart(), getEnd());
		if (kind.invalidatesDependents())
			markAllDependentTasksAsNeedingRecalculation(true);
		if (kind.recalculates()) {
			// Only a direct move of an independent source has already fixed a
			// different start without creating a date constraint. An incoming
			// dependency or summary bound still belongs to the scheduler.
			boolean resolvedInterval = startMoved && (kind == TaskIntervalMove.Kind.LEAF_SCHEDULE
				|| kind == TaskIntervalMove.Kind.SEGMENT_DRAG);
			recalculateIntervalEdit(eventSource, resolvedInterval);
		}
		assignParentActualDatesFromChildren();
	}

	/** A directly moved independent forward source needs propagation rather than
	 * a second location decision. Imported shaped work also needs this when a
	 * split has already resolved its explicit gap and finish. All authored
	 * constraints, incoming/WBS bounds, actuals, leveling and backward scheduling
	 * remain with the ordinary CPM calculation. */
	private void recalculateIntervalEdit(Object eventSource, boolean resolvedInterval) {
		if (resolvedInterval && canPropagateResolvedInterval())
			TaskSchedule.withResolvedIntervalSource(this, () -> recalculate(eventSource));
		else
			recalculate(eventSource);
	}

	private boolean canPropagateResolvedInterval() {
		if (!getProject().isForward() || getOwningProject() != getProject() || isInSubproject()
				|| isManuallyScheduled() || isInactiveTask() || isWbsParent() || isExternal() || isSubproject()
				|| getWbsParentTask() != null || !getPredecessorList().isEmpty()
				|| getConstraintTypeKind() != ConstraintType.Kind.ASAP
				|| getActualStart() != 0L || getPercentComplete() != 0D
				|| Duration.millis(getLevelingDelay()) != 0L)
			return false;
		for (Association association : getAssignments()) {
			Assignment assignment = (Assignment) association;
			if (assignment.getActualStart() != 0L || assignment.getPercentComplete() != 0D
					|| Duration.millis(assignment.getLevelingDelay()) != 0L)
				return false;
		}
		return true;
	}

	/** Date-only history of a direct unassigned start edit must replay the
	 * preceding resolved source span, not derive a different source location. */
	public boolean hasResolvedStartHistory(long previousStart) {
		return previousStart != getStart() && !hasRealAssignments() && canPropagateResolvedInterval();
	}

	/** Only a split of an independent shaped work source uses this history path. */
	public boolean hasResolvedSplitHistory() {
		return hasShapedWorkForResolvedSplit() && canPropagateResolvedInterval();
	}

	/** Restore this particular source's authored detail, then propagate its dates.
	 * If another change established a predecessor, actuals or other bound,
	 * use normal scheduling instead. Ordinary detail restoration is unchanged. */
	public void restoreResolvedIntervalDetail(Object source, Object backup) {
		if (canPropagateResolvedInterval())
			TaskSchedule.withResolvedIntervalSource(this, () -> restoreDetail(source, backup, false));
		else
			restoreDetail(source, backup, false);
	}

	private boolean hasShapedWorkForResolvedSplit() {
		if (!hasRealAssignments()) return false;
		for (Association association : getAssignments()) {
			Assignment assignment = (Assignment) association;
			if (!hasFlatContour(assignment)) return true;
		}
		return false;
	}

	public void moveInterval(Object eventSource, long start, long end, ScheduleInterval oldInterval, boolean isChild) {
		moveInterval(eventSource, start, end, oldInterval, isChild, requestFromValues(start, oldInterval));
	}

	/**
	 * Adapter for callers that have no gesture, such as undo replay and direct model calls: the only
	 * place where the requested operation is derived from the dates. Gantt drags carry an explicit
	 * {@link IntervalDragRequest} instead.
	 */
	private IntervalDragRequest requestFromValues(long start, ScheduleInterval oldInterval) {
		WorkCalendar cal = getEffectiveWorkCalendar();
		boolean startMoved = cal.compare(cal.adjustInsideCalendar(start, false), oldInterval.getStart(), false) != 0;
		boolean first = isWbsParent() || isExternal() || isSubproject() || hasRealAssignments()
			? cal.compare(oldInterval.getStart(), getEarliestAssignmentStart(), false) == 0 : true;
		IntervalIdentity identity = new IntervalIdentity(first ? 0 : 1,
			first ? IntervalRole.FIRST : IntervalRole.MIDDLE);
		return new IntervalDragRequest(startMoved ? IntervalDragRequest.Operation.MOVE
			: IntervalDragRequest.Operation.RESIZE_END, identity, IntervalDragRequest.Scope.INTERVAL);
	}

	public void moveInterval(Object eventSource, long start, long end, ScheduleInterval oldInterval, boolean isChild,
			IntervalDragRequest request) {
		WorkCalendar cal = getEffectiveWorkCalendar();
		long originalStart = getStart();
		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(request, start, end, oldInterval, getStart(), getEnd(),
			isMilestone(), !isWbsParent() && !isExternal() && !isSubproject() && !hasRealAssignments(),
			!taskSplitIntervals.isEmpty(), this::getEarliestAssignmentStart, cal, calculationContext());
		switch (plan.kind()) {
			case NO_CHANGE:
				return;
			case MILESTONE:
				setCurrentScheduleStart(plan.start());
				setCurrentScheduleFinish(plan.start());
				setRawDuration(0L);
				break;
			case LEAF_SCHEDULE:
				setCurrentScheduleStart(plan.start());
				applyIntervalDuration(Duration.setAsEstimated(cal.compare(plan.end(), plan.start(), false), estimated));
				setCurrentScheduleFinish(plan.end());
				break;
			case TASK_SHIFT:
				shiftScheduleKeepingAssignmentDelays(plan.start(), plan.end());
				break;
			case SEGMENT_DRAG:
				if (!moveSegment(request, plan, cal))
					return;
				break;
			case ASSIGNMENT_DRAG:
				for (Association association : getAssignments()) {
					Assignment assignment = (Assignment) association;
					assignment.moveInterval(eventSource, plan.start(), plan.end(), oldInterval, true);
				}
				setRawDuration(getDurationMillis()); // this fixes all sorts of pbs
				break;
		}
		finishIntervalMove(eventSource, plan.kind(), getStart() != originalStart);
	}

	/** The enclosing interval command owns rollback and publication; do not emit an intermediate
	 * duration pulse before its final scheduling pass. Direct model calls keep the normal duration
	 * transaction. */
	private void applyIntervalDuration(long duration) {
		if (getProject() != null && getProject().getMutationState().hasActiveScopeForCurrentThread()) {
			requireEditableSchedule();
			applyDurationForBatch(duration);
		} else {
			setDuration(duration);
		}
	}

	/**
	 * Applies a drag of one segment of a split task. The segments after the dragged one follow a resized
	 * end by working time, every segment keeps its own work, and the gaps are rebuilt between the
	 * resulting segments. Returns false when the dragged segment no longer exists.
	 */
	private boolean moveSegment(IntervalDragRequest request, TaskIntervalMove.Plan plan, WorkCalendar cal) {
		ArrayList<ScheduleInterval> segments = new ArrayList<>();
		consumeIntervals(segments::add);
		TaskSegmentMove.Result result = TaskSegmentMove.apply(segments, getStart(), getEnd(),
			request.interval().index(), request.operation(), plan.start(), plan.end(), cal);
		if (result == null)
			return false;
		long duration = getDurationMillis() + result.workChange();
		setCurrentScheduleStart(result.start());
		applyIntervalDuration(Duration.setAsEstimated(duration, estimated));
		applySplitIntervals(TaskSplitIntervalSet.of(result.gaps(), java.util.List.of(), java.util.List.of()));
		setCurrentScheduleFinish(result.finish());
		return true;
	}

	/** Moves a Gantt task bar by its requested start while retaining its work duration. */
	public void moveIntervalPreservingDuration(Object eventSource, long start, long end,
			ScheduleInterval oldInterval, boolean isChild, IntervalDragRequest request) {
		if (isChild || isMilestone() || isWbsParent() || isExternal() || isSubproject() || hasRealAssignments()) {
			moveInterval(eventSource, start, end, oldInterval, isChild, request);
			return;
		}
		WorkCalendar calendar = getEffectiveWorkCalendar();
		long newStart = calendar.adjustInsideCalendar(start, false);
		long duration = getDuration();
		long newEnd = duration == 0L ? newStart : calendar.add(newStart, duration, true);
		moveInterval(eventSource, newStart, newEnd, oldInterval, false, request);
	}


	public void split(Object eventSource, long from, long to) {
		split(eventSource, from, to, false);
	}

	/** Applies a split created by resource leveling so Clear Leveling can remove only generated gaps. */
	public void splitForLeveling(Object eventSource, long from, long to) {
		split(eventSource, from, to, true);
	}

	private void split(Object eventSource, long from, long to, boolean levelingGenerated) {
		long originalEnd = getEnd();
		WorkCalendar calendar = getEffectiveWorkCalendar();
		from = calendar.adjustInsideCalendar(from, false);
		to = calendar.adjustInsideCalendar(to, false);
		if (from == to) {
			WorkDay workDay = calendar.getConcreteInstance().getWorkDay(from);
			to = calendar.add(from, workDay.getDuration(), false);
		}
		from = Math.max(from, getStart());
		to = Math.min(to, getEnd());
		if (to <= from) return;
		TaskSplitInterval added = new TaskSplitInterval(from - getStart(), to - getStart());
		initializeSplitProvenance();
		TaskSplitIntervalSet current = splitIntervals();
		if (current.covers(added, levelingGenerated)) return;
		TaskSplitIntervalSet updated = current.withInterval(added, levelingGenerated);
		long addedGapLength = updated.totalLength() - current.totalLength();
		if (addedGapLength < 0L) throw new IllegalStateException("Adding split provenance reduced task split coverage");
		long updatedFinish = addedGapLength == 0L ? originalEnd : Math.addExact(originalEnd, addedGapLength);
		applySplitIntervals(updated);
		if (addedGapLength > 0L) {
			// The gaps are wall-clock offsets, but a gap spanning a weekend delays the finish only by its
			// working time; adding its calendar length would also add the weekend (#2172).
			long addedWorkingGap = workingLength(updated) - workingLength(current);
			long workingFinish = calendar.add(originalEnd, addedWorkingGap, true);
			// Keep the wall-clock finish when it is the same working instant, so only a gap spanning
			// non-working time changes the result. Within one day the finish is the end of the work,
			// not the other side of a break (#3174).
			if (calendar.compare(updatedFinish, workingFinish, false) != 0
					|| DateTime.dayFloor(updatedFinish) == DateTime.dayFloor(workingFinish))
				updatedFinish = workingFinish;
			getCurrentSchedule().setFinish(updatedFinish);
		}
		setDirty(true);
		if (!levelingGenerated && getEnd() != originalEnd) {
			if (isManuallyScheduled()) setManualDates(getStart(), getEnd());
			markAllDependentTasksAsNeedingRecalculation(true);
			recalculateIntervalEdit(eventSource, hasShapedWorkForResolvedSplit());
		} else {
			getProject().fireScheduleChanged(eventSource, ScheduleEvent.SCHEDULE, this);
		}

	}

	/** Working time covered by the gaps of a set, measured from the task start. */
	private long workingLength(TaskSplitIntervalSet intervals) {
		WorkCalendar calendar = getEffectiveWorkCalendar();
		long start = getStart();
		long total = 0L;
		for (TaskSplitInterval gap : intervals.intervals())
			total += calendar.compare(start + gap.endOffset(), start + gap.startOffset(), false);
		return total;
	}

	public boolean clearLevelingGeneratedSplits(Object eventSource) {
		initializeSplitProvenance();
		TaskSplitIntervalSet current = splitIntervals();
		if (current.levelingGenerated().isEmpty()) return false;
		long originalEnd = getEnd();
		TaskSplitIntervalSet updated = current.withoutLevelingGenerated();
		long removedLength = current.totalLength() - updated.totalLength();
		if (removedLength > 0L) {
			WorkCalendar calendar = getEffectiveWorkCalendar();
			long updatedFinish = Math.subtractExact(originalEnd, removedLength);
			long workingFinish = calendar.add(originalEnd, -(workingLength(current) - workingLength(updated)), false);
			// Mirrors split(): do not leave the finish inside a break of the same day (#3174).
			if (calendar.compare(updatedFinish, workingFinish, false) == 0
					&& DateTime.dayFloor(updatedFinish) == DateTime.dayFloor(workingFinish))
				updatedFinish = workingFinish;
			getCurrentSchedule().setFinish(updatedFinish);
		}
		applySplitIntervals(updated);
		setDirty(true);
		getProject().fireScheduleChanged(eventSource, ScheduleEvent.SCHEDULE, this);
		return removedLength > 0L;
	}

	private void initializeSplitProvenance() {
		if (manualTaskSplitIntervals == null) manualTaskSplitIntervals = new ArrayList<>(taskSplitIntervals);
		if (levelingTaskSplitIntervals == null) levelingTaskSplitIntervals = new ArrayList<>();
		if (importedTaskSplitIntervals == null) importedTaskSplitIntervals = new ArrayList<>();
	}

	private TaskSplitIntervalSet splitIntervals() {
		return TaskSplitIntervalSet.of(manualTaskSplitIntervals, levelingTaskSplitIntervals,
			importedTaskSplitIntervals);
	}

	private void applySplitIntervals(TaskSplitIntervalSet intervals) {
		splitRelocation = null;
		manualTaskSplitIntervals = new ArrayList<>(intervals.manual());
		levelingTaskSplitIntervals = new ArrayList<>(intervals.levelingGenerated());
		importedTaskSplitIntervals = new ArrayList<>(intervals.imported());
		taskSplitIntervals = new ArrayList<>(intervals.intervals());
	}

	public java.util.List<TaskSplitInterval> getTaskSplitIntervals() {
		return java.util.List.copyOf(taskSplitIntervals);
	}

	public void restoreTaskSplitIntervals(Object eventSource, java.util.List<TaskSplitInterval> intervals) {
		applySplitIntervals(TaskSplitIntervalSet.of(intervals, java.util.List.of(), java.util.List.of()));
	}

	/** Restores work gaps imported from an external project file, separate from user and leveling edits. */
	public void restoreImportedTaskSplitIntervals(java.util.List<TaskSplitInterval> intervals) {
		initializeSplitProvenance();
		applySplitIntervals(splitIntervals().withImported(intervals));
	}

	public java.util.List<TaskSplitInterval> getManualTaskSplitIntervals() {
		initializeSplitProvenance();
		return java.util.List.copyOf(manualTaskSplitIntervals);
	}

	public java.util.List<TaskSplitInterval> getLevelingTaskSplitIntervals() {
		initializeSplitProvenance();
		return java.util.List.copyOf(levelingTaskSplitIntervals);
	}

	public java.util.List<TaskSplitInterval> getImportedTaskSplitIntervals() {
		initializeSplitProvenance();
		return java.util.List.copyOf(importedTaskSplitIntervals);
	}

	public void restoreTaskSplitProvenance(java.util.List<TaskSplitInterval> manual,
		java.util.List<TaskSplitInterval> levelingGenerated) {
		restoreTaskSplitProvenance(manual, levelingGenerated, java.util.List.of());
	}

	public void restoreTaskSplitProvenance(java.util.List<TaskSplitInterval> manual,
		java.util.List<TaskSplitInterval> levelingGenerated, java.util.List<TaskSplitInterval> imported) {
		applySplitIntervals(TaskSplitIntervalSet.of(manual, levelingGenerated, imported));
	}

	/** Restores saved start and finish dates without scheduling anything from them. */
	public void restoreMpoDates(long start, long finish) {
		getCurrentSchedule().setStart(start);
		getCurrentSchedule().setFinish(finish);
		// A dependency date from the import calculation would push assignments past the restored start.
		if (getCurrentSchedule().getDependencyDate() > start) getCurrentSchedule().setDependencyDate(start);
	}

	/** Restores the native MPO snapshot after MSPDI assignments have been reconstructed. */
	public void restoreMpoScheduleSnapshot(int constraintType, long constraintDate, long start, long finish,
			long actualStart) {
		setScheduleConstraint(constraintType, constraintDate);
		restoreMpoDates(start, finish);
		// A summary shows its stored duration, which must describe the restored span.
		if (isWbsParent()) setRawDuration(Duration.setAsEstimated(
			getEffectiveWorkCalendar().compare(finish, start, false), Duration.isEstimated(getRawDuration())));
		// Every task has its own snapshot, so nothing rolls up from children that are not restored yet.
		this.actualStart = actualStart;
	}

	/**
	 * Restores task-level Work from MPO without invoking the scheduling rule.
	 * Normal {@link #setWork(long)} changes remaining work through that rule and
	 * may adjust task dates or duration, while this MPO extension stores only a
	 * scalar value for an unassigned leaf.
	 */
	public void restoreMpoUnassignedWork(long work) {
		if (work < 0L || !isNormal() || hasRealAssignments())
			throw new IllegalArgumentException("MPO unassigned work requires a nonnegative value on an unassigned normal leaf");
		importedUnassignedWork = Long.valueOf(work);
	}

	/** A native save can preserve this manual work independently of the task-only scalar. */
	public boolean hasNativeFlatManualWorkWindow(Assignment row) {
		return row != null && isManuallyScheduled() && !isExternal() && getOwningProject() == getProject()
			&& manualUnassignedWorkEditPlaceholder() == row
			&& row.getStart() == getStart() && row.getEnd() == getEnd()
			&& row.getDurationMillis() > 0L && row.getDurationMillis() == Duration.millis(getRawDuration());
	}

	/** Restore manual Work only when the native assignment independently declares the same quantity. */
	public void restoreMpoManualAssignmentWork(long work, long start, long finish) {
		if (importedUnassignedWork == null || importedUnassignedWork.longValue() != work
				|| start != getStart() || finish != getEnd()) return;
		Assignment placeholder = manualUnassignedWorkEditPlaceholder();
		if (placeholder != null && hasNativeFlatManualWorkWindow(placeholder)
				&& placeholder.restoreMpoFlatPlaceholderWork(work))
			importedUnassignedWork = null;
	}

	/**
	 * Finish restoring native Work only after the task and assignment sidecars are in place.
	 * The embedded MSPDI reader gives the implicit assignment one day's Work at a reduced rate.
	 * On a full-rate leaf, the native scalar and working duration are sufficient to recover the
	 * assignment's rate; otherwise the scalar remains authoritative, as in older native readers.
	 */
	public void reconcileMpoUnassignedWork() {
		if (importedUnassignedWork == null || !isNormal() || isSubproject() || isManuallyScheduled()
				|| isInactiveTask() || !getCurrentSchedule().isForward() || getOwningProject() != getProject()
				|| getSchedulingType() != SchedulingType.Kind.FIXED_UNITS.code()
				|| getAssignments().size() != 1 || getActualStart() != 0L
				|| getPercentComplete() != 0D || getPercentWorkComplete() != 0D)
			return;

		long work = importedUnassignedWork.longValue();
		Assignment assignment = (Assignment) getAssignments().getFirst();
		if (work == Duration.millis(getRawDuration()) && assignment.getStart() == getStart()
				&& assignment.restoreMpoFullRateDefaultWork(work)) {
			importedUnassignedWork = null;
		}
	}

	public void consumeIntervals(IntervalConsumer consumer) {
		if (isWbsParent() || isSubproject()) {
			consumer.consumeInterval(new ScheduleInterval(getStart(),getEnd()));
			return;
		}
		ArrayList<ScheduleInterval> intervals = new ArrayList<>();
		if (!taskSplitIntervals.isEmpty()) {
			intervals.add(new ScheduleInterval(getStart(), getEnd()));
		} else {
			// per-call closure: a shared static one let concurrent callers redirect each other's intervals
			BarClosure barClosureInstance = new BarClosure();
			barClosureInstance.initialize(interval -> intervals.add(interval), this);
			forEachWorkingInterval(barClosureInstance, true, getEffectiveWorkCalendar());
			if (getAssignments().isEmpty() || !hasRealAssignments() || barClosureInstance.getCount() == 0) {
				intervals.clear();
				intervals.add(new ScheduleInterval(getStart(), getEnd()));
			}
		}
		for (TaskSplitInterval split : taskSplitIntervals) {
			long splitStart = getStart() + split.startOffset();
			long splitEnd = getStart() + split.endOffset();
			ArrayList<ScheduleInterval> remaining = new ArrayList<>(intervals.size() + 1);
			for (ScheduleInterval interval : intervals) {
				long start = interval.getStart();
				long end = interval.getEnd();
				if (splitEnd <= start || splitStart >= end) {
					remaining.add(interval);
					continue;
				}
				if (splitStart > start) remaining.add(new ScheduleInterval(start, Math.min(splitStart, end)));
				if (splitEnd < end) remaining.add(new ScheduleInterval(Math.max(splitEnd, start), end));
			}
			intervals.clear();
			intervals.addAll(remaining);
		}
		if (getStart() == getActualStart() && hasProgressedSplit()
				&& emitDelayedSplitIntervals(intervals, consumer)) return;
		intervals.forEach(consumer::consumeInterval);
	}

	private boolean hasProgressedSplit() {
		return getActualStart() > 0L && keepsSplitGapsOnTaskOnly() && getPercentComplete() > 0D
			&& !taskSplitIntervals.isEmpty()
			&& !isManuallyScheduled() && !Duration.isElapsed(getRawDuration());
	}

	/**
	 * Actuals stay at the start; outstanding work is scheduled against the computed finish.
	 * If a dependency defers the latter, the intervening idle time must not become work.
	 * Use working time in the same anchored source gaps as calcOffsetFrom. Start, finish,
	 * duration, progress and gaps are already persistent, unlike the CPM pass's resume hint.
	 */
	private boolean emitDelayedSplitIntervals(List<ScheduleInterval> spans, IntervalConsumer consumer) {
		var cal = getEffectiveWorkCalendar();
		long duration = getDurationMillis(), actual = Duration.millis(getActualDuration());
		if (actual <= 0 || actual >= duration) return false;
		long capacity = 0L;
		for (var span : spans) capacity += cal.compare(span.getEnd(), span.getStart(), false);
		if (capacity <= duration) return false;
		long resume = actual + (capacity - duration), offset = 0;
		for (var span : spans) {
			long from = span.getStart(), to = span.getEnd();
			long after = offset + cal.compare(to, from, false);
			if (after > offset && offset < actual) {
				long end = after <= actual ? to : cal.add(from, actual - offset, true);
				consumer.consumeInterval(new ScheduleInterval(from, end));
			}
			if (after > offset && after > resume) {
				long start = offset >= resume ? from : cal.add(from, resume - offset, false);
				consumer.consumeInterval(new ScheduleInterval(start, to));
			}
			offset = after;
		}
		return true;
	}


	public void setEnd(long end) {
		requireEditableSchedule();
 		long start = getStart();
 		if (start == 0) { // if the end date is entered on a new line creating the task need to set the start correctly
 			ProjectContext context = calculationContext();
			start = context.makeValidStart(context.today(), true);
 			getCurrentSchedule().setStart(start);
 		}
 		end = calculationContext().makeValidEnd(end, true);
 		if (end < start)
 			end = start;
		long oldEnd = getEnd();
		if (end != oldEnd) {
			super.setEnd(end);
			for (Association association : getAssignments()) {
				Assignment assignment = (Assignment) association;
				assignment.setEnd(end);
			}
			if (!hasRealAssignments())
				setRawDuration(getEffectiveWorkCalendar().compare(getEnd(), getStart(), false));
			else
				setRawDuration(getDurationMillis());
		}
		assignParentActualDatesFromChildren();
	}


	public void setActualStart(long actualStart) {
		requireEditableSchedule();
		actualStart = getEffectiveWorkCalendar().adjustInsideCalendar(actualStart, false);
		if (actualStart == getActualStart())
			return;

		setActualStartNoEvent(actualStart);
		markTaskAsNeedingRecalculation();
		getProject().fireScheduleChanged(this, ScheduleEvent.ACTUAL, this);
	}

	public void setActualStartNoEvent(long actualStart) {
		long old = getActualStart();
		if (actualStart == old)
			return;
		this.actualStart = actualStart;
		assignParentActualDatesFromChildren();

	}

	public boolean isIgnoreResourceCalendar() {
		return ((TaskSnapshot) getCurrentSnapshot()).isIgnoreResourceCalendar();
	}


	public void setIgnoreResourceCalendar(boolean ignoreResourceCalendar) {
		((TaskSnapshot) getCurrentSnapshot()).setIgnoreResourceCalendar(ignoreResourceCalendar);
	}

	public boolean isDefault(){
	    return this==UNASSIGNED;
	}

	private static short DEFAULT_VERSION=2;
	private short version=DEFAULT_VERSION;

	public short getVersion() {
		return version;
	}
/* The serialization version must be private. This lets subclasses call this code */
	protected void doWriteObject(ObjectOutputStream s) throws IOException {
	    s.defaultWriteObject();
	    hasKey.serialize(s);
	    customFields.serialize(s);
	    if (version<1) currentSchedule.serialize(s);
	    else{
	    	int sCount=0;
            for (int i=0;i<Settings.numBaselines();i++){
                TaskSnapshot snapshot=(TaskSnapshot)getSnapshot(Integer.valueOf(i));
                if (snapshot!=null) sCount++;
    	    }
            s.writeInt(sCount);
            for (int i=0;i<Settings.numBaselines();i++){
                TaskSnapshot snapshot=(TaskSnapshot)getSnapshot(Integer.valueOf(i));
                if (snapshot==null) continue;
                s.writeInt(i);
                snapshot.serialize(s);
            }
	    }
	}
	private void writeObject(ObjectOutputStream s) throws IOException {
		doWriteObject(s);
	}
	private void readObject(ObjectInputStream s) throws IOException, ClassNotFoundException  {
	    s.defaultReadObject();
	    if (taskSplitIntervals == null) taskSplitIntervals = new ArrayList<>();
		manualTaskSplitIntervals = new ArrayList<>(taskSplitIntervals);
		levelingTaskSplitIntervals = new ArrayList<>();
		importedTaskSplitIntervals = new ArrayList<>();

	    hasKey=HasKeyImpl.deserialize(s,this);
	    customFields=CustomFieldsImpl.deserialize(s);
	    if (version<1)currentSchedule=TaskSchedule.deserialize(s);
	    else{
	    	snapshots = new SnapshottableImpl(Settings.numBaselines());
	    	int sCount=s.readInt();
            for (int i=0;i<sCount;i++){
            	int snapshotId=s.readInt();
                TaskSnapshot snapshot=TaskSnapshot.deserialize(s,this);
                setSnapshot(Integer.valueOf(snapshotId), snapshot);
            }
	    }

	    if(version<1) super.initializeTransientTaskObjects();
	    else super.initializeTransientTaskObjectsAfterDeserialization();
	    // Keep the schedule restored from the serialized snapshot; do not regenerate dates here.

	    // Issue #227: old .pod files predate the non-transient `created` field and
	    // deserialize it as null. Fall back to the previous (regenerated) behavior
	    // so those files still load; new files carry a real timestamp.
	    if (created == null) created = new Date();
	    if (hasKey != null) hasKey.setCreated(created);

	    version=DEFAULT_VERSION;
	}
	public Object clone(){
		Task task=(Task)super.clone();
		if (task instanceof NormalTask copy) {
			copy.taskSplitIntervals = new ArrayList<>(taskSplitIntervals);
			copy.manualTaskSplitIntervals = manualTaskSplitIntervals == null ? null : new ArrayList<>(manualTaskSplitIntervals);
			copy.levelingTaskSplitIntervals = levelingTaskSplitIntervals == null ? null : new ArrayList<>(levelingTaskSplitIntervals);
			copy.importedTaskSplitIntervals = importedTaskSplitIntervals == null ? null : new ArrayList<>(importedTaskSplitIntervals);
			copy.splitRelocation = null;
			copy.invalidCalendarWarningClaimed = false;
		}


		return task;
	}
	public void cloneTo(Task task){
		if (task instanceof NormalTask n){
			n.estimated=estimated;
			n.priority = priority;
			n.version=version;
			n.workCalendar = workCalendar;
			n.percentWorkCompleteOverride = percentWorkCompleteOverride;
			n.importedPercentComplete = importedPercentComplete;
			n.importedPercentWorkComplete = importedPercentWorkComplete;
			n.taskSplitIntervals = new ArrayList<>(taskSplitIntervals);
			n.manualTaskSplitIntervals = manualTaskSplitIntervals == null ? null : new ArrayList<>(manualTaskSplitIntervals);
			n.levelingTaskSplitIntervals = levelingTaskSplitIntervals == null ? null : new ArrayList<>(levelingTaskSplitIntervals);
			n.importedTaskSplitIntervals = importedTaskSplitIntervals == null ? null : new ArrayList<>(importedTaskSplitIntervals);
			n.importedBaselinePeriods = importedBaselinePeriods;
			n.splitRelocation = null;
		}

		super.cloneTo(task);
	}

	/** Marks this task as warned about an invalid calendar intersection; true only for the first caller. */
	public boolean claimInvalidCalendarWarning() {
		if (invalidCalendarWarningClaimed) return false;
		invalidCalendarWarningClaimed = true;
		return true;
	}

	public void serialize(ObjectOutputStream s) throws IOException {}

	public boolean isReadOnlyWork(FieldContext fieldContext) {
		if (!hasLaborAssignment())
			return true;
		if (fieldContext == null)
			return false;
		return !hasActiveAssignment(fieldContext.getStart(), fieldContext.getEnd());
	}

	public void setActualWork(long actualWork, FieldContext context) {
		requireEditableSchedule();
		if (FieldContext.hasInterval(context)) {
			Project owner = getOwningProject();
			if (owner == null) throw AggregateActualWork.unsupported();
			// A direct domain entry must also put back every assignment if any share fails.
			if (owner.getMutationState().hasActiveScopeForCurrentThread()) {
				applyAggregateActualWork(AggregateActualWork.prepare(this, actualWork, context));
			} else {
				if (ProjectMutationState.isCoordinatorHeldByCurrentThread()) throw AggregateActualWork.unsupported();
				owner.runModelMutation(markApplied -> {
					var plan = AggregateActualWork.prepare(this, actualWork, context);
					if (!plan.changed()) return false;
					markApplied.run();
					applyAggregateActualWork(plan);
					return true;
				});
			}
			return;
		}
		// Actual work moves the duration progress too, so no earlier percentage is kept over the assignments (#3359).
		importedPercentComplete = null;
		importedPercentWorkComplete = null;
		long workValue = Duration.millis(actualWork);
		long totalWork = Duration.millis(getWork(null));
		if (workValue == 0L) {
			setPercentComplete(0.0D); // also takes back the actual duration the task recorded
		} else if (workValue <= totalWork) {
			double percentWorkComplete = totalWork == 0L ? 0.0D : ((double) workValue) / totalWork;
			updateAssignmentPercentComplete(percentWorkComplete);
		} else {
			raiseWorkToActualWork(workValue, totalWork);
		}
	}

	/** A scoped calculation refusal, translated to a field error only after owner rollback. */
	public static final class AggregateActualWorkRejection extends IllegalArgumentException {
		private static final long serialVersionUID = 1L;
		AggregateActualWorkRejection(String message) { super(message); }
	}

	private void applyAggregateActualWork(AggregateActualWork.Plan plan) {
		if (!plan.changed()) return;
		// A bare mutation barrier does not supply a rollback checkpoint. Refuse
		// before touching progress or any share unless settlement is registered.
		if (!plan.owner().afterCurrentScheduleSettlement(plan::verify))
			throw AggregateActualWork.unsupported();
		importedPercentComplete = null;
		importedPercentWorkComplete = null;
		plan.apply();
	}

	/** Shares actual work above the work among the work assignments, which raises their work to it (#3299). */
	private void raiseWorkToActualWork(long actualWork, long totalWork) {
		List<Assignment> workAssignments = workAssignments();
		long[] weights = new long[workAssignments.size()];
		for (int index = 0; index < weights.length; index++)
			weights[index] = Duration.millis(workAssignments.get(index).getWork(null));
		long[] shares = shareInProportion(actualWork, weights, totalWork);
		for (int index = 0; index < shares.length; index++)
			if (shares[index] > 0L)
				workAssignments.get(index).setActualWork(shares[index], null);
	}

	private List<Assignment> workAssignments() {
		List<Assignment> workAssignments = new ArrayList<>();
		for (Association association : getAssignments()) {
			Assignment assignment = (Assignment) association;
			if (assignment.isLabor())
				workAssignments.add(assignment);
		}
		return workAssignments;
	}

	/** Divides work in proportion to the weights, or equally when their total is zero. */
	private static long[] shareInProportion(long work, long[] weights, long totalWeight) {
		long[] shares = new long[weights.length];
		long assigned = 0L;
		for (int index = 0; index < shares.length; index++) {
			shares[index] = totalWeight == 0L ? work / shares.length
				: (long) (work * ((double) weights[index] / totalWeight));
			assigned += shares[index];
		}
		// The remainder of the truncation goes to the first assignment that takes a share.
		for (int index = 0; index < shares.length; index++)
			if (shares[index] > 0L || totalWeight == 0L) {
				shares[index] += work - assigned;
				break;
			}
		return shares;
	}

	public boolean isReadOnlyActualWork(FieldContext fieldContext) {
		// A manually scheduled task accepts totals, but not authored time-phased actual work.
		return FieldContext.hasInterval(fieldContext) && isManuallyScheduled();
	}

	/**
	 * Remaining work keeps the actual work and changes the work, divided among the work assignments as on an
	 * assignment row (#3373). A period edit still records the difference as actual work of that period.
	 */
	public void setRemainingWork(long remainingWork, FieldContext fieldContext) {
		if (FieldContext.hasInterval(fieldContext)) {
			setActualWork(getWork(fieldContext) - Duration.millis(remainingWork), fieldContext);
			return;
		}
		requireEditableSchedule();
		List<Assignment> workAssignments = workAssignments();
		if (workAssignments.isEmpty()) {
			setWork(getActualWork(null) + Duration.millis(remainingWork));
			return;
		}
		importedPercentComplete = null;
		importedPercentWorkComplete = null;
		importedUnassignedWork = null;
		long[] current = new long[workAssignments.size()];
		long[] weights = new long[current.length];
		long totalRemaining = 0L;
		for (int index = 0; index < current.length; index++) {
			Assignment assignment = workAssignments.get(index);
			current[index] = Duration.millis(assignment.getWork(null)) - Duration.millis(assignment.getActualWork(null));
			weights[index] = current[index];
			totalRemaining += current[index];
		}
		// A completed task has nothing remaining to take the proportion from, so the work decides it.
		if (totalRemaining == 0L)
			for (int index = 0; index < weights.length; index++) {
				weights[index] = Duration.millis(workAssignments.get(index).getWork(null));
				totalRemaining += weights[index];
			}
		long[] shares = shareInProportion(Duration.millis(remainingWork), weights, totalRemaining);
		for (int index = 0; index < shares.length; index++)
			// An unchanged completed assignment is left alone: writing zero again would reset its units.
			if (shares[index] != current[index])
				workAssignments.get(index).setRemainingWork(shares[index], null);
	}

	public boolean isReadOnlyRemainingWork(FieldContext fieldContext) {
		return isReadOnlyWork(fieldContext);
	}

	public void setFixedCost(double fixedCost, FieldContext fieldContext) {
		if (!FieldContext.hasInterval(fieldContext))
			setFixedCost(fixedCost);
	}

	public boolean isReadOnlyFixedCost(FieldContext fieldContext) {
		return FieldContext.hasInterval(fieldContext);
	}

	public boolean isLabor() {
		return true;
	}

	public boolean hasLaborAssignment() {
		return ((TaskSnapshot) getCurrentSnapshot()).hasLaborAssignment();
	}

	public void setRawDuration(long duration) {
		rememberDurationDisplayUnit(duration);
		currentSchedule.setRawDuration(duration);
	}

	private void rememberDurationDisplayUnit(long duration) {
		if (Duration.hasUnits(duration)) {
			durationDisplayUnit = Duration.getType(duration);
			DataSnapshot snapshot = getCurrentSnapshot();
			if (snapshot instanceof TaskSnapshot taskSnapshot)
				taskSnapshot.setDurationDisplayUnit(durationDisplayUnit);
		}
	}


	public void setParentDuration() {
		if (!isWbsParent())
			return;
		currentSchedule.assignDatesFromChildren(null);
		long duration = getDurationMillis();
		getSchedulingRule().adjustRemainingDuration(this, duration - Duration.millis(getActualDuration()), true);
	}

	public void invalidateAssignmentCalendars() {
		((TaskSnapshot) getCurrentSnapshot()).invalidateAssignmentCalendars();
	}

	public Document invalidateCalendar() {
		invalidateAssignmentCalendars();
		markTaskAsNeedingRecalculation();
		return getProject();
	}
	@Override
	public Document getCalendarOwnerDocument() {
		return getProject();
	}

	public boolean hasActiveAssignment(long start, long end) {
		return ((TaskSnapshot) getCurrentSnapshot()).hasActiveAssignment(start, end);
	}


	public boolean isInvalidIntersectionCalendar() {
		for (Association association : getAssignments()) {
			Assignment assignment = (Assignment) association;
			if (assignment.isInvalidIntersectionCalendar())
				return true;
		}
		return false;
	}

	@Override
	public IndicatorSource getIndicators() {
		return this;
	}

	public long getEarliestAssignmentStart() {
		return ((TaskSnapshot) getCurrentSnapshot()).getEarliestAssignmentStart();
	}

	public boolean isParentWithAssignments() {
		return isWbsParent() && hasRealAssignments();
	}

	public void setComplete(boolean complete) {
		ScheduleUtil.setComplete(this,complete);
	}

	public boolean applyTimesheet(Collection<?> fieldArray, long timesheetUpdateDate) {
		return TimesheetHelper.applyTimesheet(getAssignments(),fieldArray,timesheetUpdateDate);
	}

	public long getLastTimesheetUpdate() {
		return TimesheetHelper.getLastTimesheetUpdate(getAssignments());
	}

	public boolean isPendingTimesheetUpdate() {
		return TimesheetHelper.isPendingTimesheetUpdate(getAssignments());
	}

	public int getTimesheetStatus() {
		return TimesheetHelper.getTimesheetStatus(getAssignments());
	}
	public TimesheetStatus.Kind getTimesheetStatusKind() {
		return TimesheetHelper.getTimesheetStatusKind(getAssignments());
	}

	public String getTimesheetStatusName() {
		return TimesheetHelper.getStatusName(getTimesheetStatusKind());
	}

	public final long getEarliestStop() {
		long stop = Long.MAX_VALUE;
		if (isWbsParent()) {
			Collection<Node> children = getWbsChildrenNodes();
			for (Node childNode : children) {
				if (!(childNode.getImpl() instanceof Schedule schedule))
					continue;
				stop = Math.min(stop, schedule.getEarliestStop());
			}
		} else {
			for (Association association : getAssignments()) {
				Assignment assignment = (Assignment) association;
				long assignmentStop = assignment.getEarliestStop();
				stop = Math.min(stop, assignmentStop);
			}
		}
		return stop;
	}

	public void setCompletedThrough(long completedThrough) {
		completedThrough = DateTime.closestDate(completedThrough);
		completedThrough = Math.min(completedThrough, getEnd());
		if (completedThrough == getCompletedThrough())
			return;
		long updatedThrough = completedThrough;
		updateAssignmentCompletionBoundary(
			assignment -> assignment.setCompletedThrough(updatedThrough));
	}

	private void updateAssignmentCompletionBoundary(Consumer<Assignment> updateBoundary) {
		long computedActualStart = Long.MAX_VALUE;
		for (Association association : getAssignments()) {
			Assignment assignment = (Assignment) association;
			updateBoundary.accept(assignment);
			long assignmentActualStart = assignment.getActualStart();
			if (assignmentActualStart != 0 && assignmentActualStart < computedActualStart)
				computedActualStart = assignmentActualStart;
		}
		if (computedActualStart == Long.MAX_VALUE)
			computedActualStart = 0;
		setActualStart(computedActualStart);
		assignParentActualDatesFromChildren();

		// if % complete went down to 0, then the plan changed and need to recalculate all.
		if (computedActualStart == 0) {
			getDocument().getObjectEventManager().fireUpdateEvent(this, this,
					Configuration.getFieldFromId("Field.start"));
		} else {
			getProject().fireScheduleChanged(this, ScheduleEvent.ACTUAL, this);
		}
	}
	public long getFinishOffset() {
		return EarnedValueCalculator.getInstance().getFinishOffset(this);
	}

	public long getStartOffset() {
		return EarnedValueCalculator.getInstance().getStartOffset(this);
	}
	public ImageLink getBudgetStatusIndicator() {
		return EarnedValueCalculator.getInstance().getBudgetStatusIndicator(getCpi(null));
	}

	public ImageLink getScheduleStatusIndicator() {
		return EarnedValueCalculator.getInstance().getScheduleStatusIndicator(getSpi(null));
	}
	public Object backupDetail(){
		return backupDetail(null);
	}
	public Object backupDetail(Object snapshotId) {
		TaskSnapshot snapshot=(TaskSnapshot)((snapshotId==null)?getCurrentSnapshot():getSnapshot(snapshotId));
		TaskSnapshotBackup snapshotBackup=TaskSnapshotBackup.backup(snapshot,true);
		TaskBackup backup=new TaskBackup();
		backup.snapshot=snapshotBackup;
		backup.estimated = estimated;
		backup.manuallyScheduled = isManuallyScheduled();
		backup.constraintType = constraintType;
		backup.manualStart = manualStart;
		backup.manualFinish = manualFinish;
		backup.durationDisplayUnit = durationDisplayUnit;
		backup.snapshotDurationDisplayUnit = snapshot == null ? TimeUnit.NONE : snapshot.getDurationDisplayUnit();
		backup.taskSplitIntervals = new ArrayList<>(taskSplitIntervals);
		initializeSplitProvenance();
		backup.manualTaskSplitIntervals = new ArrayList<>(manualTaskSplitIntervals);
		backup.levelingTaskSplitIntervals = new ArrayList<>(levelingTaskSplitIntervals);
		backup.importedTaskSplitIntervals = new ArrayList<>(importedTaskSplitIntervals);
		backup.splitRelocation = splitRelocation;
		backup.windowEarlyFinish=windowEarlyFinish;
		backup.windowEarlyStart=windowEarlyStart;
		backup.windowLateFinish=windowLateFinish;
		backup.windowLateStart=windowLateStart;
		backup.actualStart=actualStart;
		backup.importedUnassignedWork = importedUnassignedWork;
		backup.importedPercentComplete = importedPercentComplete;
		backup.importedPercentWorkComplete = importedPercentWorkComplete;
		backup.percentWorkCompleteOverride = percentWorkCompleteOverride;
		return backup;
	}

	public void restoreDetail(Object source,Object backup,boolean isChild) {
		restoreDetail(source, backup, isChild,(TaskSnapshot)getCurrentSnapshot());
	}
	public void restoreDetail(Object source,Object backup,boolean isChild,TaskSnapshot snapshot) {
		TaskBackup b=(TaskBackup)backup;
		taskSplitIntervals = b.taskSplitIntervals == null ? new ArrayList<>() : new ArrayList<>(b.taskSplitIntervals);
		manualTaskSplitIntervals = b.manualTaskSplitIntervals == null ? new ArrayList<>(taskSplitIntervals) : new ArrayList<>(b.manualTaskSplitIntervals);
		levelingTaskSplitIntervals = b.levelingTaskSplitIntervals == null ? new ArrayList<>() : new ArrayList<>(b.levelingTaskSplitIntervals);
		importedTaskSplitIntervals = b.importedTaskSplitIntervals == null ? new ArrayList<>() : new ArrayList<>(b.importedTaskSplitIntervals);
		splitRelocation = b.splitRelocation;
		windowEarlyFinish=b.windowEarlyFinish;
		windowEarlyStart=b.windowEarlyStart;
		windowLateFinish=b.windowLateFinish;
		windowLateStart=b.windowLateStart;
		actualStart=b.actualStart;
		importedUnassignedWork = b.importedUnassignedWork;
		TaskSnapshotBackup.restore(snapshot, b.snapshot);
		if (snapshot == getCurrentSnapshot()) {
			restoreManualSchedulingState(b.manuallyScheduled, b.manualStart, b.manualFinish);
			constraintType = b.constraintType;
			estimated = b.estimated;
			durationDisplayUnit = b.durationDisplayUnit;
			snapshot.setDurationDisplayUnit(b.snapshotDurationDisplayUnit);
			importedPercentComplete = b.importedPercentComplete;
			importedPercentWorkComplete = b.importedPercentWorkComplete;
			percentWorkCompleteOverride = b.percentWorkCompleteOverride;
			currentSchedule = snapshot.getCurrentSchedule();
			if (currentSchedule != null) {
				currentSchedule.initSerialized(this,TaskSchedule.Kind.CURRENT);
			}
		}
		if (!isChild) {
			if (com.microproject.undo.EditSupport.isUndoEditSource(source))
				markAllDependentTasksAsNeedingRecalculation(true);
			recalculate(source); // send update event and resolve replayed dates
		}
	}

	private static abstract class ResultClosure implements Consumer<Object>{
		boolean result=false;
	}
	public boolean renumber(final boolean localOnly){
		ResultClosure c=new ResultClosure(){
			public void accept(Object arg0) {
                result|=((Assignment)arg0).renumber(localOnly);
			}
		};
		boolean r=c.result;
		forSnapshotsAssignments(c, true);
		return r|hasKey.renumber(localOnly);
	}


	public boolean isLocal() {
		return hasKey.isLocal();
	}

	public void setLocal(boolean local) {
		hasKey.setLocal(local);
	}
	public boolean isSlipped() {
		long bf = getBaselineFinish();
		return bf != 0 && getEnd() > bf;
	}
	public void setTaskAssignementAndPredsDirty() {
		setDirty(true);
		for (Association association : getAssignments())
			((Assignment) association).setDirty(true);
		for (Association association : getDependencyList(true))
			((Dependency) association).setDirty(false);

	}
	//claur import shortcuts
	public void setCurrentScheduleStart(long start){
		getCurrentSchedule().setStart(start);
	}
	
	public void setCurrentScheduleFinish(long finish){
		getCurrentSchedule().setFinish(finish);
	}

	/** Read-only CCPM columns read one already captured project projection. */
	private com.microproject.schedule.ccpm.CriticalChainManagementSnapshot.Row ccpmRow() {
		return com.microproject.schedule.ccpm.CriticalChainManagementSnapshot.rowFor(this);
	}

	public String getCcpmManagementStatus() {
		return com.microproject.i18n.Messages.getString("CCPM.Status." + ccpmRow().status().name());
	}
	public boolean isCcpmCriticalChain() { return ccpmRow().criticalChain(); }
	public Long getCcpmFixedFinish() { return ccpmRow().fixedFinishMillis(); }
	public Long getCcpmPlanDifference() { return ccpmRow().signedPlanDifferenceMillis(); }
	public Long getCcpmBufferDelta() { return ccpmRow().bufferDeltaMillis(); }
	public Long getCcpmBufferRemaining() { return ccpmRow().bufferRemainingMillis(); }
	public Double getCcpmBufferPercent() { return ccpmRow().bufferConsumptionPercent(); }
	public String getCcpmResourcePredecessors() {
		return String.join(", ", ccpmRow().resourcePredecessorNames());
	}
	public String getCcpmCompetingTasks() {
		return String.join(", ", ccpmRow().competingTaskNames());
	}
	public Integer getCcpmResourceConflictCount() { return ccpmRow().resourceConflictCount(); }
	public Long getCcpmMergeBuffer() { return ccpmRow().mergeBufferMillis(); }
	public Long getCcpmMergeBufferRemaining() { return ccpmRow().mergeBufferRemainingMillis(); }
	public String getCcpmActionableReason() { return ccpmRow().actionableReason(); }

}

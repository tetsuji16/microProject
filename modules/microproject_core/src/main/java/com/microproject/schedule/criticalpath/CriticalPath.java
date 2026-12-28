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
package com.microproject.schedule.criticalpath;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;
import java.util.ListIterator;

import org.apache.commons.lang3.builder.ToStringBuilder;

import com.microproject.association.Association;
import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.document.Document;
import com.microproject.document.ObjectEvent;
import com.microproject.field.Field;
import com.microproject.options.ScheduleOption;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.calendar.CalendarDefinition;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.schedule.ConstraintType;
import com.microproject.schedule.ScheduleEvent;
import com.microproject.model.task.BelongsToDocument;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.SubProj;
import com.microproject.model.task.Task;
import com.microproject.i18n.Messages;
import com.microproject.transaction.MultipleTransaction;
import com.microproject.transaction.ModelMemento.CommandState;
import com.microproject.util.Environment;
/**
 * The critical path calculation
 */
public class CriticalPath implements SchedulingAlgorithm {
	private static final Logger logger = Logger.getLogger(CriticalPath.class.getName());
	// The task-order list and calculation context share this monitor. Keep every entry point that
	// mutates either one synchronized with deferred late-date reads and scheduling passes.
	PredecessorTaskList predecessorTaskList = new PredecessorTaskList(this);
	private final Set<Field> inputFields;
	NormalTask finishSentinel;
	NormalTask startSentinel;
	Project project;
	@CommandState boolean suspendUpdates = false; // flag to suspend updates when multiple objects are treated
	@CommandState boolean needsReset = false; // flag to indicate that a reset is pending during suspended updates
	@CommandState private final List<Task> deferredTaskOrderRebuild = new ArrayList<>();
	@CommandState private final Set<Task> deferredTaskOrderSet = Collections.newSetFromMap(new IdentityHashMap<>());
	@CommandState private final Set<Task> deferredDependencyInvalidationSeeds = Collections.newSetFromMap(new IdentityHashMap<>());
	/**
	 * The single start task named by every calculation request deferred while updates
	 * are suspended, or null.  {@link #deferredFullCalculation} is set as soon as a
	 * request names no task or a different task, so the batch falls back to a pass
	 * from the boundary sentinel.
	 */
	@CommandState private Task deferredCalculationTask = null;
	@CommandState private boolean deferredFullCalculation = false;
	private final Map<Task, Dependency> startSentinelDependencyIndex = new IdentityHashMap<>();
	private final Map<Task, Dependency> finishSentinelDependencyIndex = new IdentityHashMap<>();
	long earliestStart;
	long latestFinish;
	private boolean criticalPathJustChanged = false;
	private volatile boolean lateDatesDirty;
	@CommandState private boolean calculationInProgress;
	private boolean lateDateAffectsCriticalPath;
	private boolean lateDateHasReverseScheduledTasks;
	private long lateDateFirstBoundary;
	private Task lateDateBeginSentinel;
	private Task lateDateEndSentinel;
	private Task lateDateStartTask;
	private TaskSchedule.Kind lateDateAssignedScheduleType;
	// Diagnostic context must not own a task or a project, including linked documents.
	@CommandState private volatile WeakReference<Task> traceTask = new WeakReference<>(null);
	TaskSchedule.CalculationContext context;
	private static volatile WeakReference<CriticalPath> lastInstance = new WeakReference<>(null);
	private static Field constraintTypeField = null;
	private static Field getConstraintTypeField() {
		if (constraintTypeField == null)
			constraintTypeField = Configuration.getFieldFromId("Field.constraintType");
		return constraintTypeField;
	}
	public CriticalPath(Project project) {
		this.project = project;
		project.setSchedulingAlgorithm(this); 
		inputFields = CriticalPathFields.inputFields();

		startSentinel = new NormalTask(true,project); //local
		startSentinel.setDuration(0);
		startSentinel.setName("<Start>"); // name doesn't matter - useful for debugging purposes

		finishSentinel = new NormalTask(true,project); //local
		finishSentinel.setDuration(0);
		finishSentinel.setName("<End>"); // name doesn't matter - useful for debugging purposes


		setForward(isForward());
		setProjectBoundaries();
		initEarliestAndLatest();
	}
	private void setProjectBoundaries() {
		// update sentinels based on read in project
		
		if (isForward())  {
			startSentinel.setWindowEarlyStart(project.getStartConstraint());
			finishSentinel.setWindowLateFinish(0); //no end constraint
		} else {
			startSentinel.setWindowEarlyStart(0); // no start constraint
			// The backward finish constraint was set on the sentinel by the direction change or explicit edit.
		}
		predecessorTaskList.getList().add(0,new PredecessorTaskList.TaskReference(startSentinel));
		predecessorTaskList.getList().add(new PredecessorTaskList.TaskReference(finishSentinel));
	}

	public synchronized void initialize(Object object) {
		project = (Project) object;
		predecessorTaskList.getList().clear(); // get rid of sentinels that are in lis
		predecessorTaskList.addAll(project.getTaskList());
		rebuildBoundaryDependencyIndexes();
		initSentinelsFromTasks();
		setProjectBoundaries(); // put back sentinels
		
		calculate(false, null);
	}
	
	
/**
 * Initialize the sentinels so that the start sentinel has all start tasks as successors, and the end sentinel has all end tasks as predecessors
 *
 */
	private void initSentinelsFromTasks() {
		ListIterator<PredecessorTaskList.TaskReference> i = predecessorTaskList.listIterator();
		Task task;
		while (i.hasNext()) {
			task = i.next().getTask();
			if (task.getPredecessorList().size() == 0)
				addStartSentinelDependency(task);
			if (task.getSuccessorList().size() == 0)
				addEndSentinelDependency(task);
		}
	}
	
	public String getName() {
		return Messages.getString("Text.forwardScheduled");
	}
	private boolean isHonorRequiredDates() {
		return ScheduleOption.getInstance().isHonorRequiredDates();
	}

	private int getFreshCalculationStateCount() {
		return predecessorTaskList.getFreshCalculationStateCount();
	}
	private int getNextCalculationStateCount() {
		return predecessorTaskList.getNextCalculationStateCount();
	}
	public int getCalculationStateCount() {
		return predecessorTaskList.getCalculationStateCount();
	}
	private Task getBeginSentinel(boolean forward) {
		return forward ? startSentinel : finishSentinel;
	}
	private Task getEndSentinel(boolean forward) {
		return forward ? finishSentinel : startSentinel;
	}

	
	/**
	 * Run the critical path.  There are three possibilities:
	 * 1) The task that is modified does not affect the Critical Path.  In this case, only a single pass is performed and dates are set
	 * 2) The CP is modified, but the project contains no ALAP tasks.  In which case early and current dates are set in the first pass, and late in the second
	 * 3) The CP is modified and the project has ALAP tasks.  In which case, after both forward and backward passes are perfomed, a third pass sets current dates
	 * @param startTask
	 */
	private synchronized void fastCalc(Task startTask) {
		boolean previousCalculationState = calculationInProgress;
		calculationInProgress = true;
		try (CalendarDefinition.AddCacheScope _ = CalendarDefinition.beginAddCacheScope()) {
			fastCalcInAddCacheScope(startTask);
		} finally {
			calculationInProgress = previousCalculationState;
		}
	}

	private void fastCalcInAddCacheScope(Task startTask) {
		lastInstance = new WeakReference<>(this);
		if (!isForward())
			lateDatesDirty = false;
		Task beginSentinel = getBeginSentinel(isForward());
		Task endSentinel = getEndSentinel(isForward());

		long firstBoundary = isForward() ? project.getStartConstraint() : -project.getEnd();
		boolean hasReverseScheduledTasks = predecessorTaskList.hasReverseScheduledTasks();

		Set<Task> previousSources = context == null ? Set.of() : context.finishSources;
		context = newCalculationContext();
		context.stateCount = getNextCalculationStateCount();
		context.honorRequiredDates = isHonorRequiredDates();
		context.forward = isForward();
		context.boundary = firstBoundary;
		context.sentinel = endSentinel;
		context.sentinelDependencyIndex = sentinelDependencyIndex(endSentinel);
		context.earlyOnly = false;
		context.assign = false;
		TaskSchedule.Kind assignedScheduleType = isForward() ? TaskSchedule.Kind.EARLY : TaskSchedule.Kind.LATE;
		context.scheduleType = assignedScheduleType;
		context.pass = 0;
		boolean affectsCriticalPath = (startTask == beginSentinel) || startTask.getSchedule(context.scheduleType).affectsCriticalPath(context);
		
		boolean worstCase = (affectsCriticalPath || context.refreshFinish) && hasReverseScheduledTasks;
		context.earlyOnly = worstCase;
		context.assign = true;
		context.pass = 1;
		criticalPathJustChanged = affectsCriticalPath;
		doPass(startTask,context); // always assign in first pass.  Dates may change in third pass
		// Reverse-scheduled tasks need late bounds to produce their forward dates.
		if (isForward() && !hasReverseScheduledTasks) {
			lateDatesDirty = true;
			lateDateAffectsCriticalPath = affectsCriticalPath;
			lateDateHasReverseScheduledTasks = hasReverseScheduledTasks;
			lateDateFirstBoundary = firstBoundary;
			lateDateBeginSentinel = beginSentinel;
			lateDateEndSentinel = endSentinel;
			lateDateStartTask = startTask;
			lateDateAssignedScheduleType = assignedScheduleType;
			project.setStart(startSentinel.getEarlyStart());
			project.setEnd(finishSentinel.getEarlyFinish());
			if (startTask != beginSentinel)
				refreshEarliestAndLatest(assignedScheduleType);
			getFreshCalculationStateCount();
			return;
		}
		
		// A localized forward pass moves the task's own late dates and its predecessors' late finishes even off the critical path.
		{
			// Preserve incremental propagation when the set of virtual finish
			// edges and the effective finish are unchanged. A structural edit
			// (including the last SS removal) must still refresh late bounds.
			if (context.refreshFinish && (affectsCriticalPath || !previousSources.equals(context.finishSources)
					|| project.getEnd() != finishSentinel.getEarlyFinish()))
				markLatePassDirty();
			context.stateCount = getNextCalculationStateCount(); // backward pass treats next increment
			context.sentinel = endSentinel;
			long secondBoundary = -endSentinel.getSchedule(context.scheduleType).getBegin(); // sent bounds of end sentinel for backward pass
			context.boundary = secondBoundary;
			context.sentinel = beginSentinel;
			context.sentinelDependencyIndex = sentinelDependencyIndex(beginSentinel);
			context.forward = !context.forward;
			context.assign = false;
			context.scheduleType = context.scheduleType.opposite();
			context.pass++;
			doPass(null,context);

			//set project fields
			project.setStart(startSentinel.getEarlyStart());
			project.setEnd(finishSentinel.getEarlyFinish());
			
			if (worstCase) {
				context.stateCount = getNextCalculationStateCount(); // backward pass treats next increment
				context.forward = !context.forward;
				context.boundary = firstBoundary;
				context.sentinel = endSentinel;
				context.sentinelDependencyIndex = sentinelDependencyIndex(endSentinel);
				context.earlyOnly = false;
				context.assign = true;
			context.scheduleType = context.scheduleType.opposite();
				context.pass++;
				doPass(null,context);
				
			}
			
		}
		if (startTask != beginSentinel)
			refreshEarliestAndLatest(assignedScheduleType); // a localized pass only widens the extrema
		lateDatesDirty = false;
		getFreshCalculationStateCount(); // For next time;
	}

	/**
	 * Recomputes the project end from the finish sentinel after task schedules have been
	 * restored (e.g. from an MPO sidecar). This runs a forward pass with {@code assign=false}
	 * so that task {@code CURRENT} schedules are not modified, but the finish sentinel's
	 * early finish is computed from the restored task schedules. The project start is
	 * preserved as it was set by the project header logic (issue #1562).
	 */
	public synchronized void recomputeProjectEndFromRestoredSchedules() {
		if (project.getTaskList().isEmpty()) {
			return;
		}
		rebuildBoundaryDependencyIndexes();
		Task beginSentinel = getBeginSentinel(true);
		Task endSentinel = getEndSentinel(true);
		long firstBoundary = project.getStartConstraint();
		context = newCalculationContext();
		context.stateCount = getNextCalculationStateCount();
		context.honorRequiredDates = isHonorRequiredDates();
		context.forward = true;
		context.boundary = firstBoundary;
		context.sentinel = endSentinel;
		context.sentinelDependencyIndex = sentinelDependencyIndex(endSentinel);
		context.earlyOnly = false;
		context.assign = false; // do not modify task CURRENT schedules
		context.scheduleType = TaskSchedule.Kind.EARLY;
		context.pass = 0;
		doPass(beginSentinel, context);
		// Update only the project end from the finish sentinel; keep the project start as-is.
		project.setEnd(endSentinel.getEarlyFinish());
		getFreshCalculationStateCount();
	}

		/** Recomputes deferred late dates on the first observable late-date read. */
		public synchronized void ensureLateDatesCurrent() {
		if (!lateDatesDirty || calculationInProgress || suspendUpdates || context == null || lateDateBeginSentinel == null)
			return;
		calculationInProgress = true;
		try (CalendarDefinition.AddCacheScope _ = CalendarDefinition.beginAddCacheScope()) {
			lateDatesDirty = false;
			initEarliestAndLatest();
			markLatePassDirty();
			context.stateCount = getNextCalculationStateCount();
			context.sentinel = lateDateEndSentinel;
			long secondBoundary = -lateDateEndSentinel.getSchedule(context.scheduleType).getBegin();
			context.boundary = secondBoundary;
			context.sentinel = lateDateBeginSentinel;
			context.sentinelDependencyIndex = sentinelDependencyIndex(lateDateBeginSentinel);
			context.forward = !context.forward;
			context.assign = false;
			context.scheduleType = context.scheduleType.opposite();
			context.pass++;
			doPass(null, context);

			if (lateDateAffectsCriticalPath && lateDateHasReverseScheduledTasks) {
				context.stateCount = getNextCalculationStateCount();
				context.forward = !context.forward;
				context.boundary = lateDateFirstBoundary;
				context.sentinel = lateDateEndSentinel;
				context.sentinelDependencyIndex = sentinelDependencyIndex(lateDateEndSentinel);
				context.earlyOnly = false;
				context.assign = true;
				context.scheduleType = context.scheduleType.opposite();
				context.pass++;
				doPass(null, context);
			}

			project.setStart(startSentinel.getEarlyStart());
			project.setEnd(finishSentinel.getEarlyFinish());
			refreshEarliestAndLatest(lateDateAssignedScheduleType);
			getFreshCalculationStateCount();
		} catch (RuntimeException | Error failure) {
			lateDatesDirty = true;
			throw failure;
		} finally {
			calculationInProgress = false;
		}
	}
	/**
	 * Recomputes the project extrema from the current schedules of every task, exactly as a
	 * full pass would, so that a localized pass whose task finishes earlier shrinks them.
	 */
	private void refreshEarliestAndLatest(TaskSchedule.Kind kind) {
		initEarliestAndLatest();
		boolean projectForward = project.isForward();
		for (PredecessorTaskList.TaskReference taskReference : predecessorTaskList.getList()) {
			Task task = taskReference.getTask();
			if (isSentinel(task) || !(projectForward || !task.isWbsParent()))
				continue;
			TaskSchedule schedule = task.getSchedule(kind);
			if (schedule.getBegin() != 0L)
				earliestStart = Math.min(earliestStart, schedule.getStart());
			if (schedule.getEnd() != 0)
				latestFinish = Math.max(latestFinish, schedule.getFinish());
		}
	}
	
	// A start-to-start link carries no finish constraint. Its source can still
	// drive project completion even if the successor is already finished.
	// Represent the extra finish edges only for this calculation: the real
	// dependency graph, user links, and restored CURRENT dates stay untouched.
	private TaskSchedule.CalculationContext newCalculationContext() {
		var next = new TaskSchedule.CalculationContext();
		if (!isForward())
			return next;
		next.finishSources = startLinkedFinishSources();
		// Moving an SS source alone (or removing the last edge) need not
		// invalidate any terminal dependency. Revisit the sentinel anyway.
		next.refreshFinish = !next.finishSources.isEmpty() || (context != null && !context.finishSources.isEmpty());
		return next;
	}

	// Join the same edge by identity in both directions. Check reciprocal
	// membership in linear time even for many predecessors of one successor.
	private Set<Task> startLinkedFinishSources() {
		Map<Dependency, Boolean> incoming = new IdentityHashMap<>();
		for (Task target : project.getTaskList()) {
			boolean checked = false;
			for (Association edge : target.getPredecessorList()) {
				Dependency link = (Dependency) edge;
				if (link.getDependencyKind() != DependencyType.Kind.SS || link.getSuccessor() != target
						|| !link.isEffectiveForScheduling() || link.isCrossProject()
						|| Duration.isElapsed(link.getLag()) || Duration.isPercent(link.getLag()))
					continue;
				if (!checked && !ordinaryLeaf(target))
					break;
				checked = true;
				incoming.put(link, !incoming.containsKey(link));
			}
		}
		if (incoming.isEmpty())
			return Set.of();
		Set<Task> sources = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Task source : project.getTaskList()) {
			for (Association edge : source.getSuccessorList()) {
				if (!Boolean.TRUE.equals(incoming.get(edge)) || edge.getLeft() != source)
					continue;
				if (ordinaryLeaf(source) && Collections.frequency(source.getSuccessorList(), edge) == 1)
					sources.add(source);
				break; // a task contributes its finish once, not once per link
			}
		}
		return sources;
	}

	// A deadline affects warnings and criticality, and a nonzero task can be
	// drawn as a milestone. Neither sheet edit removes its physical work.
	private boolean ordinaryLeaf(Task task) {
		return task instanceof NormalTask leaf && leaf.getOwningProject() == project && leaf.getProject() == project
			&& !leaf.isSummary() && !leaf.isExternal() && Duration.millis(leaf.getRawDuration()) > 0
			&& !leaf.isSubproject() && !leaf.isInSubproject() && leaf.getWbsParentTask() == null
			&& !leaf.isManuallyScheduled() && leaf.getConstraintTypeKind() == ConstraintType.Kind.ASAP
			&& leaf.getActualStart() == 0 && leaf.getPercentComplete() == 0
			&& leaf.getLevelingDelay() == 0 && !Duration.isElapsed(leaf.getRawDuration())
			&& leaf.getEffectiveWorkCalendar() == project.getEffectiveWorkCalendar()
			&& !leaf.hasRealAssignments() && leaf.getTaskSplitIntervals().isEmpty();
	}

	// The changed finish is a boundary of the whole reverse pass, including
	// unrelated terminal tasks. Rebuild late dates just as for a lazy read.
	private void markLatePassDirty() {
		int state = getCalculationStateCount() + 1;
		for (Task task : project.getTaskList()) {
			task.setCalculationStateCount(state);
			task.getLateSchedule().invalidate();
		}
		startSentinel.setCalculationStateCount(state);
		finishSentinel.setCalculationStateCount(state);
		startSentinel.getLateSchedule().invalidate();
		finishSentinel.getLateSchedule().invalidate();
	}

	/** Caller holds this monitor while traversing the mutable predecessor task order. */
	private void doPass(Task startTask, TaskSchedule.CalculationContext context) {
		// Deferred late dates and restored schedule recomputation reach this pass
		// without fastCalc. The diagnostic owner must be the engine actually traversing tasks.
		lastInstance = new WeakReference<>(this);
		if (context.refreshFinish && context.forward && context.pass <= 1)
			finishSentinel.setCalculationStateCount(context.stateCount);
		if (startTask != null) {
			startTask.getSchedule(context.scheduleType).invalidate();
			startTask.setCalculationStateCount(getCalculationStateCount());
		}

		PredecessorTaskList.TaskReference taskReference;
		boolean forward = context.forward;
		ListIterator<PredecessorTaskList.TaskReference> i = forward ? predecessorTaskList.listIterator() : predecessorTaskList.reverseIterator();
		Task task;
		TaskSchedule schedule;

		boolean projectForward = project.isForward();
		while (forward ? i.hasNext() : i.hasPrevious()) {
			taskReference = forward ? i.next() : i.previous();
			task = taskReference.getTask();
			traceTask = new WeakReference<>(task);
			// #2443: a task of another document is read like an external task.
			context.otherDocument = ownedByAnotherDocument(task);
			context.taskReferenceKind = taskReference.getKind();
			schedule = task.getSchedule(context.scheduleType);
			if (!forward)
				context.taskReferenceKind = context.taskReferenceKind.opposite();
				
			if (task.isReverseScheduled() && !context.otherDocument) {//  reverse scheduled must always be calculated
				schedule.invalidate();
				task.setCalculationStateCount(context.stateCount);
			}
			if (context.otherDocument || task.getCalculationStateCount() >= context.stateCount) {
				schedule.calcDates(context);
				if (context.assign && !context.otherDocument && (projectForward || !task.isWbsParent())) { // in reverse scheduling, I see some parents have 0 or 1 as their dates. This is a workaround.
					if (schedule.getBegin() != 0L && !isSentinel(task))
						earliestStart = Math.min(earliestStart, schedule.getStart());
					if (schedule.getEnd() != 0 && !isSentinel(task))
						latestFinish = Math.max(latestFinish, schedule.getFinish());
				}
			}
		}
	}

	@Override
	public synchronized boolean tryReconcileExternalRefresh(Runnable reconciliation) {
		// Legacy begin/end also use this monitor. Separate suspend checks and
		// calculation would let a newly opened batch defer pre-commit scheduling.
		if (suspendUpdates) return false;
		reconciliation.run();
		return true;
	}

	/**
	 * One ordinary local dependency edit. Only the scheduler consumes its model facts
	 * before commit. A failed calculation must not advance a prepared Undo cursor.
	 */
	public boolean tryAtomicLinkEdit(java.util.function.Consumer<Runnable> edit) {
		if (!project.getMutationState().hasActiveScopeForCurrentThread() || project.getSchedulingAlgorithm() != this)
			throw new IllegalStateException("Link calculation outside the owning mutation");
		return tryReconcileExternalRefresh(() -> {
			if (calculationInProgress || needsReset || !deferredDependencyInvalidationSeeds.isEmpty()
					|| !deferredTaskOrderRebuild.isEmpty())
				throw new IllegalStateException("Scheduler is busy");
			var objects = project.getObjectEventManager();
			int checkpoint = objects.pendingEventCount();
			Runnable restore = captureSchedulingRollback();
			try {
				edit.accept(() -> {
					// Reuse the real final-end pass; never start a transaction on external listeners.
					multipleTransaction(MultipleTransaction.getInstance(project, 0, true, 1));
					objects.replayForScheduling(checkpoint, this);
					multipleTransaction(MultipleTransaction.getInstance(project, 0, false, 0));
					objects.markReconciledAfter(checkpoint, this);
				});
			} catch (RuntimeException | Error failure) {
				try { restore.run(); }
				catch (Throwable secondary) { failure.addSuppressed(secondary); }
				throw failure;
			}
		});
	}

	/**
	 * Captures the transient scheduler state in addition to task details. The
	 * owning model command restores its task snapshot before invoking this
	 * checkpoint. It is also reusable for exact Undo/Redo of a date-only edit.
	 */
	public synchronized Runnable captureSchedulingRollback() {
		if (!project.getMutationState().hasActiveScopeForCurrentThread() || project.getSchedulingAlgorithm() != this)
			throw new IllegalStateException("Scheduling checkpoint outside the owning mutation");
		var order = predecessorTaskList.captureOrderRollback();
		var oldContext = copyContext(context);
		boolean suspended = suspendUpdates, reset = needsReset, full = deferredFullCalculation;
		boolean inProgress = calculationInProgress;
		Task deferredTask = deferredCalculationTask;
		var pendingSeeds = List.copyOf(deferredDependencyInvalidationSeeds);
		var pendingTasks = List.copyOf(deferredTaskOrderRebuild);
		var pendingTaskSet = List.copyOf(deferredTaskOrderSet);
		long earliest = earliestStart, latest = latestFinish, boundary = lateDateFirstBoundary;
		long start = project.getStart(), end = project.getEnd();
		boolean changed = criticalPathJustChanged, dirty = lateDatesDirty;
		boolean affects = lateDateAffectsCriticalPath, reverse = lateDateHasReverseScheduledTasks;
		var begin = lateDateBeginSentinel;
		var finish = lateDateEndSentinel;
		var seed = lateDateStartTask;
		var kind = lateDateAssignedScheduleType;
		var starts = List.copyOf(startSentinel.getSuccessorList());
		var ends = List.copyOf(finishSentinel.getPredecessorList());
		var caches = new ArrayList<Runnable>();
		var tasks = new ArrayList<Task>(project.getTaskList());
		tasks.add(startSentinel);
		tasks.add(finishSentinel);
		for (Task task : tasks) {
			caches.add(task.captureSchedulingRollback());
			for (var association : task == finishSentinel ? ends : task.getSuccessorList()) {
				var edge = (Dependency) association;
				long early = edge.getDate(true), late = edge.getDate(false);
				caches.add(() -> { edge.setDate(true, early); edge.setDate(false, late); });
			}
		}
		return () -> {
			synchronized (CriticalPath.this) {
				suspendUpdates = suspended;
				needsReset = reset;
				deferredFullCalculation = full;
				calculationInProgress = inProgress;
				deferredCalculationTask = deferredTask;
				deferredDependencyInvalidationSeeds.clear();
				deferredDependencyInvalidationSeeds.addAll(pendingSeeds);
				deferredTaskOrderSet.clear();
				deferredTaskOrderSet.addAll(pendingTaskSet);
				deferredTaskOrderRebuild.clear();
				deferredTaskOrderRebuild.addAll(pendingTasks);
				order.run();
				context = copyContext(oldContext);
				earliestStart = earliest;
				latestFinish = latest;
				lateDateFirstBoundary = boundary;
				criticalPathJustChanged = changed;
				lateDatesDirty = dirty;
				lateDateAffectsCriticalPath = affects;
				lateDateHasReverseScheduledTasks = reverse;
				lateDateBeginSentinel = begin;
				lateDateEndSentinel = finish;
				lateDateStartTask = seed;
				lateDateAssignedScheduleType = kind;
				project.setStart(start);
				project.setEnd(end);
				startSentinel.getSuccessorList().getList().clear();
				startSentinel.getSuccessorList().getList().addAll(starts);
				finishSentinel.getPredecessorList().getList().clear();
				finishSentinel.getPredecessorList().getList().addAll(ends);
				rebuildBoundaryDependencyIndexes();
				caches.forEach(Runnable::run);
			}
		};
	}

	private static TaskSchedule.CalculationContext copyContext(TaskSchedule.CalculationContext old) {
		if (old == null) return null;
		var copy = new TaskSchedule.CalculationContext();
		copy.stateCount = old.stateCount;
		copy.forward = old.forward;
		copy.honorRequiredDates = old.honorRequiredDates;
		copy.sentinel = old.sentinel;
		copy.finishSources = old.finishSources;
		copy.refreshFinish = old.refreshFinish;
		copy.ssBoundary = old.ssBoundary;
		copy.sentinelDependencyIndex = old.sentinelDependencyIndex;
		copy.taskReferenceKind = old.taskReferenceKind;
		copy.boundary = old.boundary;
		copy.earlyOnly = old.earlyOnly;
		copy.assign = old.assign;
		copy.scheduleType = old.scheduleType;
		copy.pass = old.pass;
		copy.otherDocument = old.otherDocument;
		return copy;
	}

	public void calculate(boolean update) {
		project.runSchedulingPass(() -> calculate(update,null));
	}
	
	public void initEarliestAndLatest() {
		long date = project.getStartConstraint();
		if (date == 0)
			date = project.context().today(); // this repairs empty start bug
		earliestStart = latestFinish = date;
	}
	private synchronized void _calculate(boolean update, Task task) {
		long t = System.currentTimeMillis();
		if (predecessorTaskList.getList().size() < 3) {// if no tasks, nothing to calculate.  This is needed to avoid a null pointer execption because of sentinels not having any preds/succs
			lateDatesDirty = false;
			if (isForward())
				project.setEnd(project.getStartConstraint());
			else
				project.setStart(project.getEnd());
			return;

		}
		if (task == null) {
			task = getBeginSentinel(isForward());
		}
		fastCalc(task);
		if (update)
			fireScheduleChanged();
	}
	private synchronized void calculate(final boolean update, final Task task) {
		if (suspendUpdates) {
			if (task == null || (deferredCalculationTask != null && deferredCalculationTask != task))
				deferredFullCalculation = true;
			else
				deferredCalculationTask = task;
			return;
		}
		_calculate(update,task);
		// Keep scheduling synchronous because callers require immediate updates (bug 225).
	}

	public int getDefaultTaskConstraintType() {
		return getDefaultTaskConstraintKind().code();
	}

	public ConstraintType.Kind getDefaultTaskConstraintKind() {
		return ConstraintType.Kind.ASAP;
	}


		
	private void fireScheduleChanged() {
		(project).fireScheduleChanged(this, ScheduleEvent.SCHEDULE);
	}

	
	/**
	 * Respond to object create/delete events
	 */
	public void objectChanged(ObjectEvent objectEvent) {
		if (objectEvent.getSource() == this) return;
		project.runSchedulingPass(() -> consumeObjectChange(objectEvent));
	}

	private synchronized void consumeObjectChange(ObjectEvent objectEvent) {
		if (!project.isInitialized() && !Environment.isImporting()) {
			// Importers can publish model events before the project initialization
			// barrier.  The event cannot be recalculated safely yet; ignore it at
			// fine level and let the normal post-import initialization rebuild CP.
			logger.fine("Ignoring critical-path event before project initialization");
			return;
		}
		Object changedObject = objectEvent.getObject();
		Task task = null;
		if (changedObject instanceof Task changedTask) {
			if (objectEvent.isCreate()) {
				if (suspendUpdates) {
					deferTaskOrderRebuild(changedTask);
					return;
				}
				predecessorTaskList
						.arrangeTask(changedTask);
				return; // let the hierarchy event that follow run the CP
			} else if (objectEvent.isDelete()) {
				predecessorTaskList.removeTask(changedTask);
				reset(); // Fix of bug 91 31/8/05.  This ensures the ancestors of this task that are no longer parents will be replaced as single entries in pred list
			} else if (objectEvent.isUpdate()) {
				task = changedTask;
				Field field = objectEvent.getField();
				if (field != null && !inputFields.contains(field))
					return;
				if (field == getConstraintTypeField()) {
					reset();
					task.invalidateSchedules();
					task.markTaskAsNeedingRecalculation();
				}
			}
			calculate(true,task);

		} else if (changedObject instanceof Dependency dependency) { // dependency added or
														  // removed
			if (!dependency.refersToDocument(project))
				return;
			if (!objectEvent.isUpdate()) {
				reset(); // refresh predecssor list - the whold thing may change drastically no matter what the link because of parents
			}
			task = (Task)dependency.getPredecessor();
			Task successor = (Task) dependency.getSuccessor(); // the successor needs to be scheduled
			if (suspendUpdates) {
				invalidateOwnSchedules(task);
				invalidateOwnSchedules(successor);
				deferredDependencyInvalidationSeeds.add(task);
				deferredDependencyInvalidationSeeds.add(successor);
				if (successor.isSubproject()) {
					SubProj sub = (SubProj) successor;
					if (sub.isSubprojectOpen()) sub.getSubproject().markAllTasksAsNeedingRecalculation(true);
				}
				return;
			}

			// Invalidate the changed link and only the dependency/WBS closure it can affect.
			invalidateOwnSchedules(task);
			if (successor.isSubproject()) { // special case for subprojects - need to reset all
				SubProj sub = (SubProj)successor;
				if (sub.isSubprojectOpen())
					sub.getSubproject().markAllTasksAsNeedingRecalculation(true);
			} 
			invalidateOwnSchedules(successor);
			Task.markDependentClosureAsNeedingRecalculation(List.of(task, successor));
			calculate(true,null); // Run both passes, since the CP might be modified and it's hard to tell if so
		} else if (changedObject == project) { // if whole project changed, such
											   // as hierarchy event
			reset();
			calculate(true,null);
		} else if (changedObject instanceof WorkingCalendar) { // if whole project changed, such
			//TODO for now just invalidating all projects, eventually be smarter
			project.markAllTasksAsNeedingRecalculation(false);
			calculate(true,null);
		} else if (changedObject instanceof Assignment assignment) {
			task = assignment.getTask();
			if (task.getProject().getSchedulingAlgorithm() != this)
				return;
			calculate(true,task);
		} else if (changedObject instanceof BelongsToDocument belongsToDocument){ // for other things, such as assignment entry
			if (belongsToDocument.getDocument() instanceof Project proj) {
				if (proj.getSchedulingAlgorithm() != this)
					return;
			}
			Field field = objectEvent.getField();
			if (field != null && inputFields.contains(field))
				calculate(true,null);
		}
	}

	public synchronized void reset() {
		if (suspendUpdates) {
			needsReset = true;
			return;
		}
		
		needsReset = false;
		initEarliestAndLatest();
		predecessorTaskList.rearrangeAll();
	}

	public synchronized void addEndSentinelDependency(Task task) {
		if (task.getOwningProject() == project && !task.isExternal() && !finishSentinelDependencyIndex.containsKey(task)) {
			Dependency dependency = Dependency.getInstance(task, finishSentinel, DependencyType.Kind.FS, 0L);
			finishSentinel.getPredecessorList().getList().add(dependency);
			finishSentinelDependencyIndex.put(task, dependency);
		}
	}
	public synchronized boolean removeEndSentinelDependency(Task task) {
		if (task.getOwningProject() == project && !task.isExternal()) {
			Dependency dependency = finishSentinelDependencyIndex.remove(task);
			if (dependency != null) return finishSentinel.getPredecessorList().remove(dependency);
			return DependencyService.getInstance().removeEndSentinel(finishSentinel,task);
		}
		return false;
	}
	public synchronized void addStartSentinelDependency(Task task) {
		if (task.getOwningProject() == project && !task.isExternal() && !startSentinelDependencyIndex.containsKey(task)) {
			Dependency dependency = Dependency.getInstance(startSentinel, task, DependencyType.Kind.SS, 0L);
			startSentinel.getSuccessorList().getList().add(dependency);
			startSentinelDependencyIndex.put(task, dependency);
		}
	}
	public synchronized boolean removeStartSentinelDependency(Task task) {
		if (task.getOwningProject() == project && !task.isExternal()) {
			Dependency dependency = startSentinelDependencyIndex.remove(task);
			if (dependency != null) return startSentinel.getSuccessorList().remove(dependency);
			return DependencyService.getInstance().removeStartSentinel(startSentinel,task);
		}
		return false;
	}

	private Map<Task, Dependency> sentinelDependencyIndex(Task sentinel) {
		if (sentinel == startSentinel) return startSentinelDependencyIndex;
		if (sentinel == finishSentinel) return finishSentinelDependencyIndex;
		return Map.of();
	}

	@Override
	public synchronized void rebuildBoundaryDependencyIndexes() {
		startSentinelDependencyIndex.clear();
		for (Association association : startSentinel.getSuccessorList()) {
			Dependency dependency = (Dependency) association;
			startSentinelDependencyIndex.put((Task) dependency.getSuccessor(), dependency);
		}
		finishSentinelDependencyIndex.clear();
		for (Association association : finishSentinel.getPredecessorList()) {
			Dependency dependency = (Dependency) association;
			finishSentinelDependencyIndex.put((Task) dependency.getPredecessor(), dependency);
		}
	}
	
	public long getStartConstraint() {
		return startSentinel.getConstraintDate();
	}
	public synchronized void setStartConstraint(long date) {
		startSentinel.setScheduleConstraint(ConstraintType.Kind.SNET, date);
		markBoundsAsDirty();
		}
	@Override
	public synchronized long getEndConstraint() {
		return finishSentinel == null ? 0L : finishSentinel.getConstraintDate();
	}
	public synchronized void setEndConstraint(long date) {
		finishSentinel.setScheduleConstraint(ConstraintType.Kind.FNLT, date);
		markBoundsAsDirty();
	}
	public synchronized void markBoundsAsDirty() {
		startSentinel.markTaskAsNeedingRecalculation();
		finishSentinel.markTaskAsNeedingRecalculation();
		
		// mark all tasks without preds or without succs as dirty 
		// the purpose of this is to handle cases where a task that determines the project bounds is deleted.
		
		for (Association association : startSentinel.getSuccessorList()) {
			Task task = (Task) ((Dependency) association).getTask(false);
			task.invalidateSchedules();
			task.markTaskAsNeedingRecalculation();
		}

		for (Association association : finishSentinel.getPredecessorList()) {
			Task task = (Task) ((Dependency) association).getTask(true);
			task.invalidateSchedules();
			task.markTaskAsNeedingRecalculation();
		}
		
	}
	/**
	 * Marks only boundary sentinels after a task mutation has already dirtied its
	 * dependent and WBS closure. The full boundary scan is reserved for structural
	 * changes and explicit project-boundary edits.
	 */
	@Override
	public synchronized void markDependentBoundsAsDirty() {
		startSentinel.markTaskAsNeedingRecalculation();
		finishSentinel.markTaskAsNeedingRecalculation();
	}
	@Override
	public boolean hasOnlySentinelDependencies(Task task) {
		for (Association association : task.getPredecessorList())
			if (((Dependency) association).getPredecessor() != startSentinel
					&& ((Dependency) association).getPredecessor() != finishSentinel) return false;
		for (Association association : task.getSuccessorList())
			if (((Dependency) association).getSuccessor() != startSentinel
					&& ((Dependency) association).getSuccessor() != finishSentinel) return false;
		return true;
	}
	public boolean isForward() {
		return project.isForward();
	}
	
	public synchronized void setForward(boolean forward) {
		if (forward) {
			setStartConstraint(project.getStartConstraint());
			finishSentinel.setRawConstraintType(ConstraintType.Kind.ASAP);
		}
		else {
			setEndConstraint(project.getEnd());
			startSentinel.setRawConstraintType(ConstraintType.Kind.ASAP);
		}
		startSentinel.setForward(forward);
		finishSentinel.setForward(forward);
	}
	public void multipleTransaction(MultipleTransaction objectEvent) {
		if (objectEvent.isFinalEnd()) project.runSchedulingPass(() -> consumeMultipleTransaction(objectEvent));
		else consumeMultipleTransaction(objectEvent); // announces nothing
	}

	private synchronized void consumeMultipleTransaction(MultipleTransaction objectEvent) {
		if (objectEvent.isFinalEnd()) {
			suspendUpdates = false;
			// A batch whose deferred requests all named one task, with no structural
			// change pending, is recalculated from that task as an unbatched event would be.
			Task startTask = deferredFullCalculation || needsReset || !deferredTaskOrderRebuild.isEmpty()
					|| !deferredDependencyInvalidationSeeds.isEmpty() ? null : deferredCalculationTask;
			deferredCalculationTask = null;
			deferredFullCalculation = false;
			if (!deferredTaskOrderRebuild.isEmpty()) {
				predecessorTaskList.addAll(project.getTaskList());
				setProjectBoundaries();
				deferredTaskOrderRebuild.clear();
				deferredTaskOrderSet.clear();
				needsReset = false;
			} else if (needsReset) {
				reset();
			}
			if (!deferredDependencyInvalidationSeeds.isEmpty()) {
				List<Task> seeds = List.copyOf(deferredDependencyInvalidationSeeds);
				deferredDependencyInvalidationSeeds.clear();
				Task.markDependentClosureAsNeedingRecalculation(seeds);
			}
			calculate(true,startTask);
		} else {
			if (isForward())
				lateDatesDirty = true;
			if (!suspendUpdates) {
				deferredCalculationTask = null;
				deferredFullCalculation = false;
			}
			suspendUpdates = true;
		}
		
	}
	public boolean getMarkerStatus() {
		return predecessorTaskList.getMarkerStatus();
	}
	public synchronized void addObject(Object task) {
		NormalTask newTask  = (NormalTask)task;
		if (newTask.getSuccessorList().isEmpty()) { // if pred has no successors, tell end sentinel about it
			addEndSentinelDependency(newTask);
		} else { // make sure not in sentinel's list
			removeEndSentinelDependency(newTask);
		}
		if (newTask.getPredecessorList().isEmpty()) { // if pred has no successors, tell end sentinel about it
			addStartSentinelDependency(newTask);
		} else { // make sure not in sentinel's list
			removeStartSentinelDependency(newTask);
		}
		
		
		newTask.markTaskAsNeedingRecalculation();
		if (suspendUpdates)
			deferTaskOrderRebuild(newTask);
		else
			predecessorTaskList.arrangeTask(newTask);
	}

	private void deferTaskOrderRebuild(Task task) {
		if (deferredTaskOrderSet.add(task)) deferredTaskOrderRebuild.add(task);
	}
	
	public synchronized void addSubproject(Task subproject) {
		predecessorTaskList.addSubproject(subproject);
	}
	public Document getMasterDocument() {
		return project;
	}
	
	public void dumpPredecessorList() {
		predecessorTaskList.dump();
	}
	public final long getEarliestStart() {
		return earliestStart;
	}
	public final long getLatestFinish() {
		return latestFinish;
	}
	/**
	 * A task of another open document reached through a cross-document link.
	 * Its own document schedules it; this pass only reads its dates.
	 * Tasks of an inserted subproject are part of this document's pass.
	 */
	private boolean ownedByAnotherDocument(Task task) {
		return task.getProject() != project && task.getOwningProject() != project && !isSentinel(task)
			&& !task.isExternal() && !task.isInSubproject() && !task.liesInSubproject();
	}

	private void invalidateOwnSchedules(Task task) {
		if (!ownedByAnotherDocument(task))
			task.invalidateSchedules();
	}

	private boolean isSentinel(Task task) {
		return task == startSentinel || task == finishSentinel;
	}
	public final Project getProject() {
		return project;
	}
	public boolean isCriticalPathJustChanged() {
		return criticalPathJustChanged;
	}
	public void setEarliestAndLatest(long earliest, long latest) {
		this.earliestStart = earliest;
		this.latestFinish = latest;
	}
	public int[] findTaskPosition(Task t) { // for debugging
		return predecessorTaskList.findTaskPosition(t);
	}
	
	public static String getTrace() {
		CriticalPath instance = lastInstance.get();
		if (instance == null)
			return "CriticalPath trace unavailable: no scheduling calculation has run.";
		if (instance.project.getSchedulingAlgorithm() != instance)
			return "CriticalPath trace unavailable: calculation context is no longer active.";

		StringBuilder buf = new StringBuilder();
		buf.append(ToStringBuilder.reflectionToString(instance));
		Task task = instance.traceTask.get();
		buf.append("\nProject: ").append(instance.project).append(" Task: ").append(task);
		if (task == null)
			buf.append(" (no task is being traced)");
		else
			buf.append(" reverse=").append(task.isReverseScheduled()).append(" parent =").append(task.isParent());
		return buf.toString();
	}
	
}

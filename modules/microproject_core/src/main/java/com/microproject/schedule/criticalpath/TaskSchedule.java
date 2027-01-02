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

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Collection;
import java.util.Date;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

import org.apache.commons.lang3.builder.ToStringBuilder;

import com.microproject.datatype.Duration;
import com.microproject.schedule.ConstraintType;
import com.microproject.node.Node;
import com.microproject.association.Association;
import com.microproject.association.AssociationList;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.SubProj;
import com.microproject.model.task.Task;


public final class TaskSchedule implements Cloneable {
	// A directly authored interval edit has already placed its bars. Propagate
	// those resolved dates in this synchronous calculation, not a new constraint.
	// The scope ends before another edit, a lazy late pass, or Undo compensation.
	private static final ScopedValue<Task> RESOLVED_INTERVAL_SOURCE = ScopedValue.newInstance();

	public static void withResolvedIntervalSource(Task source, Runnable calculation) {
		ScopedValue.where(RESOLVED_INTERVAL_SOURCE, source).run(calculation);
	}

	private boolean isResolvedIntervalSource(CalculationContext context) {
		return context.forward && RESOLVED_INTERVAL_SOURCE.isBound() && RESOLVED_INTERVAL_SOURCE.get() == task
			&& (context.assign || context.pass == 0);
	}

	private static final Logger logger = Logger.getLogger(TaskSchedule.class.getName());
	public enum Kind {
		CURRENT(0), EARLY(-1), LATE(1);
		private final int code;
		Kind(int code) { this.code = code; }
		public int code() { return code; }
		public Kind opposite() {
			return switch (this) {
				case EARLY -> LATE;
				case LATE -> EARLY;
				case CURRENT -> CURRENT;
			};
		}
		public static Kind fromCode(int code) {
			for (Kind value : values()) if (value.code == code) return value;
			throw new IllegalArgumentException("Unknown task schedule kind: " + code);
		}
	}
	/** @deprecated use {@link Kind#CURRENT}. */
	@Deprecated public static final int CURRENT = Kind.CURRENT.code();
	/** @deprecated use {@link Kind#EARLY}. */
	@Deprecated public static final int EARLY = Kind.EARLY.code();
	/** @deprecated use {@link Kind#LATE}. */
	@Deprecated public static final int LATE = Kind.LATE.code();
	
	
	//Persisted fields
	private double percentComplete = 0D;
	
	 // these are calculated, but are persisted anyway for reporting
	private long rawDuration;
	private long start;
	private long finish;
	

	// Calculated fields are re-established from the owning task and schedule type.
	private transient Task task;
	private transient Kind type = Kind.CURRENT;
	private transient boolean forward = true;
	private transient long dependencyDate = Dependency.NEEDS_CALCULATION;
	private transient long remainingDependencyDate = 0;
	/**
	 * The summary bound most recently pushed to this summary's children, or 0 when
	 * the children must be flagged again.  It stays valid only while
	 * {@link #dependencyDate} still holds that bound, so any other write clears it.
	 */
	private transient long childBound = 0L;
	
	public TaskSchedule() {
		
	}
	public TaskSchedule(Task task, int type) {
		this(task, Kind.fromCode(type));
	}
	public TaskSchedule(Task task, Kind type) {
		init(task,type);
		start = 0;
		finish = 0;
	}	
	public void init(Task task, int type) {
		init(task, Kind.fromCode(type));
	}
	public void init(Task task, Kind type) {
		this.task = task;
		this.type = type;
		updateForwardFromType();
		dependencyDate = Dependency.NEEDS_CALCULATION;
		childBound = 0L;
		invalidate();
	}
	
	public void initSerialized(Task task, int type) {
		initSerialized(task, Kind.fromCode(type));
	}
	public void initSerialized(Task task, Kind type) {
		this.task = task;
		this.type = type;
		updateForwardFromType();
	}		
	public void setTask(Task task) {
		this.task = task;
	}
	public void serialize(ObjectOutputStream s) throws IOException {
	    s.writeDouble(percentComplete);
	    s.writeLong(rawDuration);
	    s.writeLong(start);
	    s.writeLong(finish);
	}
	
	//call init to complete initialization
	public static TaskSchedule deserialize(ObjectInputStream s) throws IOException, ClassNotFoundException  {
	    TaskSchedule t=new TaskSchedule();
	    t.setPercentComplete(s.readDouble());
	    t.setRawDuration(s.readLong());
	    t.setStart(s.readLong());
	    t.setFinish(s.readLong());
	    return t;
	}
	
	
	
	
	public Object clone() {
		try {
			return super.clone();
		} catch (CloneNotSupportedException e) {
			throw new InternalError();
		}
	}
	public Object cloneWithTask(Task task) {
		TaskSchedule ts=(TaskSchedule)clone();
		ts.setTask(task);
		ts.invalidate();
		return ts;
	}

	
	public long getBegin() {
		return forward ? start : -finish;
	}
	public long getEnd() {
		return forward ? finish : -start;
	}
	public long getWindowBegin() {
		long date = forward ? task.getWindowEarlyStart() : task.getWindowLateFinish();
		// Authored limits may be outside working hours. Only the feasible working boundary
		// is adjusted; retain the original constraint for display, save and edit.
		if (date != 0 && !task.isWbsParent() && !task.isManuallyScheduled() && !task.isMilestone()
				&& Duration.millis(task.getRawDuration()) > 0 && !Duration.isElapsed(task.getRawDuration())
				&& task.getConstraintTypeKind() == (forward ? ConstraintType.Kind.SNET : ConstraintType.Kind.FNLT))
			date = task.getEffectiveWorkCalendar().adjustInsideCalendar(date, !forward);
		return forward ? date : -date;
	}
	public long getWindowEnd() {
		return forward ? task.getWindowEarlyFinish() : -task.getWindowLateStart();
	}
	public void setBegin(long begin) {
		if (forward)
			start = begin;
		else
			finish = -begin;
	}
	public void setEnd(long end) {
		if (forward)
			finish = end;
		else
			start = -end;
	}
	public long getBeginDependency() {
		if (dependencyDate == Dependency.NEEDS_CALCULATION)
			dependencyDate = calcDependencyDate();
			
		return dependencyDate;
	}
	public final void invalidate() {
		if (task != null && task.isSubproject() && !((SubProj)task).isValidAndOpen()) // until they are open, don't touch subprojects
			return;
		start = 0;
		finish = 0;
		dependencyDate = Dependency.NEEDS_CALCULATION;
		childBound = 0L;
	}
	/** Restore the calculation caches as well as the displayed dates on transaction abort. */
	public final void restoreCalculatedState(TaskSchedule saved) {
		if (saved.task != task || saved.type != type) throw new IllegalArgumentException("Wrong schedule");
		percentComplete = saved.percentComplete;
		rawDuration = saved.rawDuration;
		start = saved.start;
		finish = saved.finish;
		forward = saved.forward;
		dependencyDate = saved.dependencyDate;
		remainingDependencyDate = saved.remainingDependencyDate;
		childBound = saved.childBound;
	}

	public void copyDatesAfterClone(TaskSchedule from) {
		start = from.start;
		finish = from.finish;
		dependencyDate = from.dependencyDate;
		childBound = 0L;
	}
	final void invalidateDependencyDate() {
		dependencyDate = Dependency.NEEDS_CALCULATION;
		childBound = 0L;
	}
	/**
	 * @return Returns the percentComplete.
	 */
	public final double getPercentComplete() {
		return percentComplete;
	}
	/**
	 * @param percentComplete The percentComplete to set.
	 */
	public final void setPercentComplete(double percentComplete) {
		this.percentComplete = percentComplete;
	}
	/**
	 * @return Returns the rawDuration.
	 */
	public final long getRawDuration() {
		return rawDuration;
	}
	/**
	 * @param rawDuration The rawDuration to set.
	 */
	public final void setRawDuration(long rawDuration) {
		this.rawDuration = rawDuration;
		
	}
		
	public final long getDependencyDate() {
		return dependencyDate;
	}
	public final void setDependencyDate(long dependencyDate) {
		if (dependencyDate != childBound)
			childBound = 0L;
		this.dependencyDate = dependencyDate;
	}
	public final long getFinish() {
		return finish;
	}
	public final void setFinish(long finish) {
		this.finish = finish;
	}
	public final long getStart() {
		return start;
	}
	public final void setStart(long start) {
		this.start = start;
	}
	public TaskSchedule getOppositeSchedule() {
		return task.getSchedule(forward ? LATE : EARLY);
	}
	
	/**
	 * @return Returns the forward.
	 */
	public final boolean isForward() {
		return forward;
	}
	public void setForward(boolean forward) {
		if (this.forward != forward) {
			this.forward = forward;
			flipStoredBounds();
			flipDependencyDates();
		}
	}
	/**
	 * @param begin
	 */
	public final void setRemainingDependencyDate(long remainingDependencyDate) {
		this.remainingDependencyDate = remainingDependencyDate;
	}
	
	/**
	 * @return Returns the remainingDependencyDate.
	 */
	public final long getRemainingDependencyDate() {
		return remainingDependencyDate;
	}
	
/**
 * Calculate a task's dates and see if the critical path changes.  This means either: The task is currently critical, or the task becomes critical.
 * This function is useful in seeing whether a backward pass is necessary.  The backward pass is only necessary when the CP is modified.
 * @param honorRequiredDates
 * @param boundary
 * @return
 */	
	final boolean affectsCriticalPath(CalculationContext context) {
		if (task.isOrWasCritical())
			return true;
		
		calcStartAndFinish(context); // for parents, it will examine all children
		long newEnd = getEnd();
		long oppositeEnd = -getOppositeSchedule().getBegin();
		
		return (oppositeEnd < newEnd);
	}

	
	final void calcDates(CalculationContext context) {
		long oldBegin = getBegin();
		long oldEnd = getEnd();
		long newBegin = 0L;
		long newEnd=0L;
		final long needsCalculation =Dependency.NEEDS_CALCULATION;
		boolean unopenedSubproject = task.isSubproject() && !((SubProj)task).isValidAndOpen();
		boolean external = task.isExternal();
		if (context.otherDocument) {
			// #2443: a task owned by another open document keeps the dates that
			// document calculated. This pass only passes them to its links.
			TaskSchedule currentSchedule = task.getCurrentSchedule();
			if (context.forward) {
				newBegin = currentSchedule.getBegin();
				newEnd = currentSchedule.getEnd();
			} else if (getBegin() != 0L && getEnd() != 0L) {
				newBegin = getBegin();
				newEnd = getEnd();
			} else {
				newBegin = -currentSchedule.getEnd();
				newEnd = -currentSchedule.getBegin();
			}
			oldBegin = 0;
		} else if (task instanceof NormalTask normal && !external && !unopenedSubproject
				&& normal.getAssignments().size() == 1
				&& normal.getAssignments().getFirst() instanceof com.microproject.model.assignment.Assignment row
				&& row.hasHistoricalFlatWork()) {
			// Preserve the historical schedule, including the summary's original
			// duration. Propagate those anchors to dependencies in both passes;
			// deriving them from the contradictory calendar would change the plan.
			newBegin = context.forward ? row.getStart() : -row.getEnd();
			newEnd = context.forward ? row.getEnd() : -row.getStart();
			setBegin(newBegin);
			setEnd(newEnd);
		} else if (!external && !unopenedSubproject) {
			if (context.taskReferenceKind == PredecessorTaskList.TaskReference.Kind.PARENT_END) {
				assignDatesFromChildren(context);
			} else {
				calcStartAndFinish(context); // for parents, it will examine all children
			}
			newBegin = getBegin();
			newEnd = getEnd();
			boolean reverseScheduled = task.isReverseScheduled();
			
			// if not just calculating early dates, check if reverse scheduled
			if (!context.earlyOnly && reverseScheduled && !isResolvedIntervalSource(context)) {
				TaskSchedule oppositeSchedule = getOppositeSchedule();
				newBegin = -oppositeSchedule.getEnd();
				newEnd = -oppositeSchedule.getBegin();
			}
			
			if (context.assign && !unopenedSubproject) {
				TaskSchedule currentSchedule = task.getCurrentSchedule();
				assignToCurrentSchedule(currentSchedule, newBegin, newEnd);
				// for parents, set current schedule's duration
				if (context.taskReferenceKind == PredecessorTaskList.TaskReference.Kind.PARENT_END) {
					// This only needs to be done if advancement changed on a task.
					currentSchedule.updateDurationFromDates(); // calculate duration based on parent start/end
					((NormalTask)(currentSchedule.task)).assignActualDatesFromChildren();
				}
	
			}
		} else if (external) { // external
			TaskSchedule currentSchedule = task.getCurrentSchedule();
			newBegin = currentSchedule.getBegin();
			newEnd = currentSchedule.getEnd();
			oldBegin = 0;
			
		}
		
		if (oldBegin == newBegin && oldEnd == newEnd) {
			if (!unopenedSubproject)
				return;
		}		
		if (unopenedSubproject) { // need to put back old dates because we want the reverse pass to work right
			newBegin = oldBegin;
			newEnd = oldEnd;
		}
		AssociationList list = task.getDependencyList(!forward);
		Task parent = task.getWbsParentTask();
		TaskSchedule parentSchedule = null;
		long parentEnd = 0;
		if (parent != null) {
			parentSchedule = parent.getSchedule(type);
			parentEnd = parentSchedule.getEnd();
		}
			
		if (context.taskReferenceKind == PredecessorTaskList.TaskReference.Kind.PARENT_BEGIN) {
			if (oldBegin != newBegin) { // if parent start (finish) changed, then all of its children need to me marked
				
				// The begin stored here is usually the date aggregated from the children,
				// so it differs from the summary's own bound on most visits.  The children
				// only need recalculation when the bound pushed to them changes.
				if (childBound == 0L || childBound != newBegin) {
					flagChildren();
				}
				setDependencyDate(newBegin); //This fixes a problem in incorrect propagation of constraints to children hk 16/8/05
				childBound = newBegin;

				if (parentEnd == oldEnd)
					setEnd(needsCalculation);
				else
					setEnd(0); 
			}
			return;
		}

		Dependency dependency;
		
		if (list.isEmpty()) {
			if (!task.isExternal() && task != context.sentinel) { // When the task is the sentinel, do nothing, otherwise find dependency and update it
				dependency = context.sentinelDependencyIndex == null
						? (Dependency) context.sentinel.getDependencyList(forward).find(forward,task)
						: context.sentinelDependencyIndex.get(task);
				
				if (dependency != null) { // tasks in a subproject won't have a sentinel dependency
					dependency.calcDependencyDate(forward,newBegin,newEnd,false); // calculate it to store off value
					context.sentinel.setCalculationStateCount(context.stateCount); // need to process successor(predecessor) later on in pass
					context.sentinel.getSchedule(type).setDependencyDate(needsCalculation); //sentinel needs dependencies calculated - I assume more than one
				}
			}
		} else {
//			Go Thru Successors (Predecessors) and calculate a dependency date for them and mark them for further treatment.  There is an optimization here:
//			If the successor(pred) task only has one predecessor(succ), then just set its dependency date instead of calculating it.  This avoids reprocessing
//			the predecessor(successor) list of that task later on.  Since in most cases, a task has only one predecessor, this saves time.
			for (Association association : list) {
				Task dependencyTask;
				TaskSchedule dependencyTaskSchedule;
				
				dependency = (Dependency) association;
				if (!dependency.isEffectiveForScheduling())
					continue;
				dependencyTask = (Task) dependency.getTask(!forward);				// get the successor(pred) task
				dependencyTaskSchedule = dependencyTask.getSchedule(type);
				// if this task is the only predecessor(successor) for the successor(predecessor) task, avoid long calculation and just calculate the date, otherwise
				// flag the task for later calculation
				long dependencyCount = dependencyTask.getDependencyList(forward).size();

				long dep = newBegin; // by default (if no preds for example)
				if (dependencyCount > 0) {
					boolean useSooner = !dependencyTask.isWbsParent() && !dependencyTask.isMilestone();
					dep = dependency.calcDependencyDate(forward,newBegin,newEnd,useSooner); // calculate it and store off value
					if (dependencyCount > 1) // can't just set date directly because more than one
						dep = needsCalculation; // it will need to be calculated later
				} else if (forward && preservesEarlierStart(dependencyTask, newBegin)) {
					// A synthetic project-start link must agree with recomputing the empty
					// predecessor list. The task's own start window supplies its date.
					dep = 0L;
				}
				dependencyTaskSchedule.setDependencyDate(dep);
				dependencyTask.setCalculationStateCount(context.stateCount); // need to process successor(predecessor) later on in pass
			}
		}
		
		// mark parent also if it is affected and isn't marked already
		if (parent != null && parent.getCalculationStateCount() != context.stateCount) {
			long parentBegin = parentSchedule.getBegin();
			if (oldEnd == 0 || oldEnd ==Dependency.NEEDS_CALCULATION) // in case a parent itself modifies its parent or this task has been invalidated (if it is the task modified)
				parent.setCalculationStateCount(context.stateCount); // mark its parent
			else if (	(oldEnd != newEnd && (newEnd > parentEnd  || oldEnd == parentEnd))  // if this task previously determined the parent end date, the parent will need to be recalculated
			  ||	(oldBegin != newBegin && ( newBegin < parentBegin || oldBegin == parentBegin))) { // if this task previously determined parent start date
				parent.setCalculationStateCount(context.stateCount); // mark parent
			}
		}
		if (context.pass == 1) // only mark during first pass.
			task.setCalculationStateCount(context.stateCount+1); // signal that backward pass needs to be done on this
	}

	private void flagChildren() {
		int stateCount = task.getCalculationStateCount();
		Collection<Node> children = task.getWbsChildrenNodes();
		if (children == null)
			return;
		for (Node node : children) {
			if (node.getImpl() instanceof Task child)
				child.setCalculationStateCount(stateCount); // mark parent
		}
		
	}
	
	private void updateDurationFromDates() {
		setRawDuration(task.getEffectiveWorkCalendar().compare(getFinish(), getStart(),false));
		
	}
	
	public void assignDatesFromChildren(CalculationContext context) {
		Collection<Node> children = task.getWbsChildrenNodes();
		if (children == null)
			return;
		long begin = Long.MAX_VALUE;
		long end = Long.MIN_VALUE;

		TaskSchedule childSchedule;
		boolean estimated = false;
		Kind scheduleType = type;
		if (context !=  null && context.pass == 3) 
			scheduleType = Kind.CURRENT;
		for (Node node : children) {
			if (!(node.getImpl() instanceof NormalTask child))
				continue;

			if (child.isInactiveTask())
				continue;
			estimated |= child.isEstimated();

				

				childSchedule = child.getSchedule(scheduleType);

			long childBegin = childSchedule.getBegin();
			
			if (childBegin != 0)
				begin = Math.min(begin,childBegin);
			long childEnd = childSchedule.getEnd();
			if (childEnd != 0)
				end = Math.max(end,childEnd);
		}
		
		if (begin != Long.MAX_VALUE && begin != 0) // in case of invalid subproject having no children
			setBegin(begin);
		else {
			return;
		}
		if (end != Long.MIN_VALUE && end != 0)
			setEnd(end);
		else {
			return;
		}
		long duration = task.getEffectiveWorkCalendar().compare(end,begin,false);
		duration = Duration.setAsEstimated(duration,estimated);
		((NormalTask)task).setEstimated(estimated);
		setRawDuration(duration);
	}	
	
	private static boolean preservesEarlierStart(Task task, long boundary) {
		if (!(task instanceof NormalTask normal) || task.getConstraintTypeKind() != ConstraintType.Kind.SNET
				|| task.getConstraintDate() <= 0L || task.getConstraintDate() >= boundary
				|| task.getStart() != task.getConstraintDate() || task.getActualStart() != 0L
				|| task.getWbsParentTask() != null || task.isWbsParent() || task.isInSubproject()
				|| task.isExternal() || task.isManuallyScheduled() || normal.hasRealAssignments()
				|| Duration.millis(task.getLevelingDelay()) != 0L)
			return false;
		Long input = task.getOwningProject().getNativeScheduleInput();
		return input != null && input == boundary && task.getOwningProject().isForward();
	}

/**
 * Calculate the date which predecessors(successors) push this task to start by looping thru all of its predecesors(succ) and choosing the max value
 * @return max date
 */
	long calcDependencyDate() {
		long result = 0;
		Dependency dependency;
		long current;
		AssociationList list = task.getDependencyList(forward);
		for (Association association : list) {
			dependency = (Dependency) association;
			if (!dependency.isEffectiveForScheduling())
				continue;
			current = dependency.getDate(forward);
			if (result == 0)
				result = current;
			else
				result = Math.max(result,current);
		}
		setDependencyDate(result);
		return result;
	}

	
	/**
	 * During the forward pass, begin is early dates, during backward pass, it is late dates.
	 * When reverse scheduling, the backward pass is executed first, then the forward.
	 * The late schedule uses a trick: dates are returned as negative values.  This lets me to use the same min/max code.  Also
	 * the calendar code knows to reverse durations when the date is negative.
	 * @param boundary 
	 * @param honorRequiredDates
	 * @param early
	 * @return
	 */
	private static boolean hasCrossProjectLink(AssociationList links) {
		for (Object link : links)
			if (link instanceof Dependency dependency && dependency.isCrossProject())
				return true;
		return false;
	}

	private void calcStartAndFinish(CalculationContext context) {
		if (isResolvedIntervalSource(context)) {
			TaskSchedule resolved = task.getCurrentSchedule();
			// Refresh the incoming dependency cache without replacing the source's
			// resolved span. The ordinary pass still computes every outgoing date.
			getBeginDependency();
			setBegin(context.forward ? resolved.getStart() : -resolved.getFinish());
			setEnd(context.forward ? resolved.getFinish() : -resolved.getStart());
			// Only an independent, unstarted forward source may be bound by the model.
			setRemainingDependencyDate(getBegin());
			return;
		}
		if (!task.isWbsParent() && (task.isManuallyScheduled() || task.isInactiveTask())) {
			long manualStart = task.getManualStart();
			long manualFinish = task.getManualFinish();
			if (context.forward) {
				setBegin(manualStart);
				setEnd(manualFinish);
			} else {
				setBegin(-manualFinish);
				setEnd(-manualStart);
			}
			return;
		}
		long begin = getBeginDependency();
		if (context.forward && task == context.sentinel && !context.finishSources.isEmpty()) {
			// Use EARLY even on the non-assigning restoration pass. Include
			// unchanged sources when a localized edit shrinks the horizon.
			if (context.pass <= 1) {
				for (Task source : context.finishSources)
					context.ssBoundary = Math.max(context.ssBoundary, source.getEarlyFinish());
			}
			begin = Math.max(begin, context.ssBoundary);
		} else if (!context.forward && context.finishSources.contains(task)) {
			// Signed dates: the tighter of the successor LF and project LF.
			begin = begin == 0 ? context.boundary : Math.max(begin, context.boundary);
		}
		// #2454: a link from another document does not lead back to this project's start (finish)
		// sentinel, so its date alone must not place the task before this project's boundary.  A
		// later external date still wins.
		if (begin != 0 && task != context.sentinel && !task.isExternal() && !task.isInSubproject()
				&& hasCrossProjectLink(task.getDependencyList(context.forward)))
			begin = Math.max(begin, context.boundary);
		Task parent = task.getWbsParentTask();
		
		boolean useSooner = task.isMilestone();
		
		if (parent != null) {
			TaskSchedule parentSchedule = parent.getSchedule(type);
			long parentDependency = parentSchedule.getBeginDependency();
			long parentWindow = parentSchedule.getWindowBegin();
			if (parentDependency == 0 || (parentWindow != 0 && parentWindow > parentDependency))
				parentDependency = parentWindow;
			// in case where parent determines start time, make sure that this
			// task starts either at day end if milesetone, or at next working
			// day otherwise if parent is at day end
			if (parentDependency != 0 && (begin == 0 || parentDependency > begin)) {
				begin = task.getEffectiveWorkCalendar().add(parentDependency, 0, useSooner);
			}
		}
		if (task.isInSubproject())
			begin = Math.max(begin,context.forward ? task.getOwningProject().getStartConstraint() : -task.getOwningProject().getEnd());

		// Soft constraints
		long windowBegin = getWindowBegin();
		
		// Make sure the task starts after its early start window date. This
		// is a soft constraint during forward pass.
		
		// For SNET
		if (windowBegin != 0) {
			if (begin == 0)
				begin = windowBegin;
			else if (windowBegin < begin) {
				if (task.startsBeforeProject()) // case of task starting before project start but has SNET constraint
					begin = windowBegin;
			} else
				begin = windowBegin;
		}
		
		// For FNET
		long windowEnd = getWindowEnd();
		if (windowEnd != 0) {
			if (begin == 0)
				begin = Long.MIN_VALUE;
			begin = Math.max(begin, task.calcOffsetFrom(windowEnd,windowEnd,false, false, useSooner));
		}

		// Hard constraints
		if (context.honorRequiredDates) {
			// If honoring required dates, check the hard constraint that the
			// task is finished by its late finish date.
			// Note that currently late finish has priority over early start.
			long oppositeEnd = -getOppositeSchedule().getWindowBegin(); // For FNLT
			if (oppositeEnd != 0) {
				if (begin == 0)
					begin = Long.MAX_VALUE;
				begin = Math.min(begin, task.calcOffsetFrom(oppositeEnd,dependencyDate,false, false, useSooner));
			}
			// For SNLT
			long oppositeBegin = -getOppositeSchedule().getWindowEnd();
			if (oppositeBegin != 0) {
				if (begin == 0)
					begin = Long.MAX_VALUE;
				begin = Math.min(begin, oppositeBegin);
			}
		}
		
		
		if (begin == 0) {
			if (!task.isWbsParent()) // if no constraints at all
				begin = context.boundary;
		}
		if (task.isSubproject()) {// subprojects can't start before their project start
			SubProj subProj = (SubProj)task;
			if (!subProj.isValidAndOpen())
				return;
			if (task.getPredecessorList().size() == 0 && task.getConstraintDate() == 0)
				return;
			begin = Math.max(begin, context.forward ? subProj.getSubproject().getStartConstraint() : -subProj.getSubproject().getEnd());
		}
		
		long levelingDelay = task.getLevelingDelay();
		
		if (Duration.millis(levelingDelay) != 0)
			begin = task.getEffectiveWorkCalendar().add(begin,levelingDelay,useSooner);
		// A dependency with elapsed lag can yield a wall-clock date outside
		// working hours. Normalize the scheduled task boundary after applying
		// constraints and leveling, using the same calendar path as parent starts.
		if (context.forward && begin != 0 && task.getActualStart() == 0
			&& Duration.millis(task.getRawDuration()) > 0 && !Duration.isElapsed(task.getRawDuration())) {
			if (!task.getPredecessorList().isEmpty())
				begin = task.getEffectiveWorkCalendar().add(begin, 0, useSooner);
			else
				begin = normalizeIndependentProjectStart(context, begin);
		}
		
		long remainingBegin = begin;
		
		if (forward == context.forward)
			setRemainingDependencyDate(remainingBegin);  // the date which predecessors push the task to start at.  Actuals can override this
		
		if (context.forward) {
			long actualStart = task.getActualStart();
			if (actualStart != 0)
				begin = actualStart;
		}
		setBegin(begin); 		
		long end = (task).calcOffsetFrom(begin,remainingBegin,true, true, true);
		if (!context.forward && task instanceof NormalTask normal && !normal.isWbsParent()
				&& normal.hasRealAssignments() && normal.getActualStart() > 0L
				&& end < 0L && -end < normal.getActualStart()) {
			// A latest-start projection must not move work ahead of its recorded actual start.
			long actual = normal.getActualStart();
			long requiredFinish = normal.calcOffsetFrom(actual, actual, true, true, true);
			setBegin(Math.min(begin, -requiredFinish));
			end = -actual;
		}
		setEnd(end);
		
	}

	
	/**
	 * An authored deadline can permit an independent, unstarted automatic
	 * leaf to start at the first working instant after a nonworking boundary.
	 * General ASAP boundary ownership and native stored schedule dates are
	 * a separate responsibility (#4106).
	 * Do not reinterpret an explicitly fixed start, a historical date, a zero
	 * point or another task's calendar. Preserve hard authored upper limits.
	 */
	private long normalizeIndependentProjectStart(CalculationContext context, long begin) {
		if (begin != context.boundary || task == context.sentinel || !(task instanceof NormalTask normal)
				|| task.isWbsParent() || task.isSummary() || task.isManuallyScheduled() || task.isInactiveTask()
				|| task.isExternal() || task.isInSubproject() || task.isSubproject()
				|| task.getPercentComplete() != 0D)
			return begin;
		// The current task model can strip elapsed bits from its raw duration
		// during editing, while retaining the authored duration unit. Until
		// elapsed scheduling has its own complete contract (#4316), this
		// working-time policy must not reinterpret that entered unit.
		if (Duration.isElapsed(Duration.setAsTimeUnit(0L, normal.getDurationDisplayUnit()))) return begin;
		ConstraintType.Kind kind = task.getConstraintTypeKind();
		if (kind != ConstraintType.Kind.SNLT && kind != ConstraintType.Kind.FNLT)
			return begin;
		long nextWorkingStart = task.getEffectiveWorkCalendar().adjustInsideCalendar(begin, false);
		if (nextWorkingStart <= begin) return begin;
		// Legacy calendars can disagree with the duration projection. Do not
		// replace a boundary by an interval whose finish is not after its
		// start, nor move an authored upper limit to make it appear feasible.
		long nextWorkingFinish = task.calcOffsetFrom(nextWorkingStart, nextWorkingStart, true, true, true);
		if (nextWorkingFinish <= nextWorkingStart) return begin;
		if (kind == ConstraintType.Kind.SNLT && nextWorkingStart > task.getWindowLateStart()) return begin;
		if (kind == ConstraintType.Kind.FNLT && nextWorkingFinish > task.getWindowLateFinish()) return begin;
		return nextWorkingStart;
	}

	public void dump() {
		logger.fine("Task " + task + " schedule " + type + " start " + new Date(start) + " finish " + new Date(finish));
	}
	public String toString() { 
		return "Task " + task + " schedule " + type + " begin " + new Date(getBegin()) +
		" end "  +new Date(getEnd()) +
		 " start " + new Date(start) +  " finish " + new Date(finish);
		 
	
	}
	
	/** 
	 * Function used for tracing dates when debugging
	 * @param l date either postive or negative
	 * @return a date using the absolute value of the input
	 */
	public static Date d(long l) {
		return new Date(Math.abs(l));
	}

	private void resetTransientState() {
		task = null;
		type = Kind.CURRENT;
		forward = true;
		dependencyDate = Dependency.NEEDS_CALCULATION;
		remainingDependencyDate = 0;
		childBound = 0L;
	}

	private void updateForwardFromType() {
		if (type == Kind.EARLY)
			forward = true;
		else if (type == Kind.LATE)
			forward = false;
	}

	private void flipStoredBounds() {
		long originalStart = start;
		start = -finish;
		finish = -originalStart;
	}

	private void flipDependencyDates() {
		dependencyDate = -dependencyDate;
		remainingDependencyDate = -remainingDependencyDate;
		childBound = 0L;
	}

	private void assignToCurrentSchedule(TaskSchedule currentSchedule, long newBegin, long newEnd) {
		if (task instanceof NormalTask normal) normal.relocateSplitGaps(newBegin < 0 ? -newEnd : newBegin);
		if (newBegin < 0) {
			currentSchedule.setStart(-newEnd);
			currentSchedule.setFinish(-newBegin);
			// Scheduled from the finish, the date of this pass bounds where the work ends. It is not a date that a
			// predecessor pushes the remaining work of a started task to, which would split it up to its own end.
			currentSchedule.setRemainingDependencyDate(0L);
		} else {
			currentSchedule.setStart(newBegin);
			currentSchedule.setFinish(newEnd);
			currentSchedule.setRemainingDependencyDate(remainingDependencyDate);
		}
		currentSchedule.setDependencyDate(dependencyDate);
	}

	private void writeObject(ObjectOutputStream s) throws IOException {
		s.defaultWriteObject();
	}

	private void readObject(ObjectInputStream s) throws IOException, ClassNotFoundException {
		s.defaultReadObject();
		resetTransientState();
	}
/**
 * Structure used to store variables related to the pass
 */
	static class CalculationContext {
		int stateCount;
		boolean forward;
		boolean honorRequiredDates;
		Task sentinel;
		Set<Task> finishSources = Set.of();
		boolean refreshFinish;
		long ssBoundary;
		Map<Task, Dependency> sentinelDependencyIndex;
		PredecessorTaskList.TaskReference.Kind taskReferenceKind;
		long boundary;
		boolean earlyOnly;
		boolean assign;
		Kind scheduleType;
		int pass;
		boolean otherDocument;
		
		public String toString() {
			return ToStringBuilder.reflectionToString(this);
		}
	}
}

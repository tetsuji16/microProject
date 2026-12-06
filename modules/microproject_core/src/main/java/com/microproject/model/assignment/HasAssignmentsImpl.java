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
import java.io.Serializable;
import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.Collection;
import java.util.List;
import java.util.ListIterator;

import java.util.function.Predicate;

import com.microproject.algorithm.ReverseQuery;
import com.microproject.algorithm.TimeIteratorGenerator;
import com.microproject.algorithm.buffer.CalculatedValues;
import com.microproject.algorithm.buffer.IntervalCallback;
import com.microproject.algorithm.buffer.NonGroupedCalculatedValues;
import com.microproject.association.Association;
import com.microproject.association.AssociationList;
import com.microproject.datatype.DurationDefaults;
import com.microproject.field.FieldContext;
import com.microproject.options.ScheduleOption;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.schedule.criticalpath.TaskSchedule;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.schedule.SchedulingType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Task;
import com.microproject.model.time.HasStartAndEnd;
import com.microproject.model.time.MutableInterval;

/**
 * Implementation of class which contains assignments
 */
public class HasAssignmentsImpl implements HasAssignments, HasTimeDistributedData, Serializable, Cloneable{
	private static final long serialVersionUID = 7226222599710405289L;

	//private static Log log = LogFactory.getLog(HasAssignmentsImpl.class);
	transient AssociationList assignments;
	private static final double ALMOST_ZERO = 0.00001D;

	int schedulingRule = ScheduleOption.getInstance().getSchedulingRuleKind().code();
	boolean effortDriven = ScheduleOption.getInstance().isEffortDriven();

	public HasAssignmentsImpl() {
		assignments = new AssociationList();
	}

	public boolean isReadOnlyEffortDriven(FieldContext fieldContext) {
		return SchedulingType.Kind.fromCode(getSchedulingType()) == SchedulingType.Kind.FIXED_WORK;
	}

	/**
	 * Copy constructor: It does a deep copy of assignments
	 * @param from
	 */
	private HasAssignmentsImpl(HasAssignmentsImpl from) {
		this();
		copyAssignments(from.assignments, new AssignmentFactory() {
			public Assignment create(Assignment assignment) {
				return new Assignment(assignment);
			}
		});
	}
	public HasAssignmentsImpl(Collection<?> details) {
		this();
		for (Object detail : details) {
			assignments.add(new Assignment((AssignmentDetail) detail));
		}
	}

	/**
	 * @param schedule
	 * @return
	 */
//	public HasAssignments cloneWithSchedule(TaskSchedule currentSchedule) {
//		return cloneWithSchedule(currentSchedule,null);
//	}
//	public HasAssignments cloneWithSchedule(TaskSchedule currentSchedule,Collection details) {
//		HasAssignmentsImpl newOne;
//		if (details==null) newOne= new HasAssignmentsImpl(this);
//		else newOne= new HasAssignmentsImpl(details);
//		newOne.setScheduleForAssignments(currentSchedule);
//		return newOne;
//	}
	public HasAssignments cloneWithSchedule(TaskSchedule currentSchedule) {
		HasAssignmentsImpl newOne= new HasAssignmentsImpl(this);
		newOne.setScheduleForAssignments(currentSchedule);
		return newOne;
	}

	/** Copies a detached task snapshot while preserving legitimate same-resource baseline contributions. */
	public HasAssignments cloneSnapshotWithSchedule(TaskSchedule currentSchedule) {
		HasAssignmentsImpl copy = (HasAssignmentsImpl) clone();
		copy.assignments = new AssociationList();
		for (Association association : assignments) {
			Assignment assignment = (Assignment) ((Assignment) association).clone();
			copy.assignments.add(copy.assignments.size(), assignment);
		}
		copy.setScheduleForAssignments(currentSchedule);
		return copy;
	}

	private void setScheduleForAssignments(TaskSchedule currentSchedule) {
		for (Association association : assignments) {
			Assignment assignment = (Assignment) association;
			assignment.setTaskSchedule(currentSchedule);
			if (!assignment.isBaselineAssignment())
				assignment.convertToBaselineAssignment(false);
		}
	}

	// Very deep copy of assignments, including task rebinding.
	public HasAssignments deepCloneWithTask(Task task) {
		return (HasAssignmentsImpl) cloneWithTask(task);
	}

	/** Rebinds a detached task snapshot without collapsing same-resource baseline contributions. */
	public HasAssignments deepCloneSnapshotWithTask(Task task) {
		HasAssignmentsImpl copy = (HasAssignmentsImpl) clone();
		copy.assignments = new AssociationList();
		for (Association association : assignments) {
			Assignment assignment = (Assignment) ((Assignment) association).cloneWithTask(task);
			copy.assignments.add(copy.assignments.size(), assignment);
		}
		return copy;
	}
	public Object clone(){
		try {
			return super.clone();
		} catch (CloneNotSupportedException e) {
			throw new InternalError();
		}
	}
	public Object cloneWithTask(Task task){
			HasAssignmentsImpl clone=(HasAssignmentsImpl)clone();
			clone.assignments=new AssociationList();

			clone.copyAssignments(assignments, new AssignmentFactory() {
				public Assignment create(Assignment assignment) {
					return (Assignment) assignment.cloneWithTask(task);
				}
			});
			return clone;
	}
	public Object cloneWithResource(Resource resource){
		HasAssignmentsImpl clone=(HasAssignmentsImpl)clone();
		clone.assignments=new AssociationList();
		clone.copyAssignments(assignments, new AssignmentFactory() {
			public Assignment create(Assignment assignment) {
				return (Assignment) assignment.cloneWithResource(resource);
			}
		});
		return clone;
}


	public AssociationList getAssignments() {
		return assignments;
	}

	public void addAssignment(Assignment assignment) {
		assignments.add(assignment);
	}

	public void removeAssignment(Assignment assignment) {
		assignments.remove(assignment);
	}

	/**
	 * Finds an assignment given a resource
	 */
	public Assignment findAssignment(Resource resource) {
		return findAssignment(new AssignmentMatcher() {
			public boolean matches(Assignment assignment) {
				return assignment.getResource() == resource;
			}
		});
	}

	/**
	 * Finds an assignment given a task
	 */
	public Assignment findAssignment(Task task) {
		return findAssignment(new AssignmentMatcher() {
			public boolean matches(Assignment assignment) {
				return assignment.getTask() == task;
			}
		});
	}



	public int getSchedulingType() {
		return schedulingRule;
	}

	public void setSchedulingType(int schedulingType) {
		this.schedulingRule = schedulingType;
	}

	public boolean isEffortDriven() {
		return effortDriven;
	}

	public void setEffortDriven(boolean effortDriven) {
		this.effortDriven = effortDriven;
	}

	public void buildReverseQuery(ReverseQuery reverseQuery) {
		for (Association association : assignments) {
			Assignment assignment = (Assignment) association;
			if (assignment.isDefault() && !reverseQuery.isAllowDefaultAssignments())
				continue;
			assignment.buildReverseQuery(reverseQuery);
		}
	}

	public void updateAssignment(Assignment modified) {
		ListIterator<Association> i = assignments.listIterator();
		while (i.hasNext()) {
			Association association = i.next();
			if (!(association instanceof Assignment current))
				continue;
			if (current.getTask() == modified.getTask() && current.getResource() == modified.getResource()) {
				i.set(modified); // replace current with new one
				break;
			}
		}
	}

	public static Consumer<Object> forAllAssignments(Consumer<Object> visitor, Predicate<Object> filter) {
		return value -> ((HasAssignments) value).getAssignments().stream()
			.filter(filter).forEach(visitor);
	}
	public static Consumer<Object> forAllAssignments(Consumer<Object> visitor) {
		return value -> ((HasAssignments) value).getAssignments().forEach(visitor);
	}


	public void forEachInterval(Consumer<Object> visitor, Object type, WorkCalendar workCalendar) {
		IntervalVisitorCallback callback = new IntervalVisitorCallback();
		callback.initialize(workCalendar, visitor, true);
		collectIntervals(type, workCalendar, callback);
	}
	public void forEachWorkingInterval(final Consumer<Object> visitor, boolean mergeWorking, WorkCalendar workCalendar) {
		IntervalVisitorCallback callback = new IntervalVisitorCallback();
		callback.initialize(workCalendar,visitor,true);
		collectIntervals(ACTUAL_WORK, workCalendar, callback);
/* if the splitting should be at latest bar use this code
		barCallback.finish();
		barCallback.initialize(workCalendar,visitor,false);
*/
		callback.initialize(workCalendar,visitor,true);
		collectIntervals(REMAINING_WORK, workCalendar, callback);
	}

	private void collectIntervals(Object type, WorkCalendar workCalendar, IntervalVisitorCallback callback) {
		DurationDefaults defaults = assignments.isEmpty() ? DurationDefaults.PRODUCT_DEFAULTS
			: ((Assignment) assignments.get(0)).getProject().getDurationDefaults();
		NonGroupedCalculatedValues calculatedValues = new NonGroupedCalculatedValues(1.0D, false, 0, defaults);
		for (Association association : assignments) {
			Assignment assignment = (Assignment) association;
			callback.setWorkCalendar(assignment.getEffectiveWorkCalendar());
			assignment.calcDataBetween(type, null, calculatedValues);
		}
		calculatedValues.makeContiguousNonZero(callback, workCalendar);
	}

	private static class IntervalVisitorCallback implements IntervalCallback {
		long barStart = 0;
		WorkCalendar workCalendar;
		MutableInterval interval = new MutableInterval(0,0);
		Consumer<Object> visitor;
		long previousEnd = 0;
		private void executeVisitor(long start, long end) {
			start = Math.max(start,previousEnd); // prevent overlap in case of multiple assignments that do not have same advancement
			if (start > end)
				return;

			interval.setStart(start);
			interval.setEnd(end);

			previousEnd = end;
			visitor.accept(interval);
			barStart = 0;
		}
		public void setWorkCalendar(WorkCalendar workCalendar) {
			this.workCalendar = workCalendar;

		}
		public void add(int index, long start, long end, double value) {
			if (value <= ALMOST_ZERO) { // because of rounding errors, treat 0 as something very small
				if (workCalendar.compare(end,start,false) == 0)
					return;
				if (barStart > 0) {
					start = workCalendar.adjustInsideCalendar(start,true);
					executeVisitor(barStart,start);
				}
			} else {
				if (barStart == 0) {
//hk					barStart = start;
					barStart = workCalendar.adjustInsideCalendar(start,false);
				}
				if (index == 0) {// last bar, must draw
					end = workCalendar.adjustInsideCalendar(end,true);
					executeVisitor(barStart,end);
				}
			}
		}

		private void initialize(WorkCalendar workCalendar, Consumer<Object> visitor, boolean firstTime) {
			if (firstTime)
				previousEnd = 0;
			barStart = 0;
			this.workCalendar = workCalendar;
			this.visitor = visitor;
		}
	}

	public double acwp(long start, long end) {
		return TimeDistributedDataConsolidator.acwp(start,end,rollupChildren());
	}

	public double bac(long start, long end) {
		return TimeDistributedDataConsolidator.bac(start,end,rollupChildren());
	}

	public double bcwp(long start, long end) {
		return TimeDistributedDataConsolidator.bcwp(start,end,rollupChildren());
	}

	public double bcws(long start, long end) {
		return TimeDistributedDataConsolidator.bcws(start,end,rollupChildren());
	}


	public double cost(long start, long end) {
		return TimeDistributedDataConsolidator.cost(start,end,rollupChildren());
	}

	public double baselineCost(long start, long end) {
		return TimeDistributedDataConsolidator.baselineCost(start,end,rollupChildren());
	}

	public long baselineWork(long start, long end) {
		return TimeDistributedDataConsolidator.baselineWork(start,end,rollupChildren(),true);
	}


	public double actualCost(long start, long end) {
		return TimeDistributedDataConsolidator.actualCost(start,end,rollupChildren());
	}

	public long work(long start, long end) {
		return TimeDistributedDataConsolidator.work(start,end,rollupChildren(),true);
	}

	public long actualWork(long start, long end) {
		return TimeDistributedDataConsolidator.actualWork(start,end,rollupChildren(),true);
	}

	public long remainingWork(long start, long end) {
		return TimeDistributedDataConsolidator.remainingWork(start,end,rollupChildren(),true);
	}

	public void calcDataBetween(Object type, TimeIteratorGenerator generator, CalculatedValues values) {
		for (Association association : getAssignments()) {
			((Assignment) association).calcDataBetween(type,generator,values);
		}
	}

	public static List<Object> extractOppositeList(List<?> list, boolean leftObject) {
		ArrayList<Assignment> assignments = new ArrayList<>(list.size());
		for (Object object : list) { // go thru tasks or resources
			if (! (object instanceof HasAssignments))
				continue;
			HasAssignments hasAssignments = (HasAssignments)object;
			for (Association association : hasAssignments.getAssignments()) {
				if (association instanceof Assignment)
					assignments.add((Assignment) association);
			}
		}
		return AssociationList.extractDistinct(assignments,leftObject);
    }

	public Collection childrenToRollup() {
		return assignments;
	}

	private Collection rollupChildren() {
		return childrenToRollup();
	}



	/**
	 *
	 */
	private class AssignmentDurationSummer implements Consumer<Object> {
		private long sum;
		private WorkCalendar workCalendar;
		AssignmentDurationSummer(WorkCalendar workCalendar) {
			this.workCalendar =workCalendar;
			sum = 0;
		}
		public void accept(Object arg0) {
			HasStartAndEnd interval = (HasStartAndEnd)arg0;
			sum += workCalendar.compare(interval.getEnd(), interval.getStart(),false);
		}
		public long getSum() {
			return sum;
		}
	}

	/**
	 * Compute the sum of active assignment durations.  If there are multiple assignments, then
	 * the calendar time of the union of active periods is used, otherwise, if just one assignment
	 * (which could be the default assignment), use the assignment duration
	 * @param workCalendar
	 * @return
	 */
	public long calcActiveAssignmentDuration(WorkCalendar workCalendar) {
		AssociationList assignments =getAssignments();
		// Most of the time there is just one assignment. If that's the case, use the assignment duration
		if (assignments.size() == 1)
			return ((Assignment)assignments.getFirst()).getDurationMillis();
		AssignmentDurationSummer summer = new AssignmentDurationSummer(workCalendar);
		forEachWorkingInterval(summer,false,workCalendar);
		return summer.getSum();

	}


	private void writeObject(ObjectOutputStream s) throws IOException {
	    s.defaultWriteObject();
	}
	private void readObject(ObjectInputStream s) throws IOException, ClassNotFoundException  {
	    s.defaultReadObject();
	    assignments = new AssociationList();
	}

	public double fixedCost(long start, long end) {
		return 0;
	}
	public double actualFixedCost(long start, long end) {
		return 0;
	}

	public boolean isLabor() {
		return false;
	}

	public boolean hasLaborAssignment() {
		for (Association association : assignments) {
			if (((Assignment) association).isLabor())
				return true;
		}
		return false;
	}

	public void invalidateAssignmentCalendars() {
		for (Association association : assignments) {
			((Assignment) association).invalidateAssignmentCalendar();
		}
	}

	public boolean hasActiveAssignment(long start, long end) {
		for (Association association : assignments) {
			Assignment assignment = (Assignment) association;
			if (assignment.isActiveBetween(start, end))
				return true;
		}
		return false;
	}

	public long getEarliestAssignmentStart() {
		long result = Long.MAX_VALUE;
		for (Association association : assignments) {
			result = Math.min(result, ((Assignment) association).getStart());
		}
		return result;
	}

	private Assignment findAssignment(AssignmentMatcher matcher) {
		for (Association association : assignments) {
			Assignment assignment = (Assignment) association;
			if (matcher.matches(assignment))
				return assignment;
		}
		return null;
	}

	private void copyAssignments(Collection<?> sourceAssignments, AssignmentFactory factory) {
		for (Object sourceAssignment : sourceAssignments) {
			assignments.add(factory.create((Assignment) sourceAssignment));
		}
	}

	private interface AssignmentMatcher {
		boolean matches(Assignment assignment);
	}

	private interface AssignmentFactory {
		Assignment create(Assignment assignment);
	}

}

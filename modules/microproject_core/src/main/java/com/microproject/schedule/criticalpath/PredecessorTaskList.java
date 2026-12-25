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

import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.microproject.model.task.SubProj;
import com.microproject.model.task.Task;
import com.microproject.association.Association;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyGraph;
import com.microproject.configuration.CircularDependencyException;

/**
* This class implements a task list in predecessor/parent order.  That is, the successors of any given
* task are guaranteed to be after that task in the list. Also wbs children are after their parents.
*  This ordering is needed for the critical path algorithm.
*/
public class PredecessorTaskList {
	private static final Logger logger = Logger.getLogger(PredecessorTaskList.class.getName());
	private LinkedList<TaskReference> list = new LinkedList<>();
	private final AtomicInteger calculationStateCount = new AtomicInteger(0);
	private boolean markerStatus;
	private int numberOfReverseScheduledTasks = 0;
	public static final int CALCULATION_STATUS_STEP = 3;
	private SchedulingAlgorithm schedulingAlgorithm;
	PredecessorTaskList(SchedulingAlgorithm schedulingAlgorithm) {
		this.schedulingAlgorithm = schedulingAlgorithm;
	}
	void removeTask(Task task) {
		if (task.isReverseScheduled())
			numberOfReverseScheduledTasks--;

		Iterator<TaskReference> i = list.iterator();
		TaskReference current;
		// the item may be in the list once or twice.  It may be that it is in twice, but the
		// task is no longer a parent
		while (i.hasNext()) {
			current = i.next();
			if (current.task == task) {
				i.remove();
			}
		}
	}
	ListIterator<TaskReference> reverseIterator() {
		return list.listIterator(list.size());
	}

/**
 * Helper to arrange one task
 * @param task
 */	
	private void arrangeSingleTask(final Task task) {
		task.arrangeTask(list,markerStatus,0);
    	if (task.isReverseScheduled())
			numberOfReverseScheduledTasks++;
	}
	
/**
 * Add a subproject. It will convert the existing task into a parent and add all children
 * @param subproject
 */	
	public void addSubproject(final Task subproject) {
		// remove sentinels 
		TaskReference startSentinel = list.removeFirst();
		TaskReference endSentinel = list.removeLast();

		// mark tasks to be added as not yet treated
		boolean m = !getMarkerStatus();
		subproject.setMarkerStatus(m);
		subproject.markTaskAsNeedingRecalculation();
		for (Task task : ((SubProj)subproject).getSubproject().getTaskList()) {
			task.setMarkerStatus(m);
			task.markTaskAsNeedingRecalculation();

		}
		
		removeTask(subproject); // remove existing one
		arrangeSingleTask(subproject); // add it back - it will become a parent
		// add child tasks
		for (Task task : ((SubProj)subproject).getSubproject().getTaskList())
			arrangeSingleTask(task);
		list = repairOrder(list);
		
		// put back sentinels
		list.addFirst(startSentinel);
		list.addLast(endSentinel);
	}
    /**
     * Insert a task into the list.  Go thru and insert it after its parent
     * The task being inserted is a new task and as such has no preds/succs. Just insert it after its parent
     *  * @param hasDependencies
     */
    void arrangeTask(Task task) {
        if (task.isReverseScheduled())
			numberOfReverseScheduledTasks++;
    	task.setMarkerStatus(markerStatus);
        TaskReference previousTaskReference;
    	Task previousTask;
        // go thru in reverse order inserting after first predecessor or parent encountered
        ListIterator<TaskReference> i = list.listIterator();
        TaskReference taskReference = new TaskReference(task);
        while (i.hasNext()) {
        	previousTaskReference = i.next();
        	previousTask = previousTaskReference.getTask();
            if (task.getWbsParentTask() == previousTask) {
            	i.add(taskReference);
                return;
            }
        }
        i.previous(); // add before end sentinel
        i.add(taskReference);
    }    
	/**
	 * Return a list iterator - delegates to internal list
	 * @return list iterator
	 */
	ListIterator<TaskReference> listIterator() {
		return list.listIterator();
	}
	
	LinkedList<TaskReference> getList(){
		return list;
	}
	
	public void dump() {
		for (TaskReference taskReference : list) {
			logger.log(Level.FINE, "{0}", taskReference);
		}
	}
	
	int getFreshCalculationStateCount() {
		int current, next;
		do {
			current = calculationStateCount.get();
			// round up to next multiple of CALCULATION_STATUS_STEP (3)
			int remainder = current % CALCULATION_STATUS_STEP;
			next = (remainder == 0) ? current : current + (CALCULATION_STATUS_STEP - remainder);
		} while (!calculationStateCount.compareAndSet(current, next));
		return next;
	}
	int getNextCalculationStateCount() {
		return calculationStateCount.incrementAndGet();
	}
	int getCalculationStateCount() {
		return calculationStateCount.get();
	}

	boolean addAll(Collection<? extends Task> tasks) {
		list.clear();
		toggleMarkerStatus();
		for (Task task : tasks)
			task.setMarkerStatus(!markerStatus);
		List<Task> orderedTasks;
		try {
			orderedTasks = DependencyGraph.topologicalOrder(tasks);
		} catch (CircularDependencyException cycle) {
			// Existing projects can carry unresolved cross-project links that are
			// intentionally repaired or disabled later. Keep their legacy ordering
			// until resolution rather than rejecting the project during initialization.
			logger.log(Level.WARNING, "Using persisted task order for a cyclic dependency graph", cycle);
			orderedTasks = new LinkedList<>(tasks);
		}
		for (Task task : orderedTasks) {
			task.arrangeTask(list,markerStatus,0);
	    	if (task.isReverseScheduled())
				numberOfReverseScheduledTasks++;
		}
		list = repairOrder(list);
		return true;
	}
	
	Runnable captureOrderRollback() {
		var order = new LinkedList<>(list);
		boolean marker = markerStatus;
		int count = calculationStateCount.get(), reverse = numberOfReverseScheduledTasks;
		return () -> {
			list = new LinkedList<>(order);
			markerStatus = marker;
			numberOfReverseScheduledTasks = reverse;
			calculationStateCount.set(count);
		};
	}

	void rearrangeAll() {
		LinkedList<TaskReference> oldList = list;
		// store off sentinels to put them back later
		TaskReference startSentinel = list.removeFirst();
		TaskReference endSentinel = list.removeLast();
		list = new LinkedList<>();
			
		toggleMarkerStatus();
		// The marker is stored on the task. A linked document's list may have set it
		// to the same value, which would drop this document's own task (#2443).
		for (TaskReference taskReference : oldList)
			taskReference.getTask().setMarkerStatus(!markerStatus);
		for (TaskReference taskReference : oldList) {
			Task task = taskReference.getTask();
			arrangeSingleTask(task);
		}
		list = repairOrder(list);
		list.addFirst(startSentinel);
		list.addLast(endSentinel);
 	}
	
	/**
	 * Returns the references in an order where every predecessor's finish comes before its
	 * successor's start and every summary's begin and end enclose its children (#2437).
	 * The recursive arrangement can place a successor too early when a link chain leaves a
	 * summary and comes back into it. Keeps the given order wherever it is already valid,
	 * and keeps it unchanged when the links form a cycle.
	 */
	static LinkedList<TaskReference> repairOrder(LinkedList<TaskReference> arranged) {
		int size = arranged.size();
		if (size < 2)
			return arranged;
		Map<Task, Positions> positions = new IdentityHashMap<>();
		List<TaskReference> references = new ArrayList<>(size);
		for (TaskReference reference : arranged) {
			Positions task = positions.computeIfAbsent(reference.getTask(), ignored -> new Positions());
			int next = references.size();
			switch (reference.getKind()) {
				case PARENT_BEGIN -> {
					if (task.begin >= 0)
						continue;
					task.begin = next;
				}
				case PARENT_END -> {
					if (task.end >= 0)
						continue;
					task.end = next;
				}
				case CHILD -> {
					if (task.child >= 0)
						continue;
					task.child = next;
				}
			}
			references.add(reference);
		}
		// The stable repair always emits this exact order if every constraint points
		// forward. Avoid building the graph and queue for that common case.
		if (visitOrderConstraints(references, positions, (from, to) -> from < to))
			return references.size() == size ? arranged : new LinkedList<>(references);

		int uniqueSize = references.size();
		List<List<Integer>> successors = new ArrayList<>(uniqueSize);
		for (int i = 0; i < uniqueSize; i++)
			successors.add(new ArrayList<>(2));
		int[] incoming = new int[uniqueSize];
		visitOrderConstraints(references, positions, (from, to) -> {
			successors.get(from).add(to);
			incoming[to]++;
			return true;
		});

		PriorityQueue<Integer> ready = new PriorityQueue<>();
		for (int i = 0; i < uniqueSize; i++)
			if (incoming[i] == 0)
				ready.add(i);
		LinkedList<TaskReference> ordered = new LinkedList<>();
		while (!ready.isEmpty()) {
			int next = ready.poll();
			ordered.add(references.get(next));
			for (int successor : successors.get(next))
				if (--incoming[successor] == 0)
					ready.add(successor);
		}
		return ordered.size() == uniqueSize ? ordered : arranged;
	}

	private static boolean visitOrderConstraints(List<TaskReference> references, Map<Task, Positions> positions,
			OrderConstraintVisitor visitor) {
		for (TaskReference reference : references) {
			if (reference.getKind() == TaskReference.Kind.PARENT_END)
				continue;
			Task task = reference.getTask();
			Positions own = positions.get(task);
			int start = own.start();
			Positions parent = positions.get(task.getWbsParentTask());
			if (parent != null && parent.begin >= 0 && parent.end >= 0
					&& (!visitConstraint(parent.begin, start, visitor)
						|| !visitConstraint(own.finish(), parent.end, visitor)))
				return false;
			if (reference.getKind() == TaskReference.Kind.PARENT_BEGIN
					&& !visitConstraint(own.begin, own.end, visitor))
				return false;
			for (Association association : task.getPredecessorList()) {
				if (!(association instanceof Dependency dependency) || dependency.isDisabled()
						|| !(dependency.getPredecessor() instanceof Task predecessor))
					continue;
				Positions predecessorPositions = positions.get(predecessor);
				if (predecessorPositions != null
						&& !visitConstraint(predecessorPositions.finish(), start, visitor))
					return false;
			}
		}
		return true;
	}

	private static boolean visitConstraint(int from, int to, OrderConstraintVisitor visitor) {
		return from < 0 || to < 0 || from == to || visitor.test(from, to);
	}

	@FunctionalInterface
	private interface OrderConstraintVisitor {
		boolean test(int from, int to);
	}

	private static final class Positions {
		private int begin = -1;
		private int end = -1;
		private int child = -1;

		private int start() {
			return begin >= 0 ? begin : child;
		}

		private int finish() {
			return end >= 0 ? end : child;
		}
	}

	boolean hasReverseScheduledTasks() {
		return (numberOfReverseScheduledTasks > 0);
	}
	public static final class TaskReference implements Comparable<Object> {
		public enum Kind {
			PARENT_BEGIN(-1),
			CHILD(0),
			PARENT_END(1);

			private final int code;

			Kind(int code) {
				this.code = code;
			}

			public int code() {
				return code;
			}

			public Kind opposite() {
				return switch (this) {
					case PARENT_BEGIN -> PARENT_END;
					case CHILD -> CHILD;
					case PARENT_END -> PARENT_BEGIN;
				};
			}

			public static Kind fromCode(int code) {
				for (Kind kind : values()) {
					if (kind.code == code) {
						return kind;
					}
				}
				throw new IllegalArgumentException("Unknown task reference kind code: " + code);
			}
		}

		@Deprecated static final int PARENT_BEGIN = Kind.PARENT_BEGIN.code();
		@Deprecated static final int CHILD = Kind.CHILD.code();
		@Deprecated static final int PARENT_END = Kind.PARENT_END.code();
		
		public TaskReference(Task task) {
			this.task = task;
		}
		Task task;
		Kind kind = Kind.CHILD;
		TaskReference opposite = null;
		long calculationStateCount = 0;
		public Task getTask() {
			return task;
		}
		@Override
		public int compareTo(Object arg0) {
			if (arg0 instanceof Task task)
				return getTask() == task ? 0 : -1;
			return (arg0 == this ? 0 : -1);
		}
		
		public void setParentBegin() {
			kind = Kind.PARENT_BEGIN;
		}
		public void setParentEnd() {
			kind = Kind.PARENT_END;
		}
		public String toString() {
			String result = task.toString();
			if (kind == Kind.PARENT_BEGIN)
				result += " begin";
			else if (kind == Kind.PARENT_END)
				result += " end";
			return result;
		}
		
		/**
		 * @return Returns the type.
		 * @deprecated use {@link #getKind()} for typed access.
		 */
		@Deprecated
		public int getType() {
			return kind.code();
		}

		public Kind getKind() {
			return kind;
		}
	}
	/**
	 * Refresh the Reverse schedule count - called in response to change in constraint type field
	 */
	void recalculateReverseScheduledCount() {
		numberOfReverseScheduledTasks = 0;
		
		for (TaskReference taskReference : list) {
			Task task = taskReference.getTask();
	    	if (task.isReverseScheduled())
				numberOfReverseScheduledTasks++;
		}
	}
	
	
	/**
	 * @return Returns the markerStatus.
	 */
	public final boolean getMarkerStatus() {
		return markerStatus;
	}
	
	final boolean toggleMarkerStatus() {
		markerStatus = !markerStatus;
		return markerStatus;
	}
	
	// for debugging - finds position(s) in pred list of a task
	public int[] findTaskPosition(Task t) {
		int[] result;
		if (t.isWbsParent())
			result = new int[2];
		else
			result = new int[1];
			
		int resultIndex = 0;
		int pos = 0;
		for (TaskReference taskReference : list) {
			Task task = taskReference.getTask();
			if (task == t) {
				result[resultIndex++]  = pos;
				if (resultIndex == result.length)
					break;
			}
			pos++;
		}
		return result;
	}
}

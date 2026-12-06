/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.testsupport;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import com.microproject.datatype.Duration;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;

/**
 * Checks that a loaded project is internally consistent, the way a project built in memory is.
 * A reader writes through different setters than the editing code does, so a loaded task can end up
 * with a duration its default assignment does not match (issue #2096). Call this after every load.
 */
public final class ProjectInvariants {
	private ProjectInvariants() {
	}

	/** Asserts the invariants below for every task of the project. */
	public static void assertConsistent(Project project) {
		List<Task> tasks = new ArrayList<>();
		for (Iterator<?> it = project.getTaskOutlineIterator(); it.hasNext();) {
			tasks.add((Task) it.next());
		}
		for (Task task : tasks) {
			assertUnassignedAssignmentMatchesDuration(task);
			assertSummarySpansChildren(task);
		}
	}

	/** An unassigned task's default assignment is as long as the task. */
	private static void assertUnassignedAssignmentMatchesDuration(Task task) {
		if (!(task instanceof NormalTask normal) || !normal.isNormal() || normal.isWbsParent()
				|| normal.hasRealAssignments() || normal.getAssignments().isEmpty()) {
			return;
		}
		Assignment assignment = (Assignment) normal.getAssignments().iterator().next();
		assertEquals(Duration.millis(normal.getDuration()), Duration.millis(assignment.getDuration()),
			task.getName() + ": default assignment duration must match the task duration");
	}

	/** A summary starts with its earliest child and finishes with its latest one. */
	private static void assertSummarySpansChildren(Task task) {
		if (!task.isWbsParent() || task.isManuallyScheduled() || ((NormalTask) task).hasRealAssignments()) {
			return;
		}
		long start = Long.MAX_VALUE;
		long end = Long.MIN_VALUE;
		for (Node node : task.getWbsChildrenNodes()) {
			Task child = (Task) node.getImpl();
			start = Math.min(start, child.getStart());
			end = Math.max(end, child.getEnd());
		}
		if (start == Long.MAX_VALUE) {
			return;
		}
		assertEquals(start, task.getStart(), task.getName() + ": summary start must equal its earliest child start");
		assertEquals(end, task.getEnd(), task.getName() + ": summary finish must equal its latest child finish");
	}
}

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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.node.Node;
import com.microproject.undo.DataFactoryUndoController;

/** #2457: a predecessor added to a started task moves its remaining work, and the task covers its assignment. */
class StartedTaskNewPredecessorTest {
	private static final long HOUR = 3_600_000L;
	private static final long START = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();

	@ParameterizedTest
	@CsvSource({ "0.5, true", "0, true", "0.5, false" })
	void taskAndSummaryCoverTheAssignmentAfterAPredecessorIsAdded(double progress, boolean link) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("started", undo), undo);
		project.initialize(false, false);
		project.setStart(START);
		project.setStartConstraint(START);
		NormalTask predecessor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		predecessor.setName("Predecessor");
		predecessor.setDuration(4 * 8 * HOUR);
		Node parentNode = project.createLocalTaskNode(null);
		NormalTask parent = (NormalTask) parentNode.getImpl();
		parent.setName("Parent");
		NormalTask child = (NormalTask) project.createLocalTaskNode(parentNode).getImpl();
		child.setName("Child");
		var worker = project.getResourcePool().newResourceInstance();
		worker.setName("Worker");
		AssignmentService.getInstance().newAssignment(child, worker, 1D, 0L, this);
		child.setDuration(8 * HOUR);
		project.recalculate();
		if (progress > 0D) {
			child.setPercentComplete(progress);
			project.recalculate();
		}
		Assignment assignment = (Assignment) child.getRealAssignments().getFirst();
		long actualWork = assignment.getActualWork(null);
		long actualStart = child.getActualStart();
		if (link)
			DependencyService.getInstance().newDependency(predecessor, child, DependencyType.FS, 0L, this);
		project.recalculate();
		List<Long> first = dates(parent, child, assignment);
		assertEquals(actualWork, assignment.getActualWork(null), "recorded actual work stays");
		assertEquals(actualStart, child.getActualStart(), "recorded actual start stays");
		if (link)
			assertTrue(assignment.getEnd() > predecessor.getEnd(), "the remaining work follows the predecessor");
		if (link && progress == 0.5D)
			// 4 h done on 6/3 08:00-12:00; the predecessor ends 6/6 17:00; the other 4 h run 6/7 08:00-12:00.
			assertEquals(0L, child.getEffectiveWorkCalendar().compare(Instant.parse("2030-06-07T12:00:00Z").toEpochMilli(),
				assignment.getEnd(), false), "no working time between 6/7 12:00 and " + describe(first));
		assertEquals(assignment.getEnd(), child.getEnd(), "the task finishes with its assignment: " + describe(first));
		assertEquals(child.getEnd(), parent.getEnd(), "the summary covers its child: " + describe(first));
		project.recalculate();
		assertEquals(first, dates(parent, child, assignment), "a second recalculation changes nothing");
	}

	private static List<Long> dates(NormalTask parent, NormalTask child, Assignment assignment) {
		List<Long> dates = new ArrayList<>();
		for (long value : new long[] { parent.getStart(), parent.getEnd(), child.getStart(), child.getEnd(),
				assignment.getStart(), assignment.getEnd() })
			dates.add(value);
		return dates;
	}

	private static String describe(List<Long> dates) {
		List<String> text = new ArrayList<>();
		for (long value : dates)
			text.add(Instant.ofEpochMilli(value).toString());
		return text.toString();
	}
}

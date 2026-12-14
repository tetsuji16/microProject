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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.undo.DataFactoryUndoController;

/** #2443: a link from another open document reads that document's dates and never rewrites them. */
class CrossDocumentPredecessorScheduleTest {
	private static final long A_START = Instant.parse("2030-07-01T08:00:00Z").toEpochMilli();
	private static final long B_START = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();

	@Test
	void predecessorInAnotherDocumentKeepsItsDatesAndTheSuccessorFollowsThem() throws Exception {
		long day = CalendarOption.getInstance().getMillisPerDay();
		Project a = project("A", A_START);
		Project b = project("B", B_START);
		NormalTask predecessor = task(a, "A predecessor", 3 * day);
		NormalTask unlinked = task(b, "B unlinked", day);
		NormalTask successor = task(b, "B successor", day);
		a.recalculate();
		b.recalculate();
		List<Long> before = dates(predecessor);
		assertEquals(A_START, predecessor.getStart());
		assertEquals(Instant.parse("2030-07-03T17:00:00Z").toEpochMilli(), predecessor.getEnd());
		long revision = a.getMutationState().revision();
		a.getUndoController().discardAllEdits();

		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.Kind.FS, 0L, this, b);
		b.recalculate();
		assertEquals(before, dates(predecessor), "the owning document's dates stay");
		assertEquals(Instant.parse("2030-07-04T08:00:00Z").toEpochMilli(), successor.getStart(),
			"the successor starts after the predecessor's own finish");

		unlinked.setDuration(2 * day);
		b.recalculate();
		b.recalculate();
		assertEquals(before, dates(predecessor), "editing an unlinked row of B leaves A alone");
		assertEquals(Instant.parse("2030-07-04T08:00:00Z").toEpochMilli(), successor.getStart());
		assertFalse(a.getUndoController().canUndo(), "no history in A for B's edits");
		assertEquals(revision + 1, a.getMutationState().revision(), "only the link itself is published to A");

		b.getUndoController().undo();
		b.recalculate();
		assertEquals(before, dates(predecessor));
		b.getUndoController().redo();
		b.recalculate();
		assertEquals(before, dates(predecessor));
	}

	@Test
	void successorInAnotherDocumentIsNotPulledByThePredecessorDocument() throws Exception {
		long day = CalendarOption.getInstance().getMillisPerDay();
		Project a = project("A", A_START);
		Project b = project("B", B_START);
		NormalTask predecessor = task(b, "B predecessor", day);
		NormalTask successor = task(a, "A successor", 3 * day);
		a.recalculate();
		b.recalculate();
		List<Long> predecessorDates = dates(predecessor);
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.Kind.FS, 0L, this, a);
		a.recalculate();
		List<Long> linked = dates(successor);
		assertEquals(predecessorDates, dates(predecessor), "linking from A leaves B's dates alone");

		b.recalculate();
		b.recalculate();
		assertEquals(linked, dates(successor), "recalculating the predecessor's document leaves A alone");
		a.recalculate();
		assertEquals(predecessorDates, dates(predecessor), "recalculating A leaves B alone");
	}

	private static Project project(String name, long start) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.initialize(false, false);
		project.setName(name);
		project.setStart(start);
		project.setStartConstraint(start);
		return project;
	}

	private static NormalTask task(Project project, String name, long duration) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		task.setDuration(duration);
		return task;
	}

	private static List<Long> dates(NormalTask task) {
		return List.of(task.getStart(), task.getEnd(), task.getEarlyStart(), task.getEarlyFinish(),
			task.getLateStart(), task.getLateFinish());
	}
}

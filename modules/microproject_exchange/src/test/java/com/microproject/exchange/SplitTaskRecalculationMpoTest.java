/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.TaskSplitInterval;
import com.microproject.options.CalendarOption;
import com.microproject.schedule.ScheduleService;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

class SplitTaskRecalculationMpoTest {
	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void predecessorPushedSplitKeepsDatesWorkAndProvenanceAfterMpoReopen() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("split-round-trip", undo), undo);
		project.initialize(false, false);
		opened.open(project);
		long start = Instant.parse("2026-12-08T08:00:00Z").toEpochMilli();
		project.setStart(start);
		project.setStartConstraint(start);
		long day = CalendarOption.getInstance().getMillisPerDay();
		NormalTask predecessor = addTask(project, "Predecessor", 2 * day);
		NormalTask split = addTask(project, "Split successor", 6 * day);
		project.recalculate();
		assertFalse(split.hasRealAssignments(), "fixture must exercise the task-owned split path");
		WorkCalendar calendar = split.getEffectiveWorkCalendar();
		long firstFrom = calendar.add(split.getStart(), day, false);
		long firstTo = calendar.add(firstFrom, day, false);
		ScheduleService.getInstance().split(this, split, firstFrom, firstTo, undo.getEditSupport());
		long secondFrom = calendar.add(firstTo, day, false);
		long secondTo = calendar.add(secondFrom, day, false);
		ScheduleService.getInstance().split(this, split, secondFrom, secondTo, undo.getEditSupport());
		List<Segment> original = segments(split);
		assertEquals(3, original.size());

		DependencyService.getInstance().newDependency(predecessor, split, DependencyType.FS, 0L, this);
		project.recalculate();
		List<Segment> moved = segments(split);
		assertTrue(moved.getFirst().start() > original.getFirst().start());
		assertEquals(3, moved.size());
		for (int i = 0; i < original.size(); i++) {
			assertEquals(calendar.compare(original.get(i).finish(), original.get(i).start(), false),
				calendar.compare(moved.get(i).finish(), moved.get(i).start(), false), "segment work " + i);
			if (i > 0) {
				assertEquals(day, calendar.compare(moved.get(i).start(), moved.get(i - 1).finish(), false),
					"gap work before segment " + i);
			}
		}
		List<TaskSplitInterval> persistedGaps = split.getManualTaskSplitIntervals();

		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, bytes));
		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		Project reopened = opened.open(reader.loadProject(new ByteArrayInputStream(bytes.toByteArray())));
		NormalTask restored = splitSuccessor(reopened);
		assertEquals(persistedGaps, restored.getManualTaskSplitIntervals());
		assertEquals(moved, segments(restored));
		assertEquals(split.getEnd(), restored.getEnd());

		reopened.recalculate();
		assertEquals(moved, segments(restored), "an unchanged dependency cannot shift the persisted gaps again");
	}

	private static NormalTask addTask(Project project, String name, long duration) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.setManuallyScheduled(false);
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(duration);
		return task;
	}

	private static NormalTask splitSuccessor(Project project) {
		for (Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			if (tasks.next() instanceof NormalTask task && "Split successor".equals(task.getName())) return task;
		}
		throw new AssertionError("Split successor missing from the reopened MPO");
	}

	private record Segment(long start, long finish) { }

	private static List<Segment> segments(NormalTask task) {
		List<Segment> segments = new ArrayList<>();
		task.consumeIntervals(interval -> segments.add(new Segment(interval.getStart(), interval.getEnd())));
		return segments;
	}
}

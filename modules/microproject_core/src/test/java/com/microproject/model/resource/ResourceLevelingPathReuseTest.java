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
package com.microproject.model.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Leveling may continue an assignment from where the previous assignment with the same shape
 * stopped (#2542). These tests show that this gives exactly the plan that checking every period
 * again gives, and that a long run of equal tasks on one resource no longer slows down
 * faster than the number of tasks.
 */
class ResourceLevelingPathReuseTest {
	/** A Monday. The number of steps depends on the weekday, so the plan must not start today. */
	private static final long START = Instant.parse("2026-12-21T08:00:00Z").toEpochMilli();
	private static final ResourceLevelingService.Order[] ORDERS = ResourceLevelingService.Order.values();
	private static final ResourceLevelingService.Sensitivity[] SENSITIVITIES = {
		ResourceLevelingService.Sensitivity.HOUR, ResourceLevelingService.Sensitivity.DAY,
		ResourceLevelingService.Sensitivity.WEEK };

	@ParameterizedTest
	@ValueSource(longs = { 1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 11L, 12L, 13L, 14L, 15L, 16L, 17L, 18L, 19L, 20L,
		21L, 22L, 23L, 24L, 25L, 26L, 27L, 28L, 29L, 30L, 31L, 32L, 33L, 34L, 35L, 36L, 37L, 38L, 39L, 40L })
	void reusingRejectedPeriodsGivesTheSamePlan(long seed) throws Exception {
		Random random = new Random(seed);
		Fixture fixture = randomPlan(random);
		ResourceLevelingService.Options options = new ResourceLevelingService.Options(
			ORDERS[random.nextInt(ORDERS.length)], random.nextInt(4) == 0, random.nextBoolean(),
			Long.MIN_VALUE, Long.MAX_VALUE, false, SENSITIVITIES[random.nextInt(SENSITIVITIES.length)],
			random.nextBoolean(), random.nextBoolean());
		String stepped = describe(new ResourceLevelingService(false).preview(fixture.project(), fixture.resources(), options));
		String reused = describe(new ResourceLevelingService(true).preview(fixture.project(), fixture.resources(), options));
		assertEquals(stepped, reused, "seed " + seed + " with " + options);
	}

	@ParameterizedTest
	@ValueSource(strings = { "HOUR", "DAY", "WEEK", "MONTH" })
	void equalTasksGiveTheSamePlanWithAndWithoutReuse(String sensitivity) {
		Fixture fixture = equalTasks(150);
		ResourceLevelingService.Options options = new ResourceLevelingService.Options(
			ResourceLevelingService.Order.STANDARD, false, true, Long.MIN_VALUE, Long.MAX_VALUE, false,
			ResourceLevelingService.Sensitivity.valueOf(sensitivity), true, false);
		ResourceLevelingService.Plan reused = new ResourceLevelingService(true).preview(fixture.project(), fixture.resources(), options);
		assertEquals(describe(new ResourceLevelingService(false).preview(fixture.project(), fixture.resources(), options)),
			describe(reused));
		assertTrue(reused.hasChanges());
	}

	/** Counts the work instead of timing it, so that a busy machine cannot change the result (#3026). */
	@Test
	void equalTasksOnOneResourceLevelInStepsProportionalToTheirCount() {
		int small = examinedPeriods(500, true);
		int large = examinedPeriods(1000, true);
		assertTrue(large <= small * 5L / 2L, "1000 equal tasks took " + large + " steps, 500 took " + small);
		int smallWithout = examinedPeriods(500, false);
		int largeWithout = examinedPeriods(1000, false);
		assertTrue(largeWithout > smallWithout * 5L / 2L, "searching from the start must fail the same comparison: "
			+ largeWithout + " steps for 1000, " + smallWithout + " for 500");
	}

	private int examinedPeriods(int count, boolean reuse) {
		Fixture fixture = equalTasks(count);
		ResourceLevelingService service = new ResourceLevelingService(reuse);
		ResourceLevelingService.Plan plan = service.preview(fixture.project(), fixture.resources(),
			ResourceLevelingService.Options.defaults());
		assertEquals(count - 1, plan.changes().size(), "every task after the first must wait for the one before it");
		return service.examinedPeriods();
	}

	@Test
	void criticalChainPreviewOfEqualTasksStaysFast() {
		Fixture fixture = equalTasks(2000);
		long started = System.nanoTime();
		CriticalChainService.Analysis analysis = new CriticalChainService().preview(fixture.project(), fixture.resources());
		long elapsed = System.nanoTime() - started;
		assertEquals(2000, analysis.criticalTaskIds().size());
		// Before #2542 this took about ten seconds on a four-core machine; it now takes under one. The step
		// count above guards the growth, so this only has to catch a return of the old search.
		assertTrue(elapsed < 5_000_000_000L, "critical chain preview took " + elapsed / 1_000_000 + " ms");
	}

	private Fixture equalTasks(int count) {
		Fixture fixture = fixture(1);
		ResourceImpl resource = (ResourceImpl) fixture.resources().get(0);
		for (int index = 0; index < count; index++) {
			NormalTask task = task(fixture.project(), "Task-" + index, CalendarOption.getInstance().getMillisPerDay());
			AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		}
		return fixture;
	}

	private Fixture randomPlan(Random random) throws Exception {
		Fixture fixture = fixture(1 + random.nextInt(2));
		if (random.nextInt(3) == 0) {
			WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
			((ResourceImpl) fixture.resources().get(0)).setWorkCalendar(calendar);
		}
		if (random.nextInt(3) == 0) {
			((ResourceImpl) fixture.resources().get(0)).setMaximumUnits(random.nextBoolean() ? 2D : 0.5D);
		}
		long day = CalendarOption.getInstance().getMillisPerDay();
		long[] durations = { day, day, day, 2L * day, 3L * day, day / 2L };
		int count = 8 + random.nextInt(30);
		List<NormalTask> tasks = new ArrayList<>();
		for (int index = 0; index < count; index++) {
			NormalTask task = task(fixture.project(), "Task-" + index, durations[random.nextInt(durations.length)]);
			if (random.nextInt(6) == 0) task.setPriority(random.nextBoolean() ? 1000 : 900);
			if (random.nextInt(5) == 0) task.setLevelingCanSplit(false);
			if (random.nextInt(5) == 0) task.setLevelAssignments(false);
			if (!tasks.isEmpty() && random.nextInt(6) == 0) {
				DependencyService.getInstance().newDependency(tasks.get(random.nextInt(tasks.size())), task,
					DependencyType.FS, 0L, this);
			}
			for (Resource resource : fixture.resources()) {
				if (resource != fixture.resources().get(0) && random.nextBoolean()) continue;
				Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource,
					random.nextInt(4) == 0 ? 0.5D : 1D, 0L, this);
				if (random.nextInt(6) == 0) assignment.setWorkContourTypeKind(ContourTypes.Kind.BACK_LOADED);
			}
			tasks.add(task);
		}
		return fixture;
	}

	/** The plan's lines in a fixed order, since the plan lists tasks in no particular order. */
	private static String describe(ResourceLevelingService.Plan plan) {
		StringBuilder text = new StringBuilder();
		for (ResourceLevelingService.Change change : plan.changes()) {
			text.append("change ").append(change.task().getName()).append(' ').append(change.oldDelay()).append(' ')
				.append(change.newDelay()).append(' ').append(change.oldStart()).append(' ')
				.append(change.projectedStart()).append(' ').append(change.limitingResource()).append('\n');
		}
		for (ResourceLevelingService.Conflict conflict : plan.unresolved()) {
			text.append("conflict ").append(conflict.resource().getName()).append(' ')
				.append(conflict.task().getName()).append(' ').append(conflict.reason()).append('\n');
		}
		for (ResourceLevelingService.Split split : plan.splits()) {
			text.append("split ").append(split.task().getName()).append(' ').append(split.from()).append(' ')
				.append(split.to()).append(' ').append(split.limitingResource()).append('\n');
		}
		for (ResourceLevelingService.AssignmentSplit split : plan.assignmentSplits()) {
			text.append("assignment split ").append(split.assignment().getTask().getName()).append(' ')
				.append(split.from()).append(' ').append(split.to()).append(' ').append(split.limitingResource()).append('\n');
		}
		for (ResourceLevelingService.AssignmentChange change : plan.assignmentChanges()) {
			text.append("assignment change ").append(change.assignment().getTask().getName()).append(' ')
				.append(change.oldDelay()).append(' ').append(change.newDelay()).append('\n');
		}
		return text.toString().lines().sorted().collect(Collectors.joining("\n"));
	}

	private Fixture fixture(int resourceCount) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("leveling-reuse-test", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStart(START);
		project.setStartConstraint(START);
		List<Resource> resources = new ArrayList<>();
		for (int index = 0; index < resourceCount; index++) {
			ResourceImpl resource = pool.newResourceInstance();
			resource.setName("Resource-" + index);
			resources.add(resource);
		}
		return new Fixture(project, resources);
	}

	private static NormalTask task(Project project, String name, long duration) {
		NormalTask task = new NormalTask(project);
		task.setName(name);
		task.setManuallyScheduled(false);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(duration);
		return task;
	}

	private record Fixture(Project project, List<Resource> resources) {
	}
}

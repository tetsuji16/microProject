/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.schedule.ccpm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.DefaultSubprojectHandler;
import com.microproject.node.NodeFactory;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.datatype.Duration;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ConstraintType;
import com.microproject.undo.DataFactoryUndoController;

class DurationCompressionPlanTest {
	private static final long MINUTE = DurationCompressionPlan.WORKING_MINUTE_MILLIS;
	private static final long DAY = 8L * 60L * MINUTE;

	@Test
	void computesTheDocumentedSerialDurationExtractionAndBuffer() {
		var activities = List.of(
			activity(1, 6 * DAY),
			activity(2, 9 * DAY, new DurationCompressionPlan.Link(1, 1, 0)),
			activity(3, 6 * DAY, new DurationCompressionPlan.Link(2, 1, 0)),
			activity(4, 15 * DAY, new DurationCompressionPlan.Link(3, 1, 0)));
		var result = DurationCompressionPlan.calculate(activities, options(0D,
			Map.of(1L, 4 * DAY, 2L, 6 * DAY, 3L, 4 * DAY, 4L, 10 * DAY), Set.of(), 0.5D));

		assertEquals(36 * DAY, result.originalFinishOffsetMillis());
		assertEquals(24 * DAY, result.projectedFinishOffsetMillis());
		assertEquals(12 * DAY, result.safetyExtractedMillis());
		assertEquals(6 * DAY, result.projectBufferMillis());
		assertEquals(30 * DAY, result.projectedFinishOffsetMillis() + result.projectBufferMillis());
		assertEquals(List.of(1L, 2L, 3L, 4L), result.criticalTaskIds());
		assertEquals(result, DurationCompressionPlan.calculate(activities, options(0D,
			Map.of(1L, 4 * DAY, 2L, 6 * DAY, 3L, 4 * DAY, 4L, 10 * DAY), Set.of(), 0.5D)));
	}

	@Test
	void onlyCountsTheNewCriticalChainAndDoesNotDoubleCountParallelPaths() {
		var switching = List.of(activity(1, 10 * DAY), activity(2, 8 * DAY),
			activity(3, 0L, new DurationCompressionPlan.Link(1, 1, 0), new DurationCompressionPlan.Link(2, 1, 0)));
		var switched = DurationCompressionPlan.calculate(switching,
			options(0D, Map.of(1L, 4 * DAY), Set.of(), 0.5D));
		assertEquals(List.of(2L, 3L), switched.criticalTaskIds());
		assertEquals(0L, switched.safetyExtractedMillis());

		var tied = List.of(activity(1, 10 * DAY), activity(2, 10 * DAY),
			activity(3, 0L, new DurationCompressionPlan.Link(1, 1, 0), new DurationCompressionPlan.Link(2, 1, 0)));
		var noDoubleCount = DurationCompressionPlan.calculate(tied,
			options(0D, Map.of(1L, 5 * DAY, 2L, 5 * DAY), Set.of(), 0.5D));
		assertEquals(5 * DAY, noDoubleCount.safetyExtractedMillis());
		assertEquals(5 * DAY / 2, noDoubleCount.projectBufferMillis());
	}

	@Test
	void summaryDurationsDoNotBecomeIndependentProjectFinishTasks() {
		var child = activity(1, 6 * DAY);
		var summary = new DurationCompressionPlan.Activity(2, 36 * DAY, true, false, false, false,
			DurationCompressionPlan.NO_EARLIEST_BOUND, DurationCompressionPlan.NO_EARLIEST_BOUND,
			DurationCompressionPlan.NO_LATEST_BOUND, DurationCompressionPlan.NO_LATEST_BOUND, List.of());
		var result = DurationCompressionPlan.calculate(List.of(child, summary),
			options(0D, Map.of(1L, 4 * DAY), Set.of(), 0.5D));

		assertEquals(6 * DAY, result.originalFinishOffsetMillis());
		assertEquals(4 * DAY, result.projectedFinishOffsetMillis());
		assertEquals(2 * DAY, result.safetyExtractedMillis());
		assertEquals(36 * DAY, result.proposedDurations().get(2L));
	}

	@Test
	void exclusionsAndIneligibleTasksOverrideEveryCompressionSetting() {
		var activities = List.of(activity(1, 6 * DAY),
			new DurationCompressionPlan.Activity(2, 9 * DAY, true, false, false, true,
				DurationCompressionPlan.NO_EARLIEST_BOUND, DurationCompressionPlan.NO_EARLIEST_BOUND,
				DurationCompressionPlan.NO_LATEST_BOUND, DurationCompressionPlan.NO_LATEST_BOUND, List.of()),
			new DurationCompressionPlan.Activity(3, 6 * DAY, false, true, false, true,
				DurationCompressionPlan.NO_EARLIEST_BOUND, DurationCompressionPlan.NO_EARLIEST_BOUND,
				DurationCompressionPlan.NO_LATEST_BOUND, DurationCompressionPlan.NO_LATEST_BOUND, List.of()),
			new DurationCompressionPlan.Activity(4, 0L, false, false, true, true,
				DurationCompressionPlan.NO_EARLIEST_BOUND, DurationCompressionPlan.NO_EARLIEST_BOUND,
				DurationCompressionPlan.NO_LATEST_BOUND, DurationCompressionPlan.NO_LATEST_BOUND, List.of()),
			new DurationCompressionPlan.Activity(5, 6 * DAY, false, false, false, false,
				DurationCompressionPlan.NO_EARLIEST_BOUND, DurationCompressionPlan.NO_EARLIEST_BOUND,
				DurationCompressionPlan.NO_LATEST_BOUND, DurationCompressionPlan.NO_LATEST_BOUND, List.of()));
		var result = DurationCompressionPlan.calculate(activities,
			options(0.5D, Map.of(1L, 2 * DAY, 2L, 1L, 3L, 1L, 4L, 1L, 5L, 1L), Set.of(1L), 0.5D));

		assertEquals(6 * DAY, result.proposedDurations().get(1L));
		assertEquals(9 * DAY, result.proposedDurations().get(2L));
		assertEquals(6 * DAY, result.proposedDurations().get(3L));
		assertEquals(0L, result.proposedDurations().get(4L));
		assertEquals(6 * DAY, result.proposedDurations().get(5L));
	}

	@Test
	void roundsUpToWorkingMinutesPreservesDefaultAndRespectsDateBounds() {
		var source = List.of(activity(1, DAY + 1));
		var unchanged = DurationCompressionPlan.calculate(source, options(0D, Map.of(), Set.of(), 0.5D));
		assertEquals(DAY + 1, unchanged.proposedDurations().get(1L));
		var rounded = DurationCompressionPlan.calculate(source,
			options(0D, Map.of(1L, DAY - 1), Set.of(), 0.5D));
		assertEquals(DAY, rounded.proposedDurations().get(1L));

		var constrained = new DurationCompressionPlan.Activity(1, 10 * DAY, false, false, false, true,
			DurationCompressionPlan.NO_EARLIEST_BOUND, 20 * DAY, DurationCompressionPlan.NO_LATEST_BOUND,
			DurationCompressionPlan.NO_LATEST_BOUND, List.of());
		var result = DurationCompressionPlan.calculate(List.of(constrained),
			options(0D, Map.of(1L, 6 * DAY), Set.of(), 0.5D));
		assertEquals(20 * DAY, result.projectedFinishOffsetMillis());
		assertEquals(4 * DAY, result.safetyExtractedMillis());
	}

	@Test
	void rejectsInvalidRatesDurationsCyclesReferencesAndUnsatisfiedLatestConstraints() {
		var one = List.of(activity(1, DAY));
		assertThrows(IllegalArgumentException.class, () -> DurationCompressionPlan.calculate(one,
			options(1D, Map.of(), Set.of(), 0.5D)));
		assertThrows(IllegalArgumentException.class, () -> DurationCompressionPlan.calculate(one,
			options(0D, Map.of(1L, 0L), Set.of(), 0.5D)));
		assertThrows(IllegalArgumentException.class, () -> DurationCompressionPlan.calculate(one,
			options(0D, Map.of(), Set.of(2L), 0.5D)));
		assertThrows(IllegalArgumentException.class, () -> DurationCompressionPlan.calculate(
			List.of(activity(1, DAY, new DurationCompressionPlan.Link(2, 1, 0)),
				activity(2, DAY, new DurationCompressionPlan.Link(1, 1, 0))), options(0D, Map.of(), Set.of(), 0.5D)));
		var tooLate = new DurationCompressionPlan.Activity(1, DAY, false, false, false, true,
			DurationCompressionPlan.NO_EARLIEST_BOUND, DurationCompressionPlan.NO_EARLIEST_BOUND,
			DurationCompressionPlan.NO_LATEST_BOUND, DAY - MINUTE, List.of());
		assertThrows(IllegalArgumentException.class, () -> DurationCompressionPlan.calculate(List.of(tooLate),
			options(0D, Map.of(), Set.of(), 0.5D)));
	}

	@Test
	void capturesRealProjectDependenciesAndConstraintsWithoutChangingAnyTaskOrProjectState() throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("compression-test", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		NormalTask first = task(project, "First", 6 * DAY);
		NormalTask second = task(project, "Second", 9 * DAY);
		DependencyService.getInstance().newDependency(first, second, DependencyType.Kind.FS, 0L, this);
		long constraint = project.getEffectiveWorkCalendar().add(project.getStart(), 10 * DAY, false);
		second.setConstraintType(ConstraintType.Kind.SNET.code());
		second.setConstraintDate(constraint);
		project.recalculate();

		long projectStart = project.getStart();
		long projectEnd = project.getEnd();
		long firstStart = first.getStart();
		long firstEnd = first.getEnd();
		long firstDuration = first.getDuration();
		long secondStart = second.getStart();
		long secondEnd = second.getEnd();
		long secondDuration = second.getDuration();
		long secondConstraint = second.getConstraintDate();
		int secondConstraintType = second.getConstraintType();
		var analysis = new CriticalChainService().preview(project, List.of(), new CriticalChainService.Settings());
		List<DurationCompressionPlan.Activity> captured = DurationCompressionPlan.captureActivities(project, analysis);
		var firstInput = captured.stream().filter(value -> value.id() == first.getUniqueId()).findFirst().orElseThrow();
		var secondInput = captured.stream().filter(value -> value.id() == second.getUniqueId()).findFirst().orElseThrow();
		assertEquals(List.of(new DurationCompressionPlan.Link(first.getUniqueId(), DependencyType.Kind.FS.code(), 0L)), secondInput.links());
		assertEquals(FrozenCalendar.capture(project.getEffectiveWorkCalendar()).workingMillis(projectStart, secondConstraint),
			secondInput.earliestStartOffsetMillis());

		var result = DurationCompressionPlan.calculate(project, analysis,
			options(0D, Map.of(first.getUniqueId(), 4 * DAY, second.getUniqueId(), 6 * DAY), Set.of(), 0.5D));
		assertEquals(4 * DAY, result.proposedDurations().get(first.getUniqueId()));
		assertEquals(6 * DAY, result.proposedDurations().get(second.getUniqueId()));
		assertEquals(firstStart, first.getStart());
		assertEquals(firstEnd, first.getEnd());
		assertEquals(firstDuration, first.getDuration());
		assertEquals(secondStart, second.getStart());
		assertEquals(secondEnd, second.getEnd());
		assertEquals(secondDuration, second.getDuration());
		assertEquals(secondConstraint, second.getConstraintDate());
		assertEquals(secondConstraintType, second.getConstraintType());
		assertEquals(projectStart, project.getStart());
		assertEquals(projectEnd, project.getEnd());
	}

	@Test
	void excludesTasksWhoseDurationIsReadOnlyInTheMasterProjection() {
		var undo = new DataFactoryUndoController();
		Project master = Project.createProject(ResourcePool.createRourcePool("master", undo), undo);
		master.initialize(false, false);
		Project child = Project.createProject(ResourcePool.createRourcePool("child", undo), undo);
		child.initialize(false, false);
		NormalTask task = child.createScriptedTask();
		task.setDuration(6 * DAY);
		var placeholder = new DefaultSubProj(master, 42L);
		placeholder.setSubprojectReadOnly(true);
		var node = NodeFactory.getInstance().createNode(placeholder);
		master.addToDefaultOutline(null, node);
		new DefaultSubprojectHandler(master).addSubproject(child, node, true, false);

		var duration = Configuration.getFieldFromId("Field.duration");
		assertEquals(true, duration.isReadOnly(task, null));
		var captured = DurationCompressionPlan.captureActivities(child, null);
		var result = DurationCompressionPlan.calculate(captured, options(0.5D, Map.of(), Set.of(), 0.5D));
		assertEquals(6 * DAY, result.proposedDurations().get(task.getUniqueId()));
	}

	@Test
	void rejectsPercentageDependencyLagsInsteadOfTreatingThemAsMilliseconds() throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("compression-percent-lag-test", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		NormalTask first = task(project, "First", 6 * DAY);
		NormalTask second = task(project, "Second", 9 * DAY);
		long percentLag = Duration.setAsPercent(Duration.setPercentAsDecimal(0L, 0.5F));
		DependencyService.getInstance().newDependency(first, second, DependencyType.Kind.FS, percentLag, this);
		project.recalculate();
		var analysis = new CriticalChainService().preview(project, List.of(), new CriticalChainService.Settings());

		assertThrows(IllegalArgumentException.class, () -> DurationCompressionPlan.captureActivities(project, analysis));
	}

	@Test
	void rejectsTaskSpecificCalendarsInsteadOfUsingTheProjectCalendarSilently() throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("compression-calendar-test", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		NormalTask task = task(project, "Custom calendar task", 6 * DAY);
		task.setTaskCalendar(project.getEffectiveWorkCalendar().getConcreteInstance().clone());

		assertThrows(IllegalArgumentException.class, () -> DurationCompressionPlan.captureActivities(project, null));
	}

	@Test
	void capturesResourceOrderingFromTheAnalysisWithoutChangingAssignments() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("compression-resource-test", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		NormalTask first = task(project, "First", DAY);
		NormalTask second = task(project, "Second", DAY);
		ResourceImpl resource = pool.newResourceInstance();
		resource.setName("Engineer");
		AssignmentService.getInstance().newAssignment(first, resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, resource, 1D, 0L, this);
		project.recalculate();
		var analysis = new CriticalChainService().preview(project, List.of(resource), new CriticalChainService.Settings());
		assertEquals(1, analysis.resourcePredecessors().size());
		var captured = DurationCompressionPlan.captureActivities(project, analysis);
		assertEquals(1, captured.stream().filter(value -> !value.links().isEmpty()).count());
	}

	private static DurationCompressionPlan.Activity activity(long id, long duration, DurationCompressionPlan.Link... links) {
		return new DurationCompressionPlan.Activity(id, duration, false, false, false, true,
			DurationCompressionPlan.NO_EARLIEST_BOUND, DurationCompressionPlan.NO_EARLIEST_BOUND,
			DurationCompressionPlan.NO_LATEST_BOUND, DurationCompressionPlan.NO_LATEST_BOUND, List.of(links));
	}

	private static DurationCompressionPlan.Options options(double uniform, Map<Long, Long> individual,
		Set<Long> excluded, double aggregation) {
		return new DurationCompressionPlan.Options(uniform, individual, excluded, aggregation);
	}

	private static NormalTask task(Project project, String name, long duration) {
		NormalTask task = new NormalTask(project);
		task.setName(name);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(duration);
		return task;
	}
}

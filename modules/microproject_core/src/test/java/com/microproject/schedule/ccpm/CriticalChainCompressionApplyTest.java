/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.schedule.ccpm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.SchedulingType;
import com.microproject.undo.DataFactoryUndoController;

/** Shortening, leveling and the new baseline are shown first and then committed together. */
class CriticalChainCompressionApplyTest {
	private static final long DAY = 8L * 3_600_000L;
	private final CriticalChainService service = new CriticalChainService();
	private final DataFactoryUndoController undo = new DataFactoryUndoController();
	private final ResourcePool pool = ResourcePool.createRourcePool("compression-apply", undo);
	private final Project project = Project.createProject(pool, undo);
	private final List<NormalTask> tasks = new ArrayList<>();
	private static Runnable fault;

	private void chain(boolean assigned, long... days) throws Exception {
		project.initialize(false, false);
		ResourceImpl engineer = assigned ? pool.newResourceInstance() : null;
		NormalTask previous = null;
		for (long length : days) {
			NormalTask task = task("Task " + (tasks.size() + 1), length);
			if (assigned) AssignmentService.getInstance().newAssignment(task, engineer, 1D, 0L, this);
			else if (previous != null)
				DependencyService.getInstance().newDependency(previous, task, DependencyType.Kind.FS, 0L, this);
			previous = task;
		}
		project.recalculate();
		undo.clear();
	}

	private NormalTask task(String name, long days) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.setDuration(days * DAY);
		tasks.add(task);
		return task;
	}

	private static CriticalChainService.Settings enabled() {
		var settings = new CriticalChainService.Settings();
		settings.setEnabled(true);
		return settings;
	}

	private DurationCompressionPlan.Options individual(long... days) {
		var durations = new java.util.HashMap<Long, Long>();
		for (int index = 0; index < days.length; index++) durations.put(tasks.get(index).getUniqueId(), days[index] * DAY);
		return new DurationCompressionPlan.Options(0D, durations, Set.of(), 0.5D);
	}

	private List<Long> days() { return tasks.stream().map(task -> Duration.millis(task.getDuration()) / DAY).toList(); }

	private List<?> state() {
		return Arrays.asList(tasks.stream().map(task -> List.of(task.getStart(), task.getEnd(), task.getDuration())).toList(),
			service.findBaseline(project), service.findSettings(project) == null, PlanGenerations.read(project),
			undo.canUndo(), project.getMutationState().revision(), project.isGroupDirty());
	}

	private long workingDays(long finish) {
		return project.getEffectiveWorkCalendar().compare(finish, project.getStart(), false) / DAY;
	}

	@Test
	void thirtySixDaysBecomeTwentyFourWithASixDayBufferInOneUndoStep() throws Exception {
		chain(false, 6, 9, 6, 15);
		List<?> before = state();
		var proposal = service.prepareCompression(project, null, enabled(), individual(4, 6, 4, 10));
		assertEquals(before, state(), "showing a shortening changes nothing");
		assertEquals(36L, workingDays(proposal.finish()));
		assertEquals(24L, workingDays(proposal.proposedFinish()));
		assertEquals(12L * DAY, proposal.durations().safetyExtractedMillis());
		assertEquals(6L * DAY, proposal.durations().projectBufferMillis());

		service.applyCompression(project, proposal);
		assertEquals(List.of(4L, 6L, 4L, 10L), days());
		var baseline = service.findBaseline(project);
		assertEquals(6L * DAY, baseline.projectBufferMillis());
		assertEquals(6L * DAY, service.analysis(project).projectBuffer().plannedMillis());
		assertEquals(24L, workingDays(baseline.projectFinishMillis()));
		var generation = PlanGenerations.read(project);
		assertThrows(CriticalChainService.StaleProposalException.class, () -> service.applyCompression(project, proposal));
		assertEquals(List.of(4L, 6L, 4L, 10L), days(), "the same proposal never shortens twice");

		undo.undo();
		assertEquals(before.subList(0, 4), state().subList(0, 4));
		assertFalse(undo.canUndo());
		undo.redo();
		assertEquals(List.of(4L, 6L, 4L, 10L), days());
		assertEquals(baseline, service.findBaseline(project));
		assertEquals(generation, PlanGenerations.read(project));
		assertFalse(undo.canRedo());
	}

	@Test
	void aQuarterShareOfTwelveExtractedDaysGivesAThreeDayBuffer() throws Exception {
		chain(false, 6, 9, 6, 15);
		var half = individual(4, 6, 4, 10);
		var proposal = service.prepareCompression(project, null, enabled(), new DurationCompressionPlan.Options(
			0D, half.shortenedDurationsMillis(), Set.of(), 0.25D));
		// (6-4) + (9-6) + (6-4) + (15-10) = 12 days taken out, and a quarter of them is 3.
		assertEquals(12L * DAY, proposal.durations().safetyExtractedMillis());
		assertEquals(3L * DAY, proposal.durations().projectBufferMillis());
		service.applyCompression(project, proposal);
		assertEquals(3L * DAY, service.findBaseline(project).projectBufferMillis());
	}

	@Test
	void resourceConflictsAreLeveledAfterShortening() throws Exception {
		chain(true, 4, 4, 4);
		var proposal = service.prepareCompression(project, null, enabled(),
			new DurationCompressionPlan.Options(0.5D, Map.of(), Set.of(), 0.5D));
		assertTrue(proposal.conflictsBefore() > 0);
		assertEquals(0, proposal.conflictsAfter());
		assertEquals(6L, workingDays(proposal.proposedFinish()));
		assertEquals(6L * DAY, proposal.durations().safetyExtractedMillis(), "the chain runs through the shared resource");
		assertEquals(3L * DAY, proposal.durations().projectBufferMillis());
		service.applyCompression(project, proposal);
		for (var row : proposal.movements()) {
			assertEquals(row.proposedStart(), row.task().getStart());
			assertEquals(row.proposedFinish(), row.task().getEnd());
		}
		undo.undo();
		assertEquals(List.of(4L, 4L, 4L), days());
		assertNull(service.findBaseline(project));
	}

	@Test
	void keepingEveryDurationShortensNothing() throws Exception {
		chain(false, 6, 9);
		var proposal = service.prepareCompression(project, null, enabled(),
			new DurationCompressionPlan.Options(0D, Map.of(), Set.of(), 0.5D));
		assertTrue(proposal.movements().stream().noneMatch(CriticalChainService.Movement::moved));
		assertEquals(0L, proposal.durations().safetyExtractedMillis());
		assertEquals(0L, proposal.durations().projectBufferMillis());
	}

	@Test
	void anOldProposalChangesNothing() throws Exception {
		chain(false, 6, 9, 6, 15);
		var proposal = service.prepareCompression(project, null, enabled(), individual(4, 6, 4, 10));
		tasks.getFirst().setDuration(7L * DAY);
		project.recalculate();
		List<?> before = state();
		assertFalse(service.isCurrent(project, proposal));
		assertThrows(CriticalChainService.StaleProposalException.class, () -> service.applyCompression(project, proposal));
		assertEquals(before, state());
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void aFailureBetweenShorteningAndTheBaselineChangesNothing(boolean interrupt) throws Exception {
		chain(true, 4, 4);
		NormalTask last = new NormalTask(project) {
			private static final long serialVersionUID = 1L;
			@Override public long getEnd() {
				Runnable action = fault;
				if (action != null && service.findSettings(project) != null) {
					fault = null;
					action.run();
				}
				return super.getEnd();
			}
		};
		last.setName("Fault");
		project.connectTask(last);
		project.getSchedulingAlgorithm().addObject(last);
		last.getCurrentSchedule().setStart(project.getStart());
		last.setDuration(DAY);
		project.recalculate();
		tasks.add(last);
		var proposal = service.prepareCompression(project, null, enabled(), individual(2, 2));
		List<?> before = state();
		fault = interrupt ? () -> Thread.currentThread().interrupt() : () -> { throw new IllegalArgumentException("injected"); };
		try {
			assertThrows(RuntimeException.class, () -> service.applyCompression(project, proposal));
			assertNull(fault, "the fault ran");
		} finally {
			fault = null;
			Thread.interrupted();
		}
		assertEquals(before, state());
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void shorteningKeepsTheEstimateMarkAndDisplayUnitThroughUndoAndRedo(boolean uniform) throws Exception {
		chain(false, 10, 6);
		var first = tasks.getFirst();
		first.setDuration(Duration.setAsEstimated(Duration.setAsTimeUnit(10 * DAY, TimeUnit.WEEKS), true));
		project.recalculate();
		undo.clear();
		var options = uniform ? new DurationCompressionPlan.Options(0.5D, Map.of(), Set.of(), 0.5D) : individual(5, 3);
		service.applyCompression(project, service.prepareCompression(project, null, enabled(), options));

		assertEquals(List.of(5L, 3L), days());
		assertTrue(first.isEstimated(), "shortened");
		assertEquals(TimeUnit.WEEKS, first.getDurationDisplayUnit());
		undo.undo();
		assertEquals(List.of(10L, 6L), days());
		assertTrue(first.isEstimated(), "undone");
		assertEquals(TimeUnit.WEEKS, first.getDurationDisplayUnit());
		undo.redo();
		assertTrue(first.isEstimated(), "redone");
		assertEquals(TimeUnit.WEEKS, first.getDurationDisplayUnit());
	}

	@Test
	void fixedWorkWithAResourceIsNotShortened() throws Exception {
		chain(true, 10);
		var task = tasks.getFirst();
		task.setSchedulingType(SchedulingType.Kind.FIXED_WORK);
		project.recalculate();
		long work = task.getWork(null);
		assertTrue(DurationCompressionPlan.captureActivities(project, null).getFirst().fixedWork());
		for (var options : List.of(new DurationCompressionPlan.Options(0.5D, Map.of(), Set.of(), 0.5D), individual(5))) {
			var proposal = service.prepareCompression(project, null, enabled(), options);
			assertEquals(10 * DAY, proposal.durations().proposedDurations().get(task.getUniqueId()));
		}
		service.applyCompression(project, service.prepareCompression(project, null, enabled(), individual(5)));
		assertEquals(List.of(10L), days());
		assertEquals(1D, units(task), 1e-9);
		assertEquals(work, task.getWork(null));
	}

	@ParameterizedTest
	@EnumSource(value = SchedulingType.Kind.class, names = { "FIXED_UNITS", "FIXED_DURATION" })
	void effortDrivenTasksLoseWorkButKeepTheirUnits(SchedulingType.Kind kind) throws Exception {
		chain(true, 10);
		var task = tasks.getFirst();
		task.setSchedulingType(kind);
		task.setEffortDriven(true);
		project.recalculate();
		long work = Duration.millis(task.getWork(null));
		service.applyCompression(project, service.prepareCompression(project, null, enabled(), individual(5)));
		assertEquals(List.of(5L), days());
		assertEquals(1D, units(task), 1e-9);
		assertEquals(work / 2, Duration.millis(task.getWork(null)));
	}

	@Test
	void fixedWorkWithoutAResourceIsShortenedAndALaterAssignmentStartsAtFullUnits() throws Exception {
		chain(false, 10);
		var task = tasks.getFirst();
		task.setSchedulingType(SchedulingType.Kind.FIXED_WORK);
		project.recalculate();
		service.applyCompression(project, service.prepareCompression(project, null, enabled(), individual(5)));
		assertEquals(List.of(5L), days());
		AssignmentService.getInstance().newAssignment(task, pool.newResourceInstance(), 1D, 0L, this);
		assertEquals(1D, units(task), 1e-9);
		assertEquals(5 * DAY, Duration.millis(task.getDuration()));
		assertEquals(5 * DAY, Duration.millis(task.getWork(null)));
	}

	private static double units(NormalTask task) {
		assertEquals(1, task.getAssignments().size());
		return ((Assignment) task.getAssignments().getFirst()).getUnits();
	}
}

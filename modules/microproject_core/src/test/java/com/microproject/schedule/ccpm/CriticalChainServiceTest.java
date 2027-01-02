/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.schedule.ccpm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.datatype.Duration;
import com.microproject.options.CalendarOption;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.calendar.WorkingHours;
import com.microproject.model.resource.ResourceLevelingService;
import com.microproject.schedule.ConstraintType;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class CriticalChainServiceTest {
	private static final long HOUR = 3_600_000L;
	@Test
	void bufferThresholdsAndRemainingWork() throws Exception {
		var method = CriticalChainService.class.getDeclaredMethod("buffer", long.class, long.class);
		method.setAccessible(true);
		var expected = java.util.List.of("GREEN", "AMBER", "RED", "RED");
		int index = 0;
		for (long used : new long[] {0, 1, 2, 4}) {
			var result = (CriticalChainService.Buffer) method.invoke(null, 3L, used);
			assertEquals(expected.get(index++), result.status().name());
			assertEquals(Math.max(0L, 3L - used), result.remainingMillis());
			assertEquals(used, result.consumedMillis());
		}
	}

	@Test
	void analyzeApplyRefreshDiscardStaleGenerations() {
		CriticalChainService.Generation generations = new CriticalChainService.Generation();
		long analyze = generations.begin();
		long apply = generations.begin();
		java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
		assertFalse(generations.accept(analyze, calls::incrementAndGet));
		assertTrue(generations.accept(apply, calls::incrementAndGet));
		long refresh = generations.begin();
		assertFalse(generations.accept(apply, calls::incrementAndGet));
		assertTrue(generations.accept(refresh, calls::incrementAndGet));
		assertEquals(2, calls.get());
	}
	@Test
	void resourceConstraintSweepUsesDetachedValuesAndIdentityTokens() {
		var first = new CriticalChainService.ResourceInterval(0, 7L, 10L, 30L);
		var second = new CriticalChainService.ResourceInterval(1, 7L, 20L, 40L);
		var sameTask = new CriticalChainService.ResourceInterval(1, 7L, 21L, 25L);
		var milestone = new CriticalChainService.ResourceInterval(2, 9L, 22L, 22L);
		var input = new java.util.ArrayList<>(List.of(first, second, sameTask, milestone));
		var groups = new java.util.ArrayList<List<CriticalChainService.ResourceInterval>>();
		groups.add(input);
		var snapshot = new CriticalChainService.ResourceConstraints(groups);
		input.clear();
		groups.clear();

		assertEquals(List.of(new CriticalChainService.ResourceLink(0, 1, 7L, 7L)),
			CriticalChainService.resourceLinks(snapshot),
			"linked-project ID collisions must not erase distinct task identities; milestones consume no interval");
		assertThrows(UnsupportedOperationException.class, () -> snapshot.resources().get(0).clear());
	}

	@Test
	void duplicateTaskIdsFailBeforePreviewApplyOrRefreshCanPublishAmbiguousResults() {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "First");
		NormalTask second = task(fixture.project, "Second");
		CriticalChainService service = new CriticalChainService();
		service.settings(fixture.project).setEnabled(true);
		service.apply(fixture.project, List.of(fixture.resource));
		var baseline = service.findBaseline(fixture.project);
		var snapshot = service.findAnalysis(fixture.project);
		long delay = second.getLevelingDelay();
		second.setUniqueId(first.getUniqueId());

		var error = assertThrows(IllegalStateException.class, () -> service.preview(fixture.project, List.of(fixture.resource)));
		assertTrue(error.getMessage().contains("duplicate unique ID"));
		assertThrows(IllegalStateException.class, () -> service.apply(fixture.project, List.of(fixture.resource)));
		assertThrows(IllegalStateException.class, () -> service.prepareAnalysis(fixture.project));
		assertThrows(IllegalStateException.class, () -> service.analysis(fixture.project));
		assertSame(baseline, service.findBaseline(fixture.project));
		assertSame(snapshot, service.findAnalysis(fixture.project));
		assertEquals(delay, second.getLevelingDelay());
	}

	@Test
	void sharedResourceRejectsCollidingTaskFromAnotherProject() {
		Fixture master = fixture();
		Fixture linked = fixture();
		NormalTask first = task(master.project, "Master");
		NormalTask second = task(linked.project, "Linked");
		second.setUniqueId(first.getUniqueId());
		AssignmentService.getInstance().newAssignment(first, master.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, master.resource, 1D, 0L, this);
		CriticalChainService service = new CriticalChainService();
		service.settings(master.project).setEnabled(true);
		assertThrows(IllegalStateException.class, () -> service.preview(master.project, List.of(master.resource)));
		assertThrows(IllegalStateException.class, () -> service.apply(master.project, List.of(master.resource)));
		long beforeStart = first.getStart();
		boolean dirty = master.project.needsSaving();
		boolean canUndo = master.project.getUndoController().canUndo();
		assertThrows(CriticalChainService.DuplicateTaskIdentityException.class,
			() -> service.apply(master.project, List.of(), service.settings(master.project)));
		assertEquals(beforeStart, first.getStart());
		assertEquals(dirty, master.project.needsSaving());
		assertEquals(canUndo, master.project.getUndoController().canUndo());
		assertNull(service.findBaseline(master.project));
	}

	@Test
	void ordinaryLevelingPreviewDoesNotRequireCcpmTaskIds() {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "First");
		NormalTask second = task(fixture.project, "Second");
		second.setUniqueId(first.getUniqueId());
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, fixture.resource, 1D, 0L, this);

		CriticalChainService.Analysis analysis = new CriticalChainService().preview(fixture.project,
			List.of(fixture.resource), new CriticalChainService.Settings());
		assertNotNull(analysis.levelingPlan(), "ordinary leveling still needs its scheduling preview");
		assertTrue(analysis.criticalTaskIds().isEmpty(), "CCPM-only analysis is omitted while CCPM is disabled");
		assertNull(analysis.projectBuffer(), "ordinary leveling must not publish an ambiguous CCPM buffer");
	}

	@Test
	void stagedStatusAnalysisMatchesSynchronousAnalysisAndRejectsChangedInputs() throws Exception {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "First");
		NormalTask second = task(fixture.project, "Second");
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, fixture.resource, 1D, 0L, this);
		CriticalChainService service = new CriticalChainService();
		service.settings(fixture.project).setEnabled(true);
		service.settings(fixture.project).setLevelAssignments(false);
		service.apply(fixture.project, List.of(fixture.resource));
		var expected = service.analysis(fixture.project);
		var pending = service.prepareAnalysis(fixture.project);
		var worker = java.util.concurrent.Executors.newSingleThreadExecutor();
		try {
			var result = worker.submit(pending.work()::compute).get();
			var actual = service.finishAnalysis(pending, result);
			assertNotNull(actual);
			assertEquals(expected.criticalTaskIds(), actual.criticalTaskIds());
			assertEquals(expected.resourcePredecessors(), actual.resourcePredecessors());
			assertEquals(expected.projectBuffer(), actual.projectBuffer());
			assertEquals(expected.feedingBuffers(), actual.feedingBuffers());
			assertEquals(expected.resourceBuffers(), actual.resourceBuffers());
			assertEquals(java.util.Set.copyOf(expected.graphEdges()), java.util.Set.copyOf(actual.graphEdges()));

			pending = service.prepareAnalysis(fixture.project);
			result = worker.submit(pending.work()::compute).get();
			first.setPriority(first.getPriority() - 1);
			assertNull(service.finishAnalysis(pending, result), "changed model inputs must discard the result");
			assertSame(actual, service.findAnalysis(fixture.project), "stale work must not publish an analysis");
			pending = service.prepareAnalysis(fixture.project);
			result = worker.submit(pending.work()::compute).get();
			service.settings(fixture.project).setBufferFraction(0.25D);
			assertNull(service.finishAnalysis(pending, result), "changed options must discard the result");
			service.settings(fixture.project).setBufferFraction(0.5D);
			pending = service.prepareAnalysis(fixture.project);
			result = worker.submit(pending.work()::compute).get();
			first.setPercentComplete(0.5D);
			assertNull(service.finishAnalysis(pending, result), "changed progress must discard detached buffer results");
			var refreshed = service.prepareAnalysis(fixture.project);
			var refreshedResult = worker.submit(refreshed.work()::compute).get();
			assertEquals(service.analysis(fixture.project).resourceBuffers(),
				service.finishAnalysis(refreshed, refreshedResult).resourceBuffers());
		} finally { worker.shutdownNow(); }
	}

	@Test
	void levelingPreviewRejectsIdAndWeekStartChanges() {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "First");
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		CriticalChainService service = new CriticalChainService();
		var staleId = service.preview(fixture.project, List.of(fixture.resource)).levelingPlan();
		first.setId(first.getId() + 100L);
		assertThrows(IllegalStateException.class, staleId::assertCurrent);
		var staleWeek = service.preview(fixture.project, List.of(fixture.resource)).levelingPlan();
		CalendarOption calendarOptions = fixture.project.getCalendarOption();
		int oldWeekStart = calendarOptions.getWeekStartsOn();
		try {
			calendarOptions.setWeekStartsOn(oldWeekStart == java.util.Calendar.MONDAY ? java.util.Calendar.SUNDAY : java.util.Calendar.MONDAY);
			assertThrows(IllegalStateException.class, staleWeek::assertCurrent);
		} finally { calendarOptions.setWeekStartsOn(oldWeekStart); }
	}

	@Test
	void levelingPreviewRejectsAChangedCalendarRule() {
		Fixture fixture = fixture();
		NormalTask task = task(fixture.project, "Calendar");
		AssignmentService.getInstance().newAssignment(task, fixture.resource, 1D, 0L, this);
		var plan = new CriticalChainService().preview(fixture.project, List.of(fixture.resource)).levelingPlan();
		plan.assertCurrent();
		var calendar = (WorkingCalendar) fixture.resource.getEffectiveWorkCalendar();
		assertTrue(calendar.getBaseCalendar() != null && calendar.getFixedId() == 0, "the edit must stay in the resource's own calendar");
		calendar.setWeekDay(1, WorkDay.getNonWorkingDay().clone());
		calendar.invalidate();
		var failure = assertThrows(IllegalStateException.class, plan::assertCurrent);
		assertTrue(failure.getMessage().contains("weekday 2"), failure.getMessage());
	}

	@Test
	void detachedResourceWorkHonorsInterruptAndRejectsAnotherRequestResult() throws Exception {
		Fixture fixture = fixture();
		NormalTask task = task(fixture.project, "Task");
		AssignmentService.getInstance().newAssignment(task, fixture.resource, 1D, 0L, this);
		CriticalChainService service = new CriticalChainService();
		service.settings(fixture.project).setEnabled(true);
		service.apply(fixture.project, List.of(fixture.resource));
		var first = service.prepareAnalysis(fixture.project);
		var second = service.prepareAnalysis(fixture.project);
		assertThrows(IllegalArgumentException.class, () -> service.finishAnalysis(first, second.work().compute()));
		var worker = java.util.concurrent.Executors.newSingleThreadExecutor();
		try {
			assertTrue(worker.submit(() -> {
				Thread.currentThread().interrupt();
				try { first.work().compute(); return false; }
				catch (java.util.concurrent.CancellationException expected) { return true; }
			}).get());
		} finally { worker.shutdownNow(); }
	}

	@Test
	void previewFindsResourceConstraintWithoutMutatingSchedule() {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "First");
		NormalTask second = task(fixture.project, "Second");
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, fixture.resource, 1D, 0L, this);

		CriticalChainService service = new CriticalChainService();
		service.settings(fixture.project).setLevelAssignments(false);
		CriticalChainService.Analysis analysis = service.preview(fixture.project, List.of(fixture.resource));

		assertEquals(1, analysis.levelingPlan().changes().size());
		assertEquals(0L, second.getLevelingDelay());
		assertTrue(analysis.criticalTaskIds().contains(Long.valueOf(second.getUniqueId())));
		assertTrue(analysis.resourcePredecessors().getOrDefault(Long.valueOf(second.getUniqueId()), List.of()).contains(Long.valueOf(first.getUniqueId())));
		assertTrue(analysis.graphEdges().stream().anyMatch(edge -> edge.predecessorTaskId() == first.getUniqueId()
			&& edge.successorTaskId() == second.getUniqueId()
			&& edge.kind() == CriticalChainService.ChainEdge.Kind.RESOURCE_CONSTRAINT));
	}

	@Test
	void readOnlyAnalysisRequiresAnAppliedBaselineAndNeverMutatesAnOrdinaryProject() {
		Fixture fixture = fixture();
		NormalTask task = task(fixture.project, "ordinary task");
		long start = task.getStart();
		CriticalChainService service = new CriticalChainService();

		assertNull(service.analysis(fixture.project), "a non-CCPM project must not expose a fabricated analysis");
		assertEquals(start, task.getStart(), "read-only analysis must not change the schedule");
		assertNull(service.findBaseline(fixture.project));
	}

	@Test
	void analysisMeasuresEditedTaskFinishBeforeProjectEnvelopeRecalculation() {
		Fixture fixture = fixture();
		NormalTask task = datedTask(fixture, "2026-08-19", "scheduled finish");
		CriticalChainService service = applyWithFullDurationBuffer(fixture);
		long baselineFinish = service.findBaseline(fixture.project).projectFinishMillis();
		task.setDuration(10L * HOUR);

		assertTrue(task.getEnd() > baselineFinish, "the edited task schedule must move beyond the captured finish");
		assertEquals(baselineFinish, fixture.project.getEnd(), "the project envelope is still awaiting schedule recalculation");
		long delayedConsumption = service.analysis(fixture.project).projectBuffer().consumedMillis();
		assertEquals(2L * HOUR, delayedConsumption,
			"CCPM status must measure the edited leaf's calendar delay, not the stale project envelope");

		task.setDuration(7L * HOUR);
		assertTrue(task.getEnd() < baselineFinish);
		assertEquals(0L, service.analysis(fixture.project).projectBuffer().consumedMillis(),
			"a current finish earlier than the captured finish consumes no buffer");
	}

	@ParameterizedTest
	@CsvSource({
		"2026-08-19, 2026-08-20, none",
		"2026-08-21, 2026-08-24, none",
		"2026-08-21, 2026-08-25, 2026-08-24",
		"2026-10-30, 2026-11-02, none"
	})
	void projectBufferUsesWorkingTimeAcrossNightsWeekendsHolidaysAndHostDst(
		String startDay, String finishDay, String holiday) {
		Fixture fixture = fixture();
		if (!"none".equals(holiday)) {
			WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
			WorkDay exception = new WorkDay(projectTime(holiday, "00:00"));
			exception.getWorkingHours().setNonWorking();
			calendar.addOrReplaceException(exception);
			fixture.project.setWorkCalendar(calendar);
		}
		NormalTask task = datedTask(fixture, startDay, "working-time buffer");
		CriticalChainService service = applyWithFullDurationBuffer(fixture);
		var baseline = service.findBaseline(fixture.project);
		assertEquals(projectTime(startDay, "17:00"), baseline.projectFinishMillis());
		assertEquals(8L * HOUR, baseline.projectBufferMillis());

		var history = fixture.project.getOrCreateTransientDocumentState(CriticalChainBufferHistory.class,
			CriticalChainBufferHistory::new);
		history.add(new CriticalChainBufferHistory.Point(Instant.parse("2026-08-01T09:00:00Z"),
			"planner", "Planner", 25D, 30D, "GREEN", "old snapshot"));
		history.recordRetraction(new CriticalChainBufferHistory.Retraction(UUID.randomUUID(),
			Instant.parse("2026-08-01T08:00:00Z"), "planner", "Planner", "historical correction"));
		var points = List.copyOf(history.points());
		var retractions = List.copyOf(history.retractions());

		task.setDuration(10L * HOUR);
		assertEquals(projectTime(finishDay, "10:00"), task.getEnd());
		assertTrue(task.getEnd() - baseline.projectFinishMillis() > 2L * HOUR);

		var buffer = service.analysis(fixture.project).projectBuffer();
		assertEquals(8L * HOUR, buffer.plannedMillis());
		assertEquals(2L * HOUR, buffer.consumedMillis());
		assertEquals(6L * HOUR, buffer.remainingMillis());
		assertEquals(0.25D, buffer.consumptionRatio());
		assertEquals(CriticalChainService.BufferStatus.GREEN, buffer.status());
		var pending = service.prepareAnalysis(fixture.project);
		assertEquals(buffer, service.finishAnalysis(pending, pending.work().compute()).projectBuffer(),
			"the background status calculation must use the same project clock");
		assertSame(baseline, service.findBaseline(fixture.project));
		assertSame(history, fixture.project.findTransientDocumentState(CriticalChainBufferHistory.class));
		assertEquals(points, history.points());
		assertEquals(retractions, history.retractions());
	}

	@ParameterizedTest
	@CsvSource({
		"11, 11:00, 2026-08-21, 14:00, false",
		"15, 16:00, 2026-08-24, 09:00, false",
		"15, 16:00, 2026-08-25, 09:00, true"
	})
	void feedingBufferMeasuresOnlyWorkingTimeToTheDelayedMerge(
		int drivingHours, String before, String afterDay, String after, boolean mondayOff) throws Exception {
		Fixture fixture = fixture();
		Project project = fixture.project;
		if (mondayOff) {
			WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
			WorkDay exception = new WorkDay(projectTime("2026-08-24", "00:00"));
			exception.getWorkingHours().setNonWorking();
			calendar.addOrReplaceException(exception);
			project.setWorkCalendar(calendar);
		}
		NormalTask driver = datedTask(fixture, "2026-08-20", "Driver");
		NormalTask feeder = datedTask(fixture, "2026-08-20", "Feeder");
		NormalTask merge = datedTask(fixture, "2026-08-20", "Merge");
		driver.setDuration(drivingHours * HOUR);
		DependencyService.getInstance().newDependency(driver, merge, DependencyType.FS, 0L, this);
		DependencyService.getInstance().newDependency(feeder, merge, DependencyType.FS, 0L, this);
		project.recalculate();
		CriticalChainService service = applyWithFullDurationBuffer(fixture);
		var baseline = service.findBaseline(project);
		long id = merge.getUniqueId();
		assertEquals(projectTime("2026-08-21", before), baseline.feedingTaskStartMillis().get(id));
		assertEquals(8L * HOUR, baseline.feedingBufferMillis().get(id));

		driver.setDuration((drivingHours + 2L) * HOUR);
		project.recalculate();
		assertEquals(projectTime(afterDay, after), merge.getStart());
		var analysis = service.analysis(project);
		var buffer = analysis.feedingBuffers().get(id);
		assertEquals(2L * HOUR, buffer.consumedMillis());
		assertEquals(6L * HOUR, buffer.remainingMillis());
		assertEquals(0.25D, buffer.consumptionRatio());
		assertEquals(CriticalChainService.BufferStatus.GREEN, buffer.status());
		var pending = service.prepareAnalysis(project);
		assertEquals(buffer, service.finishAnalysis(pending, pending.work().compute()).feedingBuffers().get(id));
		assertSame(baseline, service.findBaseline(project));

		driver.setDuration((drivingHours - 1L) * HOUR);
		project.recalculate();
		assertTrue(merge.getStart() < baseline.feedingTaskStartMillis().get(id));
		assertEquals(0L, service.analysis(project).feedingBuffers().get(id).consumedMillis());
	}

	/** Issue #453: what the Gantt chart draws, next to the bars and with the values of the status screens. */
	@Test
	void appliedBuffersStandAtTheChainAndMatchTheAnalysisWithoutChangingTheProject() throws Exception {
		Fixture fixture = fixture();
		Project project = fixture.project;
		NormalTask driver = datedTask(fixture, "2026-08-20", "Driver");
		NormalTask feeder = datedTask(fixture, "2026-08-20", "Feeder");
		NormalTask merge = datedTask(fixture, "2026-08-20", "Merge");
		driver.setDuration(15L * HOUR);
		DependencyService.getInstance().newDependency(driver, merge, DependencyType.FS, 0L, this);
		DependencyService.getInstance().newDependency(feeder, merge, DependencyType.FS, 0L, this);
		project.recalculate();
		CriticalChainService service = new CriticalChainService();
		assertEquals(List.of(), service.appliedBuffers(project), "nothing is applied yet");
		applyWithFullDurationBuffer(fixture);

		var buffers = service.appliedBuffers(project);
		assertEquals(2, buffers.size());
		var feeding = buffers.get(0);
		assertSame(merge, feeding.task());
		assertEquals(CriticalChainService.BufferKind.FEEDING, feeding.buffer().kind());
		assertEquals(projectTime("2026-08-20", "16:00"), feeding.start(), "eight working hours before the merge");
		assertEquals(projectTime("2026-08-21", "16:00"), feeding.end());
		var promised = buffers.get(1);
		assertSame(merge, promised.task(), "the task that finishes last carries the project buffer");
		assertEquals(CriticalChainService.BufferKind.PROJECT, promised.buffer().kind());
		assertEquals(projectTime("2026-08-24", "16:00"), promised.start());
		assertEquals(projectTime("2026-08-27", "15:00"), promised.end(), "23 working hours, nights not counted");
		assertEquals(0L, promised.buffer().consumedMillis());

		driver.setDuration(17L * HOUR);
		project.recalculate();
		byte[] before = serialize(project);
		long revision = project.getMutationState().revision();
		buffers = service.appliedBuffers(project);
		assertEquals(revision, project.getMutationState().revision());
		org.junit.jupiter.api.Assertions.assertArrayEquals(before, serialize(project));
		assertEquals(projectTime("2026-08-24", "16:00"), buffers.get(1).start(), "the promise does not move");
		assertEquals(projectTime("2026-08-27", "15:00"), buffers.get(1).end());
		assertEquals(merge.getStart(), buffers.get(0).end());
		var analysis = service.analysis(project);
		assertEquals(2L * HOUR, buffers.get(1).buffer().consumedMillis());
		assertEquals(analysis.projectBuffer(), buffers.get(1).buffer());
		assertEquals(analysis.feedingBuffers().get(merge.getUniqueId()), buffers.get(0).buffer());

		service.clear(project);
		assertEquals(List.of(), service.appliedBuffers(project));
	}

	/** Eight hours before Monday morning is Friday morning, not Thursday evening. */
	@Test
	void anAppliedFeedingBufferBeforeAWeekendStartsInTheMorning() throws Exception {
		Fixture fixture = fixture();
		Project project = fixture.project;
		NormalTask driver = datedTask(fixture, "2026-08-20", "Driver");
		NormalTask feeder = datedTask(fixture, "2026-08-20", "Feeder");
		NormalTask merge = datedTask(fixture, "2026-08-20", "Merge");
		NormalTask delivered = datedTask(fixture, "2026-08-20", "Delivered");
		driver.setDuration(16L * HOUR);
		delivered.setDuration(0L);
		DependencyService.getInstance().newDependency(driver, merge, DependencyType.FS, 0L, this);
		DependencyService.getInstance().newDependency(feeder, merge, DependencyType.FS, 0L, this);
		DependencyService.getInstance().newDependency(merge, delivered, DependencyType.FS, 0L, this);
		project.recalculate();
		assertEquals(projectTime("2026-08-24", "08:00"), merge.getStart(), "fixture");
		CriticalChainService service = applyWithFullDurationBuffer(fixture);

		var buffers = service.appliedBuffers(project);
		assertEquals(projectTime("2026-08-21", "08:00"), buffers.get(0).start());
		assertEquals(merge.getEnd(), delivered.getEnd(), "fixture");
		assertSame(delivered, buffers.get(1).task(), "the finish milestone is the end of the plan");

		feeder.setUniqueId(merge.getUniqueId());
		assertEquals(List.of(), service.appliedBuffers(project), "an ID of two tasks names neither");
	}

	@Test
	void actualFinishEditUpdatesCurrentBufferWithoutChangingBaselineOrHistory() {
		Fixture fixture = fixture();
		NormalTask task = datedTask(fixture, "2026-08-21", "Final task");
		AssignmentService.getInstance().newAssignment(task, fixture.resource, 1D, 0L, this);
		fixture.project.recalculate();
		CriticalChainService service = applyWithFullDurationBuffer(fixture);
		var baseline = service.findBaseline(fixture.project);
		assertEquals(projectTime("2026-08-21", "17:00"), baseline.projectFinishMillis());
		assertEquals(8L * HOUR, baseline.projectBufferMillis());
		assertEquals(0L, task.getActualFinish());
		assertEquals(0D, task.getPercentComplete());
		assertEquals(0L, service.analysis(fixture.project).projectBuffer().consumedMillis());

		var history = fixture.project.getOrCreateTransientDocumentState(CriticalChainBufferHistory.class,
			CriticalChainBufferHistory::new);
		var earlierPoint = new CriticalChainBufferHistory.Point(Instant.parse("2026-08-21T16:00:00Z"),
			"planner", "Planner", 0D, 0D, "GREEN", "original baseline");
		history.add(earlierPoint);
		// The date-oriented Actual Finish setter canonicalizes to the configured end-of-day.
		long actualFinish = projectTime("2026-08-24", "17:00");
		task.setActualFinish(actualFinish);
		assertEquals(actualFinish, task.getActualFinish());
		assertEquals(1D, task.getPercentComplete());

		var pending = service.prepareAnalysis(fixture.project);
		var refreshed = service.finishAnalysis(pending, pending.work().compute());
		var buffer = refreshed.projectBuffer();
		assertEquals(8L * HOUR, buffer.consumedMillis(),
			"Friday 17:00 to Monday 17:00 consumes exactly one working day, excluding the weekend and lunch");
		assertEquals(0L, buffer.remainingMillis());
		assertEquals(1D, buffer.consumptionRatio());
		assertSame(baseline, service.findBaseline(fixture.project));
		assertEquals(actualFinish, task.getActualFinish());
		assertSame(history, fixture.project.findTransientDocumentState(CriticalChainBufferHistory.class));
		assertEquals(List.of(earlierPoint), history.points());
	}

	@Test
	void projectBufferUsesProjectCalendarEvenWhenTheLatestTaskWorksAfterHours() throws Exception {
		Fixture fixture = fixture();
		NormalTask task = datedTask(fixture, "2026-08-21", "late shift");
		WorkingCalendar lateShift = WorkingCalendar.getStandardBasedInstance();
		WorkingHours hours = new WorkingHours();
		hours.setInterval(0, WorkingHours.hourTime(8), WorkingHours.hourTime(20));
		WorkDay day = new WorkDay();
		day.setWorkingHours(hours);
		lateShift.setWeekDays(day);
		task.setWorkCalendar(lateShift);
		task.setDuration(9L * HOUR);
		fixture.project.recalculate();
		CriticalChainService service = applyWithFullDurationBuffer(fixture);
		assertEquals(projectTime("2026-08-21", "17:00"), service.findBaseline(fixture.project).projectFinishMillis());

		task.setDuration(10L * HOUR);
		assertEquals(projectTime("2026-08-21", "18:00"), task.getEnd());
		assertEquals(HOUR, task.getEffectiveWorkCalendar().compare(task.getEnd(),
			service.findBaseline(fixture.project).projectFinishMillis(), false), "the task works during the new hour");
		var buffer = service.analysis(fixture.project).projectBuffer();
		assertEquals(0L, buffer.consumedMillis(), "the project clock has no working time in that hour");
		assertEquals(buffer.plannedMillis(), buffer.remainingMillis());
	}

	@Test
	void missingBaselineFinishLeavesStatusUnavailableButCanBeRepairedByApply() {
		Fixture fixture = fixture();
		NormalTask task = datedTask(fixture, "2026-08-21", "dated task");
		CriticalChainService service = applyWithFullDurationBuffer(fixture);
		var baseline = service.findBaseline(fixture.project);
		var missingFinish = new CriticalChainService.Baseline(0L, 4L * HOUR,
			baseline.bufferFraction(), baseline.criticalTaskIds(), baseline.feedingTaskStartMillis(),
			baseline.feedingBufferMillis(), baseline.allResources(), baseline.resourceIds());
		var pending = service.prepareAnalysis(fixture.project);
		var work = pending.work().compute();
		service.restoreBaseline(fixture.project, missingFinish);
		var history = fixture.project.getOrCreateTransientDocumentState(CriticalChainBufferHistory.class,
			CriticalChainBufferHistory::new);
		history.add(new CriticalChainBufferHistory.Point(Instant.parse("2026-08-01T09:00:00Z"),
			"planner", "Planner", 25D, 30D, "GREEN", "old snapshot"));
		history.recordRetraction(new CriticalChainBufferHistory.Retraction(UUID.randomUUID(),
			Instant.parse("2026-08-01T08:00:00Z"), "planner", "Planner", "historical correction"));
		var points = List.copyOf(history.points());
		var retractions = List.copyOf(history.retractions());
		fixture.project.setGroupDirty(false);
		fixture.project.getUndoController().discardAllEdits();

		assertNull(service.analysis(fixture.project), "a status read must not report a fabricated percentage");
		assertNull(service.prepareAnalysis(fixture.project));
		assertNull(service.finishAnalysis(pending, work), "an earlier background update cannot publish over invalid status");
		var proposal = service.preview(fixture.project, List.of(fixture.resource), service.findSettings(fixture.project));
		assertEquals(8L * HOUR, proposal.projectBuffer().plannedMillis(), "preview must ignore the old invalid project's 4h budget");
		assertEquals(0L, proposal.projectBuffer().consumedMillis(), "the proposed fresh baseline has no measured consumption");
		assertSame(missingFinish, service.findBaseline(fixture.project));
		assertFalse(fixture.project.isGroupDirty());
		assertFalse(fixture.project.getUndoController().canUndo());
		assertEquals(points, history.points());
		assertEquals(retractions, history.retractions());

		service.apply(fixture.project, List.of(fixture.resource), service.findSettings(fixture.project));
		assertEquals(task.getEnd(), service.findBaseline(fixture.project).projectFinishMillis());
		assertEquals(8L * HOUR, service.analysis(fixture.project).projectBuffer().plannedMillis());
		assertSame(history, fixture.project.findTransientDocumentState(CriticalChainBufferHistory.class));
		assertEquals(points, history.points(), "reapplying must not require deleting old observations");
		assertEquals(retractions, history.retractions(), "reapplying must not erase archived retractions");
	}

	@Test
	void applyRequiresExplicitEnablementAndPersistsSettings() {
		Fixture fixture = fixture();
		CriticalChainService service = new CriticalChainService();
		assertThrows(IllegalStateException.class, () -> service.apply(fixture.project, List.of(fixture.resource)));

		CriticalChainService.Settings settings = service.settings(fixture.project);
		settings.setEnabled(true);
		settings.setBufferFraction(0.4D);
		settings.setSensitivity(ResourceLevelingService.Sensitivity.HOUR);
		assertEquals(settings, service.settings(fixture.project));
		assertEquals(ResourceLevelingService.Sensitivity.HOUR, settings.copy().getSensitivity());
		assertTrue(fixture.project.getExtraFields().isEmpty(), "CCPM must not alter the legacy POD object graph");
		assertTrue(settings.isEnabled());
		assertTrue(service.requiresMpo(fixture.project));
	}

	@Test
	void applyLevelsResourceConflictsOnlyAfterCcpMIsEnabled() {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "First");
		NormalTask second = task(fixture.project, "Second");
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, fixture.resource, 1D, 0L, this);
		CriticalChainService service = new CriticalChainService();
		service.settings(fixture.project).setEnabled(true);
		service.settings(fixture.project).setLevelAssignments(false);

		CriticalChainService.Analysis result = service.apply(fixture.project, List.of(fixture.resource));

		assertTrue(second.getLevelingDelay() > 0L);
		assertTrue(result.projectBufferMillis() >= 0L);
		assertTrue(result.projectBuffer().remainingMillis() <= result.projectBuffer().plannedMillis());
		assertTrue(service.findBaseline(fixture.project) != null);
		assertEquals(CriticalChainService.BufferStatus.GREEN, result.projectBuffer().status());

		CriticalChainService.Baseline baseline = service.findBaseline(fixture.project);
		assertTrue(!baseline.allResources() && baseline.resourceIds().equals(List.of(Long.valueOf(fixture.resource.getUniqueId()))),
			"an applied CCPM plan must retain its selected-resource scope for later status analysis");
		service.restoreBaseline(fixture.project, new CriticalChainService.Baseline(
			Math.max(0L, fixture.project.getEnd() - CalendarOption.getInstance().getMillisPerDay()), baseline.projectBufferMillis(),
			baseline.bufferFraction(), baseline.criticalTaskIds(), baseline.feedingTaskStartMillis(), baseline.feedingBufferMillis()));
		CriticalChainService.Analysis refreshed = service.preview(fixture.project, List.of(fixture.resource));
		assertTrue(refreshed.projectBuffer().consumedMillis() > 0L, "The current schedule must be measured against the saved CCPM baseline");
	}

	@Test
	void clearUndoRedoRestoresScheduleAndCcpMStateTogether() {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "First");
		NormalTask second = task(fixture.project, "Second");
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, fixture.resource, 1D, 0L, this);
		CriticalChainService service = new CriticalChainService();
		service.settings(fixture.project).setEnabled(true);
		service.settings(fixture.project).setLevelAssignments(false);

		CriticalChainService.Analysis applied = service.apply(fixture.project, List.of(fixture.resource));
		assertTrue(service.analysis(fixture.project) != null,
			"status surfaces must rebuild analysis so assignment and dependency edits cannot leave a stale chain");
		assertTrue(second.getLevelingDelay() > 0L);
		CriticalChainBufferHistory history = fixture.project.getOrCreateTransientDocumentState(
			CriticalChainBufferHistory.class, CriticalChainBufferHistory::new);
		history.add(new CriticalChainBufferHistory.Point(Instant.parse("2026-10-10T09:00:00Z"),
			"planner", "Planner", 25D, 30D, "GREEN", "baseline-a"));
		history.recordRetraction(new CriticalChainBufferHistory.Retraction(UUID.randomUUID(),
			Instant.parse("2026-10-10T08:00:00Z"), "planner", "Planner", "duplicate checkpoint"));

		service.clear(fixture.project);
		assertNull(service.findSettings(fixture.project));
		assertNull(service.findBaseline(fixture.project));
		assertNull(fixture.project.findTransientDocumentState(CriticalChainBufferHistory.class),
			"clear must remove active and retracted buffer history");
		assertEquals(0L, second.getLevelingDelay());

		fixture.project.getUndoController().undo();
		assertTrue(service.findSettings(fixture.project).isEnabled());
		assertTrue(service.findBaseline(fixture.project) != null);
		assertTrue(service.findAnalysis(fixture.project) != null);
		assertTrue(second.getLevelingDelay() > 0L);
		CriticalChainBufferHistory restoredHistory = fixture.project.findTransientDocumentState(CriticalChainBufferHistory.class);
		assertNotNull(restoredHistory, "Undo must restore the buffer history container");
		assertEquals(history.points(), restoredHistory.points(), "Undo must restore active buffer observations unchanged");
		assertEquals(history.retractions(), restoredHistory.retractions(), "Undo must restore the retraction audit trail unchanged");

		fixture.project.getUndoController().redo();
		assertNull(service.findSettings(fixture.project));
		assertNull(service.findBaseline(fixture.project));
		assertNull(fixture.project.findTransientDocumentState(CriticalChainBufferHistory.class),
			"Redo must clear active and retracted buffer history again");
		assertEquals(0L, second.getLevelingDelay());
	}

	@Test
	void settingsAreDocumentScopedAndNeverChangeLegacySerialization() throws Exception {
		Fixture first = fixture();
		Fixture second = fixture();
		byte[] before = serialize(first.project);
		CriticalChainService service = new CriticalChainService();
		service.settings(first.project).setEnabled(true);

		assertTrue(service.findSettings(second.project) == null);
		org.junit.jupiter.api.Assertions.assertArrayEquals(before, serialize(first.project));
		service.forget(first.project);
		assertTrue(service.findSettings(first.project) == null);
	}

	@Test
	void previewScalesToLargeSharedResourceWithoutQuadraticExpiryScan() {
		Fixture fixture = fixture();
		for (int index = 0; index < 1000; index++) {
			NormalTask task = task(fixture.project, "Task-" + index);
			AssignmentService.getInstance().newAssignment(task, fixture.resource, 1D, 0L, this);
		}
		long started = System.nanoTime();
		CriticalChainService.Analysis analysis = new CriticalChainService().preview(fixture.project, List.of(fixture.resource));
		long elapsedMillis = (System.nanoTime() - started) / 1_000_000L;
		assertEquals(1000, analysis.criticalTaskIds().size());
		assertTrue(analysis.resourcePredecessors().values().stream().mapToInt(List::size).sum() <= 1000,
			"resource constraint edges must remain linear for fully overlapping assignments");
		// The edge count above is what proves the expiry scan stays linear. Leveling the 1000 tasks takes most of the time
		// (about 2.5 s on a 4-core Linux machine) and ran past 10 s on a busy hosted macOS runner (#2538), so this limit only
		// catches a runaway preview.
		assertTrue(elapsedMillis < 30_000L, "large shared-resource preview took " + elapsedMillis + " ms");
	}

	@Test
	void emptyAndBoundaryTasksProduceTypedSafeBuffers() {
		Fixture fixture = fixture();
		CriticalChainService service = new CriticalChainService();
		CriticalChainService.Analysis empty = service.preview(fixture.project, List.of(fixture.resource));
		assertTrue(empty.criticalTaskIds().isEmpty());
		assertTrue(empty.graphEdges().isEmpty());
		assertTrue(empty.projectBufferMillis() >= 0L);

		NormalTask milestone = task(fixture.project, "Zero milestone");
		milestone.setDuration(0L);
		milestone.setPercentComplete(1.0D);
		fixture.project.recalculate();
		CriticalChainService.Settings settings = service.settings(fixture.project);
		settings.setEnabled(true);
		CriticalChainService.Analysis boundary = service.apply(fixture.project, List.of(fixture.resource));
		assertTrue(milestone.isMilestone(), "zero duration must remain a milestone");
		assertEquals(1.0D, milestone.getPercentComplete(), 0.00001D);
		assertTrue(boundary.projectBuffer().remainingMillis() <= boundary.projectBuffer().plannedMillis());
		assertTrue(boundary.feedingBuffers().values().stream().allMatch(buffer ->
			buffer.remainingMillis() <= buffer.plannedMillis()));
		assertTrue(boundary.projectBuffer().status() instanceof CriticalChainService.BufferStatus);
		assertEquals(CriticalChainService.BufferKind.PROJECT, boundary.projectBuffer().kind());
		assertTrue(boundary.feedingBuffers().values().stream().allMatch(buffer ->
			buffer.kind() == CriticalChainService.BufferKind.FEEDING));
		assertThrows(UnsupportedOperationException.class,
			() -> boundary.criticalTaskIds().add(Long.valueOf(99L)),
			"critical task projection must be immutable");
	}

	@Test
	void typedBufferRejectsInvalidValuesAndPreservesEdgeKinds() {
		assertThrows(IllegalArgumentException.class,
			() -> new CriticalChainService.Buffer(-1L, 0L, 0L, 0D, CriticalChainService.BufferStatus.GREEN));
		assertThrows(IllegalArgumentException.class,
			() -> new CriticalChainService.Buffer(1L, 0L, 0L, Double.NaN, CriticalChainService.BufferStatus.GREEN));
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "Typed predecessor");
		NormalTask second = task(fixture.project, "Typed successor");
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, fixture.resource, 1D, 0L, this);
		CriticalChainService service = new CriticalChainService();
		CriticalChainService.Analysis analysis = service.preview(fixture.project, List.of(fixture.resource));
		assertTrue(analysis.graphEdges().stream().anyMatch(edge ->
			edge.kind() == CriticalChainService.ChainEdge.Kind.RESOURCE_CONSTRAINT));
		assertTrue(analysis.resourceBuffers().values().stream().allMatch(buffer ->
			buffer.kind() == CriticalChainService.BufferKind.RESOURCE
				&& buffer.consumedMillis() <= buffer.plannedMillis()));
	}

	@Test
	void dependencyChainKeepsTwoFeedingBuffersAtTheirOwnMerges() throws Exception {
		Fixture fixture = fixture();
		String monday = "2026-08-17";
		NormalTask driver = datedTask(fixture, monday, "Driver");
		NormalTask first = datedTask(fixture, monday, "First merge");
		NormalTask second = datedTask(fixture, monday, "Second merge");
		NormalTask early = datedTask(fixture, monday, "Early feeder");
		NormalTask late = datedTask(fixture, monday, "Late feeder");
		driver.setDuration(16L * HOUR);
		late.setDuration(4L * HOUR);
		var dependencies = DependencyService.getInstance();
		dependencies.newDependency(driver, first, DependencyType.FS, 0L, this);
		dependencies.newDependency(first, second, DependencyType.FS, 0L, this);
		dependencies.newDependency(early, first, DependencyType.FS, 0L, this);
		dependencies.newDependency(late, second, DependencyType.FS, 0L, this);
		fixture.project.recalculate();

		var baseline = applyWithFullDurationBuffer(fixture).findBaseline(fixture.project);
		assertEquals(List.of(driver.getUniqueId(), first.getUniqueId(), second.getUniqueId()), baseline.criticalTaskIds());
		assertEquals(java.util.Map.of(first.getUniqueId(), 8L * HOUR, second.getUniqueId(), 4L * HOUR),
			baseline.feedingBufferMillis());
		assertEquals(projectTime("2026-08-19", "08:00"), first.getStart());
		assertEquals(projectTime("2026-08-20", "08:00"), second.getStart());
	}

	@Test
	void applyPreservesFixedStartAndCompletedWork() throws Exception {
		Fixture fixture = fixture();
		NormalTask completed = datedTask(fixture, "2026-08-17", "Done");
		NormalTask fixed = datedTask(fixture, "2026-08-17", "Fixed");
		long start = projectTime("2026-08-20", "08:00");
		fixed.setConstraintType(com.microproject.schedule.ConstraintType.MSO);
		fixed.setConstraintDate(start);
		completed.setPercentComplete(1D);
		fixture.project.recalculate();
		assertEquals(start, fixed.getStart());
		long finish = completed.getActualFinish();

		applyWithFullDurationBuffer(fixture);
		assertEquals(com.microproject.schedule.ConstraintType.MSO, fixed.getConstraintType());
		assertEquals(start, fixed.getConstraintDate());
		assertEquals(start, fixed.getStart());
		assertEquals(1D, completed.getPercentComplete());
		assertEquals(finish, completed.getActualFinish());
	}

	@Test
	void multipleFeedingBranchesRemainSeparateFromFixedDependencies() throws Exception {
		Fixture fixture = fixture();
		NormalTask feederOne = task(fixture.project, "Feeder one");
		NormalTask feederTwo = task(fixture.project, "Feeder two");
		NormalTask critical = task(fixture.project, "Critical");
		DependencyService.getInstance().newDependency(feederOne, critical, DependencyType.FS, 0L, this);
		DependencyService.getInstance().newDependency(feederTwo, critical, DependencyType.FS, 0L, this);
		AssignmentService.getInstance().newAssignment(feederOne, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(critical, fixture.resource, 1D, 0L, this);
		CriticalChainService.Analysis analysis = new CriticalChainService().preview(fixture.project, List.of(fixture.resource));
		assertNotNull(analysis.feedingBuffers(), "feeding projection must remain separate from constraints");
		assertNotNull(analysis.resourcePredecessors(), "resource constraints must remain separate from feeding buffers");
		assertTrue(java.util.Collections.disjoint(analysis.feedingBuffers().keySet(), analysis.resourceBuffers().keySet()),
			"feeding task keys and resource IDs must not be conflated");
		assertTrue(analysis.graphEdges().stream().allMatch(edge -> edge.kind() != null));
	}

	@Test
	void resourceBufferRemainingWorkUsesGreenAmberRedThresholds() {
		Fixture fixture = fixture();
		ResourceImpl amber = fixture.resource().getResourcePool().newResourceInstance();
		amber.setName("Amber engineer");
		ResourceImpl red = fixture.resource().getResourcePool().newResourceInstance();
		red.setName("Red engineer");
		double[] progress = { 0D, 0.5D, 1D };
		ResourceImpl[] resources = { fixture.resource(), amber, red };
		for (int i = 0; i < resources.length; i++) {
			NormalTask task = task(fixture.project(), "Resource buffer " + i);
			AssignmentService.getInstance().newAssignment(task, resources[i], 1D, 0L, this);
			task.setPercentComplete(progress[i]);
		}
		CriticalChainService.Analysis analysis = new CriticalChainService().preview(fixture.project(), List.of(resources));
		CriticalChainService.Buffer green = analysis.resourceBuffers().get(Long.valueOf(fixture.resource().getUniqueId()));
		CriticalChainService.Buffer amberBuffer = analysis.resourceBuffers().get(Long.valueOf(amber.getUniqueId()));
		CriticalChainService.Buffer redBuffer = analysis.resourceBuffers().get(Long.valueOf(red.getUniqueId()));
		assertNotNull(green);
		assertNotNull(amberBuffer);
		assertNotNull(redBuffer);
		assertEquals(CriticalChainService.BufferStatus.GREEN, green.status());
		assertEquals(CriticalChainService.BufferStatus.AMBER, amberBuffer.status());
		assertEquals(CriticalChainService.BufferStatus.RED, redBuffer.status());
		assertEquals(green.plannedMillis(), green.remainingMillis());
		assertEquals(0L, redBuffer.remainingMillis());
		assertTrue(amberBuffer.remainingMillis() > 0L && amberBuffer.remainingMillis() < amberBuffer.plannedMillis());
	}

	@Test
	void supportedReportProjectsAllTypedBufferKinds() {
		CriticalChainService.Buffer project = new CriticalChainService.Buffer(100L, 0L, 100L, 0D,
			CriticalChainService.BufferStatus.GREEN, CriticalChainService.BufferKind.PROJECT);
		CriticalChainService.Buffer feeding = new CriticalChainService.Buffer(100L, 50L, 50L, .5D,
			CriticalChainService.BufferStatus.AMBER, CriticalChainService.BufferKind.FEEDING);
		CriticalChainService.Buffer resource = new CriticalChainService.Buffer(100L, 100L, 0L, 1D,
			CriticalChainService.BufferStatus.RED, CriticalChainService.BufferKind.RESOURCE);
		CriticalChainService.Analysis analysis = new CriticalChainService.Analysis(null, List.of(), 100L,
			java.util.Map.of(), project, java.util.Map.of(2L, feeding), java.util.Map.of(), List.of(), java.util.Map.of(7L, resource));
		String report = new CriticalChainReportService().toBufferCsv(analysis);
		assertTrue(report.contains("PROJECT,project") && report.contains("FEEDING,2") && report.contains("RESOURCE,7"));
	}

	@Test
	void clearReportsEditedBaselineAndUndoRestoresIt() {
		Fixture fixture = fixture();
		NormalTask task = task(fixture.project, "edited baseline");
		CriticalChainService service = new CriticalChainService();
		service.settings(fixture.project).setEnabled(true);
		service.apply(fixture.project, List.of(fixture.resource));
		long originalEnd = service.findBaseline(fixture.project).projectFinishMillis();
		task.setDuration(task.getDuration() + 86_400_000L);
		CriticalChainService.ClearResult result = service.clearWithReport(fixture.project);
		assertTrue(result.cleared());
		assertTrue(result.baselineEdited());
		assertNotNull(result.discardedBaseline());
		assertNull(service.findBaseline(fixture.project));
		fixture.project.getUndoController().undo();
		assertNotNull(service.findBaseline(fixture.project));
		assertEquals(originalEnd, service.findBaseline(fixture.project).projectFinishMillis());
	}

	/** Planned and used resource buffer come from work, whether or not a weekend lies inside the dates (#3351). */
	@ParameterizedTest
	@ValueSource(strings = { "2030-06-03", "2030-06-07" })
	void resourceBufferCountsWorkNotCalendarTime(String startDay) {
		Fixture fixture = fixture();
		NormalTask task = datedTask(fixture, startDay, "two days");
		task.setDuration(16L * HOUR);
		var assignment = AssignmentService.getInstance().newAssignment(task, fixture.resource(), 1D, 0L, this);
		fixture.project().recalculate();
		assignment.setActualWork(8L * HOUR, null);
		fixture.project().recalculate();

		assertResourceBuffer(fixture, fixture.resource(), 8L * HOUR, 4L * HOUR);
	}

	/** Each resource is charged with its own progress; units reduce work, and material has no time buffer (#3351). */
	@Test
	void resourceBufferUsesEachAssignmentsOwnWorkAndProgress() {
		Fixture fixture = fixture();
		ResourceImpl second = fixture.resource().getResourcePool().newResourceInstance();
		second.setName("second");
		ResourceImpl material = fixture.resource().getResourcePool().newResourceInstance();
		material.setName("material");
		material.setResourceType(ResourceType.MATERIAL);
		NormalTask task = datedTask(fixture, "2030-06-03", "shared");
		var first = AssignmentService.getInstance().newAssignment(task, fixture.resource(), 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(task, material, 1D, 0L, this);
		NormalTask partTime = datedTask(fixture, "2030-06-03", "part time");
		AssignmentService.getInstance().newAssignment(partTime, second, 0.5D, 0L, this);
		fixture.project().recalculate();
		first.setActualWork(first.getWork(null), null);
		fixture.project().recalculate();
		long partWork = Duration.millis(partTime.getWork(null));

		assertResourceBuffer(fixture, fixture.resource(), 4L * HOUR, 4L * HOUR);
		assertResourceBuffer(fixture, second, partWork / 2, 0L);
		assertFalse(new CriticalChainService().preview(fixture.project(), List.of(material))
			.resourceBuffers().containsKey(Long.valueOf(material.getUniqueId())));
	}

	private void assertResourceBuffer(Fixture fixture, ResourceImpl resource, long planned, long consumed) {
		CriticalChainService.Buffer buffer = new CriticalChainService().preview(fixture.project(), List.of(resource))
			.resourceBuffers().get(Long.valueOf(resource.getUniqueId()));
		assertEquals(planned, buffer.plannedMillis(), "planned");
		assertEquals(consumed, buffer.consumedMillis(), "consumed");
		assertEquals(planned - consumed, buffer.remainingMillis(), "remaining");
	}

	/** A delayed assignment that no longer overlaps makes no link, least of all a backwards one (#3352). */
	@Test
	void delayedAssignmentThatNoLongerOverlapsMakesNoResourceLink() {
		Fixture fixture = fixture();
		ResourceImpl other = fixture.resource().getResourcePool().newResourceInstance();
		other.setName("other");
		NormalTask first = datedTask(fixture, "2030-06-03", "A");
		first.setDuration(4L * HOUR);
		var delayed = AssignmentService.getInstance().newAssignment(first, fixture.resource(), 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(first, other, 1D, 0L, this);
		NormalTask second = datedTask(fixture, "2030-06-03", "B");
		AssignmentService.getInstance().newAssignment(second, fixture.resource(), 1D, 0L, this);
		fixture.project().recalculate();
		assertEquals(List.of(first.getUniqueId()), predecessorsInPreview(fixture, second), "overlapping");

		delayed.setDelay(8L * HOUR);
		first.markTaskAsNeedingRecalculation();
		fixture.project().recalculate();
		assertTrue(delayed.getStart() >= second.getEnd(), "the delayed assignment starts after B");

		assertEquals(List.of(), predecessorsInPreview(fixture, second), "B");
		assertEquals(List.of(), predecessorsInPreview(fixture, first), "A");
	}

	/** Dates that overlap do not conflict when the two calendars never work at the same time (#3352). */
	@Test
	void assignmentsOnCalendarsWithoutCommonHoursMakeNoResourceLink() throws Exception {
		Fixture fixture = fixture();
		NormalTask morning = datedTask(fixture, "2030-06-03", "morning");
		NormalTask afternoon = datedTask(fixture, "2030-06-03", "afternoon");
		morning.setWorkCalendar(shift(8, 12));
		afternoon.setWorkCalendar(shift(13, 17));
		AssignmentService.getInstance().newAssignment(morning, fixture.resource(), 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(afternoon, fixture.resource(), 1D, 0L, this);
		fixture.project().recalculate();
		assertTrue(morning.getStart() < afternoon.getEnd() && afternoon.getStart() < morning.getEnd(), "dates overlap");

		assertEquals(List.of(), predecessorsInPreview(fixture, afternoon));
		assertEquals(List.of(), predecessorsInPreview(fixture, morning));
	}

	@Test
	void resourceSweepSkipsAnAssignmentThatIsInItsSplitGap() {
		var split = new CriticalChainService.ResourceInterval(0, 1L, 0L, 30L,
			List.of(new CriticalChainService.Busy(0L, 10L), new CriticalChainService.Busy(20L, 30L)));
		var inGap = new CriticalChainService.ResourceInterval(1, 2L, 10L, 20L);
		var late = new CriticalChainService.ResourceInterval(2, 3L, 25L, 40L);

		assertEquals(List.of(new CriticalChainService.ResourceLink(0, 2, 1L, 3L)),
			CriticalChainService.resourceLinks(new CriticalChainService.ResourceConstraints(List.of(List.of(split, inGap, late)))));
	}

	/** Material and cost resources are not occupied in time (#3352). */
	@ParameterizedTest
	@ValueSource(ints = { ResourceType.MATERIAL, ResourceType.COST, ResourceType.WORK })
	void onlyWorkResourcesConstrainEachOther(int type) {
		Fixture fixture = fixture();
		fixture.resource().setResourceType(type);
		NormalTask first = datedTask(fixture, "2030-06-03", "A");
		NormalTask second = datedTask(fixture, "2030-06-03", "B");
		AssignmentService.getInstance().newAssignment(first, fixture.resource(), 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, fixture.resource(), 1D, 0L, this);
		fixture.project().recalculate();

		assertEquals(type == ResourceType.WORK ? List.of(first.getUniqueId()) : List.of(),
			predecessorsInPreview(fixture, second));
	}

	/** A split assignment occupies its resource only before and after the gap (#3352, #3366). */
	@ParameterizedTest
	@ValueSource(strings = { "2030-06-04", "2030-06-05" })
	void splitAssignmentConstrainsOnlyWorkOutsideItsGap(String day) {
		Fixture fixture = fixture();
		NormalTask split = datedTask(fixture, "2030-06-03", "A");
		split.setDuration(16L * HOUR);
		AssignmentService.getInstance().newAssignment(split, fixture.resource(), 1D, 0L, this);
		NormalTask other = datedTask(fixture, "2030-06-03", "B");
		AssignmentService.getInstance().newAssignment(other, fixture.resource(), 1D, 0L, this);
		split.split(this, projectTime("2030-06-04", "08:00"), projectTime("2030-06-05", "08:00"));
		other.setScheduleConstraintAndUpdate(ConstraintType.Kind.SNET, projectTime(day, "08:00"));
		fixture.project().recalculate();
		assertEquals(projectTime("2030-06-05", "17:00"), split.getEnd());
		assertEquals(projectTime(day, "08:00"), other.getStart());

		long splitStart = split.getStart(), splitEnd = split.getEnd(), otherStart = other.getStart(), otherEnd = other.getEnd();
		var gaps = List.copyOf(split.getTaskSplitIntervals());
		assertEquals(day.equals("2030-06-04") ? List.of() : List.of(split.getUniqueId()),
			predecessorsInPreview(fixture, other));
		assertEquals(splitStart, split.getStart());
		assertEquals(splitEnd, split.getEnd());
		assertEquals(otherStart, other.getStart());
		assertEquals(otherEnd, other.getEnd());
		assertEquals(gaps, split.getTaskSplitIntervals(), "preview must not mutate the split");
	}

	/** Applying and analyzing in the background keep the task dependencies and agree with each other (#3352). */
	@Test
	void applyKeepsTaskDependenciesAndBackgroundAnalysisMatches() throws Exception {
		Fixture fixture = fixture();
		NormalTask first = datedTask(fixture, "2030-06-03", "A");
		NormalTask second = datedTask(fixture, "2030-06-03", "B");
		NormalTask third = datedTask(fixture, "2030-06-03", "C");
		AssignmentService.getInstance().newAssignment(first, fixture.resource(), 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, fixture.resource(), 1D, 0L, this);
		var dependency = DependencyService.getInstance().newDependency(second, third, DependencyType.FS, 0L, this);
		fixture.project().recalculate();
		assertEquals(List.of(first.getUniqueId()), predecessorsInPreview(fixture, second), "A and B overlap");
		long secondBefore = second.getStart(), thirdBefore = third.getStart();

		CriticalChainService service = applyWithFullDurationBuffer(fixture);
		long secondAfter = second.getStart(), thirdAfter = third.getStart();
		var baseline = service.findBaseline(fixture.project());

		assertEquals(List.of(dependency), List.copyOf(third.getPredecessorList()));
		assertEquals(List.of(), List.copyOf(second.getPredecessorList()), "resource constraints are not dependencies");
		var expected = service.analysis(fixture.project());
		var pending = service.prepareAnalysis(fixture.project());
		var actual = service.finishAnalysis(pending, pending.work().compute());
		assertEquals(expected.resourcePredecessors(), actual.resourcePredecessors());
		assertEquals(expected.graphEdges(), actual.graphEdges());
		assertEquals(expected.criticalTaskIds(), actual.criticalTaskIds());

		fixture.project().getUndoController().undo();
		assertEquals(secondBefore, second.getStart());
		assertEquals(thirdBefore, third.getStart());
		assertNull(service.findBaseline(fixture.project()));
		assertEquals(List.of(dependency), List.copyOf(third.getPredecessorList()));
		assertEquals(List.of(), List.copyOf(second.getPredecessorList()));
		fixture.project().getUndoController().redo();
		assertEquals(secondAfter, second.getStart());
		assertEquals(thirdAfter, third.getStart());
		assertEquals(baseline, service.findBaseline(fixture.project()));
		assertEquals(List.of(dependency), List.copyOf(third.getPredecessorList()));
		assertEquals(List.of(), List.copyOf(second.getPredecessorList()));
	}

	private static List<Long> predecessorsInPreview(Fixture fixture, NormalTask task) {
		return new CriticalChainService().preview(fixture.project(), List.of(fixture.resource()))
			.resourcePredecessors().getOrDefault(Long.valueOf(task.getUniqueId()), List.of());
	}

	private static WorkingCalendar shift(int from, int to) throws Exception {
		WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
		WorkingHours hours = new WorkingHours();
		hours.setInterval(0, WorkingHours.hourTime(from), WorkingHours.hourTime(to));
		WorkDay day = new WorkDay();
		day.setWorkingHours(hours);
		calendar.setWeekDays(day);
		return calendar;
	}

	private Fixture fixture() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("ccpm-test", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		ResourceImpl resource = pool.newResourceInstance();
		resource.setName("Engineer");
		return new Fixture(project, resource);
	}

	private NormalTask task(Project project, String name) {
		NormalTask task = new NormalTask(project);
		task.setName(name);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(CalendarOption.getInstance().getMillisPerDay());
		return task;
	}

	private NormalTask datedTask(Fixture fixture, String day, String name) {
		long start = projectTime(day, "08:00");
		fixture.project.setStart(start);
		fixture.project.setStartConstraint(start);
		NormalTask task = (NormalTask) fixture.project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.getCurrentSchedule().setStart(start);
		task.setDuration(8L * HOUR);
		fixture.project.recalculate();
		return task;
	}

	private static long projectTime(String day, String time) {
		// The scheduler represents project-clock fields on a UTC-backed axis.
		return Instant.parse(day + "T" + time + ":00Z").toEpochMilli();
	}

	private static CriticalChainService applyWithFullDurationBuffer(Fixture fixture) {
		CriticalChainService service = new CriticalChainService();
		service.settings(fixture.project).setEnabled(true);
		service.settings(fixture.project).setBufferFraction(1D);
		service.apply(fixture.project, List.of(fixture.resource));
		return service;
	}

	private static byte[] serialize(Project project) throws Exception {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
			out.writeObject(project);
		}
		return bytes.toByteArray();
	}

	private record Fixture(Project project, ResourceImpl resource) { }
	@ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = {"UI_EMPTY", "ALL", "EXPLICIT"})
	void ccpmClearResourceSelectionStillAppliesThePreview(String scope) {
		Fixture f = fixture();
		NormalTask first = datedTask(f, "2030-06-03", "First");
		NormalTask second = datedTask(f, "2030-06-03", "Second");
		AssignmentService.getInstance().newAssignment(first, f.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, f.resource, 1D, 0L, this);
		f.project.recalculate();
		CriticalChainService s = new CriticalChainService();
		CriticalChainService.Settings settings = s.settings(f.project);
		settings.setEnabled(true);
		settings.setLevelAssignments(false);
		long originalFirst = first.getStart(), originalSecond = second.getStart();
		CriticalChainService.Analysis before = s.preview(f.project, null, settings);
		int changes = before.levelingPlan().changes().size();
		assertTrue(changes > 0);
		assertEquals(originalFirst, first.getStart(), "preview must not change the live schedule");
		assertEquals(originalSecond, second.getStart(), "preview must not change the live schedule");
		var list = scope.equals("UI_EMPTY") ? List.<ResourceImpl>of() : scope.equals("ALL") ? null : List.of(f.resource);
		var after = s.apply(f.project, list, settings);
		var baseline = s.findBaseline(f.project);
		assertEquals(changes, after.levelingPlan().changes().size(), "Apply should apply what Preview said");
		assertEquals(0L, first.getLevelingDelay());
		assertEquals(8L * HOUR, second.getLevelingDelay());
		assertEquals(projectTime("2030-06-04", "08:00"), second.getStart());
		assertEquals(before.resourcePredecessors(), after.resourcePredecessors());
		assertEquals(!scope.equals("EXPLICIT"), baseline.allResources());
		f.project.getUndoController().undo();
		assertEquals(originalSecond, second.getStart());
		assertNull(s.findBaseline(f.project));
		f.project.getUndoController().redo();
		assertEquals(projectTime("2030-06-04", "08:00"), second.getStart());
		assertEquals(baseline, s.findBaseline(f.project));
	}

	@Test
	void ccpmExplicitResourceSelectionDoesNotLevelOtherResources() {
		Fixture f = fixture();
		ResourceImpl other = f.project.getResourcePool().newResourceInstance();
		other.setName("Other");
		NormalTask first = datedTask(f, "2030-06-03", "First");
		NormalTask second = datedTask(f, "2030-06-03", "Second");
		NormalTask third = datedTask(f, "2030-06-03", "Third");
		NormalTask fourth = datedTask(f, "2030-06-03", "Fourth");
		AssignmentService.getInstance().newAssignment(first, f.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, f.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(third, other, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(fourth, other, 1D, 0L, this);
		f.project.recalculate();
		CriticalChainService service = new CriticalChainService();
		var settings = service.settings(f.project);
		settings.setEnabled(true);
		settings.setLevelAssignments(false);
		var branch = List.of(f.resource);
		assertEquals(2, service.preview(f.project, null, settings).levelingPlan().changes().size());
		assertEquals(1, service.preview(f.project, branch, settings).levelingPlan().changes().size());
		assertEquals(1, service.apply(f.project, branch, settings).levelingPlan().changes().size());
		assertEquals(0L, third.getLevelingDelay());
		assertEquals(0L, fourth.getLevelingDelay());
		assertFalse(service.findBaseline(f.project).allResources());
		assertEquals(List.of(f.resource.getUniqueId()), service.findBaseline(f.project).resourceIds());
	}

	@Test
	void ccpmEmptyResourceSelectionLeavesUnassignedTasksAlone() {
		Fixture f = fixture();
		NormalTask only = datedTask(f, "2030-06-03", "Only");
		CriticalChainService service = new CriticalChainService();
		var settings = service.settings(f.project);
		settings.setEnabled(true);
		long start = only.getStart(), finish = only.getEnd();
		assertFalse(service.preview(f.project, null, settings).levelingPlan().hasChanges());
		var result = service.apply(f.project, List.of(), settings);
		assertFalse(result.levelingPlan().hasChanges());
		assertEquals(start, only.getStart());
		assertEquals(finish, only.getEnd());
		assertTrue(result.resourcePredecessors().isEmpty());
		assertTrue(service.findBaseline(f.project).allResources());
	}

	@Test
	void ccpmReanalysisKeepsAnUnavailableScopedResourceEmptyRatherThanApplyingAll() {
		Fixture f = fixture();
		NormalTask first = datedTask(f, "2030-06-03", "First");
		NormalTask second = datedTask(f, "2030-06-03", "Second");
		AssignmentService.getInstance().newAssignment(first, f.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, f.resource, 1D, 0L, this);
		f.project.recalculate();
		CriticalChainService service = new CriticalChainService();
		var settings = service.settings(f.project);
		settings.setEnabled(true);
		settings.setLevelAssignments(false);
		assertTrue(service.preview(f.project, null, settings).levelingPlan().hasChanges());
		var scoped = new CriticalChainService.Baseline(f.project.getEnd(), 0L, settings.getBufferFraction(),
			List.of(first.getUniqueId(), second.getUniqueId()), java.util.Map.of(), java.util.Map.of(),
			false, List.of(Long.MAX_VALUE));
		service.restoreBaseline(f.project, scoped);
		long start = second.getStart(), delay = second.getLevelingDelay();
		var sync = service.analysis(f.project);
		assertNotNull(sync);
		assertFalse(sync.levelingPlan().hasChanges());
		assertTrue(sync.resourcePredecessors().isEmpty());
		var pending = service.prepareAnalysis(f.project);
		assertNotNull(pending);
		var async = service.finishAnalysis(pending, pending.work().compute());
		assertNotNull(async);
		assertFalse(async.levelingPlan().hasChanges());
		assertTrue(async.resourcePredecessors().isEmpty());
		assertEquals(start, second.getStart());
		assertEquals(delay, second.getLevelingDelay());
		assertEquals(scoped, service.findBaseline(f.project));
	}

	@Test
	void generationsFollowReapplyClearAndUndoEvenWithoutLevelingChanges() {
		var fixture = fixture();
		var task = datedTask(fixture, "2030-06-03", "Original");
		var p = fixture.project;
		var service = new CriticalChainService();
		var disabled = new CriticalChainService.Settings();
		disabled.setEnabled(false);
		assertThrows(IllegalStateException.class, () -> service.apply(p, null, disabled));
		service.settings(p).setEnabled(true);
		service.preview(p, null);
		assertNull(PlanGenerations.read(p).active());
		service.apply(p, null);
		var first = PlanGenerations.read(p).active();
		var point = new CriticalChainBufferHistory.Point(java.time.Instant.EPOCH, "test", "test",
			0, 0, "GREEN", "baseline");
		new CriticalChainBufferHistoryService().record(p, point);
		task.setName("Changed");
		task.setId(7L);
		long actualFinish = projectTime("2030-06-04", "17:00");
		task.setActualFinish(actualFinish);
		long revisionBeforeReplay = p.getMutationState().revision();
		var replay = service.reconstructHistory(p);
		assertEquals(actualFinish, replay.points().getFirst().observedAt().toEpochMilli());
		assertEquals(revisionBeforeReplay, p.getMutationState().revision());
		service.apply(p, null);
		var second = PlanGenerations.read(p);
		assertFalse(first.id().equals(second.active().id()));
		assertEquals("Original", first.activities().get(task.getUniqueId()).name());
		assertEquals("Changed", second.active().activities().get(task.getUniqueId()).name());
		assertEquals(actualFinish, second.archived().getFirst().actuals().get(task.getUniqueId()).finish());
		assertEquals(projectTime("2030-06-03", "17:00"), first.activities().get(task.getUniqueId()).finish());
		assertEquals(List.of(point), second.archived().getFirst().observations());
		assertTrue(second.snapshot(p).observations().isEmpty());
		p.getUndoController().undo();
		assertEquals(first, PlanGenerations.read(p).active());
		assertEquals(List.of(point), PlanGenerations.read(p).snapshot(p).observations());
		p.getUndoController().redo();
		assertEquals(second, PlanGenerations.read(p));
		service.clear(p);
		var cleared = PlanGenerations.read(p);
		assertNull(cleared.active());
		assertEquals(2, cleared.archived().size());
		p.getUndoController().undo();
		assertEquals(second, PlanGenerations.read(p));
		p.getUndoController().redo();
		assertEquals(cleared, PlanGenerations.read(p));
	}
}

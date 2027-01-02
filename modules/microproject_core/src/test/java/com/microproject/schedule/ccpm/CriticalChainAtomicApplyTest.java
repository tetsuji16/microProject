/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.schedule.ccpm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.undo.DataFactoryUndoController;

/** Applying a CCPM plan is one command: it commits whole, or it leaves the documents as they were. */
class CriticalChainAtomicApplyTest {
	private enum Fault { BEFORE, INTERRUPT, EXCEPTION }

	private final CriticalChainService service = new CriticalChainService();
	private final DataFactoryUndoController undo = new DataFactoryUndoController();
	private final ResourcePool pool = ResourcePool.createRourcePool("atomic", undo);
	private final Project project = project(undo);
	private final Project related = project(new DataFactoryUndoController());
	private final ResourceImpl resource = pool.newResourceInstance();
	/** Runs on the first read of the schedule once the condition holds. Static: a restore rewinds fields. */
	private static Runnable fault;
	private static BooleanSupplier faultWhen;

	@BeforeEach
	void disarm() {
		fault = null;
		faultWhen = () -> service.findSettings(project) != null;
	}

	private Project project(DataFactoryUndoController history) {
		Project result = Project.createProject(pool, history);
		result.initialize(false, false);
		return result;
	}

	private final class FaultingTask extends NormalTask {
		private static final long serialVersionUID = 1L;
		private FaultingTask() { super(project); }
		@Override public long getEnd() {
			Runnable action = fault;
			if (action != null && faultWhen.getAsBoolean()) {
				fault = null;
				action.run();
			}
			return super.getEnd();
		}
	}

	private NormalTask task(Project owner, NormalTask task, String name) {
		task.setName(name);
		owner.connectTask(task);
		owner.getSchedulingAlgorithm().addObject(task);
		task.getCurrentSchedule().setStart(owner.getStart());
		task.setDuration(CalendarOption.getInstance().getMillisPerDay());
		return task;
	}

	private List<NormalTask> plan(boolean conflict) {
		NormalTask first = task(project, new FaultingTask(), "First");
		NormalTask second = task(project, new NormalTask(project), "Second");
		AssignmentService.getInstance().newAssignment(first, resource, 1D, 0L, this);
		if (conflict) AssignmentService.getInstance().newAssignment(second, resource, 1D, 0L, this);
		task(related, new NormalTask(related), "Elsewhere");
		undo.clear();
		return List.of(first, second);
	}

	private static CriticalChainService.Settings enabled() {
		var settings = new CriticalChainService.Settings();
		settings.setEnabled(true);
		return settings;
	}

	private List<?> state(List<NormalTask> tasks) {
		return Arrays.asList(tasks.stream().map(task -> List.of(task.getStart(), task.getEnd(), task.getLevelingDelay())).toList(),
			service.findSettings(project) == null, service.findBaseline(project), service.findAnalysis(project),
			PlanGenerations.read(project), undo.canUndo(), project.getMutationState().revision(),
			project.isGroupDirty(), related.getMutationState().revision(), related.isGroupDirty());
	}

	@ParameterizedTest
	@CsvSource({
		"true,true,BEFORE", "true,true,INTERRUPT", "true,true,EXCEPTION",
		"true,false,BEFORE", "true,false,INTERRUPT", "true,false,EXCEPTION",
		"false,true,BEFORE", "false,true,INTERRUPT", "false,true,EXCEPTION",
		"false,false,BEFORE", "false,false,INTERRUPT", "false,false,EXCEPTION"
	})
	void aFailedApplyChangesNothingAndTheNextOneIsOneUndoStep(boolean conflict, boolean proposal, Fault kind) {
		List<NormalTask> tasks = plan(conflict);
		var shown = proposal ? service.prepareProposal(project, null, enabled()) : null;
		List<?> before = state(tasks);
		AtomicInteger announced = new AtomicInteger();
		project.addScheduleListener(event -> announced.incrementAndGet());
		related.addScheduleListener(event -> announced.incrementAndGet());
		if (kind == Fault.INTERRUPT) fault = () -> Thread.currentThread().interrupt();
		if (kind == Fault.EXCEPTION) fault = () -> { throw new IllegalArgumentException("injected"); };
		if (kind == Fault.BEFORE) Thread.currentThread().interrupt();
		try {
			Class<? extends RuntimeException> expected = kind == Fault.EXCEPTION ? RuntimeException.class : CancellationException.class;
			assertThrows(expected, () -> {
				if (proposal) service.applyProposal(project, shown);
				else service.apply(project, null, enabled());
			});
		} finally {
			Thread.interrupted();
		}
		assertEquals(before, state(tasks));
		assertEquals(0, announced.get(), "a taken back plan is not announced");

		service.applyProposal(project, service.prepareProposal(project, null, enabled()));
		assertEquals(conflict, tasks.stream().anyMatch(task -> task.getLevelingDelay() > 0L));
		var baseline = service.findBaseline(project);
		var generations = PlanGenerations.read(project);
		assertNotNull(baseline);
		assertNotNull(generations.active());
		undo.undo();
		assertEquals(before.subList(0, 6), state(tasks).subList(0, 6));
		assertFalse(undo.canUndo(), "one apply is one Undo step");
		undo.redo();
		assertEquals(baseline, service.findBaseline(project));
		assertEquals(generations, PlanGenerations.read(project));
		assertFalse(undo.canRedo());
	}

	/** Fails after the command has done everything, including settling the schedule, but has not committed. */
	private AtomicReference<List<?>> failBeforeCommit(Project owner, List<NormalTask> tasks) {
		var reached = new AtomicReference<List<?>>();
		fault = () -> assertTrue(owner.afterCurrentScheduleSettlement(() -> {
			reached.set(Arrays.asList(delays(tasks), service.findBaseline(owner), PlanGenerations.read(owner)));
			throw new IllegalArgumentException("late");
		}), "the read is inside the command");
		return reached;
	}

	private static List<Long> delays(List<NormalTask> tasks) {
		return tasks.stream().map(NormalTask::getLevelingDelay).toList();
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void aFailureAfterTheDatesMovedAndThePlanWasRecordedChangesNothing(boolean proposal) {
		List<NormalTask> tasks = plan(true);
		var shown = proposal ? service.prepareProposal(project, null, enabled()) : null;
		List<?> before = state(tasks);
		AtomicInteger announced = new AtomicInteger();
		project.addScheduleListener(event -> announced.incrementAndGet());
		var reached = failBeforeCommit(project, tasks);
		assertThrows(RuntimeException.class, () -> {
			if (proposal) service.applyProposal(project, shown);
			else service.apply(project, null, enabled());
		});
		assertNotNull(reached.get(), "the failure was injected after settling");
		assertTrue(((List<?>) reached.get().get(0)).stream().anyMatch(delay -> (Long) delay > 0L), "dates had moved");
		assertNotNull(reached.get().get(1), "the baseline was in the document");
		assertNotNull(((PlanGenerations) reached.get().get(2)).active(), "the generation was in the document");
		assertEquals(before, state(tasks));
		assertEquals(0, announced.get());
	}

	@Test
	void aFailedReapplyKeepsTheAppliedPlanAndItsRecordedHistory() {
		List<NormalTask> tasks = plan(true);
		service.apply(project, null, enabled());
		var history = project.getOrCreateTransientDocumentState(CriticalChainBufferHistory.class, CriticalChainBufferHistory::new);
		history.add(new CriticalChainBufferHistory.Point(Instant.EPOCH, "id", "name", 10D, 20D, "GREEN", "baseline"));
		var points = history.points();
		var baseline = service.findBaseline(project);
		var generations = PlanGenerations.read(project);
		var changed = enabled();
		changed.setBufferFraction(0.25D);
		// A new conflict, so that the next apply has dates to move.
		NormalTask added = task(project, new NormalTask(project), "Added");
		AssignmentService.getInstance().newAssignment(added, resource, 1D, 0L, this);
		project.recalculate();
		undo.clear();
		var all = List.of(tasks.get(0), tasks.get(1), added);
		List<?> before = state(all);
		faultWhen = () -> service.findSettings(project).getBufferFraction() == 0.25D;
		var reached = failBeforeCommit(project, all);
		assertThrows(RuntimeException.class, () -> service.apply(project, null, changed));
		assertNotNull(reached.get(), "the failure was injected after settling");
		assertFalse(generations.equals(reached.get().get(2)), "the next generation was in the document");
		assertEquals(before, state(all));
		assertEquals(enabled().getBufferFraction(), service.findSettings(project).getBufferFraction());
		assertEquals(baseline, service.findBaseline(project));
		assertEquals(generations, PlanGenerations.read(project));
		assertEquals(points, project.findTransientDocumentState(CriticalChainBufferHistory.class).points());
		assertFalse(undo.canUndo(), "the failed apply left no Undo step");
	}

	@Test
	void aLinkedDocumentThatThePlanReachesIsRestoredOnFailureAndUndoneInOneStep() {
		List<NormalTask> tasks = plan(true);
		pool.addProject(project);
		pool.addProject(related);
		NormalTask linked = task(related, new NormalTask(related), "Linked");
		linked.setPriority(100);
		AssignmentService.getInstance().newAssignment(linked, resource, 1D, 0L, this);
		project.recalculate();
		related.recalculate();
		undo.clear();
		related.getUndoController().clear();
		project.setGroupDirty(false);
		related.setGroupDirty(false);
		List<?> before = state(tasks);
		List<?> relatedBefore = related(linked);
		var reached = failBeforeCommit(project, List.of(linked));
		assertThrows(RuntimeException.class, () -> service.apply(project, null, enabled()));
		assertTrue((Long) ((List<?>) reached.get().get(0)).get(0) > 0L, "the plan reached the linked document");
		assertEquals(before, state(tasks));
		assertEquals(relatedBefore, related(linked));

		service.apply(project, null, enabled());
		assertTrue(linked.getLevelingDelay() > 0L);
		undo.undo();
		assertFalse(undo.canUndo(), "one apply is one Undo step");
		assertEquals(relatedBefore.subList(0, 3), related(linked).subList(0, 3));
	}

	private List<?> related(NormalTask linked) {
		return List.of(linked.getStart(), linked.getEnd(), linked.getLevelingDelay(), related.isGroupDirty(),
			related.getMutationState().revision(), related.getUndoController().canUndo());
	}

	@Test
	void aClearThatFailsBeforeTheCommitChangesNothingAndTheNextOneIsOneUndoStep() {
		List<NormalTask> tasks = plan(true);
		service.apply(project, null, enabled());
		undo.clear();
		var baseline = service.findBaseline(project);
		var generations = PlanGenerations.read(project);
		List<?> before = state(tasks);
		AtomicInteger announced = new AtomicInteger();
		project.addScheduleListener(event -> announced.incrementAndGet());
		faultWhen = () -> true;
		var reached = failBeforeCommit(project, tasks);
		assertThrows(RuntimeException.class, () -> service.clearWithReport(project));
		assertEquals(Arrays.asList(List.of(0L, 0L), null), reached.get().subList(0, 2), "the clear had happened");
		assertEquals(before, state(tasks));
		assertEquals(generations, PlanGenerations.read(project));
		assertEquals(0, announced.get());

		assertTrue(service.clearWithReport(project).cleared());
		assertNull(service.findBaseline(project));
		undo.undo();
		assertFalse(undo.canUndo(), "one clear is one Undo step");
		assertEquals(before.get(0), state(tasks).get(0));
		assertEquals(baseline, service.findBaseline(project));
		assertEquals(generations, PlanGenerations.read(project));
	}

	@Test
	void aFailingObserverDoesNotTakeBackTheCommittedClear() {
		List<NormalTask> tasks = plan(true);
		service.apply(project, null, enabled());
		undo.clear();
		project.addScheduleListener(event -> { throw new IllegalArgumentException("observer"); });
		var notice = assertThrows(CriticalChainService.CommittedPlanNoticeException.class,
			() -> service.clearWithReport(project));
		assertEquals("observer", notice.getCause().getMessage());
		assertTrue(notice.cleared().cleared());
		assertNull(notice.applied());
		assertNull(service.findBaseline(project));
		assertEquals(List.of(0L, 0L), delays(tasks));
		assertTrue(undo.canUndo());
	}

	@Test
	void aFailingObserverDoesNotTakeBackTheCommittedPlan() {
		List<NormalTask> tasks = plan(true);
		AtomicInteger announced = new AtomicInteger();
		project.addScheduleListener(event -> {
			announced.incrementAndGet();
			assertNotNull(service.findBaseline(project), "observers see the whole plan");
			throw new IllegalArgumentException("observer");
		});
		var notice = assertThrows(CriticalChainService.CommittedPlanNoticeException.class,
			() -> service.apply(project, null, enabled()));
		assertEquals("observer", notice.getCause().getMessage());
		assertEquals(service.findAnalysis(project), notice.applied());
		assertTrue(announced.get() > 0);
		assertTrue(tasks.get(1).getLevelingDelay() > 0L || tasks.get(0).getLevelingDelay() > 0L);
		assertNotNull(service.findBaseline(project));
		assertNotNull(PlanGenerations.read(project).active());
		assertTrue(undo.canUndo());
	}
}

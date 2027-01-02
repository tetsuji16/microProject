/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.schedule.ccpm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ScheduleTrial;
import com.microproject.undo.DataFactoryUndoController;

/** The comparison shows the dates that applying the same proposal gives, and leaves the document alone. */
class CriticalChainMovementsTest {
	private static final long HOUR = 3_600_000L;
	private final CriticalChainService service = new CriticalChainService();
	private final DataFactoryUndoController undo = new DataFactoryUndoController();
	private final ResourcePool pool = ResourcePool.createRourcePool("movements", undo);
	private final Project project = Project.createProject(pool, undo);
	private final AtomicInteger announced = new AtomicInteger();

	private NormalTask task(String name) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.setDuration(8L * HOUR);
		return task;
	}

	private List<NormalTask> conflictWithFollower() throws Exception {
		project.initialize(false, false);
		ResourceImpl engineer = pool.newResourceInstance();
		NormalTask first = task("First"), second = task("Second"), follower = task("Follower"), free = task("Free");
		AssignmentService.getInstance().newAssignment(first, engineer, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, engineer, 1D, 0L, this);
		DependencyService.getInstance().newDependency(second, follower, DependencyType.FS, 0L, this);
		project.recalculate();
		undo.clear();
		project.addScheduleListener(event -> announced.incrementAndGet());
		project.addObjectListener(event -> announced.incrementAndGet());
		return List.of(first, second, follower, free);
	}

	private static CriticalChainService.Settings settings(boolean splits) {
		var settings = new CriticalChainService.Settings();
		settings.setEnabled(true);
		settings.setAllowTaskSplits(splits);
		return settings;
	}

	private List<?> state() {
		return Arrays.asList(project.getTaskList().stream().map(task -> List.of(task.getStart(), task.getEnd())).toList(),
			service.findBaseline(project), service.findSettings(project) == null, project.getMutationState().revision(),
			project.isGroupDirty(), undo.canUndo(), undo.canRedo());
	}

	@Test
	void theProposalReportsTheChainAndBufferThatApplyFixes() throws Exception {
		project.initialize(false, false);
		ResourceImpl engineer = pool.newResourceInstance();
		NormalTask first = (NormalTask) project.createLocalTaskNode(null).getImpl();
		first.setName("First");
		first.setDuration(32L * HOUR);
		NormalTask second = task("Second"), third = task("Third");
		first.setPriority(900);
		AssignmentService.getInstance().newAssignment(first, engineer, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, engineer, 1D, 0L, this);
		DependencyService.getInstance().newDependency(second, third, DependencyType.FS, 0L, this);
		project.recalculate();
		undo.clear();
		var proposal = service.prepareProposal(project, null, settings(false));
		List<?> before = state();

		var applied = service.movements(project, proposal).applied();
		assertEquals(applied, service.appliedAnalysis(project, proposal));
		assertEquals(before, state());
		// Third joins the chain only once Second has moved behind First: half of 32 + 8 + 8 h.
		assertEquals(3, applied.criticalTaskIds().size());
		assertEquals(24L * HOUR, applied.projectBufferMillis());
		assertEquals(24L * HOUR, applied.projectBuffer().plannedMillis());
		assertEquals(0L, applied.projectBuffer().consumedMillis());

		service.applyProposal(project, proposal);
		assertEquals(24L * HOUR, service.findBaseline(project).projectBufferMillis());
		assertEquals(applied.criticalTaskIds(), service.findBaseline(project).criticalTaskIds());
		assertThrows(CriticalChainService.StaleProposalException.class, () -> service.appliedAnalysis(project, proposal));
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void movementsEqualTheAppliedDatesAndChangeNothing(boolean splits) throws Exception {
		List<NormalTask> tasks = conflictWithFollower();
		var proposal = service.prepareProposal(project, null, settings(splits));
		List<?> before = state();

		var movements = service.movements(project, proposal).movements();
		assertEquals(before, state());
		assertEquals(movements, service.movements(project, proposal).movements(), "a trial leaves the proposal usable");
		assertEquals(0, announced.get());

		var direct = movements.stream().filter(CriticalChainService.Movement::direct).toList();
		assertEquals(1, direct.size());
		assertTrue(direct.getFirst().moved());
		var follower = movements.stream().filter(row -> row.task() == tasks.get(2)).findFirst().orElseThrow();
		assertFalse(follower.direct());
		assertEquals(direct.getFirst().task() == tasks.get(1), follower.moved());
		assertFalse(movements.stream().filter(row -> row.task() == tasks.get(3)).findFirst().orElseThrow().moved());

		assertTrue(service.isCurrent(project, proposal));
		service.applyProposal(project, proposal);
		for (var row : movements) {
			assertEquals(row.proposedStart(), row.task().getStart(), row.task().getName());
			assertEquals(row.proposedFinish(), row.task().getEnd(), row.task().getName());
		}
		assertFalse(service.isCurrent(project, proposal), "a proposal is applied once");
		assertThrows(CriticalChainService.StaleProposalException.class, () -> service.movements(project, proposal));
		undo.undo();
		assertEquals(before.subList(0, 3), state().subList(0, 3));
		assertFalse(undo.canUndo());
	}

	@Test
	void aChangedDocumentMakesTheComparisonStale() throws Exception {
		List<NormalTask> tasks = conflictWithFollower();
		var proposal = service.prepareProposal(project, null, settings(false));
		tasks.getFirst().setDuration(16L * HOUR);
		project.recalculate();
		assertFalse(service.isCurrent(project, proposal));
		assertThrows(CriticalChainService.StaleProposalException.class, () -> service.movements(project, proposal));
	}

	@Test
	void aTrialThatFailsAlsoPutsTheDocumentBack() throws Exception {
		NormalTask first = conflictWithFollower().getFirst();
		List<?> before = state();
		assertThrows(IllegalArgumentException.class, () -> ScheduleTrial.evaluate(project, () -> {
			first.setDuration(40L * HOUR);
			project.recalculate();
			throw new IllegalArgumentException("injected");
		}, () -> null));
		assertEquals(before, state());
		long longer = ScheduleTrial.evaluate(project, () -> {
			first.setDuration(40L * HOUR);
			project.recalculate();
		}, first::getEnd);
		assertTrue(longer > first.getEnd());
		assertEquals(before, state());
		assertEquals(0, announced.get());
	}
}

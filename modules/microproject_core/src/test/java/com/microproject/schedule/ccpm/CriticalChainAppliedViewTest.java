/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.schedule.ccpm;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

import com.microproject.node.model.NodeModel;

/**
 * While a plan is applied, the monitoring analysis keeps to it (#4315). First (32 h) and Second (8 h) share one
 * engineer and Third (8 h) follows Second, so the fixed chain is all three, the project buffer is half of 48 h and
 * First to Second is a resource constraint only.
 */
class CriticalChainAppliedViewTest {
	private static final long HOUR = 3_600_000L;
	private final CriticalChainService service = new CriticalChainService();
	private final DataFactoryUndoController undo = new DataFactoryUndoController();
	private final ResourcePool pool = ResourcePool.createRourcePool("applied-view", undo);
	private final Project project = Project.createProject(pool, undo);
	private NormalTask first, second, third;

	private NormalTask task(String name, long hours) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.setDuration(hours * HOUR);
		return task;
	}

	private void build() throws Exception {
		project.initialize(false, false);
		ResourceImpl engineer = pool.newResourceInstance();
		first = task("First", 32L);
		second = task("Second", 8L);
		third = task("Third", 8L);
		first.setPriority(900);
		AssignmentService.getInstance().newAssignment(first, engineer, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, engineer, 1D, 0L, this);
		DependencyService.getInstance().newDependency(second, third, DependencyType.FS, 0L, this);
		project.recalculate();
	}

	private NormalTask feeder() throws Exception {
		NormalTask feeder = task("Feeder", 8L);
		DependencyService.getInstance().newDependency(feeder, third, DependencyType.FS, 0L, this);
		project.recalculate();
		return feeder;
	}

	private void apply() {
		service.settings(project).setEnabled(true);
		service.apply(project, null);
	}

	private static List<Long> ids(NormalTask... tasks) {
		return java.util.Arrays.stream(tasks).map(NormalTask::getUniqueId).toList();
	}

	private CriticalChainService.ChainEdge resource(NormalTask from, NormalTask to) {
		return new CriticalChainService.ChainEdge(from.getUniqueId(), to.getUniqueId(),
			CriticalChainService.ChainEdge.Kind.RESOURCE_CONSTRAINT);
	}

	private CriticalChainService.ChainEdge dependency(NormalTask from, NormalTask to) {
		return new CriticalChainService.ChainEdge(from.getUniqueId(), to.getUniqueId(),
			CriticalChainService.ChainEdge.Kind.DEPENDENCY);
	}

	private void assertFixedPlan(CriticalChainService.Analysis analysis) {
		assertEquals(ids(first, second, third), analysis.criticalTaskIds());
		assertEquals(Map.of(second.getUniqueId(), List.of(first.getUniqueId())), analysis.resourcePredecessors());
		assertEquals(Set.of(resource(first, second), dependency(second, third)), Set.copyOf(analysis.graphEdges()));
		assertEquals(2, analysis.graphEdges().size());
		assertEquals(24L * HOUR, analysis.projectBuffer().plannedMillis());
		assertEquals(0L, analysis.projectBuffer().consumedMillis());
		assertEquals(Map.of(), analysis.feedingBuffers());
	}

	@Test
	void theFixedChainAndResourceEdgeStayRightAfterApply() throws Exception {
		build();
		apply();
		assertEquals(ids(first, second, third), service.findBaseline(project).criticalTaskIds());
		assertFixedPlan(service.analysis(project));
		var pending = service.prepareAnalysis(project);
		assertFixedPlan(service.finishAnalysis(pending, pending.work().compute()));
		assertFixedPlan(service.findAnalysis(project));
	}

	@Test
	void anActualFinishDoesNotShortenTheChain() throws Exception {
		build();
		apply();
		first.setActualStart(first.getStart());
		first.setActualFinish(first.getEnd());
		project.recalculate();
		assertFixedPlan(service.analysis(project));
	}

	@Test
	void onlyTheFixedFeedingBuffersAreListed() throws Exception {
		build();
		apply();
		feeder();
		assertFixedPlan(service.analysis(project));
	}

	@Test
	void aFixedFeedingBufferKeepsItsPlannedSize() throws Exception {
		build();
		feeder();
		apply();
		// Half of the 8 h feeder.
		var buffers = service.analysis(project).feedingBuffers();
		assertEquals(Set.of(third.getUniqueId()), buffers.keySet());
		assertEquals(4L * HOUR, buffers.get(third.getUniqueId()).plannedMillis());
		assertEquals(0L, buffers.get(third.getUniqueId()).consumedMillis());
	}

	@Test
	void planningAgainStillSearchesTheCurrentSchedule() throws Exception {
		build();
		apply();
		service.analysis(project);
		// Leveling has removed the conflict, so the search finds Second and Third: half of 16 h.
		var proposal = service.prepareProposal(project, null, service.settings(project).copy());
		var applied = service.appliedAnalysis(project, proposal);
		assertEquals(ids(second, third), applied.criticalTaskIds());
		assertEquals(8L * HOUR, applied.projectBufferMillis());
		service.applyProposal(project, proposal);
		assertEquals(ids(second, third), service.findBaseline(project).criticalTaskIds());
		assertEquals(8L * HOUR, service.findBaseline(project).projectBufferMillis());
	}

	@Test
	void aPlanOfAnEarlierVersionWithoutAGenerationKeepsTheSearchedChain() throws Exception {
		build();
		apply();
		new PlanGenerations(null, List.of()).restore(project);
		var analysis = service.analysis(project);
		// Nothing recorded says that First held Second back, so only the linked tasks are found.
		assertEquals(ids(second, third), analysis.criticalTaskIds());
		assertEquals(Map.of(), analysis.resourcePredecessors());
		assertEquals(List.of(dependency(second, third)), analysis.graphEdges());
	}

	@Test
	void aDeletedChainTaskIsLeftOut() throws Exception {
		build();
		apply();
		project.getTaskModel().remove(project.getTaskModel().search(first), NodeModel.NORMAL);
		var analysis = service.analysis(project);
		assertEquals(ids(second, third), analysis.criticalTaskIds());
		assertEquals(Map.of(), analysis.resourcePredecessors());
		assertEquals(List.of(dependency(second, third)), analysis.graphEdges());
	}
}

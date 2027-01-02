/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.DurationCompressionPlan;
import com.microproject.schedule.ccpm.PlanGenerations;
import com.microproject.undo.DataFactoryUndoController;

/** An applied shortening stays as it was after saving and reopening, and never shortens again. */
class CcpmShorteningRoundTripTest {
	private static final long DAY = 8L * 3_600_000L;

	@Test
	void shortenedDurationsBufferAndGenerationSurviveMpoAndAreNotShortenedAgain(@TempDir Path directory) throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("shortening", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName("Shortened chain");
		project.initialize(false, false);
		long monday = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		project.setStart(monday);
		project.setStartConstraint(monday);
		var tasks = new ArrayList<NormalTask>();
		long id = 201L;
		for (long days : new long[] { 6, 9, 6, 15 }) {
			var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setUniqueId(id++);
			task.setName("Step " + days);
			task.getCurrentSchedule().setStart(monday);
			task.setDuration(days * DAY);
			if (!tasks.isEmpty())
				DependencyService.getInstance().newDependency(tasks.getLast(), task, DependencyType.FS, 0L, this);
			tasks.add(task);
		}
		tasks.getFirst().setDuration(Duration.setAsEstimated(Duration.setAsTimeUnit(6 * DAY, TimeUnit.WEEKS), true));
		project.recalculate();
		var service = new CriticalChainService();
		var settings = new CriticalChainService.Settings();
		settings.setEnabled(true);
		var individual = new HashMap<Long, Long>();
		long[] shortened = { 4, 6, 4, 10 };
		for (int index = 0; index < shortened.length; index++)
			individual.put(tasks.get(index).getUniqueId(), shortened[index] * DAY);
		service.applyCompression(project, service.prepareCompression(project, null, settings,
			new DurationCompressionPlan.Options(0D, individual, Set.of(), 0.5D)));
		var durations = durations(project);
		var baseline = service.findBaseline(project);
		var generation = PlanGenerations.read(project);
		assertEquals(6L * DAY, baseline.projectBufferMillis());

		Path file = directory.resolve("shortened.mpo");
		try (var output = Files.newOutputStream(file)) {
			assertTrue(new MpoFileImporter().saveProject(project, output));
		}
		Project reopened;
		try (var input = Files.newInputStream(file)) {
			reopened = new MpoFileImporter().loadProject(input);
		}
		var restored = new CriticalChainService();
		assertEquals(durations, durations(reopened));
		var first = (NormalTask) reopened.getTaskList().stream().filter(task -> task.getUniqueId() == 201L).findFirst().orElseThrow();
		assertTrue(first.isEstimated(), "the estimate mark survives the shortening and the file");
		assertEquals(TimeUnit.WEEKS, first.getDurationDisplayUnit());
		assertEquals(baseline.projectBufferMillis(), restored.findBaseline(reopened).projectBufferMillis());
		assertEquals(baseline.projectFinishMillis(), restored.findBaseline(reopened).projectFinishMillis());
		assertEquals(evidence(generation), evidence(PlanGenerations.read(reopened)));

		var again = restored.prepareProposal(reopened, null, restored.findSettings(reopened));
		assertTrue(restored.movements(reopened, again).movements().stream().noneMatch(CriticalChainService.Movement::moved));
		restored.applyProposal(reopened, again);
		assertEquals(durations, durations(reopened));
	}

	/** Frozen calendars compare by identity, so the stored values are compared one by one. */
	private static List<Object> evidence(PlanGenerations generations) {
		var plan = generations.active();
		var activities = new java.util.TreeMap<Long, List<Object>>();
		plan.activities().forEach((id, activity) -> activities.put(id, List.of(activity.start(), activity.finish(),
			activity.durationMillis(), activity.dependencies(), activity.resourcePredecessors())));
		return List.of(plan.id(), plan.baseline(), activities, generations.archived().size());
	}

	private static Map<Long, Long> durations(Project project) {
		Map<Long, Long> result = new HashMap<>();
		for (var task : project.getTaskList())
			result.put(task.getUniqueId(), Duration.millis(((NormalTask) task).getDuration()));
		return result;
	}
}

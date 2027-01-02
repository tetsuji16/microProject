/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view;

import static com.microproject.ui.view.TaskNavigationIdentity.Availability.AMBIGUOUS;
import static com.microproject.ui.view.TaskNavigationIdentity.Availability.AVAILABLE;
import static com.microproject.ui.view.TaskNavigationIdentity.Availability.DELETED;
import static com.microproject.ui.view.TaskNavigationIdentity.Availability.RENAMED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.model.NodeModel;
import com.microproject.undo.DataFactoryUndoController;

class CcpmTaskNavigationTest {
	private static Project project() {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("lookup", undo), undo);
		project.initialize(false, false);
		return project;
	}

	private static Task task(Project project, String name) {
		var task = project.createScriptedTask();
		task.setName(name);
		return task;
	}

	@Test
	void aFrozenIdNeverResolvesSilentlyToAnotherDeletedOrDuplicatedTask() {
		var project = project();
		var first = task(project, "Same");
		var second = task(project, "Same");
		assertSame(second, TaskNavigationIdentity.lookUp(project, second.getUniqueId(), "Same").task());
		assertEquals(AVAILABLE, TaskNavigationIdentity.lookUp(project, first.getUniqueId(), "Same").availability());
		// A reused or renamed id is reported, never taken for the frozen task.
		assertEquals(RENAMED, TaskNavigationIdentity.lookUp(project, first.getUniqueId(), "Old").availability());
		// Another document has no task with this id.
		assertEquals(DELETED, TaskNavigationIdentity.lookUp(project(), first.getUniqueId(), "Same").availability());
		// A document that has its own task of that id and name gives that one, never this document's.
		var elsewhere = project();
		var twin = task(elsewhere, "Same");
		twin.setUniqueId(first.getUniqueId());
		assertSame(twin, TaskNavigationIdentity.lookUp(elsewhere, first.getUniqueId(), "Same").task());
		assertSame(twin, TaskNavigationIdentity.resolve(elsewhere, first.getUniqueId()));
		assertSame(first, TaskNavigationIdentity.resolve(project, first.getUniqueId()));

		long id = first.getUniqueId();
		long other = second.getUniqueId();
		second.setUniqueId(id);
		var duplicated = TaskNavigationIdentity.lookUp(project, id, "Same");
		assertEquals(AMBIGUOUS, duplicated.availability());
		assertNull(duplicated.task());
		second.setUniqueId(other);
		project.getTaskModel().remove(project.getTaskModel().search(second), NodeModel.NORMAL);
		assertEquals(DELETED, TaskNavigationIdentity.lookUp(project, other, "Same").availability());
	}

	@Test
	void marksSeparateCompetitorsMergePointsAndTheChain() {
		var project = project();
		var start = task(project, "Start");
		var end = task(project, "End");
		var feeder = task(project, "Feeder");
		var rival = task(project, "Rival");
		try {
			DependencyService.getInstance().newDependency(start, end, DependencyType.FS, 0L, project);
			DependencyService.getInstance().newDependency(feeder, end, DependencyType.FS, 0L, project);
		} catch (Exception failure) {
			throw new AssertionError(failure);
		}
		Set<Long> chain = Set.of(start.getUniqueId(), end.getUniqueId());

		assertEquals(Map.of(feeder.getUniqueId(), CcpmTaskMarks.Kind.MERGE, start.getUniqueId(), CcpmTaskMarks.Kind.CHAIN),
			CcpmTaskMarks.of(project, end.getUniqueId(), chain, List.of()));
		assertEquals(Map.of(end.getUniqueId(), CcpmTaskMarks.Kind.MERGE, rival.getUniqueId(), CcpmTaskMarks.Kind.CONFLICT),
			CcpmTaskMarks.of(project, feeder.getUniqueId(), chain, List.of(rival.getUniqueId())));
		assertEquals(Map.of(), CcpmTaskMarks.of(project, -1L, chain, List.of(rival.getUniqueId())));
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.view.CcpmNavigationStrings;
import com.microproject.ui.view.TaskNavigationIdentity;
import com.microproject.undo.DataFactoryUndoController;

class CcpmTrendTasksTest {
	private final Project project = project();
	private final Task first = task("First");
	private final Task second = task("Second");
	private final List<Task> revealed = new ArrayList<>();
	private final List<String> reasons = new ArrayList<>();
	private final List<List<String>> offered = new ArrayList<>();
	private final List<List<String>> listedAsUnavailable = new ArrayList<>();

	private static Project project() {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("trend-tasks", undo), undo);
		project.initialize(false, false);
		return project;
	}

	private Task task(String name) {
		var task = project.createScriptedTask();
		task.setName(name);
		return task;
	}

	/** The chooser records what it was offered and takes the entry at `pick`, or cancels when negative. */
	private void show(Map<Long,String> frozen, int pick) {
		var tasks = new CcpmTrendTasks(null, project);
		tasks.chooser = (choices, unavailable) -> {
			offered.add(choices.stream().map(tasks::describe).toList());
			listedAsUnavailable.add(List.copyOf(unavailable));
			return pick < 0 ? null : choices.get(pick);
		};
		tasks.show(frozen, revealed::add, reasons::add);
	}

	@Test
	void aDeletedTaskIsExplainedAndNothingIsRevealed() {
		long id = second.getUniqueId();
		project.getTaskModel().remove(project.getTaskModel().search(second), NodeModel.NORMAL);
		show(Map.of(id, "Second"), 0);
		assertEquals(List.of(), revealed);
		assertEquals(List.of(), offered);
		assertEquals(List.of(CcpmNavigationStrings.text("unavailable." + TaskNavigationIdentity.Availability.DELETED,
			String.valueOf(id), "Second")), reasons);
	}

	@Test
	void aRenamedTaskIsOnlyRevealedAfterAnExplicitChoiceThatNamesTheOldName() {
		show(Map.of(first.getUniqueId(), "Former"), -1);
		assertEquals(List.of(), revealed);
		assertTrue(offered.get(0).get(0).contains(CcpmNavigationStrings.text("choose.renamed", "Former")));
		show(Map.of(first.getUniqueId(), "Former"), 0);
		assertEquals(List.of(first), revealed);
	}

	@Test
	void severalTasksAreChosenFromAListThatAlsoExplainsTheMissingOnes() {
		var frozen = new LinkedHashMap<Long,String>();
		frozen.put(first.getUniqueId(), "First");
		frozen.put(second.getUniqueId(), "Second");
		frozen.put(999_999L, "Gone");
		show(frozen, 1);
		assertEquals(2, offered.get(0).size());
		assertEquals(1, listedAsUnavailable.get(0).size());
		assertEquals(List.of(second), revealed);
		assertEquals(List.of(), reasons);
	}

	@Test
	void oneUnchangedTaskOpensWithoutAsking() {
		show(Map.of(first.getUniqueId(), "First"), -1);
		assertEquals(List.of(), offered);
		assertEquals(List.of(first), revealed);
	}
}

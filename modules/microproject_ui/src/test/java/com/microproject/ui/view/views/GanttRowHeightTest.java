/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.TreeSet;

import org.junit.jupiter.api.Test;

import com.microproject.view.configuration.GraphicConfiguration;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.snapshot.DataSnapshot;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class GanttRowHeightTest {
	@Test
	void sparseBaselineNumberDoesNotReserveUnusedRows() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("row-height", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setSnapshot(Snapshottable.BASELINE_2, new MarkerSnapshot());

		assertEquals(GraphicConfiguration.getInstance().getRowHeight(), GanttRowHeight.calculate(project, true));
		assertEquals(new TreeSet<>(java.util.List.of(2)), GanttRowHeight.savedBaselines(project));
	}

	@Test
	void onlyShownSavedBaselinesAddHeight() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("row-height-shown", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		assertEquals(19, GanttRowHeight.calculate(project, true), "no baseline");

		task.setSnapshot(Snapshottable.BASELINE_10, new MarkerSnapshot());
		assertEquals(19, GanttRowHeight.calculate(project, true), "baseline 10 only");

		task.setSnapshot(Snapshottable.BASELINE_10, null);
		task.setSnapshot(Snapshottable.BASELINE, new MarkerSnapshot());
		assertEquals(19, GanttRowHeight.calculate(project, true), "baseline 0 fits below the task bar");

		task.setSnapshot(Snapshottable.BASELINE_10, new MarkerSnapshot());
		assertEquals(23, GanttRowHeight.calculate(project, true), "two baselines");
		assertEquals(19, GanttRowHeight.calculate(project, false), "hidden baselines");
		assertEquals(1, GanttRowHeight.slotOf(GanttRowHeight.savedBaselines(project), 10));
	}

	private record MarkerSnapshot() implements DataSnapshot { }
}

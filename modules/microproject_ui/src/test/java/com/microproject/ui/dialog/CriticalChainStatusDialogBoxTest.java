/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Component;
import java.awt.Container;
import java.time.Instant;

import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.schedule.ccpm.CriticalChainBufferHistoryService;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.ui.view.views.CriticalChainTrendViews;
import com.microproject.undo.DataFactoryUndoController;

class CriticalChainStatusDialogBoxTest {
	@Test
	void recordingAndRetractingAlsoReloadThePlanViewsWithTheSameMeasurement() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("ccpm-reload", undo), undo);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		task.setDuration(5L * 28_800_000L);
		var service = new CriticalChainService();
		var settings = service.settings(project);
		settings.setEnabled(true);
		service.apply(project, null, settings);
		var buffer = new CriticalChainService.Buffer(5L * 28_800_000L, 28_800_000L, 0L, 0.2D,
			CriticalChainService.BufferStatus.GREEN);

		SwingUtilities.invokeAndWait(() -> {
			var views = new CriticalChainTrendViews(project, new JPanel());
			CriticalChainStatusDialogBox.reloadViews(null, views, buffer);
			((JTabbedPane) find(views, "ccpm.trend.tabs")).setSelectedIndex(2);
			JTable table = (JTable) find(views, "ccpm.trend.date.table");
			assertEquals(1, table.getRowCount(), "today's forecast");

			var history = new CriticalChainBufferHistoryService();
			var point = new CriticalChainBufferHistory.Point(Instant.now(), "a", "a", 0D, 20D, "GREEN",
				service.findBaseline(project).id());
			history.record(project, point);
			CriticalChainStatusDialogBox.reloadViews(null, views, buffer);
			assertEquals(2, table.getRowCount(), "the forecast stays next to the observation");

			history.retract(project, point.observationId(), "wrong", "a", "a");
			CriticalChainStatusDialogBox.reloadViews(null, views, buffer);
			assertEquals(2, table.getRowCount());
			assertEquals(true, table.getValueAt(1, 7).toString().contains("wrong"));
		});
	}

	private static Component find(Container parent, String name) {
		for (Component child : parent.getComponents()) {
			if (name.equals(child.getName())) return child;
			if (child instanceof Container nested) {
				Component found = find(nested, name);
				if (found != null) return found;
			}
		}
		return null;
	}
}

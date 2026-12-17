/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.chart;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static com.microproject.model.assignment.HasTimeDistributedData.ACTUAL_WORK;
import static com.microproject.model.assignment.HasTimeDistributedData.REMAINING_WORK;
import static com.microproject.model.assignment.HasTimeDistributedData.WORK;
import static com.microproject.model.assignment.HasTimeDistributedData.COST;

import java.util.List;
import org.junit.jupiter.api.Test;

import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.options.CalendarOption;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class ChartInfoWorkspaceTest {
	@Test
	void reportChartOpensWithTheSameThreeWorkSeriesAsItsEditableLegend() throws Exception {
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			ChartInfo info = new ChartInfo();
			info.setMode(ChartMode.REPORT_CHART);
			var undo = new DataFactoryUndoController();
			var pool = ResourcePool.createRourcePool("report-chart", undo);
			var project = Project.createProject(pool, undo);
			project.initialize(false, false);
			var resource = (com.microproject.model.resource.ResourceImpl) pool.createScriptedResource();
			resource.setName("Worker");
			var task = project.createScriptedTask();
			task.setName("Work");
			task.setDuration(CalendarOption.getInstance().getMillisPerDay());
			AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
			project.recalculate();
			info.setProject(project);
			info.setCoord(new CoordinatesConverter(project));
			ChartLegend legend = new ChartLegend(info);
			legend.initControls();
			Object[] defaults = { WORK, ACTUAL_WORK, REMAINING_WORK };
			assertArrayEquals(defaults, legend.workTraces.getSelectedValuesList().toArray());
			assertArrayEquals(defaults, info.getTraces());
			assertFalse(info.isHistogram());
			assertFalse(info.isCumulative());
			var panel = new TimeChartPanel(info);
			info.setChartPanel(panel);
			panel.configureScrollPaneHeaders(new javax.swing.JScrollPane(panel), info.getAxisPanel());
			info.updateChart(List.of(task), List.of(resource));
			var data = info.getChart().getXYPlot().getDataset();
			assertEquals(3, data.getSeriesCount());
			var renderer = info.getChart().getXYPlot().getRenderer();
			for (int i = 0; i < defaults.length; i++) {
				assertEquals(defaults[i].toString(), data.getSeriesKey(i));
				assertEquals(ChartHelper.getColorForField(defaults[i]), renderer.getSeriesPaint(i));
				assertEquals(defaults[i].toString(), renderer.getDefaultToolTipGenerator()
						.generateToolTip(data, i, 0).trim());
			}
			info.getChart().createBufferedImage(640, 320);
			legend.workTraces.setSelectedIndex(1);
			assertEquals(1, info.getChart().getXYPlot().getDataset().getSeriesCount());
			assertArrayEquals(new Object[] { ACTUAL_WORK }, info.getTraces());
			legend.cost.doClick(0);
			assertArrayEquals(new Object[] { COST }, info.getTraces());
			legend.work.doClick(0);
			assertArrayEquals(new Object[] { ACTUAL_WORK }, info.getTraces());
		});
	}

	@Test
	void restoresVerticalScrollWithoutDependingOnTheRemovedPopupItem() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("chart-workspace", undo), undo);
		project.initialize(false, false);

		ChartInfo chartInfo = new ChartInfo();
		chartInfo.setMode(ChartMode.RESOURCE_GRAPH);
		chartInfo.setProject(project);
		chartInfo.setCoord(new CoordinatesConverter(project));
		chartInfo.getModel().computeHistogram(project, List.of(), List.of(), chartInfo.getTraces());
		TimeChartPanel chartPanel = new TimeChartPanel(chartInfo);
		chartInfo.setChartPanel(chartPanel);

		ChartInfo.Workspace workspace = new ChartInfo.Workspace();
		workspace.setVerticalScroll(true);
		assertDoesNotThrow(() -> chartInfo.restoreWorkspace(workspace, 0));
		assertTrue(chartPanel.isVerticalScrolling());
		assertTrue(((ChartInfo.Workspace) chartInfo.createWorkspace(0)).isVerticalScroll());
	}
}

/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.view.chart;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.node.NodeFactory;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.undo.DataFactoryUndoController;

/** The resource list of the graphs also shows blank rows, which stand for no resource (#2997). */
class ChartLegendBlankRowTest {
	@Test
	void selectingABlankRowChartsOnlyTheResources() throws Exception {
		withLegend(ChartMode.REPORT_CHART, (legend, alpha, bravo) -> {
			int blank = blankRow(legend);
			assertDoesNotThrow(() -> legend.tree.setSelectionRow(blank));
			assertEquals(List.of(), legend.getSelectedResources());
			int[] all = new int[legend.tree.getRowCount()];
			for (int row = 0; row < all.length; row++)
				all[row] = row;
			assertDoesNotThrow(() -> legend.tree.setSelectionRows(all));
			assertTrue(legend.getSelectedResources().containsAll(List.of(alpha, bravo)));
			assertTrue(legend.getSelectedResources().stream().allMatch(Resource.class::isInstance));
		});
	}

	@Test
	void nextAndPreviousResourceSkipBlankRows() throws Exception {
		withLegend(ChartMode.RESOURCE_GRAPH, (legend, alpha, bravo) -> {
			int blank = blankRow(legend);
			legend.tree.clearSelection();
			int visited = 0;
			while (legend.hasAdjacentResource(1)) {
				assertTrue(legend.selectAdjacentResource(1));
				assertFalse(legend.tree.isRowSelected(blank));
				assertEquals(1, legend.getSelectedResources().size());
				visited++;
			}
			assertFalse(legend.selectAdjacentResource(1));
			while (legend.selectAdjacentResource(-1))
				visited--;
			assertEquals(1, visited, "both directions must visit the same resources");
		});
	}

	/** A short chart pane must not lose the last series of the legend to empty rows above it (#3234). */
	@Test
	void theResourceGraphLegendStartsDirectlyUnderItsCheckBox() throws Exception {
		withLegend(ChartMode.RESOURCE_GRAPH, (legend, alpha, bravo) -> {
			var content = legend.createContentPanel();
			content.setSize(content.getPreferredSize());
			content.doLayout();
			int gap = legend.tracesScrollPane.getY() - (legend.selectedOnTop.getY() + legend.selectedOnTop.getHeight());
			int rowHeight = legend.selectedOnTop.getHeight();
			assertTrue(gap >= 0 && gap < rowHeight / 2, "gap above the legend: " + gap);
		});
	}

	interface Body {
		void run(ChartLegend legend, Resource alpha, Resource bravo);
	}

	private static int blankRow(ChartLegend legend) {
		for (int row = 0; row < legend.tree.getRowCount(); row++)
			if (legend.tree.getPathForRow(row).getLastPathComponent() instanceof GraphicNode node
					&& node.getNode().isVoid())
				return row;
		throw new AssertionError("fixture must show a blank row");
	}

	static void withLegend(ChartMode mode, Body body) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			var pool = ResourcePool.createRourcePool("blank-row", undo);
			var project = Project.createProject(pool, undo);
			project.initialize(false, false);
			pool.setLocal(true);
			var alpha = pool.createScriptedResource();
			alpha.setName("Alpha");
			pool.getResourceOutline().add(null, NodeFactory.getInstance().createVoidNode(), 0, NodeModel.SILENT);
			var bravo = pool.createScriptedResource();
			bravo.setName("Bravo");
			var reference = NodeModelCacheFactory.createResourceNodeModelCache(pool, pool.getResourceOutline());
			try {
				var info = new ChartInfo();
				info.setMode(mode);
				info.setProject(project);
				info.setCoord(new CoordinatesConverter(project));
				info.setCache(NodeModelCacheFactory.getInstance().createFilteredCache(reference, "blank-row", null));
				var legend = new ChartLegend(info);
				legend.initControls();
				info.setChartLegend(legend);
				var panel = new TimeChartPanel(info);
				info.setChartPanel(panel);
				panel.configureScrollPaneHeaders(new javax.swing.JScrollPane(panel), info.getAxisPanel());
				info.updateChart(List.of(), List.of());
				body.run(legend, alpha, bravo);
			} finally {
				reference.close();
			}
		});
	}
}

/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.view.chart;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JLabel;
import javax.swing.JList;

import org.jfree.chart.plot.XYPlot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.HasTimeDistributedData;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.view.chart.ResourceGraphSettings.BarStyle;
import com.microproject.ui.view.chart.ResourceGraphSettings.GraphType;
import com.microproject.ui.view.chart.ResourceGraphSettings.Item;
import com.microproject.ui.view.chart.ResourceGraphSettings.Pattern;
import com.microproject.ui.view.chart.ResourceGraphSettings.ShowAs;

/** The legend of the Resource Graph lists what the graph draws, the overallocation included (#3068). */
class ChartLegendResourceGraphEntriesTest {
	private static final String OVER = HasTimeDistributedData.OVERALLOCATED.toString();
	private static final String AVAILABILITY = HasTimeDistributedData.AVAILABILITY.toString();

	@AfterEach
	void light() {
		MicroProjectTheme.installLight();
	}

	@Test
	void overallocationEntryHasTheColorOfTheLineInBothThemes() throws Exception {
		ChartLegendBlankRowTest.withLegend(ChartMode.RESOURCE_GRAPH, (legend, alpha, bravo) -> {
			for (boolean dark : new boolean[] { false, true }) {
				if (dark)
					MicroProjectTheme.installDark();
				else
					MicroProjectTheme.installLight();
				var swatch = swatch(legend.workTraces, OVER);
				assertEquals(graphColor(legend.chartInfo.getResourceGraphSettings()), swatch.color());
				assertEquals(new Color(dark ? 0xFF7777 : 0xC00000), swatch.color());
				assertTrue(swatch.line());
				assertTrue(swatch.dashed(), "the graph draws a dashed line");
				assertFalse(swatch(legend.workTraces, AVAILABILITY).dashed());
				assertTrue(swatch.shown());
			}
		});
	}

	@Test
	void hiddenOverallocationLeavesTheLegend() throws Exception {
		ChartLegendBlankRowTest.withLegend(ChartMode.RESOURCE_GRAPH, (legend, alpha, bravo) -> {
			assertEquals(4, legend.workTraces.getVisibleRowCount(), "every entry must fit without scrolling");
			show(legend, Item.OVERALLOCATED_FILTERED, ShowAs.DO_NOT_SHOW);
			assertFalse(texts(legend.workTraces).contains(OVER));
			show(legend, Item.OVERALLOCATED_FILTERED, ShowAs.BAR);
			assertFalse(swatch(legend.workTraces, OVER).line());
		});
	}

	@Test
	void legendFollowsTheGraphTypeAndTheOtherStyles() throws Exception {
		ChartLegendBlankRowTest.withLegend(ChartMode.RESOURCE_GRAPH, (legend, alpha, bravo) -> {
			var settings = legend.chartInfo.getResourceGraphSettings();
			settings.setGraphType(GraphType.COST);
			legend.chartInfo.resourceGraphSettingsChanged();
			assertEquals(2, texts(legend.workTraces).size(), "a cost graph has neither overallocation nor availability");
			settings.setGraphType(GraphType.OVERALLOCATION);
			legend.chartInfo.resourceGraphSettingsChanged();
			assertEquals(List.of(OVER), texts(legend.workTraces));
			settings.setGraphType(GraphType.PEAK_UNITS);
			settings.setShowAvailabilityLine(false);
			show(legend, Item.OVERALLOCATED_RESOURCE, ShowAs.LINE);
			assertFalse(texts(legend.workTraces).contains(AVAILABILITY));
			assertTrue(texts(legend.workTraces).contains(OVER + " (" + HasTimeDistributedData.SELECTED + ")"));
		});
	}

	@Test
	void selectingTheOverallocationEntryKeepsTheTraces() throws Exception {
		ChartLegendBlankRowTest.withLegend(ChartMode.RESOURCE_GRAPH, (legend, alpha, bravo) -> {
			Object[] before = legend.chartInfo.getTraces().clone();
			legend.workTraces.setSelectedValue(Item.OVERALLOCATED_FILTERED, false);
			assertArrayEquals(before, legend.chartInfo.getTraces());
			assertFalse(legend.workTraces.isEnabled());
			legend.selectedOnTop.doClick();
			assertTrue(texts(legend.workTraces).contains(OVER));
			assertFalse(List.of(legend.chartInfo.getTraces()).contains(Item.OVERALLOCATED_FILTERED));
		});
	}

	private static void show(ChartLegend legend, Item item, ShowAs showAs) {
		legend.chartInfo.getResourceGraphSettings().setStyle(item,
			new BarStyle(showAs, item.defaultStyle().rgb(), Pattern.SOLID));
		legend.chartInfo.resourceGraphSettingsChanged();
	}

	private static Color graphColor(ResourceGraphSettings settings) {
		XYPlot plot = new XYPlot();
		plot.setDataset(0, new org.jfree.data.xy.XYSeriesCollection(
			new org.jfree.data.xy.XYSeries(Item.OVERALLOCATED_FILTERED.name())));
		plot.setRenderer(0, new org.jfree.chart.renderer.xy.XYStepRenderer());
		ResourceGraphChart.applySeriesColors(plot, settings);
		return (Color) plot.getRenderer(0).getSeriesPaint(0);
	}

	private static JLabel row(JList<Object> list, int index) {
		return (JLabel) list.getCellRenderer().getListCellRendererComponent(list, list.getModel().getElementAt(index),
			index, list.isSelectedIndex(index), false);
	}

	private static List<String> texts(JList<Object> list) {
		List<String> texts = new ArrayList<>();
		for (int i = 0; i < list.getModel().getSize(); i++)
			texts.add(row(list, i).getText());
		return texts;
	}

	private static ChartLegend.LegendSwatch swatch(JList<Object> list, String text) {
		return (ChartLegend.LegendSwatch) row(list, texts(list).indexOf(text)).getIcon();
	}
}

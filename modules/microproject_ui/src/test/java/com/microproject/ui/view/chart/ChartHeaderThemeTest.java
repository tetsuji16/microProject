/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.chart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertAll;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.theme.MicroProjectThemeTokens;
import com.microproject.ui.util.FlatUiSupport;

class ChartHeaderThemeTest {
	@BeforeAll
	static void installTheme() {
		MicroProjectTheme.installLight();
	}

	@Test
	void chartHeaderComponentsUseSharedTableHeaderStyle() {
		ChartCorner corner = new ChartCorner(null);
		AxisPanel axisPanel = new AxisPanel(null);

		assertEquals(FlatUiSupport.spreadsheetHeaderBackground(), corner.getBackground());
		assertEquals(FlatUiSupport.spreadsheetHeaderBackground(), axisPanel.getBackground());
		assertEquals(FlatUiSupport.tableHeaderBorder(), corner.getBorder());
		assertEquals(FlatUiSupport.tableHeaderBorder(), axisPanel.getBorder());
	}

	@Test
	void timeChartUsesThemeDataSurfaceAndReadableAxisColors() {
		MicroProjectTheme.installDark();
		try {
			ChartInfo info = new ChartInfo();
			info.setModel(new ChartModel(null));
			TimeChartPanel panel = new TimeChartPanel(info);
			assertChartUsesTheme(panel);

			org.jfree.chart.JFreeChart chart = panel.getChart();
			chart.setBackgroundPaint(java.awt.Color.WHITE);
			chart.getXYPlot().setBackgroundPaint(java.awt.Color.WHITE);
			panel.setChart(chart);
			assertChartUsesTheme(panel);

			MicroProjectTheme.installLight();
			panel.updateUI();
			assertChartUsesTheme(panel);
		} finally {
			MicroProjectTheme.installLight();
		}
	}

	private static void assertChartUsesTheme(TimeChartPanel panel) {
		org.jfree.chart.JFreeChart chart = panel.getChart();
		org.jfree.chart.plot.XYPlot plot = chart.getXYPlot();
		assertAll(
			() -> assertEquals(FlatUiSupport.dataSurfaceBackground(), chart.getBackgroundPaint()),
			() -> assertEquals(FlatUiSupport.dataSurfaceBackground(), plot.getBackgroundPaint()),
			() -> assertEquals(FlatUiSupport.labelForeground(), plot.getDomainAxis().getTickLabelPaint()),
			() -> assertEquals(FlatUiSupport.labelForeground(), plot.getRangeAxis().getTickLabelPaint()),
			() -> assertEquals(FlatUiSupport.spreadsheetGridColor(), plot.getDomainGridlinePaint()),
			() -> assertEquals(FlatUiSupport.spreadsheetGridColor(), plot.getRangeGridlinePaint()));
	}
}

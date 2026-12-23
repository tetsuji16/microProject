/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.view.chart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.image.BufferedImage;

import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.SwingUtilities;

import org.jfree.chart.plot.XYPlot;
import org.jfree.data.xy.XYSeries;
import org.jfree.data.xy.XYSeriesCollection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.TimeDistributedConstants;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.view.chart.ResourceGraphSettings.BarStyle;
import com.microproject.ui.view.chart.ResourceGraphSettings.Item;

/** Series colors follow the theme in the graph, in its legend and in the user's own format (#2987). */
class ChartSeriesThemeTest {
	@BeforeEach
	@AfterEach
	void light() {
		MicroProjectTheme.installLight();
	}

	@Test
	void openResourceGraphFollowsAThemeSwitch() {
		ResourceGraphSettings settings = new ResourceGraphSettings();
		XYPlot plot = new XYPlot();
		int index = 0;
		for (String key : new String[] { Item.ALLOCATED_FILTERED.name(), Item.ALLOCATED_RESOURCE.name(),
				Item.OVERALLOCATED_FILTERED.name(), "availability" }) {
			plot.setDataset(index, new XYSeriesCollection(new XYSeries(key)));
			plot.setRenderer(index++, new org.jfree.chart.renderer.xy.XYStepRenderer());
		}
		ResourceGraphChart.applySeriesColors(plot, settings);
		assertPaints(plot, 0x6F8FC7, 0x128178, 0xC00000, 0x404040);
		MicroProjectTheme.installDark();
		ResourceGraphChart.applySeriesColors(plot, settings);
		assertPaints(plot, 0x5B7FC0, 0x3DB5A7, 0xFF7777, 0xF0F0F0);
	}

	@Test
	void openChartFollowsAThemeSwitch() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ChartInfo info = new ChartInfo();
			info.setModel(new ChartModel(null));
			TimeChartPanel panel = new TimeChartPanel(info);
			info.setTraces(new Object[] { TimeDistributedConstants.BASELINE7_WORK });
			panel.updateUI();
			assertEquals(new Color(0x264478), panel.getChart().getXYPlot().getRenderer().getSeriesPaint(0));
			MicroProjectTheme.installDark();
			panel.updateUI();
			assertEquals(new Color(0x8FAADC), panel.getChart().getXYPlot().getRenderer().getSeriesPaint(0));
		});
	}

	@Test
	void aColorTheUserChoseDoesNotFollowTheTheme() {
		ResourceGraphSettings settings = new ResourceGraphSettings();
		BarStyle style = settings.getStyle(Item.ALLOCATED_FILTERED);
		settings.setStyle(Item.ALLOCATED_FILTERED, new BarStyle(style.showAs(), 0x7030A0, style.pattern()));
		assertFalse(settings.isDefaultColor(Item.ALLOCATED_FILTERED));
		assertEquals(new Color(0x7030A0), settings.getDisplayColor(Item.ALLOCATED_FILTERED));
		assertEquals(new Color(0x7030A0), settings.getDisplayColor(TimeDistributedConstants.THIS_PROJECT));
		MicroProjectTheme.installDark();
		assertEquals(new Color(0x7030A0), settings.getDisplayColor(Item.ALLOCATED_FILTERED));
		assertEquals(new Color(0x3DB5A7), settings.getDisplayColor(Item.ALLOCATED_RESOURCE));
	}

	@Test
	void overallocationIsDashedSoThatItDoesNotDependOnColor() {
		BasicStroke stroke = ResourceGraphChart.OVERALLOCATED_STROKE;
		assertEquals(2, stroke.getDashArray().length);
	}

	@Test
	void legendShowsASampleBesideNormalTextAndAnEmptyBoxForAHiddenSeries() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ChartLegend legend = new ChartLegend(new ChartInfo());
			var renderer = legend.new ListRenderer();
			JList<Object> list = new JList<>();
			Color series = ChartHelper.getColorForField(TimeDistributedConstants.WORK);
			JLabel shown = (JLabel) renderer.getListCellRendererComponent(list, TimeDistributedConstants.WORK, 0, true, false);
			assertEquals(list.getBackground(), shown.getBackground());
			assertEquals(series.getRGB(), sample(shown, 7, 3));
			assertEquals(series.getRGB(), sample(shown, 7, 6));
			JLabel hidden = (JLabel) renderer.getListCellRendererComponent(list, TimeDistributedConstants.WORK, 0, false, false);
			assertEquals(0, sample(hidden, 7, 6));
			assertNotEquals(0, sample(hidden, 0, 0));
			JLabel line = (JLabel) renderer.getListCellRendererComponent(list, TimeDistributedConstants.AVAILABILITY, 0, true, false);
			assertEquals(0, sample(line, 7, 1));
			assertEquals(ChartHelper.getColorForField(TimeDistributedConstants.AVAILABILITY).getRGB(), sample(line, 7, 6));
		});
	}

	private static int sample(JLabel label, int x, int y) {
		var image = new BufferedImage(label.getIcon().getIconWidth(), label.getIcon().getIconHeight(), BufferedImage.TYPE_INT_ARGB);
		var graphics = image.createGraphics();
		label.getIcon().paintIcon(label, graphics, 0, 0);
		graphics.dispose();
		return image.getRGB(x, y);
	}

	private static void assertPaints(XYPlot plot, int... rgb) {
		for (int i = 0; i < rgb.length; i++)
			assertEquals(new Color(rgb[i]), plot.getRenderer(i).getSeriesPaint(0), plot.getDataset(i).getSeriesKey(0).toString());
	}
}

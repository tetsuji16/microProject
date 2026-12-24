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
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Font;
import java.util.List;

import org.jfree.chart.JFreeChart;
import org.jfree.chart.axis.Axis;
import org.jfree.chart.plot.CategoryPlot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.ui.util.FlatLafSupport;
import com.microproject.ui.util.FlatUiSupport;

/** The report charts use the typeface of the window around them (#2994). */
class CustomReportChartFontTest {
	@BeforeEach
	void setUp() {
		FlatLafSupport.initialize();
	}

	@Test
	void titleAxesAndLegendUseTheWindowFont() {
		for (JFreeChart chart : List.of(CustomReportDialogBox.createWorkChart(List.of()), CustomReportDialogBox.createComparisonChart(List.of()))) {
			assertFamily(chart.getTitle().getFont());
			assertFamily(chart.getLegend().getItemFont());
			CategoryPlot plot = chart.getCategoryPlot();
			for (Axis axis : List.of(plot.getDomainAxis(), plot.getRangeAxis())) {
				assertFamily(axis.getLabelFont());
				assertFamily(axis.getTickLabelFont());
			}
		}
	}

	private static void assertFamily(Font font) {
		assertEquals(FlatUiSupport.uiFont().getFamily(), font.getFamily());
	}
}

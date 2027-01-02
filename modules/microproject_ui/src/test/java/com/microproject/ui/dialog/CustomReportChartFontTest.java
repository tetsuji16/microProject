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

	@Test
	void workChartRendersLocalizedLegendCategoryAndHoursWithIndependentLabels() throws Exception {
		var oldLocale = java.util.Locale.getDefault();
		try {
			for (var labels : List.of(
				List.of("en", "Work", "Actual Work", "Remaining Work", "Project", "Hours"),
				List.of("de", "Arbeit", "Ist-Arbeit", "Verbleibende Arbeit", "Projekt", "Stunden"),
				List.of("ja", "作業時間", "実績作業時間", "残存作業時間", "プロジェクト", "時間"))) {
				java.util.Locale.setDefault(java.util.Locale.forLanguageTag(labels.getFirst()));
				com.microproject.i18n.Messages.reset();
				JFreeChart chart = CustomReportDialogBox.createWorkChart(List.of());
				CategoryPlot plot = chart.getCategoryPlot();
				assertEquals(labels.get(1), chart.getTitle().getText());
				assertEquals(labels.get(5), plot.getRangeAxis().getLabel());
				assertEquals(labels.get(4), plot.getDataset().getColumnKey(0));
				var legend = plot.getLegendItems();
				assertEquals(labels.subList(1, 4), java.util.stream.IntStream.range(0, legend.getItemCount())
					.mapToObj(i -> legend.get(i).getLabel()).toList());
				var info = new org.jfree.chart.ChartRenderingInfo();
				var image = chart.createBufferedImage(1000, 450, info);
				assertEquals(1000, image.getWidth());
				assertEquals(450, image.getHeight());
				var legendKeys = new java.util.ArrayList<String>();
				for (Object entity : info.getEntityCollection().getEntities())
					if (entity instanceof org.jfree.chart.entity.LegendItemEntity item)
						legendKeys.add(item.getSeriesKey().toString());
				assertEquals(List.of("Field.work", "Field.actualWork", "Field.remainingWork"), legendKeys,
					"each translated series must actually have a rendered legend item");
				if ("de".equals(labels.getFirst())) {
					// The rotated axis is drawn as vector outlines by JFreeChart, rather
					// than as extractable PDF text. Compare the actual image with the
					// axis label removed; the chart layout is free to adapt.
					plot.getRangeAxis().setLabel(null);
					var withoutUnit = chart.createBufferedImage(1000, 450);
					plot.getRangeAxis().setLabel(labels.get(5));
					boolean different = false;
					for (int x = 0; x < 40 && !different; x++)
						for (int y = 80; y < 370 && !different; y++)
							different = image.getRGB(x, y) != withoutUnit.getRGB(x, y);
					org.junit.jupiter.api.Assertions.assertTrue(different, "the localized unit axis must be painted");
					// Independent extraction of strings emitted by the real chart.draw route.
					var bytes = new java.io.ByteArrayOutputStream();
					var document = new org.openpdf.text.Document(new org.openpdf.text.Rectangle(1000, 450));
					var writer = org.openpdf.text.pdf.PdfWriter.getInstance(document, bytes);
					document.open();
					var graphics = new org.openpdf.text.pdf.PdfGraphics2D(writer.getDirectContent(), 1000, 450,
						new org.openpdf.text.pdf.DefaultFontMapper(), false, false, 0);
					try {
						chart.draw(graphics, new java.awt.geom.Rectangle2D.Double(0, 0, 1000, 450));
					} finally {
						graphics.dispose();
						document.close();
					}
					try (var reader = new org.openpdf.text.pdf.PdfReader(bytes.toByteArray())) {
						String rendered = new org.openpdf.text.pdf.parser.PdfTextExtractor(reader)
							.getTextFromPage(1).replaceAll("\\s+", " ");
						for (String label : labels.subList(1, 5))
							org.junit.jupiter.api.Assertions.assertTrue(rendered.contains(label), rendered);
					}
				}
			}
		} finally {
			java.util.Locale.setDefault(oldLocale);
			com.microproject.i18n.Messages.reset();
		}
	}

	private static void assertFamily(Font font) {
		assertEquals(FlatUiSupport.uiFont().getFamily(), font.getFamily());
	}
}

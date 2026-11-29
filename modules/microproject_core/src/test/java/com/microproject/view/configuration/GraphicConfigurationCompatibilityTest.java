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
package com.microproject.view.configuration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.StringReader;

import org.apache.commons.digester3.Digester;
import org.junit.jupiter.api.Test;
import org.xml.sax.InputSource;

/**
 * The {@code <graphic>} settings in configuration.xml are part of the saved display contract:
 * every XML property must keep binding to a {@link GraphicConfiguration} setter, and the
 * packaged defaults must not drift while the class lives on the core side of the boundary.
 */
class GraphicConfigurationCompatibilityTest {

	@Test
	void realConfigurationKeepsThePackagedGraphicDefaults() {
		GraphicConfiguration graphic = GraphicConfiguration.getInstance();

		assertNotNull(graphic);
		assertEquals(30, graphic.getColumnHeaderHeight());
		assertEquals(15, graphic.getPrintFooterHeight());
		assertEquals(40, graphic.getRowHeaderWidth());
		assertEquals(19, graphic.getRowHeight());
		assertEquals(11, graphic.getGanttBarHeight());
		assertEquals(4, graphic.getGanttProgressBarHeight());
		assertEquals(4, graphic.getGanttBarYOffset());
		assertEquals(4, graphic.getBaselineHeight());
		assertEquals(12, graphic.getGanttBarAnnotationXOffset());
		assertEquals(1, graphic.getGanttBarAnnotationYOffset());
		assertEquals(200, graphic.getPertCellWidth());
		assertEquals(65, graphic.getPertCellHeight());
		assertEquals(50, graphic.getPertXOffset());
		assertEquals(30, graphic.getPertYOffset());
		assertEquals(170, graphic.getTreeCellWidth());
		assertEquals(50, graphic.getTreeCellHeight());
		assertEquals(50, graphic.getTreeXOffset());
		assertEquals(30, graphic.getTreeYOffset());
		assertEquals(40, graphic.getRowChartHeaderWidth());
		assertEquals(-1, graphic.getCollapseLevel());
		assertEquals(6, graphic.getNetworkCellSelectionSquare());
		assertEquals(3, graphic.getSelectionSquare());
		assertEquals(3, graphic.getSelectionProgress0());
		assertEquals(3, graphic.getSelectionProgress1());
		assertEquals(3, graphic.getSelectionResize0());
		assertEquals(3, graphic.getSelectionResize1());
		assertEquals(2, graphic.getLinkFlatness());
		assertEquals(0, graphic.getGanttBarMinWidth());
	}

	@Test
	void digesterBindsEveryGraphicPropertyByName() throws Exception {
		GraphicConfigurationHolder holder = new GraphicConfigurationHolder();
		Digester digester = new Digester();
		GraphicConfiguration.addDigesterEvents(digester);
		digester.push(holder);
		digester.parse(new InputSource(new StringReader("<configuration><graphic"
				+ " columnHeaderHeight=\"31\" printFooterHeight=\"16\" rowHeaderWidth=\"41\""
				+ " rowHeight=\"20\" ganttBarHeight=\"12\" ganttProgressBarHeight=\"5\""
				+ " ganttBarYOffset=\"6\" baselineHeight=\"7\" ganttBarAnnotationXOffset=\"13\""
				+ " ganttBarAnnotationYOffset=\"2\" pertCellWidth=\"201\" pertCellHeight=\"66\""
				+ " pertXOffset=\"51\" pertYOffset=\"31\" treeCellWidth=\"171\""
				+ " treeCellHeight=\"51\" treeXOffset=\"51\" treeYOffset=\"31\""
				+ " rowChartHeaderWidth=\"41\" collapseLevel=\"-2\""
				+ " networkCellSelectionSquare=\"7\" selectionSquare=\"4\""
				+ " selectionProgress0=\"4\" selectionProgress1=\"4\" selectionResize0=\"4\""
				+ " selectionResize1=\"4\" linkFlatness=\"3\" ganttBarMinWidth=\"1\"/>"
				+ "</configuration>")));

		GraphicConfiguration graphic = holder.graphic;
		assertNotNull(graphic, "digester must call setGraphicConfiguation");
		assertEquals(31, graphic.getColumnHeaderHeight());
		assertEquals(16, graphic.getPrintFooterHeight());
		assertEquals(41, graphic.getRowHeaderWidth());
		assertEquals(20, graphic.getRowHeight());
		assertEquals(12, graphic.getGanttBarHeight());
		assertEquals(5, graphic.getGanttProgressBarHeight());
		assertEquals(6, graphic.getGanttBarYOffset());
		assertEquals(7, graphic.getBaselineHeight());
		assertEquals(13, graphic.getGanttBarAnnotationXOffset());
		assertEquals(2, graphic.getGanttBarAnnotationYOffset());
		assertEquals(201, graphic.getPertCellWidth());
		assertEquals(66, graphic.getPertCellHeight());
		assertEquals(51, graphic.getPertXOffset());
		assertEquals(31, graphic.getPertYOffset());
		assertEquals(171, graphic.getTreeCellWidth());
		assertEquals(51, graphic.getTreeCellHeight());
		assertEquals(51, graphic.getTreeXOffset());
		assertEquals(31, graphic.getTreeYOffset());
		assertEquals(41, graphic.getRowChartHeaderWidth());
		assertEquals(-2, graphic.getCollapseLevel());
		assertEquals(7, graphic.getNetworkCellSelectionSquare());
		assertEquals(4, graphic.getSelectionSquare());
		assertEquals(4, graphic.getSelectionProgress0());
		assertEquals(4, graphic.getSelectionProgress1());
		assertEquals(4, graphic.getSelectionResize0());
		assertEquals(4, graphic.getSelectionResize1());
		assertEquals(3, graphic.getLinkFlatness());
		assertEquals(1, graphic.getGanttBarMinWidth());
	}

	@Test
	void cellFormatKeepsTheStoredColorAndFontValues() {
		CellFormat format = new CellFormat();
		format.setBackground("TAN");
		format.setForeground("BLUE");
		format.setFont("Dialog-BOLD-12");
		format.setBold(true);
		format.setItalic(true);
		format.setCompositeIcon(true);

		assertEquals("TAN", format.getBackground());
		assertEquals("BLUE", format.getForeground());
		assertEquals("Dialog-BOLD-12", format.getFont());
		assertEquals(true, format.isBold());
		assertEquals(true, format.isItalic());
		assertEquals(true, format.isCompositeIcon());

		format.reset();
		assertEquals(null, format.getBackground());
		assertEquals(null, format.getForeground());
		assertEquals(null, format.getFont());
		assertEquals(false, format.isBold());
		assertEquals(false, format.isItalic());
		assertEquals(false, format.isCompositeIcon());
	}

	/** Receives the object the digester builds for the {@code <graphic>} element. */
	public static class GraphicConfigurationHolder {
		GraphicConfiguration graphic;

		public void setGraphicConfiguation(GraphicConfiguration graphic) {
			this.graphic = graphic;
		}
	}
}

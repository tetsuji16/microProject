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
package com.microproject.ui.view.style;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import org.junit.jupiter.api.Test;

import com.microproject.view.configuration.CellFormat;
import com.microproject.view.configuration.shape.Colors;

/**
 * Headless checks for the UI-side conversion of {@link CellFormat} values: the spreadsheet
 * renderers used to read AWT objects straight from core, so the same lookups must still produce
 * the configured colors and fonts when a cell and a Gantt bar are painted.
 */
class CellStyleRenderingTest {

	@Test
	void resolvesConfiguredColorKeys() {
		CellFormat format = new CellFormat();
		format.setBackground("TAN");
		format.setForeground("MONDAY_GROUP_A");

		assertEquals(Colors.TAN, CellStyleRendering.background(format));
		assertEquals(Colors.MONDAY_GROUP_A, CellStyleRendering.foreground(format));
		assertNull(CellStyleRendering.background(new CellFormat()));
		assertNull(CellStyleRendering.foreground(new CellFormat()));
	}

	@Test
	void decodesTheStoredFontSpecification() {
		CellFormat format = new CellFormat();
		format.setFont("Dialog-BOLD-12");

		Font font = CellStyleRendering.font(format);
		assertNotNull(font);
		assertEquals("Dialog", font.getFamily());
		assertTrue(font.isBold());
		assertEquals(12, font.getSize());
		assertNull(CellStyleRendering.font(new CellFormat()));
	}

	@Test
	void paintsARepresentativeCellAndGanttBar() {
		BufferedImage image = new BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		try {
			CellFormat format = new CellFormat();
			format.setBackground("TAN");
			format.setForeground("BLACK");
			format.setFont("Dialog-BOLD-12");

			graphics.setColor(CellStyleRendering.background(format));
			graphics.fillRect(0, 0, 40, 20);
			graphics.setColor(Colors.MONDAY_GROUP_A);
			graphics.fillRect(0, 8, 40, 4);
			graphics.setColor(CellStyleRendering.foreground(format));
			graphics.setFont(CellStyleRendering.font(format));
			graphics.drawString("W", 2, 7);
		} finally {
			graphics.dispose();
		}

		assertEquals(Colors.TAN.getRGB(), image.getRGB(1, 1), "cell background");
		assertEquals(Colors.MONDAY_GROUP_A.getRGB(), image.getRGB(38, 10), "gantt bar");
		assertTrue(hasTextPixel(image), "cell text must be drawn in the configured foreground");
	}

	private static boolean hasTextPixel(BufferedImage image) {
		int foreground = Colors.BLACK.getRGB();
		for (int y = 0; y < image.getHeight(); y++)
			for (int x = 0; x < image.getWidth(); x++)
				if (image.getRGB(x, y) == foreground)
					return true;
		return false;
	}
}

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
package com.microproject.ui.view.spreadsheet.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.view.spreadsheet.renderer.SpreadSheetRowHeaderRenderer;

/** The outline of the selected row number is closed on all four sides (#3129). */
class SpreadSheetRowHeaderOutlineTest {
	private static final int WIDTH = 40;
	private static final int HEIGHT = 19;

	@ParameterizedTest
	@CsvSource({ "false,false", "false,true", "true,false", "true,true" })
	void selectedRowNumberIsOutlinedOnAllSides(boolean dark, boolean afterThemeChange) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			// Only the theme's colors matter here; a whole look and feel would leak fonts into other tests.
			try {
				if (dark)
					MicroProjectTheme.installDark();
				else
					MicroProjectTheme.installLight();
				SpreadSheetRowHeader header = new SpreadSheetRowHeader(null);
				header.setModel(new DefaultTableModel(new Object[][] { { "1" }, { "2" }, { "3" } }, new Object[] { "" }));
				if (afterThemeChange)
					header.updateUI();
				header.getColumnModel().getColumn(0).setCellRenderer(new SpreadSheetRowHeaderRenderer());
				header.setRowHeight(HEIGHT);
				header.setSize(WIDTH, 3 * HEIGHT);
				header.doLayout();
				header.setRowSelectionInterval(1, 1);
				BufferedImage image = new BufferedImage(WIDTH, 3 * HEIGHT, BufferedImage.TYPE_INT_RGB);
				Graphics2D graphics = image.createGraphics();
				header.paint(graphics);
				graphics.dispose();

				Color outline = FlatUiSupport.spreadsheetActiveCellBorderColor();
				assertEquals(outline.getRGB(), image.getRGB(0, HEIGHT + 9), "left");
				assertEquals(outline.getRGB(), image.getRGB(9, HEIGHT), "top");
				assertEquals(outline.getRGB(), image.getRGB(WIDTH - 1, HEIGHT + 9), "right");
				assertEquals(outline.getRGB(), image.getRGB(9, 2 * HEIGHT - 1), "bottom");
				int separator = image.getRGB(WIDTH - 1, 9);
				assertEquals(separator, image.getRGB(WIDTH - 1, 2 * HEIGHT + 9), "separator of the other rows");
				assertNotEquals(image.getRGB(WIDTH - 5, 5), separator,
					"the other rows keep the line at their right edge");
			} finally {
				MicroProjectTheme.installLight();
			}
		});
	}
}

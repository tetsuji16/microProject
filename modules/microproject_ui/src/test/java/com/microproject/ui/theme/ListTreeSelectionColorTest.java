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
package com.microproject.ui.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.image.BufferedImage;

import javax.swing.JList;
import javax.swing.JTree;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.ui.util.FlatLafSupport;

/** Lists and trees show a selected row in the theme's selection color, like tables (#2991). */
class ListTreeSelectionColorTest {
	private boolean originalDark;

	@BeforeEach
	void setUp() {
		FlatLafSupport.initialize();
		originalDark = ThemeManager.isDark();
	}

	@AfterEach
	void restore() {
		ThemeManager.applyTheme(originalDark);
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void selectedRowsUseTheReadableThemeSelection(boolean dark) throws Exception {
		ThemeManager.applyTheme(dark);
		SwingUtilities.invokeAndWait(() -> {
			var tokens = MicroProjectTheme.tokens();
			Color selection = tokens.tableSelectionBackground();
			assertTrue(contrast(selection, tokens.tableSelectionForeground()) >= 4.5, "selected text must be readable");
			assertTrue(contrast(tokens.spreadsheetBodyBackground(), tokens.tableForeground()) >= 4.5, "text must be readable");

			JList<String> list = new JList<>(new String[] { "first", "second" });
			list.setSelectedIndex(0);
			assertEquals(tokens.spreadsheetBodyBackground().getRGB(), list.getBackground().getRGB());
			assertEquals(selection.getRGB(), list.getSelectionBackground().getRGB());
			assertEquals(tokens.tableSelectionForeground().getRGB(), list.getSelectionForeground().getRGB());
			assertEquals(selection.getRGB(), pixel(list, 190, 8));

			JTree tree = new JTree();
			tree.setSelectionRow(1);
			assertEquals(tokens.spreadsheetBodyBackground().getRGB(), tree.getBackground().getRGB());
			assertEquals(selection.getRGB(), pixel(tree, 190, tree.getRowBounds(1).y + 8));
		});
	}

	/** Paints without the focus, which look and feels show in another color. */
	private static int pixel(javax.swing.JComponent component, int x, int y) {
		component.setSize(200, 200);
		component.doLayout();
		var image = new BufferedImage(200, 200, BufferedImage.TYPE_INT_ARGB);
		var graphics = image.createGraphics();
		component.paint(graphics);
		graphics.dispose();
		return image.getRGB(x, y);
	}

	private static double contrast(Color first, Color second) {
		double a = luminance(first), b = luminance(second);
		return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
	}

	private static double luminance(Color color) {
		return 0.2126 * linear(color.getRed()) + 0.7152 * linear(color.getGreen()) + 0.0722 * linear(color.getBlue());
	}

	private static double linear(int channel) {
		double value = channel / 255.0;
		return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
	}
}

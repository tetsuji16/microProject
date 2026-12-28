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
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.function.Predicate;

import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.UIManager;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.formdev.flatlaf.FlatClientProperties;
import com.microproject.ui.util.FlatLafSupport;

class ContentScrollPaneBorderTest {
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void sheetsAndChartsKeepTheOrdinaryFrameWhileFocused(boolean dark) {
		inTheme(dark, () -> {
			int border = UIManager.getColor("Component.borderColor").getRGB();
			for (JComponent view : new JComponent[] { new JTable(3, 3), new JPanel() })
				for (boolean focused : new boolean[] { false, true })
					assertEquals(border, frameColor(view, focused).getRGB(), view.getClass() + " focused=" + focused);
		});
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void inputsStillShowTheirFocus(boolean dark) {
		inTheme(dark, () -> {
			for (JComponent view : new JComponent[] { new JTextArea(), new JList<>(new String[] { "a" }) })
				assertNotEquals(frameColor(view, false), frameColor(view, true), view.getClass().toString());
		});
	}

	private static Color frameColor(JComponent view, boolean focused) {
		view.putClientProperty(FlatClientProperties.COMPONENT_FOCUS_OWNER, (Predicate<JComponent>) c -> focused);
		JScrollPane pane = new JScrollPane(view);
		if (view instanceof JTable)
			pane.setBorder(UIManager.getBorder("Table.scrollPaneBorder"));
		pane.setSize(100, 80);
		pane.doLayout();
		BufferedImage image = new BufferedImage(100, 80, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		pane.getBorder().paintBorder(pane, graphics, 0, 0, 100, 80);
		graphics.dispose();
		return new Color(image.getRGB(0, 40));
	}

	private static void inTheme(boolean dark, Runnable check) {
		FlatLafSupport.initialize();
		boolean original = ThemeManager.isDark();
		try {
			ThemeManager.applyTheme(dark);
			check.run();
		} finally {
			ThemeManager.applyTheme(original);
		}
	}
}

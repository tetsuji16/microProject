/*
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
 */
package com.microproject.ui.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.function.Consumer;

import javax.swing.JPanel;

import org.junit.jupiter.api.Test;

/** Text on the screen follows the system setting, and text in an output stays grayscale (#3732). */
class FlatUiSupportTextAntialiasingTest {
	private static final Map<?, ?> LCD = Map.of(
		RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB,
		RenderingHints.KEY_TEXT_LCD_CONTRAST, 120);

	@Test
	void screenTextFollowsTheSystemSetting() {
		draw(g -> {
			FlatUiSupport.enableAntialiasing(g, new JPanel(), LCD);
			assertHints(g, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
			assertEquals(120, g.getRenderingHint(RenderingHints.KEY_TEXT_LCD_CONTRAST));
		});
	}

	@Test
	void screenTextIsGrayscaleWithoutASystemSetting() {
		draw(g -> {
			FlatUiSupport.enableAntialiasing(g, new JPanel(), null);
			assertHints(g, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		});
		draw(g -> {
			FlatUiSupport.enableAntialiasing(g, new JPanel(), Map.of());
			assertHints(g, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		});
	}

	@Test
	void outputTextStaysGrayscale() {
		draw(g -> {
			FlatUiSupport.enableAntialiasing(g);
			assertHints(g, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		});
		draw(g -> {
			FlatUiSupport.enableAntialiasing(g, null, LCD);
			assertHints(g, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		});
	}

	@Test
	void componentThatIsPrintedStaysGrayscale() {
		Object[] seen = new Object[1];
		JPanel panel = new JPanel() {
			@Override protected void paintComponent(Graphics graphics) {
				Graphics2D g = (Graphics2D) graphics;
				FlatUiSupport.enableAntialiasing(g, (Component) this, LCD);
				seen[0] = g.getRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING);
			}
		};
		panel.setSize(20, 20);
		draw(panel::paint);
		assertEquals(RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB, seen[0]);
		draw(panel::printAll);
		assertEquals(RenderingHints.VALUE_TEXT_ANTIALIAS_ON, seen[0]);
	}

	private static void assertHints(Graphics2D g, Object text) {
		assertEquals(text, g.getRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING));
		assertEquals(RenderingHints.VALUE_ANTIALIAS_ON, g.getRenderingHint(RenderingHints.KEY_ANTIALIASING));
	}

	private static void draw(Consumer<Graphics2D> painter) {
		Graphics2D g = new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB).createGraphics();
		try {
			painter.accept(g);
		} finally {
			g.dispose();
		}
	}
}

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
package com.microproject.ui.dialog.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.util.List;

import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.util.FlatUiSupport;

/** A value that is only shown has the color of its label; an input that cannot be used stays disabled (#3099). */
class ReadOnlyValueColorTest {
	@AfterEach
	void restoreTheme() throws Exception {
		SwingUtilities.invokeAndWait(ReadOnlyValueColorTest::light);
	}

	@Test
	void shownValuesAreReadableInBothThemes() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (Runnable theme : List.<Runnable>of(ReadOnlyValueColorTest::light, ReadOnlyValueColorTest::dark)) {
				// Another test of this JVM may have left its own color in front of the look and feel.
				UIManager.put("Label.foreground", null);
				theme.run();
				JLabel value = new JLabel();
				ComponentFactory.setValueOfComponent(value, "12 days", true);
				assertTrue(value.isEnabled());
				assertEquals(new JLabel("Work:").getForeground(), value.getForeground());
				assertTrue(contrast(value.getForeground(), FlatUiSupport.panelBackground()) >= 4.5,
					value.getForeground() + " on " + FlatUiSupport.panelBackground());
			}
		});
	}

	@Test
	void anInputThatCannotBeUsedStaysDisabled() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JTextField input = new JTextField();
			ComponentFactory.setValueOfComponent(input, "12 days", true);
			assertFalse(input.isEnabled());
			assertEquals("12 days", input.getText());
		});
	}

	private static void light() {
		FlatLightLaf.setup();
		MicroProjectTheme.installLight();
	}

	private static void dark() {
		FlatDarkLaf.setup();
		MicroProjectTheme.installDark();
	}

	private static double contrast(Color a, Color b) {
		double first = luminance(a), second = luminance(b);
		return (Math.max(first, second) + 0.05) / (Math.min(first, second) + 0.05);
	}

	private static double luminance(Color color) {
		double[] parts = new double[3];
		int[] values = { color.getRed(), color.getGreen(), color.getBlue() };
		for (int i = 0; i < 3; i++) {
			double part = values[i] / 255.0;
			parts[i] = part <= 0.04045 ? part / 12.92 : Math.pow((part + 0.055) / 1.055, 2.4);
		}
		return 0.2126 * parts[0] + 0.7152 * parts[1] + 0.0722 * parts[2];
	}
}

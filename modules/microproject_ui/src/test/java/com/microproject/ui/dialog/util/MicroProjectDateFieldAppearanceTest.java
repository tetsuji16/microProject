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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.function.Predicate;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.formdev.flatlaf.FlatClientProperties;
import com.microproject.ui.util.FlatLafSupport;

/** The date field of a dialog looks like the other input fields of the dialog. */
class MicroProjectDateFieldAppearanceTest {
	private static final int WIDTH = 140;

	@AfterEach
	void lightTheme() {
		FlatLafSupport.reapplyLookAndFeel(false);
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void hasTheHeightAndTheFrameOfATextFieldInEveryState(boolean dark) {
		FlatLafSupport.reapplyLookAndFeel(dark);
		int[] frames = new int[3];
		for (int state = 0; state < 3; state++) {
			JTextField text = new JTextField(10);
			ExtDateField date = new ExtDateField();
			assertEquals(text.getPreferredSize().height, date.getPreferredSize().height);
			for (JComponent field : new JComponent[] { text, date }) field.setEnabled(state != 1);
			Predicate<JComponent> focused = state == 2 ? component -> true : component -> false;
			text.putClientProperty(FlatClientProperties.COMPONENT_FOCUS_OWNER, focused);
			date.getTextField().putClientProperty(FlatClientProperties.COMPONENT_FOCUS_OWNER, focused);
			BufferedImage expected = paint(text);
			BufferedImage actual = paint(date);
			for (int x = 0; x < WIDTH; x++) {
				assertEquals(expected.getRGB(x, 0), actual.getRGB(x, 0), "top edge, x " + x + ", state " + state);
				assertEquals(expected.getRGB(x, expected.getHeight() - 1), actual.getRGB(x, expected.getHeight() - 1),
					"bottom edge, x " + x + ", state " + state);
			}
			for (int y = 0; y < expected.getHeight(); y++)
				for (int x : new int[] { 0, 1, WIDTH - 2, WIDTH - 1 })
					assertEquals(expected.getRGB(x, y), actual.getRGB(x, y), "side at " + x + "," + y + ", state " + state);
			frames[state] = actual.getRGB(WIDTH / 2, 0) * 31 + actual.getRGB(WIDTH / 2, 3);
		}
		assertNotEquals(frames[0], frames[1], "a disabled field must look different");
		assertNotEquals(frames[0], frames[2], "a focused field must look different");
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void calendarButtonIsInsideTheFrameAtTheRight(boolean dark) {
		FlatLafSupport.reapplyLookAndFeel(dark);
		ExtDateField date = new ExtDateField();
		paint(date);
		JButton button = button(date);
		Rectangle bounds = SwingUtilities.convertRectangle(button.getParent(), button.getBounds(), date);
		assertTrue(bounds.x > WIDTH / 2 && bounds.x + bounds.width < WIDTH && bounds.x + bounds.width >= WIDTH - 4, bounds.toString());
		assertTrue(bounds.y > 0 && bounds.y + bounds.height < date.getHeight(), bounds.toString());
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void dialogRestylingPreservesTheEmbeddedCalendarButtonAcrossUiRefresh(boolean dark) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			FlatLafSupport.reapplyLookAndFeel(dark);
			ExtDateField date = new ExtDateField();
			JButton calendar = button(date);
			JButton ordinary = new JButton("OK");
			javax.swing.JPanel dialogContent = new javax.swing.JPanel();
			dialogContent.add(date);
			dialogContent.add(ordinary);
			assertTrue(calendar.getBorder() instanceof com.formdev.flatlaf.ui.FlatButtonBorder);
			var errors = new java.util.ArrayList<java.util.logging.LogRecord>();
			var logger = java.util.logging.Logger.getLogger("com.formdev.flatlaf");
			var handler = new java.util.logging.Handler() {
				@Override public void publish(java.util.logging.LogRecord record) {
					if (record.getThrown() instanceof com.formdev.flatlaf.ui.FlatStylingSupport.UnknownStyleException)
						errors.add(record);
				}
				@Override public void flush() {}
				@Override public void close() {}
			};
			logger.addHandler(handler);
			try {
				// Same order as a dialog initially styled and subsequently rebuilt
				// by FlatUiSupport.updateOwnedWindowTrees.
				com.microproject.ui.util.FlatUiSupport.styleDialogComponents(dialogContent);
				for (int i = 0; i < 2; i++) {
					SwingUtilities.updateComponentTreeUI(dialogContent);
					com.microproject.ui.util.FlatUiSupport.styleDialogComponents(dialogContent);
					paint(date);
					Rectangle bounds = SwingUtilities.convertRectangle(calendar.getParent(), calendar.getBounds(), date);
					assertTrue(bounds.x > WIDTH / 2 && bounds.x + bounds.width <= WIDTH,
						"embedded calendar button should leave room for the date: " + bounds);
					assertTrue(calendar.getBorder() instanceof com.formdev.flatlaf.ui.FlatButtonBorder);
					assertTrue(com.microproject.ui.util.FlatUiSupport.isDialogButton(ordinary));
				}
				assertTrue(errors.isEmpty(), () -> errors.toString());
			} finally {
				logger.removeHandler(handler);
			}
		});
	}

	private static BufferedImage paint(JComponent component) {
		component.setSize(new Dimension(WIDTH, component.getPreferredSize().height));
		layout(component);
		BufferedImage image = new BufferedImage(WIDTH, component.getHeight(), BufferedImage.TYPE_INT_RGB);
		var graphics = image.createGraphics();
		try {
			component.paint(graphics);
		} finally {
			graphics.dispose();
		}
		return image;
	}

	private static void layout(Container container) {
		container.doLayout();
		for (Component child : container.getComponents()) if (child instanceof Container inner) layout(inner);
	}

	private static JButton button(Container container) {
		for (Component child : container.getComponents()) {
			if (child instanceof JButton button) return button;
			if (child instanceof Container inner && button(inner) != null) return button(inner);
		}
		return null;
	}
}

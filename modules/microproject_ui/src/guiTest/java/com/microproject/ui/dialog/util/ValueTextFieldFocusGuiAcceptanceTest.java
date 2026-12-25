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

import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.util.FlatLafSupport;

/** A field that gets the focus selects its value, as before, and still shows the start of it (#3181). */
class ValueTextFieldFocusGuiAcceptanceTest {
	private static final String LONG = "A task with a name that is much longer than the field of the dialog that shows it";

	@Test
	void theFocusSelectsTheValueAndKeepsItsStartInView() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		ValueTextField[] field = new ValueTextField[1];
		JButton[] other = new JButton[1];
		JFrame[] frame = new JFrame[1];
		SwingUtilities.invokeAndWait(() -> {
			FlatLafSupport.initialize();
			field[0] = new ValueTextField();
			field[0].setColumns(12);
			ComponentFactory.setValueOfComponent(field[0], LONG, false);
			other[0] = new JButton("Other");
			frame[0] = new JFrame("Value field");
			frame[0].setLayout(new FlowLayout());
			frame[0].add(field[0]);
			frame[0].add(other[0]);
			frame[0].setSize(420, 120);
			frame[0].setLocationRelativeTo(null);
			frame[0].setVisible(true);
		});
		try {
			assertSelectedFromItsStart(field[0], "when the window opens");
			SwingUtilities.invokeAndWait(other[0]::requestFocusInWindow);
			GuiAcceptanceSupport.await(other[0]::isFocusOwner, "the button did not get the focus");
			SwingUtilities.invokeAndWait(() -> other[0].transferFocusBackward());
			assertSelectedFromItsStart(field[0], "when Tab comes back");
		} finally {
			SwingUtilities.invokeAndWait(frame[0]::dispose);
		}
	}

	private static void assertSelectedFromItsStart(ValueTextField field, String when) throws Exception {
		GuiAcceptanceSupport.await(() -> field.isFocusOwner() && field.getSelectedText() != null, "nothing is selected " + when);
		SwingUtilities.invokeAndWait(() -> {
			assertEquals(LONG, field.getSelectedText(), when);
			assertEquals(0, field.getScrollOffset(), "the start is out of view " + when);
		});
	}
}

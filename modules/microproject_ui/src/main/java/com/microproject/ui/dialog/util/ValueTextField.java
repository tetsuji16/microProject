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

import java.awt.Insets;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseEvent;

import javax.swing.JTextField;
import javax.swing.ToolTipManager;

import com.formdev.flatlaf.FlatClientProperties;

/** A text field for a value of the project. A value that does not fit shows its start, and the tool tip has all of it. */
final class ValueTextField extends JTextField {
	private static final long serialVersionUID = 1L;

	ValueTextField() {
		ToolTipManager.sharedInstance().registerComponent(this);
		// The theme selects the value from its start to its end, and the field scrolls to the end.
		putClientProperty(FlatClientProperties.SELECT_ALL_ON_FOCUS_POLICY,
			FlatClientProperties.SELECT_ALL_ON_FOCUS_POLICY_NEVER);
		addFocusListener(new FocusAdapter() {
			private boolean windowLeft;

			@Override
			public void focusGained(FocusEvent event) {
				if (!windowLeft && event.getCause() != FocusEvent.Cause.MOUSE_EVENT) selectFromEndToStart();
				windowLeft = false;
			}

			@Override
			public void focusLost(FocusEvent event) {
				windowLeft = event.isTemporary();
			}
		});
	}

	/** Selects the whole value with the caret at the start, which keeps the start in view. */
	private void selectFromEndToStart() {
		setCaretPosition(getDocument().getLength());
		moveCaretPosition(0);
	}

	/** Scrolls a new value to its start; the caret of a field in use stays where the user has it. */
	void showStart() {
		if (!isFocusOwner()) setCaretPosition(0);
	}

	@Override
	public String getToolTipText(MouseEvent event) {
		String fixed = super.getToolTipText(event);
		if (fixed != null) return fixed;
		Insets insets = getInsets();
		boolean fits = getFontMetrics(getFont()).stringWidth(getText()) <= getWidth() - insets.left - insets.right;
		return fits ? null : getText();
	}
}

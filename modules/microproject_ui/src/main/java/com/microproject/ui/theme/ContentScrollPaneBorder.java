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

import java.awt.Component;

import javax.swing.JList;
import javax.swing.JScrollPane;
import javax.swing.JTree;
import javax.swing.text.JTextComponent;

import com.formdev.flatlaf.ui.FlatScrollPaneBorder;

/**
 * Frame of a scroll pane. FlatLaf draws the frame in a dark accent shade while the content has the
 * focus. That suits an input field, but around a sheet or a chart it reads as a black box beside the
 * light lines of the rest of the window, and the active cell or selected shape already shows the focus.
 */
public final class ContentScrollPaneBorder extends FlatScrollPaneBorder {
	private static final long serialVersionUID = 1L;

	@Override
	protected boolean isFocused(Component component) {
		return showsFocus(component) && super.isFocused(component);
	}

	private static boolean showsFocus(Component component) {
		if (!(component instanceof JScrollPane pane) || pane.getViewport() == null)
			return true;
		Component view = pane.getViewport().getView();
		return view instanceof JTextComponent || view instanceof JList<?> || view instanceof JTree;
	}
}

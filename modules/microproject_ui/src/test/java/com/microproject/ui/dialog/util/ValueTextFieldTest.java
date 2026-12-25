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
import static org.junit.jupiter.api.Assertions.assertNull;

import java.awt.event.MouseEvent;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.ui.util.FlatLafSupport;

/** Issue #3181: a name that is longer than its field showed its end and could not be read as a whole. */
class ValueTextFieldTest {
	private static final String LONG = "A task with a name that is much longer than the field of the dialog that shows it";

	@BeforeEach
	void setUp() {
		FlatLafSupport.initialize();
	}

	@Test
	void aLongValueShowsItsStartAndItsToolTipHasAllOfIt() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ValueTextField field = field(LONG);
			assertEquals(0, field.getCaretPosition());
			assertEquals(0, field.getScrollOffset());
			assertEquals(LONG, field.getToolTipText(pointer(field)));
		});
	}

	@Test
	void aValueThatFitsHasNoToolTip() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ValueTextField field = field("Design");
			assertNull(field.getToolTipText(pointer(field)));
		});
	}

	private static ValueTextField field(String value) {
		ValueTextField field = new ValueTextField();
		field.setSize(120, 24);
		ComponentFactory.setValueOfComponent(field, value, false);
		return field;
	}

	private static MouseEvent pointer(ValueTextField field) {
		return new MouseEvent(field, MouseEvent.MOUSE_MOVED, 0L, 0, 5, 5, 0, false);
	}
}

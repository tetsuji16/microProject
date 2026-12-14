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

import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;

import javax.swing.JComponent;

import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.field.ObjectRef;
import com.microproject.util.Alert;

/**
 * Currently only supports Buttons!
 */
public class FieldChangeListener implements ItemListener {
	private FieldContext context = null;
	private Field field;
	private ObjectRef objectRef = null;
	/**
	 * Creates a listener that writes the selected value back to the given field.
	 * 
	 */
	public FieldChangeListener(Field field, ObjectRef objectRef) {
		this(field, objectRef, null);
	}

	public FieldChangeListener(Field field, ObjectRef objectRef, FieldContext context) {
		super();
		this.field = field;
		this.objectRef = objectRef;
		this.context = context;
	}

	public void itemStateChanged(ItemEvent evt) {
		Object source = evt.getSource();
		Boolean value = (evt.getStateChange() == ItemEvent.SELECTED) ? Boolean.TRUE : Boolean.FALSE;
		if (source instanceof javax.swing.JCheckBox box && !com.microproject.ui.view.collaboration.CollaborationHelper
				.tryLockFieldTarget(objectRef, box, "edit")) {
			// #2455: another editor holds the task. Put the box back without a second event.
			ItemListener[] listeners = box.getItemListeners();
			for (ItemListener listener : listeners) box.removeItemListener(listener);
			try {
				box.setSelected(!value.booleanValue());
			} finally {
				for (ItemListener listener : listeners) box.addItemListener(listener);
			}
			return;
		}
		try {
			field.setValue(objectRef,source,value,context);
		} catch (FieldParseException e) {
			Alert.error(e.getMessage());
			((JComponent)source).requestFocus();
		}
		
	}

}


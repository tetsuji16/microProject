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
package com.microproject.ui.toolbar;

import java.awt.Dimension;
import java.awt.Graphics;

import javax.swing.JComboBox;
import javax.swing.UIManager;

import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.MenuTextKeys;
import com.microproject.node.transform.CommonTransformFactory;
import com.microproject.node.transform.ViewConfiguration;
import com.microproject.ui.theme.ThemeColor;
import com.microproject.ui.util.FlatUiSupport;

/**
 * 
 */
public class TransformComboBox extends JComboBox<Object> {
	protected int type;
	public TransformComboBox(MenuManager menuManager, String command,int type) {
		super(new TransformComboBoxModel(type));
		setActionCommand(command);
		this.type=type;
		setMaximumSize(new Dimension(150,Integer.MAX_VALUE));
		String tip;
		if (menuManager != null) { // for the combox on top of the screen, use the properties file
			tip = menuManager.getString(command + MenuTextKeys.TOOLTIP_SUFFIX);
		} else { // for the one in the histogram, just show filter text
			tip =((TransformComboBoxModel)getModel()).getTipText();
		}
		setToolTipText(tip);
	}
	private boolean binding;

	void bindDocumentView(ViewConfiguration view) {
		binding = true;
		try {
			((TransformComboBoxModel)getModel()).setView(view, true);
			setSelectedItem(getModel().getSelectedItem());
		} finally {
			binding = false;
		}
	}

	@Override protected void fireActionEvent() {
		if (!binding) super.fireActionEvent();
	}

	public void setView(ViewConfiguration view){
		((TransformComboBoxModel)getModel()).setView(view);
		Object selectedItem = getModel().getSelectedItem();
		if (selectedItem != null && getItemCount() > 0) {
			setSelectedItem(selectedItem);//JComboBox local state update
		}
	}

	public void paintComponent(Graphics graphics) {
		boolean none =  (getSelectedIndex() <= 0);
		setForeground(none ? ThemeColor.of(() -> UIManager.getColor("ComboBox.foreground")) : ThemeColor.of(FlatUiSupport::accentColor)); //$NON-NLS-1$
		super.paintComponent(graphics);
	}
	public void transformBasedOnValue() {
		CommonTransformFactory factory = (CommonTransformFactory)getSelectedItem();
		((TransformComboBoxModel)getModel()).changeTransform(factory);
	}
	public void transformBasedOnValue(boolean ascending) {
		CommonTransformFactory factory = (CommonTransformFactory)getSelectedItem();
		((TransformComboBoxModel)getModel()).changeTransform(factory, ascending);
	}

}

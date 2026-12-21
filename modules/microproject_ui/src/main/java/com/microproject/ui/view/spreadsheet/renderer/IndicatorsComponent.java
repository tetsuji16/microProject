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
package com.microproject.ui.view.spreadsheet.renderer;

import java.awt.Color;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;

import com.microproject.ui.view.IconManager;

public abstract class IndicatorsComponent {

	public IndicatorsComponent() {
		super();
		init();
	}

	protected abstract void init();
	public abstract void setIndicators(Object value,JComponent label,StringBuilder text,boolean isSelected, boolean hasFocus);
	public abstract boolean acceptValue(Object value);
	
	/** Space on each side of an icon, so neighbouring indicators do not touch. */
	static final int ICON_SIDE_GAP = 1;

	/**
	 * An icon-only indicator. A label with text would add the text and the icon-text gap beside the
	 * icon, and the cell would centre that wider box instead of the icon itself.
	 */
	protected static JLabel indicator(String iconKey) {
		JLabel indicator = new JLabel(IconManager.getIcon(iconKey));
		indicator.setOpaque(false);
		indicator.setBorder(BorderFactory.createEmptyBorder(0, ICON_SIDE_GAP, 0, ICON_SIDE_GAP));
		return indicator;
	}

	protected Color bgColor;
	protected void setLook(JComponent c,boolean isSelected, boolean hasFocus){
		c.setOpaque(false);
	}
	

}


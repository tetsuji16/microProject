/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.theme;

import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Rectangle;

import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.plaf.ComponentUI;

import com.formdev.flatlaf.ui.FlatLabelUI;

/** The theme's label, with room for text that is drawn wider than it is measured. */
public final class ScaledLabelUI extends FlatLabelUI {
	private static final ScaledLabelUI SHARED = new ScaledLabelUI();

	private ScaledLabelUI() {
		super(true);
	}

	public static ComponentUI createUI(JComponent component) {
		return SHARED;
	}

	@Override public Dimension getPreferredSize(JComponent component) {
		Dimension size = super.getPreferredSize(component);
		if (size != null)
			size.width += ScaledText.excess(component, ((JLabel) component).getText());
		return size;
	}

	@Override protected String layoutCL(JLabel label, FontMetrics metrics, String text, Icon icon, Rectangle view,
			Rectangle iconBounds, Rectangle textBounds) {
		String shown = super.layoutCL(label, metrics, text, icon, view, iconBounds, textBounds);
		// Tables lay out every cell on each repaint, so measure only text that ends close to the right edge.
		int room = view.x + view.width - textBounds.x - textBounds.width;
		if (room > 4 + textBounds.width / 8)
			return shown;
		// Text that ends at the right edge moves left by what it will need there.
		int over = ScaledText.excess(label, shown) - room;
		if (over > 0)
			textBounds.x -= Math.min(over, Math.max(0, textBounds.x - view.x));
		return shown;
	}
}

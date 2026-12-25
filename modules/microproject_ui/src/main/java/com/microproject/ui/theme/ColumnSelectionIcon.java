/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.theme;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;

import javax.swing.Icon;
import javax.swing.UIManager;

import com.formdev.flatlaf.util.UIScale;

/**
 * The glyph of the column button that tables put above their vertical scroll bar: three columns,
 * small enough for the width of the bar, where the look of the library's own image is cut off.
 */
final class ColumnSelectionIcon implements Icon {
	private static final int SIZE = 8;

	@Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
		Color ink = component != null && !component.isEnabled()
				? UIManager.getColor("Label.disabledForeground") : UIManager.getColor("TableHeader.foreground");
		Graphics copy = graphics.create();
		try {
			copy.setColor(ink);
			int bar = Math.max(1, UIScale.scale(2));
			for (int column = 0; column < 3; column++)
				copy.fillRect(x + column * (getIconWidth() - bar) / 2, y, bar, getIconHeight());
		} finally {
			copy.dispose();
		}
	}

	@Override public int getIconWidth() {
		return UIScale.scale(SIZE);
	}

	@Override public int getIconHeight() {
		return UIScale.scale(SIZE);
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.util;

import java.awt.Dimension;

import javax.swing.JPanel;
import javax.swing.JScrollPane;

/** A row of controls that stays one line and scrolls sideways when the window is too narrow. */
public final class ToolbarRow {
	private ToolbarRow() {
	}

	/** The row is as tall as its controls, plus the scroll bar only while the scroll bar is needed. */
	public static JScrollPane wrap(JPanel controls) {
		JScrollPane row = new JScrollPane(controls, JScrollPane.VERTICAL_SCROLLBAR_NEVER,
				JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED) {
			private static final long serialVersionUID = 1L;
			@Override public Dimension getPreferredSize() {
				Dimension size = super.getPreferredSize();
				int width = getParent() == null ? 0 : getParent().getWidth();
				if (width > 0 && width < controls.getPreferredSize().width)
					size.height += getHorizontalScrollBar().getPreferredSize().height;
				return size;
			}
			@Override public Dimension getMinimumSize() {
				return new Dimension(0, getPreferredSize().height);
			}
		};
		row.setBorder(null);
		return row;
	}
}

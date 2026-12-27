/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.util.List;

import javax.swing.JLabel;

import com.formdev.flatlaf.util.UIScale;

/**
 * One row of status texts. When the row is too narrow the given labels are cut short, in the
 * given order, instead of wrapping; a cut label shows its whole text in its tooltip.
 */
final class ShrinkingRowLayout implements LayoutManager {
	private static final int GAP = 16;
	/** The gaps between items close down to this before any text but the message is cut off (#3534). */
	private static final int NARROWEST_GAP = 8;
	private static final int VERTICAL_GAP = 2;
	/** Enough for the first characters and the ellipsis. */
	private static final int SHORTEST = 48;

	private final List<JLabel> shrinkable;

	ShrinkingRowLayout(JLabel... shrinkable) {
		this.shrinkable = List.of(shrinkable);
	}

	@Override public void layoutContainer(Container parent) {
		int excess = preferredLayoutSize(parent).width - parent.getWidth();
		int gap = UIScale.scale(GAP);
		int[] cut = new int[shrinkable.size()];
		for (int i = 0; i < cut.length && excess > 0; i++) {
			JLabel label = shrinkable.get(i);
			if (label.isVisible()) {
				cut[i] = Math.min(excess, Math.max(0, label.getPreferredSize().width - UIScale.scale(SHORTEST)));
				excess -= cut[i];
			}
			// The first label, the message, gives way before anything moves; then the gaps do.
			if (i == 0 && excess > 0) {
				int gaps = -1;
				for (Component component : parent.getComponents())
					if (component.isVisible()) gaps++;
				if (gaps > 0) {
					// The leading gap stays, so the first item does not move.
					int closed = Math.min(gap - UIScale.scale(NARROWEST_GAP), (excess + gaps - 1) / gaps);
					gap -= closed;
					excess -= closed * gaps;
				}
			}
		}
		Insets insets = parent.getInsets();
		int x = insets.left + UIScale.scale(GAP);
		for (Component component : parent.getComponents()) {
			if (!component.isVisible()) continue;
			Dimension size = component.getPreferredSize();
			int index = shrinkable.indexOf(component);
			if (index >= 0) {
				size.width -= cut[index];
				JLabel label = shrinkable.get(index);
				label.setToolTipText(cut[index] > 0 ? label.getText() : null);
			}
			component.setBounds(x, Math.max(0, (parent.getHeight() - size.height) / 2), size.width, size.height);
			x += size.width + gap;
		}
	}

	@Override public Dimension preferredLayoutSize(Container parent) {
		int width = UIScale.scale(GAP);
		int height = 0;
		for (Component component : parent.getComponents()) {
			if (!component.isVisible()) continue;
			Dimension size = component.getPreferredSize();
			width += size.width + UIScale.scale(GAP);
			height = Math.max(height, size.height);
		}
		Insets insets = parent.getInsets();
		return new Dimension(width + insets.left + insets.right,
				height + 2 * UIScale.scale(VERTICAL_GAP) + insets.top + insets.bottom);
	}

	@Override public Dimension minimumLayoutSize(Container parent) {
		return new Dimension(0, preferredLayoutSize(parent).height);
	}

	@Override public void addLayoutComponent(String name, Component component) {
	}

	@Override public void removeLayoutComponent(Component component) {
	}
}

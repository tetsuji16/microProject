/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.awt.Component;
import java.awt.Container;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.List;

import javax.swing.AbstractButton;
import javax.swing.JPopupMenu;
import javax.swing.JToggleButton;

/** Reads and operates a color button's palette without showing a window. */
public final class ColorPaletteProbe {
	private ColorPaletteProbe() {
	}

	public static List<String> swatches(JPopupMenu popup) {
		List<String> values = new ArrayList<>();
		collect(popup, values);
		return values;
	}

	private static void collect(Container parent, List<String> values) {
		for (Component child : parent.getComponents()) {
			if (child instanceof JToggleButton swatch) values.add(swatch.getActionCommand());
			else if (child instanceof Container container) collect(container, values);
		}
	}

	/** The button offers the palette of the shared component, in the same order. */
	public static void assertSharedPalette(ColorChoiceButton button) {
		List<String> expected = swatches(ColorPalette.createPopup("expected", ColorPalette.menuText(), true, null,
			(value, source) -> { }));
		assertEquals(70, expected.size());
		assertEquals(expected, swatches(button.getPalette()));
	}

	public static AbstractButton find(Container parent, String suffix) {
		for (Component child : parent.getComponents()) {
			if (child instanceof AbstractButton button && button.getName() != null && button.getName().endsWith(suffix))
				return button;
			if (child instanceof Container container) {
				AbstractButton found = find(container, suffix);
				if (found != null) return found;
			}
		}
		return null;
	}

	/** Picks a swatch once; the palette must be closed afterwards. */
	public static void pick(ColorChoiceButton button, String rgbHex) {
		find(button.getPalette(), ".color." + rgbHex).doClick(0);
		assertFalse(button.getPalette().isVisible());
	}

	public static void pressEscape(ColorChoiceButton button) {
		ColorPalette.content(button.getPalette()).getActionMap().get(ColorPalette.DISMISS_ACTION)
			.actionPerformed(new ActionEvent(button, ActionEvent.ACTION_PERFORMED, "escape"));
		assertFalse(button.getPalette().isVisible());
	}
}

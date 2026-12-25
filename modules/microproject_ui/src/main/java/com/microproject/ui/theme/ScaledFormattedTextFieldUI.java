/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.theme;

import javax.swing.JComponent;
import javax.swing.plaf.ComponentUI;
import javax.swing.text.Element;
import javax.swing.text.View;

import com.formdev.flatlaf.ui.FlatFormattedTextFieldUI;

/** The theme's formatted field, with room for text that is drawn wider than it is measured. */
public final class ScaledFormattedTextFieldUI extends FlatFormattedTextFieldUI {
	public static ComponentUI createUI(JComponent component) {
		return new ScaledFormattedTextFieldUI();
	}

	@Override public View create(Element element) {
		return ScaledText.fieldView(element, super.create(element));
	}
}

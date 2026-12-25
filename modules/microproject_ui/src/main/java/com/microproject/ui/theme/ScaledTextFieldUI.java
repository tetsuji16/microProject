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

import com.formdev.flatlaf.ui.FlatTextFieldUI;

/** The theme's text field, with room for text that is drawn wider than it is measured. */
public final class ScaledTextFieldUI extends FlatTextFieldUI {
	public static ComponentUI createUI(JComponent component) {
		return new ScaledTextFieldUI();
	}

	@Override public View create(Element element) {
		return ScaledText.fieldView(element, super.create(element));
	}
}

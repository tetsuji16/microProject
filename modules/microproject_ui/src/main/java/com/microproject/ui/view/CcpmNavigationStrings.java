/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view;

import java.text.MessageFormat;
import java.util.ResourceBundle;

/** Text of the cross-view CCPM navigation. */
public final class CcpmNavigationStrings {
	private CcpmNavigationStrings() { }

	public static String text(String key, Object... arguments) {
		String text = ResourceBundle.getBundle("com.microproject.ui.view.CcpmNavigation").getString(key);
		return arguments.length == 0 ? text : MessageFormat.format(text, arguments);
	}
}

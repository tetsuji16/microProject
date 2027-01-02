/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import java.util.ResourceBundle;

/** Text of the CCPM trend views. */
final class CcpmTrendStrings {
	private CcpmTrendStrings() { }

	static String text(String key) {
		return ResourceBundle.getBundle("com.microproject.ui.view.views.CcpmTrend").getString(key);
	}

	static char mnemonic(String key) {
		return text(key).charAt(0);
	}
}

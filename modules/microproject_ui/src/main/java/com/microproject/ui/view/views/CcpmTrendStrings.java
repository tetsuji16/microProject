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
		ResourceBundle bundle = ResourceBundle.getBundle("com.microproject.ui.view.views.CcpmTrend");
		// A cause added in the core before its text still reads as a sentence.
		return bundle.getString(key.startsWith("missing.") && !bundle.containsKey(key) ? "missing.OTHER" : key);
	}

	static char mnemonic(String key) {
		return text(key).charAt(0);
	}
}

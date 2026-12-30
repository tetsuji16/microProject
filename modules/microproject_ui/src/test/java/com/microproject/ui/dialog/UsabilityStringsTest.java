/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Locale;

import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.ui.i18n.UsabilityText;

class UsabilityStringsTest {
	@Test
	void installedStringsFollowTheApplicationLocaleAcrossRebuilds() {
		Locale original = Locale.getDefault();
		Locale display = Locale.getDefault(Locale.Category.DISPLAY);
		Locale format = Locale.getDefault(Locale.Category.FORMAT);
		try {
			Locale.setDefault(Locale.US);
			Locale.setDefault(Locale.Category.FORMAT, Locale.JAPAN);
			assertEquals("Preferences", UsabilityStrings.text("preferences.title"));
			assertEquals("Search", UsabilityStrings.text("chrome.search"));
			assertEquals("Yes", UsabilityText.text("dialog.yes", "missing"));

			Locale.setDefault(Locale.JAPAN);
			Messages.reset(); // The same cache reset used before rebuilding the desktop.
			assertEquals("環境設定", UsabilityStrings.text("preferences.title"));
			assertEquals("検索", UsabilityStrings.text("chrome.search"));
			assertEquals("はい(Y)", UsabilityText.text("dialog.yes", "missing"));

			Locale.setDefault(Locale.US);
			Messages.reset();
			assertEquals("Preferences", UsabilityStrings.text("preferences.title"));
			assertEquals("Search", UsabilityStrings.text("chrome.search"));
			assertEquals("Yes", UsabilityText.text("dialog.yes", "missing"));
		} finally {
			Locale.setDefault(original);
			Locale.setDefault(Locale.Category.DISPLAY, display);
			Locale.setDefault(Locale.Category.FORMAT, format);
			Messages.reset();
		}
	}

	@Test
	void untranslatedLocalesAndMissingKeysKeepTheOriginalFallbacks() {
		Locale original = Locale.getDefault();
		Locale display = Locale.getDefault(Locale.Category.DISPLAY);
		Locale format = Locale.getDefault(Locale.Category.FORMAT);
		try {
			Locale.setDefault(Locale.JAPAN);
			UsabilityStrings.text("preferences.title"); // Warm the previous locale.
			Locale.setDefault(Locale.GERMANY);
			assertEquals("Einstellungen", UsabilityStrings.text("preferences.title"));
			Locale.setDefault(Locale.forLanguageTag("zz"));
			assertEquals("Preferences", UsabilityStrings.text("preferences.title"),
				"an unsupported locale must still use the base bundle");
			String missing = "usability.test.missing";
			assertEquals(missing, UsabilityStrings.text(missing));
			assertEquals("popup fallback", UsabilityText.text(missing, "popup fallback"));
			assertEquals("caller fallback", UsabilityStrings.text(missing, "caller fallback"));
			assertThrows(NullPointerException.class, () -> UsabilityStrings.text(null, "not a missing key"));
		} finally {
			Locale.setDefault(original);
			Locale.setDefault(Locale.Category.DISPLAY, display);
			Locale.setDefault(Locale.Category.FORMAT, format);
			Messages.reset();
		}
	}
}

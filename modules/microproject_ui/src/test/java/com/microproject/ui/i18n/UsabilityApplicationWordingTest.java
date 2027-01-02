/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.StringReader;
import java.util.Locale;
import java.util.Map;
import java.util.PropertyResourceBundle;
import java.util.ResourceBundle;
import org.junit.jupiter.api.Test;

class UsabilityApplicationWordingTest {
	@Test
	void onlyEnglishCanUseRootWhenLocalizedKeyIsAbsent() throws Exception {
		Map<Locale, ResourceBundle> direct = Map.of(
			Locale.ROOT, new PropertyResourceBundle(new StringReader("rootOnly=English\nyes=Yes\nno=No")),
			Locale.GERMAN, new PropertyResourceBundle(new StringReader("yes=Ja\nno=Nein")),
			Locale.GERMANY, new PropertyResourceBundle(new StringReader("yes=Jawohl")));
		assertEquals("Jawohl", UsabilityText.applicationWording("yes", Locale.GERMANY, direct::get));
		assertEquals("Nein", UsabilityText.applicationWording("no", Locale.GERMANY, direct::get));
		assertEquals("Ja", UsabilityText.applicationWording("yes", Locale.forLanguageTag("de-AT"), direct::get));
		assertNull(UsabilityText.applicationWording("rootOnly", Locale.GERMANY, direct::get));
		assertNull(UsabilityText.applicationWording("rootOnly", Locale.JAPAN, direct::get));
		assertEquals("English", UsabilityText.applicationWording("rootOnly", Locale.US, direct::get));
	}

	@Test
	void actualBundlesKeepLanguageOwnershipAndTraditionalChinese() {
		assertEquals("Ja", UsabilityText.applicationWording("dialog.yes", Locale.forLanguageTag("de-AT")));
		assertEquals("確定", UsabilityText.applicationWording("dialog.ok", Locale.TAIWAN));
		assertEquals("确定", UsabilityText.applicationWording("dialog.ok", Locale.CHINA));
		assertEquals("OK", UsabilityText.applicationWording("dialog.ok", Locale.US));
		assertNull(UsabilityText.applicationWording("dialog.ok", Locale.forLanguageTag("zz")));
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.List;
import java.util.Locale;

import javax.swing.UIManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import com.microproject.util.Environment;

/** Issue #3273: the default font follows the interface language like Microsoft Office. */
@ResourceLock("LookAndFeel")
class DefaultUiFontTest {
	private static final String TASK_NAME = "\u65e5\u672c\u8a9e\u306e\u30bf\u30b9\u30af";
	private Locale locale;

	@BeforeEach
	void requireTheOfficeFonts() {
		List<String> families = List.of(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
		assumeTrue(Environment.isWindows() && families.contains("Segoe UI") && families.contains("Yu Gothic UI"),
			"Segoe UI and Yu Gothic UI are Windows fonts");
		locale = Locale.getDefault();
		Locale.setDefault(Locale.US);
		FlatLafSupport.initialize();
	}

	@AfterEach
	void restoreLocale() {
		if (locale == null) return;
		Locale.setDefault(locale);
		FlatLafSupport.initialize();
		FlatLafSupport.applyUserFontPreference("", 0);
	}

	@Test
	void theInterfaceLanguageChoosesTheFontAtNinePoints() throws Exception {
		assertDefault("Segoe UI", Locale.US);
		assertDefault("Segoe UI", Locale.GERMANY);
		assertDefault("Yu Gothic UI", Locale.JAPAN);
	}

	@Test
	void japaneseTaskNamesStayReadableInEveryStyleAndSize() {
		useDefaultFont();
		Font font = UIManager.getFont("Table.font");

		assertEquals("Segoe UI", font.getFamily(Locale.ROOT));
		assertReadable(font);
		// The fonts that the network chart and the Gantt annotations read from their names.
		assertReadable(FontUtil.getFont(null, Environment.NETWORK_FONT));
		assertReadable(FontUtil.getFont(null, Environment.GANTT_ANNOTATIONS_FONT));
		assertReadable(FontUtil.getFont("Segoe UI BOLD 14", Environment.DEFAULT_FONT));
	}

	@Test
	void aFontChosenInTheOptionsIsPreferred() {
		FlatLafSupport.applyUserFontPreference("Arial", 15);
		Font font = UIManager.getFont("Table.font");

		assertEquals("Arial", font.getFamily(Locale.ROOT));
		assertEquals(15, font.getSize());
		assertReadable(font);
	}

	private static void useDefaultFont() {
		FlatLafSupport.applyUserFontPreference("", 0);
	}

	private static void assertReadable(Font font) {
		for (Font variant : List.of(font, font.deriveFont(Font.BOLD), font.deriveFont(Font.ITALIC),
				font.deriveFont(Font.BOLD | Font.ITALIC, 22f), font.deriveFont(8f)))
			assertEquals(-1, variant.canDisplayUpTo(TASK_NAME), variant.toString());
	}

	private static void assertDefault(String family, Locale language) throws Exception {
		Locale.setDefault(language);
		var create = FlatLafSupport.class.getDeclaredMethod("createDefaultFont");
		create.setAccessible(true);
		Font font = (Font) create.invoke(null);
		assertEquals(family, font.getFamily(Locale.ROOT), language.toString());
		assertEquals(12, font.getSize());
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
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

/** Issue #3273: the default font is Segoe UI as in Microsoft Office, except where Japanese is expected. */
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
	void aJapaneseInterfaceOnAnotherWindowsUsesYuGothicUi() {
		assertDefault("Yu Gothic UI", Locale.JAPAN, Locale.US);
	}

	@Test
	void anyInterfaceOnAJapaneseWindowsUsesYuGothicUi() {
		assertDefault("Yu Gothic UI", Locale.US, Locale.JAPAN);
	}

	@Test
	void otherLanguagesOnAnotherWindowsUseSegoeUi() {
		assertDefault("Segoe UI", Locale.US, Locale.US);
		assertDefault("Segoe UI", Locale.GERMANY, Locale.GERMANY);
	}

	@Test
	void japaneseTaskNamesStayReadableInEveryStyleAndSize() {
		Font font = FlatLafSupport.createDefaultFont(Locale.US, Locale.US);

		assertEquals("Segoe UI", font.getFamily(Locale.ROOT));
		assertReadable(font);
		// The fonts that the network chart and the Gantt annotations read from their names.
		assertReadable(FontUtil.getFont(null, Environment.NETWORK_FONT));
		assertReadable(FontUtil.getFont(null, Environment.GANTT_ANNOTATIONS_FONT));
		assertReadable(FontUtil.getFont("Segoe UI BOLD 14", Environment.DEFAULT_FONT));
	}

	/** Issue #3400: charts paint each name themselves, and the JDK would take SimSun for a Japanese one. */
	@Test
	void chartsPaintJapaneseNamesInYuGothicUiAndLeaveOtherNamesAlone() {
		Font font = FlatLafSupport.createDefaultFont(Locale.US, Locale.US);
		for (Font variant : List.of(font, font.deriveFont(Font.BOLD), font.deriveFont(Font.ITALIC, 22f), font.deriveFont(8.5f))) {
			Font painted = FontUtil.withJapaneseFallback(variant, TASK_NAME);
			assertEquals("Yu Gothic UI", painted.getFamily(Locale.ROOT));
			assertEquals(variant.getStyle(), painted.getStyle());
			assertEquals(variant.getSize2D(), painted.getSize2D());
			assertEquals(-1, painted.canDisplayUpTo(TASK_NAME));
			assertSame(variant, FontUtil.withJapaneseFallback(variant, "Design review"));
		}
		Font chosen = new Font("MS Gothic", Font.PLAIN, 12);
		assertSame(chosen, FontUtil.withJapaneseFallback(chosen, TASK_NAME), "a font that has Japanese stays");
	}

	@Test
	void aFontChosenInTheOptionsIsPreferred() {
		FlatLafSupport.applyUserFontPreference("MS Gothic", 15);
		Font font = UIManager.getFont("Table.font");

		assertEquals("MS Gothic", font.getFamily(Locale.ROOT));
		assertEquals(15, font.getSize());
		assertReadable(font);
	}

	private static void assertReadable(Font font) {
		for (Font variant : List.of(font, font.deriveFont(Font.BOLD), font.deriveFont(Font.ITALIC),
				font.deriveFont(Font.BOLD | Font.ITALIC, 22f), font.deriveFont(8f)))
			assertEquals(-1, variant.canDisplayUpTo(TASK_NAME), variant.toString());
	}

	private static void assertDefault(String family, Locale ui, Locale windows) {
		Font font = FlatLafSupport.createDefaultFont(ui, windows);
		assertEquals(family, font.getFamily(Locale.ROOT), ui + " on " + windows);
		assertEquals(12, font.getSize());
	}
}

/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Font;
import java.awt.font.TextAttribute;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.microproject.util.Environment;

/** Issue #3400: which names a chart paints in a Japanese Gothic face, and what that face keeps of the font. */
class FontUtilTest {
	@Test
	void kanaIsJapaneseInEveryLanguage() {
		for (Locale locale : new Locale[] {Locale.US, Locale.JAPAN, Locale.SIMPLIFIED_CHINESE, Locale.KOREA}) {
			assertTrue(FontUtil.isJapanese("Design \u3068 review", locale, locale), locale.toString());
			assertTrue(FontUtil.isJapanese("\u30bf\u30b9\u30af", locale, locale), locale.toString());
		}
	}

	@Test
	void charactersWithoutKanaAreLeftToAChineseOrKoreanUser() {
		String design = "\u8a2d\u8a08";
		assertTrue(FontUtil.isJapanese(design, Locale.US, Locale.US));
		assertTrue(FontUtil.isJapanese(design, Locale.JAPAN, Locale.US));
		assertFalse(FontUtil.isJapanese(design, Locale.SIMPLIFIED_CHINESE, Locale.US));
		assertFalse(FontUtil.isJapanese(design, Locale.US, Locale.TRADITIONAL_CHINESE), "the language of Windows counts as well");
		assertFalse(FontUtil.isJapanese(design, Locale.KOREA, Locale.US));
	}

	@Test
	void otherTextIsNotJapanese() {
		assertFalse(FontUtil.isJapanese(null, Locale.US, Locale.US));
		assertFalse(FontUtil.isJapanese("", Locale.JAPAN, Locale.JAPAN));
		assertFalse(FontUtil.isJapanese("Design 1 \u00fc \ud55c", Locale.JAPAN, Locale.JAPAN));
	}

	@Test
	void anotherFamilyKeepsStyleSizeAndAttributes() {
		Font font = new Font(Font.DIALOG, Font.BOLD | Font.ITALIC, 12).deriveFont(13.5f)
			.deriveFont(Map.of(TextAttribute.UNDERLINE, TextAttribute.UNDERLINE_ON));
		Font other = FontUtil.withFamily(font, Font.MONOSPACED);

		assertEquals(Font.MONOSPACED, other.getFamily(Locale.ROOT));
		assertEquals(Font.BOLD | Font.ITALIC, other.getStyle());
		assertEquals(13.5f, other.getSize2D());
		assertEquals(TextAttribute.UNDERLINE_ON, other.getAttributes().get(TextAttribute.UNDERLINE));
	}

	@Test
	void otherSystemsKeepTheirFont() {
		assumeFalse(Environment.isWindows());
		Font font = new Font(Font.DIALOG, Font.PLAIN, 12);
		assertSame(font, FontUtil.withJapaneseFallback(font, "\u30bf\u30b9\u30af"));
	}
}

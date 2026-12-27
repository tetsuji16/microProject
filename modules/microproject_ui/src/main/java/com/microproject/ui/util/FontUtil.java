/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.util;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.Locale;
import java.util.Set;

import javax.swing.text.StyleContext;

import com.microproject.util.Environment;

public class FontUtil {
	private static final String JAPANESE_SAMPLE = "\u65e5\u672c\u8a9e";
	private static final Set<String> GOTHIC_FAMILIES = Set.of(
		"Yu Gothic UI", "Yu Gothic", "Meiryo UI", "Meiryo", "MS UI Gothic", "MS Gothic",
		"Hiragino Sans", "Hiragino Kaku Gothic ProN", "Hiragino Kaku Gothic Pro",
		"Noto Sans JP", "Noto Sans CJK JP", "Droid Sans Fallback");

	/**
	 * On Windows a font that is created by its family name draws only the characters it has. A font without Japanese,
	 * such as Segoe UI, is turned into one that takes the missing characters from a fallback font, also after
	 * {@code deriveFont}. macOS and Linux are unchanged.
	 */
	public static Font withFallback(Font font) {
		if (font == null || !Environment.isWindows() || font.canDisplayUpTo(JAPANESE_SAMPLE) < 0) return font;
		return StyleContext.getDefaultStyleContext().getFont(font.getName(), font.getStyle(), font.getSize());
	}

	/**
	 * Keeps a font for text without Japanese and selects an installed Gothic Japanese font when the text needs
	 * Japanese glyphs that the font's own family does not contain. The JDK composite fallback for Segoe UI depends
	 * on the startup locale and can use a serif Chinese face for Japanese on an English JVM (#3400).
	 */
	public static Font withJapaneseFallback(Font font, String text) {
		if (font == null || text == null || text.isEmpty() || !containsJapanese(text)) return font;
		Font nativeFace = new Font(font.getFamily(Locale.ROOT), font.getStyle(), font.getSize());
		if (nativeFace.canDisplayUpTo(text) < 0) return font;
		String[] available = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
		for (String family : available) {
			if (!GOTHIC_FAMILIES.contains(family)) continue;
			Font candidate = new Font(family, Font.PLAIN, 12).deriveFont(font.getStyle(), font.getSize2D());
			if (candidate.canDisplayUpTo(text) < 0) return candidate;
		}
		Font sansSerif = new Font(Font.SANS_SERIF, font.getStyle(), font.getSize()).deriveFont(font.getSize2D());
		return sansSerif.canDisplayUpTo(text) < 0 ? sansSerif : font;
	}

	private static boolean containsJapanese(String text) {
		for (int index = 0; index < text.length();) {
			int codePoint = text.codePointAt(index);
			Character.UnicodeScript script = Character.UnicodeScript.of(codePoint);
			if (script == Character.UnicodeScript.HAN || script == Character.UnicodeScript.HIRAGANA
					|| script == Character.UnicodeScript.KATAKANA)
				return true;
			index += Character.charCount(codePoint);
		}
		return false;
	}

	public static Font getFont(String fontName,int type){
		Font font=withFallback(Font.decode(Environment.getFont(type)));
		if (fontName==null) return font;
		Font newFont=Font.decode(fontName);
		if (newFont.getName().equals("_Default_"))
			return font.deriveFont(newFont.getStyle(),newFont.getSize()+font.getSize()-12);
		else return withFallback(newFont);
	}

}

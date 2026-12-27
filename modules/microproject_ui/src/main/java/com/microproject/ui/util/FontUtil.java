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
import java.awt.font.TextAttribute;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.swing.text.StyleContext;

import com.microproject.preference.ConfigurationFile;
import com.microproject.util.Environment;

public class FontUtil {
	private static final String JAPANESE_SAMPLE = "\u65e5\u672c\u8a9e";
	/** Gothic faces with Japanese that come with Windows, in the order of the default interface font. */
	private static final List<String> GOTHIC_FAMILIES = List.of(
		"Yu Gothic UI", "Yu Gothic", "Meiryo UI", "Meiryo", "MS UI Gothic", "MS Gothic");
	private static final Map<String, Boolean> HAS_JAPANESE = new ConcurrentHashMap<>();

	/** Read once: looking a font up is too slow for every name that a chart paints. */
	private static final class InstalledGothic {
		static final String FAMILY = GOTHIC_FAMILIES.stream()
			.filter(family -> new Font(family, Font.PLAIN, 12).getFamily(Locale.ROOT).equals(family))
			.filter(FontUtil::hasJapanese).findFirst().orElse(null);
	}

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
	 * The font in which a chart paints {@code text}. For the characters that Segoe UI does not have, {@link #withFallback}
	 * relies on the order of the JDK, which on a Windows that is not Japanese starts with SimSun, a thin serif face.
	 * A Japanese text takes an installed Gothic face instead, with the style, size and other attributes of the font
	 * (#3400). Every other text, and a text that the Gothic face cannot draw completely, keeps its font. macOS and
	 * Linux are unchanged.
	 */
	public static Font withJapaneseFallback(Font font, String text) {
		if (font == null || !Environment.isWindows()
				|| !isJapanese(text, Locale.getDefault(), ConfigurationFile.getProcessDisplayLocale())
				|| hasJapanese(font.getFamily(Locale.ROOT)) || InstalledGothic.FAMILY == null) return font;
		Font gothic = withFamily(font, InstalledGothic.FAMILY);
		return gothic.canDisplayUpTo(text) < 0 ? gothic : font;
	}

	private static boolean hasJapanese(String family) {
		return HAS_JAPANESE.computeIfAbsent(family,
			name -> new Font(name, Font.PLAIN, 12).canDisplayUpTo(JAPANESE_SAMPLE) < 0);
	}

	static Font withFamily(Font font, String family) {
		Map<TextAttribute, Object> attributes = new HashMap<>(font.getAttributes());
		attributes.put(TextAttribute.FAMILY, family);
		return new Font(attributes);
	}

	/** Kana is Japanese everywhere. Characters without kana are, unless Chinese or Korean is used, which has its own. */
	static boolean isJapanese(String text, Locale ui, Locale windows) {
		if (text == null) return false;
		boolean han = false;
		for (int index = 0; index < text.length();) {
			int codePoint = text.codePointAt(index);
			Character.UnicodeScript script = Character.UnicodeScript.of(codePoint);
			if (script == Character.UnicodeScript.HIRAGANA || script == Character.UnicodeScript.KATAKANA) return true;
			han |= script == Character.UnicodeScript.HAN;
			index += Character.charCount(codePoint);
		}
		return han && !usesHanWithoutKana(ui) && !usesHanWithoutKana(windows);
	}

	private static boolean usesHanWithoutKana(Locale locale) {
		return locale.getLanguage().equals("zh") || locale.getLanguage().equals("ko");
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

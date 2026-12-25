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
import javax.swing.text.StyleContext;
import com.microproject.util.Environment;
public class FontUtil {
	private static final String JAPANESE_SAMPLE = "\u65e5\u672c\u8a9e";

	/**
	 * On Windows a font that is created by its family name draws only the characters it has. A font without Japanese,
	 * such as Segoe UI, is turned into one that takes the missing characters from a fallback font, also after
	 * {@code deriveFont}. macOS and Linux are unchanged.
	 */
	public static Font withFallback(Font font) {
		if (font == null || !Environment.isWindows() || font.canDisplayUpTo(JAPANESE_SAMPLE) < 0) return font;
		return StyleContext.getDefaultStyleContext().getFont(font.getName(), font.getStyle(), font.getSize());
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

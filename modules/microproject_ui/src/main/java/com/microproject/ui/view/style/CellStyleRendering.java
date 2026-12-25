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
package com.microproject.ui.view.style;

import java.awt.Color;
import java.awt.Font;

import com.microproject.ui.util.FontUtil;
import com.microproject.view.configuration.CellFormat;
import com.microproject.view.configuration.shape.Colors;

/**
 * Converts the configuration values stored in {@link CellFormat} into the AWT objects the
 * Swing spreadsheet renderers need.
 * <p>
 * The conversion belongs to the UI boundary: core keeps the color keys and the font
 * specification unchanged, and this class applies the same lookups the configuration used
 * before (the {@link Colors} table, its system-color fallback, and {@code Font.decode}).
 */
public final class CellStyleRendering {
	private CellStyleRendering() {
	}

	public static Color foreground(CellFormat format) {
		return color(format == null ? null : format.getForeground());
	}

	public static Color background(CellFormat format) {
		return color(format == null ? null : format.getBackground());
	}

	public static Font font(CellFormat format) {
		String specification = format == null ? null : format.getFont();
		return specification == null ? null : FontUtil.withFallback(Font.decode(specification));
	}

	static Color color(String key) {
		return key == null ? null : Colors.findColor(key);
	}
}

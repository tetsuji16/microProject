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
package com.microproject.ui.dialog;

import java.awt.Font;
import java.util.Properties;

import com.microproject.model.task.Task;

/**
 * What the Font group set for one item of the Timeline. An attribute that is null was never set there
 * and still follows the task, so a workspace without formats looks as it did before (#4226).
 */
public record TimelineItemFormat(String family, Integer size, Boolean bold, Boolean italic, Boolean underline,
		Integer color, Integer background) {
	static final TimelineItemFormat NONE = new TimelineItemFormat(null, null, null, null, null, null, null);
	/** A color the user set back to Automatic, which differs from one that follows the task. */
	private static final int AUTOMATIC = -1;
	private static final int MAX_SIZE = 1000;

	public TimelineItemFormat withFamily(String value) {
		return new TimelineItemFormat(value, size, bold, italic, underline, color, background);
	}

	public TimelineItemFormat withSize(int value) {
		return new TimelineItemFormat(family, value, bold, italic, underline, color, background);
	}

	public TimelineItemFormat withBold(boolean value) {
		return new TimelineItemFormat(family, size, value, italic, underline, color, background);
	}

	public TimelineItemFormat withItalic(boolean value) {
		return new TimelineItemFormat(family, size, bold, value, underline, color, background);
	}

	public TimelineItemFormat withUnderline(boolean value) {
		return new TimelineItemFormat(family, size, bold, italic, value, color, background);
	}

	/** Sets the text color; null is Automatic. */
	public TimelineItemFormat withColor(Integer rgb) {
		return new TimelineItemFormat(family, size, bold, italic, underline, rgb == null ? AUTOMATIC : rgb, background);
	}

	/** Sets the color of the bar or callout; null is Automatic. */
	public TimelineItemFormat withBackground(Integer rgb) {
		return new TimelineItemFormat(family, size, bold, italic, underline, color, rgb == null ? AUTOMATIC : rgb);
	}

	/**
	 * How an item is drawn. {@code fill} is the color the user gave the item here; {@code labelBackground} is the
	 * cell background of the task, which the Timeline draws behind the name only. At most one of them is set.
	 */
	public record Look(String family, int size, boolean bold, boolean italic, boolean underline,
			Integer color, boolean ownColor, Integer fill, Integer labelBackground) {
		public Integer background() { return fill != null ? fill : labelBackground; }
	}

	/** This format over the format of the task and the Text Styles font of the Timeline. */
	Look over(Task task, Font base) {
		return new Look(family != null ? family : task.getFontFamily(),
			size != null ? size : task.getFontSize(),
			bold != null ? bold : task.isFontBold() || base.isBold(),
			italic != null ? italic : task.isFontItalic() || base.isItalic(),
			underline != null ? underline : task.isFontUnderline(),
			color != null ? rgb(color) : task.getFontColor(), color != null && rgb(color) != null,
			background != null ? rgb(background) : null,
			background != null ? null : task.getFontBackground());
	}

	private static Integer rgb(int value) { return value == AUTOMATIC ? null : Integer.valueOf(value); }

	void save(Properties p, String prefix) {
		put(p, prefix + "family", family);
		put(p, prefix + "size", size);
		put(p, prefix + "bold", bold);
		put(p, prefix + "italic", italic);
		put(p, prefix + "underline", underline);
		put(p, prefix + "color", colorText(color));
		put(p, prefix + "background", colorText(background));
	}

	/** Reads what {@link #save} wrote; a malformed attribute follows the task again. */
	static TimelineItemFormat restore(Properties p, String prefix) {
		String family = p.getProperty(prefix + "family");
		int size = ViewSettingsState.Codec.integer(p, prefix + "size", 0);
		return new TimelineItemFormat(family == null || family.isBlank() ? null : family,
			size > 0 && size <= MAX_SIZE ? size : null,
			flag(p.getProperty(prefix + "bold")), flag(p.getProperty(prefix + "italic")),
			flag(p.getProperty(prefix + "underline")),
			color(p.getProperty(prefix + "color")), color(p.getProperty(prefix + "background")));
	}

	private static void put(Properties p, String key, Object value) {
		if (value != null) p.setProperty(key, value.toString());
	}

	private static String colorText(Integer value) {
		return value == null ? null : value == AUTOMATIC ? "automatic" : String.format("%06x", value);
	}

	private static Integer color(String value) {
		if ("automatic".equals(value)) return AUTOMATIC;
		return value != null && value.matches("[0-9a-fA-F]{6}") ? Integer.valueOf(value, 16) : null;
	}

	private static Boolean flag(String value) {
		return "true".equals(value) ? Boolean.TRUE : "false".equals(value) ? Boolean.FALSE : null;
	}
}

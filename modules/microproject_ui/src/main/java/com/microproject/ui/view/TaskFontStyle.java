/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view;

import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.font.TextAttribute;
import java.util.HashMap;
import java.util.Map;

import javax.swing.UIManager;
import javax.swing.text.StyleContext;

import com.microproject.model.format.SheetTextFormat;
import com.microproject.model.task.Task;

/** Resolves optional task text formatting without changing the application defaults. */
public final class TaskFontStyle {
	private TaskFontStyle() {
	}

	public static Font resolveFont(Object object, Font fallback) {
		return resolveFont(object, fallback, null);
	}

	/**
	 * Resolves a sheet font from a per-task format and an optional category format.
	 * Per-task values win where they are set ({@code null} family, {@code 0} size); boolean
	 * flags are combined because stored task flags cannot distinguish "unset" from false.
	 */
	public static Font resolveFont(Object object, Font fallback, SheetTextFormat category) {
		Task task = object instanceof Task value ? value : null;
		if (fallback == null && task == null && category == null)
			return null;
		String family = task == null ? null : task.getFontFamily();
		int size = task == null ? 0 : task.getFontSize();
		if ((family == null || family.isBlank()) && category != null)
			family = category.family();
		if (size == 0 && category != null)
			size = category.size();
		boolean bold = (task != null && task.isFontBold()) || (category != null && category.bold());
		boolean italic = (task != null && task.isFontItalic()) || (category != null && category.italic());
		int style = (bold ? Font.BOLD : Font.PLAIN) | (italic ? Font.ITALIC : Font.PLAIN);
		boolean strikethrough = (task != null && (task.isFontStrikethrough() || task.isInactiveTask()))
			|| (category != null && category.strikethrough());
		boolean underline = (task != null && task.isFontUnderline()) || (category != null && category.underline());
		if (fallback == null || ((family == null || family.isBlank()) && size == 0 && style == Font.PLAIN
			&& !strikethrough && !underline))
			return fallback;
		FontKey key = new FontKey(fallback, family == null || family.isBlank() ? null : family, style, size, strikethrough, underline);
		synchronized (FONT_CACHE) {
			Font cached = FONT_CACHE.get(key);
			if (cached != null)
				return cached;
		}
		Font resolved = fallback.deriveFont(style, (float)(size == 0 ? fallback.getSize() : size));
		if (family != null && !family.isBlank())
			resolved = createFont(family, style, size == 0 ? fallback.getSize() : size);
		if (strikethrough || underline) {
			Map<TextAttribute, Object> attributes = new HashMap<>(resolved.getAttributes());
			if (strikethrough)
				attributes.put(TextAttribute.STRIKETHROUGH, TextAttribute.STRIKETHROUGH_ON);
			if (underline)
				attributes.put(TextAttribute.UNDERLINE, TextAttribute.UNDERLINE_ON);
			resolved = resolved.deriveFont(attributes);
		}
		synchronized (FONT_CACHE) {
			FONT_CACHE.put(key, resolved);
		}
		return resolved;
	}

	/**
	 * Creates a font that shows the characters its family lacks in another installed font. {@code new Font} paints a box
	 * for them, for example for Japanese task names in Arial.
	 */
	public static Font createFont(String family, int style, int size) {
		return StyleContext.getDefaultStyleContext().getFont(family, style, size);
	}

	private record FontKey(Font fallback, String family, int style, int size, boolean strikethrough, boolean underline) {
	}

	/** Small LRU of derived fonts so painting does not allocate a Font per cell/row. */
	private static final Map<FontKey, Font> FONT_CACHE = new java.util.LinkedHashMap<>(16, 0.75f, true) {
		private static final long serialVersionUID = 1L;

		@Override
		protected boolean removeEldestEntry(Map.Entry<FontKey, Font> eldest) {
			return size() > 32;
		}
	};

	/** Font for a non-task cell such as a column header or row number. */
	public static Font resolveFont(Font fallback, SheetTextFormat category) {
		return resolveFont(null, fallback, category);
	}

	public static Color resolveColor(Object object, Color fallback) {
		return resolveColor(object, fallback, null);
	}

	public static Color resolveColor(Object object, Color fallback, SheetTextFormat category) {
		Task task = object instanceof Task value ? value : null;
		if (task == null) {
			Integer rgb = category == null ? null : category.color();
			return rgb == null ? fallback : new Color(rgb.intValue());
		}
		if (task.isInactiveTask()) {
			Color disabled = UIManager.getColor("Label.disabledForeground");
			return disabled == null ? fallback.darker() : disabled;
		}
		Integer rgb = task.getFontColor() != null ? task.getFontColor() : (category == null ? null : category.color());
		return rgb == null ? fallback : new Color(rgb.intValue());
	}

	/** The task's cell fill color, or {@code fallback} when it has none. */
	public static Color resolveBackground(Object object, Color fallback) {
		return resolveBackground(object, fallback, null);
	}

	public static Color resolveBackground(Object object, Color fallback, SheetTextFormat category) {
		Task task = object instanceof Task value ? value : null;
		Integer rgb = task != null && task.getFontBackground() != null ? task.getFontBackground()
			: (category == null ? null : category.background());
		return rgb == null ? fallback : new Color(rgb.intValue());
	}

	public static void apply(Component component, Object object, boolean selected) {
		apply(component, object, selected, null);
	}

	/** Applies a category format only to attributes the task itself has not set. */
	public static void apply(Component component, Object object, boolean selected, SheetTextFormat category) {
		if (component == null)
			return;
		component.setFont(resolveFont(object, component.getFont(), category));
		if (!selected) {
			component.setForeground(resolveColor(object, component.getForeground(), category));
			Color fill = resolveBackground(object, null, category);
			if (fill != null)
				component.setBackground(fill);
		}
	}
}

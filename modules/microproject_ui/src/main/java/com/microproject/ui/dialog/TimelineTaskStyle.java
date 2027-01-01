/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import com.microproject.model.task.Task;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** View-local typography. The old task style is a read-only fallback, never an edit target. */
public record TimelineTaskStyle(String family, int size, Integer color, boolean bold, boolean italic,
		boolean strikethrough, boolean underline, Integer background, boolean fillOverride) {
	static TimelineTaskStyle fromTask(Task task) {
		return new TimelineTaskStyle(task.getFontFamily(), task.getFontSize(), task.getFontColor(), task.isFontBold(),
			task.isFontItalic(), task.isFontStrikethrough(), task.isFontUnderline(), task.getFontBackground(), false);
	}

	String encode() {
		String familyCode = family == null ? "-" : Base64.getUrlEncoder().withoutPadding().encodeToString(family.getBytes(StandardCharsets.UTF_8));
		int flags = (bold ? 1 : 0) | (italic ? 2 : 0) | (underline ? 4 : 0) | (strikethrough ? 8 : 0) | (fillOverride ? 16 : 0);
		return familyCode + "|" + size + "|" + value(color) + "|" + flags + "|" + value(background);
	}
	private static String value(Integer rgb) { return rgb == null ? "-" : Integer.toHexString(rgb); }
	private static Integer rgb(String value) {
		if ("-".equals(value)) return null;
		if (!value.matches("[0-9a-fA-F]{1,6}")) throw new IllegalArgumentException("color");
		return Integer.parseInt(value,16);
	}
	static TimelineTaskStyle decode(String value) {
		if (value == null || value.length() > 4096) return null;
		try {
			var part = value.split("\\|",-1);
			if (part.length != 5) return null;
			String family = "-".equals(part[0]) ? null : new String(Base64.getUrlDecoder().decode(part[0]),StandardCharsets.UTF_8);
			int size = Integer.parseInt(part[1]), flags = Integer.parseInt(part[3]);
			if (size < 0 || size > 1024 || flags < 0 || flags > 31) return null;
			return new TimelineTaskStyle(family,size,rgb(part[2]),(flags&1)!=0,(flags&2)!=0,(flags&8)!=0,
				(flags&4)!=0,rgb(part[4]),(flags&16)!=0);
		} catch (IllegalArgumentException malformed) { return null; }
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.reports.text;

import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Shared line wrapping used by report pagination and painting. */
public final class ReportTextLayout {
	private static final FontMetrics METRICS = createMetrics();
	private static final Pattern HARD_BREAK = Pattern.compile("\\R");

	private ReportTextLayout() { }

	private static FontMetrics createMetrics() {
		Graphics2D graphics = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
		try { return graphics.getFontMetrics(ReportFontProvider.regular(10)); }
		finally { graphics.dispose(); }
	}

	public static List<String> wrap(String text, int width) {
		if (text == null || text.isEmpty()) return List.of("");
		if (METRICS.stringWidth(text) <= width && !HARD_BREAK.matcher(text).find()) return List.of(text);
		ArrayList<String> lines = new ArrayList<>();
		Locale locale = Locale.getDefault(Locale.Category.FORMAT);
		BreakIterator lineBreaks = BreakIterator.getLineInstance(locale);
		BreakIterator characters = BreakIterator.getCharacterInstance(locale);
		for (String paragraph : HARD_BREAK.split(text, -1)) {
			if (paragraph.isEmpty()) lines.add("");
			else wrapParagraph(paragraph, Math.max(0, width), lineBreaks, characters, lines);
		}
		return List.copyOf(lines);
	}

	private static void wrapParagraph(String text, int width, BreakIterator lineBreaks,
			BreakIterator characters, List<String> lines) {
		lineBreaks.setText(text);
		characters.setText(text);
		for (int start = 0; start < text.length();) {
			int first = characters.following(start);
			int fit = start;
			for (int end = first; end != BreakIterator.DONE; end = characters.next()) {
				if (METRICS.stringWidth(text.substring(start, end)) > width) break;
				fit = end;
			}
			int end = fit;
			if (fit == start) {
				// A single cluster can be wider than the cell. Keep it intact and make progress.
				end = first;
			} else if (fit < text.length() && !lineBreaks.isBoundary(fit)) {
				int opportunity = lineBreaks.preceding(fit);
				if (opportunity > start && characters.isBoundary(opportunity)) end = opportunity;
			}
			lines.add(text.substring(start, end));
			start = end;
		}
	}

	public static int lineCount(String text, int width) { return wrap(text, width).size(); }
}

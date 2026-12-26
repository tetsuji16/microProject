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
import java.util.BitSet;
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
		return wrap(text, width, Locale.getDefault(Locale.Category.FORMAT));
	}

	public static List<String> wrap(String text, int width, Locale locale) {
		if (text == null || text.isEmpty()) return List.of("");
		if (text.length() <= 128 && METRICS.stringWidth(text) <= width && !HARD_BREAK.matcher(text).find()) return List.of(text);
		ArrayList<String> lines = new ArrayList<>();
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
		BitSet legal = new BitSet(text.length() + 1);
		for (int offset = lineBreaks.first(); offset != BreakIterator.DONE; offset = lineBreaks.next())
			legal.set(offset);
		// Sequentially walk grapheme boundaries once: random seeking can re-scan
		// context, and measuring every prefix repeatedly shapes the same text.
		BitSet graphemes = new BitSet(text.length() + 1);
		for (int offset = characters.first(); offset != BreakIterator.DONE; offset = characters.next())
			graphemes.set(offset);
		legal.and(graphemes);
		int[] boundaries = graphemes.stream().toArray();
		for (int first = 0; first < boundaries.length - 1;) {
			int last = width == 0 ? first : lastFitting(text, boundaries, first, width);
			// A lone oversized cluster is handed to the existing clipped painter; never split it.
			int end = last == first ? boundaries[first + 1] : boundaries[last];
			if (last > first && last < boundaries.length - 1) {
				int earlier = legal.previousSetBit(end);
				if (earlier > boundaries[first]) end = earlier;
			}
			lines.add(text.substring(boundaries[first], end));
			first = end == boundaries[first + 1] ? first + 1 : end == boundaries[last] ? last
				: java.util.Arrays.binarySearch(boundaries, first + 1, last, end);
		}
	}

	/** Exponentially bracket the fit, then measure only the prefixes needed inside that bracket. */
	private static int lastFitting(String text, int[] boundaries, int first, int width) {
		int start = boundaries[first];
		int lo = first;
		int limit = boundaries.length - 1;
		for (long step = 1; lo < limit; step *= 2) {
			int hi = (int) Math.min(limit, first + step);
			if (spanWidth(text, start, boundaries[hi]) <= width) {
				lo = hi;
			} else {
				while (hi - lo > 1) {
					int mid = lo + (hi - lo) / 2;
					if (spanWidth(text, start, boundaries[mid]) <= width) lo = mid;
					else hi = mid;
				}
				break;
			}
		}
		return lo;
	}

	private static int spanWidth(String text, int start, int end) {
		return end == start + 1 && text.charAt(start) < 128 ? METRICS.charWidth(text.charAt(start)) : METRICS.stringWidth(text.substring(start, end));
	}

	public static int lineCount(String text, int width, Locale locale) { return wrap(text, width, locale).size(); }
	public static int lineCount(String text, int width) { return wrap(text, width).size(); }
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import java.awt.Font;
import java.awt.font.TextAttribute;
import java.awt.geom.AffineTransform;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfGraphics2D;
import org.openpdf.text.pdf.PdfDictionary;
import org.openpdf.text.pdf.PdfName;
import org.openpdf.text.pdf.PdfObject;
import org.openpdf.text.pdf.PdfString;

/** Shared physical font runs. Only graph cells may be shortened at the clip boundary. */
final class GraphPdfGraphics extends PdfGraphics2D {
	private final LocalPdfFonts mapper;
	private final boolean graph;

	GraphPdfGraphics(PdfContentByte content, float width, float height, LocalPdfFonts mapper) {
		this(content, width, height, mapper, true);
	}

	static GraphPdfGraphics report(PdfContentByte content, float width, float height, LocalPdfFonts mapper) {
		return new GraphPdfGraphics(content, width, height, mapper, false);
	}

	private GraphPdfGraphics(PdfContentByte content, float width, float height, LocalPdfFonts mapper, boolean graph) {
		super(content, width, height, mapper, false, false, 0);
		this.graph = graph;
		this.mapper = mapper;
		setCompositeFontDrawerEnabled(false);
	}

	private GraphPdfGraphics(GraphPdfGraphics parent) {
		super(parent);
		this.mapper = parent.mapper;
		this.graph = parent.graph;
		setCompositeFontDrawerEnabled(false);
	}

	@Override protected PdfGraphics2D createChild() { return new GraphPdfGraphics(this); }

	@Override public void drawString(String text, float x, float y) {
		Font original = getFont();
		List<Run> runs = runs(text, original);
		var clip = getClip();
		if (graph && clip != null && !text.chars().allMatch(c -> c < 128)) {
			var box = clip.getBounds2D();
			// A clipped slice that starts off this page belongs to the page tiler, not to ellipsis handling.
			if (x >= box.getMinX() && box.getWidth() > 0) {
				double budget = box.getMaxX() - x - 1;
				if (text.endsWith("...") || text.endsWith("…"))
					budget = Math.min(budget, original.getStringBounds(text, getFontRenderContext()).getWidth());
				if (advance(runs) > budget) {
					text = shorten(text, budget, original);
					if (text.isEmpty()) return;
					runs = runs(text, original);
				}
			}
		}
		boolean mixedFaces = runs.size() > 1 || graph && !text.chars().allMatch(c -> c < 128);
		if (mixedFaces) {
			PdfDictionary properties = new PdfDictionary();
			properties.put(PdfName.ACTUALTEXT, new PdfString(text, PdfObject.TEXT_UNICODE));
			getContent().beginMarkedContentSequence(PdfName.SPAN, properties, true);
		}
		try {
			for (Run run : runs) {
				setFont(run.font());
				super.drawString(run.text(), x, y);
				x += run.width();
			}
		} finally {
			setFont(original);
			if (mixedFaces) getContent().endMarkedContentSequence();
		}
	}

	private record Run(String text, Font font, float width) { }

	private List<Run> runs(String text, Font original) {
		List<Run> result = new ArrayList<>();
		var whole = mapper.covering(text, original.isBold());
		for (int start = 0; start < text.length();) {
			LocalPdfFonts.Face selected = whole != null ? whole : mapper.select(text.codePointAt(start), original.isBold());
			int end = whole != null ? text.length() : start + Character.charCount(text.codePointAt(start));
			while (end < text.length() && mapper.select(text.codePointAt(end), original.isBold()) == selected)
				end += Character.charCount(text.codePointAt(end));
			var attributes = new HashMap<>(original.getAttributes());
			attributes.remove(TextAttribute.FAMILY);
			attributes.remove(TextAttribute.WEIGHT);
			Font face = selected.font().deriveFont(attributes);
			String run = text.substring(start, end);
			float width;
			if (run.length() == 1) {
				width = mapper.awtToPdf(face).getWidthPoint(run, face.getSize2D());
			} else {
				// Match PdfGraphics2D's high-resolution AWT advance, which it fits to the PDF face.
				float scale = 1000f / face.getSize2D();
				Font measured = face.deriveFont(AffineTransform.getScaleInstance(scale, scale));
				width = (float) (measured.getStringBounds(run, getFontRenderContext()).getWidth() / scale);
			}
			result.add(new Run(run, face, width));
			start = end;
		}
		return result;
	}

	private static double advance(List<Run> runs) {
		double width = 0;
		for (Run run : runs) width += run.width();
		return width;
	}

	private String shorten(String text, double budget, Font original) {
		String suffix = text.endsWith("…") ? "…" : "...";
		if (advance(runs(suffix, original)) > budget) return "";
		String body = text.endsWith(suffix) ? text.substring(0, text.length() - suffix.length()) : text;
		BreakIterator it = BreakIterator.getCharacterInstance(Locale.ROOT);
		it.setText(body);
		List<Integer> ends = new ArrayList<>();
		for (int end = it.first(); end != BreakIterator.DONE; end = it.next()) ends.add(end);
		int lo = 0, hi = ends.size() - 1;
		while (lo < hi) {
			int mid = (lo + hi + 1) >>> 1;
			if (advance(runs(body.substring(0, ends.get(mid)) + suffix, original)) <= budget) lo = mid;
			else hi = mid - 1;
		}
		return body.substring(0, ends.get(lo)) + suffix;
	}
}

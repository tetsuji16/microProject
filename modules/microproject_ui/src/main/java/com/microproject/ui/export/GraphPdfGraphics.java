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
import java.util.Objects;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import org.openpdf.text.pdf.DefaultFontMapper;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfGraphics2D;
import org.openpdf.text.pdf.PdfDictionary;
import org.openpdf.text.pdf.PdfName;
import org.openpdf.text.pdf.PdfObject;
import org.openpdf.text.pdf.PdfString;
import com.microproject.reports.text.ReportFontProvider;

/** Keep the original graph metrics and WinAnsi faces, using a bundled face for Unicode runs. */
final class GraphPdfGraphics extends PdfGraphics2D {
	private static final Charset WIN_ANSI = Charset.forName("windows-1252");
	private final CharsetEncoder winAnsi = WIN_ANSI.newEncoder();
	private final DefaultFontMapper mapper;

	GraphPdfGraphics(PdfContentByte content, float width, float height, DefaultFontMapper bundled) {
		this(content, width, height, new GraphFontMapper(bundled));
	}

	private GraphPdfGraphics(PdfContentByte content, float width, float height, GraphFontMapper mapper) {
		super(content, width, height, mapper, false, false, 0);
		this.mapper = mapper;
		// Font runs are selected explicitly, independent of optional access to JDK-internal composite fonts.
		setCompositeFontDrawerEnabled(false);
	}

	private GraphPdfGraphics(GraphPdfGraphics parent) {
		super(parent);
		this.mapper = parent.mapper;
		setCompositeFontDrawerEnabled(false);
	}

	@Override protected PdfGraphics2D createChild() { return new GraphPdfGraphics(this); }

	@Override public void drawString(String text, float x, float y) {
		if (winAnsi.canEncode(text)) {
			super.drawString(text, x, y);
			return;
		}
		Font original = getFont();
		// OpenPDF fits each run to the AWT face by adding character spacing. Measuring a replacement
		// in the missing-glyph face can yield almost a full em of NEGATIVE spacing for two ideographs.
		Font bundled = original.isBold() ? ReportFontProvider.bold(original.getSize2D()) : ReportFontProvider.regular(original.getSize2D());
		var attributes = new HashMap<>(original.getAttributes());
		attributes.remove(TextAttribute.FAMILY);
		Font unicode = new UnicodeRunFont(bundled.deriveFont(attributes));
		List<Run> runs = runs(text, original, unicode);
		var clip = getClip();
		if (clip != null) {
			var box = clip.getBounds2D();
			// A clipped slice that starts off this page belongs to the page tiler, not to ellipsis handling.
			if (x >= box.getMinX() && box.getWidth() > 0) {
				double budget = box.getMaxX() - x - 1;
				if (text.endsWith("...") || text.endsWith("…"))
					budget = Math.min(budget, original.getStringBounds(text, getFontRenderContext()).getWidth());
				if (advance(runs) > budget) {
					text = shorten(text, budget, original, unicode);
					if (text.isEmpty()) return;
					runs = runs(text, original, unicode);
				}
			}
		}
		boolean mixedFaces = runs.size() > 1
				&& text.codePoints().allMatch(c -> unicode.canDisplay(c) || (Character.isBmpCodePoint(c) && winAnsi.canEncode((char)c)));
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

	private List<Run> runs(String text, Font original, Font unicode) {
		List<Run> result = new ArrayList<>();
		for (int start = 0; start < text.length();) {
			boolean useBundled = unicode.canDisplay(text.codePointAt(start));
			int end = start + Character.charCount(text.codePointAt(start));
			while (end < text.length() && unicode.canDisplay(text.codePointAt(end)) == useBundled)
				end += Character.charCount(text.codePointAt(end));
			Font face = useBundled ? unicode : original;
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

	private String shorten(String text, double budget, Font original, Font unicode) {
		String suffix = text.endsWith("…") ? "…" : "...";
		if (advance(runs(suffix, original, unicode)) > budget) return "";
		String body = text.endsWith(suffix) ? text.substring(0, text.length() - suffix.length()) : text;
		BreakIterator it = BreakIterator.getCharacterInstance(Locale.ROOT);
		it.setText(body);
		List<Integer> ends = new ArrayList<>();
		for (int end = it.first(); end != BreakIterator.DONE; end = it.next()) ends.add(end);
		int lo = 0, hi = ends.size() - 1;
		while (lo < hi) {
			int mid = (lo + hi + 1) >>> 1;
			if (advance(runs(body.substring(0, ends.get(mid)) + suffix, original, unicode)) <= budget) lo = mid;
			else hi = mid - 1;
		}
		return body.substring(0, ends.get(lo)) + suffix;
	}

	// PdfGraphics2D caches faces by AWT full name. Keep the two private keys distinct from
	// any actual AWT face, including a user's Noto face used for ordinary WinAnsi text.
	private static final String REGULAR_RUN = "microProject PDF Unicode:regular";
	private static final String BOLD_RUN = "microProject PDF Unicode:bold";

	private static final class GraphFontMapper extends DefaultFontMapper {
		GraphFontMapper(DefaultFontMapper bundled) {
			// Already chose our embedded face. A second lookup via new Font("Dialog", ...)
			// depends on the host's logical full name and can silently return WinAnsi.
			putName(REGULAR_RUN, Objects.requireNonNull(bundled.getBaseFontParameters(PageablePdfWriter.REGULAR_FACE)));
			putName(BOLD_RUN, Objects.requireNonNull(bundled.getBaseFontParameters(PageablePdfWriter.BOLD_FACE)));
		}
	}

	/** Use the physical bundled metrics and a distinct OpenPDF face-cache key. */
	private static final class UnicodeRunFont extends Font {
		private static final long serialVersionUID = 1L;
		UnicodeRunFont(Font source) { super(source); }
		@Override public String getFontName() { return isBold() ? BOLD_RUN : REGULAR_RUN; }
	}
}

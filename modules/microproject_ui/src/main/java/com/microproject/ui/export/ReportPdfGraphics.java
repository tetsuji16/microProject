/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import java.awt.Font;
import java.util.HashMap;
import java.util.Map;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.DefaultFontMapper;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfGraphics2D;

/** Refuse missing glyphs at the actual report PDF text-painting boundary, including scaled child graphics. */
final class ReportPdfGraphics extends PdfGraphics2D {
	private final DefaultFontMapper mapper;
	private final Map<String, BaseFont> faces;

	ReportPdfGraphics(PdfContentByte content, float width, float height, DefaultFontMapper mapper) {
		super(content, width, height, mapper, false, false, 0);
		this.mapper = mapper;
		this.faces = new HashMap<>();
		setCompositeFontDrawerEnabled(false);
	}

	private ReportPdfGraphics(ReportPdfGraphics parent) {
		super(parent);
		this.mapper = parent.mapper;
		this.faces = parent.faces;
		setCompositeFontDrawerEnabled(false);
	}

	@Override protected PdfGraphics2D createChild() { return new ReportPdfGraphics(this); }

	@Override public void drawString(String text, float x, float y) {
		if (!text.isEmpty()) {
			Font face = getFont();
			String name = face.getFontName();
			// The same actual font mapping is used for painting; do not trust a host fallback glyph.
			BaseFont pdfFace = faces.computeIfAbsent(name, ignored -> mapper.awtToPdf(face));
			for (int offset = 0; offset < text.length();) {
				int cp = text.codePointAt(offset);
				if (!nonPrintingControl(cp) && (!face.canDisplay(cp) || !pdfFace.charExists(cp))) throw new UnsupportedReportPdfGlyph(cp);
				offset += Character.charCount(cp);
			}
		}
		super.drawString(text, x, y);
    }

    /** These are text formatting controls, not independent painted glyphs.
     * Preserve the input to the renderer; this does not assert shaping or extraction of controls. */
    private static boolean nonPrintingControl(int cp) {
        return cp == '\t' || cp >= 0x200B && cp <= 0x200F
            || cp >= 0x202A && cp <= 0x202E || cp >= 0x2060 && cp <= 0x2064
            || cp >= 0x2066 && cp <= 0x2069 || cp == 0xFEFF
            || cp >= 0xFE00 && cp <= 0xFE0F || cp >= 0xE0100 && cp <= 0xE01EF;
    }
}


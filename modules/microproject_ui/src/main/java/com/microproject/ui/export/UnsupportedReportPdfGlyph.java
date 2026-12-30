/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.ResourceBundle;

/** Carries only the missing Unicode code point, not private report contents. */
final class UnsupportedReportPdfGlyph extends IllegalStateException {
	private static final long serialVersionUID = 1L;
	private final String codePoint;

	UnsupportedReportPdfGlyph(int cp) {
		super("Report PDF font cannot render " + formatCodePoint(cp));
		codePoint = formatCodePoint(cp);
	}

	private static String formatCodePoint(int cp) { return String.format(Locale.ROOT, "U+%04X", cp); }

	String userMessage(Locale locale) {
		String pattern = ResourceBundle.getBundle("com.microproject.ui.export.ReportPdfErrors", locale,
			ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES))
			.getString("unsupportedGlyph");
		return new MessageFormat(pattern, locale).format(new Object[] { codePoint });
	}
}

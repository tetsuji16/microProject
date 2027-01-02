/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.reports.text;

import java.awt.Font;

/** Use the platform composite font for report layout and printing. */
public final class ReportFontProvider {
	private static final Font REGULAR = new Font(Font.SANS_SERIF, Font.PLAIN, 10);
	private static final Font BOLD = REGULAR.deriveFont(Font.BOLD);

	private ReportFontProvider() { }

	public static Font regular(float size) { return REGULAR.deriveFont(size); }
	public static Font bold(float size) { return BOLD.deriveFont(size); }
}

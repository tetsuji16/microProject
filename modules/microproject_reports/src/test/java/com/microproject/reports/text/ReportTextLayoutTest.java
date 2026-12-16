/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.reports.text;

import java.awt.image.BufferedImage;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReportTextLayoutTest {
	@Test
	void latinWordsWrapWithoutSplittingWhenALegalBoundaryFits() {
		String text = "alpha beta gamma";
		var lines = ReportTextLayout.wrap(text, width("alpha be"));
		assertEquals(List.of("alpha ", "beta ", "gamma"), lines);
		assertEquals(text, String.join("", lines));
	}

	@Test
	void cjkUsesLineBoundariesBeforeTheGraphemeFallback() {
		String text = "前工程、次工程";
		var lines = ReportTextLayout.wrap(text, width("前工程"));
		assertTrue(lines.size() > 1);
		assertTrue(lines.stream().noneMatch(line -> line.startsWith("、")), lines.toString());
		assertEquals(text, String.join("", lines));
	}

	@Test
	void narrowColumnsDoNotSplitCombiningOrZwjClusters() {
		String accent = "e\u0301";
		String emoji = "👩‍💻";
		assertEquals(List.of(accent, emoji, "Z"), ReportTextLayout.wrap(accent + emoji + "Z", 0));
	}

	@Test
	void hardBreaksPreserveBlankAndTrailingLinesButAreNotPaintedAsGlyphs() {
		assertEquals(List.of("one", "", "二", ""), ReportTextLayout.wrap("one\r\n\r\n二\n", 1000));
		assertEquals(4, ReportTextLayout.lineCount("one\r\n\r\n二\n", 1000));
	}

	private static int width(String text) {
		var graphics = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
		try { return graphics.getFontMetrics(ReportFontProvider.regular(10)).stringWidth(text); }
		finally { graphics.dispose(); }
	}
}

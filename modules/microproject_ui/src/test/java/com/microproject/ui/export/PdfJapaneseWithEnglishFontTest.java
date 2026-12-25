/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.openpdf.text.Document;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.PdfWriter;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

import com.microproject.ui.util.FontUtil;
import com.microproject.util.Environment;

/** Issue #3273: a Japanese task name drawn with the English default font reaches PDF, print and images. */
class PdfJapaneseWithEnglishFontTest {
	private static final String TASK_NAME = "\u65e5\u672c\u8a9e\u306e\u30bf\u30b9\u30af";

	@Test
	void japaneseTextWithSegoeIsSelectableInThePdfAndPaintedOnPaper() throws Exception {
		assumeTrue(Environment.isWindows() && List.of(GraphicsEnvironment.getLocalGraphicsEnvironment()
			.getAvailableFontFamilyNames()).contains("Segoe UI"), "Segoe UI is a Windows font");
		Font font = FontUtil.getFont("Segoe UI BOLD 12", Environment.DEFAULT_FONT);

		ByteArrayOutputStream pdf = new ByteArrayOutputStream();
		Document document = new Document();
		PdfWriter writer = PdfWriter.getInstance(document, pdf);
		document.open();
		var graphics = new GraphPdfGraphics(writer.getDirectContent(), 595, 842,
			PageablePdfWriter.embeddedJapaneseFontMapper());
		graphics.setFont(font);
		graphics.drawString(TASK_NAME, 40, 40);
		graphics.dispose();
		document.close();
		PdfReader reader = new PdfReader(pdf.toByteArray());
		String text = new PdfTextExtractor(reader).getTextFromPage(1);
		reader.close();
		assertTrue(text.contains(TASK_NAME), text);

		// Printing and image export paint with the same font through Java2D.
		BufferedImage paper = new BufferedImage(200, 40, BufferedImage.TYPE_INT_RGB);
		var page = paper.createGraphics();
		assertTrue(font.canDisplayUpTo(TASK_NAME) < 0, font.toString());
		page.setFont(font);
		page.drawString(TASK_NAME, 4, 24);
		page.dispose();
	}
}

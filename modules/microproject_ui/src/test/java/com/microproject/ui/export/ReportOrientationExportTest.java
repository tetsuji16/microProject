/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

import com.microproject.field.Field;
import com.microproject.reports.model.ReportModel;
import com.microproject.reports.render.ReportPrintable;
import com.microproject.ui.print.GraphPageable;

/** #2445: a report comes out in the orientation it was set to, and its last column is painted on the page. */
class ReportOrientationExportTest {
	private static final String MARK = "LASTCOL";
	@TempDir Path directory;

	@ParameterizedTest(name = "portrait={0}, rows={1}, language={2}")
	@CsvSource({ "false, 2, en", "true, 2, en", "false, 2, ja", "true, 2, ja", "false, 90, en", "true, 90, ja" })
	void pdfPngAndPreviewUseTheChosenOrientationAndPaintTheLastColumn(boolean portrait, int rows, String language)
			throws Exception {
		Locale original = Locale.getDefault();
		Locale.setDefault(Locale.forLanguageTag(language));
		try {
			ReportModel marked = model(portrait, rows, MARK);
			ReportPrintable report = new ReportPrintable(marked);
			double width = portrait ? 612 : 1008, height = portrait ? 1008 : 612;

			java.awt.print.PageFormat format = report.getPageFormat(0);
			assertEquals(width, format.getWidth(), 0.01, "page width seen by the preview and the writers");
			assertEquals(height, format.getHeight(), 0.01, "page height seen by the preview and the writers");

			File pdf = directory.resolve("report.pdf").toFile();
			new PageablePdfWriter().write(new GraphPageable(report, false), pdf, ignored -> { });
			try (PdfReader reader = new PdfReader(java.nio.file.Files.readAllBytes(pdf.toPath()))) {
				assertEquals(report.getNumberOfPages(), reader.getNumberOfPages());
				Rectangle size = reader.getPageSizeWithRotation(1);
				assertEquals(width, size.getWidth(), 0.01, "PDF page width");
				assertEquals(height, size.getHeight(), 0.01, "PDF page height");
				StringBuilder text = new StringBuilder();
				for (int page = 1; page <= reader.getNumberOfPages(); page++)
					text.append(new PdfTextExtractor(reader).getTextFromPage(page));
				assertTrue(text.toString().contains(MARK), "the last column's text is in the PDF");
			}

			File png = directory.resolve("report.png").toFile();
			new PageablePngWriter().write(new GraphPageable(report, false), png, ignored -> { });
			BufferedImage image = ImageIO.read(png);
			assertEquals((int) width, image.getWidth(), "PNG width");
			assertEquals((int) height, image.getHeight(), "PNG height");

			// The text has to be painted inside the page, not only present in the PDF text layer: every page that
			// holds the last column differs from the same page rendered without the marker.
			ReportPrintable blank = new ReportPrintable(model(portrait, rows, ""));
			assertEquals(report.getNumberOfPages(), blank.getNumberOfPages());
			int pagesWithMark = 0;
			for (int page = 0; page < report.getNumberOfPages(); page++) {
				var segment = report.layout().segment(report.layout().page(page).segmentIndex());
				if (segment.endColumn() != marked.columns().size()) continue;
				pagesWithMark++;
				long changed = differingPixels(render(report, page), render(blank, page));
				assertTrue(changed > 20 * Math.min(rows, report.layout().page(page).endRow()
						- report.layout().page(page).firstRow()),
					"the last column is painted on page " + (page + 1) + " (" + changed + " pixels)");
			}
			assertTrue(pagesWithMark > 0, "some page holds the last column");
			if (rows > 2) assertTrue(report.getNumberOfPages() > 1, "the long report keeps its page breaks");
		} finally {
			Locale.setDefault(original);
		}
	}

	private static ReportModel model(boolean portrait, int rows, String mark) {
		List<Field> columns = List.of(field("Field.name", "Task"), field("Field.start", "Start"),
			field("Field.finish", "Finish"), field("Field.notes", "Mark"));
		List<List<Object>> values = new ArrayList<>();
		for (int row = 0; row < rows; row++)
			values.add(List.of("Task " + row, "2026-06-01", "2026-06-02", mark));
		return new ReportModel("Orientation", columns, values, new int[] { 200, 150, 150, 150 }, -1,
			Collections.nCopies(rows, null), "Plan", false, false, portrait);
	}

	private static Field field(String id, String name) {
		Field field = new Field();
		field.setId(id);
		field.setName(name);
		field.setColumnWidth(150);
		return field;
	}

	private static BufferedImage render(ReportPrintable report, int page) throws Exception {
		java.awt.print.PageFormat format = report.getPageFormat(page);
		BufferedImage image = new BufferedImage((int) format.getWidth(), (int) format.getHeight(), BufferedImage.TYPE_INT_ARGB);
		var graphics = image.createGraphics();
		try { report.print(graphics, format, page); } finally { graphics.dispose(); }
		return image;
	}

	private static long differingPixels(BufferedImage a, BufferedImage b) {
		long count = 0;
		for (int y = 0; y < a.getHeight(); y++)
			for (int x = 0; x < a.getWidth(); x++)
				if (a.getRGB(x, y) != b.getRGB(x, y)) count++;
		return count;
	}
}

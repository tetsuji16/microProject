/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.reports.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.field.Field;
import com.microproject.reports.model.ReportLayout;
import com.microproject.reports.model.ReportModel;
import com.microproject.reports.text.ReportFontProvider;
import com.microproject.reports.text.ReportTextLayout;

class ReportRenderingTest {
	@Test
	void bandedRowsPaintOnlyAlternatingDataRowsAndKeepExactTableGeometry() throws Exception {
		var model = new ReportModel("Report", List.of(field("Field.name", "Name")),
			List.of(List.of("One"), List.of("Two"), List.of("Three")), new int[] { 400 }, -1,
			java.util.Arrays.asList(null, null, null), "Project", false, false, false);
		var plain = new ReportPrintable(model);
		var styled = new ReportPrintable(model, true);
		assertEquals(plain.getNumberOfPages(), styled.getNumberOfPages());
		assertEquals(plain.tableBounds(0), styled.tableBounds(0));
		assertFalse(styled.tableBounds(0).contains(0, 0));
		var format = styled.getPageFormat(0);
		var bounds = styled.tableBounds(0);
		double sx = format.getImageableWidth() / 1008;
		double sy = format.getImageableHeight() / 612;
		assertEquals(format.getImageableX() + 20 * sx, bounds.x(), 1e-9);
		assertEquals(format.getImageableY() + 82 * sy, bounds.y(), 1e-9);
		assertTrue(bounds.contains(format.getImageableX() + 500 * sx, format.getImageableY() + 138 * sy));
		assertFalse(bounds.contains(format.getImageableX() + 500 * sx, format.getImageableY() + 60 * sy));
		assertFalse(bounds.contains(bounds.x() + bounds.width(), bounds.y()), "right edge is outside");
		assertFalse(bounds.contains(bounds.x(), bounds.y() + bounds.height()), "bottom edge is outside");
		BufferedImage a = new BufferedImage((int) Math.ceil(format.getWidth()), (int) Math.ceil(format.getHeight()), BufferedImage.TYPE_INT_RGB);
		BufferedImage b = new BufferedImage(a.getWidth(), a.getHeight(), BufferedImage.TYPE_INT_RGB);
		for (var item : java.util.List.of(java.util.Map.entry(plain, a), java.util.Map.entry(styled, b))) {
			var g = item.getValue().createGraphics();
			try {
				g.setColor(java.awt.Color.WHITE);
				g.fillRect(0, 0, a.getWidth(), a.getHeight());
				item.getKey().print(g, format, 0);
			} finally { g.dispose(); }
		}
		int x = (int) (format.getImageableX() + 500 * format.getImageableWidth() / 1008);
		int y0 = (int) (format.getImageableY() + 123 * format.getImageableHeight() / 612);
		int y1 = (int) (format.getImageableY() + 138 * format.getImageableHeight() / 612);
		int y2 = (int) (format.getImageableY() + 153 * format.getImageableHeight() / 612);
		assertEquals(java.awt.Color.WHITE.getRGB(), a.getRGB(x, y1));
		assertEquals(java.awt.Color.WHITE.getRGB(), b.getRGB(x, y0));
		assertEquals(new java.awt.Color(0xE7, 0xF3, 0xF1).getRGB(), b.getRGB(x, y1));
		assertEquals(java.awt.Color.WHITE.getRGB(), b.getRGB(x, y2));
	}

	@Test
	void reportKeepsTheLocaleChosenForItsProjection() throws Exception {
		int[] japanese = printWithLocale(java.util.Locale.JAPAN);
		int[] english = printWithLocale(java.util.Locale.US);
		assertTrue(!java.util.Arrays.equals(japanese, english), "the printed page label must be localized");
		org.junit.jupiter.api.Assertions.assertArrayEquals(japanese, printWithLocale(java.util.Locale.JAPAN));
	}

	private static int[] printWithLocale(java.util.Locale locale) throws Exception {
		ReportModel model = new ReportModel("Plan", List.of(field("Field.name", "Name")),
			List.of(List.of("Task")), new int[] { 400 }, -1, java.util.Collections.singletonList(null),
			"Demo", false, false, false, List.of("Name"), List.of(), locale);
		ReportPrintable printable = new ReportPrintable(model);
		BufferedImage image = new BufferedImage(1000, 1000, BufferedImage.TYPE_INT_ARGB);
		var graphics = image.createGraphics();
		try {
			assertEquals(java.awt.print.Printable.PAGE_EXISTS, printable.print(graphics, printable.getPageFormat(0), 0));
		} finally {
			graphics.dispose();
		}
		return image.getRGB(0, 0, 1000, 1000, null, 0, 1000);
	}

	@Test
	void bundledJapaneseFacesRenderGlyphsAndProvideSharedLayoutMetrics() {
		var regular = ReportFontProvider.regular(10);
		var bold = ReportFontProvider.bold(10);
		assertTrue(regular.canDisplay('日') && bold.canDisplay('本'));
		assertNotEquals(regular.getFontName(), bold.getFontName());
		assertTrue(ReportTextLayout.lineCount("日本語の長いレポート文字列", 45) > 1);
	}

	@Test
	void bundledFontsPaintJapaneseInkWithoutInstalledSystemFonts() throws Exception {
		ReportModel model = new ReportModel("日本語レポート", List.of(field("Field.name", "名称")),
			List.of(List.of("日本語の本文")), new int[] { 400 }, -1,
			java.util.Collections.singletonList(null), "日本語プロジェクト", false, false, false);
		BufferedImage image = new BufferedImage(800, 1200, BufferedImage.TYPE_INT_ARGB);
		ReportPrintable printable = new ReportPrintable(model);
		var graphics = image.createGraphics();
		try { printable.print(graphics, printable.getPageFormat(0), 0); }
		finally { graphics.dispose(); }
		assertTrue(inkPixels(image) > 100);
	}

	@Test
	void wideGroupedTableSplitsColumnsAndRepeatsEveryRowOnEachSegment() throws Exception {
		List<Field> columns = List.of(field("Field.name", "Task"), field("Field.start", "Start"),
			field("Field.finish", "Finish"), field("Field.cost", "Cost"));
		ReportModel model = new ReportModel("Task Information", columns,
			List.of(List.of("Alpha 日本語", "2026-01-01", "2026-01-02", 10.5),
				List.of("Beta", "2026-01-03", "2026-01-04", 20.0)),
			new int[] { 600, 500, 500, 600 }, 0, List.of("A", "B"), "Plan", true, false, false);
		ReportPrintable printable = new ReportPrintable(model);
		ReportLayout layout = printable.layout();
		assertTrue(layout.segmentCount() > 1);
		assertEquals(layout.segmentCount(), printable.getNumberOfPages());
		for (int page = 0; page < printable.getNumberOfPages(); page++) {
			assertEquals(0, layout.page(page).firstRow());
			assertEquals(2, layout.page(page).endRow());
			BufferedImage image = new BufferedImage(1200, 800, BufferedImage.TYPE_INT_ARGB);
			printable.print(image.createGraphics(), printable.getPageFormat(page), page);
			assertTrue(inkPixels(image) > 100, "Expected the report page to contain rendered marks");
		}
	}

	@Test
	void projectDetailsNotesUseVariablePagesWithoutLosingFields() throws Exception {
		ArrayList<Field> fields = new ArrayList<>();
		ArrayList<Object> values = new ArrayList<>();
		for (int i = 0; i < 40; i++) {
			String id = i == 9 ? "Field.notes" : "Field.value" + i;
			fields.add(field(id, "Field " + i));
			values.add(i == 9 ? "日本語 long notes ".repeat(500) : "value-" + i);
		}
		ReportModel model = new ReportModel("Project Details", fields, List.of(values),
			fields.stream().mapToInt(ignored -> 120).toArray(), -1, java.util.Collections.singletonList(null),
			"日本語プロジェクト", false, true, true);
		ReportPrintable printable = new ReportPrintable(model);
		assertTrue(printable.getNumberOfPages() > 1);
		int next = 0;
		int previousFragmentEnd = -1;
		for (int page = 0; page < printable.getNumberOfPages(); page++) {
			ReportLayout.Page range = printable.layout().page(page);
			if (range.hasRowFragment()) {
				assertEquals(9, range.firstRow());
				assertEquals(10, range.endRow());
				assertEquals(previousFragmentEnd < 0 ? 0 : previousFragmentEnd, range.firstRowLine());
				assertTrue(range.endRowLine() > range.firstRowLine());
				previousFragmentEnd = range.endRowLine();
			} else {
				if (previousFragmentEnd >= 0 && next == 9) assertTrue(range.firstRow() > 9);
				else assertEquals(next, range.firstRow());
				assertTrue(range.endRow() > range.firstRow());
				next = range.endRow();
			}
			BufferedImage image = new BufferedImage(800, 1200, BufferedImage.TYPE_INT_ARGB);
			printable.print(image.createGraphics(), printable.getPageFormat(page), page);
			assertTrue(inkPixels(image) > 100, "Expected the Project Details page to contain rendered marks");
		}
		assertEquals(fields.size(), next);
		assertTrue(previousFragmentEnd > 1, "Expected the long Notes field to continue across pages");
	}

	@Test
	void sectionStartingAtPageBoundaryMovesTogetherWithItsFirstValue() throws Exception {
		ArrayList<Field> fields = new ArrayList<>();
		ArrayList<Object> values = new ArrayList<>();
		for (int i = 0; i < 8; i++) {
			fields.add(field("Field.section" + i, "Value " + i));
			values.add("boundary value " + i + "日".repeat(i < 2 ? 240 : 210));
		}
		fields.add(field("Field.nextSection", "Next value"));
		values.add("next section value 日本語");
		ReportModel model = new ReportModel("Section boundary", fields, List.of(values),
			fields.stream().mapToInt(ignored -> 400).toArray(), -1,
			java.util.Collections.singletonList(null), "Section boundary", false, true, true,
			fields.stream().map(Field::getName).toList(), List.of(
				new ReportModel.Section("First section", 0, 8), new ReportModel.Section("Next section", 8, 9)));
		ReportPrintable printable = new ReportPrintable(model);
		assertEquals(8, printable.layout().page(0).endRow(), "the first section should end at the page boundary");
		assertEquals(8, printable.layout().page(1).firstRow(), "the next section and heading should start together");
		BufferedImage image = new BufferedImage(800, 1200, BufferedImage.TYPE_INT_ARGB);
		var graphics = image.createGraphics();
		try { printable.print(graphics, printable.getPageFormat(1), 1); }
		finally { graphics.dispose(); }
		assertTrue(inkPixels(image) > 100, "the continuation page must render its heading and first value");
	}

	/** The heading of a section must not make its first row taller, and drawing must use the height that paging planned (#3112). */
	@Test
	void everyRowOfOneLineHasTheSameHeightAndEveryPageEndsAbovePlannedBottom() throws Exception {
		ArrayList<Field> fields = new ArrayList<>();
		ArrayList<Object> values = new ArrayList<>();
		ArrayList<ReportModel.Section> sections = new ArrayList<>();
		for (int i = 0; i < 60; i++) {
			boolean notes = i == 31;
			fields.add(field(notes ? "Field.notes" : "Field.value" + i, "Field " + i));
			values.add(notes ? "日本語 long notes ".repeat(60) : "value-" + i);
			if (i % 4 == 0) sections.add(new ReportModel.Section("Section " + i, i, i + 4));
		}
		ReportModel model = new ReportModel("Project Details", fields, List.of(values),
			fields.stream().mapToInt(ignored -> 120).toArray(), -1, java.util.Collections.singletonList(null),
			"Rows", false, true, true, fields.stream().map(Field::getName).toList(), sections);
		ReportPrintable printable = new ReportPrintable(model);
		ReportLayout layout = printable.layout();
		assertTrue(printable.getNumberOfPages() > 1);
		for (int page = 0; page < printable.getNumberOfPages(); page++) {
			ReportLayout.Page range = layout.page(page);
			assertTrue(!range.hasRowFragment(), "the notes fit on one page");
			List<int[]> rows = paintedRows(printable, page);
			assertEquals(range.endRow() - range.firstRow(), rows.size(), "rows on page " + page);
			int planned = 117;
			for (int i = range.firstRow(); i < range.endRow(); i++) {
				int[] painted = rows.get(i - range.firstRow());
				if (i != 31) assertEquals(26, painted[1] - painted[0], "height of row " + i);
				planned += ReportLayout.labelRowHeight(model, i) + (model.sectionStartingAt(i) == null ? 0 : ReportLayout.SECTION_HEADING_HEIGHT);
				assertEquals(planned - 3, painted[1], "end of row " + i);
			}
			assertTrue(planned <= ReportLayout.PORTRAIT_HEIGHT - ReportLayout.BOTTOM_MARGIN - 38, "page " + page + " ends at " + planned);
		}
	}

	/** Top and bottom of each grey row, in the coordinates of the layout. */
	private static List<int[]> paintedRows(ReportPrintable printable, int page) throws Exception {
		java.awt.print.PageFormat format = printable.getPageFormat(page);
		int width = (int) ReportLayout.PORTRAIT_WIDTH, height = (int) ReportLayout.PORTRAIT_HEIGHT;
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		var graphics = image.createGraphics();
		try {
			graphics.scale(width / format.getImageableWidth(), height / format.getImageableHeight());
			graphics.translate(-format.getImageableX(), -format.getImageableY());
			printable.print(graphics, format, page);
		} finally {
			graphics.dispose();
		}
		List<int[]> rows = new ArrayList<>();
		int start = -1;
		for (int y = 0; y < height; y++) {
			boolean grey = image.getRGB(30, y) == 0xFFF0F0F0;
			if (grey && start < 0) start = y;
			if (!grey && start >= 0) {
				rows.add(new int[] { start, y });
				start = -1;
			}
		}
		return rows;
	}

	@Test
	void tableDataRowsPaintTheirValuesInsteadOfOnlyTheHeader() throws Exception {
		// #943: drawHeader() left the paint colour white, so every task row was drawn
		// white on the white page and the preview looked like it only had column headers.
		List<Field> columns = List.of(field("Field.name", "Task"), field("Field.cost", "Cost"));
		ReportModel model = new ReportModel("Task Information", columns,
			List.of(List.of("Alpha", 10.0), List.of("Beta", 20.0)),
			new int[] { 400, 200 }, -1, java.util.Arrays.asList(null, null), "Plan",
			false, false, false);
		ReportPrintable printable = new ReportPrintable(model);
		java.awt.print.PageFormat format = printable.getPageFormat(0);
		ReportLayout layout = printable.layout();
		BufferedImage image = new BufferedImage((int) Math.ceil(format.getWidth()),
			(int) Math.ceil(format.getHeight()), BufferedImage.TYPE_INT_ARGB);
		var graphics = image.createGraphics();
		try { printable.print(graphics, format, 0); } finally { graphics.dispose(); }
		double scaleX = format.getImageableWidth() / layout.pageWidth(model);
		double scaleY = format.getImageableHeight() / layout.pageHeight(model);
		int left = (int) Math.floor(format.getImageableX());
		int top = (int) Math.floor(format.getImageableY());
		int rowTop = 117;
		for (int row = 0; row < model.rows().size(); row++) {
			int rowBottom = rowTop + (int) Math.ceil(
				ReportLayout.tableRowHeight(model, layout.segment(0), row));
			int from = top + (int) Math.floor(rowTop * scaleY);
			int to = top + (int) Math.ceil(rowBottom * scaleY);
			assertTrue(inkPixels(image, left + (int) (23 * scaleX), from,
				left + (int) (400 * scaleX), to) > 10,
				"data row " + row + " was invisible: only the column header band was painted");
			rowTop = rowBottom;
		}
	}

	private static Field field(String id, String name) {
		Field field = new Field();
		field.setId(id);
		field.setName(name);
		field.setColumnWidth(100);
		return field;
	}

	private static long inkPixels(BufferedImage image) {
		return inkPixels(image, 0, 0, image.getWidth(), image.getHeight());
	}

	private static long inkPixels(BufferedImage image, int x0, int y0, int x1, int y1) {
		long count = 0;
		for (int y = Math.max(0, y0); y < Math.min(image.getHeight(), y1); y++)
			for (int x = Math.max(0, x0); x < Math.min(image.getWidth(), x1); x++) {
				int pixel = image.getRGB(x, y);
				if ((pixel >>> 24) != 0 && (pixel & 0x00ffffff) != 0x00ffffff) count++;
			}
		return count;
	}
}

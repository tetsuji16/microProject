/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.reports.render;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.print.PageFormat;
import java.awt.print.Pageable;
import java.awt.print.Printable;
import java.awt.print.PrinterException;
import java.util.List;

import com.microproject.field.Field;
import com.microproject.reports.model.ReportLayout;
import com.microproject.reports.model.ReportModel;
import com.microproject.reports.text.ReportFontProvider;
import com.microproject.reports.text.ReportTextLayout;

/** Pageable Java2D renderer with composite-font Japanese glyph support. */
public final class ReportPrintable implements Printable, Pageable {
	private static final Font BODY = ReportFontProvider.regular(10);
	private static final Font HEADER = ReportFontProvider.bold(10);
	private static final Font TITLE = ReportFontProvider.bold(22);
	private final ReportModel model;
	private final ReportLayout layout;
	private final PageFormat pageFormat;
	private final boolean bandedRows;
	@FunctionalInterface public interface Figure { void paint(Graphics2D graphics, java.awt.geom.Rectangle2D bounds); }
	private final Figure figure;
	private static final Color ROW_BAND = new Color(0xE7, 0xF3, 0xF1);

	public ReportPrintable(ReportModel model) { this(model, false); }

	public ReportPrintable(ReportModel model, boolean bandedRows) { this(model, bandedRows, null); }

	public ReportPrintable(ReportModel model, boolean bandedRows, Figure figure) {
		this.figure = figure;
		this.model = model;
		this.bandedRows = bandedRows && !model.labelValueSheet();
		this.layout = new ReportLayout(model);
		PageFormat format = new PageFormat();
		format.setOrientation(model.portrait() ? PageFormat.PORTRAIT : PageFormat.LANDSCAPE);
		java.awt.print.Paper paper = new java.awt.print.Paper();
		// #2445: Paper holds the physical sheet, which is portrait; LANDSCAPE turns it. Giving Paper the landscape
		// size as well turned the page twice and produced a portrait page.
		paper.setSize(ReportLayout.PORTRAIT_WIDTH, ReportLayout.PORTRAIT_HEIGHT);
		paper.setImageableArea(20, 20, ReportLayout.PORTRAIT_WIDTH - 40, ReportLayout.PORTRAIT_HEIGHT - 40);
		format.setPaper(paper);
		pageFormat = format;
	}

	@Override public int getNumberOfPages() { return figure == null ? layout.pageCount() : 1; }
	@Override public PageFormat getPageFormat(int pageIndex) {
		if (pageIndex < 0 || pageIndex >= getNumberOfPages()) throw new IndexOutOfBoundsException(pageIndex);
		return (PageFormat) pageFormat.clone();
	}
	@Override public Printable getPrintable(int pageIndex) {
		getPageFormat(pageIndex);
		return this;
	}

	@Override public int print(Graphics graphics, PageFormat format, int pageIndex) throws PrinterException {
		if (pageIndex < 0 || pageIndex >= getNumberOfPages()) return NO_SUCH_PAGE;
		Graphics2D g = (Graphics2D) graphics.create();
		try {
			g.translate(format.getImageableX(), format.getImageableY());
			g.scale(contentScaleX(format), contentScaleY(format));
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			g.setColor(Color.BLACK);
			if (figure != null) {
				drawTitle(g);
				figure.paint(g, figureArea());
				return PAGE_EXISTS;
			}
			ReportLayout.Page page = layout.page(pageIndex);
			ReportLayout.Segment segment = layout.segment(page.segmentIndex());
			drawTitle(g);
			if (!model.labelValueSheet()) drawHeader(g, segment);
			drawRows(g, page, segment);
			if (!model.labelValueSheet()) drawFooter(g, pageIndex, page.segmentIndex());
			return PAGE_EXISTS;
		} finally {
			g.dispose();
		}
	}

	private void drawTitle(Graphics2D g) {
		g.setFont(TITLE);
		FontMetrics fm = g.getFontMetrics();
		drawClipped(g, model.labelValueSheet() ? model.projectName() : model.title(), 30, 65,
			(int) (layout.pageWidth(model) - 60), fm);
	}

	private void drawHeader(Graphics2D g, ReportLayout.Segment segment) {
		g.setFont(HEADER);
		double[] widths = segment.widths();
		double x = 20;
		for (int i = segment.startColumn(); i < segment.endColumn(); i++) {
			int local = i - segment.startColumn();
			int width = (int) Math.round(widths[local]);
			g.setColor(new Color(0x33, 0x33, 0x33));
			g.fillRect((int)x, 82, width, 20);
			g.setColor(Color.WHITE);
			String title = model.displayLabel(i);
			drawClipped(g, title, (int)x + 3, 97, width - 6, g.getFontMetrics());
			x += widths[local];
		}
	}

	private void drawRows(Graphics2D g, ReportLayout.Page page, ReportLayout.Segment segment) {
		g.setFont(BODY);
		// drawHeader() paints its labels white and leaves that colour behind; without this
		// reset the first data row of every page is painted white on the white page and the
		// preview looks like it only contains column headers (#943).
		g.setColor(Color.BLACK);
		FontMetrics fm = g.getFontMetrics();
		double[] widths = segment.widths();
		int y = 117;
		if (model.labelValueSheet()) {
			for (int i = page.firstRow(); i < Math.min(model.columns().size(), page.endRow()); i++) {
				ReportModel.Section section = model.sectionStartingAt(i);
				boolean drawSection = section != null && (!page.hasRowFragment() || page.firstRowLine() == 0);
				if (drawSection) {
					g.setFont(HEADER);
					g.setColor(Color.BLACK);
					g.drawString(section.title(), 28, y + 14);
					y += ReportLayout.SECTION_HEADING_HEIGHT;
				}
				Field field = model.columns().get(i);
				Object value = model.rows().isEmpty() ? null : model.rows().get(0).get(i);
				List<String> lines = ReportTextLayout.wrap(format(value, field), 350, model.locale());
				int from = page.hasRowFragment() ? page.firstRowLine() : 0;
				int to = page.hasRowFragment() ? page.endRowLine() : lines.size();
				int height = page.hasRowFragment() ? Math.max(29, (to - from) * 12 + 8)
					: ReportLayout.labelRowHeight(model, i) - 3;
				g.setColor(new Color(0xF0, 0xF0, 0xF0));
				g.fillRect(28, y, 556, height);
				g.setColor(Color.BLACK);
				g.setFont(HEADER);
				drawClipped(g, model.displayLabel(i), 36, y + 16, 175, g.getFontMetrics());
				g.setFont(BODY);
				drawWrapped(g, lines, from, to, 220, y + 16, 350);
				y += height + 3;
			}
			return;
		}
		for (int rowIndex = page.firstRow(); rowIndex < page.endRow(); rowIndex++) {
			List<Object> row = model.rows().get(rowIndex);
			Object groupKey = model.groupValue(rowIndex);
			boolean summary = model.summaryRow(rowIndex);
			if (startsGroup(page, rowIndex)) {
				y += 3;
				g.setColor(new Color(0x99, 0x99, 0x99));
				g.fillRect(20, y, (int) ReportLayout.contentWidth(model), 18);
				g.setColor(Color.WHITE);
				g.setFont(HEADER);
				g.drawString(String.valueOf(groupKey), 23, y + 13);
				g.setFont(BODY);
				// The group band paints its label white; restore the row ink colour.
				g.setColor(Color.BLACK);
				y += 21;
			}
			if (summary) {
				y += 2;
				g.setColor(new Color(0x66, 0x66, 0x66));
				g.drawLine(20, y, 20 + (int) ReportLayout.contentWidth(model), y);
				g.setFont(HEADER);
				g.setColor(Color.BLACK);
			}
			if (bandedRows && !summary && rowIndex % 2 == 1) {
				g.setColor(ROW_BAND);
				g.fillRect(20, y, (int) ReportLayout.contentWidth(model), visibleRowHeight(page, segment, rowIndex));
				g.setColor(Color.BLACK);
			}
			double x = 20;
			for (int i = segment.startColumn(); i < segment.endColumn(); i++) {
				int local = i - segment.startColumn();
				int width = (int) Math.round(widths[local]);
				Object value = row.get(i);
				List<String> lines = ReportTextLayout.wrap(format(value, model.columns().get(i)), width - 6, model.locale());
				int from = page.hasRowFragment() ? Math.min(page.firstRowLine(), lines.size()) : 0;
				int to = page.hasRowFragment() ? Math.min(page.endRowLine(), lines.size()) : lines.size();
				drawWrapped(g, lines, from, to, (int)x + 3, y + 11, width - 6);
				x += widths[local];
			}
			y = (int) (y + ReportLayout.tableRowHeight(model, segment, rowIndex));
		}
		if (model.totalRow() && page.endRow() == model.rows().size()) {
			y += 3;
			g.drawLine(20, y, 20 + (int) ReportLayout.contentWidth(model), y);
			g.setFont(HEADER);
			g.drawString(model.locale().getLanguage().equals("ja") ? "合計" : "Total", 23, y + 16);
		}
	}

	private void drawFooter(Graphics2D g, int pageIndex, int segmentIndex) {
		g.setFont(BODY);
		double bottom = layout.pageHeight(model) - 58;
		g.drawLine(20, (int)bottom, (int)layout.pageWidth(model) - 20, (int)bottom);
		String page = model.locale().getLanguage().equals("ja") ? "ページ " : "Page ";
		String continuation = layout.segmentCount() > 1
			? " · " + (segmentIndex + 1) + "/" + layout.segmentCount() : "";
		String text = page + (pageIndex + 1) + continuation;
		FontMetrics fm = g.getFontMetrics();
		g.drawString(text, (int)layout.pageWidth(model) / 2 - fm.stringWidth(text) / 2, (int)bottom + 20);
	}

	private static String format(Object value, Field field) {
		if (value == null) return "";
		if (value instanceof Number && (field.isDurationOrWork() || field.isMoney())) return value.toString();
		return String.valueOf(value);
	}

	private static void drawClipped(Graphics2D g, String text, int x, int baseline, int width, FontMetrics fm) {
		if (text == null || width <= 0) return;
		int measured = fm.stringWidth(text);
		if (measured <= width) { g.drawString(text, x, baseline); return; }
		Graphics2D scaled = (Graphics2D)g.create();
		try {
			scaled.translate(x, 0);
			scaled.scale(Math.max(0.35, (double)width / measured), 1d);
			scaled.drawString(text, 0, baseline);
		} finally { scaled.dispose(); }
	}

	private static void drawWrapped(Graphics2D g, List<String> lines, int from, int to, int x, int baseline, int width) {
		FontMetrics fm = g.getFontMetrics();
		for (int i = Math.max(0, from); i < Math.min(lines.size(), to); i++)
			drawClipped(g, lines.get(i), x, baseline + (i - from) * 12, width, fm);
	}

	/** Shared physical-page scale for print and interactive table bounds. */
	private double contentScaleX(PageFormat format) {
		return format.getImageableWidth() / layout.pageWidth(model);
	}

	private double contentScaleY(PageFormat format) {
		return format.getImageableHeight() / layout.pageHeight(model);
	}

	/** Immutable page geometry; the UI owns conversion to an interactive shape. */
	public record TableBounds(double x, double y, double width, double height) {
		public boolean isEmpty() { return width <= 0 || height <= 0; }
		public boolean contains(double px, double py) {
			return !isEmpty() && px >= x && py >= y && px < x + width && py < y + height;
		}
	}

	private boolean startsGroup(ReportLayout.Page page, int row) {
		return !model.summaryRow(row) && model.groupColumn() >= 0
			&& (row == page.firstRow() || !java.util.Objects.equals(model.groupValue(row - 1), model.groupValue(row)));
	}

	private int visibleRowHeight(ReportLayout.Page page, ReportLayout.Segment segment, int row) {
		return page.hasRowFragment() ? Math.max(15, (page.endRowLine() - page.firstRowLine()) * 12 + 3)
			: (int) ReportLayout.tableRowHeight(model, segment, row);
	}

	/** Bounds of the actual printed table on a page, in physical page coordinates, excluding title and footer. */
	public TableBounds tableBounds(int pageIndex) {
		if (figure != null || model.labelValueSheet() || model.columns().isEmpty()) return new TableBounds(0, 0, 0, 0);
		var page = layout.page(pageIndex);
		var segment = layout.segment(page.segmentIndex());
		int bottom = 102;
		if (page.firstRow() < page.endRow()) {
			bottom = 117;
			for (int row = page.firstRow(); row < page.endRow(); row++) {
				if (startsGroup(page, row)) bottom += 24;
				if (model.summaryRow(row)) bottom += 2;
				bottom += visibleRowHeight(page, segment, row);
			}
		}
		if (model.totalRow() && page.endRow() == model.rows().size()) bottom += 19;
		double height = Math.min(bottom, layout.pageHeight(model) - 58) - 82;
		var format = getPageFormat(pageIndex);
		double sx = contentScaleX(format);
		double sy = contentScaleY(format);
		return new TableBounds(format.getImageableX() + 20 * sx, format.getImageableY() + 82 * sy,
			ReportLayout.contentWidth(model) * sx, Math.max(0, height) * sy);
	}

	private java.awt.geom.Rectangle2D figureArea() {
		return new java.awt.geom.Rectangle2D.Double(20, 82, ReportLayout.contentWidth(model), layout.pageHeight(model) - 140);
	}
	/** Share the drawing geometry with pointer and keyboard selection at every zoom level. */
	public TableBounds objectBounds(int pageIndex) {
		if (figure == null) return tableBounds(pageIndex);
		var f = getPageFormat(pageIndex);
		var r = figureArea();
		return new TableBounds(f.getImageableX() + r.getX() * contentScaleX(f), f.getImageableY() + r.getY() * contentScaleY(f),
			r.getWidth() * contentScaleX(f), r.getHeight() * contentScaleY(f));
	}

	public boolean bandedRows() { return bandedRows; }

	public ReportLayout layout() { return layout; }
	public ReportModel model() { return model; }
}

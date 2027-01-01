/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.report;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.print.PageFormat;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingConstants;

import com.microproject.i18n.Messages;
import com.microproject.reports.adapter.ReportViewer;
import com.microproject.reports.render.ReportPrintable;
import com.microproject.ui.util.FlatUiSupport;

/** Scrollable page preview for report Pageable content. */
public final class ReportPreview extends JPanel {
	private final JPanel pages = new JPanel();
	private final List<PagePanel> pagePanels = new ArrayList<>();
	private float zoom = 1f;
	private java.util.function.Consumer<Boolean> tableSelectionHandler;
	private boolean tableSelected;

	public ReportPreview(ReportPrintable report) {
		super(new BorderLayout());
		FlatUiSupport.applyPanelSurface(pages);
		pages.setLayout(new javax.swing.BoxLayout(pages, javax.swing.BoxLayout.Y_AXIS));
		JScrollPane scrollPane = new JScrollPane(pages);
		FlatUiSupport.applyViewportSurface(scrollPane.getViewport());
		FlatUiSupport.applyPanelSurface(scrollPane);
		add(scrollPane, BorderLayout.CENTER);
		setReport(report);
	}
	public void setReport(ReportPrintable report) {
		pages.removeAll(); pagePanels.clear();
		for (int i = 0; i < report.getNumberOfPages(); i++) {
			PagePanel page = new PagePanel(report, i);
			pagePanels.add(page); pages.add(page);
		}
		updateSize();
	}
	/** Read-only previews retain their existing behavior; only the named report workspace opts in. */
	public void setTableSelectionHandler(java.util.function.Consumer<Boolean> handler, boolean selected) {
		tableSelectionHandler = handler;
		tableSelected = handler != null && selected;
		for (PagePanel page : pagePanels) page.setFocusable(handler != null);
		repaint();
	}
	public void setTableSelected(boolean selected) {
		tableSelected = tableSelectionHandler != null && selected;
		repaint();
	}
	public void zoomIn() { setZoomRatio(zoom * 1.1f); }
	public void zoomOut() { setZoomRatio(zoom / 1.1f); }
	public float getZoomRatio() { return zoom; }
	public void setZoomRatio(float ratio) { zoom = ReportViewer.clampZoomRatio(ratio); updateSize(); }
	public boolean canZoomIn() { return zoom < 4f; }
	public boolean canZoomOut() { return zoom > 0.1f; }
	private void updateSize() {
		for (PagePanel page : pagePanels) page.updateSize(zoom);
		pages.revalidate(); pages.repaint();
	}

	private final class PagePanel extends JPanel {
		private static final int MARGIN = 12;
		private final ReportPrintable report;
		private final int index;
		private final JLabel label;
		private final Dimension paper = new Dimension();
		PagePanel(ReportPrintable report, int index) {
			this.report = report; this.index = index;
			setName("reportPage-" + index);
			setLayout(new BorderLayout());
			label = new JLabel(Messages.format("ReportPreview.Page", index + 1), SwingConstants.CENTER);
			add(label, BorderLayout.SOUTH);
			FlatUiSupport.applyPanelSurface(this);
			setBorder(BorderFactory.createEmptyBorder(MARGIN, MARGIN, MARGIN, MARGIN));
			setFocusable(tableSelectionHandler != null);
			addMouseListener(new java.awt.event.MouseAdapter() {
				@Override public void mousePressed(java.awt.event.MouseEvent event) {
					if (tableSelectionHandler == null || !javax.swing.SwingUtilities.isLeftMouseButton(event)) return;
					boolean hit = tableShape().contains(event.getPoint());
					requestFocusInWindow();
					tableSelectionHandler.accept(hit);
				}
			});
			getInputMap(WHEN_FOCUSED).put(javax.swing.KeyStroke.getKeyStroke("SPACE"), "selectTable");
			getInputMap(WHEN_FOCUSED).put(javax.swing.KeyStroke.getKeyStroke("ENTER"), "selectTable");
			getActionMap().put("selectTable", new javax.swing.AbstractAction() {
				@Override public void actionPerformed(java.awt.event.ActionEvent event) {
					if (tableSelectionHandler != null) tableSelectionHandler.accept(!report.objectBounds(index).isEmpty());
				}
			});
			getInputMap(WHEN_FOCUSED).put(javax.swing.KeyStroke.getKeyStroke("ESCAPE"), "clearTableSelection");
			getActionMap().put("clearTableSelection", new javax.swing.AbstractAction() {
				@Override public void actionPerformed(java.awt.event.ActionEvent event) {
					if (tableSelectionHandler != null) tableSelectionHandler.accept(false);
				}
			});
		}
		void updateSize(float zoom) {
			PageFormat f = report.getPageFormat(index);
			paper.setSize(Math.round(f.getWidth() * zoom), Math.round(f.getHeight() * zoom));
			Dimension size = new Dimension(paper.width + 2 * MARGIN,
				paper.height + 2 * MARGIN + label.getPreferredSize().height + MARGIN / 2);
			setPreferredSize(size); setMinimumSize(size); setMaximumSize(size); setSize(size);
		}
		private java.awt.geom.AffineTransform sheetTransform(PageFormat f) {
			var sheet = java.awt.geom.AffineTransform.getTranslateInstance(MARGIN, MARGIN);
			sheet.scale(paper.width / f.getWidth(), paper.height / f.getHeight());
			return sheet;
		}
		private java.awt.Shape tableShape() {
			var bounds = report.objectBounds(index);
			var pageShape = new java.awt.geom.Rectangle2D.Double(bounds.x(), bounds.y(), bounds.width(), bounds.height());
			return sheetTransform(report.getPageFormat(index)).createTransformedShape(pageShape);
		}
		@Override protected void paintComponent(Graphics graphics) {
			super.paintComponent(graphics);
			PageFormat f = report.getPageFormat(index);
			Graphics2D g = (Graphics2D) graphics.create();
			try {
				java.awt.geom.AffineTransform sheet = sheetTransform(f);
				try {
					com.microproject.ui.print.PreviewPaper.paint(g, sheet, f.getWidth(), f.getHeight(),
							page -> report.print(page, f, index));
					if (tableSelected) {
						g.setColor(FlatUiSupport.color("Component.focusColor", new Color(0x00, 0x82, 0x79)));
						g.setStroke(new java.awt.BasicStroke(2f));
						g.draw(tableShape());
					}
				} catch (java.awt.print.PrinterException ignored) {
					g.setColor(Color.RED);
					g.drawString(Messages.getString("ReportPreview.RenderError"), MARGIN + 10, MARGIN + 20);
				}
			} finally { g.dispose(); }
		}
	}
}

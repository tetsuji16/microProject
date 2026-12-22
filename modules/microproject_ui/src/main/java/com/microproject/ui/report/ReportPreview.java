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

	private static final class PagePanel extends JPanel {
		private static final int MARGIN = 12;
		private final ReportPrintable report;
		private final int index;
		private final JLabel label;
		private final Dimension paper = new Dimension();
		PagePanel(ReportPrintable report, int index) {
			this.report = report; this.index = index;
			setLayout(new BorderLayout());
			label = new JLabel(Messages.format("ReportPreview.Page", index + 1), SwingConstants.CENTER);
			add(label, BorderLayout.SOUTH);
			FlatUiSupport.applyPanelSurface(this);
			setBorder(BorderFactory.createEmptyBorder(MARGIN, MARGIN, MARGIN, MARGIN));
		}
		void updateSize(float zoom) {
			PageFormat f = report.getPageFormat(index);
			paper.setSize(Math.round(f.getWidth() * zoom), Math.round(f.getHeight() * zoom));
			Dimension size = new Dimension(paper.width + 2 * MARGIN,
				paper.height + 2 * MARGIN + label.getPreferredSize().height + MARGIN / 2);
			setPreferredSize(size); setMinimumSize(size); setMaximumSize(size); setSize(size);
		}
		@Override protected void paintComponent(Graphics graphics) {
			super.paintComponent(graphics);
			PageFormat f = report.getPageFormat(index);
			Graphics2D g = (Graphics2D) graphics.create();
			try {
				g.translate(MARGIN, MARGIN);
				// Printable paper stays white in every theme.
				g.setColor(Color.WHITE);
				g.fillRect(0, 0, paper.width, paper.height);
				Graphics2D page = (Graphics2D) g.create(0, 0, paper.width, paper.height);
				try {
					page.setColor(Color.BLACK);
					page.scale(paper.width / f.getWidth(), paper.height / f.getHeight());
					report.print(page, f, index);
				} catch (java.awt.print.PrinterException ignored) {
					g.setColor(Color.RED); g.drawString(Messages.getString("ReportPreview.RenderError"), 10, 20);
				} finally { page.dispose(); }
				// Read at paint time so the frame follows a theme change.
				g.setColor(FlatUiSupport.color("Component.borderColor", Color.GRAY));
				g.drawRect(-1, -1, paper.width + 1, paper.height + 1);
			} finally { g.dispose(); }
		}
	}
}

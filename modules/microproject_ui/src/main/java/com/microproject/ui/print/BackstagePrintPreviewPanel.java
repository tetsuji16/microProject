/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.print;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.geom.AffineTransform;
import java.awt.print.PageFormat;
import java.awt.print.PrinterException;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JViewport;
import javax.swing.Scrollable;

import com.microproject.ui.theme.ThemeColor;
import com.microproject.ui.util.FlatUiSupport;

/**
 * The page preview inside File &gt; Print. It shows the whole page until a zoom is chosen; a zoom is a
 * share of the real paper size, and the panel grows with it so that every edge can be scrolled to.
 */
public final class BackstagePrintPreviewPanel extends JPanel implements Scrollable {
	private static final long serialVersionUID = 1L;
	private static final Logger logger = Logger.getLogger(BackstagePrintPreviewPanel.class.getName());
	/** The zoom that fits the whole page into the visible area. */
	public static final double WHOLE_PAGE = 0;
	private static final int MARGIN = 12;

	private final transient GraphPageable document;
	private final String failureMessage;
	private transient Runnable pageChanged = () -> { };
	private int pageIndex;
	private double zoom = WHOLE_PAGE;
	/** Why the pages could not be laid out, until the next successful refresh. */
	private String layoutFailure;
	private String shownFailure;

	public BackstagePrintPreviewPanel(GraphPageable document, String failureMessage) {
		this.document = document;
		this.failureMessage = failureMessage;
		setName("officeBackstagePrintPreviewCanvas");
	}

	/** Makes the buttons turn the pages and keeps them and the page number in step. */
	public void bindPageControls(AbstractButton previous, AbstractButton next, JLabel pageLabel) {
		previous.addActionListener(event -> previousPage());
		next.addActionListener(event -> nextPage());
		pageChanged = () -> {
			pageLabel.setText((pageIndex + 1) + " / " + getPageCount());
			previous.setEnabled(hasPreviousPage());
			next.setEnabled(hasNextPage());
		};
		pageChanged.run();
	}

	int getPageCount() {
		return Math.max(1, document.getNumberOfPages());
	}

	boolean hasPreviousPage() {
		return pageIndex > 0;
	}

	boolean hasNextPage() {
		return pageIndex < getPageCount() - 1;
	}

	void previousPage() {
		if (hasPreviousPage()) showPage(pageIndex - 1);
	}

	void nextPage() {
		if (hasNextPage()) showPage(pageIndex + 1);
	}

	/** {@link #WHOLE_PAGE} or a share of the real paper size, 1 being 100 %. */
	public void setZoom(double value) {
		zoom = value;
		revalidate();
		repaint();
	}

	/** Takes over a changed page setup: page count, paper size and orientation. */
	public void refreshDocument() {
		layoutFailure = null;
		revalidate();
		showPage(Math.min(pageIndex, getPageCount() - 1));
	}

	public void showLayoutFailure(Exception failure) {
		layoutFailure = reason(failure);
		repaint();
	}

	/** The failure the last painting showed, or null. */
	String shownFailure() {
		return shownFailure;
	}

	private void showPage(int index) {
		pageIndex = index;
		repaint();
		pageChanged.run();
	}

	/** Where the sheet lies in this component. */
	Rectangle paperBounds() {
		PageFormat format = document.getPageFormat();
		double scale = zoom > 0 ? zoom
				: Math.max(0.01, Math.min((getWidth() - 2.0 * MARGIN) / format.getWidth(),
						(getHeight() - 2.0 * MARGIN) / format.getHeight()));
		int width = (int) Math.floor(format.getWidth() * scale);
		int height = (int) Math.floor(format.getHeight() * scale);
		return new Rectangle(Math.max(MARGIN, (getWidth() - width) / 2),
				Math.max(MARGIN, (getHeight() - height) / 2), width, height);
	}

	@Override protected void paintComponent(Graphics graphics) {
		super.paintComponent(graphics);
		Graphics2D g2 = (Graphics2D) graphics.create();
		try {
			g2.setColor(ThemeColor.of(FlatUiSupport::panelBackground));
			g2.fillRect(0, 0, getWidth(), getHeight());
			PageFormat format = document.getPageFormat();
			Rectangle paper = paperBounds();
			AffineTransform transform = AffineTransform.getTranslateInstance(paper.x, paper.y);
			transform.scale(paper.width / format.getWidth(), paper.height / format.getHeight());
			shownFailure = layoutFailure;
			try {
				PreviewPaper.paint(g2, transform, format.getWidth(), format.getHeight(),
						page -> document.printWithDefault(page, pageIndex));
			} catch (PrinterException | RuntimeException failure) {
				logger.log(Level.WARNING, "Failed to render print preview page", failure);
				shownFailure = reason(failure);
			}
			if (shownFailure != null) paintFailure(g2);
		} finally {
			g2.dispose();
		}
	}

	private static String reason(Exception failure) {
		return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
	}

	private void paintFailure(Graphics2D g) {
		Rectangle visible = getVisibleRect();
		g.setFont(FlatUiSupport.uiFont());
		FontMetrics metrics = g.getFontMetrics();
		int line = metrics.getHeight();
		int width = Math.max(metrics.stringWidth(failureMessage), metrics.stringWidth(shownFailure)) + 2 * MARGIN;
		int x = visible.x + MARGIN;
		int y = visible.y + MARGIN;
		g.setColor(ThemeColor.of(FlatUiSupport::panelBackground));
		g.fillRect(x, y, width, 2 * line + MARGIN);
		Color text = ThemeColor.of(FlatUiSupport::labelForeground);
		g.setColor(text);
		g.drawRect(x, y, width, 2 * line + MARGIN);
		g.drawString(failureMessage, x + MARGIN, y + MARGIN / 2 + metrics.getAscent());
		g.drawString(shownFailure, x + MARGIN, y + MARGIN / 2 + line + metrics.getAscent());
	}

	@Override public Dimension getPreferredSize() {
		// The whole page takes whatever room there is.
		if (zoom <= 0) return new Dimension(1, 1);
		PageFormat format = document.getPageFormat();
		return new Dimension((int) Math.floor(format.getWidth() * zoom) + 2 * MARGIN,
				(int) Math.floor(format.getHeight() * zoom) + 2 * MARGIN);
	}

	@Override public Dimension getPreferredScrollableViewportSize() {
		return new Dimension(560, 720);
	}

	@Override public boolean getScrollableTracksViewportWidth() {
		return getParent() instanceof JViewport viewport && getPreferredSize().width <= viewport.getWidth();
	}

	@Override public boolean getScrollableTracksViewportHeight() {
		return getParent() instanceof JViewport viewport && getPreferredSize().height <= viewport.getHeight();
	}

	@Override public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
		return 16;
	}

	@Override public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
		return orientation == javax.swing.SwingConstants.VERTICAL ? visible.height : visible.width;
	}
}

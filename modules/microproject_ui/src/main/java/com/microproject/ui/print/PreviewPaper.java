/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.print;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.print.PrinterException;

import com.microproject.ui.util.FlatUiSupport;

/** The one way every print preview draws a sheet: the paper, what goes on it and a frame around it. */
public final class PreviewPaper {
	/** Width of the frame, which lies outside the paper. */
	public static final int EDGE = 1;

	/** What print and PDF output put on the sheet. */
	@FunctionalInterface
	public interface Content {
		void draw(Graphics2D page) throws PrinterException;
	}

	private PreviewPaper() {
	}

	/**
	 * @param paper maps page coordinates to the component
	 * @throws PrinterException when the content cannot be drawn; the sheet and its frame are drawn all the same
	 */
	public static void paint(Graphics2D g2, AffineTransform paper, double width, double height, Content content)
			throws PrinterException {
		Rectangle2D sheet = new Rectangle2D.Double(0, 0, width, height);
		Graphics2D page = (Graphics2D) g2.create();
		try {
			page.transform(paper);
			// The sheet stands for printable paper, so it is white in every theme.
			page.setColor(Color.WHITE);
			page.fill(sheet);
			page.setColor(Color.BLACK);
			content.draw(page);
		} finally {
			page.dispose();
			Rectangle bounds = paper.createTransformedShape(sheet).getBounds();
			Color color = g2.getColor();
			// Read at paint time so the frame follows a theme change.
			g2.setColor(FlatUiSupport.color("Component.borderColor", Color.GRAY));
			g2.drawRect(bounds.x - EDGE, bounds.y - EDGE, bounds.width + EDGE, bounds.height + EDGE);
			g2.setColor(color);
		}
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import java.util.function.DoubleConsumer;
import javax.imageio.ImageIO;
import com.microproject.print.ExtendedPageFormat;
import com.microproject.ui.print.GraphPageable;
import com.microproject.ui.print.ViewPrintable;

final class PageablePngWriter {
	void write(GraphPageable pageable, File file, DoubleConsumer progress) throws Exception {
		com.microproject.reports.render.ReportPrintable report = pageable.getReportPrintable();
		if (report != null) {
			if (report.getNumberOfPages() == 0) return;
			java.awt.print.PageFormat format = pageable.getPageFormat(0);
			BufferedImage image = new BufferedImage((int)format.getWidth(), (int)format.getHeight(), BufferedImage.TYPE_INT_ARGB);
			Graphics2D graphics = image.createGraphics();
			try { report.print(graphics, format, 0); } finally { graphics.dispose(); }
			try (FileOutputStream output = new FileOutputStream(file)) {
				if (!ImageIO.write(image, "png", output)) throw new java.io.IOException("No PNG writer available");
			}
			progress.accept(0.9f);
			return;
		}
		GraphPageable.GraphOutput snapshot = pageable.prepareGraphOutput();
		if (snapshot.pageCount() == 0) return;
		ViewPrintable printable = snapshot.printable();
		ExtendedPageFormat pageFormat = snapshot.pageFormat();
		BufferedImage image = new BufferedImage((int) pageFormat.getWidth(), (int) pageFormat.getHeight(), BufferedImage.TYPE_INT_ARGB);
		Graphics2D graphics = image.createGraphics();
		try { graphics.setBackground(Color.WHITE); printable.print(graphics, 0); } finally { graphics.dispose(); }
		try (FileOutputStream output = new FileOutputStream(file)) {
			if (!ImageIO.write(image, "png", output)) throw new java.io.IOException("No PNG writer available");
		}
		progress.accept(0.9f);
	}
}

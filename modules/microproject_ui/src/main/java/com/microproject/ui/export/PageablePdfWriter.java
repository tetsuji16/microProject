/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import java.awt.Graphics2D;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import org.openpdf.text.ExceptionConverter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import com.microproject.util.SafeFileReplace;
import java.util.function.DoubleConsumer;
import org.openpdf.text.Document;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfWriter;
import org.openpdf.text.pdf.DefaultFontMapper;
import com.microproject.reports.text.ReportFontProvider;
import com.microproject.print.ExtendedPageFormat;
import com.microproject.ui.print.GraphPageable;
import com.microproject.ui.print.ViewPrintable;

final class PageablePdfWriter {
	static final String REGULAR_FACE = "Noto Sans JP", BOLD_FACE = "Noto Sans JP Bold";

    @FunctionalInterface interface ReportStreamFactory { OutputStream open(File file) throws IOException; }
    private final ReportStreamFactory reportStream;
    PageablePdfWriter() { this(FileOutputStream::new); }
    PageablePdfWriter(ReportStreamFactory reportStream) { this.reportStream=java.util.Objects.requireNonNull(reportStream); }

	void write(GraphPageable pageable, File file, DoubleConsumer progress) throws Exception {
		com.microproject.reports.render.ReportPrintable report = pageable.getReportPrintable();
		if (report != null) {
			int pageCount = report.getNumberOfPages();
			if (pageCount == 0) return;
			java.awt.print.PageFormat pageFormat = pageable.getPageFormat(0);
			try {
				writeReportAtomically(file, progress, pageCount, pageFormat.getWidth(), pageFormat.getHeight(),
					(page, graphics) -> report.print(graphics, pageFormat, page));
			} catch (ReportPdfPublicationFailure failure) {
				throw failure;
			} catch (IOException failure) {
				throw new ReportPdfPublicationFailure(failure);
			} catch (ExceptionConverter failure) {
				// OpenPDF wraps checked stream errors during font embedding and document.close().
				// Keep the original wrapper and cause; unrelated rendering exceptions remain unchanged.
				if (failure.getException() instanceof IOException)
					throw new ReportPdfPublicationFailure(failure);
				throw failure;
			}
			return;
		}
		GraphPageable.GraphOutput output = pageable.prepareGraphOutput();
		if (output.pageCount() == 0) return;
		ViewPrintable printable = output.printable();
		ExtendedPageFormat pageFormat = output.pageFormat();
		writePages(file, progress, output.pageCount(), pageFormat.getWidth(), pageFormat.getHeight(),
			(page, graphics) -> printable.print(graphics, page), GraphPdfGraphics::new, true);
	}

	/** Report rendering may discover a missing glyph on the last page. Never truncate the user's selected target. */
	private void writeReportAtomically(File file, DoubleConsumer progress, int pageCount, double pageWidth,
			double pageHeight, PagePainter painter) throws Exception {
		var destination = ReportPdfDestination.capture(file.toPath());
		Path target = destination.target();
		Path temporary = Files.createTempFile(target.getParent(), ".microproject-report-", ".pdf.tmp");
		try {
			writePages(temporary.toFile(), progress, pageCount, pageWidth, pageHeight,
				painter, ReportPdfGraphics::new, false);
			SafeFileReplace.forceToDisk(temporary);
			destination.prepareReplacement(temporary);
			// Refuse a non-atomic move: a failed publication must not replace the original.
			Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		} catch (Exception | Error failure) {
			try { Files.deleteIfExists(temporary); }
			catch (IOException cleanup) { failure.addSuppressed(cleanup); }
			throw failure;
		}
	}

	@FunctionalInterface private interface PagePainter {
		void paint(int page, Graphics2D graphics) throws Exception;
	}

	@FunctionalInterface private interface PageGraphics {
		Graphics2D create(PdfContentByte content, float width, float height, DefaultFontMapper mapper);
	}

	// The page paint scope is intentionally close-only: closing drains buffered bytes and
	// try-with-resources preserves a painting failure while suppressing any close failure.
	@SuppressWarnings("try")
	private void writePages(File file, DoubleConsumer progress, int pageCount, double pageWidth,
			double pageHeight, PagePainter painter, PageGraphics pageGraphics, boolean swingBacked) throws Exception {
		Document document = new Document();
		DefaultFontMapper fontMapper = embeddedJapaneseFontMapper();
		try (OutputStream fileOutput = swingBacked ? new FileOutputStream(file) : reportStream.open(file)) {
			var output = new PagePaintOutputStream(fileOutput);
			PdfWriter writer = PdfWriter.getInstance(document, output);
			try {
				if (pageCount == 0) return;
				float width = (float) pageWidth, height = (float) pageHeight;
				float increment = 0.9f / pageCount;
				for (int page = 0; page < pageCount; page++) {
					progress.accept(0.1f + page * increment);
					document.setPageSize(new Rectangle(width, height));
					if (page == 0) document.open(); else document.newPage();
					Graphics2D graphics = pageGraphics.create(writer.getDirectContent(), width, height, fontMapper);
					// OpenPDF may emit objects while executing Graphics2D operations, not only
					// when the document advances a page. Keep any such bytes in memory during
					// Swing painting; the worker drains them in order after the renderer returns.
					try (var pagePaint = swingBacked ? output.beginPaint() : null) {
						try { painter.paint(page, graphics); } finally { graphics.dispose(); }
					}
				}
			} finally {
				if (document.isOpen()) document.close();
			}
		}
	}

	static DefaultFontMapper embeddedJapaneseFontMapper() {
		DefaultFontMapper mapper = new DefaultFontMapper();
		String[] styles = { "plain", "bold", "italic", "bolditalic" };
		byte[] regular = PdfFaces.REGULAR, bold = PdfFaces.BOLD;
		byte[][] faces = { regular, bold, regular, bold };
		for (String family : new String[] { "Dialog", "SansSerif", "Serif", "Monospaced" }) {
			for (int index = 0; index < styles.length; index++)
				mapper.putName(family + "." + styles[index], fontParameters(faces[index], index == 1 || index == 3));
		}
		mapper.putName(REGULAR_FACE, fontParameters(faces[0], false));
		mapper.putName(BOLD_FACE, fontParameters(faces[1], true));
		return mapper;
	}

	/** Prepare once from private copies; the original report fonts, UI metrics and other export formats are unchanged. */
	private static final class PdfFaces {
		static final byte[] REGULAR = PdfCffIdentity.prepare(ReportFontProvider.regularBytes());
		static final byte[] BOLD = PdfCffIdentity.prepare(ReportFontProvider.boldBytes());
	}

	private static DefaultFontMapper.BaseFontParameters fontParameters(byte[] fontBytes, boolean bold) {
		DefaultFontMapper.BaseFontParameters parameters = new DefaultFontMapper.BaseFontParameters(
			bold ? "NotoSansJP-Bold.otf" : "NotoSansJP-Regular.otf");
		parameters.encoding = org.openpdf.text.pdf.BaseFont.IDENTITY_H;
		parameters.embedded = true;
		parameters.cached = true;
		parameters.ttfAfm = fontBytes;
		return parameters;
	}
}

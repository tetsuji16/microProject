/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.print;

import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import javax.print.PrintService;

import com.microproject.reports.render.ReportPrintable;
import com.microproject.util.Alert;

/** Standard printer-job bridge for a report's Pageable pages. */
public final class ReportPageable extends GraphPageable {
	private final ReportPrintable report;
	public ReportPageable(ReportPrintable report, boolean printOnly) {
		super(report, printOnly);
		this.report = report;
	}
	/** Uses printers the caller already resolved off the event thread. */
	public ReportPageable(ReportPrintable report, boolean printOnly,
			PrintService[] resolvedServices, PrintService resolvedDefaultService) {
		super(report, printOnly, resolvedServices, resolvedDefaultService);
		this.report = report;
	}
	@Override public int getColumnCount() { return 1; }
	@Override public void print() {
		boolean scheduled = false;
		try {
			PrinterJob job = printerJobs.get();
			javax.print.PrintService service = getPrintService();
			// The PDF pseudo service belongs to the export button; the system dialog picks a real printer.
			if (service != null && !(service instanceof PDFPrintService)) job.setPrintService(service);
			job.setPageable(this);
			if (!job.printDialog()) return;
			printInBackground(progress -> job.print(), printPreview);
			scheduled = true;
		} catch (PrinterException e) {
			Alert.error(e.getMessage());
		} finally {
			if (!scheduled) cleanUp();
		}
	}
	@Override public void printWithDefault(java.awt.Graphics graphics, int page) throws PrinterException {
		report.print(graphics, report.getPageFormat(page), page);
	}
}

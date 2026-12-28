/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.print;


import java.awt.Graphics;
import java.awt.print.PageFormat;
import java.awt.print.Printable;
import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.print.PrintService;
import javax.swing.SwingUtilities;

import com.microproject.ui.export.svg.SVGRenderer;
import com.microproject.ui.view.graph.GraphParams;
import com.microproject.ui.view.spreadsheet.SpreadSheetParams;
import com.microproject.reports.render.ReportPrintable;
import com.microproject.job.Job;
import com.microproject.job.JobQueue;
import com.microproject.job.JobRunnable;
import com.microproject.session.SessionFactory;
import com.microproject.i18n.Messages;
import com.microproject.util.Alert;
import com.microproject.print.ExtendedPageFormat;

public class GraphPageable extends PrintDocument implements ViewPrintableParams{
	private static final Logger logger = Logger.getLogger(GraphPageable.class.getName());
	protected SVGRenderer renderer;
	private ReportPrintable reportPrintable;
	protected int documentRowCount,documentColCount;
	protected ViewPrintable defaultPrintable;

	public GraphPageable(SVGRenderer renderer, boolean printOnly, boolean pdfAsDefault) {
		this(renderer, printOnly, pdfAsDefault,
			PrintDocument.lookupRealPrintServices(), PrintDocument.lookupDefaultRealPrintService());
	}
	/** Adapts report pages to the standard GraphPageable export pipeline. */
	public GraphPageable(ReportPrintable reportPrintable, boolean printOnly) {
		super(false, printOnly, false);
		this.reportPrintable = java.util.Objects.requireNonNull(reportPrintable);
	}
	/** Adapts report pages using printers the caller already resolved. */
	public GraphPageable(ReportPrintable reportPrintable, boolean printOnly,
			PrintService[] resolvedServices, PrintService resolvedDefaultService) {
		super(false, printOnly, false, resolvedServices, resolvedDefaultService);
		this.reportPrintable = java.util.Objects.requireNonNull(reportPrintable);
	}
	/** Builds the document from printers the caller already resolved off the event thread. */
	public GraphPageable(SVGRenderer renderer, boolean printOnly, boolean pdfAsDefault,
			PrintService[] resolvedServices, PrintService resolvedDefaultService) {
		   super(false, printOnly, pdfAsDefault, resolvedServices, resolvedDefaultService);
		   this.renderer=renderer;

		   GraphParams params=renderer.getParams();

		   if (params instanceof SpreadSheetParams && params.isLeftPartVisible() && params.isRightPartVisible()){
			   params.setLeftPartVisible(showSpreadsheet);
			   params.setRightPartVisible(showGantt);
		   }else{
			   showSpreadsheet=params.isLeftPartVisible();
			   showGantt=params.isRightPartVisible();
		   }

			zoomX=scaleToSettings.getWidth();
			zoomY=scaleToSettings.isConstrainProportions()?zoomX:scaleToSettings.getHeight();
			saveZoom();
			if (!scaleToSelected){
				updateZoom(fitToSettings.getColumns(), fitToSettings.getRows());
			} else {
				update();
			}

	    }


	public int getNumberOfPages() {
		if (reportPrintable != null) return reportPrintable.getNumberOfPages();
		return documentRowCount*documentColCount;
	}
	public PageFormat getPageFormat(int page) throws IndexOutOfBoundsException {
		if (reportPrintable != null) return reportPrintable.getPageFormat(page);
		return getPageFormat();
	}
	public Printable getPrintable(int page) throws IndexOutOfBoundsException {
		if (reportPrintable != null) return reportPrintable.getPrintable(page);
		return getDefaultPrintable();
	}
	public ReportPrintable getReportPrintable() { return reportPrintable; }
	public ViewPrintable getSafePrintable(){
		return PrintRenderThread.call(() -> new ViewPrintable(new ViewPrintableParamsImpl(getTransform(),
			renderer.createSafePrintCopy(), documentRowCount, documentColCount, getTotalZoomX(), getTotalZoomY())));
	}

	/** An atomic geometry/renderer snapshot for the background writer; no file or printer I/O here. */
	public record GraphOutput(ViewPrintable printable, ExtendedPageFormat pageFormat, int pageCount) { }

	public GraphOutput prepareGraphOutput() {
		return PrintRenderThread.call(() -> {
			update();
			int count = getNumberOfPages();
			return new GraphOutput(count == 0 ? null : getSafePrintable(), getSafePageFormat(), count);
		});
	}

	public ExtendedPageFormat getSafePageFormat(){
		return new ExtendedPageFormat(getPageFormat());
	}

	public  PrintPreviewFrame getPrintPreviewFrame(){
		if (printPreview==null){
			printPreview = new PrintPreviewFrame(this);
		}
		return printPreview;
	}

	public void preview() {
		synchronized (this) { previewOpen = true; }
		try {
			getPrintPreviewFrame().pack();
			getPrintPreviewFrame().setVisible(true);
		} catch (RuntimeException | Error failure) {
			previewClosed();
			throw failure;
		}
	}

	/** Where the system printer job comes from; tests replace it, so they never reach a real printer. */
	java.util.function.Supplier<PrinterJob> printerJobs=PrinterJob::getPrinterJob;

	@FunctionalInterface
	interface PrintAction {
		void print(JobRunnable progress) throws Exception;
	}

	/** Prints on a background job, so a long printout never freezes the window, and reports why it failed. */
	void printInBackground(PrintAction action, java.awt.Component parent) {
		JobQueue queue=SessionFactory.getInstance().getJobQueue();
		Job job=new Job(queue,"Printing","Printing...",true,parent);
		job.addRunnable(new JobRunnable("Printing",1.0f){
			public Object run() {
				try {
					action.print(this);
				} catch (Exception e) {
					logger.log(Level.WARNING, "Print job failed", e);
					String reason=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
					SwingUtilities.invokeLater(() -> Alert.error(reason));
				}
				return null;
			}
		});
		scheduleRetainedOutput(job, queue);
	}

	/**
	 * Shows or hides the table ({@code table}) or the chart of a printout. One of the two always stays: hiding the
	 * last one shows the other. The preview toolbar and the page setup both change the parts here.
	 */
	public void setPartVisible(boolean table, boolean visible) {
		GraphParams params=renderer.getParams();
		if (table) params.setLeftPartVisible(visible);
		else params.setRightPartVisible(visible);
		if (!params.isLeftPartVisible()&&!params.isRightPartVisible()) {
			if (table) params.setRightPartVisible(true);
			else params.setLeftPartVisible(true);
		}
		setShowSpreadsheet(params.isLeftPartVisible());
		setShowGantt(params.isRightPartVisible());
	}

	public void print() {
		if (printService instanceof PDFPrintService){
			Alert.error(Messages.getString("PageSetupDialog.NotValidPrinter"));
			cleanUp();
			return;
		}
		boolean jobScheduled = false;
		try {
			final PrinterJob printerJob=printerJobs.get();
			printerJob.setPrintService(printService);
			setPageFormat(validatePageFormat(printerJob));
			update();
			if (printPreview!=null) printPreview.updatePanel();

			ViewPrintable vp=getSafePrintable();
			vp.setPageFormat(getSafePageFormat());
			vp.update();
			printerJob.setPrintable(vp, vp.getPageFormat());

			ViewPrintable printable=getSafePrintable();
			ExtendedPageFormat pageFormat=getSafePageFormat();
			printerJob.setPrintable(printable, pageFormat);
			if (printerJob.printDialog()) {


				printInBackground(progress -> {
					GraphOutput output = prepareGraphOutput();
					if (output.pageCount() == 0) return;
					ViewPrintable page = output.printable();
					page.setJr(progress);
					page.setPrinterJob(printerJob);
					page.setPageFormat(output.pageFormat());
					page.update();
					printerJob.setPrintable(page, page.getPageFormat());
					printerJob.print();
				}, getPrintPreviewFrame());
				jobScheduled = true;
			}
		} catch (PrinterException e) {
			Alert.error(e.getMessage());
		} finally {
			if (!jobScheduled) cleanUp();
		}
	}

	public int getColumnCount(){
		return documentColCount;
	}


	public void update(){
		if (reportPrintable != null) return;
		PrintDocument.updatePageLayout(this,pageFormat);
	}


	public ViewPrintable getDefaultPrintable(){
		if (defaultPrintable==null) defaultPrintable=new ViewPrintable(this);
		return defaultPrintable;
	}
	public void printWithDefault(Graphics g,int page) throws PrinterException{
		getDefaultPrintable().print(g,page);
	}





	public SVGRenderer getRenderer() {
		return renderer;
	}

	private boolean previewOpen, resourcesReleased;
	private int outputJobs;

	/** The live preview and each queued output are independent owners of the projection. */
	public void scheduleRetainedOutput(Job job, JobQueue queue) {
		var completed = new java.util.concurrent.atomic.AtomicBoolean();
		synchronized (this) {
			if (resourcesReleased) throw new IllegalStateException("Pageable is closed");
			outputJobs++;
		}
		Runnable finish = () -> {
			synchronized (this) {
				if (!completed.compareAndSet(false, true)) return;
				outputJobs--;
			}
			cleanUp();
		};
		try {
			// Distinct user-approved files/printouts must not coalesce by a shared UI label.
			job.setQueueAdmissionKey("pageable-output-" + java.util.UUID.randomUUID());
			job.addCompletionRunnable(finish);
			if (!queue.trySchedule(job))
				throw new IllegalStateException("Pageable output was not admitted");
		} catch (RuntimeException | Error failure) {
			finish.run();
			throw failure;
		}
	}

	void previewClosed() {
		synchronized (this) { previewOpen = false; }
		cleanUp();
	}

	public void cleanUp() {
		synchronized (this) {
			if (previewOpen || outputJobs != 0 || resourcesReleased) return;
			resourcesReleased = true;
		}
		// Resource cleanup may dispatch to the UI; never hold this lock across that call.
		releaseResources();
	}

	protected void releaseResources() {
		if (renderer instanceof com.microproject.ui.export.svg.NetworkSVGRenderer networkRenderer)
			networkRenderer.cleanUp();
	}


	public int getDocumentColCount() {
		return documentColCount;
	}


	public int getDocumentRowCount() {
		return documentRowCount;
	}
	public void setDocumentRowCount(int documentRowCount) {
		this.documentRowCount = documentRowCount;
	}
	public void setDocumentColCount(int documentColCount) {
		this.documentColCount = documentColCount;
	}

	ExtendedPrintService extendedPrintService=ExtendedPrintServiceFactory.getExtendedPrintService();
	public void updateZoom(int pw,int ph){
		double iw=pageFormat.getImageableWidth();
		double ih=pageFormat.getImageableHeight();
		SVGRenderer renderer=getRenderer();
		GraphParams params=renderer.getParams();
		double zw=extendedPrintService.getWRatio(pw, iw,params);
		double zh=ph<=0?zw:extendedPrintService.getHRatio(ph, ih,params);
		// Fitting N pages wide and M pages tall are two independent limits on the same drawing, not one
		// limit per axis. Applying them separately stretched the table and the Gantt bars (a "1 page wide by
		// 1 page tall" fit compressed the width about five times relative to the height), which is what made
		// the print preview look squashed. Use the smaller scale so the drawing keeps its proportions and
		// still fits inside the requested page grid.
		double z=zh>0?Math.min(zw, zh):zw;
		setTotalZoomX(z);
		setTotalZoomY(z);
		update();
	}


}


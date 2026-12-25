/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.print;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.print.PageFormat;
import java.awt.print.Pageable;
import java.awt.print.Printable;
import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.print.PrintService;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.job.JobQueue;
import com.microproject.reports.model.ReportModel;
import com.microproject.reports.render.ReportPrintable;
import com.microproject.session.SessionFactory;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;

/** Issue #3228: a report prints in the background and says why it could not. */
class ReportPrintJobTest {

	@Test
	void printingAReportKeepsTheWindowResponsiveAndReportsTheFailure() throws Exception {
		CountDownLatch release = new CountDownLatch(1);
		CountDownLatch reported = new CountDownLatch(1);
		AtomicReference<Object> message = new AtomicReference<>();
		JobQueue previousQueue = SessionFactory.getInstance().getJobQueue();
		boolean clientSide = Environment.isClientSide();
		boolean batch = Environment.isBatchMode();
		Alert.setPresenter((AlertPresenter) Proxy.newProxyInstance(getClass().getClassLoader(),
				new Class<?>[] { AlertPresenter.class }, (proxy, method, arguments) -> {
					if (method.getName().equals("error")) {
						message.set(arguments[0]);
						reported.countDown();
					}
					return method.getReturnType() == int.class ? 0 : method.getReturnType() == boolean.class ? false : null;
				}));
		try {
			Environment.setClientSide(true);
			Environment.setBatchMode(false);
			SessionFactory.getInstance().setJobQueue(new JobQueue("report-print-test", false));
			ReportModel model = new ReportModel("Report", List.of(), List.of(), new int[0], -1, List.of(), "Project",
					false, false, false);
			ReportPageable document = new ReportPageable(new ReportPrintable(model), true, new PrintService[0], null);
			document.printerJobs = () -> new FailingPrinterJob(release);
			AtomicReference<Boolean> returned = new AtomicReference<>(false);
			SwingUtilities.invokeAndWait(() -> {
				document.print();
				returned.set(true);
			});
			assertTrue(returned.get(), "print() returns while the printer is still busy");
			assertEquals(1, reported.getCount(), "nothing is reported before the printer fails");
			release.countDown();
			assertTrue(reported.await(20, TimeUnit.SECONDS), "the failure is shown");
			assertEquals("out of paper", message.get());
		} finally {
			release.countDown();
			Alert.setPresenter(null);
			Environment.setClientSide(clientSide);
			Environment.setBatchMode(batch);
			SessionFactory.getInstance().setJobQueue(previousQueue);
		}
	}

	/** A printer that is busy until released and then fails. */
	private static final class FailingPrinterJob extends PrinterJob {
		private final CountDownLatch release;

		FailingPrinterJob(CountDownLatch release) {
			this.release = release;
		}

		@Override public void print() throws PrinterException {
			try {
				release.await(20, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			throw new PrinterException("out of paper");
		}

		@Override public boolean printDialog() { return true; }
		@Override public void setPrintable(Printable painter) { }
		@Override public void setPrintable(Printable painter, PageFormat format) { }
		@Override public void setPageable(Pageable document) { }
		@Override public PageFormat pageDialog(PageFormat page) { return page; }
		@Override public PageFormat defaultPage(PageFormat page) { return page; }
		@Override public PageFormat validatePage(PageFormat page) { return page; }
		@Override public void setCopies(int copies) { }
		@Override public int getCopies() { return 1; }
		@Override public String getUserName() { return "test"; }
		@Override public void setJobName(String jobName) { }
		@Override public String getJobName() { return "test"; }
		@Override public void cancel() { }
		@Override public boolean isCancelled() { return false; }
		@Override public void setPrintService(PrintService service) { }
	}
}

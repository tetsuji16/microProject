/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import java.awt.Component;
import java.util.Locale;
import com.microproject.util.Alert;
import com.microproject.job.Job;
import com.microproject.job.JobQueue;
import com.microproject.job.JobRunnable;
import com.microproject.ui.print.GraphPageable;
import com.microproject.session.SessionFactory;
import com.microproject.i18n.Messages;

final class PageableExportJob {
	private PageableExportJob() { }
	static void schedule(GraphPageable pageable, Component parentComponent, ExportTarget target, String jobName) {
		schedule(pageable,parentComponent,target,jobName,PageablePdfWriter::new);
	}
	static void schedule(GraphPageable pageable, Component parentComponent, ExportTarget target, String jobName,
			java.util.function.Supplier<PageablePdfWriter> pdfWriter) {
		JobQueue jobQueue = SessionFactory.getInstance().getJobQueue();
		Job job = new Job(jobQueue, jobName, Messages.getString("LocalFileImporter.Exporting"), true, parentComponent);
		job.setKeptOnQueueCancel(true);
		job.addRunnable(new JobRunnable(jobName, 1.0f) {
			@Override public Object run() throws Exception {
				if (target.format() == ExportFormat.PDF) pdfWriter.get().write(pageable, target.file(), progress -> setProgress((float) progress));
				else new PageablePngWriter().write(pageable, target.file(), progress -> setProgress((float) progress));
				setProgress(1.0f);
				return null;
			}
		});
		if (target.format() == ExportFormat.PDF && pageable.getReportPrintable() != null) {
			job.addExceptionRunnable(new JobRunnable("Report PDF output failure") {
				@Override public Object run() {
					if (job.getFailureException() instanceof UnsupportedReportPdfGlyph missing)
						Alert.error(missing.userMessage(Locale.getDefault()), parentComponent);
					else if (job.getFailureException() instanceof ReportPdfPublicationFailure publication)
						Alert.error(publication.userMessage(Locale.getDefault()), parentComponent);
					return null;
				}
			});
		}
		pageable.scheduleRetainedOutput(job, jobQueue);
	}
}

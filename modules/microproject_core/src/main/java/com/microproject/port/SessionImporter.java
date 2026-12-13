/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.port;

import java.io.InputStream;
import java.io.OutputStream;

import com.microproject.job.Job;
import com.microproject.job.JobQueue;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.session.FileHelper.NativeArchiveStamp;

/**
 * Core workflow contract for a file session.  It deliberately contains no
 * format or exchange implementation type; format adapters implement it in
 * the exchange module.
 */
public interface SessionImporter {
	Job getImportFileJob();
	Job getExportFileJob();
	void importFile() throws Exception;
	void exportFile() throws Exception;
	/** Validates an existing output target before a grouped save starts writing any member. */
	default void preflightSaveCandidate() throws Exception { }
	/** Allows an explicit Save As to replace an existing file holding another document. */
	default void setReplaceDifferentDocument(boolean replaceDifferentDocument) { }
	/** Whether the open project still equals what the completed export wrote. */
	default boolean confirmSavedState() { return true; }
	/** Receipt observed while the native writer held its archive transaction lock. */
	default NativeArchiveStamp getCommittedNativeArchive() { return null; }
	/** Marks an already confirmed save; native writers can revalidate before clearing dirtiness. */
	default boolean markSavedAfterConfirmation(Project savedProject) {
		savedProject.markSaved();
		return true;
	}
	boolean saveProject(Project project, OutputStream out) throws Exception;
	Project loadProject(InputStream in) throws Exception;
	void setFileName(String fileName);
	/** Optionally use a verified file-backed read target without changing the selected name or format. */
	default void setVerifiedFileReadPath(java.nio.file.Path path) { }
	String getFileName();
	void setProject(Project project);
	Project getProject();
	void setProjectFactory(ProjectFactory projectFactory);
	ProjectFactory getProjectFactory();
	void setJobQueue(JobQueue jobQueue);
	JobQueue getJobQueue();
	void setResourceMapping(Object resourceMapping);
	Object getResourceMapping();
	void setFileInputStream(InputStream fileInputStream);
	InputStream getFileInputStream();
}

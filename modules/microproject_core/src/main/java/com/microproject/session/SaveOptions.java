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
package com.microproject.session;

import java.util.function.BiConsumer;
import java.util.function.Consumer;


import com.microproject.job.Job;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.session.FileHelper.NativeArchiveStamp;

public class SaveOptions implements Cloneable{
	protected boolean local;
	protected String fileName;
	protected String fileType;
	protected String importer;
	protected boolean saveAs;
	protected Consumer<Object> postSaving;
	protected Consumer<Object> preSaving;
	/** Runs on the EDT just before the save is confirmed; allows the view to refresh persisted state (e.g. column widths). */
	protected Runnable preConfirmation;
	protected boolean sync;
	protected boolean collaborationEnabled;
	protected String collaborationUserKey;
	protected String sidecarFileName;
	protected boolean reloadFromCollaborationSync;
	/**
	 * Writes a recovery copy without changing the document identity or persisted
	 * dirty state. Recovery snapshots deliberately use the normal exporter so
	 * they exercise the same complete project serialization as an explicit save.
	 */
	protected boolean recoverySnapshot;
	/**
	 * Writes the project to a data-only format (for example an Excel workbook)
	 * without making the target the document's file name or marking it saved.
	 */
	protected boolean exportOnly;
	private boolean requireCurrentRevisionForClose;
	private Consumer<Job> standaloneCloseWriteCheck;
	private Project annotationOnlyNativeSaveOwner;
	private ProjectFactory projectFileAdmissionFactory;

	/** Supplies the portfolio and shared path admission for this save job. */
	public void setProjectFileAdmissionFactory(ProjectFactory factory) {
		projectFileAdmissionFactory = factory;
	}

	public ProjectFactory getProjectFileAdmissionFactory() {
		return projectFileAdmissionFactory;
	}

	/** A clean MPO editor explicitly saving its pending Gantt annotation, not its child branch. */
	public void limitAnnotationOnlyNativeSaveTo(Project owner) {
		annotationOnlyNativeSaveOwner = java.util.Objects.requireNonNull(owner);
	}

	public Project getAnnotationOnlyNativeSaveOwner() {
		return annotationOnlyNativeSaveOwner;
	}
	private Consumer<Project> unconfirmedSave;
	private BiConsumer<Project, NativeArchiveStamp> confirmedNativeSave;

	BiConsumer<Project, NativeArchiveStamp> getConfirmedNativeSave() {
		return confirmedNativeSave;
	}

	/** Called after the native writer confirmed and acknowledged the exact live revision. */
	public void setConfirmedNativeSave(BiConsumer<Project, NativeArchiveStamp> callback) {
		this.confirmedNativeSave = callback;
	}

	Consumer<Project> getUnconfirmedSave() {
		return unconfirmedSave;
	}

	/** Called when a normal native save cannot acknowledge the current live revision. */
	public void setUnconfirmedSave(Consumer<Project> unconfirmedSave) {
		this.unconfirmedSave = unconfirmedSave;
	}

	boolean requiresCurrentRevisionForClose() {
		return requireCurrentRevisionForClose;
	}

	/** A save followed by Close must not treat a committed older revision as success. */
	public void requireCurrentRevisionForClose() {
		requireCurrentRevisionForClose = true;
	}

	/** Revalidates an approved standalone Close before its native writer and before Close preparation. */
	public void checkStandaloneCloseBeforeWrite(Consumer<Job> check) {
		standaloneCloseWriteCheck = java.util.Objects.requireNonNull(check);
	}

	Consumer<Job> standaloneCloseWriteCheck() {
		return requireCurrentRevisionForClose ? standaloneCloseWriteCheck : null;
	}
	
	public SaveOptions() {
	}
	public boolean isLocal() {
		return local;
	}
	public void setLocal(boolean local) {
		this.local = local;
	}
	public boolean isSaveAs() {
		return saveAs;
	}
	public void setSaveAs(boolean saveAs) {
		this.saveAs = saveAs;
	}
	public String getFileName() {
		return fileName;
	}
	public void setFileName(String fileName) {
		this.fileName = fileName;
	}
	public Consumer<Object> getPostSaving() {
		return postSaving;
	}
	public void setPostSaving(Consumer<Object> postSaving) {
		this.postSaving = postSaving;
	}
	public String getImporter() {
		return importer;
	}
	public void setImporter(String importer) {
		this.importer = importer;
	}
	public boolean isSync() {
		return sync;
	}
	public void setSync(boolean sync) {
		this.sync = sync;
	}
	@Override
	public Object clone(){
		try {
			return super.clone();
		} catch (CloneNotSupportedException e) {
			return null;
		}
	}
	public String getFileType() {
		return fileType;
	}
	public void setFileType(String fileType) {
		this.fileType = fileType;
	}
	public Consumer<Object> getPreSaving() {
		return preSaving;
	}
	public void setPreSaving(Consumer<Object> preSaving) {
		this.preSaving = preSaving;
	}
	public Runnable getPreConfirmation() {
		return preConfirmation;
	}
	public void setPreConfirmation(Runnable preConfirmation) {
		this.preConfirmation = preConfirmation;
	}
	public boolean isCollaborationEnabled() {
		return collaborationEnabled;
	}
	public void setCollaborationEnabled(boolean collaborationEnabled) {
		this.collaborationEnabled = collaborationEnabled;
	}
	public String getCollaborationUserKey() {
		return collaborationUserKey;
	}
	public void setCollaborationUserKey(String collaborationUserKey) {
		this.collaborationUserKey = collaborationUserKey;
	}
	public String getSidecarFileName() {
		return sidecarFileName;
	}
	public void setSidecarFileName(String sidecarFileName) {
		this.sidecarFileName = sidecarFileName;
	}
	public boolean isReloadFromCollaborationSync() {
		return reloadFromCollaborationSync;
	}
	public void setReloadFromCollaborationSync(boolean reloadFromCollaborationSync) {
		this.reloadFromCollaborationSync = reloadFromCollaborationSync;
	}
	public boolean isRecoverySnapshot() {
		return recoverySnapshot;
	}
	public void setRecoverySnapshot(boolean recoverySnapshot) {
		this.recoverySnapshot = recoverySnapshot;
	}
	public boolean isExportOnly() {
		return exportOnly;
	}
	public void setExportOnly(boolean exportOnly) {
		this.exportOnly = exportOnly;
	}
	
	
}

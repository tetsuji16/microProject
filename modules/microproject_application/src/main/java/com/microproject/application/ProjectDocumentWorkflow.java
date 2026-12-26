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
package com.microproject.application;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;


import com.microproject.collaboration.CollaborationSession;
import com.microproject.model.task.Project;
import com.microproject.port.PortDiagnostic;
import com.microproject.session.FileHelper;
import com.microproject.session.LocalSession;
import com.microproject.session.SaveOptions;

public final class ProjectDocumentWorkflow {
	public enum LinkedSaveStatus { NO_FILE, CONTENT_UNCERTAIN, NEEDS_SAVE_AS, FAILED, SAVED }

	public record LinkedSaveResult(LinkedSaveStatus status, List<PortDiagnostic> diagnostics) {
		public LinkedSaveResult {
			diagnostics = List.copyOf(diagnostics);
		}
	}

	/** Refresh runs on the EDT. A synchronous save job waiting for Swing callbacks would deadlock. */
	public static LinkedSaveResult saveLinkedInPlace(Project child, ProjectPortCoordinator coordinator) {
		String fileName = child.getFileName();
		if (fileName == null || fileName.isBlank())
			return new LinkedSaveResult(LinkedSaveStatus.NO_FILE, List.of());
		if (child.isContentUncertain())
			return new LinkedSaveResult(LinkedSaveStatus.CONTENT_UNCERTAIN, List.of());
		if (ProjectFilePolicies.requiresSaveAs(fileName))
			return new LinkedSaveResult(LinkedSaveStatus.NEEDS_SAVE_AS, List.of());

		var result = coordinator.saveProject(ProjectFilePolicies.resolveSaveImporter(fileName), child, Path.of(fileName));
		return new LinkedSaveResult(result.succeeded() ? LinkedSaveStatus.SAVED : LinkedSaveStatus.FAILED,
				result.diagnostics());
	}

	public static SaveOptions prepareRecoverySave(Path snapshot) {
		SaveOptions options = new SaveOptions();
		options.setLocal(true);
		options.setSaveAs(true);
		options.setRecoverySnapshot(true);
		options.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
		options.setFileName(snapshot.toString());
		return options;
	}

	private ProjectDocumentWorkflow() {
	}

	public interface SaveCallbacks {
		void persistWorkspace(Project project);

		int resolveSaveDecision(Project project, CollaborationSession collaborationSession);

		String chooseSaveAsCopyFileName(Project project);

		void afterSave(Project project, boolean saveAs, boolean fileNameChanged, boolean collaborationEnabled);

		/** Clears staged save continuations without acknowledging a successful save. */
		default void afterUnconfirmedSave(Project project) {}

		/** Called after a data-only export; the document identity and saved state are unchanged. */
		void afterExport(Project project, String fileName);
	}

	public static SaveOptions prepareSaveOptions(
		final Project project,
		String requestedFileName,
		boolean saveAs,
		boolean local,
		final CollaborationSession collaborationSession,
		final String collaborationUserKey,
		final String sidecarFileName,
		final SaveCallbacks callbacks) {
		if (project == null) {
			return null;
		}

		boolean annotationOnly = local && !saveAs && !project.isReadOnly() && !project.needsSaving()
			&& project.getGanttAnnotationState().pending() && FileHelper.isMpoFile(requestedFileName)
			&& java.util.Objects.equals(project.getFileName(), requestedFileName);
		boolean collaborationEnabled = collaborationSession != null;
		if (collaborationEnabled && callbacks != null && !FileHelper.isExportOnlyFile(requestedFileName)) {
			callbacks.persistWorkspace(project);
			int saveDecision = callbacks.resolveSaveDecision(project, collaborationSession);
			if (saveDecision == CollaborationSession.SAVE_CANCEL) {
				return null;
			}
			if (saveDecision == CollaborationSession.SAVE_AS_COPY) {
				String copyFileName = callbacks.chooseSaveAsCopyFileName(project);
				if (copyFileName == null) {
					return null;
				}
				requestedFileName = copyFileName;
				saveAs = true;
			}
		}

		final boolean fileNameChanged = isDifferent(project.getFileName(), requestedFileName);
		final boolean finalSaveAs = saveAs;
		SaveOptions options = new SaveOptions();
		options.setLocal(local);
		options.setSaveAs(saveAs);
		ProjectFilePolicies.configureSaveOptions(options, requestedFileName);
		// A nested collaboration dialog can change the data/target before Save commences.
		if (annotationOnly && FileHelper.isMpoFile(options.getFileName()) && !project.needsSaving())
			options.limitAnnotationOnlyNativeSaveTo(project);
		final boolean exportOnly = options.isExportOnly();
		if (callbacks != null) {
			options.setUnconfirmedSave(callbacks::afterUnconfirmedSave);
			options.setPostSaving(new Consumer<Object>() { public void accept(Object arg0) {
					if (exportOnly) {
						callbacks.afterExport(project, options.getFileName());
					} else {
						callbacks.afterSave(project, finalSaveAs, fileNameChanged, collaborationEnabled);
					}
				}
			});
		}
		if (collaborationEnabled && !exportOnly) {
			options.setCollaborationEnabled(true);
			options.setCollaborationUserKey(collaborationUserKey);
			options.setSidecarFileName(sidecarFileName);
		}
		return options;
	}

	private static boolean isDifferent(String left, String right) {
		if (left == null) {
			return right != null;
		}
		return !left.equals(right);
	}
}

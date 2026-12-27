/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import java.awt.Frame;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

import com.microproject.application.ProjectDocumentWorkflow;
import com.microproject.application.ProjectFilePolicies;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.i18n.Messages;
import com.microproject.model.task.Project;
import com.microproject.session.SaveOptions;
import com.microproject.session.SessionFactory;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.view.collaboration.CollaborationHelper;
import com.microproject.util.Alert;
import com.microproject.util.UiServices;

/**
 * Saves the active document: Save, Save As and the portable copy of a master, with the target
 * chooser and the work that waits for a successful save.
 */
final class DocumentSaveCommands {
	private final GraphicManager manager;
	/** Runs once after the next successful save, then is cleared. */
	Runnable afterSaveNewProject;

	DocumentSaveCommands(GraphicManager manager) {
		this.manager = manager;
	}

	/** Saves the active document and runs the continuation only after that save succeeds. */
	void saveThen(Runnable continuation) {
		afterSaveNewProject = continuation;
		if (!save(false, null)) afterSaveNewProject = null;
	}

	void saveTo(String fileName,final boolean saveAs){
		manager.addHistory("saveLocalDocument",new Object[]{fileName,saveAs});
		final DocumentFrame frame = manager.getCurrentFrame();
		if (frame == null || !frame.finishInformationEdit()) {
			return;
		}
		final Project project=frame.getProject();
		if (manager.projectFactory.warnIfSaveBlockedByClose(project)) return;
		final CollaborationSession collaborationSession = project.getCollaborationSession();
		final Runnable requestedNewProject = afterSaveNewProject;
		SaveOptions opt = ProjectDocumentWorkflow.prepareSaveOptions(project, fileName, saveAs, true,
			collaborationSession,
			manager.getCollaborationUserKey(),
			collaborationSession == null ? null : collaborationSession.getSidecarFileName(),
			new ProjectDocumentWorkflow.SaveCallbacks() {
				public void persistWorkspace(Project projectToPersist) {
					manager.collaboration.persistWorkspace(projectToPersist);
				}

				public int resolveSaveDecision(Project projectToSave, CollaborationSession session) {
					return CollaborationHelper.checkBeforeSave(session, manager.getCurrentFrame());
				}

				public String chooseSaveAsCopyFileName(Project projectToSave) {
					return chooseDocumentSaveFile(frame, projectToSave.getGuessedFileName());
				}

				public void afterExport(Project exportedProject, String exportedFileName) {
					if (frame != null) {
						frame.statusBar.setMessage(java.text.MessageFormat.format(
							UsabilityStrings.text("file.exported"), exportedFileName));
					}
				}

				public void afterUnconfirmedSave(Project unsavedProject) {
					if (afterSaveNewProject == requestedNewProject) afterSaveNewProject = null;
				}

				public void afterSave(Project savedProject, boolean saveAsRequested, boolean fileNameChanged, boolean collaborationEnabled) {
					manager.autoRecoveryManager.discard(savedProject);
					if (manager.getFrameForProject(savedProject) == frame)
						frame.refreshGanttAnnotationFromProject();
					manager.recentProjectStore.recordOpened(savedProject.getFileName());
					if (saveAsRequested) {
						frame.setId(savedProject.getUniqueId()+""); //$NON-NLS-1$
					}
					CollaborationSession priorSession = savedProject.getCollaborationSession();
					if (priorSession != null && (fileNameChanged || !Objects.equals(
							priorSession.getBoundProjectFileIdentity(), savedProject.getOpenedFileIdentity()))) {
						priorSession.stop();
						savedProject.setCollaborationSession(null);
					}
					if (savedProject.getCollaborationSession() == null && manager.getFrameForProject(savedProject) != null) {
						// The first native save has no session yet. Keep the current view; an
						// overwritten Save As destination may have a stale per-user workspace.
						manager.collaboration.initialize(savedProject, false);
					}
					if (savedProject.getCollaborationSession() != null) {
						savedProject.getCollaborationSession().afterSave();
						manager.collaboration.persistWorkspace(savedProject);
					}
					manager.refreshSaveStatus(true);
					CollaborationSession savedSession = savedProject.getCollaborationSession();
					if (frame != null && savedSession != null && savedSession.hasAmbiguousWorkspaceFallback()) {
						frame.statusBar.setMessage(Messages.getString("StatusBar.WorkspaceRecoveryUnresolved"));
					}
					Runnable continuation = afterSaveNewProject;
					afterSaveNewProject = null;
					if (continuation != null) SwingUtilities.invokeLater(continuation);
				}
			});
		if (opt == null) {
			return;
		}
		opt.setPreSaving(getSavingClosure());
		manager.projectFactory.saveProject(project,opt);
	}

	private Consumer<Object> getSavingClosure() {
		return arg0 -> {
			if (!(arg0 instanceof Project project))
				return;
			DocumentFrame frame = manager.getCurrentFrame();
			if (frame != null && frame.getProject() == project)
				project.setFieldArray(GraphicManager.getCurrentFieldArray());
		};
	}

	/**
	 * Runs the same local save chooser, optionally starting it in a folder picked
	 * on the Backstage Save As page.  Only the suggested path changes; the chooser
	 * and the existing save routine remain the single save flow.
	 */
	boolean save(boolean saveAs, Path initialFolder){
		DocumentFrame origin = manager.getCurrentFrame();
		Project project = origin == null ? null : origin.getProject();
		if (project == null || manager.projectFactory.warnIfSaveBlockedByClose(project)) return false;
		if (!origin.finishInformationEdit() || !commitOpenEntries(origin, project)) return false;
		manager.finishDrawingTexts();
		boolean wasRegistered = manager.projectFactory.findFromId(project.getUniqueId()) == project;
		String fileName = project.getFileName();
		boolean chooseSaveAs = ProjectFilePolicies.requiresSaveAs(project, saveAs);
		if (chooseSaveAs) {
			String suggested = ProjectFilePolicies.defaultSaveAsFileName(
				fileName == null ? project.getGuessedFileName() : fileName);
			suggested = GraphicManager.saveAsInFolder(suggested, initialFolder);
			fileName = chooseDocumentSaveFile(origin, suggested);
		} else if (fileName == null) {
			fileName = chooseDocumentSaveFile(origin, project.getGuessedFileName());
		}
		if (fileName == null || !isSameLocalSaveOwner(origin, project, wasRegistered)
			|| manager.projectFactory.warnIfSaveBlockedByClose(project)) return false;
		saveTo(fileName, chooseSaveAs);
		return true;
	}

	private static boolean commitOpenEntries(DocumentFrame origin, Project project) {
		// The window the command came from may not be registered with a manager yet.
		return origin.commitOpenCellEntries() && GraphicManager.commitOpenCellEntries(project);
	}

	private static String chooseDocumentSaveFile(DocumentFrame origin, String suggested) {
		Frame owner = origin.dialogOwner();
		if (owner == null)
			return SessionFactory.getInstance().getLocalSession().chooseFileName(true, suggested);
		return UiServices.getFileChooserProvider().chooseFileName(true, suggested, owner);
	}

	private boolean isSameLocalSaveOwner(DocumentFrame origin, Project project, boolean wasRegistered) {
		// An application-modal chooser runs a nested EDT loop. Close or window
		// activation may replace the frame before the selected path comes back.
		if (!manager.cleanedUp && manager.getCurrentFrame() == origin && origin.getProject() == project
			&& (!wasRegistered || manager.projectFactory.findFromId(project.getUniqueId()) == project)) return true;
		Alert.warn(Messages.getString("Message.saveViewChanged"));
		return false;
	}

	/** Shows the local save chooser and forces the master portable format. */
	boolean saveMasterAsMpo() {
		DocumentFrame frame = manager.getCurrentFrame();
		Project project = frame == null ? null : frame.getProject();
		if (project == null || !project.isMaster() || manager.projectFactory.warnIfSaveBlockedByClose(project)) return false;
		if (!commitOpenEntries(frame, project)) return false;
		boolean wasRegistered = manager.projectFactory.findFromId(project.getUniqueId()) == project;
		String suggested = ProjectFilePolicies.defaultSaveAsFileName(project.getFileName());
		if (suggested == null || suggested.isBlank()) suggested = project.getGuessedFileName();
		suggested = ProjectFilePolicies.defaultSaveAsFileName(suggested);
		if (suggested == null || suggested.isBlank()) suggested = "master.mpo";
		if (!suggested.toLowerCase(java.util.Locale.ROOT).endsWith(".mpo")) suggested += ".mpo";
		String selected = chooseDocumentSaveFile(frame, suggested);
		if (selected == null || selected.isBlank() || !isSameLocalSaveOwner(frame, project, wasRegistered)
			|| manager.projectFactory.warnIfSaveBlockedByClose(project)) return false;
		if (!selected.toLowerCase(java.util.Locale.ROOT).endsWith(".mpo")) selected += ".mpo";
		saveTo(selected, true);
		return true;
	}
}

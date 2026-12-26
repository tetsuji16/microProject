/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.util.logging.Logger;

import javax.swing.JCheckBox;
import javax.swing.JOptionPane;

import com.microproject.application.ProjectDocumentWorkflow;
import com.microproject.application.ProjectPortCoordinator;
import com.microproject.collaboration.ProjectMergeService;
import com.microproject.i18n.Messages;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.SubProj;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.session.SessionFactory;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.undo.UndoController;
import com.microproject.util.Alert;
import com.microproject.util.FilePathUtils;
import com.microproject.util.OpenProjectFileIdentity;

/**
 * Commands on the linked subprojects of the active master: open, insert, refresh, remove and
 * relink. The menu, the sheet popup and the ribbon reach them through {@link GraphicManager}.
 */
final class LinkedSubprojectCommands {
	private static final Logger logger = Logger.getLogger(LinkedSubprojectCommands.class.getName());

	private final GraphicManager manager;

	LinkedSubprojectCommands(GraphicManager manager) {
		this.manager = manager;
	}

	boolean activate(SubProj reference) {
		if (reference == null)
			return false;
		Project subproject = reference.getSubproject();
		if (subproject == null && reference.getSubprojectFile() != null
				&& !reference.getSubprojectFile().isBlank()) {
			String linkedFile = reference.getSubprojectFile();
			Project master = reference instanceof Task task ? task.getProject() : null;
			OpenProjectFileIdentity requested = ProjectFactory.verifyLinkedDocumentOpen(master, reference);
			if (requested == null || !linkedFile.equals(reference.getSubprojectFile()))
				return false;
			DocumentFrame existing = manager.findFrameForProjectIdentity(requested);
			if (existing != null) {
				if (existing == manager.getCurrentFrame())
					return false;
				return manager.activateDocument(existing);
			}
			return manager.loadLocalDocument(linkedFile, false, null, false, requested);
		}
		if (subproject == null)
			return false;
		DocumentFrame frame = manager.getFrameForProject(subproject);
		if (frame != null) return manager.activateDocument(frame);
		if (!manager.prepareDocumentSwitch(null)) return false;
		frame = manager.addProjectFrame(subproject);
		return frame != null && manager.getCurrentFrame() == frame;
	}

	/**
	 * Removes a linked subproject from the current master without deleting the
	 * linked file.  The model removal also detaches the materialized projection
	 * and unregisters an in-memory child project, so a later insertion starts
	 * from a clean reference rather than leaving orphaned projected tasks.
	 */
	boolean remove(SubProj reference) {
		if (reference == null || manager.getCurrentFrame() == null || manager.getCurrentFrame().getProject() == null)
			return false;
		Project master = manager.getCurrentFrame().getProject();
		Node node = master.getTaskOutline().search(reference);
		if (node == null)
			return false;
		master.getTaskOutline().remove(node, NodeModel.EVENT, true);
		master.setGroupDirty(true);
		manager.repaintProject(master);
		return true;
	}

	/**
	 * Refreshes one linked child only when doing so cannot discard in-memory
	 * edits.  A closed reference is opened through the established asynchronous
	 * loader; an open clean child receives the same safe external-file merge used
	 * by collaboration refreshes.
	 */
	boolean refresh(SubProj reference) {
		if (reference == null || manager.getCurrentFrame() == null || manager.getCurrentFrame().getProject() == null)
			return false;
		Project master = manager.getCurrentFrame().getProject();
		Project child = reference.getSubproject();
		if (child == null) {
			String linkedFile = reference.getSubprojectFile();
			if (linkedFile == null || linkedFile.isBlank()) {
				reference.setLoadStatus(SubProj.LoadStatus.MISSING);
				Alert.warn(Messages.format("Message.subprojectMissing", linkedFile));
				return false;
			}
			Node node = master.getTaskOutline().search(reference);
			return node != null && ProjectFactory.getInstance().openLinkedSubprojectFromUser(master, node, false) != null;
		}
		if (child.needsSaving()) {
			UnsavedSubprojectRefreshDecision decision = chooseUnsavedSubprojectRefreshDecision(child);
			if (decision == UnsavedSubprojectRefreshDecision.CANCEL)
				return false;
			if (decision == UnsavedSubprojectRefreshDecision.SAVE) {
				if (!saveLinkedSubproject(child))
					return false;
			} else if (!discardLinkedSubproject(master, reference, child)) {
				return false;
			}
			child = reference.getSubproject();
			if (child == null)
				return false;
		}
		String fileName = child.getFileName();
		if (fileName == null || fileName.isBlank()) {
			Alert.warn(Messages.getString("Message.linkedNoFileToRefresh"));
			return false;
		}
		ProjectMergeService.ApplyResult result = manager.projectMergeService()
				.applyExternalTaskUpdates(child, fileName, java.util.Collections.emptySet());
		if (result.hasLoadFailure()) {
			reference.setLoadStatus(subprojectLoadStatus(result.getLoadStatus()));
			Alert.warn(GraphicManager.loadFailureWarning("Message.linkedRefreshFailed", result.getLoadStatus(), result.getLoadFailure()));
			return false;
		}
		if (result.hasChanges()) {
			master.fireUpdateEvent(manager, reference);
			manager.repaintProject(master);
		}
		reference.setLoadStatus(SubProj.LoadStatus.OPEN);
		return true;
	}

	/**
	 * Refreshes each linked project of the active master.  References are
	 * captured before refreshing because a Discard refresh can replace a child
	 * project and its document frame.  Every iteration restores the master as
	 * the active document, so a child frame can never redirect later refreshes.
	 */
	boolean refreshAll() {
		if (manager.getCurrentFrame() == null || manager.getCurrentFrame().getProject() == null)
			return false;
		Project master = manager.getCurrentFrame().getProject();
		java.util.List<SubProj> references = new java.util.ArrayList<>();
		for (Object task : master.getTasks())
			if (task instanceof SubProj reference)
				references.add(reference);
		if (references.isEmpty())
			return false;
		DocumentFrame masterFrame = manager.getFrameForProject(master);
		boolean allRefreshed = true;
		for (SubProj reference : references) {
			if (masterFrame != null)
				manager.setCurrentFrame(masterFrame);
			if (!refresh(reference))
				allRefreshed = false;
		}
		if (masterFrame != null)
			manager.setCurrentFrame(masterFrame);
		return allRefreshed;
	}

	private enum UnsavedSubprojectRefreshDecision { SAVE, DISCARD, CANCEL }

	/** The safe default (including Escape) is Cancel; refresh must never discard edits implicitly. */
	private UnsavedSubprojectRefreshDecision chooseUnsavedSubprojectRefreshDecision(Project child) {
		if (GraphicsEnvironment.isHeadless())
			return UnsavedSubprojectRefreshDecision.CANCEL;
		Object[] options = { Messages.getString("Message.linkedUnsavedSave"), Messages.getString("Message.linkedUnsavedDiscard"),
			Messages.getString("ButtonText.Cancel") };
		int choice = PopupDialogSupport.showOptionDialog(manager.getFrame(),
				Messages.format("Message.linkedUnsaved", linkedProjectDisplayName(child)),
				Messages.getString("Message.linkedUnsavedTitle"), JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
				null, options, options[2], JOptionPane.CLOSED_OPTION);
		if (choice == 0)
			return UnsavedSubprojectRefreshDecision.SAVE;
		if (choice == 1)
			return UnsavedSubprojectRefreshDecision.DISCARD;
		return UnsavedSubprojectRefreshDecision.CANCEL;
	}

	private static String linkedProjectDisplayName(Project project) {
		if (project == null)
			return "";
		if (project.getName() != null && !project.getName().isBlank())
			return project.getName();
		if (project.getFileName() != null && !project.getFileName().isBlank())
			return new File(project.getFileName()).getName();
		return Messages.getString("Text.Untitled");
	}

	boolean saveLinkedSubproject(Project child) {
		var result = ProjectDocumentWorkflow.saveLinkedInPlace(child, new ProjectPortCoordinator());
		switch (result.status()) {
			case NO_FILE -> Alert.warn(Messages.getString("Message.linkedNoFileToSave"));
			case CONTENT_UNCERTAIN -> Alert.warn(Messages.format("Message.contentUncertain", child.getName()));
			case NEEDS_SAVE_AS -> Alert.warn(Messages.getString("Message.linkedSaveNeedsMpo"));
			case FAILED -> {
				logger.warning("Unable to save linked project: " + result.diagnostics());
				Alert.warn(Messages.getString("Message.linkedSaveFailed"));
			}
			case SAVED -> { return true; }
		}
		return false;
	}

	/** Replaces the complete child model, rather than merging fields, after an explicit Discard. */
	private boolean discardLinkedSubproject(Project master, SubProj reference, Project child) {
		String fileName = child.getFileName();
		ProjectMergeService.ExternalProjectLoadResult load = new ProjectMergeService().loadExternalProjectResult(fileName);
		if (!load.isSuccess()) {
			reference.setLoadStatus(subprojectLoadStatus(load.getStatus()));
			Alert.warn(GraphicManager.loadFailureWarning("Message.linkedReloadFailed", load.getStatus(), load.getCause()));
			return false;
		}
		DocumentFrame sourceFrame = manager.getFrameForProject(child);
		if (!ProjectFactory.getInstance().replaceOpenSubproject(master, reference, load.getProject())) {
			Alert.warn(Messages.getString("Message.linkedReplaceFailed"));
			return false;
		}
		load.getProject().markSaved();
		if (sourceFrame != null) {
			// The replacement succeeded; now discard the old view and build one bound
			// to the newly loaded child.  Keeping the old view until this point makes
			// a failed replacement non-destructive.
			manager.closeProjectFrame(child);
			manager.addProjectFrame(reference.getSubproject());
		}
		master.setGroupDirty(true);
		manager.repaintProject(master);
		return true;
	}

	private static SubProj.LoadStatus subprojectLoadStatus(ProjectMergeService.LoadStatus status) {
		if (status == ProjectMergeService.LoadStatus.NOT_FOUND)
			return SubProj.LoadStatus.MISSING;
		if (status == ProjectMergeService.LoadStatus.INVALID_FILE)
			return SubProj.LoadStatus.INVALID;
		if (status == ProjectMergeService.LoadStatus.ACCESS_DENIED)
			return SubProj.LoadStatus.ACCESS_DENIED;
		return SubProj.LoadStatus.UNAVAILABLE;
	}

	/** Prompts for a replacement file and repairs a missing master reference. */
	boolean locate(SubProj reference) {
		if (reference == null)
			return false;
		String replacement = SessionFactory.getInstance().getLocalSession()
				.chooseFileName(false, reference.getSubprojectFile());
		return relink(reference, replacement);
	}

	/**
	 * Replaces only the persisted path of an unloaded subproject reference.  This
	 * leaves the master hierarchy intact, so a failed replacement can always be
	 * retried or removed without losing other subprojects.
	 */
	boolean relink(SubProj reference, String replacementFile) {
		if (reference == null || manager.getCurrentFrame() == null || manager.getCurrentFrame().getProject() == null
				|| reference.getSubproject() != null || replacementFile == null || replacementFile.isBlank())
			return false;
		Project master = manager.getCurrentFrame().getProject();
		File replacement;
		try {
			replacement = new File(replacementFile).getCanonicalFile();
		} catch (java.io.IOException exception) {
			Alert.error(Messages.getString("Message.replacementPathInvalid"));
			return false;
		}
		if (!replacement.isFile()) {
			Alert.error(Messages.getString("Message.replacementFileMissing"));
			return false;
		}
		String canonicalPath = replacement.getPath();
		if (FilePathUtils.sameFileIdentity(master.getFileName(), canonicalPath)
				|| (!FilePathUtils.sameFileIdentity(reference.getSubprojectFile(), canonicalPath)
						&& master.getSubprojectHandler().hasSubprojectReference(canonicalPath))) {
			Alert.error(Messages.getString("Message.replacementAlreadyReferenced"));
			return false;
		}
		long localId = SessionFactory.getInstance().getLocalSession().registerProjectFile(canonicalPath);
		if (localId <= 0L) {
			Alert.error(Messages.getString("Error.projectDoesNotExist"));
			return false;
		}
		Task task = (Task) reference;
		task.setSubprojectFile(canonicalPath);
		task.setName(replacement.getName());
		reference.setSubprojectUniqueId(localId);
		reference.setLoadStatus(SubProj.LoadStatus.NOT_LOADED);
		master.setDirty(true);
		Node node = master.getTaskOutline().search(reference);
		return node != null && ProjectFactory.getInstance().openLinkedSubprojectFromUser(master, node, true) != null;
	}

	void insertFiles(DocumentFrame origin, Project masterProject) {
		Frame owner = origin.dialogOwner();
		boolean visibleOwner = owner != null && owner.isShowing();
		java.util.List<String> fileNames = visibleOwner
			? com.microproject.util.UiServices.getFileChooserProvider().chooseFileNames(false, masterProject.getFileName(), owner)
			: SessionFactory.getInstance().getLocalSession().chooseFileNames(false, masterProject.getFileName());
		if (fileNames == null || fileNames.isEmpty() || manager.getCurrentFrame() != origin || origin.getProject() != masterProject)
			return;
		JCheckBox readOnly = new JCheckBox(Messages.getString("Field.subprojectReadOnly"));
		if (PopupDialogSupport.showConfirmDialog(visibleOwner ? owner : manager.getFrame(), readOnly, Messages.getString("Text.insertProject"),
				JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, JOptionPane.CANCEL_OPTION) != JOptionPane.OK_OPTION
				|| manager.getCurrentFrame() != origin || origin.getProject() != masterProject)
			return;
		com.microproject.session.LocalSession session = SessionFactory.getInstance().getLocalSession();
		for (String fileName : fileNames) {
			if (FilePathUtils.sameFileIdentity(masterProject.getFileName(), fileName)
					|| masterProject.getSubprojectHandler().hasSubprojectReference(fileName)) {
				Alert.error(Messages.getString("GraphicManager.SelectedProjectAlreadySubproject"));
				continue;
			}
			DocumentFrame selected = manager.findFrameForProjectFile(fileName);
			if (selected != null && GraphicManager.refuseExternalAttachment(selected.getProject())) continue;
			long id = session.registerProjectFile(fileName);
			if (id <= 0L) {
				Alert.error(Messages.getString("Error.projectDoesNotExist"));
				continue;
			}
			insert(masterProject, id, true, readOnly.isSelected(), fileName);
		}
	}

	void insert(final Project project, final long subprojectUniqueId, final boolean undo,
			boolean readOnly, String linkedFileName) {
		if (GraphicManager.refuseExternalAttachment(project)) return;
		Project openedAlready = ProjectFactory.getInstance().findFromId(subprojectUniqueId);
		if (openedAlready != null && (linkedFileName == null || linkedFileName.isBlank()
				|| openedAlready.getOpenedFileIdentity() != null
					&& openedAlready.getOpenedFileIdentity().equals(OpenProjectFileIdentity.capture(linkedFileName)))
				&& GraphicManager.refuseExternalAttachment(openedAlready)) return;
		manager.addHistory("insertSubproject", new Object[]{project.getName(),project.getUniqueId(),subprojectUniqueId});

		if (!project.getSubprojectHandler().canInsertProject(subprojectUniqueId)) {
			Alert.error(Messages.getString("GraphicManager.SelectedProjectAlreadySubproject")); //$NON-NLS-1$
			return;
		}
		if (openedAlready != null && openedAlready.isOpenedAsSubproject()) {
			Alert.error(Messages.getString("GraphicManager.SelectedProjectAlreadyOpenedAsSubproject")); //$NON-NLS-1$
			return;
		}
		SubProj subprojectTask = project.getSubprojectHandler().createSubProj(subprojectUniqueId);
		((Task)subprojectTask).setDirty(true);
		project.connectTask((Task)subprojectTask);
		if (subprojectTask instanceof DefaultSubProj localSubproject) {
			localSubproject.setSubprojectReadOnly(readOnly);
			if (linkedFileName != null && !linkedFileName.isBlank()) {
				localSubproject.setSubprojectFile(linkedFileName);
				localSubproject.setName(new java.io.File(linkedFileName).getName());
			}
		}
		Node subprojectNode = manager.getCurrentFrame().addNodeForImpl(subprojectTask,NodeModel.EVENT);
		ProjectFactory.getInstance().openSubproject(project, subprojectNode, true);

		//Undo
		if (undo){
			UndoController undoContoller=project.getUndoController();
			if (undoContoller.getEditSupport()!=null){
				undoContoller.clear();
			}
		}

	}
}

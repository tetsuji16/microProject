/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import java.awt.Frame;

import com.microproject.document.ObjectEvent;
import com.microproject.ui.dialog.ProjectInformationDialog;
import com.microproject.ui.dialog.ResourceInformationDialog;
import com.microproject.ui.dialog.TaskInformationDialog;
import com.microproject.model.resource.Resource;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeEvent;

/** Owns reusable project, task, and resource information dialog lifecycles. */
final class InformationDialogCoordinator {
	private ProjectInformationDialog projectDialog;
	private TaskInformationDialog taskDialog;
	private ResourceInformationDialog resourceDialog;

	void showProject(Frame owner, DocumentFrame documentFrame, Project project) {
		if (projectDialog == null) {
			projectDialog = ProjectInformationDialog.getInstance(owner, project);
			projectDialog.pack();
			projectDialog.setModal(false);
		} else {
			projectDialog.setObject(project);
		}
		projectDialog.setMoveProjectHandler(documentFrame::moveProject);
		projectDialog.setLocationRelativeTo(documentFrame);
		projectDialog.setVisible(true);
	}

	boolean showTask(Frame owner, DocumentFrame documentFrame, Task task, boolean notes,
			boolean resourcesTab) {
		if (taskDialog == null) {
			TaskInformationDialog dialog = TaskInformationDialog.getInstance(owner, task, notes);
			try {
				dialog.pack();
				dialog.setModal(false);
				taskDialog = dialog;
			} catch (RuntimeException | Error exception) {
				dialog.dispose();
				throw exception;
			}
		} else {
			if (!mayRetarget(taskDialog,documentFrame,task)) return false;
			taskDialog.setObject(task);
			taskDialog.updateAll();
		}
		if (!taskDialog.bindDocumentOwner(documentFrame,task)) return false;
		taskDialog.setLocationRelativeTo(documentFrame);
		if (notes)
			taskDialog.showNotes();
		else if (resourcesTab)
			taskDialog.showResources();
		taskDialog.setVisible(true);
		return taskDialog.isVisible();
	}

    private static boolean mayRetarget(com.microproject.ui.dialog.InformationDialog dialog, DocumentFrame frame,Object target) {
        if (dialog.mayShowFor(frame,target)) return true;
        dialog.toFront();
        com.microproject.util.Alert.warn(com.microproject.i18n.Messages.getString("InformationDialog.PendingTarget"));
        return false;
    }

	void showResource(Frame owner, DocumentFrame documentFrame, Resource resource, boolean notes) {
		if (resourceDialog == null) {
			resourceDialog = ResourceInformationDialog.getInstance(owner, resource);
			resourceDialog.pack();
			resourceDialog.setModal(false);
		} else {
			if (!mayRetarget(resourceDialog,documentFrame,resource)) return;
			resourceDialog.setObject(resource);
			resourceDialog.updateAll();
		}
		if (!resourceDialog.bindDocumentOwner(documentFrame,resource)) return;
		resourceDialog.setLocationRelativeTo(documentFrame);
		if (notes)
			resourceDialog.showNotes();
		resourceDialog.setVisible(true);
	}

	boolean hasTaskDialog() {
		return taskDialog != null;
	}

	boolean hasResourceDialog() {
		return resourceDialog != null;
	}

	void hideTaskDialog() {
		if (taskDialog != null)
			taskDialog.setVisible(false);
	}

	void hideResourceDialog() {
		if (resourceDialog != null)
			resourceDialog.setVisible(false);
	}

	void documentSelected(DocumentSelectedEvent event) {
		if (projectDialog != null)
			projectDialog.documentSelected(event);
		if (taskDialog != null)
			taskDialog.documentSelected(event);
		if (resourceDialog != null)
			resourceDialog.documentSelected(event);
	}

	void selectionChanged(SelectionNodeEvent event) {
		if (taskDialog != null)
			taskDialog.selectionChanged(event);
		if (resourceDialog != null)
			resourceDialog.selectionChanged(event);
	}

	void objectChanged(ObjectEvent event) {
		if (projectDialog != null)
			projectDialog.objectChanged(event);
		if (taskDialog != null)
			taskDialog.objectChanged(event);
		if (resourceDialog != null)
			resourceDialog.objectChanged(event);
	}

	/** Closes information windows before their old locale and document owner are discarded (#3540). */
	boolean prepareForLocaleChange() {
		var open = new java.util.ArrayList<com.microproject.ui.dialog.InformationDialog>(3);
		for (var dialog : java.util.List.of(projectDialog, taskDialog, resourceDialog)) {
			if (dialog != null && dialog.isVisible()) open.add(dialog);
		}
		java.util.Map<com.microproject.ui.dialog.InformationDialog, Integer> choices = new java.util.IdentityHashMap<>();
		for (var dialog : open) {
			if (!dialog.hasPendingLocaleDraft()) continue;
			int choice = com.microproject.util.Alert.allowPopups()
					? com.microproject.util.Alert.confirm(
							com.microproject.i18n.Messages.getString("InformationDialog.LocaleDraft"))
					: com.microproject.util.Alert.YES_OPTION;
			if (choice == com.microproject.util.Alert.CANCEL_OPTION) return false;
			choices.put(dialog, choice);
		}
		for (var dialog : open) {
			Integer choice = choices.get(dialog);
			if (choice != null && !dialog.settleLocaleDraft(choice == com.microproject.util.Alert.YES_OPTION)) return false;
		}
		for (var dialog : open) dialog.dispose();
		projectDialog = null;
		taskDialog = null;
		resourceDialog = null;
		return true;
	}

	/** Releases every information window when its manager is torn down. */
	void disposeAll() {
		if (projectDialog != null) projectDialog.dispose();
		if (taskDialog != null) taskDialog.dispose();
		if (resourceDialog != null) resourceDialog.dispose();
		projectDialog = null;
		taskDialog = null;
		resourceDialog = null;
	}
}

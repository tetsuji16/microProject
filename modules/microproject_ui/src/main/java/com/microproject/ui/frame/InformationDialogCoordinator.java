/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.frame.InformationPane.APPLY;
import static com.microproject.ui.frame.InformationPane.DISCARD;

import java.awt.Frame;
import java.util.List;
import java.util.Objects;
import java.util.function.ToIntFunction;
import java.util.stream.Stream;

import com.microproject.document.ObjectEvent;
import com.microproject.i18n.Messages;
import com.microproject.ui.dialog.InformationDialog;
import com.microproject.ui.dialog.ProjectInformationDialog;
import com.microproject.ui.dialog.ResourceInformationDialog;
import com.microproject.ui.dialog.TaskInformationDialog;
import com.microproject.model.resource.Resource;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.util.Alert;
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

	/**
	 * Closes the dialogs before the screens are built again, because each of them belongs to a screen that is thrown
	 * away (#3540). Two dialogs with input share one history, in which the input of the first cannot be taken back
	 * below that of the second, so the user settles those in the dialogs themselves.
	 *
	 * @param question asks whether to keep the input of a dialog
	 * @return false when the screens have to stay: the user cancelled, a dialog refused its input, or several have some
	 */
	boolean closeBeforeRebuild(ToIntFunction<InformationDialog> question) {
		List<InformationDialog> changed = dialogs().filter(InformationDialog::hasUnconfirmedInput).toList();
		if (changed.size() > 1) {
			changed.forEach(InformationDialog::toFront);
			Alert.warn(Messages.getString("InformationDialog.RebuildSeveralDrafts"), changed.getLast());
			return false;
		}
		for (InformationDialog dialog : changed) {
			int answer = question.applyAsInt(dialog);
			if (answer != APPLY && answer != DISCARD) return false;
			if (answer == DISCARD && !dialog.discardInput())
				Alert.warn(Messages.getString("InformationDialog.RebuildKeptEdits"), dialog);
			if (!dialog.close(answer == APPLY)) return false;
		}
		dispose();
		return true;
	}

	/** Releases the dialogs of a screen that is thrown away. */
	void dispose() {
		List<InformationDialog> released = dialogs().toList();
		projectDialog = null;
		taskDialog = null;
		resourceDialog = null;
		for (InformationDialog dialog : released) {
			dialog.close(false);
			dialog.dispose();
		}
	}

	private Stream<InformationDialog> dialogs() {
		return Stream.of(projectDialog, taskDialog, resourceDialog).filter(Objects::nonNull);
	}
}

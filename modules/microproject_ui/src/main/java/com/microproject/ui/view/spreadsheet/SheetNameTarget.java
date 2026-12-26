/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.view.spreadsheet;

import java.util.Objects;

import com.microproject.configuration.Configuration;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.ui.privacy.PrivacyDisplayMode;

/** A sheet edit stays bound to the original row across changes in selection and sort order. */
public record SheetNameTarget(Project project, SpreadSheet sheet, SpreadSheetModel model, Node node, Object object) {
	public static SheetNameTarget selected(Project project, SpreadSheet sheet, boolean tasks, boolean resources) {
		if (sheet == null || !(sheet.getModel() instanceof SpreadSheetModel model)) return null;
		Node node = sheet.singleSelectedNode();
		if (node == null || node.isVoid()) return null;
		Object object = node.getImpl();
		if (!(object instanceof NormalTask && tasks)
				&& !(object instanceof ResourceImpl && resources)) return null;
		SheetNameTarget next = new SheetNameTarget(project, sheet, model, node, object);
		return next.owned() ? next : null;
	}

	private boolean attached() {
		return !node.isVoid() && node.getImpl() == object && sheet.getModel() == model;
	}

	private static boolean ownsTask(Project project, Node node, NormalTask task) {
		return task.getOwningProject() == project && task.getProject() == project
			&& project.getTaskModel().search(task) == node;
	}

	public static boolean canEditTask(Project project, Node node, NormalTask task) {
		return ownsTask(project, node, task) && !project.isReadOnly() && !task.isReadOnly()
			&& !task.hasHistoricalFlatSchedule() && !node.isInSubproject() && project.getUndoController() != null;
	}

	public boolean same(SheetNameTarget other) {
		return other != null && other.object == object && other.node == node && other.model == model;
	}

	public boolean owned() {
		if (!attached()) return false;
		if (object instanceof NormalTask task)
			return ownsTask(project, node, task);
		return object instanceof ResourceImpl resource && resource.getResourcePool() == project.getResourcePool()
			&& project.getResourceModel().search(resource) == node;
	}

	public String value() {
		return Objects.toString(object instanceof NormalTask task ? PrivacyDisplayMode.taskName(task)
			: PrivacyDisplayMode.resourceName(project, (ResourceImpl) object), "");
	}

	public boolean editable() {
		return attached()
			&& !PrivacyDisplayMode.isMasked(project) && (object instanceof NormalTask task
				? canEditTask(project, node, task) : owned() && !project.isReadOnly() && !node.isInSubproject()
				&& !((ResourceImpl) object).isReadOnly())
			&& model.isCellEditableForNode(node, Configuration.getFieldFromId("Field.name"));
	}

	public boolean write(String original, String draft) {
		if (!editable() || !value().equals(original) || draft.isBlank()) return false;
		try {
			return model.writeEditableValueForNode(node, Configuration.getFieldFromId("Field.name"), draft)
				&& !original.equals(value());
		} catch (RuntimeException rejected) {
			return false;
		}
	}

	public void restoreSelection() {
		int row = sheet.taskNodeToViewRow(node);
		if (row >= 0) sheet.setRowSelectionInterval(row, row);
	}
}

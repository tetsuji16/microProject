/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.format;

import java.util.EnumMap;
import java.util.Map;

import com.microproject.model.task.Project;
import com.microproject.transaction.ProjectMutationState;

/** Document-owned display settings, never part of the scheduling or Undo model. */
public final class ProjectSummaryVisibility implements com.microproject.transaction.ModelMemento.DocumentContent {
	public enum View { GANTT, TASK_SHEET, TASK_USAGE }

	private final Map<View, Boolean> values = new EnumMap<>(View.class);

	public static Map<View, Boolean> snapshot(Project project) {
		return ProjectMutationState.coordinated(() -> {
			var state = project.findTransientDocumentState(ProjectSummaryVisibility.class);
			return state == null ? Map.of() : Map.copyOf(state.values);
		});
	}

	/** Only an explicit edit dirties the document. Read-only views can still toggle locally. */
	public static void edit(Project project, View view, boolean visible) {
		ProjectMutationState.coordinated(() -> {
			if (project.isReadOnly()) return;
			var values = project.getOrCreateTransientDocumentState(
				ProjectSummaryVisibility.class, ProjectSummaryVisibility::new).values;
			if (!java.util.Objects.equals(values.put(view, visible), visible)) project.setDirty(true);
		});
	}

	/** Restore is exclusively for archive load and never authorizes writing the original. */
	public static void restore(Project project, Map<View, Boolean> saved) {
		ProjectMutationState.coordinated(() -> {
			project.removeTransientDocumentState(ProjectSummaryVisibility.class);
			if (!saved.isEmpty()) project.getOrCreateTransientDocumentState(
				ProjectSummaryVisibility.class, ProjectSummaryVisibility::new).values.putAll(saved);
		});
	}
}

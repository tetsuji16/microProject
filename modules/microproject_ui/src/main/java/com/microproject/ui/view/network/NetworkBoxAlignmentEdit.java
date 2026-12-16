/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.network;

import java.util.LinkedHashMap;
import java.util.Map;

import javax.swing.undo.AbstractUndoableEdit;

import com.microproject.model.task.Project;
import com.microproject.view.network.PertManualPositions.Position;

/** A single undoable move for all the boxes that alignment actually changes. */
final class NetworkBoxAlignmentEdit extends AbstractUndoableEdit {
	private static final long serialVersionUID = 1L;
	private final Project project;
	private final Map<Long, Position> previous;
	private final Map<Long, Position> next;

	private final String presentationName;

	NetworkBoxAlignmentEdit(Project project, Map<Long, Position> previous, Map<Long, Position> next) {
		this(project, previous, next, "Align Network Diagram boxes");
	}

	NetworkBoxAlignmentEdit(Project project, Map<Long, Position> previous, Map<Long, Position> next, String presentationName) {
		this.project = project;
		this.presentationName = presentationName;
		// A null remembered position means restore the automatic layout.
		this.previous = new LinkedHashMap<>(previous);
		this.next = Map.copyOf(next);
	}

	@Override public String getPresentationName() { return presentationName; }

	@Override public void undo() {
		super.undo();
		NetworkBoxPlacement.apply(project, previous);
	}

	@Override public void redo() {
		super.redo();
		NetworkBoxPlacement.apply(project, next);
	}
}

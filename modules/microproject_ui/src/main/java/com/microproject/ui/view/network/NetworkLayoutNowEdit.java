/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.network;

import com.microproject.view.network.PertManualPositions;

import java.util.HashMap;
import java.util.Map;

import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;

/** Undo record for returning boxes to the automatic Network Diagram layout. */
public final class NetworkLayoutNowEdit extends AbstractUndoableEdit {
	private static final long serialVersionUID = 1L;
	private final Network network;
	private final Map<Long, PertManualPositions.Position> previousPositions;
	private final String presentationName;

	public NetworkLayoutNowEdit(Network network, Map<Long, PertManualPositions.Position> previousPositions) {
		this(network, previousPositions, "Layout Network Diagram Now");
	}

	/** @param previousPositions the manual positions this edit removes; other boxes are never touched */
	NetworkLayoutNowEdit(Network network, Map<Long, PertManualPositions.Position> previousPositions,
			String presentationName) {
		this.network = network;
		this.previousPositions = new HashMap<>(previousPositions);
		this.presentationName = presentationName;
	}

	@Override
	public String getPresentationName() {
		return presentationName;
	}

	@Override
	public void undo() throws CannotUndoException {
		super.undo();
		NetworkBoxPlacement.apply(network.getProject(), previousPositions);
	}

	@Override
	public void redo() throws CannotRedoException {
		super.redo();
		apply();
	}

	void apply() {
		Map<Long, PertManualPositions.Position> automatic = new HashMap<>();
		// A null position means the automatic layout.
		previousPositions.keySet().forEach(id -> automatic.put(id, null));
		NetworkBoxPlacement.apply(network.getProject(), automatic);
	}
}

/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.microproject.model.task.Project;
import com.microproject.ui.view.views.TaskFormView;

/**
 * Input of the Task Form and the information pane that is not confirmed yet, carried from one screen to the screen
 * that replaces it over the same open documents. It stays in memory: a workspace is also saved with the document,
 * and unconfirmed input must not be.
 */
final class FormDrafts {
	/** @param pane null when the pane was closed or held no draft */
	record Entry(Project project, boolean paneOpen, InformationPane.Draft pane, String formView, TaskFormView.Draft form) { }

	private static final Logger LOGGER = Logger.getLogger(FormDrafts.class.getName());

	private final List<Entry> entries;

	private FormDrafts(List<Entry> entries) {
		this.entries = entries;
	}

	/**
	 * Reads the drafts in the current language; the documents keep them. Input without a draft of its own, in a cell
	 * or a chart drawing, goes into its document first, as with every command that opens a dialog.
	 */
	static FormDrafts take(GraphicManager manager) {
		manager.getOpenDocumentFrames().forEach(DocumentFrame::finishCellAndDrawingInput);
		return new FormDrafts(manager.getOpenDocumentFrames().stream().map(DocumentFrame::captureDrafts)
			.filter(Objects::nonNull).toList());
	}

	void restore(GraphicManager manager) {
		for (Entry entry : entries) {
			DocumentFrame frame = manager.getFrameForProject(entry.project());
			if (frame == null) continue;
			try {
				frame.restoreDrafts(entry);
			} catch (RuntimeException failure) {
				// The screen is complete without this input, and the other documents still have theirs to get back.
				LOGGER.log(Level.WARNING, "Could not show the unconfirmed input of a document again", failure);
			}
		}
	}
}

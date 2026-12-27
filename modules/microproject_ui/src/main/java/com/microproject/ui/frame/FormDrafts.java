/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import java.util.List;
import java.util.Objects;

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

	private final List<Entry> entries;

	private FormDrafts(List<Entry> entries) {
		this.entries = entries;
	}

	/** Reads the drafts in the current language; the documents keep them. */
	static FormDrafts of(GraphicManager manager) {
		return new FormDrafts(manager.getOpenDocumentFrames().stream().map(DocumentFrame::captureDrafts)
			.filter(Objects::nonNull).toList());
	}

	/** Call this after every document has its window: showing another document settles the pane of the one before. */
	void restore(GraphicManager manager) {
		for (Entry entry : entries) {
			DocumentFrame frame = manager.getFrameForProject(entry.project());
			if (frame != null) frame.restoreDrafts(entry);
		}
	}
}

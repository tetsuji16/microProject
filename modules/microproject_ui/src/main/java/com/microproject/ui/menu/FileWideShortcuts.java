/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.menu;

import java.util.Set;

/**
 * Document-window shortcuts that act on the file as a whole rather than on the work area
 * (table, Gantt chart, selected tasks). They stay active while Backstage is open; every other
 * shortcut on the document root pane is suppressed there. GraphicManager registers these
 * actions and OfficeBackstageHost leaves them unblocked, so both read this one list.
 */
public final class FileWideShortcuts {
	/** Action IDs of Ctrl+N, Ctrl+O, Ctrl+S, Ctrl+P and F1. */
	public static final Set<String> ACTION_IDS = Set.of(
		MenuActionConstants.ACTION_NEW_PROJECT,
		MenuActionConstants.ACTION_OPEN_PROJECT,
		MenuActionConstants.ACTION_SAVE_PROJECT,
		MenuActionConstants.ACTION_PRINT,
		MenuActionConstants.ACTION_MICROPROJECT_DOCUMENTATION);

	private FileWideShortcuts() {
	}

	public static boolean isFileWide(Object actionId) {
		return actionId != null && ACTION_IDS.contains(actionId);
	}
}

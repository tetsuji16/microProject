/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.myday;

import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;

import com.microproject.model.task.Project;
import com.microproject.model.workboard.WorkBoardData;

/**
 * One manual today-list change (add, remove or reorder) as a single undo step.
 * Only the daily-management data changes; tasks and their schedule stay as they are.
 */
final class MyDayEdit extends AbstractUndoableEdit {
	private static final long serialVersionUID = 1L;

	private final transient Project project;
	private final WorkBoardData before;
	private final WorkBoardData after;
	private transient Runnable afterRestore;

	MyDayEdit(Project project, WorkBoardData before, WorkBoardData after, Runnable afterRestore) {
		this.project = project;
		this.before = before;
		this.after = after;
		this.afterRestore = afterRestore;
	}

	@Override public void undo() throws CannotUndoException {
		super.undo();
		project.setWorkBoardData(before);
		if (afterRestore != null) afterRestore.run();
	}

	@Override public void redo() throws CannotRedoException {
		super.redo();
		project.setWorkBoardData(after);
		if (afterRestore != null) afterRestore.run();
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.taskboard;

import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;

import com.microproject.model.task.Project;
import com.microproject.model.workboard.WorkBoardData;

/**
 * One task-board change (column add, rename or card move) as a single undo step.
 * Only the daily-management data changes; tasks and their schedule stay as they are.
 */
final class TaskBoardEdit extends AbstractUndoableEdit {
	private static final long serialVersionUID = 1L;

	private final transient Project project;
	private final WorkBoardData before;
	private final WorkBoardData after;
	private transient Runnable afterRestore;

	TaskBoardEdit(Project project, WorkBoardData before, WorkBoardData after, Runnable afterRestore) {
		this.project = project;
		this.before = before;
		this.after = after;
		this.afterRestore = afterRestore;
	}

	@Override public void undo() throws CannotUndoException {
		super.undo();
		project.setWorkBoardData(com.microproject.model.workboard.TaskHistory.preserveHistory(before, project.getWorkBoardData()));
		if (afterRestore != null) afterRestore.run();
	}

	@Override public void redo() throws CannotRedoException {
		super.redo();
		project.setWorkBoardData(com.microproject.model.workboard.TaskHistory.preserveHistory(after, project.getWorkBoardData()));
		if (afterRestore != null) afterRestore.run();
	}
}

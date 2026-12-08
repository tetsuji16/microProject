/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.dialog;

import java.util.List;

import javax.swing.undo.AbstractUndoableEdit;

import com.microproject.i18n.Messages;
import com.microproject.model.format.SheetTextFormat;
import com.microproject.model.format.SheetTextStyleCategory;
import com.microproject.model.format.SheetTextStyles;
import com.microproject.model.task.Project;

/** Headless model behind {@link SheetTextStylesDialog}: category edits, commit and Undo. */
final class SheetTextStylesDialogModel {
	static List<SheetTextStyleCategory> taskCategories() {
		return List.of(SheetTextStyleCategory.ALL, SheetTextStyleCategory.NONCRITICAL_TASKS,
			SheetTextStyleCategory.CRITICAL_TASKS, SheetTextStyleCategory.MILESTONE_TASKS,
			SheetTextStyleCategory.SUMMARY_TASKS, SheetTextStyleCategory.MARKED_TASKS,
			SheetTextStyleCategory.ROW_AND_COLUMN_TITLES);
	}

	static List<SheetTextStyleCategory> resourceCategories() {
		return List.of(SheetTextStyleCategory.ALL_RESOURCES, SheetTextStyleCategory.OVERALLOCATED_RESOURCES,
			SheetTextStyleCategory.ROW_AND_COLUMN_TITLES);
	}

	private final Project project;
	private final List<SheetTextStyleCategory> categories;
	private final Runnable barLabelChooser;
	private final Runnable stylesChanged;
	private final SheetTextStyles original;
	private final SheetTextStyles edited;
	private SheetTextStyleCategory current;

	SheetTextStylesDialogModel(Project project, List<SheetTextStyleCategory> categories, Runnable barLabelChooser) {
		this(project, categories, barLabelChooser, () -> { });
	}

	SheetTextStylesDialogModel(Project project, List<SheetTextStyleCategory> categories, Runnable barLabelChooser,
			Runnable stylesChanged) {
		if (project == null || categories == null || categories.isEmpty())
			throw new IllegalArgumentException("a project and at least one category are required");
		this.project = project;
		this.categories = List.copyOf(categories);
		this.barLabelChooser = barLabelChooser;
		this.stylesChanged = java.util.Objects.requireNonNull(stylesChanged);
		this.original = SheetTextStyles.copyOf(project.getSheetTextStyles());
		this.edited = original.copy();
	}

	List<SheetTextStyleCategory> categories() {
		return categories;
	}

	SheetTextStyleCategory current() {
		return current;
	}

	SheetTextFormat currentFormat() {
		return edited.get(current);
	}

	SheetTextFormat formatFor(SheetTextStyleCategory category) {
		return edited.get(category);
	}

	boolean isReadOnly() {
		return project.isReadOnly();
	}

	/** True when the dialog holds an edit that has not been committed. */
	boolean hasChanges() {
		return !edited.equals(original);
	}

	Runnable barLabelChooser() {
		return barLabelChooser;
	}

	/** Stores the format being edited and moves to another category. */
	void selectCategory(SheetTextStyleCategory category, SheetTextFormat editedCurrent) {
		if (category == null || !categories.contains(category))
			return;
		if (current != null)
			storeCurrent(editedCurrent);
		current = category;
	}

	void storeCurrent(SheetTextFormat format) {
		if (current == null || format == null)
			return;
		if (format.isEmpty())
			edited.clear(current);
		else
			edited.set(current, format);
	}

	/** Returns true when a change was committed as exactly one Undo step. */
	boolean commit() {
		if (project.isReadOnly() || edited.equals(original))
			return false;
		Project.DirtyState dirty = project.captureDirtyState();
		project.setSheetTextStyles(edited);
		project.getUndoController().getEditSupport().postEdit(
			new SheetTextStylesEdit(project, original, edited.copy(), dirty, stylesChanged));
		stylesChanged.run();
		return true;
	}

	private static final class SheetTextStylesEdit extends AbstractUndoableEdit {
		private static final long serialVersionUID = 1L;
		private final Project project;
		private final SheetTextStyles before;
		private final SheetTextStyles after;
		private final Project.DirtyState dirty;
		private final Runnable stylesChanged;

		SheetTextStylesEdit(Project project, SheetTextStyles before, SheetTextStyles after, Project.DirtyState dirty, Runnable stylesChanged) {
			this.project = project;
			this.before = before;
			this.after = after;
			this.dirty = dirty;
			this.stylesChanged = stylesChanged;
		}

		@Override
		public void undo() {
			super.undo();
			project.setSheetTextStyles(before);
			project.restoreDirtyState(dirty);
			stylesChanged.run();
		}

		@Override
		public void redo() {
			super.redo();
			project.setSheetTextStyles(after);
			project.restoreDirtyState(dirty);
			stylesChanged.run();
		}

		@Override
		public String getPresentationName() {
			return Messages.getString("SheetTextStyles.Undo");
		}
	}
}

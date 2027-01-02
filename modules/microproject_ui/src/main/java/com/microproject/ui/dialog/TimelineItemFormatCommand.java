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

import java.awt.Font;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;

import javax.swing.undo.AbstractUndoableEdit;

import com.microproject.i18n.Messages;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.view.TimelineVisibilityCommand;
import com.microproject.undo.EditSupport;

/** Changes the format of items on the Timeline as one history step; the tasks themselves are never written. */
final class TimelineItemFormatCommand {
	private TimelineItemFormatCommand() {
	}

	private record Change(Task task, TimelineItemFormat before, TimelineItemFormat after) { }

	/**
	 * Formats all targets or, when one of them is no longer a writable item on this document's Timeline, none.
	 * Returns false, without a history step, when nothing would look different.
	 */
	static boolean apply(Project project, TimelineItemFormats formats, Collection<Task> targets, Font base,
			UnaryOperator<TimelineItemFormat> change) {
		if (project == null || project.isReadOnly() || project.getUndoController() == null || targets.isEmpty()) return false;
		boolean applied = project.runModelMutation(markApplied -> {
			Set<Task> requested = Collections.newSetFromMap(new IdentityHashMap<>());
			requested.addAll(targets);
			List<Task> items = TimelineVisibilityCommand.editableTargets(project, requested);
			if (items.size() != requested.size() || !items.stream().allMatch(Task::isDisplayOnTimeline)) return false;
			List<Change> changes = items.stream()
				.map(task -> new Change(task, formats.of(task), Objects.requireNonNull(change.apply(formats.of(task)))))
				.filter(item -> !item.before().over(item.task(), base).equals(item.after().over(item.task(), base)))
				.toList();
			if (changes.isEmpty()) return false;
			FormatEdit edit = new FormatEdit(project, formats, changes);
			markApplied.run();
			edit.write(false);
			project.getUndoController().getEditSupport().postEdit(edit);
			return true;
		});
		if (applied) formats.refreshView();
		return applied;
	}

	/** Checks the whole set before the history cursor moves; never replays a part of it. */
	private static final class FormatEdit extends AbstractUndoableEdit implements EditSupport.ReplayPreflight {
		private static final long serialVersionUID = 1L;
		private final Project project;
		private final TimelineItemFormats formats;
		private final List<Change> changes;

		FormatEdit(Project project, TimelineItemFormats formats, List<Change> changes) {
			this.project = project;
			this.formats = formats;
			this.changes = changes;
		}

		@Override public boolean permitsReplay(boolean undo) {
			return TimelineVisibilityCommand.editableTargets(project, changes.stream().map(Change::task).toList()).size() == changes.size()
				&& changes.stream().allMatch(item -> formats.of(item.task()).equals(undo ? item.after() : item.before()));
		}

		@Override public void undo() { super.undo(); write(true); formats.refreshView(); }
		@Override public void redo() { super.redo(); write(false); formats.refreshView(); }
		/** The Font group names its step this way for the tasks of a table too. */
		@Override public String getPresentationName() { return Messages.getString("FormatPainter.Undo"); }

		private void write(boolean before) {
			for (Change item : changes) formats.set(item.task(), before ? item.before() : item.after());
			project.setGroupDirty(true);
		}
	}
}

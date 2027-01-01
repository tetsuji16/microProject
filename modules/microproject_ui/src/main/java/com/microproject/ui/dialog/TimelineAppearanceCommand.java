/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.undo.EditSupport;
import com.microproject.ui.view.TimelineVisibilityCommand;
import java.util.*;
import java.util.function.UnaryOperator;
import javax.swing.undo.AbstractUndoableEdit;

/** A Timeline object's format edit owns neither Task fields nor any other view. */
final class TimelineAppearanceCommand {
	private TimelineAppearanceCommand() { }
	private record Change(Task task, TimelineTaskStyle before, TimelineTaskStyle after) { }

	static boolean apply(Project owner, TimelineViewSettings settings, Collection<Task> selected,
			UnaryOperator<TimelineTaskStyle> transform, Runnable refresh) {
		if (owner == null || owner.isReadOnly() || selected.isEmpty() || owner.getUndoController() == null) return false;
		boolean changed = owner.runModelMutation(mark -> {
			Set<Task> requested = Collections.newSetFromMap(new IdentityHashMap<>());
			requested.addAll(selected);
			var editable = TimelineVisibilityCommand.editableTargets(owner,requested);
			if (editable.size() != requested.size() || editable.stream().anyMatch(task -> !task.isDisplayOnTimeline())
				|| editable.stream().map(Task::getUniqueId).distinct().count() != editable.size()) return false;
			var changes = new ArrayList<Change>();
			for (Task task : editable) {
				TimelineTaskStyle effective = settings.taskStyle(task);
				TimelineTaskStyle after = Objects.requireNonNull(transform.apply(effective));
				if (!effective.equals(after)) changes.add(new Change(task, settings.taskStyleOverride(task.getUniqueId()), after));
			}
			if (changes.isEmpty()) return false;
			var edit = new AppearanceEdit(owner, settings, List.copyOf(changes));
			mark.run();
			edit.write(false);
			owner.getUndoController().getEditSupport().postEdit(edit);
			return true;
		});
		if (changed) { settings.refreshStyles(); refresh.run(); }
		return changed;
	}

	private static final class AppearanceEdit extends AbstractUndoableEdit implements EditSupport.ReplayPreflight {
		private static final long serialVersionUID = 1L;
		private final Project owner;
		private final TimelineViewSettings settings;
		private final List<Change> changes;
		AppearanceEdit(Project owner, TimelineViewSettings settings, List<Change> changes) {
			this.owner=owner; this.settings=settings; this.changes=changes;
		}
		@Override public boolean permitsReplay(boolean undo) {
			return TimelineVisibilityCommand.editableTargets(owner, changes.stream().map(Change::task).toList()).size() == changes.size()
				&& changes.stream().allMatch(c -> Objects.equals(settings.taskStyleOverride(c.task.getUniqueId()),undo ? c.after : c.before));
		}
		@Override public void undo() { super.undo(); write(true); settings.refreshStyles(); }
		@Override public void redo() { super.redo(); write(false); settings.refreshStyles(); }
		private void write(boolean before) {
			changes.forEach(c -> settings.setTaskStyle(c.task.getUniqueId(),before ? c.before : c.after));
			owner.setGroupDirty(true);
		}
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view;

import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import com.microproject.model.task.Project;
import javax.swing.undo.AbstractUndoableEdit;
import com.microproject.undo.EditSupport;
import com.microproject.model.task.Task;

/** One document-owned visibility edit, shared by the Timeline chooser and ribbon. */
public final class TimelineVisibilityCommand {
	private TimelineVisibilityCommand() { }

	public static boolean apply(Project project, Collection<Task> targets, boolean visible, Runnable refresh) {
		if (project == null || project.isReadOnly() || project.getUndoController() == null || targets.isEmpty())
			return false;

		boolean applied = project.runModelMutation(markApplied -> {
			List<Task> changing = editableTargets(project, targets).stream()
				.filter(task -> task.isDisplayOnTimeline() != visible).toList();
			if (changing.isEmpty()) return false;
			var change = new VisibilityEdit(project, changing, visible, refresh);
			markApplied.run();
			changing.forEach(task -> task.setDisplayOnTimeline(visible));
			project.getUndoController().getEditSupport().postEdit(change);
			return true;
		});
		if (applied) refresh.run();
		return applied;
	}
	/** An identity match against current members, not an old row index or a matching foreign UID. */
	public static List<Task> editableTargets(Project project, Collection<Task> targets) {
		if (project == null || project.isReadOnly() || targets.isEmpty()) return List.of();
		Set<Task> requested = Collections.newSetFromMap(new IdentityHashMap<>());
		requested.addAll(targets);
		return project.getTasks().stream()
			.filter(task -> requested.remove(task) && task.getOwningProject() == project && !task.isReadOnly())
			.toList();
	}
	/** Validate the whole original set before the history cursor moves; never replay partially. */
	private static final class VisibilityEdit extends AbstractUndoableEdit implements EditSupport.ReplayPreflight {
		private static final long serialVersionUID = 1L;
		private final Project project;
		private final List<Task> tasks;
		private final boolean visible;
		private final Runnable refresh;

		VisibilityEdit(Project project, List<Task> tasks, boolean visible, Runnable refresh) {
			this.project = project;
			this.tasks = tasks;
			this.visible = visible;
			this.refresh = refresh;
		}

		@Override public boolean permitsReplay(boolean undo) {
			return editableTargets(project, tasks).size() == tasks.size()
				&& tasks.stream().allMatch(task -> task.isDisplayOnTimeline() == (undo ? visible : !visible));
		}

		@Override public void undo() { super.undo(); apply(!visible); }
		@Override public void redo() { super.redo(); apply(visible); }
		private void apply(boolean value) {
			tasks.forEach(task -> task.setDisplayOnTimeline(value));
			refresh.run();
		}
	}

}

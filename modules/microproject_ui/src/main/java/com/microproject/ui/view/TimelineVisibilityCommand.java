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

	/** View-owned style, separate from the task-owned, MPO-persisted visibility. */
	public interface Callouts {
		boolean isCallout(Long taskId);
		void setCallout(Long taskId, boolean value);
	}

	public static boolean apply(Project project, Collection<Task> targets, boolean visible, Runnable refresh) {
		return apply(project, targets, visible, null, refresh);
	}

	public static boolean applyCallout(Project project, Collection<Task> targets, boolean callout, Callouts style, Runnable refresh) {
		return apply(project, targets, callout, java.util.Objects.requireNonNull(style), refresh);
	}

	private static boolean apply(Project project, Collection<Task> targets, boolean value, Callouts style, Runnable refresh) {
		if (project == null || project.isReadOnly() || project.getUndoController() == null || targets.isEmpty()) return false;
		boolean applied = project.runModelMutation(markApplied -> {
			var changes = editableTargets(project, targets).stream().map(task -> {
				boolean visible = task.isDisplayOnTimeline();
				boolean showAfter = style == null ? value : value || visible;
				boolean beforeStyle = style != null && style.isCallout(task.getUniqueId());
				return new Item(task, visible, showAfter, beforeStyle, style == null ? beforeStyle : value);
			}).filter(item -> item.changesVisibility() || item.changesStyle()).toList();
			if (changes.isEmpty()) return false;
			var edit = new AppearanceEdit(project, changes, style, refresh);
			markApplied.run();
			edit.write(false);
			project.getUndoController().getEditSupport().postEdit(edit);
			return true;
		});
		if (applied) refresh.run();
		return applied;
	}

	private record Item(Task task, boolean visibleBefore, boolean visibleAfter, boolean styleBefore, boolean styleAfter) {
		boolean changesVisibility() { return visibleBefore != visibleAfter; }
		boolean changesStyle() { return styleBefore != styleAfter; }
		boolean matches(Callouts style, boolean after) {
			return (!changesVisibility() || task.isDisplayOnTimeline() == (after ? visibleAfter : visibleBefore))
				&& (!changesStyle() || style.isCallout(task.getUniqueId()) == (after ? styleAfter : styleBefore));
		}
		void write(Callouts style, boolean before) {
			if (changesVisibility()) task.setDisplayOnTimeline(before ? visibleBefore : visibleAfter);
			if (changesStyle()) style.setCallout(task.getUniqueId(), before ? styleBefore : styleAfter);
		}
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
	private static final class AppearanceEdit extends AbstractUndoableEdit implements EditSupport.ReplayPreflight {
		private static final long serialVersionUID = 1L;
		private final Project project;
		private final List<Item> changes;
		private final Callouts style;
		private final Runnable refresh;

		AppearanceEdit(Project project, List<Item> changes, Callouts style, Runnable refresh) {
			this.project = project;
			this.changes = changes;
			this.style = style;
			this.refresh = refresh;
		}

		@Override public boolean permitsReplay(boolean undo) {
			return editableTargets(project, changes.stream().map(Item::task).toList()).size() == changes.size()
				&& changes.stream().allMatch(item -> item.matches(style, undo));
		}
		@Override public void undo() { super.undo(); write(true); refresh.run(); }
		@Override public void redo() { super.redo(); write(false); refresh.run(); }
		private void write(boolean before) { changes.forEach(item -> item.write(style, before)); }
	}
}

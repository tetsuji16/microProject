/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import com.microproject.model.task.Project;
import com.microproject.undo.EditSupport;
import java.util.Objects;
import javax.swing.undo.AbstractUndoableEdit;

/** Changes only the addressed Timeline bar's date-axis rule (including explicit automatic). */
final class TimelineRangeCommand {
	private TimelineRangeCommand() { }
	static boolean change(Project project, TimelineViewSettings settings, int bar, TimelineViewSettings.BarRange range) {
		if (project == null || project.isReadOnly() || project.getUndoController() == null || !settings.containsBar(bar)) return false;
		boolean changed = project.runModelMutation(mark -> {
			var before = settings.barRangeOverride(bar);
			if (Objects.equals(before,range)) return false;
			var edit = new RangeEdit(project,settings,bar,before,range);
			mark.run(); edit.write(false);
			project.getUndoController().getEditSupport().postEdit(edit);
			return true;
		});
		if (changed) settings.refreshStyles();
		return changed;
	}

	private static final class RangeEdit extends AbstractUndoableEdit implements EditSupport.ReplayPreflight {
		private static final long serialVersionUID = 1L;
		final Project project; final TimelineViewSettings settings; final int bar;
		final TimelineViewSettings.BarRange before, after;
		RangeEdit(Project project,TimelineViewSettings settings,int bar,TimelineViewSettings.BarRange before,TimelineViewSettings.BarRange after) {
			this.project=project;this.settings=settings;this.bar=bar;this.before=before;this.after=after;
		}
		@Override public boolean permitsReplay(boolean undo) {
			return !project.isReadOnly() && settings.containsBar(bar)
				&& Objects.equals(settings.barRangeOverride(bar),undo ? after : before);
		}
		@Override public void undo(){super.undo();write(true);settings.refreshStyles();}
		@Override public void redo(){super.redo();write(false);settings.refreshStyles();}
		void write(boolean undo){settings.setBarRange(bar,undo?before:after);project.setGroupDirty(true);}
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.report;

import com.microproject.model.task.Project;
import com.microproject.ui.dialog.CustomReportProjection;
import com.microproject.i18n.Messages;
import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CannotUndoException;
import javax.swing.undo.CannotRedoException;

/** One style edit of a runtime named table, rather than of its reusable display name. */
final class ReportTableStyleEdit extends AbstractUndoableEdit {
    private static final long serialVersionUID = 1L;
    private final Project owner;
    private final String name;
    private final Project.CustomReportPresetVersion previous;
    private final String updated;
    private final boolean before;
    private final boolean chart;
    private final Runnable refresh;

    ReportTableStyleEdit(Project owner, String name, Project.CustomReportPresetVersion previous,
                         String updated, boolean before, Runnable refresh) {
        this(owner, name, previous, updated, before, false, refresh);
    }
    ReportTableStyleEdit(Project owner, String name, Project.CustomReportPresetVersion previous,
                         String updated, boolean before, boolean chart, Runnable refresh) {
        this.chart = chart;
        this.owner = owner; this.name = name; this.previous = previous;
        this.updated = updated; this.before = before; this.refresh = refresh;
    }

    private Project.CustomReportPresetVersion live() {
        var version = owner.customReportPresetVersion(name);
        return version != null && version.identity() == previous.identity() ? version : null;
    }

    // UndoManager skips obsolete edits as targets but still walks them while undoing/redoing
    // another edit. They must change their superclass state without performing model writes.
    @Override public boolean isSignificant() { return previous.identity().isActive(); }
    @Override public boolean canUndo() { return super.canUndo() && (!isSignificant() || !owner.isReadOnly()); }
    @Override public boolean canRedo() { return super.canRedo() && (!isSignificant() || !owner.isReadOnly()); }

    private String target(Project.CustomReportPresetVersion live, boolean undo) {
        String expected = undo ? updated : previous.encoded();
        if (live.encoded().equals(expected)) return undo ? previous.encoded() : updated;
        // Preserve a later same-table builder edit, changing only the style key.
        return chart ? CustomReportProjection.withChartLegend(live.encoded(), undo ? before : !before)
            : CustomReportProjection.withBandedRows(live.encoded(), undo ? before : !before);
    }

    @Override public void undo() { transition(true); }
    @Override public void redo() { transition(false); }

    private void transition(boolean undo) {
        boolean changed = com.microproject.transaction.ProjectMutationState.coordinated(() -> {
            var live = live();
            if (live != null && owner.isReadOnly()) {
                if (undo) throw new CannotUndoException();
                throw new CannotRedoException();
            }
            if (undo) super.undo(); else super.redo();
            if (live == null) return false;
            String value = target(live, undo);
            if (value == null || value.equals(live.encoded())) return false;
            if (!owner.replaceCustomReportPreset(name, live, value))
                throw new IllegalStateException("Report preset identity changed within coordinated edit");
            return true;
        });
        if (changed) refresh.run();
    }

    @Override public String getPresentationName() { return Messages.getString(chart ? "ReportView.ChartLegend" : "ReportView.BandedRows"); }
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.workboard;

import com.microproject.model.task.Project;

/** A loaded but unrecognized work-board sidecar is not an empty, editable board. */
public final class WorkBoardAvailability {
    private WorkBoardAvailability() {}
    private record Unreadable() {}

    public static boolean canEdit(Project project) {
        return project.findTransientDocumentState(Unreadable.class) == null;
    }

    /** Loading state only. It must not create a dirty flag or a history step. */
    public static void received(Project project, boolean unreadable) {
        if (unreadable) project.getOrCreateTransientDocumentState(Unreadable.class, Unreadable::new);
        else project.removeTransientDocumentState(Unreadable.class);
    }
}

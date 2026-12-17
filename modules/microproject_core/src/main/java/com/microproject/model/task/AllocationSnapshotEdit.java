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
package com.microproject.model.task;

import java.util.ArrayList;
import java.util.List;

import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.Resource;

/**
 * One side of the exact allocation snapshots that bracket a Resource Names edit
 * (issue #2399).  Replacing several assignments resizes the ones that stay, and
 * their connect/remove edits recreate assignments without restoring that.  The
 * "before" edit is posted first, so its Undo runs after those edits have put the
 * old resources back; the "after" edit is posted last, so its Redo runs after
 * they have been reapplied.  Assignments are matched by resource.
 */
final class AllocationSnapshotEdit extends AbstractUndoableEdit {
	private static final long serialVersionUID = 1L;

	private record Part(Resource resource, Object detail) { }

	private final NormalTask task;
	private final Object taskDetail;
	private final List<Part> parts;
	private final boolean restoreOnUndo;
	private final Object source;

	private AllocationSnapshotEdit(NormalTask task, boolean restoreOnUndo, Object source) {
		this.task = task;
		this.taskDetail = task.backupDetail();
		this.parts = new ArrayList<>();
		for (Object value : task.getAssignments()) {
			Assignment assignment = (Assignment) value;
			parts.add(new Part(assignment.getResource(), assignment.backupDetail()));
		}
		this.restoreOnUndo = restoreOnUndo;
		this.source = source;
	}

	static AllocationSnapshotEdit before(NormalTask task, Object source) {
		return new AllocationSnapshotEdit(task, true, source);
	}

	static AllocationSnapshotEdit after(NormalTask task, Object source) {
		return new AllocationSnapshotEdit(task, false, source);
	}

	@Override
	public String getPresentationName() {
		return "AllocationSnapshot";
	}

	@Override
	public boolean isSignificant() {
		return false;
	}

	@Override
	public void undo() throws CannotUndoException {
		super.undo();
		if (restoreOnUndo) restore();
	}

	@Override
	public void redo() throws CannotRedoException {
		super.redo();
		if (!restoreOnUndo) restore();
	}

	private void restore() {
		List<Assignment> current = new ArrayList<>();
		for (Object value : task.getAssignments()) current.add((Assignment) value);
		boolean sameResources = current.size() == parts.size();
		for (int i = 0; sameResources && i < current.size(); i++)
			sameResources = current.get(i).getResource() == parts.get(i).resource();
		if (sameResources) {
			// The task detail carries its assignments' details by position.
			task.restoreDetail(source, taskDetail, false);
			return;
		}
		for (Part part : parts) {
			Assignment assignment = task.findAssignment(part.resource());
			if (assignment != null) assignment.restoreDetail(source, part.detail(), false);
		}
	}
}

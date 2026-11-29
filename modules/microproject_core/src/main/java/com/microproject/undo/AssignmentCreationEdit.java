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
package com.microproject.undo;

import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;

import com.microproject.node.Node;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;

/**
 * Undoable edit for a created assignment.
 *
 * <p>An assignment is created either as a node of the assignment hierarchy or as a
 * detached assignment (the default assignment of a resource). Exactly one of
 * {@link #assignment} and {@link #detachedAssignment} is set by the constructor. Redo
 * connects and undo removes the same target through {@link AssignmentService} without
 * posting a nested edit.</p>
 *
 * <p>The field names, field types and {@code serialVersionUID} are part of the persisted
 * undo history, so they must not change.</p>
 */
public class AssignmentCreationEdit extends AbstractUndoableEdit {
	private static final long serialVersionUID = -5932164426012042178L;

	/** Node-backed assignment, or {@code null} when this edit carries a detached assignment. */
	protected Node assignment;

	/** Detached assignment, or {@code null} when this edit carries a node. */
	protected Assignment detachedAssignment;

	/**
	 * @param assignment node created for the assignment
	 */
	public AssignmentCreationEdit(Node assignment) {
		super();
		this.assignment = assignment;
	}

	/**
	 * @param assignment detached assignment that is not contained in a node
	 */
	public AssignmentCreationEdit(Assignment assignment) {
		super();
		this.detachedAssignment = assignment;
	}

	@Override
	public void redo() throws CannotRedoException {
		super.redo();
		if (assignment != null)
			AssignmentService.getInstance().connect(assignment, this, false);
		else
			AssignmentService.getInstance().connect(detachedAssignment, this, false);
	}

	@Override
	public void undo() throws CannotUndoException {
		super.undo();
		if (assignment != null)
			AssignmentService.getInstance().remove(assignment, this, false);
		else
			AssignmentService.getInstance().remove(detachedAssignment, this, false);
	}

	@Override
	public String getPresentationName() {
		return "AssignmentCreation";
	}
}

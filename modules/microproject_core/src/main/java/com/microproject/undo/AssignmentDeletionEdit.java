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
 * Undoable edit for a removed assignment.
 *
 * <p>Exactly one of {@link #node} and {@link #assignment} is set by the constructor.
 * Redo removes the target and undo connects it again through {@link AssignmentService}
 * without posting a nested edit, so the task/resource association returns to the state
 * it had before the deletion.</p>
 *
 * <p>The field names, field types and {@code serialVersionUID} are part of the persisted
 * undo history, so they must not change.</p>
 */
public class AssignmentDeletionEdit extends AbstractUndoableEdit {
	private static final long serialVersionUID = -6646192353757631202L;

	/** Node removed with the assignment, or {@code null} when a detached assignment was removed. */
	protected Node node;

	/** Detached assignment that is not contained in a node, or {@code null} for a node removal. */
	protected Assignment assignment;

	/**
	 * @param node node removed with the assignment
	 */
	public AssignmentDeletionEdit(Node node) {
		super();
		this.node = node;
	}

	/**
	 * @param assignment detached assignment that is not contained in a node
	 */
	public AssignmentDeletionEdit(Assignment assignment) {
		super();
		this.assignment = assignment;
	}

	@Override
	public void redo() throws CannotRedoException {
		super.redo();
		if (node != null)
			AssignmentService.getInstance().remove(node, this, false);
		else
			AssignmentService.getInstance().remove(assignment, this, false);
	}

	@Override
	public void undo() throws CannotUndoException {
		super.undo();
		if (node != null)
			AssignmentService.getInstance().connect(node, this, false);
		else
			AssignmentService.getInstance().connect(assignment, this, false);
	}

	@Override
	public String getPresentationName() {
		return "AssignmentDeletion";
	}
}

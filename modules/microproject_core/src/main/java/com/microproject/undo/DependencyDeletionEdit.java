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

import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;

/**
 * Undoable edit for a removed dependency.
 *
 * <p>Redo removes the link between predecessor and successor and undo connects it again
 * through {@link DependencyService}. The edit keeps the source that posted it so the
 * service can attribute the change to the originating command.</p>
 *
 * <p>The field names, field types and {@code serialVersionUID} are part of the persisted
 * undo history, so they must not change.</p>
 */
public class DependencyDeletionEdit extends AbstractUndoableEdit {
	private static final long serialVersionUID = -3820463194994110823L;

	/** Dependency removed by this edit. */
	protected Dependency dependency;

	/** Command or model that posted the edit. */
	protected Object source;

	/**
	 * @param dependency dependency that was removed
	 * @param source command or model that posted the edit
	 */
	public DependencyDeletionEdit(Dependency dependency, Object source) {
		super();
		this.dependency = dependency;
		this.source = source;
	}

	@Override
	public void redo() throws CannotRedoException {
		super.redo();
		DependencyService.getInstance().remove(dependency, this, false);
	}

	@Override
	public void undo() throws CannotUndoException {
		super.undo();
		DependencyService.getInstance().connect(dependency, this);
	}

	@Override
	public String getPresentationName() {
		return "DependencyDeletion";
	}
}

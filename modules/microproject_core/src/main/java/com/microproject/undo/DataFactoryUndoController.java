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

import javax.swing.undo.UndoableEdit;

import com.microproject.node.model.NodeModelDataFactory;
import com.microproject.model.task.Project;

/**
 * Undo controller for a node model data factory.
 *
 * <p>Every posted edit marks the owning node group dirty. When the data factory is a
 * {@link Project}, undo and redo run inside {@link Project#runModelMutation} so the
 * project revision and its mutation listeners see one atomic change. A controller without
 * a project (or attached to another data factory) delegates straight to the plain
 * history.</p>
 *
 * <p>The field name and type and the {@code serialVersionUID} are part of the persisted
 * undo history, so they must not change.</p>
 */
public class DataFactoryUndoController extends UndoController {
	private static final long serialVersionUID = -4473725178043391054L;

	/** Model that owns the edited nodes. */
	protected NodeModelDataFactory dataFactory;

	public DataFactoryUndoController() {
		super();
	}

	/**
	 * @param dataFactory model that owns the edited nodes
	 */
	public DataFactoryUndoController(NodeModelDataFactory dataFactory) {
		super();
		this.dataFactory = dataFactory;
	}

	@Override
	public void editPosted(UndoableEdit edit) {
		super.editPosted(edit);
		dataFactory.setGroupDirty(true);
	}

	@Override
	public void undo() {
		mutateProjectHistory(true);
	}

	@Override
	public void redo() {
		mutateProjectHistory(false);
	}

	/**
	 * Applies one history step, publishing it as a project mutation when the data factory
	 * is a project. The step is skipped when the requested direction has no edit, and the
	 * project is not marked as mutated in that case.
	 */
	private void mutateProjectHistory(boolean undo) {
		if (!(dataFactory instanceof Project project)) {
			if (undo) super.undo();
			else super.redo();
			return;
		}
		project.runModelMutation(markApplied -> {
			synchronized (this) {
				if (!(undo ? canUndo() : canRedo())) return false;
				UndoableEdit next = undo ? editToBeUndone() : editToBeRedone();
				// Check the same step that Swing will apply, before recording a model change.
				if (!EditSupport.permitsReplay(next, undo)) return false;
				markApplied.run();
				if (undo) super.undo();
				else super.redo();
				return true;
			}
		});
	}

	public NodeModelDataFactory getDataFactory() {
		return dataFactory;
	}

	public void setDataFactory(NodeModelDataFactory dataFactory) {
		this.dataFactory = dataFactory;
	}

	@Override
	public String getPresentationName() {
		return "NodePaste";
	}
}

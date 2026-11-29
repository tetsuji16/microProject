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
import com.microproject.node.model.NodeModel;

/**
 * Undoable edit that swaps the implementation behind a node.
 *
 * <p>{@link #impl} always holds the implementation to install next. Applying the edit
 * installs it through {@link NodeModel#replaceImpl} and stores the implementation that was
 * replaced, so redo and undo are the same swap in opposite directions.</p>
 *
 * <p>The field names, field types and {@code serialVersionUID} are part of the persisted
 * undo history, so they must not change.</p>
 */
public class NodeImplChangeEdit extends AbstractUndoableEdit {
	private static final long serialVersionUID = 3125821448424406183L;

	/** Model that publishes the replacement. */
	protected NodeModel model;

	/** Node whose implementation changes. */
	protected Node node;

	/** Implementation to install on the next application of this edit. */
	protected Object impl;

	/** Command or model that posted the edit. */
	protected Object source;

	/**
	 * @param model model that publishes the replacement
	 * @param node node whose implementation changes
	 * @param impl implementation to install on redo
	 * @param source command or model that posted the edit
	 */
	public NodeImplChangeEdit(NodeModel model, Node node, Object impl, Object source) {
		super();
		this.model = model;
		this.node = node;
		this.impl = impl;
		this.source = source;
	}

	@Override
	public void redo() throws CannotRedoException {
		super.redo();
		changeImpl();
	}

	@Override
	public void undo() throws CannotUndoException {
		super.undo();
		changeImpl();
	}

	/** Installs {@link #impl} and keeps the replaced implementation for the inverse step. */
	private void changeImpl() {
		Object replaced = node.getImpl();
		model.replaceImpl(node, impl, source, NodeModel.EVENT);
		impl = replaced;
	}

	@Override
	public String getPresentationName() {
		return "NodeImplChange";
	}
}

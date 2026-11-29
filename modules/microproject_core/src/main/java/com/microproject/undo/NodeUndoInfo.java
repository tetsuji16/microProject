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

import com.microproject.node.Node;

/**
 * Small mutable carrier that pairs a node with the undo direction.
 *
 * <p>Listeners receive one instance and read either the node or the direction, depending
 * on how the event was raised. The fields stay mutable because the same instance is
 * reused while an event is being dispatched, so this class is a state holder and not a
 * value type.</p>
 */
public class NodeUndoInfo {
	/** Node the event is about, or {@code null} when only the direction matters. */
	protected Node node;

	/** {@code true} for undo, {@code false} for redo. */
	protected boolean undo;

	public NodeUndoInfo(Node node) {
		super();
		this.node = node;
	}

	public NodeUndoInfo(boolean undo) {
		super();
		this.undo = undo;
	}

	public NodeUndoInfo(Node node, boolean undo) {
		super();
		this.node = node;
		this.undo = undo;
	}

	public Node getNode() {
		return node;
	}

	public void setNode(Node node) {
		this.node = node;
	}

	public boolean isUndo() {
		return undo;
	}

	public void setUndo(boolean undo) {
		this.undo = undo;
	}
}

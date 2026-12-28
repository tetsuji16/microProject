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
import com.microproject.model.resource.ResourcePool;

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
	private transient volatile boolean ownerRetired;
	private transient boolean inertPoolBoundary;
	private transient boolean formerDirectShareOwner;

	/** A still-open pool with no live original history owner keeps only a value boundary,
	 * not the closed project's model or replayable edits. */
	public static DataFactoryUndoController retiredPoolBoundary(boolean formerDirectShareOwner) {
		var boundary = new DataFactoryUndoController();
		boundary.inertPoolBoundary = true;
		boundary.formerDirectShareOwner = formerDirectShareOwner;
		boundary.ownerRetired = true;
		return boundary;
	}

	public boolean isRetiredPoolBoundary() { return inertPoolBoundary; }
	public boolean hasRetiredDirectShareOwner() { return inertPoolBoundary && formerDirectShareOwner; }

	/** Retire only the exact owner, preserving historical edits but preventing replay. */
	public void retireOwner(Project closed) {
		if (dataFactory == closed) ownerRetired = true;
	}

	public boolean isOwnerRetired() { return ownerRetired; }

	@Override public boolean canUndo() { return !ownerRetired && super.canUndo(); }
	@Override public boolean canRedo() { return !ownerRetired && super.canRedo(); }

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
		if (inertPoolBoundary) {
			getEditSupport().historyRecorded(edit);
			throw new IllegalStateException("Retired pool history cannot record an edit");
		}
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
		if (ownerRetired) return;
		if (!(dataFactory instanceof Project project)) {
			com.microproject.transaction.ProjectMutationState.coordinated(() -> {
				synchronized (this) {
					if (!ResourceFieldHistoryOwnership.permits(undo ? editToBeUndone() : editToBeRedone())) return;
					if (undo) super.undo();
					else super.redo();
				}
			});
			return;
		}
		// A prepared dependency step needs external leases. Select it without I/O, then
		// drop the monitor. The step checks the same cursor again inside its atomic command.
		UndoableEdit step;
		synchronized (this) { step = undo ? editToBeUndone() : editToBeRedone(); }
		if (step instanceof EditSupport.PreparedReplay prepared) {
			prepared.replay(new CellStep(step, undo));
			return;
		}
		project.runModelMutation(markApplied -> {
			synchronized (this) {
				if (!(undo ? canUndo() : canRedo())) return false;
				UndoableEdit next = undo ? editToBeUndone() : editToBeRedone();
				// Check the same step that Swing will apply, before recording a model change.
				if (!EditSupport.permitsReplay(next, undo)) return false;
				markApplied.run();
				try {
					if (undo) super.undo();
					else super.redo();
				} catch (RuntimeException | Error failure) {
					returnToStep(next, undo);
					throw failure;
				}
				// The calculation that follows can still fail and take the step back.
				project.beforeRestore(() -> {
					synchronized (this) { returnToStep(next, undo); }
				});
				return true;
			}
		});
	}

	/**
	 * Moves the history back to a step that failed. Swing moves its position before it applies the step,
	 * so the opposite move is made for the position alone; the project command restores the model after it.
	 */
	private void returnToStep(UndoableEdit step, boolean undo) {
		if ((undo ? editToBeUndone() : editToBeRedone()) == step) return;
		try (EditSupport.RecordingScope _ = getEditSupport().suppressRecording()) {
			if (undo) redoTo(step);
			else undoTo(step);
		} catch (RuntimeException ignored) {
			// The step may refuse to run again; its position is restored all the same.
		}
	}

	/** Only this controller can issue a cursor receipt for its own current prepared step. */
	public final class CellStep {
		private final UndoableEdit expected;
		private final boolean undo;

		private CellStep(UndoableEdit expected, boolean undo) {
			this.expected = expected;
			this.undo = undo;
		}

		public boolean undoing() { return undo; }

		public boolean current(DataFactoryUndoController owner, UndoableEdit step) {
			synchronized (DataFactoryUndoController.this) {
				if (owner != DataFactoryUndoController.this || step != expected
						|| !(undo ? canUndo() : canRedo())
						|| (undo ? editToBeUndone() : editToBeRedone()) != expected) return false;
				// Swing also replays insignificant children adjacent to the cursor. No unrelated
				// write may take place while the graph's success receipt is being moved.
				for (int i = undo ? edits.size()-1 : 0; i >= 0 && i < edits.size(); i += undo ? -1 : 1) {
					UndoableEdit edit = edits.get(i);
					if (edit == expected) return true;
					if (undo ? edit.canUndo() : edit.canRedo()) return false;
				}
				return false;
			}
		}

		public void advance() {
			if (!Thread.holdsLock(DataFactoryUndoController.this) || !current(DataFactoryUndoController.this,expected))
				throw new IllegalStateException("History step changed");
			if (undo) DataFactoryUndoController.super.undo();
			else DataFactoryUndoController.super.redo();
		}
	}

	/** Prepare a receipt under the model coordinator; apply it only after the transfer commits. */
	public Runnable prepareDetachedResourceHistoryRetirement(ResourcePool previous) {
		var receipt = detachedResourceHistory(previous);
		return () -> retireResourceHistory(receipt);
	}

	public NodeModelDataFactory getDataFactory() {
		return dataFactory;
	}

	public void setDataFactory(NodeModelDataFactory dataFactory) {
		if (inertPoolBoundary && dataFactory != null)
			throw new IllegalStateException("Retired pool history cannot acquire a model owner");
		this.dataFactory = dataFactory;
	}

	@Override public synchronized boolean addEdit(UndoableEdit edit) {
		return !inertPoolBoundary && super.addEdit(edit);
	}

	@Override public void store(com.microproject.node.Node node, com.microproject.node.model.NodeModel model) {
		if (!inertPoolBoundary) super.store(node, model);
	}

	@Override
	public String getPresentationName() {
		return "NodePaste";
	}
}

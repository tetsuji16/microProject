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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import java.util.function.BooleanSupplier;
import javax.swing.undo.CompoundEdit;
import javax.swing.undo.UndoableEdit;

/** Core-owned publisher for undo edits, including nested compound batches. */
public final class EditSupport {
	private final CopyOnWriteArrayList<EditListener> listeners = new CopyOnWriteArrayList<>();
	private final ThreadLocal<Activation> active = new ThreadLocal<>();
	private final ThreadLocal<Boolean> recordingSuppressed = new ThreadLocal<>();
	private final ArrayDeque<Group> committed = new ArrayDeque<>();
	private boolean draining;
	private boolean deliveryPending;
	private UndoableEdit deliveringEdit;

	/** A read-only model condition for a standalone history step, checked before the history cursor moves. */
	public interface ReplayPreflight {
		boolean permitsReplay(boolean undo);
		/** Optional localized explanation for an explicit user replay request. */
		default String refusalMessageKey() { return null; }
	}

	/** External leases must be acquired outside the model and history monitors.
	 * Only a standalone step may acknowledge its cursor after the graph succeeds. */
	public interface PreparedReplay extends UndoableEdit, ReplayPreflight {
		void replay(DataFactoryUndoController.CellStep step);
		@Override default boolean permitsReplay(boolean undo) { return false; }
	}

	/** Called before entering a model command; nested, dialog, and replay commands retain their existing history. */
	public boolean mayStartGuardedCommand() {
		return active.get() == null && !Boolean.TRUE.equals(recordingSuppressed.get())
			&& !UndoController.isDialogEditScope();
	}

	static boolean permitsReplay(UndoableEdit edit, boolean undo) {
		return ResourceFieldHistoryOwnership.permits(edit)
			&& (!(edit instanceof ReplayPreflight guard) || guard.permitsReplay(undo));
	}

	/** A history preview owns no mutation: the controller still revalidates under its actual command lock. */
	public static ReplayPreflight userReplayGuard(UndoableEdit edit) {
		if (ResourceFieldHistoryOwnership.has(edit) && !ResourceFieldHistoryOwnership.permits(edit)) {
			return new ReplayPreflight() {
				@Override public boolean permitsReplay(boolean undo) { return EditSupport.permitsReplay(edit, undo); }
				@Override public String refusalMessageKey() { return "Message.resourceHistoryOwnerChanged"; }
			};
		}
		return edit instanceof ReplayPreflight guard && guard.refusalMessageKey() != null ? guard : null;
	}


	/** One command with several edits; it names its tasks when every edit does (#2450). */
	private static class CommandEdit extends CompoundEdit implements UndoEditTargets.Targeted, ResourceFieldHistoryOwnership {
		private static final long serialVersionUID = 1L;
		private transient volatile boolean retiredWhileApplied;
		@Override public void markRetiredWhileApplied() { retiredWhileApplied = true; }
		@Override public boolean retiredWhileApplied() { return retiredWhileApplied; }
		@Override public boolean hasResourceFieldHistory() { return ResourceFieldHistoryOwnership.hasAny(edits); }
		@Override public boolean permitsResourceFieldReplay() { return ResourceFieldHistoryOwnership.permitsAll(edits); }
		@Override public boolean whollyDetachedFrom(com.microproject.model.resource.ResourcePool previous) {
			return ResourceFieldHistoryOwnership.whollyDetached(edits, previous);
		}
		@Override
		public java.util.Collection<?> editTargets() {
			return UndoEditTargets.union(new ArrayList<>(edits));
		}

		@Override
		public void undo() {
			if (!permitsResourceFieldReplay()) throw new javax.swing.undo.CannotUndoException();
			try {
				super.undo();
			} catch (RuntimeException | Error failure) {
				alignChildren(false);
				throw failure;
			}
		}

		@Override
		public void redo() {
			if (!permitsResourceFieldReplay()) throw new javax.swing.undo.CannotRedoException();
			try {
				super.redo();
			} catch (RuntimeException | Error failure) {
				alignChildren(true);
				throw failure;
			}
		}

		/** A step that stopped halfway is taken back as one step, so all its edits have to agree. */
		private void alignChildren(boolean done) {
			List<UndoableEdit> children = new ArrayList<>(edits);
			if (!done) java.util.Collections.reverse(children);
			for (UndoableEdit child : children) {
				if (child.canUndo() == done) continue;
				try {
					if (done) child.redo();
					else child.undo();
				} catch (RuntimeException ignored) {
					// Only the state of the edit matters; the caller restores the model.
				}
			}
		}
	}

	private static final class GuardedCommandEdit extends CommandEdit implements ReplayPreflight {
		private static final long serialVersionUID = 1L;
		private final ReplayPreflight singleGuard;

		private GuardedCommandEdit(List<UndoableEdit> originalChildren) {
			singleGuard = originalChildren.size() == 1 && originalChildren.getFirst() instanceof ReplayPreflight guard
				? guard : null;
		}

		@Override public String refusalMessageKey() {
			return singleGuard == null ? null : singleGuard.refusalMessageKey();
		}

		@Override
		public boolean permitsReplay(boolean undo) {
			// Do not speculate about earlier children or let Swing coalescing erase a prerequisite.
			return singleGuard != null && singleGuard.permitsReplay(undo);
		}
	}

	/** One logical edit, retained independently while its model notifications publish. */
	public static final class Group {
		private final List<UndoableEdit> edits = new ArrayList<>();
		private final List<UndoableEdit> finalEdits = new ArrayList<>();
		private int updates;
		private int publications;
		private boolean reserved;
		private boolean complete;
		private boolean recording = true;
		private boolean compound;
	}

	/** A rollback checkpoint covering both ordinary and terminal group edits. */
	public record Checkpoint(int edits, int finalEdits) { }

	public final class RecordingScope implements AutoCloseable {
		private final Boolean previous = recordingSuppressed.get();
		private RecordingScope() {
			recordingSuppressed.set(Boolean.TRUE);
			Activation current = active.get();
			if (current != null) current.group.recording = false;
		}
		@Override public void close() {
			if (previous == null) recordingSuppressed.remove(); else recordingSuppressed.set(previous);
		}
	}

	/** Replayed events retain the command's suppression through delayed publication. */
	public RecordingScope suppressRecording() { return new RecordingScope(); }

	/** A thread-local binding only; closing it never calls observers. */
	public final class Activation implements AutoCloseable {
		private final Group group;
		private final Activation previous;
		private final boolean publication;
		private final boolean legacy;
		private Activation(Group group, boolean publication, boolean legacy) {
			this.group = group;
			this.publication = publication;
			this.legacy = legacy;
			previous = active.get();
			active.set(this);
		}
		public Group group() { return group; }
		@Override public void close() {
			if (active.get() != this) throw new IllegalStateException("Undo scopes closed out of order");
			if (previous == null) active.remove(); else active.set(previous);
		}
	}

	public synchronized Activation beginCommand() {
		Activation current = active.get();
		Group group = current != null && !current.publication ? current.group : new Group();
		group.compound = true;
		group.publications++;
		return new Activation(group, false, false);
	}

	public Activation activatePublication(Group group) {
		return new Activation(group, true, false);
	}

	/** Called before releasing the model barrier, so queue order is commit order. */
	public synchronized void reserveCommit(Group group) {
		if (group != null && !group.reserved) {
			group.reserved = true;
			committed.addLast(group);
		}
	}

	public synchronized Checkpoint checkpoint(Group group) {
		return new Checkpoint(group.edits.size(), group.finalEdits.size());
	}

	public synchronized void discardSince(Group group, Checkpoint checkpoint) {
		group.edits.subList(checkpoint.edits(), group.edits.size()).clear();
		group.finalEdits.subList(checkpoint.finalEdits(), group.finalEdits.size()).clear();
	}

	public void completePublication(Group group) {
		boolean ready;
		synchronized (this) {
			if (--group.publications < 0) throw new IllegalStateException("Undo publication already completed");
			finish(group);
			ready = group.complete && group.reserved;
		}
		if (ready) drain();
	}

	/**
	 * Ends one publication of a step whose change an enclosing command took back. The step is never announced
	 * and leaves the queue; while another command still writes to it, that command discards its edits.
	 */
	public synchronized void withdraw(Group group) {
		if (--group.publications < 0) throw new IllegalStateException("Undo publication already completed");
		if (group.publications > 0 || group.updates > 0) return;
		group.edits.clear();
		group.finalEdits.clear();
		group.complete = true;
		committed.remove(group);
	}

	/** A pending commit must not allow undo of an older model state. */
	public synchronized boolean hasPendingHistory() { return !committed.isEmpty() || deliveryPending; }

	/** The owning controller acknowledges registration before later UI observers run. */
	public synchronized void historyRecorded(UndoableEdit edit) {
		if (edit == deliveringEdit) deliveryPending = false;
	}

	public synchronized void addEditListener(EditListener listener) {
		listeners.add(listener);
	}

	public synchronized void removeEditListener(EditListener listener) {
		listeners.remove(listener);
	}

	/**
	 * Runs the changes as one history step, or takes them all back. A refused change records nothing, so the
	 * history there was before, including what can be redone, stays.
	 */
	public boolean applyAllOrNothing(BooleanSupplier changes) {
		Activation activation = beginCommand();
		Group group = activation.group();
		Checkpoint start = checkpoint(group);
		boolean applied = false;
		try {
			applied = changes.getAsBoolean();
			return applied;
		} finally {
			try {
				if (!applied) undoSince(group, start);
			} finally {
				activation.close();
				completePublication(group);
			}
		}
	}

	private void undoSince(Group group, Checkpoint start) {
		List<UndoableEdit> posted;
		synchronized (this) {
			posted = new ArrayList<>(group.edits.subList(start.edits(), group.edits.size()));
			posted.addAll(group.finalEdits.subList(start.finalEdits(), group.finalEdits.size()));
		}
		try {
			for (int i = posted.size() - 1; i >= 0; i--) posted.get(i).undo();
		} finally {
			discardSince(group, start);
		}
	}

	/** Undo and redo can use the edit itself as the source of a replayed change. */
	public static boolean isUndoEditSource(Object eventSource) {
		return eventSource instanceof UndoableEdit;
	}

	public void postEdit(UndoableEdit edit) {
		synchronized (this) {
			Activation current = active.get();
			if (Boolean.TRUE.equals(recordingSuppressed.get()) || (current != null && !current.group.recording)) return;
			if (current != null) {
				current.group.edits.add(edit);
				return;
			}
			Group group = new Group();
			group.edits.add(edit);
			reserveCommit(group);
			group.complete = true;
		}
		drain();
	}

	/** Posts state that must replay after all ordinary edits in this command group. */
	public void postFinalEdit(UndoableEdit edit) {
		boolean publishNow = false;
		synchronized (this) {
			Activation current = active.get();
			if (Boolean.TRUE.equals(recordingSuppressed.get()) || (current != null && !current.group.recording)) return;
			if (current != null) {
				current.group.finalEdits.add(edit);
				return;
			}
			Group group = new Group();
			group.finalEdits.add(edit);
			finish(group);
			publishNow = group.reserved;
		}
		if (publishNow) drain();
	}

	public synchronized void beginUpdate() {
		Activation current = active.get();
		if (current == null) current = new Activation(new Group(), false, true);
		current.group.compound = true;
		current.group.updates++;
	}

	public void endUpdate() {
		boolean ready;
		synchronized (this) {
			Activation current = active.get();
			if (current == null || current.group.updates == 0)
				throw new IllegalStateException("No undo update to end");
			current.group.updates--;
			if (current.legacy && current.group.updates == 0) current.close();
			finish(current.group);
			ready = current.group.complete && current.group.reserved;
		}
		if (ready) drain();
	}

	private void finish(Group group) {
		if (group.updates != 0 || group.publications != 0) return;
		if (!group.finalEdits.isEmpty()) {
			group.edits.addAll(group.finalEdits);
			group.finalEdits.clear();
		}
		group.complete = true;
		if (!group.edits.isEmpty()) reserveCommit(group);
	}

	/** Never hold this monitor or a model barrier while calling edit observers. */
	private void drain() {
		synchronized (this) {
			if (draining) return;
			draining = true;
		}
		Throwable failure = null;
		boolean ownsDrain = true;
		boolean notifySettled = false;
		try {
			while (true) {
				Group group;
				synchronized (this) {
					group = committed.peekFirst();
					if (group == null || !group.complete) {
						draining = false;
						ownsDrain = false;
						notifySettled = group == null;
						break;
					}
					committed.removeFirst();
					deliveryPending = !group.edits.isEmpty();
				}
				if (group.edits.isEmpty()) continue;
				UndoableEdit edit;
				// A prepared dependency receipt must be the complete history step. Do not
				// wrap its single success marker in a CompoundEdit that toggles state first.
				if (group.edits.size() == 1 && (!group.compound ||
						group.edits.getFirst() instanceof PreparedReplay))
					edit = group.edits.getFirst();
				else {
					CompoundEdit compound = group.edits.stream().anyMatch(ReplayPreflight.class::isInstance)
						? new GuardedCommandEdit(group.edits) : new CommandEdit();
					for (UndoableEdit child : group.edits) compound.addEdit(child);
					compound.end();
					edit = compound;
				}
				synchronized (this) { deliveringEdit = edit; }
				try { fire(edit); }
				catch (Throwable current) {
					if (failure == null) failure = current; else failure.addSuppressed(current);
				}
				finally {
					synchronized (this) {
						deliveryPending = false;
						deliveringEdit = null;
					}
				}
			}
		} finally {
			if (ownsDrain) synchronized (this) {
				draining = false;
				deliveryPending = false;
				deliveringEdit = null;
			}
		}
		if (notifySettled) {
			try { fireHistorySettled(); }
			catch (Throwable current) {
				if (failure == null) failure = current; else failure.addSuppressed(current);
			}
		}
		if (failure instanceof Error error) throw error;
		if (failure instanceof RuntimeException runtime) throw runtime;
		if (failure != null) throw new IllegalStateException("Undo publication failed", failure);
	}

	private void fire(UndoableEdit edit) {
		EditListener[] snapshot = listeners.toArray(new EditListener[0]);
		Throwable failure = null;
		for (EditListener listener : snapshot) {
			try { listener.editPosted(edit); }
			catch (Throwable current) {
				if (failure == null) failure = current; else failure.addSuppressed(current);
			}
		}
		if (failure instanceof Error error) throw error;
		if (failure instanceof RuntimeException runtime) throw runtime;
		if (failure != null) throw new IllegalStateException("Undo observer failed", failure);
	}

	void fireHistorySettled() {
		EditListener[] snapshot = listeners.toArray(new EditListener[0]);
		Throwable failure = null;
		for (EditListener listener : snapshot) {
			try { listener.historySettled(); }
			catch (Throwable current) {
				if (failure == null) failure = current; else failure.addSuppressed(current);
			}
		}
		if (failure instanceof Error error) throw error;
		if (failure instanceof RuntimeException runtime) throw runtime;
		if (failure != null) throw new IllegalStateException("Undo history observer failed", failure);
	}
}

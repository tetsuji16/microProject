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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;

import javax.swing.undo.UndoManager;
import javax.swing.undo.UndoableEdit;

import com.microproject.node.Node;
import com.microproject.model.resource.ResourcePool;
import com.microproject.node.model.NodeModel;
import com.microproject.util.Environment;

/**
 *
 */
public class UndoController extends UndoManager implements EditListener{
	private static final long serialVersionUID = 7485069230233095720L;

	protected transient EditSupport editSupport;
	// Independent of the replay cursor: significant items omit edits that Swing can still replay.
	private transient long historyStructureVersion;
	/**
	 *
	 */
	public UndoController() {
		editSupport=new EditSupport();
		editSupport.addEditListener(this);
	}
	public void editPosted(UndoableEdit edit){
		addHistoryEdit(edit);
		editSupport.historyRecorded(edit);
	}

	public void clear(){
		discardAllEdits();
		nodeMapping.clear();
	}

	@Override
	public synchronized boolean addEdit(UndoableEdit edit) {
		return addHistoryEdit(edit);
	}

	private synchronized boolean addHistoryEdit(UndoableEdit edit) {
		// It may merge into an existing edit or replace it without changing the visible list.
		historyStructureVersion++;
		return super.addEdit(edit);
	}

	@Override
	public synchronized void discardAllEdits() {
		historyStructureVersion++;
		super.discardAllEdits();
	}

	@Override
	protected synchronized void trimEdits(int first, int last) {
		if (first <= last) historyStructureVersion++;
		super.trimEdits(first, last);
	}

	@Override
	public synchronized void end() {
		historyStructureVersion++;
		super.end();
	}

	/** Read-only receipt captured at the accepted pool ownership boundary. */
	synchronized List<UndoableEdit> detachedResourceHistory(ResourcePool previous) {
		return edits.stream().filter(edit -> ResourceFieldHistoryOwnership.whollyDetached(edit, previous)).toList();
	}

	/** Remove only the exact previously identified stale standalone/whole-resource steps.
	 * Swing's own trim adjusts both Undo and Redo cursors; later edits are not in the receipt. */
	void retireResourceHistory(List<UndoableEdit> receipt) {
		boolean changed = false;
		synchronized (this) {
			for (int i = edits.size() - 1; i >= 0; i--) {
				UndoableEdit edit = edits.get(i);
				if (receipt.stream().anyMatch(candidate -> candidate == edit)) {
					if (edit.canUndo() && edit instanceof ResourceFieldHistoryOwnership owner)
						owner.markRetiredWhileApplied();
					trimEdits(i, i);
					changed = true;
				}
			}
		}
		if (changed) editSupport.fireHistorySettled();
	}

	public EditSupport getEditSupport() {
		return editSupport;
	}

	public void undo() {
		if (canUndo()) {
			boolean previousBatchMode = Environment.isBatchMode();
			Environment.setBatchMode(true);
			try (EditSupport.RecordingScope _ = editSupport.suppressRecording()) {
				super.undo();
			} finally {
				Environment.setBatchMode(previousBatchMode);
			}
		}
	}

	public void redo() {
		if (canRedo()) {
			boolean previousBatchMode = Environment.isBatchMode();
			Environment.setBatchMode(true);
			try (EditSupport.RecordingScope _ = editSupport.suppressRecording()) {
				super.redo();
			} finally {
				Environment.setBatchMode(previousBatchMode);
			}
		}
	}
	/** The step that the next Undo (or Redo) applies, without applying it; null when there is none. */
	public synchronized UndoableEdit nextEdit(boolean undo) {
		return undo ? editToBeUndone() : editToBeRedone();
	}
	public boolean canUndo() {
		return !editSupport.hasPendingHistory() && super.canUndo();
	}
	public boolean canRedo() {
		return !editSupport.hasPendingHistory() && super.canRedo();
	}


	protected Map<NodeModel, Map<Object, Node>> nodeMapping = new HashMap<>();
	public void store(Node node,NodeModel model){
		Map<Object, Node> modelMap = nodeMapping.get(model);
		if (modelMap==null){
			modelMap=new HashMap<>();
			nodeMapping.put(model, modelMap);
		}
		modelMap.put(node.getImpl(), node);
	}
	public Node retrieve(Object impl,NodeModel model){
		Map<Object, Node> modelMap = nodeMapping.get(model);
		if (modelMap==null) return null;
		return modelMap.get(impl);
	}

	/**
	 * Collects every edit posted while a dialog is open so that the dialog can be accepted as one undoable
	 * action (OK) or discarded as a whole (Cancel).
	 */
	public final class Session implements EditListener {
		private final List<UndoableEdit> recorded = new ArrayList<>();
		private boolean open = true;

		private final Object source;
		private Session(Object source) { this.source = source; }

		@Override
		public synchronized void editPosted(UndoableEdit edit) {
			if (open && currentDialogEditSource() == source) recorded.add(edit);
		}

		/** Whether an edit of the session is in effect; one that the user took back with Undo is not. */
		public synchronized boolean hasEdits() {
			return recorded.stream().anyMatch(edit -> edit.canUndo() || ResourceFieldHistoryOwnership.retiredApplied(edit));
		}

        /** Settle a private batch as one history step and enroll that step, not its provisional
         * children, in its owning dialog. A peer edit between prior live input and this batch
         * prevents regrouping across the peer but never splits the accepted option batch. */
        public void commitInto(Session outer) {
            if (outer==this || outer!=null && outer.owner()!=UndoController.this)
                throw new IllegalArgumentException("A nested session must belong to the same history");
            List<UndoableEdit> mine=close();
            if (mine.isEmpty()) return;
            synchronized (UndoController.this) {
                int size=edits.size();
                if (canRedo() || size<mine.size()) return;
                List<UndoableEdit> tail=edits.subList(size-mine.size(),size);
                for (int i=0;i<mine.size();i++) if(tail.get(i)!=mine.get(i)) return;
                UndoableEdit accepted=mine.getFirst();
                if (mine.size()>1) {
                    tail.clear();
                    String name=mine.getLast().getPresentationName();
                    UndoManager compound = new DialogCommandEdit(name);
                    compound.setLimit(-1);
                    for (var edit:mine) compound.addEdit(edit);
                    compound.end();
                    addHistoryEdit(compound);
                    accepted=compound;
                }
                if (outer!=null) outer.enroll(accepted);
            }
        }

        public void commit() { commitInto(null); }

        private UndoController owner() { return UndoController.this; }
        private synchronized void enroll(UndoableEdit accepted) {
            if (open) recorded.add(accepted);
        }

		/**
		 * Undoes the edits of the session and leaves nothing to redo.
		 *
		 * @return false when an edit remains applied (a later edit, retired history, or guarded refusal)
		 */
		public boolean rollback() {
			List<UndoableEdit> mine = close();
			boolean complete = true;
			for (UndoableEdit edit : mine.reversed()) {
				if (ResourceFieldHistoryOwnership.retiredApplied(edit)) {
					complete = false;
					break;
				}
				if (!edit.canUndo()) continue; // the user took it back already
				complete = editToBeUndone() == edit && UndoController.this.canUndo();
				if (!complete) break;
				UndoController.this.undo();
				// A guarded replay may return normally without moving the history cursor.
				complete = !edit.canUndo() && editToBeUndone() != edit;
				if (!complete) break;
			}
			synchronized (UndoController.this) {
				// the undone session edits are no longer redoable
				for (int i = 0; i < edits.size(); i++) {
					UndoableEdit edit = edits.get(i);
					if (!edit.canUndo() && mine.stream().anyMatch(own -> own == edit)) {
						trimEdits(i, edits.size() - 1);
						break;
					}
				}
			}
			return complete;
		}

		private synchronized List<UndoableEdit> close() {
			open = false;
			editSupport.removeEditListener(this);
			var result = new ArrayList<>(recorded);
			recorded.clear(); // A completed session must not retain retired resource edits.
			return result;
		}
	}

	private static final class DialogCommandEdit extends UndoManager implements ResourceFieldHistoryOwnership {
		private static final long serialVersionUID = 1L;
		private final String name;
		private transient volatile boolean retiredWhileApplied;
		@Override public void markRetiredWhileApplied() { retiredWhileApplied = true; }
		@Override public boolean retiredWhileApplied() { return retiredWhileApplied; }
		private DialogCommandEdit(String name) { this.name = name; }
		@Override public String getPresentationName() { return name; }
		@Override public boolean hasResourceFieldHistory() { return ResourceFieldHistoryOwnership.hasAny(edits); }
		@Override public boolean permitsResourceFieldReplay() { return ResourceFieldHistoryOwnership.permitsAll(edits); }
		@Override public boolean whollyDetachedFrom(ResourcePool previous) {
			return ResourceFieldHistoryOwnership.whollyDetached(edits, previous);
		}
		@Override public void undo() {
			if (!permitsResourceFieldReplay()) throw new javax.swing.undo.CannotUndoException();
			super.undo();
		}
		@Override public void redo() {
			if (!permitsResourceFieldReplay()) throw new javax.swing.undo.CannotRedoException();
			super.redo();
		}
	}

	private static final Object LEGACY_DIALOG_SOURCE = new Object();
	private static final ThreadLocal<java.util.ArrayDeque<Object>> DIALOG_EDIT_SOURCES = new ThreadLocal<>();

	private static Object currentDialogEditSource() {
		var sources = DIALOG_EDIT_SOURCES.get();
		return sources == null ? null : sources.peek();
	}
	/** Marks a non-window edit group, e.g. a task form. */
	public static void enterDialogEditScope() { enterDialogEditScope(null); }

	/** Scope an individual mutation, not the lifespan of a modeless UI, to its own edit session. */
	public static void enterDialogEditScope(Object source) {
		var sources = DIALOG_EDIT_SOURCES.get();
		if (sources == null) { sources = new java.util.ArrayDeque<>(); DIALOG_EDIT_SOURCES.set(sources); }
		sources.push(source == null ? LEGACY_DIALOG_SOURCE : source);
	}
	public static void exitDialogEditScope() {
		var sources = DIALOG_EDIT_SOURCES.get();
		if (sources == null) return;
		sources.pop();
		if (sources.isEmpty()) DIALOG_EDIT_SOURCES.remove();
	}
	static boolean isDialogEditScope() { return currentDialogEditSource() != null; }
	public Session beginSession() { return beginSession(null); }
	public Session beginSession(Object source) {
		Session session = new Session(source == null ? LEGACY_DIALOG_SOURCE : source);
		editSupport.addEditListener(session);
		return session;
	}

	public void beginUpdate(){
		if (editSupport!=null) 	editSupport.beginUpdate();
	}
	public void endUpdate(){
		if (editSupport!=null) editSupport.endUpdate();
	}

	public List<String> getEditNames(){
		if (edits==null) return null;
		else{
			int nb=edits.size()>=50?50:edits.size();
			List<String> r=new ArrayList<>(nb);
			for (ListIterator<UndoableEdit> i=edits.listIterator(edits.size()-nb);i.hasNext();){
				UndoableEdit edit=i.next();
				if (edit!=null) r.add(edit.getPresentationName());
			}
			return r;
		}
	}

	/**
	 * Names of the steps {@link #undo()} would undo, the next one first, at most
	 * {@code max}. Insignificant edits are part of the step they belong to and are not listed.
	 */
	public synchronized List<String> getUndoNames(int max) {
		return historyEdits(true, max).stream().map(UndoableEdit::getPresentationName)
			.collect(java.util.stream.Collectors.toCollection(ArrayList::new));
	}

	/** Names of the next redo steps; insignificant edits are not listed. */
	public synchronized List<String> getRedoNames(int max) {
		return historyEdits(false, max).stream().map(UndoableEdit::getPresentationName)
			.collect(java.util.stream.Collectors.toCollection(ArrayList::new));
	}

	/** Ordered significant edit identities backing a displayed history list. */
	private synchronized List<UndoableEdit> historyEdits(boolean undo, int max) {
		List<UndoableEdit> steps = new ArrayList<>();
		for (int offset = 0; offset < edits.size() && steps.size() < max; offset++) {
			UndoableEdit edit = edits.get(undo ? edits.size() - 1 - offset : offset);
			if (edit.isSignificant() && (undo ? edit.canUndo() : !edit.canUndo() && edit.canRedo()))
				steps.add(edit);
		}
		return steps;
	}

	/** The display names and identities of the significant steps at one opening of the history menu. */
	public final class HistorySnapshot {
		private final boolean undo;
		private final long structureVersion;
		private final List<UndoableEdit> steps;

		private HistorySnapshot(boolean undo, int max) {
			this.undo = undo;
			structureVersion = historyStructureVersion;
			steps = historyEdits(undo, max);
		}

		public List<String> names() {
			return steps.stream().map(UndoableEdit::getPresentationName).toList();
		}

		/** Compares identity, not labels or edit equality. The ending index is exclusive. */
		public boolean matchesRemainingPrefix(int first, int end) {
			synchronized (UndoController.this) {
				if (structureVersion != historyStructureVersion || first < 0 || end > steps.size() || first >= end)
					return false;
				List<UndoableEdit> current = historyEdits(undo, end - first);
				if (current.size() != end - first) return false;
				for (int i = 0; i < current.size(); i++)
					if (current.get(i) != steps.get(first + i)) return false;
				return true;
			}
		}
	}

	public synchronized HistorySnapshot snapshotHistory(boolean undo, int max) {
		return new HistorySnapshot(undo, max);
	}

    public String getRedoName() {
    	UndoableEdit edit=editToBeRedone();
    	if (edit!=null) return edit.getPresentationName();
    	else return null;
    }
    public String getUndoName() {
    	UndoableEdit edit=editToBeUndone();
    	if (edit!=null) return edit.getPresentationName();
    	else return null;
    }


}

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

import java.lang.ref.WeakReference;
import java.util.Map;

import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;

import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.task.Project;

/**
 * Undoable edit that commits a working calendar change.
 *
 * <p>The constructor snapshots the calendar that will change ({@link #oldValue}) and the
 * requested replacement ({@link #newValue}) as scratch copies, so later mutation of either
 * calendar cannot corrupt the history. Undo commits the snapshot back and redo commits the
 * replacement again.</p>
 *
 * <p>{@link CalendarService} can report a mutation that failed after it was already
 * committed. In that case the edit stays applied: the failure is rethrown only after
 * {@code super.undo()} or {@code super.redo()} has run, which keeps the undo history in
 * step with the calendar state that the service actually published.</p>
 *
 * <p>The field names, field types and {@code serialVersionUID} are part of the persisted
 * undo history, so they must not change.</p>
 */
public class CalendarEdit extends AbstractUndoableEdit {
	private static final long serialVersionUID = -7556160420520983503L;

	/** Calendar state before the edit was created. */
	protected WorkingCalendar oldValue;

	/** Calendar that receives the committed values. */
	protected WorkingCalendar dest;

	/** Calendar state to commit on redo. */
	protected WorkingCalendar newValue;

	private final boolean taskScoped;
	private transient WeakReference<Project> taskDocument;

	/**
	 * @param dest calendar that receives the change
	 * @param newValue calendar whose values are committed by redo
	 */
	public CalendarEdit(WorkingCalendar dest, WorkingCalendar newValue) {
		this(dest, newValue, null);
	}

	public CalendarEdit(WorkingCalendar dest, WorkingCalendar newValue, Project taskDocument) {
		super();
		taskScoped = taskDocument != null;
		this.taskDocument = taskScoped ? new WeakReference<>(taskDocument) : null;
		this.dest = dest;
		this.newValue = newValue.makeScratchCopy();
		this.oldValue = dest.makeScratchCopy();
	}

	@Override
	public void redo() throws CannotRedoException {
		if (!canRedo()) throw new CannotRedoException();
		try {
			if (!apply(newValue)) throw new CannotRedoException();
		} catch (CalendarService.CommittedMutationException committed) {
			super.redo();
			throw committed;
		}
		super.redo();
	}

	@Override
	public void undo() throws CannotUndoException {
		if (!canUndo()) throw new CannotUndoException();
		try {
			if (!apply(oldValue)) throw new CannotUndoException();
		} catch (CalendarService.CommittedMutationException committed) {
			super.undo();
			throw committed;
		}
		super.undo();
	}

	private boolean apply(WorkingCalendar value) {
		var service = CalendarService.getInstance();
		if (!taskScoped) {
			service.commitCalendar(dest, value);
			return true;
		}
		Project document = taskDocument == null ? null : taskDocument.get();
		return document != null && service.commitTaskCalendars(document, Map.of(dest, value), null);
	}

	@Override
	public String getPresentationName() {
		return "Calendar";
	}
}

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
import java.util.logging.Level;
import java.util.logging.Logger;

import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.field.ObjectRef;

/**
 *
 */
public class FieldEdit extends AbstractUndoableEdit implements UndoEditTargets.Targeted {
	private static final long serialVersionUID = 7075549449877529298L;

	/** Model-owned field history without a dependency on the Swing undo framework.
	 * Replay must validate ownership again before mutation and return only after it succeeds. */
	public interface GuardedReplay extends EditSupport.ReplayPreflight, UndoEditTargets.Targeted {
		String presentationName();
		void replay(boolean undo) throws FieldParseException;
	}

	/** The existing undo boundary adapts a typed domain receipt to the current history controller. */
	public static void postGuardedReplay(EditSupport support, GuardedReplay replay) {
		support.postEdit(new GuardedFieldEdit(java.util.Objects.requireNonNull(replay)));
	}

	private static final class GuardedFieldEdit extends AbstractUndoableEdit
			implements EditSupport.ReplayPreflight, UndoEditTargets.Targeted {
		private static final long serialVersionUID = 1L;
		private final GuardedReplay replay;

		private GuardedFieldEdit(GuardedReplay replay) {
			this.replay = replay;
		}

		@Override public java.util.Collection<?> editTargets() { return replay.editTargets(); }
		@Override public String getPresentationName() { return replay.presentationName(); }
		@Override public String refusalMessageKey() { return replay.refusalMessageKey(); }
		@Override public boolean permitsReplay(boolean undo) { return replay.permitsReplay(undo); }

		@Override public void undo() {
			if (!canUndo()) throw new CannotUndoException();
			try { replay.replay(true); }
			catch (FieldParseException failure) {
				var error = new CannotUndoException();
				error.initCause(failure);
				throw error;
			}
			super.undo();
		}

		@Override public void redo() {
			if (!canRedo()) throw new CannotRedoException();
			try { replay.replay(false); }
			catch (FieldParseException failure) {
				var error = new CannotRedoException();
				error.initCause(failure);
				throw error;
			}
			super.redo();
		}
	}

	private static final Logger logger = Logger.getLogger(FieldEdit.class.getName());
	protected Field field;
	protected Object object,value,oldValue,source;
	protected FieldContext context;

	@Override
	public java.util.Collection<?> editTargets() {
		return UndoEditTargets.of(object);
	}
	
	public FieldEdit(Field field, Object object, Object value, Object oldValue, Object source, FieldContext context) {
		super();
		this.field = field;
		this.object = object;
		this.value = value;
		this.oldValue = oldValue;
		this.source = source;
		this.context = context;
	}
	public boolean canRedo() {
		return super.canRedo();
	}
	public boolean canUndo() {
		return super.canUndo();
	}
	public String getPresentationName() {
		return "Field (id=" + field.getId() + ", obj=" + object + ", value=" + value + ", oldValue=" + oldValue + ")";
	}
	public void redo() throws CannotRedoException {
		super.redo();
		try {
			if (object instanceof ObjectRef objectRef) field.setValue(objectRef,source,value,context);
			else field.setValue(object,source,value,context);
		} catch (FieldParseException e) {
			logger.log(Level.WARNING, "Failed to redo field edit", e);
			CannotRedoException failure = new CannotRedoException();
			failure.initCause(e);
			throw failure;
		}
	}
	public void undo() throws CannotUndoException {
		super.undo();
		try {
			if (object instanceof ObjectRef objectRef) field.setValue(objectRef,source,oldValue,context);
			else field.restoreValue(object,source,oldValue,context); // #2442: an unset value is restored as unset
		} catch (FieldParseException e) {
			logger.log(Level.WARNING, "Failed to undo field edit", e);
			CannotUndoException failure = new CannotUndoException();
			failure.initCause(e);
			throw failure;
		}
	}
}

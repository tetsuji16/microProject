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

import static org.junit.jupiter.api.Assertions.*;

import java.util.Collection;
import java.util.List;
import java.util.ArrayList;
import javax.swing.undo.CannotUndoException;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.UndoableEdit;

import org.junit.jupiter.api.Test;

import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.field.ObjectRef;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModelDataFactory;
import com.microproject.node.model.WalkersNodeModel;

class FieldEditTest {
	@Test
	void undoAndRedoKeepObjectReferenceTargetAndValues() throws Exception {
		ObjectRef target = new TestObjectRef();
		Object source = new Object();
		Object oldValue = new Object();
		Object newValue = new Object();
		RecordingField field = new RecordingField();
		FieldEdit edit = new FieldEdit(field, target, newValue, oldValue, source, null);

		edit.undo();
		assertSame(target, field.target);
		assertSame(oldValue, field.value);
		assertSame(source, field.source);

		edit.redo();
		assertSame(target, field.target);
		assertSame(newValue, field.value);
		assertSame(source, field.source);
	}

	@Test
	void undoAndRedoKeepPlainObjectTargetAndValues() throws Exception {
		Object target = new Object();
		Object source = new Object();
		Object oldValue = new Object();
		Object newValue = new Object();
		RecordingField field = new RecordingField();
		FieldEdit edit = new FieldEdit(field, target, newValue, oldValue, source, null);

		edit.undo();
		assertSame(target, field.target);
		assertSame(oldValue, field.value);
		assertSame(source, field.source);

		edit.redo();
		assertSame(target, field.target);
		assertSame(newValue, field.value);
		assertSame(source, field.source);
	}

	@Test
	void guardedFieldHistoryKeepsDomainReceiptAndOnlyMovesAfterSuccessfulReplay() {
		Object target = new Object();
		var failure = new FieldParseException("refused");
		class Receipt implements FieldEdit.GuardedReplay {
			boolean permit = true;
			boolean fail;
			boolean renamed = true;
			int calls;
			@Override public Collection<?> editTargets() { return List.of(target); }
			@Override public String presentationName() { return "domain rename"; }
			@Override public String refusalMessageKey() { return "domain.refused"; }
			@Override public boolean permitsReplay(boolean undo) { return permit && renamed == undo; }
			@Override public void replay(boolean undo) throws FieldParseException {
				calls++;
				if (fail || !permitsReplay(undo)) throw failure;
				renamed = !undo;
			}
		}
		var receipt = new Receipt();
		var support = new EditSupport();
		var posted = new ArrayList<UndoableEdit>();
		support.addEditListener(posted::add);
		FieldEdit.postGuardedReplay(support, receipt);
		assertEquals(1, posted.size());
		var edit = posted.getFirst();
		assertEquals("domain rename", edit.getPresentationName());
		assertEquals(List.of(target), ((UndoEditTargets.Targeted) edit).editTargets());
		var guard = EditSupport.userReplayGuard(edit);
		assertNotNull(guard);
		assertEquals("domain.refused", guard.refusalMessageKey());
		assertTrue(guard.permitsReplay(true));
		receipt.permit = false;
		assertFalse(guard.permitsReplay(true));
		assertSame(failure, assertThrows(CannotUndoException.class, edit::undo).getCause());
		assertTrue(edit.canUndo()); assertFalse(edit.canRedo()); assertTrue(receipt.renamed);
		receipt.permit = true;
		edit.undo();
		assertFalse(receipt.renamed); assertFalse(edit.canUndo()); assertTrue(edit.canRedo());
		assertTrue(guard.permitsReplay(false));
		receipt.fail = true;
		assertSame(failure, assertThrows(CannotRedoException.class, edit::redo).getCause());
		assertTrue(edit.canRedo()); assertFalse(edit.canUndo()); assertFalse(receipt.renamed);
		receipt.fail = false;
		edit.redo();
		assertTrue(receipt.renamed); assertTrue(edit.canUndo()); assertFalse(edit.canRedo());
		int calls = receipt.calls;
		assertThrows(CannotRedoException.class, edit::redo);
		assertEquals(calls, receipt.calls, "invalid history state must not reach domain replay");
	}

	private static final class RecordingField extends Field {
		private Object target;
		private Object source;
		private Object value;

		@Override
		public void setValue(Object object, Object source, Object value, FieldContext context)
				throws FieldParseException {
			this.target = object;
			this.source = source;
			this.value = value;
		}

		@Override
		public void setValue(ObjectRef objectRef, Object source, Object value, FieldContext context)
				throws FieldParseException {
			this.target = objectRef;
			this.source = source;
			this.value = value;
		}
	}

	private static final class TestObjectRef implements ObjectRef {
		public Node getNode() { return null; }
		public WalkersNodeModel getNodeModel() { return null; }
		public Object getObject() { return null; }
		public Collection<?> getCollection() { return null; }
		public NodeModelDataFactory getDataFactory() { return null; }
	}
}

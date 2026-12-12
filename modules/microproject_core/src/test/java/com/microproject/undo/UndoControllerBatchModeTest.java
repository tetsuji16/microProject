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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.UndoableEdit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.util.Environment;

class UndoControllerBatchModeTest {
	@AfterEach
	void resetBatchMode() {
		Environment.setBatchMode(false);
	}

	@Test
	void undoFailureRestoresPreviousBatchMode() {
		UndoController controller = new UndoController();
		controller.getEditSupport().postEdit(new AbstractUndoableEdit() {
			public void undo() {
				super.undo();
				throw new IllegalStateException("expected");
			}
		});

		assertThrows(IllegalStateException.class, controller::undo);
		assertFalse(Environment.isBatchMode());
	}

	@Test
	void guardedHistoryCannotPartlyReplayAnUnexpectedMultiEditProjectCommand() {
		var controller = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("guarded history", controller), controller);
		try {
			var calls = new AtomicInteger();
			class GuardedEdit extends AbstractUndoableEdit implements EditSupport.ReplayPreflight {
				@Override public boolean permitsReplay(boolean undo) { return true; }
				@Override public void undo() { super.undo(); calls.incrementAndGet(); }
			}
			for (boolean coalesces : new boolean[] { false, true }) {
				var sibling = new AbstractUndoableEdit() {
					@Override public boolean addEdit(UndoableEdit other) { return coalesces; }
					@Override public void undo() { super.undo(); calls.incrementAndGet(); }
				};
				project.runModelMutation(markApplied -> {
					controller.getEditSupport().postEdit(sibling);
					controller.getEditSupport().postEdit(new GuardedEdit());
					return true;
				});
				long revision = project.getMutationState().revision();
				assertTrue(controller.canUndo());
				controller.undo();
				assertEquals(0, calls.get(), "ordinary sibling must not replay before guard admission");
				assertEquals(revision, project.getMutationState().revision());
				assertTrue(controller.canUndo());
				assertFalse(controller.canRedo());
				controller.clear();
			}
		} finally {
			project.dispose();
		}
	}

	@Test
	void redoFailurePreservesAnAlreadyActiveBatchMode() {
		UndoController controller = new UndoController();
		controller.getEditSupport().postEdit(new AbstractUndoableEdit() {
			public void redo() {
				super.redo();
				throw new IllegalStateException("expected");
			}
		});
		controller.undo();
		Environment.setBatchMode(true);

		assertThrows(IllegalStateException.class, controller::redo);
		assertTrue(Environment.isBatchMode());
	}
}

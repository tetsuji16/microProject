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
package com.microproject.ui.view.collaboration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.configuration.Configuration;
import com.microproject.field.FieldContext;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.model.NodeModel;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;

/** #2450: Undo and Redo take the same shared-edit locks as the edits they replay. */
class HistoryStepLockTest {
	private static final long HOUR = 3_600_000L;
	private final boolean previousClientSide = Environment.isClientSide();
	private final boolean previousBatchMode = Environment.isBatchMode();

	@AfterEach
	void restore() {
		Alert.setPresenter(null);
		Environment.setClientSide(previousClientSide);
		Environment.setBatchMode(previousBatchMode);
	}

	@Test
	void undoAndRedoOfATaskHeldByAnotherEditorAreRefusedAndWorkAfterRelease() throws Exception {
		List<Object> warnings = new ArrayList<>();
		Alert.setPresenter(new RecordingPresenter(warnings));
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("history-lock", undo), undo);
		project.initialize(false, false);
		NormalTask held = project.createScriptedTask();
		held.setName("Held task");
		held.setDuration(8 * HOUR);
		NormalTask other = project.createScriptedTask();
		other.setName("Other task");
		other.setDuration(8 * HOUR);
		project.recalculate();
		held.setPercentComplete(0.25D);
		project.recalculate();
		undo.discardAllEdits();
		NodeModel model = project.getTaskModel();
		model.setFieldValue(Configuration.getFieldFromId("Field.percentComplete"), model.search(held), this,
			Double.valueOf(1D), sheet(), NodeModel.NORMAL);
		model.setFieldValue(Configuration.getFieldFromId("Field.name"), model.search(held), this, "Renamed", sheet(),
			NodeModel.NORMAL);
		model.setFieldValue(Configuration.getFieldFromId("Field.name"), model.search(other), this, "Other renamed",
			sheet(), NodeModel.NORMAL);
		HoldingSession session = new HoldingSession(project);
		project.setCollaborationSession(session);
		session.heldByOther.add(held);

		// The latest step edits another task: it is not blocked.
		assertTrue(CollaborationHelper.tryLockHistoryStep(project, undo, true, null));
		undo.undo();
		assertEquals("Other task", other.getName());

		// The next steps rename and complete the held task: both are refused without any change.
		for (int attempt = 0; attempt < 2; attempt++) {
			long revision = project.getMutationState().revision();
			boolean dirty = project.isGroupDirty();
			assertFalse(permits(project, undo, true), "Undo is refused");
			assertEquals("Renamed", held.getName());
			assertEquals(1D, held.getPercentComplete(), 1e-9);
			assertEquals(revision, project.getMutationState().revision());
			assertEquals(dirty, project.isGroupDirty());
			assertTrue(undo.canUndo(), "the history cursor did not move");
		}

		session.heldByOther.clear();
		assertTrue(CollaborationHelper.tryLockHistoryStep(project, undo, true, null));
		undo.undo();
		assertEquals("Held task", held.getName());
		assertTrue(CollaborationHelper.tryLockHistoryStep(project, undo, true, null));
		undo.undo();
		assertEquals(0.25D, held.getPercentComplete(), 1e-9);

		session.heldByOther.add(held);
		long revision = project.getMutationState().revision();
		assertFalse(permits(project, undo, false), "Redo is refused too");
		assertEquals(0.25D, held.getPercentComplete(), 1e-9);
		assertEquals(revision, project.getMutationState().revision());
		assertTrue(undo.canRedo());
		session.heldByOther.clear();
		assertTrue(CollaborationHelper.tryLockHistoryStep(project, undo, false, null));
		undo.redo();
		assertEquals(1D, held.getPercentComplete(), 1e-9);

		SwingUtilities.invokeAndWait(() -> { });
		assertEquals(3, warnings.size(), "one warning per refusal: " + warnings);
		for (Object warning : warnings)
			assertTrue(warning.toString().contains("locked by another editor"), warning.toString());
	}

	/** Checks the step, then lets the refusal warning reach the presenter before the next history call. */
	private static boolean permits(Project project, DataFactoryUndoController undo, boolean undoing) throws Exception {
		boolean permitted = CollaborationHelper.tryLockHistoryStep(project, undo, undoing, null);
		SwingUtilities.invokeAndWait(() -> { });
		return permitted;
	}

	private static FieldContext sheet() {
		FieldContext context = new FieldContext();
		context.setTaskSheetUpdate(true);
		return context;
	}

	private static final class HoldingSession extends CollaborationSession {
		final Set<Task> heldByOther = new HashSet<>();

		HoldingSession(Project project) {
			super(project, new File(System.getProperty("java.io.tmpdir"), "microproject-history-lock.mpo").getAbsolutePath(),
				"test-user");
		}

		@Override
		public Task tryAcquireTasks(Iterable<Task> tasks) {
			for (Task task : tasks)
				if (heldByOther.contains(task)) return task;
			return null;
		}

		@Override
		public String describeLockOwner(Task task) {
			return "another editor";
		}
	}

	private static final class RecordingPresenter implements AlertPresenter {
		private final List<Object> warnings;

		RecordingPresenter(List<Object> warnings) {
			this.warnings = warnings;
		}

		@Override public void warn(Object message, Object parent) { warnings.add(message); }
		@Override public void error(Object message, Object parent) { }
		@Override public int confirmYesNo(Object message) { return Alert.NO_OPTION; }
		@Override public int confirm(Object message) { return Alert.NO_OPTION; }
		@Override public boolean okCancel(Object message) { return true; }
		@Override public String renameProject(String name, Set<String> projectNames, boolean saveAs) { return name; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
	}
}

/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.configuration.Configuration;
import com.microproject.field.Field;
import com.microproject.field.ObjectRef;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModelDataFactory;
import com.microproject.node.model.WalkersNodeModel;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;

/** #2455: a Task Information field obeys the same shared-edit lock as the task sheet. */
class TaskInformationLockTest {
	private final boolean previousClientSide = Environment.isClientSide();
	private final boolean previousBatchMode = Environment.isBatchMode();

	@AfterEach
	void restore() {
		Alert.setPresenter(null);
		Environment.setClientSide(previousClientSide);
		Environment.setBatchMode(previousBatchMode);
	}

	@Test
	void nameAndCheckBoxOfATaskHeldByAnotherEditorAreRefusedAndWorkAfterRelease() throws Exception {
		List<Object> warnings = new ArrayList<>();
		Alert.setPresenter(new RecordingPresenter(warnings));
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		onEdt(() -> {
			DataFactoryUndoController undo = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("task-info-lock", undo), undo);
			project.initialize(false, false);
			NormalTask held = project.createScriptedTask();
			held.setName("Held task");
			NormalTask other = project.createScriptedTask();
			other.setName("Other task");
			project.setDirty(false);
			project.setGroupDirty(false);
			undo.discardAllEdits();
			HoldingSession session = new HoldingSession(project);
			session.heldByOther.add(held);
			project.setCollaborationSession(session);

			JTextField name = (JTextField) component("Field.name", held);
			name.setText("Renamed while held");
			assertTrue(verify(name), "a refused edit lets focus move on");
			assertEquals("Held task", held.getName());
			assertEquals("Held task", name.getText(), "the field shows the model value again");
			assertTrue(undo.getUndoNames(10).isEmpty(), "no history entry");
			assertFalse(project.needsSaving(), "the document stays saved");

			JCheckBox marked = (JCheckBox) component("Field.estimated", held);
			boolean markedBefore = held.isEstimated();
			marked.doClick();
			assertEquals(markedBefore, held.isEstimated());
			assertEquals(markedBefore, marked.isSelected(), "the box goes back");
			assertFalse(project.needsSaving());

			JTextField otherName = (JTextField) component("Field.name", other);
			otherName.setText("Other renamed");
			assertTrue(verify(otherName));
			assertEquals("Other renamed", other.getName(), "another task is not blocked");

			session.heldByOther.clear();
			name = (JTextField) component("Field.name", held);
			name.setText("Renamed after release");
			assertTrue(verify(name));
			assertEquals("Renamed after release", held.getName(), "one entry commits once the lock is released");
			undo.undo();
			assertEquals("Held task", held.getName(), "the committed edit is undoable");
		});
		SwingUtilities.invokeAndWait(() -> { });
		assertEquals(2, warnings.size(), "one warning per refused edit: " + warnings);
		assertTrue(warnings.get(0).toString().contains("Held task"), warnings.get(0).toString());
	}

	private static JComponent component(String fieldId, Task task) {
		Field field = Configuration.getFieldFromId(fieldId);
		ObjectRef ref = ref(task);
		JComponent component = ComponentFactory.componentFor(field, ref, 0);
		ComponentFactory.updateValueOfComponent(component, field, ref);
		return component;
	}

	private static ObjectRef ref(Task task) {
		NodeModelDataFactory factory = task.getProject().getTaskOutline().getDataFactory();
		return new ObjectRef() {
			@Override public Node getNode() { return null; }
			@Override public WalkersNodeModel getNodeModel() { return null; }
			@Override public Object getObject() { return task; }
			@Override public Collection<?> getCollection() { return null; }
			@Override public NodeModelDataFactory getDataFactory() { return factory; }
		};
	}

	private static boolean verify(JComponent component) {
		JComponent verified = ComponentFactory.verifiedComponent(component);
		return verified.getInputVerifier().verify(verified);
	}

	private static void onEdt(Runnable body) throws Exception {
		Throwable[] failure = new Throwable[1];
		SwingUtilities.invokeAndWait(() -> {
			try {
				body.run();
			} catch (Throwable t) {
				failure[0] = t;
			}
		});
		if (failure[0] instanceof Error error) throw error;
		if (failure[0] != null) throw new AssertionError(failure[0]);
	}

	private static final class HoldingSession extends CollaborationSession {
		final Set<Task> heldByOther = new java.util.HashSet<>();

		HoldingSession(Project project) {
			super(project, new File(System.getProperty("java.io.tmpdir"), "microproject-task-info-lock.mpo").getAbsolutePath(),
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

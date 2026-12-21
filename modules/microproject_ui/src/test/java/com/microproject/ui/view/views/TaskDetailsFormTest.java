/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.FutureTask;
import java.util.function.Consumer;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.undo.DataFactoryUndoController;

class TaskDetailsFormTest {
	record F(Project project, NormalTask task, TaskFormView form, DataFactoryUndoController undo) {
		JTextField field(String id) { return TaskFormDraftTest.find(form, JTextField.class, id); }
		void ok() { TaskFormDraftTest.find(form, javax.swing.JButton.class, "TaskForm.button.ok").doClick(0); }
	}

	static void run(Consumer<F> check) throws Exception {
		var body = new FutureTask<Void>(() -> {
			var undo = new DataFactoryUndoController();
			Project p = Project.createProject(ResourcePool.createRourcePool("task-details-form", undo), undo);
			p.initialize(false, false);
			var task = p.createScriptedTask();
			task.setName("Before");
			p.connectTask(task);
			p.getTaskOutlines().addToAll(task, null);
			p.recalculate();
			Node node = p.getTaskModel().search(task);
			var form = new TaskFormView(p, null, true);
			form.showSelection(node);
			undo.discardAllEdits();
			check.accept(new F(p, task, form, undo));
			return null;
		});
		SwingUtilities.invokeAndWait(body);
		body.get();
	}

	@Test void hasTrackingAndSchedulingFieldsThatTheBasicFormLacks() throws Exception {
		run(f -> {
			for (String id : new String[] { "Field.constraintDate", "Field.deadline",
				"Field.percentComplete", "Field.priority", "Field.wbs" })
				assertNotNull(f.field(id), id);
			assertNull(f.field("Field.constraintType"), "constraint type must not be free text");
			var box = TaskFormDraftTest.find(f.form(), javax.swing.JComboBox.class, "Field.constraintType");
			assertNotNull(box);
			assertFalse(box.isEditable());
			assertTrue(box.getItemCount() > 1);
			assertEquals("TaskDetailsForm", f.form().getViewName());
			var basic = new TaskFormView(f.project(), null);
			assertNull(TaskFormDraftTest.find(basic, JTextField.class, "Field.deadline"));
			assertEquals("TaskForm", basic.getViewName());
		});
	}

	@Test void viewingDoesNotDirtyOrCreateHistory() throws Exception {
		run(f -> {
			assertFalse(f.undo().canUndo());
			assertEquals("Before", f.field("Field.name").getText());
		});
	}

	@Test void percentCompleteEditIsOneUndoStep() throws Exception {
		run(f -> {
			f.field("Field.percentComplete").setText("40%");
			f.ok();
			assertTrue(f.undo().canUndo());
			assertTrue(f.task().getPercentComplete() > 0.39 && f.task().getPercentComplete() < 0.41,
				"percent complete " + f.task().getPercentComplete());
			f.undo().undo();
			assertEquals(0.0, f.task().getPercentComplete(), 1e-9);
			assertFalse(f.undo().canUndo());
			f.undo().redo();
			assertTrue(f.task().getPercentComplete() > 0.39);
		});
	}

	@Test void invalidPriorityDoesNotCommitNameEdit() throws Exception {
		run(f -> {
			f.field("Field.name").setText("Draft");
			f.field("Field.percentComplete").setText("not a number");
			f.ok();
			assertEquals("Before", f.task().getName());
			assertFalse(f.undo().canUndo());
		});
	}

	@Test void committedEditSurvivesMpoSaveAndReload() throws Exception {
		run(f -> {
			f.field("Field.percentComplete").setText("40%");
			f.field("Field.priority").setText("700");
			f.ok();
			try {
				var saved = new java.io.ByteArrayOutputStream();
				var importer = new com.microproject.exchange.MpoFileImporter();
				assertTrue(importer.saveProject(f.project(), saved));
				Project reloaded = importer.loadProject(new java.io.ByteArrayInputStream(saved.toByteArray()));
				NormalTask again = null;
				for (var t : reloaded.getTaskList()) if ("Before".equals(t.getName())) again = (NormalTask) t;
				assertNotNull(again);
				assertEquals(0.4d, again.getPercentComplete(), 0.01d);
				assertEquals(700, again.getPriority());
			} catch (Exception e) {
				throw new AssertionError(e);
			}
		});
	}

	@Test void choosingAConstraintTypeIsOneUndoStepAndCancelCommitsNothing() throws Exception {
		run(f -> {
			@SuppressWarnings("unchecked")
			javax.swing.JComboBox<Object> box = TaskFormDraftTest.find(f.form(), javax.swing.JComboBox.class,
				"Field.constraintType");
			int before = f.task().getConstraintType();
			Object original = box.getSelectedItem();
			Object other = null;
			for (int i = 0; i < box.getItemCount(); i++)
				if (!box.getItemAt(i).equals(original)) { other = box.getItemAt(i); if (i > 1) break; }
			box.setSelectedItem(other);
			assertEquals(before, f.task().getConstraintType(), "choosing alone must not commit");
			TaskFormDraftTest.find(f.form(), javax.swing.JButton.class, "TaskForm.button.cancel").doClick(0);
			assertEquals(before, f.task().getConstraintType());
			assertEquals(original, box.getSelectedItem());
			assertFalse(f.undo().canUndo());
			box.setSelectedItem(other);
			f.ok();
			assertNotEquals(before, f.task().getConstraintType());
			int after = f.task().getConstraintType();
			assertTrue(f.undo().canUndo());
			f.undo().undo();
			assertEquals(before, f.task().getConstraintType());
			assertFalse(f.undo().canUndo());
			f.undo().redo();
			assertEquals(after, f.task().getConstraintType());
		});
	}
}

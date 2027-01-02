/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.dialog.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;

import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.configuration.Configuration;
import com.microproject.field.Field;
import com.microproject.field.ObjectRef;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModelDataFactory;
import com.microproject.node.model.WalkersNodeModel;
import com.microproject.options.EditOption;
import com.microproject.undo.DataFactoryUndoController;

/** #3357: Actual Finish entered in Update Tasks is taken back completely, for one task or several. */
class ActualFinishFieldVerifierUndoTest {
	@ParameterizedTest
	@ValueSource(ints = { 1, 2 })
	void undoRestoresTheSelectedTasks(int selected) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			DataFactoryUndoController undo = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("actual-finish-dialog", undo), undo);
			project.initialize(false, false);
			List<NormalTask> tasks = new ArrayList<>();
			for (int i = 0; i < selected; i++) {
				NormalTask task = project.createScriptedTask();
				project.connectTask(task);
				tasks.add(task);
			}
			project.recalculate();
			Field field = Configuration.getFieldFromId("Field.actualFinish");
			List<String> before = state(tasks);
			undo.discardAllEdits();

			JTextField input = new JTextField();
			input.setInputVerifier(new FieldVerifier(field, objectRef(tasks, project), null));
			input.setText(EditOption.getInstance().getDateFormat()
				.format(new Date(tasks.get(0).getEnd() + 7L * 24 * 3_600_000L)));
			assertTrue(input.getInputVerifier().verify(input));

			List<String> after = state(tasks);
			assertNotEquals(before, after);
			for (NormalTask task : tasks) assertEquals(1D, task.getPercentComplete());
			undo.undo();
			assertEquals(before, state(tasks), "Undo");
			assertFalse(undo.canUndo(), "one entry is one Undo step");
			undo.redo();
			assertEquals(after, state(tasks), "Redo");
		});
	}

	@Test
	void aFinishBeforeOneSelectedStartChangesNoneOfTheSelection() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			DataFactoryUndoController undo = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("early-finish-dialog", undo), undo);
			project.initialize(false, false);
			List<NormalTask> tasks = new ArrayList<>();
			for (int i = 0; i < 2; i++) {
				NormalTask task = project.createScriptedTask();
				project.connectTask(task);
				tasks.add(task);
			}
			project.recalculate();
			tasks.get(1).setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET,
				tasks.get(0).getStart() + 30L * 24 * 3_600_000L);
			project.recalculate();
			Field field = Configuration.getFieldFromId("Field.actualFinish");
			List<String> before = state(tasks);
			undo.discardAllEdits();

			JTextField input = new JTextField();
			input.setInputVerifier(new FieldVerifier(field, objectRef(tasks, project), null));
			input.setText(EditOption.getInstance().getDateFormat()
				.format(new Date(tasks.get(0).getEnd() + 7L * 24 * 3_600_000L)));

			assertFalse(input.getInputVerifier().verify(input));
			assertEquals(before, state(tasks));
			assertFalse(undo.canUndo());
		});
	}

	private static List<String> state(List<NormalTask> tasks) {
		return tasks.stream().map(task -> task.getStart() + "/" + task.getEnd() + " " + task.getActualStart() + "/"
			+ task.getActualFinish() + " " + task.getPercentComplete() + " " + task.getDurationMillis()).toList();
	}

	private static ObjectRef objectRef(List<NormalTask> tasks, Project project) {
		return new ObjectRef() {
			@Override public Node getNode() { return null; }
			@Override public WalkersNodeModel getNodeModel() { return null; }
			@Override public Object getObject() { return tasks.get(0); }
			@Override public Collection<?> getCollection() { return tasks.size() > 1 ? tasks : null; }
			@Override public NodeModelDataFactory getDataFactory() { return project.getTaskOutline().getDataFactory(); }
		};
	}
}

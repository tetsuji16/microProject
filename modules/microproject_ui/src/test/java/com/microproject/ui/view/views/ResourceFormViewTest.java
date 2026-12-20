/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.awt.Container;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.node.NodeFactory;
import com.microproject.undo.DataFactoryUndoController;

class ResourceFormViewTest {
	@Test
	void followsResourceIdentityAndLimitsAssignmentsToTheCurrentProject() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			var pool = ResourcePool.createRourcePool("resource-form", undo);
			var project = project(pool, undo);
			var other = project(pool, new DataFactoryUndoController());
			ResourceImpl first = resource(pool, 23);
			ResourceImpl second = resource(pool, 47);
			assign(project, first, "Design");
			assign(other, first, "Foreign");
			var form = new ResourceFormView(project, () -> null);
			var list = (JList<?>) find(form, "ResourceForm.assignments");
			var name = (JLabel) find(form, "Field.name");
			var rate = (JLabel) find(form, "Field.standardRate");
			var field = Configuration.getFieldFromId("Field.standardRate");
			var context = new FieldContext();
			context.setDurationDefaultsResolver(project::getDurationDefaults);
			boolean hadUndo = undo.canUndo();
			form.showSelection(NodeFactory.getInstance().createNode(first));
			assertEquals("Sam", name.getText());
			assertEquals(field.getText(first, context), rate.getText());
			assertFalse(rate.getText().isBlank());
			assertEquals(1, list.getModel().getSize());
			assertEquals("Design", list.getModel().getElementAt(0));
			form.showSelection(NodeFactory.getInstance().createNode(second));
			assertEquals(field.getText(second, context), rate.getText());
			assertNotEquals(field.getText(first, context), rate.getText());
			assertEquals(0, list.getModel().getSize());
			form.showSelection(null);
			assertEquals("", name.getText());
			assertEquals("", rate.getText());
			assertEquals(hadUndo, undo.canUndo());
			form.cleanUp();
		});
	}

	private static Project project(ResourcePool pool, DataFactoryUndoController undo) {
		Project project = Project.createProject(pool, undo);
		project.setStart(1_906_704_000_000L);
		project.initialize(false, false);
		return project;
	}

	private static ResourceImpl resource(ResourcePool pool, int value) {
		ResourceImpl resource = (ResourceImpl) pool.createScriptedResource();
		resource.setName("Sam");
		resource.setStandardRate(new Rate(value, TimeUnit.HOURS));
		return resource;
	}

	private static void assign(Project project, ResourceImpl resource, String name) {
		var task = project.createScriptedTask();
		task.setName(name);
		project.connectTask(task);
		AssignmentService.getInstance().newAssignment(task, resource, 1.0D, 0L, null);
	}

	private static Component find(Container parent, String name) {
		for (Component child : parent.getComponents()) {
			if (name.equals(child.getName())) return child;
			if (child instanceof Container container) {
				Component result = find(container, name);
				if (result != null) return result;
			}
		}
		return null;
	}
}

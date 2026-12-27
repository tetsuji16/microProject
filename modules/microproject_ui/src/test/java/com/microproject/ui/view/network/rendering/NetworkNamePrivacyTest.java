/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.network.rendering;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.awt.Component;
import java.awt.Container;
import java.util.List;

import javax.swing.JLabel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Dictionary;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.BarStyle;
import com.microproject.view.configuration.BarStyles;

/** Issue #3594: the Network Diagram and RBS boxes follow the privacy display like the other views. */
class NetworkNamePrivacyTest {
	@Test
	void diagramBoxesMaskTaskAndResourceNames() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("network-privacy", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		var resource = pool.createScriptedResource();
		resource.setName("Engineer");
		Node taskNode = project.createLocalTaskNode(null);
		((com.microproject.model.task.NormalTask) taskNode.getImpl()).setName("Planned work");
		Node resourceNode = pool.getResourceOutline().search(resource);

		SwingUtilities.invokeAndWait(() -> {
			FormComponent task = box("pert");
			FormComponent worker = box("RBS");
			assertTrue(PrivacyDisplayMode.toggle(project));
			try {
				assertShown(task, taskNode, project.getTaskOutline(), "Task 01", "Planned work");
				assertShown(worker, resourceNode, pool.getResourceOutline(), "Resource 01", "Engineer");
			} finally {
				PrivacyDisplayMode.toggle(project);
			}
			assertShown(task, taskNode, project.getTaskOutline(), "Planned work", "Task 01");
		});
	}

	private static void assertShown(FormComponent form, Node node, NodeModel model, String shown, String hidden) {
		form.setFields(node, model);
		String text = text(form);
		assertTrue(text.contains(shown), text);
		assertFalse(text.contains(hidden), text);
	}

	private static FormComponent box(String category) {
		BarStyles styles = (BarStyles) Dictionary.get(BarStyles.category, category);
		for (BarStyle style : styles.getRows())
			if (style.getBarFormat().isMain())
				return new FormComponent(List.of(style.getBarFormat()), 0, false, false);
		throw new AssertionError("no box for " + category);
	}

	private static String text(Container container) {
		StringBuilder text = new StringBuilder();
		for (Component child : container.getComponents()) {
			if (child instanceof JLabel label) text.append(label.getText()).append('\n');
			if (child instanceof Container nested) text.append(text(nested));
		}
		return text.toString();
	}
}

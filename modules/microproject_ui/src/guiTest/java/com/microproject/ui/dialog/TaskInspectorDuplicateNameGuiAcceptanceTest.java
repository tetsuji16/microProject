/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JButton;
import javax.swing.JFrame;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Two predecessors named "Design" under different summary tasks are told apart in the showing
 * Inspector, and each link opens only its own task, also after the selection moves away and back.
 */
class TaskInspectorDuplicateNameGuiAcceptanceTest {
	private JFrame frame;

	@AfterEach
	void dispose() throws Exception {
		if (frame != null) onEdt(() -> { frame.dispose(); return null; });
	}

	@Test
	void sameNamedPredecessorsShowIdAndHierarchyAndOpenTheirOwnTask() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Inspector coverage.");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("inspector-dup-gui", undo), undo);
		project.initialize(false, false);
		NormalTask phaseA = task(project, "Phase A", null);
		NormalTask phaseB = task(project, "Phase B", null);
		NormalTask designA = task(project, "Design", phaseA);
		NormalTask designB = task(project, "Design", phaseB);
		NormalTask build = task(project, "Build", null);
		DependencyService.getInstance().newDependency(designA, build, DependencyType.FS, 0L, this);
		DependencyService.getInstance().newDependency(designB, build, DependencyType.FS, 0L, this);
		long start = build.getStart();
		long designAStart = designA.getStart();
		boolean dirty = project.needsSaving();
		boolean canUndo = undo.canUndo();
		List<Task> opened = new ArrayList<>();
		TaskInspectorPanel[] holder = new TaskInspectorPanel[1];

		onEdt(() -> {
			holder[0] = new TaskInspectorPanel(opened::add, t -> { }, t -> false);
			frame = new JFrame("inspector duplicate names");
			frame.add(holder[0], BorderLayout.CENTER);
			frame.setSize(420, 520);
			frame.setVisible(true);
			holder[0].showTask(build);
			return null;
		});
		GuiAcceptanceSupport.await(() -> holder[0].isShowing(), "the Inspector did not become visible");

		for (int round = 0; round < 2; round++) {
			List<JButton> links = onEdt(() -> links(holder[0]));
			JButton a = find(links, "Phase A");
			JButton b = find(links, "Phase B");
			assertNotNull(a, "the link under Phase A must be identifiable: " + links.stream().map(JButton::getText).toList());
			assertNotNull(b, "the link under Phase B must be identifiable");
			assertTrue(a.getText().contains("ID " + designA.getId()) && b.getText().contains("ID " + designB.getId()),
				a.getText() + " / " + b.getText());
			assertTrue(a.getToolTipText().contains("Phase A") && a.getToolTipText().equals(a.getAccessibleContext().getAccessibleName()));
			onEdt(() -> { b.doClick(); a.doClick(); return null; });
			// Move the selection away and back; the rebuilt links must still resolve to their own tasks.
			onEdt(() -> { holder[0].showTask(designA); holder[0].showTask(build); return null; });
		}
		assertEquals(List.of(designB, designA, designB, designA), opened);
		assertEquals(start, build.getStart());
		assertEquals(designAStart, designA.getStart());
		assertEquals(dirty, project.needsSaving());
		assertEquals(canUndo, undo.canUndo());
	}

	private static NormalTask task(Project project, String name, Task parent) {
		NormalTask task = new NormalTask(project);
		task.setName(name);
		project.connectTask(task);
		if (parent != null) task.setWbsParent(parent);
		return task;
	}

	private static JButton find(List<JButton> links, String hierarchy) {
		return links.stream().filter(l -> l.getToolTipText() != null && l.getToolTipText().contains(hierarchy))
			.findFirst().orElse(null);
	}

	private static List<JButton> links(Container container) {
		List<JButton> out = new ArrayList<>();
		for (Component component : container.getComponents()) {
			if (component instanceof JButton button) out.add(button);
			if (component instanceof Container nested) out.addAll(links(nested));
		}
		return out;
	}
}

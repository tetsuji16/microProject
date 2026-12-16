/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.network;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.geom.Rectangle2D;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Dictionary;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.node.Node;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.pert.PertChart;
import com.microproject.ui.view.xbs.Xbs;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.BarStyles;
import com.microproject.view.network.PertManualPositions;
import com.microproject.view.network.PertManualPositions.Position;

/** Ctrl+arrow moves the selected Network Diagram boxes through the same position store as drag and Align (#2188). */
class NetworkNudgeTest {
	@Test
	void controlArrowMovesOnlyTheSelectedBoxesWithOneUndoAndKeepsTheSelection() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("network-nudge-test", undo), undo);
		project.initialize(false, false);
		List<NormalTask> tasks = new ArrayList<>();
		for (int i = 0; i < 3; i++) {
			NormalTask task = project.createScriptedTask();
			task.setName("Nudge task " + i);
			project.connectTask(task);
			project.getTaskOutlines().addToAll(task, null);
			tasks.add(task);
		}
		var reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		try {
			SwingUtilities.invokeAndWait(() -> exercise(project, undo, reference, tasks));
			verifyNativeRoundTrip(project, tasks);
		} finally {
			reference.close();
		}
	}

	private static void exercise(Project project, DataFactoryUndoController undo, ReferenceNodeModelCache reference, List<NormalTask> tasks) {
		PertChart chart = createChart(project, reference);
		try {
			PertManualPositions positions = project.getOrCreateTransientDocumentState(PertManualPositions.class, PertManualPositions::new);
			// Task 0 keeps its automatic place, task 1 was dragged before, task 2 stays unselected.
			positions.putPosition(tasks.get(1).getUniqueId(), new Position(500, 300));
			chart.relayout();
			assertEquals("network.navigate.RIGHT", chart.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, 0)));
			assertEquals("network.navigate.RIGHT.extend",
				chart.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, InputEvent.SHIFT_DOWN_MASK)));
			List<TaskState> modelBefore = snapshotTasks(tasks);
			List<Rectangle2D> before = boxes(chart, project, tasks);
			Map<Long, Position> positionsBefore = Map.copyOf(positions.getPositions());
			undo.clear();
			project.markSaved();

			assertFalse(press(chart, KeyEvent.VK_RIGHT), "no selection: nothing moves");
			assertEquals(before, boxes(chart, project, tasks));
			assertFalse(undo.canUndo());
			assertFalse(project.needsSaving());

			((Network) chart).selectBox(node(chart, project, tasks.get(0)), false);
			((Network) chart).selectBox(node(chart, project, tasks.get(1)), true);
			Set<Long> selected = Set.of(tasks.get(0).getUniqueId(), tasks.get(1).getUniqueId());
			project.setReadOnly(true);
			assertFalse(press(chart, KeyEvent.VK_RIGHT), "read-only project: nothing moves");
			assertEquals(before, boxes(chart, project, tasks));
			assertFalse(undo.canUndo());
			project.setReadOnly(false);

			assertTrue(press(chart, KeyEvent.VK_RIGHT));
			assertTrue(press(chart, KeyEvent.VK_DOWN));
			List<Rectangle2D> after = boxes(chart, project, tasks);
			for (int i = 0; i < 2; i++) {
				assertEquals(before.get(i).getMinX() + Network.NUDGE_STEP, after.get(i).getMinX(), 0.0001, "box " + i + " x");
				assertEquals(before.get(i).getMinY() + Network.NUDGE_STEP, after.get(i).getMinY(), 0.0001, "box " + i + " y");
				assertEquals(before.get(i).getWidth(), after.get(i).getWidth(), 0.0001);
			}
			assertEquals(before.get(2), after.get(2), "unselected box");
			assertEquals(selected, chart.selectedBoxIds(), "the moved boxes stay selected");
			assertEquals(modelBefore, snapshotTasks(tasks), "tasks, dates and links are unchanged");
			assertTrue(project.needsSaving());
			assertEquals("Move Network Diagram boxes", undo.getUndoName());
			assertNull(positions.getPosition(tasks.get(2).getUniqueId()));
			Map<Long, Position> positionsAfter = Map.copyOf(positions.getPositions());

			undo.undo();
			undo.undo();
			assertFalse(undo.canUndo(), "one undo step per key press");
			assertEquals(before, boxes(chart, project, tasks));
			assertEquals(positionsBefore, positions.getPositions(), "undo restores the automatic place of task 0");
			undo.redo();
			undo.redo();
			assertEquals(after, boxes(chart, project, tasks));
			assertEquals(positionsAfter, positions.getPositions());
			assertEquals(modelBefore, snapshotTasks(tasks));
		} finally {
			chart.cleanUp();
		}
	}

	@Test
	void wbsAndRbsGraphsHaveNoControlArrowMove() throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("xbs-nudge", undo), undo);
		project.initialize(false, false);
		SwingUtilities.invokeAndWait(() -> {
			Network xbs = new Xbs(project, "WBS");
			try {
				for (int key : new int[] { KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_UP, KeyEvent.VK_DOWN }) {
					Object binding = xbs.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(key, InputEvent.CTRL_DOWN_MASK));
					assertFalse(String.valueOf(binding).startsWith("network.nudge."));
				}
				assertFalse(xbs.nudgeSelectedBoxes(Network.NUDGE_STEP, 0));
				assertFalse(undo.canUndo());
			} finally {
				xbs.cleanUp();
			}
		});
	}

	/** Runs the action bound to Ctrl+key and reports whether any stored box position changed. */
	private static boolean press(PertChart chart, int key) {
		Object name = chart.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(key, InputEvent.CTRL_DOWN_MASK));
		assertNotNull(name, "Ctrl+arrow must be bound on the Network Diagram");
		Map<Long, Position> before = Map.copyOf(chart.getManualPositions());
		chart.getActionMap().get(name).actionPerformed(new ActionEvent(chart, ActionEvent.ACTION_PERFORMED, ""));
		return !before.equals(Map.copyOf(chart.getManualPositions()));
	}

	private static PertChart createChart(Project project, ReferenceNodeModelCache reference) {
		PertChart chart = new PertChart(project, "Network");
		chart.setBarStyles((BarStyles) Dictionary.get(BarStyles.category, "pert"));
		chart.setCache(NodeModelCacheFactory.getInstance().createFilteredCache(reference, "Network", null));
		chart.getCache().update();
		return chart;
	}

	private static void verifyNativeRoundTrip(Project project, List<NormalTask> tasks) throws Exception {
		var expected = project.findTransientDocumentState(PertManualPositions.class);
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, archive));
		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		Project reopened = reader.loadProject(new ByteArrayInputStream(archive.toByteArray()));
		try {
			var restored = reopened.findTransientDocumentState(PertManualPositions.class);
			assertNotNull(restored);
			for (NormalTask task : tasks) {
				var copy = reopened.getTasks().stream().filter(t -> task.getName().equals(t.getName())).findFirst().orElseThrow();
				assertEquals(expected.getPosition(task.getUniqueId()), restored.getPosition(copy.getUniqueId()), task.getName());
			}
		} finally {
			reopened.dispose();
		}
	}

	private static GraphicNode node(PertChart chart, Project project, NormalTask task) {
		return (GraphicNode) chart.getCache().getGraphicNode((Node) project.getTaskModel().search(task));
	}

	private static List<Rectangle2D> boxes(PertChart chart, Project project, List<NormalTask> tasks) {
		return tasks.stream().map(task -> node(chart, project, task).getPertShape().getBounds2D()).toList();
	}

	private static List<TaskState> snapshotTasks(List<NormalTask> tasks) {
		return tasks.stream().map(task -> new TaskState(task.getName(), task.getStart(), task.getEnd(),
			List.copyOf(task.getPredecessorList()), List.copyOf(task.getSuccessorList()))).toList();
	}

	private record TaskState(String name, long start, long end, List<?> predecessors, List<?> successors) { }
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.network;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.geom.Rectangle2D;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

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

class NetworkAlignTest {
	@Test
	void wbsAndRbsGraphsKeepLegacyNavigationAndNoBoxAlignment() throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("xbs-legacy-selection", undo), undo);
		project.initialize(false, false);
		SwingUtilities.invokeAndWait(() -> {
			Network xbs = new Xbs(project, "WBS");
			try {
				for (int modifiers : new int[] { 0, InputEvent.SHIFT_DOWN_MASK, InputEvent.CTRL_DOWN_MASK }) {
					Object binding = xbs.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, modifiers));
					assertFalse(String.valueOf(binding).startsWith("network.navigate."), "no PERT bindings on the XBS component");
				}
				assertFalse(xbs.supportsBoxSelection());
				assertFalse(xbs.canAlignSelectedBoxes());
				assertFalse(xbs.alignSelectedBoxes(NetworkBoxAlignment.LEFT));
				assertTrue(xbs.selectedBoxIds().isEmpty());
				assertFalse(undo.canUndo());
			} finally {
				xbs.cleanUp();
			}
		});
	}

	@ParameterizedTest
	@EnumSource(NetworkBoxAlignment.class)
	void unequalActualBoundsAlignAgainstEnvelopeOnOneAxis(NetworkBoxAlignment alignment) {
		var bounds = List.of(rect(10, 70, 50, 30), rect(100, 20, 30, 80), rect(180, 110, 100, 20));
		Map<Long, NetworkBoxAlignment.Box> selected = new LinkedHashMap<>();
		for (int i = 0; i < bounds.size(); i++) {
			// The persisted center can differ from a box's geometric center.
			selected.put((long) i, new NetworkBoxAlignment.Box(bounds.get(i), new Position(20 + 150 * i, 100 + 20 * i)));
		}
		Map<Long, Position> planned = alignment.plan(selected);
		double expected = switch (alignment) {
			case LEFT -> 10;
			case MIDDLE -> 75;
			case RIGHT -> 280;
			case TOP -> 20;
			case BOTTOM -> 130;
			case CENTER -> 145;
		};
		assertFalse(planned.isEmpty());
		selected.forEach((id, box) -> {
			Position center = box.manualCenter();
			Position actual = planned.getOrDefault(id, center);
			assertEquals(expected, coordinate(alignment, box.bounds()) + delta(alignment, center, actual), 0.0001);
			if (horizontal(alignment)) assertEquals(center.y(), actual.y(), 0.0001);
			else assertEquals(center.x(), actual.x(), 0.0001);
		});
	}

	@Test
	void stableSelectionSurvivesGraphNodeReplacementAndCombinesKeyboardWithControlClick() {
		Map<Long, Rectangle2D> first = Map.of(31L, rect(0, 0, 60, 50), 42L, rect(100, 0, 50, 50),
			7L, rect(0, 100, 50, 50));
		var selection = new NetworkBoxSelection();
		assertTrue(selection.move(first, NetworkBoxSelection.Direction.RIGHT, false));
		assertEquals(Set.of(31L), selection.ids(), "first arrow focuses the upper left box");
		assertTrue(selection.move(first, NetworkBoxSelection.Direction.RIGHT, true));
		assertEquals(Set.of(31L, 42L), selection.ids());
		assertTrue(selection.toggle(7L));
		Map<Long, Rectangle2D> rebuilt = Map.of(7L, rect(10, 110, 80, 20), 42L, rect(110, 10, 40, 40),
			31L, rect(5, 5, 70, 35));
		assertFalse(selection.retain(rebuilt.keySet()));
		assertEquals(Set.of(7L, 31L, 42L), selection.ids());
		assertTrue(selection.toggle(7L));
		assertTrue(selection.retain(Set.of(31L, 7L)), "the missing stable ID must not be reused for another box");
		assertEquals(Set.of(31L), selection.ids());
		assertTrue(selection.move(Map.of(31L, rebuilt.get(31L), 7L, rebuilt.get(7L)), NetworkBoxSelection.Direction.DOWN, false));
		assertEquals(Set.of(7L), selection.ids());
	}

	@ParameterizedTest
	@EnumSource(NetworkBoxAlignment.class)
	void threeSelectedBoxesAlignInActualLayoutWithSingleUndoRedo(NetworkBoxAlignment alignment) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("network-align-test", undo), undo);
		project.initialize(false, false);
		List<NormalTask> tasks = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			NormalTask task = project.createScriptedTask();
			task.setName("Network task " + i);
			project.connectTask(task);
			project.getTaskOutlines().addToAll(task, null);
			tasks.add(task);
		}
		var reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		try {
			SwingUtilities.invokeAndWait(() -> exerciseChart(alignment, project, undo, reference, tasks));
			if (alignment == NetworkBoxAlignment.LEFT) verifyNativeRoundTrip(project, tasks);
		} finally {
			reference.close();
		}
	}

	private static void exerciseChart(NetworkBoxAlignment alignment, Project project, DataFactoryUndoController undo,
			ReferenceNodeModelCache reference, List<NormalTask> tasks) {
		PertChart chart = createChart(project, reference);
		Network network = chart;
		boolean disposed = false;
		try {
			PertManualPositions positions = project.getOrCreateTransientDocumentState(PertManualPositions.class, PertManualPositions::new);
			positions.putPosition(tasks.get(1).getUniqueId(), new Position(650, 360));
			positions.putPosition(tasks.get(2).getUniqueId(), new Position(325, 560));
			positions.putPosition(tasks.get(3).getUniqueId(), new Position(750, 375));
			chart.relayout();
			List<TaskState> modelBefore = snapshotTasks(tasks);
			List<Rectangle2D> before = boxes(chart, project, tasks);
			Map<Long, Position> positionsBefore = Map.copyOf(positions.getPositions());
			undo.clear();
			project.markSaved();
			assertFalse(chart.canAlignSelectedBoxes());
			network.selectBox(node(chart, project, tasks.get(0)), false);
			assertFalse(chart.canAlignSelectedBoxes());
			assertFalse(chart.alignSelectedBoxes(alignment));
			assertFalse(undo.canUndo());
			assertFalse(project.needsSaving());
			network.selectBox(node(chart, project, tasks.get(1)), true);
			network.selectBox(node(chart, project, tasks.get(2)), true);
			assertTrue(chart.canAlignSelectedBoxes());
			project.setReadOnly(true);
			assertFalse(chart.canAlignSelectedBoxes());
			assertFalse(chart.alignSelectedBoxes(alignment));
			project.setReadOnly(false);
			assertTrue(chart.alignSelectedBoxes(alignment));
			List<Rectangle2D> after = boxes(chart, project, tasks);
			double expected = coordinate(alignment, before.get(0).createUnion(before.get(1)).createUnion(before.get(2)));
			for (int i = 0; i < 3; i++) {
				assertEquals(expected, coordinate(alignment, after.get(i)), 0.0001, "selected box " + i);
				assertEquals(horizontal(alignment) ? before.get(i).getMinY() : before.get(i).getMinX(),
					horizontal(alignment) ? after.get(i).getMinY() : after.get(i).getMinX(), 0.0001, "orthogonal axis");
			}
			assertEquals(before.get(3), after.get(3), "unselected box");
			assertTrue(project.needsSaving());
			assertEquals("Align Network Diagram boxes", undo.getUndoName());
			assertEquals(modelBefore, snapshotTasks(tasks));
			Map<Long, Position> positionsAfter = Map.copyOf(positions.getPositions());
			project.markSaved();
			assertFalse(chart.alignSelectedBoxes(alignment), "repeated alignment should be a no-op");
			assertFalse(project.needsSaving(), "no-op should leave the native file clean");
			undo.undo();
			assertEquals(before, boxes(chart, project, tasks));
			assertEquals(positionsBefore, positions.getPositions(), "one undo must also restore automatic placement");
			assertFalse(undo.canUndo(), "only one edit may be added for all moved boxes");
			undo.redo();
			assertEquals(after, boxes(chart, project, tasks));
			assertEquals(positionsAfter, positions.getPositions());
			assertEquals(modelBefore, snapshotTasks(tasks));
			if (alignment == NetworkBoxAlignment.LEFT) {
				// Language or workspace rebuild recreates the chart, but keeps the same project's Undo history.
				chart.cleanUp();
				disposed = true;
				PertChart replacement = createChart(project, reference);
				try {
					assertEquals(after, boxes(replacement, project, tasks));
					undo.undo();
					assertEquals(positionsBefore, positions.getPositions());
					assertEquals(before, boxes(replacement, project, tasks), "Undo must refresh the replacement chart");
					undo.redo();
					assertEquals(positionsAfter, positions.getPositions());
					assertEquals(after, boxes(replacement, project, tasks), "Redo must refresh the replacement chart");
				} finally {
					replacement.cleanUp();
				}
			}
		} finally {
			if (!disposed) chart.cleanUp();
		}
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

	private static Rectangle2D rect(double x, double y, double width, double height) {
		return new Rectangle2D.Double(x, y, width, height);
	}

	private static boolean horizontal(NetworkBoxAlignment alignment) {
		return alignment == NetworkBoxAlignment.LEFT || alignment == NetworkBoxAlignment.RIGHT || alignment == NetworkBoxAlignment.CENTER;
	}

	private static double delta(NetworkBoxAlignment alignment, Position before, Position after) {
		return horizontal(alignment) ? after.x() - before.x() : after.y() - before.y();
	}

	private static double coordinate(NetworkBoxAlignment alignment, Rectangle2D box) {
		return switch (alignment) {
			case LEFT -> box.getMinX();
			case MIDDLE -> box.getCenterY();
			case RIGHT -> box.getMaxX();
			case TOP -> box.getMinY();
			case BOTTOM -> box.getMaxY();
			case CENTER -> box.getCenterX();
		};
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.geom.Rectangle2D;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Dictionary;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.view.graph.GraphInteractor;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.pert.PertChart;
import com.microproject.ui.view.xbs.Xbs;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.BarStyles;
import com.microproject.view.network.PertManualPositions;
import com.microproject.view.network.PertManualPositions.Position;

/** Home/End box selection and Layout Related Tasks Now on the Network Diagram (#2851). */
class NetworkEdgeKeysAndRelatedLayoutTest {
	/** Left is task 0, right is task 2; top ties 1 and 4 (leftmost wins), bottom ties 3 and 5 (rightmost wins). */
	private static final Position[] PLACES = { new Position(100, 500), new Position(500, 100), new Position(1500, 500),
		new Position(300, 1100), new Position(900, 100), new Position(700, 1100) };
	private static final int CTRL = InputEvent.CTRL_DOWN_MASK;
	private static final int SHIFT = InputEvent.SHIFT_DOWN_MASK;

	@Test
	void homeAndEndSelectTheOutermostBoxWithoutDirtyingTheProject() throws Exception {
		run((project, undo, chart, tasks) -> {
			JViewport viewport = new JViewport();
			viewport.setView(chart);
			viewport.setSize(new Dimension(250, 200));
			chart.setSize(chart.getPreferredSize());
			assertEdge(chart, project, tasks, viewport, KeyEvent.VK_HOME, CTRL, 1);
			assertEdge(chart, project, tasks, viewport, KeyEvent.VK_END, CTRL, 5);
			assertEdge(chart, project, tasks, viewport, KeyEvent.VK_HOME, 0, 0);
			assertEdge(chart, project, tasks, viewport, KeyEvent.VK_END, 0, 2);
			assertFalse(undo.canUndo());
			assertFalse(project.needsSaving());
		});
	}

	@Test
	void shiftAddsTheOutermostBoxToTheSelection() throws Exception {
		run((project, undo, chart, tasks) -> {
			((Network) chart).selectBox(node(chart, project, tasks.get(4)), false);
			press(chart, KeyEvent.VK_HOME, CTRL | SHIFT);
			assertEquals(ids(tasks, 4, 1), chart.selectedBoxIds());
			press(chart, KeyEvent.VK_END, CTRL | SHIFT);
			assertEquals(ids(tasks, 4, 1, 5), chart.selectedBoxIds());
			press(chart, KeyEvent.VK_HOME, SHIFT);
			assertEquals(ids(tasks, 4, 1, 5, 0), chart.selectedBoxIds());
			press(chart, KeyEvent.VK_END, SHIFT);
			assertEquals(ids(tasks, 4, 1, 5, 0, 2), chart.selectedBoxIds());
			assertFalse(undo.canUndo());
			assertFalse(project.needsSaving());
		});
	}

	@Test
	void layoutRelatedTasksResetsDirectSuccessorsAndAllSubtasksAsOneUndoStep() throws Exception {
		run((project, undo, chart, tasks) -> {
			PertManualPositions positions = project.findTransientDocumentState(PertManualPositions.class);
			Map<Long, Position> before = Map.copyOf(positions.getPositions());
			// Focused task 0: subtask 1, nested subtask 2, direct successor 3; 4 follows 3 only; 5 is unrelated.
			((Network) chart).selectBox(node(chart, project, tasks.get(0)), false);
			assertTrue(chart.layoutRelatedTasks());
			Map<Long, Position> after = Map.copyOf(positions.getPositions());
			assertEquals(ids(tasks, 0, 4, 5), after.keySet());
			after.forEach((id, place) -> assertEquals(before.get(id), place));
			for (int i : new int[] { 1, 2, 3 }) {
				assertFalse(PLACES[i].y() == node(chart, project, tasks.get(i)).getPertShape().getBounds2D().getCenterY()
					&& PLACES[i].x() == node(chart, project, tasks.get(i)).getPertShape().getBounds2D().getCenterX(),
					"box " + i + " returned to the automatic layout");
			}
			assertEquals("Layout Related Tasks Now", undo.getUndoName());
			assertTrue(project.needsSaving());

			assertFalse(chart.layoutRelatedTasks(), "nothing left in range");
			undo.undo();
			assertFalse(undo.canUndo(), "one undo step, and the no-op added none");
			assertEquals(before, positions.getPositions());
			undo.redo();
			assertEquals(after, positions.getPositions());
			verifyNativeRoundTrip(project, tasks, after);
		});
	}

	@Test
	void layoutRelatedTasksDoesNothingWhenReadOnlyOrWithoutManualPositionsInRange() throws Exception {
		run((project, undo, chart, tasks) -> {
			PertManualPositions positions = project.findTransientDocumentState(PertManualPositions.class);
			Map<Long, Position> before = Map.copyOf(positions.getPositions());
			assertFalse(chart.layoutRelatedTasks(), "no focused task");
			((Network) chart).selectBox(node(chart, project, tasks.get(5)), false);
			assertFalse(chart.canLayoutRelatedTasks(), "task 5 has no successors or subtasks");
			assertFalse(chart.layoutRelatedTasks());
			((Network) chart).selectBox(node(chart, project, tasks.get(0)), false);
			project.setReadOnly(true);
			assertFalse(chart.canLayoutRelatedTasks());
			assertFalse(chart.layoutRelatedTasks());
			assertEquals(before, positions.getPositions());
			assertFalse(undo.canUndo());
			assertFalse(project.needsSaving());
		});
	}

	@Test
	void contextMenuFocusesTheClickedBoxAndExistsOnlyOnTheNetworkDiagram() throws Exception {
		run((project, undo, chart, tasks) -> {
			NetworkInteractor interactor = new NetworkInteractor((NetworkUI) chart.getUI());
			Network xbs = new Xbs(project, "WBS");
			try {
				Field popup = GraphInteractor.class.getDeclaredField("popup");
				popup.setAccessible(true);
				assertNull(popup.get(new NetworkInteractor((NetworkUI) xbs.getUI())));
				NetworkPopupMenu menu = (NetworkPopupMenu) popup.get(interactor);
				assertNotNull(menu);
				((Network) chart).selectBox(node(chart, project, tasks.get(5)), false);
				Rectangle2D box = node(chart, project, tasks.get(0)).getPertShape().getBounds2D();
				menu.focusBoxAt((int) box.getCenterX(), (int) box.getCenterY());
				assertEquals(ids(tasks, 0), chart.selectedBoxIds());
				menu.init();
				JMenuItem item = (JMenuItem) menu.getComponent(0);
				assertTrue(item.isEnabled());
				item.doClick(0);
				assertEquals(ids(tasks, 0, 4, 5),
					project.findTransientDocumentState(PertManualPositions.class).getPositions().keySet());
				menu.init();
				assertFalse(((JMenuItem) menu.getComponent(0)).isEnabled());
			} finally {
				interactor.dispose();
				xbs.cleanUp();
			}
		});
	}

	private static void assertEdge(PertChart chart, Project project, List<NormalTask> tasks, JViewport viewport, int key,
			int modifiers, int expected) {
		((Network) chart).selectBox(node(chart, project, tasks.get(expected == 5 ? 4 : 5)), false);
		viewport.setViewPosition(new java.awt.Point());
		press(chart, key, modifiers);
		assertEquals(ids(tasks, expected), chart.selectedBoxIds());
		Rectangle box = node(chart, project, tasks.get(expected)).getPertShape().getBounds();
		assertTrue(viewport.getViewRect().intersects(box), "the selected box is scrolled into view");
	}

	private static void press(PertChart chart, int key, int modifiers) {
		Object name = chart.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(key, modifiers));
		assertNotNull(name, "the key must be bound on the Network Diagram");
		chart.getActionMap().get(name).actionPerformed(new ActionEvent(chart, ActionEvent.ACTION_PERFORMED, ""));
	}

	private static Set<Long> ids(List<NormalTask> tasks, int... indexes) {
		var ids = new java.util.HashSet<Long>();
		for (int index : indexes) ids.add(tasks.get(index).getUniqueId());
		return ids;
	}

	private static GraphicNode node(PertChart chart, Project project, NormalTask task) {
		return (GraphicNode) chart.getCache().getGraphicNode((Node) project.getTaskModel().search(task));
	}

	private interface Exercise {
		void run(Project project, DataFactoryUndoController undo, PertChart chart, List<NormalTask> tasks) throws Exception;
	}

	private static void run(Exercise exercise) throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("network-related-layout", undo), undo);
		project.initialize(false, false);
		List<NormalTask> tasks = new ArrayList<>();
		for (int i = 0; i < PLACES.length; i++) {
			NormalTask task = project.createScriptedTask();
			task.setName("Related task " + i);
			project.connectTask(task);
			project.getTaskOutlines().addToAll(task, null);
			tasks.add(task);
		}
		NodeModel model = project.getTaskModel();
		// Deepest first: task 2 goes under task 1, which then moves under task 0 with it.
		model.indent(List.of((Node) model.search(tasks.get(2))), 1, NodeModel.NORMAL);
		model.indent(List.of((Node) model.search(tasks.get(1))), 1, NodeModel.NORMAL);
		assertEquals(tasks.get(1), tasks.get(2).getWbsParentTask());
		assertEquals(tasks.get(0), tasks.get(1).getWbsParentTask());
		DependencyService.getInstance().newDependency(tasks.get(0), tasks.get(3), DependencyType.FS, 0L, null);
		DependencyService.getInstance().newDependency(tasks.get(3), tasks.get(4), DependencyType.FS, 0L, null);
		ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project, model);
		try {
			Exception[] failure = new Exception[1];
			SwingUtilities.invokeAndWait(() -> {
				PertChart chart = new PertChart(project, "Network");
				chart.setBarStyles((BarStyles) Dictionary.get(BarStyles.category, "pert"));
				chart.setCache(NodeModelCacheFactory.getInstance().createFilteredCache(reference, "Network", null));
				chart.getCache().update();
				try {
					PertManualPositions positions = project.getOrCreateTransientDocumentState(PertManualPositions.class,
						PertManualPositions::new);
					for (int i = 0; i < PLACES.length; i++) positions.putPosition(tasks.get(i).getUniqueId(), PLACES[i]);
					chart.relayout();
					chart.updateSize();
					undo.clear();
					project.markSaved();
					exercise.run(project, undo, chart, tasks);
				} catch (Exception e) {
					failure[0] = e;
				} finally {
					chart.cleanUp();
				}
			});
			if (failure[0] != null) throw failure[0];
		} finally {
			reference.close();
		}
	}

	private static void verifyNativeRoundTrip(Project project, List<NormalTask> tasks, Map<Long, Position> expected)
			throws Exception {
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, archive));
		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		Project reopened = reader.loadProject(new ByteArrayInputStream(archive.toByteArray()));
		try {
			var restored = reopened.findTransientDocumentState(PertManualPositions.class);
			assertNotNull(restored);
			assertEquals(expected.size(), restored.getPositions().size());
			for (NormalTask task : tasks) {
				var copy = reopened.getTasks().stream().filter(t -> task.getName().equals(t.getName())).findFirst().orElseThrow();
				assertEquals(expected.get(task.getUniqueId()), restored.getPosition(copy.getUniqueId()), task.getName());
			}
		} finally {
			reopened.dispose();
		}
	}
}

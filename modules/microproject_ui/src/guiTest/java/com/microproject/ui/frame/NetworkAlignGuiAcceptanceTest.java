/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onScreen;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.stream.IntStream;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.ui.ribbon.RibbonController;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiJourney.InputMechanism;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.network.Network;
import com.microproject.ui.view.pert.PertChart;
import com.microproject.ui.view.views.PertView;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;
import com.microproject.view.network.PertManualPositions;
import com.microproject.view.network.PertManualPositions.Position;

class NetworkAlignGuiAcceptanceTest {
	@Test
	@GuiJourney(InputMechanism.NETWORK_BOX_MULTI_ALIGN)
	void robotControlClickHighlightsBothBoxesThenRibbonAlignsLeft() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required for Network Align");
		boolean previousRibbon = Environment.isRibbonUI();
		boolean previousLook = Environment.isNewLook();
		MainRibbonFrame[] frameHolder = new MainRibbonFrame[1];
		GraphicManager[] managerHolder = new GraphicManager[1];
		try {
			Environment.setRibbonUI(true);
			Environment.setNewLook(true);
			var undo = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("network-align-robot", undo), undo);
			project.initialize(false, false);
			List<NormalTask> tasks = IntStream.range(0, 3).mapToObj(index -> {
				NormalTask task = project.createScriptedTask();
				task.setName("Network box " + (index + 1));
				project.connectTask(task);
				project.getTaskOutlines().addToAll(task, null);
				return task;
			}).toList();
			var manual = project.getOrCreateTransientDocumentState(PertManualPositions.class, PertManualPositions::new);
			manual.putPosition(tasks.get(0).getUniqueId(), new Position(210, 130));
			manual.putPosition(tasks.get(1).getUniqueId(), new Position(500, 230));
			manual.putPosition(tasks.get(2).getUniqueId(), new Position(775, 335));
			undo.clear();
			SwingUtilities.invokeAndWait(() -> {
				MainRibbonFrame window = new MainRibbonFrame("microProject — Network Align #1289", null);
				frameHolder[0] = window;
				GraphicManager manager = new GraphicManager(window);
				managerHolder[0] = manager;
				window.setGraphicManager(manager);
				manager.initView();
				findRibbon(window).setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
				manager.addProjectFrame(project);
				window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
				window.setSize(1550, 700);
				window.setLocation(30, 30);
				window.setVisible(true);
				window.toFront();
				window.requestFocus();
			});
			var window = frameHolder[0];
			var manager = managerHolder[0];
			var robot = new GuiRobot();
			robot.setAutoDelay(45);
			ResourceBundle labels = ResourceBundle.getBundle("com.microproject.ui.menu.menu");
			click(robot, screenBounds(GuiAcceptanceSupport.findShowingButtonByText(window, labels.getString("ViewRibbonTask.title"))));
			click(robot, screenBounds(RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonNetwork")));
			GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame().getActiveTopView() instanceof PertView),
				"physical Network ribbon route did not activate the diagram");
			PertView view = onEdt(() -> (PertView) manager.getCurrentFrame().getActiveTopView());
			PertChart chart = onEdt(() -> (PertChart) view.getViewport().getView());
			click(robot, screenBounds(GuiAcceptanceSupport.findShowingButtonByText(window, labels.getString("NetworkFormat.contextualTitle"))));
			AbstractButton menu = RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonNetworkAlignMenu");
			JPopupMenu popup = onEdt(() -> (JPopupMenu) menu.getClientProperty("MicroProject.ribbon.controlMenu"));
			assertNotNull(popup, "Align must be a real six-item ribbon menu");
			List<JMenuItem> items = onEdt(() -> java.util.Arrays.stream(popup.getComponents())
				.map(JMenuItem.class::cast).toList());
			assertEquals(List.of("Left", "Middle", "Right", "Top", "Bottom", "Center").stream()
				.map(axis -> "RibbonNetworkAlign" + axis).toList(), items.stream().map(JMenuItem::getActionCommand).toList());
			assertEquals(labels.getString("RibbonNetworkAlignMenu.text"), onEdt(menu::getText));
			assertFalse(onEdt(menu::isEnabled));
			assertTrue(onEdt(() -> items.stream().noneMatch(JMenuItem::isEnabled)));
			GuiAcceptanceSupport.await(() -> onEdt(() -> chart.isShowing() && node(chart, project, tasks.get(2)).getPertShape() != null),
				"Network boxes not rendered");

			Rectangle first = boxScreenBounds(chart, project, tasks.get(0));
			Rectangle second = boxScreenBounds(chart, project, tasks.get(1));
			Rectangle third = boxScreenBounds(chart, project, tasks.get(2));
			BufferedImage firstUnselected = robot.createScreenCapture(topEdge(first));
			BufferedImage secondUnselected = robot.createScreenCapture(topEdge(second));
			click(robot, first);
			assertEquals(Set.of(tasks.get(0).getUniqueId()), onEdt(chart::selectedBoxIds));
			assertFalse(onEdt(menu::isEnabled));
			assertTrue(onEdt(() -> items.stream().noneMatch(JMenuItem::isEnabled)));
			hold(robot, KeyEvent.VK_SHIFT, () -> press(robot, KeyEvent.VK_RIGHT));
			Set<Long> pair = Set.of(tasks.get(0).getUniqueId(), tasks.get(1).getUniqueId());
			GuiAcceptanceSupport.await(() -> onEdt(chart::selectedBoxIds).equals(pair), "Shift+Right did not extend the mouse selection");
			hold(robot, KeyEvent.VK_CONTROL, () -> click(robot, second));
			assertEquals(Set.of(tasks.get(0).getUniqueId()), onEdt(chart::selectedBoxIds), "Ctrl+click should deselect an existing box");
			hold(robot, KeyEvent.VK_CONTROL, () -> click(robot, second));
			assertEquals(pair, onEdt(chart::selectedBoxIds));
			assertTrue(changedPixels(firstUnselected, robot.createScreenCapture(topEdge(first))) >= 20, "selected first box needs a visible outline");
			assertTrue(changedPixels(secondUnselected, robot.createScreenCapture(topEdge(second))) >= 20, "selected second box needs a visible outline");
			assertTrue(onEdt(menu::isEnabled));
			assertTrue(onEdt(() -> items.stream().allMatch(JMenuItem::isEnabled)));
			click(robot, screenBounds(menu));
			GuiAcceptanceSupport.await(() -> onEdt(popup::isShowing), "physical Align menu click did not open the popup");
			assertEquals(labels.getString("RibbonNetworkAlignLeft.text"), onEdt(items.getFirst()::getText));
			capture(robot, window, "align-menu-selection.png");
			click(robot, screenBounds(items.getFirst()));
			GuiAcceptanceSupport.await(() -> {
				Rectangle moved = boxScreenBounds(chart, project, tasks.get(1));
				return first.x == moved.x && second.y == moved.y;
			}, "physical Align Left did not visibly align the selected boxes");
			assertEquals(third, boxScreenBounds(chart, project, tasks.get(2)), "the unselected box must not move");
			assertEquals("Align Network Diagram boxes", onEdt(undo::getUndoName));
			capture(robot, window, "aligned-left.png");

			// #2188: Ctrl+Right moves the selected boxes through the same position store, keeps the selection and is one Undo step.
			Rectangle alignedFirst = boxScreenBounds(chart, project, tasks.get(0));
			Rectangle alignedSecond = boxScreenBounds(chart, project, tasks.get(1));
			double logicalBefore = onEdt(() -> node(chart, project, tasks.get(0)).getPertShape().getBounds2D().getMinX());
			onEdt(chart::requestFocusInWindow);
			GuiAcceptanceSupport.await(() -> onEdt(chart::isFocusOwner), "Network Diagram did not take keyboard focus");
			hold(robot, KeyEvent.VK_CONTROL, () -> press(robot, KeyEvent.VK_RIGHT));
			GuiAcceptanceSupport.await(() -> boxScreenBounds(chart, project, tasks.get(0)).x > alignedFirst.x,
				"physical Ctrl+Right did not move the selected boxes");
			assertEquals(logicalBefore + Network.NUDGE_STEP,
				onEdt(() -> node(chart, project, tasks.get(0)).getPertShape().getBounds2D().getMinX()), 0.0001);
			Rectangle nudgedSecond = boxScreenBounds(chart, project, tasks.get(1));
			assertEquals(alignedSecond.y, nudgedSecond.y, "Ctrl+Right must not move boxes vertically");
			assertEquals(boxScreenBounds(chart, project, tasks.get(0)).x - alignedFirst.x, nudgedSecond.x - alignedSecond.x);
			assertEquals(third, boxScreenBounds(chart, project, tasks.get(2)), "the unselected box must not move");
			assertEquals(pair, onEdt(chart::selectedBoxIds), "Ctrl+Right must keep the selection");
			assertEquals("Move Network Diagram boxes", onEdt(undo::getUndoName));
			capture(robot, window, "ctrl-right-moved.png");
			SwingUtilities.invokeAndWait(undo::undo);
			GuiAcceptanceSupport.await(() -> boxScreenBounds(chart, project, tasks.get(0)).equals(alignedFirst),
				"Undo did not put the boxes back");
			assertEquals(alignedSecond, boxScreenBounds(chart, project, tasks.get(1)));
			SwingUtilities.invokeAndWait(undo::redo);
			GuiAcceptanceSupport.await(() -> boxScreenBounds(chart, project, tasks.get(1)).equals(nudgedSecond),
				"Redo did not move the boxes again");
		} finally {
			SwingUtilities.invokeAndWait(() -> {
				if (managerHolder[0] != null) managerHolder[0].cleanUp();
				if (frameHolder[0] != null) frameHolder[0].dispose();
			});
			Environment.setRibbonUI(previousRibbon);
			Environment.setNewLook(previousLook);
		}
	}

	private static Rectangle boxScreenBounds(PertChart chart, Project project, NormalTask task) {
		Point origin = onScreen(chart);
		Rectangle box = onEdt(() -> {
			return chart.scale(node(chart, project, task).getPertShape()).getBounds();
		});
		box.translate(origin.x, origin.y);
		return box;
	}

	private static GraphicNode node(PertChart chart, Project project, NormalTask task) {
		return (GraphicNode) chart.getCache().getGraphicNode((Node) project.getTaskModel().search(task));
	}

	private static Rectangle topEdge(Rectangle box) {
		return new Rectangle(box.x + 10, box.y - 2, box.width - 20, 5);
	}

	private static int changedPixels(BufferedImage a, BufferedImage b) {
		int changed = 0;
		for (int y = 0; y < a.getHeight(); y++) {
			for (int x = 0; x < a.getWidth(); x++) {
				if (a.getRGB(x, y) != b.getRGB(x, y)) changed++;
			}
		}
		return changed;
	}

	private static void press(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
		robot.waitForIdle();
	}

	private static void hold(Robot robot, int key, Runnable action) {
		robot.keyPress(key);
		try {
			action.run();
		} finally {
			robot.keyRelease(key);
			robot.waitForIdle();
		}
	}

	private static void capture(Robot robot, MainRibbonFrame window, String file) throws Exception {
		Path output = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/reports/guiTest-artifacts"), "issue-1289", file);
		Files.createDirectories(output.getParent());
		ImageIO.write(robot.createScreenCapture(screenBounds(window)), "png", output.toFile());
	}

	private static RibbonController findRibbon(Container container) {
		for (Component component : container.getComponents()) {
			if (component instanceof RibbonController controller) return controller;
			if (component instanceof Container child) {
				RibbonController controller = findRibbon(child);
				if (controller != null) return controller;
			}
		}
		return null;
	}
}

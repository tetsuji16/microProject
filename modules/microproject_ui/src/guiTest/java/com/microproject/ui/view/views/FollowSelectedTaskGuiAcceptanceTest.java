/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.view.gantt.GanttUI;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.undo.DataFactoryUndoController;

/** The Follow Selected Task check box: table selections move the chart, chart clicks do not. */
class FollowSelectedTaskGuiAcceptanceTest {
	private final GlobalPreferences preferences = new GlobalPreferences();
	private boolean previousFollow;
	private MainRibbonFrame window;
	private GraphicManager manager;
	private GanttView view;

	@BeforeEach
	void switchOff() {
		previousFollow = preferences.isFollowSelectedTask();
		preferences.setFollowSelectedTask(false);
	}

	@AfterEach
	void close() throws Exception {
		preferences.setFollowSelectedTask(previousFollow);
		SwingUtilities.invokeAndWait(() -> {
			if (window != null) window.dispose();
			if (manager != null) manager.cleanUp();
		});
	}

	@Test
	void tableSelectionMovesTheChartOnlyWhileTheCheckBoxIsOnAndBarClicksNeverDo() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("follow-selection", undo), undo);
		project.initialize(false, false);
		var first = task(project, "First", 2);
		var middle = task(project, "Middle", 300);
		var last = task(project, "Last", 2);
		DependencyService.getInstance().newDependency(first, middle, DependencyType.FS, 0L, project);
		DependencyService.getInstance().newDependency(middle, last, DependencyType.FS, 0L, project);
		project.recalculate();
		var dates = dates(first, middle, last);

		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("Follow selected task", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			var document = manager.addProjectFrame(project);
			window.setBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
			window.setVisible(true);
			document.activateGanttView();
			view = (GanttView) document.getActiveTopView();
		});
		var robot = new GuiRobot();
		GuiAcceptanceSupport.activateAndAwaitRenderedWindow(window, window.getContentPane(), robot, true,
				"follow selection window");
		var sheet = view.getSpreadSheet();
		SwingUtilities.invokeAndWait(() -> {
			for (int i = 0; i < 8; i++) view.zoomIn();
			sheet.changeSelection(0, 1, false, false);
			view.scrollToTask();
			sheet.requestFocusInWindow();
		});
		GuiAcceptanceSupport.await(() -> focused(sheet) && visible(first) && !visible(last), "chart at the first task");
		int scale = onEdt(() -> view.getScale());

		// Off: walking down the table leaves the chart alone.
		Placement before = placement();
		press(robot, KeyEvent.VK_DOWN);
		press(robot, KeyEvent.VK_DOWN);
		GuiAcceptanceSupport.await(() -> sheet.getSelectedRow() == 2, "last task selected");
		settle(robot);
		assertEquals(before, placement(), "the chart must not move while the option is off");

		// Switching it on shows the current selection at the same scale.
		clickCheckBox(robot);
		GuiAcceptanceSupport.await(() -> visible(last), "switching on must show the selected task");
		assertTrue(preferences.isFollowSelectedTask());
		assertEquals(scale, onEdt(() -> view.getScale()), "a task that fits must not change the scale");

		SwingUtilities.invokeAndWait(sheet::requestFocusInWindow);
		GuiAcceptanceSupport.await(() -> focused(sheet), "table focus");
		press(robot, KeyEvent.VK_UP);
		press(robot, KeyEvent.VK_UP);
		GuiAcceptanceSupport.await(() -> sheet.getSelectedRow() == 0 && visible(first), "first task must scroll into view");
		assertEquals(scale, onEdt(() -> view.getScale()), "passing over the long task quickly must not zoom out");

		// A bar cut off by the edge of the chart stays there when it is clicked.
		before = placement();
		robot.mouseMove(barPoint(middle).x, barPoint(middle).y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.await(() -> sheet.getSelectedRow() == 1, "bar click must select its row");
		settle(robot);
		assertEquals(before, placement(), "a bar click must not move the chart");

		// The same task chosen in the table does not fit, so the scale becomes coarser.
		SwingUtilities.invokeAndWait(sheet::requestFocusInWindow);
		GuiAcceptanceSupport.await(() -> focused(sheet), "table focus");
		press(robot, KeyEvent.VK_UP);
		GuiAcceptanceSupport.await(() -> sheet.getSelectedRow() == 0, "first task selected");
		press(robot, KeyEvent.VK_DOWN);
		GuiAcceptanceSupport.await(() -> visible(middle), "the long task must fit after zooming out");
		assertTrue(onEdt(() -> view.getScale()) > scale);
		assertTrue(onEdt(() -> manager.getAction(MenuActionConstants.ACTION_ZOOM_IN).isEnabled()),
				"the ribbon must know that the chart is no longer at the finest scale");

		// The short task fits the scale chosen before, so that scale comes back.
		press(robot, KeyEvent.VK_UP);
		GuiAcceptanceSupport.await(() -> view.getScale() == scale && visible(first),
				"a short task must bring back the scale used before the long one");

		// Extending the selection downwards follows its moving end, not its first row.
		robot.keyPress(KeyEvent.VK_SHIFT);
		press(robot, KeyEvent.VK_DOWN);
		press(robot, KeyEvent.VK_DOWN);
		robot.keyRelease(KeyEvent.VK_SHIFT);
		GuiAcceptanceSupport.await(() -> sheet.getSelectedRowCount() == 3 && visible(last),
				"the task selected last must be shown");
		assertEquals(scale, onEdt(() -> view.getScale()));

		// A scale the user sets by hand is kept, even when it equals the one following had chosen.
		press(robot, KeyEvent.VK_UP);
		GuiAcceptanceSupport.await(() -> sheet.getSelectedRowCount() == 1 && sheet.getSelectedRow() == 1
				&& visible(middle), "the long task selected again");
		int chosen = onEdt(() -> view.getScale());
		SwingUtilities.invokeAndWait(() -> {
			view.zoomOut();
			view.zoomIn();
		});
		press(robot, KeyEvent.VK_UP);
		GuiAcceptanceSupport.await(() -> sheet.getSelectedRow() == 0, "first task selected again");
		settle(robot);
		assertEquals(chosen, onEdt(() -> view.getScale()), "following must not undo a scale set by hand");

		clickCheckBox(robot);
		GuiAcceptanceSupport.await(() -> !preferences.isFollowSelectedTask(), "switched off again");
		assertEquals(dates, dates(first, middle, last), "following must not change the schedule");
		assertFalse(project.isReadOnly());
	}

	private record Placement(int x, int scale) {
	}

	private Placement placement() throws Exception {
		return onEdt(() -> new Placement(view.ganttScrollPane.getViewport().getViewPosition().x, view.getScale()));
	}

	private boolean visible(NormalTask task) {
		var range = view.getVisibleDateRange();
		return range.start() <= task.getStart() && task.getEnd() <= range.end();
	}

	private void clickCheckBox(Robot robot) throws Exception {
		String tab = ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title");
		java.awt.Component tabButton = GuiAcceptanceSupport.findShowingButtonByText(window.getRibbonPanel(), tab);
		click(robot, tabButton);
		GuiAcceptanceSupport.await(() -> {
			try {
				return onEdt(() -> "ViewRibbonTask".equals(
						((com.microproject.ui.ribbon.ModernRibbonPanel) window.getRibbonPanel()).getSelectedTabId())
						&& tabButton.isShowing() && ((javax.swing.AbstractButton) tabButton).isSelected());
			} catch (Exception failure) {
				throw new AssertionError(failure);
			}
		}, "the View ribbon tab did not become selected after a click");
		GuiAcceptanceSupport.awaitLaidOut(window, "the View ribbon did not lay out after its tab became selected",
				window.getRibbonPanel());
		click(robot, RibbonGuiSupport.findVisibleOrExpand(robot, window.getRibbonPanel(), "RibbonFollowSelectedTask"));
	}

	/** A point on the visible part of the task's bar, in screen coordinates. */
	private Point barPoint(NormalTask task) throws Exception {
		return onEdt(() -> {
			var gantt = view.getGantt();
			var ui = (GanttUI) gantt.getUI();
			for (int row = 0; row < gantt.getCache().getSize(); row++) {
				if (!(gantt.getCache().getElementAt(row) instanceof GraphicNode node)
						|| node.getNode().getImpl() != task) continue;
				var shape = ui.getGanttRenderer().barShapeFor(node);
				var visible = gantt.getVisibleRect();
				double left = Math.max(visible.x, gantt.getCoord().toX(task.getStart()));
				double right = Math.min(visible.getMaxX(), gantt.getCoord().toX(task.getEnd()));
				var point = new Point((int) ((left + right) / 2),
						(int) Math.round(ui.getBarY(row) + shape.offset() + shape.height() / 2));
				SwingUtilities.convertPointToScreen(point, gantt);
				return point;
			}
			throw new AssertionError("no bar for " + task);
		});
	}

	private static NormalTask task(Project project, String name, int days) {
		var task = project.createScriptedTask();
		task.setName(name);
		task.setDuration(days * CalendarOption.getInstance().getMillisPerDay());
		return task;
	}

	private static List<Long> dates(NormalTask... tasks) {
		return java.util.Arrays.stream(tasks).flatMap(task -> java.util.stream.Stream.of(task.getStart(), task.getEnd())).toList();
	}

	/** Waits past the settle time, so that a wrong movement would have happened. */
	private static void settle(Robot robot) throws Exception {
		robot.delay(SelectionFollowTrigger.SETTLE_MILLIS * 3);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "selection follow settle time");
	}

	private static void press(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
	}

	private static void click(Robot robot, Component component) throws Exception {
		Point point = onEdt(() -> {
			var location = component.getLocationOnScreen();
			return new Point(location.x + component.getWidth() / 2, location.y + component.getHeight() / 2);
		});
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static boolean focused(Component component) {
		return KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() == component;
	}

	private static <T> T onEdt(Callable<T> callable) throws Exception {
		var task = new FutureTask<>(callable);
		SwingUtilities.invokeAndWait(task);
		return task.get();
	}
}

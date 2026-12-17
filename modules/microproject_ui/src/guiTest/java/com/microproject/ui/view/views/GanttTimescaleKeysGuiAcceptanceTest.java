/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Robot;
import java.awt.event.KeyEvent;
import java.util.List;

import javax.swing.SwingUtilities;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.undo.DataFactoryUndoController;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GanttTimescaleKeysGuiAcceptanceTest {
	@Test
	void altKeysScrollTheProjectTimescaleFromChartAndSheetButNotTheTaskSheetView() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("keyboard-timescale", undo), undo);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		task.setName("Long timeline navigation");
		task.setDuration(300L * CalendarOption.getInstance().getMillisPerDay());
		project.recalculate();
		MainRibbonFrame[] window = new MainRibbonFrame[1];
		GraphicManager[] manager = new GraphicManager[1];
		DocumentFrame[] document = new DocumentFrame[1];
		GanttView[] view = new GanttView[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				window[0] = new MainRibbonFrame("Timescale shortcuts", null);
				manager[0] = new GraphicManager(window[0]);
				window[0].setGraphicManager(manager[0]);
				manager[0].initView();
				document[0] = manager[0].addProjectFrame(project);
				window[0].setBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
				window[0].setVisible(true);
				document[0].activateGanttView();
				view[0] = (GanttView) document[0].getActiveTopView();
			});
			var robot = new GuiRobot();
			GuiAcceptanceSupport.activateAndAwaitRenderedWindow(window[0], window[0].getContentPane(), robot,
				true, "Gantt keyboard");
			GanttView ganttView = view[0];
			var graph = ganttView.getGantt();
			var sheet = ganttView.getSpreadSheet();
			var pane = ganttView.ganttScrollPane;
			var viewport = pane.getViewport();
			SwingUtilities.invokeAndWait(() -> {
				for (int i = 0; i < 8; i++) ganttView.zoomIn();
				graph.requestFocusInWindow();
			});
			GuiAcceptanceSupport.await(() -> focused(graph)
				&& ganttView.coord.toX(project.getEnd()) - ganttView.coord.toX(project.getStart())
				> 3.0 * viewport.getExtentSize().width, "chart focus and scrollable project range");
			var dateBefore = List.of(project.getStart(), project.getEnd(), task.getStart(), task.getEnd());
			int y = viewport.getViewPosition().y;
			alt(robot, KeyEvent.VK_HOME);
			GuiAcceptanceSupport.await(() -> Math.abs(viewport.getViewPosition().x
				- ganttView.coord.toX(project.getStart())) <= 1, "Alt+Home must expose project start");
			int startX = viewport.getViewPosition().x;
			int extent = viewport.getExtentSize().width;
			int unit = pane.getHorizontalScrollBar().getUnitIncrement(1);
			alt(robot, KeyEvent.VK_RIGHT);
			GuiAcceptanceSupport.await(() -> viewport.getViewPosition().x == startX + unit, "Alt+Right unit");
			alt(robot, KeyEvent.VK_LEFT);
			GuiAcceptanceSupport.await(() -> viewport.getViewPosition().x == startX, "Alt+Left unit");
			alt(robot, KeyEvent.VK_PAGE_DOWN);
			GuiAcceptanceSupport.await(() -> viewport.getViewPosition().x == startX + extent, "Alt+PageDown extent");
			alt(robot, KeyEvent.VK_PAGE_UP);
			GuiAcceptanceSupport.await(() -> viewport.getViewPosition().x == startX, "Alt+PageUp extent");
			SwingUtilities.invokeAndWait(sheet::requestFocusInWindow);
			GuiAcceptanceSupport.await(() -> focused(sheet), "task table focus");
			int[] selected = sheet.getSelectedRows();
			alt(robot, KeyEvent.VK_END);
			GuiAcceptanceSupport.await(() -> Math.abs(viewport.getViewPosition().x + extent
				- ganttView.coord.toX(project.getEnd())) <= 1, "Alt+End must expose project finish");
			assertEquals(y, viewport.getViewPosition().y);
			assertArrayEquals(selected, sheet.getSelectedRows());
			assertEquals(dateBefore, List.of(project.getStart(), project.getEnd(), task.getStart(), task.getEnd()));

			SwingUtilities.invokeAndWait(() -> {
				document[0].activateTaskSheetView();
				sheet.requestFocusInWindow();
			});
			GuiAcceptanceSupport.await(() -> ganttView.isTaskSheet() && focused(sheet), "task-sheet-only focus");
			int hiddenX = viewport.getViewPosition().x;
			alt(robot, KeyEvent.VK_HOME);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "disabled hidden Gantt shortcuts");
			assertEquals(hiddenX, viewport.getViewPosition().x);
		} finally {
			SwingUtilities.invokeAndWait(() -> {
				if (window[0] != null) window[0].dispose();
				if (manager[0] != null) manager[0].cleanUp();
			});
		}
	}

	private static boolean focused(java.awt.Component component) {
		return KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() == component;
	}

	private static void alt(Robot robot, int key) {
		robot.keyPress(KeyEvent.VK_ALT);
		try {
			robot.keyPress(key);
			robot.keyRelease(key);
		} finally {
			robot.keyRelease(KeyEvent.VK_ALT);
		}
	}
}

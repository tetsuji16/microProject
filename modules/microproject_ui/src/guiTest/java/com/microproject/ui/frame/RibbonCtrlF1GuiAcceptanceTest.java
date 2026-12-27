/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.event.KeyEvent;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiJourney.InputMechanism;

import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.ribbon.RibbonController;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.util.Environment;

/** Physical Ctrl+F1 coverage for the document root-pane shortcut. */
class RibbonCtrlF1GuiAcceptanceTest {
	private MainRibbonFrame window;
	private GraphicManager manager;
	private boolean previousNewLook;
	private RibbonDisplayMode previousRibbonDisplayMode;

	@BeforeEach
	void useVisibleRibbonAsStartingState() {
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
	}

	@AfterEach
	void closeWindow() throws Exception {
		if (manager != null) SwingUtilities.invokeAndWait(() -> manager.cleanUp());
		if (window != null) SwingUtilities.invokeAndWait(() -> window.dispose());
		Environment.setNewLook(previousNewLook);
		if (previousRibbonDisplayMode != null) RibbonDisplayPreferences.save(previousRibbonDisplayMode);
	}

	@Test
	void physicalCtrlF1TogglesRibbonCommandsAndRestoresAutoHiddenRibbon() throws Exception {
		startWindow();
		RibbonController ribbon = (RibbonController) window.getRibbonPanel()
			.getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		java.awt.Rectangle[] windowBounds = new java.awt.Rectangle[1];
		SwingUtilities.invokeAndWait(() -> windowBounds[0] = new java.awt.Rectangle(window.getLocationOnScreen(), window.getSize()));
		robot.mouseMove(windowBounds[0].x + Math.min(40, windowBounds[0].width / 2), windowBounds[0].y + 12);
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(window::isActive,
			"physical title-bar activation did not give the document window keyboard focus");
		pressCtrlF1(robot);
		GuiAcceptanceSupport.await(() -> ribbon.getRibbonDisplayMode() == RibbonDisplayMode.TABS_ONLY,
			"physical Ctrl+F1 did not hide ribbon commands");
		assertTrue(!ribbon.isCommandSurfaceVisible());

		pressCtrlF1(robot);
		GuiAcceptanceSupport.await(() -> ribbon.getRibbonDisplayMode() == RibbonDisplayMode.ALWAYS_SHOW,
			"physical Ctrl+F1 did not restore ribbon commands");
		assertTrue(ribbon.isCommandSurfaceVisible());

		SwingUtilities.invokeAndWait(() -> ribbon.setRibbonDisplayMode(RibbonDisplayMode.AUTO_HIDE));
		pressCtrlF1(robot);
		GuiAcceptanceSupport.await(() -> ribbon.getRibbonDisplayMode() == RibbonDisplayMode.ALWAYS_SHOW,
			"physical Ctrl+F1 did not restore an auto-hidden ribbon");
	}

	@Test
	@GuiJourney(InputMechanism.CONTEXT_HELP)
	void physicalCtrlF1FromTaskCellDoesNotOpenContextHelp() throws Exception {
		startWindow();
		var undo = new com.microproject.undo.DataFactoryUndoController();
		var pool = com.microproject.model.resource.ResourcePool.createRourcePool("help-qa", undo);
		pool.setLocal(true);
		var project = com.microproject.model.task.Project.createProject(pool, undo);
		project.setName("Help QA");
		project.createScriptedTask().setName("Focused cell");
		project.recalculate();
		SwingUtilities.invokeAndWait(() -> manager.addProjectFrame(project));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getProject() == project
			&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"the test project must own the shown spreadsheet");
		var sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		var ribbon = (RibbonController)window.getRibbonPanel().getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY);
		var robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		GuiAcceptanceSupport.await(sheet::isShowing, "task spreadsheet must be displayed before the mouse click");
		var click = new java.awt.Point();
		SwingUtilities.invokeAndWait(() -> {
			var cell = sheet.getCellRect(0, 0, true);
			click.setLocation(sheet.getLocationOnScreen());
			click.translate(cell.x + cell.width / 2, cell.y + cell.height / 2);
		});
		robot.mouseMove(click.x, click.y);
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.await(() -> sheet.isFocusOwner() && sheet.getSelectedRow() == 0,
			"the task cell must be focused and selected by real mouse input");
		int column = sheet.getSelectedColumn();
		var help = new java.util.concurrent.CopyOnWriteArrayList<String>();
		com.microproject.util.BrowserControl.setBrowserLauncher(help::add);
		try {
			assertTrue(ribbon.isCommandSurfaceVisible());
			pressCtrlF1(robot);
			GuiAcceptanceSupport.await(() -> !ribbon.isCommandSurfaceVisible(), "Ctrl+F1 must collapse the ribbon");
			pressCtrlF1(robot);
			GuiAcceptanceSupport.await(ribbon::isCommandSurfaceVisible, "Ctrl+F1 must restore the ribbon");
			org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of(), help, "modified chords must not open help");

			String topic = com.microproject.configuration.Settings.HELP_HOME + "?topic=Gantt_Chart";
			for (int count = 1; count <= 2; count++) {
				int expected = count;
				robot.keyPress(KeyEvent.VK_F1);
				try {
					if (count == 1) robot.delay(700); // allow native key-repeat on the held gesture.
					robot.waitForIdle();
					org.junit.jupiter.api.Assertions.assertEquals(count - 1, help.size(),
						"key-down and key-repeat must not open contextual Help");
				} finally {
					robot.keyRelease(KeyEvent.VK_F1);
				}
				GuiAcceptanceSupport.await(() -> help.size() == expected, "bare F1 must open one contextual topic");
				robot.waitForIdle();
				org.junit.jupiter.api.Assertions.assertEquals(java.util.Collections.nCopies(count, topic), help);
			}
			assertTrue(sheet.isFocusOwner() && sheet.getSelectedRow() == 0);
			org.junit.jupiter.api.Assertions.assertEquals(column, sheet.getSelectedColumn());
			org.junit.jupiter.api.Assertions.assertSame(project, manager.getCurrentFrame().getProject());
		} finally {
			com.microproject.util.BrowserControl.setBrowserLauncher(new com.microproject.ui.frame.DesktopBrowserLauncher());
		}
	}

	private void startWindow() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("Ctrl+F1 ribbon acceptance", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			window.setSize(920, 560);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
		});
		GuiAcceptanceSupport.await(() -> window.isShowing() && window.getRibbonPanel() != null,
			"document window and ribbon did not become visible");
	}

	private static void pressCtrlF1(Robot robot) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_F1);
		robot.keyRelease(KeyEvent.VK_F1);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.waitForIdle();
	}
}

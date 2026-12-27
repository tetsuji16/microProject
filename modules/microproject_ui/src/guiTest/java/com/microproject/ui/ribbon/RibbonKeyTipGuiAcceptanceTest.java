/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

import javax.swing.AbstractButton;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.task.Project;
import com.microproject.model.resource.ResourcePool;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiEnvironment;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/** Compare physical KeyTip and pointer routes against the live project and Gantt. */
class RibbonKeyTipGuiAcceptanceTest {
    private MainRibbonFrame frame;
    private GraphicManager manager;
    private Project project;
    private DataFactoryUndoController undo;
    private Robot robot;
    private ModernRibbonPanel ribbon;
    private RibbonDisplayMode previousMode;
    private GuiProjectWindow projectWindow;

    private void openProject() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Desktop session required");
        undo = new DataFactoryUndoController();
        project = Project.createProject(ResourcePool.createRourcePool("keytip-acceptance", undo), undo);
        project.initialize(false, false);
        project.createScriptedTask().setName("KeyTip task");
        project.recalculate();
        undo.clear();
        projectWindow = GuiProjectWindow.open(project);
        frame = projectWindow.window();
        manager = projectWindow.manager();
        robot = projectWindow.robot();
        ribbon = (ModernRibbonPanel) frame.getRibbonPanel().getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
        projectWindow.activate();
    }

    @AfterEach
    void closeProject() throws Exception {
        if (projectWindow != null) projectWindow.close();
    }

    @Test
    void altHTaskInsertMatchesMouseAndUndo() throws Exception {
        openProject();
        Point taskCell = onEdt(() -> {
            var sheet = manager.getCurrentFrame().getActiveSpreadSheet();
            var cell = sheet.getCellRect(0, 0, true);
            var location = sheet.getLocationOnScreen();
            return new Point(location.x + cell.x + cell.width / 2, location.y + cell.y + cell.height / 2);
        });
        robot.mouseMove(taskCell.x, taskCell.y);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "task cell selection");
        var parent = onEdt(() -> manager.getCurrentFrame().getActiveSpreadSheet().getSelectedNodes().get(0).getParent());
        int count = onEdt(parent::getChildCount);
        String originalName = onEdt(() -> project.getTaskList().get(0).getName());
        assertFalse(onEdt(undo::canUndo));
        keys("HIN");
        GuiAcceptanceSupport.await(() -> {
            try { return onEdt(parent::getChildCount) == count + 1; }
            catch (Exception failure) { throw new AssertionError(failure); }
        }, "KeyTip must insert one row");
        assertEquals(originalName, onEdt(() -> project.getTaskList().get(0).getName()));
        assertTrue(onEdt(undo::canUndo));
        onEdt(() -> { undo.undo(); return null; });
        assertEquals(count, onEdt(parent::getChildCount));
        assertFalse(onEdt(undo::canUndo), "KeyTip must post one Undo edit");
        clickCommand("RibbonInsert");
        GuiAcceptanceSupport.await(() -> {
            try { return onEdt(parent::getChildCount) == count + 1; }
            catch (Exception failure) { throw new AssertionError(failure); }
        }, "Mouse must insert one row");
        assertTrue(onEdt(undo::canUndo));
        onEdt(() -> { undo.undo(); return null; });
        assertEquals(count, onEdt(parent::getChildCount));
        assertFalse(onEdt(undo::canUndo), "Mouse must post one Undo edit");
    }
    @Test
    void altGFormatCriticalTasksMatchesMouse() throws Exception {
        compareGanttToggle("C", "RibbonCriticalTasks", true);
    }

    @Test
    void altGFormatSlackMatchesMouse() throws Exception {
        compareGanttToggle("S", "RibbonSlack", false);
    }

	@Test
	void viewKeyTipsSwitchViewsAndToggleTimelineAtCompactWidth() throws Exception {
		openProject();
		var originalBounds = onEdt(frame::getBounds);
		onEdt(() -> { frame.setSize(840, originalBounds.height); return null; });
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "compact View ribbon");
		keys("WSS");
		GuiAcceptanceSupport.await(() -> {
			try { return onEdt(() -> manager.getCurrentFrame().getActiveTopView()
				instanceof com.microproject.ui.view.views.ResourceView); }
			catch (Exception failure) { throw new AssertionError(failure); }
		}, "resource sheet KeyTip must switch views");
		keys("WGG");
		GuiAcceptanceSupport.await(() -> {
			try { return onEdt(() -> manager.getCurrentFrame().getActiveTopView()
				instanceof com.microproject.ui.view.views.GanttView); }
			catch (Exception failure) { throw new AssertionError(failure); }
		}, "Gantt KeyTip must restore Gantt");
		boolean before = onEdt(() -> manager.getCurrentFrame().isTimelineVisible());
		keys("WTL");
		GuiAcceptanceSupport.await(() -> {
			try { return onEdt(() -> manager.getCurrentFrame().isTimelineVisible() != before); }
			catch (Exception failure) { throw new AssertionError(failure); }
		}, "Timeline KeyTip must change visible timeline state");
		assertFalse(onEdt(undo::canUndo));
		assertTrue(onEdt(() -> frame.isActive()), "keyboard focus must stay with the project window");
	}

	@Test
	void customTaskGroupKeyTipDoesNotStealTheCopyKey() throws Exception {
		RibbonCustomization previous = RibbonDisplayPreferences.loadRibbonCustomization();
		try {
			RibbonDisplayPreferences.saveRibbonCustomization(new RibbonCustomization(java.util.List.of(),
				java.util.Set.of(), java.util.List.of(), java.util.Map.of("TaskRibbonTask", java.util.List.of(
					new RibbonCustomization.CustomGroup("keytip-test-group", "Custom", java.util.List.of("RibbonCriticalTasks"))))));
			openProject();
			Point taskCell = onEdt(() -> {
				var sheet = manager.getCurrentFrame().getActiveSpreadSheet();
				var cell = sheet.getCellRect(0, 0, true);
				var location = sheet.getLocationOnScreen();
				return new Point(location.x + cell.x + cell.width / 2, location.y + cell.y + cell.height / 2);
			});
			robot.mouseMove(taskCell.x, taskCell.y);
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "task cell selected before KeyTips");
			boolean initial = ganttToggle(true);
			keys("HY0");
			GuiAcceptanceSupport.await(() -> {
				try { return ganttToggle(true) != initial; }
				catch (Exception ex) { throw new AssertionError(ex); }
			}, "custom Critical Tasks KeyTip must reach the Gantt toggle");
			assertFalse(onEdt(undo::canUndo));
			keys("HC");
			assertEquals(!initial, ganttToggle(true), "standard Copy KeyTip must not invoke Critical Tasks");
			keys("HY0");
			GuiAcceptanceSupport.await(() -> {
				try { return ganttToggle(true) == initial; }
				catch (Exception ex) { throw new AssertionError(ex); }
			}, "the custom KeyTip must toggle the view back");
			assertFalse(onEdt(undo::canUndo));
		} finally {
			RibbonDisplayPreferences.saveRibbonCustomization(previous);
		}
	}

    private void compareGanttToggle(String tip, String command, boolean critical) throws Exception {
        openProject();
        boolean original = ganttToggle(critical);
        assertFalse(onEdt(undo::canUndo));
        keys("G" + tip);
        GuiAcceptanceSupport.await(() -> {
            try { return ganttToggle(critical) != original; }
            catch (Exception ex) { throw new AssertionError(ex); }
        }, "KeyTip must toggle Gantt display");
        assertFalse(onEdt(undo::canUndo), "Display toggle must not edit the project");
        clickCommand(command);
        GuiAcceptanceSupport.await(() -> {
            try { return ganttToggle(critical) == original; }
            catch (Exception ex) { throw new AssertionError(ex); }
        }, "Mouse must restore Gantt display");
        assertFalse(onEdt(undo::canUndo), "Mouse display toggle must not edit the project");
    }

    private boolean ganttToggle(boolean critical) throws Exception {
        return onEdt(() -> critical ? manager.getCurrentFrame().getGanttView().isCriticalTasksVisible()
            : manager.getCurrentFrame().getGanttView().isSlackVisible());
    }

    private void keys(String sequence) throws Exception {
        GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "KeyTip activation");
        if (onEdt(() -> ribbon.keyTipSession().isActive())) press(KeyEvent.VK_ESCAPE);
        press(KeyEvent.VK_ALT);
        awaitLevel(RibbonKeyTipSession.Level.TABS);
        press(KeyEvent.getExtendedKeyCodeForChar(sequence.charAt(0)));
        awaitLevel(RibbonKeyTipSession.Level.CONTROLS);
        for (int i = 1; i < sequence.length(); i++) press(KeyEvent.getExtendedKeyCodeForChar(sequence.charAt(i)));
    }

    private void awaitLevel(RibbonKeyTipSession.Level level) throws Exception {
        GuiAcceptanceSupport.await(() -> {
            try { return onEdt(() -> ribbon.keyTipSession().getLevel() == level); }
            catch (Exception ex) { throw new AssertionError(ex); }
        }, "KeyTip must reach " + level);
    }

    private void press(int key) throws Exception {
        robot.keyPress(key);
        robot.keyRelease(key);
        GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "KeyTip key");
    }

    private void clickCommand(String command) throws Exception {
        AbstractButton button = RibbonGuiSupport.findVisibleOrExpand(robot, frame.getRibbonPanel(), command);
        if ("RibbonInsert".equals(command)) {
            RibbonGuiSupport.clickSplitPrimary(robot, button);
            GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "ribbon mouse click");
            return;
        }
        Point point = onEdt(() -> {
            Point p = button.getLocationOnScreen();
            return new Point(p.x + button.getWidth() / 2, p.y + button.getHeight() / 2);
        });
        robot.mouseMove(point.x, point.y);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "ribbon mouse click");
    }

    private static <T> T onEdt(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }
}

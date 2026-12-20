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

import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ui.menu.MenuActionConstants;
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
        int count = onEdt(() -> project.getTaskList().size());
        assertFalse(onEdt(undo::canUndo));
        keys("HIN");
        try {
            GuiAcceptanceSupport.await(() -> project.getTaskList().size() == count + 1, "KeyTip must insert one task");
        } catch (AssertionError failure) {
            throw new AssertionError(onEdt(() -> {
                var action = manager.getMenuManager().getActionFromId(MenuActionConstants.ACTION_INSERT_TASK);
                var sheet = manager.getCurrentFrame().getActiveSpreadSheet();
                return "Insert result=" + action.getValue(RibbonCommandResult.RESULT_ACTION_PROPERTY)
                    + ", enabled=" + action.isEnabled() + ", count=" + project.getTaskList().size()
                    + ", selected=" + java.util.Arrays.toString(sheet.getSelectedRows())
                    + ", level=" + ribbon.keyTipSession().getLevel();
            }), failure);
        }
        assertTrue(onEdt(undo::canUndo));
        onEdt(() -> { undo.undo(); return null; });
        assertEquals(count, onEdt(() -> project.getTaskList().size()));
        assertFalse(onEdt(undo::canUndo), "KeyTip must post one Undo edit");
        clickCommand("RibbonInsert");
        GuiAcceptanceSupport.await(() -> project.getTaskList().size() == count + 1, "Mouse must insert one task");
        assertTrue(onEdt(undo::canUndo));
        onEdt(() -> { undo.undo(); return null; });
        assertEquals(count, onEdt(() -> project.getTaskList().size()));
        assertFalse(onEdt(undo::canUndo), "Mouse must post one Undo edit");
    }

    @Test
    void altGFormatCriticalTasksMatchesMouse() throws Exception {
        compareGanttToggle("CT", "RibbonCriticalTasks", true);
    }

    @Test
    void altGFormatSlackMatchesMouse() throws Exception {
        compareGanttToggle("SK", "RibbonSlack", false);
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

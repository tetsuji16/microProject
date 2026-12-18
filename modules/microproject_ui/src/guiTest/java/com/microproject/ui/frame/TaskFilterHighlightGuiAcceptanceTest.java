/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.List;

import javax.swing.AbstractButton;
import javax.swing.JMenu;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiPhysicalRouteAdapter;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

class TaskFilterHighlightGuiAcceptanceTest {
    private MainRibbonFrame window;
    private GraphicManager manager;
    private Runnable restore;
    private final boolean ribbonUi = Environment.isRibbonUI();
    private final boolean newLook = Environment.isNewLook();

    @AfterEach
    void close() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            if (restore != null) restore.run();
            if (manager != null) manager.cleanUp();
            if (window != null) window.dispose();
            Environment.setRibbonUI(ribbonUi);
            Environment.setNewLook(newLook);
        });
    }

    @Test
    void physicalHighlightLeavesProjectionIntactAndTracksCurrentTaskAcrossSortAndUndo() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        var undo = new DataFactoryUndoController();
        var project = Project.createProject(ResourcePool.createRourcePool("Highlight", undo), undo);
        project.initialize(false, false);
        var a = task(project, "Zulu", 1);
        var b = task(project, "Alpha", 0);
        var c = task(project, "Middle", 1);
        SwingUtilities.invokeAndWait(() -> {
            Environment.setRibbonUI(true);
            Environment.setNewLook(true);
            window = new MainRibbonFrame("Highlight", null);
            manager = new GraphicManager(window);
            window.setGraphicManager(manager);
            manager.initView();
            manager.addProjectFrame(project);
            window.setSize(1400, 750);
            window.setVisible(true);
        });
        var frame = manager.getCurrentFrame();
        GuiAcceptanceSupport.await(() -> frame.getActiveSpreadSheet() != null, "task sheet must open");
        var sheet = frame.getActiveSpreadSheet();
        var transform = com.microproject.node.transform.ViewConfiguration.getView(frame.getTopViewId()).getTransform();
        var previous = transform.getUserFilterId();
        var sort = transform.getTaskSortSpec();
        restore = () -> { transform.setUserFilterId(previous); transform.setTaskSortSpec(sort); };
        Robot robot = new GuiRobot();
        robot.setAutoDelay(40);
        GuiAcceptanceSupport.await(() -> sheet.isShowing() && row(sheet, c) >= 0, "three tasks must be displayed initially");
        SwingUtilities.invokeAndWait(() -> { sheet.changeSelection(row(sheet,b), 1, false, false); project.setDirty(false); });
        var original = List.of(row(sheet,a),row(sheet,b),row(sheet,c));
        var names = undo.getUndoNames(100);
        var finishes = List.of(a.getEnd(), b.getEnd(), c.getEnd());
        tab(robot, "ViewRibbonTask");
        String incomplete = com.microproject.i18n.Messages.getString("Filter.IncompleteTasks");
        choose(robot, "RibbonHighlight", incomplete);
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(original, List.of(row(sheet,a),row(sheet,b),row(sheet,c)));
            for (NormalTask task : List.of(a,b,c)) {
                int gridRow = row(sheet,task);
                var graphic = (com.microproject.ui.view.model.cache.GraphicNode)sheet.getCache()
                        .getGraphicNode(sheet.getNodeAtViewRow(gridRow));
                assertEquals(gridRow,frame.getGanttView().getGantt().getCache().getVisibleNodes()
                        .getProjectionIndex().rowForNode(graphic));
            }
            assertEquals(row(sheet,b), sheet.getSelectedRow());
            assertEquals(names, undo.getUndoNames(100));
            assertEquals(false, project.isDirty());
            assertEquals(finishes,List.of(a.getEnd(), b.getEnd(), c.getEnd()));
            assertPaint(sheet,a,false); assertPaint(sheet,b,true); assertPaint(sheet,c,false);
            transform.setTaskSortSpec(new com.microproject.node.transform.sorting.TaskSortSpec(
                List.of(new com.microproject.node.transform.sorting.TaskSortSpec.Key("Sorter.Name", true)), false));
        });
        GuiAcceptanceSupport.await(() -> row(sheet,b) < row(sheet,c) && row(sheet,c) < row(sheet,a), "sort must relocate the matching task");
        SwingUtilities.invokeAndWait(() -> {
            assertPaint(sheet,a,false); assertPaint(sheet,b,true); assertPaint(sheet,c,false);
            sheet.changeSelection(row(sheet,b), 1, false, false);
        });
        tab(robot, "TaskRibbonTask");
        click(robot, GuiPhysicalRouteAdapter.visibleButton(robot, window.getRibbonPanel(), "RibbonPercentComplete100"));
        GuiAcceptanceSupport.await(() -> b.getPercentComplete() == 1, "progress edit must commit");
        SwingUtilities.invokeAndWait(() -> assertPaint(sheet,b,false));
        robot.keyPress(KeyEvent.VK_CONTROL); robot.keyPress(KeyEvent.VK_Z);
        robot.keyRelease(KeyEvent.VK_Z); robot.keyRelease(KeyEvent.VK_CONTROL);
        GuiAcceptanceSupport.await(() -> b.getPercentComplete() == 0, "Undo must restore progress");
        SwingUtilities.invokeAndWait(() -> assertPaint(sheet,b,true));
        tab(robot, "ViewRibbonTask");
        choose(robot, "RibbonChooseFilter", incomplete);
        GuiAcceptanceSupport.await(() -> row(sheet,b) >= 0 && row(sheet,a) < 0 && row(sheet,c) < 0, "ordinary filter must hide nonmatches");
        SwingUtilities.invokeAndWait(() -> project.setReadOnly(true));
        choose(robot, "RibbonHighlight", java.util.ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("RibbonHighlight.none"));
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(-1,row(sheet,a)); assertEquals(-1,row(sheet,c));
            assertPaint(sheet,b,false);
        });
        // The Task Sheet shares the grid but has its own ribbon view identifier.
        click(robot, GuiPhysicalRouteAdapter.visibleButton(robot,window.getRibbonPanel(),"RibbonTaskSheet"));
        GuiAcceptanceSupport.await(() -> frame.getGanttView().isTaskSheet(), "Task Sheet route did not activate");
        tab(robot, "ViewRibbonTask");
        choose(robot,"RibbonHighlight",incomplete);
        SwingUtilities.invokeAndWait(() -> assertPaint(frame.getActiveSpreadSheet(),b,true));
    }

    private static NormalTask task(Project project, String name, double progress) {
        NormalTask task = project.createScriptedTask(); task.setName(name);
        task.setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
        task.setPercentComplete(progress); return task;
    }

    private void tab(Robot robot, String id) throws Exception {
        String title = java.util.ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString(id + ".title");
        var button = UiComponentWalker.flatten(window.getRibbonPanel()).stream().filter(AbstractButton.class::isInstance)
            .map(AbstractButton.class::cast).filter(b -> b.isShowing() && title.equals(b.getText())).findFirst().orElseThrow();
        click(robot,button);
    }

    private void choose(Robot robot, String command, String label) throws Exception {
        var button = GuiPhysicalRouteAdapter.visibleButton(robot,window.getRibbonPanel(),command);
        var popup = button instanceof JMenu menu ? menu.getPopupMenu() : (JPopupMenu) button.getClientProperty("MicroProject.ribbon.controlMenu");
        assertNotNull(popup);
        var arrow = (AbstractButton) button.getClientProperty("MicroProject.ribbon.controlMenuButton");
        click(robot,arrow == null ? button : arrow);
        GuiAcceptanceSupport.await(popup::isShowing,"dropdown must open: " + command);
        var item = UiComponentWalker.flatten(popup).stream().filter(AbstractButton.class::isInstance)
            .map(AbstractButton.class::cast).filter(b -> b.isShowing() && label.equals(b.getText())).findFirst().orElseThrow();
        click(robot,item);
    }

    private static void assertPaint(SpreadSheet sheet, NormalTask task, boolean marked) {
        int row = row(sheet,task);
        var bounds = sheet.getCellRect(row,0,true);
        var img = new java.awt.image.BufferedImage(4,bounds.height,java.awt.image.BufferedImage.TYPE_INT_RGB);
        var g = img.createGraphics();
        try { g.translate(-sheet.getVisibleRect().x,-bounds.y); sheet.paint(g); }
        finally { g.dispose(); }
        assertEquals(marked, img.getRGB(1,bounds.height/2) == new java.awt.Color(155,99,0).getRGB(),task.getName());
    }

	private static int row(SpreadSheet sheet, NormalTask task) {
		for (int i = 0; i < sheet.getRowCount(); i++) {
			var node = sheet.getNodeAtViewRow(i);
			if (node != null && node.getImpl() == task) return i;
		}
		return -1;
	}

	private static void click(Robot robot, Component component) throws Exception {
		Point[] center = new Point[1];
		SwingUtilities.invokeAndWait(() -> {
			center[0] = component.getLocationOnScreen();
			center[0].translate(component.getWidth() / 2, component.getHeight() / 2);
		});
		robot.mouseMove(center[0].x, center[0].y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}
}

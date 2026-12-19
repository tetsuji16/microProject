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

class TaskSheetOrdinaryFilterGuiAcceptanceTest {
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
    void taskSheetCanChangeClearAndOpenGanttFilterWithoutLeakingIntoResources() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        var undo = new DataFactoryUndoController();
        var project = Project.createProject(ResourcePool.createRourcePool("Task filters", undo), undo);
        project.initialize(false, false);
        var a = task(project, "Zulu", 1);
        var b = task(project, "Alpha", 0);
        var c = task(project, "Middle", 1);
        SwingUtilities.invokeAndWait(() -> {
            Environment.setRibbonUI(true);
            Environment.setNewLook(true);
            window = new MainRibbonFrame("Task filters", null);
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
        tab(robot, "ViewRibbonTask");
        String incomplete = com.microproject.i18n.Messages.getString("Filter.IncompleteTasks");
        String complete = com.microproject.i18n.Messages.getString("Filter.CompletedTasks");
        var popup = openMenu(robot);
        var ganttOptions = labels(popup);
        org.junit.jupiter.api.Assertions.assertTrue(ganttOptions.contains(incomplete));
        org.junit.jupiter.api.Assertions.assertTrue(ganttOptions.contains(complete));
        escape(robot);
        choose(robot, "RibbonChooseFilter", incomplete);
        GuiAcceptanceSupport.await(() -> row(sheet,b)>=0 && row(sheet,a)<0 && row(sheet,c)<0,"Gantt ordinary filter must select B");
        click(robot,GuiPhysicalRouteAdapter.visibleButton(robot,window.getRibbonPanel(),"RibbonTaskSheet"));
        GuiAcceptanceSupport.await(() -> frame.getGanttView().isTaskSheet(),"Task Sheet route must activate");
        tab(robot,"ViewRibbonTask");
        var taskSheet = frame.getActiveSpreadSheet();
        assertEquals(-1, row(taskSheet,a), "filter must hide A in Task Sheet before F3");
        assertEquals(-1, row(taskSheet,c), "filter must hide C in Task Sheet before F3");
        int visible = row(taskSheet,b);
        org.junit.jupiter.api.Assertions.assertTrue(visible >= 0, "B is the visible task");
        var box = taskSheet.getCellRect(visible, 1, false);
        var origin = taskSheet.getLocationOnScreen();
        robot.mouseMove(origin.x + box.x + box.width/2, origin.y + box.y + box.height/2);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK); robot.waitForIdle();
        GuiAcceptanceSupport.await(() -> taskSheet.isFocusOwner() && !taskSheet.isEditing(), "physical cell focus without editing");
        robot.keyPress(KeyEvent.VK_F3); robot.keyRelease(KeyEvent.VK_F3); robot.waitForIdle();
        // Observations are taken before any further mouse input.
        Thread.sleep(400);
        final boolean[] allRows = new boolean[1];
        final String[] post = new String[1];
        SwingUtilities.invokeAndWait(() -> {
            allRows[0] = row(taskSheet,a)>=0 && row(taskSheet,b)>=0 && row(taskSheet,c)>=0;
            post[0] = String.valueOf(transform.getUserFilterId());
            System.out.println("F3-OUTCOME rows=" + row(taskSheet,a) + "," + row(taskSheet,b) + "," + row(taskSheet,c)
                + " effectiveFilter=" + post[0] + " noFilterCaption=" + com.microproject.i18n.Messages.getString("Filter.None")
                + " ribbon=" + UiComponentWalker.flatten(window.getRibbonPanel()).stream().filter(AbstractButton.class::isInstance)
                    .map(AbstractButton.class::cast).filter(AbstractButton::isShowing)
                    .map(but -> but.getText() + ":" + but.getToolTipText()).toList());
        });
        org.junit.jupiter.api.Assertions.assertTrue(allRows[0], "F3 must restore all rows without any extra click");
        assertEquals(com.microproject.node.transform.ViewTransformer.FILTER_NONE_ID, post[0], "F3 must set the active task filter to None");
        var afterF3 = openMenu(robot);
        var noFilterLabel = com.microproject.i18n.Messages.getString("Filter.None");
        var noFilterItem = UiComponentWalker.flatten(afterF3).stream()
            .filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
            .filter(button -> button.isShowing() && noFilterLabel.equals(button.getText())).findFirst().orElseThrow();
        System.out.println("F3-RIBBON-NONE label=" + noFilterItem.getText() + " selected=" + noFilterItem.isSelected()
            + " type=" + noFilterItem.getClass().getName());
        escape(robot);
        choose(robot, "RibbonChooseFilter", incomplete);
        GuiAcceptanceSupport.await(() -> row(taskSheet,b)>=0 && row(taskSheet,a)<0 && row(taskSheet,c)<0,
            "ordinary mouse filter can still restore only B");
        var taskPopup = openMenu(robot);
        var taskChoices = labels(taskPopup);
        String more = java.util.ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("RibbonMoreFilters.text");
        assertEquals(ganttOptions, taskChoices, "the same task projection must expose the same normal filters");
        escape(robot);
        choose(robot, "RibbonChooseFilter", complete);
        GuiAcceptanceSupport.await(() -> row(taskSheet,a)>=0 && row(taskSheet,b)<0 && row(taskSheet,c)>=0, "completed tasks only");
        choose(robot, "RibbonChooseFilter", com.microproject.i18n.Messages.getString("Filter.None"));
        GuiAcceptanceSupport.await(() -> row(taskSheet,a)>=0 && row(taskSheet,b)>=0 && row(taskSheet,c)>=0, "clear restores all three tasks");
        choose(robot, "RibbonChooseFilter", more);
        GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(java.awt.Window.getWindows()).anyMatch(
                w -> w.isShowing() && w instanceof java.awt.Dialog dialog && UiComponentWalker.flatten(dialog).stream()
                    .anyMatch(x -> x instanceof javax.swing.JComboBox<?> combo && combo.getItemCount() == ganttOptions.size()-1)),
                "More Filters must display the task-filter choices");
        escape(robot);
        click(robot,GuiPhysicalRouteAdapter.visibleButton(robot,window.getRibbonPanel(),"RibbonResources"));
        GuiAcceptanceSupport.await(() -> frame.getActiveTopView() instanceof com.microproject.ui.view.views.ResourceView,
                "Resource Sheet must activate");
        tab(robot,"ViewRibbonTask");
        var resourceOptions = labels(openMenu(robot));
        org.junit.jupiter.api.Assertions.assertFalse(resourceOptions.contains(incomplete), "no task filter on Resource Sheet");
        org.junit.jupiter.api.Assertions.assertTrue(resourceOptions.contains(com.microproject.i18n.Messages.getString("Filter.ResourcesWork")), "retain resource-specific filters");
        org.junit.jupiter.api.Assertions.assertTrue(resourceOptions.contains(com.microproject.i18n.Messages.getString("Filter.None")));
        escape(robot);
    }

    private JPopupMenu openMenu(Robot robot) throws Exception {
        var button=GuiPhysicalRouteAdapter.visibleButton(robot,window.getRibbonPanel(),"RibbonChooseFilter");
        var popup=button instanceof JMenu menu ? menu.getPopupMenu() : (JPopupMenu)button.getClientProperty("MicroProject.ribbon.controlMenu");
        var arrow=(AbstractButton)button.getClientProperty("MicroProject.ribbon.controlMenuButton");
        click(robot,arrow==null?button:arrow);
        GuiAcceptanceSupport.await(popup::isShowing,"Filter menu required");
        return popup;
    }

    private static List<String> labels(JPopupMenu popup) {
        return UiComponentWalker.flatten(popup).stream().filter(AbstractButton.class::isInstance)
                .map(AbstractButton.class::cast).filter(AbstractButton::isShowing).map(AbstractButton::getText).toList();
    }

    private static void escape(Robot robot) {
        robot.keyPress(KeyEvent.VK_ESCAPE); robot.keyRelease(KeyEvent.VK_ESCAPE); robot.waitForIdle();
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

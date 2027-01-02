/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.Window;
import java.util.ResourceBundle;

import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.ribbon.RibbonController;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

class CcpmManagementGuiAcceptanceTest {
	private MainRibbonFrame window;
	private GraphicManager manager;
	private boolean previousNewLook;
	private RibbonDisplayMode previousRibbonDisplayMode;

	@AfterEach
	void closeWindow() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (Window owned : Window.getWindows())
				if (owned instanceof JDialog dialog && dialog.isShowing()) dialog.dispose();
			if (manager != null) manager.cleanUp();
			if (window != null) window.dispose();
		});
		Environment.setNewLook(previousNewLook);
		if (previousRibbonDisplayMode != null) RibbonDisplayPreferences.save(previousRibbonDisplayMode);
	}

	@Test
	@GuiJourney(GuiJourney.InputMechanism.RIBBON_CLICK)
	void oneUnassignedTaskCanBeCompletedWithoutChangingTheNormalLayout() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for ribbon acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		Project project = project();
		showProject(project);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.isShowing() && manager.getCurrentFrame() != null),
			"project window did not become visible");
		var sheet = onEdt(() -> manager.getCurrentFrame().getTopSpreadSheet());
		var task = onEdt(() -> project.getTaskList().getFirst());
		var original = onEdt(() -> sheet.getFieldArray().stream().map(field -> field.getId()).toList());
		boolean dirty = onEdt(project::needsSaving);
		long planned = onEdt(task::getEnd);
		selectTab(robot, "ProjectRibbonTask.title");
		clickCommand(robot, "RibbonCCPMManagement");
		GuiAcceptanceSupport.await(() -> onEdt(() -> findButton(window, "ccpm.today") != null),
			"CCPM management toolbar did not appear");
		var columns = onEdt(() -> sheet.getFieldArray().stream().map(field -> field.getId()).toList());
		org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of("Field.name", "Field.duration", "Field.finish",
			"Field.actualFinish"), columns.stream().filter(id -> !"Field.id".equals(id)).toList());
		org.junit.jupiter.api.Assertions.assertEquals(dirty, onEdt(project::needsSaving).booleanValue());
		org.junit.jupiter.api.Assertions.assertEquals(planned, onEdt(task::getEnd).longValue());
		var estimate = onEdt(() -> findButton(window, "ccpm.estimate"));
		click(robot, screenBounds(estimate));
		GuiAcceptanceSupport.await(() -> onEdt(() -> hasEstimate(window)), "estimate did not show unassessed conflicts");
		org.junit.jupiter.api.Assertions.assertEquals(dirty, onEdt(project::needsSaving).booleanValue());
		org.junit.jupiter.api.Assertions.assertEquals(planned, onEdt(task::getEnd).longValue());
		var cell = onEdt(() -> {
			var bounds = sheet.getCellRect(0, 0, true);
			var origin = sheet.getLocationOnScreen();
			bounds.translate(origin.x, origin.y);
			return bounds;
		});
		click(robot, cell);
		AbstractButton today = onEdt(() -> findButton(window, "ccpm.today"));
		GuiAcceptanceSupport.await(() -> onEdt(today::isEnabled), "today completion is disabled for the leaf task");
		SwingUtilities.invokeAndWait(today::requestFocusInWindow);
		GuiAcceptanceSupport.await(() -> onEdt(today::isFocusOwner), "keyboard focus did not reach completion");
		robot.keyPress(java.awt.event.KeyEvent.VK_SPACE);
		robot.keyRelease(java.awt.event.KeyEvent.VK_SPACE);
		GuiAcceptanceSupport.await(() -> onEdt(() -> task.getActualFinish() != 0L), "actual finish was not committed");
		org.junit.jupiter.api.Assertions.assertEquals(java.time.LocalDate.now(),
			java.time.Instant.ofEpochMilli(onEdt(task::getActualFinish)).atZone(java.time.ZoneOffset.UTC).toLocalDate());
		org.junit.jupiter.api.Assertions.assertTrue(onEdt(() -> project.getUndoController().canUndo()));
		selectTab(robot, "ViewRibbonTask.title");
		clickCommand(robot, "RibbonTaskSheet");
		GuiAcceptanceSupport.await(() -> onEdt(() -> findButton(window, "ccpm.today") == null
			&& original.equals(sheet.getFieldArray().stream().map(field -> field.getId()).toList())),
			"returning to Task Sheet must restore the normal layout");
		org.junit.jupiter.api.Assertions.assertSame(task, onEdt(() -> sheet.getNodeAtViewRow(sheet.getSelectedRow()).getImpl()));
	}

	@Test
	@GuiJourney(GuiJourney.InputMechanism.RIBBON_CLICK)
	void dailyWorkUsesTheActiveDocumentAndClosesWithoutEditingIt() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		var project = project();
		var task = project.getTaskList().getFirst();
		long day = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		project.setStart(day);
		project.setStartConstraint(day);
		project.restoreStatusDate(day);
		task.getCurrentSchedule().setStart(day);
		task.setDuration(28_800_000L);
		project.recalculate();
		showProject(project);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		selectTab(robot, "ProjectRibbonTask.title");
		clickCommand(robot, "RibbonCCPMManagement");
		GuiAcceptanceSupport.await(() -> onEdt(() -> findButton(window, "ccpm.daily.open") != null),
			"daily work command was not visible in the CCPM task table");
		boolean dirty = onEdt(project::needsSaving);
		long revision = onEdt(() -> project.getMutationState().revision());
		long finish = onEdt(task::getEnd);
		boolean undo = onEdt(() -> project.getUndoController().canUndo());
		click(robot, screenBounds(onEdt(() -> findButton(window, "ccpm.daily.open"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> dailyComponent("ccpm.daily.today") != null),
			"ranked work was not displayed");
		var table = onEdt(() -> (javax.swing.JTable) dailyComponent("ccpm.daily.today"));
		var bundle = ResourceBundle.getBundle("com.microproject.ui.view.views.CcpmManagement");
		org.junit.jupiter.api.Assertions.assertEquals(1, onEdt(table::getRowCount).intValue());
		org.junit.jupiter.api.Assertions.assertEquals("1", onEdt(() -> table.getValueAt(0, 0)));
		org.junit.jupiter.api.Assertions.assertEquals(task.getName() + " [" + task.getUniqueId() + "]",
			onEdt(() -> table.getValueAt(0, 1)));
		org.junit.jupiter.api.Assertions.assertTrue(onEdt(() -> table.getValueAt(0, 4).toString())
			.contains(bundle.getString("daily.reason.UNASSIGNED")));
		var tabs = onEdt(() -> (javax.swing.JTabbedPane) dailyComponent("ccpm.daily.tabs"));
		var second = onEdt(() -> {
			var rect = tabs.getBoundsAt(1);
			var origin = tabs.getLocationOnScreen();
			rect.translate(origin.x, origin.y);
			return rect;
		});
		click(robot, second);
		GuiAcceptanceSupport.await(() -> onEdt(() -> dailyComponent("ccpm.daily.adjust") != null),
			"needs coordination tab did not open");
		org.junit.jupiter.api.Assertions.assertEquals(0, onEdt(() ->
			((javax.swing.JTable) dailyComponent("ccpm.daily.adjust")).getRowCount()).intValue());
		robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
		robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> onEdt(() -> dailyComponent("ccpm.daily.tabs") == null
			&& findButton(window, "ccpm.daily.open") != null), "Escape did not return to the CCPM task table");
		org.junit.jupiter.api.Assertions.assertEquals(revision, onEdt(() -> project.getMutationState().revision()).longValue());
		org.junit.jupiter.api.Assertions.assertEquals(finish, onEdt(task::getEnd).longValue());
		org.junit.jupiter.api.Assertions.assertEquals(dirty, onEdt(project::needsSaving).booleanValue());
		org.junit.jupiter.api.Assertions.assertEquals(undo, onEdt(() -> project.getUndoController().canUndo()).booleanValue());
	}

	private static Component dailyComponent(String name) {
		for (Window w : Window.getWindows()) if (w instanceof JDialog dialog && dialog.isShowing()) {
			var component = named(dialog, name);
			if (component != null) return component;
		}
		return null;
	}

	private static Component named(Container container, String name) {
		for (Component child : container.getComponents()) {
			if (!child.isShowing()) continue;
			if (name.equals(child.getName())) return child;
			if (child instanceof Container nested) {
				var result = named(nested, name);
				if (result != null) return result;
			}
		}
		return null;
	}

	private void selectTab(Robot robot, String key) throws Exception {
		ResourceBundle menu = ResourceBundle.getBundle("com.microproject.ui.menu.menu");
		AbstractButton tab = GuiAcceptanceSupport.findShowingButtonByText(window, menu.getString(key));
		click(robot, screenBounds(tab));
		GuiAcceptanceSupport.await(() -> onEdt(tab::isSelected), "ribbon tab did not open: " + key);
	}

	private static boolean hasEstimate(Container parent) {
		String message = ResourceBundle.getBundle("com.microproject.ui.view.views.CcpmManagement").getString("unassessed");
		for (Component child : parent.getComponents()) {
			if (!child.isShowing()) continue;
			if (child instanceof javax.swing.JLabel label && "ccpm.management".equals(label.getName())
					&& label.getText().contains(message)) return true;
			if (child instanceof Container nested && hasEstimate(nested)) return true;
		}
		return false;
	}

	private static AbstractButton findButton(Container parent, String name) {
		for (Component child : parent.getComponents()) {
			if (!child.isShowing()) continue;
			if (child instanceof AbstractButton button && name.equals(button.getName())) return button;
			if (child instanceof Container nested) {
				var found = findButton(nested, name);
				if (found != null) return found;
			}
		}
		return null;
	}

	private void showProject(Project project) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject - CCPM management", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			RibbonController ribbon = findRibbonController(window);
			if (ribbon == null) throw new AssertionError("application ribbon controller was not installed");
			ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
			manager.addProjectFrame(project);
			window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
			window.setSize(1600, 700);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(false);
			window.setVisible(true);
			window.toFront();
			window.requestFocus();
		});
	}

	private static Project project() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("ccpm-management", undo), undo);
		project.initialize(false, false);
		// A fresh project otherwise schedules weekend work on the next Monday, so today could not be completed.
		var calendar = com.microproject.model.calendar.WorkingCalendar.getStandardBasedInstance();
		calendar.setWeekends(calendar.getDerivedWeekDay(java.util.Calendar.WEDNESDAY));
		project.setWorkCalendar(calendar);
		project.setStartDate(java.time.LocalDate.now().atTime(8, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli());
		for (int index = 0; index < 1; index++) {
			NormalTask task = project.createScriptedTask();
			task.setName("Prepare proposal " + index);
			project.connectTask(task);
			project.getTaskOutlines().addToAll(task, null);
		}
		return project;
	}

	private void clickCommand(Robot robot, String commandId) throws Exception {
		AbstractButton button = RibbonGuiSupport.findVisibleOrExpand(robot, window, commandId);
		click(robot, screenBounds(button));
	}

	private static RibbonController findRibbonController(Container container) {
		for (Component component : container.getComponents()) {
			if (component instanceof RibbonController ribbon) return ribbon;
			if (component instanceof Container child) {
				RibbonController found = findRibbonController(child);
				if (found != null) return found;
			}
		}
		return null;
	}
}

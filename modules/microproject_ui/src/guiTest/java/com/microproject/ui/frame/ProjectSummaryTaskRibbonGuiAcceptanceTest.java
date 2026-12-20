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
import java.nio.file.Path;
import org.junit.jupiter.api.io.TempDir;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.task.ProjectFactory;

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
import com.microproject.node.ProjectSummaryRow;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.ribbon.RibbonController;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.views.BaseView;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/** Task Sheet Format tab: the Project Summary Task check box shows and hides the project row (issue #1285). */
class ProjectSummaryTaskRibbonGuiAcceptanceTest {
	@TempDir Path temporary;
	private MainRibbonFrame window;
	private GraphicManager manager;
	private boolean previousRibbonUi;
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
		Environment.setRibbonUI(previousRibbonUi);
		Environment.setNewLook(previousNewLook);
		if (previousRibbonDisplayMode != null) RibbonDisplayPreferences.save(previousRibbonDisplayMode);
	}

	@Test
	@GuiJourney(GuiJourney.InputMechanism.RIBBON_CLICK)
	void taskSheetFormatCheckBoxShowsAndHidesTheProjectSummaryRow() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for ribbon acceptance coverage.");
		previousRibbonUi = Environment.isRibbonUI();
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setRibbonUI(true);
		Environment.setNewLook(true);
		showProject(project());
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.isShowing() && manager.getCurrentFrame() != null),
			"project window did not become visible");
		ResourceBundle menu = ResourceBundle.getBundle("com.microproject.ui.menu.menu");

		AbstractButton viewTab = GuiAcceptanceSupport.findShowingButtonByText(window, menu.getString("ViewRibbonTask.title"));
		click(robot, screenBounds(viewTab));
		GuiAcceptanceSupport.await(() -> onEdt(viewTab::isSelected), "View tab click did not select the View ribbon");
		clickCommand(robot, "RibbonTaskSheet");
		GuiAcceptanceSupport.await(() -> onEdt(() -> MenuActionConstants.ACTION_TASK_SHEET
			.equals(manager.getCurrentFrame().getTopViewId())), "Task Sheet did not open");
		AbstractButton taskSheetTab = GuiAcceptanceSupport.findShowingButtonByText(window,
			menu.getString("TaskSheetFormat.contextualTitle"));
		click(robot, screenBounds(taskSheetTab));
		GuiAcceptanceSupport.await(() -> onEdt(taskSheetTab::isSelected), "Task Sheet Format tab click did not select the tab");

		BaseView sheet = onEdt(() -> manager.getCurrentFrame().getActiveTopView());
		GuiAcceptanceSupport.await(() -> onEdt(sheet::supportsProjectSummaryTaskToggle),
			"the Task Sheet must offer the Project Summary Task switch");
		GuiAcceptanceSupport.await(() -> onEdt(() -> !sheet.isProjectSummaryTaskVisible()),
			"the production default must keep the project summary row hidden");

		AbstractButton checkBox = RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonProjectSummaryTask");
		click(robot, screenBounds(checkBox));
		GuiAcceptanceSupport.await(() -> onEdt(sheet::isProjectSummaryTaskVisible),
			"the Project Summary Task check box did not show the project row");
		GraphicNode first = onEdt(() -> manager.getCurrentFrame().getTopSpreadSheet().getCache().getVisibleNodes().getElementAt(0));
		org.junit.jupiter.api.Assertions.assertTrue(first.getNode() instanceof ProjectSummaryRow,
			"the project summary row must become the first visible row");
		GuiAcceptanceSupport.await(() -> onEdt(() -> {
			javax.swing.Action action = manager.getMenuManager().getActionFromId(MenuActionConstants.ACTION_GFMT_PROJECT_SUMMARY_TASK);
			return action != null && Boolean.TRUE.equals(action.getValue(javax.swing.Action.SELECTED_KEY));
		}), "the check box state must match the view state");

		click(robot, screenBounds(RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonProjectSummaryTask")));
		GuiAcceptanceSupport.await(() -> onEdt(() -> !sheet.isProjectSummaryTaskVisible()),
			"the second click did not hide the project summary row");
		GuiAcceptanceSupport.await(() -> onEdt(() -> {
			javax.swing.Action action = manager.getMenuManager().getActionFromId(MenuActionConstants.ACTION_GFMT_PROJECT_SUMMARY_TASK);
			return action != null && Boolean.FALSE.equals(action.getValue(javax.swing.Action.SELECTED_KEY));
		}), "the unchecked state must match the view state");

		clickCommand(robot, "RibbonProjectSummaryTask");
		GuiAcceptanceSupport.await(() -> onEdt(sheet::isProjectSummaryTaskVisible), "Task Sheet did not turn on again");
		SwingUtilities.invokeAndWait(() -> manager.getCurrentFrame().activateGanttView());
		org.junit.jupiter.api.Assertions.assertFalse(onEdt(sheet::isProjectSummaryTaskVisible),
			"Gantt must not inherit Task Sheet's switch even though it reuses the same view");
		SwingUtilities.invokeAndWait(() -> manager.getCurrentFrame().activateTaskSheetView());
		org.junit.jupiter.api.Assertions.assertTrue(onEdt(sheet::isProjectSummaryTaskVisible),
			"Switching views must retain the independent Task Sheet switch");

		Path saved = temporary.resolve("project-summary.mpo");
		var writer = new MpoFileImporter();
		writer.setProject(onEdt(() -> manager.getCurrentFrame().getProject()));
		writer.setFileName(saved.toString());
		writer.exportFile();
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(saved.toString());
		reader.importFile();
		SwingUtilities.invokeAndWait(() -> {
			manager.cleanUp();
			window.dispose();
		});
		showProject(reader.getProject());
		org.junit.jupiter.api.Assertions.assertFalse(onEdt(() -> manager.getCurrentFrame().getActiveTopView().isProjectSummaryTaskVisible()));
		SwingUtilities.invokeAndWait(() -> manager.getCurrentFrame().activateTaskSheetView());
		org.junit.jupiter.api.Assertions.assertTrue(onEdt(() -> manager.getCurrentFrame().getActiveTopView().isProjectSummaryTaskVisible()));
		org.junit.jupiter.api.Assertions.assertTrue(onEdt(() -> manager.getCurrentFrame().getTopSpreadSheet()
			.getCache().getVisibleNodes().getElementAt(0).getNode() instanceof ProjectSummaryRow));
	}

	private void showProject(Project project) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject - project summary task acceptance", null);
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
		Project project = Project.createProject(ResourcePool.createRourcePool("project-summary-toggle", undo), undo);
		project.initialize(false, false);
		for (int index = 0; index < 3; index++) {
			NormalTask task = project.createScriptedTask();
			task.setName("Project summary toggle task " + index);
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

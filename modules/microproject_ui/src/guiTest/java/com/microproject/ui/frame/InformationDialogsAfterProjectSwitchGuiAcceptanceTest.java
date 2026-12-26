/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;

import javax.swing.SwingUtilities;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.dialog.TaskInformationDialog;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.undo.DataFactoryUndoController;

/** #411: Task and Resource Information were both opened once; another project window is then used. */
class InformationDialogsAfterProjectSwitchGuiAcceptanceTest {
	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void taskInformationListsTheResourcesOfTheTaskItShows(boolean resourceInformationToo) throws Exception {
		Project alpha = project("Alpha");
		Project beta = project("Beta");
		try (var application = GuiProjectWindow.open(alpha)) {
			GraphicManager manager = application.manager();
			var field = GraphicManager.class.getDeclaredField("informationDialogCoordinator");
			field.setAccessible(true);
			var dialogs = (InformationDialogCoordinator) field.get(manager);
			List<List<String>> shown = new ArrayList<>();
			onEdt(() -> {
				DocumentFrame a = manager.getCurrentFrame();
				dialogs.showTask(manager.getFrame(), a, task(alpha, 0), false, true);
				dialogs.hideTaskDialog();
				if (resourceInformationToo) dialogs.showResource(manager.getFrame(), a, resource(alpha, 0), false);
				dialogs.hideResourceDialog();
				manager.addProjectFrame(beta);
			});
			activate(manager, beta);
			onEdt(() -> dialogs.showTask(manager.getFrame(), manager.getFrameForProject(beta), task(beta, 0), false, true));
			activate(manager, beta);
			if (resourceInformationToo) onEdt(() -> dialogs.showResource(manager.getFrame(), manager.getFrameForProject(beta), resource(beta, 0), false));
			activate(manager, beta);
			select(manager, beta, "Beta T0");
			onEdt(() -> shown.add(resourcesTab()));
			select(manager, beta, "Beta T1");
			onEdt(() -> shown.add(resourcesTab()));
			onEdt(() -> { dialogs.hideTaskDialog(); dialogs.hideResourceDialog(); });
			assertEquals(List.of(List.of("Beta R0"), List.of("Beta R1")), shown,
				"Resources tab of the first and the second task of Beta");
		}
	}

	private static void activate(GraphicManager manager, Project project) throws Exception {
		onEdt(() -> {
			DocumentFrame document = manager.getFrameForProject(project);
			Window window = SwingUtilities.getWindowAncestor(document);
			window.toFront();
			window.requestFocus();
			manager.activateDocumentWindow(document);
		});
		Thread.sleep(700);
		onEdt(() -> assertEquals(project, manager.getCurrentFrame().getProject()));
	}

	private static void select(GraphicManager manager, Project project, String name) throws Exception {
		onEdt(() -> {
			SpreadSheet sheet = manager.getFrameForProject(project).getTopSpreadSheet();
			for (int row = 0; row < sheet.getRowCount(); row++)
				if (sheet.getNodeAtViewRow(row) != null && sheet.getNodeAtViewRow(row).getImpl() instanceof NormalTask task
						&& name.equals(task.getName())) sheet.setRowSelectionInterval(row, row);
		});
		Thread.sleep(300);
	}

	private static List<String> resourcesTab() {
		List<String> names = new ArrayList<>();
		for (Window window : Window.getWindows())
			if (window instanceof TaskInformationDialog && window.isShowing()) collect(window, names);
		return names;
	}

	private static void collect(Container root, List<String> names) {
		for (Component child : root.getComponents()) {
			if (child instanceof SpreadSheet sheet)
				for (var i = sheet.getCache().getIterator(); i.hasNext();)
					if (i.next().getNode().getImpl() instanceof Assignment assignment)
						names.add(assignment.getResource().getName());
			if (child instanceof Container container) collect(container, names);
		}
	}

	private static NormalTask task(Project project, int index) { return (NormalTask) project.getTaskList().get(index); }
	private static Resource resource(Project project, int index) { return (Resource) project.getResourcePool().getResourceList().get(index); }

	private static Project project(String name) {
		var undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool(name, undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setName(name);
		for (int i = 0; i < 2; i++) {
			var resource = pool.createScriptedResource();
			resource.setName(name + " R" + i);
			NormalTask task = project.createScriptedTask();
			task.setName(name + " T" + i);
			AssignmentService.getInstance().newAssignment(task, resource, 1.0, 0L, null);
		}
		project.recalculate();
		return project;
	}

	private static void onEdt(Step action) throws Exception {
		Throwable[] failure = new Throwable[1];
		SwingUtilities.invokeAndWait(() -> { try { action.run(); } catch (Throwable t) { failure[0] = t; } });
		if (failure[0] != null) throw new AssertionError(failure[0]);
	}

	private interface Step { void run() throws Exception; }
}

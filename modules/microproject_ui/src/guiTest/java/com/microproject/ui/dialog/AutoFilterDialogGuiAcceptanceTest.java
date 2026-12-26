/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Robot;
import java.awt.Window;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;

import javax.swing.AbstractButton;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.undo.DataFactoryUndoController;

/** #3418: choosing values in a column header and clearing them again gives the first rows back. */
class AutoFilterDialogGuiAcceptanceTest {
	@Test
	void clearingTheChosenValuesBringsBackTheFirstRowsWithoutAssignments() throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("auto-filter", undo), undo);
		project.initialize(false, false);
		for (String name : List.of("First", "Second")) ((NormalTask) project.createScriptedTask()).setName(name);
		Resource worker = project.getResourcePool().createScriptedResource();
		worker.setName("Worker");
		AssignmentService.getInstance().newAssignment((NormalTask) project.getTaskList().get(0), worker, 1D, 0L, this);
		project.recalculate();
		try (var application = GuiProjectWindow.open(project)) {
			DocumentFrame document = application.manager().getCurrentFrame();
			GuiAcceptanceSupport.await(() -> List.of("First", "Second").equals(rows(document)), "the task table did not open");

			AutoFilterDialog dialog = open(document);
			click(application.robot(), dialog, "Second");
			click(application.robot(), dialog, Messages.getString("AutoFilterDialog.Apply"));
			GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Apply did not close the dialog");
			assertEquals(List.of("First"), rows(document));

			AutoFilterDialog again = open(document);
			click(application.robot(), again, Messages.getString("AutoFilterDialog.Clear"));
			GuiAcceptanceSupport.await(() -> !again.isShowing(), "Clear did not close the dialog");
			assertEquals(List.of("First", "Second"), rows(document));
		}
	}

	private static AutoFilterDialog open(DocumentFrame document) throws Exception {
		SwingUtilities.invokeAndWait(() -> AutoFilterDialog.open(document.getGraphicManager().getFrame(),
			document.getActiveSpreadSheet(), Configuration.getFieldFromId("Field.name")));
		AutoFilterDialog[] shown = new AutoFilterDialog[1];
		GuiAcceptanceSupport.await(() -> {
			for (Window window : Window.getWindows())
				if (window instanceof AutoFilterDialog dialog && dialog.isShowing()) shown[0] = dialog;
			return shown[0] != null;
		}, "the AutoFilter dialog did not open");
		return shown[0];
	}

	private static void click(Robot robot, AutoFilterDialog dialog, String text) throws Exception {
		AbstractButton[] button = new AbstractButton[1];
		SwingUtilities.invokeAndWait(() -> button[0] = UiComponentWalker.flatten(dialog).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(one -> text.equals(one.getText())).findFirst().orElseThrow());
		WindowAcceptanceAssertions.clickComponent(robot, button[0]);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "click on " + text);
	}

	private static List<String> rows(DocumentFrame document) {
		List<String> names = new ArrayList<>();
		Runnable read = () -> {
			for (var i = document.getActiveSpreadSheet().getCache().getIterator(); i.hasNext();) {
				Object row = i.next().getNode().getImpl();
				if (row instanceof Task task) names.add(task.getName());
				else if (row instanceof Assignment assignment) names.add(assignment.getResource().getName());
			}
		};
		if (SwingUtilities.isEventDispatchThread()) read.run();
		else try {
			SwingUtilities.invokeAndWait(read);
		} catch (InterruptedException | InvocationTargetException failure) {
			throw new AssertionError(failure);
		}
		return names;
	}
}

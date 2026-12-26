/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.util.ResourceBundle;

import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.view.views.TaskFormView;
import com.microproject.undo.DataFactoryUndoController;

class TaskFormFormatGuiAcceptanceTest {
	@Test
	void physicalLowerFormFocusExposesItsFormatContext() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("Task form Format proof", undo), undo);
		project.initialize(false, false);
		NormalTask first = (NormalTask) project.createLocalTaskNode(null).getImpl();
		first.setName("Selected task");
		project.recalculate();
		try (GuiProjectWindow window = GuiProjectWindow.open(project)) {
			window.activate();
			var frame = onEdt(window.manager()::getCurrentFrame);
			var sheet = onEdt(frame::getTopSpreadSheet);
			Rectangle cell = onEdt(() -> {
				int row = sheet.taskNodeToViewRow(project.getTaskModel().search(first));
				assertTrue(row >= 0, "fixture task row must be visible");
				Rectangle bounds = sheet.getCellRect(row, 1, true);
				var origin = sheet.getLocationOnScreen();
				bounds.translate(origin.x, origin.y);
				return bounds;
			});
			click(window.robot(), cell);
			GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.getSelectedNodes().stream()
				.anyMatch(node -> node.getImpl() == first)), "physical task selection did not reach the sheet");
			var menu = ResourceBundle.getBundle("com.microproject.ui.menu.menu");
			var viewTab = GuiAcceptanceSupport.findShowingButtonByText(window.window(), menu.getString("ViewRibbonTask.title"));
			click(window.robot(), screenBounds(viewTab));
			GuiAcceptanceSupport.await(() -> onEdt(viewTab::isSelected), "View tab did not activate");
			click(window.robot(), screenBounds(RibbonGuiSupport.openAndFindLowerView(window.robot(), window.window(), "RibbonTaskForm")));
			GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveBottomView() instanceof TaskFormView form
				&& form.isShowing() && "TaskForm".equals(form.getViewName())), "Task Form did not open");
			var form = onEdt(() -> (TaskFormView) frame.getActiveBottomView());
			var field = onEdt(() -> UiComponentWalker.flatten(form).stream().filter(JTextField.class::isInstance)
				.map(JTextField.class::cast).filter(f -> "Field.name".equals(f.getName())).findFirst().orElseThrow());
			assertEquals(first.getName(), onEdt(field::getText));
			click(window.robot(), screenBounds(field));
			GuiAcceptanceSupport.await(() -> onEdt(() -> {
				var focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
				return focus != null && SwingUtilities.isDescendingFrom(focus, form);
			}), "physical focus did not reach the lower form");
			assertEquals("TaskForm", onEdt(frame::getRibbonContextViewId),
				"the lower form, not the upper Gantt, must own the ribbon context");
		}
	}
}

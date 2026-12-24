/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import javax.swing.JComboBox;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.ui.dialog.options.CalendarDialogBox;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.undo.DataFactoryUndoController;

/** #3096: the task-type and cost-accrual choices are shown and fit in the visible dialogs. */
class ChoiceLabelDialogsGuiAcceptanceTest {
	private MainRibbonFrame frame;
	private Dialog dialog;

	@AfterEach
	void closeWindows() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			if (dialog != null)
				dialog.dispose();
			if (frame != null)
				frame.dispose();
		});
	}

	@Test
	void defaultTaskTypeAndCostAccrualAreReadable() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("choice-labels", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setName("Choice labels");
		NormalTask task = project.createScriptedTask();
		task.setName("Task");
		Resource resource = pool.createScriptedResource();
		resource.setName("Resource");
		SwingUtilities.invokeAndWait(() -> {
			frame = new MainRibbonFrame("Choice label acceptance", null);
			GraphicManager manager = new GraphicManager(frame);
			frame.setGraphicManager(manager);
			manager.initView();
			manager.addProjectFrame(project);
			frame.setSize(1280, 760);
			frame.setVisible(true);
		});
		String fixedUnits = Messages.getString("SchedulingType.FixedUnits");

		open(() -> TaskInformationDialog.getInstance(frame, task, false));
		selectTab("TaskInformationDialog.Advanced");
		DialogScreenshotArtifacts.capture(dialog, "choice-task-advanced");
		List<Object> advancedChoices = selectedChoices();
		close();

		open(() -> UpdateTaskDialog.getInstance(frame, new ArrayList<>(List.of(project.getTaskOutline().search(task)))));
		DialogScreenshotArtifacts.capture(dialog, "choice-update-task");
		List<Object> updateChoices = selectedChoices();
		close();

		open(() -> CalendarDialogBox.getInstance(frame, CalendarOption.getInstance()));
		DialogScreenshotArtifacts.capture(dialog, "choice-calendar-options");
		close();

		open(() -> ResourceInformationDialog.getInstance(frame, resource));
		selectTab("ResourceInformationDialog.Costs");
		DialogScreenshotArtifacts.capture(dialog, "choice-resource-costs");
		List<String> cut = new ArrayList<>();
		SwingUtilities.invokeAndWait(() -> {
			for (JComboBox<?> combo : combos(dialog, new ArrayList<>()))
				if (combo.getWidth() < combo.getPreferredSize().width)
					cut.add(combo.getSelectedItem() + " " + combo.getWidth() + "<" + combo.getPreferredSize().width);
		});

		assertAll(
				() -> assertTrue(advancedChoices.contains(fixedUnits), "Advanced tab: " + advancedChoices),
				() -> assertTrue(updateChoices.contains(fixedUnits), "Update task: " + updateChoices),
				() -> assertEquals(List.of(), cut, "cut choices on the Costs tab"));
	}

	private void open(Supplier<Dialog> factory) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			dialog = factory.get();
			dialog.setAlwaysOnTop(true);
			dialog.pack();
			dialog.setLocationRelativeTo(frame);
		});
		SwingUtilities.invokeLater(() -> dialog.setVisible(true));
		GuiAcceptanceSupport.await(() -> dialog.isShowing() && dialog.isActive(), "dialog did not open");
	}

	private void close() throws Exception {
		SwingUtilities.invokeAndWait(() -> dialog.dispose());
	}

	private void selectTab(String titleKey) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (JTabbedPane tabs : tabbedPanes(dialog, new ArrayList<>())) {
				int index = tabs.indexOfTab(Messages.getString(titleKey));
				if (index >= 0) {
					tabs.setSelectedIndex(index);
					return;
				}
			}
			throw new AssertionError("No tab " + titleKey);
		});
	}

	private List<Object> selectedChoices() throws Exception {
		List<Object> selected = new ArrayList<>();
		SwingUtilities.invokeAndWait(() -> combos(dialog, new ArrayList<>())
				.forEach(combo -> selected.add(combo.getSelectedItem())));
		return selected;
	}

	private static List<JComboBox<?>> combos(Container parent, List<JComboBox<?>> found) {
		for (Component child : parent.getComponents()) {
			if (child instanceof JComboBox<?> combo && combo.isShowing())
				found.add(combo);
			else if (child instanceof Container container)
				combos(container, found);
		}
		return found;
	}

	private static List<JTabbedPane> tabbedPanes(Container parent, List<JTabbedPane> found) {
		for (Component child : parent.getComponents()) {
			if (child instanceof JTabbedPane tabs)
				found.add(tabs);
			if (child instanceof Container container)
				tabbedPanes(container, found);
		}
		return found;
	}
}

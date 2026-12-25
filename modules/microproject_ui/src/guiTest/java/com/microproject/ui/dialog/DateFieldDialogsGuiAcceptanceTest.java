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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.event.KeyEvent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.function.Supplier;

import javax.swing.JCheckBox;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.dialog.util.ExtDateField;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.undo.DataFactoryUndoController;

/** The date fields of the dialogs look like the text fields and work without a mouse. */
class DateFieldDialogsGuiAcceptanceTest {
	@Test
	void dateFieldsHaveTheHeightOfATextFieldInEveryDialog() throws Exception {
		Project project = showProject("Task");
		var task = (NormalTask) project.getTasks().iterator().next();
		var nodes = new ArrayList<>(List.of(project.getTaskOutline().search(task)));
		check("date-project-information", () -> ProjectInformationDialog.getInstance(frame, project), false);
		check("date-task-information", () -> TaskInformationDialog.getInstance(frame, task, false), true);
		check("date-update-task", () -> UpdateTaskDialog.getInstance(frame, nodes), false);
		check("date-update-project", () -> UpdateProjectDialogBox.getInstance(frame, new UpdateProjectDialogBox.Form(), true), false);
		check("date-status-date", () -> StatusDateDialog.getInstance(frame, project), false);
		check("date-recurring-task", () -> RecurringTaskDialog.getInstance(frame, project), false);
		assertEquals(List.of(), heights.stream().filter(entry -> !entry.endsWith(" 0")).toList(), "difference from the text field height");
	}

	private void check(String name, Supplier<Dialog> factory, boolean advancedTab) throws Exception {
		open(factory);
		if (advancedTab)
			SwingUtilities.invokeAndWait(() -> {
				for (JTabbedPane tabs : showing(dialog, JTabbedPane.class)) {
					int index = tabs.indexOfTab(Messages.getString("TaskInformationDialog.Advanced"));
					if (index >= 0) tabs.setSelectedIndex(index);
				}
			});
		DialogScreenshotArtifacts.capture(dialog, name);
		SwingUtilities.invokeAndWait(() -> {
			List<ExtDateField> dates = showing(dialog, ExtDateField.class);
			assertFalse(dates.isEmpty(), name + " shows no date field");
			int expected = new JTextField().getPreferredSize().height;
			for (ExtDateField date : dates) heights.add(name + " " + (date.getHeight() - expected));
			dialog.dispose();
		});
	}

	private final List<String> heights = new ArrayList<>();

	@Test
	void calendarOpensMovesAndChoosesWithTheKeyboard() throws Exception {
		Project project = showProject("Task");
		open(() -> StatusDateDialog.getInstance(frame, project));
		ExtDateField date = showing(dialog, ExtDateField.class).get(0);
		SwingUtilities.invokeAndWait(() -> {
			showing(dialog, JCheckBox.class).get(0).doClick();
			date.setValue(Date.from(Instant.parse("2026-12-10T00:00:00Z")));
			date.getTextField().requestFocusInWindow();
		});
		GuiAcceptanceSupport.await(() -> date.getTextField().isFocusOwner(), "the date field did not get the focus");
		Robot robot = new GuiRobot();
		robot.setAutoDelay(60);
		// A dialog that Java reports as active need not be the foreground window of the desktop.
		GuiAcceptanceSupport.activateAndAwaitRenderedWindow(dialog, date, robot, true, "status date dialog");
		GuiAcceptanceSupport.await(() -> date.getTextField().isFocusOwner(), "the date field lost the focus");
		robot.keyPress(KeyEvent.VK_ALT);
		robot.keyPress(KeyEvent.VK_DOWN);
		robot.keyRelease(KeyEvent.VK_DOWN);
		robot.keyRelease(KeyEvent.VK_ALT);
		GuiAcceptanceSupport.await(() -> MenuSelectionManager.defaultManager().getSelectedPath().length > 0, "Alt+Down did not open the calendar");
		robot.waitForIdle();
		DialogScreenshotArtifacts.capture(dialog, "date-calendar-keyboard");
		for (int key : new int[] { KeyEvent.VK_RIGHT, KeyEvent.VK_DOWN, KeyEvent.VK_ENTER }) {
			robot.keyPress(key);
			robot.keyRelease(key);
		}
		GuiAcceptanceSupport.await(() -> MenuSelectionManager.defaultManager().getSelectedPath().length == 0, "Enter did not close the calendar");
		robot.waitForIdle();
		SwingUtilities.invokeAndWait(() -> {
			assertEquals(Date.from(Instant.parse("2026-12-18T00:00:00Z")), date.getDateValue());
			assertTrue(dialog.isShowing(), "Enter in the calendar must not close the dialog");
		});
	}

	private MainRibbonFrame frame;
	private Dialog dialog;

	@AfterEach
	void closeWindows() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			if (dialog != null) dialog.dispose();
			if (frame != null) frame.dispose();
		});
	}

	private Project showProject(String... taskNames) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("dialogs", undo), undo);
		project.initialize(false, false);
		project.setName("Dialogs");
		for (String name : taskNames) project.createScriptedTask().setName(name);
		SwingUtilities.invokeAndWait(() -> {
			frame = new MainRibbonFrame("Dialog acceptance", null);
			GraphicManager manager = new GraphicManager(frame);
			frame.setGraphicManager(manager);
			manager.initView();
			manager.addProjectFrame(project);
			frame.setSize(1280, 760);
			frame.setVisible(true);
		});
		return project;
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

	private static <T extends Component> List<T> showing(Container root, Class<T> type) {
		List<T> found = new ArrayList<>();
		for (Component child : root.getComponents()) {
			if (type.isInstance(child) && child.isShowing()) found.add(type.cast(child));
			if (child instanceof Container inner) found.addAll(showing(inner, type));
		}
		return found;
	}
}

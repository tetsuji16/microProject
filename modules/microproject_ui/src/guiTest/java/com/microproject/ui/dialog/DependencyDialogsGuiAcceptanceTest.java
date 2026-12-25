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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import javax.swing.JButton;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.view.model.cache.GraphicDependency;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.undo.DataFactoryUndoController;

/** The dependency dialogs and the license as the user sees them. */
class DependencyDialogsGuiAcceptanceTest {
	private static final String LONG_NAME = "基本設計書のレビュー指摘を反映した詳細設計書の作成と関係部署への説明および承認の取得";

	@Test
	void bottomButtonsOfTheDependencyDialogsLineUp() throws Exception {
		Project project = showProject(LONG_NAME, "レビュー");
		var tasks = new ArrayList<Task>();
		project.getTasks().forEach(task -> tasks.add((Task) task));
		var dependency = DependencyService.getInstance().newDependency(tasks.get(0), tasks.get(1), DependencyType.FS, 0, this);
		open(() -> new DependencyDialog(frame, dependency));
		checkButtons("dialog-task-dependency", 3);
		var relation = new GraphicDependency(new GraphicNode(project.getTaskOutline().search(tasks.get(0)), 0),
			new GraphicNode(project.getTaskOutline().search(tasks.get(1)), 1), null);
		open(() -> new XbsDependencyDialog(frame, relation));
		checkButtons("dialog-hierarchical-relation", 2);
	}

	private void checkButtons(String name, int count) throws Exception {
		DialogScreenshotArtifacts.capture(dialog, name);
		SwingUtilities.invokeAndWait(() -> {
			var buttons = showing(showing(dialog, ButtonPanel.class).get(0), JButton.class).stream()
				.filter(button -> button.getText() != null && !button.getText().isBlank()).toList();
			assertTrue(buttons.size() >= count, "buttons: " + buttons.size());
			for (JButton button : buttons) {
				assertEquals(buttons.get(0).getHeight(), button.getHeight(), button.getText());
				assertEquals(buttons.get(0).getY(), button.getY(), button.getText());
				assertTrue(button.getWidth() >= 92, button.getText() + " is " + button.getWidth() + " wide");
			}
			dialog.dispose();
		});
	}

	@Test
	void licenseHasOnlyCloseAndEscapeClosesIt() throws Exception {
		showProject("Task");
		SwingUtilities.invokeLater(() -> LicenseDialog.showDialog(frame));
		GuiAcceptanceSupport.await(() -> {
			for (Window window : frame.getOwnedWindows()) if (window instanceof LicenseDialog license && license.isShowing()) dialog = license;
			return dialog != null && dialog.isActive();
		}, "the license did not open");
		DialogScreenshotArtifacts.capture(dialog, "dialog-license");
		SwingUtilities.invokeAndWait(() -> assertEquals(List.of(Messages.getString("ButtonText.Close")),
			showing(showing(dialog, ButtonPanel.class).get(0), JButton.class).stream().map(JButton::getText).toList()));
		Robot robot = new GuiRobot();
		robot.setAutoDelay(60);
		GuiAcceptanceSupport.activateAndAwaitRenderedWindow(dialog, ((javax.swing.JDialog) dialog).getContentPane(),
			robot, true, "License Escape keyboard fixture");
		GuiAcceptanceSupport.await(() -> {
			var owner = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
			return dialog.isFocused() && owner != null && SwingUtilities.isDescendingFrom(owner, dialog);
		}, "the license dialog did not own keyboard focus");
		robot.keyPress(KeyEvent.VK_ESCAPE);
		robot.keyRelease(KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Esc did not close the license");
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

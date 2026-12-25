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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import javax.swing.JButton;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.application.RecentProjectStore;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.util.ColorLuminance;
import com.microproject.undo.DataFactoryUndoController;

/** The buttons of the welcome dialog show what can be done now. */
class WelcomeDialogButtonsGuiAcceptanceTest {
	@TempDir Path directory;

	@Test
	void createIsTheDefaultButtonAndEveryChoiceReachesTheForm() throws Exception {
		showProject("Task");
		open(this::welcome);
		DialogScreenshotArtifacts.capture(dialog, "welcome-empty");
		SwingUtilities.invokeAndWait(() -> {
			JButton create = welcomeDialog().createProject;
			assertSame(create, welcomeDialog().getRootPane().getDefaultButton());
			assertFalse(create.isSelected(), "a button that is not pressed");
			assertTrue(contrast(create.getForeground(), create.getBackground()) >= 4.5, "contrast of the text");
		});
		Robot robot = new GuiRobot();
		for (String choice : List.of("create", "open", "template")) {
			if (!choice.equals("create")) open(this::welcome);
			GuiAcceptanceSupport.activateAndAwaitRenderedWindow(dialog, ((javax.swing.JDialog) dialog).getContentPane(),
				robot, true, "Welcome " + choice + " keyboard fixture");
			JButton focus = choice.equals("create") ? welcomeDialog().createProject : choice.equals("open")
				? welcomeDialog().openProject : button("welcome.createTemplate");
			SwingUtilities.invokeAndWait(focus::requestFocusInWindow);
			GuiAcceptanceSupport.await(focus::isFocusOwner, choice + " did not acquire keyboard focus");
			robot.waitForIdle();
			// Enter presses the focused button, not always the default one.
			robot.keyPress(KeyEvent.VK_ENTER);
			robot.keyRelease(KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> !dialog.isShowing(), choice + " did not close the dialog");
			WelcomeDialog.Form form = welcomeDialog().getForm();
			assertEquals(choice.equals("create"), form.isCreateProject(), choice);
			assertEquals(choice.equals("open"), form.isOpenProject(), choice);
			assertFalse(form.isManageResources(), choice);
			assertEquals(choice.equals("template") ? "basic" : null, form.getTemplateId(), choice);
		}
	}

	@Test
	void theListButtonsFollowTheSelection() throws Exception {
		RecentProjectStore store = new RecentProjectStore();
		List<Path> files = List.of(directory.resolve("Schedule A.mpo"), directory.resolve("Schedule B.mpo"));
		try {
			for (Path file : files) store.recordOpened(Files.createFile(file).toString());
			showProject("Task");
			open(this::welcome);
			for (int[] expected : new int[][] { { 0, 0, 0 }, { 1, 1, 1 }, { 2, 0, 1 }, { 0, 0, 0 } }) {
				SwingUtilities.invokeAndWait(() -> {
					if (expected[0] == 0) welcomeDialog().recentProjects.clearSelection();
					else welcomeDialog().recentProjects.setSelectionInterval(0, expected[0] - 1);
					String selected = expected[0] + " selected: ";
					assertEquals(expected[1] == 1, button("welcome.openSelected").isEnabled(), selected + "open");
					assertEquals(expected[1] == 1, button("welcome.pin").isEnabled(), selected + "pin");
					assertEquals(expected[2] == 1, button("welcome.remove").isEnabled(), selected + "remove");
				});
			}
		} finally {
			files.forEach(store::remove);
		}
	}

	private Dialog welcome() {
		return WelcomeDialog.getInstance(frame, MenuManager.getInstance(MenuActionMapSupport.noopActionMap()));
	}

	private WelcomeDialog welcomeDialog() {
		return (WelcomeDialog) dialog;
	}

	private JButton button(String key) {
		String text = UsabilityStrings.text(key);
		return showing(dialog, JButton.class).stream().filter(button -> text.equals(button.getText())).findFirst().orElseThrow();
	}

	private static double contrast(Color a, Color b) {
		double first = ColorLuminance.relativeLuminance(a) + 0.05, second = ColorLuminance.relativeLuminance(b) + 0.05;
		return Math.max(first, second) / Math.min(first, second);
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

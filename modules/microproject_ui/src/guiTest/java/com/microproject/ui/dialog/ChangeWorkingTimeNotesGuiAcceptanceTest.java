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
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.dialog.calendar.ChangeWorkingTimeDialogBox;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.undo.DataFactoryUndoController;

/** The notes of the Change Working Time dialog are complete when it opens (#3097). */
class ChangeWorkingTimeNotesGuiAcceptanceTest {
	private static final List<String> NOTES = List.of(Messages.getString("ChangeWorkingTimeDialogBox.ModificationMessage"),
		Messages.getString("ChangeWorkingTimeDialogBox.NotEdiableMessage"));

	@Test
	void calendarNotesAreCompleteWhenTheDialogOpens() throws Exception {
		Project project = showProject("Task");
		open(() -> ChangeWorkingTimeDialogBox.getInstance(frame, project, (WorkingCalendar) project.getWorkCalendar(), null, false, project.getUndoController()));
		DialogScreenshotArtifacts.capture(dialog, "details-calendar");
		SwingUtilities.invokeAndWait(() -> {
			List<JTextArea> notes = showing(dialog, JTextArea.class).stream().filter(area -> NOTES.contains(area.getText())).toList();
			assertEquals(1, notes.size(), "visible notes");
			JTextArea note = notes.get(0);
			assertTrue(note.getHeight() >= note.getPreferredSize().height, "cut: " + note.getHeight());
			assertEquals(note.getParent().getComponent(0).getX(), note.getX(), "left edge");
			assertTrue(note.getWidth() >= note.getParent().getWidth() * 0.95, "width: " + note.getWidth() + " of " + note.getParent().getWidth());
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

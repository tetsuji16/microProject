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
package com.microproject.ui.dialog.assignment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;

import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.undo.DataFactoryUndoController;

/** Table size, sentence, columns and buttons of the assignment dialogs (#3100). */
class AssignmentDialogsLayoutGuiAcceptanceTest {
	@Test
	void replacementTableFillsTheDialogBelowOneSentence() throws Exception {
		DocumentFrame document = showProject();
		Resource engineer = resource(document.getProject(), "Engineer");
		AssignmentDialog[] owner = new AssignmentDialog[1];
		SwingUtilities.invokeAndWait(() -> owner[0] = new AssignmentDialog(document));
		SwingUtilities.invokeLater(() -> ReplaceAssignmentDialog.getReplacementFromDialog(document, owner[0], engineer));
		GuiAcceptanceSupport.await(() -> {
			dialog = Stream.of(owner[0].getOwnedWindows()).filter(ReplaceAssignmentDialog.class::isInstance).map(Dialog.class::cast).findFirst().orElse(null);
			return dialog != null && dialog.isShowing();
		}, "the replacement dialog did not open");
		DialogScreenshotArtifacts.capture(dialog, "assignment-replace");
		int[] heights = new int[2];
		SwingUtilities.invokeAndWait(() -> {
			List<String> labels = showing(((JDialog) dialog).getContentPane(), JLabel.class).stream().map(JLabel::getText).filter(text -> text != null && !text.isBlank()).toList();
			assertEquals(1, labels.size(), "sentence: " + labels);
			assertTrue(labels.get(0).contains("Engineer") && labels.get(0).endsWith(":"), labels.get(0));
			JScrollPane pane = tablePane();
			int bottom = SwingUtilities.convertPoint(pane, 0, pane.getHeight(), dialog).y;
			int buttons = showing(dialog, JButton.class).stream().filter(button -> !button.getText().isBlank())
				.mapToInt(button -> SwingUtilities.convertPoint(button.getParent(), 0, 0, dialog).y).min().orElseThrow();
			assertTrue(buttons - bottom <= 16, "space below the table: " + (buttons - bottom));
			heights[0] = pane.getHeight();
			dialog.setSize(dialog.getWidth(), dialog.getHeight() + 100);
			dialog.validate();
			heights[1] = tablePane().getHeight();
			assertTrue(heights[1] - heights[0] >= 90, "table height " + heights[0] + " -> " + heights[1]);
			checkButtons(2);
			dialog.dispose();
		});
	}

	@Test
	void timesheetShowsItsEntryColumnsAndWholeNames() throws Exception {
		DocumentFrame document = showProject();
		open(() -> new TimesheetDialog(document, List.of()));
		DialogScreenshotArtifacts.capture(dialog, "assignment-timesheet");
		SwingUtilities.invokeAndWait(() -> {
			JTable table = ((TimesheetDialog) dialog).getSpreadSheetPane().getSpreadSheet();
			Rectangle visible = table.getVisibleRect();
			for (int column = 0; column < 4; column++) {
				Rectangle cell = table.getCellRect(0, column, true);
				assertTrue(visible.x == 0 && visible.width >= cell.x + cell.width, "column " + column + " ends at " + (cell.x + cell.width) + " of " + visible);
				Component heading = table.getColumnModel().getColumn(column).getHeaderRenderer()
					.getTableCellRendererComponent(table, table.getColumnName(column), false, false, -1, column);
				assertTrue(cell.width >= heading.getPreferredSize().width, "heading " + column + " needs " + heading.getPreferredSize().width + " of " + cell.width);
			}
			JTable names = ((TimesheetDialog) dialog).getSpreadSheetPane().getSpreadSheet().getRowHeader();
			assertEquals(6, names.getRowCount());
			for (int row = 0; row < names.getRowCount(); row++) {
				Component name = names.prepareRenderer(names.getCellRenderer(row, 0), row, 0);
				assertTrue(names.getVisibleRect().width >= name.getPreferredSize().width, "row heading " + row + ": " + names.getVisibleRect().width + " of " + name.getPreferredSize().width);
			}
			checkButtons(3);
			dialog.dispose();
		});
	}

	@Test
	void assignmentButtonsHaveOneSize() throws Exception {
		DocumentFrame document = showProject();
		open(() -> new AssignmentDialog(document));
		DialogScreenshotArtifacts.capture(dialog, "assignment-assign");
		SwingUtilities.invokeAndWait(() -> {
			checkButtons(4);
			dialog.dispose();
		});
	}

	private JScrollPane tablePane() {
		return showing(dialog, AssignmentEntryPane.class).get(0);
	}

	private void checkButtons(int count) {
		List<JButton> buttons = showing(dialog, JButton.class).stream().filter(button -> button.getText() != null && !button.getText().isBlank()).toList();
		assertTrue(buttons.size() >= count, "buttons: " + buttons.size());
		for (JButton button : buttons) assertEquals(new java.awt.Dimension(92, 30), button.getSize(), button.getText());
	}

	private static Resource resource(Project project, String name) {
		for (Resource resource : project.getResourcePool().getResourceList()) if (name.equals(resource.getName())) return resource;
		throw new AssertionError(name);
	}

	private static NormalTask task(Project project, String name) {
		for (var task : project.getTasks()) if (name.equals(task.getName())) return (NormalTask) task;
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		return task;
	}

	private MainRibbonFrame frame;
	private Dialog dialog;
	private DocumentFrame document;

	@AfterEach
	void closeWindows() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			if (dialog != null) dialog.dispose();
			if (frame != null) frame.dispose();
		});
	}

	private DocumentFrame showProject() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("dialogs", undo), undo);
		project.initialize(false, false);
		project.setName("Dialogs");
		for (String name : List.of("Engineer", "Tester", "Technical writer")) {
			Resource resource = project.getResourcePool().createScriptedResource();
			resource.setName(name);
			for (String task : List.of("Design", "Build"))
				AssignmentService.getInstance().newAssignment(task(project, task), resource, 1.0, 0, this, false);
		}
		SwingUtilities.invokeAndWait(() -> {
			frame = new MainRibbonFrame("Dialog acceptance", null);
			GraphicManager manager = new GraphicManager(frame);
			frame.setGraphicManager(manager);
			manager.initView();
			document = manager.addProjectFrame(project);
			frame.setSize(1280, 760);
			frame.setVisible(true);
		});
		return document;
	}

	private void open(Supplier<Dialog> factory) throws Exception {
		// The main window asks for the focus once more after it opens; a modeless dialog would lose it.
		GuiAcceptanceSupport.await(frame::isActive, "main window is not active");
		GuiRobot robot = new GuiRobot();
		robot.waitForIdle();
		robot.delay(600);
		robot.waitForIdle();
		SwingUtilities.invokeAndWait(() -> {
			dialog = factory.get();
			dialog.setAlwaysOnTop(true);
			dialog.pack();
			dialog.setLocationRelativeTo(frame);
		});
		SwingUtilities.invokeLater(() -> dialog.setVisible(true));
		GuiAcceptanceSupport.await(dialog::isShowing, "dialog did not open");
		SwingUtilities.invokeLater(() -> {
			dialog.toFront();
			dialog.requestFocus();
		});
		GuiAcceptanceSupport.await(dialog::isActive, "dialog is not active");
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

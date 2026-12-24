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
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.util.List;

import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.configuration.FieldDictionary;
import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.task.NormalTask;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.NetworkDiagramGuiSupport;
import com.microproject.ui.view.views.UsageDetailView;
import com.microproject.undo.DataFactoryUndoController;

/** The row headings of the usage grid show the whole field name, and only beside a row of the table (#3114). */
class UsageRowHeadingGuiAcceptanceTest {
	private MainRibbonFrame window;
	private DocumentFrame frame;

	@BeforeEach
	void openProject() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("usage", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setName("Usage");
		for (String name : List.of("First", "Second", "Third")) project.createScriptedTask().setName(name);
		var resource = pool.createScriptedResource();
		resource.setName("Resource");
		for (var task : List.copyOf(project.getTasks()))
			AssignmentService.getInstance().newAssignment((NormalTask) task, resource, 1.0, 0, this, false);
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("Usage acceptance", null);
			GraphicManager manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			frame = manager.addProjectFrame(project);
			window.setSize(1280, 760);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
			window.validate();
		});
		GuiAcceptanceSupport.await(() -> window.isActive(), "the window did not open");
		// Windows fades a new window in; a picture taken before that shows it smaller and without its menus.
		new GuiRobot().delay(800);
	}

	@AfterEach
	void closeWindow() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			if (window != null) window.dispose();
		});
	}

	@Test
	void headingsAreCompleteAndMatchTheRowsOfTheTable() throws Exception {
		for (String usage : List.of(MenuActionConstants.ACTION_TASK_USAGE, MenuActionConstants.ACTION_RESOURCE_USAGE)) {
			activate(MenuActionConstants.ACTION_GANTT);
			activate(MenuActionConstants.ACTION_NO_SUB_WINDOW);
			// The view opens below the task sheet and lists what is selected there.
			activate(usage);
			SwingUtilities.invokeAndWait(() -> {
				var tasks = frame.getTopSpreadSheet();
				tasks.clearSelection();
				tasks.setRowSelectionInterval(0, 2);
			});
			GuiAcceptanceSupport.await(() -> filledRows() > 0, usage + " shows no rows");
			GuiAcceptanceSupport.await(() -> view().getTimeSpreadSheet().getRowHeader().isShowing(), usage + " did not open");
			capture("usage-" + usage);
			check(usage, 1);
			SwingUtilities.invokeAndWait(() -> view().getTimeSpreadSheet().selectFieldArray(field("Field.actualWork")));
			capture("usage-two-" + usage);
			check(usage, 2);
			SwingUtilities.invokeAndWait(() -> view().getTimeSpreadSheet().selectFieldArray(field("Field.actualWork")));
			check(usage, 1);
		}
	}

	private void check(String usage, int fields) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			window.validate();
			JTable headings = view().getTimeSpreadSheet().getRowHeader();
			int width = headings.getColumnModel().getColumn(0).getWidth();
			assertEquals(width, headings.getParent().getWidth(), usage + ": the visible part of the headings");
			int headed = 0;
			for (int row = 0; row < headings.getRowCount(); row++) {
				Object value = headings.getValueAt(row, 0);
				JLabel label = (JLabel) headings.prepareRenderer(headings.getCellRenderer(row, 0), row, 0);
				int text = label.getFontMetrics(label.getFont()).stringWidth(label.getText());
				assertTrue(text + 12 <= width, usage + ": " + label.getText() + " needs " + text + " of " + width);
				if (value != null && !value.toString().isEmpty()) headed++;
			}
			int filled = filledRows();
			assertTrue(filled > 0, usage + ": rows");
			assertEquals(filled * fields, headed, usage + ": headings beside " + filled + " rows");
		});
	}

	private int filledRows() {
		var table = view().getSpreadSheet();
		int filled = 0;
		for (int row = 0; row < table.getRowCount(); row++) {
			var node = table.getNodeAtRow(row);
			if (node != null && !node.isVoid()) filled++;
		}
		return filled;
	}

	private void capture(String name) throws Exception {
		NetworkDiagramGuiSupport.capture(new GuiRobot(), window, name);
	}

	private static Field field(String id) {
		return FieldDictionary.getInstance().getFieldFromId(id);
	}

	private UsageDetailView view() {
		return (UsageDetailView) (frame.getActiveBottomView() instanceof UsageDetailView ? frame.getActiveBottomView() : frame.getActiveTopView());
	}

	private void activate(String view) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			frame.activateView(view);
			window.validate();
		});
	}
}

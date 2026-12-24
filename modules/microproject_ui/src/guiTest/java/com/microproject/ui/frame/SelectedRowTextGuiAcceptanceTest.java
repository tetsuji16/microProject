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

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Set;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.NetworkDiagramGuiSupport;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.undo.DataFactoryUndoController;

/** The text beside a Gantt bar stands on the color of its row, also when the row is selected (#3171). */
class SelectedRowTextGuiAcceptanceTest {
	private MainRibbonFrame window;
	private DocumentFrame frame;

	@BeforeEach
	void openProject() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("usage", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setName("Selected row");
		for (String name : List.of("First", "Second", "Third")) project.createScriptedTask().setName(name);
		var resource = pool.createScriptedResource();
		resource.setName("Resource");
		for (var task : List.copyOf(project.getTasks()))
			AssignmentService.getInstance().newAssignment((NormalTask) task, resource, 1.0, 0, this, false);
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("Selected row acceptance", null);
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
	void theTextOfASelectedRowStandsOnTheSelectionColor() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var tasks = frame.getTopSpreadSheet();
			tasks.clearSelection();
			tasks.setRowSelectionInterval(1, 1);
		});
		Gantt[] gantt = new Gantt[1];
		GuiAcceptanceSupport.await(() -> (gantt[0] = find(window)) != null && gantt[0].getHighlightedRows().equals(Set.of(1)),
			"the chart does not show the selection");
		new GuiRobot().waitForIdle();
		NetworkDiagramGuiSupport.capture(new GuiRobot(), window, "selected-row.png");
		SwingUtilities.invokeAndWait(() -> {
			var visible = gantt[0].getVisibleRect();
			BufferedImage image = new BufferedImage(visible.width, visible.height, BufferedImage.TYPE_INT_RGB);
			Graphics2D graphics = image.createGraphics();
			graphics.translate(-visible.x, -visible.y);
			graphics.setClip(visible);
			gantt[0].paint(graphics);
			graphics.dispose();
			int chart = image.getRGB(0, image.getHeight() - 1);
			int top = gantt[0].getRowHeights().yOf(1) - visible.y;
			int height = gantt[0].getRowHeights().heightOf(1);
			int selection = FlatUiSupport.spreadsheetRangeSelectionBackground().getRGB();
			int text = 0;
			// The lines above the bar, where only the text and the row itself are painted.
			for (int y = top + 2; y < top + height / 4 + 1; y++) {
				for (int x = 0; x < image.getWidth(); x++) {
					int color = image.getRGB(x, y);
					assertNotEquals(chart, color, "the chart color shows in the selected row at " + x + "," + (y - top));
					if (color != selection) text++;
				}
			}
			assertTrue(text > 0, "the row shows no text");
		});
	}

	private static Gantt find(Container parent) {
		for (Component child : parent.getComponents()) {
			if (child instanceof Gantt gantt && gantt.isShowing()) return gantt;
			if (child instanceof Container container && find(container) instanceof Gantt gantt) return gantt;
		}
		return null;
	}
}

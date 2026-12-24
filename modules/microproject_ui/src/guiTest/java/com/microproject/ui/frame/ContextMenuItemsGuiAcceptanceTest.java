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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

import javax.swing.DefaultButtonModel;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.NetworkDiagramGuiSupport;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.gantt.GanttPopupMenu;
import com.microproject.ui.view.graph.GraphUI;
import com.microproject.undo.DataFactoryUndoController;

/** The items of the context menus can be told apart (#3115). */
class ContextMenuItemsGuiAcceptanceTest {
	private MainRibbonFrame window;
	private DocumentFrame frame;

	@BeforeEach
	void openProject() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("menus", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setName("Menus");
		for (String name : List.of("First", "Second", "Third")) project.createScriptedTask().setName(name);
		pool.createScriptedResource().setName("Resource");
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("Menu acceptance", null);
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

	private JPopupMenu popup;

	@Test
	void editItemsHaveTheirOwnNamesInTheUsualOrder() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var table = frame.getTopSpreadSheet();
			table.setRowSelectionInterval(0, 0);
			popup = table.getPopup();
			popup.show(table, 40, 20);
		});
		GuiAcceptanceSupport.await(() -> popup.isShowing(), "the menu of a task row did not open");
		capture("menu-row");
		SwingUtilities.invokeAndWait(() -> {
			List<JMenuItem> items = items();
			List<String> names = items.stream().map(JMenuItem::getText).toList();
			assertEquals(names.size(), new HashSet<>(names).size(), "names that appear twice: " + names);
			List<String> edit = items.stream().map(JMenuItem::getName).filter(name -> name != null
				&& name.matches("popup\\.(Cut|Copy|Paste|PasteInsert)")).toList();
			assertEquals(List.of(MenuActionConstants.ACTION_CUT, MenuActionConstants.ACTION_COPY, MenuActionConstants.ACTION_PASTE,
				MenuActionConstants.ACTION_PASTE_INSERT).stream().map(id -> "popup." + id).toList(), edit);
		});
	}

	@Test
	void independentSwitchesOfTheChartHaveACheckMark() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Gantt chart = UiComponentWalker.flatten(window).stream().filter(Gantt.class::isInstance).map(Gantt.class::cast)
				.filter(Component::isShowing).findFirst().orElseThrow();
			popup = new GanttPopupMenu(((GraphUI) chart.getUI()).getInteractor());
			var visible = chart.getVisibleRect();
			popup.show(chart, visible.x + 120, visible.y + 100);
		});
		GuiAcceptanceSupport.await(() -> popup.isShowing(), "the menu of the chart did not open");
		capture("menu-chart");
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(items().stream().filter(JCheckBoxMenuItem.class::isInstance).count() >= 4, "switches");
			assertEquals(0, items().stream().filter(JRadioButtonMenuItem.class::isInstance).count(), "round marks outside a group");
			List<JMenuItem> grouped = UiComponentWalker.flatten(popup).stream().filter(JRadioButtonMenuItem.class::isInstance).map(JMenuItem.class::cast).toList();
			for (JMenuItem item : grouped)
				assertNotNull(((DefaultButtonModel) item.getModel()).getGroup(), item.getText() + " is one of several choices");
		});
	}

	private void capture(String name) throws Exception {
		GuiRobot robot = new GuiRobot();
		robot.waitForIdle();
		robot.delay(300);
		NetworkDiagramGuiSupport.capture(robot, window, name);
	}

	private List<JMenuItem> items() {
		return Arrays.stream(popup.getComponents()).filter(JMenuItem.class::isInstance).map(JMenuItem.class::cast).toList();
	}
}

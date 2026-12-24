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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.List;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.view.views.UsageDetailView;
import com.microproject.undo.DataFactoryUndoController;

/** The usage views open below every kind of view, also below one without a table (#3094). */
class UsageBelowOtherViewsGuiAcceptanceTest {
	private static final List<String> USAGE_VIEWS = List.of(MenuActionConstants.ACTION_TASK_USAGE, MenuActionConstants.ACTION_RESOURCE_USAGE);
	private MainRibbonFrame window;
	private DocumentFrame frame;
	private Thread.UncaughtExceptionHandler previousHandler;
	private final List<Throwable> failures = new ArrayList<>();

	@BeforeEach
	void openProject() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		previousHandler = Thread.getDefaultUncaughtExceptionHandler();
		Thread.setDefaultUncaughtExceptionHandler((thread, failure) -> failures.add(failure));
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("usage", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setName("Usage");
		for (String name : List.of("First", "Second", "Third")) project.createScriptedTask().setName(name);
		pool.createScriptedResource().setName("Resource");
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("Usage acceptance", null);
			GraphicManager manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			frame = manager.addProjectFrame(project);
			window.setSize(1280, 760);
			window.validate();
		});
	}

	@AfterEach
	void closeWindow() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			if (window != null) window.dispose();
		});
		if (previousHandler != null) Thread.setDefaultUncaughtExceptionHandler(previousHandler);
	}

	@ParameterizedTest
	@ValueSource(strings = { MenuActionConstants.ACTION_WBS, MenuActionConstants.ACTION_RBS, MenuActionConstants.ACTION_NETWORK,
		MenuActionConstants.ACTION_CALENDAR_VIEW, MenuActionConstants.ACTION_REPORT })
	void usageOpensBelowAViewWithoutATable(String top) throws Exception {
		for (String usage : USAGE_VIEWS) {
			activate(MenuActionConstants.ACTION_GANTT);
			SwingUtilities.invokeAndWait(() -> frame.getTopSpreadSheet().setRowSelectionInterval(0, 0));
			activate(MenuActionConstants.ACTION_NO_SUB_WINDOW);
			activate(top);
			activate(usage);
			SwingUtilities.invokeAndWait(() -> assertInstanceOf(UsageDetailView.class, frame.getActiveBottomView(), usage));
			// The other order: the view without a table replaces the chart above the open usage view.
			activate(MenuActionConstants.ACTION_GANTT);
			activate(usage);
			activate(top);
		}
		SwingUtilities.invokeAndWait(() -> { });
		assertEquals(List.of(), failures);
	}

	@Test
	void selectionInTheChartStillFiltersTheUsage() throws Exception {
		activate(MenuActionConstants.ACTION_GANTT);
		activate(MenuActionConstants.ACTION_TASK_USAGE);
		for (int row = 0; row < 3; row++) {
			int selected = row;
			SwingUtilities.invokeAndWait(() -> {
				frame.getTopSpreadSheet().setRowSelectionInterval(selected, selected);
				var usage = ((UsageDetailView) frame.getActiveBottomView()).getSpreadSheet();
				List<Object> shown = new ArrayList<>();
				for (int i = 0; i < usage.getRowCount(); i++) {
					var node = usage.getNodeAtRow(i);
					if (node != null && node.getImpl() instanceof com.microproject.model.task.Task task) shown.add(task.getName());
				}
				assertEquals(List.of(List.of("First", "Second", "Third").get(selected)), shown);
			});
		}
		assertEquals(List.of(), failures);
	}

	private void activate(String view) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			frame.activateView(view);
			window.validate();
		});
	}
}

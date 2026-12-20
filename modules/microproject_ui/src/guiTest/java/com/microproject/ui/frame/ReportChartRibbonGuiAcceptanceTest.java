/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.Window;
import java.util.List;
import java.util.ResourceBundle;

import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JList;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.ribbon.RibbonController;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/** Exercise the visible Charts and Histogram routes in the real ribbon window. */
class ReportChartRibbonGuiAcceptanceTest {
	private MainRibbonFrame window;
	private GraphicManager manager;
	private boolean previousRibbonUi;
	private boolean previousNewLook;
	private RibbonDisplayMode previousRibbonDisplayMode;

	@AfterEach
	void closeWindow() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (Window owned : Window.getWindows())
				if (owned instanceof JDialog dialog && dialog.isShowing()) dialog.dispose();
			if (manager != null) manager.cleanUp();
			if (window != null) window.dispose();
		});
		Environment.setRibbonUI(previousRibbonUi);
		Environment.setNewLook(previousNewLook);
		if (previousRibbonDisplayMode != null) RibbonDisplayPreferences.save(previousRibbonDisplayMode);
	}

	@Test
	void chartLegendAndHistogramUseDifferentVisibleData() throws Exception {
		previousRibbonUi = Environment.isRibbonUI();
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setRibbonUI(true);
		Environment.setNewLook(true);
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("report chart", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		var worker = (com.microproject.model.resource.ResourceImpl) pool.createScriptedResource();
		worker.setName("Chart worker");
		var task = project.createScriptedTask();
		task.setName("Chart task");
		task.setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		AssignmentService.getInstance().newAssignment(task, worker, 1D, 0L, this);
		project.recalculate();
		showProject(project);
		var robot = new GuiRobot();
		robot.setAutoDelay(45);
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.isShowing() && manager.getCurrentFrame() != null),
				"project window did not become visible");
		var reportTab = GuiAcceptanceSupport.findShowingButtonByText(window,
				ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ReportRibbonTask.title"));
		click(robot, screenBounds(reportTab));
		GuiAcceptanceSupport.await(() -> onEdt(reportTab::isSelected), "Report ribbon did not open");
		clickCommand(robot, "RibbonCharts");
		var frame = onEdt(manager::getCurrentFrame);
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveBottomView() == frame.getChartView()
				&& frame.getChartView().isShowing()), "Report Chart did not open");
		var chart = onEdt(frame::getChartView);
		SwingUtilities.invokeAndWait(() -> chart.restoreSelection(new com.microproject.ui.view.views.ChartView.SelectionState(
				List.of(task), List.of(worker))));
		var legend = onEdt(() -> showing(chart, JList.class));
		var chartPanel = onEdt(() -> showing(chart, com.microproject.ui.view.chart.TimeChartPanel.class));
		var work = com.microproject.model.assignment.HasTimeDistributedData.workTypes;
		assertEquals(List.of(work[0], work[1], work[2]), onEdt(legend::getSelectedValuesList));
		assertEquals(3, onEdt(() -> chartPanel.getChart().getXYPlot().getDataset().getSeriesCount()));
		var target = onEdt(() -> {
			var cell = legend.getCellBounds(1, 1);
			var origin = legend.getLocationOnScreen();
			cell.translate(origin.x, origin.y);
			return cell;
		});
		click(robot, target);
		GuiAcceptanceSupport.await(() -> onEdt(() -> {
			var data = chartPanel.getChart().getXYPlot().getDataset();
			return data.getSeriesCount() == 1 && work[1].toString().equals(data.getSeriesKey(0));
		}), "clicking Actual Work did not change the visible plot");
		if (!onEdt(reportTab::isSelected)) click(robot, screenBounds(reportTab));
		clickCommand(robot, "RibbonHistogram");
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveBottomView() == frame.getHistogramView()
				&& frame.getHistogramView().isShowing()), "Histogram did not open");
		var histogram = onEdt(frame::getHistogramView);
		SwingUtilities.invokeAndWait(() -> histogram.restoreSelection(new com.microproject.ui.view.views.ChartView.SelectionState(
				List.of(task), List.of(worker))));
		var histogramPanel = onEdt(() -> showing(histogram, com.microproject.ui.view.chart.TimeChartPanel.class));
		assertFalse(onEdt(() -> showing(histogram, JList.class).isEnabled()));
		assertEquals("ALLOCATED_FILTERED", onEdt(() -> {
			var plot = histogramPanel.getChart().getXYPlot();
			for (int i = 0; i < plot.getDatasetCount(); i++) {
				var data = plot.getDataset(i);
				if (data != null && data.getSeriesCount() != 0 && "ALLOCATED_FILTERED".equals(data.getSeriesKey(0)))
					return data.getSeriesKey(0);
			}
			return null;
		}));
		assertTrue(onEdt(() -> Boolean.TRUE.equals(frame.getMenuManager().getActionFromId(
				com.microproject.ui.menu.MenuActionConstants.ACTION_DETAILS).getValue(javax.swing.Action.SELECTED_KEY))));
		boolean dirtyBeforeNavigation = onEdt(project::isDirty);
		// Category choices carry the same command ID as direct toggles but are selectors.
		SwingUtilities.invokeAndWait(() -> {
			var item = new javax.swing.JToggleButton(); // gallery cell, not the direct toggle
			item.setActionCommand("RibbonHistogram");
			var select = manager.getAction(com.microproject.ui.menu.MenuActionConstants.ACTION_HISTOGRAM);
			select.actionPerformed(new java.awt.event.ActionEvent(this, java.awt.event.ActionEvent.ACTION_PERFORMED,
					com.microproject.ui.menu.MenuActionConstants.ACTION_HISTOGRAM));
			select.actionPerformed(
					new java.awt.event.ActionEvent(item, java.awt.event.ActionEvent.ACTION_PERFORMED, "RibbonHistogram"));
		});
		assertTrue(onEdt(() -> frame.getActiveBottomView() == histogram && histogram.isShowing()));
		if (!onEdt(reportTab::isSelected)) click(robot, screenBounds(reportTab));
		clickCommand(robot, "RibbonHistogram");
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveBottomView() == null
				&& !histogram.isShowing()), "second Histogram click did not close the lower pane");
		assertFalse(onEdt(() -> Boolean.TRUE.equals(frame.getMenuManager().getActionFromId(
				com.microproject.ui.menu.MenuActionConstants.ACTION_DETAILS).getValue(javax.swing.Action.SELECTED_KEY))));
		if (!onEdt(reportTab::isSelected)) click(robot, screenBounds(reportTab));
		clickCommand(robot, "RibbonCharts");
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveBottomView() == chart && chart.isShowing()),
				"Chart did not reopen after closing Histogram");
		if (!onEdt(reportTab::isSelected)) click(robot, screenBounds(reportTab));
		clickCommand(robot, "RibbonCharts");
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveBottomView() == null && !chart.isShowing()),
				"second Chart click did not close the lower pane");
		if (!onEdt(reportTab::isSelected)) click(robot, screenBounds(reportTab));
		clickCommand(robot, "RibbonReport");
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveTopView() == frame.getReportView()
				&& ((Component) frame.getActiveTopView()).isShowing()), "Report did not replace the upper view");
		var viewTab = GuiAcceptanceSupport.findShowingButtonByText(window,
				ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title"));
		click(robot, screenBounds(viewTab));
		click(robot, screenBounds(RibbonGuiSupport.openAndFindLowerView(robot, window, "RibbonReportDetailGantt")));
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveTopView() == frame.getReportView()
				&& ((Component) frame.getReportView()).isShowing()
				&& frame.getActiveBottomView() == frame.getGanttView()
				&& frame.getGanttView().isShowing()), "Report and lower Gantt must both stay visible");
		assertLowerPickerCaption(robot, "RibbonReportDetailGantt");
		var lowerSheet = onEdt(() -> frame.getGanttView().getSpreadSheet());
		int workspaceContext = com.microproject.workspace.SavableToWorkspace.VIEW;
		SwingUtilities.invokeAndWait(() -> {
			var saved = frame.createWorkspace(workspaceContext);
			frame.restoreWorkspace(saved, workspaceContext);
			frame.restoreWorkspace(saved, workspaceContext);
			assertTrue(frame.getActiveTopView() == frame.getReportView());
			assertTrue(frame.getActiveBottomView() == frame.getGanttView());
			assertEquals(1L, java.util.Arrays.stream(lowerSheet.getSelectionNodeListeners())
					.filter(listener -> listener == frame).count(),
					"same-session restores must leave only one lower selection listener");
		});
		var taskNode = project.getTaskModel().search(task);
		var lowerCell = onEdt(() -> {
			int row = lowerSheet.taskNodeToViewRow(taskNode);
			assertTrue(row >= 0, "the lower Gantt must contain the actual project task");
			int nameColumn = -1;
			var model = (com.microproject.ui.view.spreadsheet.SpreadSheetModel) lowerSheet.getModel();
			for (int col = 0; col < lowerSheet.getColumnCount(); col++) {
				var field = model.getFieldInColumn(lowerSheet.convertColumnIndexToModel(col));
				if (field != null && field.isNameField()) { nameColumn = col; break; }
			}
			assertTrue(nameColumn >= 0, "the lower Gantt task name must be editable");
			var bounds = lowerSheet.getCellRect(row, nameColumn, true);
			var origin = lowerSheet.getLocationOnScreen();
			bounds.translate(origin.x, origin.y);
			return bounds;
		});
		click(robot, lowerCell);
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveSpreadSheet() == lowerSheet
				&& lowerSheet.isFocusOwner() && lowerSheet.getSelectedNodes().contains(taskNode)),
				"clicking the lower Gantt task must focus and select the real project row");
		assertEquals(dirtyBeforeNavigation, onEdt(project::isDirty));
		String oldName = onEdt(task::getName);
		press(robot, java.awt.event.KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> onEdt(lowerSheet::isEditing), "lower task cell did not enter editing");
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		press(robot, java.awt.event.KeyEvent.VK_A);
		robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
		press(robot, java.awt.event.KeyEvent.VK_X);
		press(robot, java.awt.event.KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> onEdt(() -> "x".equals(task.getName()) && !lowerSheet.isEditing()),
				"lower task edit must commit to the document");
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		press(robot, java.awt.event.KeyEvent.VK_Z);
		robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> onEdt(() -> oldName.equals(task.getName())),
				"one Undo must reverse the physical lower task edit");
		clickCommand(robot, "RibbonDetails");
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveTopView() == frame.getReportView()
				&& frame.getActiveBottomView() == null && !frame.getGanttView().isShowing()),
				"Details must close only the lower Gantt");
		assertLowerPickerCaption(robot, "RibbonDetailsViewPicker");
		assertEquals(0L, onEdt(() -> java.util.Arrays.stream(lowerSheet.getSelectionNodeListeners())
				.filter(listener -> listener == frame).count()));
		clickCommand(robot, "RibbonDetails");
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveBottomView() == frame.getGanttView()
				&& frame.getGanttView().isShowing()), "Details must restore the lower Gantt");
		assertLowerPickerCaption(robot, "RibbonReportDetailGantt");
		SwingUtilities.invokeAndWait(() -> window.setSize(1190, 700));
		assertLowerPickerCaption(robot, "RibbonReportDetailGantt");
		RibbonGuiSupport.openAndFindLowerView(robot, window, "RibbonReportDetailGantt");
		press(robot, java.awt.event.KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveBottomView() == frame.getGanttView()
				&& frame.getActiveTopView() == frame.getReportView()), "closing the picker must keep the same lower view");
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		var gantt = GuiAcceptanceSupport.findShowingButtonByText(window,
				com.microproject.i18n.Messages.getString("ReportView.ShowGantt"));
		click(robot, screenBounds(gantt));
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame() == frame
				&& frame.getActiveTopView() == frame.getGanttView()
				&& frame.getGanttView().isShowing()
				&& frame.getActiveBottomView() == null
				&& com.microproject.ui.menu.MenuActionConstants.ACTION_GANTT.equals(frame.getTopViewId())),
				"Report did not display the same document's standard Gantt chart");
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getTopSpreadSheet() != null
				&& frame.getTopSpreadSheet().isFocusOwner()),
				"the returned Gantt task table did not own keyboard focus without another click");
		assertEquals(dirtyBeforeNavigation, onEdt(project::isDirty));
		// Exercise the stale-owner guard only after proving the physical navigation
		// in a single active window. Native activation after switching A/B is asynchronous.
		if (!onEdt(reportTab::isSelected)) click(robot, screenBounds(reportTab));
		clickCommand(robot, "RibbonReport");
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveTopView() == frame.getReportView()
				&& ((Component) frame.getActiveTopView()).isShowing()), "report A did not reopen");
		if (!onEdt(viewTab::isSelected)) click(robot, screenBounds(viewTab));
		click(robot, screenBounds(RibbonGuiSupport.openAndFindLowerView(robot, window, "RibbonReportDetailGantt")));
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveBottomView() == frame.getGanttView()),
				"document A must have an active split before switching to document B");
		var inactiveReportButton = GuiAcceptanceSupport.findShowingButtonByText(window,
				com.microproject.i18n.Messages.getString("ReportView.ShowGantt"));
		// A queued action from report A must not change document B's current view.
		SwingUtilities.invokeAndWait(() -> {
			var peerUndo = new DataFactoryUndoController();
			var peer = Project.createProject(ResourcePool.createRourcePool("second report document", peerUndo), peerUndo);
			peer.initialize(false, false);
			var peerFrame = manager.addProjectFrame(peer);
			manager.setCurrentFrame(peerFrame);
			peerFrame.activateView(com.microproject.ui.menu.MenuActionConstants.ACTION_TASK_SHEET);
			var detailAction = manager.getAction(com.microproject.ui.menu.MenuActionConstants.ACTION_REPORT_DETAIL_GANTT);
			assertFalse(detailAction.isEnabled(), "the lower Gantt action must be disabled outside Report");
			inactiveReportButton.doClick(0);
			assertEquals(com.microproject.ui.menu.MenuActionConstants.ACTION_TASK_SHEET, peerFrame.getTopViewId());
			assertTrue(peerFrame.getActiveBottomView() == null, "B must not inherit A's lower pane");
			assertTrue(frame.getActiveTopView() == frame.getReportView());
			assertTrue(frame.getActiveBottomView() == frame.getGanttView(), "A retains its own split");
			assertEquals(1L, java.util.Arrays.stream(lowerSheet.getSelectionNodeListeners())
					.filter(listener -> listener == frame).count());
		});
	}

	private void assertLowerPickerCaption(Robot robot, String currentId) throws Exception {
		var picker = RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonDetailsViewPicker");
		String label = ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString(currentId + ".text");
		GuiAcceptanceSupport.await(() -> onEdt(() -> label.equals(picker.getAccessibleContext().getAccessibleDescription())
				&& (label.equals(picker.getText()) || label.startsWith(picker.getText().replace("…", "")))),
				"the displayed lower-view selection must name " + label);
	}

	private static void press(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
	}

	private static <T extends Component> T showing(Container parent, Class<T> kind) {
		for (Component child : parent.getComponents()) {
			if (child.isShowing() && kind.isInstance(child)) return kind.cast(child);
			if (child instanceof Container container) {
				T found = showing(container, kind);
				if (found != null) return found;
			}
		}
		return null;
	}

	private void showProject(Project project) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject - report chart acceptance", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			RibbonController ribbon = findRibbonController(window);
			if (ribbon == null) throw new AssertionError("application ribbon controller was not installed");
			ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
			manager.addProjectFrame(project);
			window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
			window.setSize(1600, 700);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(false);
			window.setVisible(true);
			window.toFront();
			window.requestFocus();
		});
	}

	private void clickCommand(Robot robot, String commandId) throws Exception {
		AbstractButton button = RibbonGuiSupport.findVisibleOrExpand(robot, window, commandId);
		click(robot, screenBounds(button));
	}

	private static RibbonController findRibbonController(Container container) {
		for (Component component : container.getComponents()) {
			if (component instanceof RibbonController ribbon) return ribbon;
			if (component instanceof Container child) {
				RibbonController found = findRibbonController(child);
				if (found != null) return found;
			}
		}
		return null;
	}
}

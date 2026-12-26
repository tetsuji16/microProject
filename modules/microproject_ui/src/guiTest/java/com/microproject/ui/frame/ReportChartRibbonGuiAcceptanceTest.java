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
import javax.swing.JTree;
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
import com.microproject.ui.testsupport.review.ScreenPicture;
import com.microproject.ui.view.views.ChartView;
import com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeEvent;
import com.microproject.ui.ribbon.RibbonController;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/** Exercise the visible Charts and Histogram routes in the real ribbon window. */
class ReportChartRibbonGuiAcceptanceTest {
	private MainRibbonFrame window;
	private GraphicManager manager;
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
		Environment.setNewLook(previousNewLook);
		if (previousRibbonDisplayMode != null) RibbonDisplayPreferences.save(previousRibbonDisplayMode);
	}

	@Test
	void chartLegendAndHistogramUseDifferentVisibleData() throws Exception {
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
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
		var target = onEdt(() -> GuiAcceptanceSupport.visibleListCellOnScreen(legend, 1));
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
		var originalWindowBounds = onEdt(window::getBounds);
		SwingUtilities.invokeAndWait(() -> window.setSize(840, originalWindowBounds.height));
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.getWidth() == 840),
				"test requires a compact window");
		assertCompactLowerPickerCaption(robot, "RibbonDetailsViewPicker");
		click(robot, screenBounds(RibbonGuiSupport.openAndFindLowerView(robot, window, "RibbonReportDetailGantt")));
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveTopView() == frame.getReportView()
				&& ((Component) frame.getReportView()).isShowing()
				&& frame.getActiveBottomView() == frame.getGanttView()
				&& frame.getGanttView().isShowing()), "Report and lower Gantt must both stay visible");
		assertCompactLowerPickerCaption(robot, "RibbonReportDetailGantt");
		press(robot, java.awt.event.KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveBottomView() == frame.getGanttView()),
				"dismissing the compact selector must not change the lower view");
		SwingUtilities.invokeAndWait(() -> window.setBounds(originalWindowBounds));
		assertLowerPickerCaption(robot, "RibbonReportDetailGantt");
		var actualReport = onEdt(frame::getReportView);
		var actualLower = onEdt(frame::getActiveBottomView);
		clickCommand(robot, "RibbonTimeline");
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.isTimelineVisible()
				&& frame.getActiveTopView() == actualReport && ((Component) actualReport).isShowing()
				&& frame.getActiveBottomView() == actualLower && ((Component) actualLower).isShowing()),
				"adding Timeline must preserve the exact visible Report and lower Gantt");
		clickCommand(robot, "RibbonTimeline");
		GuiAcceptanceSupport.await(() -> onEdt(() -> !frame.isTimelineVisible()
				&& frame.getActiveTopView() == actualReport && ((Component) actualReport).isShowing()
				&& frame.getActiveBottomView() == actualLower && ((Component) actualLower).isShowing()),
				"removing Timeline must restore the exact visible Report and lower Gantt");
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
		SwingUtilities.invokeAndWait(() -> window.setSize(840, originalWindowBounds.height));
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.getWidth() == 840),
				"same-proxy check requires the compact width");
		var livePicker = RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonDetailsViewPicker");
		var liveGroup = onEdt(() -> SwingUtilities.getAncestorOfClass(javax.swing.JPopupMenu.class, livePicker));
		assertTrue(onEdt(() -> liveGroup != null && liveGroup.isShowing()),
				"Details toggle must start with a live compact selector");
		assertPickerCaption(livePicker, "RibbonReportDetailGantt");
		var liveDetails = onEdt(() -> RibbonGuiSupport.findCommand(liveGroup, "RibbonDetails"));
		assertTrue(onEdt(() -> liveDetails instanceof AbstractButton && liveDetails.isShowing()),
				"Details checkbox must be in the same visible popup");
		var groupHidden = new java.util.concurrent.atomic.AtomicInteger();
		SwingUtilities.invokeAndWait(() -> ((javax.swing.JPopupMenu) liveGroup).addPopupMenuListener(
				new javax.swing.event.PopupMenuListener() {
					public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent event) { }
					public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent event) { groupHidden.incrementAndGet(); }
					public void popupMenuCanceled(javax.swing.event.PopupMenuEvent event) { groupHidden.incrementAndGet(); }
				}));
		click(robot, screenBounds(liveDetails));
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveTopView() == frame.getReportView()
				&& frame.getActiveBottomView() == null && !frame.getGanttView().isShowing()),
				"Details must close only the lower Gantt");
		assertTrue(onEdt(() -> livePicker.isShowing() && liveGroup.isShowing()
				&& SwingUtilities.getAncestorOfClass(javax.swing.JPopupMenu.class, livePicker) == liveGroup),
				"Details must leave this same compact group and picker open");
		assertPickerCaption(livePicker, "RibbonDetailsViewPicker");
		assertEquals(0L, onEdt(() -> java.util.Arrays.stream(lowerSheet.getSelectionNodeListeners())
				.filter(listener -> listener == frame).count()));
		click(robot, screenBounds(liveDetails));
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveBottomView() == frame.getGanttView()
				&& frame.getGanttView().isShowing()), "Details must restore the lower Gantt");
		assertTrue(onEdt(() -> livePicker.isShowing() && liveGroup.isShowing()),
				"re-enabling Details must still use the same compact picker");
		assertPickerCaption(livePicker, "RibbonReportDetailGantt");
		assertEquals(0, groupHidden.get(), "the same compact group must never close during either toggle");
		press(robot, java.awt.event.KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> onEdt(() -> !liveGroup.isShowing() && !livePicker.isShowing()),
				"Esc must dismiss the compact popup before breaking its layout");
		int mediumWidth = onEdt(() -> {
			var screen = window.getGraphicsConfiguration();
			var insets = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(screen);
			return Math.min(1190, screen.getBounds().width - insets.left - insets.right);
		});
		assertTrue(mediumWidth > 840, "medium-width range needs more screen area than the compact fixture");
		SwingUtilities.invokeAndWait(() -> window.setSize(mediumWidth, 700));
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.getWidth() == mediumWidth),
				"medium-width window bounds did not settle at " + mediumWidth);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "medium-width ribbon layout after closing the compact group");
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

	@Test
	void physicalListRowClicksReachNormalClippedAndOffscreenRows() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		previousNewLook = Environment.isNewLook();
		var list = onEdt(() -> new JList<>(new String[] {"Work", "Actual Work", "Remaining Work", "Baseline Work", "Cost"}));
		var frame = onEdt(() -> {
			var f = new javax.swing.JFrame();
			f.setUndecorated(true);
			list.setFixedCellHeight(24);
			var scroll = new javax.swing.JScrollPane(list);
			scroll.getViewport().setPreferredSize(new java.awt.Dimension(140, 32));
			f.setContentPane(scroll);
			f.pack();
			f.setLocationRelativeTo(null);
			f.setVisible(true);
			f.toFront();
			list.requestFocusInWindow();
			return f;
		});
		try {
			var robot = new GuiRobot();
			GuiAcceptanceSupport.await(() -> onEdt(() -> frame.isActive() && list.isFocusOwner()),
					"list fixture did not receive desktop focus");
			for (int index : new int[] {0, 1, 4}) {
				var target = onEdt(() -> {
					var cell = list.getCellBounds(index, index);
					var viewport = list.getVisibleRect();
					if (index == 0) assertTrue(viewport.contains(cell), "ordinary row must be fully visible");
					if (index == 1) {
						assertTrue(viewport.intersects(cell));
						assertFalse(viewport.contains(cell.getCenterX(), cell.getCenterY()), "row center must be clipped");
					}
					if (index == 4) assertFalse(viewport.intersects(cell), "last row must start off screen");
					var bounds = GuiAcceptanceSupport.visibleListCellOnScreen(list, index);
					if (index != 4) assertEquals(viewport, list.getVisibleRect(), "a visible target must not scroll");
					return bounds;
				});
				click(robot, target);
				GuiAcceptanceSupport.await(() -> onEdt(list::getSelectedIndex) == index,
						"physical click missed list row " + index);
			}
		} finally {
			SwingUtilities.invokeAndWait(frame::dispose);
		}
	}

	@Test
	void assignedResourceNameFitsAndStaysInPlaceInBothCharts() throws Exception {
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		var project = filterProject("legend");
		var worker = project.getResourcePool().getResourceList().getFirst();
		worker.setName("Engineering team (external)");
		var task = project.createScriptedTask();
		task.setName("Assigned task");
		AssignmentService.getInstance().newAssignment(task, worker, 1D, 0L, this);
		project.recalculate();
		showProject(project);
		var robot = new GuiRobot();
		var frame = onEdt(manager::getCurrentFrame);
		for (String command : List.of("RibbonCharts", "RibbonHistogram")) {
			selectRibbonTab(robot, "ReportRibbonTask");
			clickCommand(robot, command);
			ChartView chart = onEdt(() -> command.equals("RibbonCharts") ? frame.getChartView() : frame.getHistogramView());
			GuiAcceptanceSupport.await(() -> onEdt(chart::isShowing), "the chart did not open");
			SwingUtilities.invokeAndWait(() -> checkAssignmentMarker(chart, task, worker));
		}
	}

	/** Exercise the same cached tree before, during and after selection; do not ask the renderer to remeasure it. */
	private static void checkAssignmentMarker(ChartView chart, com.microproject.model.task.NormalTask task,
			com.microproject.model.resource.Resource worker) {
		JTree tree = showing(chart, JTree.class);
		var taskNode = com.microproject.node.NodeFactory.getInstance().createNode(task);
		var empty = new SelectionNodeEvent(chart, SelectionNodeEvent.SELECTION_CHANGED, List.of(), null, null);
		var selected = new SelectionNodeEvent(chart, SelectionNodeEvent.SELECTION_CHANGED,
				List.of(taskNode), taskNode, null);
		chart.selectionChanged(empty);
		var path = java.util.stream.IntStream.range(0, tree.getRowCount()).mapToObj(tree::getPathForRow)
				.filter(p -> p.getLastPathComponent() instanceof com.microproject.ui.view.model.cache.GraphicNode n
						&& n.getNode().getImpl() == worker).findFirst().orElseThrow();
		var bounds = tree.getPathBounds(path);
		var before = paintedName(tree, worker.getName());
		assertTrue(tree.getVisibleRect().contains(before), "fixture must have room for the name");
		for (var state : List.of(selected, empty, selected)) {
			chart.selectionChanged(state);
			var label = (javax.swing.JLabel) tree.getCellRenderer().getTreeCellRendererComponent(tree,
					path.getLastPathComponent(), tree.isPathSelected(path), tree.isExpanded(path), true,
					tree.getRowForPath(path), false);
			assertEquals(state == selected, label.getIcon() == com.microproject.ui.view.IconManager.getIcon("greenCircle"),
					"the marker follows the selected task");
			assertEquals(before, paintedName(tree, worker.getName()), "the painted name must not shift");
			assertEquals(bounds, tree.getPathBounds(path), "the row width must not depend on its marker");
		}
	}

	private static java.awt.Rectangle paintedName(JTree tree, String name) {
		var texts = ScreenPicture.of(tree, 1).texts();
		var painted = texts.stream().filter(text -> text.text().equals(name)).findFirst()
				.orElseThrow(() -> new AssertionError("Missing complete name; painted " + texts.stream()
						.map(ScreenPicture.Text::text).toList()));
		assertEquals(painted.ink(), painted.visible(), "all the glyphs must fit the cached row");
		return painted.ink();
	}

	@Test
	void chartNamedFilterDismissalAndClearOnlyAffectTheFocusedDocumentPane() throws Exception {
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		var project = filterProject("A");
		showProject(project);
		var robot = new GuiRobot();
		robot.setAutoDelay(45);
		var frame = onEdt(manager::getCurrentFrame);
		var topFilter = onEdt(() -> frame.topTransformConfiguration().getTransform());
		String original = onEdt(topFilter::getUserFilterId);
		var originalColumnFilter = onEdt(topFilter::getColumnFilter);
		try {
			selectRibbonTab(robot, "ViewRibbonTask");
			chooseRibbonFilter(robot, "Filter.IncompleteTasks");
			assertEquals("Filter.IncompleteTasks", onEdt(topFilter::getUserFilterId));
			selectRibbonTab(robot, "ReportRibbonTask");
			clickCommand(robot, "RibbonHistogram");
			var chart = onEdt(frame::getHistogramView);
			GuiAcceptanceSupport.await(() -> onEdt(chart::isShowing), "chart A was not displayed");
			var chooser = onEdt(() -> showing(chart, com.microproject.ui.toolbar.TransformComboBox.class));
			GuiAcceptanceSupport.await(() -> onEdt(() -> resourceRows(chart).containsAll(List.of("A work", "A material"))),
				"chart A must display both seed resources");
			assertEquals(List.of("A incomplete"), onEdt(() -> topTaskNames(frame)));
			boolean dirty = onEdt(project::isDirty);
			pickLegend(robot, chooser, "Filter.ResourcesWork");
			GuiAcceptanceSupport.await(() -> onEdt(() -> resourceRows(chart).equals(List.of("A work"))),
				"named Work filter must hide the material row");

			// Observe all three independent signals: popup visibility, selected value, actual on-screen rows.
			click(robot, screenBounds(chooser));
			GuiAcceptanceSupport.await(() -> onEdt(chooser::isPopupVisible), "legend filter list did not open for Esc");
			key(robot, java.awt.event.KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> onEdt(() -> !chooser.isPopupVisible()), "Esc did not dismiss choices");
			assertEquals("Filter.ResourcesWork", onEdt(() -> legendFilter(chooser)));
			assertEquals(List.of("A work"), onEdt(() -> resourceRows(chart)));
			click(robot, screenBounds(chooser));
			GuiAcceptanceSupport.await(() -> onEdt(chooser::isPopupVisible), "legend filter list did not open for outside click");
			var tree = onEdt(() -> showing(chart, javax.swing.JTree.class));
			click(robot, screenBounds(tree));
			GuiAcceptanceSupport.await(() -> onEdt(() -> !chooser.isPopupVisible()), "outside click did not dismiss choices");
			assertEquals("Filter.ResourcesWork", onEdt(() -> legendFilter(chooser)));
			assertEquals(List.of("A work"), onEdt(() -> resourceRows(chart)));

			selectRibbonTab(robot, "ViewRibbonTask");
			var ribbonFilters = onEdt(() -> java.util.Optional.ofNullable(manager.getMenuManager().getToolButtonsFromId("RibbonChooseFilter"))
				.orElseGet(List::of).stream()
				.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
				.filter(button -> button.getClientProperty("MicroProject.ribbon.dropDownValue") != null)
				.toList());
			pickLegend(robot, chooser, "Filter.ResourcesMaterial");
			GuiAcceptanceSupport.await(() -> onEdt(() -> resourceRows(chart).equals(List.of("A material"))), "material filter not applied");
			String expectedRibbonLabel = com.microproject.i18n.Messages.getString("Filter.ResourcesMaterial");
			GuiAcceptanceSupport.await(() -> onEdt(() -> ribbonFilters.stream().allMatch(button ->
				expectedRibbonLabel.equals(button.getAccessibleContext().getAccessibleDescription()))),
				"registered ribbon labels did not follow the visible chart rows");
			// When the band is collapsed, a chart click closes its transient popup. Open it only
			// after selecting Material; an overflow item saved before the click is not the visible control.
			var visibleFilter = RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonChooseFilter");
			assertEquals(expectedRibbonLabel, onEdt(() -> visibleFilter.getAccessibleContext().getAccessibleDescription()),
				"the physical ribbon dropdown must display the chart's Material filter");
			System.out.println("resource-filter-dropdown=" + visibleFilter.getClass().getName());
			chooseRibbonFilter(robot, "Filter.None", expectedRibbonLabel);
			GuiAcceptanceSupport.await(() -> onEdt(() -> resourceRows(chart).containsAll(List.of("A work", "A material"))
				&& "Filter.None".equals(legendFilter(chooser))), "ribbon No Filter must restore A rows and legend caption");
			assertEquals("Filter.IncompleteTasks", onEdt(topFilter::getUserFilterId));
			pickLegend(robot, chooser, "Filter.ResourcesWork");

			// Independent chart B must neither inherit A's filter nor lose its own when A clears.
			var peer = filterProject("B");
			var peerFrame = onEdt(() -> manager.addProjectFrame(peer));
			var peerChart = onEdt(() -> {
				peerFrame.activateView(com.microproject.ui.menu.MenuActionConstants.ACTION_HISTOGRAM);
				return peerFrame.getHistogramView();
			});
			GuiAcceptanceSupport.await(() -> onEdt(() -> peerChart.isShowing()
				&& resourceRows(peerChart).containsAll(List.of("B work", "B material"))), "chart B inherited A's view filter");
			var peerChooser = onEdt(() -> showing(peerChart, com.microproject.ui.toolbar.TransformComboBox.class));
			pickLegend(robot, peerChooser, "Filter.ResourcesMaterial");
			GuiAcceptanceSupport.await(() -> onEdt(() -> resourceRows(peerChart).equals(List.of("B material"))),
				"chart B must display the actual material row only");
			SwingUtilities.invokeAndWait(() -> manager.setCurrentFrame(frame));
			GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame() == frame && chart.isShowing()),
				"could not return to document A");
			assertEquals("Filter.IncompleteTasks", onEdt(topFilter::getUserFilterId), "A must retain its upper task filter");
			var columnFilter = new com.microproject.node.transform.filtering.ColumnValueFilter(
				com.microproject.configuration.FieldDictionary.getInstance().getFieldFromId("Field.name"));
			columnFilter.setAcceptedValues(List.of("A incomplete", "A completed"), false, false);

			// Find is a navigation action, not another view filter; keep its input and match separate.
			var sheet = onEdt(frame::getTopSpreadSheet);
			var query = onEdt(() -> {
				var context = sheet.createSearchContext();
				context.setForward(true);
				context.setField(com.microproject.configuration.FieldDictionary.getInstance().getFieldFromId("Field.name"));
				context.setSearchValue("A incomplete");
				assertTrue(sheet.findNext(context), "task search must locate its matching row");
				return context;
			});
			var matchedTask = onEdt(() -> sheet.getNodeAtViewRow(sheet.getSelectedRow()).getImpl());
			assertEquals("A incomplete", ((com.microproject.model.task.NormalTask) matchedTask).getName());

			SwingUtilities.invokeAndWait(() -> {
				topFilter.setColumnFilter(columnFilter);
			});
			tree = onEdt(() -> showing(chart, javax.swing.JTree.class));
			click(robot, screenBounds(tree));
			GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getNamedFilterChart() == chart), "chart A must own filtering");

			assertEquals(List.of("A work"), onEdt(() -> resourceRows(chart)));
			assertEquals("Filter.IncompleteTasks", onEdt(topFilter::getUserFilterId), "upper task filter lost before F3");
			key(robot, java.awt.event.KeyEvent.VK_F3);
			GuiAcceptanceSupport.await(() -> onEdt(() -> resourceRows(chart).containsAll(List.of("A work", "A material"))
				&& "Filter.None".equals(legendFilter(chooser))), "F3 must restore both A rows and the legend caption");
			assertEquals("Filter.IncompleteTasks", onEdt(topFilter::getUserFilterId), "upper task filter changed");
			assertEquals(List.of("A incomplete"), onEdt(() -> topTaskNames(frame)), "F3 exposed a completed task");
			assertTrue(onEdt(topFilter::getColumnFilter) == columnFilter, "F3 removed the independent column filter");
			assertEquals("A incomplete", onEdt(query::getSearchValue), "chart F3 changed the task Find query");
			assertTrue(onEdt(() -> sheet.getSelectedRow() >= 0
				&& sheet.getNodeAtViewRow(sheet.getSelectedRow()).getImpl() == matchedTask),
				"chart F3 disturbed the matching task selection");
			assertEquals(dirty, onEdt(project::isDirty));
			SwingUtilities.invokeAndWait(() -> manager.setCurrentFrame(peerFrame));
			GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame() == peerFrame && peerChart.isShowing()
				&& resourceRows(peerChart).equals(List.of("B material"))
				&& "Filter.ResourcesMaterial".equals(legendFilter(peerChooser))), "clearing A changed document B");
		} finally {
			SwingUtilities.invokeAndWait(() -> {
				topFilter.setColumnFilter(originalColumnFilter);
				topFilter.setUserFilterId(original);
			});
		}
	}


	@Test
	void ordinaryTaskFiltersAreOwnedByTheirDocumentAcrossWindowSwitches() throws Exception {
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		var a = filterProject("Filter A");
		showProject(a);
		var robot = new GuiRobot();
		robot.setAutoDelay(40);
		var aFrame = onEdt(manager::getCurrentFrame);
		var primary = window;
		var b = filterProject("Filter B");
		SwingUtilities.invokeAndWait(() -> {
			var screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
			primary.setBounds(screen.x + 12, screen.y + 12, Math.min(1220, screen.width - 40), Math.min(710, screen.height - 50));
			primary.toFront();
			primary.requestFocus();
		});
		GuiAcceptanceSupport.await(() -> onEdt(() -> primary.isActive() && aFrame.isShowing()), "initial document did not activate");
		robot.waitForIdle();
		try {
			selectRibbonTab(robot, "ViewRibbonTask");
			chooseRibbonFilter(robot, "Filter.IncompleteTasks");
			assertFilterRows(aFrame, "Filter A incomplete");
			var transformA = onEdt(() -> ((com.microproject.ui.view.model.cache.ViewNodeModelCache)
				aFrame.getTopSpreadSheet().getCache()).getViewTransformer());
			var sortA = new com.microproject.node.transform.sorting.TaskSortSpec(List.of(
				new com.microproject.node.transform.sorting.TaskSortSpec.Key("Sorter.Name", false)), true);
			SwingUtilities.invokeAndWait(() -> {
				transformA.setTaskSortSpec(sortA);
				a.setDirty(false);
			});
			var groupA = onEdt(transformA::getUserGrouperId);
			var selectedA = selectFilteredTask(robot, aFrame);
			boolean aDirty = onEdt(a::needsSaving);
			var bFrame = onEdt(() -> manager.addProjectFrame(b));
			var secondary = onEdt(() -> (MainRibbonFrame) SwingUtilities.getWindowAncestor(bFrame));
			// Distinct visible document windows: moving to a ribbon or a collapsed band must not focus its peer.
			var screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
			int width = Math.max(MainRibbonFrame.MINIMUM_SIZE.width, (screen.width - 24) / 2);
			SwingUtilities.invokeAndWait(() -> {
				// Two windows of the minimum width overlap on a small screen. The left one starts lower, so that
				// each title bar stays visible while the other window is in front.
				primary.setBounds(screen.x + 4, screen.y + 56, width, Math.min(720, screen.height - 72));
				secondary.setBounds(screen.x + screen.width - width - 4, screen.y + 8, width, Math.min(720, screen.height - 24));
			});
			window = secondary;
			selectRibbonTab(robot, "ViewRibbonTask");
			assertFilterRows(bFrame, "Filter B incomplete", "Filter B completed");
			chooseRibbonFilter(robot, "Filter.CompletedTasks");
			assertFilterRows(bFrame, "Filter B completed");
			var transformB = onEdt(() -> ((com.microproject.ui.view.model.cache.ViewNodeModelCache)
				bFrame.getTopSpreadSheet().getCache()).getViewTransformer());
			var sortB = onEdt(transformB::getTaskSortSpec);
			assertFalse(sortA.equals(sortB), "B inherited the sort of A");
			var groupB = onEdt(transformB::getUserGrouperId);
			SwingUtilities.invokeAndWait(() -> b.setDirty(false));
			var selectedB = selectFilteredTask(robot, bFrame);
			boolean bDirty = onEdt(b::needsSaving);
			for (int cycle = 0; cycle < 2; cycle++) {
				activateFilterWindow(robot, primary, aFrame);
				assertFilterRows(aFrame, "Filter A incomplete");
				assertFilterLabel(robot, "Filter.IncompleteTasks");
				assertEquals(selectedA, onEdt(() -> aFrame.getTopSpreadSheet().getSelectedNodes()));
				assertEquals(sortA, onEdt(transformA::getTaskSortSpec));
				assertEquals(groupA, onEdt(transformA::getUserGrouperId));
				assertEquals(aDirty, onEdt(a::needsSaving));
				activateFilterWindow(robot, secondary, bFrame);
				assertFilterRows(bFrame, "Filter B completed");
				assertFilterLabel(robot, "Filter.CompletedTasks");
				assertEquals(selectedB, onEdt(() -> bFrame.getTopSpreadSheet().getSelectedNodes()));
				assertEquals(sortB, onEdt(transformB::getTaskSortSpec));
				assertEquals(groupB, onEdt(transformB::getUserGrouperId));
				assertEquals(bDirty, onEdt(b::needsSaving));
			}
			activateFilterWindow(robot, primary, aFrame);
			chooseRibbonFilter(robot, "Filter.None");
			assertFilterRows(aFrame, "Filter A incomplete", "Filter A completed");
			activateFilterWindow(robot, secondary, bFrame);
			assertFilterRows(bFrame, "Filter B completed");
			assertFilterLabel(robot, "Filter.CompletedTasks");
			assertEquals(aDirty, onEdt(a::needsSaving));
			assertEquals(bDirty, onEdt(b::needsSaving));
		} finally {
			window = primary;
		}
	}

	private List<com.microproject.node.Node> selectFilteredTask(Robot robot, DocumentFrame frame) throws Exception {
		var sheet = onEdt(frame::getTopSpreadSheet);
		var task = onEdt(() -> {
			for (int row = 0; row < sheet.getRowCount(); row++) {
				var node = sheet.getNodeAtViewRow(row);
				if (node != null && node.getImpl() instanceof com.microproject.model.task.NormalTask t && !t.isSummary()) return t;
			}
			throw new AssertionError("no visible task to select");
		});
		click(robot, taskCell(frame, task));
		var selected = onEdt(() -> List.copyOf(sheet.getSelectedNodes()));
		assertEquals(List.of(task), selected.stream().map(com.microproject.node.Node::getImpl).toList());
		return selected;
	}

	private void activateFilterWindow(Robot robot, MainRibbonFrame host, DocumentFrame frame) throws Exception {
		var point = onEdt(() -> GuiAcceptanceSupport.captionActivationPoint(host));
		click(robot, new java.awt.Rectangle(point.x, point.y, 1, 1));
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame() == frame && host.isActive()),
			"physical window activation did not select " + frame.getProject().getName());
		window = host;
		selectRibbonTab(robot, "ViewRibbonTask");
	}

	private void assertFilterRows(DocumentFrame owner, String... expected) throws Exception {
		assertEquals(List.of(expected), onEdt(() -> topTaskNames(owner)),
			"wrong task rows for " + owner.getProject().getName());
	}

	private void assertFilterLabel(Robot robot, String id) throws Exception {
		var button = RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonChooseFilter");
		assertEquals(com.microproject.i18n.Messages.getString(id), onEdt(() -> button.getAccessibleContext().getAccessibleDescription()));
	}

	private void chooseRibbonFilter(Robot robot, String id) throws Exception {
		chooseRibbonFilter(robot, id, null);
	}

	private void chooseRibbonFilter(Robot robot, String id, String selectedLabel) throws Exception {
		var button = RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonChooseFilter");
		var popup = button instanceof javax.swing.JMenu menu ? menu.getPopupMenu() :
			(javax.swing.JPopupMenu)button.getClientProperty("MicroProject.ribbon.controlMenu");
		var arrow = (AbstractButton) button.getClientProperty("MicroProject.ribbon.controlMenuButton");
		click(robot, screenBounds(arrow == null ? button : arrow));
		GuiAcceptanceSupport.await(() -> onEdt(popup::isShowing), "ribbon named filter menu did not open");
		if (selectedLabel != null) {
			var selected = GuiAcceptanceSupport.findShowingButtonByText(popup, selectedLabel);
			assertTrue(onEdt(selected::isSelected), "ribbon dropdown must check the current resource condition");
		}
		var none = GuiAcceptanceSupport.findShowingButtonByText(popup, com.microproject.i18n.Messages.getString(id));
		click(robot, screenBounds(none));
	}

	private void selectRibbonTab(Robot robot, String tab) throws Exception {
		var button = GuiAcceptanceSupport.findShowingButtonByText(window,
			ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString(tab + ".title"));
		if (!onEdt(button::isSelected)) click(robot, screenBounds(button));
		GuiAcceptanceSupport.await(() -> onEdt(button::isSelected), tab + " did not become active");
	}

	private static Project filterProject(String name) {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool(name, undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setName(name);
		for (int i = 0; i < 2; i++) {
			var resource = (com.microproject.model.resource.ResourceImpl) pool.createScriptedResource();
			resource.setName(name + (i == 0 ? " work" : " material"));
			if (i == 1) resource.setResourceType(com.microproject.model.resource.ResourceType.MATERIAL);
		}
		var task = project.createScriptedTask();
		task.setName(name + " incomplete");
		task.setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		var completed = project.createScriptedTask();
		completed.setName(name + " completed");
		completed.setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		completed.setPercentComplete(1d);
		project.recalculate();
		return project;
	}

	private static List<String> topTaskNames(DocumentFrame frame) {
		var sheet = frame.getTopSpreadSheet();
		var names = new java.util.ArrayList<String>();
		for (int row = 0; row < sheet.getRowCount(); row++) {
			var node = sheet.getNodeAtViewRow(row);
			if (node != null && node.getImpl() instanceof com.microproject.model.task.NormalTask task && !task.isSummary())
				names.add(task.getName());
		}
		return names;
	}

	private static String legendFilter(com.microproject.ui.toolbar.TransformComboBox chooser) {
		return ((com.microproject.node.transform.CommonTransformFactory)chooser.getSelectedItem()).getId();
	}

	private static List<String> resourceRows(com.microproject.ui.view.views.ChartView chart) {
		var tree = showing(chart, javax.swing.JTree.class);
		var names = new java.util.ArrayList<String>();
		if (tree != null) for (int row = 0; row < tree.getRowCount(); row++) {
			var path = tree.getPathForRow(row);
			if (path != null && path.getLastPathComponent() instanceof com.microproject.ui.view.model.cache.GraphicNode node
				&& node.getNode().getImpl() instanceof com.microproject.model.resource.Resource resource)
				names.add(resource.getName());
		}
		return names;
	}

	private static void key(Robot robot, int keyCode) {
		robot.keyPress(keyCode); robot.keyRelease(keyCode); robot.waitForIdle();
	}

	private static void pickLegend(Robot robot, com.microproject.ui.toolbar.TransformComboBox chooser, String id) throws Exception {
		click(robot, screenBounds(chooser));
		GuiAcceptanceSupport.await(() -> onEdt(chooser::isPopupVisible), "resource choices did not open");
		var box = onEdt(() -> {
			var list = ((javax.swing.plaf.basic.ComboPopup)chooser.getUI().getAccessibleChild(chooser, 0)).getList();
			for (int i = 0; i < list.getModel().getSize(); i++)
				if (list.getModel().getElementAt(i) instanceof com.microproject.node.transform.CommonTransformFactory opt && id.equals(opt.getId())) {
					return GuiAcceptanceSupport.visibleListCellOnScreen(list, i);
				}
			throw new AssertionError("missing filter: " + id);
		});
		click(robot, box);
		GuiAcceptanceSupport.await(() -> onEdt(() -> !chooser.isPopupVisible() && id.equals(legendFilter(chooser))), "legend choice was not committed");
	}

	@Test
	void reportLowerGanttSearchAndAssignmentFollowTheSelectedDocument() throws Exception {
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		var a = filterProject("Search A");
		var aFirst = a.createScriptedTask();
		aFirst.setName("audit alpha");
		var aSecond = a.createScriptedTask();
		aSecond.setName("audit beta");
		var nextMatch = a.createScriptedTask();
		nextMatch.setName("audit beta copy");
		a.recalculate();
		showProject(a);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		var frame = onEdt(manager::getCurrentFrame);
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getTopSpreadSheet() != null), "ordinary Gantt did not initialize");
		click(robot, taskCell(frame, aFirst));
		shortcut(robot, java.awt.event.KeyEvent.VK_F);
		JDialog find = awaitDialog(com.microproject.ui.dialog.FindDialog.class);
		click(robot, screenBounds(namedShown(find, "findDialogClose")));
		selectRibbonTab(robot, "ReportRibbonTask");
		clickCommand(robot, "RibbonReport");
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveSpreadSheet() == null
				&& !manager.getAction(com.microproject.ui.menu.MenuActionConstants.ACTION_FIND).isEnabled()
				&& !manager.getAction(com.microproject.ui.menu.MenuActionConstants.ACTION_GOTO).isEnabled()
				&& !manager.getAction("ReplaceAction").isEnabled()), "Report alone must not offer sheet search actions");
		selectRibbonTab(robot, "ViewRibbonTask");
		click(robot, screenBounds(RibbonGuiSupport.openAndFindLowerView(robot, window, "RibbonReportDetailGantt")));
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveBottomView() == frame.getGanttView()
				&& frame.getTopSpreadSheet() == null && frame.getGanttView().isShowing()), "lower Gantt did not open");
		click(robot, taskCell(frame, aFirst));
		shortcut(robot, java.awt.event.KeyEvent.VK_F);
		find = awaitDialog(com.microproject.ui.dialog.FindDialog.class);
		enterFindQuery(find, "audit beta", "Field.name");
		click(robot, screenBounds(namedShown(find, "findDialogFindNext")));
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveSpreadSheet().getSelectedNodes().contains(a.getTaskModel().search(aSecond))),
				"Find must select the rendered lower row from this document");
		// Find Next by keyboard must advance the same live search to the
		// second matching task, rather than just invoking a mock command.
		var firstFind = find;
		var queryField = onEdt(() -> com.microproject.ui.menu.testsupport.UiComponentWalker.flatten(firstFind).stream()
				.filter(c -> c instanceof javax.swing.JTextField && c.isShowing() && c.getName() == null)
				.map(javax.swing.JTextField.class::cast).findFirst().orElseThrow());
		click(robot, screenBounds(queryField));
		GuiAcceptanceSupport.await(() -> onEdt(queryField::isFocusOwner), "Find query must own focus");
		robot.keyPress(java.awt.event.KeyEvent.VK_SHIFT);
		try { key(robot, java.awt.event.KeyEvent.VK_F4); }
		finally { robot.keyRelease(java.awt.event.KeyEvent.VK_SHIFT); }
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveSpreadSheet().getSelectedNodes().contains(a.getTaskModel().search(nextMatch))
				&& !frame.getActiveSpreadSheet().getSelectedNodes().contains(a.getTaskModel().search(aSecond))
				&& manager.getCurrentFrame() == frame && firstFind.isShowing()),
				"Shift+F4 must select the next distinct matching task in the same document");
		click(robot, screenBounds(namedShown(find, "findDialogClose")));
		click(robot, taskCell(frame, aFirst));
		shortcut(robot, java.awt.event.KeyEvent.VK_G);
		find = awaitDialog(com.microproject.ui.dialog.FindDialog.class);
		enterFindQuery(find, String.valueOf(aSecond.getId()), null);
		click(robot, screenBounds(namedShown(find, "findDialogFindNext")));
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveSpreadSheet().getSelectedNodes().contains(a.getTaskModel().search(aSecond))),
				"Go To must select the lower task by ID");
		click(robot, screenBounds(namedShown(find, "findDialogClose")));

		var replaceAction = manager.getAction("ReplaceAction");
		assertTrue(onEdt(replaceAction::isEnabled), "Replace must be enabled for the writable lower Gantt");
		SwingUtilities.invokeAndWait(() -> replaceAction.actionPerformed(new java.awt.event.ActionEvent(window,
				java.awt.event.ActionEvent.ACTION_PERFORMED, "ReplaceAction")));
		JDialog replace = awaitDialog(com.microproject.ui.dialog.FindDialog.class);
		enterFindQuery(replace, "audit beta", "Field.name");
		var replacement = (javax.swing.JTextField) namedShown(replace, "findDialogReplaceWith");
		SwingUtilities.invokeAndWait(() -> replacement.setText("audit revised"));
		click(robot, screenBounds(namedShown(replace, "findDialogReplace")));
		GuiAcceptanceSupport.await(() -> onEdt(() -> "audit revised".equals(aSecond.getName())
				&& "audit alpha".equals(aFirst.getName()) && "audit beta copy".equals(nextMatch.getName())),
				"Replace must affect only the current match even when a later row also matches");
		click(robot, screenBounds(namedShown(replace, "findDialogClose")));
		click(robot, taskCell(frame, aSecond));
		shortcut(robot, java.awt.event.KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> onEdt(() -> "audit beta".equals(aSecond.getName())),
				"one Undo must restore the replacement");

		click(robot, taskCell(frame, aFirst));
		selectRibbonTab(robot, "ResourceRibbonTask");
		clickCommand(robot, "RibbonAssignResources");
		var assignment = awaitDialog(com.microproject.ui.dialog.assignment.AssignmentDialog.class);
		assertAssignmentLabel(assignment, frame, String.valueOf(aFirst.getId()));
		click(robot, taskCell(frame, aSecond));
		assertAssignmentLabel(assignment, frame, String.valueOf(aSecond.getId()));

		// A view transition can invalidate the selected task without a row selection event.
		var aWorker = a.getResourcePool().createScriptedResource();
		aWorker.setName("audit only A worker");
		selectRibbonTab(robot, "ViewRibbonTask");
		clickCommand(robot, "RibbonDetails");
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveSpreadSheet() == null
				&& assignment.isShowing()), "Details must close the task sheet without closing the modeless dialog");
		assertAssignmentLabel(assignment, frame, com.microproject.i18n.Messages.getString("AssignmentDialog.none"));
		assertFalse(onEdt(() -> namedShownUnchecked(assignment, "assignResources").isEnabled()),
				"Assign must be disabled without a currently selected task sheet");
		SwingUtilities.invokeAndWait(() -> assignment.assign(aWorker, 1.0));
		assertTrue(onEdt(() -> aSecond.findAssignment(aWorker) == null && aFirst.findAssignment(aWorker) == null),
				"queued Assign must not mutate a task from the closed sheet");
		clickCommand(robot, "RibbonDetails");
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveSpreadSheet() != null
				&& frame.getGanttView().isShowing()), "Details must restore the lower Gantt");
		click(robot, taskCell(frame, aFirst));
		assertAssignmentLabel(assignment, frame, String.valueOf(aFirst.getId()));

		var b = filterProject("Search B");
		var bWorker = b.getResourcePool().createScriptedResource();
		bWorker.setName("audit unique B worker");
		var bTask = b.createScriptedTask();
		bTask.setName("audit B only");
		var peer = onEdt(() -> manager.addProjectFrame(b));
		GuiAcceptanceSupport.await(() -> onEdt(() -> peer.getTopSpreadSheet() != null
				&& assignment.getDocumentFrame() == peer), "Assign Resources did not transfer to B");
		var staleSheet = onEdt(() -> frame.getGanttView().getSpreadSheet());
		SwingUtilities.invokeAndWait(() -> assignment.selectionChanged(
				new com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeEvent(staleSheet, 0,
						List.of(a.getTaskModel().search(aSecond)), a.getTaskModel().search(aSecond),
						com.microproject.ui.view.views.GanttView.spreadsheetCategory)));
		assertAssignmentLabel(assignment, peer, com.microproject.i18n.Messages.getString("AssignmentDialog.none"));
		click(robot, taskCell(peer, bTask));
		assertAssignmentLabel(assignment, peer, String.valueOf(bTask.getId()));
		SwingUtilities.invokeAndWait(() -> assignment.assign(bWorker, 1.0));
		GuiAcceptanceSupport.await(() -> onEdt(() -> bTask.findAssignment(bWorker) != null
				&& aSecond.findAssignment(bWorker) == null && aFirst.findAssignment(bWorker) == null),
				"assigning B resource must not touch either A task");
		assertEquals("audit beta", onEdt(aSecond::getName));
		assertEquals("audit B only", onEdt(bTask::getName));
	}

	private java.awt.Rectangle taskCell(DocumentFrame frame, com.microproject.model.task.Task task) throws Exception {
		return onEdt(() -> {
			var sheet = frame.getActiveSpreadSheet();
			int row = sheet.taskNodeToViewRow(frame.getProject().getTaskModel().search(task));
			assertTrue(row >= 0 && sheet.isShowing(), "target row must exist in the rendered active sheet");
			var bounds = sheet.getCellRect(row, 0, true);
			var origin = sheet.getLocationOnScreen();
			bounds.translate(origin.x, origin.y);
			return bounds;
		});
	}

	private static void shortcut(Robot robot, int key) {
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		press(robot, key);
		robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
	}

	private static <T extends JDialog> T awaitDialog(Class<T> type) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> java.util.Arrays.stream(Window.getWindows())
				.anyMatch(w -> type.isInstance(w) && w.isShowing())), "dialog did not open: " + type.getSimpleName());
		return onEdt(() -> java.util.Arrays.stream(Window.getWindows()).filter(Window::isShowing)
				.filter(type::isInstance).map(type::cast).findFirst().orElseThrow());
	}

	private static Component namedShown(Container root, String name) throws Exception {
		return onEdt(() -> namedShownUnchecked(root, name));
	}

	private static Component namedShownUnchecked(Container root, String name) {
		return com.microproject.ui.menu.testsupport.UiComponentWalker.flatten(root).stream()
				.filter(c -> c.isShowing() && name.equals(c.getName())).findFirst().orElseThrow();
	}

	private static void enterFindQuery(JDialog find, String query, String fieldId) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			if (fieldId != null) {
				var fields = showing(find, javax.swing.JComboBox.class);
				fields.setSelectedItem(com.microproject.configuration.Configuration.getFieldFromId(fieldId));
			}
			var search = com.microproject.ui.menu.testsupport.UiComponentWalker.flatten(find).stream()
					.filter(c -> c instanceof javax.swing.JTextField && c.isShowing() && c.getName() == null)
					.map(javax.swing.JTextField.class::cast).findFirst().orElseThrow();
			search.setText(query);
		});
	}

	private static void assertAssignmentLabel(com.microproject.ui.dialog.assignment.AssignmentDialog dialog,
			DocumentFrame owner, String labelValue) throws Exception {
		String expected = com.microproject.i18n.Messages.format("Format.labelValue",
				com.microproject.i18n.Messages.getString("Text.Tasks"), labelValue);
		GuiAcceptanceSupport.await(() -> onEdt(() -> dialog.getDocumentFrame() == owner
				&& com.microproject.ui.menu.testsupport.UiComponentWalker.flatten(dialog).stream()
						.anyMatch(c -> c instanceof javax.swing.JLabel label && c.isShowing() && expected.equals(label.getText()))),
				"Assign Resources must display " + expected + " in the owning document");
	}

	private void assertCompactLowerPickerCaption(Robot robot, String currentId) throws Exception {
		var picker = RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonDetailsViewPicker");
		assertTrue(onEdt(() -> {
			var compactGroup = SwingUtilities.getAncestorOfClass(javax.swing.JPopupMenu.class, picker);
			return compactGroup != null && compactGroup.isShowing();
		}), "840 px must exercise the real collapsed group instead of the wide control");
		assertLowerPickerCaption(robot, currentId);
	}

	private void assertLowerPickerCaption(Robot robot, String currentId) throws Exception {
		assertPickerCaption(RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonDetailsViewPicker"), currentId);
	}

	private void assertPickerCaption(AbstractButton picker, String currentId) throws Exception {
		String label = ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString(currentId + ".text");
		GuiAcceptanceSupport.await(() -> onEdt(() -> label.equals(picker.getAccessibleContext().getAccessibleDescription())
				&& (label.equals(picker.getText()) || label.startsWith(picker.getText().replace("…", "")))),
				"the displayed lower-view selection must name " + label
						+ " (actual text=" + onEdt(picker::getText)
						+ ", accessible description=" + onEdt(() -> picker.getAccessibleContext().getAccessibleDescription()) + ")");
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

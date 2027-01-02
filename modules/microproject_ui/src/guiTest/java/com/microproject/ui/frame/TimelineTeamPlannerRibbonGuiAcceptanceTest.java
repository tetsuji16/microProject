/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.text.DateFormat;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.ResourceBundle;
import java.util.TimeZone;

import javax.swing.AbstractButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.dialog.TimelineDialogBox;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.editor.DateEditor;
import com.microproject.ui.view.views.GanttView;
import com.microproject.ui.ribbon.RibbonController;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/** Timeline and Team Planner Format tabs: their toggles and option dialogs reach the view settings. */
class TimelineTeamPlannerRibbonGuiAcceptanceTest {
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
	void timelineAndTeamPlannerFormatTabsActOnTheirViews() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for timeline/team planner ribbon coverage.");
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		Project project = project();
		showProject(project);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.isShowing() && manager.getCurrentFrame() != null),
			"project window did not become visible");
		ResourceBundle menu = ResourceBundle.getBundle("com.microproject.ui.menu.menu");

		AbstractButton viewTab = GuiAcceptanceSupport.findShowingButtonByText(window, menu.getString("ViewRibbonTask.title"));
		click(robot, screenBounds(viewTab));
		GuiAcceptanceSupport.await(() -> onEdt(viewTab::isSelected), "View tab click did not select the View ribbon");
		clickCommand(robot, "RibbonTimeline");
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame().isTimelineVisible()), "Timeline pane did not open");
		assertEquals(null, onEdt(manager::getActiveTimelineDialog), "showing the pane must not steal editing context");
		click(robot, screenBounds(onEdt(() -> manager.getCurrentFrame().getTimelineView())));
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getActiveTimelineDialog() != null), "clicking Timeline must activate its editing context");
		com.microproject.ui.dialog.TimelineDialogBox timeline = onEdt(() -> manager.getActiveTimelineDialog());
		AbstractButton timelineTab = GuiAcceptanceSupport.findShowingButtonByText(window, menu.getString("TimelineFormat.contextualTitle"));
		click(robot, screenBounds(timelineTab));
		GuiAcceptanceSupport.await(() -> onEdt(timelineTab::isSelected), "Timeline Format tab click did not select the tab");

		boolean expanded = onEdt(() -> timeline.getSettings().isExpanded());
		clickCommand(robot, "RibbonTimelineExpand");
		GuiAcceptanceSupport.await(() -> onEdt(() -> timeline.getSettings().isExpanded() != expanded), "Expand Timeline did not toggle");
		boolean overlapped = onEdt(() -> timeline.getSettings().isShowOverlapped());
		clickCommand(robot, "RibbonTimelineOverlapped");
		GuiAcceptanceSupport.await(() -> onEdt(() -> timeline.getSettings().isShowOverlapped() != overlapped), "Overlapped Tasks did not toggle");
		boolean panZoom = onEdt(() -> timeline.getSettings().isShowPanZoom());
		clickCommand(robot, "RibbonTimelinePanZoom");
		GuiAcceptanceSupport.await(() -> onEdt(() -> timeline.getSettings().isShowPanZoom() != panZoom), "Pan and Zoom did not toggle");
		boolean labels = onEdt(() -> timeline.getSettings().isBarLabels());
		clickCommand(robot, "RibbonTimelineBarLabels");
		GuiAcceptanceSupport.await(() -> onEdt(() -> timeline.getSettings().isBarLabels() != labels), "Bar Labels did not toggle");
		clickCommand(robot, "RibbonTimelineTextLines");
		confirmDialog(robot, dialog -> ((javax.swing.JSpinner) find(dialog, javax.swing.JSpinner.class).get(0)).setValue(3));
		GuiAcceptanceSupport.await(() -> onEdt(() -> timeline.getSettings().getTextLines() == 3), "Text Lines did not set the line count");
		clickCommand(robot, "RibbonTimelineTextStyles");
		confirmDialog(robot, dialog -> ((javax.swing.JSpinner) find(dialog, javax.swing.JSpinner.class).get(0)).setValue(14));
		GuiAcceptanceSupport.await(() -> onEdt(() -> timeline.getSettings().getTextStyle(com.microproject.ui.dialog.TimelineViewSettings.TextItem.LABEL).size() == 14), "Text Styles did not set the label size");
		var timelineCanvas=onEdt(() -> find(manager.getCurrentFrame().getTimelineView(),JPanel.class).stream()
			.filter(canvas -> "timelineCanvas".equals(canvas.getName())).findFirst().orElseThrow());
		clickTimelinePoint(robot,timelineCanvas,new Point(10,30));
		assertEquals(0,(int)onEdt(timeline::selectedBar),"explicit first-axis selection is required");
		clickCommand(robot, "RibbonTimelineDateRange");
		confirmDialog(robot, dialog -> ((javax.swing.JCheckBox) find(dialog, javax.swing.JCheckBox.class).get(0)).setSelected(true));
		int bars = onEdt(() -> timeline.getSettings().getBarCount());
		clickCommand(robot, "RibbonTimelineInsertBar");
		GuiAcceptanceSupport.await(() -> onEdt(() -> timeline.getSettings().getBarCount() == bars + 1), "Insert Bar did not add a timeline bar");
		clickCommand(robot, "RibbonTimelineAddExisting");
		confirmDialog(robot, dialog -> { });
		// Add to Timeline is enabled from the Timeline selection, so it must act on the Timeline's
		// selected task, not on the (empty) table selection.
		com.microproject.model.task.Task target = project.getTasks().getFirst();
		boolean onTimeline = onEdt(target::isDisplayOnTimeline);
		onEdt(() -> { timeline.selectTasks(java.util.List.of(target)); return null; });
		onEdt(() -> { manager.getAction(com.microproject.ribbon.CommandId.TASK_ADD_TO_TIMELINE.actionId()).actionPerformed(
			new java.awt.event.ActionEvent(this, java.awt.event.ActionEvent.ACTION_PERFORMED, "AddToTimeline")); return null; });
		GuiAcceptanceSupport.await(() -> onEdt(() -> target.isDisplayOnTimeline() != onTimeline),
			"Add to Timeline did not act on the Timeline-selected task");
		org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of(target), onEdt(timeline::getSelectedTasks),
			"refreshing the Timeline after Add to Timeline must keep its selection");

		var history = project.getUndoController();
		var bystander = onEdt(() -> timeline.allTasks().stream()
			.filter(task -> task != target && task.getUniqueId() != target.getUniqueId()).findFirst().orElseThrow());
		var foreignTask = project().getTasks().getFirst();
		onEdt(() -> {
			bystander.setDisplayOnTimeline(false);
			timeline.getSettings().setCallout(bystander.getUniqueId(), false);
			assertFalse(foreignTask.isDisplayOnTimeline());
			var steps = history.getUndoNames(100);
			timeline.setCallouts(java.util.List.of(foreignTask), true);
			assertFalse(foreignTask.isDisplayOnTimeline(), "a foreign task must not be edited");
			assertFalse(timeline.getSettings().isCallout(foreignTask.getUniqueId()));
			assertEquals(steps, history.getUndoNames(100));
			return null;
		});
		for (boolean previouslyVisible : new boolean[] { true, false }) {
			var before = onEdt(() -> {
				target.setDisplayOnTimeline(previouslyVisible);
				timeline.getSettings().setCallout(target.getUniqueId(), false);
				timeline.settingsChanged();
				return timelineProperties(timeline);
			});
			onEdt(() -> {
				var steps = history.getUndoNames(100);
				project.setReadOnly(true);
				try {
					timeline.setCallouts(java.util.List.of(target), true);
					assertEquals(previouslyVisible, target.isDisplayOnTimeline());
					assertEquals(before, timelineProperties(timeline));
					assertEquals(steps, history.getUndoNames(100));
				} finally {
					project.setReadOnly(false);
				}
				return null;
			});
			clickCommand(robot, "RibbonTimelineCallout");
			GuiAcceptanceSupport.await(() -> onEdt(() -> target.isDisplayOnTimeline()
				&& timeline.getSettings().isCallout(target.getUniqueId())), "selected task was not shown as a callout");
			onEdt(() -> {
				var step = history.getUndoNames(100);
				var applied = timelineProperties(timeline);
				timeline.setCallouts(java.util.List.of(target, target), true);
				assertEquals(step, history.getUndoNames(100), "a repeated identical setting must not create a history entry");
				assertEquals(applied, timelineProperties(timeline), "a no-op must not alter serialized state");
				assertEquals(java.util.List.of(target), timeline.getSelectedTasks());
				assertFalse(bystander.isDisplayOnTimeline(), "the unselected task must remain hidden");
				assertFalse(timeline.getSettings().isCallout(bystander.getUniqueId()));
				return null;
			});
			onEdt(() -> { history.undo(); return null; });
			assertEquals(previouslyVisible, onEdt(target::isDisplayOnTimeline));
			assertEquals(before, onEdt(() -> timelineProperties(timeline)),
				"Undo must restore all serialized Timeline properties, not only task visibility");
			onEdt(() -> { history.redo(); return null; });
			assertTrue(onEdt(() -> target.isDisplayOnTimeline() && timeline.getSettings().isCallout(target.getUniqueId())));
			onEdt(() -> { history.undo(); return null; });
		}

		click(robot, screenBounds(viewTab));
		// The View > Team Planner entry is a gallery; its command route is the Team Planner action.
		onEdt(() -> { manager.getAction(com.microproject.ui.menu.MenuActionConstants.ACTION_TEAM_PLANNER).actionPerformed(new java.awt.event.ActionEvent(this, java.awt.event.ActionEvent.ACTION_PERFORMED, "TeamPlanner")); return null; });
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getActiveTeamPlannerDialog() != null), "Team Planner did not open");
		com.microproject.ui.dialog.TeamPlannerDialogBox planner = onEdt(() -> manager.getActiveTeamPlannerDialog());
		AbstractButton plannerTab = GuiAcceptanceSupport.findShowingButtonByText(window, menu.getString("TeamPlannerFormat.contextualTitle"));
		click(robot, screenBounds(plannerTab));
		GuiAcceptanceSupport.await(() -> onEdt(plannerTab::isSelected), "Team Planner Format tab click did not select the tab");

		// Microsoft documents individual bar formatting; the selection requirement is a
		// document-derived rule from https://support.microsoft.com/en-us/project/view-your-team-s-work-with-team-planner.
		String fillAction = com.microproject.ui.menu.MenuActionConstants.ACTION_TEAM_PLANNER_SELECTED_FILL;
		String borderAction = com.microproject.ui.menu.MenuActionConstants.ACTION_TEAM_PLANNER_SELECTED_BORDER;
		GuiAcceptanceSupport.await(() -> onEdt(() -> !manager.getAction(fillAction).isEnabled()
			&& !manager.getAction(borderAction).isEnabled()), "selected-bar commands must be disabled without a selection");
		Component canvas = onEdt(() -> find(window, javax.swing.JComponent.class).stream()
			.filter(component -> component.getClass().getSimpleName().equals("TeamPlannerCanvas"))
			.findFirst().orElseThrow());
		java.awt.Point slot = onEdt(() -> {
			javax.swing.JComponent component = (javax.swing.JComponent) canvas;
			java.awt.Rectangle visible = component.getVisibleRect();
			for (int y = visible.y; y < visible.y + visible.height; y += 3)
				for (int x = visible.x; x < visible.x + visible.width; x += 3) {
					String tip = component.getToolTipText(new java.awt.event.MouseEvent(component,
						java.awt.event.MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0, x, y, 0, false));
					if (tip != null && tip.contains("Usage task")) {
						java.awt.Point location = component.getLocationOnScreen();
						return new java.awt.Point(location.x + x, location.y + y);
					}
				}
			return null;
		});
		org.junit.jupiter.api.Assertions.assertNotNull(slot, "a visible Team Planner task bar is required");
		robot.mouseMove(slot.x, slot.y);
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.await(() -> onEdt(() -> !planner.getSelectedTasks().isEmpty()
			&& manager.getAction(fillAction).isEnabled() && manager.getAction(borderAction).isEnabled()),
			"physically selecting a task bar must enable both selected-bar commands");
		onEdt(() -> { planner.selectTasks(java.util.List.of()); return null; });
		GuiAcceptanceSupport.await(() -> onEdt(() -> !manager.getAction(fillAction).isEnabled()
			&& !manager.getAction(borderAction).isEnabled()), "clearing the selection must disable selected-bar commands");

		boolean grid = onEdt(() -> planner.getSettings().isGridlines());
		clickCommand(robot, "RibbonTeamPlannerGridlines");
		GuiAcceptanceSupport.await(() -> onEdt(() -> planner.getSettings().isGridlines() != grid), "Gridlines did not toggle");
		boolean expandRows = onEdt(() -> planner.getSettings().isExpandRows());
		clickCommand(robot, "RibbonTeamPlannerExpandRows");
		GuiAcceptanceSupport.await(() -> onEdt(() -> planner.getSettings().isExpandRows() != expandRows), "Expand Resource Rows did not toggle");
		javax.swing.JSplitPane schedule = onEdt(() -> find(window, javax.swing.JSplitPane.class).stream()
			.filter(pane -> "TeamPlannerScheduleSplit".equals(pane.getName())).findFirst().orElseThrow());
		int fullScheduleWidth = onEdt(schedule::getWidth);
		boolean unassigned = onEdt(() -> planner.getSettings().isShowUnassigned());
		clickCommand(robot, "RibbonTeamPlannerUnassigned");
		GuiAcceptanceSupport.await(() -> onEdt(() -> planner.getSettings().isShowUnassigned() != unassigned), "Unassigned Tasks did not toggle");
		GuiAcceptanceSupport.await(() -> onEdt(schedule::getWidth) < fullScheduleWidth,
			"showing a task list must make room in the schedule");
		boolean unscheduled = onEdt(() -> planner.getSettings().isShowUnscheduled());
		clickCommand(robot, "RibbonTeamPlannerUnscheduled");
		GuiAcceptanceSupport.await(() -> onEdt(() -> planner.getSettings().isShowUnscheduled() != unscheduled), "Unscheduled Tasks did not toggle");
		clickCommand(robot, "RibbonTeamPlannerUnassigned");
		GuiAcceptanceSupport.await(() -> onEdt(schedule::getWidth) < fullScheduleWidth,
			"the unscheduled list still needs space when the unassigned list is off");
		clickCommand(robot, "RibbonTeamPlannerUnscheduled");
		GuiAcceptanceSupport.await(() -> onEdt(schedule::getWidth) == fullScheduleWidth,
			"turning off both task lists must return the entire width to the schedule");
		boolean prevent = onEdt(() -> planner.getSettings().isPreventOverallocation());
		clickCommand(robot, "RibbonTeamPlannerPreventOverallocation");
		GuiAcceptanceSupport.await(() -> onEdt(() -> planner.getSettings().isPreventOverallocation() != prevent), "Prevent Overallocation did not toggle");
		clickCommand(robot, "RibbonTeamPlannerTextLines");
		confirmDialog(robot, dialog -> ((javax.swing.JSpinner) find(dialog, javax.swing.JSpinner.class).get(0)).setValue(2));
		GuiAcceptanceSupport.await(() -> onEdt(() -> planner.getSettings().getTextLines() == 2), "Text Lines did not set the line count");
		clickCommand(robot, "RibbonTeamPlannerTextStyles");
		confirmDialog(robot, dialog -> ((javax.swing.JSpinner) find(dialog, javax.swing.JSpinner.class).get(0)).setValue(15));
		GuiAcceptanceSupport.await(() -> onEdt(() -> planner.getSettings().getTextStyle().size() == 15), "Text Styles did not set the text size");

	}

	@Test
	void timelinePaneKeepsDocumentSelectionAndEditingOwnership() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "a real desktop is required");
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		showProject(project());
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.isShowing() && manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getTopSpreadSheet() != null), "Gantt task sheet did not open");
		var sheet = onEdt(() -> manager.getCurrentFrame().getTopSpreadSheet());
		onEdt(() -> { sheet.changeSelection(1, 1, false, false); return null; });
		var viewTitle = ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title");
		var viewTab = GuiAcceptanceSupport.findShowingButtonByText(window, viewTitle);
		click(robot, screenBounds(viewTab));
		clickCommand(robot, "RibbonTimeline");
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame().isTimelineVisible()), "Timeline must be visible");
		assertEquals(1, (int) onEdt(sheet::getSelectedRow));
		assertEquals(null, onEdt(manager::getActiveTimelineDialog), "showing the pane is not editing it");
		click(robot, screenBounds(onEdt(() -> manager.getCurrentFrame().getTimelineView())));
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getActiveTimelineDialog() != null), "timeline must own formatting after its click");
		verifyTimelineChooserEdits(robot, onEdt(manager::getActiveTimelineDialog));
		var target = onEdt(() -> { var cell = sheet.getCellRect(1, 1, true); var origin = sheet.getLocationOnScreen(); cell.translate(origin.x, origin.y); return cell; });
		click(robot, target);
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getActiveTimelineDialog() == null && manager.getCurrentFrame().isTimelineVisible()),
			"clicking the working sheet must return its editing context without hiding the timeline");
		// The pane and the checkbox belong to the document, not the shared ribbon.
		DocumentFrame first = onEdt(manager::getCurrentFrame);
		DocumentFrame.Workspace saved = onEdt(() -> (DocumentFrame.Workspace) first.createWorkspace(0));
		assertTrue(saved.isTimelineVisible());
		Project other = project();
		DocumentFrame second = onEdt(() -> manager.addProjectFrame(other));
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame() == second && second.getActiveTopView() != null),
			"second document did not activate");
		assertFalse(onEdt(second::isTimelineVisible));
		assertFalse(onEdt(this::timelineChecked));
		onEdt(() -> {
			// Simulate an old workspace saved when Timeline WAS the exclusive top view.
			saved.setTimelineVisible(false);
			saved.setTopViewName(com.microproject.ui.menu.MenuActionConstants.ACTION_TIMELINE);
			first.restoreWorkspace(saved, 0);
			return null;
		});
		assertTrue(onEdt(first::isTimelineVisible));
		assertFalse(onEdt(second::isTimelineVisible));
		assertFalse(onEdt(this::timelineChecked), "background restoration must not check the front document's ribbon");
		// The logical frame alone does not bring its native window forward (#4206 CI).
		// A real caption click must precede an on-screen click in the first document.
		var ownerWindow = onEdt(() -> SwingUtilities.getWindowAncestor(first));
		GuiAcceptanceSupport.activateAndAwaitRenderedWindow(ownerWindow, sheet, robot, false, "first document before Timeline Close");
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame() == first && timelineChecked()),
			"physically returning to the first document must restore its check");
		assertEquals(com.microproject.ui.menu.MenuActionConstants.ACTION_GANTT, onEdt(first::getTopViewId));
		assertEquals(null, onEdt(manager::getActiveTimelineDialog), "legacy restoration must not steal task editing");
		var close = onEdt(() -> find(first.getTimelineView(), javax.swing.JButton.class).stream()
			.filter(button -> "timelineClose".equals(button.getName()) && button.isShowing()).findFirst().orElseThrow());
		var beforeView = onEdt(first::getActiveTopView);
		var beforeRow = onEdt(sheet::getSelectedRow);
		var dirty = onEdt(() -> first.getProject().isDirty());
		var undo = onEdt(() -> first.getProject().getUndoController().getUndoNames(100));
		var closeBounds = screenBounds(close);
		var closePoint = new Point(closeBounds.x + closeBounds.width / 2, closeBounds.y + closeBounds.height / 2);
		robot.mouseMove(closePoint.x, closePoint.y);
		robot.waitForIdle();
		var pointer = java.awt.MouseInfo.getPointerInfo();
		assertTrue(pointer != null && Math.abs(pointer.getLocation().x - closePoint.x) <= 1
			&& Math.abs(pointer.getLocation().y - closePoint.y) <= 1, "pointer must reach the owning Close button");
		assertTrue(onEdt(() -> {
			var active = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
			var origin = ownerWindow.getLocationOnScreen();
			var hit = SwingUtilities.getDeepestComponentAt(ownerWindow, closePoint.x - origin.x, closePoint.y - origin.y);
			return active == ownerWindow && (hit == close || hit != null && SwingUtilities.isDescendingFrom(hit, close));
		}), "the foreground document's actual Close control must own the click");
		click(robot, closeBounds);
		GuiAcceptanceSupport.await(() -> onEdt(() -> !first.isTimelineVisible()), "close must hide the owning pane");
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame() == first && !timelineChecked()),
			"close must clear its owning ribbon check");
		GuiAcceptanceSupport.await(() -> onEdt(sheet::isFocusOwner), "close must return the sheet keyboard");
		org.junit.jupiter.api.Assertions.assertSame(beforeView, onEdt(first::getActiveTopView));
		assertEquals(beforeRow, onEdt(sheet::getSelectedRow));
		assertEquals(dirty, onEdt(() -> first.getProject().isDirty()));
		assertEquals(undo, onEdt(() -> first.getProject().getUndoController().getUndoNames(100)));
		assertFalse(onEdt(second::isTimelineVisible));
		click(robot, screenBounds(GuiAcceptanceSupport.findShowingButtonByText(window, viewTitle)));
		clickCommand(robot, "RibbonTimeline");
		GuiAcceptanceSupport.await(() -> onEdt(() -> first.isTimelineVisible() && timelineChecked()), "reopen after Close");
		var dialog = onEdt(() -> {
			var d = new TimelineDialogBox(window, first.getProject());
			d.setLocationRelativeTo(window); d.setVisible(true); return d;
		});
		try {
			click(robot, screenBounds(onEdt(() -> dialog.getRootPane().getDefaultButton())));
			GuiAcceptanceSupport.await(() -> onEdt(() -> !dialog.isDisplayable()), "standalone Close must dispose the dialog");
			assertTrue(onEdt(first::isTimelineVisible));
		} finally { onEdt(() -> { dialog.dispose(); return null; }); }

		onEdt(() -> { manager.setCurrentFrame(second); return null; });
		GuiAcceptanceSupport.await(() -> onEdt(() -> !timelineChecked()), "second document must still be unchecked");
	}

	@Test void physicalTimelineObjectsShareTheRibbonSelectionAndHistory() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "a real desktop is required");
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		var project = project();
		var tasks = project.getTasks();
		var bar = tasks.get(0);
		var milestone = tasks.get(1);
		var hidden = tasks.get(2);
		long start = Instant.parse("2027-01-04T08:00:00Z").toEpochMilli();
		long hour = 3_600_000L, finish = start + 96 * hour;
		bar.setManualDates(start + 8 * hour, start + 24 * hour);
		bar.setDisplayOnTimeline(true);
		milestone.setDuration(0);
		milestone.setManualDates(start + 40 * hour, start + 40 * hour);
		milestone.setDisplayOnTimeline(true);
		project.recalculate();
		showProject(project);
		var robot = new GuiRobot();
		robot.setAutoDelay(45);
		var sheet = onEdt(() -> manager.getCurrentFrame().getTopSpreadSheet());
		GuiAcceptanceSupport.activateAndAwaitRenderedWindow(window, sheet, robot, false, "Timeline task selection");
		var viewTab = GuiAcceptanceSupport.findShowingButtonByText(window,
			ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title"));
		click(robot, screenBounds(viewTab));
		clickCommand(robot, "RibbonTimeline");
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame().isTimelineVisible()), "Timeline not shown");
		var pane = onEdt(() -> manager.getCurrentFrame().getTimelineView());
		var timeline = onEdt(() -> manager.getCurrentFrame().getEmbeddedTimelineDialog());
		var canvas = onEdt(() -> find(pane, JPanel.class).stream()
			.filter(c -> "timelineCanvas".equals(c.getName())).findFirst().orElseThrow());
		var history = project.getUndoController();
		var datesBefore = onEdt(() -> tasks.stream().map(t -> java.util.List.of(t.getStart(), t.getEnd())).toList());
		onEdt(() -> {
			timeline.getSettings().setDateRange(start, finish);
			timeline.getSettings().setBarLabels(false);
			timeline.settingsChanged();
			project.markSaved();
			canvas.paintImmediately(0,0,canvas.getWidth(),canvas.getHeight());
			return null;
		});
		var steps = onEdt(() -> history.getUndoNames(100));
		// Independent expected geometry: the timeline starts 80 px from the left and the
		// first task lane is centred at y=82. Use a point strictly in the rendered shape.
		int width = onEdt(canvas::getWidth);
		var barPoint = new Point(80 + (width - 120) / 6,82);
		var milestonePoint = new Point(80 + (int)Math.round((width - 120) * (40D / 96D)),82);
		clickTimelinePoint(robot, canvas, barPoint);
		GuiAcceptanceSupport.await(() -> onEdt(() -> timeline.getSelectedTasks().equals(java.util.List.of(bar))),
			"physical bar must select its task (not the chooser or another row)");
		assertEquals(timeline,onEdt(manager::getActiveTimelineDialog));
		// Copy renders a differently sized picture: it must not replace on-screen hit geometry.
		onEdt(() -> { timeline.renderPicture(TimelineDialogBox.PictureSize.EMAIL); return null; });
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		try { clickTimelinePoint(robot, canvas, milestonePoint); }
		finally { robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL); }
		GuiAcceptanceSupport.await(() -> onEdt(() -> timeline.getSelectedTasks().containsAll(java.util.List.of(bar,milestone))
			&& timeline.getSelectedTasks().size()==2), "Ctrl-click on milestone must add its task");
		assertFalse(onEdt(project::needsSaving));
		assertEquals(steps,onEdt(() -> history.getUndoNames(100)));
		var tab = GuiAcceptanceSupport.findShowingButtonByText(window,
			ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("TimelineFormat.contextualTitle"));
		if (!onEdt(tab::isSelected)) click(robot, screenBounds(tab));
		GuiAcceptanceSupport.await(() -> onEdt(tab::isSelected), "Timeline Format must follow visible item selection");
		var original = onEdt(() -> pixels(timeline.renderPicture(TimelineDialogBox.PictureSize.EMAIL)));
		// #4226: the shared Font controls must now format the selected Timeline objects,
		// not the two tasks' names in the sheet/Gantt or an unselected Timeline object.
		var priorBold = onEdt(() -> java.util.List.of(bar.isFontBold(),milestone.isFontBold(),hidden.isFontBold()));
		Integer priorFill = onEdt(bar::getFontBackground);
		clickCommand(robot,"RibbonBold");
		GuiAcceptanceSupport.await(() -> onEdt(() -> timeline.getSettings().taskStyle(bar).bold()
			&& timeline.getSettings().taskStyle(milestone).bold()), "Bold must format the selected Timeline items");
		assertEquals(priorBold,onEdt(() -> java.util.List.of(bar.isFontBold(),milestone.isFontBold(),hidden.isFontBold())));
		var fillCommand = RibbonGuiSupport.findVisibleOrExpand(robot,window,"RibbonFillColor");
		var popup = onEdt(() -> (javax.swing.JPopupMenu)fillCommand.getClientProperty("MicroProject.ribbon.controlMenu"));
		assertNotNull(popup);
		click(robot,screenBounds(fillCommand));
		GuiAcceptanceSupport.await(popup::isShowing,"Timeline fill gallery must open");
		var swatch = onEdt(() -> find(popup,javax.swing.JToggleButton.class).stream()
			.filter(button -> "#00B050".equals(button.getActionCommand())).findFirst().orElseThrow());
		click(robot,screenBounds(swatch));
		GuiAcceptanceSupport.await(() -> onEdt(() -> Integer.valueOf(0x00B050).equals(timeline.getSettings().taskStyle(bar).background())
			&& timeline.getSettings().taskStyle(bar).fillOverride()), "Timeline fill applies to the bar");
		assertEquals(priorFill,onEdt(bar::getFontBackground));
		assertEquals(priorBold,onEdt(() -> java.util.List.of(bar.isFontBold(),milestone.isFontBold(),hidden.isFontBold())));
		var fillImage=onEdt(() -> pixels(timeline.renderPicture(TimelineDialogBox.PictureSize.EMAIL)));
		assertTrue(java.util.Arrays.stream(fillImage).anyMatch(pixel -> (pixel & 0xFFFFFF)==0x00B050),
			"the actual picture must contain the selected bar color");
		onEdt(() -> { history.undo(); return null; });
		assertFalse(onEdt(() -> timeline.getSettings().taskStyle(bar).fillOverride()));
		onEdt(() -> { history.redo(); return null; });
		assertTrue(onEdt(() -> timeline.getSettings().taskStyle(bar).fillOverride()));
		assertEquals(priorFill,onEdt(bar::getFontBackground));
		onEdt(() -> { history.undo(); history.undo(); return null; });
		assertEquals(priorBold,onEdt(() -> java.util.List.of(bar.isFontBold(),milestone.isFontBold(),hidden.isFontBold())));
		assertEquals(priorFill,onEdt(bar::getFontBackground));
		clickCommand(robot, "RibbonTimelineCallout");
		GuiAcceptanceSupport.await(() -> onEdt(() -> timeline.getSettings().isCallout(bar.getUniqueId())
			&& timeline.getSettings().isCallout(milestone.getUniqueId())), "the command applies to both visible selections");
		assertFalse(onEdt(() -> timeline.getSettings().isCallout(hidden.getUniqueId())));
		var changed = onEdt(() -> pixels(timeline.renderPicture(TimelineDialogBox.PictureSize.EMAIL)));
		assertFalse(Arrays.equals(original,changed));
		// The callout text box begins above the baseline at y=100 (bar bottom + 10 - 2).
		// Force the actual viewport to include that location rather than clicking its clipped edge.
		int currentWidth = onEdt(canvas::getWidth);
		var callout = new Point(80 + (int)Math.round((currentWidth-120)*(8D/96D)) + 5,104);
		clickTimelinePoint(robot, canvas, callout);
		GuiAcceptanceSupport.await(() -> onEdt(() -> timeline.getSelectedTasks().equals(java.util.List.of(bar))), "clicking callout selects its own task");
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		try { clickTimelinePoint(robot, canvas, callout); }
		finally { robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL); }
		GuiAcceptanceSupport.await(() -> onEdt(() -> timeline.getSelectedTasks().isEmpty()), "Ctrl-click toggles selection off");
		assertFalse(onEdt(() -> manager.getAction(com.microproject.ui.menu.MenuActionConstants.ACTION_TIMELINE_DISPLAY_AS_CALLOUT).isEnabled()));
		onEdt(() -> { history.undo(); return null; });
		assertFalse(onEdt(() -> timeline.getSettings().isCallout(bar.getUniqueId())));
		assertFalse(onEdt(() -> timeline.getSettings().isCallout(milestone.getUniqueId())));
		onEdt(() -> { history.redo(); return null; });
		assertTrue(onEdt(() -> timeline.getSettings().isCallout(bar.getUniqueId()) && timeline.getSettings().isCallout(milestone.getUniqueId())));
		assertEquals(datesBefore,onEdt(() -> tasks.stream().map(t -> java.util.List.of(t.getStart(),t.getEnd())).toList()));
		assertFalse(onEdt(hidden::isDisplayOnTimeline));
		clickTimelinePoint(robot,canvas,callout);
		assertEquals(java.util.List.of(bar),onEdt(timeline::getSelectedTasks));
		clickTimelinePoint(robot,canvas,new Point(5,82));
		assertTrue(onEdt(() -> timeline.getSelectedTasks().isEmpty()));
	}

	@Test void physicalTimelineDateRangeBelongsToTheClickedSecondAxis() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "a real desktop is required");
		previousNewLook = Environment.isNewLook(); previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW); Environment.setNewLook(true);
		var p=project();var tasks=p.getTasks();var a=tasks.get(0);var b=tasks.get(1);
		long day=86_400_000L, start=Instant.parse("2027-01-04T00:00:00Z").toEpochMilli(), end=start+8*day;
		a.setManualDates(start+day,start+2*day);b.setManualDates(start+4*day,start+5*day);
		a.setDisplayOnTimeline(true);b.setDisplayOnTimeline(true);p.recalculate();
		showProject(p);var robot=new GuiRobot();robot.setAutoDelay(45);
		GuiAcceptanceSupport.activateAndAwaitRenderedWindow(window,onEdt(() -> manager.getCurrentFrame().getTopSpreadSheet()),robot,false,"two Timeline axes");
		var view=GuiAcceptanceSupport.findShowingButtonByText(window,ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title"));
		click(robot,screenBounds(view));clickCommand(robot,"RibbonTimeline");
		var timeline=onEdt(() -> manager.getCurrentFrame().getEmbeddedTimelineDialog());
		var canvas=onEdt(() -> find(manager.getCurrentFrame().getTimelineView(),JPanel.class).stream()
			.filter(c -> "timelineCanvas".equals(c.getName())).findFirst().orElseThrow());
		onEdt(() -> {
			timeline.getSettings().setDateRange(start,end);
			timeline.getSettings().setBarOf(b.getUniqueId(),timeline.getSettings().addBar());
			timeline.settingsChanged(); return null;
		});
		// First section height = 56 + (16 + 22) + 34; second header begins at y=138.
		clickTimelinePoint(robot,canvas,new Point(10,150));
		GuiAcceptanceSupport.await(() -> onEdt(() -> timeline.selectedBar()==1),"second visible axis must be selected");
		var tab=GuiAcceptanceSupport.findShowingButtonByText(window,ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("TimelineFormat.contextualTitle"));
		click(robot,screenBounds(tab));
		var before=onEdt(() -> pixels(timeline.renderPicture(TimelineDialogBox.PictureSize.EMAIL)));
		clickCommand(robot,"RibbonTimelineDateRange");
		confirmDialog(robot,dialog -> {
			var boxes=find(dialog,JCheckBox.class);
			boxes.getLast().setSelected(false); // distinct shared-axis toggle
			boxes.getFirst().setSelected(false); // fixed range
			var spinners=find(dialog,JSpinner.class);
			spinners.get(0).setValue(new Date(start+day));spinners.get(1).setValue(new Date(start+3*day));
		});
		GuiAcceptanceSupport.await(() -> onEdt(() -> timeline.getSettings().barRangeOverride(1)!=null),"selected second axis edits its own date range");
		assertArrayEquals(new long[]{start,end},onEdt(() -> timeline.axisRange(0)));
		assertArrayEquals(new long[]{start+day,start+3*day},onEdt(() -> timeline.axisRange(1)));
		assertTrue(onEdt(b::isDisplayOnTimeline)); // outside the new range, not deleted or hidden in source
		assertEquals(start+4*day,(long)onEdt(b::getStart));assertEquals(start+5*day,(long)onEdt(b::getEnd));
		assertFalse(Arrays.equals(before,onEdt(() -> pixels(timeline.renderPicture(TimelineDialogBox.PictureSize.EMAIL)))));
		onEdt(() -> { p.getUndoController().undo(); return null; });
		assertArrayEquals(new long[]{start,end},onEdt(() -> timeline.axisRange(1)));
		onEdt(() -> { p.getUndoController().redo(); return null; });
		assertArrayEquals(new long[]{start+day,start+3*day},onEdt(() -> timeline.axisRange(1)));
	}

	private static void clickTimelinePoint(Robot robot, JPanel canvas, Point point) throws Exception {
		var bounds=onEdt(() -> {
			Rectangle target=new Rectangle(point.x,point.y,1,1);
			canvas.scrollRectToVisible(target);
			canvas.paintImmediately(canvas.getVisibleRect());
			assertTrue(canvas.getVisibleRect().contains(point), "target must not be clipped by the pane");
			Point origin=canvas.getLocationOnScreen();
			target.translate(origin.x,origin.y);
			return target;
		});
		click(robot,bounds);
	}

	/** Run in the already open document: physical controls, repaint after history, and read-only replay. */
	private void verifyTimelineChooserEdits(Robot robot, TimelineDialogBox timeline) throws Exception {
		var pane = onEdt(() -> manager.getCurrentFrame().getTimelineView());
		var chooser = onEdt(() -> find(pane, JTable.class).stream().filter(JTable::isShowing).findFirst().orElseThrow());
		var chosen = onEdt(() -> timeline.allTasks().getFirst());
		var milestone = onEdt(() -> timeline.allTasks().stream().filter(t -> t != chosen).findFirst().orElseThrow());
		var project = onEdt(chosen::getOwningProject);
		var history = project.getUndoController();
		onEdt(() -> {
			milestone.setDuration(0);
			assertTrue(milestone.isMilestone());
			assertTrue(timeline.displayedTasks().isEmpty());
			return null;
		});
		var checkbox = onEdt(() -> {
			int row = chooser.convertRowIndexToView(timeline.allTasks().indexOf(chosen));
			var cell = chooser.getCellRect(row, 0, true);
			var origin = chooser.getLocationOnScreen(); cell.translate(origin.x, origin.y); return cell;
		});
		click(robot, checkbox);
		GuiAcceptanceSupport.await(() -> onEdt(chosen::isDisplayOnTimeline), "chooser checkbox did not show the task");
		var shown = onEdt(() -> pixels(timeline.renderPicture(TimelineDialogBox.PictureSize.EMAIL)));
		onEdt(() -> { history.undo(); return null; });
		assertFalse(onEdt(chosen::isDisplayOnTimeline));
		assertFalse(Arrays.equals(shown, onEdt(() -> pixels(timeline.renderPicture(TimelineDialogBox.PictureSize.EMAIL)))),
			"undo must remove the rendered task without a second click");
		onEdt(() -> { history.redo(); return null; });
		assertTrue(Arrays.equals(shown, onEdt(() -> pixels(timeline.renderPicture(TimelineDialogBox.PictureSize.EMAIL)))));
		onEdt(() -> { timeline.selectTasks(java.util.List.of(chosen)); return null; });
		var tab = GuiAcceptanceSupport.findShowingButtonByText(window,
			ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("TimelineFormat.contextualTitle"));
		if (!onEdt(tab::isSelected)) click(robot, screenBounds(tab));
		GuiAcceptanceSupport.await(() -> onEdt(tab::isSelected), "Timeline Format was not active");
		clickCommand(robot, "RibbonTimelineCallout");
		GuiAcceptanceSupport.await(() -> onEdt(() -> timeline.getSettings().isCallout(chosen.getUniqueId())), "callout not shown");
		onEdt(() -> { history.undo(); return null; });
		assertFalse(onEdt(() -> timeline.getSettings().isCallout(chosen.getUniqueId())));
		assertTrue(onEdt(chosen::isDisplayOnTimeline));
		var mark = GuiAcceptanceSupport.findShowingButtonByText(pane,
			com.microproject.ui.dialog.UsabilityStrings.text("timeline.selectMilestones"));
		var clear = GuiAcceptanceSupport.findShowingButtonByText(pane,
			com.microproject.ui.dialog.UsabilityStrings.text("common.clear"));
		click(robot, screenBounds(mark));
		GuiAcceptanceSupport.await(() -> onEdt(milestone::isDisplayOnTimeline), "bulk chooser did not show the milestone");
		assertTrue(onEdt(chosen::isDisplayOnTimeline));
		click(robot, screenBounds(clear));
		assertTrue(onEdt(() -> timeline.displayedTasks().isEmpty()));
		onEdt(() -> { history.undo(); return null; });
		assertTrue(onEdt(() -> chosen.isDisplayOnTimeline() && milestone.isDisplayOnTimeline()));
		var steps = onEdt(() -> history.getUndoNames(100));
		onEdt(() -> { project.setReadOnly(true); timeline.settingsChanged(); return null; });
		try {
			assertFalse(onEdt(clear::isEnabled));
			assertFalse(onEdt(mark::isEnabled));
			click(robot, screenBounds(clear));
			assertTrue(onEdt(() -> chosen.isDisplayOnTimeline() && milestone.isDisplayOnTimeline()));
			assertEquals(steps, onEdt(() -> history.getUndoNames(100)));
			onEdt(() -> {
				var snapshot = timelineProperties(timeline);
				assertFalse(timeline.canInsertBar());
				assertEquals(-1, timeline.insertBar());
				assertEquals(snapshot, timelineProperties(timeline));
				return null;
			});
		} finally {
			onEdt(() -> { project.setReadOnly(false); timeline.settingsChanged(); return null; });
		}
		onEdt(() -> {
			timeline.selectTasks(java.util.List.of());
			int emptyBar = timeline.insertBar();
			assertTrue(emptyBar > 0);
			assertEquals(0, timeline.getSettings().barOf(chosen.getUniqueId()));
			timeline.selectTasks(java.util.List.of(chosen, milestone));
			int populatedBar = timeline.insertBar();
			assertEquals(emptyBar + 1, populatedBar);
			assertEquals(populatedBar, timeline.getSettings().barOf(chosen.getUniqueId()));
			assertEquals(populatedBar, timeline.getSettings().barOf(milestone.getUniqueId()));
			timeline.selectTasks(java.util.List.of());
			while (timeline.getSettings().canAddBar()) assertTrue(timeline.insertBar() > 0);
			timeline.selectTasks(java.util.List.of(chosen));
			assertFalse(timeline.canInsertBar());
			var action = manager.getAction(com.microproject.ui.menu.MenuActionConstants.ACTION_TIMELINE_INSERT_BAR);
			assertFalse(action.isEnabled(), "the user must not be offered Insert Bar on a full timeline");
			var snapshot = timelineProperties(timeline);
			var historyBefore = history.getUndoNames(100);
			assertEquals(-1, timeline.insertBar(), "a stale command cannot repurpose the last bar");
			assertEquals(snapshot, timelineProperties(timeline));
			assertEquals(historyBefore, history.getUndoNames(100));
			return null;
		});
	}

	@Test
	void backgroundWorkspaceRestoreKeepsForegroundRibbonAndSelection() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "a real desktop is required");
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		showProject(project());
		DocumentFrame first = onEdt(manager::getCurrentFrame);
		var saved = onEdt(() -> first.createWorkspace(0));
		Project other = project();
		other.getResourcePool().setLocal(true);
		other.getResourcePool().createScriptedResource().setName("Foreground resource");
		DocumentFrame second = onEdt(() -> manager.addProjectFrame(other));
		onEdt(() -> { second.activateResourceView(); return null; });
		var sheet = onEdt(second::getTopSpreadSheet);
		var menu = ResourceBundle.getBundle("com.microproject.ui.menu.menu");
		var resourceFormat = menu.getString("ResourceSheetFormat.contextualTitle");
		var ganttFormat = menu.getString("GanttChartFormat.contextualTitle");
		var formatTab = GuiAcceptanceSupport.findShowingButtonByText(window, resourceFormat);
		Robot robot = new GuiRobot();
		click(robot, screenBounds(formatTab));
		var target = onEdt(() -> {
			var cell = sheet.getCellRect(0, 1, true);
			var origin = sheet.getLocationOnScreen();
			cell.translate(origin.x, origin.y);
			return cell;
		});
		click(robot, target);
		GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.isFocusOwner() && sheet.getSelectedRow() == 0),
			"the resource sheet must own visible keyboard focus");
		var node = onEdt(() -> sheet.getNodeAtViewRow(sheet.getSelectedRow()));
		assertTrue(node != null);
		boolean formatWasSelected = onEdt(formatTab::isSelected);
		onEdt(() -> { first.restoreWorkspace(saved, 0); return null; });
		robot.waitForIdle();
		org.junit.jupiter.api.Assertions.assertSame(second, onEdt(manager::getCurrentFrame));
		assertTrue(onEdt(formatTab::isShowing), "restoring background Gantt hid the current Resource Sheet Format");
		assertEquals(formatWasSelected, onEdt(formatTab::isSelected));
		assertTrue(onEdt(sheet::isFocusOwner));
		org.junit.jupiter.api.Assertions.assertSame(node, onEdt(() -> sheet.getNodeAtViewRow(sheet.getSelectedRow())));
		onEdt(() -> { manager.setCurrentFrame(first); return null; });
		assertTrue(onEdt(GuiAcceptanceSupport.findShowingButtonByText(window, ganttFormat)::isShowing));
		onEdt(() -> { manager.setCurrentFrame(second); return null; });
		assertTrue(onEdt(GuiAcceptanceSupport.findShowingButtonByText(window, resourceFormat)::isShowing));
	}

	/**
	 * While the Team Planner is shown, the View tab's Zoom In / Zoom Out and its Timescale gallery move the
	 * planner's own unit one step at a time, and none of them changes the Gantt chart's timescale.
	 */
	@Test
	void teamPlannerTimescaleCommandsChangeItsOwnScaleOnly() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for team planner timescale ribbon coverage.");
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		Project project = project();
		showProject(project);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.isShowing() && manager.getCurrentFrame() != null),
			"project window did not become visible");
		ResourceBundle menu = ResourceBundle.getBundle("com.microproject.ui.menu.menu");
		GanttView ganttView = onEdt(() -> manager.getCurrentFrame().getGanttView());
		GuiAcceptanceSupport.await(() -> onEdt(() -> ganttView.getGantt() != null
			&& ganttView.getGantt().getWidth() > 0), "the Gantt chart did not become visible with a usable width");
		// A deliberate Gantt scale cancels the pending automatic startup fit before the isolation checks begin.
		int ganttScale = onEdt(() -> {
			int scaleCount = ganttView.getScaleCount();
			assertTrue(scaleCount > 1, "the Gantt chart must expose more than one timescale");
			int targetScale = (ganttView.getScale() + 1) % scaleCount;
			ganttView.setScale(targetScale);
			return targetScale;
		});
		GuiAcceptanceSupport.await(() -> onEdt(() -> ganttView.getScale() == ganttScale),
			"the Gantt chart did not accept its explicit baseline scale");

		onEdt(() -> { manager.getAction(com.microproject.ui.menu.MenuActionConstants.ACTION_TEAM_PLANNER).actionPerformed(
			new java.awt.event.ActionEvent(this, java.awt.event.ActionEvent.ACTION_PERFORMED, "TeamPlanner")); return null; });
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getActiveTeamPlannerDialog() != null), "Team Planner did not open");
		com.microproject.ui.dialog.TeamPlannerDialogBox planner = onEdt(() -> manager.getActiveTeamPlannerDialog());

		AbstractButton viewTab = GuiAcceptanceSupport.findShowingButtonByText(window, menu.getString("ViewRibbonTask.title"));
		click(robot, screenBounds(viewTab));
		GuiAcceptanceSupport.await(() -> onEdt(viewTab::isSelected), "View tab click did not select the View ribbon");

		// Zoom In and Zoom Out walk the planner's units from its default week scale.
		com.microproject.ui.dialog.TeamPlannerViewSettings.Timescale start = onEdt(planner::getTimescale);
		clickCommand(robot, "RibbonZoomIn");
		GuiAcceptanceSupport.await(() -> onEdt(() -> planner.getTimescale() == start.finer()),
			"Zoom In did not move the planner one unit finer");
		clickCommand(robot, "RibbonZoomOut");
		GuiAcceptanceSupport.await(() -> onEdt(() -> planner.getTimescale() == start),
			"Zoom Out did not move the planner one unit coarser");
		clickCommand(robot, "RibbonZoomOut");
		GuiAcceptanceSupport.await(() -> onEdt(() -> planner.getTimescale() == start.coarser()),
			"Zoom Out did not move the planner to the next coarser unit");
		org.junit.jupiter.api.Assertions.assertEquals(ganttScale,
			onEdt(() -> manager.getCurrentFrame().getGanttView().getScale()),
			"zooming the Team Planner must not change the Gantt chart's timescale");

		// The Timescale gallery lists the planner's units through the ribbon's combo-box route.
		com.microproject.ui.dialog.TeamPlannerViewSettings.Timescale hours =
			com.microproject.ui.dialog.TeamPlannerViewSettings.Timescale.HOURS;
		String hourTiers = DocumentStatusBar.formatScaleHierarchy(
			java.util.Calendar.DAY_OF_WEEK, 1, java.util.Calendar.HOUR_OF_DAY, 1);
		AbstractButton gallery = RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonTimescaleGallery");
		click(robot, screenBounds(gallery));
		GuiAcceptanceSupport.await(() -> onEdt(() -> ribbonPopupItem(hourTiers) != null),
			"the Timescale gallery did not list the planner's units");
		click(robot, screenBounds(onEdt(() -> ribbonPopupItem(hourTiers))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> planner.getTimescale() == hours),
			"choosing Hours in the Timescale gallery did not change the planner's unit");
		GuiAcceptanceSupport.await(() -> onEdt(() -> !planner.canZoomIn()),
			"the finest planner unit must leave Zoom In unavailable");
		org.junit.jupiter.api.Assertions.assertFalse(onEdt(() ->
			manager.getAction(com.microproject.ui.menu.MenuActionConstants.ACTION_ZOOM_IN).isEnabled()),
			"Zoom In must follow the planner's finest unit, not the Gantt chart's scale");
		org.junit.jupiter.api.Assertions.assertEquals(ganttScale,
			onEdt(() -> manager.getCurrentFrame().getGanttView().getScale()),
			"choosing a planner unit must not change the Gantt chart's timescale");

		AbstractButton chooserMenu = RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonTimescaleGallery");
		click(robot, screenBounds(chooserMenu));
		String chooserLabel = menu.getString("RibbonTimescale.text");
		GuiAcceptanceSupport.await(() -> onEdt(() -> ribbonPopupItem(chooserLabel) != null),
			"the Timescale gallery did not expose its dialog command");
		click(robot, screenBounds(onEdt(() -> ribbonPopupItem(chooserLabel))));
		confirmDialog(robot, dialog -> {
			javax.swing.JComboBox<?> choices = find(dialog, javax.swing.JComboBox.class).getFirst();
			org.junit.jupiter.api.Assertions.assertEquals(hourTiers, choices.getSelectedItem());
			choices.setSelectedIndex(start.ordinal());
		});
		GuiAcceptanceSupport.await(() -> onEdt(() -> planner.getTimescale() == start),
			"accepting Timescale in the dialog did not update the active planner");
		org.junit.jupiter.api.Assertions.assertEquals(ganttScale,
			onEdt(() -> manager.getCurrentFrame().getGanttView().getScale()));

		DocumentFrame document = onEdt(manager::getCurrentFrame);
		int taskCount = onEdt(() -> project.getTasks().size());
		boolean canUndo = onEdt(() -> project.getUndoController().canUndo());
		AbstractButton close = GuiAcceptanceSupport.findShowingButtonByText(window,
			com.microproject.ui.dialog.UsabilityStrings.text("common.close"));
		click(robot, screenBounds(close));
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getActiveTeamPlannerDialog() == null),
			"closing the embedded Team Planner did not return to Gantt");
		org.junit.jupiter.api.Assertions.assertSame(document, onEdt(manager::getCurrentFrame));
		org.junit.jupiter.api.Assertions.assertEquals(taskCount, onEdt(() -> project.getTasks().size()));
		org.junit.jupiter.api.Assertions.assertEquals(canUndo, onEdt(() -> project.getUndoController().canUndo()));
		org.junit.jupiter.api.Assertions.assertEquals(ganttScale,
			onEdt(() -> manager.getCurrentFrame().getGanttView().getScale()),
			"returning to the Gantt chart must keep its timescale");
	}

	/** The visible item of the currently open ribbon popup with the given text, or null. */
	private static javax.swing.JMenuItem ribbonPopupItem(String text) {
		javax.swing.JPopupMenu popup = null;
		for (Object element : javax.swing.MenuSelectionManager.defaultManager().getSelectedPath())
			if (element instanceof javax.swing.JPopupMenu candidate) popup = candidate;
		return popup == null ? null : menuItem(find(popup, javax.swing.JMenuItem.class), text);
	}

	private static javax.swing.JMenuItem menuItem(java.util.List<javax.swing.JMenuItem> items, String text) {
		for (javax.swing.JMenuItem item : items)
			if (item.isShowing() && text.equals(item.getText())) return item;
		return null;
	}

	private static <T extends Component> java.util.List<T> find(Container container, Class<T> type) {
		java.util.List<T> result = new java.util.ArrayList<>();
		for (Component c : container.getComponents()) {
			if (type.isInstance(c)) result.add(type.cast(c));
			if (c instanceof Container child) result.addAll(find(child, type));
		}
		return result;
	}

	/** A dialog from a different document must not satisfy the test. */
	private JDialog showingOwnedModal() {
		for (Window candidate : Window.getWindows()) {
			if (!(candidate instanceof JDialog dialog) || !dialog.isShowing() || !dialog.isModal()) continue;
			for (Window owner = dialog.getOwner(); owner != null; owner = owner.getOwner())
				if (owner == window) return dialog;
		}
		return null;
	}

	/** Waits for the option dialog, lets the test change it, and confirms it with OK. */
	private void confirmDialog(Robot robot, java.util.function.Consumer<Container> edit) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> showingOwnedModal() != null), "the document's option dialog did not open");
		JDialog dialog = onEdt(this::showingOwnedModal);
		onEdt(() -> { edit.accept(dialog.getContentPane()); return null; });
		String okText = javax.swing.UIManager.getString("OptionPane.okButtonText");
		AbstractButton ok = onEdt(() -> {
			for (javax.swing.JButton b : find(dialog.getContentPane(), javax.swing.JButton.class))
				if (okText.equals(b.getText())) return b;
			return null;
		});
		assertNotNull(ok, "the open option dialog must contain OK");
		com.microproject.ui.testsupport.WindowAcceptanceAssertions.clickComponent(robot, ok);
		GuiAcceptanceSupport.await(() -> onEdt(() -> !dialog.isShowing()), "the option dialog did not close after clicking its OK: " + dialog.getTitle());
	}

	@Test
	void timelineChooserAndPictureUseTheSamePlanDatesInEveryZone() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Timeline rendering.");
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		Environment.setNewLook(true);
		Project project = project();
		var task = project.getTasks().getFirst();
		long day = Instant.parse("2030-03-13T00:00:00Z").toEpochMilli();
		long start = Instant.parse("2030-03-13T08:00:00Z").toEpochMilli();
		long finish = Instant.parse("2030-03-13T17:00:00Z").toEpochMilli();
		showProject(project);
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.isShowing() && manager.getCurrentFrame() != null),
			"task sheet window did not become visible");
		DocumentFrame document = onEdt(manager::getCurrentFrame);
		SpreadSheet sheet = onEdt(document::getActiveSpreadSheet);
		int row = onEdt(() -> sheet.taskNodeToViewRow(project.getTaskModel().search(task)));
		int startColumn = onEdt(() -> dateColumn(sheet, "Field.start"));
		Rectangle startCell = onEdt(() -> {
			Rectangle cell = sheet.getCellRect(row, startColumn, true);
			sheet.scrollRectToVisible(cell);
			Point screen = sheet.getLocationOnScreen();
			cell.translate(screen.x, screen.y);
			return cell;
		});
		Robot robot = new GuiRobot();
		robot.setAutoDelay(40);
		click(robot, startCell);
		onEdt(() -> {
			assertTrue(sheet.editCellAt(row, startColumn, null), "Start cell is not editable");
			((DateEditor.ExtDateField) sheet.getEditorComponent()).getTextField().setText("2030/03/13");
			assertTrue(sheet.getCellEditor().stopCellEditing(), "real task-table date editor rejected Start");
			return null;
		});
		assertEquals(start, onEdt(task::getStart), "task table Start must use the project clock");
		assertEquals(finish, onEdt(task::getEnd), "task table Finish must use the project clock");
		String inspectorDates = onEdt(() -> {
			assertRenderedTaskDate(sheet, row, startColumn, task, start);
			assertRenderedTaskDate(sheet, row, dateColumn(sheet, "Field.finish"), task, finish);
			document.fixTaskInInspector(task);
			var inspector = document.getTaskInspectorPanel();
			assertEquals(task, inspector.getTask());
			String contents = find(inspector, JTextComponent.class).stream().map(JTextComponent::getText)
				.collect(java.util.stream.Collectors.joining("\n"));
			document.showTaskInspector(false);
			task.setDisplayOnTimeline(true);
			return contents;
		});
		ResourceBundle menu = ResourceBundle.getBundle("com.microproject.ui.menu.menu");
		AbstractButton viewTab = GuiAcceptanceSupport.findShowingButtonByText(window, menu.getString("ViewRibbonTask.title"));
		click(robot, screenBounds(viewTab));
		GuiAcceptanceSupport.await(() -> onEdt(viewTab::isSelected), "View tab did not open");
		clickCommand(robot, "RibbonTimeline");
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame().isTimelineVisible()), "Timeline pane did not open");
		assertEquals(null, onEdt(manager::getActiveTimelineDialog), "showing the pane must not steal editing context");
		click(robot, screenBounds(onEdt(() -> manager.getCurrentFrame().getTimelineView())));
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getActiveTimelineDialog() != null), "clicking Timeline must activate its editing context");
		TimelineDialogBox timeline = onEdt(manager::getActiveTimelineDialog);
		AbstractButton timelineTab = GuiAcceptanceSupport.findShowingButtonByText(window, menu.getString("TimelineFormat.contextualTitle"));
		click(robot, screenBounds(timelineTab));
		GuiAcceptanceSupport.await(() -> onEdt(timelineTab::isSelected), "Timeline Format tab did not open");
		clickCommand(robot, "RibbonTimelineDateRange");
		confirmDialog(robot, dialog -> {
			assertTrue(find(dialog, JCheckBox.class).getFirst().isSelected(), "the default range must follow the tasks");
			find(dialog, JCheckBox.class).getFirst().doClick();
			var dates = find(dialog, JSpinner.class);
			((JSpinner.DateEditor) dates.get(0).getEditor()).getTextField().setText("2030-03-13");
			((JSpinner.DateEditor) dates.get(1).getEditor()).getTextField().setText("2030-05-02");
		});
		assertEquals(day, onEdt(() -> timeline.getSettings().getRangeStart()), "typing a start day must store its project midnight");
		assertEquals(Instant.parse("2030-05-02T00:00:00Z").toEpochMilli(),
			onEdt(() -> timeline.getSettings().getRangeEnd()), "typing a finish day must store its project midnight");

		onEdt(() -> {
			TimeZone previousZone = TimeZone.getDefault();
			try {
				var settings = timeline.getSettings();
				settings.setShowToday(false);
				settings.setCallout(task.getUniqueId(), true);
				JTable chooser = find(window, JTable.class).stream().filter(JTable::isShowing)
					.filter(table -> table.getModel().getClass().getSimpleName().equals("TaskChoiceModel"))
					.findFirst().orElseThrow();
				DateFormat reference = DateFormat.getDateInstance(DateFormat.SHORT);
				reference.setTimeZone(TimeZone.getTimeZone("UTC"));
				int target = chooser.convertRowIndexToView(timeline.allTasks().indexOf(task));
				assertEquals(reference.format(new Date(start)), chooser.getValueAt(target, 2), "start column");
				assertEquals(reference.format(new Date(finish)), chooser.getValueAt(target, 3), "finish column");
				JPanel canvas = find(window, JPanel.class).stream().filter(JPanel::isShowing)
					.filter(panel -> panel.getClass().getSimpleName().equals("TimelineCanvas")).findFirst().orElseThrow();

				// Isolate the axis endpoints, month ticks and callout dates in the real canvas and copy image.
				for (int mode = 0; mode < 3; mode++) {
					settings.setShowDates(false);
					settings.setShowTimescale(false);
					settings.setShowTaskDates(false);
					TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
					int[] hidden = pixels(timeline.renderPicture(TimelineDialogBox.PictureSize.FULL));
					settings.setShowDates(mode == 0);
					settings.setShowTimescale(mode == 1);
					settings.setShowTaskDates(mode == 2);
					int[] expectedPicture = pixels(timeline.renderPicture(TimelineDialogBox.PictureSize.FULL));
					int[] expectedCanvas = canvasPixels(canvas);
					assertFalse(Arrays.equals(hidden, expectedPicture), "date display must paint mode " + mode);
					TimeZone.setDefault(previousZone);
					assertArrayEquals(expectedPicture, pixels(timeline.renderPicture(TimelineDialogBox.PictureSize.FULL)),
						"picture date mode " + mode + ", " + previousZone.getID());
					assertArrayEquals(expectedCanvas, canvasPixels(canvas), "canvas date mode " + mode + ", " + previousZone.getID());
				}
			} finally {
				TimeZone.setDefault(previousZone);
			}
			return null;
		});
		DateFormat dateTime = com.microproject.util.DateTime.withPlainSpaces(DateFormat.getDateTimeInstance());
		dateTime.setTimeZone(TimeZone.getTimeZone("UTC"));
		String expectedDates = dateTime.format(new Date(start)) + " – " + dateTime.format(new Date(finish));
		assertTrue(inspectorDates.contains(expectedDates), "Inspector must display " + expectedDates);
		assertEquals(start, onEdt(task::getStart));
		assertEquals(finish, onEdt(task::getEnd));
		assertPersistedDates(project, task.getName(), start, finish);
	}

	private static int dateColumn(SpreadSheet sheet, String id) {
		for (int column = 0; column < sheet.getColumnCount(); column++) {
			if (sheet.getColumnModel().getColumn(column).getIdentifier() instanceof Field field && field.getId().equals(id))
				return column;
		}
		throw new AssertionError("Missing column " + id);
	}

	private static void assertRenderedTaskDate(SpreadSheet sheet, int row, int column, Object task, long date) {
		Field field = (Field) sheet.getColumnModel().getColumn(column).getIdentifier();
		Component renderer = sheet.prepareRenderer(sheet.getCellRenderer(row, column), row, column);
		assertEquals(field.getFormat(task).format(new Date(date)), ((JLabel) renderer).getText(), field.getId());
	}

	private static int[] canvasPixels(JPanel canvas) {
		BufferedImage image = new BufferedImage(canvas.getWidth(), canvas.getHeight(), BufferedImage.TYPE_INT_RGB);
		var graphics = image.createGraphics();
		try {
			canvas.printAll(graphics);
		} finally {
			graphics.dispose();
		}
		return pixels(image);
	}

	private static int[] pixels(BufferedImage image) {
		return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
	}

	private static void assertPersistedDates(Project project, String taskName, long start, long finish) throws Exception {
		ByteArrayOutputStream mpo = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, mpo), "MPO save rejected the displayed project");
		Project nativeReload = new MpoFileImporter().loadProject(new ByteArrayInputStream(mpo.toByteArray()));
		ByteArrayOutputStream xml = new ByteArrayOutputStream();
		new MSPDISerializer().saveProjectOrThrow(project, xml);
		Project xmlReload = new MspImporter().importProject(new ByteArrayInputStream(xml.toByteArray()), "xml",
			(progress, label) -> { });
		for (Project reloaded : java.util.List.of(nativeReload, xmlReload)) {
			var restored = reloaded.getTasks().stream().filter(t -> taskName.equals(t.getName())).findFirst().orElseThrow();
			assertEquals(start, restored.getStart(), "reloaded Start");
			assertEquals(finish, restored.getEnd(), "reloaded Finish");
		}
	}

	private static boolean containsCheckBox(Container container) {
		for (Component c : container.getComponents()) {
			if (c instanceof javax.swing.JCheckBox) return true;
			if (c instanceof Container child && containsCheckBox(child)) return true;
		}
		return false;
	}

	private void showProject(Project project) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject - timeline planner acceptance", null);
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

	private static java.util.Properties timelineProperties(com.microproject.ui.dialog.TimelineDialogBox timeline) {
		// Properties.store writes a wall-clock timestamp comment that does not belong to the view state.
		return com.microproject.ui.dialog.ViewSettingsState.Codec.read(timeline.getSettings().saveSettings());
	}

	private static Project project() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("timeline-planner", undo), undo);
		project.initialize(false, false);
		for (int index = 0; index < 3; index++) {
			NormalTask task = project.createScriptedTask();
			task.setName("Usage task " + index);
			project.connectTask(task);
			project.getTaskOutlines().addToAll(task, null);
		}
		return project;
	}

	private boolean timelineChecked() {
		return Boolean.TRUE.equals(manager.getMenuManager().getActionFromId(
			com.microproject.ui.menu.MenuActionConstants.ACTION_TIMELINE).getValue(javax.swing.Action.SELECTED_KEY));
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

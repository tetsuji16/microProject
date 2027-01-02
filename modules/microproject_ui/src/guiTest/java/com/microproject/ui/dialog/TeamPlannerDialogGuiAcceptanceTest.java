/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onScreen;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.awt.GraphicsEnvironment;
import java.awt.Container;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.awt.Window;
import java.awt.Component;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import javax.imageio.ImageIO;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.plaf.basic.BasicSplitPaneUI;
import javax.swing.SwingUtilities;
import javax.swing.JToolTip;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.i18n.Messages;
import com.microproject.options.CalendarOption;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.model.resource.TeamPlannerService;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiJourney.InputMechanism;
import com.microproject.undo.DataFactoryUndoController;

/** GUI acceptance coverage for shared-pool over-allocation visibility. */
class TeamPlannerDialogGuiAcceptanceTest {
	@AfterEach
	void closeDialogs() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (Window window : Window.getWindows())
				if (window instanceof TeamPlannerDialogBox || window instanceof ResourceLevelingDialogBox)
					window.dispose();
		});
	}

	/** Exercise the real embedded planner, cached side panes and shared-project bars on a visible window. */
	@Test
	void embeddedPlannerRefreshMasksSidePanesAndSharedProjectBars() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Fixture fixture = fixture();
		Project owner = fixture.owner;
		owner.recalculate();
		NormalTask unassigned = task(owner, "Unassigned confidential work");
		// Retain the explicit empty-assignment case; the default-only route is
		// covered by ordinaryUnassignedTaskMovesInAndOutOfTheLiveSideList.
		assertEquals(1, unassigned.getAssignments().size());
		Assignment placeholder = (Assignment) unassigned.getAssignments().iterator().next();
		assertTrue(placeholder.isDefault());
		unassigned.removeAssignment(placeholder);
		NormalTask unscheduled = task(owner, "Unscheduled confidential work");
		unscheduled.setManuallyScheduled(true);
		unscheduled.getCurrentSchedule().setStart(0L);
		unscheduled.getCurrentSchedule().setFinish(0L);
		var service = new TeamPlannerService();
		assertTrue(service.unassignedTasks(owner).contains(unassigned));
		assertTrue(service.unscheduledTasks(owner).contains(unscheduled));

		javax.swing.JFrame frame = onEdt(() -> new javax.swing.JFrame("Embedded Team Planner privacy"));
		try {
			javax.swing.JPanel panel = onEdt(() -> {
				var view = TeamPlannerDialogBox.createEmbeddedPanel(frame, owner, frame::dispose);
				var planner = (TeamPlannerDialogBox) view.getClientProperty(TeamPlannerDialogBox.DIALOG_PROPERTY);
				planner.getSettings().setShowUnassigned(true);
				planner.getSettings().setShowUnscheduled(true);
				planner.settingsChanged();
				frame.setContentPane(view);
				Rectangle bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
				frame.setSize(Math.min(1100, bounds.width), Math.min(600, bounds.height));
				frame.setLocation(bounds.x, bounds.y);
				frame.setVisible(true);
				return view;
			});
			var planner = (TeamPlannerDialogBox) panel.getClientProperty(TeamPlannerDialogBox.DIALOG_PROPERTY);
			var canvas = findCanvas(panel);
			assertNotNull(canvas);
			GuiAcceptanceSupport.await(() -> canvas.isShowing() && canvas.getWidth() > 200,
				"embedded planner did not show");
			// The ribbon embeds this same planner. Exercise the persistent readout via its real cell,
			// then verify that masking and unmasking refresh it without another click.
			SwingUtilities.invokeAndWait(() -> planner.setTimescale(TeamPlannerViewSettings.Timescale.DAYS));
			Point hot = findSlot(canvas, java.text.NumberFormat.getPercentInstance().format(2D));
			assertNotNull(hot);
			SwingUtilities.invokeAndWait(() -> canvas.scrollRectToVisible(new Rectangle(hot.x, hot.y, 8, 8)));
			Robot robot = new com.microproject.ui.testsupport.GuiRobot();
			robot.waitForIdle();
			Point origin = onScreen(canvas);
			robot.mouseMove(origin.x + hot.x, origin.y + hot.y);
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			robot.waitForIdle();
			var readout = onEdt(() -> capacityReadout(panel));
			assertNotNull(readout);
			String beforeMask = onEdt(readout::getText);
			assertTrue(beforeMask.contains("Shared engineer"), beforeMask);
			String excess = com.microproject.ui.menu.MenuManager.getMenuString("ResourceGraph.type.OVERALLOCATION");
			assertTrue(beforeMask.contains(excess + ": 8" + UsabilityStrings.text("ccpm.summary.hour")), beforeMask);
			Path evidence = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"), "issue-4067");
			Files.createDirectories(evidence);
			ImageIO.write(robot.createScreenCapture(screenBounds(panel)), "png", evidence.resolve("embedded-capacity.png").toFile());
			var originalLists = onEdt(() -> visibleListLabels(panel));
			assertTrue(originalLists.contains(unassigned.getName()), originalLists.toString());
			assertTrue(originalLists.contains(unscheduled.getName()), originalLists.toString());
			assertNotNull(findSlot(canvas, "shared-sharer"), "shared-project tooltip must be present initially");
			assertTrue(onEdt(() -> canvas.names().entrySet().stream().anyMatch(e ->
				e.getKey().task().getOwningProject() == fixture.sharer && String.join(" ", e.getValue().lines()).equals("Sharer work"))));
			SwingUtilities.invokeAndWait(() -> {
				assertTrue(com.microproject.ui.privacy.PrivacyDisplayMode.toggle(owner));
				// Same embedded planner refresh used by ViewCommandActions.TogglePrivacyMaskAction.
				planner.settingsChanged();
			});
			var maskedLists = onEdt(() -> visibleListLabels(panel));
			assertFalse(onEdt(readout::getText).contains("Shared engineer"));
			assertTrue(maskedLists.contains(com.microproject.ui.privacy.PrivacyDisplayMode.taskName(owner, unassigned)));
			assertTrue(maskedLists.contains(com.microproject.ui.privacy.PrivacyDisplayMode.taskName(owner, unscheduled)));
			assertFalse(maskedLists.stream().anyMatch(label -> label.contains("confidential work")), maskedLists.toString());
			assertTrue(onEdt(() -> canvas.names().entrySet().stream().anyMatch(e ->
				e.getKey().task().getOwningProject() == fixture.sharer
					&& e.getValue().lines().stream().allMatch(line -> !line.contains("Sharer work"))
					&& String.join(" ", e.getValue().lines()).equals(com.microproject.ui.privacy.PrivacyDisplayMode.taskName(owner, e.getKey().task())))));
			assertNull(findSlot(canvas, "shared-sharer"));
			assertNull(findSlot(canvas, "Sharer work"));
			assertNotNull(findSlot(canvas, "Project 01"));
			SwingUtilities.invokeAndWait(() -> {
				assertFalse(com.microproject.ui.privacy.PrivacyDisplayMode.toggle(owner));
				planner.settingsChanged();
			});
			assertEquals(originalLists, onEdt(() -> visibleListLabels(panel)));
			assertEquals(beforeMask, onEdt(readout::getText));
			assertNotNull(findSlot(canvas, "shared-sharer"));
			assertEquals("Unassigned confidential work", unassigned.getName());
			assertEquals("Unscheduled confidential work", unscheduled.getName());
		} finally {
			SwingUtilities.invokeAndWait(() -> {
				if (com.microproject.ui.privacy.PrivacyDisplayMode.isMasked(owner))
					com.microproject.ui.privacy.PrivacyDisplayMode.toggle(owner);
				frame.dispose();
			});
		}
	}

	/** The side panes carry the words of the ribbon check boxes that show them, never a bundle key (#4228). */
	@ParameterizedTest
	@CsvSource({"en-US,Unassigned Tasks,Unscheduled Tasks", "ja-JP,未割り当てのタスク,スケジュール未設定のタスク",
		"de-DE,Nicht zugeordnete Vorgänge,Nicht geplante Vorgänge",
		"el-GR,Μη ανατεθειμένες εργασίες,Μη προγραμματισμένες εργασίες"})
	void sidePaneTitlesFollowTheDisplayLanguage(String language, String unassigned, String unscheduled) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Locale original = Locale.getDefault(), display = Locale.getDefault(Locale.Category.DISPLAY),
			format = Locale.getDefault(Locale.Category.FORMAT);
		Project project = newProject("side-pane-titles");
		NormalTask task = task(project, "Ordinary task");
		project.recalculate();
		project.getUndoController().clear();
		project.setDirty(false);
		project.setGroupDirty(false);
		long start = task.getStart(), finish = task.getEnd();
		javax.swing.JFrame frame = onEdt(() -> new javax.swing.JFrame("Team Planner side panes"));
		try {
			Locale.setDefault(Locale.forLanguageTag(language));
			Messages.reset();
			javax.swing.JPanel panel = onEdt(() -> {
				var view = TeamPlannerDialogBox.createEmbeddedPanel(frame, project, frame::dispose);
				var planner = (TeamPlannerDialogBox) view.getClientProperty(TeamPlannerDialogBox.DIALOG_PROPERTY);
				planner.getSettings().setShowUnassigned(true);
				planner.getSettings().setShowUnscheduled(true);
				planner.settingsChanged();
				frame.setContentPane(view);
				frame.setSize(1000, 500);
				frame.setVisible(true);
				return view;
			});
			GuiAcceptanceSupport.await(() -> onEdt(panel::isShowing), "the embedded planner did not show");
			Robot robot = new com.microproject.ui.testsupport.GuiRobot();
			robot.waitForIdle();
			var titles = new java.util.ArrayList<String>();
			var names = new java.util.ArrayList<String>();
			SwingUtilities.invokeAndWait(() -> sidePaneTexts(panel, titles, names));
			Path evidence = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"), "issue-4228");
			Files.createDirectories(evidence);
			ImageIO.write(robot.createScreenCapture(screenBounds(panel)), "png",
				evidence.resolve("side-panes-" + language + ".png").toFile());
			assertEquals(java.util.List.of(unassigned, unscheduled), titles);
			assertEquals(titles, names, "a screen reader reads the title of the pane");
			assertEquals(unassigned, com.microproject.ui.menu.MenuManager.getMenuString("RibbonTeamPlannerUnassigned.text").trim());
			assertEquals(unscheduled, com.microproject.ui.menu.MenuManager.getMenuString("RibbonTeamPlannerUnscheduled.text").trim());
			assertEquals(start, task.getStart());
			assertEquals(finish, task.getEnd());
			assertFalse(project.getUndoController().canUndo());
			assertFalse(project.needsSaving());
		} finally {
			SwingUtilities.invokeAndWait(frame::dispose);
			Locale.setDefault(original);
			Locale.setDefault(Locale.Category.DISPLAY, display);
			Locale.setDefault(Locale.Category.FORMAT, format);
			Messages.reset();
		}
	}

	private static void sidePaneTexts(java.awt.Container parent, java.util.List<String> titles, java.util.List<String> names) {
		for (Component child : parent.getComponents()) {
			if (child instanceof javax.swing.JPanel pane && pane.isShowing()
					&& pane.getBorder() instanceof javax.swing.border.TitledBorder border)
				titles.add(border.getTitle());
			if (child instanceof javax.swing.JList<?> list && list.isShowing())
				names.add(list.getAccessibleContext().getAccessibleName());
			if (child instanceof java.awt.Container nested) sidePaneTexts(nested, titles, names);
		}
	}

	private static java.util.List<String> visibleListLabels(Component component) {
		java.util.List<String> labels = new java.util.ArrayList<>();
		if (component instanceof javax.swing.JList<?> list && list.isShowing())
			for (int i = 0; i < list.getModel().getSize(); i++) labels.add(String.valueOf(list.getModel().getElementAt(i)));
		if (component instanceof java.awt.Container container)
			for (Component child : container.getComponents()) labels.addAll(visibleListLabels(child));
		return labels;
	}

	@Test
	void sharedPoolOverloadIsVisibleInTeamPlanner() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = fixture();
		assertTrue(new TeamPlannerService().slots(fixture.owner).stream()
			.anyMatch(TeamPlannerService.Slot::overallocated));

		SwingUtilities.invokeLater(() -> TeamPlannerDialogBox.getInstance(null, fixture.owner).setVisible(true));
		GuiAcceptanceSupport.await(() -> findDialog() != null, "Team Planner dialog did not open");
		TeamPlannerDialogBox dialog = findDialog();
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		Rectangle bounds = new Rectangle();
		SwingUtilities.invokeAndWait(() -> {
			dialog.setAlwaysOnTop(true);
			dialog.toFront();
			dialog.requestFocus();
			java.awt.Point location = dialog.getLocationOnScreen();
			bounds.setBounds(location.x, location.y, dialog.getWidth(), dialog.getHeight());
		});
		robot.waitForIdle();
		Path directory = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"));
		Files.createDirectories(directory);
		ImageIO.write(robot.createScreenCapture(bounds), "png", directory.resolve("team-planner-shared-overload.png").toFile());
		TeamPlannerDialogBox.TeamPlannerCanvas canvas = findCanvas(dialog);
		assertTrue(canvas != null, "Team Planner canvas was not installed");
		GuiAcceptanceSupport.await(() -> canvas.getWidth() > 200 && canvas.getHeight() > 80, "Team Planner canvas was not laid out");
		BufferedImage rendered = new BufferedImage(canvas.getWidth(), canvas.getHeight(), BufferedImage.TYPE_INT_ARGB);
		SwingUtilities.invokeAndWait(() -> {
			java.awt.Graphics2D graphics = rendered.createGraphics();
			try { canvas.printAll(graphics); } finally { graphics.dispose(); }
		});
		int overloadColor = com.microproject.ui.util.FlatUiSupport.errorForeground().getRGB();
		assertTrue(pixelsOfColor(rendered, overloadColor) > 50,
			"The visible Team Planner canvas did not render the themed shared-resource overload outline");
		ImageIO.write(rendered, "png", directory.resolve("team-planner-shared-overload-render.png").toFile());
		Point sourceSlot = findSlot(canvas, UsabilityStrings.text("team.tip.project") + " shared-sharer");
		assertTrue(sourceSlot != null, "The visible shared assignment must identify its source project in the tooltip");
		SwingUtilities.invokeAndWait(() -> {
			Point location = canvas.getLocationOnScreen();
			robot.mouseMove(location.x + sourceSlot.x, location.y + sourceSlot.y);
		});
		GuiAcceptanceSupport.await(() -> hasVisibleTooltip(UsabilityStrings.text("team.tip.project") + " shared-sharer"),
			"Physical hover did not show the expected source-project tooltip");
		ImageIO.write(robot.createScreenCapture(bounds), "png", directory.resolve("team-planner-shared-overload-source-project.png").toFile());

		SwingUtilities.invokeAndWait(() -> dialog.setTimescale(TeamPlannerViewSettings.Timescale.DAYS));
		Point heat = findSlot(canvas, java.text.NumberFormat.getPercentInstance().format(2D));
		assertNotNull(heat, "shared project assignments must count in the same daily resource cell");
		SwingUtilities.invokeAndWait(() -> canvas.scrollRectToVisible(new Rectangle(heat.x, heat.y, 8, 8)));
		robot.waitForIdle();
		Point origin = onScreen(canvas);
		robot.mouseMove(origin.x + heat.x, origin.y + heat.y);
		GuiAcceptanceSupport.await(() -> hasVisibleTooltip(UsabilityStrings.text("team.util.over")),
			"physical hover must identify overload in text rather than only by color");
		ImageIO.write(robot.createScreenCapture(bounds), "png", directory.resolve("team-planner-period-heatmap.png").toFile());

		// The cell remains readable after physically dismissing the transient tooltip.
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseMove(bounds.x + 4, bounds.y + 4);
		robot.waitForIdle();
		var readout = onEdt(() -> capacityReadout(dialog));
		assertNotNull(readout);
		assertTrue(onEdt(readout::isShowing));
		String hours = UsabilityStrings.text("ccpm.summary.hour");
		String overload = com.microproject.ui.menu.MenuManager.getMenuString("ResourceGraph.type.OVERALLOCATION");
		String exceeded = onEdt(readout::getText);
		assertTrue(exceeded.contains(overload + ": 8" + hours), exceeded);
		ImageIO.write(robot.createScreenCapture(bounds), "png", directory.resolve("daily-capacity-after-click.png").toFile());

		// The open window observes the pool owner, but the schedule event originates in its peer.
		NormalTask peerTask = (NormalTask) fixture.sharer.getTaskList().stream()
			.filter(task -> "Sharer work".equals(task.getName())).findFirst().orElseThrow();
		new com.microproject.model.task.TaskInactivationService().setInactive(java.util.List.of(peerTask), true);
		fixture.sharer.fireUpdateEvent(this, peerTask);
		fixture.sharer.recalculate();
		GuiAcceptanceSupport.await(() -> com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt(() -> {
			String current = canvas.getToolTipText(new MouseEvent(canvas, MouseEvent.MOUSE_MOVED,
				System.currentTimeMillis(), 0, heat.x, heat.y, 0, false));
			return current != null && current.contains(java.text.NumberFormat.getPercentInstance().format(1D)) && current.contains(UsabilityStrings.text("team.util.at"));
		}), "the same open cell must reflect its sharer's change without local input");
		String atCapacity = onEdt(readout::getText);
		assertTrue(atCapacity.contains(UsabilityStrings.text("team.util.at")), atCapacity);
	}

	private static javax.swing.JTextArea capacityReadout(java.awt.Container parent) {
		for (var child : parent.getComponents()) {
			if (child instanceof javax.swing.JTextArea area && "TeamPlannerCapacityReadout".equals(area.getName()))
				return area;
			if (child instanceof java.awt.Container nested) {
				var result = capacityReadout(nested);
				if (result != null) return result;
			}
		}
		return null;
	}

	@Test
	void draggingAnOverlappingBarMovesOnlyTheTaskPaintedOnTop() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Project project = newProject("overlapping-bars");
		long day = CalendarOption.getInstance().getMillisPerDay();
		long monday = CalendarOption.getInstance().makeValidStart(
			java.time.LocalDate.of(2026, 11, 23).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli(), true);
		project.setStart(monday);
		project.setStartConstraint(monday);
		ResourceImpl original = resource(project, "Original");
		ResourceImpl destination = resource(project, "Destination");
		NormalTask back = task(project, "Background work");
		NormalTask front = task(project, "Foreground work");
		front.setStart(monday + 86_400_000L);
		NormalTask marker = task(project, "Destination anchor");
		var service = AssignmentService.getInstance();
		Assignment background = service.newAssignment(back, original, 1D, 0L, this);
		Assignment foreground = service.newAssignment(front, original, 1D, 0L, this);
		service.newAssignment(marker, destination, 1D, 0L, this);
		back.setDuration(5 * day);
		front.setDuration(3 * day);
		project.recalculate();
		assertTrue(background.getStart() < foreground.getStart() && foreground.getEnd() < background.getEnd());
		project.getUndoController().clear();

		TeamPlannerDialogBox dialog = openFocusedPlanner(project);
		TeamPlannerDialogBox.TeamPlannerCanvas canvas = findCanvas(dialog);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(35);
		// Only bars that hold their whole name lie on each other; a name beside a bar gets a lane of its own (#3170).
		SwingUtilities.invokeAndWait(() -> dialog.setTimescale(TeamPlannerViewSettings.Timescale.DAYS));
		robot.waitForIdle();
		assertFalse(onEdt(() -> dialog.getSettings().isExpandRows()));
		Point row = findSlot(canvas, "Background work");
		Point target = findSlot(canvas, "Destination anchor");
		assertNotNull(row);
		assertNotNull(target);
		// Derive the visible bar's centre from the schedule, not from the hit test being checked.
		long middle = foreground.getStart() + (foreground.getEnd() - foreground.getStart()) / 2;
		int x = onEdt(() -> (int) Math.round((middle - canvas.getTimelineStart()) / 86_400_000D * canvas.getPixelsPerDay()));
		Point origin = onScreen(canvas);
		robot.mouseMove(origin.x + x, origin.y + row.y + 10);
		robot.waitForIdle();
		String tooltip = onEdt(() -> canvas.getToolTipText(new MouseEvent(canvas, MouseEvent.MOUSE_MOVED,
			System.currentTimeMillis(), 0, x, row.y + 10, 0, false)));
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		var clicked = onEdt(canvas::selectedTasks);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseMove(origin.x + x, origin.y + target.y + 10);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();

		assertNull(onEdt(() -> back.findAssignment(destination)), "drag moved the obscured task; tooltip: " + tooltip);
		assertNotNull(onEdt(() -> front.findAssignment(destination)), "drag must move the task painted on top");
		assertTrue(tooltip != null && tooltip.contains(front.getName()), tooltip);
		assertEquals(java.util.List.of(front), clicked);
		assertEquals(clicked, onEdt(canvas::selectedTasks));
		assertSame(background, back.findAssignment(original));
		SwingUtilities.invokeAndWait(project.getUndoController()::undo);
		assertFalse(project.getUndoController().canUndo());
		assertSame(foreground, front.findAssignment(original));
		assertNull(front.findAssignment(destination));
		SwingUtilities.invokeAndWait(project.getUndoController()::redo);
		assertNotNull(front.findAssignment(destination));
		assertSame(background, back.findAssignment(original));
	}

	@Test
	@GuiJourney(InputMechanism.TEAM_PLANNER_VERTICAL_DRAG)
	void robotVerticalHandoverKeepsRecordedWorkAndPersistsOneUndoableTransfer() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Project project = newProject("vertical-handover");
		long day = CalendarOption.getInstance().getMillisPerDay();
		long monday = CalendarOption.getInstance().makeValidStart(
			java.time.LocalDate.of(2026, 11, 23).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli(), true);
		project.setStart(monday);
		project.setStartConstraint(monday);
		ResourceImpl original = resource(project, "Original engineer");
		ResourceImpl destination = resource(project, "Destination engineer");
		ResourceImpl other = resource(project, "Other engineer");
		NormalTask transfer = task(project, "Physical handover");
		transfer.setDuration(2L * day);
		NormalTask laneMarker = task(project, "Destination lane anchor");
		AssignmentService assignments = AssignmentService.getInstance();
		Assignment source = assignments.newAssignment(transfer, original, 1D, 0L, this);
		Assignment colleague = assignments.newAssignment(transfer, other, 1D, 0L, this);
		assignments.newAssignment(laneMarker, destination, 1D, 0L, this);
		source.setActualWork(source.getWork(null) / 4, null);
		project.recalculate();
		long actual = source.getActualWork(null);
		long remaining = source.getRemainingWork();
		long colleagueWork = colleague.getWork(null);
		long originalStart = transfer.getStart();
		long originalFinish = transfer.getEnd();
		long recordedStart = source.getActualStart();
		long recordedStop = source.getStop();
		long remainingStart = Math.max(recordedStop, source.getResume());
		long remainingFinish = source.getEnd();
		assertTrue(actual > 0 && remaining > 0, "the dragged assignment needs recorded and remaining work");
		assertTrue(remainingStart > originalStart && remainingFinish > remainingStart,
			"fixture: remaining work has a later, nonempty working window");
		project.getUndoController().clear();

		SwingUtilities.invokeLater(() -> TeamPlannerDialogBox.getInstance(null, project).setVisible(true));
		GuiAcceptanceSupport.await(() -> findDialog() != null, "Team Planner dialog did not open");
		TeamPlannerDialogBox dialog = findDialog();
		TeamPlannerDialogBox.TeamPlannerCanvas canvas = findCanvas(dialog);
		assertNotNull(canvas);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(35);
		SwingUtilities.invokeAndWait(() -> {
			dialog.setAlwaysOnTop(true);
			dialog.toFront();
			dialog.requestFocus();
		});
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> canvas.isShowing() && canvas.getWidth() > 200, "Team Planner bars did not render");
		// Two identical task names are visible; constrain the source lookup to the original
		// resource's row using its order before the destination and co-assignee rows.
		Point start = findSlot(canvas, "Physical handover");
		Point end = findSlot(canvas, "Destination lane anchor");
		assertNotNull(start);
		assertNotNull(end);
		assertTrue(start.y < end.y, "fixture: the original's bar is in the first resource row");
		Point origin = onScreen(canvas);
		Path evidence = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"), "issue-2124");
		Files.createDirectories(evidence);
		ImageIO.write(robot.createScreenCapture(screenBounds(dialog)), "png", evidence.resolve("before-vertical-handover.png").toFile());
		int x = origin.x + start.x;
		robot.mouseMove(x, origin.y + start.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		for (int step = 1; step <= 10; step++)
			robot.mouseMove(x, origin.y + start.y + (end.y - start.y) * step / 10);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();

		Assignment moved = onEdt(() -> transfer.findAssignment(destination));
		assertNotNull(moved, "physical vertical drag must reach the selected resource");
		assertSame(source, transfer.findAssignment(original), "the old resource must retain its recorded hours");
		assertEquals(actual, source.getActualWork(null));
		assertEquals(0L, source.getRemainingWork());
		assertEquals(remaining, moved.getRemainingWork());
		assertEquals(0L, moved.getActualWork(null));
		assertSame(colleague, transfer.findAssignment(other));
		assertEquals(colleagueWork, colleague.getWork(null));
		assertEquals(originalStart, transfer.getStart());
		assertEquals(originalFinish, transfer.getEnd());
		assertEquals(recordedStart, source.getActualStart());
		assertEquals(recordedStop, source.getStop());
		assertEquals(remainingStart, moved.getStart(), "the destination starts at the source's remaining-work cutoff");
		assertEquals(remainingFinish, moved.getEnd());
		long movedDelay = moved.getDelay();
		ImageIO.write(robot.createScreenCapture(screenBounds(dialog)), "png", evidence.resolve("after-vertical-handover.png").toFile());

		SwingUtilities.invokeAndWait(project.getUndoController()::undo);
		assertFalse(project.getUndoController().canUndo(), "one Undo reverses the physical handover");
		assertSame(source, transfer.findAssignment(original));
		assertEquals(remaining, source.getRemainingWork());
		assertEquals(recordedStop, source.getStop());
		assertEquals(remainingFinish, source.getEnd());
		assertNull(transfer.findAssignment(destination));
		SwingUtilities.invokeAndWait(project.getUndoController()::redo);
		assertSame(moved, transfer.findAssignment(destination));
		assertEquals(actual, source.getActualWork(null));
		assertEquals(remaining, moved.getRemainingWork());
		assertEquals(remainingStart, moved.getStart());
		assertEquals(remainingFinish, moved.getEnd());
		assertEquals(movedDelay, moved.getDelay());

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, out));
		MpoFileImporter importer = new MpoFileImporter();
		importer.setProjectFactory(ProjectFactory.getInstance());
		Project reopened = importer.loadProject(new ByteArrayInputStream(out.toByteArray()));
		try {
			var reopenedTask = (NormalTask) reopened.getTasks().stream().filter(t -> t.getName().equals(transfer.getName())).findFirst().orElseThrow();
			Assignment historic = assignmentFor(reopenedTask, original.getName());
			Assignment destinationWork = assignmentFor(reopenedTask, destination.getName());
			assertEquals(actual, historic.getActualWork(null));
			assertEquals(0L, historic.getRemainingWork());
			assertEquals(0L, destinationWork.getActualWork(null));
			assertEquals(remaining, destinationWork.getRemainingWork());
			assertEquals(recordedStart, historic.getActualStart());
			assertEquals(recordedStop, historic.getStop());
			assertEquals(remainingStart, destinationWork.getStart());
			assertEquals(remainingFinish, destinationWork.getEnd());
			assertEquals(movedDelay, destinationWork.getDelay());
			assertEquals(originalStart, reopenedTask.getStart());
			assertEquals(originalFinish, reopenedTask.getEnd());
			assertEquals(colleagueWork, assignmentFor(reopenedTask, other.getName()).getWork(null));
		} finally {
			reopened.dispose();
		}
	}

	private static Assignment assignmentFor(NormalTask task, String name) {
		for (var association : task.getAssignments()) {
			if (association instanceof Assignment assignment && name.equals(assignment.getResource().getName())) return assignment;
		}
		throw new AssertionError("No saved assignment for " + name);
	}

	/** Windows/Office rule: Enter presses the dialog's default command; for Team Planner that is Close. */
	@Test
	void robotEnterPressesTheDefaultCloseButton() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = fixture();
		SwingUtilities.invokeLater(() -> TeamPlannerDialogBox.getInstance(null, fixture.owner).setVisible(true));
		GuiAcceptanceSupport.await(() -> findDialog() != null, "Team Planner dialog did not open");
		TeamPlannerDialogBox dialog = findDialog();
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		GuiAcceptanceSupport.activateAndAwaitRenderedWindow(dialog, dialog.getContentPane(), robot, true,
			"Team Planner default Enter fixture");
		GuiAcceptanceSupport.await(dialog::isFocused, "Team Planner dialog did not take focus");
		assertEquals(UsabilityStrings.text("common.close"), dialog.getRootPane().getDefaultButton().getText(),
			"Close must remain the dialog's default button when another button gains focus");
		robot.keyPress(java.awt.event.KeyEvent.VK_ENTER);
		robot.keyRelease(java.awt.event.KeyEvent.VK_ENTER);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Enter did not press the default Close button");
	}

	private static TeamPlannerDialogBox openFocusedPlanner(Project project) throws Exception {
		TeamPlannerDialogBox dialog = onEdt(() -> {
			TeamPlannerDialogBox window = TeamPlannerDialogBox.getInstance(null, project);
			window.setVisible(true);
			window.toFront();
			window.requestFocus();
			return window;
		});
		GuiAcceptanceSupport.await(() -> onEdt(dialog::isFocused),
			"the native Team Planner window must own focus before measuring screen positions");
		GuiAcceptanceSupport.awaitLaidOut(dialog, "the Team Planner client area was not ready", dialog.getRootPane());
		return dialog;
	}

	/** The resource-name column must stay on the left while the timeline scrolls sideways. */
	@Test
	void resourceColumnStaysOnTheLeftWhileTheTimelineScrolls() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = fixture();
		TeamPlannerDialogBox dialog = openFocusedPlanner(fixture.owner);
		JScrollPane scrollPane = findScrollPane(dialog);
		assertNotNull(scrollPane, "Team Planner must host its canvas in a scroll pane");
		JScrollPane resources = findScrollPane(dialog, TeamPlannerDialogBox.TeamPlannerRowHeader.class);
		assertNotNull(resources, "the resource column must have its own viewport");
		Component rowHeader = resources.getViewport().getView();
		GuiAcceptanceSupport.await(() -> rowHeader.isShowing() && rowHeader.getWidth() > 0,
			"the resource-name column was not laid out");
		SwingUtilities.invokeAndWait(() -> ((TeamPlannerDialogBox.TeamPlannerCanvas)
			scrollPane.getViewport().getView()).setTimescale(TeamPlannerViewSettings.Timescale.DAYS));
		GuiAcceptanceSupport.await(() -> scrollPane.getHorizontalScrollBar().getMaximum()
			> scrollPane.getHorizontalScrollBar().getVisibleAmount(), "the timeline did not overflow horizontally");
		Point before = rowHeader.getLocationOnScreen();
		int widthBefore = rowHeader.getWidth();

		SwingUtilities.invokeAndWait(() -> {
			JScrollBar horizontal = scrollPane.getHorizontalScrollBar();
			horizontal.setValue(horizontal.getMaximum());
		});
		GuiAcceptanceSupport.await(() -> scrollPane.getViewport().getViewPosition().x > 0,
			"the timeline did not scroll sideways");

		assertTrue(rowHeader.isShowing(), "the resource-name column must stay visible at the right end of the timeline");
		assertEquals(before, rowHeader.getLocationOnScreen(),
			"the resource-name column must not move with the timeline");
		assertEquals(widthBefore, rowHeader.getWidth(), "scrolling must not change the column width");
	}

	/** A physical drag resizes the column within the combined timeline and resource viewport. */
	@Test
	void resourceColumnWidthStaysWithinItsContract() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = fixture();
		for (int index = 0; index < 25; index++)
			resource(fixture.owner, "Resource " + index);
		TeamPlannerDialogBox dialog = openFocusedPlanner(fixture.owner);
		JScrollPane scrollPane = findScrollPane(dialog);
		assertNotNull(scrollPane, "Team Planner must host its canvas in a scroll pane");
		JScrollPane resources = findScrollPane(dialog, TeamPlannerDialogBox.TeamPlannerRowHeader.class);
		assertNotNull(resources, "the resource column must have its own viewport");
		JSplitPane split = (JSplitPane) SwingUtilities.getAncestorOfClass(JSplitPane.class, scrollPane);
		assertNotNull(split, "the resource column and timeline must share the Gantt-style divider");
		Component divider = ((BasicSplitPaneUI) split.getUI()).getDivider();
		GuiAcceptanceSupport.await(() -> divider.isShowing() && divider.getWidth() > 0,
			"the divider was not laid out");

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		Point grip = new Point();
		// Native decoration can move this five-pixel grip after Swing starts showing the window.
		// Re-aim before pressing until the physical pointer is on the divider, not a button or canvas.
		// The actual drag is sent only once.
		GuiAcceptanceSupport.await(() -> {
			Rectangle bounds = screenBounds(divider);
			grip.setLocation(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
			robot.mouseMove(grip.x, grip.y);
			robot.waitForIdle();
			return onEdt(() -> {
				Point local = divider.getMousePosition();
				return dialog.isFocused() && local != null
					&& SwingUtilities.getDeepestComponentAt((Container) divider, local.x, local.y) == divider;
			});
		}, "physical pointer must reach the Team Planner divider before the single drag");
		int widthBeforeResize = onEdt(() -> resources.getViewport().getWidth());
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		robot.mouseMove(grip.x + 90, grip.y);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> resources.getViewport().getWidth() > widthBeforeResize,
			"dragging the divider did not widen the resource column");
		assertTrue(split.getDividerLocation() <= split.getMaximumDividerLocation());
		assertTrue(resources.getViewport().getWidth() >= TeamPlannerDialogBox.TeamPlannerRowHeader.MIN_WIDTH);
		assertEquals(resources.getViewport().getLocationOnScreen().y, scrollPane.getViewport().getLocationOnScreen().y,
			"the first resource row and timeline row must begin at the same height");
		assertEquals(resources.getViewport().getHeight(), scrollPane.getViewport().getHeight(),
			"both viewports must leave the same room for the horizontal scrollbar");
		Point withinResources = resources.getLocationOnScreen();
		robot.mouseMove(withinResources.x + 20, withinResources.y + 90);
		robot.mouseWheel(3);
		// Read the shared scrollbar model and both viewports in the same EDT turn.
		GuiAcceptanceSupport.await(() -> onEdt(() -> {
			int modelY = scrollPane.getVerticalScrollBar().getValue();
			return modelY > 0 && resources.getViewport().getViewPosition().y == modelY
				&& scrollPane.getViewport().getViewPosition().y == modelY;
		}), "wheel input must scroll both viewports to the same nonzero position in the shared model");
	}

	/** #3636: the visible list follows ordinary assignment mutations, without re-opening or refreshing the view manually. */
	@Test
	void ordinaryUnassignedTaskMovesInAndOutOfTheLiveSideList() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Project project = newProject("unassigned-list-live");
		ResourceImpl resource = resource(project, "Engineer");
		NormalTask task = task(project, "Ordinary task");
		assertEquals(1, task.getAssignments().size());
		assertTrue(((Assignment) task.getAssignments().get(0)).isDefault());
		TeamPlannerDialogBox dialog = openFocusedPlanner(project);
		var canvas = findCanvas(dialog);
		assertNotNull(canvas);
		SwingUtilities.invokeAndWait(() -> {
			dialog.getSettings().setShowUnassigned(true);
			dialog.settingsChanged();
		});
		GuiAcceptanceSupport.await(() -> onEdt(() ->
			visibleListHasTask(dialog, task.getName()) && canvas.names().keySet().stream().anyMatch(slot ->
				slot.task() == task && slot.resource() == ResourceImpl.getUnassignedInstance())),
			"normal default assignment was not visible in the lane and unassigned list");

		var assigned = onEdt(() -> AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this));
		GuiAcceptanceSupport.await(() -> onEdt(() ->
			!visibleListHasTask(dialog, task.getName()) && canvas.names().keySet().stream().anyMatch(slot ->
				slot.task() == task && slot.resource() == resource)),
			"the live list retained a task after the resource assignment");

		SwingUtilities.invokeAndWait(() -> AssignmentService.getInstance().remove(assigned, this, false));
		GuiAcceptanceSupport.await(() -> onEdt(() ->
			visibleListHasTask(dialog, task.getName()) && canvas.names().keySet().stream().anyMatch(slot ->
				slot.task() == task && slot.resource() == ResourceImpl.getUnassignedInstance())),
			"removing the last assignment did not return the task to both unassigned surfaces");

		// The integrated reload listener must use the same viewed-document mask
		// for each live assignment transition, not publish the raw name again.
		try {
			SwingUtilities.invokeAndWait(() -> {
				assertTrue(com.microproject.ui.privacy.PrivacyDisplayMode.toggle(project));
				dialog.settingsChanged();
			});
			String masked = com.microproject.ui.privacy.PrivacyDisplayMode.taskName(project, task);
			assertFalse(masked.equals(task.getName()));
			GuiAcceptanceSupport.await(() -> onEdt(() ->
				visibleListHasTask(dialog, masked) && !visibleListHasTask(dialog, task.getName())),
				"mask did not project the ordinary unassigned task");
			var maskedAssignment = onEdt(() -> AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this));
			GuiAcceptanceSupport.await(() -> onEdt(() ->
				!visibleListHasTask(dialog, masked) && !visibleListHasTask(dialog, task.getName())
				&& canvas.names().keySet().stream().anyMatch(slot -> slot.task() == task && slot.resource() == resource)),
				"masked list retained the assigned task");
			SwingUtilities.invokeAndWait(() -> AssignmentService.getInstance().remove(maskedAssignment, this, false));
			GuiAcceptanceSupport.await(() -> onEdt(() ->
				visibleListHasTask(dialog, masked) && !visibleListHasTask(dialog, task.getName())
				&& canvas.names().keySet().stream().anyMatch(slot -> slot.task() == task && slot.resource() == ResourceImpl.getUnassignedInstance())),
				"live reload disclosed the raw name or omitted the masked task");
		} finally {
			SwingUtilities.invokeAndWait(() -> {
				if (com.microproject.ui.privacy.PrivacyDisplayMode.isMasked(project))
					com.microproject.ui.privacy.PrivacyDisplayMode.toggle(project);
				dialog.settingsChanged();
			});
		}
		assertTrue(onEdt(() -> visibleListHasTask(dialog, task.getName())));
		assertEquals("Ordinary task", task.getName());
	}

	private static boolean visibleListHasTask(Component component, String text) {
		if (component instanceof javax.swing.JList<?> list && list.isShowing())
			for (int index = 0; index < list.getModel().getSize(); index++)
				if (text.equals(list.getModel().getElementAt(index))) return true;
		if (component instanceof java.awt.Container container)
			for (Component child : container.getComponents())
				if (visibleListHasTask(child, text)) return true;
		return false;
	}

	private static JScrollPane findScrollPane(Component component) {
		return findScrollPane(component, TeamPlannerDialogBox.TeamPlannerCanvas.class);
	}

	private static JScrollPane findScrollPane(Component component, Class<? extends Component> view) {
		if (component instanceof JScrollPane scrollPane && view.isInstance(scrollPane.getViewport().getView()))
			return scrollPane;
		if (component instanceof Container container)
			for (Component child : container.getComponents()) {
				JScrollPane found = findScrollPane(child, view);
				if (found != null) return found;
			}
		return null;
	}

	private static boolean hasVisibleTooltip(String expectedText) {
		boolean[] visible = {false};
		try {
			SwingUtilities.invokeAndWait(() -> {
				for (Window window : Window.getWindows()) {
					if (window.isVisible() && containsTooltip(window, expectedText)) {
						visible[0] = true;
						return;
					}
				}
			});
		} catch (Exception failure) {
			throw new AssertionError("Could not inspect the visible Team Planner tooltip", failure);
		}
		return visible[0];
	}

	private static boolean containsTooltip(Component component, String expectedText) {
		if (component instanceof JToolTip tooltip && tooltip.getTipText() != null
				&& tooltip.getTipText().contains(expectedText)) {
			return true;
		}
		if (component instanceof Container container) {
			for (Component child : container.getComponents()) {
				if (containsTooltip(child, expectedText)) return true;
			}
		}
		return false;
	}

	private static Point findSlot(TeamPlannerDialogBox.TeamPlannerCanvas canvas, String expected) throws Exception {
		Point[] result = new Point[1];
		SwingUtilities.invokeAndWait(() -> {
			for (int y = 0; y < canvas.getHeight() && result[0] == null; y += 5)
				for (int x = 0; x < canvas.getWidth(); x += 5) {
					String tooltip = canvas.getToolTipText(new MouseEvent(canvas, MouseEvent.MOUSE_MOVED,
							System.currentTimeMillis(), 0, x, y, 0, false));
					if (tooltip != null && tooltip.contains(expected)) {
						result[0] = new Point(x, y);
						break;
					}
				}
		});
		return result[0];
	}

	private static TeamPlannerDialogBox.TeamPlannerCanvas findCanvas(Component component) {
		if (component instanceof TeamPlannerDialogBox.TeamPlannerCanvas canvas) return canvas;
		if (component instanceof java.awt.Container container)
			for (Component child : container.getComponents()) {
				TeamPlannerDialogBox.TeamPlannerCanvas found = findCanvas(child);
				if (found != null) return found;
			}
		return null;
	}

	private static long pixelsOfColor(BufferedImage image, int color) {
		long count = 0;
		for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
			if (image.getRGB(x, y) == color) count++;
		}
		return count;
	}

	private static TeamPlannerDialogBox findDialog() {
		for (Window window : Window.getWindows())
			if (window instanceof TeamPlannerDialogBox dialog && dialog.isVisible()) return dialog;
		return null;
	}

	private static Fixture fixture() {
		Project owner = newProject("shared-owner");
		Project sharer = newProject("shared-sharer");
		ResourceImpl ownerResource = resource(owner, "Shared engineer");
		ResourceImpl sharerResource = resource(sharer, "Shared engineer");
		ownerResource.setUniqueId(9001L);
		sharerResource.setUniqueId(9001L);
		NormalTask ownerTask = task(owner, "Owner work");
		NormalTask sharerTask = task(sharer, "Sharer work");
		AssignmentService.getInstance().newAssignment(ownerTask, ownerResource, 1D, 0L, TeamPlannerDialogGuiAcceptanceTest.class);
		AssignmentService.getInstance().newAssignment(sharerTask, sharerResource, 1D, 0L, TeamPlannerDialogGuiAcceptanceTest.class);
		SharedResourcePoolService.getInstance().share(sharer, owner,
			SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
		return new Fixture(owner, sharer);
	}

	private static Project newProject(String name) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.initialize(false, false);
		project.setName(name);
		project.setFileName("C:/gui-fixtures/" + name + ".mpo");
		return project;
	}

	private static ResourceImpl resource(Project project, String name) {
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		resource.setName(name);
		return resource;
	}

	private static NormalTask task(Project project, String name) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(CalendarOption.getInstance().getMillisPerDay());
		return task;
	}

	private record Fixture(Project owner, Project sharer) { }
}

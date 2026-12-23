/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;

import javax.swing.AbstractButton;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

import com.microproject.ui.layout.FormLayout;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.DialogLayoutAssertions;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.ui.testsupport.StandaloneDesktopTestSupport;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.util.Environment;
import com.microproject.undo.DataFactoryUndoController;

/** Physical layout regression for Project > Information. */
class ProjectInformationDialogGuiAcceptanceTest {
	private ProjectInformationDialog dialog;
	private MainRibbonFrame window;
	private GraphicManager manager;
	private boolean previousRibbonUi;
	private boolean previousNewLook;
	private boolean previousClientSide;
	private RibbonDisplayMode previousRibbonDisplayMode;
	private Boolean previousShowTimeInDates;

	@AfterEach
	void closeDialog() throws Exception {
		if (dialog != null) SwingUtilities.invokeAndWait(dialog::dispose);
		if (manager != null) SwingUtilities.invokeAndWait(manager::cleanUp);
		if (window != null) SwingUtilities.invokeAndWait(window::dispose);
		Environment.setRibbonUI(previousRibbonUi);
		Environment.setNewLook(previousNewLook);
		Environment.setClientSide(previousClientSide);
		if (previousRibbonDisplayMode != null) RibbonDisplayPreferences.save(previousRibbonDisplayMode);
		if (previousShowTimeInDates != null)
			com.microproject.options.CalendarOption.getInstance().setShowTimeInDates(previousShowTimeInDates);
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = {"standard", "short", "explicit", "continuous", "explicit-midnight", "evening", "explicit-evening"})
	void backwardFinishPhysicalEditAndAcceptKeepsSelectedWorkingDayAndSingleUndo(String mode) throws Exception {
		boolean showTime = mode.startsWith("explicit");
		previousRibbonUi = Environment.isRibbonUI();
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Desktop required");
		Environment.setClientSide(true);
		Environment.setRibbonUI(true);
		Environment.setNewLook(true);
		manager = StandaloneDesktopTestSupport.start(
			() -> window = new MainRibbonFrame("microProject — Backward Finish Acceptance", null));
		previousShowTimeInDates = com.microproject.options.CalendarOption.getInstance().isShowTimeInDates();
		com.microproject.options.CalendarOption.getInstance().setShowTimeInDates(showTime);
		// Model milliseconds encode the project wall clock in UTC, independent of the OS zone.
		var zone = java.time.ZoneOffset.UTC;
		System.out.println("Backward finish JVM zone=" + java.time.ZoneId.systemDefault()
			+ ", model wall-time zone=" + zone);
		boolean evening = mode.endsWith("evening");
		boolean dateOnlyEvening = mode.equals("evening");
		var selectedDay = java.time.LocalDate.parse("2030-08-07");
		var selectedStart = selectedDay.atStartOfDay(zone).toInstant();
		java.time.Instant original = java.time.LocalDateTime.parse("2030-07-31T17:00:00").atZone(zone).toInstant();
		java.time.Instant expected = java.time.LocalDateTime.parse((evening ? "2030-08-08T" : "2030-08-07T") + (switch (mode) {
			case "short" -> "15:00:00";
			case "explicit" -> "14:30:00";
			case "continuous" -> "16:45:00";
			case "explicit-midnight", "evening", "explicit-evening" -> "00:00:00";
			default -> "17:00:00";
		})).atZone(zone).toInstant();
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("backward-finish-gui", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		SwingUtilities.invokeAndWait(() -> {
			window.setGraphicManager(manager);
			window.setAlwaysOnTop(true);
			if (!window.isShowing()) {
				window.setSize(1200, 700);
				window.setLocationByPlatform(true);
				window.setVisible(true);
			}
			project.initialize(false, false);
			project.setName("Backward finish regression");
			var calendarOption = com.microproject.options.CalendarOption.getInstance().copy();
			calendarOption.setShowTimeInDates(showTime);
			project.setCalendarOption(calendarOption);
			configureFinishCalendar(project, mode);
			project.setLocal(true);
			project.setStartDate(java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli());
			var base = project.createScriptedTask();
			base.setName("Backward QA Base");
			base.setDuration(2 * 3_600_000L);
			project.setForward(false);
			project.setFinishDate(original.toEpochMilli());
			project.recalculate();
			for (String day : java.util.List.of("06-17", "06-24", "07-01")) {
				var task = project.createScriptedTask();
				task.setName("Backward QA " + day);
				try {
					com.microproject.model.task.TaskSheetScheduleWorkflow.apply(task, "Field.duration", 2 * 3_600_000L);
					com.microproject.model.task.TaskSheetScheduleWorkflow.apply(task, "Field.start",
						java.time.Instant.parse("2030-" + day + "T08:00:00Z").toEpochMilli());
				} catch (Exception failure) {
					throw new AssertionError(failure);
				}
			}
			project.recalculate();
			manager.addProjectFrame(project);
			undo.clear();
		});
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getProject() == project, "backward fixture not activated");
		org.junit.jupiter.api.Assertions.assertEquals(original.toEpochMilli(), project.getFinishDate());
		assertBackwardConstrainedTasks(project);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		openBackwardProjectInformation(robot);
		var date = (com.microproject.ui.dialog.util.ExtDateField) dialog.maps.get(0).existingComponent("Field.finishDate");
		var editor = date.getFormattedTextField();
		org.junit.jupiter.api.Assertions.assertEquals(0, date.getDateFormat().getTimeZone()
			.getOffset(expected.toEpochMilli()), "editor must format wall-clock millis without shifting them");
		String edit = date.getDateFormat().format(java.util.Date.from(dateOnlyEvening ? selectedStart : expected));
		if (showTime && (mode.endsWith("midnight") || evening)) {
			assertTrue(edit.contains("12:00") || edit.contains("00:00"), "clock must actually be visible: " + edit);
		}
		if (showTime && !mode.endsWith("midnight") && !evening) {
			assertTrue(edit.contains("2:30") || edit.contains("14:30"), "clock must actually be visible: " + edit);
		}
		if (showTime) pasteFinishText(robot, editor, edit);
		else typeDate(robot, editor, edit);
		press(robot, java.awt.event.KeyEvent.VK_TAB);
		robot.waitForIdle();
		long tabModel = project.getFinishDate();
		long tabEditor = date.getDateValue().getTime();
		String tabText = editor.getText();
		click(robot, dialog.ok);
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Project Information did not close after OK");
		org.junit.jupiter.api.Assertions.assertEquals(javax.swing.JOptionPane.OK_OPTION, dialog.getDialogResult());
		long okModel = project.getFinishDate();
		System.out.println("Backward finish phases: input=" + edit + ", Tab=" + java.time.Instant.ofEpochMilli(tabModel)
			+ ", editor=" + java.time.Instant.ofEpochMilli(tabEditor) + ", OK=" + java.time.Instant.ofEpochMilli(okModel));
		org.junit.jupiter.api.Assertions.assertAll(
			() -> org.junit.jupiter.api.Assertions.assertEquals(expected.toEpochMilli(), tabModel, "Tab model finish"),
			() -> org.junit.jupiter.api.Assertions.assertEquals((dateOnlyEvening ? selectedStart : expected).toEpochMilli(), tabEditor, "Tab editor finish"),
			() -> org.junit.jupiter.api.Assertions.assertEquals(expected.toEpochMilli(), okModel, "OK model finish"),
			() -> org.junit.jupiter.api.Assertions.assertEquals(edit, tabText, "display must retain the selected civil date and precision"));
		if (evening) org.junit.jupiter.api.Assertions.assertEquals(dateOnlyEvening ? selectedDay : null,
			project.getCivilFinishDay() == null ? null : project.getCivilFinishDay().day());
		assertBackwardConstrainedTasks(project);
		assertTrue(undo.canUndo(), "accepted finish edit must be undoable");
		SwingUtilities.invokeAndWait(undo::undo);
		org.junit.jupiter.api.Assertions.assertEquals(original.toEpochMilli(), project.getFinishDate());
		org.junit.jupiter.api.Assertions.assertFalse(undo.canUndo(), "editing one field must own only one undo entry");
		assertBackwardConstrainedTasks(project);
		SwingUtilities.invokeAndWait(undo::redo);
		org.junit.jupiter.api.Assertions.assertEquals(expected.toEpochMilli(), project.getFinishDate());
		if (dateOnlyEvening)
			org.junit.jupiter.api.Assertions.assertEquals(selectedDay, project.getCivilFinishDay().day(), "Redo must restore entered date provenance");
		assertBackwardConstrainedTasks(project);

		if (!mode.equals("standard"))
			return; // only the standard fixture adds separate invalid-input and Cancel checks
		// A second edit is first applied while the dialog is open. Physical Cancel
		// must restore the accepted state and leave the existing history intact.
		openBackwardProjectInformation(robot);
		date = (com.microproject.ui.dialog.util.ExtDateField) dialog.maps.get(0).existingComponent("Field.finishDate");
		editor = date.getFormattedTextField();
		String cancelEdit = date.getDateFormat().format(java.util.Date.from(original));
		typeDate(robot, editor, cancelEdit);
		press(robot, java.awt.event.KeyEvent.VK_TAB);
		robot.waitForIdle();
		org.junit.jupiter.api.Assertions.assertEquals(original.toEpochMilli(), project.getFinishDate(),
			"Cancel control must really apply its change before cancelling");
		click(robot, dialog.cancel);
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Project Information did not close after Cancel");
		org.junit.jupiter.api.Assertions.assertEquals(javax.swing.JOptionPane.CANCEL_OPTION, dialog.getDialogResult());
		org.junit.jupiter.api.Assertions.assertEquals(expected.toEpochMilli(), project.getFinishDate());
		org.junit.jupiter.api.Assertions.assertFalse(undo.canRedo(), "Cancel must not leave a redo entry");
		SwingUtilities.invokeAndWait(undo::undo);
		org.junit.jupiter.api.Assertions.assertEquals(original.toEpochMilli(), project.getFinishDate());
		org.junit.jupiter.api.Assertions.assertFalse(undo.canUndo(), "Cancel must retain only the pre-existing accepted edit");
		assertBackwardConstrainedTasks(project);

		// An invalid still-focused value must not be silently accepted by OK.
		openBackwardProjectInformation(robot);
		date = (com.microproject.ui.dialog.util.ExtDateField) dialog.maps.get(0).existingComponent("Field.finishDate");
		editor = date.getFormattedTextField();
		var closedDay = java.time.LocalDate.parse("2030-08-10");
		long closedStart = closedDay.atStartOfDay(zone).toInstant().toEpochMilli();
		long closedEnd = closedDay.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
		if (dateOnlyEvening) {
			assertTrue(project.getEffectiveWorkCalendar().adjustInsideCalendar(closedEnd, true) <= closedStart,
				"fixture must have independently confirmed no working time on this day");
			pasteFinishText(robot, editor, date.getDateFormat().format(new java.util.Date(closedStart)));
		} else {
			pasteFinishText(robot, editor, "invalid");
		}
		click(robot, dialog.ok);
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(java.awt.Window.getWindows())
			.anyMatch(w -> w instanceof javax.swing.JDialog && w != dialog && w.isShowing() && w.isActive()),
			"invalid finish did not show a validation error");
		org.junit.jupiter.api.Assertions.assertEquals(original.toEpochMilli(), project.getFinishDate(), "invalid text must not mutate the model");
		assertTrue(dialog.isShowing(), "invalid input must not close the editor");
		System.out.println("Invalid finish kept the committed model and Project Information open");
		press(robot, java.awt.event.KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(java.awt.Window.getWindows())
			.noneMatch(w -> w instanceof javax.swing.JDialog && w != dialog && w.isShowing()),
			"invalid-finish alert was not dismissed");
		// Replace the bad value before closing to avoid asking the verifier again.
		typeDate(robot, editor, date.getDateFormat().format(java.util.Date.from(original)));
		click(robot, dialog.cancel);
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Project Information did not close after correcting and cancelling");
		org.junit.jupiter.api.Assertions.assertEquals(javax.swing.JOptionPane.CANCEL_OPTION, dialog.getDialogResult());
		org.junit.jupiter.api.Assertions.assertEquals(original.toEpochMilli(), project.getFinishDate());
		org.junit.jupiter.api.Assertions.assertEquals(original.toEpochMilli(), project.getFinishDate());
		org.junit.jupiter.api.Assertions.assertFalse(undo.canUndo(), "invalid edit must not add history");
		assertTrue(undo.canRedo(), "invalid edit must preserve existing redo");
	}

	private static void configureFinishCalendar(Project project, String mode) {
		if (!java.util.Set.of("short", "continuous", "explicit-midnight", "evening", "explicit-evening").contains(mode))
			return;
		var custom = ((com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar()).makeScratchCopy();
		var days = mode.equals("explicit-midnight") ? java.util.List.of("06", "07") : java.util.List.of("07");
		for (String day : days) {
			var exception = new com.microproject.model.calendar.WorkDay(java.time.LocalDate.parse("2030-08-" + day).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli());
			var hours = new com.microproject.model.calendar.WorkingHours();
			try {
				if (mode.equals("short")) {
					hours.setInterval(0, 8 * 3_600_000, 12 * 3_600_000);
					hours.setInterval(1, 13 * 3_600_000, 15 * 3_600_000);
				} else if (mode.endsWith("evening")) {
					hours.setInterval(0, 18 * 3_600_000, 0);
				} else {
					hours.setInterval(0, 0, 0);
				}
			} catch (com.microproject.model.calendar.WorkRangeException failure) {
				throw new AssertionError(failure);
			}
			exception.setWorkingHours(hours);
			custom.addOrReplaceException(exception);
		}
		project.setWorkCalendar(custom);
		if (mode.equals("continuous"))
			project.setDefaultTimes(java.time.LocalTime.of(8, 0), java.time.LocalTime.of(16, 45));
	}

	private static void pasteFinishText(Robot robot, javax.swing.text.JTextComponent editor, String text) throws Exception {
		click(robot, editor);
		GuiAcceptanceSupport.await(editor::isFocusOwner, "project finish editor did not receive physical focus");
		var clipboard = java.awt.Toolkit.getDefaultToolkit().getSystemClipboard();
		var previous = clipboard.getContents(null);
		try {
			clipboard.setContents(new java.awt.datatransfer.StringSelection(text), null);
			robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
			try {
				press(robot, java.awt.event.KeyEvent.VK_A);
				press(robot, java.awt.event.KeyEvent.VK_V);
			} finally {
				robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
			}
			robot.waitForIdle();
			org.junit.jupiter.api.Assertions.assertEquals(text, editor.getText());
		} finally {
			if (previous != null) clipboard.setContents(previous, null);
		}
	}

	private void openBackwardProjectInformation(Robot robot) throws Exception {
		click(robot, findTextButton(window.getRibbonPanel(), "File", "ファイル"));
		GuiAcceptanceSupport.await(() -> namedComponent(window.getRootPane(), "officeBackstageNav-info") != null,
			"File tab did not expose the Project Info destination");
		click(robot, (Component) namedComponent(window.getRootPane(), "officeBackstageNav-info"));
		GuiAcceptanceSupport.await(() -> namedComponent(window.getRootPane(), "officeBackstageCommand-RibbonBackstageProjectInformation") != null,
			"Project Info destination did not expose its command");
		click(robot, findCommandButton(window.getRootPane(), "RibbonBackstageProjectInformation"));
		GuiAcceptanceSupport.await(() -> visibleDialog(ProjectInformationDialog.class) != null, "Project Information did not open");
		dialog = visibleDialog(ProjectInformationDialog.class);
		GuiAcceptanceSupport.await(dialog::isActive, "Project Information did not activate");
	}

	private static void assertBackwardConstrainedTasks(Project project) {
		for (String day : java.util.List.of("06-17", "06-24", "07-01")) {
			String name = "Backward QA " + day;
			var task = project.getTaskList().stream().filter(x -> name.equals(x.getName())).findFirst().orElseThrow();
			org.junit.jupiter.api.Assertions.assertEquals(java.time.Instant.parse("2030-" + day + "T08:00:00Z").toEpochMilli(),
				task.getStart(), name + " start");
			org.junit.jupiter.api.Assertions.assertEquals(java.time.Instant.parse("2030-" + day + "T10:00:00Z").toEpochMilli(),
				task.getEnd(), name + " finish");
		}
	}

	private static void typeDate(Robot robot, javax.swing.text.JTextComponent editor, String edit) throws Exception {
		click(robot, editor);
		GuiAcceptanceSupport.await(editor::isFocusOwner, "project finish editor did not receive physical focus");
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		press(robot, java.awt.event.KeyEvent.VK_A);
		robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
		for (char ch : edit.toCharArray()) press(robot, java.awt.event.KeyEvent.getExtendedKeyCodeForChar(ch));
		robot.waitForIdle();
		org.junit.jupiter.api.Assertions.assertEquals(edit, editor.getText(), "raw date did not reach the editor");
	}

	private static void press(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
	}

	@Test
	void projectInformationShowsAllTabsAndButtonsAfterResize() throws Exception {
		previousRibbonUi = Environment.isRibbonUI();
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for layout acceptance coverage.");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Environment.setClientSide(true);
		Environment.setRibbonUI(true);
		Environment.setNewLook(true);
		manager = StandaloneDesktopTestSupport.start(
			() -> window = new MainRibbonFrame("microProject — Project Information layout acceptance", null));
		SwingUtilities.invokeAndWait(() -> {
			window.setGraphicManager(manager);
			window.setAlwaysOnTop(true);
			if (!window.isShowing()) {
				window.setSize(1200, 700);
				window.setLocationByPlatform(true);
				window.setAlwaysOnTop(true);
				window.setVisible(true);
			}
		});
		GuiAcceptanceSupport.await(() -> window.isShowing(), "application ribbon window did not become visible");
		ResourcePool pool = ResourcePool.createRourcePool("project-information-gui", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName("Project information GUI");
		// Move Project is available only for forward-scheduled projects; keep the
		// fixture's physical route preconditions explicit.
		project.setForward(true);
		SwingUtilities.invokeAndWait(() -> manager.addProjectFrame(project));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getProject() == project, "Project Information fixture was not activated");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		robot.waitForIdle();
		click(robot, findTextButton(window.getRibbonPanel(), "File", "ファイル"));
		GuiAcceptanceSupport.await(() -> namedComponent(window.getRootPane(), "officeBackstageNav-info") != null,
			"File tab did not expose the Project Info destination");
		click(robot, (Component) namedComponent(window.getRootPane(), "officeBackstageNav-info"));
		GuiAcceptanceSupport.await(() -> namedComponent(window.getRootPane(), "officeBackstageCommand-RibbonBackstageProjectInformation") != null,
			"Project Info destination did not expose its command");
		click(robot, findCommandButton(window.getRootPane(), "RibbonBackstageProjectInformation"));
		GuiAcceptanceSupport.await(() -> visibleDialog(ProjectInformationDialog.class) != null,
			"Project > Info route did not open Project Information");
		dialog = visibleDialog(ProjectInformationDialog.class);
		GuiAcceptanceSupport.await(() -> dialog.isShowing(), "Project information dialog did not open");
		DialogLayoutAssertions.assertWithinUsableScreen(dialog, "Project Information dialog (#724)");
		GuiAcceptanceSupport.await(dialog::isActive, "Project information dialog did not become active");
		SwingUtilities.invokeAndWait(() -> { dialog.setAlwaysOnTop(true); dialog.toFront(); dialog.requestFocus(); });
		JTabbedPane tabs = findTabs(dialog);
		assertTrue(tabs != null && tabs.getTabCount() == 3,
			"Project information must show General, Statistics, and Notes tabs");
		FormLayout generalLayout = findFormLayout((java.awt.Container) tabs.getComponentAt(0));
		assertTrue(generalLayout != null && generalLayout.getRowCount() >= 26,
			"General form must provide row 25 for custom fields after the access-control row");
		for (int index = 0; index < tabs.getTabCount(); index++) {
			final int tabIndex = index;
			SwingUtilities.invokeAndWait(() -> tabs.setSelectedIndex(tabIndex));
		}
		SwingUtilities.invokeAndWait(() -> tabs.setSelectedIndex(0));
		DialogLayoutAssertions.assertWindowSizeContract(dialog, dialog.getContentPane(), "Project Information (#2593)");
		DialogScreenshotArtifacts.capture(dialog, "issue-460-project-information");
		assertTrue(findButton(dialog, "OK") != null
				&& (findButton(dialog, "Cancel") != null || findButton(dialog, "キャンセル") != null),
			"Project information must expose visible OK and Cancel buttons");
		// #1841: the "New tasks created" option is a physical checkbox that sets the project's mode.
		AbstractButton newTasksManual = findButton(dialog, "New tasks are manually scheduled");
		if (newTasksManual == null) newTasksManual = findButton(dialog, "\u65b0\u3057\u3044\u30bf\u30b9\u30af\u3092\u624b\u52d5\u30b9\u30b1\u30b8\u30e5\u30fc\u30eb\u3067\u4f5c\u6210");
		assertTrue(newTasksManual instanceof javax.swing.JCheckBox && !newTasksManual.isSelected() && !project.isNewTasksManual(),
			"Project Information must show the New tasks created option, automatic by default");
		click(robot, newTasksManual);
		GuiAcceptanceSupport.await(project::isNewTasksManual, "the checkbox did not make new tasks manual");
		click(robot, newTasksManual);
		GuiAcceptanceSupport.await(() -> !project.isNewTasksManual(), "clearing the checkbox did not restore automatic");
		AbstractButton move = findButton(dialog, "Move Project...");
		if (move == null) move = findButton(dialog, "プロジェクトの移動...");
		assertTrue(move != null, "Project information must expose the MSP Move Project route");

		robot.waitForIdle();
		java.awt.Point location = move.getLocationOnScreen();
		java.awt.Point local = new java.awt.Point(location);
		SwingUtilities.convertPointFromScreen(local, dialog);
		assertTrue(SwingUtilities.getDeepestComponentAt(dialog, local.x + move.getWidth() / 2, local.y + move.getHeight() / 2) == move,
			"Move Project button must be the physical hit target");
		robot.mouseMove(location.x + move.getWidth() / 2, location.y + move.getHeight() / 2);
		robot.delay(250);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> visibleDialog(MoveProjectDialog.class) != null,
			"Move Project dialog did not open from Project Information");
		MoveProjectDialog moveDialog = visibleDialog(MoveProjectDialog.class);
		DialogLayoutAssertions.assertFixedSizeForm(moveDialog, moveDialog, "Move Project dialog (#724)");
		DialogScreenshotArtifacts.capture(moveDialog, "issue-724-move-project");
		SwingUtilities.invokeAndWait(moveDialog::dispose);
		DialogLayoutAssertions.assertResizeWithinUsableScreen(dialog, 180, 80,
			"Project Information dialog (#724)");
		assertTrue(tabs.isShowing() && tabs.getWidth() > 0 && tabs.getHeight() > 0,
			"Project information content must remain visible after resize");
	}

	private static <T extends Window> T visibleDialog(Class<T> type) {
		for (Window window : Window.getWindows()) if (type.isInstance(window) && window.isShowing()) return type.cast(window);
		return null;
	}

	private static JTabbedPane findTabs(java.awt.Container root) {
		for (Component child : root.getComponents()) {
			if (child instanceof JTabbedPane tabs) return tabs;
			if (child instanceof java.awt.Container nested) {
				JTabbedPane tabs = findTabs(nested);
				if (tabs != null) return tabs;
			}
		}
		return null;
	}

	private static FormLayout findFormLayout(java.awt.Container root) {
		if (root.getLayout() instanceof FormLayout layout) return layout;
		for (Component child : root.getComponents()) {
			if (child instanceof java.awt.Container nested) {
				FormLayout layout = findFormLayout(nested);
				if (layout != null) return layout;
			}
		}
		return null;
	}

	private static AbstractButton findButton(java.awt.Container root, String text) {
		for (Component child : root.getComponents()) {
			if (child instanceof AbstractButton button && text.equals(button.getText()) && button.isShowing()) return button;
			if (child instanceof java.awt.Container nested) {
				AbstractButton button = findButton(nested, text);
				if (button != null) return button;
			}
		}
		return null;
	}

	private static AbstractButton findCommandButton(Component root, String command) {
		AbstractButton found = findCommandButtonOrNull(root, command);
		if (found == null) throw new AssertionError("Ribbon command is not physically available: " + command);
		return found;
	}

	private static AbstractButton findCommandButtonOrNull(Component root, String command) {
		if (root instanceof AbstractButton button && command.equals(button.getActionCommand()) && button.isShowing()) return button;
		if (root instanceof java.awt.Container container) for (Component child : container.getComponents()) {
			AbstractButton found = findCommandButtonOrNull(child, command);
			if (found != null) return found;
		}
		return null;
	}

	private static Component namedComponent(Component root, String name) {
		if (name.equals(root.getName())) return root;
		if (root instanceof java.awt.Container container) {
			for (Component child : container.getComponents()) {
				Component found = namedComponent(child, name);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static AbstractButton findTextButton(Component root, String... texts) {
		AbstractButton found = findTextButtonOrNull(root, texts);
		if (found == null) throw new AssertionError("Visible ribbon tab is missing: " + java.util.Arrays.toString(texts));
		return found;
	}

	private static AbstractButton findTextButtonOrNull(Component root, String... texts) {
		if (root instanceof AbstractButton button) {
			for (String text : texts) if (text.equals(button.getText()) && button.isShowing()) return button;
		}
		if (root instanceof java.awt.Container container) {
			for (Component child : container.getComponents()) {
				AbstractButton found = findTextButtonOrNull(child, texts);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static void click(Robot robot, Component target) throws Exception {
		java.awt.Point point = target.getLocationOnScreen();
		robot.mouseMove(point.x + target.getWidth() / 2, point.y + target.getHeight() / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}
}

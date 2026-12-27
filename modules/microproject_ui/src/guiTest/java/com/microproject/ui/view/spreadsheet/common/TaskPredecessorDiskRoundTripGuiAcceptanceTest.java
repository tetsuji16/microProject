/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.spreadsheet.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.datatype.Duration;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.i18n.Messages;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.frame.SwingAlertPresenter;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.Environment;
import com.microproject.util.UiServices;

class TaskPredecessorDiskRoundTripGuiAcceptanceTest {
	private static final long FRIDAY_START = projectClock("2026-12-18");
	private static final long FS_START = projectClock("2026-12-23");
	private static final long LAGGED_START = projectClock("2026-12-24");
	private static final long EIGHT_HOURS = TimeUnit.HOURS.toMillis(8);
	private static final String PREDECESSOR_COLUMN = "Field.predecessors";

	@Test
	void fileOpenThenPhysicalPredecessorAndLagRetainDatesAcrossUndoRedoAndMpo(@TempDir Path directory) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required");
		Path file = directory.resolve("predecessor-input.mpo");
		Project seed = project("Planning and implementation");
		addTask(seed, "Planning", 3);
		addTask(seed, "Implementation", 1);
		seed.recalculate();
		save(seed, file);

		boolean previousClientSide = Environment.isClientSide();
		try (var window = GuiProjectWindow.open(project("File Open host"))) {
			edt(() -> { window.window().setLocation(20, 20); window.window().toFront(); return null; });
			Environment.setClientSide(true);
			Alert.setPresenter(new SwingAlertPresenter());
			// Stub only the chooser selection. The toolbar action, file load, and collaboration
			// session initialization below go through the production File Open route.
			UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
				@Override public String chooseFileName(boolean save, String selected, Object parent) {
					return save ? null : file.toString();
				}
				@Override public List<String> chooseFileNames(boolean save, String selected, Object parent) {
					return save ? List.of() : List.of(file.toString());
				}
			});

			var warning = new AtomicReference<String>();
			var openedWindow = new AtomicReference<Window>(window.window());
			AWTEventListener watcher = event -> observeWarning(event, openedWindow.get(), warning);
			Toolkit toolkit = Toolkit.getDefaultToolkit();
			toolkit.addAWTEventListener(watcher, java.awt.AWTEvent.WINDOW_EVENT_MASK);
			try {
				Robot robot = window.robot();
				var fileTab = edt(() -> findShowing(window.window().getRibbonPanel(), component ->
					component instanceof javax.swing.AbstractButton button
						&& ("File".equalsIgnoreCase(button.getText()) || "ファイル".equals(button.getText()))));
				click(robot, fileTab);
				clickNamed(robot, window.window(), "officeBackstageNav-open");
				clickNamed(robot, window.window(), "officeBackstageCommand-RibbonOpenProject");
				GuiAcceptanceSupport.await(() -> {
					var document = window.manager().findFrameForProjectFile(file.toString());
					return document != null && document.getProject().getCollaborationSession() != null
						&& document.getActiveSpreadSheet() != null && document.getActiveSpreadSheet().isShowing();
				}, "File Open did not initialize the document and collaboration session");
				var document = window.manager().findFrameForProjectFile(file.toString());
				Project opened = document.getProject();
				SpreadSheet sheet = document.getActiveSpreadSheet();
				var viewport = edt(() -> (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, sheet));
				org.junit.jupiter.api.Assertions.assertNotNull(viewport, "Task sheet is not in its viewport");
				Window owner = edt(() -> SwingUtilities.getWindowAncestor(sheet));
				org.junit.jupiter.api.Assertions.assertNotNull(owner, "Opened task sheet has no display window");
				openedWindow.set(owner);
				GuiAcceptanceSupport.activateAndAwaitRenderedWindow(owner, viewport, robot,
					false, "loaded predecessor task-sheet viewport");
				NormalTask first = task(opened, "Planning");
				NormalTask second = task(opened, "Implementation");
				int row = edt(() -> taskRow(sheet, second.getName()));
				int column = edt(() -> column(sheet, PREDECESSOR_COLUMN));
				assertEquals(FRIDAY_START, second.getStart());
				assertEquals(0, second.getPredecessorList().size());

				editPredecessor(robot, sheet, row, column, first.getId(), false);
				assertSchedule(first, second, FS_START, 0L);
				assertNull(warning.get(), "Successful predecessor insertion produced an alert");

				editPredecessor(robot, sheet, row, column, first.getId(), true);
				assertSchedule(first, second, LAGGED_START, EIGHT_HOURS);
				assertNull(warning.get(), "Successful predecessor lag edit produced an alert");

				modifiedKey(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
				robot.waitForIdle();
				assertSchedule(first, second, FS_START, 0L);
				modifiedKey(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
				robot.waitForIdle();
				assertSchedule(first, second, LAGGED_START, EIGHT_HOURS);
				assertNull(warning.get(), "Successful predecessor Undo/Redo produced an alert");

				Path saved = directory.resolve("predecessor-result.mpo");
				save(opened, saved);
				try (var input = Files.newInputStream(saved)) {
					Project reread = new MpoFileImporter().loadProject(input);
					assertSchedule(task(reread, "Planning"), task(reread, "Implementation"), LAGGED_START, EIGHT_HOURS);
				}
			} finally {
				toolkit.removeAWTEventListener(watcher);
				Alert.setPresenter(null);
			}
		} finally {
			Environment.setClientSide(previousClientSide);
		}
	}

	private static void editPredecessor(Robot robot, SpreadSheet sheet, int row, int column,
			long id, boolean addLag) throws Exception {
		click(robot, edt(() -> {
			var cell = sheet.getCellRect(row, 0, true);
			sheet.scrollRectToVisible(cell);
			var visible = cell.intersection(sheet.getVisibleRect());
			assertTrue(!visible.isEmpty(), "Task name cell is outside the visible task table");
			var origin = sheet.getLocationOnScreen();
			return new Point(origin.x + visible.x + visible.width / 2, origin.y + visible.y + visible.height / 2);
		}));
		GuiAcceptanceSupport.await(() -> hasSelectedCellFocus(sheet, row, 0), "Task name cell did not receive focus");
		for (int index = 0; index < column; index++) key(robot, KeyEvent.VK_RIGHT);
		GuiAcceptanceSupport.await(() -> hasSelectedCellFocus(sheet, row, column),
			"Physical predecessor navigation did not establish the expected cell and focus: " + focusDetails(sheet, row, column));
		key(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> sheet.isEditing() && sheet.getEditingRow() == row
				&& sheet.getEditingColumn() == column,
			"F2 did not start predecessor editing (add lag: " + addLag + "): " + focusDetails(sheet, row, column));
		modifiedKey(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_A);
		for (char digit : Long.toString(id).toCharArray()) key(robot, KeyEvent.VK_0 + digit - '0');
		if (addLag) {
			robot.keyPress(KeyEvent.VK_SHIFT);
			try {
				key(robot, KeyEvent.VK_F);
				key(robot, KeyEvent.VK_S);
				key(robot, KeyEvent.VK_EQUALS);
			} finally {
				robot.keyRelease(KeyEvent.VK_SHIFT);
			}
			key(robot, KeyEvent.VK_1);
			key(robot, KeyEvent.VK_D);
		}
		key(robot, KeyEvent.VK_ENTER);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "Enter did not close the predecessor editor");
	}

	private static boolean hasSelectedCellFocus(SpreadSheet sheet, int row, int column) {
		try {
			return edt(() -> sheet.getSelection().getActiveRow() == row
				&& sheet.getSelection().getActiveColumn() == column
				&& sheet.isCellSelected(row, column)
				&& sheet.getSelectedRowCount() == 1 && sheet.getSelectedRow() == row
				&& sheet.getSelectedColumnCount() == sheet.getColumnCount()
				&& sheet.isFocusOwner());
		} catch (Exception error) {
			throw new IllegalStateException("Could not observe the task table selection", error);
		}
	}

	private static String focusDetails(SpreadSheet sheet, int row, int column) throws Exception {
		return edt(() -> "expected active cell=" + row + "," + column + "; actual active cell="
			+ sheet.getSelection().getActiveRow() + "," + sheet.getSelection().getActiveColumn()
			+ "; selected rows=" + java.util.Arrays.toString(sheet.getSelectedRows())
			+ "; selected columns=" + java.util.Arrays.toString(sheet.getSelectedColumns())
			+ "; editing cell=" + sheet.getEditingRow() + "," + sheet.getEditingColumn()
			+ "; focus=" + java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()
			+ "; visible=" + sheet.getVisibleRect());
	}

	private static void assertSchedule(NormalTask first, NormalTask second, long start, long lag) throws Exception {
		GuiAcceptanceSupport.await(() -> second.getStart() == start, "Wrong successor start: " + Instant.ofEpochMilli(start));
		assertEquals(FRIDAY_START, first.getStart());
		assertEquals(1, second.getPredecessorList().size());
		var link = (Dependency) second.getPredecessorList().get(0);
		assertEquals(first, link.getPredecessor());
		assertEquals(DependencyType.FS, link.getDependencyType());
		assertEquals(lag, Duration.millis(link.getLag()));
	}

	private static void observeWarning(java.awt.AWTEvent event, Window window, AtomicReference<String> warning) {
		if (event.getID() != WindowEvent.WINDOW_OPENED || !(event.getSource() instanceof Dialog dialog)
				|| !(Messages.getString("Title.ApplicationWarning").equals(dialog.getTitle())
					|| Messages.getString("Title.ApplicationError").equals(dialog.getTitle()))) return;
		for (Window owner = dialog.getOwner(); owner != null; owner = owner.getOwner()) {
			if (owner == window) {
				Component pane = findShowing(dialog, component -> component instanceof JOptionPane);
				warning.compareAndSet(null, pane instanceof JOptionPane option
					? String.valueOf(option.getMessage()) : dialog.getTitle());
				SwingUtilities.invokeLater(dialog::dispose);
				return;
			}
		}
	}

	private static void clickNamed(Robot robot, Window window, String name) throws Exception {
		var result = new AtomicReference<Component>();
		GuiAcceptanceSupport.await(() -> {
			try {
				result.set(edt(() -> findShowing(window, c -> name.equals(c.getName()))));
				return result.get() != null;
			} catch (Exception error) {
				throw new IllegalStateException(error);
			}
		}, "Missing Backstage control: " + name);
		click(robot, result.get());
	}

	private static Component findShowing(Component component, java.util.function.Predicate<Component> matches) {
		if (component.isShowing() && component.isEnabled() && matches.test(component)) return component;
		if (component instanceof Container container)
			for (Component child : container.getComponents()) {
				Component found = findShowing(child, matches);
				if (found != null) return found;
			}
		return null;
	}

	private static void click(Robot robot, Component component) throws Exception {
		org.junit.jupiter.api.Assertions.assertNotNull(component, "Missing File ribbon tab");
		click(robot, edt(() -> {
			Point location = component.getLocationOnScreen();
			location.translate(component.getWidth() / 2, component.getHeight() / 2);
			return location;
		}));
	}

	private static void click(Robot robot, Point point) {
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private static void key(Robot robot, int keyCode) {
		robot.keyPress(keyCode);
		robot.keyRelease(keyCode);
	}

	private static void modifiedKey(Robot robot, int modifier, int keyCode) {
		robot.keyPress(modifier);
		try { key(robot, keyCode); } finally { robot.keyRelease(modifier); }
	}

	private static Project project(String name) {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.initialize(false, false);
		project.setName(name);
		project.setStart(FRIDAY_START);
		project.setStartConstraint(FRIDAY_START);
		return project;
	}

	private static void addTask(Project project, String name, long workingDays) {
		var task = project.createScriptedTask();
		task.setName(name);
		task.setDuration(workingDays * CalendarOption.getInstance().getMillisPerDay());
	}

	private static NormalTask task(Project project, String name) {
		return project.getTaskList().stream().filter(task -> name.equals(task.getName()))
			.map(task -> (NormalTask) task).findFirst().orElseThrow();
	}

	private static void save(Project project, Path path) throws Exception {
		try (var output = Files.newOutputStream(path)) {
			assertTrue(new MpoFileImporter().saveProject(project, output), "MPO save failed");
		}
	}

	private static int taskRow(SpreadSheet sheet, String taskName) {
		int name = column(sheet, "Field.name");
		for (int row = 0; row < sheet.getRowCount(); row++)
			if (taskName.equals(String.valueOf(sheet.getValueAt(row, name)))) return row;
		throw new AssertionError("Missing visible task " + taskName);
	}

	private static int column(SpreadSheet sheet, String id) {
		var model = (SpreadSheetModel) sheet.getModel();
		for (int column = 0; column < model.getColumnCount(); column++) {
			var field = model.getFieldInColumn(column);
			if (field != null && id.equals(field.getId())) return sheet.convertColumnIndexToView(column);
		}
		throw new AssertionError("Missing field " + id);
	}

	private static <T> T edt(Callable<T> action) throws Exception {
		var call = new FutureTask<>(action);
		SwingUtilities.invokeLater(call);
		return call.get(5, TimeUnit.SECONDS);
	}

	private static long projectClock(String date) {
		// The scheduling model uses a UTC-backed project wall clock.
		return Instant.parse(date + "T08:00:00Z").toEpochMilli();
	}
}

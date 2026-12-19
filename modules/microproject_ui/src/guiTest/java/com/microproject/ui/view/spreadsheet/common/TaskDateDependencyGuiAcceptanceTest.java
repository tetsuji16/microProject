/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Calendar;
import java.util.TimeZone;

import javax.swing.AbstractAction;
import javax.swing.ActionMap;
import javax.swing.JFrame;
import javax.swing.JComponent;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.field.Field;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.node.Node;
import com.microproject.options.CalendarOption;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.ui.view.spreadsheet.editor.DateEditor;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.i18n.Messages;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.ui.util.SwingAlertPresenter;
import com.microproject.util.Alert;
import com.microproject.util.Environment;
import com.microproject.util.DateTime;

/** Robot coverage for editing a predecessor start date through the visible task table. */
class TaskDateDependencyGuiAcceptanceTest {
	private JFrame frame;

	@AfterEach
	void closeWindow() throws Exception {
		if (frame != null) SwingUtilities.invokeAndWait(() -> {
			frame.dispose();
			frame = null;
		});
	}

	@ParameterizedTest(name = "{0} dependency")
	@ValueSource(ints = { DependencyType.FS, DependencyType.SS, DependencyType.FF, DependencyType.SF })
	void robotDateEditRecalculatesSuccessor(int type) throws Exception {
		runRobotDateEdit(type, 0L);
	}

	@ParameterizedTest(name = "FS lag {0} days")
	@ValueSource(longs = { -1L, 1L, 2L })
	void robotDateEditHonorsFsLag(long lagDays) throws Exception {
		runRobotDateEdit(DependencyType.FS, lagDays);
	}

	@Test
	void robotDateEditSkipsWeekendWhenSchedulingFsSuccessor() throws Exception {
		runRobotDateEdit(DependencyType.FS, 0L, "2026/06/13");
	}

	@Test
	void physicalDependencyEditDoesNotReopenEditorInsideCollaborationLock(
			@org.junit.jupiter.api.io.TempDir Path directory) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Fixture initial = createFixture(DependencyType.FS, 0L, Calendar.JUNE, 8);
		Path projectFile = directory.resolve("dependency-edit.mpo");
		try (var output = Files.newOutputStream(projectFile)) {
			assertTrue(new MpoFileImporter().saveProject(initial.project, output));
		}
		Project opened;
		try (var input = Files.newInputStream(projectFile)) { opened = new MpoFileImporter().loadProject(input); }
		NormalTask first = taskByName(opened, "GUI predecessor");
		NormalTask second = taskByName(opened, "GUI successor");
		Dependency loaded = (Dependency) second.getPredecessorList().get(0);

		long original = second.getStart();

		assertEquals(utc("2026-06-09T08:00:00Z"), original);
		CollaborationSession session = new CollaborationSession(opened, projectFile.toString(), "gui editor");
		boolean previousClientSide = Environment.isClientSide();
		try (var window = com.microproject.ui.testsupport.GuiProjectWindow.open(opened)) {
			opened.setCollaborationSession(session);
			opened.getUndoController().clear();
			Environment.setClientSide(true);
			Alert.setPresenter(new SwingAlertPresenter());
			var warning = new java.util.concurrent.atomic.AtomicReference<String>();
			var toolkit = java.awt.Toolkit.getDefaultToolkit();
			var watcher = ownedWarningWatcher(window.window(), warning);
			try {
				toolkit.addAWTEventListener(watcher, java.awt.AWTEvent.WINDOW_EVENT_MASK);
				SpreadSheet sheet = window.manager().getCurrentFrame().getActiveSpreadSheet();
				int row = findTaskRow(sheet, second.getName());
				int column = findPredecessorsColumn(sheet);
				Robot robot = window.robot();
				editPredecessor(robot, sheet, row, column, first.getId(), "FS", true);
				GuiAcceptanceSupport.await(() -> loaded.getLag() != 0L,
					"predecessor edit did not commit the requested FS lag");
				assertEquals(8L * 60 * 60 * 1000, com.microproject.datatype.Duration.millis(loaded.getLag()));
				org.junit.jupiter.api.Assertions.assertNull(warning.get(), "successful FS lag after disk reload produced a warning");
				assertEquals(DependencyType.FS, loaded.getDependencyType());
				long expected = utc("2026-06-10T08:00:00Z");
				assertEquals(expected, second.getStart());
				assertTrue(cellText(sheet, row, column).contains("+1"));
				pressControl(robot, KeyEvent.VK_Z);
				GuiAcceptanceSupport.await(() -> second.getStart() == original, "physical Undo did not restore the date");
				assertEquals(original, second.getStart());
				assertEquals(0L, loaded.getLag());
				assertFalse(cellText(sheet, row, column).contains("+1"));
				pressControl(robot, KeyEvent.VK_Y);
				GuiAcceptanceSupport.await(() -> second.getStart() == expected, "physical Redo did not restore the date");
				assertEquals(expected, second.getStart());
				assertTrue(cellText(sheet, row, column).contains("+1"));
				org.junit.jupiter.api.Assertions.assertNull(warning.get(), "physical FS history produced a warning");
				Path resultFile = directory.resolve("dependency-edit-after.mpo");
				try (var output = Files.newOutputStream(resultFile)) {
					assertTrue(new MpoFileImporter().saveProject(opened, output));
				}
				try (var input = Files.newInputStream(resultFile)) {
					NormalTask reread = taskByName(new MpoFileImporter().loadProject(input), "GUI successor");
					assertEquals(expected, reread.getStart());
					Dependency persisted = (Dependency) reread.getPredecessorList().get(0);
					assertEquals(DependencyType.FS, persisted.getDependencyType());
					assertEquals(loaded.getLag(), persisted.getLag());
				}
				// Changing the relationship type is a different typed edit from changing its lag.
				editPredecessor(robot, sheet, row, column, first.getId(), "SS", false);
				GuiAcceptanceSupport.await(() -> loaded.getDependencyType() == DependencyType.SS,
					"physical predecessor edit did not commit the requested SS type");
				assertEquals(utc("2026-06-08T08:00:00Z"), second.getStart());
				assertEquals(0L, loaded.getLag());
				assertTrue(cellText(sheet, row, column).contains("SS"));
				org.junit.jupiter.api.Assertions.assertNull(warning.get(), "changing predecessor type to SS produced a warning");
				pressControl(robot, KeyEvent.VK_Z);
				GuiAcceptanceSupport.await(() -> second.getStart() == expected, "physical Undo did not restore FS lag");
				assertEquals(DependencyType.FS, loaded.getDependencyType());
				assertTrue(cellText(sheet, row, column).contains("+1"));
				pressControl(robot, KeyEvent.VK_Y);
				GuiAcceptanceSupport.await(() -> second.getStart() == utc("2026-06-08T08:00:00Z"),
					"physical Redo did not restore SS");
				assertEquals(DependencyType.SS, loaded.getDependencyType());
				assertTrue(cellText(sheet, row, column).contains("SS"));
				org.junit.jupiter.api.Assertions.assertNull(warning.get(), "physical SS history produced a warning");
				Project ss = saveAndReloadMpo(opened);
				NormalTask ssSuccessor = taskByName(ss, "GUI successor");
				assertEquals(utc("2026-06-08T08:00:00Z"), ssSuccessor.getStart());
				assertEquals(DependencyType.SS, ((Dependency) ssSuccessor.getPredecessorList().get(0)).getDependencyType());
			} finally {
				toolkit.removeAWTEventListener(watcher);
				Alert.setPresenter(null);
			}
		} finally {
			opened.setCollaborationSession(null);
			session.stop();
			Environment.setClientSide(previousClientSide);
		}
	}

	@Test
	void physicalFileOpenThenNewDependencyUsesRealCollaborationSession(@org.junit.jupiter.api.io.TempDir Path dir)
			throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("actual-file-open", undo);
		var seed = Project.createProject(pool, undo);
		seed.initialize(false, false);
		seed.setName("Predecessor lock issue");
		long start = utc("2026-12-18T08:00:00Z");
		seed.setStart(start);
		seed.setStartConstraint(start);
		var planning = task(seed, "Planning", 3L);
		var implementation = task(seed, "Implementation", 1L);
		seed.recalculate();
		assertEquals(start, planning.getStart());
		assertEquals(start, implementation.getStart());
		assertEquals(0, implementation.getPredecessorList().size());
		Path file = dir.resolve("sample-lock-warning.mpo");
		try (var output = Files.newOutputStream(file)) {
			assertTrue(new MpoFileImporter().saveProject(seed, output));
		}
		boolean priorClientSide = Environment.isClientSide();
		try (var window = com.microproject.ui.testsupport.GuiProjectWindow.open(createFixture(DependencyType.FS).project)) {
			Environment.setClientSide(true);
			Alert.setPresenter(new SwingAlertPresenter());
			com.microproject.util.UiServices.setFileChooserProvider(new com.microproject.util.UiServices.FileChooserProvider() {
				@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) {
					return save ? null : file.toString();
				}
				@Override public java.util.List<String> chooseFileNames(boolean save, String selectedFileName, Object parent) {
					return save ? java.util.List.of() : java.util.List.of(file.toString());
				}
			});
			var warning = new java.util.concurrent.atomic.AtomicReference<String>();
			var watcher = ownedWarningWatcher(window.window(), warning);
			var toolkit = java.awt.Toolkit.getDefaultToolkit();
			toolkit.addAWTEventListener(watcher, java.awt.AWTEvent.WINDOW_EVENT_MASK);
			var robot = window.robot();
			try {
				clickFileControl(robot, window.window().getRibbonPanel(), component -> component instanceof javax.swing.AbstractButton button
					&& ("File".equalsIgnoreCase(button.getText()) || "ファイル".equals(button.getText())), "File");
				clickFileControl(robot, window.window(), component -> "officeBackstageNav-open".equals(component.getName()), "Open");
				clickFileControl(robot, window.window(), component -> "officeBackstageCommand-RibbonOpenProject".equals(component.getName()),
					"Browse");
				GuiAcceptanceSupport.await(() -> {
					var frame = window.manager().findFrameForProjectFile(file.toString());
					return frame != null && frame.getProject().getCollaborationSession() != null
						&& frame.getActiveSpreadSheet() != null && frame.getActiveSpreadSheet().isShowing();
				}, "File/Open must create its own project and collaboration session");
				var frame = window.manager().findFrameForProjectFile(file.toString());
				Project opened = frame.getProject();
				var first = taskByName(opened, "Planning");
				var second = taskByName(opened, "Implementation");
				assertEquals(0, second.getPredecessorList().size());
				assertEquals(start, second.getStart());
				var sheet = frame.getActiveSpreadSheet();
				int row = findTaskRow(sheet, "Implementation");
				int column = findPredecessorsColumn(sheet);
				editPredecessor(robot, sheet, row, column, first.getId(), "", false);
				var noLag = utc("2026-12-23T08:00:00Z");
				var oneLag = utc("2026-12-24T08:00:00Z");
				GuiAcceptanceSupport.await(() -> second.getStart() == noLag, "adding FS advances the successor three workdays");
				assertEquals(1, second.getPredecessorList().size());
				org.junit.jupiter.api.Assertions.assertNull(warning.get(), "File/Open successful predecessor edit displayed warning");
				editPredecessor(robot, sheet, row, column, first.getId(), "FS", true);
				GuiAcceptanceSupport.await(() -> second.getStart() == oneLag, "one workday of lag advances the successor");
				org.junit.jupiter.api.Assertions.assertNull(warning.get(), "File/Open successful predecessor edit displayed warning");
				pressControl(robot, KeyEvent.VK_Z);
				GuiAcceptanceSupport.await(() -> second.getStart() == noLag, "one Undo restores the no-lag date");
				pressControl(robot, KeyEvent.VK_Y);
				GuiAcceptanceSupport.await(() -> second.getStart() == oneLag, "one Redo restores the lagged date");
				org.junit.jupiter.api.Assertions.assertNull(warning.get(), "File/Open successful predecessor edit displayed warning");
				var copy = saveAndReloadMpo(opened);
				assertEquals(oneLag, taskByName(copy, "Implementation").getStart());
			} finally {
				toolkit.removeAWTEventListener(watcher);
				Alert.setPresenter(null);
			}
		} finally {
			Environment.setClientSide(priorClientSide);
		}
	}

	private static void clickFileControl(Robot robot, Component root, java.util.function.Predicate<Component> target,
			String label) throws Exception {
		var found = new java.util.concurrent.atomic.AtomicReference<Component>();
		GuiAcceptanceSupport.await(() -> {
			try {
				SwingUtilities.invokeAndWait(() -> found.set(findFileControl(root, target)));
				return found.get() != null;
			} catch (Exception exception) { throw new IllegalStateException(exception); }
		}, "cannot find enabled Backstage control: " + label);
		var point = new Point();
		SwingUtilities.invokeAndWait(() -> {
			var component = found.get();
			var location = component.getLocationOnScreen();
			point.setLocation(location.x + component.getWidth() / 2, location.y + component.getHeight() / 2);
		});
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private static Component findFileControl(Component component, java.util.function.Predicate<Component> target) {
		if (component.isShowing() && component.isEnabled() && target.test(component)) return component;
		if (component instanceof java.awt.Container container)
			for (var child : container.getComponents()) {
				var found = findFileControl(child, target);
				if (found != null) return found;
			}
		return null;
	}

	private static void editPredecessor(Robot robot, SpreadSheet sheet, int row, int column,
			long id, String relationship, boolean oneDayLag) throws Exception {
		clickCell(robot, sheet, row, column);
		key(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(sheet::isEditing, "F2 did not start predecessor editing");
		selectAllInEditor(robot);
		type(robot, Long.toString(id));
		robot.keyPress(KeyEvent.VK_SHIFT);
		try {
			type(robot, relationship);
			if (oneDayLag) key(robot, KeyEvent.VK_EQUALS);
		} finally {
			robot.keyRelease(KeyEvent.VK_SHIFT);
		}
		if (oneDayLag) type(robot, "1d");
		key(robot, KeyEvent.VK_ENTER);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "predecessor editor remained open after commit");
	}

	private static java.awt.event.AWTEventListener ownedWarningWatcher(Window owner,
			java.util.concurrent.atomic.AtomicReference<String> warning) {
		return event -> {
			if (event.getID() != java.awt.event.WindowEvent.WINDOW_OPENED
					|| !(event.getSource() instanceof Dialog dialog) || !isAlertDialog(dialog)) return;
			for (Window parent = dialog.getOwner(); parent != null; parent = parent.getOwner()) {
				if (parent == owner) {
					warning.compareAndSet(null, alertText(dialog));
					// Unblock Enter/Undo/Redo without dismissing unrelated windows.
					SwingUtilities.invokeLater(dialog::dispose);
					return;
				}
			}
		};
	}

	private static String alertText(java.awt.Container container) {
		if (container instanceof javax.swing.JOptionPane pane) return String.valueOf(pane.getMessage());
		for (java.awt.Component component : container.getComponents()) {
			if (component instanceof java.awt.Container child) {
				String message = alertText(child);
				if (!message.isEmpty()) return message;
			}
		}
		return "";
	}

	@Test
	void robotAutomaticFinishEditKeepsModeAndUsesOneUndoEntry() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = createFixture(DependencyType.FS, 0L, Calendar.JUNE, 8);
		showFixture(fixture);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activate(fixture);
		int finishColumn = findFinishColumn(fixture.sheet);
		clickCell(robot, fixture.sheet, fixture.predecessorRow, finishColumn);
		key(robot, KeyEvent.VK_F2);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(fixture.sheet::isEditing, "F2 did not start finish-date editing");
		long oldStart = fixture.predecessor.getStart();
		long oldFinish = fixture.predecessor.getEnd();
		long oldSuccessorStart = fixture.successor.getStart();
		long oldConstraintDate = fixture.predecessor.getConstraintDate();
		var oldConstraintKind = fixture.predecessor.getConstraintTypeKind();
		assertTrue(!fixture.predecessor.isManuallyScheduled(), "fixture must begin automatically scheduled");
		selectAllInEditor(robot);
		type(robot, "2026/06/10");
		key(robot, KeyEvent.VK_ENTER);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> !fixture.sheet.isEditing(), "finish-date edit did not commit");
		long editedStart = fixture.predecessor.getStart();
		long editedFinish = fixture.predecessor.getEnd();
		long editedSuccessorStart = fixture.successor.getStart();
		var editedConstraintKind = fixture.predecessor.getConstraintTypeKind();
		long editedConstraintDate = fixture.predecessor.getConstraintDate();
		assertEquals(oldStart, editedStart, "un-pinned Finish edit must keep Start and recalculate Duration");
		assertEquals(utc("2026-06-10T17:00:00Z"), editedFinish);
		assertEquals(3L * CalendarOption.getInstance().getMillisPerDay(), fixture.predecessor.getDuration());
		assertEquals(utc("2026-06-11T08:00:00Z"), editedSuccessorStart);
		assertEquals(com.microproject.schedule.ConstraintType.Kind.FNET, editedConstraintKind,
			"a Finish typed for an automatic task in a forward-scheduled project sets Finish No Earlier Than");
		assertTrue(!fixture.predecessor.isManuallyScheduled(), "finish edit must preserve automatic scheduling");
		assertTrue(cellText(fixture.sheet, fixture.predecessorRow, finishColumn).contains("2026/06/10"),
			"task table must display the entered Finish");
		SwingUtilities.invokeAndWait(() -> fixture.project.getUndoController().undo());
		assertEquals(oldStart, fixture.predecessor.getStart(), "one Undo must restore the original start");
		assertEquals(oldFinish, fixture.predecessor.getEnd(), "one Undo must restore the original finish");
		assertEquals(oldSuccessorStart, fixture.successor.getStart(), "one Undo must restore dependent dates");
		assertEquals(oldConstraintKind, fixture.predecessor.getConstraintTypeKind(), "one Undo must restore constraint type");
		assertEquals(oldConstraintDate, fixture.predecessor.getConstraintDate(), "one Undo must restore constraint date");
		assertTrue(!fixture.predecessor.isManuallyScheduled(), "Undo must restore automatic mode");
		SwingUtilities.invokeAndWait(() -> fixture.project.getUndoController().redo());
		assertEquals(editedStart, fixture.predecessor.getStart(), "one Redo must restore edited start");
		assertEquals(editedFinish, fixture.predecessor.getEnd(), "one Redo must restore edited finish");
		assertEquals(editedSuccessorStart, fixture.successor.getStart(), "one Redo must restore dependent dates");
		assertEquals(editedConstraintKind, fixture.predecessor.getConstraintTypeKind(), "Redo must restore constraint type");
		assertEquals(editedConstraintDate, fixture.predecessor.getConstraintDate(), "Redo must restore constraint date");
		assertTrue(!fixture.predecessor.isManuallyScheduled(), "Redo must preserve automatic mode");
	}

	@Test
	void robotRepeatedF2WhileEditingKeepsTypedDateUntilEnter() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = createFixture(DependencyType.FS, 0L);
		showFixture(fixture);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activate(fixture);
		clickCell(robot, fixture.sheet, fixture.predecessorRow, fixture.startColumn);
		dispatchF2(fixture.sheet);
		GuiAcceptanceSupport.await(fixture.sheet::isEditing, "F2 did not start date editing");
		assertEquals(fixture.startColumn, fixture.sheet.getEditingColumn(), "F2 must edit the start-date cell");
		assertEquals(fixture.predecessorRow, fixture.sheet.getEditingRow(), "F2 must edit the predecessor task row");
		long originalStart = fixture.predecessor.getStart();
		java.awt.Component[] editor = new java.awt.Component[1];
		SwingUtilities.invokeAndWait(() -> {
			editor[0] = fixture.sheet.getEditorComponent();
			((DateEditor.ExtDateField) editor[0]).getTextField().setText("2026/06/09");
		});
		dispatchF2(fixture.sheet);
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(fixture.sheet.isEditing(), "a second F2 must keep the date editor open");
			assertTrue(editor[0] == fixture.sheet.getEditorComponent(), "a second F2 must keep the same editor");
			assertEquals("2026/06/09", ((DateEditor.ExtDateField) editor[0]).getTextField().getText());
			assertEquals(originalStart, fixture.predecessor.getStart(), "a second F2 must not commit the typed date");
			assertTrue(fixture.sheet.getCellEditor().stopCellEditing(), "Enter must commit the typed date");
		});
		GuiAcceptanceSupport.await(() -> !fixture.sheet.isEditing(), "date edit did not commit");
		// The same typed date yields this predecessor start in runRobotDateEdit (scheduled by the project).
		assertEquals(utc("2026-06-09T08:00:00Z"), fixture.predecessor.getStart(), "the typed date must be committed once");
	}

	@Test
	void robotInvalidDateRejectsInputAndPreservesOriginalValue() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = createFixture(DependencyType.FS, 0L);
		showFixture(fixture);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activate(fixture);
		clickCell(robot, fixture.sheet, fixture.predecessorRow, fixture.startColumn);
		dispatchF2(fixture.sheet);
		GuiAcceptanceSupport.await(fixture.sheet::isEditing, "F2 did not start date editing");
		long originalStart = fixture.predecessor.getStart();
		boolean previousClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Alert.setPresenter(new SwingAlertPresenter());
		AtomicBoolean warningSeen = new AtomicBoolean();
		Timer closer = scheduleWarningDismissal(warningSeen);
		try {
			closer.start();
			SwingUtilities.invokeAndWait(() -> {
				DateEditor.ExtDateField editor = (DateEditor.ExtDateField) fixture.sheet.getEditorComponent();
				editor.getTextField().setText("not-a-date");
				assertTrue(fixture.sheet.getCellEditor().stopCellEditing(), "invalid date must be consumed with a warning");
			});
			GuiAcceptanceSupport.await(() -> !fixture.sheet.isEditing(), "invalid date edit did not cancel");
			assertTrue(warningSeen.get(), "invalid date must display a warning dialog");
			assertEquals(originalStart, fixture.predecessor.getStart(), "invalid date must preserve the original value");
		} finally {
			closer.stop();
			Environment.setClientSide(previousClientSide);
		}
	}

	@Test
	void robotInvalidPredecessorRejectsInputAndPreservesExistingLink() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = createFixture(DependencyType.FS, 0L);
		showFixture(fixture);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activate(fixture);
		clickCell(robot, fixture.sheet, fixture.successorRow, fixture.predecessorsColumn);
		dispatchF2(fixture.sheet);
		GuiAcceptanceSupport.await(fixture.sheet::isEditing, "F2 did not start predecessor editing");
		boolean previousClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Alert.setPresenter(new SwingAlertPresenter());
		AtomicBoolean warningSeen = new AtomicBoolean();
		Timer closer = scheduleWarningDismissal(warningSeen);
		try {
			closer.start();
			SwingUtilities.invokeAndWait(() -> {
				javax.swing.text.JTextComponent editor = (javax.swing.text.JTextComponent) fixture.sheet.getEditorComponent();
				editor.setText("999999");
				assertTrue(!fixture.sheet.getCellEditor().stopCellEditing(), "invalid predecessor must keep the editor open for correction");
			});
			GuiAcceptanceSupport.await(() -> !fixture.sheet.isEditing(), "invalid predecessor edit did not finish after error handling");
			assertTrue(warningSeen.get(), "invalid predecessor must display an error dialog");
			assertTrue(fixture.sheet.getLastException() != null, "spreadsheet must retain the parse failure for focus recovery");
			assertEquals(1, fixture.successor.getPredecessorList().size(), "invalid predecessor must preserve the existing link");
		} finally {
			closer.stop();
			Environment.setClientSide(previousClientSide);
		}
	}

	/** Real keys and mouse: every start-of-edit by commit combination for a full and a yearless date. */
	@ParameterizedTest(name = "{0} / {1} / {2} / {3}")
	@CsvSource({
		"TYPE_OVER, ENTER, Field.start, 2026/11/30", "TYPE_OVER, TAB, Field.start, 2026/11/30", "TYPE_OVER, CLICK_OTHER, Field.start, 2026/11/30",
		"F2, ENTER, Field.start, 2026/11/30", "F2, TAB, Field.start, 2026/11/30", "F2, CLICK_OTHER, Field.start, 2026/11/30",
		"TYPE_OVER, ENTER, Field.finish, 2026/11/30", "TYPE_OVER, TAB, Field.finish, 2026/11/30", "TYPE_OVER, CLICK_OTHER, Field.finish, 2026/11/30",
		"F2, ENTER, Field.finish, 2026/11/30", "F2, TAB, Field.finish, 2026/11/30", "F2, CLICK_OTHER, Field.finish, 2026/11/30",
		"TYPE_OVER, ENTER, Field.start, 11/30", "TYPE_OVER, TAB, Field.start, 11/30", "TYPE_OVER, CLICK_OTHER, Field.start, 11/30",
		"F2, ENTER, Field.start, 11/30", "F2, TAB, Field.start, 11/30", "F2, CLICK_OTHER, Field.start, 11/30",
		"TYPE_OVER, ENTER, Field.finish, 11/30", "TYPE_OVER, TAB, Field.finish, 11/30", "TYPE_OVER, CLICK_OTHER, Field.finish, 11/30",
		"F2, ENTER, Field.finish, 11/30", "F2, TAB, Field.finish, 11/30", "F2, CLICK_OTHER, Field.finish, 11/30"
	})
	void robotTypedDateIsStoredAndDisplayed(String begin, String commit, String fieldId, String typed) throws Exception {
		runRealDateEntry(begin, commit, fieldId, typed);
	}

	/** A start cell that already shows 2026/11/15 must take 2026/11/30 and must not revert. */
	@Test
	void robotStartDateFrom20261115To20261130DoesNotRevert() throws Exception {
		runRealDateEntry("TYPE_OVER", "ENTER", "Field.start", "2026/11/30");
	}

	/** The task table opens Task Information on a double click (as Microsoft Project does); it never starts a cell edit. */
	@Test
	void robotDoubleClickOnDateCellDoesNotStartCellEditOrChangeValue() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		DateEntryFixture fixture = createDateEntryFixture();
		frame = showSheet(fixture.sheet);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		SwingUtilities.invokeAndWait(() -> {
			frame.toFront();
			frame.requestFocus();
			fixture.sheet.requestFocusInWindow();
		});
		GuiAcceptanceSupport.await(fixture.sheet::isFocusOwner, "task table did not receive focus");
		int column = findColumn(fixture.sheet, "Field.start");
		long before = fixture.target.getStart();
		doubleClick(robot, cellOnScreen(fixture.sheet, fixture.targetRow, column));
		robot.waitForIdle();
		SwingUtilities.invokeAndWait(() -> { });
		assertTrue(!fixture.sheet.isEditing(), "a double click opens Task Information, not an in-cell editor");
		assertEquals(before, fixture.target.getStart(), "a double click must not change the start date");
	}

	private void runRealDateEntry(String begin, String commit, String fieldId, String typed) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		DateEntryFixture fixture = createDateEntryFixture();
		SpreadSheet sheet = fixture.sheet;
		frame = showSheet(sheet);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		SwingUtilities.invokeAndWait(() -> {
			frame.toFront();
			frame.requestFocus();
			sheet.requestFocusInWindow();
		});
		GuiAcceptanceSupport.await(sheet::isFocusOwner, "task table did not receive focus");
		int column = findColumn(sheet, fieldId);
		int otherColumn = findColumn(sheet, "Field.name");
		boolean start = "Field.start".equals(fieldId);
		String before = cellText(sheet, fixture.targetRow, column);
		clickCell(robot, sheet, fixture.targetRow, column);
		GuiAcceptanceSupport.await(() -> sheet.getSelection().isActiveCell(fixture.targetRow, column),
			"the target cell did not become the active cell; " + describeColumns(sheet));
		switch (begin) {
			case "TYPE_OVER" -> { }
			case "F2" -> {
				key(robot, KeyEvent.VK_F2);
				GuiAcceptanceSupport.await(sheet::isEditing, "F2 did not start date editing");
				selectAllInEditor(robot);
			}
			default -> throw new AssertionError(begin);
		}
		type(robot, typed);
		if ("TYPE_OVER".equals(begin)) GuiAcceptanceSupport.await(sheet::isEditing, "typing did not start date editing");
		assertEquals(fixture.targetRow, sheet.getEditingRow(), "the edited row must be the target task");
		assertEquals(column, sheet.getEditingColumn(), "the edited column must be " + fieldId);
		String editorText = editorText(sheet);
		assertEquals(typed, editorText, "the editor must hold exactly the typed text (start=" + begin + ")");
		switch (commit) {
			case "ENTER" -> key(robot, KeyEvent.VK_ENTER);
			case "TAB" -> key(robot, KeyEvent.VK_TAB);
			case "CLICK_OTHER" -> clickCell(robot, sheet, fixture.otherRow, otherColumn);
			default -> throw new AssertionError(commit);
		}
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "date edit did not finish");
		robot.waitForIdle();
		SwingUtilities.invokeAndWait(() -> { });
		long stored = start ? fixture.target.getStart() : fixture.target.getEnd();
		String description = "begin=" + begin + " commit=" + commit + " field=" + fieldId + " typed=" + typed
			+ " before=" + before + " storedStart=" + fixture.target.getStart() + " storedEnd=" + fixture.target.getEnd()
			+ " shown=" + cellText(sheet, fixture.targetRow, column);
		Calendar day = Calendar.getInstance(TimeZone.getTimeZone("GMT"));
		day.setTimeInMillis(stored);
		assertEquals(2026, day.get(Calendar.YEAR), description);
		assertEquals(Calendar.NOVEMBER, day.get(Calendar.MONTH), description);
		assertEquals(30, day.get(Calendar.DAY_OF_MONTH), description);
		assertTrue(cellText(sheet, fixture.targetRow, column).contains("2026/11/30"), "the table must show 2026/11/30; " + description);
	}

	private static String describeColumns(SpreadSheet sheet) {
		StringBuilder text = new StringBuilder("columns:");
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int column = 0; column < sheet.getColumnCount(); column++) {
			Field field = model.getFieldInViewColumn(column);
			Rectangle rect = sheet.getCellRect(0, column, true);
			text.append(' ').append(column).append('=').append(field == null ? "null" : field.getId())
				.append('@').append(rect.x).append('+').append(rect.width);
		}
		return text.append(" viewport=").append(((JScrollPane) sheet.getParent().getParent()).getViewport().getExtentSize()).toString();
	}

	private static void doubleClick(Robot robot, Rectangle cell) {
		robot.mouseMove(cell.x + cell.width / 2, cell.y + cell.height / 2);
		for (int i = 0; i < 2; i++) {
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		}
	}

	private static void key(Robot robot, int keyCode) {
		robot.keyPress(keyCode);
		robot.keyRelease(keyCode);
	}

	private static void selectAllInEditor(Robot robot) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_CONTROL);
	}

	private static void type(Robot robot, String text) {
		for (char character : text.toCharArray()) {
			int keyCode = KeyEvent.getExtendedKeyCodeForChar(character);
			if (keyCode == KeyEvent.VK_UNDEFINED) throw new IllegalArgumentException("Cannot type " + character);
			key(robot, keyCode);
		}
	}

	private static String editorText(SpreadSheet sheet) throws Exception {
		String[] result = new String[1];
		SwingUtilities.invokeAndWait(() -> result[0] = ((DateEditor.ExtDateField) sheet.getEditorComponent()).getTextField().getText());
		return result[0];
	}

	private static String cellText(SpreadSheet sheet, int row, int column) throws Exception {
		String[] result = new String[1];
		SwingUtilities.invokeAndWait(() -> {
			java.awt.Component renderer = sheet.prepareRenderer(sheet.getCellRenderer(row, column), row, column);
			result[0] = renderer instanceof javax.swing.JLabel label ? label.getText() : String.valueOf(renderer);
		});
		return result[0];
	}

	private static int findColumn(SpreadSheet sheet, String fieldId) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int column = 0; column < model.getColumnCount(); column++) {
			Field field = model.getFieldInColumn(column);
			if (field != null && fieldId.equals(field.getId())) return sheet.convertColumnIndexToView(column);
		}
		throw new IllegalArgumentException("Missing field " + fieldId);
	}

	private static boolean cellContains(SpreadSheet sheet, int row, String fieldId, String expected) {
		try {
			return cellText(sheet, row, findColumn(sheet, fieldId)).contains(expected);
		} catch (Exception exception) {
			throw new AssertionError("Could not read rendered " + fieldId + " cell", exception);
		}
	}

	private static JFrame showSheet(SpreadSheet sheet) throws Exception {
		JFrame[] result = new JFrame[1];
		SwingUtilities.invokeAndWait(() -> {
			JFrame window = new JFrame("Task date entry GUI acceptance");
			// The application binds F2 to EditField, which edits the active cell.
			JComponent rootPane = window.getRootPane();
			rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0), "EditField");
			rootPane.getActionMap().put("EditField", new AbstractAction() {
				@Override public void actionPerformed(java.awt.event.ActionEvent event) {
					sheet.editActiveCell();
				}
			});
			window.add(new JScrollPane(sheet));
			window.setPreferredSize(new Dimension(1000, 460));
			window.pack();
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
			result[0] = window;
		});
		return result[0];
	}

	/** Two tasks, "Anchor" above and "Date entry" below, which starts on 2026/11/15. */
	private static DateEntryFixture createDateEntryFixture() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("gui-date-entry", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		long projectStart = DateTime.calendarInstance(2026, Calendar.JUNE, 1).getTimeInMillis();
		project.setStart(projectStart);
		project.setStartConstraint(projectStart);
		NormalTask anchor = task(project, "Anchor", 1L);
		anchor.setStart(DateTime.calendarInstance(2026, Calendar.NOVEMBER, 2).getTimeInMillis());
		NormalTask target = task(project, "Date entry", 10L);
		target.setStart(DateTime.calendarInstance(2026, Calendar.NOVEMBER, 15).getTimeInMillis());
		project.recalculate();
		DateEntryFixture[] result = new DateEntryFixture[1];
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = new SpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "gui-date-entry", null);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory, "Spreadsheet.Task.entry", true);
			result[0] = new DateEntryFixture(sheet, target, findTaskRow(sheet, "Date entry"), findTaskRow(sheet, "Anchor"));
		});
		return result[0];
	}

	private record DateEntryFixture(SpreadSheet sheet, NormalTask target, int targetRow, int otherRow) { }

	private static Timer scheduleWarningDismissal(AtomicBoolean warningSeen) {
		Timer timer = new Timer(100, event -> {
			for (Window window : Window.getWindows()) {
				if (window instanceof Dialog dialog && dialog.isVisible() && isAlertDialog(dialog)) {
					warningSeen.set(true);
					dialog.dispose();
					((Timer) event.getSource()).stop();
					return;
				}
			}
		});
		timer.setRepeats(true);
		return timer;
	}

	private static boolean isAlertDialog(Dialog dialog) {
		String title = dialog.getTitle();
		return Messages.getString("Title.ApplicationWarning").equals(title)
			|| Messages.getString("Title.ApplicationError").equals(title);
	}


	@Test
	void robotFinishHistoryRestoresScheduleForRedoAndReentry() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = createFixture(DependencyType.FS, 0L, Calendar.JUNE, 8);
		NormalTask task = fixture.predecessor;
		SwingUtilities.invokeAndWait(() -> {
			task.setManualDates(utc("2026-06-08T08:00:00Z"), utc("2026-06-08T17:00:00Z"));
			fixture.project.recalculate();
		});
		try (var window = com.microproject.ui.testsupport.GuiProjectWindow.open(fixture.project)) {
			SpreadSheet sheet = window.manager().getCurrentFrame().getActiveSpreadSheet();
			Robot robot = window.robot();
			int row = findTaskRow(sheet, task.getName());
			editScheduleCell(robot, sheet, row, "Field.duration", "2");
			assertRenderedSchedule(task, sheet, row, "2026/06/08", "2026/06/09");
			long successorBefore = fixture.successor.getStart();
			editScheduleCell(robot, sheet, row, "Field.finish", "2026/06/15");
			assertRenderedSchedule(task, sheet, row, "2026/06/12", "2026/06/15");
			long successorAfter = fixture.successor.getStart();

			pressControl(robot, KeyEvent.VK_Z);
			assertRenderedSchedule(task, sheet, row, "2026/06/08", "2026/06/09");
			assertEquals(successorBefore, fixture.successor.getStart());
			pressControl(robot, KeyEvent.VK_Y);
			assertRenderedSchedule(task, sheet, row, "2026/06/12", "2026/06/15");
			assertEquals(successorAfter, fixture.successor.getStart());

			pressControl(robot, KeyEvent.VK_Z);
			assertRenderedSchedule(task, sheet, row, "2026/06/08", "2026/06/09");
			editScheduleCell(robot, sheet, row, "Field.finish", "2026/06/15");
			assertRenderedSchedule(task, sheet, row, "2026/06/12", "2026/06/15");
			assertEquals(successorAfter, fixture.successor.getStart());
			assertTrue(fixture.successor.getPredecessorList().contains(fixture.dependency));
		}
	}

	@Test
	void robotDurationRuleSurvivesMpoReloadAndIsConsumedOnce() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = createFixture(DependencyType.FS, 0L, Calendar.JUNE, 8);
		NormalTask task = fixture.predecessor;
		SwingUtilities.invokeAndWait(() -> {
			task.setManualDates(utc("2026-06-08T08:00:00Z"), utc("2026-06-08T17:00:00Z"));
			fixture.project.recalculate();
		});
		try {
			showFixture(fixture);
			Robot robot = new com.microproject.ui.testsupport.GuiRobot();
			robot.setAutoDelay(45);
			activate(fixture);
			editScheduleCell(robot, fixture.sheet, fixture.predecessorRow, "Field.duration", "2");
			assertRenderedSchedule(task, fixture.sheet, fixture.predecessorRow, "2026/06/08", "2026/06/09");
			assertTrue(task.isDurationPinnedByScheduleEdit());
			long successorStartBeforeReload = fixture.successor.getStart();

			Project firstReload = saveAndReloadMpo(fixture.project);
			assertTrue(taskByName(firstReload, "GUI predecessor").isDurationPinnedByScheduleEdit());
			assertEquals(successorStartBeforeReload, taskByName(firstReload, "GUI successor").getStart());
			SwingUtilities.invokeAndWait(() -> frame.dispose());
			Fixture reopenedFixture = fixtureForProject(firstReload);
			showFixture(reopenedFixture);
			Robot reopenedRobot = new com.microproject.ui.testsupport.GuiRobot();
			reopenedRobot.setAutoDelay(45);
			activate(reopenedFixture);
			NormalTask reopenedTask = reopenedFixture.predecessor;
			editScheduleCell(reopenedRobot, reopenedFixture.sheet, reopenedFixture.predecessorRow,
				"Field.finish", "2026/06/15");
			assertRenderedSchedule(reopenedTask, reopenedFixture.sheet, reopenedFixture.predecessorRow,
				"2026/06/12", "2026/06/15");
			assertFalse(reopenedTask.isDurationPinnedByScheduleEdit(), "the first Finish edit must consume the pin");
			assertTrue(reopenedFixture.successor.getPredecessorList().contains(reopenedFixture.dependency));
			assertFalse(reopenedFixture.successor.isManuallyScheduled(), "the linked task must remain automatic");
			long successorStartAfterFirstFinish = reopenedFixture.successor.getStart();

			Project secondReload = saveAndReloadMpo(firstReload);
			assertFalse(taskByName(secondReload, "GUI predecessor").isDurationPinnedByScheduleEdit());
			assertEquals(successorStartAfterFirstFinish, taskByName(secondReload, "GUI successor").getStart());
			SwingUtilities.invokeAndWait(() -> frame.dispose());
			Fixture secondReopenedFixture = fixtureForProject(secondReload);
			showFixture(secondReopenedFixture);
			Robot secondRobot = new com.microproject.ui.testsupport.GuiRobot();
			secondRobot.setAutoDelay(45);
			activate(secondReopenedFixture);
			NormalTask secondReopenedTask = secondReopenedFixture.predecessor;
			long startBeforeSecondFinish = secondReopenedTask.getStart();
			editScheduleCell(secondRobot, secondReopenedFixture.sheet, secondReopenedFixture.predecessorRow,
				"Field.finish", "2026/06/22");
			assertEquals(utc("2026-06-12T08:00:00Z"), secondReopenedTask.getStart());
			assertEquals(startBeforeSecondFinish, secondReopenedTask.getStart());
			assertEquals(utc("2026-06-22T17:00:00Z"), secondReopenedTask.getEnd());
			assertTrue(com.microproject.datatype.Duration.millis(secondReopenedTask.getDuration())
				> 2L * CalendarOption.getInstance().getMillisPerDay());
			assertTrue(secondReopenedFixture.successor.getPredecessorList().contains(secondReopenedFixture.dependency));
			assertFalse(secondReopenedFixture.successor.isManuallyScheduled());
		} finally {
			if (frame != null) SwingUtilities.invokeAndWait(() -> {
				frame.dispose();
				frame = null;
			});
		}
	}

	private static Project saveAndReloadMpo(Project project) throws Exception {
		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, saved), "MPO save was rejected");
		return new MpoFileImporter().loadProject(new java.io.ByteArrayInputStream(saved.toByteArray()));
	}

	private static NormalTask taskByName(Project project, String name) {
		return project.getTaskList().stream().filter(task -> name.equals(task.getName()))
			.map(task -> (NormalTask) task).findFirst().orElseThrow();
	}

	private static Fixture fixtureForProject(Project project) throws Exception {
		NormalTask predecessor = taskByName(project, "GUI predecessor");
		NormalTask successor = taskByName(project, "GUI successor");
		Dependency dependency = (Dependency) successor.getPredecessorList().get(0);
		Fixture[] fixture = new Fixture[1];
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = new SpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "gui-date-dependency-reload", null);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.entry", true);
			int row = findTaskRow(sheet, predecessor.getName());
			int successorRow = findTaskRow(sheet, successor.getName());
			fixture[0] = new Fixture(project, sheet, predecessor, successor, dependency, predecessor.getStart(), row,
				successorRow, findStartColumn(sheet), findPredecessorsColumn(sheet));
		});
		return fixture[0];
	}

	private static void editScheduleCell(Robot robot, SpreadSheet sheet, int row, String fieldId, String value) throws Exception {
		int column = findColumn(sheet, fieldId);
		SwingUtilities.invokeAndWait(() -> sheet.scrollRectToVisible(sheet.getCellRect(row, column, true)));
		clickCell(robot, sheet, row, column);
		key(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(sheet::isEditing, "F2 did not edit " + fieldId);
		assertEquals(column, sheet.getEditingColumn());
		selectAllInEditor(robot);
		type(robot, value);
		if ("Field.finish".equals(fieldId)) assertEquals(value, editorText(sheet));
		key(robot, KeyEvent.VK_ENTER);
		robot.waitForIdle();
		assertTrue(!sheet.isEditing(), "Enter did not commit " + fieldId);
	}

	private static void pressControl(Robot robot, int keyCode) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		key(robot, keyCode);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.waitForIdle();
	}

	private static void assertRenderedSchedule(NormalTask task, SpreadSheet sheet, int row, String start, String finish)
			throws Exception {
		assertEquals(utc(start.replace('/', '-') + "T08:00:00Z"), task.getStart());
		assertEquals(utc(finish.replace('/', '-') + "T17:00:00Z"), task.getEnd());
		assertEquals(2L * CalendarOption.getInstance().getMillisPerDay(),
			com.microproject.datatype.Duration.millis(task.getDuration()));
		assertTrue(task.isManuallyScheduled());
		assertTrue(cellText(sheet, row, findColumn(sheet, "Field.start")).contains(start));
		assertTrue(cellText(sheet, row, findColumn(sheet, "Field.finish")).contains(finish));
		// This class uses a Japanese date fixture and the renderer displays a localized duration.
		assertTrue(cellText(sheet, row, findColumn(sheet, "Field.duration")).startsWith("2"));
	}

	private void runRobotDateEdit(int type, long lagDays) throws Exception {
		runRobotDateEdit(type, lagDays, "2026/06/09");
	}

	private void runRobotDateEdit(int type, long lagDays, String editedDate) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = "2026/06/13".equals(editedDate)
			? createFixture(type, lagDays, Calendar.JUNE, 8)
			: createFixture(type, lagDays);
		showFixture(fixture);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activate(fixture);
		long expectedPredecessorStart = "2026/06/13".equals(editedDate)
			? utc("2026-06-15T08:00:00Z") : utc("2026-06-09T08:00:00Z");
		editScheduleCell(robot, fixture.sheet, fixture.predecessorRow, "Field.start", editedDate);
		GuiAcceptanceSupport.await(() -> fixture.predecessor.getStart() == expectedPredecessorStart,
			"physical task-table edit must resolve the predecessor start without an external recalculation: expected="
				+ expectedPredecessorStart + " actual=" + fixture.predecessor.getStart());
		long requiredSuccessorStart = fixture.dependency.calcForwardDependencyDate(
			fixture.predecessor.getStart(), fixture.predecessor.getEnd(), true);
		long rawLinkBoundary = switch (type) {
			case DependencyType.FS, DependencyType.FF -> fixture.predecessor.getEnd();
			case DependencyType.SS, DependencyType.SF -> fixture.predecessor.getStart();
			default -> throw new AssertionError("Unexpected dependency type " + type);
		};
		if (lagDays == 0L) {
			if (type == DependencyType.FS || type == DependencyType.SS) {
				assertEquals(rawLinkBoundary, requiredSuccessorStart,
					"zero-lag start links use the predecessor endpoint as their raw start boundary");
			}
		}
		// Microsoft specifies that the link boundary is a minimum and automatic
		// tasks use working time. Compute the fixture's Standard-calendar start
		// independently (UTC weekdays, 08:00-12:00 and 13:00-17:00); do not call
		// the production WorkCalendar to manufacture the test expectation.
		long expectedSuccessorStart = standardCalendarStartAtOrAfter(requiredSuccessorStart);
		if (lagDays == 0L && "2026/06/09".equals(editedDate)) {
			switch (type) {
				case DependencyType.FS -> {
					assertEquals(utc("2026-06-09T17:00:00Z"), rawLinkBoundary,
						"FS raw boundary is the predecessor's Tuesday 17:00 finish");
					expectedSuccessorStart = utc("2026-06-10T08:00:00Z");
				}
				case DependencyType.SS -> {
					assertEquals(utc("2026-06-09T08:00:00Z"), rawLinkBoundary,
						"SS raw boundary is the predecessor's Tuesday 08:00 start");
					expectedSuccessorStart = utc("2026-06-09T08:00:00Z");
				}
				case DependencyType.FF -> {
					assertEquals(utc("2026-06-09T17:00:00Z"), rawLinkBoundary,
						"FF raw boundary is the predecessor's Tuesday 17:00 finish");
					expectedSuccessorStart = utc("2026-06-09T08:00:00Z");
					assertTrue(fixture.successor.getEnd() >= rawLinkBoundary,
						"FF successor must not finish before the predecessor finishes");
					assertEquals(rawLinkBoundary, fixture.successor.getEnd(),
						"the one-workday FF fixture finishes at the fixed Tuesday 17:00 boundary");
				}
				case DependencyType.SF -> {
					assertEquals(utc("2026-06-09T08:00:00Z"), rawLinkBoundary,
						"SF raw boundary is the predecessor's Tuesday 08:00 start");
					// A finish at Monday 17:00 meets the Tuesday 08:00 start: no working time lies between them.
					expectedSuccessorStart = utc("2026-06-08T08:00:00Z");
					assertEquals(0L, fixture.successor.getEffectiveWorkCalendar().compare(rawLinkBoundary,
						fixture.successor.getEnd(), false), "SF successor finishes when the predecessor starts");
					assertEquals(utc("2026-06-08T17:00:00Z"), fixture.successor.getEnd(),
						"the one-workday SF fixture finishes at the end of Monday, before the Tuesday 08:00 start");
				}
				default -> throw new AssertionError("Unexpected dependency type " + type);
			}
		}
		assertEquals(expectedPredecessorStart, fixture.predecessor.getStart(), "typed date must set the expected working start");
		assertTrue(fixture.predecessor.getStart() > fixture.originalStart, "predecessor start must move after GUI edit");
		if ("2026/06/13".equals(editedDate)) {
			Calendar moved = DateTime.calendarInstance();
			moved.setTimeInMillis(fixture.predecessor.getStart());
			assertNotEquals(Calendar.SATURDAY, moved.get(Calendar.DAY_OF_WEEK),
				"calendar must not leave a task on Saturday (" + moved.getTime() + ")");
			assertNotEquals(Calendar.SUNDAY, moved.get(Calendar.DAY_OF_WEEK),
				"calendar must not leave a task on Sunday (" + moved.getTime() + ")");
		}
		String renderedSuccessorStart = com.microproject.configuration.FieldDictionary.getInstance()
			.getFieldFromId("Field.start").getFormat(fixture.successor)
			.format(new java.util.Date(expectedSuccessorStart));
		long resolvedSuccessorStart = expectedSuccessorStart;
		GuiAcceptanceSupport.await(() -> fixture.successor.getStart() == resolvedSuccessorStart
			&& cellContains(fixture.sheet, fixture.successorRow, "Field.start", renderedSuccessorStart),
			"task table must render the recalculated successor start: expected=" + renderedSuccessorStart);
		assertEquals(expectedSuccessorStart, fixture.successor.getStart(),
			"successor must honor the link boundary at a valid calendar time after GUI edit; required="
				+ requiredSuccessorStart + " expected=" + expectedSuccessorStart + " predecessor="
				+ fixture.predecessor.getStart() + ".." + fixture.predecessor.getEnd() + " successor="
				+ fixture.successor.getStart() + ".." + fixture.successor.getEnd() + " type="
				+ dependencyTypeName(type) + " lag=" + fixture.dependency.getLeadValue() + " mode="
				+ (fixture.successor.isManuallyScheduled() ? "manual" : "auto") + " calendar="
				+ fixture.successor.getEffectiveWorkCalendar().getName());
		capture(robot, type, lagDays);
	}

	private static long standardCalendarStartAtOrAfter(long boundary) {
		Calendar time = Calendar.getInstance(TimeZone.getTimeZone("GMT"));
		time.setTimeInMillis(boundary);
		while (true) {
			int day = time.get(Calendar.DAY_OF_WEEK);
			if (day == Calendar.SATURDAY || day == Calendar.SUNDAY) {
				time.add(Calendar.DAY_OF_MONTH, day == Calendar.SATURDAY ? 2 : 1);
				setUtcTime(time, 8, 0);
				continue;
			}
			int hour = time.get(Calendar.HOUR_OF_DAY);
			if (hour < 8) {
				setUtcTime(time, 8, 0);
				return time.getTimeInMillis();
			}
			if (hour >= 17) {
				time.add(Calendar.DAY_OF_MONTH, 1);
				setUtcTime(time, 8, 0);
				continue;
			}
			if (hour == 12) {
				setUtcTime(time, 13, 0);
				return time.getTimeInMillis();
			}
			return time.getTimeInMillis();
		}
	}

	private static void setUtcTime(Calendar time, int hour, int minute) {
		time.set(Calendar.HOUR_OF_DAY, hour);
		time.set(Calendar.MINUTE, minute);
		time.set(Calendar.SECOND, 0);
		time.set(Calendar.MILLISECOND, 0);
	}

	private static long utc(String value) {
		return java.time.Instant.parse(value).toEpochMilli();
	}

	private void showFixture(Fixture fixture) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			frame = new JFrame("Task date dependency GUI acceptance");
			JComponent rootPane = frame.getRootPane();
			rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0), "EditField");
			ActionMap actions = rootPane.getActionMap();
			actions.put("EditField", new AbstractAction() {
				@Override public void actionPerformed(java.awt.event.ActionEvent event) {
					fixture.sheet.editActiveCell();
				}
			});
			frame.add(new JScrollPane(fixture.sheet));
			frame.setPreferredSize(new Dimension(1000, 460));
			frame.pack();
			frame.setLocationByPlatform(true);
			frame.setAlwaysOnTop(true);
			frame.setVisible(true);
		});
	}

	private void activate(Fixture fixture) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			frame.toFront();
			frame.requestFocus();
			fixture.sheet.requestFocusInWindow();
		});
		GuiAcceptanceSupport.await(fixture.sheet::isFocusOwner, "task table did not receive focus");
	}

	private static void clickCell(Robot robot, SpreadSheet sheet, int row, int column) throws Exception {
		Rectangle cell = cellOnScreen(sheet, row, column);
		robot.mouseMove(cell.x + cell.width / 2, cell.y + cell.height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static void dispatchF2(SpreadSheet sheet) throws Exception {
		SwingUtilities.invokeAndWait(() -> KeyboardFocusManager.getCurrentKeyboardFocusManager().dispatchEvent(
			new KeyEvent(sheet, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, KeyEvent.VK_F2, KeyEvent.CHAR_UNDEFINED)));
	}

	private static Rectangle cellOnScreen(SpreadSheet sheet, int row, int column) throws Exception {
		Rectangle[] result = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			Rectangle bounds = sheet.getCellRect(row, column, true);
			Point location = sheet.getLocationOnScreen();
			result[0] = new Rectangle(location.x + bounds.x, location.y + bounds.y, bounds.width, bounds.height);
		});
		return result[0];
	}

	private void capture(Robot robot, int type, long lagDays) throws Exception {
		Rectangle[] bounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> bounds[0] = new Rectangle(frame.getRootPane().getLocationOnScreen(), frame.getRootPane().getSize()));
		BufferedImage screenshot = robot.createScreenCapture(bounds[0]);
		Path directory = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"));
		Files.createDirectories(directory);
		String suffix = dependencyTypeName(type) + (lagDays == 0L ? "" : "-lag" + lagDays);
		javax.imageio.ImageIO.write(screenshot, "png", directory.resolve("task-date-dependency-edit-" + suffix + ".png").toFile());
	}

	private static String dependencyTypeName(int type) {
		return switch (type) {
			case DependencyType.FS -> "FS";
			case DependencyType.SS -> "SS";
			case DependencyType.FF -> "FF";
			case DependencyType.SF -> "SF";
			default -> "unknown";
		};
	}

	private static Fixture createFixture(int type) throws Exception {
		return createFixture(type, 0L);
	}

	private static Fixture createFixture(int type, long lagDays) throws Exception {
		return createFixture(type, lagDays, Calendar.JUNE, 6);
	}

	private static Fixture createFixture(int type, long lagDays, int month, int day) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("gui-date-dependency", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		// A fixed project start keeps the start constraint independent of the day the test runs.
		long projectStart = DateTime.calendarInstance(2026, Calendar.JUNE, 1).getTimeInMillis();
		project.setStart(projectStart);
		project.setStartConstraint(projectStart);
		NormalTask predecessor = task(project, "GUI predecessor", 1L);
		NormalTask successor = task(project, "GUI successor", 1L);
		long originalStart = DateTime.calendarInstance(2026, month, day).getTimeInMillis();
		predecessor.setStart(originalStart);
		Dependency dependency = DependencyService.getInstance().newDependency(predecessor, successor, type,
			lagDays * CalendarOption.getInstance().getMillisPerDay(), project);
		project.recalculate();
		final Fixture[] result = new Fixture[1];
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = new SpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "gui-date-dependency", null);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory, "Spreadsheet.Task.entry", true);
			int row = findTaskRow(sheet, "GUI predecessor");
			int successorRow = findTaskRow(sheet, "GUI successor");
			result[0] = new Fixture(project, sheet, predecessor, successor, dependency, originalStart, row, successorRow,
				findStartColumn(sheet), findPredecessorsColumn(sheet));
		});
		return result[0];
	}

	/** Finds the visible row whose Name cell equals {@code name}; fails the test when the task is not on the sheet. */
	private static int findTaskRow(SpreadSheet sheet, String name) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		int nameColumn = -1;
		for (int column = 0; column < model.getColumnCount(); column++) {
			Field field = model.getFieldInColumn(column);
			if (field != null && field.isNameField()) nameColumn = column;
		}
		org.junit.jupiter.api.Assertions.assertTrue(nameColumn >= 0, "task table has no Name column");
		for (int row = 0; row < sheet.getRowCount(); row++) {
			Object value = null;
			try {
				value = model.getValueAt(row, nameColumn);
			} catch (RuntimeException ignored) {
				// rows past the last task have no node
			}
			if (name.equals(String.valueOf(value))) return row;
		}
		org.junit.jupiter.api.Assertions.fail("task row not found on the sheet: " + name);
		return -1;
	}

	private static NormalTask task(Project project, String name, long days) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		task.setDuration(days * CalendarOption.getInstance().getMillisPerDay());
		return task;
	}

	private static int findStartColumn(SpreadSheet sheet) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int column = 0; column < model.getColumnCount(); column++) {
			Field field = model.getFieldInColumn(column);
			if (field != null && "Field.start".equals(field.getId())) return sheet.convertColumnIndexToView(column);
		}
		throw new IllegalArgumentException("Missing start field");
	}

	private static int findFinishColumn(SpreadSheet sheet) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int column = 0; column < model.getColumnCount(); column++) {
			Field field = model.getFieldInColumn(column);
			if (field != null && "Field.finish".equals(field.getId())) return sheet.convertColumnIndexToView(column);
		}
		throw new IllegalArgumentException("Missing finish field");
	}

	private static int findPredecessorsColumn(SpreadSheet sheet) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int column = 0; column < model.getColumnCount(); column++) {
			Field field = model.getFieldInColumn(column);
			if (field != null && "Field.predecessors".equals(field.getId())) return sheet.convertColumnIndexToView(column);
		}
		throw new IllegalArgumentException("Missing predecessors field");
	}

	private record Fixture(Project project, SpreadSheet sheet, NormalTask predecessor, NormalTask successor,
		Dependency dependency, long originalStart, int predecessorRow, int successorRow, int startColumn, int predecessorsColumn) { }
}

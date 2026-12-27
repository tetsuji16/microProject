/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.Calendar;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.MenuSelectionManager;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.Test;

import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiJourney.InputMechanism;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.node.Node;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.ui.theme.ThemeManager;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.DateTime;
import com.microproject.util.Environment;
import com.microproject.view.configuration.SpreadSheetCategories;

/** Desktop coverage for task progress, history and title search focus. */
class TaskPercentProgressGuiAcceptanceTest {
	private static final long HOUR = 3_600_000L;
	@TempDir Path files;

	@Test
	@GuiJourney(InputMechanism.TITLE_SEARCH)
	void quickAccessHistoryDistinguishesMenuFromSingleStep() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		var prefs = java.util.prefs.Preferences.userNodeForPackage(RibbonDisplayPreferences.class);
		String previous = prefs.get("ribbonQuickAccessCommands", null);
		String visible = prefs.get("ribbonQuickAccessVisible", null);
		try {
			RibbonDisplayPreferences.resetQuickAccessCommands();
			RibbonDisplayPreferences.saveQuickAccessVisible(true);
			Fixture fixture = newFixture();
			NormalTask task = (NormalTask) fixture.named().getImpl();
			try (var window = GuiProjectWindow.open(fixture.project())) {
				fitDesktop(window);
				Robot robot = window.robot();
				SpreadSheet sheet = onEdt(() -> window.manager().getCurrentFrame().getActiveSpreadSheet());
				int row = onEdt(() -> sheet.taskNodeToViewRow(fixture.named()));
				clickCell(robot, sheet, row, 1);
				clickCommand(window, "RibbonPercentComplete50");
				GuiAcceptanceSupport.await(() -> task.getPercentComplete() == .5D, "first actual edit missing");
				clickCommand(window, "RibbonPercentComplete100");
				GuiAcceptanceSupport.await(() -> task.getPercentComplete() == 1D, "second actual edit missing");

				var undo = qat(window, "microproject.ribbon.controlMenuButton.RibbonTopBarUndo");
				var redo = qat(window, "microproject.ribbon.controlMenuButton.RibbonTopBarRedo");
				assertEquals(onEdt(() -> qatOnEdt(window, "RibbonTopBarRedo").isEnabled()), onEdt(redo::isEnabled));
				assertTrue(onEdt(() -> qatOnEdt(window, "microproject.ribbon.controlMenuButton.RibbonTopBarSaveProject") == null));
				WindowAcceptanceAssertions.clickComponent(robot, undo);
				var opened = historyPopup(undo);
				assertTrue(onEdt(() -> opened.getComponentCount() >= 2), "expected both real edits in Undo history");
				WindowAcceptanceAssertions.clickComponent(robot, undo);
				noMenu();
				assertEquals(1D, onEdt(task::getPercentComplete));

				// Reach the live arrow by keyboard. Escape must not require a pointer click to open it again.
				var search = onEdt(() -> UiComponentWalker.flatten(window.window()).stream()
					.filter(c -> c.isShowing() && "officeChromeSearchField".equals(c.getName())).findFirst().orElseThrow());
				WindowAcceptanceAssertions.clickComponent(robot, search);
				GuiAcceptanceSupport.await(search::isFocusOwner, "start keyboard traversal in the search field");
				var input = (javax.swing.JTextField) search;
				String initialSearch = onEdt(input::getText);
				key(robot, KeyEvent.VK_7);
				GuiAcceptanceSupport.await(() -> input.isFocusOwner() && input.getText().length() == initialSearch.length() + 1,
					"one key must reach title search without reactivating the task editor");
				key(robot, KeyEvent.VK_BACK_SPACE);
				GuiAcceptanceSupport.await(() -> initialSearch.equals(input.getText()), "restore the search before traversal");
				assertEquals(1D, onEdt(task::getPercentComplete));
				robot.keyPress(KeyEvent.VK_SHIFT);
				try {
					for (int i = 0; i < 12 && !onEdt(undo::isFocusOwner); i++) {
						key(robot, KeyEvent.VK_TAB);
						robot.waitForIdle();
					}
				} finally { robot.keyRelease(KeyEvent.VK_SHIFT); }
				assertTrue(onEdt(undo::isFocusOwner), "Shift+Tab from search must reach the Undo menu opener");
				key(robot, KeyEvent.VK_SPACE);
				historyPopup(undo);
				key(robot, KeyEvent.VK_ESCAPE);
				noMenu();
				key(robot, KeyEvent.VK_SPACE);
				historyPopup(undo);
				clickCell(robot, sheet, row, 1);
				noMenu();
				assertEquals(1D, onEdt(task::getPercentComplete));

				WindowAcceptanceAssertions.clickComponent(robot, undo);
				var oldPopup = historyPopup(undo);
				ThemeManager.applyTheme(ThemeManager.isDark()); // rebuild the QAT while its history menu is open
				noMenu();
				assertTrue(onEdt(() -> !undo.isShowing() && !oldPopup.isShowing()));
				var freshUndo = qat(window, "microproject.ribbon.controlMenuButton.RibbonTopBarUndo");
				WindowAcceptanceAssertions.clickComponent(robot, freshUndo);
				var fresh = historyPopup(freshUndo);
				assertTrue(oldPopup != fresh, "a rebuilt toolbar owns its own history popup");
				WindowAcceptanceAssertions.clickComponent(robot, onEdt(() -> (JMenuItem) fresh.getComponent(1)));
				GuiAcceptanceSupport.await(() -> task.getPercentComplete() == 0D, "second Undo entry must undo both edits");

				var freshRedo = qat(window, "microproject.ribbon.controlMenuButton.RibbonTopBarRedo");
				WindowAcceptanceAssertions.clickComponent(robot, freshRedo);
				var forward = historyPopup(freshRedo);
				WindowAcceptanceAssertions.clickComponent(robot, onEdt(() -> (JMenuItem) forward.getComponent(1)));
				GuiAcceptanceSupport.await(() -> task.getPercentComplete() == 1D, "second Redo entry must redo both edits");
				WindowAcceptanceAssertions.clickComponent(robot, qat(window, "RibbonTopBarUndo"));
				GuiAcceptanceSupport.await(() -> task.getPercentComplete() == .5D, "Undo body performs just one step");
				WindowAcceptanceAssertions.clickComponent(robot, qat(window, "RibbonTopBarRedo"));
				GuiAcceptanceSupport.await(() -> task.getPercentComplete() == 1D, "Redo body performs just one step");
				assertEquals(onEdt(() -> qatOnEdt(window, "RibbonTopBarRedo").isEnabled()), onEdt(freshRedo::isEnabled));
				if (onEdt(freshRedo::isEnabled)) WindowAcceptanceAssertions.clickComponent(robot, freshRedo);
				else WindowAcceptanceAssertions.clickDisabledComponent(robot, freshRedo);
				noMenu();
				assertEquals(1D, onEdt(task::getPercentComplete));
			}
		} finally {
			if (previous == null) prefs.remove("ribbonQuickAccessCommands"); else prefs.put("ribbonQuickAccessCommands", previous);
			if (visible == null) prefs.remove("ribbonQuickAccessVisible"); else prefs.put("ribbonQuickAccessVisible", visible);
		}
	}

	@Test
	void quickAccessHistoryRejectsQueuedSelectionsAfterHistoryOrDocumentChanges() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		var prefs = java.util.prefs.Preferences.userNodeForPackage(RibbonDisplayPreferences.class);
		String previous = prefs.get("ribbonQuickAccessCommands", null);
		String visible = prefs.get("ribbonQuickAccessVisible", null);
		try {
			RibbonDisplayPreferences.resetQuickAccessCommands();
			RibbonDisplayPreferences.saveQuickAccessVisible(true);
			Fixture a = newFixture(), b = newFixture();
			b.project().setName("Other progress project");
			NormalTask taskA = (NormalTask) a.named().getImpl(), taskB = (NormalTask) b.named().getImpl();
			try (var window = GuiProjectWindow.open(a.project())) {
				fitDesktop(window);
				Robot robot = window.robot();
				var manager = window.manager();
				var frameA = onEdt(manager::getCurrentFrame);
				var frameB = onEdt(() -> {
					ProjectFactory.getInstance().addProject(b.project(), false, false);
					return manager.addProjectFrame(b.project());
				});
				assertTrue(frameA != frameB);
				activate(window, frameB);
				selectNamedTask(window, b);
				clickCommand(robot, onEdt(() -> SwingUtilities.getWindowAncestor(frameB)), "RibbonPercentComplete50");
				GuiAcceptanceSupport.await(() -> taskB.getPercentComplete() == .5D, "B must have a real Undo step");

				activate(window, frameA);
				selectNamedTask(window, a);
				clickCommand(window, "RibbonPercentComplete50");
				GuiAcceptanceSupport.await(() -> taskA.getPercentComplete() == .5D, "A must have a real Undo step");
				var undo = qat(window, "microproject.ribbon.controlMenuButton.RibbonTopBarUndo");
				WindowAcceptanceAssertions.clickComponent(robot, undo);
				var popupA = historyPopup(undo);
				var crossDocument = onEdt(() -> (JMenuItem) popupA.getComponent(0));
				assertEquals(onEdt(() -> frameA.getUndoController().getUndoName()),
					onEdt(() -> frameB.getUndoController().getUndoName()), "same names must not stand in for document identity");
				key(robot, KeyEvent.VK_ESCAPE);
				noMenu();
				// Simulate an action queued from the real displayed item before a document switch.
				onEdt(() -> {
					manager.activateDocumentWindow(frameB);
					assertTrue(manager.getCurrentFrame() == frameB);
					crossDocument.doClick(0);
					return null;
				});
				double bAfterStale = onEdt(taskB::getPercentComplete);

				activate(window, frameA);
				assertEquals(.5D, onEdt(taskA::getPercentComplete));
				onEdt(() -> { crossDocument.doClick(0); return null; });
				double aAfterRoundTrip = onEdt(taskA::getPercentComplete);

				selectNamedTask(window, a);
				clickCommand(window, "RibbonPercentComplete100");
				GuiAcceptanceSupport.await(() -> taskA.getPercentComplete() == 1D, "A needs a fresh history entry");
				WindowAcceptanceAssertions.clickComponent(robot, undo);
				var popupBeforeEdit = historyPopup(undo);
				var staleAfterEdit = onEdt(() -> (JMenuItem) popupBeforeEdit.getComponent(0));
				key(robot, KeyEvent.VK_ESCAPE);
				noMenu();
				clickCommand(window, "RibbonPercentComplete50");
				GuiAcceptanceSupport.await(() -> taskA.getPercentComplete() == .5D, "same-doc intervening edit must be applied");
				onEdt(() -> { staleAfterEdit.doClick(0); return null; });
				double aAfterEdit = onEdt(taskA::getPercentComplete);

				org.junit.jupiter.api.Assertions.assertAll(
					() -> assertEquals(.5D, bAfterStale, "an A item must not undo B at the same index"),
					() -> assertEquals(.5D, aAfterRoundTrip, "A→B→A must invalidate the old item"),
					() -> assertEquals(.5D, aAfterEdit, "an intervening edit must invalidate the previously displayed step"));
			}
		} finally {
			if (previous == null) prefs.remove("ribbonQuickAccessCommands"); else prefs.put("ribbonQuickAccessCommands", previous);
			if (visible == null) prefs.remove("ribbonQuickAccessVisible"); else prefs.put("ribbonQuickAccessVisible", visible);
		}
	}

	private static void activate(GuiProjectWindow window, DocumentFrame frame) throws Exception {
		var nativeWindow = onEdt(() -> {
			var owner = SwingUtilities.getWindowAncestor(frame);
			owner.setBounds(window.window().getBounds());
			owner.toFront();
			owner.requestFocus();
			window.manager().activateDocumentWindow(frame);
			return owner;
		});
		GuiAcceptanceSupport.await(() -> nativeWindow.isActive() && window.manager().getCurrentFrame() == frame,
			"expected the document window to receive physical input");
	}

	private static void selectNamedTask(GuiProjectWindow window, Fixture fixture) throws Exception {
		SpreadSheet sheet = onEdt(() -> window.manager().getCurrentFrame().getActiveSpreadSheet());
		int row = onEdt(() -> sheet.taskNodeToViewRow(fixture.named()));
		clickCell(window.robot(), sheet, row, 1);
	}

	private static AbstractButton qat(GuiProjectWindow window, String name) throws Exception {
		var button = onEdt(() -> qatOnEdt(window, name));
		assertNotNull(button, () -> "no visible Quick Access control " + name);
		return button;
	}

	private static AbstractButton qatOnEdt(GuiProjectWindow window, String name) {
		return UiComponentWalker.flatten(window.window()).stream()
			.filter(c -> c.isShowing() && "officeChromeQuickAccessCommands".equals(c.getName()))
			.flatMap(c -> UiComponentWalker.flatten(c).stream()).filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast).filter(b -> b.isShowing() && name.equals(b.getName())).findFirst().orElse(null);
	}

	private static JPopupMenu historyPopup(AbstractButton owner) throws Exception {
		GuiAcceptanceSupport.await(() -> activeHistory(owner) != null, "no showing history for " + owner.getName());
		return onEdt(() -> activeHistory(owner));
	}

	private static JPopupMenu activeHistory(AbstractButton owner) {
		for (var element : MenuSelectionManager.defaultManager().getSelectedPath())
			if (element instanceof JPopupMenu menu && menu.isShowing() && menu.getInvoker() == owner) return menu;
		return null;
	}

	private static void noMenu() throws Exception {
		GuiAcceptanceSupport.await(() -> MenuSelectionManager.defaultManager().getSelectedPath().length == 0,
			"no menu should remain active");
	}

	/** #3357: Actual Finish typed or pasted in the task table is taken back completely by Ctrl+Z. */
	@Test
	void robotUndoesActualFinishEnteredInTheTaskTable() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		var clipboard = java.awt.Toolkit.getDefaultToolkit().getSystemClipboard();
		var previousClipboard = clipboard.getContents(null);
		Fixture fixture = newFixture();
		NormalTask task = (NormalTask) fixture.named().getImpl();
		NormalTask successor = (NormalTask) fixture.unassigned().getImpl();
		DependencyService.getInstance().newDependency(task, successor, DependencyType.Kind.FS.code(), 0L, this);
		fixture.project().recalculate();
		fixture.project().getUndoController().discardAllEdits();
		try (var window = GuiProjectWindow.open(fixture.project())) {
			fitDesktop(window);
			Robot robot = window.robot();
			SpreadSheet sheet = onEdt(() -> window.manager().getCurrentFrame().getActiveSpreadSheet());
			int column = onEdt(() -> {
				SpreadSheetUtils.setFieldsAndContext(sheet, ((SpreadSheetModel) sheet.getModel()).getCache(),
					SpreadSheetCategories.taskSpreadsheetCategory, "Spreadsheet.Task.tracking", true);
				SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
				return sheet.convertColumnIndexToView(model.getModelColumnForField(Configuration.getFieldFromId("Field.actualFinish")));
			});
			int row = onEdt(() -> sheet.taskNodeToViewRow(fixture.named()));
			String typed = onEdt(() -> com.microproject.options.EditOption.getInstance().getDateFormat()
				.format(new java.util.Date(task.getEnd() + 24L * HOUR)));
			var gantt = onEdt(() -> UiComponentWalker.flatten(window.window()).stream()
				.filter(c -> c.isShowing() && c instanceof com.microproject.ui.view.gantt.Gantt)
				.map(javax.swing.JComponent.class::cast).findFirst().orElseThrow());
			// Cancel: nothing is entered and no history is recorded.
			Dates untouched = onEdt(() -> dates(task, successor));
			clickCell(robot, sheet, row, column);
			clipboard.setContents(new java.awt.datatransfer.StringSelection(typed), null);
			key(robot, KeyEvent.VK_F2);
			GuiAcceptanceSupport.await(() -> sheet.isEditing(), "F2 did not open the Actual Finish editor");
			historyKey(robot, KeyEvent.VK_A);
			historyKey(robot, KeyEvent.VK_V);
			key(robot, KeyEvent.VK_ESCAPE);
			robot.waitForIdle();
			// A date editor may spend the first Escape on its calendar drop-down.
			if (onEdt(sheet::isEditing))
				key(robot, KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "Escape did not cancel the entry");
			assertEquals(untouched, onEdt(() -> dates(task, successor)));
			assertTrue(onEdt(() -> !fixture.project().getUndoController().canUndo()), "a cancelled entry records nothing");
			for (boolean cellEditor : new boolean[] { true, false }) {
				Dates original = onEdt(() -> dates(task, successor));
				String shown = onEdt(() -> String.valueOf(sheet.getValueAt(row, column)));
				clickCell(robot, sheet, row, column);
				int[] bars = paint(robot, gantt);
				clipboard.setContents(new java.awt.datatransfer.StringSelection(typed), null);
				if (cellEditor) {
					key(robot, KeyEvent.VK_F2);
					GuiAcceptanceSupport.await(() -> sheet.isEditing() && sheet.getEditorComponent() != null,
						"F2 did not open the Actual Finish editor");
					historyKey(robot, KeyEvent.VK_A);
					historyKey(robot, KeyEvent.VK_V);
					key(robot, KeyEvent.VK_ENTER);
				} else {
					historyKey(robot, KeyEvent.VK_V);
				}
				GuiAcceptanceSupport.await(() -> task.getPercentComplete() == 1D, "Actual Finish was not entered");
				Dates entered = onEdt(() -> dates(task, successor));
				assertTrue(entered.successorStart() > original.successorStart(), "the successor follows the finish");
				int[] moved = paint(robot, gantt);
				assertTrue(!java.util.Arrays.equals(bars, moved), "the Gantt chart shows the entry");
				historyKey(robot, KeyEvent.VK_Z);
				GuiAcceptanceSupport.await(() -> task.getPercentComplete() == 0D, "Ctrl+Z did not restore the task");
				assertEquals(original, onEdt(() -> dates(task, successor)));
				assertEquals(shown, onEdt(() -> String.valueOf(sheet.getValueAt(row, column))));
				org.junit.jupiter.api.Assertions.assertArrayEquals(bars, paint(robot, gantt),
					"Ctrl+Z redraws the Gantt chart without a click");
				historyKey(robot, KeyEvent.VK_Y);
				GuiAcceptanceSupport.await(() -> task.getPercentComplete() == 1D, "Ctrl+Y did not repeat the entry");
				assertEquals(entered, onEdt(() -> dates(task, successor)));
				historyKey(robot, KeyEvent.VK_Z);
				GuiAcceptanceSupport.await(() -> task.getPercentComplete() == 0D, "the second Ctrl+Z did not restore the task");
				assertEquals(original, onEdt(() -> dates(task, successor)));
			}
		} finally {
			if (previousClipboard != null) clipboard.setContents(previousClipboard, null);
		}
	}

	private static int[] paint(Robot robot, javax.swing.JComponent component) throws Exception {
		robot.waitForIdle();
		return onEdt(() -> {
			Rectangle visible = component.getVisibleRect();
			var image = new java.awt.image.BufferedImage(visible.width, visible.height,
				java.awt.image.BufferedImage.TYPE_INT_RGB);
			var graphics = image.createGraphics();
			graphics.translate(-visible.x, -visible.y);
			component.paint(graphics);
			graphics.dispose();
			return image.getRGB(0, 0, visible.width, visible.height, null, 0, visible.width);
		});
	}

	private static Dates dates(NormalTask task, NormalTask successor) {
		return new Dates(state(task), task.getEnd(), task.getActualFinish(), task.getDurationMillis(),
			successor.getStart(), successor.getEnd());
	}

	@Test
	void robotMatchesTaskSheetAndFixedRibbonWithNamedAndDefaultAssignments() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Fixture fixture = newFixture();
		try (var window = GuiProjectWindow.open(fixture.project())) {
			fitDesktop(window);
			SpreadSheet sheet = onEdt(() -> window.manager().getCurrentFrame().getActiveSpreadSheet());
			int percent = onEdt(() -> {
				SpreadSheetUtils.setFieldsAndContext(sheet, ((SpreadSheetModel) sheet.getModel()).getCache(),
					SpreadSheetCategories.taskSpreadsheetCategory, "Spreadsheet.Task.tracking", true);
				SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
				return sheet.convertColumnIndexToView(model.getModelColumnForField(Configuration.getFieldFromId("Field.percentComplete")));
			});
			assertTrue(percent >= 0, "tracking table must show Percent Complete");
			for (Node node : List.of(fixture.named(), fixture.unassigned())) {
				NormalTask task = (NormalTask) node.getImpl();
				int row = onEdt(() -> sheet.taskNodeToViewRow(node));
				State original = onEdt(() -> state(task));
				Robot robot = window.robot();
				clickCell(robot, sheet, row, percent);
				key(robot, KeyEvent.VK_F2);
				GuiAcceptanceSupport.await(() -> sheet.isEditing() && sheet.getEditorComponent() instanceof JTextComponent field
					&& field.isFocusOwner(), "physical F2 did not focus the progress editor");
				robot.keyPress(KeyEvent.VK_CONTROL);
				key(robot, KeyEvent.VK_A);
				robot.keyRelease(KeyEvent.VK_CONTROL);
				robot.waitForIdle();
				assertEquals(onEdt(() -> ((JTextComponent) sheet.getEditorComponent()).getText()),
					onEdt(() -> ((JTextComponent) sheet.getEditorComponent()).getSelectedText()),
					"physical Ctrl+A must select the existing percentage before replacement");
				key(robot, KeyEvent.VK_5);
				key(robot, KeyEvent.VK_0);
				robot.waitForIdle();
				assertEquals("50", onEdt(() -> ((JTextComponent) sheet.getEditorComponent()).getText()));
				key(robot, KeyEvent.VK_ENTER);
				GuiAcceptanceSupport.await(() -> task.getActualWork(null) == 8L * HOUR, "physical table progress did not commit");
				State fromTable = onEdt(() -> state(task));
				assertEquals(0.5D, fromTable.fraction(), 1e-9D);
				assertEquals(8L * HOUR, fromTable.remaining());
				assertEquals(16L * HOUR, fromTable.work());

				// Observe the edited cell on the desktop; do not click a ribbon or transfer focus
				// between the edit and keyboard history. A correct model alone can hide stale text.
				Point pointer = java.awt.MouseInfo.getPointerInfo().getLocation();
				int half = percentTextWidth(robot, sheet, row, percent);
				historyKey(robot, KeyEvent.VK_Z);
				GuiAcceptanceSupport.await(() -> task.getPercentComplete() == 0D, "task-table Ctrl+Z did not restore progress");
				assertEquals(original, onEdt(() -> state(task)));
				int zero = percentTextWidth(robot, sheet, row, percent);
				assertTrue(half >= zero + 3, "Ctrl+Z must remove the extra digit in 50% without a click: 50%="
					+ half + " px, 0%=" + zero + " px");
				historyKey(robot, KeyEvent.VK_Y);
				GuiAcceptanceSupport.await(() -> task.getActualWork(null) == 8L * HOUR, "task-table Ctrl+Y did not restore 50%");
				assertEquals(fromTable, onEdt(() -> state(task)));
				int redone = percentTextWidth(robot, sheet, row, percent);
				assertTrue(Math.abs(redone - half) <= 2 && redone >= zero + 3,
					"Ctrl+Y must paint the extra digit again: before=" + half + ", zero=" + zero + ", Redo=" + redone);
				historyKey(robot, KeyEvent.VK_Z);
				GuiAcceptanceSupport.await(() -> task.getPercentComplete() == 0D, "one more Ctrl+Z must return to zero");
				int undone = percentTextWidth(robot, sheet, row, percent);
				assertTrue(Math.abs(undone - zero) <= 2 && redone >= undone + 3,
					"second Undo must remove that digit again: first zero=" + zero + ", second zero=" + undone);
				assertEquals(pointer, java.awt.MouseInfo.getPointerInfo().getLocation(), "mouse must stay still during keyboard history");
				clickCell(robot, sheet, row, 1);
				clickCommand(window, "RibbonPercentComplete50");
				GuiAcceptanceSupport.await(() -> task.getActualWork(null) == 8L * HOUR, "physical fixed Ribbon command did not commit");
				assertEquals(fromTable, onEdt(() -> state(task)));
				assertEquals(List.of(task.getUniqueId()), window.manager().getLastRibbonCommandResult().affectedTaskIds());

				clickCommand(window, "RibbonTopBarUndo");
				GuiAcceptanceSupport.await(() -> task.getPercentComplete() == 0D, "Ribbon Undo did not restore progress");
				assertEquals(original, onEdt(() -> state(task)));
				clickCommand(window, "RibbonTopBarRedo");
				GuiAcceptanceSupport.await(() -> task.getActualWork(null) == 8L * HOUR, "Ribbon Redo did not restore real progress");
				assertEquals(fromTable, onEdt(() -> state(task)));
			}

			Path file = files.resolve("progress.mpo");
			MpoFileImporter writer = new MpoFileImporter();
			writer.setProject(fixture.project());
			writer.setFileName(file.toString());
			writer.exportFile();
			MpoFileImporter reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			reader.setFileName(file.toString());
			reader.importFile();
			assertEquals(2L, reader.getProject().getTasks().stream().filter(NormalTask.class::isInstance)
				.map(NormalTask.class::cast).filter(task -> task.getName().endsWith("progress"))
				.filter(task -> state(task).actual() == 8L * HOUR && state(task).remaining() == 8L * HOUR
					&& state(task).work() == 16L * HOUR).count(), "both actual workloads must survive native reopen");
		}
	}

	@Test
	void robotUndoWarnsAndDoesNotReplayANewerAssignmentSetting() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Fixture fixture = newFixture();
		NormalTask named = (NormalTask) fixture.named().getImpl();
		NormalTask unassigned = (NormalTask) fixture.unassigned().getImpl();
		boolean oldClient = Environment.isClientSide();
		boolean oldBatch = Environment.isBatchMode();
		// The direct window fixture does not run StartupFactory.
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		Alert.setPresenter(new SwingAlertPresenter());
		try (var window = GuiProjectWindow.open(fixture.project())) {
			fitDesktop(window);
			SpreadSheet sheet = onEdt(() -> window.manager().getCurrentFrame().getActiveSpreadSheet());
			int first = onEdt(() -> sheet.taskNodeToViewRow(fixture.named()));
			int second = onEdt(() -> sheet.taskNodeToViewRow(fixture.unassigned()));
			Robot robot = window.robot();
			clickCell(robot, sheet, first, 1);
			robot.keyPress(KeyEvent.VK_SHIFT);
			try { clickCell(robot, sheet, second, 1); }
			finally { robot.keyRelease(KeyEvent.VK_SHIFT); }
			assertEquals(2, onEdt(sheet::getSelectedRowCount));
			clickCommand(window, "RibbonPercentComplete50");
			GuiAcceptanceSupport.await(() -> named.getActualWork(null) == 8L * HOUR
				&& unassigned.getActualWork(null) == 8L * HOUR, "both selected tasks must reach actual 50%");
			assertEquals(RibbonCommandResult.Status.CHANGED, window.manager().getLastRibbonCommandResult().status());

			Assignment assignment = (Assignment) named.getAssignments().getFirst();
			// An independently committed assignment edit must stay outside the earlier progress history.
			onEdt(() -> { assignment.setCostRateIndex(1); return null; });
			clickCommand(window, "RibbonTopBarUndo");
			String expected = Messages.getString("Message.progressHistoryKeptNewerEdits");
			GuiAcceptanceSupport.await(() -> dialogWithText(expected) != null, "localized Undo warning did not appear");
			JDialog warning = dialogWithText(expected);
			assertNotNull(warning);
			assertEquals(1, assignment.getCostRateIndex());
			assertEquals(8L * HOUR, named.getActualWork(null));
			assertEquals(0L, unassigned.getActualWork(null));
			key(robot, KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> !warning.isShowing(), "physical dismissal did not close the warning");
			window.activate();
			clickCommand(window, "RibbonTopBarRedo");
			GuiAcceptanceSupport.await(() -> unassigned.getActualWork(null) == 8L * HOUR, "eligible task did not return on Redo");
			assertEquals(1, assignment.getCostRateIndex());
			assertEquals(8L * HOUR, named.getActualWork(null));
		} finally {
			Environment.setClientSide(oldClient);
			Environment.setBatchMode(oldBatch);
		}
	}

	private static void fitDesktop(GuiProjectWindow window) throws Exception {
		onEdt(() -> {
			window.window().setAlwaysOnTop(false);
			window.window().setBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
			return null;
		});
		window.activate();
		GuiAcceptanceSupport.awaitLaidOut(window.window(), "main project window did not finish layout");
	}

	private static void historyKey(Robot robot, int keyCode) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		try { key(robot, keyCode); }
		finally { robot.keyRelease(KeyEvent.VK_CONTROL); }
		robot.waitForIdle();
	}

	private static int percentTextWidth(Robot robot, SpreadSheet sheet, int row, int column) throws Exception {
		robot.waitForIdle();
		Rectangle screen = onEdt(() -> {
			Rectangle cell = sheet.getCellRect(row, column, false);
			cell.grow(-3, -2); // exclude both borders and the keyboard focus outline
			assertTrue(sheet.getVisibleRect().contains(cell), "progress text must be fully visible");
			Point origin = sheet.getLocationOnScreen();
			cell.translate(origin.x, origin.y);
			return cell;
		});
		var image = robot.createScreenCapture(screen);
		// Font antialiasing and cell focus can move glyphs horizontally by two pixels.
		// Measure their horizontal extent, not their absolute position or exact subpixel ink.
		int left = screen.width;
		int right = -1;
		for (int y = 0; y < screen.height; y++) for (int x = 0; x < screen.width; x++) {
			int rgb = image.getRGB(x, y);
			if (((rgb >> 16) & 255) + ((rgb >> 8) & 255) + (rgb & 255) < 384) {
				left = Math.min(left, x);
				right = Math.max(right, x);
			}
		}
		assertTrue(right >= left, "the rendered percent must contain text");
		return right - left + 1;
	}

	private static void clickCommand(GuiProjectWindow window, String command) throws Exception {
		clickCommand(window.robot(), window.window(), command);
	}

	private static void clickCommand(Robot robot, Window root, String command) throws Exception {
		var button = RibbonGuiSupport.findVisibleOrExpand(robot, root, command);
		GuiAcceptanceSupport.await(button::isEnabled, "command is disabled: " + command);
		WindowAcceptanceAssertions.clickComponent(robot, button);
	}

	private static void clickCell(Robot robot, SpreadSheet sheet, int row, int column) throws Exception {
		assertTrue(row >= 0, "fixture row is off the sheet projection");
		Point point = onEdt(() -> {
			Rectangle cell = sheet.getCellRect(row, column, true);
			sheet.scrollRectToVisible(cell);
			Rectangle visible = cell.intersection(sheet.getVisibleRect());
			assertTrue(visible.width > 4 && visible.height > 4, "fixture cell is not visible");
			Point origin = sheet.getLocationOnScreen();
			return new Point(origin.x + visible.x + visible.width / 2, origin.y + visible.y + visible.height / 2);
		});
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private static JDialog dialogWithText(String text) {
		for (Window window : Window.getWindows())
			if (window instanceof JDialog dialog && dialog.isShowing() && containsText(dialog, text)) return dialog;
		return null;
	}

	private static boolean containsText(Container container, String text) {
		for (Component child : container.getComponents()) {
			if (child instanceof JOptionPane pane && text.equals(pane.getMessage())) return true;
			if (child instanceof Container nested && containsText(nested, text)) return true;
		}
		return false;
	}

	private static Fixture newFixture() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("progress GUI", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStartDate(DateTime.calendarInstance(2030, Calendar.MARCH, 11).getTimeInMillis());
		Node named = addTask(project, "Named progress");
		Node unassigned = addTask(project, "Unassigned progress");
		AssignmentService.getInstance().newAssignment((NormalTask) named.getImpl(), pool.createScriptedResource(),
			1D, 0L, TaskPercentProgressGuiAcceptanceTest.class);
		project.recalculate();
		return new Fixture(project, named, unassigned);
	}

	private static Node addTask(Project project, String name) {
		Node node = project.createLocalTaskNode(null);
		NormalTask task = (NormalTask) node.getImpl();
		task.setName(name);
		task.setDuration(16L * HOUR);
		return node;
	}

	private static State state(NormalTask task) {
		Assignment assignment = (Assignment) task.getAssignments().getFirst();
		return new State(task.getPercentComplete(), assignment.getPercentComplete(), task.getActualStart(),
			assignment.getActualStart(), task.getStop(), assignment.getStop(), Duration.millis(task.getActualDuration()),
			assignment.getActualWork(null), assignment.getRemainingWork(), assignment.getWork(null));
	}

	private static void key(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
	}

	private static <T> T onEdt(Callable<T> action) throws Exception {
		FutureTask<T> task = new FutureTask<>(action);
		SwingUtilities.invokeAndWait(task);
		return task.get();
	}

	private record Fixture(Project project, Node named, Node unassigned) { }
	private record Dates(State progress, long end, long actualFinish, long duration, long successorStart,
			long successorEnd) { }
	private record State(double fraction, double assignmentFraction, long start, long assignmentStart, long stop,
			long assignmentStop, long actualDuration, long actual, long remaining, long work) { }
}

/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.InputMethodEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.undo.DataFactoryUndoController;

/** What a user has typed in a cell or a dialog is what gets saved, and the keys that end an entry move on. */
class CellInputGuiAcceptanceTest {

	@Test
	void savingDuringACellEditWritesTheShownEntry(@TempDir Path folder) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Path file = folder.resolve("cell-input.mpo");
		Project project = project();
		project.setFileName(file.toString());
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			Robot robot = app.robot();
			SpreadSheet sheet = sheet(app);
			int name = column(sheet, "Field.name");
			editCell(robot, sheet, 1, name);
			type(robot, KeyEvent.VK_B);
			type(robot, KeyEvent.VK_ENTER);
			editCell(robot, sheet, 0, name);
			type(robot, KeyEvent.VK_A);
			chord(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_S);
			awaitSaved(app, project, file);

			assertEquals("a", firstTask(project).getName(), "the shown entry was not committed by the save");
			try (var in = Files.newInputStream(file)) {
				var names = new MpoFileImporter().loadProject(in).getTasks().stream()
					.map(task -> ((Task) task).getName()).toList();
				assertEquals(true, names.containsAll(java.util.List.of("a", "b")), "the saved file has " + names);
			}
			editCell(robot, sheet, 0, name);
			inputMethod(focusedText(), "\u4fdd\u5b58", 2);
			chord(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_S);
			GuiAcceptanceSupport.await(() -> "\u4fdd\u5b58".equals(firstTask(project).getName()),
				"Ctrl+S did not commit the Japanese entry");
			awaitSaved(app, project, file);
			try (var in = Files.newInputStream(file)) {
				var names = new MpoFileImporter().loadProject(in).getTasks().stream()
					.map(task -> ((Task) task).getName()).toList();
				assertEquals(true, names.containsAll(java.util.List.of("\u4fdd\u5b58", "b")), "the saved file has " + names);
			}
		}
	}

	@Test
	void theSaveButtonWritesConfirmedInputMethodTextAndWaitsForUnconfirmedText(@TempDir Path folder) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Path file = folder.resolve("cell-input-ime.mpo");
		Project project = project();
		project.setFileName(file.toString());
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			Robot robot = app.robot();
			SpreadSheet sheet = sheet(app);
			// Begin with an actual clean saved document. The open editor, not an unrelated
			// dirty flag, must enable the Save command.
			assertTrue(onEdt(() -> { project.setDirty(true); return app.manager().saveLocalProject(false); }));
			awaitSaved(app, project, file);
			byte[] originalBytes = Files.readAllBytes(file);
			boolean couldUndo = onEdt(() -> project.getUndoController().canUndo());
			boolean couldRedo = onEdt(() -> project.getUndoController().canRedo());
			assertFalse(onEdt(() -> saveButton(app).isEnabled()), "clean document unexpectedly offers Save");
			int name = column(sheet, "Field.name");
			editCell(robot, sheet, 0, name);
			JTextComponent editor = onEdt(() -> (JTextComponent) java.awt.KeyboardFocusManager
				.getCurrentKeyboardFocusManager().getFocusOwner());
			inputMethod(editor, "\u307b\u305e\u3093", 0);
			clickSaveButton(app);
			awaitSaveIdle(app);
			assertArrayEquals(originalBytes, Files.readAllBytes(file), "unconfirmed input changed the saved file");
			assertEquals("Original", firstTask(project).getName(), "unconfirmed input reached the model");
			assertFalse(onEdt(project::needsSaving), "unconfirmed input marked the model dirty");
			assertEquals(couldUndo, onEdt(() -> project.getUndoController().canUndo()), "preedit created an Undo change");
			assertEquals(couldRedo, onEdt(() -> project.getUndoController().canRedo()), "preedit changed Redo history");
			awaitEditing(sheet, 0, name, "the composing editor was closed");

			inputMethod(editor, "\u4fdd\u5b58", 2);
			clickSaveButton(app);
			awaitSaved(app, project, file);
			assertEquals("\u4fdd\u5b58", firstTask(project).getName());
			assertFalse(onEdt(sheet::isEditing), "successful save left the entry open");
			try (var in = Files.newInputStream(file)) {
				assertEquals("\u4fdd\u5b58", firstTask(new MpoFileImporter().loadProject(in)).getName());
			}
			assertTrue(onEdt(() -> project.getUndoController().canUndo()), "save lost the entry's Undo");
			onEdt(() -> { project.getUndoController().undo(); return null; });
			assertEquals("Original", firstTask(project).getName());
			onEdt(() -> { project.getUndoController().redo(); return null; });
			assertEquals("\u4fdd\u5b58", firstTask(project).getName());
		}
	}

	@Test
	void tabAndShiftTabCommitTheEntryAndEditTheNeighbouringCell() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Project project = project();
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			Robot robot = app.robot();
			SpreadSheet sheet = sheet(app);
			int name = column(sheet, "Field.name");
			editCell(robot, sheet, 0, name);
			type(robot, KeyEvent.VK_A);
			type(robot, KeyEvent.VK_TAB);
			int next = nextEditable(sheet, 0, name, 1);
			awaitEditing(sheet, 0, next, "Tab did not edit the next cell");
			assertEquals("a", firstTask(project).getName(), "Tab did not commit the entry");

			chord(robot, KeyEvent.VK_SHIFT, KeyEvent.VK_TAB);
			awaitEditing(sheet, 0, name, "Shift+Tab did not edit the previous cell");
			assertEquals("a", firstTask(project).getName(), "moving on without typing must keep the value");
			type(robot, KeyEvent.VK_ESCAPE);
		}
	}

	@Test
	void taskInformationKeepsUnconfirmedInputMethodTextOutOfTheTask(@TempDir Path folder) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Project project = project();
		Path file = folder.resolve("cell-input-dialog.mpo");
		project.setFileName(file.toString());
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			Robot robot = app.robot();
			assertTrue(onEdt(() -> { project.setDirty(true); return app.manager().saveLocalProject(false); }));
			awaitSaved(app, project, file);
			onEdt(() -> { project.getUndoController().discardAllEdits(); return null; });
			long revision = onEdt(() -> project.getMutationState().revision());
			SpreadSheet sheet = sheet(app);
			Dialog dialog = openInformation(app, sheet, column(sheet, "Field.name"));
			JTextComponent name = onEdt(() -> UiComponentWalker.flatten(dialog).stream()
				.filter(JTextComponent.class::isInstance).map(JTextComponent.class::cast)
				.filter(text -> text.isShowing() && "Original".equals(text.getText())).findFirst().orElseThrow());
			click(robot, name);
			inputMethod(name, "\u307b\u305e\u3093", 0);
			assertEquals("\u307b\u305e\u3093", onEdt(name::getText));
			// Deliver ordinary production refresh and selection events during composition.
			// The original owner remains the only target of the eventual confirmation.
			var fields = (com.microproject.ui.dialog.FieldDialog) dialog;
			onEdt(() -> {
				var event = com.microproject.document.ObjectEvent.getInstance(this, firstTask(project),
					com.microproject.document.ObjectEvent.UPDATE, null);
				fields.objectChanged(event);
				var model = (SpreadSheetModel) sheet.getModel();
				var second = java.util.stream.IntStream.range(0, sheet.getRowCount())
					.mapToObj(model::getNodeForDisplayRow)
					.filter(node -> node != null && node.getImpl() instanceof Task task && "Second".equals(task.getName()))
					.findFirst().orElseThrow();
				fields.selectionChanged(new com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeEvent(
					sheet, 0, java.util.List.of(second), second, sheet.getSpreadSheetCategory()));
				return null;
			});
			assertEquals("\u307b\u305e\u3093", onEdt(name::getText), "refresh/selection discarded the composing draft");
			assertTrue(onEdt(fields::hasUnconfirmedInput));
			type(robot, KeyEvent.VK_TAB);
			assertEquals("Original", firstTask(project).getName(), "Tab applied unconfirmed text");
			assertEquals(name, focusedText(), "Tab left the composing field");
			JTextComponent other = onEdt(() -> UiComponentWalker.flatten(dialog).stream()
				.filter(JTextComponent.class::isInstance).map(JTextComponent.class::cast)
				.filter(text -> text != name && text.isShowing() && text.isEditable() && text.isEnabled())
				.findFirst().orElseThrow());
			click(robot, other);
			assertEquals("Original", firstTask(project).getName(), "a click applied unconfirmed text");
			assertEquals(name, focusedText(), "a click left the composing field");
			// A cancelled composition leaves nothing behind.
			continueInputMethod(name, "", 0);
			GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> "Original".equals(name.getText())), "cancel did not restore the prior text");
			type(robot, KeyEvent.VK_TAB);
			assertTrue(onEdt(() -> java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() != name),
				"Tab must work after cancellation");
			assertEquals("Original", firstTask(project).getName());
			assertFalse(onEdt(project::needsSaving), "cancel marked the project dirty");
			assertFalse(onEdt(fields::hasUnconfirmedInput), "cancel left pending dialog input");
			assertFalse(onEdt(() -> project.getUndoController().canUndo()), "cancel added history");
			assertEquals(revision, onEdt(() -> project.getMutationState().revision()));
			click(robot, name);
			inputMethod(name, "\u307b\u305e\u3093", 0);
			clickButton(robot, dialog, "ButtonText.OK");
			assertEquals("Original", firstTask(project).getName(), "OK applied unconfirmed text");
			assertEquals(true, onEdt(dialog::isShowing), "OK closed the dialog over unconfirmed text");

			assertFalse(onEdt(project::needsSaving), "unconfirmed OK marked the project dirty");
			assertFalse(onEdt(() -> project.getUndoController().canUndo()), "unconfirmed OK added history");
			assertEquals(revision, onEdt(() -> project.getMutationState().revision()));
			continueInputMethod(name, "\u4fdd\u5b58", 2);
			clickButton(robot, dialog, "ButtonText.OK");
			GuiAcceptanceSupport.await(() -> !onEdtUnchecked(dialog::isShowing), "OK did not close the dialog");
			assertEquals("\u4fdd\u5b58", firstTask(project).getName(), "the confirmed text was not applied");
			assertTrue(project.getTasks().stream().anyMatch(task -> "Second".equals(task.getName())),
				"selection refresh wrote the other task");
			assertEquals(true, project.needsSaving(), "the confirmed text did not make the project dirty");
			assertEquals(true, onEdt(() -> app.manager().saveLocalProject(false)), "the save was refused");
			awaitSaved(app, project, file);
			try (var in = Files.newInputStream(file)) {
				assertEquals("\u4fdd\u5b58", firstTask(new MpoFileImporter().loadProject(in)).getName());
			}
			onEdt(() -> { project.getUndoController().undo(); return null; });
			assertEquals("Original", firstTask(project).getName(), "Undo did not restore the name");
			onEdt(() -> { project.getUndoController().redo(); return null; });
			assertEquals("\u4fdd\u5b58", firstTask(project).getName(), "Redo did not restore the name");
		}
	}

	@Test
	void savingKeepsAnInvalidEntryInItsEditorAndWritesNothing(@TempDir Path folder) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		for (String[] invalid : new String[][] { { "Field.duration", "abc" }, { "Field.start", "abc" } }) {
			Path file = folder.resolve(invalid[0] + ".mpo");
			Project project = project();
			project.setFileName(file.toString());
			try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
				Robot robot = app.robot();
				SpreadSheet sheet = sheet(app);
				int column = column(sheet, invalid[0]);
				editCell(robot, sheet, 0, column);
				for (char key : invalid[1].toCharArray()) type(robot, KeyEvent.getExtendedKeyCodeForChar(key));
				Boolean[] saved = new Boolean[1];
				// Not invokeAndWait: a rejected value may answer with a modal message.
				SwingUtilities.invokeLater(() -> saved[0] = app.manager().saveLocalProject(false));
				robot.delay(1500);
				dismissMessages();
				robot.delay(500);
				assertEquals(false, Files.exists(file), invalid[0] + ": an invalid entry was saved as done");
				assertEquals(Boolean.FALSE, saved[0], invalid[0] + ": the save was not refused");
				assertEquals(invalid[1], onEdt(() -> sheet.getEditorComponent() == null ? null
					: UiComponentWalker.flatten((Container) sheet.getEditorComponent()).stream()
						.filter(JTextComponent.class::isInstance).map(c -> ((JTextComponent) c).getText())
						.findFirst().orElse(null)), invalid[0] + ": the entry did not stay pending");
				onEdt(() -> { sheet.getCellEditor().cancelCellEditing(); return null; });
			}
		}
	}

	@Test
	void savingDuringAResourceCellEditWritesTheShownEntry(@TempDir Path folder) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Path file = folder.resolve("cell-input-resource.mpo");
		Project project = project();
		project.getResourcePool().createScriptedResource().setName("Resource");
		project.setFileName(file.toString());
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			Robot robot = app.robot();
			app.activate();
			onEdt(() -> {
				app.manager().getCurrentFrame().activateView(com.microproject.ui.menu.MenuActionConstants.ACTION_RESOURCES);
				return null;
			});
			GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> app.manager().getCurrentFrame().getActiveTopView() != null
				&& app.manager().getCurrentFrame().getActiveTopView().showsResources()), "no resource sheet");
			robot.delay(500);
			SpreadSheet sheet = sheet(app);
			editCell(robot, sheet, 0, column(sheet, "Field.name"));
			type(robot, KeyEvent.VK_A);
			chord(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_S);
			awaitSaved(app, project, file);
			try (var in = Files.newInputStream(file)) {
				var names = new MpoFileImporter().loadProject(in).getResourcePool().getResourceList().stream()
					.map(com.microproject.model.resource.Resource::getName).toList();
				assertEquals(true, names.contains("a"), "the saved file has the old resource name: " + names);
			}
		}
	}

	@Test
	void saveAsCloseAndQuitTreatTheOpenEntryAsSaveDoes(@TempDir Path folder) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Path file = folder.resolve("cell-input-routes.mpo");
		Project project = project();
		project.setFileName(file.toString());
		// Close removes a document the portfolio knows, as an opened file is.
		com.microproject.model.task.ProjectFactory.getInstance().addProject(project, false, false);
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			Robot robot = app.robot();
			SpreadSheet sheet = sheet(app);
			int name = column(sheet, "Field.name");
			editCell(robot, sheet, 0, name);
			JTextComponent editor = focusedText();
			inputMethod(editor, "\u307b\u305e\u3093", 0);
			assertEquals(false, onEdt(() -> app.manager().saveLocalProject(true)), "Save As took unconfirmed input");
			assertEquals(0, app.chooserFileNameCalls().get(), "Save As asked for a file over unconfirmed input");
			assertEquals(false, onEdt(() -> app.manager().finishDraftsBeforeExit()), "quit took unconfirmed input");
			SwingUtilities.invokeLater(() -> app.manager().documentClose.close(project));
			robot.delay(1000);
			assertEquals(false, anyMessageShown(), "close went on over unconfirmed input");
			assertEquals("Original", firstTask(project).getName(), "unconfirmed input reached the model");
			awaitEditing(sheet, 0, name, "the composing editor was closed");

			// Esc belongs to the composition, so the editor and its text stay.
			inputMethod(editor, "\u4fdd\u5b58", 2);
			assertEquals(true, onEdt(() -> app.manager().finishDraftsBeforeExit()), "quit refused a confirmed entry");
			assertEquals("\u4fdd\u5b58", firstTask(project).getName(), "quit did not take the confirmed entry");
			assertEquals(true, project.needsSaving(), "quit would not ask to save the entry");

			editCell(robot, sheet, 0, name);
			type(robot, KeyEvent.VK_A);
			var asked = new java.util.concurrent.atomic.AtomicBoolean();
			boolean clientSide = com.microproject.util.Environment.isClientSide();
			com.microproject.util.Environment.setClientSide(true);
			com.microproject.util.Alert.setPresenter((com.microproject.util.AlertPresenter) java.lang.reflect.Proxy
				.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { com.microproject.util.AlertPresenter.class },
					(proxy, method, arguments) -> {
						asked.set(true);
						return com.microproject.util.Alert.CANCEL_OPTION;
					}));
			try {
				onEdt(() -> { app.manager().documentClose.close(project); return null; });
				GuiAcceptanceSupport.await(asked::get, "close did not ask to save the entry");
				assertEquals("a", firstTask(project).getName(), "close did not take the confirmed entry");
			} finally {
				com.microproject.util.Alert.setPresenter(new SwingAlertPresenter());
				com.microproject.util.Environment.setClientSide(clientSide);
			}
		}
	}

	@Test
	void escapeWhileComposingKeepsTheDialogOpen() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Project project = project();
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			Robot robot = app.robot();
			SpreadSheet sheet = sheet(app);
			Dialog dialog = openInformation(app, sheet, column(sheet, "Field.name"));
			JTextComponent name = onEdt(() -> UiComponentWalker.flatten(dialog).stream()
				.filter(JTextComponent.class::isInstance).map(JTextComponent.class::cast)
				.filter(text -> text.isShowing() && "Original".equals(text.getText())).findFirst().orElseThrow());
			click(robot, name);
			inputMethod(name, "\u307b\u305e\u3093", 0);
			type(robot, KeyEvent.VK_ESCAPE);
			robot.delay(500);
			assertEquals(true, onEdt(dialog::isShowing), "Esc closed the dialog while composing");
			continueInputMethod(name, "\u4fdd\u5b58", 2);
			type(robot, KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> !onEdtUnchecked(dialog::isShowing), "Esc did not close the dialog");
			assertEquals("Original", firstTask(project).getName(), "Cancel applied the entry");
		}
	}

	@Test
	void assignmentNotesAreNotWrittenWhileComposing() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Project project = project();
		var resource = project.getResourcePool().createScriptedResource();
		var assignment = com.microproject.model.assignment.AssignmentService.getInstance()
			.newAssignment((NormalTask) firstTask(project), resource, 1.0, 0L, null);
		assignment.setNotes("Original");
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			Robot robot = app.robot();
			var found = new com.microproject.ui.dialog.AssignmentInformationDialog[1];
			SwingUtilities.invokeLater(() -> {
				found[0] = new com.microproject.ui.dialog.AssignmentInformationDialog(app.window(), assignment);
				found[0].pack();
				found[0].setVisible(true);
			});
			GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> found[0] != null && found[0].isShowing()), "no dialog");
			robot.delay(500);
			var dialog = found[0];
			JTextComponent notes = onEdt(() -> UiComponentWalker.flatten(dialog).stream()
				.filter(c -> "assignmentNotes".equals(c.getName())).map(JTextComponent.class::cast).findFirst().orElseThrow());
			click(robot, notes);
			inputMethod(notes, "\u307b\u305e\u3093", 0);
			onEdt(() -> { dialog.onOk(); return null; });
			assertEquals("Original", assignment.getNotes(), "direct OK wrote unconfirmed notes");
			assertTrue(onEdt(dialog::isShowing));
			clickButton(robot, dialog, "ButtonText.OK");
			assertEquals("Original", assignment.getNotes(), "OK wrote unconfirmed notes");
			assertEquals(true, onEdt(dialog::isShowing), "OK closed the dialog over unconfirmed notes");
			continueInputMethod(notes, "\u4fdd\u5b58", 2);
			clickButton(robot, dialog, "ButtonText.OK");
			GuiAcceptanceSupport.await(() -> !onEdtUnchecked(dialog::isShowing), "OK did not close the dialog");
			assertEquals("\u4fdd\u5b58", assignment.getNotes(), "the confirmed notes were not applied");
		}
	}

	private static JTextComponent focusedText() throws Exception {
		return onEdt(() -> (JTextComponent) java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner());
	}

	private static boolean messageShown() {
		for (Window window : Window.getWindows())
			if (window instanceof Dialog dialog && dialog.isShowing() && dialog.isModal()) return true;
		return false;
	}

	private static boolean anyMessageShown() throws Exception {
		return onEdt(CellInputGuiAcceptanceTest::messageShown);
	}

	private static void dismissMessages() throws Exception {
		onEdt(() -> {
			for (Window window : Window.getWindows())
				if (window instanceof Dialog dialog && dialog.isShowing() && dialog.isModal()) dialog.dispose();
			return null;
		});
	}

	private static Dialog openInformation(GuiProjectWindow app, SpreadSheet sheet, int column) throws Exception {
		Robot robot = app.robot();
		Point point = onEdt(() -> {
			Rectangle cell = sheet.getCellRect(0, column, true);
			Point origin = sheet.getLocationOnScreen();
			return new Point(origin.x + cell.x + cell.width / 2, origin.y + cell.y + cell.height / 2);
		});
		// Not a double click with the click that selected the cell a moment ago.
		robot.delay(600);
		click(robot, point);
		SwingUtilities.invokeLater(() -> app.manager().doInformationDialog(false));
		var found = new java.util.concurrent.atomic.AtomicReference<Dialog>();
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> {
			for (Window candidate : Window.getWindows())
				if (candidate instanceof Dialog dialog && dialog.isShowing() && dialog.isActive()) {
					found.set(dialog);
					return true;
				}
			return false;
		}), "the information dialog did not open");
		robot.waitForIdle();
		robot.delay(500);
		return found.get();
	}

	private static void clickButton(Robot robot, Dialog dialog, String textKey) throws Exception {
		click(robot, onEdt(() -> UiComponentWalker.flatten(dialog).stream().filter(JButton.class::isInstance)
			.map(JButton.class::cast)
			.filter(button -> button.isShowing() && Messages.getString(textKey).equals(button.getText()))
			.findFirst().orElseThrow()));
		robot.delay(500);
	}

	private static void click(Robot robot, Component component) throws Exception {
		click(robot, onEdt(() -> {
			Point origin = component.getLocationOnScreen();
			return new Point(origin.x + Math.min(10, component.getWidth() / 2), origin.y + component.getHeight() / 2);
		}));
	}

	private static void click(Robot robot, Point point) {
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private static void inputMethod(JTextComponent editor, String text, int committed) throws Exception {
		onEdt(() -> {
			editor.selectAll();
			editor.dispatchEvent(new InputMethodEvent(editor, InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
				new java.text.AttributedString(text).getIterator(), committed, null, null));
			return null;
		});
	}

	private static void continueInputMethod(JTextComponent editor, String text, int committed) throws Exception {
		onEdt(() -> {
			editor.dispatchEvent(new InputMethodEvent(editor, InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
				new java.text.AttributedString(text).getIterator(), committed, null, null));
			return null;
		});
	}

	private static AbstractButton saveButton(GuiProjectWindow app) {
		var bar = (Container) UiComponentWalker.flatten(app.window()).stream()
			.filter(component -> "officeChromeQuickAccessCommands".equals(component.getName())).findFirst().orElseThrow();
		return java.util.Arrays.stream(bar.getComponents()).filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast).filter(button -> "RibbonTopBarSaveProject".equals(button.getName())
				&& button.isShowing()).findFirst().orElseThrow();
	}

	private static void clickSaveButton(GuiProjectWindow app) throws Exception {
		Point point = onEdt(() -> {
			AbstractButton save = saveButton(app);
			assertTrue(save.isEnabled(), "the open cell entry must make Save actionable");
			Point origin = save.getLocationOnScreen();
			return new Point(origin.x + save.getWidth() / 2, origin.y + save.getHeight() / 2);
		});
		app.robot().mouseMove(point.x, point.y);
		app.robot().mousePress(InputEvent.BUTTON1_DOWN_MASK);
		app.robot().mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		app.robot().waitForIdle();
		app.robot().delay(500);
	}

	/** Wait for the actual writer and its EDT callbacks, not just the dirty flag. */
	private static void awaitSaveIdle(GuiProjectWindow app) throws Exception {
		GuiAcceptanceSupport.await(() -> !app.manager().getJobQueue().hasExecutingJobs()
			&& onEdtUnchecked(() -> !app.manager().getJobQueue().hasExecutingJobs()),
			"save and document callbacks did not finish");
	}

	private static void awaitSaved(GuiProjectWindow app, Project project, Path file) throws Exception {
		GuiAcceptanceSupport.await(() -> Files.isRegularFile(file) && onEdtUnchecked(() -> !project.needsSaving()),
			"save did not write and confirm the document");
		awaitSaveIdle(app);
	}

	private static Project project() {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("cell input", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Original");
		project.createScriptedTask().setName("Second");
		project.recalculate();
		undo.clear();
		return project;
	}

	private static Task firstTask(Project project) {
		for (var item : project.getTasks())
			if (item instanceof NormalTask task && !"Second".equals(task.getName()) && !"b".equals(task.getName()))
				return task;
		throw new AssertionError("the project has no task");
	}

	private static SpreadSheet sheet(GuiProjectWindow app) throws Exception {
		app.activate();
		return onEdt(() -> (SpreadSheet) app.manager().getCurrentFrame().getActiveSpreadSheet());
	}

	private static int column(SpreadSheet sheet, String fieldId) throws Exception {
		return onEdt(() -> {
			var model = (SpreadSheetModel) sheet.getModel();
			for (int column = 0; column < sheet.getColumnCount(); column++) {
				var field = model.getFieldInViewColumn(column);
				if (field != null && fieldId.equals(field.getId()))
					return column;
			}
			throw new AssertionError("column not shown: " + fieldId);
		});
	}

	private static int nextEditable(SpreadSheet sheet, int row, int column, int step) throws Exception {
		return onEdt(() -> {
			for (int next = column + step; next >= 0 && next < sheet.getColumnCount(); next += step)
				if (sheet.isCellEditable(row, next))
					return next;
			throw new AssertionError("no editable cell beside column " + column);
		});
	}

	/** Selects the cell with the mouse and opens its editor with F2. */
	private static void editCell(Robot robot, SpreadSheet sheet, int row, int column) throws Exception {
		Point point = onEdt(() -> {
			Rectangle cell = sheet.getCellRect(row, column, true);
			Point origin = sheet.getLocationOnScreen();
			return new Point(origin.x + cell.x + cell.width / 2, origin.y + cell.y + cell.height / 2);
		});
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		type(robot, KeyEvent.VK_F2);
		awaitEditing(sheet, row, column, "F2 did not open the editor");
		chord(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_A);
	}

	private static void awaitEditing(SpreadSheet sheet, int row, int column, String failure) throws Exception {
		try {
			GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> sheet.getEditingRow() == row
				&& sheet.getEditingColumn() == column && sheet.getEditorComponent() != null
				&& SwingUtilities.isDescendingFrom(java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
					.getFocusOwner(), sheet.getEditorComponent())), failure);
		} catch (AssertionError wrong) {
			throw new AssertionError(failure + ": editing " + onEdt(sheet::getEditingRow) + ","
				+ onEdt(sheet::getEditingColumn) + " selected " + onEdt(sheet::getSelectedRow) + ","
				+ onEdt(sheet::getSelectedColumn), wrong);
		}
	}

	private static void type(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
		robot.waitForIdle();
	}

	private static void chord(Robot robot, int modifier, int key) {
		robot.keyPress(modifier);
		type(robot, key);
		robot.keyRelease(modifier);
		robot.waitForIdle();
	}

	private static <T> T onEdt(java.util.concurrent.Callable<T> action) throws Exception {
		var task = new java.util.concurrent.FutureTask<>(action);
		SwingUtilities.invokeAndWait(task);
		return task.get();
	}

	private static boolean onEdtUnchecked(java.util.function.BooleanSupplier value) {
		try {
			return onEdt(value::getAsBoolean);
		} catch (Exception failure) {
			throw new AssertionError(failure);
		}
	}
}

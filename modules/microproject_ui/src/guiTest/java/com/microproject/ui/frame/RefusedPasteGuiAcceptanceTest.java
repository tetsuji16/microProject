/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import javax.swing.JDialog;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.configuration.FieldDictionary;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.field.Field;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.Environment;

/** #3361: text pasted from the clipboard into several cells is taken over completely, or not at all. */
class RefusedPasteGuiAcceptanceTest {
	private Robot robot;

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void aPasteThatOneCellRefusesLeavesTheTableAsItWas(boolean valuesOnly) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = project(undo);
		boolean clientSide = Environment.isClientSide();
		// The started application shows its messages in this way.
		Environment.setClientSide(true);
		Alert.setPresenter(new SwingAlertPresenter());
		try (var application = GuiProjectWindow.open(project)) {
			robot = application.robot();
			SpreadSheet sheet = onEdt(() -> application.manager().getCurrentFrame().getActiveSpreadSheet());
			onEdt(() -> {
				var fields = FieldDictionary.getInstance();
				sheet.setFieldArray(new ArrayList<Field>(List.of(fields.getFieldFromId("Field.id"),
					fields.getFieldFromId("Field.name"), fields.getFieldFromId("Field.complete"))));
				project.markSaved();
				return null;
			});
			List<String> before = onEdt(() -> state(project));
			selectBothRows(sheet);

			paste("First\tYes\nSecond\tNo", valuesOnly);
			JDialog refusal = awaitMessage(Messages.getString("Message.clearCompleteNeedsProgress"));
			robot.keyPress(KeyEvent.VK_ENTER);
			robot.keyRelease(KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> !refusal.isShowing(), "Enter must close the message");
			assertEquals(before, onEdt(() -> state(project)), "no pasted value may stay");
			assertFalse(onEdt(undo::canUndo), "a refused paste is no step to undo");
			assertFalse(onEdt(project::needsSaving), "a refused paste leaves nothing to save");
			assertEquals(before, onEdt(() -> state(reopened(project))));

			selectBothRows(sheet);
			paste("First\tYes\nSecond\tYes", valuesOnly);
			List<String> pasted = List.of("First 1.0 true", "Second 1.0 true");
			GuiAcceptanceSupport.await(() -> state(project).equals(pasted), "both rows must be pasted");
			shortcut(KeyEvent.VK_Z);
			GuiAcceptanceSupport.await(() -> state(project).equals(before), "one Ctrl+Z must take the whole paste back");
			assertFalse(onEdt(undo::canUndo));
			shortcut(KeyEvent.VK_Y);
			GuiAcceptanceSupport.await(() -> state(project).equals(pasted), "one Ctrl+Y must repeat the whole paste");
			assertEquals(pasted, onEdt(() -> state(reopened(project))));
		} finally {
			Environment.setClientSide(clientSide);
		}
	}

	/** Windows Robot + the real OS clipboard; this is synthetic HTML, not a native Office capture. */
	@org.junit.jupiter.api.Test
	void controlVDoesNotFlattenRichOutlineButExplicitPasteValuesUsesItsText() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot");
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("empty outline",undo),undo);
		project.initialize(false,false);
		boolean clientSide = Environment.isClientSide();
		var presenter = Alert.class.getDeclaredField("presenter");
		presenter.setAccessible(true);
		var old = (com.microproject.util.AlertPresenter)presenter.get(null);
		var clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
		var previousContents = clipboard.getContents(null);
		Environment.setClientSide(true); Alert.setPresenter(new SwingAlertPresenter());
		try (var app = GuiProjectWindow.open(project)) {
			robot=app.robot();
			SpreadSheet sheet=onEdt(() -> app.manager().getCurrentFrame().getActiveSpreadSheet());
			onEdt(() -> { project.markSaved();undo.clear();return null; });
			int name = onEdt(() -> {
				for(int c=0; c<sheet.getColumnCount(); c++) if(sheet.isNameFieldColumn(c)) return c;
				throw new AssertionError("Task Name column not found");
			});
			var cell=onEdt(() -> sheet.getCellRect(0,name,true));
			var origin=onEdt(sheet::getLocationOnScreen);
			Runnable focusCell=() -> {
				robot.mouseMove(origin.x+cell.x+cell.width/2,origin.y+cell.y+cell.height/2);
				robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			};
			focusCell.run();
			GuiAcceptanceSupport.await(() -> sheet.isFocusOwner() && sheet.getSelectedRow()==0 && sheet.getSelectedColumn()==name,
				"first empty Task Name must own focus");
			clipboard.setContents(new java.awt.datatransfer.Transferable() {
				public java.awt.datatransfer.DataFlavor[] getTransferDataFlavors() {
					return new java.awt.datatransfer.DataFlavor[]{java.awt.datatransfer.DataFlavor.stringFlavor,java.awt.datatransfer.DataFlavor.fragmentHtmlFlavor};
				}
				public boolean isDataFlavorSupported(java.awt.datatransfer.DataFlavor f) {
					return java.awt.datatransfer.DataFlavor.fragmentHtmlFlavor.equals(f)||java.awt.datatransfer.DataFlavor.stringFlavor.equals(f);
				}
				public Object getTransferData(java.awt.datatransfer.DataFlavor f) throws java.awt.datatransfer.UnsupportedFlavorException {
					if (java.awt.datatransfer.DataFlavor.fragmentHtmlFlavor.equals(f)) return "<ul><li>Parent<ul><li>Child</li></ul></li></ul>";
					if (java.awt.datatransfer.DataFlavor.stringFlavor.equals(f)) return "Parent\nChild";
					throw new java.awt.datatransfer.UnsupportedFlavorException(f);
				}
			},null);
			long revision=onEdt(() -> project.getMutationState().revision());
			shortcut(KeyEvent.VK_V);
			var dialog=awaitMessage(Messages.getString("Message.taskOutlineDurationUnavailable"));
			robot.keyPress(KeyEvent.VK_ENTER);robot.keyRelease(KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> !dialog.isShowing(),"outline refusal not dismissed");
			assertEquals(revision,onEdt(() -> project.getMutationState().revision()));
			assertTrue(onEdt(() -> project.getTasks().isEmpty()));assertFalse(onEdt(undo::canUndo));assertFalse(onEdt(project::needsSaving));
			focusCell.run();
			GuiAcceptanceSupport.await(sheet::isFocusOwner,"focus did not return to Task Name");
			robot.keyPress(KeyEvent.VK_SHIFT);shortcut(KeyEvent.VK_V);robot.keyRelease(KeyEvent.VK_SHIFT);
			GuiAcceptanceSupport.await(() -> project.getTasks().size()==2,"explicit values did not paste two names");
			assertEquals(List.of("Parent","Child"),onEdt(() -> project.getTasks().stream().map(t -> t.getName()).toList()));
		} finally {
			Alert.setPresenter(old);Environment.setClientSide(clientSide);
			clipboard.setContents(previousContents == null ? new StringSelection("") : previousContents,null);
			project.dispose();
		}
	}

	private void paste(String text, boolean valuesOnly) throws Exception {
		Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
		if (valuesOnly) robot.keyPress(KeyEvent.VK_SHIFT);
		shortcut(KeyEvent.VK_V);
		if (valuesOnly) robot.keyRelease(KeyEvent.VK_SHIFT);
	}

	private void shortcut(int key) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(key);
		robot.keyRelease(key);
		robot.keyRelease(KeyEvent.VK_CONTROL);
	}

	private void selectBothRows(SpreadSheet sheet) throws Exception {
		int name = onEdt(() -> {
			for (int column = 0; column < sheet.getColumnCount(); column++) if (sheet.isNameFieldColumn(column)) return column;
			return -1;
		});
		Rectangle cell = onEdt(() -> sheet.getCellRect(0, name, true));
		Point origin = onEdt(sheet::getLocationOnScreen);
		robot.mouseMove(origin.x + cell.x + cell.width / 2, origin.y + cell.y + cell.height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.await(() -> sheet.isFocusOwner() && sheet.getSelectedRow() == 0, "the first name must be selected");
		robot.keyPress(KeyEvent.VK_SHIFT);
		for (int key : new int[] { KeyEvent.VK_DOWN, KeyEvent.VK_RIGHT }) {
			robot.keyPress(key);
			robot.keyRelease(key);
		}
		robot.keyRelease(KeyEvent.VK_SHIFT);
		GuiAcceptanceSupport.await(() -> sheet.getSelectedRowCount() == 2 && sheet.getSelectedColumnCount() == 2,
			"Shift and the arrow keys must select the name and Complete cells of both rows");
	}

	private static JDialog awaitMessage(String text) throws Exception {
		JDialog[] found = new JDialog[1];
		GuiAcceptanceSupport.await(() -> {
			for (Window window : Window.getWindows())
				if (window instanceof JDialog dialog && dialog.isShowing() && shows(dialog, text)) found[0] = dialog;
			return found[0] != null;
		}, "the reason of the refusal must be shown: " + text);
		return found[0];
	}

	private static boolean shows(JDialog dialog, String text) {
		StringBuilder shown = new StringBuilder();
		for (var component : UiComponentWalker.flatten(dialog)) {
			if (component instanceof javax.swing.JLabel label) shown.append(label.getText()).append(' ');
			else if (component instanceof javax.swing.text.JTextComponent area) shown.append(area.getText()).append(' ');
		}
		return plain(shown.toString()).contains(plain(text));
	}

	/** Without the line breaks that a dialog puts into a long message. */
	private static String plain(String text) {
		return text.replaceAll("<[^>]*>", "").replaceAll("\\s+", "");
	}

	private static List<String> state(Project project) {
		return project.getTaskList().stream().map(NormalTask.class::cast)
			.map(task -> task.getName() + " " + task.getPercentComplete() + " " + (task.getActualStart() != 0L)).toList();
	}

	private static Project reopened(Project project) {
		try {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			MpoFileImporter file = new MpoFileImporter();
			assertTrue(file.saveProject(project, bytes));
			return file.loadProject(new ByteArrayInputStream(bytes.toByteArray()));
		} catch (Exception failure) {
			throw new AssertionError("the project must be saved and read again", failure);
		}
	}

	private static Project project(DataFactoryUndoController undo) {
		ResourcePool pool = ResourcePool.createRourcePool("Refused paste", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setName("Refused paste");
		for (String name : List.of("A", "B")) {
			NormalTask task = project.createScriptedTask();
			task.setName(name);
			task.setDuration(CalendarOption.getInstance().getMillisPerDay());
		}
		((NormalTask) project.getTaskList().get(1)).setPercentComplete(1D);
		project.recalculate();
		undo.clear();
		return project;
	}

	private static <T> T onEdt(Callable<T> read) throws Exception {
		Object[] value = new Object[1];
		Exception[] failure = new Exception[1];
		SwingUtilities.invokeAndWait(() -> {
			try { value[0] = read.call(); } catch (Exception e) { failure[0] = e; }
		});
		if (failure[0] != null) throw failure[0];
		@SuppressWarnings("unchecked") T result = (T) value[0];
		return result;
	}
}

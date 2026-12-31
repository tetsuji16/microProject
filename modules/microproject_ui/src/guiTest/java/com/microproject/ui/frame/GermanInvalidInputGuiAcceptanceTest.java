/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.options.EditOption;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.GuiRunRecorder;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.DateTime;
import com.microproject.util.Environment;

/** #3738: real German validation dialogs from the task sheet, not a mocked warning presenter. */
class GermanInvalidInputGuiAcceptanceTest {
	@Test
	void germanDateAndDurationValidationDialogsShowAcceptedExamples() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A physical desktop is required.");
		boolean germanLane = GermanCoreLocalizationGuiAcceptanceTest.requireGermanLaneStartup();
		Locale previous = Locale.getDefault();
		Locale format = Locale.getDefault(Locale.Category.FORMAT);
		Locale display = Locale.getDefault(Locale.Category.DISPLAY);
		boolean client = Environment.isClientSide(), batch = Environment.isBatchMode();
		var edit = EditOption.getInstance();
		var previousShortDate = edit.getShortDateFormat();
		boolean showTime = CalendarOption.getInstance().isShowTimeInDates();
		try {
			Locale.setDefault(Locale.GERMANY);
			Messages.reset();
			edit.setShortDateFormat(DateTime.utcShortDateFormatInstance());
			CalendarOption.getInstance().setShowTimeInDates(false);
			Environment.setClientSide(true);
			Environment.setBatchMode(false);
			var undo = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("German validation", undo), undo);
			project.initialize(false, false);
			NormalTask task = project.createScriptedTask();
			task.setName("Validation target");
			project.recalculate();
			undo.clear();
			try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
				Alert.setPresenter(new SwingAlertPresenter());
				assertEquals(Locale.GERMANY, Locale.getDefault(), "fixture must use German display and input locale");
				var screen = Toolkit.getDefaultToolkit().getScreenSize();
				SwingUtilities.invokeAndWait(() -> app.window().setSize(Math.min(1024, screen.width), Math.min(700, screen.height)));
				app.activate();
				SpreadSheet sheet = SwingUiDispatcher.callAndWait(() -> app.manager().getCurrentFrame().getActiveSpreadSheet());
				verifyInvalidCell(app, sheet, task, undo, "Field.start", "32.12.26", "Message.invalidDate",
					new String[] {"Ungültiges Datum", "01.01.27", "1. Januar 1970", "31. Dezember 2049"}, "issue3738-date");
				// Before #3851, 2.5 Tage was parsed as grouped 25 days. Keep this test independent by using an invalid suffix.
				verifyInvalidCell(app, sheet, task, undo, "Field.duration", "2,5 unbekannt", "Message.invalidDuration",
					new String[] {"Ungültige Dauer", "4h", "12d", "2 ed", "verstrichene Tage"}, "issue3738-duration");
				if (germanLane) {
					typeCell(app, sheet, "Field.duration", "2,5d");
					long expectedMillis = Math.round(2.5 * project.getDurationDefaults().millisPerDay());
					key(app.robot(), KeyEvent.VK_ENTER);
					GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() ->
						!sheet.isEditing() && task.getDurationMillis() == expectedMillis), "German decimal-comma duration did not commit");
					GuiRunRecorder.step("german-valid-duration", java.util.Map.of("typed", "2,5d",
						"actualMillis", task.getDurationMillis(), "expectedMillis", expectedMillis));
				}
			}
		} finally {
			Alert.setPresenter(null);
			Environment.setClientSide(client);
			Environment.setBatchMode(batch);
			edit.setShortDateFormat(previousShortDate);
			CalendarOption.getInstance().setShowTimeInDates(showTime);
			Locale.setDefault(previous);
			Locale.setDefault(Locale.Category.FORMAT, format);
			Locale.setDefault(Locale.Category.DISPLAY, display);
			Messages.reset();
		}
	}

	private static void verifyInvalidCell(GuiProjectWindow app, SpreadSheet sheet, NormalTask task,
		DataFactoryUndoController undo, String fieldId, String input, String messageKey,
		String[] fragments, String screenshot) throws Exception {
		Project project = app.project();
		long start = task.getStart(), finish = task.getEnd(), duration = task.getDurationMillis();
		long revision = project.getMutationState().revision();
		boolean dirty = project.isGroupDirty();
		int edits = undo.getEditNames().size();
		typeCell(app, sheet, fieldId, input);
		Robot robot = app.robot();
		// A real modal warning enters a nested event loop. Do not invoke the editor directly.
		key(robot, KeyEvent.VK_ENTER);
		AtomicReference<JDialog> visible = new AtomicReference<>();
		String expected = Messages.getString(messageKey);
		GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() -> {
			for (Window candidate : Window.getWindows()) {
				if (!(candidate instanceof JDialog dialog) || !dialog.isShowing() || !dialog.isModal() || dialog.getOwner() != app.window()) continue;
				boolean matches = UiComponentWalker.flatten(dialog).stream().filter(JOptionPane.class::isInstance)
					.map(JOptionPane.class::cast).anyMatch(pane -> expected.equals(pane.getMessage()));
				if (matches) { visible.set(dialog); return true; }
			}
			return false;
		}), "actual German warning did not appear for " + fieldId);
		JDialog dialog = visible.get();
		Rectangle dialogBounds = SwingUiDispatcher.callAndWait(dialog::getBounds);
		Rectangle screen = SwingUiDispatcher.callAndWait(() -> dialog.getGraphicsConfiguration().getBounds());
		assertTrue(screen.contains(dialogBounds), "German dialog escaped the visible display: " + dialogBounds);
		String rendered = SwingUiDispatcher.callAndWait(() -> UiComponentWalker.flatten(dialog).stream()
			.filter(c -> c.isShowing() && c.getWidth() > 0 && c.getHeight() > 0)
			.map(c -> c instanceof JLabel label ? label.getText() : c instanceof JTextComponent text ? text.getText() : "")
			.filter(text -> text != null && !text.isBlank()).collect(Collectors.joining(" ")));
		for (String fragment : fragments) assertTrue(rendered.contains(fragment), "Actual visible German dialog lacks " + fragment + ": " + rendered);
		DialogScreenshotArtifacts.captureScreen(dialogBounds, screenshot);
		GuiRunRecorder.step("german-invalid-input-dialog", java.util.Map.of("field", fieldId, "message", expected,
			"input", input, "width", dialogBounds.width, "height", dialogBounds.height, "rendered", rendered));
		key(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "German alert did not close via physical Escape");
		if (SwingUiDispatcher.callAndWait(sheet::isEditing)) key(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "invalid draft did not leave editing after Escape");
		assertEquals(start, task.getStart());
		assertEquals(finish, task.getEnd());
		assertEquals(duration, task.getDurationMillis());
		assertEquals(revision, project.getMutationState().revision());
		assertEquals(dirty, project.isGroupDirty());
		assertEquals(edits, undo.getEditNames().size());
	}

	private static void typeCell(GuiProjectWindow app, SpreadSheet sheet, String fieldId, String input) throws Exception {
		int column = SwingUiDispatcher.callAndWait(() -> {
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			for (int c = 0; c < sheet.getColumnCount(); c++) {
				var field = model.getFieldInViewColumn(c);
				if (field != null && fieldId.equals(field.getId())) return c;
			}
			throw new AssertionError("Missing task sheet field " + fieldId);
		});
		Rectangle cell = SwingUiDispatcher.callAndWait(() -> {
			Rectangle rectangle = sheet.getCellRect(0, column, true);
			sheet.scrollRectToVisible(rectangle);
			Point origin = sheet.getLocationOnScreen();
			rectangle.translate(origin.x, origin.y);
			return rectangle;
		});
		Robot robot = app.robot();
		click(robot, cell);
		key(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() -> sheet.getEditingColumn() == column
			&& sheet.getEditingRow() == 0 && sheet.getEditorComponent() != null), "physical F2 did not open " + fieldId);
		robot.keyPress(KeyEvent.VK_CONTROL);
		key(robot, KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		for (char ch : input.toCharArray()) key(robot, KeyEvent.getExtendedKeyCodeForChar(ch));
		assertEquals(input, SwingUiDispatcher.callAndWait(() -> UiComponentWalker.flatten(sheet.getEditorComponent()).stream()
			.filter(JTextComponent.class::isInstance).map(JTextComponent.class::cast).map(JTextComponent::getText)
			.findFirst().orElseThrow()), "physical typed input");
	}

	private static void key(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
		robot.waitForIdle();
	}

	private static void click(Robot robot, Rectangle r) {
		robot.mouseMove(r.x + r.width / 2, r.y + r.height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}
}

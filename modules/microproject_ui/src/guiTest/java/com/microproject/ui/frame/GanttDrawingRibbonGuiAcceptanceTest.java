/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ResourceBundle;

import javax.swing.AbstractButton;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.gantt.GanttDrawing;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.model.cache.GraphicNode;

/** The Gantt Chart Format Drawing group (#1416): ribbon, drag a shape, select, move, Delete, and cancel. */
class GanttDrawingRibbonGuiAcceptanceTest {
	private static final int FILL = 0xff80ddd6;

	/** Insert stays in the typed text, and Ctrl+S saves it even though nothing else changed (#3191). */
	@Test
	void insertStaysInTheTextAndSaveKeepsIt(@org.junit.jupiter.api.io.TempDir Path folder) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		var project = project("Drawing text");
		var task = addTasks(project);
		Path file = folder.resolve("drawing-text.mpo");
		try (var out = Files.newOutputStream(file)) {
			assertTrue(new com.microproject.exchange.MpoFileImporter().saveProject(project, out));
		}
		project.setFileName(file.toString());
		try (var app = GuiProjectWindow.open(project)) {
			var frame = app.manager().getCurrentFrame();
			var chart = frame.getGanttView().getGantt();
			selectTask(app, frame, chart, task);
			openFormatTab(app);
			GuiAcceptanceSupport.await(() -> onEdt(() -> command(app, "RibbonDrawTextBox").isEnabled()), "text box tool not enabled");
			onEdt(() -> { project.markSaved(); return null; });
			Rectangle region = onEdt(() -> area(chart, task));
			assertNotNull(region, "the chart must show free space right of the task bar");
			Point origin = onEdt(chart::getLocationOnScreen);
			int x = origin.x + region.x + 6, y = origin.y + region.y + 3;
			int rows = onEdt(() -> chart.getCache().getSize());
			int tasks = project.getTasks().size();

			drawTextBox(app, chart, x, y, y + 14);
			key(app.robot(), KeyEvent.VK_A);
			key(app.robot(), KeyEvent.VK_INSERT);
			key(app.robot(), KeyEvent.VK_B);
			GuiAcceptanceSupport.await(() -> onEdt(() -> textEditor(chart) != null && "ab".equals(textEditor(chart).getText())),
					"typing did not stay in the text box");
			assertEquals(tasks, project.getTasks().size(), "Insert added a task while a drawing text was typed");
			assertEquals(rows, onEdt(() -> chart.getCache().getSize()));

			ctrl(app.robot(), KeyEvent.VK_S);
			GuiAcceptanceSupport.await(() -> onEdt(() -> textEditor(chart) == null), "Ctrl+S did not reach the text");
			// Reading the file while it is written would block the save on Windows, so wait for its end first.
			GuiAcceptanceSupport.await(() -> onEdt(() -> project.findGanttDrawings() != null && !project.needsSaving()),
					"Ctrl+S committed the text but did not save the project");
			assertEquals(java.util.List.of("ab"), savedDrawingTexts(file), "the file does not hold the typed text");
		}
	}

	/**
	 * Text still being typed counts as an unsaved change when the project is closed or the application quits.
	 * Events go straight to the components, so this does not depend on the window being in the foreground.
	 */
	@Test
	void closeAndQuitAskAboutTheTypedTextAndKeepIt(@org.junit.jupiter.api.io.TempDir Path folder) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		var project = project("Drawing close");
		var task = addTasks(project);
		Path file = folder.resolve("drawing-close.mpo");
		try (var out = Files.newOutputStream(file)) {
			assertTrue(new com.microproject.exchange.MpoFileImporter().saveProject(project, out));
		}
		project.setFileName(file.toString());
		var alerts = new Answering();
		boolean clientSide = com.microproject.util.Environment.isClientSide();
		com.microproject.util.Environment.setClientSide(true); // As in the product: closing asks about changes.
		try (var app = GuiProjectWindow.open(project)) {
			com.microproject.util.Alert.setPresenter(alerts);
			var manager = app.manager();
			var chart = manager.getCurrentFrame().getGanttView().getGantt();

			typeInNewBox(app, chart, task, 20, "a");
			javax.swing.SwingUtilities.invokeAndWait(() -> manager.closeProject(project));
			GuiAcceptanceSupport.await(() -> alerts.asked.get() == 1, "closing the project did not ask about the typed text");
			assertNotNull(onEdt(() -> manager.getFrameForProject(project)), "Cancel must keep the document");
			assertEquals(java.util.List.of("a"), onEdt(() -> drawingTexts(project)), "Cancel must keep the text");

			typeInNewBox(app, chart, task, 100, "b");
			assertFalse(manager.quitApplication(), "Cancel stops the quit");
			assertEquals(2, alerts.asked.get(), "quitting asks about the typed text");
			assertEquals(java.util.List.of("a", "b"), onEdt(() -> drawingTexts(project)));

			typeInNewBox(app, chart, task, 180, "c");
			alerts.answer = com.microproject.util.Alert.YES_OPTION;
			javax.swing.SwingUtilities.invokeAndWait(() -> manager.closeProject(project));
			GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getFrameForProject(project) == null), "the project did not close");
			assertEquals(java.util.List.of("a", "b", "c"), savedDrawingTexts(file), "Yes saves the typed text");
		} finally {
			com.microproject.util.Alert.setPresenter(new com.microproject.ui.frame.SwingAlertPresenter());
			com.microproject.util.Environment.setClientSide(clientSide);
		}
	}

	/** Draws a text box on the chart and leaves it open with {@code text} typed, on a project with no other change. */
	private static void typeInNewBox(GuiProjectWindow app, Gantt chart, NormalTask task, int left, String text) throws Exception {
		onEdt(() -> {
			app.project().markSaved();
			var sheet = app.manager().getCurrentFrame().getActiveSpreadSheet();
			for (int row = 0; row < chart.getCache().getSize(); row++)
				if (chart.getCache().getElementAt(row) instanceof GraphicNode node && node.getNode().getImpl() == task)
					sheet.changeSelection(row, 1, false, false);
			return null;
		});
		GuiAcceptanceSupport.await(() -> onEdt(() -> GanttDrawingCommand.available(app.manager())), "task not selected");
		onEdt(() -> { GanttDrawingCommand.arm(app.manager(), GanttDrawing.Kind.TEXT_BOX); return null; });
		GuiAcceptanceSupport.await(() -> onEdt(chart::isDrawingGestureArmed), "text box tool not armed");
		onEdt(() -> {
			var at = chart.getVisibleRect().getLocation();
			at.translate(left, 60);
			fire(chart, java.awt.event.MouseEvent.MOUSE_PRESSED, at.x, at.y);
			fire(chart, java.awt.event.MouseEvent.MOUSE_DRAGGED, at.x + 40, at.y + 14);
			fire(chart, java.awt.event.MouseEvent.MOUSE_RELEASED, at.x + 40, at.y + 14);
			textEditor(chart).setText(text);
			assertFalse(app.project().needsSaving(), "nothing is committed while the text is typed");
			return null;
		});
	}

	private static void fire(Gantt chart, int id, int x, int y) {
		chart.dispatchEvent(new java.awt.event.MouseEvent(chart, id, System.currentTimeMillis(),
				id == java.awt.event.MouseEvent.MOUSE_RELEASED ? 0 : InputEvent.BUTTON1_DOWN_MASK, x, y, 1, false,
				java.awt.event.MouseEvent.BUTTON1));
	}

	private static java.util.List<String> drawingTexts(Project project) {
		var drawings = project.findGanttDrawings();
		return drawings == null ? java.util.List.of() : drawings.getDrawings().stream().map(GanttDrawing::text).toList();
	}

	/** Answers the save question of close and quit, and counts how often it was asked. */
	private static final class Answering implements com.microproject.util.AlertPresenter {
		final java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
		volatile int answer = com.microproject.util.Alert.CANCEL_OPTION;
		@Override public void error(Object message, Object parent) {}
		@Override public void warn(Object message, Object parent) {}
		@Override public int confirmYesNo(Object message) { return confirm(message); }
		@Override public int confirm(Object message) { asked.incrementAndGet(); return answer; }
		@Override public boolean okCancel(Object message) { return false; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) {}
	}

	private static java.util.List<String> savedDrawingTexts(Path file) {
		try (var in = Files.newInputStream(file)) {
			var opened = new com.microproject.exchange.MpoFileImporter().loadProject(in);
			var drawings = opened.findGanttDrawings();
			return drawings == null ? java.util.List.of()
					: drawings.getDrawings().stream().map(GanttDrawing::text).toList();
		} catch (Exception stillBeingWritten) {
			return java.util.List.of();
		}
	}

	@Test
	void ribbonRectangleIsDrawnSelectedMovedAndDeletedAndCancelLeavesNothing() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		var project = project("Drawing ribbon");
		var task = addTasks(project);
		try (var app = GuiProjectWindow.open(project)) {
			var frame = app.manager().getCurrentFrame();
			var chart = frame.getGanttView().getGantt();
			selectTask(app, frame, chart, task);
			openFormatTab(app);
			GuiAcceptanceSupport.await(() -> onEdt(() -> GanttDrawingCommand.available(app.manager())), "task not selected");
			for (String id : new String[] { "RibbonDrawRectangle", "RibbonDrawLine", "RibbonDrawTextBox" })
				assertTrue(onEdt(() -> command(app, id).isEnabled()), id + " is enabled once a task is selected");
			assertFalse(onEdt(() -> command(app, "RibbonDrawingProperties").isEnabled()), "properties need a selected drawing");
			onEdt(() -> { project.markSaved(); return null; });

			Rectangle region = onEdt(() -> area(chart, task));
			assertNotNull(region, "the chart must show free space right of the task bar");
			Point origin = onEdt(chart::getLocationOnScreen);
			int x0 = origin.x + region.x + 6, y0 = origin.y + region.y + 3;
			int x1 = x0 + 56, y1 = y0 + Math.min(14, Math.max(6, region.height - 8));

			// Cancel 1: Esc after arming leaves nothing.
			clickRibbon(app, "RibbonDrawRectangle");
			GuiAcceptanceSupport.await(() -> onEdt(chart::isDrawingGestureArmed), "rectangle tool was not armed");
			key(app.robot(), KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> onEdt(() -> !chart.isDrawingGestureArmed()), "Esc did not disarm the tool");
			assertTrue(project.getGanttDrawings().isEmpty());
			// Cancel 2: Esc in the middle of the drag leaves nothing.
			clickRibbon(app, "RibbonDrawRectangle");
			GuiAcceptanceSupport.await(() -> onEdt(chart::isDrawingGestureArmed), "rectangle tool was not armed again");
			drag(app.robot(), x0, y0, x1, y1, () -> key(app.robot(), KeyEvent.VK_ESCAPE));
			assertTrue(project.getGanttDrawings().isEmpty(), "a drag cancelled with Esc adds nothing");
			assertFalse(project.needsSaving(), "cancelling must not dirty the document");

			// Draw a rectangle from the ribbon.
			clickRibbon(app, "RibbonDrawRectangle");
			GuiAcceptanceSupport.await(() -> onEdt(chart::isDrawingGestureArmed), "rectangle tool was not armed for drawing");
			drag(app.robot(), x0, y0, x1, y1, null);
			GuiAcceptanceSupport.await(() -> onEdt(() -> project.getGanttDrawings().size() == 1), "rectangle was not added");
			GanttDrawing drawing = project.getGanttDrawings().getDrawings().get(0);
			assertEquals(GanttDrawing.Kind.RECTANGLE, drawing.kind());
			assertEquals(task.getUniqueId(), drawing.anchorTaskUniqueId());
			assertTrue(project.needsSaving());
			int cx = (x0 + x1) / 2, cy = (y0 + y1) / 2;
			GuiAcceptanceSupport.await(() -> app.robot().getPixelColor(cx, cy).getRGB() == FILL, "rectangle not painted");
			shot(app, "1-drawn");

			// Select with a click.
			click(app.robot(), cx, cy);
			GuiAcceptanceSupport.await(() -> onEdt(() -> chart.getSelectedDrawingId() == drawing.id()), "click did not select the shape");
			GuiAcceptanceSupport.await(() -> onEdt(() -> command(app, "RibbonDrawingProperties").isEnabled()), "properties not enabled for a selected shape");
			shot(app, "2-selected");

			// Move: the shape itself follows the pointer; the project changes only on release.
			double beforeX = drawing.x();
			app.robot().mouseMove(cx, cy);
			app.robot().mousePress(InputEvent.BUTTON1_DOWN_MASK);
			for (int i = 1; i <= 10; i++) { app.robot().mouseMove(cx + i * 4, cy); app.robot().delay(15); }
			GuiAcceptanceSupport.await(() -> app.robot().getPixelColor(cx + 40, cy).getRGB() == FILL, "shape did not follow the pointer");
			assertEquals(beforeX, project.getGanttDrawings().find(drawing.id()).x(), 0.0001, "no edit before release");
			shot(app, "3-dragging");
			app.robot().mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			GuiAcceptanceSupport.await(() -> onEdt(() -> project.getGanttDrawings().find(drawing.id()).x() > beforeX + 30), "move was not committed");
			ctrl(app.robot(), KeyEvent.VK_Z);
			GuiAcceptanceSupport.await(() -> onEdt(() -> project.getGanttDrawings().find(drawing.id()).x() == beforeX), "one Undo did not restore the position");
			ctrl(app.robot(), KeyEvent.VK_Y);
			GuiAcceptanceSupport.await(() -> onEdt(() -> project.getGanttDrawings().find(drawing.id()).x() > beforeX + 30), "Redo did not move again");

			// Delete the selected shape; one Undo brings it back.
			int[] rowsBefore = onEdt(() -> frame.getActiveSpreadSheet().getSelectedRows());
			assertTrue(rowsBefore.length == 1, "one task row is selected before Delete");
			key(app.robot(), KeyEvent.VK_DELETE);
			GuiAcceptanceSupport.await(() -> onEdt(() -> project.getGanttDrawings().isEmpty()), "Delete did not remove the shape");
			GuiAcceptanceSupport.await(() -> !onEdt(() -> command(app, "RibbonDrawingProperties").isEnabled()), "properties stay enabled without a shape");
			shot(app, "4-deleted");
			ctrl(app.robot(), KeyEvent.VK_Z);
			GuiAcceptanceSupport.await(() -> onEdt(() -> project.getGanttDrawings().size() == 1), "Undo did not restore the deleted shape");
			assertArrayEquals(rowsBefore, onEdt(() -> frame.getActiveSpreadSheet().getSelectedRows()), "Undo keeps the task row selected");
			assertTrue(onEdt(() -> GanttDrawingCommand.available(app.manager())), "drawing tools stay available after Undo");
			ctrl(app.robot(), KeyEvent.VK_Y);
			GuiAcceptanceSupport.await(() -> onEdt(() -> project.getGanttDrawings().isEmpty()), "Redo did not remove the shape again");
			assertArrayEquals(rowsBefore, onEdt(() -> frame.getActiveSpreadSheet().getSelectedRows()), "Redo keeps the task row selected");
			assertTrue(onEdt(() -> GanttDrawingCommand.available(app.manager())), "drawing tools stay available after Redo");
			ctrl(app.robot(), KeyEvent.VK_Z);
			GuiAcceptanceSupport.await(() -> onEdt(() -> project.getGanttDrawings().size() == 1), "second Undo did not restore the shape");

			// Line and text box from the ribbon, inside the free space that area() verified (at least 95 px wide).
			// A shape that leaves the visible chart is refused, so fixed offsets beyond that space fail on small screens.
			int right = origin.x + region.x + region.width;
			int lx = x0 + 4, tx = right - 44;
			clickRibbon(app, "RibbonDrawLine");
			GuiAcceptanceSupport.await(() -> onEdt(chart::isDrawingGestureArmed), "line tool was not armed");
			drag(app.robot(), lx, y0, lx + 36, y1, null);
			GuiAcceptanceSupport.await(() -> onEdt(() -> project.getGanttDrawings().size() == 2), "line was not added");
			assertEquals(GanttDrawing.Kind.LINE, project.getGanttDrawings().getDrawings().get(1).kind());
			// The text box opens no dialog: it is dragged first and typed into on the chart (#3053).
			Point outside = onEdt(() -> { var r = chart.getVisibleRect(); return new Point(origin.x + r.x + r.width / 2, origin.y + r.y + r.height - 12); });
			long revision = onEdt(() -> project.getMutationState().revision());
			var cancelled = drawTextBox(app, chart, tx, y0, y1);
			key(app.robot(), KeyEvent.VK_H);
			GuiAcceptanceSupport.await(() -> onEdt(() -> "h".equals(cancelled.getText())), "typing did not reach the text box");
			key(app.robot(), KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> onEdt(() -> !cancelled.isShowing()), "Esc did not close the text box");
			click(app.robot(), outside.x, outside.y);
			app.robot().waitForIdle();
			assertEquals(2, onEdt(() -> project.getGanttDrawings().size()), "Esc adds no text box");
			assertEquals(revision, onEdt(() -> project.getMutationState().revision()), "Esc changes nothing in the project");

			// The click on the empty chart also cleared the task selection.
			selectTask(app, frame, chart, task);
			GuiAcceptanceSupport.await(() -> onEdt(() -> command(app, "RibbonDrawTextBox").isEnabled()), "text box tool not enabled again");
			var editor = drawTextBox(app, chart, tx, y0, y1);
			key(app.robot(), KeyEvent.VK_H);
			key(app.robot(), KeyEvent.VK_I);
			GuiAcceptanceSupport.await(() -> onEdt(() -> "hi".equals(editor.getText())), "typing did not reach the text box");
			key(app.robot(), KeyEvent.VK_X);
			GuiAcceptanceSupport.await(() -> onEdt(() -> "hix".equals(editor.getText())), "typing did not reach the text box");
			ctrl(app.robot(), KeyEvent.VK_Z);
			GuiAcceptanceSupport.await(() -> onEdt(() -> "hi".equals(editor.getText())), "Ctrl+Z did not undo the typing");
			assertEquals(2, onEdt(() -> project.getGanttDrawings().size()), "Ctrl+Z while typing leaves the project alone");
			// Text committed by an input method arrives as an input method event, not as key events.
			onEdt(() -> {
				editor.dispatchEvent(new java.awt.event.InputMethodEvent(editor, java.awt.event.InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
					new java.text.AttributedString("\u5de5\u7a0b").getIterator(), 2, null, null));
				return null;
			});
			GuiAcceptanceSupport.await(() -> onEdt(() -> "hi\u5de5\u7a0b".equals(editor.getText())), "input method text did not reach the text box");
			shot(app, "5-typing");
			assertEquals(revision, onEdt(() -> project.getMutationState().revision()), "no edit before the text is finished");
			click(app.robot(), outside.x, outside.y);
			GuiAcceptanceSupport.await(() -> onEdt(() -> project.getGanttDrawings().size() == 3), "text box was not added");
			assertFalse(onEdt(editor::isShowing), "the finished text box is still open");
			var box = project.getGanttDrawings().getDrawings().get(2);
			assertEquals(GanttDrawing.Kind.TEXT_BOX, box.kind());
			assertEquals("hi\u5de5\u7a0b", box.text());
			assertEquals(40d, box.width());
			assertEquals(task.getUniqueId(), box.anchorTaskUniqueId());
			ctrl(app.robot(), KeyEvent.VK_Z);
			GuiAcceptanceSupport.await(() -> onEdt(() -> project.getGanttDrawings().size() == 2), "one Undo did not remove the text box");
			ctrl(app.robot(), KeyEvent.VK_Y);
			GuiAcceptanceSupport.await(() -> onEdt(() -> project.getGanttDrawings().size() == 3), "Redo did not restore the text box");
			assertEquals("hi\u5de5\u7a0b", project.getGanttDrawings().getDrawings().get(2).text());
			shot(app, "6-line-and-text-box");

			// Leaving the chart or changing its scale finishes the text instead of losing or moving it.
			selectTask(app, frame, chart, task);
			drawTextBox(app, chart, tx, y0, y1);
			key(app.robot(), KeyEvent.VK_A);
			GuiAcceptanceSupport.await(() -> onEdt(() -> "a".equals(textEditor(chart).getText())), "typing did not reach the text box");
			onEdt(() -> { frame.activateView(com.microproject.ui.menu.MenuActionConstants.ACTION_TASK_USAGE_DETAIL); return null; });
			GuiAcceptanceSupport.await(() -> onEdt(() -> project.getGanttDrawings().size() == 4), "switching the view lost the text box");
			assertEquals("a", project.getGanttDrawings().getDrawings().get(3).text());
			onEdt(() -> { frame.activateView(com.microproject.ui.menu.MenuActionConstants.ACTION_GANTT); return null; });
			GuiAcceptanceSupport.await(() -> onEdt(chart::isShowing), "the Gantt chart did not return");
			selectTask(app, frame, chart, task);
			// The contextual tab went away with the chart.
			openFormatTab(app);
			GuiAcceptanceSupport.await(() -> onEdt(() -> command(app, "RibbonDrawTextBox").isEnabled()), "text box tool not enabled in the returned chart");
			drawTextBox(app, chart, tx, y0, y1);
			double offset = onEdt(() -> textEditor(chart).getX() - chart.getCoord().toX(task.getStart()));
			key(app.robot(), KeyEvent.VK_B);
			GuiAcceptanceSupport.await(() -> onEdt(() -> "b".equals(textEditor(chart).getText())), "typing did not reach the text box");
			onEdt(() -> { frame.getGanttView().zoomOut(); return null; });
			GuiAcceptanceSupport.await(() -> onEdt(() -> project.getGanttDrawings().size() == 5), "zooming lost the text box");
			assertEquals("b", project.getGanttDrawings().getDrawings().get(4).text());
			assertEquals(offset, project.getGanttDrawings().getDrawings().get(4).x(), 1d, "zooming moved the text box away from its task");
		}
	}

	private static javax.swing.JTextArea drawTextBox(GuiProjectWindow app, Gantt chart, int x, int y0, int y1) throws Exception {
		clickRibbon(app, "RibbonDrawTextBox");
		GuiAcceptanceSupport.await(() -> onEdt(chart::isDrawingGestureArmed), "text box tool was not armed at once");
		drag(app.robot(), x, y0, x + 40, y1, null);
		GuiAcceptanceSupport.await(() -> onEdt(() -> textEditor(chart) != null && textEditor(chart).isFocusOwner()), "the drawn text box did not take the typing");
		return onEdt(() -> textEditor(chart));
	}

	static javax.swing.JTextArea textEditor(Gantt chart) {
		for (Component child : chart.getComponents())
			if (child instanceof javax.swing.JTextArea text && "ganttDrawingText".equals(text.getName())) return text;
		return null;
	}

	private static void openFormatTab(GuiProjectWindow app) throws Exception {
		String title = menuText("GanttChartFormat.contextualTitle");
		GuiAcceptanceSupport.await(() -> onEdt(() -> com.microproject.ui.menu.testsupport.UiComponentWalker.flatten(app.window()).stream()
			.anyMatch(c -> c instanceof AbstractButton button && button.isShowing() && title.equals(button.getText()))), "Gantt Chart Format tab is not offered");
		AbstractButton tab = GuiAcceptanceSupport.findShowingButtonByText(app.window(), title);
		WindowAcceptanceAssertions.clickComponent(app.robot(), tab);
		GuiAcceptanceSupport.await(() -> onEdt(tab::isSelected), "Gantt Chart Format tab did not activate");
	}

	private static AbstractButton command(GuiProjectWindow app, String id) {
		return (AbstractButton) RibbonGuiSupport.findCommand(app.window(), id);
	}

	private static void clickRibbon(GuiProjectWindow app, String id) throws Exception {
		// A chart tooltip left from the previous drag can cover the ribbon for a moment; let it go before the click.
		app.robot().mouseMove(app.window().getLocationOnScreen().x + 30, app.window().getLocationOnScreen().y + 60);
		app.robot().delay(400);
		WindowAcceptanceAssertions.clickComponent(app.robot(), RibbonGuiSupport.findVisibleOrExpand(app.robot(), app.window(), id));
	}

	private static void selectTask(GuiProjectWindow app, DocumentFrame frame, Gantt chart, NormalTask task) throws Exception {
		int row = onEdt(() -> {
			for (int i = 0; i < chart.getCache().getSize(); i++)
				if (chart.getCache().getElementAt(i) instanceof GraphicNode g && g.getNode().getImpl() == task) return i;
			return -1;
		});
		assertTrue(row >= 0);
		Point point = onEdt(() -> {
			var sheet = frame.getActiveSpreadSheet();
			Rectangle cell = sheet.getCellRect(row, 1, true);
			sheet.scrollRectToVisible(cell);
			var pt = sheet.getLocationOnScreen();
			pt.translate(cell.x + cell.width / 2, cell.y + cell.height / 2);
			return pt;
		});
		click(app.robot(), point.x, point.y);
	}

	private static Rectangle area(Gantt chart, NormalTask task) {
		Rectangle visible = chart.getVisibleRect();
		for (int row = 0; row < chart.getCache().getSize(); row++) {
			if (chart.getCache().getElementAt(row) instanceof GraphicNode node && node.getNode().getImpl() == task) {
				int right = (int) Math.ceil(chart.getCoord().toX(node.getEnd()));
				int width = Math.min(200, visible.x + visible.width - right - 6);
				Rectangle region = new Rectangle(right + 6, chart.getRowHeights().yOf(row), width, chart.getRowHeights().heightOf(row));
				return width >= 95 && visible.contains(region) ? region : null;
			}
		}
		return null;
	}

	private static void click(Robot robot, int x, int y) {
		robot.mouseMove(x, y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static void drag(Robot robot, int x0, int y0, int x1, int y1, Runnable midway) {
		robot.mouseMove(x0, y0);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		for (int i = 1; i <= 8; i++) {
			robot.mouseMove(x0 + (x1 - x0) * i / 8, y0 + (y1 - y0) * i / 8);
			robot.delay(15);
			if (midway != null && i == 4) midway.run();
		}
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static void key(Robot robot, int code) {
		robot.keyPress(code);
		robot.keyRelease(code);
	}

	private static void ctrl(Robot robot, int code) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(code);
		robot.keyRelease(code);
		robot.keyRelease(KeyEvent.VK_CONTROL);
	}

	/** Saves the application window only (never the desktop) when MICROPROJECT_GUI_SCREENSHOT_DIR is set. */
	private static void shot(GuiProjectWindow app, String name) throws Exception {
		String dir = System.getenv("MICROPROJECT_GUI_SCREENSHOT_DIR");
		if (dir == null || dir.isBlank()) return;
		Rectangle bounds = onEdt(() -> new Rectangle(app.window().getLocationOnScreen(), app.window().getSize()));
		BufferedImage image = app.robot().createScreenCapture(bounds);
		Files.createDirectories(Path.of(dir));
		javax.imageio.ImageIO.write(image, "png", Path.of(dir, "gantt-drawing-" + name + ".png").toFile());
	}

	private static Project project(String name) {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("gantt drawing", undo), undo);
		project.initialize(false, false);
		long monday = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		project.setStart(monday);
		project.setStartConstraint(monday);
		project.setName(name);
		ProjectFactory.getInstance().addProject(project, false, false);
		return project;
	}

	private static NormalTask addTasks(Project project) {
		var resource = project.getResourcePool().createScriptedResource();
		resource.setName("Planner");
		NormalTask task = project.createScriptedTask();
		task.setName("Drawing sample task");
		project.connectTask(task);
		task.setManuallyScheduled(false);
		long day = 8L * WorkCalendar.MILLIS_IN_HOUR;
		task.setDuration(2L * day);
		AssignmentService.getInstance().newAssignment(task, resource, 1.0, 0L, project).forceUnits(1.0);
		NormalTask horizon = project.createScriptedTask();
		horizon.setName("Timeline horizon");
		project.connectTask(horizon);
		horizon.setManuallyScheduled(false);
		horizon.setDuration(12L * day);
		project.recalculate();
		return task;
	}

	private static String menuText(String key) {
		return ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString(key);
	}
}

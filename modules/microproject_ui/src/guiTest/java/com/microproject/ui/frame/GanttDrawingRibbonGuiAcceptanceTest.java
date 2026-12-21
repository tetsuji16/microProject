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

	@Test
	void ribbonRectangleIsDrawnSelectedMovedAndDeletedAndCancelLeavesNothing() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		var project = project("Drawing ribbon");
		var task = addTasks(project);
		try (var app = GuiProjectWindow.open(project)) {
			var frame = app.manager().getCurrentFrame();
			var chart = frame.getGanttView().getGantt();
			selectTask(app, frame, chart, task);
			AbstractButton tab = GuiAcceptanceSupport.findShowingButtonByText(app.window(), menuText("GanttChartFormat.contextualTitle"));
			WindowAcceptanceAssertions.clickComponent(app.robot(), tab);
			GuiAcceptanceSupport.await(() -> onEdt(tab::isSelected), "Gantt Chart Format tab did not activate");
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
			clickRibbon(app, "RibbonDrawTextBox");
			java.util.function.Supplier<javax.swing.JDialog> prompt = () -> onEdt(() -> java.util.Arrays.stream(java.awt.Window.getWindows())
				.filter(w -> w instanceof javax.swing.JDialog jd && w.isShowing() && menuText("RibbonDrawTextBox.text").equals(jd.getTitle()))
				.map(javax.swing.JDialog.class::cast).findFirst().orElse(null));
			GuiAcceptanceSupport.await(() -> prompt.get() != null, "text box prompt did not open");
			var dialog = prompt.get();
			Component field = onEdt(() -> com.microproject.ui.menu.testsupport.UiComponentWalker.flatten(dialog).stream()
				.filter(c -> "ganttDrawingText".equals(c.getName())).findFirst().orElseThrow());
			WindowAcceptanceAssertions.clickComponent(app.robot(), field);
			key(app.robot(), KeyEvent.VK_H);
			key(app.robot(), KeyEvent.VK_I);
			WindowAcceptanceAssertions.clickComponent(app.robot(),
				GuiAcceptanceSupport.findShowingButtonByText(dialog, javax.swing.UIManager.getString("OptionPane.okButtonText")));
			GuiAcceptanceSupport.await(() -> onEdt(() -> !dialog.isShowing()), "text box prompt did not close");
			GuiAcceptanceSupport.await(() -> onEdt(chart::isDrawingGestureArmed), "text box tool was not armed");
			drag(app.robot(), tx, y0, tx + 40, y1, null);
			GuiAcceptanceSupport.await(() -> onEdt(() -> project.getGanttDrawings().size() == 3), "text box was not added");
			var box = project.getGanttDrawings().getDrawings().get(2);
			assertEquals(GanttDrawing.Kind.TEXT_BOX, box.kind());
			assertEquals("hi", box.text());
			shot(app, "5-line-and-text-box");
		}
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

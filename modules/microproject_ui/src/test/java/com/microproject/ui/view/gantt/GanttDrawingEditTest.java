/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.view.gantt;

import com.microproject.model.gantt.GanttDrawing;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.view.configuration.SpreadSheetCategories;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GanttDrawingEditTest {
	@Test
	void clickSelectsMoveIsOneUndoAndDeleteIsOneUndo() throws Exception {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("edit", undo), undo);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		project.recalculate();
		var drawing = project.getGanttDrawings().add(project, GanttDrawing.Kind.RECTANGLE, task.getUniqueId(),
				GanttDrawing.AnchorSide.START, 10, 8, 30, 12, 0xff000000, 0xff00ff00, "");
		project.getUndoController().clear();
		SwingUtilities.invokeAndWait(() -> {
			var ref = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			var cache = NodeModelCacheFactory.getInstance().createFilteredCache(ref, "drawing-edit", null);
			var view = new Gantt(project, "Gantt");
			try {
				cache.update();
				view.setCache(cache);
				view.setCoord(new CoordinatesConverter(project));
				view.setSize(1000, 200);
				var node = cache.getVisibleNodes().getProjectionIndex().nodeAt(0);
				int x = (int) Math.round(view.getCoord().toX(node.getStart())) + 20, y = 14;
				// Click on empty chart space selects nothing.
				fire(view, MouseEvent.MOUSE_PRESSED, x + 400, 150);
				fire(view, MouseEvent.MOUSE_RELEASED, x + 400, 150);
				assertEquals(0, view.getSelectedDrawingId());
				// Press, drag, release moves by the pointer delta with exactly one undo step.
				fire(view, MouseEvent.MOUSE_PRESSED, x, y);
				assertEquals(drawing.id(), view.getSelectedDrawingId());
				fire(view, MouseEvent.MOUSE_DRAGGED, x + 5, y + 3);
				fire(view, MouseEvent.MOUSE_DRAGGED, x + 12, y + 7);
				assertEquals(10, project.getGanttDrawings().find(drawing.id()).x(), "no edit before release");
				fire(view, MouseEvent.MOUSE_RELEASED, x + 12, y + 7);
				var moved = project.getGanttDrawings().find(drawing.id());
				assertEquals(22, moved.x());
				assertEquals(15, moved.y());
				project.getUndoController().undo();
				assertEquals(10, project.getGanttDrawings().find(drawing.id()).x());
				project.getUndoController().redo();
				assertEquals(22, project.getGanttDrawings().find(drawing.id()).x());
				// Delete removes the selected drawing as one undo step.
				assertTrue(view.deleteSelectedDrawing());
				assertTrue(project.getGanttDrawings().isEmpty());
				project.getUndoController().undo();
				assertEquals(22, project.getGanttDrawings().find(drawing.id()).x());
				// Delete on a selected drawing is consumed and removes it.
				fire(view, MouseEvent.MOUSE_PRESSED, x + 12, y + 7);
				fire(view, MouseEvent.MOUSE_RELEASED, x + 12, y + 7);
				assertEquals(drawing.id(), view.getSelectedDrawingId());
				assertTrue(pressDelete(view));
				assertTrue(project.getGanttDrawings().isEmpty());
				// A selection whose drawing has gone is dropped by Delete instead of acting on the missing drawing.
				project.getUndoController().undo();
				fire(view, MouseEvent.MOUSE_PRESSED, x + 12, y + 7);
				fire(view, MouseEvent.MOUSE_RELEASED, x + 12, y + 7);
				long selected = view.getSelectedDrawingId();
				assertEquals(drawing.id(), selected);
				project.runModelMutation(applied -> {
					applied.run();
					project.getGanttDrawings().remove(project, selected);
					return true;
				});
				pressDelete(view);
				assertEquals(0, view.getSelectedDrawingId());
			} finally {
				view.cleanUp(); cache.close(); ref.close();
			}
		});
	}

	@Test
	void aCollaborativeProjectKeepsItsDrawingsOnMoveAndDelete() throws Exception {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("edit-shared", undo), undo);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		project.recalculate();
		var drawing = project.getGanttDrawings().add(project, GanttDrawing.Kind.RECTANGLE, task.getUniqueId(),
				GanttDrawing.AnchorSide.START, 10, 8, 30, 12, 0xff000000, 0xff00ff00, "");
		project.getUndoController().clear();
		var session = new com.microproject.collaboration.CollaborationSession(project,
				java.nio.file.Path.of("build", "shared.mpo").toString(), "alice");
		SwingUtilities.invokeAndWait(() -> {
			var ref = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			var cache = NodeModelCacheFactory.getInstance().createFilteredCache(ref, "drawing-shared", null);
			var view = new Gantt(project, "Gantt");
			try {
				cache.update();
				view.setCache(cache);
				view.setCoord(new CoordinatesConverter(project));
				view.setSize(1000, 200);
				project.setCollaborationSession(session);
				int x = (int) Math.round(view.getCoord().toX(task.getStart())) + 20, y = 14;
				fire(view, MouseEvent.MOUSE_PRESSED, x, y);
				assertEquals(drawing.id(), view.getSelectedDrawingId());
				fire(view, MouseEvent.MOUSE_DRAGGED, x + 12, y + 7);
				fire(view, MouseEvent.MOUSE_RELEASED, x + 12, y + 7);
				assertEquals(drawing, project.getGanttDrawings().find(drawing.id()), "no move while shared");
				assertFalse(view.deleteSelectedDrawing(), "no delete while shared");
				assertTrue(pressDelete(view), "Delete stays with the selected drawing instead of the task row");
				assertEquals(1, project.getGanttDrawings().size());
				assertFalse(project.getUndoController().canUndo());
			} finally {
				project.setCollaborationSession(null);
				view.cleanUp(); cache.close(); ref.close();
			}
		});
		session.stop();
	}

	@Test
	void deleteUndoRedoKeepTheTaskRowSelected() throws Exception {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("edit-selection", undo), undo);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		// Several rows: a schedule refresh then reports one multi-row update to the table.
		for (int i = 0; i < 2; i++) {
			var other = project.createScriptedTask();
			project.connectTask(other);
			project.getTaskOutlines().addToAll(other, null);
		}
		project.recalculate();
		var drawing = project.getGanttDrawings().add(project, GanttDrawing.Kind.RECTANGLE, task.getUniqueId(),
				GanttDrawing.AnchorSide.START, 10, 8, 30, 12, 0xff000000, 0xff00ff00, "");
		project.getUndoController().clear();
		var ref = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		var holder = new com.microproject.ui.view.model.cache.NodeModelCache[1];
		Gantt[] views = new Gantt[1];
		SpreadSheet[] sheets = new SpreadSheet[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				var view = views[0] = new Gantt(project, "Gantt");
				var sheet = sheets[0] = new SpreadSheet();
				var cache = holder[0] = NodeModelCacheFactory.getInstance().createFilteredCache(ref, "drawing-selection", null);
				cache.update();
				view.setCache(cache);
				view.setCoord(new CoordinatesConverter(project));
				view.setSize(1000, 200);
				sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
				SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
						"Spreadsheet.Task.entry", true);
				sheet.getSelectionModel().setSelectionInterval(0, 0);
				view.selectDrawing(drawing.id());
			});
			var view = views[0];
			var sheet = sheets[0];
			SwingUtilities.invokeAndWait(() -> assertTrue(view.deleteSelectedDrawing()));
			settle();
			assertSelected(sheet, "Delete");
			SwingUtilities.invokeAndWait(() -> project.getUndoController().undo());
			settle();
			assertEquals(1, project.getGanttDrawings().size());
			assertSelected(sheet, "Undo");
			SwingUtilities.invokeAndWait(() -> project.getUndoController().redo());
			settle();
			assertTrue(project.getGanttDrawings().isEmpty());
			assertSelected(sheet, "Redo");
			assertFalse(project.getUndoController().canRedo());
			SwingUtilities.invokeAndWait(() -> project.getUndoController().undo());
			settle();
			assertFalse(project.getUndoController().canUndo(), "Delete and restore are one undo step each");
		} finally {
			SwingUtilities.invokeAndWait(() -> { if (views[0] != null) views[0].cleanUp(); if (holder[0] != null) holder[0].close(); ref.close(); });
		}
	}

	/** Lets the asynchronous cache and table refresh that follows a model change run. */
	private static void settle() throws Exception {
		for (int i = 0; i < 20; i++) {
			Thread.sleep(25);
			SwingUtilities.invokeAndWait(() -> { });
		}
	}

	private static void assertSelected(SpreadSheet sheet, String step) {
		assertArrayEquals(new int[] { 0 }, sheet.getSelectedRows(), "task row stays selected after " + step);
	}

	private static boolean pressDelete(Gantt view) {
		var event = new KeyEvent(view, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, KeyEvent.VK_DELETE,
				KeyEvent.CHAR_UNDEFINED);
		return view.processKeyBinding(KeyStroke.getKeyStrokeForEvent(event), event, JComponent.WHEN_FOCUSED, true);
	}

	private static void fire(Gantt view, int id, int x, int y) {
		view.dispatchEvent(new MouseEvent(view, id, System.currentTimeMillis(),
				id == MouseEvent.MOUSE_RELEASED ? 0 : MouseEvent.BUTTON1_DOWN_MASK, x, y, 1, false, MouseEvent.BUTTON1));
	}
}

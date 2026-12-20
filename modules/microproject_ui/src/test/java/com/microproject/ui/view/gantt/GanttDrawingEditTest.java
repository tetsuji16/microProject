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

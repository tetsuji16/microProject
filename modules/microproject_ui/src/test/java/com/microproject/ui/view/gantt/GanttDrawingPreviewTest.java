/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.microproject.model.gantt.GanttDrawing;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.undo.DataFactoryUndoController;
import java.awt.image.BufferedImage;
import java.awt.event.MouseEvent;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/** While a drawing is dragged the shape itself is painted at the pointer; the project changes only on release (#1416). */
class GanttDrawingPreviewTest {
	@Test
	void shapeFollowsThePointerBeforeReleaseAndTheProjectChangesOnlyOnRelease() throws Exception {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("preview", undo), undo);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		project.recalculate();
		var drawing = project.getGanttDrawings().add(project, GanttDrawing.Kind.RECTANGLE, task.getUniqueId(),
				GanttDrawing.AnchorSide.START, 10, 8, 30, 12, 0xff000000, 0xff00ff00, "");
		project.getUndoController().clear();
		SwingUtilities.invokeAndWait(() -> {
			var ref = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			var cache = NodeModelCacheFactory.getInstance().createFilteredCache(ref, "drawing-preview", null);
			var view = new Gantt(project, "Gantt");
			try {
				cache.update();
				view.setCache(cache);
				view.setCoord(new CoordinatesConverter(project));
				view.setSize(1000, 200);
				var node = cache.getVisibleNodes().getProjectionIndex().nodeAt(0);
				int anchor = (int) Math.round(view.getCoord().toX(node.getStart()));
				int x = anchor + 20, y = 14;
				assertEquals(0, view.getDrawingPreviewId());
				fire(view, MouseEvent.MOUSE_PRESSED, x, y);
				fire(view, MouseEvent.MOUSE_DRAGGED, x + 60, y);
				assertEquals(drawing.id(), view.getDrawingPreviewId());
				assertEquals(60, view.getDrawingPreviewDelta().x);
				var image = new BufferedImage(1000, 200, BufferedImage.TYPE_INT_ARGB);
				var g = image.createGraphics();
				view.paint(g);
				g.dispose();
				int centerY = 14;
				assertEquals(0xff00ff00, image.getRGB(anchor + 10 + 60 + 15, centerY), "shape painted at the dragged position");
				assertEquals(10, project.getGanttDrawings().find(drawing.id()).x(), "no edit before release");
				fire(view, MouseEvent.MOUSE_RELEASED, x + 60, y);
				assertEquals(0, view.getDrawingPreviewId());
				assertNull(view.getDrawingPreviewDelta());
				assertEquals(70, project.getGanttDrawings().find(drawing.id()).x());
			} finally {
				view.cleanUp(); cache.close(); ref.close();
			}
		});
	}

	private static void fire(Gantt view, int id, int x, int y) {
		view.dispatchEvent(new MouseEvent(view, id, System.currentTimeMillis(),
				id == MouseEvent.MOUSE_RELEASED ? 0 : MouseEvent.BUTTON1_DOWN_MASK, x, y, 1, false, MouseEvent.BUTTON1));
	}
}

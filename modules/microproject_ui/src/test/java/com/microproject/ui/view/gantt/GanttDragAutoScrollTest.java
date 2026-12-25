/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Point;
import java.lang.reflect.Method;
import java.time.Instant;

import javax.swing.JViewport;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.view.graph.GraphInteractor;
import com.microproject.undo.DataFactoryUndoController;

/** Drag auto-scroll starts near the visible edge, also on a chart that is only a little wider than its margin. */
class GanttDragAutoScrollTest {
	private static final Point ORIGIN = new Point(216, 100);

	@Test
	void narrowChartDoesNotScrollWhileThePointerIsAwayFromItsEdges() throws Exception {
		assertEquals(ORIGIN, viewPositionAfterDragTo(234, 400, 188, 200), "46 px inside the right edge");
		assertEquals(ORIGIN, viewPositionAfterDragTo(234, 400, 46, 200), "46 px inside the left edge");
		assertEquals(ORIGIN, viewPositionAfterDragTo(234, 400, 117, 200), "middle of the chart");
		assertEquals(ORIGIN, viewPositionAfterDragTo(800, 180, 400, 130), "50 px inside the bottom edge of a low chart");
	}

	@Test
	void narrowChartStillScrollsAtAndBeyondItsEdges() throws Exception {
		assertEquals(new Point(246, 100), viewPositionAfterDragTo(234, 400, 225, 200), "9 px inside the right edge");
		assertEquals(new Point(186, 100), viewPositionAfterDragTo(234, 400, 9, 200), "9 px inside the left edge");
		assertEquals(new Point(321, 100), viewPositionAfterDragTo(234, 400, 300, 200), "beyond the right edge");
	}

	@Test
	void wideChartKeepsItsHundredPixelMargin() throws Exception {
		assertEquals(ORIGIN, viewPositionAfterDragTo(1000, 800, 899, 400), "101 px inside the right edge");
		assertEquals(new Point(266, 100), viewPositionAfterDragTo(1000, 800, 950, 400), "50 px inside the right edge");
		assertEquals(new Point(216, 150), viewPositionAfterDragTo(1000, 800, 500, 750), "50 px inside the bottom edge");
	}

	/** One drag step with the pointer at the given offset inside a viewport of the given size. */
	private static Point viewPositionAfterDragTo(int width, int height, int pointerX, int pointerY) throws Exception {
		Point[] result = new Point[1];
		Exception[] failure = new Exception[1];
		SwingUtilities.invokeAndWait(() -> {
			Gantt gantt = newGantt();
			try {
				gantt.setPreferredSize(new java.awt.Dimension(3000, 2000));
				JViewport viewport = new JViewport();
				viewport.setView(gantt);
				viewport.setSize(width, height);
				viewport.doLayout();
				gantt.setSize(3000, 2000);
				viewport.validate();
				viewport.setViewPosition(ORIGIN);
				Method scroll = GraphInteractor.class.getDeclaredMethod("scrollToVisible", int.class, int.class);
				scroll.setAccessible(true);
				scroll.invoke(gantt.getInteractor(), ORIGIN.x + pointerX, ORIGIN.y + pointerY);
				result[0] = viewport.getViewPosition();
			} catch (ReflectiveOperationException e) {
				failure[0] = e;
			} finally {
				gantt.cleanUp();
			}
		});
		if (failure[0] != null)
			throw failure[0];
		return result[0];
	}

	private static Gantt newGantt() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = Project.createProject(
			ResourcePool.createRourcePool("drag-auto-scroll-test", undoController), undoController);
		long projectStart = Instant.parse("2025-01-06T08:00:00Z").toEpochMilli();
		project.setStart(projectStart);
		project.setEnd(projectStart + 300L * 24 * 60 * 60 * 1000);
		return new Gantt(project, "Gantt");
	}
}

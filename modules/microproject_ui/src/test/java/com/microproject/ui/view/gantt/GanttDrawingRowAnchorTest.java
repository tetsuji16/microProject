/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.microproject.configuration.Dictionary;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.node.Node;
import com.microproject.model.gantt.GanttDrawing;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectTaskKey;
import com.microproject.node.model.DefaultNodeModel;
import com.microproject.node.model.NodeModel;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.ui.export.svg.GanttSVGRenderer;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ProjectionRowKey;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.model.cache.ViewNodeModelCache;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.ui.view.views.RowHeights;
import com.microproject.undo.DataFactoryUndoController;
import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/** A drawing keeps its place in the row of its anchor task, wherever that row goes (#3190). */
class GanttDrawingRowAnchorTest {
	private static final int FILL = 0xff10cd65, EDGE = 0xffa522ef;
	private static final int Y = 4, HEIGHT = 10;

	@Test
	void drawingFollowsTheRowOfItsAnchorTask() throws Exception {
		Dictionary.getInstance();
		var project = project("rows");
		var summary = task(project, "Summary");
		var first = task(project, "Alpha");
		var second = task(project, "Beta");
		var anchor = task(project, "Anchor");
		var model = (DefaultNodeModel) project.getTaskModel();
		model.indent(List.of(model.search(first), model.search(second)), 1, NodeModel.NORMAL);
		project.recalculate();
		var drawing = project.getGanttDrawings().add(project, GanttDrawing.Kind.RECTANGLE, anchor.getUniqueId(),
				GanttDrawing.AnchorSide.START, 5, Y, 30, HEIGHT, EDGE, FILL, "");
		project.getUndoController().clear();
		SwingUtilities.invokeAndWait(() -> {
			try (var chart = new Chart(project)) {
				var view = chart.view;
				assertDrawnInRow(chart, project, anchor, "initial");

				var summaryNode = chart.cache.getGraphicNode(model.search(summary));
				((ViewNodeModelCache) chart.cache).expandNodes(List.of((GraphicNode) summaryNode), false);
				chart.cache.update();
				assertDrawnInRow(chart, project, anchor, "summary collapsed");
				((ViewNodeModelCache) chart.cache).expandNodes(List.of((GraphicNode) summaryNode), true);
				chart.cache.update();
				assertDrawnInRow(chart, project, anchor, "summary expanded");

				chart.cache.newNodeBefore((Node) model.search(summary));
				chart.cache.update();
				assertDrawnInRow(chart, project, anchor, "row inserted above");

				((ViewNodeModelCache) chart.cache).getViewTransformer().setUserSorter("Sorter.Name", true);
				chart.cache.update();
				assertDrawnInRow(chart, project, anchor, "sorted by name");

				view.setRowHeight(42);
				view.getRowHeights().setRowHeight(0, 70);
				assertDrawnInRow(chart, project, anchor, "row heights changed");

				// A drag, its Undo and its Redo keep the offset from the row.
				int x = chart.x(anchor) + 10, y = chart.top(project, anchor) + Y + 5;
				fire(view, MouseEvent.MOUSE_PRESSED, x, y);
				fire(view, MouseEvent.MOUSE_DRAGGED, x + 40, y + 6);
				fire(view, MouseEvent.MOUSE_RELEASED, x + 40, y + 6);
				assertEquals(Y + 6, project.getGanttDrawings().find(drawing.id()).y(), "moved offset");
				assertEquals(FILL, pixels(view::paint).getRGB(x + 40, y + 6), "painted where it was dropped");
				project.getUndoController().undo();
				assertDrawnInRow(chart, project, anchor, "undo of the move");
				project.getUndoController().redo();
				assertEquals(FILL, pixels(view::paint).getRGB(x + 40, y + 6), "redo of the move");
				project.getUndoController().undo();
			}
		});

		var bytes = new ByteArrayOutputStream();
		assertEquals(true, new MpoFileImporter().saveProject(project, bytes));
		var opened = new MpoFileImporter().loadProject(new ByteArrayInputStream(bytes.toByteArray()));
		var openedAnchor = opened.findByUniqueId(anchor.getUniqueId());
		assertNotNull(openedAnchor);
		SwingUtilities.invokeAndWait(() -> {
			try (var chart = new Chart(opened)) {
				assertDrawnInRow(chart, opened, (NormalTask) openedAnchor, "saved and reopened");

				var export = new GanttSVGRenderer();
				export.init(opened, chart.cache, null, new ArrayList<>(), -1, true);
				var rows = new RowHeights(65, chart.cache.getSize());
				export.setRowHeights(rows);
				var params = (com.microproject.ui.view.spreadsheet.SpreadSheetParamsImpl) export.getParams();
				int left = params.getSpreadSheetBounds().width + chart.x((NormalTask) openedAnchor);
				int y = params.getConfiguration().getColumnHeaderHeight()
						+ rows.yOf(chart.row(opened, (NormalTask) openedAnchor)) + Y + 5;
				assertEquals(FILL, pixels(g -> { g.translate(40 - left, 0); export.paint(g); }).getRGB(50, y), "SVG export");
				var printCopy = export.createSafePrintCopy();
				assertEquals(FILL, pixels(g -> { g.translate(40 - left, 0); printCopy.paint(g); }).getRGB(50, y), "print copy");
			}
		});
	}

	private static void assertDrawnInRow(Chart chart, Project project, NormalTask task, String step) {
		int x = chart.x(task) + 10, y = chart.top(project, task) + Y + 5;
		assertEquals(FILL, pixels(chart.view::paint).getRGB(x, y), "painted in the anchor row: " + step);
		chart.view.selectDrawing(0);
		fire(chart.view, MouseEvent.MOUSE_PRESSED, x, y);
		fire(chart.view, MouseEvent.MOUSE_RELEASED, x, y);
		assertEquals(project.getGanttDrawings().getDrawings().get(0).id(), chart.view.getSelectedDrawingId(), "hit: " + step);
		chart.view.selectDrawing(0);
	}

	private static final class Chart implements AutoCloseable {
		final ReferenceNodeModelCache reference;
		final NodeModelCache cache;
		final Gantt view;

		Chart(Project project) {
			reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "drawing-rows", null);
			view = new Gantt(project, "Gantt");
			cache.update();
			view.setCache(cache);
			view.setCoord(new CoordinatesConverter(project));
			view.setSize(1000, 400);
		}

		int row(Project project, NormalTask task) {
			return cache.getVisibleNodes().getProjectionIndex().rowForKey(new ProjectionRowKey.TaskRow(
					new ProjectTaskKey(project, project.getUniqueId(), task.getUniqueId()), 0));
		}

		/** Also keeps the row count in step with the projection, which the view does for the real window. */
		int top(Project project, NormalTask task) {
			view.getRowHeights().setRowCount(cache.getSize());
			return view.getRowHeights().yOf(row(project, task));
		}

		int x(NormalTask task) {
			return (int) Math.round(view.getCoord().toX(task.getStart()));
		}

		@Override public void close() {
			view.cleanUp();
			cache.close();
			reference.close();
		}
	}

	private static Project project(String name) {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.initialize(false, false);
		return project;
	}

	private static NormalTask task(Project project, String name) {
		var task = project.createScriptedTask();
		task.setName(name);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		return task;
	}

	private static BufferedImage pixels(Consumer<Graphics2D> draw) {
		var image = new BufferedImage(1000, 400, BufferedImage.TYPE_INT_ARGB);
		var g = image.createGraphics();
		try {
			g.setClip(0, 0, image.getWidth(), image.getHeight());
			draw.accept(g);
		} finally {
			g.dispose();
		}
		return image;
	}

	private static void fire(Gantt view, int id, int x, int y) {
		view.dispatchEvent(new MouseEvent(view, id, System.currentTimeMillis(),
				id == MouseEvent.MOUSE_RELEASED ? 0 : MouseEvent.BUTTON1_DOWN_MASK, x, y, 1, false, MouseEvent.BUTTON1));
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.gantt;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.ui.view.model.cache.*;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.view.configuration.*;
import com.microproject.view.configuration.shape.PredefinedShape;

class GanttViewOwnedShapeTest {
	@Test
	void updatingSmallShapeInSecondViewCannotChangeFirstViewHitRegion() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			var project = Project.createProject(ResourcePool.createRourcePool("two-view-shape",undo),undo);
			project.initialize(false,false);
			project.createScriptedTask().setName("shared scheduled task");
			project.recalculate();
			var reference = NodeModelCacheFactory.createTaskNodeModelCache(project,project.getTaskModel());
			var cacheA = NodeModelCacheFactory.getInstance().createFilteredCache(reference,"shape-A",null);
			var cacheB = NodeModelCacheFactory.getInstance().createFilteredCache(reference,"shape-B",null);
			var a = view(project,cacheA,PredefinedShape.FULL_HEIGHT);
			var b = view(project,cacheB,PredefinedShape.QUARTER_HEIGHT_CENTER);
			try {
				var nodeA = cacheA.getVisibleNodes().getProjectionIndex().nodeAt(0);
				var nodeB = cacheB.getVisibleNodes().getProjectionIndex().nodeAt(0);
				assertSame(nodeA,nodeB,"show that separate view projections currently share a GraphicNode");
				var rendererA = ((GanttUI)a.getUI()).getGanttRenderer();
				var rendererB = ((GanttUI)b.getUI()).getGanttRenderer();
				rendererA.updateShape(nodeA);
				double tallHeight = shape(rendererA,nodeA)[1];
				assertTrue(tallHeight >= 8,"fixture must generate full-height configured geometry: "+tallHeight);
				var ui = (GanttUI)a.getUI();
				double x = a.getCoord().toX((nodeA.getStart()+nodeA.getEnd())/2);
				double y = ui.getBarY(0)+shape(rendererA,nodeA)[0]+tallHeight-1;
				assertNotNull(ui.getNodeAt(x,y),"A really hits its own full-height shape first");
				rendererB.updateShape(nodeB);
				double smallHeight=shape(rendererB,nodeB)[1];
				assertTrue(smallHeight < tallHeight/2,
					"fixture must generate distinct configured shape heights, initial="+tallHeight+" next="+smallHeight);
				assertNotNull(ui.getNodeAt(x,y),"B updating its quarter-height shape must not affect A's hit region");
				var print = new GanttParamsImpl();
				print.setCache(cacheA);
				print.setCoord(a.getCoord());
				print.setBarStyles(b.getBarStyles());
				print.setRowHeights(a.getRowHeights().copy());
				var out = new GanttRenderer(print);
				out.updateShape(nodeA);
				assertEquals(smallHeight,shape(out,nodeA)[1],"offscreen uses its own shape style");
				assertEquals(tallHeight,shape(rendererA,nodeA)[1],"offscreen shape operations must not modify the screen");
				assertNotNull(ui.getNodeAt(x,y));
				assertEquals(project.getMutationState().revision(),
					cacheA.getVisibleNodes().getProjectionIndex().modelRevision());
				try (var change = project.getMutationState().begin()) { change.commit(true); }
				assertNull(ui.getNodeAt(x,y), "reject hits while a newer committed model lacks a new projection");
				cacheA.update();
				assertNotNull(ui.getNodeAt(x,y), "rebound projection can hit with view-owned geometry");

			} finally {
				a.cleanUp(); b.cleanUp(); cacheA.close(); cacheB.close(); reference.close();
			}
		});
	}

	@Test
	void anotherViewAndPartialPaintCannotReplaceAnAlreadyPaintedLink() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			var project = Project.createProject(ResourcePool.createRourcePool("two-view-link", undo), undo);
			project.initialize(false, false);
			var predecessor = project.createScriptedTask();
			var successor = project.createScriptedTask();
			predecessor.setName("Predecessor");
			successor.setName("Successor");
			try {
				com.microproject.model.dependency.DependencyService.getInstance().newDependency(predecessor, successor,
					com.microproject.model.dependency.DependencyType.FS, 0L, this);
			} catch (Exception e) {
				throw new AssertionError("Failed to build linked-task fixture", e);
			}
			project.recalculate();
			var reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			var cacheA = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "edge-A", null);
			var cacheB = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "edge-B", null);
			var a = view(project, cacheA, PredefinedShape.FULL_HEIGHT);
			var b = view(project, cacheB, PredefinedShape.QUARTER_HEIGHT_CENTER);
			var graphics = new java.awt.image.BufferedImage(1000, 600,
				java.awt.image.BufferedImage.TYPE_INT_ARGB).createGraphics();
			try {
				var edge = (GraphicDependency) cacheA.getEdgeElementAt(0);
				assertSame(edge, cacheB.getEdgeElementAt(0), "fixture shares a real reference-cache edge");
				var uiA = (GanttUI) a.getUI();
				var uiB = (GanttUI) b.getUI();
				var rendererA = uiA.getGanttRenderer();
				var rendererB = uiB.getGanttRenderer();

				a.setRowHeight(92);
				a.setSize(1000, 500);
				rendererA.paintLink(graphics, edge);
				var originalPath = rendererA.paintedLinkPath(edge);
				var target = edgeTarget(originalPath);
				assertSame(edge, uiA.getLinkAt(target.x, target.y).getObject());
				rendererB.paintLink(graphics, edge);
				assertNotSame(originalPath, rendererB.paintedLinkPath(edge));
				assertNotEquals(originalPath.getBounds2D(), rendererB.paintedLinkPath(edge).getBounds2D());
				assertSame(edge, uiA.getLinkAt(target.x, target.y).getObject(),
					"another view drawing a shared edge must not change what A can hit");

				var print = new com.microproject.ui.export.svg.GanttSVGRenderer();
				print.init(project, cacheB, null, new java.util.ArrayList<>(), -1, true);
				print.setRowHeights(new com.microproject.ui.view.views.RowHeights(44, cacheB.getSize()));
				var params = (GanttParams) print.getParams();
				params.setLeftPartVisible(false);
				graphics.setClip(0, 0, 400, 200);
				print.paint(graphics);
				var printedPath = print.copyPaintedLinkPath(edge);
				assertFalse(printedPath.getBounds2D().isEmpty(), "the print renderer drew the real link");
				assertNotEquals(originalPath.getBounds2D(), printedPath.getBounds2D());
				var printCopy = (com.microproject.ui.export.svg.GanttSVGRenderer) print.createSafePrintCopy();
				assertNotSame(params.getRouting(), printCopy.getParams().getRouting(),
					"print worker copies cannot share routing scratch");
				graphics.setClip(0, 0, 400, 200);
				printCopy.paint(graphics);
				assertEquals(printedPath.getBounds2D(), printCopy.copyPaintedLinkPath(edge).getBounds2D(),
					"the detached router preserves the print geometry");
				assertSame(edge, uiA.getLinkAt(target.x, target.y).getObject(),
					"offline route geometry is also independent from the screen");

				// Repaint a clip that does not intersect the endpoint rows.
				a.setSize(1000, 524); // Exposed bottom strip only.
				graphics.setClip(0, 500, 100, 24);
				rendererA.paint(graphics);
				assertSame(originalPath, rendererA.paintedLinkPath(edge),
					"clip-only repaint preserves the already painted edge path");
				assertSame(edge, uiA.getLinkAt(target.x, target.y).getObject());

				// Repaint a clip that does intersect the edge. A warmed route reuses its buffer.
				graphics.setClip(0, 0, 400, 100);
				rendererA.paint(graphics);
				assertSame(originalPath, rendererA.paintedLinkPath(edge));
				assertSame(edge, uiA.getLinkAt(target.x, target.y).getObject());

				// Row-height and model changes invalidate previously painted coordinates, even before repaint.
				a.setRowHeight(70);
				assertNull(uiA.getLinkAt(target.x, target.y), "row size changed without a new paint");
				rendererA.paintLink(graphics, edge);
				var resizedTarget = edgeTarget(rendererA.paintedLinkPath(edge));
				assertSame(edge, uiA.getLinkAt(resizedTarget.x, resizedTarget.y).getObject());
				long origin = a.getCoord().getOrigin();
				a.getCoord().extendViewBefore(14);
				assertNotEquals(origin, a.getCoord().getOrigin(), "fixture must move the time origin");
				assertNull(uiA.getLinkAt(resizedTarget.x, resizedTarget.y), "time origin changed without a new paint");
				rendererA.paintLink(graphics, edge);
				var zoomedTarget = edgeTarget(rendererA.paintedLinkPath(edge));
				assertSame(edge, uiA.getLinkAt(zoomedTarget.x, zoomedTarget.y).getObject());
				// Stress the actual paint loop with many distinct wrappers. A partial repaint
				// outside their rows must not discard or reroute already painted links.
				var visible = cacheA.getVisibleDependencies().getElements();
				var originalEdges = java.util.List.copyOf(visible);
				try {
					for (int i = 1; i < 1_000; i++)
						visible.add(new GraphicDependency(edge.getPredecessor(), edge.getSuccessor(), edge.getDependency()));
					graphics.setClip(0, 0, 400, 200);
					rendererA.paint(graphics);
					var warmRoutes = visible.stream().map(rendererA::paintedLinkPath).toList();
					assertTrue(warmRoutes.stream().allMatch(java.util.Objects::nonNull));
					graphics.setClip(0, 500, 100, 24);
					rendererA.paint(graphics);
					graphics.setClip(0, 0, 400, 200);
					rendererA.paint(graphics);
					for (int i = 0; i < warmRoutes.size(); i++)
						assertSame(warmRoutes.get(i), rendererA.paintedLinkPath(visible.get(i)),
							"clip repaint may reuse but must not recreate the 1,000 established path buffers");
				} finally {
					visible.clear();
					visible.addAll(originalEdges);
				}

				try (var change = project.getMutationState().begin()) { change.commit(true); }
				assertNull(uiA.getLinkAt(zoomedTarget.x, zoomedTarget.y), "model advanced without a fresh projection");
			} finally {
				graphics.dispose(); a.cleanUp(); b.cleanUp(); cacheA.close(); cacheB.close(); reference.close();
			}
		});
	}

	private static java.awt.geom.Point2D.Double edgeTarget(java.awt.Shape path) {
		var iterator = path.getPathIterator(null);
		double[] point = new double[6];
		double x = 0, y = 0, best = 0;
		var target = new java.awt.geom.Point2D.Double();
		while (!iterator.isDone()) {
			int type = iterator.currentSegment(point);
			if (type == java.awt.geom.PathIterator.SEG_LINETO) {
				double length = Math.abs(point[1] - y);
				if (length > best) {
					best = length;
					target.setLocation((x + point[0]) / 2, (y + point[1]) / 2);
				}
			}
			x = point[0];
			y = point[1];
			iterator.next();
		}
		assertTrue(best > 0, "fixture has a non-empty routed connector");
		return target;
	}

	private static double[] shape(GanttRenderer renderer, GraphicNode node) {
		var shape = renderer.barShapeFor(node);
		assertTrue(shape.rendered());
		return new double[]{shape.offset(),shape.height()};
	}

	@Test
	void actualGanttEndpointShapesIncreasePaintAtBothEndsWithoutChangingTheRoute() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			var project = Project.createProject(ResourcePool.createRourcePool("gantt-endpoints", undo), undo);
			project.initialize(false, false);
			var first = project.createScriptedTask();
			var second = project.createScriptedTask();
			try {
				com.microproject.model.dependency.DependencyService.getInstance().newDependency(first, second,
					com.microproject.model.dependency.DependencyType.FS, 0L, this);
			} catch (Exception failure) {
				throw new AssertionError(failure);
			}
			project.recalculate();
			var reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			var cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "gantt-endpoints", null);
			var format = new BarFormat();
			var gantt = view(project, cache, PredefinedShape.FULL_HEIGHT, format);
			try {
				gantt.setSize(1000, 500);
				gantt.setRowHeight(50);
				var renderer = ((GanttUI) gantt.getUI()).getGanttRenderer();
				var edge = (GraphicDependency) cache.getEdgeElementAt(0);
				var lineOnly = paintLink(renderer, edge);
				var linePath = renderer.paintedLinkPath(edge).getBounds2D();
				var routing = gantt.getRouting();
				float x0 = routing.getFirstX(), y0 = routing.getFirstY();
				float x1 = routing.getLastX(), y1 = routing.getLastY();
				assertFalse(linePath.isEmpty(), "real Gantt link is routed");
				format.setStart(linkArrow());
				format.setEnd(linkArrow());
				var arrows = paintLink(renderer, edge);
				assertEquals(linePath, renderer.paintedLinkPath(edge).getBounds2D(), "same Gantt link geometry");
				assertTrue(addedPixels(lineOnly, arrows, x0, y0) > 0, "start arrow adds actual pixels at its endpoint");
				assertTrue(addedPixels(lineOnly, arrows, x1, y1) > 0, "end arrow adds actual pixels at its endpoint");
			} finally {
				gantt.cleanUp(); cache.close(); reference.close(); project.dispose();
			}
		});
	}

	private static TexturedShape linkArrow() {
		var shape = new TexturedShape();
		shape.setShapeName("LINK_ARROW1");
		shape.setColorName("RED");
		shape.setPaintName("SOLID");
		shape.setStrokeName("SOLID");
		shape.setShapeScaleX(10);
		shape.setShapeScaleY(5);
		return shape;
	}

	private static java.awt.image.BufferedImage paintLink(GanttRenderer renderer, GraphicDependency edge) {
		var image = new java.awt.image.BufferedImage(1000, 500, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		var graphics = image.createGraphics();
		var stroke = new java.awt.BasicStroke(2f);
		try {
			graphics.setColor(java.awt.Color.ORANGE);
			var paint = new java.awt.GradientPaint(0, 0, java.awt.Color.MAGENTA, 20, 20, java.awt.Color.CYAN);
			graphics.setPaint(paint);
			graphics.setStroke(stroke);
			renderer.paintLink(graphics, edge);
			assertEquals(java.awt.Color.ORANGE, graphics.getColor());
			assertSame(paint, graphics.getPaint());
			assertSame(stroke, graphics.getStroke());
		} finally { graphics.dispose(); }
		return image;
	}

	private static int addedPixels(java.awt.image.BufferedImage before, java.awt.image.BufferedImage after, float x, float y) {
		int count = 0;
		for (int py = Math.max(0, (int)y-12); py < Math.min(after.getHeight(), (int)y+13); py++)
			for (int px = Math.max(0, (int)x-12); px < Math.min(after.getWidth(), (int)x+13); px++)
				if (before.getRGB(px, py) == 0 && after.getRGB(px, py) != 0) count++;
		return count;
	}

	private static Gantt view(Project p, NodeModelCache cache, PredefinedShape shape) {
		return view(p, cache, shape, new BarFormat());
	}

	private static Gantt view(Project p, NodeModelCache cache, PredefinedShape shape, BarFormat linkFormat) {
		var g = new Gantt(p,"Gantt");
		cache.update(); g.setCache(cache); g.setRowHeight(24); g.setCoord(new CoordinatesConverter(p));
		var format = new BarFormat();
		format.setId("custom.shape");
		format.setMain(true);
		format.setRow(1);
        format.setLayer(1);
		format.setFrom("Field.start");
		format.setTo("Field.finish");
		var texture = new TexturedShape();
		texture.setShapeName(shape == PredefinedShape.FULL_HEIGHT ? "FULL_HEIGHT" : "QUARTER_HEIGHT_CENTER");
        texture.setColorName("PURPLE"); texture.setPaintName("DEFAULT"); texture.setStrokeName("FRAMED");
		format.setMiddle(texture);
		g.setBarStyles(new BarStyles() {
			@Override public void apply(Object value, java.util.function.Consumer<Object> sink,
					boolean link,boolean annotation,boolean calendar,boolean grid) {
				if (!annotation && !calendar && !grid) sink.accept(link ? linkFormat : format);
			}
		});
		return g;
	}
}

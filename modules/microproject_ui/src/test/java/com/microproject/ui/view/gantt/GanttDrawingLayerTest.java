/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.gantt;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.gantt.GanttDrawing;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.export.svg.GanttSVGRenderer;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.ui.view.views.RowHeights;
import com.microproject.undo.DataFactoryUndoController;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GanttDrawingLayerTest {
	private static final int FILL = 0xff10cd65, EDGE = 0xffa522ef, TEXT = 0xfffa2354;

	@Test
	void openedMpoDrawingsKeepChartCoordinatesInGanttAndSafePrintCopy() throws Exception {
		var undo = new DataFactoryUndoController();
		var original = Project.createProject(ResourcePool.createRourcePool("drawings", undo), undo);
		original.initialize(false, false);
		var task = original.createScriptedTask();
		task.setName("Design");
		original.recalculate();
		var originalDrawings = original.getGanttDrawings();
		originalDrawings.add(original, GanttDrawing.Kind.RECTANGLE, task.getUniqueId(), GanttDrawing.AnchorSide.START,
				5, 8, 22, 12, EDGE, FILL, "");
		originalDrawings.add(original, GanttDrawing.Kind.LINE, task.getUniqueId(), GanttDrawing.AnchorSide.END,
				8, 5, 12, 0, EDGE, 0, "");
		originalDrawings.add(original, GanttDrawing.Kind.TEXT_BOX, task.getUniqueId(), GanttDrawing.AnchorSide.START,
				80, 3, 80, 24, TEXT, 0, "note");
		var bytes = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(original, bytes));
		var project = new MpoFileImporter().loadProject(new ByteArrayInputStream(bytes.toByteArray()));
		SwingUtilities.invokeAndWait(() -> {
			var ref = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			var cache = NodeModelCacheFactory.getInstance().createFilteredCache(ref, "drawing-test", null);
			var view = new Gantt(project, "Gantt");
			try {
				cache.update();
				view.setCache(cache);
				view.setCoord(new CoordinatesConverter(project));
				view.setRowHeight(42);
				view.setSize(1000, 200);
				var node = cache.getVisibleNodes().getProjectionIndex().nodeAt(0);
				int x = (int)Math.round(view.getCoord().toX(node.getStart()));
				int end = (int)Math.round(CoordinatesConverter.adaptSmallBarEndX(
						view.getCoord().toX(node.getStart()), view.getCoord().toX(node.getEnd()), node, null));
				long revision = project.getMutationState().revision();
				var visible = pixels(view::paint);
				assertEquals(FILL, visible.getRGB(x + 10, 12), "rectangle interior on screen");
				assertEquals(EDGE, visible.getRGB(end + 12, 5), "line attached to finish");
				// Compare to the same outlined, empty box to catch missing glyphs at any antialias setting.
				var textDrawing = project.getGanttDrawings().getDrawings().get(2);
				assertEquals("note", textDrawing.text());
				var populated = project.getGanttDrawings().getDrawings();
				var empty = new ArrayList<>(populated);
				empty.set(2, textDrawing.withFormat(TEXT, 0, ""));
				project.getGanttDrawings().setDrawings(empty);
				var noText = pixels(view::paint);
				project.getGanttDrawings().setDrawings(populated);
				boolean hasGlyphs = false;
				for (int tx = x + 82; tx < x + 157; tx++) for (int ty = 5; ty < 25; ty++)
					hasGlyphs |= visible.getRGB(tx, ty) != noText.getRGB(tx, ty);
				assertTrue(hasGlyphs, "text, not its border");
				view.setRowHeight(80);
				assertEquals(FILL, pixels(view::paint).getRGB(x + 10, 12), "row top of the anchor task, not row midpoint");

				var export = new GanttSVGRenderer();
				export.init(project, cache, null, new ArrayList<>(), -1, true);
				export.setRowHeights(new RowHeights(65, cache.getSize()));
				var params = (com.microproject.ui.view.spreadsheet.SpreadSheetParamsImpl) export.getParams();
				int exportX = params.getSpreadSheetBounds().width + (int)Math.round(params.getCoord().toX(node.getStart()));
				int exportY = params.getConfiguration().getColumnHeaderHeight();
				assertEquals(FILL, pixels(g -> { g.translate(40 - exportX, 0); export.paint(g); }).getRGB(50, exportY + 12));
				var printCopy = export.createSafePrintCopy();
				assertEquals(FILL, pixels(g -> { g.translate(40 - exportX, 0); printCopy.paint(g); }).getRGB(50, exportY + 12));
				// The export carries all three kinds at the same chart positions; the line has zero height.
				var exported = pixels(g -> { g.translate(40 - exportX, 0); export.paint(g); });
				int exportEnd = 40 + end - x;
				assertEquals(EDGE, exported.getRGB(exportEnd + 12, exportY + 5), "exported zero-height line");
				assertEquals(TEXT, exported.getRGB(40 + 90, exportY + 3), "exported text box border");
				var lineHit = GanttDrawingLayer.hit(view.getCoord(), view.getRowHeights(), cache.getVisibleNodes().getProjectionIndex(),
						new java.awt.Point(end + 14, 5));
				assertNotNull(lineHit, "zero-height line is hittable");
				assertEquals(GanttDrawing.Kind.LINE, lineHit.kind());
				PrivacyDisplayMode.toggle(project);
				try {
					assertFalse(hasInk(pixels(view::paint), 0, 0, 1000, 200, TEXT));
					assertFalse(hasInk(pixels(g -> { g.translate(40 - exportX, 0); printCopy.paint(g); }), 0, 0, 1000, 200, TEXT));
				} finally {
					PrivacyDisplayMode.toggle(project);
				}
				assertEquals(revision, project.getMutationState().revision(), "rendering is read-only");
			} finally {
				view.cleanUp(); cache.close(); ref.close();
			}
		});
	}

	private static BufferedImage pixels(Consumer<Graphics2D> draw) {
		var img = new BufferedImage(1000, 200, BufferedImage.TYPE_INT_ARGB);
		var g = img.createGraphics();
		try { g.setClip(0, 0, img.getWidth(), img.getHeight()); draw.accept(g); }
		finally { g.dispose(); }
		return img;
	}

	private static boolean hasInk(BufferedImage image, int x, int y, int w, int h, int rgb) {
		for (int dy = 0; dy < h; dy++) for (int dx = 0; dx < w; dx++)
			if (image.getRGB(x + dx, y + dy) == rgb) return true;
		return false;
	}
}

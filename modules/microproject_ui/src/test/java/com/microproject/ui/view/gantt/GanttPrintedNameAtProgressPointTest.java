/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.ProgressLineSettings;
import com.microproject.model.task.Project;
import com.microproject.ui.export.svg.GanttSVGRenderer;
import com.microproject.ui.util.GanttProgress;
import com.microproject.view.configuration.GraphicConfiguration;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.SpreadSheetParams;
import com.microproject.undo.DataFactoryUndoController;

class GanttPrintedNameAtProgressPointTest {

	@Test
	void onPaperANameBesideABarKeepsClearOfAProgressLinePoint() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			DataFactoryUndoController undo = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("name-at-point", undo), undo);
			project.initialize(false, false);
			NormalTask task = project.createScriptedTask();
			task.setName("A finished task with a long name");
			task.setDuration(Duration.getInstance(1, TimeUnit.DAYS));
			project.recalculate();
			task.setPercentComplete(1.0);
			// The finished task has its point at the status date, some pixels after the bar, where the name would be.
			project.setStatusDate(task.getEnd() + 3L * 24L * 60L * 60L * 1000L);
			project.setProgressLineSettings(new ProgressLineSettings(true, ProgressLineSettings.ReferenceDate.STATUS_DATE,
					true, 1, ProgressLineSettings.IntervalUnit.WEEK));

			GanttSVGRenderer named = renderer(project, "Field.name");
			BufferedImage with = paint(named);
			BufferedImage without = paint(renderer(project, Gantt.ANNOTATION_FIELD_HIDDEN));
			assertEquals(without.getWidth(), with.getWidth());

			GanttParams params = (GanttParams) named.getParams();
			GraphicConfiguration config = GraphicConfiguration.getInstance();
			int originX = ((SpreadSheetParams) params).getSpreadSheetBounds().width;
			int rowTop = config.getColumnHeaderHeight() + ((SpreadSheetParams) params).getRowHeights().contentYOf(0);
			int barEnd = originX + (int) params.getCoord().toX(task.getEnd());
			int pointX = originX + (int) Math.round(params.getCoord()
					.toX(GanttProgress.progressLineDate(task, project.getStatusDate())));
			assertTrue(pointX > barEnd + config.getGanttBarAnnotationXOffset() && pointX < barEnd + 80,
					"the fixture puts a point where the name would start: " + (pointX - barEnd));

			int rowBottom = rowTop + ((SpreadSheetParams) params).getRowHeights().heightOf(0);
			// The points are painted over the names, so it is where the name starts that shows whether it kept clear.
			int nameStart = Integer.MAX_VALUE;
			for (int y = rowTop; y < rowBottom; y++)
				for (int x = barEnd; x < Math.min(nameStart, with.getWidth() - 1); x++)
					if (with.getRGB(x, y) != without.getRGB(x, y))
						nameStart = x;
			assertTrue(nameStart < Integer.MAX_VALUE, "the name is printed");
			assertTrue(nameStart > pointX + 3, "the name starts at " + nameStart + ", on the point at " + pointX);
		});
	}

	private static GanttSVGRenderer renderer(Project project, String annotationFieldId) {
		var source = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(source, "OfflineGantt", null);
		Gantt screen = new Gantt(project, "Gantt");
		screen.setCache(cache);
		screen.setAnnotationFieldId(annotationFieldId);
		GanttSVGRenderer renderer = new GanttSVGRenderer();
		renderer.init(project, cache, null, null, -1, true);
		renderer.setViewSettings(screen.getViewSettings());
		return renderer;
	}

	private static BufferedImage paint(GanttSVGRenderer renderer) {
		var size = renderer.getCanvasSize();
		BufferedImage image = new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		graphics.setColor(Color.WHITE);
		graphics.fillRect(0, 0, size.width, size.height);
		graphics.setClip(0, 0, size.width, size.height);
		renderer.paint(graphics);
		graphics.dispose();
		return image;
	}
}

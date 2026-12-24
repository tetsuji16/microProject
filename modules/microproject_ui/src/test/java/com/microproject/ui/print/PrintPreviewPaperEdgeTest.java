/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.print;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.print.PageFormat;
import java.awt.print.PrinterException;
import java.util.List;

import javax.print.PrintService;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.reports.model.ReportModel;
import com.microproject.reports.render.ReportPrintable;
import com.microproject.ui.export.svg.GanttSVGRenderer;
import com.microproject.ui.util.FlatLafSupport;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.undo.DataFactoryUndoController;

/** Issue #2943: the preview shows where the paper ends; output to paper has no such frame. */
@ResourceLock("LookAndFeel")
class PrintPreviewPaperEdgeTest {
	private static final int MARGIN = 10;
	private static final Color UNTOUCHED = Color.MAGENTA;

	@Test
	void previewFramesGanttAndReportPaperWithoutFramingThePrintedPage() throws Exception {
		var originalLookAndFeel = UIManager.getLookAndFeel();
		boolean originalDark = FlatUiSupport.isDarkTheme();
		try {
			SwingUtilities.invokeAndWait(() -> {
				for (boolean dark : new boolean[] { false, true }) {
					FlatLafSupport.reapplyLookAndFeel(dark);
					int edge = FlatUiSupport.color("Component.borderColor", Color.GRAY).getRGB();
					for (GraphPageable document : List.of(gantt(), report()))
						try {
							assertFramedOnlyInPreview(document, edge);
						} finally {
							document.cleanUp();
						}
				}
			});
		} finally {
			FlatLafSupport.reapplyLookAndFeel(originalDark);
			UIManager.setLookAndFeel(originalLookAndFeel);
		}
	}

	/** Issue #3185: a page that is larger than its view must not paint over the frame and the scroll bars around it. */
	@Test
	void aPagePaintsOnlyInsideTheClipOfItsView() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			GraphPageable document = gantt();
			try {
				assertEquals(2, document.getNumberOfPages(), "the table and the chart");
				for (int number = 0; number < 2; number++) assertPaintsOnlyInsideItsView(document, number);
			} finally {
				document.cleanUp();
			}
		});
	}

	private static void assertPaintsOnlyInsideItsView(GraphPageable document, int number) {
		PageFormat format = document.getPageFormat(number);
		int width = (int) format.getWidth(), height = (int) format.getHeight();
		BufferedImage whole = page(document, format, number, null);
		for (Rectangle view : List.of(new Rectangle(0, 0, width / 2, height), new Rectangle(0, 0, width, height / 6),
				new Rectangle(width * 3 / 4, 0, width / 8, height))) {
			BufferedImage part = page(document, format, number, view);
			for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
				String place = "page " + number + " at " + x + "," + y + " with the view " + view;
				if (view.contains(x, y)) assertSameToTheEye(whole.getRGB(x, y), part.getRGB(x, y), place);
				else assertEquals(UNTOUCHED.getRGB(), part.getRGB(x, y), place);
			}
		}
	}

	/** The edge of a smoothed line is rounded by a few levels in another way when a clip is set. */
	private static void assertSameToTheEye(int expected, int actual, String place) {
		for (int shift = 0; shift < 24; shift += 8)
			assertEquals(expected >> shift & 0xFF, actual >> shift & 0xFF, 4, place);
	}

	private static BufferedImage page(GraphPageable document, PageFormat format, int number, Rectangle view) {
		BufferedImage image = canvas((int) format.getWidth(), (int) format.getHeight());
		Graphics2D graphics = image.createGraphics();
		graphics.setClip(view);
		try {
			document.printWithDefault(graphics, number);
		} catch (PrinterException failure) {
			throw new AssertionError(failure);
		} finally {
			graphics.dispose();
		}
		return image;
	}

	private static void assertFramedOnlyInPreview(GraphPageable document, int edge) {
		PageFormat format = document.getPageFormat(0);
		int width = (int) format.getWidth();
		int height = (int) format.getHeight();
		AffineTransform paper = AffineTransform.getTranslateInstance(MARGIN, MARGIN);

		BufferedImage preview = canvas(width, height);
		Graphics2D graphics = preview.createGraphics();
		PrintPreviewFrame.renderPage(graphics, document, 0, paper, width, height);
		graphics.dispose();
		for (int[] point : new int[][] { { MARGIN - 1, MARGIN + height / 2 }, { MARGIN + width, MARGIN + height / 2 },
				{ MARGIN + width / 2, MARGIN - 1 }, { MARGIN + width / 2, MARGIN + height } }) {
			assertEquals(edge, preview.getRGB(point[0], point[1]), "paper edge at " + point[0] + "," + point[1]);
		}

		// Print and PDF output both draw the document's printable; none of it may leave the paper.
		BufferedImage output = canvas(width, height);
		graphics = output.createGraphics();
		graphics.transform(paper);
		try {
			document.getPrintable(0).print(graphics, format, 0);
		} catch (PrinterException failure) {
			throw new AssertionError(failure);
		} finally {
			graphics.dispose();
		}
		for (int y = 0; y < output.getHeight(); y++)
			for (int x = 0; x < output.getWidth(); x++)
				if (x < MARGIN || y < MARGIN || x >= MARGIN + width || y >= MARGIN + height)
					assertEquals(UNTOUCHED.getRGB(), output.getRGB(x, y), "output frame at " + x + "," + y);
	}

	private static BufferedImage canvas(int width, int height) {
		BufferedImage image = new BufferedImage(width + 2 * MARGIN, height + 2 * MARGIN, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		graphics.setColor(UNTOUCHED);
		graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
		graphics.dispose();
		return image;
	}

	private static GraphPageable gantt() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("paper-edge", undo), undo);
		project.initialize(false, false);
		project.createScriptedTask().setName("Task");
		project.recalculate();
		var source = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(source, "OfflineGantt", null);
		GanttSVGRenderer renderer = new GanttSVGRenderer();
		renderer.init(project, cache, null, null, -1, true);
		return new GraphPageable(renderer, false, false, new PrintService[0], null);
	}

	private static GraphPageable report() {
		Field field = new Field();
		field.setId("Field.name");
		field.setName("Name");
		ReportModel model = new ReportModel("Report", List.of(field), List.of(List.of("Value")),
				new int[1], -1, java.util.Collections.singletonList(null), "Project", false, true, true,
				List.of("Name"), List.of());
		return new ReportPageable(new ReportPrintable(model), false, new PrintService[0], null);
	}
}

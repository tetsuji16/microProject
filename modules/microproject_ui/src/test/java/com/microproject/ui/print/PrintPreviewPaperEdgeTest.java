/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.print;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.print.PageFormat;
import java.awt.print.PrinterException;
import java.awt.print.Printable;
import java.util.ArrayList;
import java.util.List;

import javax.print.PrintService;
import javax.print.attribute.standard.MediaSize;
import javax.print.attribute.standard.MediaSizeName;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.print.ExtendedPageFormat;
import com.microproject.print.GanttSettings;
import com.microproject.print.PrintSettings;
import com.microproject.print.ScaleToSettings;
import com.microproject.reports.model.ReportModel;
import com.microproject.reports.render.ReportPrintable;
import com.microproject.ui.export.svg.GanttSVGRenderer;
import com.microproject.ui.util.FlatLafSupport;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.SpreadSheetParamsImpl;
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
				assertEquals(MediaSizeName.ISO_A4, ((ExtendedPageFormat) document.getPageFormat(0)).getSizeName());
				assertEquals(PageFormat.LANDSCAPE, document.getPageFormat(0).getOrientation());
				assertTrue(document.isScaleToSelected());
				assertEquals(1.0, document.getScaleToSettings().getWidth());
				assertEquals(1.0, document.getScaleToSettings().getHeight());
				assertTrue(document.getRenderer().getParams().isLeftPartVisible());
				assertTrue(document.getRenderer().getParams().isRightPartVisible());
				assertEquals(2, document.getNumberOfPages(), "the table and the chart");
				for (int number = 0; number < 2; number++) assertPaintsOnlyInsideItsView(document, number);
			} finally {
				document.cleanUp();
			}
		});
	}

	@ParameterizedTest
	@ValueSource(strings = {"A5", "Scaled", "ChartHidden"})
	void clippingFixtureDoesNotInheritAnotherTestsPaperSettings(String variation) throws Exception {
		PrintSettings previous = PrintSettingsManager.tmpLocalSettings;
		PrintSettings other = new PrintSettings();
		var size = variation.equals("A5") ? MediaSizeName.ISO_A5 : MediaSizeName.ISO_A4;
		var paper = new ExtendedPageFormat(size,
			ExtendedPageFormat.getDefaultMediaPrintableArea(MediaSize.getMediaSizeForName(size)));
		paper.setOrientation(PageFormat.LANDSCAPE);
		other.setPageFormat(paper);
		ScaleToSettings scale = new ScaleToSettings();
		if (variation.equals("Scaled")) scale.setWidth(1.5);
		other.setScalingSettings(new ArrayList<>(List.of(scale)));
		other.setScalingIndex(0);
		GanttSettings panes = new GanttSettings();
		if (variation.equals("ChartHidden")) panes.setGanttVisible(false);
		other.setViewSettings(new ArrayList<>(List.of(panes)));
		PrintSettingsManager.tmpLocalSettings = other;
		try {
			aPagePaintsOnlyInsideTheClipOfItsView();
			assertSame(other, PrintSettingsManager.tmpLocalSettings);
			assertSame(paper, other.getPageFormat());
			assertEquals(size, other.getPageFormat().getSizeName());
			assertEquals(variation.equals("Scaled") ? 1.5 : 1.0, scale.getWidth());
			assertEquals(!variation.equals("ChartHidden"), panes.isGanttVisible());
		} finally {
			PrintSettingsManager.tmpLocalSettings = previous;
		}
	}

	private static void assertPaintsOnlyInsideItsView(GraphPageable document, int number) {
		PageFormat format = document.getPageFormat(number);
		int width = (int) format.getWidth(), height = (int) format.getHeight();
		BufferedImage whole = page(document, format, number, null);
		var regions = visibleContentRegions(document, number);
		for (var region : regions)
			assertTrue(inkCount(whole, region.bounds()) >= 2,
				() -> "page " + number + " missing " + region.name() + " in " + region.bounds());

		for (Rectangle view : List.of(new Rectangle(0, 0, width / 2, height), new Rectangle(0, 0, width, height / 6),
					new Rectangle(width * 3 / 4, 0, width / 8, height))) {
			BufferedImage part = page(document, format, number, view);
			// Include the canvas margins: painting outside the viewport must leave
			// every untouched pixel intact, without any antialiasing tolerance.
			assertEquals(whole.getWidth(), part.getWidth());
			assertEquals(whole.getHeight(), part.getHeight());
			int insideInk = 0;
			for (int y = 0; y < part.getHeight(); y++) for (int x = 0; x < part.getWidth(); x++) {
				int actual = part.getRGB(x, y);
				if (!view.contains(x, y)) {
					if (actual != UNTOUCHED.getRGB())
						assertEquals(UNTOUCHED.getRGB(), actual, "page " + number + " outside viewport at " + x + "," + y);
					continue;
				}
				if (isDarkInk(actual)) insideInk++;
				// On a fractional page transform, glyph/stroke rasterization can
				// differ with a clip (notably the footer on macOS). Compare
				// painted support and dark ink in both directions, not RGB levels.
				assertSameMask(whole, part, view, x, y, false);
				assertSameMask(whole, part, view, x, y, true);
			}
			assertTrue(insideInk >= 2, "the clipped page must actually paint ink");
			for (var region : regions) {
				Rectangle visible = region.bounds().intersection(view);
				if (inkCount(whole, visible) >= 2)
					assertTrue(inkCount(part, visible) > 0,
						() -> "page " + number + " clipped view lost " + region.name());
			}
		}
	}

	private record ContentRegion(String name, Rectangle bounds) {}

	private static List<ContentRegion> visibleContentRegions(GraphPageable document, int page) {
		var params = (SpreadSheetParamsImpl) document.getRenderer().getParams();
		var table = params.getSpreadsheetPrintBounds(0, page, true);
		var chart = params.getGanttPrintBounds(0, page);
		int header = params.getConfiguration().getColumnHeaderHeight();
		int footer = params.getConfiguration().getPrintFooterHeight();
		int printWidth = (table == null ? 0 : table.width) + (chart == null ? 0 : chart.width);
		var regions = new ArrayList<ContentRegion>();
		// Interior of the footer, excluding the horizontal and vertical frame.
		regions.add(region(document, "footer label",
			new Rectangle(2, params.getPrintBounds().height - footer + 2, printWidth - 4, footer - 4)));
		if (page == 0) {
			assertNotNull(table, "first fixture page has the task table");
			assertNull(chart, "chart starts on the second fixture page");
			// The fixture has one actual task row. Inspect the interior of its row
			// number cell, not the horizontal grid or filled background.
			regions.add(region(document, "row label",
				new Rectangle(2, header + 2, params.getConfiguration().getRowHeaderWidth() - 4, table.height - 4)));
		}
		if (page == 1) {
			assertNotNull(chart, "second fixture page has the Gantt diagram");
			regions.add(region(document, "Gantt diagram",
				new Rectangle(params.getGanttDeltaX(0, page) + chart.x + 2,
					header + 2, chart.width - 4, chart.height - 4)));
		}
		return regions;
	}

	private static ContentRegion region(GraphPageable document, String name, Rectangle local) {
		Rectangle bounds = document.getTransform().createTransformedShape(local).getBounds();
		return new ContentRegion(name, bounds);
	}

	private static int inkCount(BufferedImage image, Rectangle region) {
		Rectangle visible = region.intersection(new Rectangle(0, 0, image.getWidth(), image.getHeight()));
		int count = 0;
		for (int y = visible.y; y < visible.y + visible.height; y++)
			for (int x = visible.x; x < visible.x + visible.width; x++)
				if (isDarkInk(image.getRGB(x, y))) count++;
		return count;
	}

	private static boolean isDarkInk(int rgb) {
		// The untouched sentinel is bright magenta. Paper labels, lines and
		// diagram ink have low weighted sRGB luminance; very light antialiased
		// edges are not a glyph.
		return rgb != UNTOUCHED.getRGB()
			&& 2126 * (rgb >> 16 & 255) + 7152 * (rgb >> 8 & 255) + 722 * (rgb & 255) < 1_600_000;
	}

	private static boolean inMask(int rgb, boolean darkOnly) {
		return darkOnly ? isDarkInk(rgb) : rgb != UNTOUCHED.getRGB();
	}

	private static void assertSameMask(BufferedImage whole, BufferedImage part, Rectangle clip, int x, int y,
			boolean darkOnly) {
		boolean expected = inMask(whole.getRGB(x, y), darkOnly);
		boolean actual = inMask(part.getRGB(x, y), darkOnly);
		if (expected == actual) return;
		// A one-device-pixel raster boundary allowance in both directions.
		// The opposing image must contain the missing support inside this clip.
		BufferedImage missing = expected ? part : whole;
		for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
			int px = x + dx, py = y + dy;
			if (clip.contains(px, py) && inMask(missing.getRGB(px, py), darkOnly)) return;
		}
		assertTrue(false, () -> (darkOnly ? "dark ink" : "painted support")
			+ " differs at " + x + "," + y + " in " + clip);
	}

	private static BufferedImage page(GraphPageable document, PageFormat format, int number, Rectangle view) {
		BufferedImage image = canvas((int) format.getWidth(), (int) format.getHeight());
		Graphics2D graphics = image.createGraphics();
		graphics.setClip(view);
		try {
			if (view == null) {
				// Full reference also proves this really is a printable page.
				assertEquals(Printable.PAGE_EXISTS, document.getDefaultPrintable().print(graphics, number),
					"valid page " + number);
			} else {
				// Exercise the actual preview entry point with its clipped graphics.
				document.printWithDefault(graphics, number);
			}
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
		// A fixed two-page clipping oracle requires a fixed paper, scaling and pane layout.
		// GraphPageable otherwise reads session-global PrintSettingsManager state.
		PrintSettings previous = PrintSettingsManager.tmpLocalSettings;
		try {
			PrintSettings settings = new PrintSettings();
			ExtendedPageFormat format = new ExtendedPageFormat(MediaSizeName.ISO_A4,
				ExtendedPageFormat.getDefaultMediaPrintableArea(MediaSize.getMediaSizeForName(MediaSizeName.ISO_A4)));
			format.setOrientation(PageFormat.LANDSCAPE);
			settings.setPageFormat(format);
			ScaleToSettings scale = new ScaleToSettings();
			scale.setWidth(1.0);
			scale.setHeight(1.0);
			scale.setConstrainProportions(true);
			settings.setScalingSettings(new ArrayList<>(List.of(scale)));
			settings.setScalingIndex(0);
			GanttSettings panes = new GanttSettings();
			panes.setSpreadSheetVisible(true);
			panes.setGanttVisible(true);
			settings.setViewSettings(new ArrayList<>(List.of(panes)));
			settings.setPdfService(true);
			settings.setEmpty(false);
			PrintSettingsManager.tmpLocalSettings = settings;
			return new GraphPageable(renderer, false, false, new PrintService[0], null);
		} finally {
			PrintSettingsManager.tmpLocalSettings = previous;
		}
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

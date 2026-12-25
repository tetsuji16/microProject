/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.print;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.print.PrinterException;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.function.Function;

import javax.imageio.ImageIO;
import javax.print.PrintService;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.Dictionary;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.export.svg.GanttSVGRenderer;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.view.configuration.SpreadSheetFieldArray;

/** Issue #3228: a table without rows still prints its headings and footer. */
class PrintEmptyTableTest {

	@Test
	void anEmptyResourceSheetPrintsItsHeadingsAndFooter() throws Exception {
		assertHeadingsAndFooter("resource-sheet", name -> resourceSheet(name));
	}

	@ParameterizedTest(name = "table={0} chart={1}")
	@CsvSource({ "true, true", "true, false", "false, true" })
	void anEmptyTablePrintsItsHeadingsAndFooter(boolean table, boolean chart) throws Exception {
		assertHeadingsAndFooter("table-" + table + "-chart-" + chart, name -> taskSheet(table, chart, name));
	}

	private static void assertHeadingsAndFooter(String label, Function<String, BufferedImage> printed) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			BufferedImage image = printed.apply("Empty plan");
			BufferedImage unnamed = printed.apply("");
			try {
				String evidence = System.getProperty("microproject.evidence.dir");
				if (evidence != null)
					ImageIO.write(image, "png", new File(evidence, "empty-" + label + ".png"));
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
			assertTrue(inkPixels(image, 0, image.getHeight() / 4) > 100, "headings are printed");
			// The footer of a single page is the project name; of several pages, also the number.
			assertTrue(inkPixels(image, image.getHeight() * 3 / 4, image.getHeight())
					> inkPixels(unnamed, unnamed.getHeight() * 3 / 4, unnamed.getHeight()), "the footer is printed");
		});
	}

	private static Project emptyProject(String name) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("empty", undo), undo);
		project.initialize(false, false);
		project.setName(name);
		return project;
	}

	private static BufferedImage taskSheet(boolean table, boolean chart, String name) {
		Project project = emptyProject(name);
		var source = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(source, "OfflineGantt", null);
		GanttSVGRenderer renderer = new GanttSVGRenderer();
		renderer.init(project, cache, null, null, -1, true);
		renderer.getParams().setSupportLeftAndRightParts(true);
		renderer.getParams().setLeftPartVisible(table);
		renderer.getParams().setRightPartVisible(chart);
		return print(renderer);
	}

	private static BufferedImage resourceSheet(String name) {
		Project project = emptyProject(name);
		var source = NodeModelCacheFactory.createResourceNodeModelCache(project.getResourcePool(),
				project.getResourcePool().getResourceOutline());
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(source, "OfflineResources", null);
		GanttSVGRenderer renderer = new GanttSVGRenderer();
		renderer.init(project, cache, (SpreadSheetFieldArray) Dictionary.get(SpreadSheetCategories.resourceSpreadsheetCategory,
				Messages.getString("Spreadsheet.Resource.entryWorkResources")), null, -1, false);
		return print(renderer);
	}

	private static BufferedImage print(GanttSVGRenderer renderer) {
		try {
			GraphPageable document = new GraphPageable(renderer, false, false, new PrintService[0], null);
			ViewPrintable pages = document.getSafePrintable();
			pages.setPageFormat(document.getSafePageFormat());
			pages.update();
			assertTrue(pages.getNumberOfPages() >= 1, "an empty table still has a page");
			int width = (int) Math.ceil(pages.getPageFormat().getWidth());
			int height = (int) Math.ceil(pages.getPageFormat().getHeight());
			BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
			Graphics2D graphics = image.createGraphics();
			graphics.setColor(Color.WHITE);
			graphics.fillRect(0, 0, width, height);
			pages.print(graphics, 0);
			graphics.dispose();
			return image;
		} catch (PrinterException e) {
			throw new AssertionError(e);
		}
	}

	private static int inkPixels(BufferedImage image, int fromY, int toY) {
		int count = 0;
		for (int y = fromY; y < toY; y++)
			for (int x = 0; x < image.getWidth(); x++)
				if ((image.getRGB(x, y) & 0xffffff) != 0xffffff)
					count++;
		return count;
	}
}

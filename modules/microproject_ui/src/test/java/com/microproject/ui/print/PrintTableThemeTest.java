/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.print;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.print.PrinterException;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;

import javax.imageio.ImageIO;
import javax.print.PrintService;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.Dictionary;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.export.svg.GanttSVGRenderer;
import com.microproject.ui.util.FlatLafSupport;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.view.configuration.SpreadSheetFieldArray;

/** Issue #3253: a printed table is the same picture whatever the screen theme is. */
@ResourceLock("lookAndFeel")
class PrintTableThemeTest {

	@ParameterizedTest(name = "resources = {0}, output = {1}")
	@CsvSource({ "false, preview", "false, printer", "true, preview", "true, printer", "false, panel", "true, panel" })
	void theDarkThemePrintsTheTableAsTheLightThemeDoes(boolean resources, String output) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			FlatLafSupport.initialize();
			try {
				// Dark first, so that nothing drawn in the light theme has warmed up a renderer before.
				FlatLafSupport.reapplyLookAndFeel(true);
				BufferedImage dark = print(resources, output);
				FlatLafSupport.reapplyLookAndFeel(false);
				BufferedImage light = print(resources, output);
				evidence(resources + "-" + output + "-light", light);
				evidence(resources + "-" + output + "-dark", dark);
				int different = 0;
				String first = "";
				for (int y = 0; y < light.getHeight(); y++)
					for (int x = 0; x < light.getWidth(); x++)
						if (light.getRGB(x, y) != dark.getRGB(x, y) && different++ == 0)
							first = " first at " + x + "," + y + " #" + Integer.toHexString(dark.getRGB(x, y));
				assertEquals("", different == 0 ? "" : different + " pixels differ," + first);
			} finally {
				FlatLafSupport.reapplyLookAndFeel(false);
			}
		});
	}

	private static void evidence(String name, BufferedImage image) {
		String folder = System.getProperty("microproject.evidence.dir");
		if (folder == null)
			return;
		try {
			ImageIO.write(image, "png", new File(folder, "table-" + name + ".png"));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static BufferedImage print(boolean resources, String output) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("theme", undo), undo);
		project.initialize(false, false);
		project.setName("Theme");
		for (int index = 0; index < 4; index++) {
			NormalTask task = project.createScriptedTask();
			task.setName("Task " + index);
		}
		((NormalTask) project.getTaskOutlineIterator().next()).setPercentComplete(1.0);
		for (int index = 0; index < 3; index++)
			project.getResourcePool().newResourceInstance().setName("Resource " + index);
		project.recalculate();
		GanttSVGRenderer renderer = new GanttSVGRenderer();
		if (resources) {
			var source = NodeModelCacheFactory.createResourceNodeModelCache(project.getResourcePool(),
					project.getResourcePool().getResourceOutline());
			renderer.init(project,
					NodeModelCacheFactory.getInstance().createFilteredCache(source, "OfflineResources", null),
					(SpreadSheetFieldArray) Dictionary.get(SpreadSheetCategories.resourceSpreadsheetCategory,
							Messages.getString("Spreadsheet.Resource.entryWorkResources")),
					null, -1, false);
		} else {
			var source = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			renderer.init(project,
					NodeModelCacheFactory.getInstance().createFilteredCache(source, "OfflineGantt", null), null, null, -1,
					true);
		}
		GraphPageable document = new GraphPageable(renderer, false, false, new PrintService[0], null);
		try {
			ViewPrintable pages = document.getSafePrintable();
			pages.setPageFormat(document.getSafePageFormat());
			pages.update();
			int width = (int) pages.getPageFormat().getWidth();
			int height = (int) pages.getPageFormat().getHeight();
			BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
			Graphics2D graphics = image.createGraphics();
			graphics.setColor(Color.WHITE);
			graphics.fillRect(0, 0, width, height);
			// A component paints with its own text colour in the graphics, the screen theme's.
			graphics.setColor(javax.swing.UIManager.getColor("Label.foreground"));
			// The preview inside File > Print draws with the document; printer, PDF and images with its copy.
			if (output.equals("panel")) {
				// File > Print: Swing paints the panel, at a scale that fits the page into it.
				BackstagePrintPreviewPanel panel = new BackstagePrintPreviewPanel(document, "");
				panel.setSize(width, height);
				panel.paint(graphics);
				// Only the sheet: the surround around it follows the screen theme on purpose.
				java.awt.Rectangle paper = panel.paperBounds();
				image = image.getSubimage(paper.x, paper.y, paper.width, paper.height);
			} else if (output.equals("preview"))
				document.printWithDefault(graphics, 0);
			else
				pages.print(graphics, 0);
			graphics.dispose();
			return image;
		} catch (PrinterException e) {
			throw new AssertionError(e);
		} finally {
			document.cleanUp();
		}
	}
}

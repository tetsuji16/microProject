/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export.svg;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.print.PageFormat;
import java.awt.print.PrinterException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import javax.print.PrintService;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.association.InvalidAssociationException;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.print.GraphPageable;
import com.microproject.ui.print.ViewPrintable;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.util.FlatLafSupport;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.view.spreadsheet.renderer.SpreadSheetColumnHeaderRenderer;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.undo.DataFactoryUndoController;

/** Issue #2943: paper output must not depend on the screen theme. */
@ResourceLock("LookAndFeel")
class PrintLightPaletteTest {

	@Test
	void ganttPagesArePixelIdenticalInLightAndDarkThemes() throws Exception {
		assertThemeIndependent(project -> {
			GanttSVGRenderer renderer = new GanttSVGRenderer();
			renderer.init(project, cache(project, "OfflineGantt"), null, null, -1, true);
			renderer.getParams().setSupportLeftAndRightParts(true);
			return renderer;
		});
	}

	@ParameterizedTest
	@ValueSource(ints = { NetworkSVGRenderer.PERT, NetworkSVGRenderer.WBS })
	void networkPagesArePixelIdenticalInLightAndDarkThemes(int type) throws Exception {
		assertThemeIndependent(project -> {
			NetworkSVGRenderer renderer = new NetworkSVGRenderer();
			renderer.init(project, cache(project, type == NetworkSVGRenderer.PERT ? "Network" : "WBS"), type, -1);
			return renderer;
		});
	}

	@Test
	void columnHeadingCreatedInTheDarkThemeIsDarkTextOnPaper() throws Exception {
		var originalLookAndFeel = UIManager.getLookAndFeel();
		boolean originalDark = FlatUiSupport.isDarkTheme();
		try {
			SwingUtilities.invokeAndWait(() -> {
				FlatLafSupport.reapplyLookAndFeel(true);
				var heading = new SpreadSheetColumnHeaderRenderer();
				MicroProjectTheme.onPaper(() -> assertEquals(FlatUiSupport.headerForeground(),
						heading.getComponent("Name", null, null, null).getForeground()));
			});
		} finally {
			FlatLafSupport.reapplyLookAndFeel(originalDark);
			UIManager.setLookAndFeel(originalLookAndFeel);
		}
	}

	private static void assertThemeIndependent(Function<Project, SVGRenderer> factory) throws Exception {
		var originalLookAndFeel = UIManager.getLookAndFeel();
		boolean originalDark = FlatUiSupport.isDarkTheme();
		try {
			SwingUtilities.invokeAndWait(() -> {
				BufferedImage[] light = render(factory, false);
				BufferedImage[] dark = render(factory, true);
				assertSamePixels(light[0], dark[0], "preview and PDF pages");
				assertSamePixels(light[1], dark[1], "printer copy");
			});
		} finally {
			FlatLafSupport.reapplyLookAndFeel(originalDark);
			UIManager.setLookAndFeel(originalLookAndFeel);
		}
	}

	private static BufferedImage[] render(Function<Project, SVGRenderer> factory, boolean dark) {
		FlatLafSupport.reapplyLookAndFeel(dark);
		GraphPageable document = new GraphPageable(factory.apply(project()), false, false, new PrintService[0], null);
		try {
			PageFormat format = document.getPageFormat();
			ViewPrintable printerCopy = document.getSafePrintable();
			printerCopy.setPageFormat(document.getSafePageFormat());
			printerCopy.update();
			BufferedImage preview = page(format);
			BufferedImage printed = page(format);
			Graphics2D first = preview.createGraphics();
			Graphics2D second = printed.createGraphics();
			try {
				document.printWithDefault(first, 0);
				printerCopy.print(second, 0);
			} catch (PrinterException failure) {
				throw new AssertionError(failure);
			} finally {
				first.dispose();
				second.dispose();
			}
			return new BufferedImage[] { preview, printed };
		} finally {
			document.cleanUp();
		}
	}

	private static BufferedImage page(PageFormat format) {
		BufferedImage image = new BufferedImage((int) format.getWidth(), (int) format.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		graphics.setColor(Color.WHITE);
		graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
		graphics.dispose();
		return image;
	}

	private static void assertSamePixels(BufferedImage light, BufferedImage dark, String output) {
		int different = 0;
		String first = "";
		for (int y = 0; y < light.getHeight(); y++)
			for (int x = 0; x < light.getWidth(); x++)
				if (light.getRGB(x, y) != dark.getRGB(x, y) && different++ == 0)
					first = " first at " + x + "," + y + " light=" + Integer.toHexString(light.getRGB(x, y))
							+ " dark=" + Integer.toHexString(dark.getRGB(x, y));
		assertEquals(0, different, output + first);
	}

	private static NodeModelCache cache(Project project, String view) {
		var source = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(source, view, null);
		cache.update();
		return cache;
	}

	private static Project project() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("print-theme", undo), undo);
		project.initialize(false, false);
		List<NormalTask> tasks = new ArrayList<>();
		for (String name : List.of("Design", "Review", "Build", "Release")) {
			NormalTask task = project.createScriptedTask();
			task.setName(name);
			project.connectTask(task);
			project.getTaskOutlines().addToAll(task, null);
			tasks.add(task);
		}
		try {
			// A summary, a dependency, a note and progress reach the bar, link and indicator colors.
			project.getTaskModel().indent(List.of((Node) project.getTaskModel().search(tasks.get(1))), 1, NodeModel.SILENT);
			DependencyService.getInstance().newDependency(tasks.get(2), tasks.get(3), DependencyType.FS, 0, null);
		} catch (InvalidAssociationException failure) {
			throw new AssertionError(failure);
		}
		tasks.get(2).setPercentComplete(0.5);
		tasks.get(2).setNotes("Agenda");
		project.recalculate();
		return project;
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.awt.print.PageFormat;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.print.PrintService;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

import com.microproject.association.InvalidAssociationException;
import com.microproject.i18n.Messages;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.export.svg.NetworkSVGRenderer;
import com.microproject.ui.print.GraphPageable;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.network.NetworkParamsImpl;
import com.microproject.undo.DataFactoryUndoController;

/** Issue #3111: printed pages of the network diagram and the WBS with 20 tasks. */
class NetworkPrintPagesTest {
	private static final String PROJECT_NAME = "Print sample";
	@TempDir Path directory;

	@ParameterizedTest
	@ValueSource(ints = { NetworkSVGRenderer.PERT, NetworkSVGRenderer.WBS })
	void everyBoxIsWholeOnAPageAndNoPageShowsAPartOfOne(int type) throws Exception {
		withDocument(type, document -> {
			for (int orientation : new int[] { PageFormat.PORTRAIT, PageFormat.LANDSCAPE }) {
				document.getPageFormat().setOrientation(orientation);
				document.update();
				NetworkParamsImpl params = (NetworkParamsImpl) document.getRenderer().getParams();
				List<Rectangle> boxes = params.getNodeBounds();
				assertEquals(20, boxes.size());
				assertTrue(document.getNumberOfPages() > 1, "the sample must need several pages");
				for (Rectangle box : boxes) {
					int shown = 0;
					for (int row = 0; row < params.getPrintRows(); row++)
						for (int col = 0; col < params.getPrintCols(); col++) {
							Rectangle page = params.getNetworkPrintBounds(row, col);
							if (!params.isNodeOnPage(box, page)) continue;
							shown++;
							assertTrue(page.contains(box), () -> box + " is cut by " + page);
						}
					assertTrue(shown > 0, () -> box + " is on no page");
				}
			}
		});
	}

	@ParameterizedTest
	@ValueSource(ints = { NetworkSVGRenderer.PERT, NetworkSVGRenderer.WBS })
	void fittingToColumnsUsesNoMoreColumns(int type) throws Exception {
		withDocument(type, document -> {
			for (int columns = 1; columns <= 4; columns++) {
				document.updateZoom(columns, -1);
				int used = document.getRenderer().getParams().getPrintCols();
				assertTrue(used <= columns, "asked for " + columns + " columns, got " + used);
			}
		});
	}

	@ParameterizedTest
	@ValueSource(ints = { NetworkSVGRenderer.PERT, NetworkSVGRenderer.WBS })
	void everyPageHasTheFrameAndTheFooter(int type) throws Exception {
		withDocument(type, document -> {
			PageFormat format = document.getPageFormat();
			int pages = document.getNumberOfPages();
			assertTrue(pages > 1, "the sample must need several pages");
			for (int page = 0; page < pages; page++) {
				BufferedImage image = paint(document, format, page);
				int left = (int) format.getImageableX();
				int right = left + (int) format.getImageableWidth() - 1;
				int middle = image.getHeight() / 2;
				assertTrue(darkNear(image, left, middle), "left frame line of page " + page);
				assertTrue(darkNear(image, right, middle), "right frame line of page " + page);
			}
			Path pdf = directory.resolve("network-" + type + ".pdf");
			new PageablePdfWriter().write(document, pdf.toFile(), ignored -> { });
			try (PdfReader reader = new PdfReader(Files.readAllBytes(pdf))) {
				assertEquals(pages, reader.getNumberOfPages());
				for (int page = 1; page <= pages; page++) {
					String text = new PdfTextExtractor(reader).getTextFromPage(page);
					String footer = Messages.format("FooterRenderer.pageWithName", PROJECT_NAME, Integer.toString(page));
					assertTrue(withoutSpaces(text).contains(withoutSpaces(footer)), "page " + page + " lacks " + footer + ": " + text);
				}
			}
		});
	}

	private static String withoutSpaces(String text) {
		return text.replaceAll("\\s", "");
	}

	private static boolean darkNear(BufferedImage image, int x, int y) {
		for (int near = Math.max(0, x - 2); near <= Math.min(image.getWidth() - 1, x + 2); near++)
			if (new Color(image.getRGB(near, y)).getRed() < 200) return true;
		return false;
	}

	private static BufferedImage paint(GraphPageable document, PageFormat format, int page) throws Exception {
		BufferedImage image = new BufferedImage((int) format.getWidth(), (int) format.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		graphics.setColor(Color.WHITE);
		graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
		document.printWithDefault(graphics, page);
		graphics.dispose();
		return image;
	}

	private interface DocumentCheck {
		void check(GraphPageable document) throws Exception;
	}

	private static void withDocument(int type, DocumentCheck check) throws Exception {
		Exception[] failure = new Exception[1];
		SwingUtilities.invokeAndWait(() -> {
			Project project = project();
			var source = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			var cache = NodeModelCacheFactory.getInstance().createFilteredCache(source,
					type == NetworkSVGRenderer.PERT ? "Network" : "WBS", null);
			NetworkSVGRenderer renderer = new NetworkSVGRenderer();
			renderer.init(project, cache, type, -1);
			GraphPageable document = new GraphPageable(renderer, false, true, new PrintService[0], null);
			try {
				document.update();
				check.check(document);
			} catch (Exception problem) {
				failure[0] = problem;
			} finally {
				document.cleanUp();
				source.close();
			}
		});
		if (failure[0] != null) throw failure[0];
	}

	/** Four phases with four linked tasks each. */
	private static Project project() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("network-print", undo), undo);
		project.initialize(false, false);
		project.setName(PROJECT_NAME);
		NodeModel model = project.getTaskModel();
		NormalTask previous = null;
		for (int phase = 1; phase <= 4; phase++) {
			addTask(project, "Phase " + phase);
			List<Node> children = new ArrayList<>();
			for (int step = 1; step <= 4; step++) {
				NormalTask task = addTask(project, "Task " + phase + "." + step);
				children.add((Node) model.search(task));
				if (previous != null) link(previous, task);
				previous = task;
			}
			model.indent(children, 1, NodeModel.SILENT);
		}
		project.recalculate();
		return project;
	}

	private static NormalTask addTask(Project project, String name) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		return task;
	}

	private static void link(NormalTask from, NormalTask to) {
		try {
			DependencyService.getInstance().newDependency(from, to, DependencyType.FS, 0, null);
		} catch (InvalidAssociationException problem) {
			throw new AssertionError(problem);
		}
	}
}

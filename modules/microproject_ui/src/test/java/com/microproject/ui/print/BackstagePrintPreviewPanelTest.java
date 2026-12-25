/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.print;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.awt.print.PageFormat;
import java.awt.print.PrinterException;

import javax.print.PrintService;
import javax.print.attribute.standard.MediaPrintableArea;
import javax.print.attribute.standard.MediaSizeName;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.print.ExtendedPageFormat;
import com.microproject.ui.export.svg.GanttSVGRenderer;
import com.microproject.ui.util.FlatLafSupport;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.undo.DataFactoryUndoController;

/** Issue #3231: the preview inside File &gt; Print shows a sheet of paper that can be seen to its edges. */
@ResourceLock(Resources.LOCALE)
class BackstagePrintPreviewPanelTest {

	@ParameterizedTest(name = "dark = {0}")
	@ValueSource(booleans = { false, true })
	void thePaperIsWhiteAndItsEdgeStandsOut(boolean dark) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			FlatLafSupport.initialize();
			try {
				FlatLafSupport.reapplyLookAndFeel(dark);
				BackstagePrintPreviewPanel panel = new BackstagePrintPreviewPanel(document(false), "");
				JScrollPane scroll = scrollPane(panel, 700, 500);
				BufferedImage image = paint(panel);
				Rectangle paper = panel.paperBounds();
				int white = Color.WHITE.getRGB();
				assertEquals(white, image.getRGB(paper.x + 3, paper.y + paper.height / 2), "the paper is white");
				int surround = image.getRGB(2, paper.y + paper.height / 2);
				int edge = image.getRGB(paper.x - 1, paper.y + paper.height / 2);
				assertNotEquals(white, surround, "the surround is not paper white");
				assertNotEquals(white, edge, "the edge is visible against the paper");
				assertNotEquals(surround, edge, "the edge is visible against the surround");
				assertTrue(scroll.getViewport().getViewRect().contains(paper));
			} finally {
				FlatLafSupport.reapplyLookAndFeel(false);
			}
		});
	}

	@Test
	void theWholePageShowsOnOpeningAndAfterAnOrientationChange() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			GraphPageable document = document(false);
			BackstagePrintPreviewPanel panel = new BackstagePrintPreviewPanel(document, "");
			JScrollPane scroll = scrollPane(panel, 700, 500);
			for (int orientation : new int[] { PageFormat.LANDSCAPE, PageFormat.PORTRAIT, PageFormat.LANDSCAPE }) {
				ExtendedPageFormat format = document.getSafePageFormat();
				format.setOrientation(orientation);
				document.setPageFormat(format);
				panel.refreshDocument();
				layout(scroll);
				Rectangle paper = panel.paperBounds();
				assertTrue(scroll.getViewport().getViewRect().contains(paper), paper.toString());
				assertEquals(orientation == PageFormat.PORTRAIT, paper.height > paper.width);
			}
		});
	}

	@Test
	void everyCornerCanBeScrolledToAt150Percent() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			GraphPageable document = document(false);
			BackstagePrintPreviewPanel panel = new BackstagePrintPreviewPanel(document, "");
			JScrollPane scroll = scrollPane(panel, 500, 400);
			panel.setZoom(1.5);
			layout(scroll);
			Rectangle paper = panel.paperBounds();
			assertEquals((int) Math.floor(document.getPageFormat().getWidth() * 1.5), paper.width,
					"a percentage is a share of the paper size");
			var viewport = scroll.getViewport();
			assertTrue(panel.getWidth() > viewport.getWidth() && panel.getHeight() > viewport.getHeight());
			for (Point corner : new Point[] { paper.getLocation(), new Point(paper.x + paper.width - 1, paper.y),
					new Point(paper.x, paper.y + paper.height - 1),
					new Point(paper.x + paper.width - 1, paper.y + paper.height - 1) }) {
				panel.scrollRectToVisible(new Rectangle(corner.x, corner.y, 1, 1));
				assertTrue(viewport.getViewRect().contains(corner), corner + " in " + viewport.getViewRect());
			}
		});
	}

	@Test
	void aFailureToDrawIsShownWithItsReason() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			GraphPageable good = document(false);
			BackstagePrintPreviewPanel panel = new BackstagePrintPreviewPanel(good, "Cannot show");
			scrollPane(panel, 700, 500);
			BufferedImage before = paint(panel);
			assertNull(panel.shownFailure());

			BackstagePrintPreviewPanel failing = new BackstagePrintPreviewPanel(failingDocument(), "Cannot show");
			scrollPane(failing, 700, 500);
			BufferedImage after = paint(failing);
			assertEquals("font is missing", failing.shownFailure());
			boolean differs = false;
			for (int y = 0; y < 60 && !differs; y++)
				for (int x = 0; x < 200 && !differs; x++)
					differs = before.getRGB(x, y) != after.getRGB(x, y);
			assertTrue(differs, "the reason is painted in the visible corner");

			panel.showLayoutFailure(new IllegalStateException("bad paper"));
			paint(panel);
			assertEquals("bad paper", panel.shownFailure());
			panel.refreshDocument();
			paint(panel);
			assertNull(panel.shownFailure());
		});
	}

	@Test
	void thePageButtonsAreEnabledOnlyWhereThereIsAPage() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			GraphPageable document = document(false);
			BackstagePrintPreviewPanel panel = new BackstagePrintPreviewPanel(document, "");
			JButton previous = new JButton();
			JButton next = new JButton();
			JLabel label = new JLabel();
			panel.bindPageControls(previous, next, label);
			int pages = panel.getPageCount();
			assertTrue(pages > 1, "the fixture needs several pages");
			assertFalse(previous.isEnabled());
			assertTrue(next.isEnabled());
			for (int page = 1; page < pages; page++)
				next.doClick(0);
			assertEquals(pages + " / " + pages, label.getText());
			assertTrue(previous.isEnabled());
			assertFalse(next.isEnabled());
		});
	}

	private static JScrollPane scrollPane(BackstagePrintPreviewPanel panel, int width, int height) {
		JScrollPane scroll = new JScrollPane(panel, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
				ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
		scroll.setSize(width, height);
		layout(scroll);
		return scroll;
	}

	/** Without a window validate() does nothing, so the two layouts are run by hand. */
	private static void layout(JScrollPane scroll) {
		scroll.doLayout();
		scroll.getViewport().doLayout();
	}

	private static BufferedImage paint(BackstagePrintPreviewPanel panel) {
		BufferedImage image = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics graphics = image.createGraphics();
		panel.paint(graphics);
		graphics.dispose();
		return image;
	}

	private static GraphPageable failingDocument() {
		return document(true);
	}

	private static GraphPageable document(boolean failing) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("backstage", undo), undo);
		project.initialize(false, false);
		for (int index = 0; index < 60; index++) {
			NormalTask task = project.createScriptedTask();
			task.setName("Backstage preview task " + index);
		}
		project.recalculate();
		var source = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(source, "OfflineGantt", null);
		GanttSVGRenderer renderer = new GanttSVGRenderer();
		renderer.init(project, cache, null, null, -1, true);
		GraphPageable document = new GraphPageable(renderer, false, false, new PrintService[0], null) {
			@Override public void printWithDefault(Graphics g, int page) throws PrinterException {
				if (failing)
					throw new PrinterException("font is missing");
				super.printWithDefault(g, page);
			}
		};
		document.setPageFormat(new ExtendedPageFormat(MediaSizeName.ISO_A4,
				new MediaPrintableArea(0.4f, 0.4f, 7.4f, 10.8f, MediaPrintableArea.INCH)));
		document.update();
		return document;
	}
}

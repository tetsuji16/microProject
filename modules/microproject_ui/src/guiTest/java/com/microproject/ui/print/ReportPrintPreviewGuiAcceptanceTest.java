/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.print;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.awt.print.PageFormat;
import java.awt.print.PrinterException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

import javax.swing.AbstractButton;
import javax.swing.JToolBar;
import javax.print.PrintService;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.reports.model.ReportModel;
import com.microproject.reports.render.ReportPrintable;
import com.microproject.ui.export.svg.GanttSVGRenderer;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.undo.DataFactoryUndoController;

/** Issue #2937: report documents use the shared print preview frame. The frame is never shown. */
class ReportPrintPreviewGuiAcceptanceTest {

	@Test
	void reportDocumentOpensTheSharedPreviewAndDrawsEveryPage() throws Exception {
		withPreview(new ReportPageable(report(), false), frame -> {
			assertNotNull(frame.getIconImage(), "application icon");
			Component toolBar = ((BorderLayout) frame.getContentPane().getLayout())
					.getLayoutComponent(BorderLayout.BEFORE_FIRST_LINE);
			assertTrue(toolBar instanceof JToolBar && ((JToolBar) toolBar).getComponentCount() > 0, "toolbar");
			int pages = frame.document.getNumberOfPages();
			assertTrue(pages > 1, "fixture must be multi-page");
			for (int page = 0; page < pages; page++) {
				BufferedImage image = paint(frame);
				assertTrue(countDarkPixelsOnPaper(image) > 100, "page " + page + " has no content");
				frame.nextPage();
			}
		});
	}

	@Test
	void reportPreviewPagesAndZooms() throws Exception {
		withPreview(new ReportPageable(report(), false), frame -> {
			int[] first = pixels(paint(frame));
			frame.getAction(MenuActionConstants.ACTION_PRINTPREVIEW_FORWARD).actionPerformed(null);
			assertFalse(Arrays.equals(first, pixels(paint(frame))), "next page must change the drawing");
			frame.getAction(MenuActionConstants.ACTION_PRINTPREVIEW_BACK).actionPerformed(null);
			assertTrue(Arrays.equals(first, pixels(paint(frame))), "previous page must return to the first page");

			Dimension normal = frame.getPagePanel().getPreferredSize();
			PageFormat format = frame.document.getPageFormat(0);
			// The preview draws a 1 px paper edge outside the page on every side; it does not zoom.
			int edges = 2;
			assertEquals(format.getWidth() + edges, normal.getWidth(), 1.0);
			assertEquals(format.getHeight() + edges, normal.getHeight(), 1.0);
			frame.getAction(MenuActionConstants.ACTION_PRINTPREVIEW_ZOOMIN).actionPerformed(null);
			assertEquals(format.getWidth() * 1.25 + edges, frame.getPagePanel().getPreferredSize().getWidth(), 1.0);
			frame.getAction(MenuActionConstants.ACTION_PRINTPREVIEW_ZOOMOUT).actionPerformed(null);
			frame.getAction(MenuActionConstants.ACTION_PRINTPREVIEW_ZOOMOUT).actionPerformed(null);
			assertEquals(format.getWidth() / 1.25 + edges, frame.getPagePanel().getPreferredSize().getWidth(), 1.0);
		});
	}

	@Test
	void displaySizeFollowsEachPagesOrientation() throws Exception {
		ReportPrintable report = report();
		// A ReportPrintable has one orientation, so the mix is made at the document boundary the frame reads.
		GraphPageable mixed = new GraphPageable(report, false) {
			@Override public int getNumberOfPages() { return 2; }
			@Override public int getColumnCount() { return 1; }
			@Override public PageFormat getPageFormat(int page) {
				PageFormat format = report.getPageFormat(0);
				format.setOrientation(page == 0 ? PageFormat.PORTRAIT : PageFormat.LANDSCAPE);
				return format;
			}
			@Override public void printWithDefault(java.awt.Graphics graphics, int page) throws PrinterException {
				report.print(graphics, getPageFormat(page), 0);
			}
		};
		withPreview(mixed, frame -> {
			Dimension portrait = frame.getPagePanel().getPreferredSize();
			assertTrue(portrait.height > portrait.width, portrait.toString());
			frame.nextPage();
			Dimension landscape = frame.getPagePanel().getPreferredSize();
			assertEquals(new Dimension(portrait.height, portrait.width), landscape);
			frame.previousPage();
			assertEquals(portrait, frame.getPagePanel().getPreferredSize());
		});
	}

	@Test
	void controlsThatDoNotApplyToReportsAreDisabled() throws Exception {
		withPreview(new ReportPageable(report(), false), frame -> {
			assertFalse(frame.getAction(MenuActionConstants.ACTION_PRINTPREVIEW_LEFT_VIEW).isEnabled());
			assertFalse(frame.getAction(MenuActionConstants.ACTION_PRINTPREVIEW_RIGHT_VIEW).isEnabled());
			assertFalse(frame.getAction(MenuActionConstants.ACTION_PRINTPREVIEW_FORMAT).isEnabled());
			// A report is one column of pages, so there is no page above or below (#3189).
			assertFalse(frame.getAction(MenuActionConstants.ACTION_PRINTPREVIEW_UP).isEnabled());
			assertFalse(frame.getAction(MenuActionConstants.ACTION_PRINTPREVIEW_DOWN).isEnabled());
			for (String id : new String[] { "PrintPreviewUp", "PrintPreviewDown" })
				for (Object button : frame.menuManager.getToolBarFactory().getButtonsFromId(id))
					assertFalse(((AbstractButton) button).isEnabled(), id);
			for (String id : new String[] { MenuActionConstants.ACTION_PRINTPREVIEW_FIRST,
					MenuActionConstants.ACTION_PRINTPREVIEW_BACK, MenuActionConstants.ACTION_PRINTPREVIEW_FORWARD,
					MenuActionConstants.ACTION_PRINTPREVIEW_LAST })
				assertTrue(frame.getAction(id).isEnabled(), id);
			int[] first = pixels(paint(frame));
			frame.getAction(MenuActionConstants.ACTION_PRINTPREVIEW_LAST).actionPerformed(null);
			assertFalse(Arrays.equals(first, pixels(paint(frame))), "last page");
			frame.getAction(MenuActionConstants.ACTION_PRINTPREVIEW_FIRST).actionPerformed(null);
			assertTrue(Arrays.equals(first, pixels(paint(frame))), "first page");
			List<?> buttons = new ArrayList<>(frame.menuManager.getToolBarFactory().getButtonsFromId("PrintPreviewFormat"));
			assertFalse(buttons.isEmpty());
			for (Object button : buttons) assertFalse(((AbstractButton) button).isEnabled());
			assertEquals(null, frame.pageSetupComponent, "no format panel: none of its items changes report pages");
		});
	}

	@Test
	void ganttPreviewStillMovesToThePageBelowAndAbove() throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("preview-rows", undo), undo);
		project.initialize(false, false);
		for (int i = 0; i < 150; i++) {
			var task = project.createScriptedTask();
			task.setName("Task " + i);
			project.connectTask(task);
			project.getTaskOutlines().addToAll(task, null);
		}
		project.recalculate();
		var source = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(source, "OfflineGantt", null);
		cache.update();
		GanttSVGRenderer renderer = new GanttSVGRenderer();
		renderer.init(project, cache, null, null, -1, true);
		withPreview(new GraphPageable(renderer, false, false, new PrintService[0], null), frame -> {
			assertTrue(frame.document.getNumberOfPages() > frame.document.getColumnCount(), "fixture needs a page below");
			var up = frame.getAction(MenuActionConstants.ACTION_PRINTPREVIEW_UP);
			var down = frame.getAction(MenuActionConstants.ACTION_PRINTPREVIEW_DOWN);
			assertTrue(up.isEnabled());
			assertTrue(down.isEnabled());
			int[] first = pixels(paint(frame));
			down.actionPerformed(null);
			assertFalse(Arrays.equals(first, pixels(paint(frame))), "page below");
			up.actionPerformed(null);
			assertTrue(Arrays.equals(first, pixels(paint(frame))), "back to the page above");
		});
	}

	private interface FrameCheck {
		void check(PrintPreviewFrame frame) throws Exception;
	}

	private static void withPreview(GraphPageable document, FrameCheck check) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		Callable<Void> task = () -> {
			PrintPreviewFrame frame = document.getPrintPreviewFrame();
			try {
				check.check(frame);
			} finally {
				frame.dispose();
			}
			return null;
		};
		FutureTask<Void> future = new FutureTask<>(task);
		SwingUtilities.invokeAndWait(future);
		future.get();
	}

	private static BufferedImage paint(PrintPreviewFrame frame) {
		Component panel = frame.getPagePanel();
		panel.setSize(panel.getPreferredSize());
		BufferedImage image = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		try {
			panel.paint(graphics);
		} finally {
			graphics.dispose();
		}
		return image;
	}

	private static int[] pixels(BufferedImage image) {
		return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
	}

	private static long countDarkPixelsOnPaper(BufferedImage image) {
		return Arrays.stream(pixels(image)).filter(rgb -> new Color(rgb).getRed() < 100).count();
	}

	private static ReportPrintable report() {
		Field field = new Field();
		field.setId("Field.name");
		field.setName("Name");
		field.setColumnWidth(100);
		List<List<Object>> rows = new ArrayList<>();
		for (int i = 0; i < 200; i++) rows.add(List.of("Task " + i));
		return new ReportPrintable(new ReportModel("Task Information", List.of(field), rows, new int[] { 400 }, -1,
				java.util.Collections.nCopies(rows.size(), null), "Plan", false, false, true));
	}
}

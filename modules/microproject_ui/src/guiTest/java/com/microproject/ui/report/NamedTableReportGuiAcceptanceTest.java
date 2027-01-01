/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.report;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.GraphicsEnvironment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.configuration.ReportDefinition;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.dialog.CustomReportProjection.NamedTable;
import com.microproject.ui.export.GanttPreviewGuiEvidence;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.UiServices;

/** The named, persisted custom table is a real report projection, not a duplicated builder. */
class NamedTableReportGuiAcceptanceTest {
	@Test
	void savedNamedTablesOpenInReportViewAndExportTheSelectedRows(@TempDir Path directory) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A real desktop is required.");
		var project = fixture();
		Path mpo = directory.resolve("named.mpo");
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(mpo.toString());
		writer.exportFile();
		byte[] original = Files.readAllBytes(mpo);
		var reader = new MpoFileImporter();
		reader.setFileName(mpo.toString());
		reader.importFile();
		Project reopened = reader.getProject();
		assertNotSame(project, reopened);
		Map<String, String> preserved = reopened.snapshotCustomReportPresets();
		assertEquals(project.snapshotCustomReportPresets(), preserved);
		reopened.markSaved();

		try (var opened = GuiProjectWindow.open(reopened)) {
			var robot = opened.robot();
			var history = reopened.getUndoController();
			var undoCheckpoint = history.snapshotHistory(true, 100);
			var redoCheckpoint = history.snapshotHistory(false, 100);
			var undoBefore = undoCheckpoint.names();
			var redoBefore = redoCheckpoint.names();
			boolean canUndoBefore = history.canUndo(), canRedoBefore = history.canRedo();
			var tab = GuiAcceptanceSupport.findShowingButtonByText(opened.window(),
				ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ReportRibbonTask.title"));
			assertNotNull(tab);
			WindowAcceptanceAssertions.clickComponent(robot, tab);
			WindowAcceptanceAssertions.clickComponent(robot,
				RibbonGuiSupport.findVisibleOrExpand(robot, opened.window(), "RibbonReport"));
			var document = opened.manager().getCurrentFrame();
			GuiAcceptanceSupport.await(() -> document.getActiveTopView() instanceof ReportView view
				&& view.isShowing() && view.getPrintable() != null, "Report route didn't show its preview");
			ReportView view = (ReportView) document.getActiveTopView();
			int alpha = namedIndex(view, "Alpha report");
			int beta = namedIndex(view, "Beta report");
			assertTrue(alpha >= 0 && beta >= 0, "both named tables must be reachable in the existing report chooser");
			assertEquals(-1, namedIndex(view, "Chart control"), "chart template is not silently converted to a table");

			GuiAcceptanceSupport.selectComboBoxItem(robot, view.reportChoice, alpha);
			GuiAcceptanceSupport.await(() -> "Alpha report".equals(view.getPrintable().model().title()), "Alpha did not open");
			assertFalse(view.columnsChoice.isShowing(), "the saved table owns its own columns");
			assertEquals(List.of(List.of("Alpha task")), view.getPrintable().model().rows());
			assertEquals("Authored project name", view.getPrintable().model().projectName());
			var viewTab = GuiAcceptanceSupport.findShowingButtonByText(opened.window(),
				ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title"));
			assertNotNull(viewTab);
			WindowAcceptanceAssertions.clickComponent(robot, viewTab);
			WindowAcceptanceAssertions.clickComponent(robot,
				RibbonGuiSupport.findVisibleOrExpand(robot, opened.window(), "RibbonPrivacyMask"));
			GuiAcceptanceSupport.await(() -> "Project 01".equals(view.getPrintable().model().projectName()),
				"privacy toggle must refresh the active named projection");
			assertEquals("Authored project name", reopened.getName());
			var pageable = view.createPrintDocument(false, false, new javax.print.PrintService[0], null);
			assertSame(view.getPrintable(), pageable.getReportPrintable());
			SwingUtilities.invokeAndWait(pageable::preview);
			var preview = pageable.getPrintPreviewFrame();
			GuiAcceptanceSupport.await(preview::isShowing, "named table did not open print preview");
			String text = GanttPreviewGuiEvidence.saveOnce(robot, preview, directory.resolve("alpha.pdf"), "Project 01.pdf");
			assertTrue(text.contains("Alpha task"), "PDF must contain the selected named table's row");
			assertFalse(text.contains("Beta task"), "PDF must not contain a different report's row");
			SwingUtilities.invokeAndWait(preview::dispose);
			opened.activate();
			WindowAcceptanceAssertions.clickComponent(robot,
				RibbonGuiSupport.findVisibleOrExpand(robot, opened.window(), "RibbonPrivacyMask"));
			GuiAcceptanceSupport.await(() -> "Authored project name".equals(view.getPrintable().model().projectName()),
				"unmask must restore the authored display name");
			var unmasked = view.createPrintDocument(false, false, new javax.print.PrintService[0], null);
			SwingUtilities.invokeAndWait(unmasked::preview);
			var unmaskedPreview = unmasked.getPrintPreviewFrame();
			GuiAcceptanceSupport.await(unmaskedPreview::isShowing, "unmasked print preview did not open");
			String unmaskedText = GanttPreviewGuiEvidence.saveOnce(robot, unmaskedPreview, directory.resolve("alpha-unmasked.pdf"),
				"Authored project name.pdf");
			assertTrue(unmaskedText.contains("Alpha task"));
			assertFalse(unmaskedText.contains("Beta task"));
			SwingUtilities.invokeAndWait(unmaskedPreview::dispose);
			opened.activate();

			GuiAcceptanceSupport.selectComboBoxItem(robot, view.reportChoice, beta);
			GuiAcceptanceSupport.await(() -> "Beta report".equals(view.getPrintable().model().title()), "Beta did not open");
			assertEquals(List.of(List.of("Beta task")), view.getPrintable().model().rows());
			Path csv = directory.resolve("beta.csv");
			var calls = new AtomicInteger();
			var interactiveChooser = UiServices.getFileChooserProvider();
			UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
				@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) {
					throw new AssertionError("expected shared specialized CSV chooser");
				}
				@Override public String chooseFileName(UiServices.FileChooserOptions options, Object parent) {
					calls.incrementAndGet();
					return csv.toString();
				}
			});
			var export = GuiAcceptanceSupport.findShowingButtonByText(view, Messages.getString("ReportView.ExportCsv"));
			WindowAcceptanceAssertions.clickComponent(robot, export);
			GuiAcceptanceSupport.await(() -> Files.isRegularFile(csv), "named CSV not exported");
			assertEquals(1, calls.get());
			String csvText = Files.readString(csv, StandardCharsets.UTF_8);
			assertTrue(csvText.contains("Beta task"));
			assertFalse(csvText.contains("Alpha task"));
			GuiAcceptanceSupport.selectComboBoxItem(robot, view.reportChoice, 0);
			GuiAcceptanceSupport.await(() -> view.reportChoice.getSelectedItem() instanceof ReportDefinition
				&& view.getPrintable() != null && !"Beta report".equals(view.getPrintable().model().title()),
				"built-in report did not return");
			assertEquals(undoBefore, history.snapshotHistory(true, 100).names());
			assertEquals(redoBefore, history.snapshotHistory(false, 100).names());
			if (!undoBefore.isEmpty()) assertTrue(undoCheckpoint.matchesRemainingPrefix(0, undoBefore.size()));
			if (!redoBefore.isEmpty()) assertTrue(redoCheckpoint.matchesRemainingPrefix(0, redoBefore.size()));
			assertEquals(canUndoBefore, history.canUndo());
			assertEquals(canRedoBefore, history.canRedo());
			assertFalse(reopened.needsSaving(), "opening and exporting reports must not edit the project");
			assertEquals(preserved, reopened.snapshotCustomReportPresets());
			assertArrayEquals(original, Files.readAllBytes(mpo));
			UiServices.setFileChooserProvider(interactiveChooser);
			verifySelectedChartLegend(opened, view, reopened, directory);
		}
	}

	@Test
	void physicalNamedTableSelectionBandedRowsUndoAndMpoRoundTrip(@TempDir Path directory) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A real desktop is required.");
		Project project = fixture();
		for (String name : List.of("Alpha second", "Alpha third")) {
			var task = project.createScriptedTask();
			task.setName(name);
		}
		project.recalculate();
		assertEquals(4, project.getTaskList().size(), "the four authored rows are inserted exactly once");
		project.markSaved();
		Map<String, String> before = project.snapshotCustomReportPresets();
		Map<String, String> styled;
		Path archive = directory.resolve("styled.mpo");
		try (var opened = GuiProjectWindow.open(project)) {
			ReportView view = openReport(opened);
			var robot = opened.robot();
			GuiAcceptanceSupport.selectComboBoxItem(robot, view.reportChoice, namedIndex(view, "Alpha report"));
			GuiAcceptanceSupport.await(() -> view.getPrintable() != null && "Alpha report".equals(view.getPrintable().model().title()),
				"Alpha table not rendered");
			assertEquals(3, view.getPrintable().model().rows().size());
			assertFalse(view.hasSelectedNamedTable());
			assertFalse(view.getPrintable().bandedRows());
			clickReportPoint(opened, view, 300, 60);
			assertFalse(view.hasSelectedNamedTable(), "title/blank paper is not the table object");
			clickReportPoint(opened, view, 300, 91);
			GuiAcceptanceSupport.await(view::hasSelectedNamedTable, "physical header click did not select the table");
			String tabTitle = ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ReportTableDesignRibbonTask.title");
			GuiAcceptanceSupport.await(() -> {
				try { return GuiAcceptanceSupport.findShowingButtonByText(opened.window(), tabTitle) != null; }
				catch (Exception error) { throw new AssertionError(error); }
			}, "Table Design tab missing");
			var design = GuiAcceptanceSupport.findShowingButtonByText(opened.window(), tabTitle);
			assertNotNull(design, "only the selected table exposes Table Design");
			WindowAcceptanceAssertions.clickComponent(robot, design);
			var band = RibbonGuiSupport.findVisibleOrExpand(robot, opened.window(), "RibbonReportTableBandedRows");
			assertTrue(band.isEnabled());
			assertFalse(band.isSelected());
			int white = reportPixel(opened, view, 500, 138);
			WindowAcceptanceAssertions.clickComponent(robot, band);
			GuiAcceptanceSupport.await(() -> view.getPrintable().bandedRows(), "banded rows not rendered");
			assertEquals(new java.awt.Color(0xE7, 0xF3, 0xF1), new java.awt.Color(reportPixel(opened, view, 500, 138)));
			assertEquals(java.awt.Color.WHITE, new java.awt.Color(white));
			assertEquals(java.awt.Color.WHITE, new java.awt.Color(reportPixel(opened, view, 500, 123)));
			assertEquals(java.awt.Color.WHITE, new java.awt.Color(reportPixel(opened, view, 500, 153)));
			assertTrue(project.needsSaving());
			styled = project.snapshotCustomReportPresets();
			assertNotEquals(before.get("Alpha report"), styled.get("Alpha report"));
			assertEquals(before.get("Beta report"), styled.get("Beta report"));

			// Global physical Undo/Redo act on the named workspace's document history.
			int menuModifier = (java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()
				& java.awt.event.InputEvent.META_DOWN_MASK) != 0
				? java.awt.event.KeyEvent.VK_META : java.awt.event.KeyEvent.VK_CONTROL;
			robot.keyPress(menuModifier); robot.keyPress(java.awt.event.KeyEvent.VK_Z);
			robot.keyRelease(java.awt.event.KeyEvent.VK_Z); robot.keyRelease(menuModifier);
			GuiAcceptanceSupport.await(() -> !view.getPrintable().bandedRows(), "Undo did not remove row bands");
			assertEquals(before, project.snapshotCustomReportPresets(), "Undo restores exact original preset bytes");
			assertEquals(java.awt.Color.WHITE, new java.awt.Color(reportPixel(opened, view, 500, 138)));
			robot.keyPress(menuModifier); robot.keyPress(java.awt.event.KeyEvent.VK_Y);
			robot.keyRelease(java.awt.event.KeyEvent.VK_Y); robot.keyRelease(menuModifier);
			GuiAcceptanceSupport.await(() -> view.getPrintable().bandedRows(), "Redo did not restore row bands");
			assertEquals(styled, project.snapshotCustomReportPresets());

			var pages = view.createPrintDocument(false, false, new javax.print.PrintService[0], null);
			SwingUtilities.invokeAndWait(pages::preview);
			var preview = pages.getPrintPreviewFrame();
			GuiAcceptanceSupport.await(preview::isShowing, "styled print preview missing");
			Path pdf = directory.resolve("styled.pdf");
			String text = GanttPreviewGuiEvidence.saveOnce(robot, preview, pdf);
			assertTrue(text.contains("Alpha task") && text.contains("Alpha second") && text.contains("Alpha third"));
			assertFalse(text.contains("Beta task"));
			try (var reader = new org.openpdf.text.pdf.PdfReader(Files.readAllBytes(pdf))) {
				String operators = new String(reader.getPageContent(1), StandardCharsets.ISO_8859_1);
				var colors = java.util.regex.Pattern.compile("([0-9.]+)\\s+([0-9.]+)\\s+([0-9.]+)\\s+rg\\b").matcher(operators);
				boolean rowFill = false;
				while (colors.find()) {
					if (Math.abs(Double.parseDouble(colors.group(1)) - 0xE7 / 255d) < .005
						&& Math.abs(Double.parseDouble(colors.group(2)) - 0xF3 / 255d) < .005
						&& Math.abs(Double.parseDouble(colors.group(3)) - 0xF1 / 255d) < .005) rowFill = true;
				}
				assertTrue(rowFill, "actual PDF page lacks the alternating-row fill color operator");
			}
			SwingUtilities.invokeAndWait(preview::dispose);
			opened.activate();
			clickReportPoint(opened, view, 300, 60);
			GuiAcceptanceSupport.await(() -> !view.hasSelectedNamedTable(), "outside table click did not clear selection");
			GuiAcceptanceSupport.selectComboBoxItem(robot, view.reportChoice, namedIndex(view, "Beta report"));
			GuiAcceptanceSupport.await(() -> "Beta report".equals(view.getPrintable().model().title()), "other table not rendered");
			assertFalse(view.getPrintable().bandedRows());
			assertFalse(view.hasSelectedNamedTable());
			assertFalse(view.toggleSelectedTableBandedRows(), "unselected table must not accept a stale action");
			assertEquals(styled, project.snapshotCustomReportPresets());
			clickReportPoint(opened, view, 300, 91);
			GuiAcceptanceSupport.await(view::hasSelectedNamedTable, "Beta table did not select");
			robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
			robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> !view.hasSelectedNamedTable(), "Escape did not clear Beta table selection");
			SwingUtilities.invokeAndWait(() -> project.setReadOnly(true));
			try {
				clickReportPoint(opened, view, 300, 91);
				GuiAcceptanceSupport.await(view::hasSelectedNamedTable, "read-only Beta table did not select");
				var readOnlyDesign = GuiAcceptanceSupport.findShowingButtonByText(opened.window(), tabTitle);
				assertNotNull(readOnlyDesign);
				WindowAcceptanceAssertions.clickComponent(robot, readOnlyDesign);
				var readOnlyBand = RibbonGuiSupport.findVisibleOrExpand(robot, opened.window(), "RibbonReportTableBandedRows");
				assertFalse(readOnlyBand.isEnabled());
				WindowAcceptanceAssertions.clickDisabledComponent(robot, readOnlyBand);
				SwingUtilities.invokeAndWait(() -> assertFalse(view.toggleSelectedTableBandedRows(), "read-only table must reject a stale action"));
				assertFalse(view.getPrintable().bandedRows());
			} finally {
				SwingUtilities.invokeAndWait(() -> project.setReadOnly(false));
			}
			assertEquals(styled, project.snapshotCustomReportPresets());
			var writer = new MpoFileImporter();
			writer.setProject(project);
			writer.setFileName(archive.toString());
			writer.exportFile();
		}
		var reader = new MpoFileImporter();
		reader.setFileName(archive.toString());
		reader.importFile();
		Project reopened = reader.getProject();
		assertEquals(styled, reopened.snapshotCustomReportPresets());
		try (var opened = GuiProjectWindow.open(reopened)) {
			ReportView view = openReport(opened);
			GuiAcceptanceSupport.selectComboBoxItem(opened.robot(), view.reportChoice, namedIndex(view, "Alpha report"));
			GuiAcceptanceSupport.await(() -> view.getPrintable().bandedRows(), "reopened Alpha lost banding");
			assertFalse(view.hasSelectedNamedTable(), "opening does not resurrect a stale object selection");
			assertEquals(new java.awt.Color(0xE7, 0xF3, 0xF1), new java.awt.Color(reportPixel(opened, view, 500, 138)));
			GuiAcceptanceSupport.selectComboBoxItem(opened.robot(), view.reportChoice, namedIndex(view, "Beta report"));
			GuiAcceptanceSupport.await(() -> "Beta report".equals(view.getPrintable().model().title()), "Beta not reopened");
			assertFalse(view.getPrintable().bandedRows());

			// A real narrow window must expose the selected table's context
			// directly or via its actual tab-overflow menu, never when unselected.
			GuiAcceptanceSupport.selectComboBoxItem(opened.robot(), view.reportChoice, namedIndex(view, "Alpha report"));
			GuiAcceptanceSupport.await(() -> "Alpha report".equals(view.getPrintable().model().title())
				&& view.getPrintable().bandedRows(), "narrow Alpha not rendered");
			SwingUtilities.invokeAndWait(() -> opened.window().setSize(640, opened.window().getHeight()));
			opened.robot().waitForIdle();
			GuiAcceptanceSupport.await(() -> opened.window().getWidth() >= 640 && opened.window().getWidth() <= 680,
				"the actual window did not reach the narrow tab-strip width");
			System.out.println("Named report context narrow width=" + opened.window().getWidth()
				+ " locale=" + java.util.Locale.getDefault());
			assertFalse(view.hasSelectedNamedTable());
			assertNull(reportDesignTab(opened, false), "unselected report must not offer Table Design");
			clickReportPoint(opened, view, 300, 91);
			GuiAcceptanceSupport.await(view::hasSelectedNamedTable, "physical narrow table selection failed");
			var narrowDesign = reportDesignTab(opened, true);
			assertNotNull(narrowDesign, "selected narrow report must offer Table Design");
			WindowAcceptanceAssertions.clickComponent(opened.robot(), narrowDesign);
			var narrowBand = RibbonGuiSupport.findVisibleOrExpand(opened.robot(), opened.window(), "RibbonReportTableBandedRows");
			assertTrue(narrowBand.isEnabled() && narrowBand.isSelected());
			WindowAcceptanceAssertions.clickComponent(opened.robot(), narrowBand);
			GuiAcceptanceSupport.await(() -> !view.getPrintable().bandedRows(), "narrow table style did not change");
			assertEquals(styled.get("Beta report"), reopened.snapshotCustomReportPresets().get("Beta report"));
			assertNotEquals(styled.get("Alpha report"), reopened.snapshotCustomReportPresets().get("Alpha report"));
			assertEquals(java.awt.Color.WHITE, new java.awt.Color(reportPixel(opened, view, 500, 138)));
			clickReportPoint(opened, view, 300, 60);
			GuiAcceptanceSupport.await(() -> !view.hasSelectedNamedTable(), "narrow outside click did not clear selection");
			assertNull(reportDesignTab(opened, false), "deselected narrow report retained Table Design");
		}
	}

	/** Actual tab or menu-item route; does not call the internal ribbon selection API. */
	private static javax.swing.AbstractButton reportDesignTab(GuiProjectWindow opened, boolean expected) throws Exception {
		String tabProperty = com.microproject.ui.ribbon.ModernRibbonPanel.TAB_ID_PROPERTY;
		String id = "ReportTableDesignRibbonTask";
		var direct = showingRibbonControl(opened.window(), tabProperty, id);
		if (direct != null) return direct;
		var overflow = showingRibbonControl(opened.window(),
			com.microproject.ui.ribbon.ModernRibbonPanel.TAB_OVERFLOW_PROPERTY, Boolean.TRUE);
		if (overflow == null) return null;
		WindowAcceptanceAssertions.clickComponent(opened.robot(), overflow);
		GuiAcceptanceSupport.await(() -> overflow.getClientProperty(
			com.microproject.ui.ribbon.ModernRibbonPanel.TAB_OVERFLOW_POPUP_PROPERTY) instanceof javax.swing.JPopupMenu popup
			&& popup.isShowing(), "narrow tab overflow did not open");
		var popup = (javax.swing.JPopupMenu) overflow.getClientProperty(
			com.microproject.ui.ribbon.ModernRibbonPanel.TAB_OVERFLOW_POPUP_PROPERTY);
		var item = showingRibbonControl(popup, tabProperty, id);
		if (item == null || !expected) {
			opened.robot().keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
			opened.robot().keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> !popup.isShowing(), "narrow tab overflow did not close");
		}
		return item;
	}

	private static javax.swing.AbstractButton showingRibbonControl(java.awt.Component root, String property, Object value)
			throws Exception {
		var result = new java.util.concurrent.atomic.AtomicReference<javax.swing.AbstractButton>();
		SwingUtilities.invokeAndWait(() -> {
			for (var component : com.microproject.ui.menu.testsupport.UiComponentWalker.flatten(root)) {
				if (component instanceof javax.swing.AbstractButton button && button.isShowing()
					&& value.equals(button.getClientProperty(property))) {
					result.set(button);
					return;
				}
			}
		});
		return result.get();
	}

	private static ReportView openReport(GuiProjectWindow opened) throws Exception {
		var tab = GuiAcceptanceSupport.findShowingButtonByText(opened.window(),
			ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ReportRibbonTask.title"));
		assertNotNull(tab);
		WindowAcceptanceAssertions.clickComponent(opened.robot(), tab);
		WindowAcceptanceAssertions.clickComponent(opened.robot(),
			RibbonGuiSupport.findVisibleOrExpand(opened.robot(), opened.window(), "RibbonReport"));
		var frame = opened.manager().getCurrentFrame();
		GuiAcceptanceSupport.await(() -> frame.getActiveTopView() instanceof ReportView report
			&& report.isShowing() && report.getPrintable() != null, "Report view missing");
		return (ReportView) frame.getActiveTopView();
	}

	/** Layout-coordinate probe mapped independently through the printable PageFormat and default preview scale. */
	private static java.awt.Point reportPoint(ReportView view, int x, int y) throws Exception {
		var result = new java.util.concurrent.atomic.AtomicReference<java.awt.Point>();
		SwingUtilities.invokeAndWait(() -> {
			var page = com.microproject.ui.menu.testsupport.UiComponentWalker.flatten(view).stream()
				.filter(c -> c.isShowing() && "reportPage-0".equals(c.getName())).findFirst().orElseThrow();
			var format = view.getPrintable().getPageFormat(0);
			double zoom = (page.getPreferredSize().width - 24d) / format.getWidth();
			int localX = 12 + (int) Math.round(zoom * (format.getImageableX() + x * format.getImageableWidth() / 1008));
			int localY = 12 + (int) Math.round(zoom * (format.getImageableY() + y * format.getImageableHeight() / 612));
			var component = (javax.swing.JComponent) page;
			component.scrollRectToVisible(new java.awt.Rectangle(localX, localY, 2, 2));
			assertTrue(component.getVisibleRect().contains(localX, localY), "the report point must be physically visible");
			var point = page.getLocationOnScreen();
			point.translate(localX, localY);
			result.set(point);
		});
		return result.get();
	}

	private static void clickReportPoint(GuiProjectWindow opened, ReportView view, int x, int y) throws Exception {
		var point = reportPoint(view, x, y);
		opened.robot().mouseMove(point.x, point.y);
		opened.robot().mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		opened.robot().mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		opened.robot().waitForIdle();
	}

	private static int reportPixel(GuiProjectWindow opened, ReportView view, int x, int y) throws Exception {
		var point = reportPoint(view, x, y);
		opened.robot().waitForIdle();
		return opened.robot().getPixelColor(point.x, point.y).getRGB();
	}

	/** Continue from the same restored document, whose named charts used to be unreachable. */
	private static void verifySelectedChartLegend(GuiProjectWindow opened, ReportView view, Project project, Path directory) throws Exception {
		int chart = -1;
		for (int i=0;i<view.reportChoice.getItemCount();i++)
			if (view.reportChoice.getItemAt(i) instanceof com.microproject.ui.dialog.CustomReportProjection.NamedChart c && "Chart control".equals(c.name())) chart=i;
		assertTrue(chart >= 0);
		var original = project.snapshotCustomReportPresets();
		var robot = opened.robot();
		GuiAcceptanceSupport.selectComboBoxItem(robot,view.reportChoice,chart);
		GuiAcceptanceSupport.await(() -> view.getPrintable()!=null && "Chart control".equals(view.getPrintable().model().title()), "named chart missing");
		assertFalse(view.hasSelectedNamedChart()); assertFalse(view.hasSelectedNamedTable());
		assertFalse(view.toggleSelectedChartLegend());
		clickReportPoint(opened,view,300,130);
		GuiAcceptanceSupport.await(view::hasSelectedNamedChart,"click inside chart did not select it");
		String title=ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ReportChartDesignRibbonTask.title");
		var design=GuiAcceptanceSupport.findShowingButtonByText(opened.window(),title);
		WindowAcceptanceAssertions.clickComponent(robot,design);
		var legend=RibbonGuiSupport.findVisibleOrExpand(robot,opened.window(),"RibbonReportChartLegend");
		assertTrue(legend.isSelected() && legend.isEnabled());
		WindowAcceptanceAssertions.clickComponent(robot,legend);
		GuiAcceptanceSupport.await(() -> view.hasSelectedNamedChart() && !view.selectedChartLegend(),"legend did not turn off");
		var styled=project.snapshotCustomReportPresets();
		assertNotEquals(original.get("Chart control"),styled.get("Chart control"));
		assertEquals(original.get("Alpha report"),styled.get("Alpha report")); assertEquals(original.get("Beta report"),styled.get("Beta report"));
		var pages=view.createPrintDocument(false,false,new javax.print.PrintService[0],null);
		SwingUtilities.invokeAndWait(pages::preview);
		var preview=pages.getPrintPreviewFrame();
		GuiAcceptanceSupport.await(preview::isShowing,"chart print preview missing");
		String text=GanttPreviewGuiEvidence.saveOnce(robot,preview,directory.resolve("chart-no-legend.pdf"));
		assertTrue(text.contains("Chart control"));
		assertFalse(text.contains(Messages.getString("Field.actualWork")),"hidden legend was printed");
		SwingUtilities.invokeAndWait(preview::dispose); opened.activate();
		// Re-select the figure after the nested print window before dispatching document keys.
		clickReportPoint(opened,view,300,130);
		int modifier=(java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx() & java.awt.event.InputEvent.META_DOWN_MASK)!=0
			? java.awt.event.KeyEvent.VK_META : java.awt.event.KeyEvent.VK_CONTROL;
		robot.keyPress(modifier);robot.keyPress(java.awt.event.KeyEvent.VK_Z);robot.keyRelease(java.awt.event.KeyEvent.VK_Z);robot.keyRelease(modifier);
		GuiAcceptanceSupport.await(() -> view.selectedChartLegend() && original.equals(project.snapshotCustomReportPresets()),"undo did not restore chart legend");
		robot.keyPress(modifier);robot.keyPress(java.awt.event.KeyEvent.VK_Y);robot.keyRelease(java.awt.event.KeyEvent.VK_Y);robot.keyRelease(modifier);
		GuiAcceptanceSupport.await(() -> !view.selectedChartLegend() && styled.equals(project.snapshotCustomReportPresets()),"redo did not hide chart legend");
		clickReportPoint(opened,view,300,60);
		GuiAcceptanceSupport.await(() -> !view.hasSelectedNamedChart(),"title click retained chart context");
		assertFalse(view.toggleSelectedChartLegend()); assertFalse(view.toggleSelectedTableBandedRows());
		clickReportPoint(opened,view,300,130);
		GuiAcceptanceSupport.await(view::hasSelectedNamedChart,"figure selection missing");
		robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE); robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> !view.hasSelectedNamedChart(),"Escape retained chart selection");
		clickReportPoint(opened,view,300,130);
		GuiAcceptanceSupport.await(view::hasSelectedNamedChart,"figure re-selection missing");
		SwingUtilities.invokeAndWait(() -> {
			project.setReadOnly(true);
			try { assertFalse(view.toggleSelectedChartLegend()); }
			finally { project.setReadOnly(false); }
		});
		var first = opened.manager().getCurrentFrame();
		var second = fixture(); second.setName("Other chart document"); second.markSaved();
		var otherPresets = second.snapshotCustomReportPresets();
		SwingUtilities.invokeAndWait(() -> opened.manager().addProjectFrame(second));
		GuiAcceptanceSupport.await(() -> opened.manager().getCurrentFrame().getProject() == second,"second document not active");
		SwingUtilities.invokeAndWait(() -> assertFalse(view.toggleSelectedChartLegend(),"stale chart command targeted background owner"));
		assertEquals(styled,project.snapshotCustomReportPresets());
		assertEquals(otherPresets,second.snapshotCustomReportPresets());
		assertFalse(second.needsSaving());
		SwingUtilities.invokeAndWait(() -> opened.manager().activateDocumentWindow(first));
	}

	private static int namedIndex(ReportView view, String name) {
		for (int i = 0; i < view.reportChoice.getItemCount(); i++)
			if (view.reportChoice.getItemAt(i) instanceof NamedTable table && name.equals(table.name())) return i;
		return -1;
	}

	private static Project fixture() {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("named-report", undo), undo);
		project.setName("Authored project name");
		project.initialize(false, false);
		for (String name : List.of("Alpha task", "Beta task")) {
			var task = project.createScriptedTask();
			task.setName(name);
		}
		project.putCustomReportPreset("Alpha report", preset("table", "Alpha"));
		project.putCustomReportPreset("Beta report", preset("table", "Beta"));
		project.putCustomReportPreset("Chart control", preset("chart", ""));
		project.recalculate();
		return project;
	}

	private static String preset(String template, String name) {
		return Map.of("template", template, "columns", "Field.name", "filterId", "all", "groupId", "none",
			"nameContains", name, "sort", "Field.name").entrySet().stream()
			.map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
			.collect(java.util.stream.Collectors.joining("\n"));
	}

	private static String encode(String value) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
	}
}

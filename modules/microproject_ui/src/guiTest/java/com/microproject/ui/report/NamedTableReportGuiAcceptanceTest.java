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
		}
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
			project.connectTask(task);
			project.getTaskOutlines().addToAll(task, null);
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

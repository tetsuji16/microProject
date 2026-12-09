/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JComboBox;
import javax.swing.SwingConstants;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.jfree.chart.ChartPanel;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.reports.model.ReportModel;
import com.microproject.reports.render.ReportPreview;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.UiServices;

/** Exercises the standalone Builder's physical Load, preview, and CSV actions (#2214). */
class CustomReportBlankGuiAcceptanceTest {
	private static final String VALID = "With fields";
	private static final String BLANK = "Blank layout";
	private static final String OBSOLETE = "Obsolete fields";

	@TempDir Path outputDirectory;
	@TempDir Path projectDirectory;
	private CustomReportDialogBox dialog;
	private UiServices.FileChooserProvider previousChooser;

	@BeforeEach
	void captureChooser() {
		previousChooser = UiServices.getFileChooserProvider();
	}

	@AfterEach
	void restoreAndClose() throws Exception {
		UiServices.setFileChooserProvider(previousChooser);
		if (dialog == null) return;
		SwingUtilities.invokeAndWait(() -> {
			for (Window window : dialog.getOwnedWindows())
				window.dispose();
			dialog.dispose();
		});
	}

	@Test
	void robotBlankLayoutRemovedOrObsoleteColumnsRefuseCsvAndNoRowsStaysValid() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop is required for physical report operations.");
		Path nativeFile = projectDirectory.resolve("four-synthetic-report-tasks.mpo");
		Project fixture = newProject();
		var writer = new MpoFileImporter();
		writer.setProject(fixture);
		writer.setFileName(nativeFile.toString());
		writer.exportFile();
		byte[] savedProject = Files.readAllBytes(nativeFile);
		var reader = new MpoFileImporter();
		reader.setFileName(nativeFile.toString());
		reader.importFile();
		Project project = reader.getProject();
		assertEquals(fixture.getCustomReportPresets(), project.getCustomReportPresets(),
			"the synthetic report layouts must come from a reopened native project");
		dialog = edt(() -> new CustomReportDialogBox(null, project));
		Robot robot = showDialog();
		Path sentinel = outputDirectory.resolve("would-be-overwritten.csv");
		byte[] original = "Existing content\n".getBytes(StandardCharsets.UTF_8);
		Files.write(sentinel, original);
		AtomicReference<Path> selectedPath = new AtomicReference<>(sentinel);
		AtomicInteger chooserCalls = installChooser(selectedPath);
		assertEquals(4, edt(this::model).rows().size());

		load(robot, BLANK);
		assertNoOutput(robot, chooserCalls);
		assertArrayEquals(original, Files.readAllBytes(sentinel), "refused CSV must not truncate an existing file");
		assertBlank();

		// The blank layout remains selectable and switching to a valid layout recovers immediately.
		load(robot, VALID);
		assertEquals(List.of("Alpha", "Beta", "Done", "Future"), names(edt(this::model)));
		clearOnlySelectedColumn(robot);
		click(robot, "report.generate");
		assertBlank();
		assertNoOutput(robot, chooserCalls);

		load(robot, VALID);
		load(robot, OBSOLETE);
		assertBlank();
		assertNoOutput(robot, chooserCalls);
		try (var files = Files.list(outputDirectory)) {
			assertEquals(List.of(sentinel), files.toList(), "invalid layouts must not create files");
		}
		assertArrayEquals(original, Files.readAllBytes(sentinel));

		// Zero tasks differs from zero fields: name column + no matches gives a fresh header-only CSV.
		load(robot, VALID);
		JTextField nameFilter = edt(() -> (JTextField) field("contains"));
		CriticalChainStatusDialogGuiAcceptanceTest.click(robot, nameFilter);
		robot.keyPress(KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_Z);
		click(robot, "report.generate");
		ReportModel empty = edt(this::model);
		assertNotNull(empty, "selected columns with zero matching tasks are a valid report");
		assertTrue(empty.rows().isEmpty(), "the preview must contain no earlier tasks");
		assertEquals(1, empty.columns().size());
		selectedPath.set(outputDirectory.resolve("empty-result.csv"));
		click(robot, "report.export");
		GuiAcceptanceSupport.await(() -> Files.isRegularFile(selectedPath.get()), "valid header-only CSV was not created");
		assertEquals(List.of(empty.displayLabels()), csvRecords(selectedPath.get()));
		assertEquals(1, chooserCalls.get());

		// The preview button may own focus after the preceding operation; restore the name field explicitly.
		CriticalChainStatusDialogGuiAcceptanceTest.click(robot, nameFilter);
		robot.keyPress(KeyEvent.VK_END);
		robot.keyRelease(KeyEvent.VK_END);
		robot.keyPress(KeyEvent.VK_BACK_SPACE);
		robot.keyRelease(KeyEvent.VK_BACK_SPACE);
		load(robot, VALID);
		ReportModel restored = edt(this::model);
		assertEquals(List.of("Alpha", "Beta", "Done", "Future"), names(restored));
		selectedPath.set(outputDirectory.resolve("restored.csv"));
		click(robot, "report.export");
		GuiAcceptanceSupport.await(() -> Files.isRegularFile(selectedPath.get()), "restored report CSV was not created");
		assertEquals(restored.displayLabels(), csvRecords(selectedPath.get()).getFirst());
		assertEquals(restored.rows(), csvRecords(selectedPath.get()).subList(1, 5));
		assertEquals(2, chooserCalls.get());
		assertArrayEquals(savedProject, Files.readAllBytes(nativeFile),
			"opening the project, switching reports, and exporting CSV never rewrite the MPO");
	}

	@Test
	void robotPrintRejectsBlankAndCsvUsesPreviewSnapshotFromBeforeModalChooser() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop is required for physical report operations.");
		Project project = newProject();
		project.getCustomReportPresets().put("Chart layout", preset("chart", "Field.name"));
		// Observe the report handed to the printer bridge without invoking a real printer.
		List<ReportModel> printed = new ArrayList<>();
		dialog = edt(() -> new CustomReportDialogBox(null, project, printed::add));
		Robot robot = showDialog();

		load(robot, "Chart layout");
		assertTrue(edt(() -> ((ChartPanel) field("chartPreview")).isShowing()));
		assertNotNull(edt(() -> ((ChartPanel) field("chartPreview")).getChart()));
		click(robot, "report.print");
		assertEquals(1, printed.size());
		assertEquals(List.of("Alpha", "Beta", "Done", "Future"), names(printed.getFirst()));
		load(robot, BLANK);
		assertBlank();
		assertNull(edt(() -> ((ChartPanel) field("chartPreview")).getChart()), "old chart data must not survive an empty layout");
		click(robot, "report.print");
		GuiAcceptanceSupport.await(() -> !printed.isEmpty() && warningShowing(), "blank Print did not explain the rejection");
		assertEquals(1, printed.size(), "blank layout must not reach the printer bridge");
		dismissWarning(robot);

		load(robot, VALID);
		ReportModel before = edt(this::model);
		Path csv = outputDirectory.resolve("stable.csv");
		NormalTask changed = project.getTaskList().stream().filter(NormalTask.class::isInstance).map(NormalTask.class::cast)
			.filter(task -> "Alpha".equals(task.getName())).findFirst().orElseThrow();
		AtomicReference<ReportModel> modelDuringChooser = new AtomicReference<>();
		UiServices.setFileChooserProvider((save, suggestedName, parent) -> {
			assertTrue(save);
			// Reproduce the EDT's nested event loop during a modal file picker.
			// Another schedule event updates the current preview before approval.
			JDialog nested = new JDialog(dialog, "CSV picker fixture", true);
			nested.add(new JLabel("CSV picker fixture", SwingConstants.CENTER));
			nested.pack();
			nested.setLocationRelativeTo(dialog);
			SwingUtilities.invokeLater(() -> {
				changed.setName("Changed while choosing");
				dialog.scheduleChanged(null);
				SwingUtilities.invokeLater(nested::dispose);
			});
			nested.setVisible(true);
			try { modelDuringChooser.set(model()); }
			catch (Exception failure) { throw new AssertionError(failure); }
			return csv.toString();
		});
		click(robot, "report.export");
		GuiAcceptanceSupport.await(() -> Files.isRegularFile(csv), "CSV chooser approval did not produce the file");
		assertNotNull(modelDuringChooser.get(), "the chooser must have returned through its nested EDT path");
		assertTrue(names(modelDuringChooser.get()).contains("Changed while choosing"), "a newer preview must exist before approval");
		var rows = csvRecords(csv);
		assertEquals(before.displayLabels(), rows.getFirst());
		assertEquals(before.rows(), rows.subList(1, rows.size()), "export the current snapshot from the start of the command, not a different later preview");
	}

	private Project newProject() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Blank report fixture", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		for (String name : List.of("Alpha", "Beta", "Done", "Future")) {
			NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setName(name);
		}
		project.getCustomReportPresets().put(BLANK, preset("blank", ""));
		project.getCustomReportPresets().put(VALID, preset("table", "Field.name"));
		project.getCustomReportPresets().put(OBSOLETE, preset("table", "Field.obsolete"));
		return project;
	}

	private static String preset(String template, String columns) {
		return CustomReportDialogBox.encodePreset(Map.of("template", template, "columns", columns,
			"filter", UsabilityStrings.text("report.all"), "group", UsabilityStrings.text("report.none"),
			"sort", "Field.name", "summary", "false"));
	}

	private AtomicInteger installChooser(AtomicReference<Path> selectedPath) {
		AtomicInteger calls = new AtomicInteger();
		UiServices.setFileChooserProvider((save, selectedName, parent) -> {
			assertTrue(save);
			calls.incrementAndGet();
			return selectedPath.get().toString();
		});
		return calls;
	}

	private Robot showDialog() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			dialog.setLocation(48, 48);
			dialog.setAlwaysOnTop(true);
			dialog.setVisible(true);
		});
		GuiAcceptanceSupport.await(() -> dialog.isShowing() && dialog.isActive(), "Custom Report Builder is not active");
		GuiAcceptanceSupport.awaitLaidOut(dialog, "Custom Report Builder did not finish layout");
		return new GuiRobot();
	}

	private void assertNoOutput(Robot robot, AtomicInteger chooserCalls) throws Exception {
		click(robot, "report.export");
		GuiAcceptanceSupport.await(() -> chooserCalls.get() != 0 || warningShowing(), "invalid layout showed no feedback");
		assertEquals(0, chooserCalls.get(), "the invalid layout must not call the CSV chooser");
		dismissWarning(robot);
	}

	private void dismissWarning(Robot robot) throws Exception {
		JDialog warning = edt(this::warning);
		assertNotNull(warning);
		String message = Locale.JAPANESE.getLanguage().equals(Locale.getDefault().getLanguage())
			? "レポート列を1つ以上選択してください。" : "Select at least one report column.";
		assertTrue(edt(() -> hasLabel(warning, message)), "show localized no-columns feedback");
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !warning.isShowing(), "the explicit output guard warning did not close");
	}

	private boolean warningShowing() {
		try { return edt(this::warning) != null; }
		catch (Exception trouble) { throw new AssertionError(trouble); }
	}

	private JDialog warning() {
		for (Window window : dialog.getOwnedWindows())
			if (window instanceof JDialog child && child.isShowing()) return child;
		return null;
	}

	private static boolean hasLabel(Container root, String text) {
		for (Component child : root.getComponents()) {
			if (child instanceof JLabel label && text.equals(label.getText())
				|| child instanceof Container nested && hasLabel(nested, text))
				return true;
		}
		return false;
	}

	private void assertBlank() throws Exception {
		assertNull(edt(this::model), "the previous report model must be discarded");
		assertEquals(UsabilityStrings.text("report.blankPreview"), edt(() -> ((JLabel) field("summary")).getText()));
		assertFalse(edt(() -> showingReport(dialog)), "blank layouts may not display a page from the previous report");
	}

	private static boolean showingReport(Container root) {
		for (Component child : root.getComponents()) {
			if (child instanceof ReportPreview && child.isShowing()
				|| child instanceof Container nested && showingReport(nested))
				return true;
		}
		return false;
	}

	private void load(Robot robot, String name) throws Exception {
		JComboBox<?> presets = edt(() -> (JComboBox<?>) field("presets"));
		int index = edt(() -> {
			for (int i = 0; i < presets.getItemCount(); i++)
				if (name.equals(presets.getItemAt(i))) return i;
			throw new AssertionError("Missing preset: " + name);
		});
		GuiAcceptanceSupport.selectComboBoxItem(robot, presets, index);
		click(robot, "report.load");
	}

	private void clearOnlySelectedColumn(Robot robot) throws Exception {
		JList<?> list = edt(() -> (JList<?>) field("columns"));
		Point point = edt(() -> {
			assertEquals(1, list.getSelectedIndices().length);
			int index = list.getSelectedIndex();
			list.ensureIndexIsVisible(index);
			var bounds = list.getCellBounds(index, index);
			Point origin = list.getLocationOnScreen();
			return new Point(origin.x + bounds.x + bounds.width / 2, origin.y + bounds.y + bounds.height / 2);
		});
		int modifier = (Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx() & InputEvent.META_DOWN_MASK) != 0
			? KeyEvent.VK_META : KeyEvent.VK_CONTROL;
		robot.keyPress(modifier);
		try {
			robot.mouseMove(point.x, point.y);
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		} finally { robot.keyRelease(modifier); }
		robot.waitForIdle();
		assertTrue(edt(list::isSelectionEmpty), "the physical selection gesture must clear the last selected column");
	}

	private void click(Robot robot, String key) throws Exception {
		CriticalChainStatusDialogGuiAcceptanceTest.click(robot,
			GuiAcceptanceSupport.findShowingButtonByText(dialog, UsabilityStrings.text(key)));
	}

	private ReportModel model() throws Exception {
		return (ReportModel) field("reportModel");
	}

	private Object field(String name) throws Exception {
		var member = CustomReportDialogBox.class.getDeclaredField(name);
		member.setAccessible(true);
		return member.get(dialog);
	}

	private static List<Object> names(ReportModel model) {
		return model.rows().stream().map(List::getFirst).toList();
	}

	private static List<List<String>> csvRecords(Path path) throws Exception {
		String data = Files.readString(path, StandardCharsets.UTF_8);
		assertTrue(data.startsWith("\uFEFF"), "CSV must keep the existing UTF-8 BOM");
		try (var parsed = CSVParser.parse(data.substring(1), CSVFormat.RFC4180)) {
			return parsed.getRecords().stream().map(record -> record.toList()).toList();
		}
	}

	private static <T> T edt(Callable<T> action) throws Exception {
		FutureTask<T> task = new FutureTask<>(action);
		SwingUtilities.invokeAndWait(task);
		return task.get();
	}
}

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
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import javax.swing.AbstractButton;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.report.ReportView;
import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.util.Environment;
import java.util.concurrent.FutureTask;

import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.LocalFileImporter;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.reports.model.ReportModel;
import com.microproject.reports.render.ReportPreview;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.undo.DataFactoryUndoController;

/** Physical coverage of the standalone Custom Report Builder, not the Report ribbon's built-in ReportView. */
class CustomReportPresetGuiAcceptanceTest {
	private static final String PRESET = "Overdue status";
	private static final long HOUR = 3_600_000L;

	@TempDir Path projects;
	private CustomReportDialogBox dialog;
	private MainRibbonFrame ribbonWindow;
	private GraphicManager ribbonManager;
	private Boolean previousRibbon;

	@AfterEach
	void closeDialog() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (Window window : Window.getWindows()) {
				if (window.getOwner() == dialog && window.isShowing())
					window.dispose();
			}
			if (ribbonManager != null) ribbonManager.cleanUp();
			if (ribbonWindow != null) ribbonWindow.dispose();
			if (dialog != null) dialog.dispose();
		});
		if (previousRibbon != null) Environment.setRibbonUI(previousRibbon);
	}

	@Test
	@GuiJourney(GuiJourney.InputMechanism.RIBBON_CLICK)
	void reportAndCustomReportHaveDifferentRoutesAndEarnedValueRendersTheFiveSelectedTasks() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Project project = fixture();
		task(project, "Fifth EVM task", 8L, 0D);
		project.markSaved();
		SwingUtilities.invokeAndWait(() -> {
			previousRibbon = Environment.isRibbonUI();
			Environment.setRibbonUI(true);
			ribbonWindow = new MainRibbonFrame("Custom report route", null);
			ribbonManager = new GraphicManager(ribbonWindow);
			ribbonWindow.setGraphicManager(ribbonManager);
			ribbonManager.initView();
			ribbonManager.addProjectFrame(project);
			ribbonWindow.setBounds(40, 40, 1250, 750);
			ribbonWindow.setVisible(true);
		});
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		GuiAcceptanceSupport.activateAndAwaitRenderedWindow(ribbonWindow, ribbonWindow.getRootPane(), robot, true, "Report ribbon");
		AbstractButton tab = GuiAcceptanceSupport.findShowingButtonByText(ribbonWindow,
			ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ReportRibbonTask.title"));
		CriticalChainStatusDialogGuiAcceptanceTest.click(robot, tab);
		GuiAcceptanceSupport.await(() -> tab.isSelected(), "Report ribbon tab did not activate");
		CriticalChainStatusDialogGuiAcceptanceTest.click(robot, RibbonGuiSupport.findVisibleOrExpand(robot, ribbonWindow, "RibbonReport"));
		GuiAcceptanceSupport.await(() -> ribbonManager.getCurrentFrame().getActiveTopView() instanceof ReportView,
			"Report must open the built-in report dashboard");
		CriticalChainStatusDialogGuiAcceptanceTest.click(robot, RibbonGuiSupport.findVisibleOrExpand(robot, ribbonWindow, "RibbonCustomReport"));
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(ribbonWindow.getOwnedWindows())
			.anyMatch(window -> window instanceof CustomReportDialogBox && window.isShowing()),
			"Custom Report must open the separate project-owned preset and template dialog");
		dialog = onEdt(() -> java.util.Arrays.stream(ribbonWindow.getOwnedWindows()).filter(CustomReportDialogBox.class::isInstance)
			.map(CustomReportDialogBox.class::cast).filter(Window::isShowing).findFirst().orElseThrow());
		GuiAcceptanceSupport.activateAndAwaitRenderedWindow(dialog, dialog.getRootPane(), robot, true, "Custom Report");
		clickEarnedValue(robot);
		assertEquals(List.of("Alpha due", "Beta due", "Done", "Fifth EVM task", "Future"), onEdt(this::earnedValueTaskNames));
		assertTrue(onEdt(() -> displayedPreview(dialog)), "the Task Information preset must be painted as a page, not only reflected in the selection");
		assertTrue(project.getCustomReportPresets().isEmpty(), "applying a starter never saves a definition implicitly");
		assertFalse(project.needsSaving(), "preview must not dirty the project");

		typeNameCondition("none of these tasks");
		clickEarnedValue(robot);
		assertEquals(List.of(), onEdt(this::earnedValueTaskNames), "the starter may not bypass the active filter");
		SwingUtilities.invokeAndWait(ribbonManager::cleanUp);
		ribbonManager = null;
		assertFalse(onEdt(dialog::isDisplayable), "closing the document must dispose its report window");
		SwingUtilities.invokeAndWait(ribbonWindow::dispose);
		ribbonWindow = null;

		var undo = new DataFactoryUndoController();
		Project empty = Project.createProject(ResourcePool.createRourcePool("empty report", undo), undo);
		empty.initialize(false, false);
		open(empty);
		clickEarnedValue(robot);
		assertEquals(List.of(), onEdt(this::earnedValueTaskNames), "an empty document must not acquire synthetic task rows");
	}

	private void clickEarnedValue(Robot robot) throws Exception {
		var button = GuiAcceptanceSupport.findShowingButtonByText(dialog,
			com.microproject.i18n.Messages.getString("Spreadsheet.Task.earnedValueCostIndicators"));
		CriticalChainStatusDialogGuiAcceptanceTest.click(robot, button);
		robot.waitForIdle();
	}

	private List<String> earnedValueTaskNames() throws Exception {
		var model = report();
		assertEquals(CustomReportDialogBox.earnedValueCostFields().stream().map(com.microproject.field.Field::getId).collect(java.util.stream.Collectors.toSet()),
			model.columns().stream().map(com.microproject.field.Field::getId).collect(java.util.stream.Collectors.toSet()));
		int column = java.util.stream.IntStream.range(0, model.columns().size())
			.filter(i -> model.columns().get(i).getId().equals("Field.name")).findFirst().orElseThrow();
		return model.rows().stream().map(row -> String.valueOf(row.get(column))).sorted().toList();
	}

	@Test
	void robotLoadsLegacyEnglishAndJapanesePodsByMeaningWithoutRewriting() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Robot robot = new GuiRobot();
		for (List<String> labels : List.of(List.of("Late", "Status"), List.of("遅延", "状態"))) {
			Path file = projects.resolve(labels.get(0) + ".pod");
			Project project = fixture();
			String stored = legacyPreset(labels.get(0), labels.get(1));
			project.getCustomReportPresets().put(PRESET, stored);
			writeLegacyPod(project, file);
			byte[] original = Files.readAllBytes(file);
			Project imported = readLegacyPod(file);
			assertEquals(stored, imported.getCustomReportPresets().get(PRESET));
			assertEquals(project.getStatusDate(), imported.getStatusDate(), "fixture status date is portable");
			open(imported);
			assertTrue(onEdt(this::report).rows().size() > 2, "the initial preview is unfiltered");
			click(robot, dialog, "report.load");
			assertOverdueGroups();
			assertEquals(Map.of(PRESET, stored), imported.getCustomReportPresets(), "Load is not a migration/write");
			assertArrayEquals(original, Files.readAllBytes(file), "importing the POD and loading its preset leave its bytes intact");
			SwingUtilities.invokeAndWait(dialog::dispose);
		}
	}

	@Test
	void robotSavesStablePresetAcrossMpoReopenAndUnknownFilterKeepsPriorPreview() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Robot robot = new GuiRobot();
		Project project = fixture();
		project.getCustomReportPresets().put(PRESET, legacyPreset("Late", "Status"));
		String badPreset = CustomReportDialogBox.encodePreset(Map.of("template", "chart", "columns", "",
			"filterId", "future-filter", "groupId", "none", "filter", "All tasks", "group", "None", "summary", "true"));
		project.getCustomReportPresets().put("Unsupported", badPreset);
		project.markSaved();
		open(project);
		selectPreset(robot, PRESET);
		click(robot, dialog, "report.load");
		assertOverdueGroups();
		ReportModel previous = onEdt(this::report);
		selectPreset(robot, "Unsupported");
		click(robot, dialog, "report.load");
		GuiAcceptanceSupport.await(() -> isShowingDialog("report.presetUnavailableTitle"),
			"unrecognized IDs must produce a warning");
		JDialog alert = onEdt(() -> findDialog("report.presetUnavailableTitle"));
		assertTrue(onEdt(() -> containsLabel(alert, UsabilityStrings.text("report.presetUnavailable"))));
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !alert.isShowing(), "the preset warning did not close");
		assertSame(previous, onEdt(this::report), "no partial commit or preview regeneration on an invalid filter");
		assertOverdueGroups();
		assertEquals(badPreset, project.getCustomReportPresets().get("Unsupported"));
		assertFalse(onEdt(project::needsSaving), "loading a preset must not mark the project edited");

		click(robot, dialog, "report.saveAs");
		GuiAcceptanceSupport.await(() -> isShowingDialog("report.savePreset"), "the preset name dialog did not open");
		robot.keyPress(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_A);
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> getSavedPreset(project) != null, "Save as did not store the named preset");
		assertTrue(onEdt(project::needsSaving), "saving only a report preset must make the MPO eligible for save-on-close");
		String encoded = getSavedPreset(project);
		Map<String, String> values = CustomReportDialogBox.decodePreset(encoded);
		assertEquals("late", values.get("filterId"));
		assertEquals("status", values.get("groupId"));
		assertEquals(legacyPreset("Late", "Status"), project.getCustomReportPresets().get(PRESET),
			"an explicit save under a new name must not edit the loaded legacy preset");
		SwingUtilities.invokeAndWait(dialog::dispose);

		Path archive = projects.resolve("report-presets.mpo");
		MpoFileImporter writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(archive.toString());
		writer.exportFile();
		byte[] original = Files.readAllBytes(archive);
		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(archive.toString());
		reader.importFile();
		Project reopened = reader.getProject();
		assertNotSame(project, reopened, "reopening must use the archived project, not the existing instance");
		Map<String, String> persisted = Map.of(PRESET, legacyPreset("Late", "Status"), "Unsupported", badPreset, "a", encoded);
		assertEquals(persisted, reopened.getCustomReportPresets());

		open(reopened);
		selectPreset(robot, "a");
		click(robot, dialog, "report.load");
		assertOverdueGroups();
		assertEquals(persisted, reopened.getCustomReportPresets(), "loading a preset must not rewrite it");
		assertArrayEquals(original, Files.readAllBytes(archive), "reopening and loading a preset must not rewrite the MPO");
		SwingUtilities.invokeAndWait(reopened::markSaved);
		click(robot, dialog, "report.delete");
		assertTrue(onEdt(reopened::needsSaving), "deleting a preset must make the MPO eligible for save-on-close");
		assertFalse(onEdt(() -> reopened.getCustomReportPresets().containsKey("a")));
		SwingUtilities.invokeAndWait(dialog::dispose);

		writer.setProject(reopened);
		writer.exportFile();
		MpoFileImporter afterDelete = new MpoFileImporter();
		afterDelete.setProjectFactory(ProjectFactory.getInstance());
		afterDelete.setFileName(archive.toString());
		afterDelete.importFile();
		assertEquals(Map.of(PRESET, legacyPreset("Late", "Status"), "Unsupported", badPreset),
			afterDelete.getProject().getCustomReportPresets(), "a removed preset stays gone after MPO reopen");
	}

	/** #2451: a preset keeps its "Name contains" condition and applies it whatever the dialog showed. */
	@Test
	void robotSavedNameConditionSelectsTheSameRowsAfterAnotherConditionWasTyped() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Robot robot = new GuiRobot();
		Project project = fixture();
		project.getCustomReportPresets().put(PRESET, legacyPreset("Late", "Status"));
		open(project);
		selectPreset(robot, PRESET);
		click(robot, dialog, "report.load");
		assertOverdueGroups();
		typeNameCondition("Alpha");
		click(robot, dialog, "report.generate");
		GuiAcceptanceSupport.await(() -> rowNamesNow().size() == 1, "the typed condition did not filter the preview");
		List<String> savedRows = onEdt(this::rowNames);
		assertEquals(List.of("Alpha due"), savedRows);

		click(robot, dialog, "report.saveAs");
		GuiAcceptanceSupport.await(() -> isShowingDialog("report.savePreset"), "the preset name dialog did not open");
		robot.keyPress(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_A);
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> getSavedPreset(project) != null, "Save as did not store the named preset");
		assertEquals("Alpha", CustomReportDialogBox.decodePreset(getSavedPreset(project)).get(CustomReportDialogBox.NAME_CONTAINS));

		for (String typed : new String[] { "Beta", "", "Done" }) {
			typeNameCondition(typed);
			selectPreset(robot, "a");
			click(robot, dialog, "report.load");
			GuiAcceptanceSupport.await(() -> "Alpha".equals(nameConditionText()), "loading did not restore the condition");
			assertEquals(savedRows, onEdt(this::rowNames), "rows after typing \"" + typed + "\" and loading");
		}

		// A preset saved before the condition was stored has none: loading it clears the typed text.
		typeNameCondition("Beta");
		selectPreset(robot, PRESET);
		click(robot, dialog, "report.load");
		GuiAcceptanceSupport.await(() -> nameConditionText().isEmpty(), "loading a legacy preset kept the typed condition");
		assertOverdueGroups();
	}

	private void typeNameCondition(String text) throws Exception {
		SwingUtilities.invokeAndWait(() -> nameConditionField().setText(text));
		SwingUtilities.invokeAndWait(() -> { });
	}

	private String nameConditionText() {
		try {
			return onEdt(() -> nameConditionField().getText());
		} catch (Exception error) {
			throw new AssertionError(error);
		}
	}

	private javax.swing.JTextField nameConditionField() {
		try {
			var field = CustomReportDialogBox.class.getDeclaredField("contains");
			field.setAccessible(true);
			return (javax.swing.JTextField) field.get(dialog);
		} catch (ReflectiveOperationException error) {
			throw new AssertionError(error);
		}
	}

	private List<String> rowNamesNow() {
		try {
			return onEdt(this::rowNames);
		} catch (Exception error) {
			throw new AssertionError(error);
		}
	}

	private List<String> rowNames() throws ReflectiveOperationException {
		return report().rows().stream().map(row -> String.valueOf(row.getLast())).toList();
	}

	private static String getSavedPreset(Project project) {
		try {
			return onEdt(() -> project.getCustomReportPresets().get("a"));
		} catch (Exception error) {
			throw new AssertionError(error);
		}
	}

	private static String legacyPreset(String filter, String group) {
		return CustomReportDialogBox.encodePreset(Map.of("template", "table", "columns", "Field.name",
			"sort", "Field.name", "summary", "false", "filter", filter, "group", group));
	}

	private static Project fixture() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("Preset fixture", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setName("Report fixture");
		long start = Instant.parse("2030-03-11T08:00:00Z").toEpochMilli();
		project.setStartDate(start);
		project.setStatusDate(Instant.parse("2030-03-13T08:00:00Z").toEpochMilli());
		task(project, "Alpha due", 8L, 0D);
		task(project, "Beta due", 8L, 0.5D);
		task(project, "Done", 8L, 1D);
		task(project, "Future", 40L, 0D);
		return project;
	}

	private static void task(Project project, String name, long hours, double completion) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.setDuration(hours * HOUR);
		if (completion > 0D)
			task.setPercentComplete(completion);
	}

	private static void writeLegacyPod(Project project, Path file) throws Exception {
		// Frozen POD writer, used only to generate a fixture of the historical serialized layout.
		LocalFileImporter writer = new LocalFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
	}

	private static Project readLegacyPod(Path file) throws Exception {
		LocalFileImporter reader = new LocalFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(file.toString());
		reader.importFile();
		return reader.getProject();
	}

	private void open(Project project) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			dialog = new CustomReportDialogBox(null, project);
			dialog.setAlwaysOnTop(true);
			dialog.setLocation(48, 48);
			dialog.setVisible(true);
			dialog.toFront();
		});
		GuiAcceptanceSupport.await(() -> dialog.isShowing() && dialog.isActive(), "Custom Report Builder did not activate");
		GuiAcceptanceSupport.awaitLaidOut(dialog, "Custom Report Builder did not complete layout");
	}

	private void selectPreset(Robot robot, String name) throws Exception {
		JComboBox<?> combo = onEdt(() -> choiceContaining(dialog, name));
		assertNotNull(combo, "The saved preset is not selectable: " + name);
		int index = onEdt(() -> {
			for (int i = 0; i < combo.getItemCount(); i++)
				if (name.equals(combo.getItemAt(i))) return i;
			throw new AssertionError(name);
		});
		GuiAcceptanceSupport.selectComboBoxItem(robot, combo, index);
	}

	private void assertOverdueGroups() throws Exception {
		ReportModel actual = onEdt(this::report);
		assertEquals(List.of("Alpha due", "Beta due"), actual.rows().stream().map(row -> row.getLast()).toList(),
			"only the two overdue incomplete tasks should reach the real report");
		assertEquals(0, actual.groupColumn());
		boolean japanese = Locale.JAPANESE.getLanguage().equals(Locale.getDefault().getLanguage());
		assertEquals(japanese ? "グループ" : "Group", actual.displayLabel(0));
		assertEquals(japanese ? List.of("未開始", "進行中") : List.of("Not started", "In progress"), actual.groupKeys());
		assertTrue(onEdt(() -> displayedPreview(dialog)), "the grouped model must be rendered in the showing report preview");
		assertSelectedChoice(japanese ? "遅延" : "Late");
		assertSelectedChoice(japanese ? "状態" : "Status");
	}

	private void assertSelectedChoice(String expected) throws Exception {
		JComboBox<?> choice = onEdt(() -> choiceContaining(dialog, expected));
		assertNotNull(choice, "the active language must display " + expected);
		assertEquals(expected, onEdt(() -> String.valueOf(choice.getSelectedItem())));
	}

	private ReportModel report() throws ReflectiveOperationException {
		var field = CustomReportDialogBox.class.getDeclaredField("reportModel");
		field.setAccessible(true);
		return (ReportModel) field.get(dialog);
	}

	private static boolean displayedPreview(Container root) {
		for (Component child : root.getComponents()) {
			if (child instanceof ReportPreview && child.isShowing()
					|| child instanceof Container nested && displayedPreview(nested))
				return true;
		}
		return false;
	}

	private static JComboBox<?> choiceContaining(Container root, String label) {
		for (Component child : root.getComponents()) {
			if (child instanceof JComboBox<?> combo) {
				for (int i = 0; i < combo.getItemCount(); i++)
					if (label.equals(String.valueOf(combo.getItemAt(i)))) return combo;
			} else if (child instanceof Container nested) {
				JComboBox<?> found = choiceContaining(nested, label);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static boolean containsLabel(Container root, String label) {
		for (Component child : root.getComponents()) {
			if (child instanceof JLabel text && label.equals(text.getText())
					|| child instanceof Container nested && containsLabel(nested, label))
				return true;
		}
		return false;
	}

	private static void click(Robot robot, Container root, String bundleKey) throws Exception {
		var button = GuiAcceptanceSupport.findShowingButtonByText(root, UsabilityStrings.text(bundleKey));
		CriticalChainStatusDialogGuiAcceptanceTest.click(robot, button);
	}

	private boolean isShowingDialog(String bundleKey) {
		try {
			return onEdt(() -> findDialog(bundleKey)) != null;
		} catch (Exception error) {
			throw new AssertionError(error);
		}
	}

	private JDialog findDialog(String bundleKey) {
		for (Window window : Window.getWindows())
			if (window instanceof JDialog candidate && candidate.isShowing() && candidate.getOwner() == dialog
					&& UsabilityStrings.text(bundleKey).equals(candidate.getTitle()))
				return candidate;
		return null;
	}

	private static <T> T onEdt(java.util.concurrent.Callable<T> work) throws Exception {
		FutureTask<T> task = new FutureTask<>(work);
		SwingUtilities.invokeAndWait(task);
		return task.get();
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.ResourceBundle;

import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.configuration.Configuration;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.options.EditOption;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.schedule.ccpm.CriticalChainReplay;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.CriticalChainTrend;
import com.microproject.schedule.ccpm.PlanGenerations;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.ribbon.RibbonController;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/**
 * The whole CCPM flow through the real window: an empty document, a rough plan, the reference case of
 * five serial tasks entered in three orders, correction, Undo, re-planning, saving, reopening and an old file.
 */
class CcpmFullFlowGuiAcceptanceTest {
	private static final long DAY = 8L * 3_600_000L;
	private static final List<Double> REFERENCE = List.of(0D, 20D, 40D, 60D, 20D);
	/** Actual finish of the five reference tasks, April 2026. */
	private static final int[] ACTUAL = { 3, 9, 14, 20, 21 };

	private MainRibbonFrame window;
	private GraphicManager manager;
	private Robot robot;
	private boolean previousNewLook;
	private RibbonDisplayMode previousRibbonDisplayMode;

	@AfterEach
	void closeWindow() throws Exception {
		close();
		Environment.setNewLook(previousNewLook);
		if (previousRibbonDisplayMode != null) RibbonDisplayPreferences.save(previousRibbonDisplayMode);
	}

	@Test
	@Timeout(300)
	@GuiJourney(GuiJourney.InputMechanism.CELL_EDIT)
	void emptyDocumentRoughPlanAndLaterDetailsKeepTheBaseline() throws Exception {
		prepare();
		Project project = newProject("ccpm-empty", LocalDate.of(2026, 4, 2));
		show(project);
		openManagement();
		AbstractButton hintClose = onEdt(() -> button(window, "ccpm.management.hint.close"));
		click(robot, screenBounds(hintClose));
		GuiAcceptanceSupport.await(() -> onEdt(() -> !hintClose.isShowing()), "the hint stayed open");

		SpreadSheet sheet = sheet();
		type(sheet, 0, "Field.name", "Write the proposal");
		GuiAcceptanceSupport.await(() -> onEdt(() -> project.getTaskList().size() == 1), "the name alone made no task");
		var first = (NormalTask) project.getTaskList().getFirst();
		type(sheet, 0, "Field.actualFinish", date(6));
		GuiAcceptanceSupport.await(() -> onEdt(() -> day(first.getActualFinish()) == 6), "the task was not completed");
		type(sheet, 0, "Field.actualFinish", date(3));
		GuiAcceptanceSupport.await(() -> onEdt(() -> day(first.getActualFinish()) == 3), "the completion was not corrected");
		assertTrue(onEdt(() -> new CriticalChainService().reconstructHistory(project).points().isEmpty()));
		String summary = onEdt(() -> summary());
		assertTrue(summary.contains(management("noPlan")), summary);
		assertTrue(summary.contains(java.text.MessageFormat.format(management("reconstructed"), "—")), summary);
		capture("b4058-unplanned-completion.png");

		type(sheet, 1, "Field.name", "Build the prototype");
		GuiAcceptanceSupport.await(() -> onEdt(() -> project.getTaskList().size() == 2), "second task missing");
		var rough = (NormalTask) project.getTaskList().get(1);
		type(sheet, 1, "Field.duration", "3");
		GuiAcceptanceSupport.await(() -> onEdt(() -> millis(rough) == 3 * DAY), "the rough duration was not taken");
		type(sheet, 2, "Field.name", "Hand over");
		GuiAcceptanceSupport.await(() -> onEdt(() -> project.getTaskList().size() == 3), "third task missing");
		var other = (NormalTask) project.getTaskList().get(2);
		type(sheet, 2, "Field.duration", "2");
		GuiAcceptanceSupport.await(() -> onEdt(() -> millis(other) == 2 * DAY), "the duration was not taken");

		type(sheet, 3, "Field.name", "Release");
		GuiAcceptanceSupport.await(() -> onEdt(() -> project.getTaskList().size() == 4), "fourth task missing");
		var last = (NormalTask) project.getTaskList().get(3);

		long revision = onEdt(() -> project.getMutationState().revision());
		click(robot, screenBounds(onEdt(() -> button(window, "ccpm.estimate"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> summary().contains(management("unassessed"))), "no trial summary");
		assertEquals(revision, onEdt(() -> project.getMutationState().revision()).longValue());
		assertTrue(onEdt(() -> new CriticalChainService().findBaseline(project) == null));
		apply();
		var service = new CriticalChainService();
		var baseline = onEdt(() -> service.findBaseline(project));
		assertTrue(baseline.projectBufferMillis() > 0L);
		assertTrue(onEdt(() -> project.getTaskList().stream().allMatch(t -> t.getStart() > 0L && t.getEnd() > t.getStart())));
		var columns = onEdt(() -> columns(sheet));

		type(sheet, 2, "Field.actualFinish", date(9));
		GuiAcceptanceSupport.await(() -> onEdt(() -> day(other.getActualFinish()) == 9), "actual was not entered");
		var points = onEdt(() -> service.reconstructHistory(project).points());
		assertFalse(points.isEmpty(), "completions after the plan must be reconstructed");
		assertTrue(points.stream().allMatch(CriticalChainReplay.Point::measurable), points.toString());

		// Later details, in the ordinary task table: predecessor, resource, then remaining duration.
		selectTab("ViewRibbonTask.title");
		command("RibbonTaskSheet");
		GuiAcceptanceSupport.await(() -> onEdt(() -> column(manager.getCurrentFrame().getTopSpreadSheet(), "Field.predecessors") >= 0), "task table missing");
		SpreadSheet tasks = sheet();
		type(tasks, 1, "Field.resourceNames", "Designer");
		GuiAcceptanceSupport.await(() -> onEdt(() -> rough.getAssignments().stream()
			.anyMatch(a -> "Designer".equals(((com.microproject.model.assignment.Assignment) a).getResource().getName()))),
			"assignment was not made");
		type(tasks, 1, "Field.predecessors", "1");
		GuiAcceptanceSupport.await(() -> onEdt(() -> !rough.getPredecessorList().isEmpty()), "predecessor was not made");
		type(tasks, 3, "Field.predecessors", "2");
		GuiAcceptanceSupport.await(() -> onEdt(() -> !last.getPredecessorList().isEmpty()), "predecessor was not made");
		onEdt(() -> { tasks.applyColumnLayoutPreset(tracking(), "Tracking"); return true; });
		GuiAcceptanceSupport.await(() -> onEdt(() -> column(tasks, "Field.remainingDuration") >= 0), "tracking table missing");
		type(tasks, 1, "Field.remainingDuration", "2");
		GuiAcceptanceSupport.await(() -> onEdt(() -> com.microproject.datatype.Duration
			.millis(rough.getRemainingDuration()) == 2 * DAY), "remaining duration was not taken");
		assertTrue(onEdt(() -> rough.getStart() > first.getEnd() && last.getStart() >= rough.getEnd()),
			"the current dates follow the later input");

		openManagement();
		assertEquals(columns, onEdt(() -> columns(manager.getCurrentFrame().getTopSpreadSheet())), "the CCPM columns are kept");
		assertEquals(baseline, onEdt(() -> service.findBaseline(project)), "the frozen baseline is kept");
		assertTrue(onEdt(() -> summary().contains(java.time.format.DateTimeFormatter
			.ofLocalizedDate(java.time.format.FormatStyle.SHORT).withZone(ZoneOffset.UTC)
			.format(java.time.Instant.ofEpochMilli(project.getEnd())))), "the current analysis is updated");
		capture("b4058-later-details.png");

		click(robot, screenBounds(onEdt(() -> button(window, "ccpm.daily.open"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> dialogComponent("ccpm.daily.tabs") != null), "daily work missing");
		var tabs = (JTabbedPane) onEdt(() -> dialogComponent("ccpm.daily.tabs"));
		click(robot, onEdt(() -> tabBounds(tabs, 1)));
		GuiAcceptanceSupport.await(() -> onEdt(() -> dialogComponent("ccpm.daily.adjust") != null), "adjust tab missing");
		assertTrue(onEdt(() -> ((JTable) dialogComponent("ccpm.daily.adjust")).getRowCount()) > 0,
			"a task waiting for its predecessor needs coordination");
		capture("b4058-needs-adjustment.png");
		press(KeyEvent.VK_ESCAPE);
	}

	@Test
	@Timeout(600)
	void referenceCaseAgreesInEveryOrderAndSurvivesCorrectionReplanningAndReload(@TempDir Path folder) throws Exception {
		prepare();
		List<List<Double>> results = new ArrayList<>();
		for (String order : new String[] { "bulk", "reverse", "sequential" }) {
			Project project = referenceProject();
			show(project);
			openManagement();
			apply();
			assertEquals(5 * DAY, onEdt(() -> new CriticalChainService().findBaseline(project).projectBufferMillis()).longValue());
			assertTrue(rates(project).isEmpty(), "nothing is reconstructed before the first actual");
			SpreadSheet sheet = sheet();
			if (order.equals("bulk")) {
				var text = new StringBuilder();
				for (int actual : ACTUAL) text.append(date(actual)).append('\n');
				type(sheet, 0, "Field.actualFinish", text.toString());
			} else {
				for (int index = 0; index < 5; index++) {
					int row = order.equals("reverse") ? 4 - index : index;
					enter(project, sheet, row, ACTUAL[row]);
				}
			}
			GuiAcceptanceSupport.await(() -> onEdt(() -> project.getTaskList().stream()
				.allMatch(t -> ((NormalTask) t).getActualFinish() != 0L)), order + ": not every actual was entered");
			assertEquals(REFERENCE, rates(project), order);
			assertTrue(observations(project).isEmpty(), "reconstruction records no observation");
			results.add(rates(project));
			if (order.equals("sequential")) correctReplanAndReload(project, sheet, folder);
			close();
		}
		assertEquals(1, results.stream().distinct().count());
	}

	private void correctReplanAndReload(Project project, SpreadSheet sheet, Path folder) throws Exception {
		var service = new CriticalChainService();
		capture("b4058-reference.png");
		record(project);
		assertEquals(1, observations(project).size());

		enter(project, sheet, 3, 17);
		assertEquals(List.of(0D, 20D, 40D, 40D, 20D), rates(project), "correction");
		undo(sheet);
		GuiAcceptanceSupport.await(() -> onEdt(() -> day(((NormalTask) project.getTaskList().get(3)).getActualFinish()) == 20),
			"Undo did not restore the first value");
		assertEquals(REFERENCE, rates(project), "Undo");
		sheet = reopenStep(project, 3);
		// The step without an actual finish is forecast from the last completion, so no point remains for it.
		assertEquals(4, rates(project).size(), "cleared");
		assertEquals(REFERENCE.subList(0, 3), rates(project).subList(0, 3));
		enter(project, sheet, 3, 20);
		assertEquals(REFERENCE, rates(project), "entered again");
		assertEquals(1, observations(project).size());

		var first = onEdt(() -> PlanGenerations.read(project).active().id());
		// Re-planning while the last step is still open.
		sheet = reopenStep(project, 4);
		var beforeReplanning = rates(project);
		apply();
		var second = onEdt(() -> PlanGenerations.read(project).active().id());
		assertNotEquals(first, second, "re-planning starts a new generation");
		assertTrue(onEdt(() -> service.findBaseline(project).projectBufferMillis()) > 0L);
		var current = rates(project);
		assertEquals(List.of(0D, 0D, 0D, 0D), current, "the finished work is on plan in the new generation");
		assertEquals(beforeReplanning, rates(project, first), "the earlier generation keeps its values");
		// The recorded history stays; each observation keeps the baseline it was taken against.
		assertEquals(1, observations(project).size());
		assertEquals(0L, currentObservations(project));
		assertEquals(1, archivedObservations(project, first));
		record(project);
		assertEquals(2, observations(project).size());
		assertEquals(1L, currentObservations(project));
		assertEquals(1, archivedObservations(project, first));

		Path file = folder.resolve("reference.mpo");
		Project reopened = onEdt(() -> {
			try {
				var writer = new MpoFileImporter();
				writer.setProject(project);
				writer.setFileName(file.toString());
				writer.exportFile();
				var reader = new MpoFileImporter();
				reader.setProjectFactory(ProjectFactory.getInstance());
				reader.setFileName(file.toString());
				reader.importFile();
				return reader.getProject();
			} catch (Exception failure) {
				throw new IllegalStateException(failure);
			}
		});
		close();
		show(reopened);
		assertNotEquals(project, reopened);
		assertEquals(second, onEdt(() -> PlanGenerations.read(reopened).active().id()));
		assertEquals(current, rates(reopened));
		assertEquals(beforeReplanning, rates(reopened, first));
		assertEquals(2, observations(reopened).size());
		assertEquals(1L, currentObservations(reopened));
		assertEquals(1, archivedObservations(reopened, first));
	}

	@Test
	@Timeout(200)
	void anOldFileOpensAndSaysWhyItsPastCannotBeReconstructed() throws Exception {
		prepare();
		Path file = Path.of(System.getProperty("microproject.project.dir"),
			"modules/microproject_exchange/src/test/resources/old-ccpm-samples/sample-en.mpo");
		Project project = onEdt(() -> {
			try {
				var reader = new MpoFileImporter();
				reader.setProjectFactory(ProjectFactory.getInstance());
				reader.setFileName(file.toString());
				reader.importFile();
				return reader.getProject();
			} catch (Exception failure) {
				throw new IllegalStateException(failure);
			}
		});
		show(project);
		long revision = onEdt(() -> project.getMutationState().revision());
		boolean dirty = onEdt(project::needsSaving);
		openManagement();
		capture("b4058-old-file.png");
		click(robot, screenBounds(onEdt(() -> button(window, "ccpm.history"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> dialogComponent("ccpm.trend.tabs") != null), "views missing");
		var tabs = (JTabbedPane) onEdt(() -> dialogComponent("ccpm.trend.tabs"));
		captureDialog("b4058-old-file-recorded.png");
		click(robot, onEdt(() -> tabBounds(tabs, 2)));
		GuiAcceptanceSupport.await(() -> onEdt(() -> dialogComponent("ccpm.trend.date") != null), "date view missing");
		var note = onEdt(() -> (JLabel) dialogComponent("ccpm.trend.incomplete"));
		assertTrue(note != null, "the old plan must be explained");
		assertEquals(ResourceBundle.getBundle("com.microproject.ui.view.views.CcpmTrend").getString("note.noPlanKept"),
			onEdt(note::getText));
		captureDialog("b4058-old-file-date.png");
		press(KeyEvent.VK_ESCAPE);
		assertEquals(revision, onEdt(() -> project.getMutationState().revision()).longValue());
		assertEquals(dirty, onEdt(project::needsSaving).booleanValue());
	}

	// ---- steps

	private void prepare() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		robot = new GuiRobot();
		robot.setAutoDelay(45);
	}

	private void openManagement() throws Exception {
		selectTab("ProjectRibbonTask.title");
		command("RibbonCCPMManagement");
		GuiAcceptanceSupport.await(() -> onEdt(() -> button(window, "ccpm.plan") != null), "CCPM toolbar missing");
	}

	private void apply() throws Exception {
		click(robot, screenBounds(onEdt(() -> button(window, "ccpm.plan"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> button(window, "ccpm.leveling.apply") != null
			&& button(window, "ccpm.leveling.apply").isEnabled()), "comparison did not open");
		click(robot, screenBounds(onEdt(() -> button(window, "ccpm.leveling.apply"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> named(window, "ccpm.leveling.result") != null
			&& named(window, "ccpm.leveling.rows") == null), "apply did not finish");
		press(KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> onEdt(() -> named(window, "ccpm.leveling") == null
			|| button(window, "ccpm.leveling.close") != null), "comparison state unknown");
		if (onEdt(() -> named(window, "ccpm.leveling") != null))
			click(robot, screenBounds(onEdt(() -> button(window, "ccpm.leveling.close"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> named(window, "ccpm.leveling") == null), "comparison stayed open");
	}

	private void record(Project project) throws Exception {
		click(robot, screenBounds(onEdt(() -> button(window, "ccpm.history"))));
		String text = UsabilityStrings.text("ccpm.recordObservation");
		GuiAcceptanceSupport.await(() -> onEdt(() -> dialogByText(text) != null && dialogByText(text).isEnabled()),
			"observation could not be recorded");
		int before = observations(project).size();
		click(robot, screenBounds(onEdt(() -> dialogByText(text))));
		GuiAcceptanceSupport.await(() -> observations(project).size() == before + 1, "observation was not recorded");
		captureDialog("b4058-buffer-status.png");
		press(KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> onEdt(() -> dialogByText(text) == null), "buffer status stayed open");
	}

	private void enter(Project project, SpreadSheet sheet, int row, int day) throws Exception {
		type(sheet, row, "Field.actualFinish", date(day));
		var task = (NormalTask) project.getTaskList().get(row);
		GuiAcceptanceSupport.await(() -> onEdt(() -> day(task.getActualFinish()) == day),
			"actual finish of row " + row + " was not entered");
	}

	/** Selects the cell with the mouse and pastes, one line per row. */
	private void type(SpreadSheet sheet, int row, String field, String text) throws Exception {
		select(sheet, row, field);
		// New rows, predecessor lists and remaining duration go through the editor; other cells are pasted over.
		boolean editor = field.equals("Field.name") || field.equals("Field.predecessors")
			|| field.equals("Field.remainingDuration");
		if (editor) {
			press(KeyEvent.VK_F2);
			robot.keyPress(KeyEvent.VK_CONTROL);
			press(KeyEvent.VK_A);
			robot.keyRelease(KeyEvent.VK_CONTROL);
		}
		var clipboard = java.awt.Toolkit.getDefaultToolkit().getSystemClipboard();
		var previous = clipboard.getContents(null);
		try {
			setClipboard(clipboard, new StringSelection(text));
			robot.keyPress(KeyEvent.VK_CONTROL);
			press(KeyEvent.VK_V);
			robot.keyRelease(KeyEvent.VK_CONTROL);
			robot.waitForIdle();
			if (editor) press(KeyEvent.VK_ENTER);
			robot.waitForIdle();
		} finally {
			if (previous != null) setClipboard(clipboard, previous);
		}
	}

	/** Another program may hold the system clipboard for a moment. */
	private void setClipboard(java.awt.datatransfer.Clipboard clipboard, java.awt.datatransfer.Transferable contents) {
		for (int attempt = 0; ; attempt++) {
			try {
				clipboard.setContents(contents, null);
				return;
			} catch (IllegalStateException busy) {
				if (attempt == 20) throw busy;
				robot.delay(100);
			}
		}
	}

	private void select(SpreadSheet sheet, int row, String field) throws Exception {
		// Two clicks on one cell in quick succession would open Task Information.
		robot.delay(600);
		click(robot, onEdt(() -> {
			var bounds = sheet.getCellRect(row, column(sheet, field), true);
			sheet.scrollRectToVisible(bounds);
			var origin = sheet.getLocationOnScreen();
			bounds.translate(origin.x, origin.y);
			return bounds;
		}));
		GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.getSelectedRow() == row), "cell was not selected");
		GuiAcceptanceSupport.await(() -> onEdt(sheet::isFocusOwner), "a clicked cell must give the sheet the keyboard");
	}

	/**
	 * Takes the completion back: a blank actual finish is refused, so the percentage is set to 0 in the
	 * tracking table of the task sheet. Returns the management table's sheet.
	 */
	private SpreadSheet reopenStep(Project project, int row) throws Exception {
		selectTab("ViewRibbonTask.title");
		command("RibbonTaskSheet");
		GuiAcceptanceSupport.await(() -> onEdt(() -> button(window, "ccpm.today") == null), "task sheet did not open");
		SpreadSheet tasks = sheet();
		onEdt(() -> { tasks.applyColumnLayoutPreset(tracking(), "Tracking"); return true; });
		GuiAcceptanceSupport.await(() -> onEdt(() -> column(tasks, "Field.percentComplete") >= 0), "tracking table missing");
		type(tasks, row, "Field.percentComplete", "0");
		GuiAcceptanceSupport.await(() -> onEdt(() -> ((NormalTask) project.getTaskList().get(row)).getActualFinish() == 0L),
			"the completion was not taken back");
		openManagement();
		return sheet();
	}

	private void undo(SpreadSheet sheet) throws Exception {
		onEdt(() -> { sheet.requestFocusInWindow(); return true; });
		GuiAcceptanceSupport.await(() -> onEdt(sheet::isFocusOwner), "sheet did not take focus");
		robot.keyPress(KeyEvent.VK_CONTROL);
		press(KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.waitForIdle();
	}

	private void press(int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
	}

	// ---- reading

	private SpreadSheet sheet() throws Exception {
		return onEdt(() -> manager.getCurrentFrame().getTopSpreadSheet());
	}

	private static int column(SpreadSheet sheet, String field) {
		var model = (SpreadSheetModel) sheet.getModel();
		return sheet.convertColumnIndexToView(model.getModelColumnForField(Configuration.getFieldFromId(field)));
	}

	private static List<String> columns(SpreadSheet sheet) {
		return sheet.getFieldArray().stream().map(field -> field.getId()).toList();
	}

	private static SpreadSheetFieldArray tracking() {
		return SpreadSheetFieldArray.getConfiguredFromId(
			com.microproject.view.configuration.SpreadSheetCategories.taskSpreadsheetCategory, "Spreadsheet.Task.tracking");
	}

	private static long millis(NormalTask task) {
		return com.microproject.datatype.Duration.millis(task.getDuration());
	}

	private static String date(int day) {
		return EditOption.getInstance().getShortDateFormat()
			.format(new Date(LocalDate.of(2026, 4, day).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()));
	}

	private static int day(long millis) {
		return millis == 0L ? 0 : java.time.Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).getDayOfMonth();
	}

	private static List<Double> rates(Project project) throws Exception {
		return onEdt(() -> new CriticalChainService().reconstructHistory(project).points().stream()
			.map(point -> point.consumptionPercent() == null ? null : Double.valueOf(Math.rint(point.consumptionPercent()))).toList());
	}

	/** The reconstructed values of one generation as the date view shows them. */
	private static List<Double> rates(Project project, java.util.UUID generation) throws Exception {
		return onEdt(() -> CriticalChainTrend.of(project, generation, null, java.time.Instant.now(), DAY,
			java.time.ZoneId.systemDefault()).reconstructed().stream().map(s -> Math.rint(s.ratePercent())).toList());
	}

	private static List<CriticalChainBufferHistory.Point> observations(Project project) {
		try {
			return onEdt(() -> {
				var history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
				return history == null ? List.<CriticalChainBufferHistory.Point>of() : List.copyOf(history.points());
			});
		} catch (Exception failure) {
			throw new AssertionError(failure);
		}
	}

	/** Observations taken against the plan in force. */
	private static long currentObservations(Project project) throws Exception {
		String baseline = onEdt(() -> new CriticalChainService().findBaseline(project).id());
		return observations(project).stream().filter(point -> baseline.equals(point.baselineId())).count();
	}

	private static int archivedObservations(Project project, java.util.UUID generation) throws Exception {
		return onEdt(() -> PlanGenerations.read(project).archived().stream()
			.filter(archive -> archive.plan().id().equals(generation)).findFirst().orElseThrow().observations().size());
	}

	private String summary() {
		var label = (JLabel) named(window, "ccpm.management");
		return label == null ? "" : label.getText();
	}

	private static String management(String key) {
		return ResourceBundle.getBundle("com.microproject.ui.view.views.CcpmManagement").getString(key);
	}

	private static java.awt.Rectangle tabBounds(JTabbedPane tabs, int index) {
		var bounds = tabs.getBoundsAt(index);
		var origin = tabs.getLocationOnScreen();
		bounds.translate(origin.x, origin.y);
		return bounds;
	}

	private static AbstractButton button(Container parent, String name) {
		return named(parent, name) instanceof AbstractButton button ? button : null;
	}

	private static Component named(Container container, String name) {
		for (Component child : container.getComponents()) {
			if (!child.isShowing()) continue;
			if (name.equals(child.getName())) return child;
			if (child instanceof Container nested) {
				var result = named(nested, name);
				if (result != null) return result;
			}
		}
		return null;
	}

	private static Component dialogComponent(String name) {
		for (Window w : Window.getWindows())
			if (w instanceof JDialog dialog && dialog.isShowing()) {
				var found = named(dialog, name);
				if (found != null) return found;
			}
		return null;
	}

	private static AbstractButton dialogByText(String text) {
		for (Window w : Window.getWindows())
			if (w instanceof JDialog dialog && dialog.isShowing()) {
				var found = byText(dialog, text);
				if (found != null) return found;
			}
		return null;
	}

	private static AbstractButton byText(Container parent, String text) {
		for (Component child : parent.getComponents()) {
			if (child instanceof AbstractButton button && button.isShowing() && text.equals(button.getText())) return button;
			if (child instanceof Container nested) {
				var found = byText(nested, text);
				if (found != null) return found;
			}
		}
		return null;
	}

	// ---- window

	private void selectTab(String key) throws Exception {
		ResourceBundle menu = ResourceBundle.getBundle("com.microproject.ui.menu.menu");
		AbstractButton tab = GuiAcceptanceSupport.findShowingButtonByText(window, menu.getString(key));
		click(robot, screenBounds(tab));
		GuiAcceptanceSupport.await(() -> onEdt(tab::isSelected), "ribbon tab did not open: " + key);
	}

	private void command(String commandId) throws Exception {
		click(robot, screenBounds(RibbonGuiSupport.findVisibleOrExpand(robot, window, commandId)));
	}

	private void show(Project project) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject - CCPM flow", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			RibbonController ribbon = ribbon(window);
			if (ribbon == null) throw new AssertionError("application ribbon controller was not installed");
			ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
			manager.addProjectFrame(project);
			window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
			window.setSize(1180, 780);
			window.setLocation(0, 0);
			window.setVisible(true);
			window.toFront();
			window.requestFocus();
		});
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.isShowing() && manager.getCurrentFrame() != null),
			"project window did not become visible");
	}

	private void close() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (Window owned : Window.getWindows())
				if (owned instanceof JDialog dialog && dialog.isShowing()) dialog.dispose();
			if (manager != null) manager.cleanUp();
			if (window != null) window.dispose();
			manager = null;
			window = null;
		});
	}

	private static RibbonController ribbon(Container container) {
		for (Component component : container.getComponents()) {
			if (component instanceof RibbonController ribbon) return ribbon;
			if (component instanceof Container child) {
				RibbonController found = ribbon(child);
				if (found != null) return found;
			}
		}
		return null;
	}

	/** Paints only the application window, never the desktop. */
	private void capture(String name) throws Exception {
		SwingUtilities.invokeAndWait(() -> paint(window, name));
	}

	private void captureDialog(String name) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (Window w : Window.getWindows())
				if (w instanceof JDialog dialog && dialog.isShowing()) {
					paint(dialog, name);
					return;
				}
		});
	}

	private static void paint(Window target, String name) {
		var image = new java.awt.image.BufferedImage(target.getWidth(), target.getHeight(),
			java.awt.image.BufferedImage.TYPE_INT_RGB);
		var graphics = image.createGraphics();
		target.paintAll(graphics);
		graphics.dispose();
		try {
			var folder = new java.io.File("build/gui-screenshots");
			folder.mkdirs();
			var locale = java.util.Locale.getDefault().getLanguage();
			var scale = System.getProperty("sun.java2d.uiScale", "100");
			javax.imageio.ImageIO.write(image, "png",
				new java.io.File(folder, name.replace(".png", "-" + locale + "-" + scale + ".png")));
		} catch (java.io.IOException failure) {
			throw new java.io.UncheckedIOException(failure);
		}
	}

	// ---- documents

	private static Project newProject(String id, LocalDate start) {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(id, undo), undo);
		project.getResourcePool().setLocal(true);
		project.initialize(false, false);
		project.setStartDate(start.atTime(8, 0).toInstant(ZoneOffset.UTC).toEpochMilli());
		return project;
	}

	/** Five serial tasks fixed to finish on April 3, 8, 10, 15 and 20, with a buffer of five working days. */
	private static Project referenceProject() throws Exception {
		Project project = newProject("ccpm-reference", LocalDate.of(2026, 4, 1));
		int[] days = { 3, 3, 2, 3, 3 };
		var tasks = new ArrayList<NormalTask>();
		for (int index = 0; index < 5; index++) {
			var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setName("Step " + (index + 1));
			task.getCurrentSchedule().setStart(project.getStart());
			task.setDuration(days[index] * DAY);
			tasks.add(task);
			if (index > 0) DependencyService.getInstance().newDependency(tasks.get(index - 1), task,
				DependencyType.FS, 0L, project);
		}
		// Five days of the fourteen-day chain.
		var settings = new CriticalChainService().settings(project);
		settings.setEnabled(true);
		settings.setBufferFraction(5D / 14D);
		project.recalculate();
		assertEquals(List.of(3, 8, 10, 15, 20), tasks.stream().map(t -> day(t.getEnd())).toList());
		return project;
	}
}

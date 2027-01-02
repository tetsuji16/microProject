/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;

import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JTable;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.configuration.Dictionary;
import com.microproject.configuration.FieldDictionary;
import com.microproject.datatype.Duration;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.field.Field;
import com.microproject.field.FieldConverter;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.SchedulingType;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.ui.view.spreadsheet.time.TimeSpreadSheetModel;
import com.microproject.ui.view.views.UsageDetailView;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.workspace.SavableToWorkspace;
import com.microproject.workspace.WorkspaceSetting;

/** The two Usage defaults expose names and whole-row Work without changing the date grid or saved tables. */
class UsageNameAndWorkGuiAcceptanceTest {
	private static final long HOUR = 3_600_000L;
	private static final String TASK = "Duplicate task";
	private static final String ALEX = "Alex full marker";
	private static final String BLAKE = "Blake full marker";
	private static final String TASK_CATEGORY = "taskAssignmentSpreadsheet";
	private static final String RESOURCE_CATEGORY = "resourceAssignmentSpreadsheet";
	private static final int CONTEXT = SavableToWorkspace.PERSIST;

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({"true,false","true,true","false,false","false,true"})
	void pastingFinishBeforeActualStartShowsReasonAndLeavesPeerWorkAlone(boolean taskUsage, boolean viaRibbon) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires real Usage window");
		var project = fixture();
		var task = project.getTaskList().stream().filter(NormalTask.class::isInstance).map(NormalTask.class::cast).filter(t -> t.getWork(null) == 12 * HOUR).findFirst().orElseThrow();
		task.setActualStart(project.getStart());
		project.recalculate();
		var workers = task.getAssignments().stream().map(com.microproject.model.assignment.Assignment.class::cast).toList();
		assertEquals(2, workers.size());
		var work = workers.stream().map(a -> a.getWork(null)).toList();
		var undo = project.getUndoController();
		var worker = workers.getFirst();
		long intendedFinish = worker.getEnd();
		long duration = task.getDurationMillis(), total = task.getWork(null);
		boolean client = com.microproject.util.Environment.isClientSide(), batch = com.microproject.util.Environment.isBatchMode();
		var activeCalendarOption = new java.util.concurrent.atomic.AtomicReference<com.microproject.options.CalendarOption>();
		var oldShowTime = new java.util.concurrent.atomic.AtomicBoolean();
		com.microproject.util.Environment.setClientSide(true);
		com.microproject.util.Environment.setBatchMode(false);
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			com.microproject.util.Alert.setPresenter(new SwingAlertPresenter());
			var sheet = openUsage(app, taskUsage).getSpreadSheet();
			if (viaRibbon) {
				var taskTab = GuiAcceptanceSupport.findShowingButtonByText(app.window(),
					ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("TaskRibbonTask.title"));
				click(app.robot(), screenBounds(taskTab));
				GuiAcceptanceSupport.await(() -> onEdt(taskTab::isSelected), "Task ribbon did not activate for Paste");
			}
			// The GUI creates/activates the document's calendar option on opening a view.
			// The normal control specifies a time explicitly; day-only input is #4338.
			onEdt(() -> {
				var option = com.microproject.options.CalendarOption.getInstance();
				activeCalendarOption.set(option);
				oldShowTime.set(option.isShowTimeInDates());
				option.setShowTimeInDates(true);
				return null;
			});
			var cell = onEdt(() -> {
				var field = com.microproject.configuration.Configuration.getFieldFromId("Field.actualFinish");
				var fields = new ArrayList<>(List.of(
					com.microproject.configuration.Configuration.getFieldFromId("Field.name"),
					com.microproject.configuration.Configuration.getFieldFromId("Field.work"), field));
				sheet.setFieldArray(fields);
				project.markSaved(); undo.clear();
				var model = (SpreadSheetModel) sheet.getModel();
				int row = java.util.stream.IntStream.range(0, model.getRowCount()).filter(r -> model.getObjectInRow(r) == workers.getFirst()).findFirst().orElseThrow();
				int col = java.util.stream.IntStream.range(0, sheet.getColumnCount()).filter(c -> field.equals(model.getFieldInViewColumn(c))).findFirst().orElseThrow();
				var bounds = sheet.getCellRect(row, col, true);
				sheet.scrollRectToVisible(bounds);
				var origin = sheet.getLocationOnScreen();
				bounds.translate(origin.x, origin.y);
				return bounds;
			});
			click(app.robot(), cell);
			GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.isFocusOwner()
				&& sheet.getCurrentRowImpl() == workers.getFirst()
				&& sheet.getCurrentViewColumn() >= 0
				&& "Field.actualFinish".equals(((SpreadSheetModel) sheet.getModel())
					.getFieldInViewColumn(sheet.getCurrentViewColumn()).getId())),
				"physical click must select the target assignment Actual Finish cell");
			assertTrue(onEdt(() -> app.manager().getCurrentFrame().getActiveSpreadSheet() == sheet));
			assertTrue(com.microproject.util.Alert.allowPopups());
			int row = onEdt(sheet::getCurrentRow), col = onEdt(sheet::getCurrentViewColumn);
			var before = onEdt(() -> assignmentFinishState(workers));
			long revision = onEdt(() -> project.getMutationState().revision());
			assertFalse(onEdt(project::needsSaving)); assertFalse(onEdt(undo::canUndo)); assertFalse(onEdt(undo::canRedo));
			System.out.println("actual-finish target confirmed: taskUsage=" + taskUsage + ", viaRibbon=" + viaRibbon
				+ ", row=" + row + ", field=Field.actualFinish, active usage sheet and keyboard focus confirmed");
			pasteFinish(app, viaRibbon, project.getStart() - 3L * 24L * HOUR);
			var reason = com.microproject.i18n.Messages.getString("Message.assignmentFinishNotAfterStart");
			var dialog = new java.util.concurrent.atomic.AtomicReference<javax.swing.JDialog>();
			try {
			GuiAcceptanceSupport.await(() -> onEdt(() -> {
					for (var candidate : java.awt.Window.getWindows()) {
						if (!(candidate instanceof javax.swing.JDialog d) || !d.isShowing() || !d.isModal()) continue;
						var shown = new StringBuilder();
						for (var c : com.microproject.ui.menu.testsupport.UiComponentWalker.flatten(d)) {
							if (c instanceof javax.swing.JLabel label) shown.append(label.getText()).append(' ');
							else if (c instanceof javax.swing.text.JTextComponent area) shown.append(area.getText()).append(' ');
						}
						if (shown.toString().replaceAll("<[^>]*>", "").replaceAll("\\s+", "")
							.contains(reason.replaceAll("\\s+", ""))) {
							dialog.set(d); return true;
						}
					}
					return false;
				}), "visible paste refusal must explain the actual start / working time boundary");
			} catch (AssertionError noReason) {
				System.err.println(onEdt(() -> java.util.Arrays.stream(java.awt.Window.getWindows())
					.filter(java.awt.Window::isShowing).map(w -> w.getClass().getSimpleName() + ": " + w.getBounds()).toList()));
				var snapshot = app.robot().createScreenCapture(onEdt(() -> app.window().getBounds()));
				var image = java.nio.file.Path.of("build", "test-results", "guiTest", "assignment-finish-refusal-failed-" + taskUsage + "-" + viaRibbon + ".png");
				java.nio.file.Files.createDirectories(image.getParent());
				javax.imageio.ImageIO.write(snapshot, "png", image.toFile());
				throw noReason;
			}
			try {
				assertEquals(before, onEdt(() -> assignmentFinishState(workers)));
				assertEquals(total, onEdt(() -> task.getWork(null))); assertEquals(duration, onEdt(task::getDurationMillis));
				assertEquals(revision, onEdt(() -> project.getMutationState().revision()));
				assertFalse(onEdt(project::needsSaving)); assertFalse(onEdt(undo::canUndo)); assertFalse(onEdt(undo::canRedo));
			} finally {
				app.robot().keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
				app.robot().keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
				GuiAcceptanceSupport.await(() -> !dialog.get().isShowing(), "physical Escape did not close the refusal");
			}
			assertEquals(row, onEdt(sheet::getCurrentRow)); assertEquals(col, onEdt(sheet::getCurrentViewColumn));
			assertEquals(before, onEdt(() -> assignmentFinishState(workers)));
			assertFalse(onEdt(project::needsSaving)); assertFalse(onEdt(undo::canUndo)); assertFalse(onEdt(undo::canRedo));
			click(app.robot(), cell);
			assertTrue(intendedFinish > worker.actualStartForFinishEntry());
			System.out.println("valid finish start=" + java.time.Instant.ofEpochMilli(worker.actualStartForFinishEntry())
				+ " intended=" + java.time.Instant.ofEpochMilli(intendedFinish));
			pasteFinish(app, viaRibbon, intendedFinish);
			try {
				GuiAcceptanceSupport.await(() -> onEdt(() -> worker.getActualFinish() == intendedFinish),
					"valid completion must preserve the explicitly entered finish through the same cell");
			} catch (AssertionError failure) {
				System.err.println("valid finish current state=" + onEdt(() -> assignmentFinishState(workers))
					+ " showing windows=" + onEdt(() -> java.util.Arrays.stream(java.awt.Window.getWindows())
						.filter(java.awt.Window::isShowing).map(w -> w.getClass().getSimpleName() + ": " + w.getBounds()).toList()));
				throw failure;
			}
			assertEquals(work, onEdt(() -> workers.stream().map(a -> a.getWork(null)).toList()));
			assertEquals(total, onEdt(() -> task.getWork(null)));
			assertTrue(onEdt(project::needsSaving));
			assertTrue(onEdt(undo::canUndo)); assertFalse(onEdt(undo::canRedo));
			var accepted = onEdt(() -> assignmentFinishState(workers));
			click(app.robot(), cell);
			pressUsageCtrl(app, java.awt.event.KeyEvent.VK_Z);
			GuiAcceptanceSupport.await(() -> onEdt(() -> before.equals(assignmentFinishState(workers))),
				"one Undo must restore the accepted assignment finish");
			assertFalse(onEdt(undo::canUndo)); assertTrue(onEdt(undo::canRedo));
			pressUsageCtrl(app, java.awt.event.KeyEvent.VK_Y);
			GuiAcceptanceSupport.await(() -> onEdt(() -> accepted.equals(assignmentFinishState(workers))),
				"one Redo must repeat the assignment finish");
			assertTrue(onEdt(undo::canUndo)); assertFalse(onEdt(undo::canRedo));

		} finally {
			com.microproject.util.Alert.setPresenter(null);
			if (activeCalendarOption.get() != null)
				activeCalendarOption.get().setShowTimeInDates(oldShowTime.get());
			com.microproject.util.Environment.setClientSide(client);
			com.microproject.util.Environment.setBatchMode(batch);
		}
	}

	private static List<List<Long>> assignmentFinishState(List<com.microproject.model.assignment.Assignment> workers) {
		return workers.stream().map(a -> List.of(a.getStart(), a.getEnd(), a.getActualStart(), a.getActualFinish(),
			a.getDurationMillis(), a.getWork(null), a.getActualWork(null), a.getRemainingWork(null), a.getStop())).toList();
	}

	private static void pasteFinish(GuiProjectWindow app, boolean viaRibbon, long instant) throws Exception {
		String text = onEdt(() -> {
			assertTrue(com.microproject.options.CalendarOption.getInstance().isShowTimeInDates(),
				"the active Usage view must use the configured date-time display");
			var format = com.microproject.options.EditOption.getInstance().getDateFormat();
			String entered = format.format(new java.util.Date(instant));
			var parsed = com.microproject.util.YearlessDateInputParser.parse(entered, format, null);
			var converted = (java.util.Date) com.microproject.field.FieldConverter.convert(entered, java.util.Date.class, null);
			System.out.println("actual-finish paste text=" + entered + " parsed=" + parsed.toInstant()
				+ " actual field converter=" + converted.toInstant() + " format=" + format);
			assertEquals(instant, parsed.getTime(), "test clipboard text must preserve the entered timestamp");
			assertEquals(instant, converted.getTime(), "the real field converter must preserve the entered timestamp");
			return entered;
		});
		var clipboard = new java.awt.datatransfer.StringSelection(text);
		java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(clipboard, null);
		if (viaRibbon)
			click(app.robot(), screenBounds(RibbonGuiSupport.findVisibleOrExpand(app.robot(), app.window(), "RibbonPaste")));
		else
			pressUsageCtrl(app, java.awt.event.KeyEvent.VK_V);
	}

	private static void pressUsageCtrl(GuiProjectWindow app, int key) {
		app.robot().keyPress(java.awt.event.KeyEvent.VK_CONTROL); app.robot().keyPress(key);
		app.robot().keyRelease(key); app.robot().keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
	}

	@Test
	void ribbonUsageShowsHierarchyTotalsAndRealWorkBucketsAfterReopen(@TempDir Path temp) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires real Task and Resource Usage windows");
		Project created = fixture();
		Path file = temp.resolve("usage-source.mpo");
		write(created, file);
		byte[] bytes = Files.readAllBytes(file);
		try (GuiProjectWindow window = GuiProjectWindow.open(created)) {
			UsageDetailView task = openUsage(window, true);
			assertDefault(task, true, 9);
			UsageDetailView resource = openUsage(window, false);
			assertDefault(resource, false, 6);
			assertDefault(openUsage(window, true), true, 9); // same document, already initialized
		}
		try (GuiProjectWindow window = GuiProjectWindow.open(read(file))) {
			assertDefault(openUsage(window, true), true, 9);
			UsageDetailView resource = openUsage(window, false);
			assertDefault(resource, false, 6);
			onEdt(() -> {
				var viewport = resource.getRightScrollPane().getViewport();
				viewport.setViewPosition(new Point(viewport.getViewPosition().x + 140, 0));
				resource.zoomOut();
				return null;
			});
			assertEquals(14L * HOUR, onEdt(() -> millis(resource.getSpreadSheet().getValueAt(0, 1))),
				"whole-row Work is independent of scrolling and zooming the calendar");
			onEdt(() -> {
				((SpreadSheetModel) resource.getSpreadSheet().getModel()).changeCollapsedState(0);
				return null;
			});
			GuiAcceptanceSupport.await(() -> onEdt(() -> BLAKE.equals(resource.getSpreadSheet().getValueAt(1, 0))),
				"collapsed resource hides its assignments, not its whole-row Work");
			assertEquals(14L * HOUR, onEdt(() -> millis(resource.getSpreadSheet().getValueAt(0, 1))));
		}
		assertArrayEquals(bytes, Files.readAllBytes(file), "loading and showing Usage does not rewrite MPO");
	}

	@Test
	void workIsBlankOnlyForExactZeroInDayAndWeekUsage() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires real Usage sheets");
		Project project = fixture();
		for (var task : project.getTaskList()) {
			if (task instanceof NormalTask normal && TASK.equals(normal.getName())) {
				normal.setName(normal.getWork(null) == 12 * HOUR ? "First" : "Second");
			}
		}
		NormalTask milestone = task(project, 0);
		milestone.setName("Milestone");
		Resource idle = project.getResourcePool().createScriptedResource();
		idle.setName("Idle");
		AssignmentService.getInstance().newAssignment(milestone, idle, 1D, 0L, project);
		project.recalculate();
		try (GuiProjectWindow window = GuiProjectWindow.open(project)) {
			for (boolean task : new boolean[]{true, false}) {
				UsageDetailView view = openUsage(window, task);
				Map<String, List<Integer>> work = task
					? Map.of("First", List.of(12, 0), "First/" + ALEX, List.of(8, 0), "First/" + BLAKE, List.of(4, 0),
						"Second", List.of(0, 6), "Second/" + ALEX, List.of(0, 6), "Milestone", List.of(0, 0), "Milestone/Idle", List.of(0, 0))
					: Map.of(ALEX, List.of(8, 6), ALEX + "/First", List.of(8, 0), ALEX + "/Second", List.of(0, 6),
						BLAKE, List.of(4, 0), BLAKE + "/First", List.of(4, 0), "Idle", List.of(0, 0), "Idle/Milestone", List.of(0, 0));
				// A second, explicitly selected work-valued detail shares the renderer but must still show its zero.
				onEdt(() -> {
					view.getTimeSpreadSheet().selectFieldArray(FieldDictionary.getInstance().getFieldFromId("Field.actualWork"));
					return null;
				});
				for (int unit : List.of(Calendar.DAY_OF_WEEK, Calendar.WEEK_OF_YEAR)) {
					var scales = view.getTimeSpreadSheet().getCoord().getTimescaleManager();
					int target = java.util.stream.IntStream.range(0, scales.getScaleCount())
						.filter(i -> scales.getScale(i).getCalendarField1() == unit && scales.getScale(i).getNumber1() == 1)
						.findFirst().orElseThrow();
					while (onEdt(view::getScale) != target) {
						int from = onEdt(view::getScale);
						int next = from + Integer.signum(target - from);
						String command = from < target ? "RibbonZoomOut" : "RibbonZoomIn";
						click(window.robot(), screenBounds(RibbonGuiSupport.findVisibleOrExpand(window.robot(), window.window(), command)));
						GuiAcceptanceSupport.await(() -> onEdt(() -> view.getScale() == next), "Usage zoom did not change");
					}
					onEdt(() -> { assertWorkGrid(view, work); return null; });
				}
			}
		}
	}

	private static void assertWorkGrid(UsageDetailView view, Map<String, List<Integer>> work) {
		var sheet = view.getSpreadSheet();
		var model = (SpreadSheetModel) sheet.getModel();
		var grid = view.getTimeSpreadSheet();
		var time = (TimeSpreadSheetModel) grid.getModel();
		long monday = Instant.parse("2030-03-04T10:00:00Z").toEpochMilli();
		long tuesday = Instant.parse("2030-03-05T10:00:00Z").toEpochMilli();
		var intervals = new ArrayList<com.microproject.timescale.TimeInterval>();
		var iterator = grid.getCoord().getProjectTimeIterator();
		while (iterator.hasNext()) intervals.add(iterator.next());
		assertEquals(grid.getColumnCount(), intervals.size());
		assertEquals(2, time.getRowMultiple());
		HashSet<String> seen = new HashSet<>();
		String parent = "";
		boolean actualWorkZero = false;
		boolean workZero = false;
		for (int row = 0; row < sheet.getRowCount(); row++) {
			if (!(sheet.getValueAt(row, 0) instanceof String name) || name.isEmpty()) continue;
			boolean top = model.getCache().getLevel(model.getNode(row)) == 1;
			if (top) parent = name;
			String key = top ? name : parent + "/" + name;
			List<Integer> hours = work.get(key);
			assertNotNull(hours, key);
			assertTrue(seen.add(key), key);
			int total = hours.get(0) + hours.get(1);
			assertEquals(total * HOUR, millis(sheet.getValueAt(row, 1)), key);
			assertEquals(total == 0, rendered(sheet, row, 1).isEmpty(), key + " row total");
			int bucketSum = 0;
			for (int col = 0; col < intervals.size(); col++) {
				var range = intervals.get(col);
				int expected = (monday >= range.getStart() && monday < range.getEnd() ? hours.get(0) : 0)
					+ (tuesday >= range.getStart() && tuesday < range.getEnd() ? hours.get(1) : 0);
				bucketSum += expected;
				int workRow = row * 2;
				assertEquals("Field.work", time.getFieldInRow(workRow).getId());
				Object raw = grid.getValueAt(workRow, col);
				assertEquals(expected * HOUR, millis(raw), key + " bucket " + col);
				String text = rendered(grid, workRow, col);
				assertEquals(expected == 0 ? "" : compact(raw), text, key + " bucket " + col);
				if (raw instanceof Duration && expected == 0) workZero = true;
				assertEquals("Field.actualWork", time.getFieldInRow(workRow + 1).getId());
				if (grid.getValueAt(workRow + 1, col) instanceof Duration actual && millis(actual) == 0) {
					assertEquals(compact(actual), rendered(grid, workRow + 1, col), "actual-work zero uses its normal format");
					actualWorkZero = true;
				}
			}
			assertEquals(total, bucketSum, key + " must be covered by this timescale");
		}
		assertEquals(work.keySet(), seen);
		assertTrue(workZero, "must exercise a known Work zero, not just inapplicable cells");
		assertTrue(actualWorkZero, "must exercise a known zero in the control detail");
	}

	private static String compact(Object value) {
		return FieldConverter.toString(value, value.getClass(), FieldConverter.COMPACT_CONVERTER_CONTEXT);
	}

	private static String rendered(JTable table, int row, int col) {
		return assertInstanceOf(JLabel.class, table.prepareRenderer(table.getCellRenderer(row, col), row, col)).getText();
	}

	@Test
	void missingDefaultsStaySmallButExplicitOldUsageWorkspaceWins(@TempDir Path temp) throws Exception {
		assertSavedWorkspace(temp, true);
	}

	@Test
	void explicitResourceUsageWorkspaceWins(@TempDir Path temp) throws Exception {
		assertSavedWorkspace(temp, false);
	}

	private static void assertSavedWorkspace(Path temp, boolean taskTarget) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires a real Usage window");
		Project created = fixture();
		Path file = temp.resolve("usage-workspace.mpo");
		write(created, file);
		SpreadSheetFieldArray taskTable = SpreadSheetFieldArray.getConfiguredFromId(
			TASK_CATEGORY, UsageDetailView.getUsageAssignmentSpreadsheetId(true));
		SpreadSheetFieldArray resourceTable = SpreadSheetFieldArray.getConfiguredFromId(
			RESOURCE_CATEGORY, UsageDetailView.getUsageAssignmentSpreadsheetId(false));
		assertNotNull(taskTable);
		assertNotNull(resourceTable);
		SpreadSheetFieldArray custom = (taskTarget ? taskTable : resourceTable).makeUserDefinedCopy();
		custom.setName("Saved Usage layout (test)");
		custom.add(1, custom.remove(2)); // preserve hidden ID, but put Work before Name
		ArrayList<Integer> widths = new ArrayList<>();
		for (int i = 0; i < custom.size(); i++) widths.add(i == 1 ? 172 : -1);
		custom.setWidths(widths);

		SavedTable saved;
		onEdt(() -> {
			Dictionary.remove(taskTable);
			Dictionary.remove(resourceTable);
			Dictionary.add(custom);
			return null;
		});
		try {
			try (GuiProjectWindow window = GuiProjectWindow.open(created)) {
				assertDefault(openUsage(window, true), true, 2);
				assertDefault(openUsage(window, false), false, 2);
				UsageDetailView usage = openUsage(window, taskTarget);
				saved = onEdt(() -> {
					usage.getSpreadSheet().setFieldArray(custom);
					Field cost = usage.getAvailableDetailFields().stream().filter(f -> "Field.cost".equals(f.getId()))
						.findFirst().orElseThrow();
					usage.getTimeSpreadSheet().setSelectedFieldArray(new ArrayList<>(List.of(cost)));
					return new SavedTable(usage.createWorkspace(CONTEXT),
						usage.getSpreadSheet().getColumnModel().getColumn(0).getPreferredWidth());
				});
			}
			try (GuiProjectWindow window = GuiProjectWindow.open(read(file))) {
				UsageDetailView usage = openUsage(window, taskTarget);
				WorkspaceSetting persisted = roundTrip(saved.workspace());
				onEdt(() -> {
					usage.restoreWorkspace(persisted, CONTEXT);
					var sheet = usage.getSpreadSheet();
					var model = (SpreadSheetModel) sheet.getModel();
					assertEquals("Field.work", model.getFieldInViewColumn(0).getId());
					assertEquals("Field.name", model.getFieldInViewColumn(1).getId());
					assertEquals(saved.workWidth(), sheet.getColumnModel().getColumn(0).getPreferredWidth());
					assertTrue(usage.isDetailFieldVisible("Field.cost"));
					assertEquals(1, ((TimeSpreadSheetModel) usage.getTimeSpreadSheet().getModel()).getRowMultiple());
					assertTrue(usage.getAvailableDetailFields().stream().anyMatch(f -> "Field.work".equals(f.getId())));
					usage.zoomOut();
					assertEquals("Field.work", model.getFieldInViewColumn(0).getId());
					assertEquals("Field.name", model.getFieldInViewColumn(1).getId());
					assertEquals(saved.workWidth(), sheet.getColumnModel().getColumn(0).getPreferredWidth());
					assertTrue(usage.isDetailFieldVisible("Field.cost"), "zoom preserves the restored detail selection");
					return null;
				});
			}
		} finally {
			onEdt(() -> {
				Dictionary.remove(custom);
				Dictionary.add(taskTable, true);
				Dictionary.add(resourceTable, true);
				return null;
			});
		}
	}

	private static UsageDetailView openUsage(GuiProjectWindow window, boolean task) throws Exception {
		AbstractButton tab = GuiAcceptanceSupport.findShowingButtonByText(window.window(),
			ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title"));
		if (!onEdt(tab::isSelected)) click(window.robot(), screenBounds(tab));
		GuiAcceptanceSupport.await(() -> onEdt(tab::isSelected), "View ribbon tab did not activate");
		String id = task ? "RibbonTaskUsageDetail" : "RibbonResourceUsageDetail";
		click(window.robot(), screenBounds(RibbonGuiSupport.findVisibleOrExpand(window.robot(), window.window(), id)));
		GuiAcceptanceSupport.await(() -> onEdt(() ->
			window.manager().getCurrentFrame().getActiveTopView() instanceof UsageDetailView v
			&& v.showsResources() != task && v.getSpreadSheet().isShowing() && v.getSpreadSheet().getRowCount() >= 5
			&& v.getTimeSpreadSheet().getColumnCount() > 1), id);
		return onEdt(() -> (UsageDetailView) window.manager().getCurrentFrame().getActiveTopView());
	}

	private record SavedTable(WorkspaceSetting workspace, int workWidth) { }

	private record UsageRow(String name, int level, long hours, List<Long> buckets) {
		UsageRow(String name, int level, long hours, Long... buckets) {
			this(name, level, hours, List.of(buckets));
		}
	}

	private static void assertDefault(UsageDetailView view, boolean task, int columns) throws Exception {
		var expected = task
			? List.of(new UsageRow(TASK, 1, 12, 12L), new UsageRow(ALEX, 2, 8, 8L),
				new UsageRow(BLAKE, 2, 4, 4L), new UsageRow(TASK, 1, 6, 6L), new UsageRow(ALEX, 2, 6, 6L))
			: List.of(new UsageRow(ALEX, 1, 14, 8L, 6L), new UsageRow(TASK, 2, 8, 8L),
				new UsageRow(TASK, 2, 6, 6L), new UsageRow(BLAKE, 1, 4, 4L), new UsageRow(TASK, 2, 4, 4L));
		onEdt(() -> {
			var sheet = view.getSpreadSheet();
			var model = (SpreadSheetModel) sheet.getModel();
			assertEquals(columns, sheet.getColumnCount(), "hidden ID is not a visible substitute for Name");
			assertEquals("Field.name", model.getFieldInViewColumn(0).getId());
			assertEquals("Field.work", model.getFieldInViewColumn(1).getId());
			Rectangle viewport = view.getLeftScrollPane().getViewport().getViewRect();
			assertTrue(viewport.contains(sheet.getCellRect(0, 0, true)), "Name must fit without horizontal navigation");
			assertTrue(viewport.contains(sheet.getCellRect(0, 1, true)), "whole-row Work must fit beside Name");
			var times = (TimeSpreadSheetModel) view.getTimeSpreadSheet().getModel();
			assertEquals(1, times.getRowMultiple());
			List<String> oldCatalog = FieldDictionary.getInstance().getAssignmentFields().stream()
				.map(Field::getId).filter(id -> !"Field.work".equals(id)).toList();
			assertEquals(oldCatalog, view.getAvailableDetailFields().stream().map(Field::getId).toList(),
				"all old detail choices except the now-visible Work row must still be available");
			List<UsageRow> actual = new ArrayList<>();
			for (int row = 0; row < expected.size(); row++) {
				String name = assertInstanceOf(String.class, sheet.getValueAt(row, 0));
				var renderer = assertInstanceOf(NameCellComponent.class,
					sheet.prepareRenderer(sheet.getCellRenderer(row, 0), row, 0));
				assertEquals(name, renderer.getText());
				assertEquals("Field.work", times.getFieldInRow(row).getId());
				List<Long> buckets = new ArrayList<>();
				for (int column = 1; column < times.getColumnCount(); column++) {
					long value = millis(times.getValueAt(row, column));
					assertEquals(0L, value % HOUR);
					if (value != 0L) buckets.add(value / HOUR);
				}
				long total = millis(sheet.getValueAt(row, 1));
				assertEquals(0L, total % HOUR);
				actual.add(new UsageRow(name, model.getCache().getLevel(model.getNode(row)), total / HOUR, buckets));
			}
			// Native import may order names that compare equal differently. The rows
			// must still be nested under the right parent and retain their own Work.
			assertEquals(groups(expected), groups(actual));
			return null;
		});
	}

	private record UsageGroup(UsageRow parent, List<UsageRow> assignments) { }

	private static List<UsageGroup> groups(List<UsageRow> rows) {
		Comparator<UsageRow> order = Comparator.comparing(UsageRow::name).thenComparingLong(UsageRow::hours);
		List<UsageGroup> groups = new ArrayList<>();
		for (UsageRow row : rows) {
			if (row.level() == 1) {
				groups.add(new UsageGroup(row, new ArrayList<>()));
			} else {
				assertEquals(2, row.level());
				assertTrue(!groups.isEmpty(), "an assignment must follow its parent row");
				groups.getLast().assignments().add(row);
			}
		}
		for (UsageGroup group : groups) group.assignments().sort(order);
		groups.sort(Comparator.comparing(UsageGroup::parent, order));
		return groups;
	}

	private static long millis(Object work) {
		return work == null ? 0L : Duration.millis(assertInstanceOf(Duration.class, work).getEncodedMillis());
	}

	private static Project fixture() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("Usage proof pool", undo), undo);
		project.initialize(false, false);
		long start = Instant.parse("2030-03-04T08:00:00Z").toEpochMilli();
		project.setStart(start);
		project.setStartConstraint(start);
		NormalTask first = task(project, 8);
		NormalTask second = task(project, 6);
		DependencyService.getInstance().newDependency(first, second, DependencyType.FS, 0L, project);
		Resource alex = project.getResourcePool().createScriptedResource();
		alex.setName(ALEX);
		Resource blake = project.getResourcePool().createScriptedResource();
		blake.setName(BLAKE);
		AssignmentService.getInstance().newAssignment(first, alex, 1D, 0L, project).forceUnits(1D);
		AssignmentService.getInstance().newAssignment(first, blake, 0.5D, 0L, project).forceUnits(0.5D);
		AssignmentService.getInstance().newAssignment(second, alex, 1D, 0L, project).forceUnits(1D);
		project.recalculate();
		assertEquals(12 * HOUR, first.getWork(null));
		assertEquals(14 * HOUR, alex.getWork(null));
		return project;
	}

	private static NormalTask task(Project project, long hours) throws Exception {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(TASK);
		task.setSchedulingType(SchedulingType.Kind.FIXED_DURATION);
		task.setEffortDriven(false);
		task.setDuration(hours * HOUR);
		return task;
	}

	private static void write(Project project, Path file) throws Exception {
		var importer = new MpoFileImporter();
		importer.setProject(project);
		importer.setFileName(file.toString());
		importer.exportFile();
	}

	private static Project read(Path file) throws Exception {
		var importer = new MpoFileImporter();
		importer.setFileName(file.toString());
		importer.importFile();
		return importer.getProject();
	}

	private static WorkspaceSetting roundTrip(WorkspaceSetting saved) throws Exception {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
			out.writeObject(saved);
		}
		try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
			return (WorkspaceSetting) in.readObject();
		}
	}
}

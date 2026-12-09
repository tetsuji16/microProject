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
import java.util.Comparator;
import java.util.List;
import java.util.ResourceBundle;

import javax.swing.AbstractButton;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.configuration.Dictionary;
import com.microproject.configuration.FieldDictionary;
import com.microproject.datatype.Duration;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.field.Field;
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
	void missingDefaultsStaySmallButExplicitOldUsageWorkspaceWins(@TempDir Path temp) throws Exception {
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
		SpreadSheetFieldArray custom = taskTable.makeUserDefinedCopy();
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
				UsageDetailView task = openUsage(window, true);
				assertDefault(task, true, 2);
				assertDefault(openUsage(window, false), false, 2);
				openUsage(window, true);
				saved = onEdt(() -> {
					task.getSpreadSheet().setFieldArray(custom);
					Field cost = task.getAvailableDetailFields().stream().filter(f -> "Field.cost".equals(f.getId()))
						.findFirst().orElseThrow();
					task.getTimeSpreadSheet().setSelectedFieldArray(new ArrayList<>(List.of(cost)));
					return new SavedTable(task.createWorkspace(CONTEXT),
						task.getSpreadSheet().getColumnModel().getColumn(0).getPreferredWidth());
				});
			}
			try (GuiProjectWindow window = GuiProjectWindow.open(read(file))) {
				UsageDetailView task = openUsage(window, true);
				WorkspaceSetting persisted = roundTrip(saved.workspace());
				onEdt(() -> {
					task.restoreWorkspace(persisted, CONTEXT);
					var sheet = task.getSpreadSheet();
					var model = (SpreadSheetModel) sheet.getModel();
					assertEquals("Field.work", model.getFieldInViewColumn(0).getId());
					assertEquals("Field.name", model.getFieldInViewColumn(1).getId());
					assertEquals(saved.workWidth(), sheet.getColumnModel().getColumn(0).getPreferredWidth());
					assertTrue(task.isDetailFieldVisible("Field.cost"));
					assertEquals(1, ((TimeSpreadSheetModel) task.getTimeSpreadSheet().getModel()).getRowMultiple());
					assertTrue(task.getAvailableDetailFields().stream().anyMatch(f -> "Field.work".equals(f.getId())));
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

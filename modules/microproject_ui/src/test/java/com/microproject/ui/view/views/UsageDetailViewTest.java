package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dimension;
import java.util.List;
import java.util.Locale;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import com.microproject.configuration.Dictionary;
import com.microproject.field.Field;
import com.microproject.i18n.Messages;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.ui.view.timescale.ScaledComponent;
import com.microproject.ui.view.timescale.ScaledScrollPane;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.model.task.Task;

class UsageDetailViewTest {
	@Test
	void distributionFieldsUseAssignmentFieldsWhenConfiguredArrayIsMissingOrEmpty() {
		Field work = field("Field.work");
		Field cost = field("Field.cost");

		SpreadSheetFieldArray missing = UsageDetailView.resolveDistributionFields(null, List.of(work, cost));
		SpreadSheetFieldArray empty = UsageDetailView.resolveDistributionFields(new SpreadSheetFieldArray(), List.of(work, cost));

		assertEquals(List.of(work, cost), missing);
		assertEquals(List.of(work, cost), empty);
	}

	@Test
	void configuredDistributionFieldsRemainPreferred() {
		Field configuredField = field("Field.work");
		Field fallbackField = field("Field.cost");
		SpreadSheetFieldArray configured = new SpreadSheetFieldArray();
		configured.add(configuredField);

		SpreadSheetFieldArray resolved = UsageDetailView.resolveDistributionFields(configured, List.of(fallbackField));

		assertSame(configured, resolved);
		assertEquals(List.of(configuredField), resolved);
	}

	@Test
	@ResourceLock(Resources.LOCALE)
	void configuredUsageSheetIdentitySurvivesAChangeOfDisplayLanguage() {
		String category = "taskAssignmentSpreadsheet";
		String id = UsageDetailView.getUsageAssignmentSpreadsheetId(true);
		Locale previous = Locale.getDefault();
		try {
			Locale.setDefault(Locale.ENGLISH);
			Messages.reset();
			SpreadSheetFieldArray builtIn = SpreadSheetFieldArray.getConfiguredFromId(category, id);
			assertNotNull(builtIn);
			String englishName = Messages.getString(id);
			String registeredName = builtIn.getName();
			assertSame(builtIn, Dictionary.get(category, registeredName));
			Locale.setDefault(Locale.JAPANESE);
			Messages.reset();
			assertNotEquals(englishName, Messages.getString(id));
			assertSame(builtIn, SpreadSheetFieldArray.getConfiguredFromId(category, id));
			assertSame(builtIn, Dictionary.get(category, registeredName));
			assertNull(SpreadSheetFieldArray.getConfiguredFromId("missingUsageCategory", id));
			assertNull(SpreadSheetFieldArray.getConfiguredFromId(category, "missingUsageTable"));
		} finally {
			Locale.setDefault(previous);
			Messages.reset();
		}
	}

	@Test
	void workFirstDefaultRetainsTheEntireDistributionCatalog() {
		Field percent = field("Field.percentComplete");
		Field work = field("Field.work");
		Field remaining = field("Field.remainingWork");
		Field overtime = field("Field.overtimeWork");
		SpreadSheetFieldArray original = new SpreadSheetFieldArray();
		original.addAll(List.of(percent, overtime, remaining, work));
		SpreadSheetFieldArray configured = new SpreadSheetFieldArray();
		configured.add(work);

		assertEquals(List.of(work, percent, overtime, remaining),
			UsageDetailView.initialDistributionOrder(original, configured));
		assertEquals(List.of(work, percent, overtime, remaining),
			UsageDetailView.initialDistributionOrder(original, null));
		assertEquals(List.of(percent, overtime, remaining, work), original);
	}

	@Test
	void selectedTaskZoomRangeIsEmptyWithoutUsableTaskDates() {
		assertNull(SelectedTasksTimescaleZoom.resolve(List.of()));
		assertNull(SelectedTasksTimescaleZoom.resolve(List.of(new Object())));
		Task undated = task(0, 0);
		Task inverted = task(20, 10);
		assertNull(SelectedTasksTimescaleZoom.resolve(List.of(undated, inverted)));
	}

	@Test
	void selectedTaskZoomRangeUsesSingleTaskDatesInEitherUsageView() {
		Task selected = task(100, 200);
		for (boolean taskUsage : List.of(true, false)) {
			SelectedTasksTimescaleZoom.DateRange range = SelectedTasksTimescaleZoom.resolve(List.of(selected));
			assertEquals(new SelectedTasksTimescaleZoom.DateRange(100, 200), range, "taskUsage=" + taskUsage);
		}
	}

	@Test
	void selectedTaskZoomRangeSpansMultipleTasksAndIgnoresUndatedTasks() {
		Task later = task(500, 700);
		Task earlier = task(100, 300);
		Task undated = task(0, 0);
		assertEquals(new SelectedTasksTimescaleZoom.DateRange(100, 700),
				SelectedTasksTimescaleZoom.resolve(List.of(later, undated, earlier)));
	}

	@Test
	void selectedZoomRangeCoversAssignmentRowsAndResourceRowsWithoutMutatingTheModel() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("usage-zoom-test", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		ResourceImpl resource = pool.newResourceInstance();
		resource.setName("Engineer");
		NormalTask first = projectTask(project, "First");
		NormalTask second = projectTask(project, "Second");
		Assignment a1 = AssignmentService.getInstance().newAssignment(first, resource, 1D, 0L, this);
		Assignment a2 = AssignmentService.getInstance().newAssignment(second, resource, 1D, 0L, this);
		a1.setStart(1_000_000L);
		a1.setEnd(2_000_000L);
		a2.setStart(5_000_000L);
		a2.setEnd(9_000_000L);
		long s1 = a1.getStart(), e1 = a1.getEnd(), s2 = a2.getStart(), e2 = a2.getEnd();
		long taskStart = first.getStart(), taskEnd = first.getEnd();

		assertEquals(new SelectedTasksTimescaleZoom.DateRange(s1, e1), SelectedTasksTimescaleZoom.resolve(List.of(a1)));
		assertEquals(new SelectedTasksTimescaleZoom.DateRange(Math.min(s1, s2), Math.max(e1, e2)),
				SelectedTasksTimescaleZoom.resolve(List.of(a2, a1)));
		assertEquals(new SelectedTasksTimescaleZoom.DateRange(Math.min(s1, s2), Math.max(e1, e2)),
				SelectedTasksTimescaleZoom.resolve(List.of(resource)));
		assertEquals(new SelectedTasksTimescaleZoom.DateRange(taskStart, taskEnd),
				SelectedTasksTimescaleZoom.resolve(List.of(first)));
		assertNull(SelectedTasksTimescaleZoom.resolve(List.of(pool.newResourceInstance())));
		assertEquals(List.of(s1, e1, s2, e2, taskStart, taskEnd),
				List.of(a1.getStart(), a1.getEnd(), a2.getStart(), a2.getEnd(), first.getStart(), first.getEnd()));
	}

	@Test
	void selectedTaskZoomCoversFractionalStartAndEndPixels() throws Exception {
		ZoomFixture[] fixture = new ZoomFixture[1];
		SwingUtilities.invokeAndWait(() -> {
			DataFactoryUndoController undo = new DataFactoryUndoController();
			ResourcePool pool = ResourcePool.createRourcePool("fractional-zoom-test", undo);
			Project project = Project.createProject(pool, undo);
			project.initialize(false, false);
			CoordinatesConverter coord = new CoordinatesConverter(project);
			long start = coord.getOrigin() + (long) coord.getTimescaleManager().getScale().toTime(200.75)
					+ java.util.concurrent.TimeUnit.HOURS.toMillis(2);
			long end = start + java.util.concurrent.TimeUnit.DAYS.toMillis(100);
			Task first = task(start, start + java.util.concurrent.TimeUnit.DAYS.toMillis(2));
			Task second = task(end - java.util.concurrent.TimeUnit.DAYS.toMillis(2), end);
			boolean canUndoBefore = undo.canUndo();

			ScaledScrollPane pane = new ScaledScrollPane(new TestScaledComponent(), coord, null, 10);
			pane.setSize(400, 260);
			pane.doLayout();
			pane.getViewport().setExtentSize(new Dimension(354, 200));
			pane.getViewport().setViewSize(new Dimension(4_000, 240));
			assertTrue(SelectedTasksTimescaleZoom.zoom(List.of(first, second), coord, pane));
			pane.getViewport().setViewSize(new Dimension(4_000, 240));
			fixture[0] = new ZoomFixture(pane, coord, first, second, undo, canUndoBefore, first.getStart(), second.getEnd());
		});
		SwingUtilities.invokeAndWait(() -> {
			var visible = SelectedTasksTimescaleZoom.visibleRange(fixture[0].coord, fixture[0].pane);
			long firstStart = fixture[0].first.getStart();
			long secondEnd = fixture[0].second.getEnd();
			double startX = fixture[0].coord.toX(firstStart);
			assertTrue(startX - Math.floor(startX) > 0.5,
				"fixture must place the selected start where nearest-pixel rounding moves the viewport right (x=" + startX + ")");
			assertTrue(visible.start() <= firstStart,
				"zoom must keep a fractional selected start inside the viewport (visible=" + visible + ", selected=" + firstStart + ".." + secondEnd + ")");
			assertTrue(visible.end() >= secondEnd,
				"zoom must keep a fractional selected finish inside the viewport (visible=" + visible + ", selected=" + firstStart + ".." + secondEnd + ")");
			assertEquals(fixture[0].firstStart, fixture[0].first.getStart(), "view-only zoom must not change the first task");
			assertEquals(fixture[0].secondEnd, fixture[0].second.getEnd(), "view-only zoom must not change the second task");
			assertEquals(fixture[0].canUndoBefore, fixture[0].undo.canUndo(), "view-only zoom must not change project undo history");
		});
	}

	@Test
	void cancelledInitialZoomDoesNotApplyItsDeferredScroll() throws Exception {
		var valid = new java.util.concurrent.atomic.AtomicBoolean(true);
		ScaledScrollPane[] pane = new ScaledScrollPane[1];
		java.awt.Point[] manual = new java.awt.Point[1];
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			var project = Project.createProject(ResourcePool.createRourcePool("cancelled-initial-zoom", undo), undo);
			project.initialize(false, false);
			var coord = new CoordinatesConverter(project);
			pane[0] = new ScaledScrollPane(new TestScaledComponent(), coord, null, 10);
			var viewport = pane[0].getViewport();
			viewport.setExtentSize(new Dimension(250, 200));
			viewport.setViewSize(new Dimension(4000, 240));
			assertTrue(SelectedTasksTimescaleZoom.zoomProject(project, coord, pane[0], valid::get));
			valid.set(false);
			viewport.setViewPosition(new java.awt.Point(500, 0));
			manual[0] = viewport.getViewPosition();
		});
		SwingUtilities.invokeAndWait(() -> assertEquals(manual[0], pane[0].getViewport().getViewPosition(),
			"a cancelled initial zoom must not override a later navigation in its deferred callback"));
	}

	private static NormalTask projectTask(Project project, String name) {
		NormalTask task = new NormalTask(project);
		task.setName(name);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(java.util.concurrent.TimeUnit.DAYS.toMillis(1));
		return task;
	}

	private static Task task(long start, long end) {
		Task task = new NormalTask();
		task.getCurrentSchedule().setStart(start);
		task.getCurrentSchedule().setEnd(end);
		return task;
	}

	private static Field field(String id) {
		Field field = new Field();
		field.setId(id);
		return field;
	}

	private static final class TestScaledComponent extends JPanel implements ScaledComponent {
		private static final long serialVersionUID = 1L;
		private CoordinatesConverter coord;

		@Override
		public void setCoord(CoordinatesConverter coordinates) {
			coord = coordinates;
		}

		@Override
		public CoordinatesConverter getCoord() {
			return coord;
		}
	}

	private record ZoomFixture(ScaledScrollPane pane, CoordinatesConverter coord, Task first, Task second,
			DataFactoryUndoController undo, boolean canUndoBefore, long firstStart, long secondEnd) {
	}
}

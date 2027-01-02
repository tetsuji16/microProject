/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.JTabbedPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.calendar.WorkingHours;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.CriticalChainTrend;
import com.microproject.schedule.ccpm.FrozenCalendar;
import com.microproject.schedule.ccpm.PlanGenerations;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.undo.DataFactoryUndoController;

class CriticalChainTrendViewsTest {
	/** One working day of the application's duration unit; the fixture calendar works that long every day. */
	private static final long UNIT = CalendarOption.getInstance().getMillisPerDay();
	private static final long START = Instant.parse("2030-06-03T00:00:00Z").toEpochMilli();

	/** The end of the n-th working day, so each completion falls on its own date. */
	private static long at(int day) {
		return day == 0 ? START : START + (day - 1) * 86_400_000L + UNIT;
	}

	@Test
	void allThreeViewsShowTheSameConsumptionAndRecovery() throws Exception {
		Project project = project();
		SwingUtilities.invokeAndWait(() -> {
			var views = new CriticalChainTrendViews(project, new JPanel());
			views.reload(null);
			showPlanViews(views);
			for (String view : List.of("fever", "date", "task")) {
				JTable table = (JTable) find(views, "ccpm.trend." + view + ".table");
				List<String> rates = new ArrayList<>();
				for (int row = 0; row < 5; row++) rates.add((String) table.getValueAt(row, 6));
				assertEquals(List.of("0%", "20%", "40%", "60%", "20%"), rates, view);
				assertEquals("-2 d", table.getValueAt(4, 5), view);
				assertEquals("4 d", table.getValueAt(4, 4), view);
			}
			JTable dates = (JTable) find(views, "ccpm.trend.date.table");
			assertEquals(7, dates.getRowCount(), "an observation and a retraction follow the reconstruction");
			assertTrue(dates.getValueAt(6, 7).toString().contains("wrong day"));
		});
	}

	@Test
	void byDateInDaysPlotsTheRemainingBuffer() throws Exception {
		Project project = project();
		SwingUtilities.invokeAndWait(() -> {
			var views = new CriticalChainTrendViews(project, new JPanel());
			views.reload(null);
			showPlanViews(views);
			var chart = (CriticalChainTrendChart) find(views, "ccpm.trend.date");
			((JComboBox<?>) find(views, "ccpm.trend.unit")).setSelectedIndex(1);
			chart.setSize(600, 300);
			var trend = com.microproject.schedule.ccpm.CriticalChainTrend.of(project,
				com.microproject.schedule.ccpm.CriticalChainTrend.generations(project).getFirst().id(), null,
				Instant.now(), UNIT, java.time.ZoneId.systemDefault());

			assertEquals(List.of(5D, 4D, 3D, 2D, 4D), trend.reconstructed().stream().map(chart::value).toList());
			for (var sample : trend.reconstructed())
				assertTrue(chart.pointFor(sample) != null, "every day value is drawn");
			assertTrue(chart.pointFor(trend.reconstructed().get(3)).y > chart.pointFor(trend.reconstructed().get(4)).y,
				"recovered days raise the line");
		});
	}

	@Test
	void aMissingMeasurementLeavesAGapAndShowsItsReason() throws Exception {
		Project project = project();
		var archive = PlanGenerations.read(project).archived().getFirst();
		var actuals = new LinkedHashMap<>(archive.actuals());
		actuals.put(3L, new PlanGenerations.Actual(at(9), at(5)));
		new PlanGenerations(null, List.of(new PlanGenerations.Archive(archive.plan(), actuals, List.of(), List.of())))
			.restore(project);
		SwingUtilities.invokeAndWait(() -> {
			var views = new CriticalChainTrendViews(project, new JPanel());
			views.reload(null);
			showPlanViews(views);
			var chart = (CriticalChainTrendChart) find(views, "ccpm.trend.date");
			chart.setSize(600, 300);
			var trend = com.microproject.schedule.ccpm.CriticalChainTrend.of(project, archive.plan().id(), null,
				Instant.now(), UNIT, java.time.ZoneId.systemDefault());
			var measured = trend.reconstructed().get(1);
			var missing = trend.reconstructed().get(2);

			assertTrue(chart.pointFor(measured) != null);
			assertTrue(chart.pointFor(missing) == null, "a missing value has no mark");
			assertTrue(trend.buckets(com.microproject.schedule.ccpm.CriticalChainTrend.Period.DAY,
				java.time.DayOfWeek.MONDAY).getLast().value().ratePercent() == null, "the step series stops");
			JTable table = (JTable) find(views, "ccpm.trend.date.table");
			assertEquals("—", table.getValueAt(2, 6));
			String expected = java.text.MessageFormat.format(CcpmTrendStrings.text("note.missing"),
				CcpmTrendStrings.text("missing.INVALID_ACTUAL_DATES") + " (#3)");
			assertEquals(expected, table.getValueAt(2, 7));
		});
	}

	@Test
	void everyMissingCauseHasTextInEveryLanguage() {
		for (String suffix : List.of("", "_ja", "_de")) {
			var stream = getClass().getResourceAsStream("CcpmTrend" + suffix + ".properties");
			var properties = new java.util.Properties();
			try (var reader = new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8)) {
				properties.load(reader);
			} catch (java.io.IOException failure) {
				throw new java.io.UncheckedIOException(failure);
			}
			for (var reason : com.microproject.schedule.ccpm.CriticalChainReplay.Reason.values())
				assertTrue(properties.containsKey("missing." + reason.name()), suffix + " " + reason);
		}
	}

	@Test
	void selectionReportsStableTaskIdsAndShowingViewsChangesNothing() throws Exception {
		Project project = project();
		long revision = project.getMutationState().revision();
		boolean dirty = project.needsSaving();
		boolean undo = project.getUndoController().canUndo();
		SwingUtilities.invokeAndWait(() -> {
			var views = new CriticalChainTrendViews(project, new JPanel());
			views.reload(null);
			var tabs = (JTabbedPane) find(views, "ccpm.trend.tabs");
			assertTrue(views.showingRecorded());
			for (int tab = 1; tab < 4; tab++) tabs.setSelectedIndex(tab);
			assertFalse(views.showingRecorded());
			var chart = (CriticalChainTrendChart) find(views, "ccpm.trend.task");
			chart.setSize(560, 240);
			var key = KeyStroke.getKeyStroke(KeyEvent.VK_END, 0);
			chart.getActionMap().get(chart.getInputMap().get(key))
				.actionPerformed(new ActionEvent(chart, ActionEvent.ACTION_PERFORMED, "end"));
			JTable table = (JTable) find(views, "ccpm.trend.task.table");
			assertEquals(4, table.getSelectedRow(), "the table follows the keyboard selection");
			assertEquals(List.of(5L), chart.selected().taskIds());
			assertTrue(chart.getAccessibleContext().getAccessibleDescription().contains("-2 d"));
			table.setRowSelectionInterval(0, 0);
			assertEquals(List.of(1L), chart.selected().taskIds());
			for (String name : List.of("fever", "date", "task")) paint((CriticalChainTrendChart) find(views,
				"ccpm.trend." + name));
			((JComboBox<?>) find(views, "ccpm.trend.unit")).setSelectedIndex(1);
			((JComboBox<?>) find(views, "ccpm.trend.period")).setSelectedIndex(2);
			paint((CriticalChainTrendChart) find(views, "ccpm.trend.date"));

			PrivacyDisplayMode.toggle(project);
			try {
				views.refreshPrivacyDisplay();
				assertFalse(table.getValueAt(0, 1).toString().contains("Secret"));
			} finally {
				PrivacyDisplayMode.toggle(project);
			}
		});
		assertEquals(revision, project.getMutationState().revision());
		assertEquals(dirty, project.needsSaving());
		assertEquals(undo, project.getUndoController().canUndo());
	}

	@Test
	void planViewsAreReplayedOnlyWhenOneIsShownAndKeepTheSelectionOnReload() throws Exception {
		Project project = project();
		SwingUtilities.invokeAndWait(() -> {
			var views = new CriticalChainTrendViews(project, new JPanel());
			views.reload(null);
			JTable table = (JTable) find(views, "ccpm.trend.date.table");
			assertEquals(0, table.getRowCount(), "nothing is replayed behind the recorded chart");

			var tabs = (JTabbedPane) find(views, "ccpm.trend.tabs");
			tabs.setSelectedIndex(2);
			assertEquals(7, table.getRowCount());
			table.setRowSelectionInterval(2, 2);

			var history = new com.microproject.schedule.ccpm.CriticalChainBufferHistoryService();
			history.record(project, new CriticalChainBufferHistory.Point(Instant.ofEpochMilli(at(14)), "a", "a",
				50D, 20D, "GREEN", "later"));
			views.reload(null);
			assertEquals(2, tabs.getSelectedIndex());
			assertEquals(2, table.getSelectedRow());
		});
	}

	@Test
	void anObservationRetractedAfterReplanningIsRetractedOnceInItsGeneration() throws Exception {
		Project project = project();
		var generation = PlanGenerations.read(project).archived().getFirst();
		var observation = generation.observations().getFirst();
		var history = new com.microproject.schedule.ccpm.CriticalChainBufferHistoryService();
		assertTrue(history.record(project, observation).changed());
		assertTrue(history.retract(project, observation.observationId(), "entered twice", "a", "a").changed());

		var trend = CriticalChainTrend.of(project, generation.plan().id(), null, Instant.now(), UNIT,
			java.time.ZoneId.systemDefault());

		assertTrue(trend.observations().stream().noneMatch(sample -> sample.basis() == CriticalChainTrend.Basis.OBSERVED));
		assertEquals(1, trend.observations().stream().filter(sample -> "entered twice".equals(sample.retractionReason())).count());
		assertEquals(2, trend.observations().size(), "the retraction made before re-planning stays");
		assertEquals(1, PlanGenerations.read(project).archived().getFirst().observations().size(), "storage is unchanged");
	}

	@Test
	void linesBreakAtAMissingMeasurement() throws Exception {
		Project project = project();
		var archive = PlanGenerations.read(project).archived().getFirst();
		var actuals = new LinkedHashMap<>(archive.actuals());
		// Only the third completion cannot be measured; the fourth and fifth can again.
		actuals.put(3L, new PlanGenerations.Actual(at(6), at(5)));
		new PlanGenerations(null, List.of(new PlanGenerations.Archive(archive.plan(), actuals, List.of(), List.of())))
			.restore(project);
		SwingUtilities.invokeAndWait(() -> {
			var views = new CriticalChainTrendViews(project, new JPanel());
			views.reload(null);
			showPlanViews(views);
			var chart = (CriticalChainTrendChart) find(views, "ccpm.trend.fever");
			chart.setSize(600, 300);
			var trend = CriticalChainTrend.of(project, archive.plan().id(), null, Instant.now(), UNIT,
				java.time.ZoneId.systemDefault());
			var points = trend.reconstructed();
			long measuredPairs = java.util.stream.IntStream.range(1, points.size())
				.filter(i -> points.get(i - 1).ratePercent() != null && points.get(i).ratePercent() != null).count();

			assertTrue(points.stream().anyMatch(sample -> sample.ratePercent() == null));
			assertEquals(measuredPairs, chart.lines(600, 300).size());
		});
	}

	@Test
	void aForecastEarlyInTheLastCompletionsMonthKeepsItsDashedLine() throws Exception {
		Project project = project();
		SwingUtilities.invokeAndWait(() -> {
			var archive = PlanGenerations.read(project).archived().getFirst();
			new PlanGenerations(archive.plan(), List.of()).restore(project);
			var buffer = new CriticalChainService.Buffer(5 * UNIT, 6 * UNIT, 0L, 1.2D,
				CriticalChainService.BufferStatus.RED);
			var source = CriticalChainTrend.of(project, archive.plan().id(), null, Instant.now(), UNIT,
				java.time.ZoneOffset.UTC);
			assertTrue(source != null);
			var chart = new CriticalChainTrendChart(CriticalChainTrendChart.Mode.DATE, sample -> "", sample -> "",
				String::valueOf, String::valueOf);
			var completion = sample(at(2), CriticalChainTrend.Basis.RECONSTRUCTED, 0L);
			var forecast = sample(at(3), CriticalChainTrend.Basis.FORECAST, UNIT);
			var trend = new CriticalChainTrend(source.generation(), source.baselineId(), buffer.plannedMillis(), UNIT,
				List.of(completion), forecast, List.of(), Map.of(), null);
			chart.show(trend, trend.buckets(CriticalChainTrend.Period.MONTH, java.time.DayOfWeek.MONDAY), false);

			var lines = chart.lines(600, 300);
			assertEquals(1, lines.size());
			assertTrue(lines.getFirst().from().x < lines.getFirst().to().x);
		});
	}

	@Test
	void anOverrunIsWrittenInTheCompletionRow() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var chart = new CriticalChainTrendChart(CriticalChainTrendChart.Mode.TASK, sample -> "", sample -> "",
				String::valueOf, millis -> millis / UNIT + " d");

			assertEquals("! " + java.text.MessageFormat.format(CcpmTrendStrings.text("note.overrun"), "2 d"),
				chart.overrunText(sample(at(1), CriticalChainTrend.Basis.RECONSTRUCTED, 2 * UNIT)));
			assertEquals(null, chart.overrunText(sample(at(1), CriticalChainTrend.Basis.RECONSTRUCTED, 0L)));
		});
	}

	@Test
	void onlyAnExplicitActionOpensTheTasksAndObservationsSayWhyTheyCannot() throws Exception {
		Project project = project();
		SwingUtilities.invokeAndWait(() -> {
			var views = new CriticalChainTrendViews(project, new JPanel());
			views.reload(null);
			List<Map<Long,String>> opened = new ArrayList<>();
			views.setTaskActivationListener(opened::add);
			var tabs = (JTabbedPane) find(views, "ccpm.trend.tabs");
			var show = (javax.swing.JButton) find(views, "ccpm.trend.show");
			assertFalse(show.getParent().isVisible(), "the recorded chart has its own list");
			tabs.setSelectedIndex(2);
			assertFalse(show.isEnabled());
			JTable table = (JTable) find(views, "ccpm.trend.date.table");
			table.setRowSelectionInterval(1, 1);
			assertTrue(opened.isEmpty(), "selecting must not move the task sheet");
			assertTrue(show.isEnabled());
			show.doClick(0);
			assertEquals(List.of(Map.of(2L, "Secret 2")), opened);
			table.getActionMap().get(table.getInputMap().get(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0)))
				.actionPerformed(new ActionEvent(table, ActionEvent.ACTION_PERFORMED, "enter"));
			assertEquals(2, opened.size());
			// The last rows are a manual observation and its retraction.
			table.setRowSelectionInterval(table.getRowCount() - 1, table.getRowCount() - 1);
			assertFalse(show.isEnabled());
			assertEquals(CcpmTrendStrings.text("show.observed"), ((javax.swing.JLabel) find(views, "ccpm.trend.show.reason")).getText());
		});
	}

	@Test
	void aDoubleClickOnEmptySpaceDoesNotOpenThePreviouslySelectedPoint() throws Exception {
		Project project = project();
		SwingUtilities.invokeAndWait(() -> {
			var views = new CriticalChainTrendViews(project, new JPanel());
			views.reload(null);
			List<Map<Long,String>> opened = new ArrayList<>();
			views.setTaskActivationListener(opened::add);
			((JTabbedPane) find(views, "ccpm.trend.tabs")).setSelectedIndex(2);
			var chart = (CriticalChainTrendChart) find(views, "ccpm.trend.date");
			chart.setSize(600, 300);
			JTable table = (JTable) find(views, "ccpm.trend.date.table");
			table.setSize(600, 300);
			table.setRowSelectionInterval(1, 1);
			doubleClick(chart, 1, 1);
			doubleClick(table, 5, table.getHeight() - 2);
			assertEquals(List.of(), opened);
			var point = chart.pointFor(chart.selected());
			doubleClick(chart, point.x, point.y);
			assertEquals(List.of(Map.of(2L, "Secret 2")), opened);
		});
	}

	private static void doubleClick(Component target, int x, int y) {
		for (int id : new int[] {java.awt.event.MouseEvent.MOUSE_PRESSED, java.awt.event.MouseEvent.MOUSE_CLICKED})
			target.dispatchEvent(new java.awt.event.MouseEvent(target, id, 0L, 0, x, y, 2, false,
				java.awt.event.MouseEvent.BUTTON1));
	}

	private static CriticalChainTrend.Sample sample(long time, CriticalChainTrend.Basis basis, long overrun) {
		return new CriticalChainTrend.Sample(Instant.ofEpochMilli(time), List.of(), basis, 50D, UNIT, 4 * UNIT,
			overrun, 0L, 20D, false, null, null);
	}

	private static void showPlanViews(CriticalChainTrendViews views) {
		((JTabbedPane) find(views, "ccpm.trend.tabs")).setSelectedIndex(1);
	}

	private static void paint(CriticalChainTrendChart chart) {
		chart.setSize(600, 300);
		var graphics = new BufferedImage(600, 300, BufferedImage.TYPE_INT_RGB).createGraphics();
		chart.paint(graphics);
		graphics.dispose();
	}

	private static Component find(Container parent, String name) {
		for (Component child : parent.getComponents()) {
			if (name.equals(child.getName())) return child;
			if (child instanceof Container nested) {
				Component found = find(nested, name);
				if (found != null) return found;
			}
		}
		return null;
	}

	/** A five-day buffer consumed 0, 1, 2, 3 and then 1 day, as an archived generation. */
	private static Project project() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("ccpm-trend", undo), undo);
		project.initialize(false, false);
		for (int index = 1; index <= 5; index++) project.createScriptedTask().setName("Secret " + index);

		WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
		WorkingHours hours = new WorkingHours();
		hours.setInterval(0, WorkingHours.hourTime(0), WorkingHours.hourTime(8));
		WorkDay day = new WorkDay();
		day.setWorkingHours(hours);
		calendar.setWeekDays(day);
		calendar.setWeekends(day);
		var frozen = FrozenCalendar.capture(calendar);

		Map<Long, PlanGenerations.Activity> activities = new LinkedHashMap<>();
		Map<Long, PlanGenerations.Actual> actuals = new LinkedHashMap<>();
		int[] finishes = {1, 3, 5, 7, 10};
		for (long id = 1; id <= 5; id++) {
			long duration = id == 5 ? 5 * UNIT : UNIT;
			long start = START + (id - 1) * 86_400_000L;
			activities.put(id, new PlanGenerations.Activity(id, "Secret " + id, start, at(id == 5 ? 9 : (int) id), duration,
				0, 0, 0, frozen, id == 1 ? List.of()
					: List.of(new PlanGenerations.Link(id - 1, DependencyType.Kind.FS.code(), 0)), List.of()));
			actuals.put(id, new PlanGenerations.Actual(at((int) id - 1), at(finishes[(int) id - 1])));
		}
		var baseline = new CriticalChainService.Baseline(at(9), 5 * UNIT, 0.5D, List.of(1L, 2L, 3L, 4L),
			Map.of(), Map.of());
		var plan = new PlanGenerations.Plan(UUID.randomUUID(), baseline, frozen, activities, Set.of());
		var observation = new CriticalChainBufferHistory.Point(Instant.ofEpochMilli(at(12)), "a", "a",
			40D, 40D, "GREEN", baseline.id());
		var retraction = new CriticalChainBufferHistory.Retraction(UUID.randomUUID(),
			Instant.ofEpochMilli(at(13)), "a", "a", "wrong day");
		new PlanGenerations(null, List.of(new PlanGenerations.Archive(plan, actuals, List.of(observation),
			List.of(retraction)))).restore(project);
		return project;
	}
}

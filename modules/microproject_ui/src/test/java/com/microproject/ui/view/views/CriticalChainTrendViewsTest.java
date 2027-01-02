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
import com.microproject.schedule.ccpm.FrozenCalendar;
import com.microproject.schedule.ccpm.PlanGenerations;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.undo.DataFactoryUndoController;

class CriticalChainTrendViewsTest {
	/** One working day of the application's duration unit; the fixture calendar never stops. */
	private static final long UNIT = CalendarOption.getInstance().getMillisPerDay();
	private static final long START = Instant.parse("2030-06-03T00:00:00Z").toEpochMilli();

	@Test
	void allThreeViewsShowTheSameConsumptionAndRecovery() throws Exception {
		Project project = project();
		SwingUtilities.invokeAndWait(() -> {
			var views = new CriticalChainTrendViews(project, new JPanel());
			views.reload(null);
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
	void selectionReportsStableTaskIdsAndShowingViewsChangesNothing() throws Exception {
		Project project = project();
		long revision = project.getMutationState().revision();
		boolean dirty = project.needsSaving();
		boolean undo = project.getUndoController().canUndo();
		SwingUtilities.invokeAndWait(() -> {
			var views = new CriticalChainTrendViews(project, new JPanel());
			views.reload(null);
			List<List<Long>> selections = new ArrayList<>();
			views.setTaskSelectionListener(selections::add);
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
			assertEquals(List.of(List.of(5L)), selections);
			assertTrue(chart.getAccessibleContext().getAccessibleDescription().contains("-2 d"));
			table.setRowSelectionInterval(0, 0);
			assertEquals(List.of(1L), selections.getLast());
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
		hours.setInterval(0, WorkingHours.hourTime(0), WorkingHours.hourTime(0));
		WorkDay day = new WorkDay();
		day.setWorkingHours(hours);
		calendar.setWeekDays(day);
		calendar.setWeekends(day);
		var frozen = FrozenCalendar.capture(calendar);

		Map<Long, PlanGenerations.Activity> activities = new LinkedHashMap<>();
		Map<Long, PlanGenerations.Actual> actuals = new LinkedHashMap<>();
		long[] finishes = {1, 3, 5, 7, 10};
		long start = START;
		for (long id = 1; id <= 5; id++) {
			long duration = id == 5 ? 5 * UNIT : UNIT;
			activities.put(id, new PlanGenerations.Activity(id, "Secret " + id, start, start + duration, duration,
				0, 0, 0, frozen, id == 1 ? List.of()
					: List.of(new PlanGenerations.Link(id - 1, DependencyType.Kind.FS.code(), 0)), List.of()));
			actuals.put(id, new PlanGenerations.Actual(START + (id - 1) * UNIT, START + finishes[(int) id - 1] * UNIT));
			start += duration;
		}
		var baseline = new CriticalChainService.Baseline(start, 5 * UNIT, 0.5D, List.of(1L, 2L, 3L, 4L),
			Map.of(), Map.of());
		var plan = new PlanGenerations.Plan(UUID.randomUUID(), baseline, frozen, activities, Set.of());
		var observation = new CriticalChainBufferHistory.Point(Instant.ofEpochMilli(START + 12 * UNIT), "a", "a",
			40D, 40D, "GREEN", baseline.id());
		var retraction = new CriticalChainBufferHistory.Retraction(UUID.randomUUID(),
			Instant.ofEpochMilli(START + 13 * UNIT), "a", "a", "wrong day");
		new PlanGenerations(null, List.of(new PlanGenerations.Archive(plan, actuals, List.of(observation),
			List.of(retraction)))).restore(project);
		return project;
	}
}

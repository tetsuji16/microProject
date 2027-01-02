/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.view.views.CcpmCompletion;

class CcpmManagementTest {
	@Test
	void standardCalendarCompletionMatchesTypingTheSameDate() throws Exception {
		try (var fx = new HeadlessDocumentFixture("One")) {
			var task = fx.tasks.getFirst();
			fx.select(task);
			var sheet = fx.sheet();
			HeadlessDocumentFixture.onEdt(() -> {
				assertTrue(fx.frame.activateView(MenuActionConstants.ACTION_CCPM_MANAGEMENT));
				var model = (com.microproject.ui.view.spreadsheet.SpreadSheetModel) sheet.getModel();
				int column = java.util.stream.IntStream.range(1, model.getColumnCount())
					.filter(i -> model.getFieldInColumn(i) != null
						&& "Field.actualFinish".equals(model.getFieldInColumn(i).getId()))
					.findFirst().orElseThrow();
				var today = LocalDate.now().atTime(17, 0).toInstant(ZoneOffset.UTC);
				model.setValueAt(java.util.Date.from(today), sheet.convertRowIndexToModel(sheet.getSelectedRow()), column);
			});
			long typed = task.getActualFinish();
			assertTrue(typed > 0L);
			fx.undo();
			assertEquals(0L, task.getActualFinish());
			fx.select(task);
			HeadlessDocumentFixture.onEdt(() -> assertTrue(CcpmCompletion.today(sheet)));
			assertEquals(typed, task.getActualFinish());
			fx.undo();
			assertEquals(0L, task.getActualFinish());
		}
	}
	@Test
	void oneLeafCanBeCompletedUndoneAndCorrectedWithoutResourceOrPredecessor() throws Exception {
		try (var fx = new HeadlessDocumentFixture("One")) {
			var task = fx.tasks.getFirst();
			// A fresh project otherwise schedules weekend work on the next Monday.
			var calendar = com.microproject.model.calendar.WorkingCalendar.getStandardBasedInstance();
			calendar.setWeekends(calendar.getDerivedWeekDay(java.util.Calendar.WEDNESDAY));
			fx.project.setWorkCalendar(calendar);
			fx.project.setStartDate(LocalDate.now().atTime(8, 0).toInstant(ZoneOffset.UTC).toEpochMilli());
			fx.project.recalculate();
			fx.select(task);
			var sheet = fx.sheet();
			var before = sheet.getFieldArray().stream().map(field -> field.getId()).toList();
			boolean dirty = fx.project.needsSaving();
			HeadlessDocumentFixture.onEdt(() -> {
				assertTrue(fx.frame.activateView(MenuActionConstants.ACTION_CCPM_MANAGEMENT));
				assertEquals(before, fx.frame.getGanttView().documentTaskLayout().stream().map(field -> field.getId()).toList());
				assertEquals(dirty, fx.project.needsSaving());
				assertEquals(0L, task.getActualFinish());
				assertTrue(CcpmCompletion.today(sheet));
				assertEquals(LocalDate.now(), Instant.ofEpochMilli(task.getActualFinish()).atZone(ZoneOffset.UTC).toLocalDate());
				assertFalse(CcpmCompletion.today(sheet));
			});
			fx.undo();
			assertEquals(0L, task.getActualFinish());
			fx.redo();
			assertTrue(task.getActualFinish() > 0L);
			fx.undo();
			HeadlessDocumentFixture.onEdt(() -> {
				fx.frame.activateTaskSheetView();
				assertEquals(before, sheet.getFieldArray().stream().map(field -> field.getId()).toList());
				assertEquals(task, sheet.getNodeAtViewRow(sheet.getSelectedRow()).getImpl());
			});
		}
	}

	/** The comparison polls the document while it is shown; a closed document must not be kept alive by it. */
	@Test
	void closingTheDocumentStopsAnOpenLevelingComparison() throws Exception {
		var timer = new javax.swing.Timer[1];
		try (var fx = new HeadlessDocumentFixture("One", "Two")) {
			HeadlessDocumentFixture.onEdt(() -> {
				assertTrue(fx.frame.activateView(MenuActionConstants.ACTION_CCPM_MANAGEMENT));
				var view = fx.frame.getGanttView();
				var panel = (com.microproject.ui.dialog.CcpmLevelingPanel) field(view, "ccpmComparison");
				panel.preview();
				timer[0] = (javax.swing.Timer) field(panel, "watch");
				assertTrue(timer[0].isRunning());
				view.cleanUp();
				assertFalse(timer[0].isRunning());
			});
		}
	}

	private static Object field(Object owner, String name) {
		try {
			var field = owner.getClass().getDeclaredField(name);
			field.setAccessible(true);
			return field.get(owner);
		} catch (ReflectiveOperationException failure) {
			throw new AssertionError(failure);
		}
	}

	@Test
	void readOnlyProjectAndAmbiguousSelectionCannotBeCompleted() throws Exception {
		try (var fx = new HeadlessDocumentFixture("One", "Two")) {
			HeadlessDocumentFixture.onEdt(() -> assertTrue(fx.frame.activateView(MenuActionConstants.ACTION_CCPM_MANAGEMENT)));
			fx.select(fx.tasks.getFirst(), fx.tasks.getLast());
			HeadlessDocumentFixture.onEdt(() -> assertFalse(CcpmCompletion.today(fx.sheet())));
			fx.select(fx.tasks.getLast());
			HeadlessDocumentFixture.onEdt(() -> {
				fx.project.setReadOnly(true);
				assertFalse(CcpmCompletion.today(fx.sheet()));
				assertTrue(fx.tasks.stream().allMatch(task -> task.getActualFinish() == 0L));
			});
		}
	}

	@Test
	void filteringAndDetailedColumnsLeaveTheOrdinarySheetIntact() throws Exception {
		var prefs = java.util.prefs.Preferences.userNodeForPackage(com.microproject.ui.view.views.GanttView.class);
		String key = "ccpm.management.columns";
		String saved = prefs.get(key, null);
		try (var fx = new HeadlessDocumentFixture("First", "Second")) {
			prefs.put(key, "Field.actualStart,Field.percentComplete,Field.remainingDuration,Field.ccpmBufferPercent");
			fx.select(fx.task(0));
			var sheet = fx.sheet();
			var original = sheet.getFieldArray().stream().map(field -> field.getId()).toList();
			HeadlessDocumentFixture.onEdt(() -> {
				assertTrue(fx.frame.activateView(MenuActionConstants.ACTION_CCPM_MANAGEMENT));
				var ids = sheet.getFieldArray().stream().map(field -> field.getId()).toList();
				assertTrue(ids.containsAll(java.util.List.of("Field.actualStart", "Field.percentComplete",
					"Field.remainingDuration", "Field.ccpmBufferPercent")));
				assertFalse(sheet.getModel().isCellEditable(0, ids.indexOf("Field.ccpmBufferPercent")));
				assertTrue(CcpmCompletion.today(sheet));
			});
			HeadlessDocumentFixture.onEdt(() -> {
				var snapshot = com.microproject.schedule.ccpm.CriticalChainManagementSnapshot.current(fx.project);
				assertEquals(1, snapshot.summary().completedTaskCount());
				sheet.setCcpmTaskFilterMode(com.microproject.ui.view.spreadsheet.CcpmTaskFilterMode.UNFINISHED, snapshot);
				assertEquals(fx.task(1), sheet.getNodeAtViewRow(0).getImpl());
				sheet.setCcpmTaskFilterMode(com.microproject.ui.view.spreadsheet.CcpmTaskFilterMode.ALL, null);
				assertEquals(fx.task(0), sheet.getNodeAtViewRow(0).getImpl());
				fx.frame.activateTaskSheetView();
				assertEquals(original, sheet.getFieldArray().stream().map(field -> field.getId()).toList());
			});
		} finally {
			if (saved == null) prefs.remove(key);
			else prefs.put(key, saved);
		}
	}
}

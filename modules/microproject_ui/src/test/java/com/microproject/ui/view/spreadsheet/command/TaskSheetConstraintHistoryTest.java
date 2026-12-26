/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.view.spreadsheet.command;

import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.Set;
import javax.swing.SwingUtilities;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectTaskKey;
import com.microproject.model.task.Task;
import com.microproject.schedule.ConstraintType;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.undo.UndoEditTargets;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ProjectionRowKey;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.view.configuration.SpreadSheetCategories;

class TaskSheetConstraintHistoryTest {
	private static final long HOUR = 3_600_000L;
	private static long time(int day, int hour) {
		return LocalDateTime.of(2030, 6, day, hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli();
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void sheetConstraintEditRestoresExactPairAndDependentDatesThroughHistoryAndMpo(boolean clearDate) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			try {
				var undo = new DataFactoryUndoController();
				var project = Project.createProject(ResourcePool.createRourcePool("constraint-sheet", undo), undo);
				project.initialize(false, false);
				Project.activateCalendarOption(project);
				project.setStartDate(time(3,8));
				project.setStartConstraint(time(3,8));
				var a = project.createScriptedTask();
				a.setName("Constrained");
				a.setDuration(Duration.setAsDays(8 * HOUR));
				var b = project.createScriptedTask();
				b.setName("Successor");
				b.setDuration(Duration.setAsDays(8 * HOUR));
				var c = project.createScriptedTask();
				c.setName("Unrelated");
				c.setDuration(Duration.setAsDays(8 * HOUR));
				a.setScheduleConstraint(ConstraintType.Kind.SNET, time(5,8));
				c.setScheduleConstraint(ConstraintType.Kind.SNET, time(7,8));
				DependencyService.getInstance().newDependency(a,b,DependencyType.Kind.FS,0L,this);
				project.recalculate();
				undo.clear();
				var cache = NodeModelCacheFactory.getInstance().createFilteredCache(
					NodeModelCacheFactory.createTaskNodeModelCache(project,project.getTaskModel()), "constraint-sheet",null);
				cache.update();
				var sheet = new SpreadSheet();
				sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
				SpreadSheetUtils.setFieldsAndContext(sheet,cache,SpreadSheetCategories.taskSpreadsheetCategory,
					"Spreadsheet.Task.constraintDates",true);
				var model = (SpreadSheetModel)sheet.getModel();
				var field = Configuration.getFieldFromId(clearDate ? "Field.constraintDate" : "Field.constraintType");
				int row = cache.getVisibleNodes().getProjectionIndex().rowForKey(
					new ProjectionRowKey.TaskRow(ProjectTaskKey.from(a).orElseThrow(),0));
				int column = model.getModelColumnForField(field);
				assertTrue(row >= 0 && column > 0);
				assertTrue(model.isCellEditable(row,column));
				long[] old = state(a,b,c);
				assertEquals(time(5,8),a.getStart());
				assertEquals(time(6,8),b.getStart());
				assertEquals(time(7,8),c.getStart());
				model.setValueAt(model.getValueAt(row,column),row,column);
				assertFalse(undo.canUndo(),"the same value does not create history");
				markClean(project,a,b,c);
				long revision = project.getMutationState().revision();
				assertThrows(RuntimeException.class, () -> model.setValueAt("invalid-constraint-value",row,column));
				assertArrayEquals(old,state(a,b,c),"invalid input leaves the constraint and schedule untouched");
				assertFalse(project.isGroupDirty());
				assertFalse(undo.canUndo());
				assertEquals(revision,project.getMutationState().revision());
				model.setValueAt(clearDate ? new Date(0L) : field.getOptions(a)[ConstraintType.Kind.ASAP.code()],row,column);
				long[] changed = state(a,b,c);
				assertEquals(ConstraintType.Kind.ASAP,a.getConstraintTypeKind());
				assertEquals(0L,a.getConstraintDate());
				assertEquals(time(3,8),a.getStart());
				assertEquals(time(4,8),b.getStart());
				assertEquals(time(7,8),c.getStart());
				assertTrue(undo.canUndo());
				assertEquals(Set.of(a),UndoEditTargets.tasksOf(undo.nextEdit(true)));
				markClean(project,a,b,c);
				undo.undo();
				assertTrue(project.isGroupDirty(), "Undo after save must mark the document dirty");
				assertTrue(a.isDirty(), "Undo changes the authored task");
				assertArrayEquals(old,state(a,b,c),"Undo restores the type/date pair and scheduler consequence");
				assertFalse(undo.canUndo());
				assertTrue(undo.canRedo());
				assertSaved(project,a,b,c,old);
				Project.activateCalendarOption(project);
				markClean(project,a,b,c);
				undo.redo();
				assertTrue(project.isGroupDirty(), "Redo after save must mark the document dirty");
				assertTrue(a.isDirty(), "Redo changes the authored task");
				assertArrayEquals(changed,state(a,b,c));
				assertSaved(project,a,b,c,changed);
			} catch (Exception e) { throw new AssertionError(e); }
		});
	}

	@ParameterizedTest
	@CsvSource({
		"ASAP,false,false", "ALAP,false,false", "MSO,false,false", "MFO,false,false",
		"SNET,false,false", "SNLT,false,false", "FNET,false,false", "FNLT,false,false",
		"SNET,true,false", "SNET,false,true"
	})
	void allKindsAndRepresentativeManualHolidayRoutesPreserveTheAuthoredPair(
			ConstraintType.Kind originalKind, boolean manual, boolean holiday) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			try {
				var undo = new DataFactoryUndoController();
				var project = Project.createProject(ResourcePool.createRourcePool("constraint-matrix", undo), undo);
				project.initialize(false, false);
				Project.activateCalendarOption(project);
				project.setStartDate(time(3,8));
				project.setStartConstraint(time(3,8));
				if (holiday) {
					var calendar = com.microproject.model.calendar.WorkingCalendar.getStandardBasedInstance();
					calendar.setName("Constraint review holiday");
					calendar.addOrReplaceException(new com.microproject.model.calendar.WorkDay(time(6,0)));
					project.setWorkCalendar(calendar);
				}
				var a = project.createScriptedTask();
				a.setName("Constrained");
				a.setDuration(Duration.setAsDays(8 * HOUR));
				var b = project.createScriptedTask();
				b.setName("Successor");
				b.setDuration(Duration.setAsDays(8 * HOUR));
				var c = project.createScriptedTask();
				c.setName("Unrelated");
				c.setDuration(Duration.setAsDays(8 * HOUR));
				long authoredDate = switch (originalKind) {
					case ASAP, ALAP -> 0L;
					case FNET, FNLT, MFO -> time(5,17);
					default -> time(5,8);
				};
				a.setScheduleConstraint(originalKind,authoredDate);
				c.setScheduleConstraint(ConstraintType.Kind.SNET,time(7,8));
				DependencyService.getInstance().newDependency(a,b,DependencyType.Kind.FS,0L,this);
				project.recalculate();
				if (manual) {
					a.setManuallyScheduled(true);
					a.setScheduleConstraint(originalKind,authoredDate);
					project.recalculate();
				}
				undo.clear();
				var cache = NodeModelCacheFactory.getInstance().createFilteredCache(
					NodeModelCacheFactory.createTaskNodeModelCache(project,project.getTaskModel()),"constraint-matrix",null);
				cache.update();
				var sheet = new SpreadSheet();
				sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
				SpreadSheetUtils.setFieldsAndContext(sheet,cache,SpreadSheetCategories.taskSpreadsheetCategory,
					"Spreadsheet.Task.constraintDates",true);
				var model = (SpreadSheetModel)sheet.getModel();
				var field = Configuration.getFieldFromId("Field.constraintType");
				int row = cache.getVisibleNodes().getProjectionIndex().rowForKey(
					new ProjectionRowKey.TaskRow(ProjectTaskKey.from(a).orElseThrow(),0));
				int column = model.getModelColumnForField(field);
				assertEquals(originalKind,a.getConstraintTypeKind());
				assertEquals(authoredDate,a.getConstraintDate());
				long[] original = state(a,b,c);
				if (holiday) assertEquals(time(7,8),b.getStart(),"FS successor skips the Thursday holiday");
				ConstraintType.Kind editedKind = originalKind == ConstraintType.Kind.ASAP
					? ConstraintType.Kind.SNET : ConstraintType.Kind.ASAP;
				assertTrue(model.isCellEditable(row,column));
				model.setValueAt(field.getOptions(a)[editedKind.code()],row,column);
				assertEquals(editedKind,a.getConstraintTypeKind());
				assertTrue(a.isManuallyScheduled() == manual);
				long[] edited = state(a,b,c);
				assertFalse(java.util.Arrays.equals(original,edited));
				markClean(project,a,b,c);
				undo.undo();
				assertArrayEquals(original,state(a,b,c));
				assertEquals(manual,a.isManuallyScheduled());
				assertTrue(project.isGroupDirty());
				markClean(project,a,b,c);
				undo.redo();
				assertArrayEquals(edited,state(a,b,c));
				assertEquals(manual,a.isManuallyScheduled());
				assertTrue(project.isGroupDirty());
			} catch (Exception e) { throw new AssertionError(e); }
		});
	}

	private static void markClean(Project project, Task... tasks) {
		for (Task task : tasks) task.setDirty(false);
		project.markSaved();
		assertFalse(project.isGroupDirty());
	}

	private static long[] state(Task a,Task b,Task c) {
		return new long[]{a.getConstraintType(),a.getConstraintDate(),a.getStart(),a.getEnd(),
			a.getDurationMillis(),b.getStart(),b.getEnd(),b.getDurationMillis(),c.getStart(),c.getEnd(),
			c.getConstraintType(),c.getConstraintDate(),c.getDurationMillis()};
	}

	private static void assertSaved(Project p,Task a,Task b,Task c,long[] expected) throws Exception {
		var io = new MpoFileImporter();
		var bytes = new ByteArrayOutputStream();
		assertTrue(io.saveProject(p,bytes));
		var reopened = io.loadProject(new ByteArrayInputStream(bytes.toByteArray()));
		Project.activateCalendarOption(reopened);
		// The XML projection may remap task UIDs. Check the complete outline and
		// its names before comparing the schedule of each of the three rows.
		var rows = reopened.getTaskOutlineIterator();
		Task first = rows.next();
		Task second = rows.next();
		Task third = rows.next();
		assertFalse(rows.hasNext());
		assertEquals(a.getName(), first.getName());
		assertEquals(b.getName(), second.getName());
		assertEquals(c.getName(), third.getName());
		assertArrayEquals(expected, state(first, second, third));
	}
}

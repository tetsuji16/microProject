/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.view.spreadsheet.common.transfer;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.Transferable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.calendar.WorkingHours;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

class TaskClipboardCalendarIsolationTest {
	private static final long HOUR = 3_600_000L;
	private static final long WED = Instant.parse("2026-12-16T00:00:00Z").toEpochMilli();
	private static final long THU = WED + 24 * HOUR;
	private static final long FRI = THU + 24 * HOUR;

	@Test
	void actualRowClipboardPreservesPrivateTaskCalendarAndRoundTripsMpo(@TempDir Path directory) throws Exception {
		Project source = project(), destination = project(), other = project();
		WorkingCalendar base = WorkingCalendar.getStandardBasedInstance();
		base.setName("Source base");
		holiday(base, WED);
		WorkingCalendar shift = WorkingCalendar.getInstanceBasedOn(base);
		shift.setName("Shift");
		holiday(shift, THU);
		WorkingCalendar namesake = WorkingCalendar.getStandardBasedInstance();
		namesake.setName("Shift");
		holiday(namesake, FRI);
		NormalTask original = task(source, "Source", shift);
		NormalTask anchor = task(destination, "Anchor", namesake);
		task(other, "Second anchor", null);
		source.getUndoController().clear();
		destination.getUndoController().clear();
		boolean dirty = source.isDirty();

		SwingUtilities.invokeAndWait(() -> {
			var sourceSheet = sheet(source, "copy-source");
			var clipboard = new Clipboard("calendar-copy");
			new NodeListTransferHandler(sourceSheet).exportToClipboard(sourceSheet, clipboard, TransferHandler.COPY);
			paste(destination, clipboard.getContents(null));
			paste(other, clipboard.getContents(null));
			NormalTask copied = find(destination, "Source");
			WorkingCalendar actual = (WorkingCalendar) copied.getTaskCalendar();
			assertNotSame(shift, actual, "the source and pasted task must not alias their calendar");
			assertNotSame(base, actual.getBaseCalendar());
			assertNotSame(namesake, actual);
			assertNotSame(find(other, "Source").getTaskCalendar(), actual);
			assertNotEquals(shift.getUniqueId(), actual.getUniqueId());
			assertNotEquals(namesake.getUniqueId(), actual.getUniqueId());
			assertEquals(0L, work(copied, WED));
			assertEquals(0L, work(copied, THU));
			assertEquals(8 * HOUR, work(copied, FRI));
			assertEquals(0L, work(anchor, FRI));
			assertSame(shift, original.getTaskCalendar());
			assertEquals(dirty, source.isDirty());
			assertFalse(source.getUndoController().canUndo());
			destination.getUndoController().undo();
			assertNull(destination.getTaskModel().search(copied));
			assertFalse(destination.getUndoController().canUndo());
			destination.getUndoController().redo();
			assertSame(actual, find(destination, "Source").getTaskCalendar());
			holiday(shift, FRI);
			assertEquals(0L, work(original, FRI));
			assertEquals(8 * HOUR, work(copied, FRI));
		});

		Path mpo = directory.resolve("clipboard.mpo");
		try (var out = Files.newOutputStream(mpo)) {
			assertTrue(new MpoFileImporter().saveProject(destination, out));
		}
		try (var in = Files.newInputStream(mpo)) {
			Project reopened = new MpoFileImporter().loadProject(in);
			NormalTask copied = find(reopened, "Source"), existing = find(reopened, "Anchor");
			assertEquals(0L, work(copied, WED));
			assertEquals(0L, work(copied, THU));
			assertEquals(8 * HOUR, work(copied, FRI));
			assertEquals(0L, work(existing, FRI));
			assertNotSame(existing.getTaskCalendar(), copied.getTaskCalendar());

			// Current MPO rehydrates derived calendars in the global registry and does
			// not replay transient Swing Undo. Do not route the global definitions
			// into the clipboard-private edit API merely because a task refers to them.
			reopened.getResourcePool().addProject(reopened);
			assertFalse(reopened.getUndoController().canUndo());
			var calendar = (WorkingCalendar) copied.getTaskCalendar();
			var service = com.microproject.model.calendar.CalendarService.getInstance();
			assertTrue(service.getDerivedCalendars().stream().anyMatch(entry -> entry == calendar));
			assertFalse(calendar.getObjectsUsing().contains(copied));
			var staged = calendar.makeScratchCopy();
			holiday(staged, FRI);
			assertFalse(service.commitTaskCalendars(reopened, java.util.Map.of(calendar, staged),
				reopened.getUndoController().getEditSupport()));
			assertEquals(8 * HOUR, work(copied, FRI));
		}
	}

	@Test
	void documentPrivateBaseEditRecalculatesPastedTasksAndUndoUsesLiveMembership() throws Exception {
		Project source = project(), destination = project();
		var base = WorkingCalendar.getStandardBasedInstance();
		var calendar = WorkingCalendar.getInstanceBasedOn(base);
		calendar.setName("Private calendar");
		NormalTask original = task(source, "Copy", calendar);
		task(destination, "Anchor", null);
		destination.getResourcePool().addProject(destination);
		var hours = new WorkingHours();
		hours.setInterval(0, 8 * HOUR, 12 * HOUR);
		hours.setInterval(1, 13 * HOUR, 17 * HOUR);
		SwingUtilities.invokeAndWait(() -> {
			var from = sheet(source, "private-calendar-edit-source");
			var clipboard = new Clipboard("private-calendar-edit");
			new NodeListTransferHandler(from).exportToClipboard(from, clipboard, TransferHandler.COPY);
			paste(destination, clipboard.getContents(null));
			NormalTask pasted = find(destination, "Copy");
			var copiedLeaf = (WorkingCalendar) pasted.getTaskCalendar();
			var copiedBase = (WorkingCalendar) copiedLeaf.getBaseCalendar();
			var service = com.microproject.model.calendar.CalendarService.getInstance();
			var calendarTime = com.microproject.util.DateTime.calendarInstance(2099, java.util.Calendar.OCTOBER, 16);
			calendarTime.set(java.util.Calendar.HOUR_OF_DAY, 8);
			long futureFriday = calendarTime.getTimeInMillis();
			destination.setStart(futureFriday);
			pasted.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.MSO, futureFriday);
			pasted.getCurrentSchedule().setStart(futureFriday);
			pasted.setDuration(16 * HOUR);
			destination.recalculate();
			long oldEnd = pasted.getEnd();
			var stage = copiedBase.makeScratchCopy();
			var saturday = com.microproject.util.DateTime.calendarInstance(2099, java.util.Calendar.OCTOBER, 17);
			// Open Saturday with the same working intervals as Friday.
			WorkDay workingSaturday = new WorkDay(saturday.getTimeInMillis(), saturday.getTimeInMillis(), "Test Saturday");
			workingSaturday.setWorkingHours(hours);
			stage.addOrReplaceException(workingSaturday);
			holiday(stage, FRI);
			long revision = destination.getMutationState().revision();
			long sourceRevision = source.getMutationState().revision();
			assertFalse(service.commitTaskCalendars(destination, java.util.Map.of(copiedBase, copiedBase.makeScratchCopy()),
				destination.getUndoController().getEditSupport()));
			assertEquals(revision, destination.getMutationState().revision());
			assertTrue(service.commitTaskCalendars(destination, java.util.Map.of(copiedBase, stage),
				destination.getUndoController().getEditSupport()));
			assertEquals(revision + 1, destination.getMutationState().revision());
			assertEquals(0L, work(pasted, FRI));
			long newEnd = pasted.getEnd();
			assertEquals(48 * HOUR, oldEnd - newEnd, "a Monday finish moves back to Saturday");
			assertEquals(8 * HOUR, work(original, FRI));
			assertEquals(sourceRevision, source.getMutationState().revision());
			destination.getUndoController().undo();
			assertEquals(8 * HOUR, work(pasted, FRI));
			assertEquals(oldEnd, pasted.getEnd());
			destination.getUndoController().redo();
			assertEquals(0L, work(pasted, FRI));
			assertEquals(newEnd, pasted.getEnd());
			destination.getUndoController().undo();
			destination.getUndoController().undo();
			assertNull(destination.getTaskModel().search(pasted));
			assertFalse(service.commitTaskCalendars(destination, java.util.Map.of(copiedBase, stage), null));
			destination.getUndoController().redo();
			assertSame(pasted, find(destination, "Copy"));
			destination.getResourcePool().removeProject(destination);
			assertFalse(service.commitTaskCalendars(destination, java.util.Map.of(copiedBase, stage), null));
		});
	}
	
	@Test
	void nativeReopenSeparatesXmlResourceCalendarFromSidecarOwnedTaskAndProject(@TempDir Path directory) throws Exception {
		Project original = project();
		WorkingCalendar standard = WorkingCalendar.getStandardBasedInstance();
		standard.setName("Original base");
		WorkingCalendar shared = WorkingCalendar.getInstanceBasedOn(standard);
		shared.setName("Originally shared");
		holiday(shared, FRI);
		original.setWorkCalendar(shared);
		var resource = original.getResourcePool().newResourceInstance();
		resource.setName("Worker");
		resource.setWorkCalendar(shared);
		var task = task(original, "Activity", shared);
		assertSame(resource.getWorkCalendar(), task.getTaskCalendar());
		assertSame(original.getWorkCalendar(), task.getTaskCalendar());
		Path first = directory.resolve("shared-first.mpo"), second = directory.resolve("shared-second.mpo");
		try (var out = Files.newOutputStream(first)) {
			assertTrue(new MpoFileImporter().saveProject(original, out));
		}
		Project once, independent;
		try (var in = Files.newInputStream(first)) {
			once = new MpoFileImporter().loadProject(in);
		}
		try (var in = Files.newInputStream(first)) {
			independent = new MpoFileImporter().loadProject(in);
		}
		try (var out = Files.newOutputStream(second)) {
			assertTrue(new MpoFileImporter().saveProject(once, out));
		}
		assertSharedArchiveCalendars(once);
		assertSharedArchiveCalendars(independent);
		assertNotSame(once.getWorkCalendar(), independent.getWorkCalendar());
		try (var in = Files.newInputStream(second)) {
			assertSharedArchiveCalendars(new MpoFileImporter().loadProject(in));
		}
	}

	private static void assertSharedArchiveCalendars(Project reopened) {
		NormalTask task = find(reopened, "Activity");
		var worker = reopened.getResourcePool().getResourceList().stream()
			.filter(r -> "Worker".equals(r.getName())).findFirst().orElseThrow();
		assertSame(reopened.getWorkCalendar(), task.getTaskCalendar(),
			"task and project resolve with the same archive-local sidecar identity");
		assertNotSame(worker.getWorkCalendar(), task.getTaskCalendar(),
			"resource calendar is restored by MSPDI, separately from the task sidecar");
		assertEquals(0L, work(task, FRI));
		assertEquals(0L, worker.getWorkCalendar().compare(FRI + 17 * HOUR, FRI + 8 * HOUR, false));
	}

	private static void holiday(WorkingCalendar calendar, long date) {
		WorkDay closed = new WorkDay(date, date, "Test holiday");
		closed.setWorkingHours(new WorkingHours());
		calendar.addOrReplaceException(closed);
	}

	private static long work(NormalTask task, long day) {
		return task.getEffectiveWorkCalendar().compare(day + 17 * HOUR, day + 8 * HOUR, false);
	}

	private static Project project() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("calendar-copy", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		return project;
	}

	private static NormalTask task(Project project, String name, WorkingCalendar calendar) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		task.setWorkCalendar(calendar);
		return task;
	}

	private static NormalTask find(Project project, String name) {
		return (NormalTask) project.getTaskList().stream().filter(t -> name.equals(t.getName())).findFirst().orElseThrow();
	}

	private static SpreadSheet sheet(Project project, String key) {
		SpreadSheet sheet = new SpreadSheet();
		sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), key, null);
		SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
			"Spreadsheet.Task.entry", true);
		sheet.selectRowAndAllColumns(0);
		return sheet;
	}

	private static void paste(Project destination, Transferable data) {
		var target = sheet(destination, "copy-destination");
		assertTrue(new NodeListTransferHandler(target).importData(target, data));
	}
}

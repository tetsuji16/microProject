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
import com.microproject.model.task.ProjectFactory;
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
			paste(other, clipboardProxy(clipboard.getContents(null)));
			NormalTask copied = find(destination, "Source");
			WorkingCalendar actual = (WorkingCalendar) copied.getTaskCalendar();
			assertNotSame(shift, actual, "the source and pasted task must not alias their calendar");
			assertNotSame(base, actual.getBaseCalendar());
			assertNotSame(namesake, actual);
			assertNotSame(find(other, "Source").getTaskCalendar(), actual);
			assertNotSame(shift, find(other, "Source").getTaskCalendar(), "system clipboard proxy");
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
			assertEquals(8 * HOUR, work(find(other, "Source"), FRI));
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
			assertTrue(ProjectFactory.createInstance().addProject(reopened, false, false));
			assertFalse(reopened.getUndoController().canUndo());
			var calendar = (WorkingCalendar) copied.getTaskCalendar();
			var service = com.microproject.model.calendar.CalendarService.getInstance();
			assertFalse(calendar.isTaskCopyFor(reopened));
			assertNotSame(calendar, existing.getTaskCalendar());
			assertNotSame(calendar, reopened.getWorkCalendar());
			assertNotSame(calendar, original.getTaskCalendar());
			assertNotSame(calendar.getBaseCalendar(), base);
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
			assertTrue(copiedLeaf.isTaskCopyFor(destination));
			assertFalse(copiedLeaf.isTaskCopyFor(source));
			assertTrue(service.canEditTaskCalendar(destination, copiedLeaf));
			assertFalse(service.canEditTaskCalendar(source, copiedLeaf));
			assertFalse(service.canEditTaskCalendar(destination, copiedLeaf.makeScratchCopy()));
			assertFalse(service.commitTaskCalendars(destination, java.util.Map.of(copiedLeaf, calendar), null));
			assertSame(copiedBase, copiedLeaf.getBaseCalendar());
			destination.setReadOnly(true);
			assertFalse(service.canEditTaskCalendar(destination, copiedLeaf));
			destination.setReadOnly(false);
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

			// Edit the donor through the normal calendar service and prove that its
			// scheduling changes do not leak into the already-pasted task.
			source.setStart(futureFriday);
			original.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.MSO, futureFriday);
			original.getCurrentSchedule().setStart(futureFriday);
			original.setDuration(16 * HOUR);
			source.recalculate();
			long originalEnd = original.getEnd();
			long pastedStart = pasted.getStart(), pastedDuration = pasted.getDuration();
			var sourceStage = base.makeScratchCopy();
			WorkDay donorSaturday = new WorkDay(saturday.getTimeInMillis(), saturday.getTimeInMillis(), "Donor Saturday");
			donorSaturday.setWorkingHours(hours);
			sourceStage.addOrReplaceException(donorSaturday);
			service.commitCalendar(base, sourceStage);
			source.recalculate();
			destination.recalculate();
			assertEquals(48 * HOUR, originalEnd - original.getEnd(), "donor finish moves to Saturday");
			assertEquals(pastedStart, pasted.getStart());
			assertEquals(oldEnd, pasted.getEnd());
			assertEquals(pastedDuration, pasted.getDuration());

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
	void taskCalendarPickerKeepsPrivateIdentityOnRefreshAndAfterUndo() throws Exception {
		Project source = project(), destination = project();
		destination.getResourcePool().addProject(destination);
		var service = com.microproject.model.calendar.CalendarService.getInstance();
		var global = service.getDefaultInstance();
		task(source, "Copy", global);
		task(destination, "Anchor", null);
		SwingUtilities.invokeAndWait(() -> {
			var from = sheet(source, "private-calendar-picker-source");
			var clipboard = new Clipboard("private-calendar-picker");
			new NodeListTransferHandler(from).exportToClipboard(from, clipboard, TransferHandler.COPY);
			paste(destination, clipboard.getContents(null));
			NormalTask pasted = find(destination, "Copy");
			var local = (WorkingCalendar) pasted.getTaskCalendar();
			assertNotSame(global, local);
			assertEquals(global.getName(), local.getName());
			var field = com.microproject.configuration.Configuration.getFieldFromId("Field.taskCalendar");
			var ref = new com.microproject.field.ObjectRef() {
				public com.microproject.node.Node getNode() { return null; }
				public com.microproject.node.model.WalkersNodeModel getNodeModel() { return null; }
				public Object getObject() { return pasted; }
				public java.util.Collection<?> getCollection() { return null; }
				public Project getDataFactory() { return destination; }
			};
			var undo = destination.getUndoController();
			undo.clear();
			long revision = destination.getMutationState().revision();
			var picker = (javax.swing.JComboBox<?>) com.microproject.ui.dialog.util.ComponentFactory
				.componentFor(field, ref, 0);
			assertSame(local, picker.getSelectedItem());
			com.microproject.ui.dialog.util.ComponentFactory.updateValueOfComponent(picker, field, ref);
			assertSame(local, picker.getSelectedItem());
			assertSame(local, pasted.getTaskCalendar());
			assertFalse(undo.canUndo());
			assertEquals(revision, destination.getMutationState().revision());
			picker.setSelectedItem(global);
			assertSame(global, pasted.getTaskCalendar());
			undo.undo();
			assertSame(local, pasted.getTaskCalendar());
			assertTrue(service.canEditTaskCalendar(destination, local));
			com.microproject.ui.dialog.util.ComponentFactory.updateValueOfComponent(picker, field, ref);
			assertSame(local, picker.getSelectedItem());
			assertFalse(undo.canUndo());
		});
	}

	@Test
	void editingTheAssignedCopyLeavesSourceFileAndReopenedHoursIndependent(@TempDir Path directory) throws Exception {
		Project source = project(), destination = project();
		var shift = WorkingCalendar.getStandardBasedInstance();
		shift.setName("Friday");
		var original = task(source, "Original", shift);
		task(destination, "Anchor", null);
		destination.getResourcePool().addProject(destination);
		Path donor = directory.resolve("source.mpo"), receiver = directory.resolve("destination.mpo");
		try (var out = Files.newOutputStream(donor)) {
			assertTrue(new MpoFileImporter().saveProject(source, out));
		}
		byte[] before = Files.readAllBytes(donor);
		SwingUtilities.invokeAndWait(() -> {
			var from = sheet(source, "copy-private-leaf");
			var clipboard = new Clipboard("copy-private-leaf");
			new NodeListTransferHandler(from).exportToClipboard(from, clipboard, TransferHandler.COPY);
			paste(destination, clipboard.getContents(null));
			var copied = find(destination, "Original");
			var local = (WorkingCalendar) copied.getTaskCalendar();
			var scratch = local.makeScratchCopy();
			holiday(scratch, FRI);
			assertEquals(8 * HOUR, work(copied, FRI), "uncommitted scratch must not leak");
			assertTrue(com.microproject.model.calendar.CalendarService.getInstance().commitTaskCalendars(
				destination, java.util.Map.of(local, scratch), destination.getUndoController().getEditSupport()));
			holiday(scratch, THU);
			assertEquals(8 * HOUR, work(copied, THU), "a retained staging copy must not alias committed rules");
			assertEquals(0L, work(copied, FRI));
			assertEquals(8 * HOUR, work(original, FRI));
		});
		try (var out = Files.newOutputStream(receiver)) {
			assertTrue(new MpoFileImporter().saveProject(destination, out));
		}
		assertArrayEquals(before, Files.readAllBytes(donor));
		try (var left = Files.newInputStream(donor); var right = Files.newInputStream(receiver)) {
			var a = find(new MpoFileImporter().loadProject(left), "Original");
			var b = find(new MpoFileImporter().loadProject(right), "Original");
			assertNotSame(a.getTaskCalendar(), b.getTaskCalendar());
			assertEquals(8 * HOUR, work(a, FRI));
			assertEquals(0L, work(b, FRI));
			assertEquals(8 * HOUR, work(b, THU));
		}
	}

	@Test
	void proxiedClipboardKeepsSameDocumentChoiceAndDefaultInheritance() throws Exception {
		Project source = project(), destination = project();
		var explicit = WorkingCalendar.getStandardBasedInstance();
		var donor = task(source, "Explicit", explicit);
		task(destination, "Anchor", null);
		SwingUtilities.invokeAndWait(() -> {
			var from = sheet(source, "copy-same-document");
			var clipboard = new Clipboard("copy-same-document");
			new NodeListTransferHandler(from).exportToClipboard(from, clipboard, TransferHandler.COPY);
			paste(source, clipboardProxy(clipboard.getContents(null)));
			var copy = source.getTaskList().stream().filter(t -> t != donor && "Explicit".equals(t.getName()))
				.map(NormalTask.class::cast).findFirst().orElseThrow();
			assertSame(explicit, copy.getTaskCalendar());
			assertNotEquals(donor.getUniqueId(), copy.getUniqueId());

			Project inherited = project();
			task(inherited, "Inherit", null);
			var defaultSheet = sheet(inherited, "copy-default-calendar");
			new NodeListTransferHandler(defaultSheet).exportToClipboard(defaultSheet, clipboard, TransferHandler.COPY);
			paste(destination, clipboardProxy(clipboard.getContents(null)));
			var pasted = find(destination, "Inherit");
			assertNull(pasted.getTaskCalendar());
			assertSame(destination.getEffectiveWorkCalendar(), pasted.getEffectiveWorkCalendar());
		});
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

	// AWT's system clipboard can return a proxy, not the original Transferable.
	private static Transferable clipboardProxy(Transferable original) {
		return new Transferable() {
			public java.awt.datatransfer.DataFlavor[] getTransferDataFlavors() {
				return original.getTransferDataFlavors();
			}
			public boolean isDataFlavorSupported(java.awt.datatransfer.DataFlavor flavor) {
				return original.isDataFlavorSupported(flavor);
			}
			public Object getTransferData(java.awt.datatransfer.DataFlavor flavor)
					throws java.awt.datatransfer.UnsupportedFlavorException, java.io.IOException {
				return original.getTransferData(flavor);
			}
		};
	}

	private static void paste(Project destination, Transferable data) {
		var target = sheet(destination, "copy-destination");
		assertTrue(new NodeListTransferHandler(target).importData(target, data));
	}
}

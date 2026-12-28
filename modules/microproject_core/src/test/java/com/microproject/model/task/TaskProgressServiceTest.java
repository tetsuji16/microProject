/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.util.DateTime;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.node.Node;

class TaskProgressServiceTest {

	@Test
	void statusDateBoundaryDoesNotAlterValidLinkedSchedule() throws Exception {
		long hour = 3_600_000L;
		long monday = java.time.Instant.parse("2030-03-04T08:00:00Z").toEpochMilli();
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("status boundary", undo), undo);
		project.initialize(false, false);
		try {
			project.setStart(monday);
			project.setStartConstraint(monday);
			NormalTask one = project.createScriptedTask(), two = project.createScriptedTask();
			one.setDuration(8 * hour); two.setDuration(8 * hour);
			com.microproject.model.dependency.DependencyService.getInstance().newDependency(one, two,
				com.microproject.model.dependency.DependencyType.FS, 0L, this);
			project.recalculate();
			var expected = List.of(monday, monday + 9 * hour, monday + 24 * hour, monday + 33 * hour);
			java.util.function.Supplier<List<Long>> schedule = () -> List.of(one.getStart(), one.getEnd(), two.getStart(), two.getEnd());
			assertEquals(expected, schedule.get());
			// This is the direct setup call that preceded the real status-date ribbon dialog.
			project.setStatusDate(1L);
			assertEquals(17 * hour, project.getStatusDate(), "first civil working day finishes on Thursday at 17:00");
			var service = new TaskProgressService();
			var cleared = service.clearStatusDate(project);
			assertFalse(project.isStatusDateSet());
			project.recalculate(); assertEquals(expected, schedule.get());
			cleared.change().undo(); project.recalculate();
			assertEquals(17 * hour, project.getStatusDate()); assertEquals(expected, schedule.get());
			cleared.change().redo(); project.recalculate();
			assertFalse(project.isStatusDateSet()); assertEquals(expected, schedule.get());
			var changed = service.setStatusDate(project, monday);
			assertEquals(monday + 9 * hour, changed.statusDate());
			project.recalculate(); assertEquals(expected, schedule.get());
		} finally { project.dispose(); }
	}

	@Test
	void ordinaryLeafEntriesRestoreActualsFromEqualLegacyDisplayAndUndoExactly() throws Exception {
		for (boolean named : new boolean[] {false, true}) {
			var cell = progressFixture(named);
			var ribbon = progressFixture(named);
			for (NormalTask task : List.of(cell, ribbon)) {
				task.setImportedPercentComplete(0.5D);
				task.setImportedPercentWorkComplete(0.2D);
			}
			var prior = TaskSheetScheduleWorkflow.actualProgress(ribbon);
			var fields = new com.microproject.field.FieldContext();
			fields.setTaskSheetUpdate(true);
			com.microproject.configuration.Configuration.getFieldFromId("Field.percentComplete")
				.setValue(cell, this, 0.5D, fields);

			var project = ribbon.getOwningProject();
			var service = new TaskProgressService();
			long beforeRevision = project.getMutationState().authoredProgressRevision();
			var result = service.setPercentComplete(project, List.of(ribbon), 0.5D);
			assertEquals(List.of(ribbon.getUniqueId()), result.affectedTaskIds());
			assertEquals(cell.getStart(), ribbon.getActualStart());
			assertEquals(cell.getActualStart(), ribbon.getActualStart());
			assertEquals(cell.getStop(), ribbon.getStop());
			assertEquals(8L * 3_600_000L, ribbon.getActualWork(null));
			assertEquals(cell.getActualWork(null), ribbon.getActualWork(null));
			Assignment assignment = (Assignment) ribbon.getAssignments().getFirst();
			assertEquals(0.5D, assignment.getPercentComplete(), 1e-9D);
			assertEquals(8L * 3_600_000L, assignment.getRemainingWork());
			assertTrue(project.getMutationState().authoredProgressRevision() > beforeRevision);
			assertEquals(null, ribbon.getImportedPercentCompleteOverride());
			assertFalse(service.setPercentComplete(project, List.of(ribbon), 0.5D).change().hasChanged());

			var after = TaskSheetScheduleWorkflow.actualProgress(ribbon);
			result.change().undo();
			assertEquals(prior, TaskSheetScheduleWorkflow.actualProgress(ribbon));
			assertEquals(0.2D, ribbon.getPercentWorkComplete(), 1e-9D);
			result.change().redo();
			assertEquals(after, TaskSheetScheduleWorkflow.actualProgress(ribbon));
			assertEquals(0.5D, ribbon.getPercentWorkComplete(), 1e-9D);
		}
	}

	@Test
	void equalEntryNeverRewritesExistingIndependentActualWork() {
		NormalTask task = progressFixture(true);
		task.setPercentComplete(0.25D);
		task.setImportedPercentComplete(0.5D);
		var before = TaskSheetScheduleWorkflow.actualProgress(task);
		var result = new TaskProgressService().setPercentComplete(task.getOwningProject(), List.of(task), 0.5D);
		assertFalse(result.change().hasChanged());
		assertTrue(result.affectedTaskIds().isEmpty());
		assertEquals(before, TaskSheetScheduleWorkflow.actualProgress(task));
		assertEquals(4L * 3_600_000L, task.getActualWork(null));
	}

	@Test
	void progressHistoryKeepsLaterUnrelatedAndSuccessorActualsAcrossUndoAndRedo() throws Exception {
		long hour = 3_600_000L;
		for (boolean named : new boolean[] {false, true}) {
			for (boolean linked : new boolean[] {false, true}) {
				NormalTask first = progressFixture(named);
				Project project = first.getOwningProject();
				NormalTask later = (NormalTask) project.createLocalTaskNode(null).getImpl();
				later.setDuration(16L * hour);
				if (named) AssignmentService.getInstance().newAssignment(later,
					project.getResourcePool().createScriptedResource(), 1D, 0L, this);
				if (linked) com.microproject.model.dependency.DependencyService.getInstance().newDependency(first, later,
					com.microproject.model.dependency.DependencyType.FS, 0L, this);
				project.recalculate();
				var result = new TaskProgressService().setPercentComplete(project, List.of(first), 0.5D);
				assertEquals(List.of(first.getUniqueId()), result.affectedTaskIds());
				long handoffStart = later.getStart();
				if (linked) {
					assertTrue(handoffStart > first.getStart());
					assertTrue(handoffStart >= first.getEnd());
				}

				var field = new com.microproject.field.FieldContext();
				field.setTaskSheetUpdate(true);
				assertTrue(TaskSheetScheduleWorkflow.applyTaskPercentComplete(later, "Field.percentComplete", field, 0.25D));
				var afterExternal = TaskSheetScheduleWorkflow.actualProgress(later);
				assertEquals(4L * hour, later.getActualWork(null));
				result.change().undo();
				assertEquals(0D, first.getPercentComplete());
				assertEquals(0L, first.getActualWork(null));
				assertEquals(afterExternal, TaskSheetScheduleWorkflow.actualProgress(later));
				assertEquals(handoffStart, later.getStart());

				assertTrue(TaskSheetScheduleWorkflow.applyTaskPercentComplete(later, "Field.percentComplete", field, 0.5D));
				var nextExternal = TaskSheetScheduleWorkflow.actualProgress(later);
				result.change().redo();
				assertEquals(8L * hour, first.getActualWork(null));
				assertEquals(nextExternal, TaskSheetScheduleWorkflow.actualProgress(later));
				assertEquals(handoffStart, later.getStart());
			}
		}
	}

	@Test
	void progressHistoryNeverOverwritesANewerMutationOfTheSameOwner() {
		NormalTask task = progressFixture(true);
		var edit = new TaskProgressService().setPercentComplete(task.getOwningProject(), List.of(task), 0.5D).change();
		var context = new com.microproject.field.FieldContext();
		context.setTaskSheetUpdate(true);
		TaskSheetScheduleWorkflow.applyTaskPercentComplete(task, "Field.percentComplete", context, 0.25D);
		var newer = TaskSheetScheduleWorkflow.actualProgress(task);
		edit.undo();
		assertEquals(newer, TaskSheetScheduleWorkflow.actualProgress(task));
		assertEquals(4L * 3_600_000L, task.getActualWork(null));
	}

	@Test
	void staleRowsSkippedInOnePhaseCannotReenterAMultiSelectionHistoryEdit() {
		long hour = 3_600_000L;
		for (boolean skipDuringUndo : new boolean[] {false, true}) {
			NormalTask conflicted = progressFixture(true);
			Project project = conflicted.getOwningProject();
			NormalTask other = (NormalTask) project.createLocalTaskNode(null).getImpl();
			other.setDuration(16L * hour);
			project.recalculate();

			var edit = new TaskProgressService().setPercentComplete(project, List.of(conflicted, other), 0.5D).change();
			var context = new com.microproject.field.FieldContext();
			context.setTaskSheetUpdate(true);
			if (skipDuringUndo) {
				// Independently returning to the old value is not an Undo receipt.
				TaskSheetScheduleWorkflow.applyTaskPercentComplete(conflicted, "Field.percentComplete", context, 0D);
				edit.undo();
				assertEquals(0L, other.getActualWork(null));
				edit.redo();
				assertEquals(8L * hour, other.getActualWork(null));
				assertEquals(0L, conflicted.getActualWork(null));
			} else {
				edit.undo();
				// Independently returning to the new value is not a Redo receipt either.
				TaskSheetScheduleWorkflow.applyTaskPercentComplete(conflicted, "Field.percentComplete", context, 0.5D);
				edit.redo();
				edit.undo();
				assertEquals(0L, other.getActualWork(null));
				assertEquals(8L * hour, conflicted.getActualWork(null));
			}
		}
	}

	@Test
	void progressHistoryProtectsNewerAssignmentConfigurationOnTheSameTask() {
		var updates = List.<java.util.function.Consumer<Assignment>>of(
			assignment -> assignment.setCostRateIndex(1),
			assignment -> assignment.forceUnits(0.75D),
			assignment -> assignment.setDelay(3_600_000L),
			assignment -> assignment.setOvertimeWork(3_600_000L),
			assignment -> assignment.setRequestDemandKind(com.microproject.model.assignment.RequestDemandType.Kind.DEMAND),
			assignment -> assignment.setNotes("Newer assignment note"));
		for (var update : updates) {
			NormalTask task = progressFixture(true);
			Assignment assignment = (Assignment) task.getAssignments().getFirst();
			var edit = new TaskProgressService().setPercentComplete(task.getOwningProject(), List.of(task), 0.5D).change();
			update.accept(assignment);
			var newerDetail = assignment.getDetail();
			var newerActuals = TaskSheetScheduleWorkflow.actualProgress(task);
			edit.undo();
			assertSame(newerDetail, assignment.getDetail(), "Undo must not replace newer assignment configuration");
			assertEquals(newerActuals, TaskSheetScheduleWorkflow.actualProgress(task));
		}
	}

	@Test
	void fixedProgressCapturesRollbackUnderItsMutationBarrierAndKeepsEarlierPeerActuals() {
		NormalTask first = progressFixture(true);
		Project project = first.getOwningProject();
		long hour = 3_600_000L;
		NormalTask peer = (NormalTask) project.createLocalTaskNode(null).getImpl();
		peer.setDuration(16L * hour);
		var fail = new AtomicBoolean(false);
		NormalTask later = new NormalTask(project) {
			@Override public Object backupDetail() {
				if (fail.get()) assertTrue(project.getMutationState().hasActiveScopeForCurrentThread(),
					"both full rollback and owner history must capture after acquiring the actual command barrier");
				return super.backupDetail();
			}
			@Override public void setPercentComplete(double amount) {
				super.setPercentComplete(amount);
				if (fail.get()) throw new IllegalStateException("injected later progress exception");
			}
		};
		project.connectTask(later);
		project.addToDefaultOutline(null, com.microproject.node.NodeFactory.getInstance().createNode(later));
		later.setDuration(16L * hour);
		project.recalculate();

		var context = new com.microproject.field.FieldContext();
		context.setTaskSheetUpdate(true);
		TaskSheetScheduleWorkflow.applyTaskPercentComplete(peer, "Field.percentComplete", context, 0.25D);
		var peerBefore = TaskSheetScheduleWorkflow.actualProgress(peer);
		var firstBefore = TaskSheetScheduleWorkflow.actualProgress(first);
		long revision = project.getMutationState().authoredProgressRevision();
		fail.set(true);
		assertThrows(IllegalStateException.class,
			() -> new TaskProgressService().setPercentComplete(project, List.of(first, later), 0.5D));
		assertEquals(firstBefore, TaskSheetScheduleWorkflow.actualProgress(first));
		assertEquals(peerBefore, TaskSheetScheduleWorkflow.actualProgress(peer));
		assertEquals(4L * hour, peer.getActualWork(null));
		assertEquals(revision, project.getMutationState().authoredProgressRevision());
	}

	private static NormalTask progressFixture(boolean named) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("authored-percent", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStartDate(DateTime.calendarInstance(2030, java.util.Calendar.MARCH, 11).getTimeInMillis());
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setDuration(16L * 3_600_000L);
		if (named) AssignmentService.getInstance().newAssignment(task, pool.createScriptedResource(),
			1D, 0L, TaskProgressServiceTest.class);
		project.recalculate();
		return task;
	}
	@Test
	void markOnTrackRollsBackWholeBatchWhenLaterTaskUpdateFails() {
		assertProgressBatchFailure(true);
	}

	@Test
	void setPercentCompleteRollsBackWholeBatchWhenLaterTaskUpdateFails() {
		assertProgressBatchFailure(false);
	}

	private void assertProgressBatchFailure(boolean markOnTrack) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("atomic-progress", undo), undo);
		project.initialize(false, false);
		NormalTask first = project.createScriptedTask();
		first.setImportedPercentComplete(0.25D);
		if (markOnTrack) project.setStatusDate(first.getEnd() + 7L * 86_400_000L);
		AtomicBoolean failOnce = new AtomicBoolean(false);
		RuntimeException injected = new IllegalStateException("injected later progress failure");
		NormalTask failing = new NormalTask(project) {
			@Override public void setImportedPercentComplete(double value) {
				super.setImportedPercentComplete(value);
				if (markOnTrack && failOnce.compareAndSet(true, false)) throw injected;
			}
			@Override public void setPercentComplete(double value) {
				super.setPercentComplete(value);
				if (!markOnTrack && failOnce.compareAndSet(true, false)) throw injected;
			}
		};
		if (!markOnTrack) {
			project.connectTask(failing);
			project.addToDefaultOutline(null, com.microproject.node.NodeFactory.getInstance().createNode(failing));
			failing.setDuration(8L * 3_600_000L);
			project.recalculate();
		}
		failing.setImportedPercentComplete(0.10D);
		long firstStart = first.getStart();
		long firstEnd = first.getEnd();
		var firstAssignment = (Assignment) first.getAssignments().get(0);
		double assignmentPercent = firstAssignment.getPercentComplete();
		long assignmentWork = firstAssignment.getWork(null);
		long assignmentActualWork = firstAssignment.getActualWork(null);
		long assignmentRemainingWork = firstAssignment.getRemainingWork();
		var baselineValues = firstAssignment.getBaselineValues(0);
		Long assignmentBaselineWork = baselineValues == null ? null : baselineValues.work();
		double firstProgress = first.getPercentComplete();
		boolean firstDirty = first.isDirty();
		failOnce.set(true);
		Assignment failingAssignment = (Assignment) failing.getAssignments().get(0);
		double failingAssignmentPercent = failingAssignment.getPercentComplete();
		long failingAssignmentWork = failingAssignment.getWork(null);
		long failingAssignmentActualWork = failingAssignment.getActualWork(null);
		long failingAssignmentRemainingWork = failingAssignment.getRemainingWork();
		var failingBaseline = failingAssignment.getBaselineValues(0);
		Long failingBaselineWork = failingBaseline == null ? null : failingBaseline.work();
		long failingStart = failing.getStart();
		long failingEnd = failing.getEnd();
		boolean failingDirty = failing.isDirty();
		first.setName("undo checkpoint");
		undo.undo();
		List<String> undoNames = undo.getEditNames();
		String redoName = undo.getRedoName();
		boolean canUndo = undo.canUndo();
		boolean canRedo = undo.canRedo();
		long revision = project.getMutationState().revision();
		boolean projectDirty = project.isDirty();
		AtomicInteger objectEvents = new AtomicInteger();
		AtomicInteger scheduleEvents = new AtomicInteger();
		project.addObjectListener(event -> objectEvents.incrementAndGet());
		project.addScheduleListener(event -> scheduleEvents.incrementAndGet());
		TaskProgressService service = new TaskProgressService();

		RuntimeException failure = assertThrows(RuntimeException.class, () -> {
			if (markOnTrack) service.markOnTrack(project, List.of(first, failing));
			else service.setPercentComplete(project, List.of(first, failing), 0.75D);
		});
		assertSame(injected, failure);
		assertEquals(firstProgress, first.getPercentComplete(), 0.00001D);
		assertEquals(0.10D, failing.getPercentComplete(), 0.00001D);
		assertEquals(firstStart, first.getStart());
		assertEquals(firstEnd, first.getEnd());
		assertEquals(failingStart, failing.getStart());
		assertEquals(failingEnd, failing.getEnd());
		assertEquals(firstDirty, first.isDirty());
		assertEquals(failingDirty, failing.isDirty());
		assertEquals(assignmentPercent, firstAssignment.getPercentComplete(), 0.00001D);
		assertEquals(assignmentWork, firstAssignment.getWork(null));
		assertEquals(assignmentActualWork, firstAssignment.getActualWork(null));
		assertEquals(assignmentRemainingWork, firstAssignment.getRemainingWork());
		var restoredBaseline = firstAssignment.getBaselineValues(0);
		assertEquals(assignmentBaselineWork, restoredBaseline == null ? null : restoredBaseline.work());
		assertEquals(failingAssignmentPercent, failingAssignment.getPercentComplete(), 0.00001D);
		assertEquals(failingAssignmentWork, failingAssignment.getWork(null));
		assertEquals(failingAssignmentActualWork, failingAssignment.getActualWork(null));
		assertEquals(failingAssignmentRemainingWork, failingAssignment.getRemainingWork());
		var restoredFailingBaseline = failingAssignment.getBaselineValues(0);
		assertEquals(failingBaselineWork, restoredFailingBaseline == null ? null : restoredFailingBaseline.work());
		assertEquals(projectDirty, project.isDirty());
		assertEquals(revision, project.getMutationState().revision());
		assertEquals(canUndo, undo.canUndo());
		assertEquals(canRedo, undo.canRedo());
		assertEquals(undoNames, undo.getEditNames());
		assertEquals(redoName, undo.getRedoName());
		assertEquals(0, objectEvents.get());
		assertEquals(0, scheduleEvents.get());
	}

	@Test
	void persistedStatusDateRestoresExactlyAndRejectsOutOfRangeValues() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("restore-status", undo), undo);
		project.initialize(false, false);
		project.setStatusDate(project.getStartDate() + 4L * 24L * 60L * 60L * 1000L);
		long persistedStatusDate = project.getStatusDate();

		project.restoreStatusDate(0L);
		assertFalse(project.isStatusDateSet());
		project.restoreStatusDate(persistedStatusDate);
		assertTrue(project.isStatusDateSet());
		assertEquals(persistedStatusDate, project.getStatusDate(),
			"Restoring persisted state must not normalize a canonical status date a second time");
		assertThrows(IllegalArgumentException.class, () -> project.restoreStatusDate(-1L));
		assertEquals(persistedStatusDate, project.getStatusDate(), "Invalid restore must leave state unchanged");
		long firstUnsupportedInstant = DateTime.midnightNextDay(DateTime.getMaxDate().getTime());
		assertThrows(IllegalArgumentException.class, () -> project.restoreStatusDate(firstUnsupportedInstant));
		assertEquals(persistedStatusDate, project.getStatusDate(), "Out-of-range restore must leave state unchanged");
	}

	@Test
	void statusDateAndMarkOnTrackAreUndoableAndBounded() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("progress", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		// Project normalizes a status date to the last usable instant in its
		// calendar. Use a later date so the task is unambiguously on track even
		// when its finish falls on a non-working boundary.
		long date = task.getEnd() + 7L * 24L * 60L * 60L * 1000L;
		TaskProgressService service = new TaskProgressService();

		assertFalse(project.isStatusDateSet());
		ReversibleModelChange statusDateChange = service.setStatusDate(project, date).change();
		assertTrue(project.isStatusDateSet());
		long explicitStatusDate = project.getStatusDate();
		ReversibleModelChange progressChange = service.markOnTrack(project, List.of(task)).change();
		assertEquals(1D, task.getPercentComplete(), 0.00001D,
				() -> "status=" + project.getStatusDate() + " start=" + task.getStart() + " end=" + task.getEnd());
		progressChange.undo();
		assertEquals(0D, task.getPercentComplete(), 0.00001D);
		statusDateChange.undo();
		assertFalse(project.isStatusDateSet());
		statusDateChange.redo();
		assertTrue(project.isStatusDateSet());
		assertEquals(explicitStatusDate, project.getStatusDate());
		for (int cycle = 0; cycle < 3; cycle++) {
			statusDateChange.undo();
			assertFalse(project.isStatusDateSet());
			statusDateChange.redo();
			assertEquals(explicitStatusDate, project.getStatusDate(),
				"Undo/Redo must restore the exact explicit status date on every cycle");
		}
		progressChange.redo();
		assertEquals(1D, task.getPercentComplete(), 0.00001D);
	}

	@Test
	void setPercentCompleteIsUndoableBoundedAndSkipsSummaries() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("percent", undo), undo);
		project.initialize(false, false);
		NormalTask first = project.createScriptedTask();
		NormalTask second = project.createScriptedTask();
		TaskProgressService service = new TaskProgressService();

		for (double fraction : new double[] { 0.25D, 0.5D, 0.75D, 1D }) {
			TaskProgressService.Result result = service.setPercentComplete(project, List.of(first, second), fraction);
			assertEquals(2, result.changedCount());
			assertEquals(fraction, first.getPercentComplete(), 0.00001D);
			assertEquals(fraction, second.getPercentComplete(), 0.00001D);
			result.change().undo();
			assertEquals(0D, first.getPercentComplete(), 0.00001D);
			assertEquals(0D, second.getPercentComplete(), 0.00001D);
			result.change().redo();
			assertEquals(fraction, first.getPercentComplete(), 0.00001D);
			result.change().undo();
		}
		assertFalse(service.setPercentComplete(project, List.of(first), 0D).change().hasChanged(),
			"0% on an unstarted task is a no-op");
		assertThrows(IllegalArgumentException.class, () -> service.setPercentComplete(project, List.of(first), 1.01D));
		assertThrows(IllegalArgumentException.class, () -> service.setPercentComplete(project, List.of(first), -0.01D));
	}

	@Test
	void clearingStatusDateIsUndoableAndRestoresTheExplicitDate() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("clear-status", undo), undo);
		project.initialize(false, false);
		TaskProgressService service = new TaskProgressService();
		long date = project.getStartDate() + 3L * 24L * 60L * 60L * 1000L;
		service.setStatusDate(project, date);
		long explicit = project.getStatusDate();

		ReversibleModelChange change = service.clearStatusDate(project).change();
		assertFalse(project.isStatusDateSet());
		change.undo();
		assertTrue(project.isStatusDateSet());
		assertEquals(explicit, project.getStatusDate());
		change.redo();
		assertFalse(project.isStatusDateSet());
	}

	@Test
	void rejectsInvalidStatusDateAndClampsProgressAtScheduleBoundaries() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("boundaries", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		TaskProgressService service = new TaskProgressService();
		assertThrows(IllegalArgumentException.class,
				() -> service.setStatusDate(project, 0L));

		service.setPercentComplete(project, List.of(task), 0.5D);
		assertEquals(0.5D, task.getPercentComplete(), 0.00001D);
		service.setStatusDate(project, task.getStart() - 86_400_000L);
		service.markOnTrack(project, List.of(task));
		assertEquals(0D, task.getPercentComplete(), 0.00001D, "a status date before the start clamps progress to 0%");
		service.setStatusDate(project, task.getEnd());
		service.markOnTrack(project, List.of(task));
		assertEquals(1D, task.getPercentComplete(), 0.00001D);
		NormalTask milestone = project.createScriptedTask();
		milestone.setDuration(0L);
		service.setStatusDate(project, milestone.getEnd() + 86_400_000L);
		service.markOnTrack(project, List.of(milestone));
		org.junit.jupiter.api.Assertions.assertTrue(milestone.getPercentComplete() >= 0D
				&& milestone.getPercentComplete() <= 1D,
				"milestone progress must remain within MSP bounds");
	}

	@Test
	void markOnTrackUsesWorkingCalendarInsteadOfElapsedWallClockTime() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("calendar-progress", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		long start = task.getStart();
		long end = task.getEnd();
		task.setImportedPercentComplete(0.25D);
		long statusDate = start + (end - start) / 2L;
		project.setStatusDate(statusDate);
		long normalizedStatusDate = project.getStatusDate();
		long scheduledDuration = task.getEffectiveWorkCalendar().compare(end, start, false);
		long scheduledElapsed = task.getEffectiveWorkCalendar().compare(normalizedStatusDate, start, false);
		double expected = Math.max(0D, Math.min(1D, (double) scheduledElapsed / scheduledDuration));

		ReversibleModelChange change = new TaskProgressService().markOnTrack(project, List.of(task)).change();
		assertEquals(expected, task.getPercentComplete(), 0.00001D,
				"Scheduled completion must count task-calendar working time, not weekends or nonworking hours");
		change.undo();
		assertEquals(0.25D, task.getPercentComplete(), 0.00001D,
			"Undo must restore the exact pre-existing task-level progress");
		change.redo();
		assertEquals(expected, task.getPercentComplete(), 0.00001D);
	}

	@Test
	void markOnTrackPreservesImportedAssignmentProgressAndWorkAcrossUndoRedo() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("assigned-progress", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		var resource = project.getResourcePool().newResourceInstance();
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0D, 0L, this);
		long totalWork = assignment.getWork(null);
		assignment.setActualWork(totalWork / 4L, null);
		task.setImportedPercentComplete(0.10D);
		double assignmentPercent = assignment.getPercentComplete();
		long actualWork = assignment.getActualWork(null);
		long remainingWork = assignment.getRemainingWork();
		long statusDate = task.getStart() + (task.getEnd() - task.getStart()) / 2L;
		project.setStatusDate(statusDate);
		long normalizedStatusDate = project.getStatusDate();
		long scheduledDuration = task.getEffectiveWorkCalendar().compare(task.getEnd(), task.getStart(), false);
		long scheduledElapsed = task.getEffectiveWorkCalendar().compare(normalizedStatusDate, task.getStart(), false);
		double expected = Math.max(0D, Math.min(1D, (double) scheduledElapsed / scheduledDuration));

		ReversibleModelChange change = new TaskProgressService().markOnTrack(project, List.of(task)).change();
		assertEquals(expected, task.getPercentComplete(), 0.00001D);
		assertEquals(assignmentPercent, assignment.getPercentComplete(), 0.00001D);
		assertEquals(actualWork, assignment.getActualWork(null));
		assertEquals(remainingWork, assignment.getRemainingWork());
		change.undo();
		assertEquals(0.10D, task.getPercentComplete(), 0.00001D);
		assertEquals(assignmentPercent, assignment.getPercentComplete(), 0.00001D);
		assertEquals(actualWork, assignment.getActualWork(null));
		assertEquals(remainingWork, assignment.getRemainingWork());
		change.redo();
		assertEquals(expected, task.getPercentComplete(), 0.00001D);
		assertEquals(assignmentPercent, assignment.getPercentComplete(), 0.00001D);
		assertEquals(actualWork, assignment.getActualWork(null));
		assertEquals(remainingWork, assignment.getRemainingWork());
	}

	@Test
	void markOnTrackDoesNotWriteSummaryProgressDirectly() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("summary-progress", undo), undo);
		project.initialize(false, false);
		Node summaryNode = project.createLocalTaskNode(null);
		NormalTask summary = (NormalTask) summaryNode.getImpl();
		Task child = (Task) project.createLocalTaskNode(summaryNode).getImpl();
		// Loaders may restore a serialized summary percentage before a child changes.
		summary.setImportedPercentComplete(0D);
		project.recalculate();
		project.setStatusDate(child.getEnd() + 86_400_000L);

		TaskProgressService.Result result = new TaskProgressService().markOnTrack(project,
			List.of(summary, child));

		assertEquals(1, result.changedCount(), "only the schedulable leaf task is explicitly updated");
		assertEquals(1D, child.getPercentComplete(), 0.00001D);
		assertEquals(child.getPercentComplete(), summary.getPercentComplete(), 0.00001D,
			"summary progress is derived from its child, not directly written by Mark on Track");
		assertEquals(Double.valueOf(0D), summary.getImportedPercentCompleteOverride(),
			"deriving a summary percentage must not clear persisted metadata");
		result.change().undo();
		assertEquals(0D, child.getPercentComplete(), 0.00001D);
		assertEquals(child.getPercentComplete(), summary.getPercentComplete(), 0.00001D,
			"Undo restores the child and therefore its derived summary progress");
		result.change().redo();
		assertEquals(1D, child.getPercentComplete(), 0.00001D);
		assertEquals(child.getPercentComplete(), summary.getPercentComplete(), 0.00001D);
	}
	@Test
	void externalSummaryKeepsItsImportedProgressRatherThanLocalChildProgress() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("external-summary", undo), undo);
		project.initialize(false, false);
		Node summaryNode = project.createLocalTaskNode(null);
		NormalTask summary = (NormalTask) summaryNode.getImpl();
		Task child = (Task) project.createLocalTaskNode(summaryNode).getImpl();
		project.recalculate();
		summary.setExternal(true);
		summary.setImportedPercentComplete(0.65D);
		ReversibleModelChange change = new TaskProgressService().setPercentComplete(project,
			List.of(child), 0.4D).change();

		assertEquals(0.4D, child.getPercentComplete(), 0.00001D);
		assertEquals(0.65D, summary.getPercentComplete(), 0.00001D);
		change.undo();
		assertEquals(0D, child.getPercentComplete(), 0.00001D);
		assertEquals(0.65D, summary.getPercentComplete(), 0.00001D);
		change.redo();
		assertEquals(0.4D, child.getPercentComplete(), 0.00001D);
		assertEquals(0.65D, summary.getPercentComplete(), 0.00001D);
	}

}

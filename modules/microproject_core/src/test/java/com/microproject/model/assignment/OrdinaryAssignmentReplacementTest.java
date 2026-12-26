/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.model.assignment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.awt.EventQueue;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.List;
import java.util.ArrayList;
import java.util.stream.Stream;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.assignment.timesheet.TimesheetStatus;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.util.DateTime;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.EnterpriseResource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectEvent;
import com.microproject.model.task.ProjectListener;
import com.microproject.schedule.SchedulingType;
import com.microproject.undo.DataFactoryUndoController;

class OrdinaryAssignmentReplacementTest {
	private static final long HOUR = WorkCalendar.MILLIS_IN_HOUR;
	private static final long START = Instant.parse("2026-11-23T08:00:00Z").toEpochMilli();
	private final AssignmentService service = AssignmentService.getInstance();

	private record Fixture(Project project, NormalTask task, ResourceImpl original, ResourceImpl destination,
			ResourceImpl secondDestination, Assignment source, Assignment peer) {}

	private Fixture fixture(SchedulingType.Kind type, long span) {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Ordinary Replace", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStart(START);
		project.setStartConstraint(START);
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(START);
		task.setDuration(span);
		task.setSchedulingType(type);
		task.setEffortDriven(false);
		var original = pool.newResourceInstance();
		original.setName("Original");
		original.setStandardRate(new Rate(20.0D, TimeUnit.HOURS));
		var destination = pool.newResourceInstance();
		destination.setName("Destination");
		destination.setStandardRate(new Rate(80.0D, TimeUnit.HOURS));
		var secondDestination = pool.newResourceInstance();
		secondDestination.setName("Second destination");
		var peer = pool.newResourceInstance();
		peer.setName("Untouched");
		var source = service.newAssignment(task, original, 1D, 0L, this);
		return new Fixture(project, task, original, destination, secondDestination, source,
			service.newAssignment(task, peer, 1D, 0L, this));
	}

	static Stream<Arguments> flatCases() {
		return Stream.of(SchedulingType.Kind.FIXED_DURATION, SchedulingType.Kind.FIXED_UNITS, SchedulingType.Kind.FIXED_WORK)
			.flatMap(kind -> Stream.of(Arguments.of(kind, false), Arguments.of(kind, true)));
	}

	@ParameterizedTest
	@MethodSource("flatCases")
	void preservesSourceAndPeerAllocationsAcrossAllThreeTaskTypes(SchedulingType.Kind type, boolean actual) {
		Fixture f = fixture(type, 16L * HOUR);
		if (actual) f.source.setActualWork(2L * HOUR, null);
		else {
			f.source.setDelay(HOUR);
			f.source.adjustRemainingDuration(6L * HOUR, false);
		}
		f.project.recalculate();
		var undo = f.project.getUndoController();
		undo.clear();
		var sourceBefore = snapshot(f.source);
		var peerBefore = snapshot(f.peer);
		long taskStart = f.task.getStart(), taskFinish = f.task.getEnd();
		long windowStart = actual ? f.source.getResume() : f.source.getStart();
		long remaining = f.source.getRemainingWork();
		assertEquals(actual ? 14L * HOUR : 6L * HOUR, remaining);

		Assignment replacement = service.replaceAssignment(f.source, List.of(f.destination), this, true).getFirst();
		f.project.recalculate();
		assertEquals(remaining, replacement.getRemainingWork());
		assertEquals(windowStart, replacement.getStart());
		assertEquals(sourceBefore.get(1), replacement.getEnd());
		assertEquals(peerBefore, snapshot(f.peer));
		assertEquals(taskStart, f.task.getStart());
		assertEquals(taskFinish, f.task.getEnd());
		assertEquals(type.code(), f.task.getSchedulingType());
		if (actual) {
			assertSame(f.source, f.task.findAssignment(f.original));
			assertEquals(2L * HOUR, f.source.getActualWork(null));
			assertEquals(0L, f.source.getRemainingWork());
			assertEquals(sourceBefore.get(7), f.source.getActualCost(null));
			assertTrue(Double.isFinite(f.source.getUnits()));
		} else assertNull(f.task.findAssignment(f.original));
		var replacementAfter = snapshot(replacement);
		undo.undo();
		f.project.recalculate();
		assertFalse(undo.canUndo(), "one Undo must restore both structure and schedule");
		assertEquals(sourceBefore, snapshot(f.source));
		assertEquals(peerBefore, snapshot(f.peer));
		assertNull(f.task.findAssignment(f.destination));
		undo.redo();
		f.project.recalculate();
		assertEquals(replacementAfter, snapshot(f.task.findAssignment(f.destination)));
		assertEquals(peerBefore, snapshot(f.peer));
		f.project.dispose();
	}

	@Test
	void oddSecondsSplitIntoOrderedWorkingWindowsWithoutReinventingMinutes() {
		Fixture f = fixture(SchedulingType.Kind.FIXED_UNITS, 8L * HOUR);
		f.source.setDelay(4L * HOUR - 60_000L); // 11:59, ahead of lunch.
		f.source.adjustRemainingDuration(121_000L, false);
		f.project.recalculate();
		long oldEnd = f.source.getEnd();
		var peerBefore = snapshot(f.peer);
		var created = service.replaceAssignment(f.source, List.of(f.destination, f.secondDestination), this, true);
		assertEquals(2, created.size());
		assertSame(f.destination, created.get(0).getResource());
		assertEquals(60_000L, created.get(0).getRemainingWork());
		assertEquals(61_000L, created.get(1).getRemainingWork());
		assertEquals(f.source.getStart(), created.get(0).getStart());
		long lunchStart = Instant.parse("2026-11-23T12:00:00Z").toEpochMilli();
		long lunchFinish = Instant.parse("2026-11-23T13:00:00Z").toEpochMilli();
		assertEquals(lunchFinish, created.get(1).getStart());
		assertEquals(lunchStart, created.get(0).getEnd(), "work ending with the morning finishes at noon");
		assertTrue(created.get(0).work(lunchStart, lunchFinish) <= 0L, "no work may be placed in lunch");
		assertEquals(oldEnd, created.get(1).getEnd());
		assertEquals(peerBefore, snapshot(f.peer));
		f.project.dispose();
	}

	@Test
	void oneSecondPlannedWorkIsNotReinterpretedAsHoursDuringReplace() {
		Fixture f = fixture(SchedulingType.Kind.FIXED_UNITS, 8L * HOUR);
		try {
			f.source.adjustRemainingDuration(1_000L, false);
			f.project.recalculate();
			var undo = f.project.getUndoController();
			undo.clear();
			var sourceBefore = snapshot(f.source);
			var peerBefore = snapshot(f.peer);
			long taskStart = f.task.getStart(), taskFinish = f.task.getEnd();
			assertEquals(1_000L, f.source.getRemainingWork());
			Assignment replacement = service.replaceAssignment(f.source, List.of(f.destination), this, true).getFirst();
			assertEquals(1_000L, replacement.getRemainingWork());
			f.project.recalculate();
			assertEquals(1_000L, replacement.getRemainingWork());
			assertEquals(sourceBefore.get(0), replacement.getStart());
			assertEquals(sourceBefore.get(1), replacement.getEnd());
			assertEquals(peerBefore, snapshot(f.peer));
			assertEquals(taskStart, f.task.getStart());
			assertEquals(taskFinish, f.task.getEnd());
			undo.undo();
			assertEquals(sourceBefore, snapshot(f.task.findAssignment(f.original)));
			assertNull(f.task.findAssignment(f.destination));
			undo.redo();
			assertEquals(1_000L, f.task.findAssignment(f.destination).getRemainingWork());
			assertEquals(peerBefore, snapshot(f.peer));
			assertEquals(taskFinish, f.task.getEnd());
		} finally {
			f.project.dispose();
		}
	}

	@Test
	void twoTargetsShareSixHoursWithoutDoublingTheSourceWork() {
		Fixture f = fixture(SchedulingType.Kind.FIXED_UNITS, 24L * HOUR);
		try {
			f.source.adjustRemainingDuration(6L * HOUR, false);
			f.project.recalculate();
			assertEquals(6L * HOUR, f.source.getRemainingWork());
			assertEquals(24L * HOUR, f.peer.getRemainingWork());
			var sourceBefore = snapshot(f.source);
			var peerBefore = snapshot(f.peer);
			long taskStart = f.task.getStart(), taskFinish = f.task.getEnd();
			var replacements = service.replaceAssignment(f.source, List.of(f.destination, f.secondDestination), this, true);
			f.project.recalculate();
			assertEquals(2, replacements.size());
			assertEquals(3L * HOUR, replacements.get(0).getRemainingWork());
			assertEquals(3L * HOUR, replacements.get(1).getRemainingWork());
			assertEquals(sourceBefore.get(0), replacements.get(0).getStart());
			assertEquals(replacements.get(0).getEnd(), replacements.get(1).getStart());
			assertEquals(sourceBefore.get(1), replacements.get(1).getEnd());
			assertEquals(peerBefore, snapshot(f.peer));
			assertEquals(taskStart, f.task.getStart());
			assertEquals(taskFinish, f.task.getEnd());
		} finally {
			f.project.dispose();
		}
	}

	@Test
	void zeroWorkMovesAsZeroButCompletedHistoryAndExistingTargetsAreNoOps() {
		var zero = fixture(SchedulingType.Kind.FIXED_UNITS, 8L * HOUR);
		zero.source.adjustRemainingDuration(0L, false);
		zero.project.recalculate();
		assertEquals(0L, zero.source.getWork(null));
		assertTrue(service.replaceAssignment(zero.source, List.of(zero.original, zero.peer.getResource()), this, true).isEmpty());
		var z = service.replaceAssignment(zero.source, List.of(zero.destination), this, true).getFirst();
		assertEquals(0L, z.getWork(null));
		assertEquals(0L, z.getActualWork(null));
		assertEquals(0L, z.getRemainingWork());
		zero.project.dispose();

		var completed = fixture(SchedulingType.Kind.FIXED_DURATION, 8L * HOUR);
		completed.source.setActualWork(completed.source.getWork(null), null);
		completed.project.recalculate();
		var before = snapshot(completed.source);
		completed.project.getUndoController().clear();
		assertTrue(service.replaceAssignment(completed.source, List.of(completed.destination), this, true).isEmpty());
		assertEquals(before, snapshot(completed.source));
		assertFalse(completed.project.getUndoController().canUndo());
		completed.project.dispose();
	}

	@Test
	void refusesUnverifiedContourWithoutChangingHistoryOrUndo() {
		Fixture f = fixture(SchedulingType.Kind.FIXED_UNITS, 8L * HOUR);
		f.source.setWorkContourTypeKind(ContourTypes.Kind.FRONT_LOADED);
		f.project.recalculate();
		var before = snapshot(f.source);
		f.project.getUndoController().clear();
		assertThrows(AssignmentService.ReplacementCannotPreserveException.class,
			() -> service.replaceAssignment(f.source, List.of(f.destination), this, true));
		assertEquals(before, snapshot(f.source));
		assertNull(f.task.findAssignment(f.destination));
		assertFalse(f.project.getUndoController().canUndo());
		f.project.dispose();
	}

	@Test
	void refusesDifferentCalendarWithoutMovingRecordedOrPlannedWork() {
		Fixture f = fixture(SchedulingType.Kind.FIXED_DURATION, 16L * HOUR);
		f.source.setActualWork(2L * HOUR, null);
		f.project.recalculate();
		WorkingCalendar different = WorkingCalendar.getStandardBasedInstance();
		long monday = DateTime.dayFloor(START);
		var exception = new WorkDay(monday, monday);
		exception.getWorkingHours().setNonWorking();
		different.addOrReplaceException(exception);
		f.destination.setWorkCalendar(different);
		var before = snapshot(f.source);
		var peer = snapshot(f.peer);
		f.project.getUndoController().clear();
		assertThrows(AssignmentService.ReplacementCannotPreserveException.class,
			() -> service.canReplaceAssignments(List.of(f.source), List.of(f.destination)));
		assertThrows(AssignmentService.ReplacementCannotPreserveException.class,
			() -> service.replaceAssignment(f.source, List.of(f.destination), this, true));
		assertEquals(before, snapshot(f.source));
		assertEquals(peer, snapshot(f.peer));
		assertNull(f.task.findAssignment(f.destination));
		assertFalse(f.project.getUndoController().canUndo());
		f.project.dispose();
	}

	@Test
	void wholeTaskSelectionRefusesBeforeMutationAndOneUndoRestoresBothWhenValid() {
		Fixture f = fixture(SchedulingType.Kind.FIXED_UNITS, 8L * HOUR);
		var secondTask = (NormalTask) f.project.createLocalTaskNode(null).getImpl();
		secondTask.getCurrentSchedule().setStart(START);
		secondTask.setDuration(8L * HOUR);
		secondTask.setSchedulingType(SchedulingType.Kind.FIXED_UNITS);
		secondTask.setEffortDriven(false);
		Assignment secondSource = service.newAssignment(secondTask, f.original, 1D, 0L, this);
		secondSource.setWorkContourTypeKind(ContourTypes.Kind.BACK_LOADED);
		f.project.recalculate();
		var undo = f.project.getUndoController();
		undo.clear();
		var sources = List.of(f.source, secondSource);
		var destination = List.of(f.destination);
		var before = snapshot(f.source);
		var secondBefore = snapshot(secondSource);
		long revision = f.project.getMutationState().revision();
		assertThrows(AssignmentService.ReplacementCannotPreserveException.class,
			() -> service.canReplaceAssignments(sources, destination));
		assertThrows(AssignmentService.ReplacementCannotPreserveException.class,
			() -> service.replaceAssignments(sources, destination, this, true));
		assertEquals(before, snapshot(f.source));
		assertEquals(secondBefore, snapshot(secondSource));
		assertNull(f.task.findAssignment(f.destination));
		assertNull(secondTask.findAssignment(f.destination));
		assertEquals(revision, f.project.getMutationState().revision());
		assertFalse(undo.canUndo());

		secondSource.setWorkContourTypeKind(ContourTypes.Kind.FLAT);
		f.project.recalculate();
		undo.clear();
		assertTrue(service.canReplaceAssignments(sources, destination));
		var moved = service.replaceAssignments(sources, destination, this, true);
		assertEquals(2, moved.size());
		assertSame(moved.getFirst(), f.task.findAssignment(f.destination));
		assertSame(moved.getLast(), secondTask.findAssignment(f.destination));
		undo.undo();
		assertSame(f.source, f.task.findAssignment(f.original));
		assertSame(secondSource, secondTask.findAssignment(f.original));
		assertNull(f.task.findAssignment(f.destination));
		assertNull(secondTask.findAssignment(f.destination));
		assertFalse(undo.canUndo());
		undo.redo();
		assertSame(moved.getFirst(), f.task.findAssignment(f.destination));
		assertSame(moved.getLast(), secondTask.findAssignment(f.destination));
		f.project.dispose();
	}

	@Test
	void retainsUnrepresentableExistingPrecisionRatherThanSilentlyQuantizingOnMpoSave() {
		var delay = fixture(SchedulingType.Kind.FIXED_UNITS, 8L * HOUR);
		delay.source.setDelay(4L * HOUR - 61_000L);
		delay.source.adjustRemainingDuration(121_000L, false);
		delay.project.recalculate();
		assertDoesNotMutate(delay);

		var units = fixture(SchedulingType.Kind.FIXED_UNITS, 8L * HOUR);
		units.source.forceUnits(1D / 3D);
		units.project.recalculate();
		assertDoesNotMutate(units);
	}

	private void assertDoesNotMutate(Fixture fixture) {
		var old = snapshot(fixture.source);
		fixture.project.getUndoController().clear();
		assertThrows(AssignmentService.ReplacementCannotPreserveException.class,
			() -> service.replaceAssignment(fixture.source, List.of(fixture.destination), this, true));
		assertEquals(old, snapshot(fixture.source));
		assertNull(fixture.task.findAssignment(fixture.destination));
		assertFalse(fixture.project.getUndoController().canUndo());
		fixture.project.dispose();
	}

	@Test
	void enteredOrValidatedZeroWorkTimesheetIsHistoryRatherThanAnUnstartedAssignment() {
		for (TimesheetStatus.Kind status : List.of(TimesheetStatus.Kind.ENTERED, TimesheetStatus.Kind.VALIDATED)) {
			var fixture = fixture(SchedulingType.Kind.FIXED_UNITS, 8L * HOUR);
			fixture.source.setTimesheetStatus(status);
			fixture.source.setLastTimesheetUpdate(START);
			assertEquals(0L, fixture.source.getActualWork(null));
			assertDoesNotMutate(fixture);
			assertSame(fixture.source, fixture.task.findAssignment(fixture.original));
			assertEquals(status, fixture.source.getTimesheetStatusKind());
			assertEquals(START, fixture.source.getLastTimesheetUpdate());
			assertEquals(status == TimesheetStatus.Kind.VALIDATED, fixture.source.isPendingTimesheetUpdate());
		}
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void failedPostValidationReleasesOnlyNewLeasesAndNeverPublishesDirty(boolean alreadyDirty, @TempDir Path folder) throws Exception {
		var f = fixture(SchedulingType.Kind.FIXED_UNITS, 8L * HOUR);
		var second = createPeerTask(f.project, "Will roll back");
		var alreadyDone = createPeerTask(f.project, "No work to move");
		var secondSource = service.newAssignment(second, f.original, 1D, 0L, this);
		var completed = service.newAssignment(alreadyDone, f.original, 1D, 0L, this);
		completed.setActualWork(completed.getWork(null), null);
		f.project.recalculate();
		var target = new PostValidationFailingResource(f.project.getResourcePool(), second);
		f.project.getResourcePool().addAndInitializeId(target);
		var before = snapshot(f.source);
		var secondBefore = snapshot(secondSource);
		var completedBefore = snapshot(completed);
		for (var saved : List.of(f.task, second, alreadyDone)) saved.setDirty(false);
		for (var saved : List.of(f.source, f.peer, secondSource, completed)) saved.setDirty(false);
		f.project.markSaved(); // Same clean transition used after a successful normal save.
		if (alreadyDirty) {
			f.source.setDirty(true);
			alreadyDone.setDirty(true); // Unrelated/nonplanned task; must remain dirty.
			f.project.setDirty(true);
		}
		var dirtyBefore = f.project.captureDirtyState();
		long taskSavedStart = f.task.getLastSavedStart(), taskSavedFinish = f.task.getLastSavedFinish();
		long docRevision = f.project.getMutationState().revision();
		long poolRevision = f.project.getResourcePool().getCoordinationRevision();
		var dirtyNotifications = new ArrayList<Boolean>();
		f.project.addProjectListener(new ProjectListener() {
			@Override public void groupDirtyChanged(ProjectEvent event) {
				dirtyNotifications.add(f.project.isGroupDirty());
			}
			@Override public void nameChanged(ProjectEvent event) { }
		});
		f.project.getUndoController().clear();
		Path shared = Files.writeString(folder.resolve("project.mpo"), "task lease fixture");
		var mine = new CollaborationSession(f.project, shared.toString(), "first editor");
		var other = new CollaborationSession(f.project, shared.toString(), "second editor");
		f.project.setCollaborationSession(mine);
		try {
			EventQueue.invokeAndWait(() -> {
				assertTrue(mine.tryAcquireTaskLock(f.task), "simulate a lease already owned before Replace");
				assertThrows(AssignmentService.ReplacementCannotPreserveException.class, () ->
					service.replaceAssignments(List.of(f.source, secondSource, completed), List.of(target), this, true));
				assertTrue(target.attachedToBoth, "test must reach the second staged attachment before post-validation");
				assertEquals(Set.of(f.task.getUniqueId()), mine.getLocalLocks(), "no-op and rolled-back tasks must not stay leased");
				assertTrue(other.tryAcquireTaskLock(second), "another editor must be able to edit the rolled-back task");
				assertTrue(other.tryAcquireTaskLock(alreadyDone), "no-op assignment must not take a lease");
				assertFalse(other.tryAcquireTaskLock(f.task), "a previously owned lease must not be released");

				int attempted = target.attachments;
				var blocked = assertThrows(CollaborationSession.TaskEditLockedException.class, () ->
					service.replaceAssignments(List.of(f.source, secondSource), List.of(target), this, true));
				assertSame(second, blocked.task());
				assertEquals("second editor", blocked.owner());
				assertEquals(attempted, target.attachments, "a denied lease must not enter the model transaction");
				assertEquals(Set.of(f.task.getUniqueId()), mine.getLocalLocks());
			});
			assertEquals(before, snapshot(f.source));
			assertEquals(secondBefore, snapshot(secondSource));
			assertEquals(completedBefore, snapshot(completed));
			assertSame(f.source, f.task.findAssignment(f.original));
			assertSame(secondSource, second.findAssignment(f.original));
			assertFalse(second.isEffortDriven(), "post-validation rollback restores the task mode");
			assertNull(f.task.findAssignment(target));
			assertNull(second.findAssignment(target));
			assertFalse(f.project.getUndoController().canUndo());
			assertEquals(dirtyBefore, f.project.captureDirtyState());
			assertEquals(alreadyDirty, f.project.needsSaving(), "a refused command must not put up a false save prompt");
			assertEquals(alreadyDirty, f.task.isDirty());
			assertFalse(second.isDirty());
			assertEquals(alreadyDirty, alreadyDone.isDirty(), "a nonplanned task's original dirty state is preserved");
			assertEquals(alreadyDirty, f.source.isDirty());
			assertFalse(f.peer.isDirty());
			assertFalse(secondSource.isDirty());
			assertFalse(completed.isDirty());
			assertEquals(taskSavedStart, f.task.getLastSavedStart());
			assertEquals(taskSavedFinish, f.task.getLastSavedFinish());
			assertEquals(docRevision, f.project.getMutationState().revision());
			assertEquals(poolRevision, f.project.getResourcePool().getCoordinationRevision());
			assertTrue(dirtyNotifications.isEmpty(), "a refused edit must not send transient ProjectListener dirty events");
		} finally {
			f.project.setCollaborationSession(null);
			mine.stop();
			other.stop();
			f.project.dispose();
		}
	}

	@Test
	void validReplacementPublishesOneDirtyNotificationAfterTheNewAssignmentIsVisible() {
		var fixture = fixture(SchedulingType.Kind.FIXED_UNITS, 8L * HOUR);
		fixture.task.setDirty(false);
		fixture.project.markSaved();
		var committed = new ArrayList<Assignment>();
		fixture.project.addProjectListener(new ProjectListener() {
			@Override public void groupDirtyChanged(ProjectEvent event) {
				assertTrue(fixture.project.needsSaving());
				assertTrue(fixture.task.isDirty());
				committed.add(fixture.task.findAssignment(fixture.destination));
			}
			@Override public void nameChanged(ProjectEvent event) { }
		});
		var created = service.replaceAssignment(fixture.source, List.of(fixture.destination), this, true);
		assertEquals(created, committed);
		assertEquals(1, committed.size());
		fixture.project.dispose();
	}

	@Test
	void unrelatedNestedEditRemainsDirtyAndNotifiedDespiteLateReplaceRejection() {
		var fixture = fixture(SchedulingType.Kind.FIXED_UNITS, 8L * HOUR);
		var unrelated = createPeerTask(fixture.project, "Before");
		var target = new ResourceImpl(new EnterpriseResource(fixture.project.getResourcePool())) {
			@Override public void addAssignment(Assignment assignment) {
				super.addAssignment(assignment);
				fixture.project.runAtomicModelCommand(markApplied -> {
					markApplied.run();
					unrelated.setName("Independent edit");
					unrelated.setDirty(true);
					return true;
				}, Boolean.TRUE::equals, value -> value);
				fixture.task.setEffortDriven(true); // Late mismatch with the staged plan.
			}
		};
		fixture.project.getResourcePool().addAndInitializeId(target);
		fixture.project.recalculate();
		fixture.task.setDirty(false);
		unrelated.setDirty(false);
		fixture.project.markSaved();
		var notices = new ArrayList<Boolean>();
		fixture.project.addProjectListener(new ProjectListener() {
			@Override public void groupDirtyChanged(ProjectEvent event) { notices.add(fixture.project.isGroupDirty()); }
			@Override public void nameChanged(ProjectEvent event) { }
		});

		assertThrows(AssignmentService.ReplacementCannotPreserveException.class,
			() -> service.replaceAssignment(fixture.source, List.of(target), this, true));
		assertSame(fixture.source, fixture.task.findAssignment(fixture.original));
		assertNull(fixture.task.findAssignment(target));
		assertFalse(fixture.task.isDirty());
		assertEquals("Independent edit", unrelated.getName());
		assertTrue(unrelated.isDirty());
		assertTrue(fixture.project.needsSaving(), "the unrelated surviving edit still needs to be saved");
		assertEquals(List.of(true), notices, "only the actual unrelated edit must be visible to listeners");
		fixture.project.dispose();
	}

	@ParameterizedTest
	@ValueSource(strings = {"atomic-refusal", "atomic-success", "non-atomic-applied"})
	void publicTransactionObserverOwnsItsOwnSelectedTaskEdit(String mode) {
		boolean succeeds = "atomic-success".equals(mode); // a command that fails after writing is taken back (#410)
		var fixture = fixture(SchedulingType.Kind.FIXED_UNITS, 8L * HOUR);
		var selected = createPeerTask(fixture.project, "Before");
		var secondSource = service.newAssignment(selected, fixture.original, 1D, 0L, this);
		fixture.project.recalculate();
		var before = snapshot(secondSource);
		fixture.task.setDirty(false);
		selected.setDirty(false);
		fixture.project.markSaved();
		fixture.project.getUndoController().clear();
		var notices = new ArrayList<Boolean>();
		fixture.project.addProjectListener(new ProjectListener() {
			@Override public void groupDirtyChanged(ProjectEvent event) { notices.add(fixture.project.isGroupDirty()); }
			@Override public void nameChanged(ProjectEvent event) { }
		});
		var didRun = new AtomicBoolean();
		fixture.project.getMultipleTransactionManager().addListener(event -> {
			if (!event.isFinalEnd() || !didRun.compareAndSet(false, true)) return;
			if ("non-atomic-applied".equals(mode)) {
				assertThrows(IllegalStateException.class, () -> fixture.project.runModelMutation(markApplied -> {
					markApplied.run();
					selected.setName("Observer edit");
					selected.setDirty(true);
					throw new IllegalStateException("The applied operation reported another error");
				}));
			} else if (succeeds) {
				fixture.project.runAtomicModelCommand(markApplied -> {
					markApplied.run();
					selected.setName("Observer edit");
					selected.setDirty(true);
					return true;
				}, Boolean.TRUE::equals, value -> value);
			} else {
				assertThrows(IllegalStateException.class, () -> fixture.project.runAtomicModelCommand(markApplied -> {
					selected.setDirty(true);
					throw new IllegalStateException("Nested change did not commit");
				}, Boolean.TRUE::equals, value -> value));
			}
			// Reject the outer selection late, after the ordinary links were created.
			selected.setEffortDriven(true);
		});
		assertThrows(AssignmentService.ReplacementCannotPreserveException.class,
			() -> service.replaceAssignments(List.of(fixture.source, secondSource), List.of(fixture.destination), this, true));
		assertTrue(didRun.get(), "use the real synchronous public transaction observer");
		assertSame(secondSource, selected.findAssignment(fixture.original));
		assertNull(selected.findAssignment(fixture.destination));
		assertEquals(before, snapshot(secondSource));
		assertFalse(selected.isEffortDriven());
		assertFalse(fixture.task.isDirty());
		assertEquals(succeeds ? "Observer edit" : "Before", selected.getName());
		assertEquals(succeeds, selected.isDirty());
		assertEquals(succeeds, fixture.project.needsSaving());
		assertEquals(succeeds ? List.of(true) : List.of(), notices);
		assertFalse(fixture.project.getUndoController().canUndo());
		fixture.project.dispose();
	}

	private NormalTask createPeerTask(Project project, String name) {
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.getCurrentSchedule().setStart(START);
		task.setDuration(8L * HOUR);
		task.setSchedulingType(SchedulingType.Kind.FIXED_UNITS);
		task.setEffortDriven(false);
		return task;
	}

	private static final class PostValidationFailingResource extends ResourceImpl {
		private final NormalTask affected;
		private int attachments;
		private boolean attachedToBoth;

		private PostValidationFailingResource(ResourcePool pool, NormalTask affected) {
			super(new EnterpriseResource(pool));
			this.affected = affected;
		}

		@Override public void addAssignment(Assignment assignment) {
			super.addAssignment(assignment);
			attachments++;
			if (assignment.getTask() == affected) {
				attachedToBoth = attachments == 2;
				affected.setEffortDriven(true);
			}
		}
	}

	private List<Object> snapshot(Assignment a) {
		return List.of(a.getStart(), a.getEnd(), a.getWork(null), a.getActualWork(null), a.getRemainingWork(),
			a.getUnits(), a.getStop(), a.getActualCost(null));
	}
}

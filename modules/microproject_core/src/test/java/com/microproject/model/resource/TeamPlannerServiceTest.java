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
package com.microproject.model.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.field.FieldContext;
import com.microproject.i18n.Messages;
import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.options.CalendarOption;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.assignment.contour.AbstractContourBucket;
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.assignment.contour.PersonalContour;
import com.microproject.model.assignment.contour.PersonalContourBucket;
import com.microproject.model.assignment.timesheet.TimesheetStatus;
import com.microproject.model.availability.Availability;
import com.microproject.model.availability.AvailabilityTable;
import com.microproject.interval.InvalidValueObjectForIntervalException;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.format.SheetTextFormat;
import com.microproject.model.format.SheetTextStyleCategory;
import com.microproject.model.format.SheetTextStyles;
import com.microproject.model.costing.CostRate;
import com.microproject.model.costing.CostRateIndex;
import com.microproject.model.time.ImmutableInterval;
import com.microproject.schedule.ConstraintType;
import com.microproject.schedule.SchedulingType;
import com.microproject.schedule.ScheduleEventListener;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectEvent;
import com.microproject.model.task.ProjectListener;
import com.microproject.undo.DataFactoryUndoController;

class TeamPlannerServiceTest {
	@Test void placeholderOnlyTaskAppearsInBothLaneAndUnassignedListAcrossResourceChanges() {
		Fixture f = fixture();
		NormalTask task = task(f.project, "Ordinary unassigned task");
		var service = new TeamPlannerService();
		var assignments = AssignmentService.getInstance();
		assertEquals(1, task.getAssignments().size(), "normal creation supplies its own placeholder");
		Assignment placeholder = (Assignment) task.getAssignments().get(0);
		assertTrue(placeholder.isDefault());
		assertUnassignedProjectionHasNoSideEffects(f.project, task, service, true);
		assertTrue(service.slots(f.project).stream().anyMatch(slot ->
			slot.task() == task && slot.resource() == ResourceImpl.getUnassignedInstance()));

		Assignment actual = assignments.newAssignment(task, f.first, 1D, 0L, this);
		assertUnassignedProjectionHasNoSideEffects(f.project, task, service, false);
		assertTrue(service.slots(f.project).stream().anyMatch(slot -> slot.task() == task && slot.resource() == f.first));
		assignments.remove(actual, this, false);
		assertEquals(1, task.getAssignments().size());
		assertTrue(((Assignment) task.getAssignments().get(0)).isDefault(), "last-resource removal restores placeholder");
		assertUnassignedProjectionHasNoSideEffects(f.project, task, service, true);
		assertTrue(service.slots(f.project).stream().anyMatch(slot ->
			slot.task() == task && slot.resource() == ResourceImpl.getUnassignedInstance()));
	}

	/** Issue #4251: the shared unassigned placeholder has no capacity, so its work is never overallocated. */
	@Test void unassignedTasksAreNeverOverallocatedAcrossDocumentsAndParallelWork() {
		Fixture firstDocument = fixture();
		Fixture secondDocument = fixture();
		NormalTask first = task(firstDocument.project, "First unassigned");
		NormalTask parallel = task(firstDocument.project, "Parallel unassigned");
		TeamPlannerService service = new TeamPlannerService();
		Resource unassigned = ResourceImpl.getUnassignedInstance();
		assertTrue(service.slots(firstDocument.project).stream().anyMatch(slot ->
			slot.task() == first && slot.resource() == unassigned), "fixture");
		AssignmentService assignments = AssignmentService.getInstance();
		var real = assignments.newAssignment(parallel, firstDocument.first, 1D, 0L, this);
		assignments.remove(real, this, false);
		assertTrue(parallel.getAssignments().stream().anyMatch(value -> value instanceof Assignment a && a.isDefault()));
		assertFalse(TeamPlannerService.isOverallocated(unassigned), "the unassigned row has no capacity");
		assertFalse(service.isOverallocated(first), "parallel unassigned work does not overload a capacity");
		assertFalse(service.isOverallocated(parallel), "parallel unassigned work does not overload a capacity");
		assertTrue(service.overallocatedTasks(firstDocument.project).isEmpty());
		assertTrue(service.slots(firstDocument.project).stream().noneMatch(TeamPlannerService.Slot::overallocated));

		NormalTask other = task(secondDocument.project, "Unassigned after removing a resource");
		var removed = assignments.newAssignment(other, secondDocument.first, 1D, 0L, this);
		assignments.remove(removed, this, false);
		assertTrue(other.getAssignments().stream().anyMatch(value -> value instanceof Assignment a && a.isDefault()));
		assertFalse(service.isOverallocated(first), "another document's edit must not mark this task overallocated");
		assertTrue(service.slots(firstDocument.project).stream().noneMatch(TeamPlannerService.Slot::overallocated));

		NormalTask realFirst = task(firstDocument.project, "Real resource first");
		NormalTask realSecond = task(firstDocument.project, "Real resource second");
		assignments.newAssignment(realFirst, firstDocument.first, 1D, 0L, this);
		assignments.newAssignment(realSecond, firstDocument.first, 1D, 0L, this);
		firstDocument.project.recalculate();
		assertTrue(TeamPlannerService.isOverallocated(firstDocument.first),
			"a real resource with overlapping full-time assignments is still overallocated");
	}

	@Test void emptyInactiveAndUnscheduledTasksKeepTheirExistingListContracts() {
		Fixture f = fixture();
		NormalTask empty = task(f.project, "Empty imported assignment list");
		empty.removeAssignment((Assignment) empty.getAssignments().get(0));
		assertTrue(empty.getAssignments().isEmpty());
		NormalTask inactive = task(f.project, "Inactive");
		inactive.setInactiveTask(true);
		NormalTask unscheduled = task(f.project, "Unscheduled");
		unscheduled.setManuallyScheduled(true);
		unscheduled.getCurrentSchedule().setStart(0L);
		unscheduled.getCurrentSchedule().setFinish(0L);
		var service = new TeamPlannerService();
		assertUnassignedProjectionHasNoSideEffects(f.project, empty, service, true);
		assertUnassignedProjectionHasNoSideEffects(f.project, inactive, service, false);
		assertUnassignedProjectionHasNoSideEffects(f.project, unscheduled, service, true);
		assertTrue(service.unscheduledTasks(f.project).contains(unscheduled));
		assertFalse(service.unscheduledTasks(f.project).contains(empty));
	}

	@ParameterizedTest
	@ValueSource(ints = {ResourceType.MATERIAL, ResourceType.COST})
	void nonLaborResourceStillCountsAsARealAssignment(int resourceType) {
		Fixture f = fixture();
		NormalTask task = task(f.project, "Nonlabor assignment");
		f.first.setResourceType(resourceType);
		AssignmentService.getInstance().newAssignment(task, f.first, 1D, 0L, this);
		assertTrue(task.getAssignments().stream().anyMatch(value -> value instanceof Assignment assignment
			&& assignment.getResource() == f.first && !assignment.isDefault()));
		assertUnassignedProjectionHasNoSideEffects(f.project, task, new TeamPlannerService(), false);
	}

	@Test void sharedPoolDoesNotAddForeignUnassignedTasksToTheActiveProjectList() {
		Fixture owner = fixture();
		Fixture sharer = fixture();
		owner.project.setName("Owner");
		sharer.project.setName("Sharer");
		owner.first.setUniqueId(9001L);
		sharer.first.setUniqueId(9001L);
		NormalTask ownerTask = task(owner.project, "Owner unassigned");
		NormalTask sharerTask = task(sharer.project, "Sharer unassigned");
		SharedResourcePoolService.getInstance().share(sharer.project, owner.project,
			SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
		var service = new TeamPlannerService();
		assertTrue(service.slots(owner.project).stream().anyMatch(slot -> slot.task() == sharerTask));
		assertUnassignedProjectionHasNoSideEffects(owner.project, ownerTask, service, true);
		assertUnassignedProjectionHasNoSideEffects(sharer.project, sharerTask, service, true);
		assertFalse(service.unassignedTasks(owner.project).stream().anyMatch(task -> task == sharerTask));
	}

	private static void assertUnassignedProjectionHasNoSideEffects(Project project, NormalTask task,
			TeamPlannerService service, boolean expected) {
		var original = List.copyOf(task.getAssignments());
		long revision = project.getMutationState().revision();
		boolean dirty = project.needsSaving();
		var undo = project.getUndoController().getUndoNames(10);
		var redo = project.getUndoController().getRedoNames(10);
		assertEquals(expected, service.unassignedTasks(project).stream().anyMatch(value -> value == task));
		assertEquals(original.size(), task.getAssignments().size());
		for (int index = 0; index < original.size(); index++)
			assertSame(original.get(index), task.getAssignments().get(index));
		assertEquals(revision, project.getMutationState().revision());
		assertEquals(dirty, project.needsSaving());
		assertEquals(undo, project.getUndoController().getUndoNames(10));
		assertEquals(redo, project.getUndoController().getRedoNames(10));
	}

	@Test void detectsConcurrentOverloadButExcludesInactiveWork() {
		Fixture fixture = fixture(); NormalTask first = task(fixture.project, "First"); NormalTask second = task(fixture.project, "Second");
		AssignmentService.getInstance().newAssignment(first, fixture.first, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, fixture.first, 1D, 0L, this);
		TeamPlannerService service = new TeamPlannerService();
		assertTrue(service.slots(fixture.project).stream().anyMatch(TeamPlannerService.Slot::overallocated));
		assertEquals(List.of(first, second), service.overallocatedTasks(fixture.project),
			"navigation candidates must follow the active project's outline order");
		second.setInactiveTask(true);
		assertFalse(service.slots(fixture.project).stream().anyMatch(TeamPlannerService.Slot::overallocated));
		assertTrue(service.overallocatedTasks(fixture.project).isEmpty(),
			"inactive work must not remain a Next Overallocation target");
	}

	@Test void reschedulesAndReassignsThroughUndoAwareServices() {
		Fixture fixture = fixture(); NormalTask task = task(fixture.project, "Move me");
		var assignment = AssignmentService.getInstance().newAssignment(task, fixture.first, 1D, 0L, this);
		TeamPlannerService service = new TeamPlannerService(); long newStart = fixture.project.getWorkCalendar().add(task.getStart(), day() * 2L, false);
		service.reschedule(task, newStart, this);
		assertEquals(ConstraintType.SNET, task.getConstraintType());
		var replacement = service.reassign(assignment, fixture.second, this);
		assertEquals(fixture.second, replacement.getResource());
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void verticalDropAndDirectReassignPreserveTheOrdinaryReplacementWindow(boolean recordedActuals) {
		MoveFixture expected = moveFixture(recordedActuals);
		long normalStart = recordedActuals ? expected.source.getResume() : expected.source.getStart();
		Assignment movedByDialog = AssignmentService.getInstance()
			.replaceAssignment(expected.source, List.of(expected.fixture.second), this, true).getFirst();
		expected.fixture.project.recalculate();
		assertEquals(normalStart, movedByDialog.getStart(), "ordinary Replace follows the remaining work window");
		Work afterDialog = Work.from(movedByDialog);
		Work historical = Work.from(expected.task.findAssignment(expected.fixture.first));

		for (boolean useDrag : new boolean[] {false, true}) {
			MoveFixture move = moveFixture(recordedActuals);
			var undo = move.fixture.project.getUndoController();
			Work sourceBefore = Work.from(move.source);
			Work peerBefore = Work.from(move.peer);
			long start = move.task.getStart();
			boolean effortDriven = move.task.isEffortDriven();
			int constraint = move.task.getConstraintType();
			TeamPlannerService team = new TeamPlannerService();
			Assignment moved = useDrag
				? team.applyDrag(move.source, move.fixture.second, null, false, this)
				: team.reassign(move.source, move.fixture.second, this);

			assertSame(moved, move.task.findAssignment(move.fixture.second));
			assertEquals(historical, Work.from(move.task.findAssignment(move.fixture.first)),
				"vertical reassignment must preserve the source exactly as Assign Resources → Replace does");
			var vertical = Work.from(moved);
			assertEquals(afterDialog, vertical);
			assertEquals(movedByDialog.getStart(), moved.getStart());
			assertEquals(movedByDialog.getEnd(), moved.getEnd());
			if (recordedActuals) {
				assertSame(move.source, move.task.findAssignment(move.fixture.first));
				assertEquals(sourceBefore.actual(), move.source.getActualWork(null));
				assertEquals(0L, move.source.getRemainingWork());
				assertEquals(sourceBefore.remaining(), moved.getRemainingWork());
			} else {
				assertNull(move.task.findAssignment(move.fixture.first));
			}
			assertSame(move.peer, move.task.findAssignment(move.peer.getResource()));
			assertEquals(peerBefore, Work.from(move.peer), "the unrelated co-assignment must not change");
			assertEquals(start, move.task.getStart(), "vertical moves do not impose a date constraint");
			assertEquals(constraint, move.task.getConstraintType());
			assertEquals(effortDriven, move.task.isEffortDriven(), "the task's scheduling mode must not change");

			assertTrue(undo.canUndo());
			undo.undo();
			assertFalse(undo.canUndo(), "one undo reverses the entire Team Planner edit");
			assertSame(move.source, move.task.findAssignment(move.fixture.first));
			assertEquals(sourceBefore, Work.from(move.source));
			assertNull(move.task.findAssignment(move.fixture.second));
			assertEquals(peerBefore, Work.from(move.peer));
			undo.redo();
			assertSame(moved, move.task.findAssignment(move.fixture.second));
			assertEquals(historical, Work.from(move.task.findAssignment(move.fixture.first)));
			assertEquals(vertical, Work.from(moved));
			assertEquals(peerBefore, Work.from(move.peer));
		}
	}

	@Test
	void sameOrAlreadyAssignedResourceAndReadOnlyTaskLeaveOriginalWorkIntact() {
		MoveFixture move = moveFixture(true);
		TeamPlannerService team = new TeamPlannerService();
		var undo = move.fixture.project.getUndoController();
		Work before = Work.from(move.source);
		Work peerBefore = Work.from(move.peer);
		assertSame(move.source, team.reassign(move.source, move.fixture.first, this));
		assertSame(move.source, team.applyDrag(move.source, move.peer.getResource(), null, false, this));
		long start = move.task.getStart();
		int constraint = move.task.getConstraintType();
		long later = move.fixture.project.getWorkCalendar().add(start, 3L * day(), false);
		assertSame(move.source, team.applyDrag(move.source, move.peer.getResource(), later, false, this));
		assertEquals(start, move.task.getStart(), "an invalid destination must not leave a date-only mutation");
		assertEquals(constraint, move.task.getConstraintType());
		assertEquals(before, Work.from(move.source));
		assertSame(move.source, move.task.findAssignment(move.fixture.first));
		assertEquals(peerBefore, Work.from(move.peer));
		assertFalse(undo.canUndo(), "a no-op drop must not create an undo entry");

		move.fixture.project.setReadOnly(true);
		assertThrows(IllegalArgumentException.class, () -> team.reassign(move.source, move.fixture.second, this));
		assertThrows(IllegalArgumentException.class, () -> team.applyDrag(move.source, move.fixture.second, null, false, this));
		assertEquals(before, Work.from(move.source));
		assertEquals(peerBefore, Work.from(move.peer));
		assertNull(move.task.findAssignment(move.fixture.second));
		assertFalse(undo.canUndo());
	}

	@Test
	void aZeroActualMoveKeepsFractionalUnitsDelayAndNativeSingleUndo() {
		Fixture fixture = fixture();
		NormalTask task = task(fixture.project, "Unstarted and delayed");
		long delay = day() / 4;
		AssignmentService service = AssignmentService.getInstance();
		Assignment source = service.newAssignment(task, fixture.first, 0.6D, delay, this);
		fixture.project.recalculate();
		double units = source.getUnits();
		assertEquals(0.6D, units, 0.000001);
		assertEquals(delay, source.getDelay());
		var undo = fixture.project.getUndoController();
		undo.clear();
		int constraint = task.getConstraintType();
		long start = task.getStart();

		Assignment moved = new TeamPlannerService().applyDrag(source, fixture.second, null, false, this);
		assertEquals(units, moved.getUnits(), 0.000001);
		assertEquals(delay, moved.getDelay());
		assertEquals(start, task.getStart());
		assertEquals(constraint, task.getConstraintType());
		assertNull(task.findAssignment(fixture.first));
		undo.undo();
		assertFalse(undo.canUndo());
		assertSame(source, task.findAssignment(fixture.first));
		undo.redo();
		assertSame(moved, task.findAssignment(fixture.second));
		assertEquals(units, moved.getUnits(), 0.000001);
		assertEquals(delay, moved.getDelay());
	}

	@Test
	void soloUnstartedAssignmentCanBeUnassignedThenPromotedButRecordedOrSharedWorkCannot() {
		Fixture fixture = fixture();
		NormalTask single = task(fixture.project, "Solo unstarted");
		long delay = day() / 4;
		AssignmentService service = AssignmentService.getInstance();
		Assignment source = service.newAssignment(single, fixture.first, 0.6D, delay, this);
		var undo = fixture.project.getUndoController();
		fixture.project.recalculate();
		undo.clear();
		Work original = Work.from(source);
		Resource unassigned = ResourceImpl.getUnassignedInstance();
		TeamPlannerService team = new TeamPlannerService();
		Assignment placeholder = team.applyDrag(source, unassigned, null, false, this);
		assertSame(placeholder, single.findAssignment(unassigned));
		assertEquals(1, single.getAssignments().size());
		assertFalse(single.hasRealAssignments());
		assertEquals(original, Work.from(placeholder));
		undo.undo();
		assertFalse(undo.canUndo());
		assertSame(source, single.findAssignment(fixture.first));
		assertEquals(original, Work.from(source));
		undo.redo();
		assertSame(placeholder, single.findAssignment(unassigned));
		assertEquals(original, Work.from(placeholder));

		Assignment promoted = team.applyDrag(placeholder, fixture.second, null, false, this);
		assertSame(promoted, single.findAssignment(fixture.second));
		assertNull(single.findAssignment(unassigned));
		assertEquals(original, Work.from(promoted));

		for (boolean recorded : new boolean[] {false, true}) {
			MoveFixture shared = moveFixture(recorded);
			Work before = Work.from(shared.source);
			assertThrows(IllegalArgumentException.class,
				() -> team.applyDrag(shared.source, unassigned, null, false, this));
			assertNull(shared.task.findAssignment(unassigned));
			assertEquals(before, Work.from(shared.source));
			assertFalse(shared.fixture.project.getUndoController().canUndo());
		}
	}

	@Test
	void noRemainingWorkAndRecordedUnassignedWorkCannotBecomeAnotherResource() {
		MoveFixture move = moveFixture(true);
		TeamPlannerService team = new TeamPlannerService();
		move.source.setActualWork(move.source.getWork(null), null);
		move.fixture.project.recalculate();
		move.fixture.project.getUndoController().clear();
		assertEquals(0L, move.source.getRemainingWork());
		Work historic = Work.from(move.source);
		assertSame(move.source, team.applyDrag(move.source, move.fixture.second, null, false, this));
		assertEquals(historic, Work.from(move.source));
		assertNull(move.task.findAssignment(move.fixture.second));
		assertFalse(move.fixture.project.getUndoController().canUndo());

		Fixture fixture = fixture();
		NormalTask task = task(fixture.project, "Unassigned historical");
		Resource unassigned = ResourceImpl.getUnassignedInstance();
		Assignment placeholder = task.findAssignment(unassigned);
		placeholder.setActualWork(placeholder.getWork(null) / 3, null);
		fixture.project.recalculate();
		assertTrue(placeholder.getActualWork(null) > 0);
		Work original = Work.from(placeholder);
		fixture.project.getUndoController().clear();
		assertThrows(IllegalArgumentException.class, () -> team.applyDrag(placeholder, fixture.second, null, false, this));
		assertSame(placeholder, task.findAssignment(unassigned));
		assertEquals(original, Work.from(placeholder));
		assertNull(task.findAssignment(fixture.second));
		assertFalse(fixture.project.getUndoController().canUndo());
	}

	@Test
	void importedActualWorkBucketsStayOnTheSourceAcrossReplacementReplay() {
		MoveFixture move = moveFixture(false);
		long hour = WorkCalendar.MILLIS_IN_HOUR;
		move.source.setImportedTimephasedWork(
			PersonalContour.getInstance(new AbstractContourBucket[] {
				PersonalContourBucket.getInstance(hour, 1D),
				PersonalContourBucket.getInstance(hour, 0D),
				PersonalContourBucket.getInstance(hour, 0.5D) }),
			PersonalContour.getInstance(new AbstractContourBucket[] {
				PersonalContourBucket.getInstance(3L * hour, 0D),
				PersonalContourBucket.getInstance(3L * hour, 1D) }));
		Work historic = Work.from(move.source);
		long start = move.source.getStart();
		long taskActualStart = move.task.getActualStart();
		List<Long> buckets = actualWorkBuckets(move.source, start, hour);
		assertEquals(List.of(hour, 0L, hour / 2), buckets);
		assertTrue(historic.remaining() > 0);
		var undo = move.fixture.project.getUndoController();
		undo.clear();
		var moved = new TeamPlannerService().applyDrag(move.source, move.fixture.second, null, false, this);

		assertEquals(taskActualStart, move.task.getActualStart(), "handover must not create a task-level actual start");
		assertTrue(move.source.hasImportedTimephasedWork());
		assertEquals(buckets, actualWorkBuckets(move.source, start, hour));
		assertEquals(historic.actual(), move.source.getActualWork(null));
		assertEquals(0L, move.source.getRemainingWork());
		assertEquals(historic.remaining(), moved.getRemainingWork());
		assertEquals(0L, moved.getActualWork(null));
		undo.undo();
		assertEquals(taskActualStart, move.task.getActualStart());
		assertEquals(historic, Work.from(move.source));
		assertEquals(buckets, actualWorkBuckets(move.source, start, hour));
		undo.redo();
		assertEquals(taskActualStart, move.task.getActualStart());
		assertEquals(buckets, actualWorkBuckets(move.source, start, hour));
		assertEquals(0L, move.source.getRemainingWork());
		assertEquals(historic.remaining(), moved.getRemainingWork());
	}

	private static List<Long> actualWorkBuckets(Assignment a, long start, long hour) {
		var calendar = a.getEffectiveWorkCalendar();
		List<Long> buckets = new java.util.ArrayList<>();
		for (int i = 0; i < 3; i++) {
			FieldContext context = new FieldContext();
			context.setInterval(new ImmutableInterval(calendar.add(start, i * hour, false),
				calendar.add(start, (i + 1) * hour, true)));
			buckets.add(a.getActualWork(context));
		}
		return List.copyOf(buckets);
	}

	@Test
	void regularHourlyActualCostRemainsWithTheOriginalResourceThroughUndoRedo() {
		MoveFixture move = moveFixture(true);
		move.fixture.first.setStandardRate(new Rate(60D, TimeUnit.HOURS));
		move.fixture.second.setStandardRate(new Rate(120D, TimeUnit.HOURS));
		double actual = move.source.getActualCost(null);
		assertTrue(actual > 0D, "fixture must accrue a real historical hourly cost");
		var undo = move.fixture.project.getUndoController();
		undo.clear();
		Assignment destination = new TeamPlannerService().applyDrag(move.source, move.fixture.second, null, false, this);
		assertEquals(actual, move.source.getActualCost(null));
		assertEquals(0D, destination.getActualCost(null));
		undo.undo();
		assertEquals(actual, move.source.getActualCost(null));
		assertNull(move.task.findAssignment(move.fixture.second));
		undo.redo();
		assertEquals(actual, move.source.getActualCost(null));
		assertEquals(0D, destination.getActualCost(null));
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void changingAProratedPerUseActualCostIsRejectedWithoutPublicationOrLease(boolean nondefaultRate, @TempDir Path folder)
			throws Exception {
		MoveFixture move = moveFixture(true);
		if (nondefaultRate) {
			move.source.setCostRateIndex(CostRateIndex.Kind.B);
			((CostRate) move.fixture.first.getCostRateTable(CostRateIndex.Kind.B).getList().getFirst()).setCostPerUse(100D);
			assertEquals(0D, move.fixture.first.getCostPerUse(), "table A must not catch this fixture");
		} else {
			move.fixture.first.setCostPerUse(100D);
		}
		assertTrue(move.source.isProratedCost());
		double actualCost = move.source.getActualCost(null);
		assertTrue(actualCost > 0D && actualCost < 100D, "the recorded cost already accrued only partly");
		Project project = move.fixture.project;
		Path path = Files.createFile(folder.resolve("cost-lock.mpo"));
		CollaborationSession local = new CollaborationSession(project, path.toString(), "planner");
		CollaborationSession other = new CollaborationSession(project, path.toString(), "other");
		project.setCollaborationSession(local);
		project.getUndoController().clear();
		project.markSaved();
		move.task.setDirty(false);
		long revision = project.getMutationState().revision();
		long poolRevision = project.getResourcePool().getCoordinationRevision();
		try {
			var error = assertThrows(IllegalArgumentException.class,
				() -> new TeamPlannerService().applyDrag(move.source, move.fixture.second, null, false, this));
			assertTrue(error.getMessage().contains("recorded costs"));
			assertEquals(actualCost, move.source.getActualCost(null));
			assertNull(move.task.findAssignment(move.fixture.second));
			assertSame(move.source, move.task.findAssignment(move.fixture.first));
			assertEquals(revision, project.getMutationState().revision());
			assertEquals(poolRevision, project.getResourcePool().getCoordinationRevision());
			assertFalse(project.needsSaving());
			assertFalse(move.task.isDirty());
			assertFalse(project.getUndoController().canUndo());
			assertTrue(other.tryAcquireTaskLock(move.task), "an unsupported cost shape must not take the lease");
		} finally {
			local.stop();
			other.stop();
			project.setCollaborationSession(null);
		}
	}

	@Test
	void collaborationLockConflictRejectsTheWholeDrag(@TempDir Path folder) throws Exception {
		MoveFixture move = moveFixture(true);
		Project project = move.fixture.project;
		Path document = Files.createFile(folder.resolve("locked-move.mpo"));
		CollaborationSession other = new CollaborationSession(project, document.toString(), "other-editor");
		CollaborationSession local = new CollaborationSession(project, document.toString(), "planner-editor");
		project.setCollaborationSession(local);
		try {
			assertTrue(other.tryAcquireTaskLock(move.task));
			assertEquals("other-editor", local.describeLockOwner(move.task));
			project.markSaved();
			move.task.setDirty(false);
			Work before = Work.from(move.source);
			Work peer = Work.from(move.peer);
			long originalStart = move.task.getStart();
			var problem = assertThrows(IllegalArgumentException.class,
				() -> new TeamPlannerService().applyDrag(move.source, move.fixture.second, null, false, this));
			assertEquals(Messages.format("Collaboration.TaskLockedBy", "other-editor"), problem.getMessage());
			assertEquals("other-editor", local.describeLockOwner(move.task));
			assertEquals(originalStart, move.task.getStart());
			assertEquals(before, Work.from(move.source));
			assertEquals(peer, Work.from(move.peer));
			assertNull(move.task.findAssignment(move.fixture.second));
			assertFalse(project.getUndoController().canUndo());
			assertFalse(project.needsSaving());
			assertFalse(move.task.isDirty());
		} finally {
			local.stop();
			other.stop();
			project.setCollaborationSession(null);
		}
	}

	@ParameterizedTest
	@CsvSource({"FIXED_UNITS,1.0", "FIXED_UNITS,0.6", "FIXED_DURATION,1.0", "FIXED_DURATION,0.6",
		"FIXED_WORK,1.0", "FIXED_WORK,0.6"})
	void aShorterUnstartedAllocationDoesNotInheritThePeersFullSpan(SchedulingType.Kind schedulingType, double units) {
		Fixture fixture = fixture();
		NormalTask task = task(fixture.project, "Different assignment spans");
		long hour = WorkCalendar.MILLIS_IN_HOUR;
		task.setDuration(24L * hour);
		// Shape the spans under fixed units: a fixed-duration work edit changes the units and keeps
		// the span (#2487), so it cannot give the two assignments different spans.
		task.setSchedulingType(SchedulingType.Kind.FIXED_UNITS);
		task.setEffortDriven(false);
		ResourceImpl coworker = fixture.project.getResourcePool().newResourceInstance();
		AssignmentService assignments = AssignmentService.getInstance();
		Assignment source = assignments.newAssignment(task, fixture.first, units, 0L, this);
		Assignment peer = assignments.newAssignment(task, coworker, 1D, 0L, this);
		source.setWork(6L * hour, null);
		peer.setWork(24L * hour, null);
		task.setSchedulingType(schedulingType);
		fixture.project.recalculate();
		long sourceSpan = source.getRemainingDuration();
		assertTrue(sourceSpan < peer.getRemainingDuration(), "fixture must have different assignment spans");
		Work sourceBefore = Work.from(source);
		Work peerBefore = Work.from(peer);
		var undo = fixture.project.getUndoController();
		undo.clear();

		Assignment destination = new TeamPlannerService().applyDrag(source, fixture.second, null, false, this);
		assertEquals(sourceBefore, Work.from(destination));
		assertEquals(sourceSpan, destination.getRemainingDuration());
		assertEquals(peerBefore, Work.from(peer));
		undo.undo();
		assertSame(source, task.findAssignment(fixture.first));
		assertEquals(sourceBefore, Work.from(source));
		assertEquals(peerBefore, Work.from(peer));
		assertFalse(undo.canUndo());
		undo.redo();
		assertSame(destination, task.findAssignment(fixture.second));
		assertEquals(sourceBefore, Work.from(destination));
		assertEquals(peerBefore, Work.from(peer));
	}

	@Test
	void reassignedUnstartedWorkKeepsItsStandardContour() {
		MoveFixture move = moveFixture(false);
		move.source.setWorkContourTypeKind(ContourTypes.Kind.FRONT_LOADED);
		Work before = Work.from(move.source);
		Work peer = Work.from(move.peer);
		long span = move.source.getRemainingDuration();
		var undo = move.fixture.project.getUndoController();
		undo.clear();

		Assignment destination = new TeamPlannerService().applyDrag(move.source, move.fixture.second, null, false, this);
		assertEquals(ContourTypes.Kind.FRONT_LOADED, destination.getWorkContourTypeKind());
		assertEquals(before, Work.from(destination));
		assertEquals(span, destination.getRemainingDuration());
		assertEquals(peer, Work.from(move.peer));
		undo.undo();
		assertEquals(ContourTypes.Kind.FRONT_LOADED, move.source.getWorkContourTypeKind());
		undo.redo();
		assertEquals(ContourTypes.Kind.FRONT_LOADED, destination.getWorkContourTypeKind());
		assertEquals(before, Work.from(destination));
	}

	@ParameterizedTest
	@EnumSource(SchedulingType.Kind.class)
	void recordedWorkMovesAcrossEveryTaskSchedulingType(SchedulingType.Kind kind) {
		MoveFixture move = moveFixture(false);
		move.task.setSchedulingType(kind);
		move.task.setEffortDriven(false);
		long actual = 2L * WorkCalendar.MILLIS_IN_HOUR;
		move.source.setActualWork(actual, null);
		move.fixture.project.recalculate();
		assertEquals(actual, move.source.getActualWork(null));
		assertTrue(move.source.getRemainingWork() > 0L);
		long historicalStart = move.source.getActualStart();
		long historicalStop = move.source.getStop();
		long taskStart = move.task.getStart();
		Work source = Work.from(move.source);
		Work peer = Work.from(move.peer);
		var undo = move.fixture.project.getUndoController();
		undo.clear();

		Assignment destination = new TeamPlannerService().applyDrag(move.source, move.fixture.second, null, false, this);
		assertEquals(actual, move.source.getActualWork(null));
		assertEquals(0L, move.source.getRemainingWork());
		assertEquals(source.remaining(), destination.getRemainingWork());
		assertEquals(0L, destination.getActualWork(null));
		assertEquals(historicalStart, move.source.getActualStart());
		assertEquals(historicalStop, move.source.getStop());
		assertEquals(taskStart, move.task.getStart());
		assertEquals(peer, Work.from(move.peer));
		assertEquals(kind, SchedulingType.Kind.fromCode(move.task.getSchedulingType()));
		assertFalse(move.task.isEffortDriven());
		undo.undo();
		assertEquals(source, Work.from(move.source));
		assertEquals(peer, Work.from(move.peer));
		undo.redo();
		assertEquals(actual, move.source.getActualWork(null));
		assertEquals(source.remaining(), destination.getRemainingWork());
		assertEquals(peer, Work.from(move.peer));
	}

	@ParameterizedTest
	@CsvSource({"30000,true", "60000,false"})
	void subMinuteHistoricalWorkAndTheSupportedMpoBoundaryAreExact(long shortWork, boolean tinyActual) {
		Fixture fixture = fixture();
		NormalTask task = task(fixture.project, "Sub-minute work");
		task.setSchedulingType(SchedulingType.Kind.FIXED_UNITS);
		task.setEffortDriven(false);
		Assignment source = AssignmentService.getInstance().newAssignment(task, fixture.first, 1D, 0L, this);
		long work = source.getWork(null);
		long actual = tinyActual ? shortWork : work - shortWork;
		source.setActualWork(actual, null);
		fixture.project.recalculate();
		assertEquals(actual, source.getActualWork(null));
		assertEquals(work - actual, source.getRemainingWork());
		var undo = fixture.project.getUndoController();
		undo.clear();

		Assignment destination = new TeamPlannerService().applyDrag(source, fixture.second, null, false, this);
		assertEquals(actual, source.getActualWork(null));
		assertEquals(0L, source.getRemainingWork());
		assertEquals(0L, destination.getActualWork(null));
		assertEquals(work - actual, destination.getRemainingWork());
		undo.undo();
		assertEquals(actual, source.getActualWork(null));
		assertEquals(work - actual, source.getRemainingWork());
		undo.redo();
		assertEquals(work - actual, destination.getRemainingWork());
	}

	@Test
	void paidImportedOverlappingWorkIsRejectedWithoutChangingTheDocument(@TempDir Path folder) throws Exception {
		MoveFixture move = moveFixture(false);
		long hour = WorkCalendar.MILLIS_IN_HOUR;
		move.task.setPercentComplete(0.5D);
		move.fixture.first.setStandardRate(new Rate(60D, TimeUnit.HOURS));
		move.source.setImportedTimephasedWork(
			PersonalContour.getInstance(List.of(
				PersonalContourBucket.getInstance(hour, 1D),
				PersonalContourBucket.getInstance(hour, 0D),
				PersonalContourBucket.getInstance(hour, 0.5D))),
			PersonalContour.getInstance(List.of(
				PersonalContourBucket.getInstance(2L * hour, 1D),
				PersonalContourBucket.getInstance(2L * hour, 0D),
				PersonalContourBucket.getInstance(3L * hour, 1D))));
		assertTrue(move.source.getActualCost(null) > 0D, "the imported profile must carry paid historical cost");
		assertRejectedWithoutSideEffects(move, false, false, folder);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void implicitRescheduleRejectionPreservesRevisionDirtyFlagsAndLease(boolean hadOwnLock, @TempDir Path folder)
			throws Exception {
		MoveFixture move = moveFixture(true);
		move.fixture.second.setMaximumUnits(0.25D);
		assertTrue(move.task.inProgress(), "the implicit schedule search must be prohibited");
		assertRejectedWithoutSideEffects(move, true, hadOwnLock, folder);
	}

	@ParameterizedTest
	@CsvSource({"false,30000", "true,30000", "true,59000"})
	void unsupportedSubMinuteDestinationWorkIsRejectedBeforeLeaseOrPublication(boolean recorded, long shortWork,
			@TempDir Path folder) throws Exception {
		MoveFixture move = moveFixture(false);
		if (recorded) {
			// Whole seconds of work can now move only when their calendar window is exact in MPO.
			if (shortWork == 30_000L) move.source.setDelay(1_000L);
			move.fixture.project.recalculate();
			move.source.setActualWork(move.source.getWork(null) - shortWork, null);
		} else move.source.adjustRemainingDuration(shortWork, false);
		move.fixture.project.recalculate();
		assertEquals(shortWork, move.source.getRemainingWork());
		if (recorded) assertThrows(AssignmentService.ReplacementCannotPreserveException.class, () ->
			AssignmentService.getInstance().replaceAssignment(move.source, List.of(move.fixture.second), this, true));
		assertEquals(Messages.getString("Message.teamPlannerSubMinuteHandover"),
			assertRejectedWithoutSideEffects(move, false, false, folder).getMessage());
	}

	@Test
	void savedUnassignedWorkMayNotBeOverwrittenByAPlaceholder(@TempDir Path folder) throws Exception {
		Fixture fixture = fixture();
		NormalTask task = task(fixture.project, "Imported unassigned leaf");
		Assignment placeholder = task.findAssignment(ResourceImpl.getUnassignedInstance());
		long work = 5L * WorkCalendar.MILLIS_IN_HOUR;
		task.restoreMpoUnassignedWork(work);
		assertEquals(8L * WorkCalendar.MILLIS_IN_HOUR, placeholder.getWork(null));
		assertEquals(work, task.getWork(null));
		assertEquals(Messages.getString("Message.teamPlannerUnassignedWorkMismatch"),
			assertRejectedWithoutSideEffects(new MoveFixture(fixture, task, placeholder, null),
				false, false, folder).getMessage());
		assertEquals(work, task.getWork(null));
	}

	@ParameterizedTest
	@EnumSource(value = TimesheetStatus.Kind.class, names = {"ENTERED", "VALIDATED"})
	void zeroWorkTimesheetHistoryRejectsVerticalHandoverLikeOrdinaryReplace(TimesheetStatus.Kind status,
			@TempDir Path folder) throws Exception {
		MoveFixture move = moveFixture(false);
		try {
			long timesheetUpdate = move.task.getStart();
			move.source.setTimesheetStatus(status);
			move.source.setLastTimesheetUpdate(timesheetUpdate);
			assertEquals(0L, move.source.getActualWork(null));
			assertTrue(move.source.getRemainingWork() > 0L);
			var pending = status == TimesheetStatus.Kind.VALIDATED;
			assertEquals(pending, move.source.isPendingTimesheetUpdate());

			assertThrows(IllegalArgumentException.class, () -> AssignmentService.getInstance()
				.replaceAssignment(move.source, List.of(move.fixture.second), this, true));
			assertSame(move.source, move.task.findAssignment(move.fixture.first));
			assertNull(move.task.findAssignment(move.fixture.second));

			assertEquals("This assignment's recorded history cannot be transferred safely",
				assertRejectedWithoutSideEffects(move, false, false, folder).getMessage());
			assertEquals(status, move.source.getTimesheetStatusKind());
			assertEquals(timesheetUpdate, move.source.getLastTimesheetUpdate());
			assertEquals(pending, move.source.isPendingTimesheetUpdate());
		} finally {
			move.fixture.project.dispose();
		}
	}

	private IllegalArgumentException assertRejectedWithoutSideEffects(MoveFixture move, boolean preventOverallocation,
			boolean hadOwnLock,
			Path folder) throws Exception {
		Project project = move.fixture.project;
		Path document = Files.createFile(folder.resolve("rejected-move.mpo"));
		CollaborationSession local = new CollaborationSession(project, document.toString(), "planner-editor");
		CollaborationSession other = new CollaborationSession(project, document.toString(), "other-editor");
		project.setCollaborationSession(local);
		AtomicInteger notifications = new AtomicInteger();
		com.microproject.document.ObjectEvent.Listener observer = event -> notifications.incrementAndGet();
		ProjectListener dirtyObserver = new ProjectListener() {
			@Override public void nameChanged(ProjectEvent event) { }
			@Override public void groupDirtyChanged(ProjectEvent event) { notifications.incrementAndGet(); }
		};
		project.addObjectListener(observer);
		project.getResourcePool().getObjectEventManager().addListener(observer);
		project.getUndoController().clear();
		project.markSaved();
		move.task.setDirty(false);
		move.source.setDirty(false);
		if (move.peer != null) move.peer.setDirty(false);
		project.addProjectListener(dirtyObserver);
		ScheduleEventListener scheduleObserver = event -> notifications.incrementAndGet();
		project.addScheduleListener(scheduleObserver);
		Resource originalResource = move.source.getResource();
		Assignment originalResourceMembership = originalResource.findAssignment(move.task);
		Resource peerResource = move.peer == null ? null : move.peer.getResource();
		long revision = project.getMutationState().revision();
		long poolRevision = project.getResourcePool().getCoordinationRevision();
		long start = move.task.getStart();
		long finish = move.task.getEnd();
		int constraint = move.task.getConstraintType();
		double cost = move.source.getActualCost(null);
		Work source = Work.from(move.source);
		Work peer = Work.from(move.peer);
		try {
			if (hadOwnLock) assertTrue(local.tryAcquireTaskLock(move.task));
			var failure = assertThrows(IllegalArgumentException.class, () -> new TeamPlannerService().applyDrag(
				move.source, move.fixture.second, null, preventOverallocation, this),
				() -> "Rejected move: original still attached=" + (move.task.findAssignment(originalResource) == move.source)
					+ ", destination attached=" + (move.task.findAssignment(move.fixture.second) != null));
			assertSame(move.source, move.task.findAssignment(originalResource));
			assertSame(originalResourceMembership, originalResource.findAssignment(move.task));
			assertNull(move.task.findAssignment(move.fixture.second));
			assertNull(move.fixture.second.findAssignment(move.task));
			assertEquals(source, Work.from(move.source));
			if (move.peer != null) {
				assertSame(move.peer, move.task.findAssignment(peerResource));
				assertSame(move.peer, peerResource.findAssignment(move.task));
				assertEquals(peer, Work.from(move.peer));
			}
			assertEquals(cost, move.source.getActualCost(null));
			assertEquals(start, move.task.getStart());
			assertEquals(finish, move.task.getEnd());
			assertEquals(constraint, move.task.getConstraintType());
			assertEquals(0, notifications.get());
			assertEquals(revision, project.getMutationState().revision());
			assertEquals(poolRevision, project.getResourcePool().getCoordinationRevision());
			assertFalse(project.needsSaving());
			assertFalse(move.task.isDirty());
			assertFalse(move.source.isDirty());
			if (move.peer != null) assertFalse(move.peer.isDirty());
			assertFalse(project.getUndoController().canUndo());
			assertEquals(!hadOwnLock, other.tryAcquireTaskLock(move.task),
				"release only a newly acquired lease on failure, preserving any pre-existing own lease");
			return failure;
		} finally {
			project.removeScheduleListener(scheduleObserver);
			project.removeProjectListener(dirtyObserver);
			project.removeObjectListener(observer);
			project.getResourcePool().getObjectEventManager().removeListener(observer);
			local.stop();
			other.stop();
			project.setCollaborationSession(null);
		}
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void preventOverallocationVerticalDropToAFreeRowKeepsTheOrdinaryRemainingWorkWindow(boolean recordedActuals) {
		MoveFixture expected = moveFixture(recordedActuals);
		Assignment movedByDialog = AssignmentService.getInstance()
			.replaceAssignment(expected.source, List.of(expected.fixture.second), this, true).getFirst();
		expected.fixture.project.recalculate();
		Work historical = Work.from(expected.task.findAssignment(expected.fixture.first));

		MoveFixture move = moveFixture(recordedActuals);
		var undo = move.fixture.project.getUndoController();
		Work sourceBefore = Work.from(move.source);
		Work peerBefore = Work.from(move.peer);
		long actualStop = move.source.getStop();
		long start = move.task.getStart();
		int constraint = move.task.getConstraintType();
		Assignment moved = new TeamPlannerService().applyDrag(move.source, move.fixture.second, null, true, this);

		assertSame(moved, move.task.findAssignment(move.fixture.second));
		assertFalse(TeamPlannerService.isOverallocated(move.fixture.second), "fixture: the destination row is free");
		assertEquals(historical, Work.from(move.task.findAssignment(move.fixture.first)));
		if (recordedActuals) {
			assertSame(move.source, move.task.findAssignment(move.fixture.first));
			assertEquals(actualStop, move.source.getStop(), "the recorded work must keep its finish");
			assertTrue(moved.getStart() >= actualStop, "remaining work must not start before the recorded work stops");
		} else {
			assertNull(move.task.findAssignment(move.fixture.first));
		}
		assertEquals(Work.from(movedByDialog), Work.from(moved));
		assertEquals(movedByDialog.getStart(), moved.getStart(),
			"remaining work must not start before the recorded work stops");
		assertEquals(movedByDialog.getEnd(), moved.getEnd());
		assertEquals(peerBefore, Work.from(move.peer));
		assertEquals(start, move.task.getStart());
		assertEquals(constraint, move.task.getConstraintType(), "a free destination must not pin the task");

		undo.undo();
		assertFalse(undo.canUndo(), "one undo reverses the entire Team Planner edit");
		assertSame(move.source, move.task.findAssignment(move.fixture.first));
		assertEquals(sourceBefore, Work.from(move.source));
		assertNull(move.task.findAssignment(move.fixture.second));
		assertEquals(peerBefore, Work.from(move.peer));
		undo.redo();
		assertSame(moved, move.task.findAssignment(move.fixture.second));
		assertEquals(movedByDialog.getStart(), moved.getStart());
		assertEquals(historical, Work.from(move.task.findAssignment(move.fixture.first)));
	}

	@Test
	void userAllowedOverallocationDoesNotRescheduleRecordedWork() {
		MoveFixture move = moveFixture(true);
		move.fixture.second.setMaximumUnits(0.25D);
		long start = move.task.getStart();
		int constraint = move.task.getConstraintType();
		long actual = move.source.getActualWork(null);
		TeamPlannerService team = new TeamPlannerService();

		Assignment moved = team.applyDrag(move.source, move.fixture.second, null, false, this);
		assertSame(moved, move.task.findAssignment(move.fixture.second));
		assertTrue(TeamPlannerService.isOverallocated(move.fixture.second));
		assertEquals(actual, move.source.getActualWork(null));
		assertEquals(start, move.task.getStart());
		assertEquals(constraint, move.task.getConstraintType());
	}

	@Test
	void validDiagonalMoveKeepsExistingDateChangeAndOneUndo() {
		Fixture fixture = fixture();
		NormalTask task = task(fixture.project, "Diagonal");
		Assignment original = AssignmentService.getInstance().newAssignment(task, fixture.first, 1D, 0L, this);
		long start = task.getStart();
		long later = fixture.project.getWorkCalendar().add(start, 3L * day(), false);
		var undo = fixture.project.getUndoController();
		undo.clear();
		Assignment moved = new TeamPlannerService().applyDrag(original, fixture.second, later, false, this);
		assertSame(moved, task.findAssignment(fixture.second));
		assertEquals(later, task.getStart());
		assertEquals(ConstraintType.SNET, task.getConstraintType());
		undo.undo();
		assertFalse(undo.canUndo());
		assertEquals(start, task.getStart());
		assertSame(original, task.findAssignment(fixture.first));
		assertNull(task.findAssignment(fixture.second));
		undo.redo();
		assertEquals(later, task.getStart());
		assertSame(moved, task.findAssignment(fixture.second));
	}

	private MoveFixture moveFixture(boolean actuals) {
		Fixture fixture = fixture();
		NormalTask task = task(fixture.project, "Two-assignee work");
		task.setDuration(2L * day());
		ResourceImpl coAssignee = fixture.project.getResourcePool().newResourceInstance();
		coAssignee.setName("Engineer C");
		AssignmentService assign = AssignmentService.getInstance();
		Assignment source = assign.newAssignment(task, fixture.first, 1.0D, 0L, this);
		Assignment peer = assign.newAssignment(task, coAssignee, 1.0D, 0L, this);
		if (actuals) source.setActualWork(source.getWork(null) / 4, null);
		fixture.project.recalculate();
		if (actuals) {
			assertTrue(source.getActualWork(null) > 0, "fixture must have a recorded actual");
			assertTrue(source.getRemainingWork() > 0, "fixture must have transferable remaining work");
		}
		fixture.project.getUndoController().clear();
		return new MoveFixture(fixture, task, source, peer);
	}

	private record MoveFixture(Fixture fixture, NormalTask task, Assignment source, Assignment peer) { }

	private record Work(long work, long actual, long remaining, double units, long delay) {
		static Work from(Assignment a) {
			return a == null ? null : new Work(a.getWork(null), a.getActualWork(null), a.getRemainingWork(), a.getUnits(), a.getDelay());
		}
	}

	@Test void resourceOnlyDragToAFreeResourceKeepsTheScheduleUnderPreventOverallocation() {
		Fixture fixture = fixture(); NormalTask task = task(fixture.project, "Hand over");
		var assignment = AssignmentService.getInstance().newAssignment(task, fixture.first, 1D, 0L, this);
		int constraint = task.getConstraintType(); long start = task.getStart();
		var moved = new TeamPlannerService().applyDrag(assignment, fixture.second, null, true, this);
		assertEquals(fixture.second, moved.getResource());
		assertEquals(constraint, task.getConstraintType(), "no conflict, so the task must not be pinned with SNET");
		assertEquals(start, task.getStart());
	}

	@Test void resourceOnlyDragIgnoresAnotherResourceThatIsAlreadyOverallocated() {
		Fixture fixture = fixture(); NormalTask task = task(fixture.project, "Two resources"); NormalTask other = task(fixture.project, "Other");
		ResourceImpl busy = fixture.project.getResourcePool().newResourceInstance(); busy.setName("Engineer C");
		ResourceImpl free = fixture.project.getResourcePool().newResourceInstance(); free.setName("Engineer D");
		var moving = AssignmentService.getInstance().newAssignment(task, fixture.first, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(task, busy, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(other, busy, 1D, 0L, this);
		TeamPlannerService service = new TeamPlannerService();
		assertTrue(service.isOverallocated(task), "fixture: C is overallocated by the other task");
		int constraint = task.getConstraintType(); long start = task.getStart();
		var moved = service.applyDrag(moving, free, null, true, this);
		assertEquals(free, moved.getResource());
		assertEquals(constraint, task.getConstraintType(), "the free destination must not move the task's dates");
		assertEquals(start, task.getStart());
	}

	@ParameterizedTest
	@CsvSource({"false,false", "true,false", "false,true", "true,true"})
	void exhaustedSlotSearchReleasesOnlyItsOwnNewLease(boolean diagonal, boolean hadOwnLock, @TempDir Path folder)
			throws Exception {
		Fixture fixture = fixture();
		Project project = fixture.project;
		NormalTask task = task(project, "Every searched day is occupied");
		NormalTask blocker = task(project, "Long shared-resource booking");
		blocker.setDuration(420L * day());
		AssignmentService assignments = AssignmentService.getInstance();
		Assignment original = assignments.newAssignment(task, fixture.first, 1D, 0L, this);
		Assignment booking = assignments.newAssignment(blocker, fixture.second, 1D, 0L, this);
		booking.adjustRemainingDuration(420L * day(), false);
		project.recalculate();
		long start = task.getStart();
		long finish = task.getEnd();
		int constraint = task.getConstraintType();
		assertEquals(1D, fixture.second.getMaximumUnits());
		assertTrue(booking.getStart() <= start && booking.getEnd() > start + 401L * 24L * 60L * 60L * 1000L,
			"fixture must exhaust real temporal contention, not an intrinsic capacity limit: booking "
				+ booking.getStart() + "-" + booking.getEnd() + ", task " + start);
		long requested = project.getWorkCalendar().add(start, day(), false);
		Work before = Work.from(original);
		Path document = Files.createFile(folder.resolve("bounded-search.mpo"));
		CollaborationSession local = new CollaborationSession(project, document.toString(), "planner-editor");
		CollaborationSession other = new CollaborationSession(project, document.toString(), "other-editor");
		project.setCollaborationSession(local);
		project.getUndoController().clear();
		int undoLimit = project.getUndoController().getLimit();
		try {
			if (hadOwnLock) assertTrue(local.tryAcquireTaskLock(task));
			var failure = assertThrows(IllegalArgumentException.class, () -> new TeamPlannerService().applyDrag(
				original, fixture.second, diagonal ? requested : null, true, this));
			assertTrue(failure.getMessage().contains("No slot without overallocation"), failure.getMessage());
			assertSame(original, task.findAssignment(fixture.first));
			assertSame(original, fixture.first.findAssignment(task));
			assertNull(fixture.second.findAssignment(task));
			assertEquals(before, Work.from(original));
			assertEquals(start, task.getStart());
			assertEquals(finish, task.getEnd());
			assertEquals(constraint, task.getConstraintType());
			assertFalse(project.getUndoController().canUndo());
			assertEquals(undoLimit, project.getUndoController().getLimit());
			assertEquals(!hadOwnLock, other.tryAcquireTaskLock(task),
				"the entire failed drag must release its new lease, but keep a pre-existing one");
		} finally {
			local.stop();
			other.stop();
			project.setCollaborationSession(null);
		}
	}

	/** Issue #4251 review: an empty real resource named like the unassigned row still has a capacity to exceed. */
	@Test void emptyRealResourceWithTheUnassignedNameStillChecksAProposedAssignment() {
		Fixture fixture = fixture();
		NormalTask task = task(fixture.project, "Proposed work");
		Assignment candidate = AssignmentService.getInstance().newAssignment(task, fixture.first, 1D, 0L, this);
		ResourceImpl sameName = fixture.second;
		sameName.setName(Messages.getString("Text.Unassigned"));
		sameName.setMaximumUnits(0.5D);
		assertTrue(sameName.getAssignments().isEmpty(), "fixture: the proposed assignment is not registered on the real resource yet");
		assertFalse(TeamPlannerService.isUnassignedPlaceholder(sameName),
			"an empty real resource with the same name is not the shared placeholder");
		assertTrue(TeamPlannerService.isUnassignedPlaceholder(ResourceImpl.getUnassignedInstance()));
		assertTrue(TeamPlannerService.isOverallocated(sameName, candidate),
			"the real resource's own capacity still counts for an unregistered proposed assignment");
		assertFalse(TeamPlannerService.isOverallocated(ResourceImpl.getUnassignedInstance(), candidate),
			"only the shared unassigned placeholder row has no capacity");
	}

	/** Issue #4251 review: a real resource named like the unassigned row still has its own capacity. */
	@Test
	void realResourceWithTheUnassignedNameIsStillCheckedForOverload(@TempDir Path folder) throws Exception {
		MoveFixture move = moveFixture(false);
		move.fixture.second.setName(Messages.getString("Text.Unassigned"));
		move.fixture.second.setMaximumUnits(0.5D);
		assertEquals(1D, move.task.findAssignment(move.fixture.first).getUnits());
		assertRejectedWithoutSideEffects(move, true, false, folder);
	}

	@Test
	void impossibleUnitsAreRejectedBeforeTheMoveIsPublished(@TempDir Path folder) throws Exception {
		MoveFixture move = moveFixture(false);
		move.fixture.second.setMaximumUnits(0.5D);
		assertFalse(move.task.inProgress());
		assertRejectedWithoutSideEffects(move, true, false, folder);
	}

	@Test
	void inProgressDiagonalDragIsRejectedBeforePublicationOrTaskLock(@TempDir Path folder) throws Exception {
		Fixture fixture = fixture();
		Project project = fixture.project;
		NormalTask task = task(project, "In progress");
		var assignment = AssignmentService.getInstance().newAssignment(task, fixture.first, 0.5D, 0L, this);
		task.setPercentComplete(0.5D);
		assertTrue(task.inProgress(), "fixture must fail the existing rescheduling rule");
		long start = task.getStart();
		int constraint = task.getConstraintType();
		var prior = Work.from(assignment);
		long newStart = project.getWorkCalendar().add(start, day() * 2L, false);
		Path document = Files.createFile(folder.resolve("diagonal-preflight.mpo"));
		CollaborationSession local = new CollaborationSession(project, document.toString(), "planner-editor");
		CollaborationSession other = new CollaborationSession(project, document.toString(), "other-editor");
		project.setCollaborationSession(local);
		AtomicInteger events = new AtomicInteger();
		com.microproject.document.ObjectEvent.Listener observer = event -> events.incrementAndGet();
		project.addObjectListener(observer);
		project.getResourcePool().getObjectEventManager().addListener(observer);
		project.getUndoController().clear();
		project.markSaved();
		task.setDirty(false);
		long revision = project.getMutationState().revision();
		long poolRevision = project.getResourcePool().getCoordinationRevision();
		try {
			assertThrows(IllegalArgumentException.class,
				() -> new TeamPlannerService().applyDrag(assignment, fixture.second, newStart, false, this));
			assertSame(assignment, task.findAssignment(fixture.first));
			assertSame(assignment, fixture.first.findAssignment(task));
			assertNull(task.findAssignment(fixture.second));
			assertEquals(prior, Work.from(assignment));
			assertEquals(start, task.getStart());
			assertEquals(constraint, task.getConstraintType());
			assertEquals(0, events.get());
			assertEquals(revision, project.getMutationState().revision());
			assertEquals(poolRevision, project.getResourcePool().getCoordinationRevision());
			assertFalse(project.needsSaving());
			assertFalse(task.isDirty());
			assertFalse(project.getUndoController().canUndo());
			assertTrue(other.tryAcquireTaskLock(task), "rejected gesture must not hold the task lease");
		} finally {
			project.removeObjectListener(observer);
			project.getResourcePool().getObjectEventManager().removeListener(observer);
			local.stop();
			other.stop();
			project.setCollaborationSession(null);
		}
	}

	@Test void sharedPoolOverloadIncludesAssignmentsFromAnotherProject() {
		Fixture owner = fixture();
		Fixture sharer = fixture();
		owner.first.setUniqueId(9001L);
		sharer.first.setUniqueId(9001L);
		NormalTask ownerTask = task(owner.project, "Owner task");
		NormalTask sharerTask = task(sharer.project, "Sharer task");
		sharerTask.setStart(ownerTask.getStart());
		AssignmentService.getInstance().newAssignment(ownerTask, owner.first, 1D, 0L, this);
		var sharerAssignment = AssignmentService.getInstance().newAssignment(sharerTask, sharer.first, 1D, 0L, this);
		assertEquals(1, owner.first.getAssignments().size());
		assertEquals(1, sharer.first.getAssignments().size());

		SharedResourcePoolService.getInstance().share(sharer.project, owner.project,
			SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);

		var slots = new TeamPlannerService().slots(owner.project);
		assertEquals(2, slots.size(), "The pool view must include each connected client's assignment");
		assertSame(owner.first, sharerAssignment.getResource());
		assertEquals(2, owner.first.getAssignments().size(), "the canonical resource keeps both project assignments");
		assertTrue(slots.stream().allMatch(TeamPlannerService.Slot::overallocated), slots.toString());
		assertTrue(slots.stream().anyMatch(slot -> slot.task() == ownerTask));
		assertTrue(slots.stream().anyMatch(slot -> slot.task() == sharerTask));
	}

	@Test void overlapAfterTheAssignmentStartIsStillAConflict() {
		Fixture fixture = fixture(); NormalTask early = task(fixture.project, "Early"); NormalTask late = task(fixture.project, "Late");
		late.setStart(early.getStart() + 3_600_000L);
		AssignmentService.getInstance().newAssignment(early, fixture.first, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(late, fixture.first, 1D, 0L, this);
		assertTrue(new TeamPlannerService().slots(fixture.project).stream()
			.filter(slot -> slot.task() == early).allMatch(TeamPlannerService.Slot::overallocated),
			"the earlier assignment overlaps the later one after its own start");
	}

	@ParameterizedTest
	@ValueSource(strings = {"2026-11-23", "2026-11-24", "2026-11-25", "2026-11-26", "2026-11-27"})
	void splitAssignmentGapDoesNotCountAsResourceOverload(String projectStartDate) {
		Fixture fixture = fixture();
		long projectStart = CalendarOption.getInstance().makeValidStart(
			LocalDate.parse(projectStartDate).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), true);
		fixture.project.setStart(projectStart); fixture.project.setStartConstraint(projectStart);
		NormalTask splitTask = task(fixture.project, "Split");
		splitTask.setDuration(day() * 5L);
		var split = AssignmentService.getInstance().newAssignment(splitTask, fixture.first, 0.75D, 0L, this);
		long gapStart = split.getStart() + 2L * 3_600_000L;
		long gapEnd = fixture.project.getWorkCalendar().add(gapStart, day() * 2L, false);
		split.split(this, gapStart, gapEnd);
		NormalTask gapTask = task(fixture.project, "Only in gap");
		gapTask.setStart(gapStart);
		gapTask.setDuration(day() - 2L * 3_600_000L);
		AssignmentService.getInstance().newAssignment(gapTask, fixture.first, 0.75D, 0L, this);

		assertFalse(TeamPlannerService.isOverallocated(fixture.first),
			"work in an assignment split gap must not be added to the other assignment's units");
		long gapWork = gapTask.findAssignment(fixture.first).work(gapStart, gapEnd);
		assertTrue(gapWork > 0L);
		assertEquals(gapWork, new ResourcePeriodUtilization(fixture.first).period(gapStart, gapEnd).workMillis(),
			"period work must not count a split assignment during its gap");
		assertFalse(new TeamPlannerService().isOverallocated(splitTask),
			"a candidate must not be reported overallocated when the overlap exists only in its split gap");
	}

	@Test void datedCapacityChangesWhichTasksAndResourceStylesAreOverallocated() throws Exception {
		Fixture f = fixture();
		var planner = new TeamPlannerService();
		long morning = f.project.getStart();
		long nextMorning = f.project.getWorkCalendar().add(morning, day(), false);
		f.first.setMaximumUnits(0.50D);
		capacityFrom(f.first, nextMorning, 1D);
		f.second.setMaximumUnits(0.75D);
		NormalTask before = datedTask(f.project, "Only 50 percent available", morning, HOUR);
		NormalTask after = datedTask(f.project, "Full availability", nextMorning, HOUR);
		NormalTask lifetime = datedTask(f.project, "Fits untimed non-100-percent capacity", morning, HOUR);
		book(before, f.first, 0.75D, HOUR);
		book(after, f.first, 0.75D, HOUR);
		book(lifetime, f.second, 0.75D, HOUR);
		f.project.recalculate();
		assertEquals(morning, before.getStart());
		assertEquals(nextMorning, after.getStart());

		var style = new SheetTextFormat("Dialog", 12, 0xcc0000, true, false, false, false, null);
		SheetTextStyles styles = SheetTextStyles.empty();
		styles.set(SheetTextStyleCategory.OVERALLOCATED_RESOURCES, style);
		f.project.setSheetTextStyles(styles);
		assertEquals(style, SheetTextStyles.resolve(f.project, f.first));
		assertNull(SheetTextStyles.resolve(f.project, f.second));
		assertEquals(List.of(before), planner.overallocatedTasks(f.project));
		assertEquals(List.of(before), planner.slots(f.project).stream().filter(TeamPlannerService.Slot::overallocated)
			.map(TeamPlannerService.Slot::task).toList());
	}

	@Test void reductionInsideAnUnchangedBookingIsDetectedAndCoincidentHandoffsAreNot() throws Exception {
		Fixture f = fixture();
		var planner = new TeamPlannerService();
		long morning = f.project.getStart();
		long switchTime = morning + 2L * HOUR;
		capacityFrom(f.first, switchTime, 0.5D);
		capacityFrom(f.first, switchTime + HOUR, 1D);
		capacityFrom(f.second, switchTime, 0.5D);
		NormalTask first = datedTask(f.project, "First spanning booking", morning + HOUR, 2L * HOUR);
		NormalTask second = datedTask(f.project, "Second spanning booking", morning + HOUR, 2L * HOUR);
		NormalTask ends = datedTask(f.project, "Ends at switch", morning + HOUR, HOUR);
		NormalTask starts = datedTask(f.project, "Starts at switch", switchTime, HOUR);
		book(first, f.first, 0.30D, 2L * HOUR);
		book(second, f.first, 0.30D, 2L * HOUR);
		Assignment finishesAtSwitch = book(ends, f.second, 0.50D, HOUR);
		Assignment beginsAtSwitch = book(starts, f.second, 0.50D, HOUR);
		f.project.recalculate();
		assertEquals(switchTime, finishesAtSwitch.getEnd());
		assertEquals(switchTime, beginsAtSwitch.getStart());
		assertTrue(first.getStart() < switchTime && first.getEnd() > switchTime);
		assertTrue(second.getStart() < switchTime && second.getEnd() > switchTime);
		assertEquals(List.of(first, second), planner.overallocatedTasks(f.project));
		assertFalse(TeamPlannerService.isOverallocated(f.second));
	}

	@Test void capacityDropsDuringLunchOnlyDoNotUseTheContourEnvelopeAsWork() throws Exception {
		Fixture f = fixture();
		long morning = f.project.getStart();
		long noon = morning + 4L * HOUR;
		long one = noon + HOUR;
		assertEquals(0, f.project.getWorkCalendar().compare(one, noon, false),
			"the fixture must have a real lunch break");
		capacityFrom(f.first, noon, 0D);
		capacityFrom(f.first, one, 1D);
		NormalTask throughLunch = datedTask(f.project, "Working on both sides of lunch", morning, day());
		book(throughLunch, f.first, 0.75D, day());
		f.project.recalculate();
		assertTrue(throughLunch.getStart() < noon && throughLunch.getEnd() > one);
		assertFalse(new TeamPlannerService().isOverallocated(throughLunch));
		assertFalse(TeamPlannerService.isOverallocated(f.first));
	}

	@Test void resourceOnlyDragMayFindLaterDatedCapacityAfterAnUnderstaffedSlot() throws Exception {
		Fixture f = fixture();
		long originalStart = f.project.getStart();
		long nextMorning = f.project.getWorkCalendar().add(originalStart, day(), false);
		f.second.setMaximumUnits(0.50D);
		Availability high = capacityFrom(f.second, nextMorning, 1D);
		high.setEnd(nextMorning + 4L * HOUR);
		NormalTask movedTask = datedTask(f.project, "Move at 75 percent", originalStart, HOUR);
		Assignment original = book(movedTask, f.first, 0.75D, HOUR);
		f.project.recalculate();
		assertEquals(originalStart, movedTask.getStart());
		var undo = f.project.getUndoController();
		undo.clear();
		var moved = new TeamPlannerService().applyDrag(original, f.second, null, true, this);
		assertEquals(nextMorning, movedTask.getStart(), "the later 100-percent working slot is feasible");
		assertSame(moved, movedTask.findAssignment(f.second));
		undo.undo();
		assertFalse(undo.canUndo(), "handover and slot search remain one edit");
		assertSame(original, movedTask.findAssignment(f.first));
		assertEquals(originalStart, movedTask.getStart());
		undo.redo();
		assertSame(moved, movedTask.findAssignment(f.second));
		assertEquals(nextMorning, movedTask.getStart());
	}

	private NormalTask datedTask(Project project, String name, long start, long duration) {
		NormalTask result = task(project, name);
		result.setDuration(duration);
		new TeamPlannerService().reschedule(result, start, this);
		return result;
	}

	private Assignment book(NormalTask task, Resource resource, double units, long duration) {
		Assignment result = AssignmentService.getInstance().newAssignment(task, resource, units, 0L, this);
		result.adjustRemainingDuration(duration, false);
		return result;
	}

	private static Availability capacityFrom(Resource resource, long start, double units) throws Exception {
		var row = (Availability) resource.getAvailabilityTable().newValueObject(start);
		row.setMaximumUnits(units);
		return row;
	}

	private static final long HOUR = 3_600_000L;

	@Test
	void overallocationUsesDateSpecificMaximumUnitsFromAvailabilityTable() {
		Fixture fixture = fixture();
		Project project = fixture.project;
		ResourceImpl resource = fixture.first;
		// Create two availability intervals: 100% units for first week, 50% units for second week
		AvailabilityTable table = resource.getAvailabilityTable();
		long projectStart = project.getStart();
		long weekEnd = project.getWorkCalendar().add(projectStart, 5L * day(), false);
		long week2Start = project.getWorkCalendar().add(weekEnd, 1L, false);
		long week2End = project.getWorkCalendar().add(week2Start, 5L * day(), false);
		// Default interval (first week) already at 1.0, add second week at 0.5
		try {
			table.newValueObject(week2Start);
		} catch (InvalidValueObjectForIntervalException e) {
			throw new RuntimeException(e);
		}
		((Availability) table.findActive(week2Start)).setMaximumUnits(0.5D);

		// Task 1 in first week (100% capacity) - two tasks at 0.6 each = 1.2 > 1.0, overallocated
		NormalTask task1 = task(project, "Week 1 task A");
		task1.setStart(projectStart);
		task1.setDuration(3L * day());
		AssignmentService.getInstance().newAssignment(task1, resource, 0.6D, 0L, this);
		NormalTask task1b = task(project, "Week 1 task B");
		task1b.setStart(projectStart);
		task1b.setDuration(3L * day());
		AssignmentService.getInstance().newAssignment(task1b, resource, 0.6D, 0L, this);
		project.recalculate();

		assertTrue(TeamPlannerService.isOverallocated(resource), "resource should be overallocated in week 1 (1.2 > 1.0)");
		assertTrue(new TeamPlannerService().isOverallocated(task1), "task1 should be overallocated in week 1");
		assertTrue(new TeamPlannerService().isOverallocated(task1b), "task1b should be overallocated in week 1");

		// Task in second week (50% capacity) - same assignments would be 1.2 > 0.5, overallocated
		NormalTask task2 = task(project, "Week 2 task A");
		task2.setStart(week2Start);
		task2.setDuration(3L * day());
		AssignmentService.getInstance().newAssignment(task2, resource, 0.6D, 0L, this);
		NormalTask task2b = task(project, "Week 2 task B");
		task2b.setStart(week2Start);
		task2b.setDuration(3L * day());
		AssignmentService.getInstance().newAssignment(task2b, resource, 0.6D, 0L, this);
		project.recalculate();
		assertTrue(TeamPlannerService.isOverallocated(resource), "resource should be overallocated in week 2 (1.2 > 0.5)");
		assertTrue(new TeamPlannerService().isOverallocated(task2), "task2 should be overallocated in week 2");
		assertTrue(new TeamPlannerService().isOverallocated(task2b), "task2b should be overallocated in week 2");

		// Now reduce week 1 assignments to 0.4 each = 0.8 <= 1.0, not overallocated
		// But week 2 still 0.6+0.6 = 1.2 > 0.5, overallocated
		for (Object a : task1.getAssignments()) ((Assignment) a).forceUnits(0.4D);
		for (Object a : task1b.getAssignments()) ((Assignment) a).forceUnits(0.4D);
		project.recalculate();
		TeamPlannerService service1 = new TeamPlannerService();
		assertFalse(service1.isOverallocated(task1), "task1 should not be overallocated in week 1 (0.8 <= 1.0)");
		assertFalse(service1.isOverallocated(task1b), "task1b should not be overallocated in week 1 (0.8 <= 1.0)");
		assertTrue(new TeamPlannerService().isOverallocated(task2), "task2 should still be overallocated in week 2 (1.2 > 0.5)");
		assertTrue(new TeamPlannerService().isOverallocated(task2b), "task2b should still be overallocated in week 2 (1.2 > 0.5)");

		// Reduce week 2 assignments to 0.2 each = 0.4 <= 0.5, not overallocated
		for (Object a : task2.getAssignments()) ((Assignment) a).forceUnits(0.2D);
		for (Object a : task2b.getAssignments()) ((Assignment) a).forceUnits(0.2D);
		project.recalculate();
		TeamPlannerService service2 = new TeamPlannerService();
		assertFalse(service2.isOverallocated(task1), "task1 should not be overallocated");
		assertFalse(service2.isOverallocated(task1b), "task1b should not be overallocated");
		assertFalse(service2.isOverallocated(task2), "task2 should not be overallocated in week 2 (0.4 <= 0.5)");
		assertFalse(service2.isOverallocated(task2b), "task2b should not be overallocated in week 2 (0.4 <= 0.5)");
		assertFalse(TeamPlannerService.isOverallocated(resource), "resource should not be overallocated overall");
	}

	private Fixture fixture() {
		DataFactoryUndoController undo = new DataFactoryUndoController(); ResourcePool pool = ResourcePool.createRourcePool("team-test", undo);
		Project project = Project.createProject(pool, undo); project.initialize(false, false); project.setFileName("C:/team-planner-fixtures/" + System.nanoTime() + ".mpo");
		// A fixed Monday keeps the fixtures independent of the weekday the tests run on (#1451).
		long start = CalendarOption.getInstance().makeValidStart(LocalDate.of(2026, 11, 23).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), true);
		project.setStart(start); project.setStartConstraint(start);
		ResourceImpl first = pool.newResourceInstance(); first.setName("Engineer A"); ResourceImpl second = pool.newResourceInstance(); second.setName("Engineer B");
		return new Fixture(project, first, second);
	}
	private NormalTask task(Project project, String name) { NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl(); task.setName(name); task.getCurrentSchedule().setStart(project.getStart()); task.setDuration(day()); return task; }
	private long day() { return CalendarOption.getInstance().getMillisPerDay(); }
	private record Fixture(Project project, ResourceImpl first, ResourceImpl second) { }
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.schedule.ccpm;

import static com.microproject.schedule.ccpm.CriticalChainDailyWorkService.Reason.*;
import static com.microproject.schedule.ccpm.CriticalChainDailyWorkService.State.*;
import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ccpm.CriticalChainDailyWorkService.Row;
import com.microproject.schedule.ccpm.CriticalChainDailyWorkService.Tier;
import com.microproject.undo.DataFactoryUndoController;

class CriticalChainDailyWorkServiceTest {
	private static final long HOUR = 3_600_000L;
	private static final long MON = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();

	private static Project project() {
		var undo = new DataFactoryUndoController();
		var p = Project.createProject(ResourcePool.createRourcePool("daily", undo), undo);
		p.initialize(false, false);
		p.setStart(MON);
		p.setStartConstraint(MON);
		p.restoreStatusDate(MON);
		return p;
	}

	private static NormalTask task(Project p, String name) {
		var t = (NormalTask) p.createLocalTaskNode(null).getImpl();
		t.setName(name);
		t.getCurrentSchedule().setStart(MON);
		t.setDuration(8 * HOUR);
		p.recalculate();
		return t;
	}

	private static Row row(Project p, NormalTask t) {
		return CriticalChainDailyWorkService.capture(p).rows().stream().filter(r -> r.taskId() == t.getUniqueId())
			.findFirst().orElseThrow();
	}

	@Test void assessmentIsReadOnlyAndUnassignedIsNotAResourceBlock() {
		var p = project();
		var t = task(p, "Estimate only");
		var revision = p.getMutationState().revision();
		var dirty = p.needsSaving();
		var undo = p.getUndoController().canUndo();
		var finish = t.getEnd();
		var priority = t.getPriority();
		var s = CriticalChainDailyWorkService.capture(p);
		assertEquals(LocalDate.of(2030, 6, 3), s.day());
		assertEquals(1, s.rows().size());
		assertEquals(READY, s.rows().getFirst().state());
		assertEquals(List.of(UNASSIGNED), s.rows().getFirst().reasons());
		assertEquals(finish, t.getEnd());
		assertEquals(priority, t.getPriority());
		assertEquals(revision, p.getMutationState().revision());
		assertEquals(dirty, p.needsSaving());
		assertEquals(undo, p.getUndoController().canUndo());
		assertNull(new CriticalChainService().findBaseline(p));
	}

	@Test void unspecifiedStatusDateUsesDocumentClockEvenOnAWeekend() {
		var p = project();
		var t = task(p, "Friday");
		p.clearStatusDate();
		p.setCurrentDateClock(Clock.fixed(Instant.parse("2030-06-07T16:30:00Z"), ZoneId.of("Asia/Tokyo")));
		var s = CriticalChainDailyWorkService.capture(p);
		assertEquals(LocalDate.of(2030, 6, 8), s.day());
		assertTrue(row(p, t).reasons().contains(NONWORKING));
		assertEquals(ADJUST, row(p, t).state());
	}

	@Test void finishToStartWaitsForActualCompletionButFinishToFinishDoesNotBlockStarting() throws Exception {
		var p = project();
		var pred = task(p, "Predecessor");
		var start = task(p, "Finish to start");
		var finish = task(p, "Finish to finish");
		var deps = DependencyService.getInstance();
		deps.newDependency(pred, start, DependencyType.Kind.FS.code(), 8 * HOUR, this);
		deps.newDependency(pred, finish, DependencyType.Kind.FF.code(), 0L, this);
		p.recalculate();
		assertTrue(row(p, start).reasons().contains(PREDECESSOR));
		assertTrue(row(p, finish).reasons().contains(FINISH_LINK));
		assertFalse(row(p, finish).reasons().contains(PREDECESSOR));
		pred.setActualFinish(pred.getEnd());
		p.recalculate();
		assertEquals(DONE, row(p, pred).state());
		assertTrue(row(p, start).reasons().contains(LAG));
		p.restoreStatusDate(MON + 2 * 24 * HOUR);
		assertEquals(READY, row(p, start).state());
	}

	@Test void sharedAssigneeIsBlockedByActualDayLoadButEqualNamesAreNotMerged() {
		var p = project();
		var first = task(p, "A");
		var next = task(p, "B");
		var other = task(p, "C");
		var r = p.getResourcePool().newResourceInstance();
		var r2 = p.getResourcePool().newResourceInstance();
		r.setName("Pat");
		r2.setName("Pat");
		for (var t : List.of(first, next)) AssignmentService.getInstance().newAssignment(t, r, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(other, r2, .5D, 0L, this);
		p.recalculate();
		assertEquals(ADJUST, row(p, first).state());
		assertTrue(row(p, next).reasons().contains(OVER_CAPACITY));
		assertEquals(READY, row(p, other).state());
		assertNotEquals(row(p, first).assignees(), row(p, other).assignees());
	}

	@Test void leadIsLabeledAsForecastAndStartToStartUsesActualStartNotCompletion() throws Exception {
		var p = project();
		var pred = task(p, "Source");
		var lead = task(p, "Lead");
		var ss = task(p, "Start to start");
		var sf = task(p, "Start to finish");
		var deps = DependencyService.getInstance();
		deps.newDependency(pred,lead,DependencyType.Kind.FS.code(),-2 * HOUR,this);
		deps.newDependency(pred,ss,DependencyType.Kind.SS.code(),0,this);
		deps.newDependency(pred,sf,DependencyType.Kind.SF.code(),0,this);
		p.recalculate();
		assertTrue(row(p, lead).reasons().contains(FORECAST_LEAD));
		assertTrue(row(p, ss).reasons().contains(PREDECESSOR));
		assertTrue(row(p, sf).reasons().contains(FINISH_LINK));
		pred.setActualStart(MON);
		p.recalculate();
		assertFalse(row(p, ss).reasons().contains(PREDECESSOR));
		assertFalse(row(p, sf).reasons().contains(FINISH_LINK));
		assertTrue(row(p, lead).reasons().contains(FORECAST_LEAD));
	}

	@Test void futureCompletionDoesNotTurnIntoCompletionAtAnEarlierStatusDate() {
		var p = project();
		var t = task(p,"Two days");
		t.setDuration(16 * HOUR);
		p.recalculate();
		t.setActualFinish(t.getEnd());
		p.recalculate();
		assertEquals(ACTIVE, row(p,t).state());
		assertFalse(row(p,t).reasons().contains(MISSING_FINISH));
		p.restoreStatusDate(MON + 24 * HOUR);
		assertEquals(DONE, row(p,t).state());
	}

	@Test void duplicateLocalIdsDoNotAssignAnotherRowsChainOrHideEitherRow() {
		var p = project();
		var a = task(p, "One");
		var b = task(p, "Two");
		b.setUniqueId(a.getUniqueId());
		var rows = CriticalChainDailyWorkService.capture(p).rows();
		assertEquals(2, rows.size());
		for (var r : rows) {
			assertEquals(ADJUST, r.state());
			assertTrue(r.reasons().contains(AMBIGUOUS_TASK_ID));
			assertEquals(Tier.ORDINARY, r.tier());
			assertNull(r.fixedFinish());
		}
	}

	@Test void projectedTasksBelongToAnotherDocumentAndExternalRowsAreNotRecommendations() {
		var p = project();
		var mine = task(p, "Owner");
		var projected = task(p, "Projected child");
		var external = task(p, "External placeholder");
		projected.setOwningProject(project());
		external.setExternal(true);
		assertEquals(List.of(mine.getUniqueId()), CriticalChainDailyWorkService.capture(p).rows().stream()
			.map(Row::taskId).toList());
	}

	@Test void orderUsesChainThenFeedingThenExistingPriorityFixedFinishAndStableUid() {
		var rows = new ArrayList<Row>();
		rows.add(sample(8, Tier.ORDINARY, 999, 5L));
		rows.add(sample(6, Tier.READY_CHAIN, 200, 3L));
		rows.add(sample(4, Tier.READY_CHAIN, 200, 3L));
		rows.add(sample(2, Tier.ACTIVE_CHAIN, 1, null));
		rows.add(sample(3, Tier.LOW_FEEDING_BUFFER, 1, null));
		rows.add(sample(5, Tier.READY_CHAIN, 200, 4L));
		rows.add(sample(7, Tier.READY_CHAIN, 300, null));
		rows.sort(CriticalChainDailyWorkService.ORDER);
		assertEquals(List.of(2L, 3L, 7L, 4L, 6L, 5L, 8L), rows.stream().map(Row::taskId).toList());
	}

	private static Row sample(long id, Tier tier, int priority, Long fixed) {
		return new Row(id, "T", List.of(), READY, tier, List.of(), priority, fixed);
	}
	@Test
	void matchingDocumentNamesRevisionsAndTaskIdsDoNotSharePublishedRows() {
		var a = project(); var b = project();
		a.setName("Schedule"); b.setName("Schedule");
		var ta = task(a,"Private A"); ta.setUniqueId(101L);
		var tb = task(b,"Private B"); tb.setUniqueId(101L);
		long rev = a.getMutationState().revision();
		assertEquals(rev,b.getMutationState().revision()); assertEquals(a,b);
		boolean dirty = b.needsSaving(), undo = b.getUndoController().canUndo();
		var service = new CriticalChainService();
		var sa = CriticalChainManagementSnapshot.capture(a,service);
		var sb = CriticalChainManagementSnapshot.capture(b,service);
		CriticalChainManagementSnapshot.publish(a,sa);
		assertNull(CriticalChainManagementSnapshot.current(b));
		CriticalChainManagementSnapshot.publish(b,sb);
		assertSame(sa,CriticalChainManagementSnapshot.current(a)); assertSame(sb,CriticalChainManagementSnapshot.current(b));
		org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
			()->CriticalChainManagementSnapshot.publish(b,sa));
		assertSame(sb.row(101L),CriticalChainManagementSnapshot.rowFor(tb));
		a.setName("Renamed"); assertSame(sa,CriticalChainManagementSnapshot.current(a));
		CriticalChainManagementSnapshot.publish(a,null);
		assertNull(CriticalChainManagementSnapshot.current(a)); assertSame(sb,CriticalChainManagementSnapshot.current(b));
		assertEquals(rev,b.getMutationState().revision()); assertEquals(dirty,b.needsSaving()); assertEquals(undo,b.getUndoController().canUndo());
		a.dispose();
		org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,()->CriticalChainManagementSnapshot.publish(a,sa));
		assertNull(CriticalChainManagementSnapshot.current(a)); assertSame(sb,CriticalChainManagementSnapshot.current(b));
		b.runModelMutation(begin->{begin.run();tb.setName("revised");return true;});
		var latest = CriticalChainManagementSnapshot.capture(b,service);
		CriticalChainManagementSnapshot.publish(b,latest);
		CriticalChainManagementSnapshot.publish(b,sb);
		assertSame(latest,CriticalChainManagementSnapshot.current(b));
	}
}

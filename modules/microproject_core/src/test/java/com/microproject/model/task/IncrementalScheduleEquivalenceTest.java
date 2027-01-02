/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.field.FieldContext;
import com.microproject.node.Node;
import com.microproject.options.CalendarOption;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.schedule.ConstraintType;
import com.microproject.schedule.ScheduleService;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Incremental scheduling (suspended-batch single-start recalculation, summary child bounds, assignment node
 * insertion) must yield exactly the early and late dates of a full recalculation, and undo must restore them.
 */
class IncrementalScheduleEquivalenceTest {
	private static long day() {
		return CalendarOption.getInstance().getMillisPerDay();
	}

	private final class Fixture {
		final Project project;
		final Node phase1Node;
		final Node phase2Node;
		final NormalTask phase1;
		final NormalTask phase2;
		final NormalTask[] a = new NormalTask[3];
		final NormalTask[] b = new NormalTask[3];

		Fixture(boolean forward) throws Exception {
			DataFactoryUndoController undoController = new DataFactoryUndoController();
			project = Project.createProject(ResourcePool.createRourcePool("equivalence", undoController), undoController);
			project.initialize(false, false);
			if (!forward)
				project.setForward(false);
			phase1Node = project.createLocalTaskNode(null);
			phase1 = (NormalTask) phase1Node.getImpl();
			phase2Node = project.createLocalTaskNode(null);
			phase2 = (NormalTask) phase2Node.getImpl();
			for (int i = 0; i < 3; i++) {
				a[i] = (NormalTask) project.createLocalTaskNode(phase1Node).getImpl();
				a[i].setDuration((i + 2) * day());
			}
			for (int i = 0; i < 3; i++) {
				b[i] = (NormalTask) project.createLocalTaskNode(phase2Node).getImpl();
				b[i].setDuration((i + 2) * day());
			}
			for (int i = 0; i < 2; i++) {
				DependencyService.getInstance().newDependency(a[i], a[i + 1], DependencyType.FS, 0L, IncrementalScheduleEquivalenceTest.this);
				DependencyService.getInstance().newDependency(b[i], b[i + 1], DependencyType.FS, 0L, IncrementalScheduleEquivalenceTest.this);
			}
			DependencyService.getInstance().newDependency(a[2], b[0], DependencyType.FS, 0L, IncrementalScheduleEquivalenceTest.this);
			if (!forward) {
				for (NormalTask t : all())
					t.setForward(false);
			}
			project.recalculate();
		}

		List<NormalTask> all() {
			List<NormalTask> list = new ArrayList<>();
			list.add(phase1);
			list.add(phase2);
			list.addAll(List.of(a));
			list.addAll(List.of(b));
			return list;
		}

		List<Long> snapshot() {
			List<Long> dates = new ArrayList<>();
			dates.add(project.getStart());
			dates.add(project.getEnd());
			for (NormalTask t : all()) {
				dates.add(t.getEarlyStart());
				dates.add(t.getEarlyFinish());
				dates.add(t.getLateStart());
				dates.add(t.getLateFinish());
			}
			return dates;
		}

		void assertEqualsFullRecalculation(String step) {
			List<Long> incremental = snapshot();
			project.recalculate();
			assertEquals(incremental, snapshot(), "incremental result differs from full recalculation: " + step);
		}
	}

	private void setDuration(NormalTask task, long duration) throws Exception {
		FieldContext context = new FieldContext();
		context.setTaskSheetUpdate(true);
		Configuration.getFieldFromId("Field.duration").setValue(task, this, new Duration(duration), context);
	}

	private void setConstraint(Fixture f, long date) {
		ScheduleService.getInstance().setConstraint(this, f.phase2, ConstraintType.Kind.SNET, date,
			f.project.getUndoController().getEditSupport());
	}

	private ResourceImpl resource(Project project) {
		return project.getResourcePool().newResourceInstance();
	}

	private interface Edit {
		void run() throws Exception;
	}

	/** Runs the edit on its own, or inside an updates-suspended batch. */
	private void edit(Project project, boolean batched, Edit edit) throws Exception {
		if (!batched) {
			edit.run();
			return;
		}
		int transaction = project.fireMultipleTransaction(0, true);
		try {
			edit.run();
		} finally {
			project.fireMultipleTransaction(transaction, false);
		}
	}

	/** Critical chain c0 -> c1 -> c2 (5 days each) and an independent noncritical task with slack. */
	private final class SlackFixture {
		final Project project;
		final NormalTask[] chain = new NormalTask[3];
		final NormalTask side;

		SlackFixture() throws Exception {
			DataFactoryUndoController undoController = new DataFactoryUndoController();
			project = Project.createProject(ResourcePool.createRourcePool("slack", undoController), undoController);
			project.initialize(false, false);
			for (int i = 0; i < 3; i++) {
				chain[i] = (NormalTask) project.createLocalTaskNode(null).getImpl();
				chain[i].setDuration(5L * day());
			}
			side = (NormalTask) project.createLocalTaskNode(null).getImpl();
			side.setDuration(2L * day());
			for (int i = 0; i < 2; i++)
				DependencyService.getInstance().newDependency(chain[i], chain[i + 1], DependencyType.FS, 0L, IncrementalScheduleEquivalenceTest.this);
			project.recalculate();
		}

		List<NormalTask> all() {
			List<NormalTask> list = new ArrayList<>(List.of(chain));
			list.add(side);
			return list;
		}

		List<Long> snapshot() {
			List<Long> dates = new ArrayList<>();
			dates.add(project.getStart());
			dates.add(project.getEnd());
			for (NormalTask t : all()) {
				dates.add(t.getEarlyStart());
				dates.add(t.getEarlyFinish());
				dates.add(t.getLateStart());
				dates.add(t.getLateFinish());
				dates.add(t.getTotalSlack());
				dates.add(t.isCritical() ? 1L : 0L);
			}
			return dates;
		}

		void assertEqualsFullRecalculation(String step) {
			List<Long> incremental = snapshot();
			project.recalculate();
			assertEquals(incremental, snapshot(), "incremental result differs from full recalculation: " + step);
		}
	}

	@Test
	void batchedNoncriticalDurationChangeKeepsLateDatesAndSlackOfFullRecalculation() throws Exception {
		SlackFixture f = new SlackFixture();
		assertEquals(false, f.side.isCritical());
		List<Long> before = f.snapshot();

		int transaction = f.project.fireMultipleTransaction(0, true);
		try {
			setDuration(f.side, 4L * day());
		} finally {
			f.project.fireMultipleTransaction(transaction, false);
		}
		assertNotEquals(before, f.snapshot(), "late start and slack must move");
		f.assertEqualsFullRecalculation("batched noncritical duration increase");
	}

	@Test
	void unbatchedNoncriticalDurationChangeKeepsLateDatesAndSlackOfFullRecalculation() throws Exception {
		SlackFixture f = new SlackFixture();
		List<Long> before = f.snapshot();

		setDuration(f.side, 4L * day());
		assertNotEquals(before, f.snapshot(), "late start and slack must move");
		f.assertEqualsFullRecalculation("unbatched noncritical duration increase");
		setDuration(f.side, day());
		f.assertEqualsFullRecalculation("unbatched noncritical duration decrease");
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void assignedNoncriticalDurationChangeMatchesFullRecalculation(boolean batched) throws Exception {
		SlackFixture f = new SlackFixture();
		AssignmentService.getInstance().newAssignment(f.side, resource(f.project), 1.0d, 0L, this);
		f.project.recalculate();
		assertEquals(true, f.side.hasRealAssignments());
		assertEquals(false, f.side.isCritical());
		List<Long> before = f.snapshot();

		edit(f.project, batched, () -> setDuration(f.side, day()));
		assertEquals(day(), f.side.getDuration());
		assertNotEquals(before, f.snapshot(), "early finish must move");
		assertEquals(false, f.side.isCritical());
		f.assertEqualsFullRecalculation("assigned noncritical duration decrease");

		edit(f.project, batched, () -> setDuration(f.side, 4L * day()));
		assertEquals(false, f.side.isCritical());
		f.assertEqualsFullRecalculation("assigned noncritical duration increase within slack");
	}

	@Test
	void noncriticalTaskBecomingCriticalMatchesFullRecalculation() throws Exception {
		SlackFixture f = new SlackFixture();
		assertEquals(false, f.side.isCritical());

		int transaction = f.project.fireMultipleTransaction(0, true);
		try {
			setDuration(f.side, 15L * day());
		} finally {
			f.project.fireMultipleTransaction(transaction, false);
		}
		f.assertEqualsFullRecalculation("batched noncritical task becoming critical");

		setDuration(f.side, 20L * day());
		f.assertEqualsFullRecalculation("unbatched, longer than the old chain");
		setDuration(f.side, 2L * day());
		f.assertEqualsFullRecalculation("unbatched, back to noncritical");
	}

	@Test
	void durationChangingAssignmentOnCriticalChildMatchesFullRecalculation()throws Exception {
		Fixture f = new Fixture(true);
		NormalTask target = f.b[1];
		AssignmentService.getInstance().newAssignment(target, resource(f.project), 1.0d, 0L, this);
		f.project.recalculate();
		List<Long> before = f.snapshot();
		long durationBefore = target.getDuration();

		AssignmentService.getInstance().newAssignment(target, resource(f.project), 1.0d, 0L, this);
		assertNotEquals(durationBefore, target.getDuration(), "second resource must shorten the effort-driven task");
		assertNotEquals(before, f.snapshot(), "dates must move");
		f.assertEqualsFullRecalculation("after duration-changing assignment");

		f.project.getUndoController().undo();
		assertEquals(before, f.snapshot(), "undo must restore all dates");
		f.assertEqualsFullRecalculation("after undo");
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void shorteningAssignmentOnLatestFinishingTaskRefreshesScheduleExtrema(boolean batched) throws Exception {
		Fixture f = new Fixture(true);
		NormalTask last = f.b[2];
		AssignmentService.getInstance().newAssignment(last, resource(f.project), 1.0d, 0L, this);
		f.project.recalculate();
		long latestBefore = f.project.getLatestFinishingTask();
		long durationBefore = last.getDuration();

		edit(f.project, batched, () -> AssignmentService.getInstance().newAssignment(last, resource(f.project), 1.0d, 0L, this));
		assertNotEquals(durationBefore, last.getDuration(), "second resource must shorten the effort-driven task");
		long latestIncremental = f.project.getLatestFinishingTask();
		long earliestIncremental = f.project.getEarliestStartingTask();
		assertNotEquals(latestBefore, latestIncremental, "latest finish must move");

		f.project.recalculate();
		assertEquals(f.project.getLatestFinishingTask(), latestIncremental, "latest finish differs from full recalculation");
		assertEquals(f.project.getEarliestStartingTask(), earliestIncremental, "earliest start differs from full recalculation");
	}

	@Test
	void durationPreservingAssignmentKeepsAllDatesAndMatchesFullRecalculation() throws Exception {
		Fixture f = new Fixture(true);
		List<Long> before = f.snapshot();
		long durationBefore = f.b[1].getDuration();

		AssignmentService.getInstance().newAssignment(f.b[1], resource(f.project), 1.0d, 0L, this);
		assertEquals(durationBefore, f.b[1].getDuration());
		assertEquals(before, f.snapshot(), "first assignment must not move any date");
		f.assertEqualsFullRecalculation("after duration-preserving assignment");

		f.project.getUndoController().undo();
		assertEquals(before, f.snapshot(), "undo must restore all dates");
	}

	@Test
	void summaryConstraintBoundChangesMatchFullRecalculation() throws Exception {
		Fixture f = new Fixture(true);
		long start = f.phase2.getStart();
		var cal = f.project.getEffectiveWorkCalendar();
		List<Long> before = f.snapshot();

		setConstraint(f, cal.add(start, 10L * day(), false));
		f.assertEqualsFullRecalculation("SNET later than natural start");
		setConstraint(f, cal.add(start, 20L * day(), false));
		f.assertEqualsFullRecalculation("SNET moved later");
		setConstraint(f, cal.add(start, 5L * day(), false));
		f.assertEqualsFullRecalculation("SNET moved earlier");
		setConstraint(f, start);
		f.assertEqualsFullRecalculation("SNET back at natural start");
		assertEquals(before, f.snapshot());
	}

	@Test
	void childDurationChangeAndUndoMatchFullRecalculation() throws Exception {
		Fixture f = new Fixture(true);
		List<Long> before = f.snapshot();

		setDuration(f.a[1], 6L * day());
		assertNotEquals(before, f.snapshot(), "dates must move");
		f.assertEqualsFullRecalculation("after child duration increase");
		setDuration(f.b[2], day());
		f.assertEqualsFullRecalculation("after later child duration decrease");

		f.project.getUndoController().undo();
		f.assertEqualsFullRecalculation("after first undo");
		f.project.getUndoController().undo();
		assertEquals(before, f.snapshot(), "undo must restore all dates");
		f.assertEqualsFullRecalculation("after second undo");
	}

	@Test
	void backwardScheduledTasksWithAssignmentMatchFullRecalculation() throws Exception {
		Fixture f = new Fixture(false);
		AssignmentService.getInstance().newAssignment(f.b[1], resource(f.project), 1.0d, 0L, this);
		f.project.recalculate();
		List<Long> before = f.snapshot();

		AssignmentService.getInstance().newAssignment(f.b[1], resource(f.project), 1.0d, 0L, this);
		f.assertEqualsFullRecalculation("backward, after second assignment");
		AssignmentService.getInstance().newAssignment(f.a[0], resource(f.project), 1.0d, 0L, this);
		f.assertEqualsFullRecalculation("backward, after assignment in phase 1");

		f.project.getUndoController().undo();
		f.project.getUndoController().undo();
		assertEquals(before, f.snapshot(), "undo must restore all dates");
	}

	// Inferred from https://support.microsoft.com/en-us/project/late-finish-task-field:
	// both successors and project completion can limit LF, even when a separate
	// terminal task masks the missing finish edge on the project itself.
	@ParameterizedTest
	@ValueSource(strings = {"ASAP", "ALAP", "manual", "inactive"})
	void startLinkedSourceCanMoveTheFinishWithoutMovingItsSuccessor(String mode) throws Exception {
		long hour = 3_600_000L;
		long monday = Instant.parse("2026-12-14T08:00:00Z").toEpochMilli();
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("SS", undo), undo);
		project.initialize(false, false);
		project.setStartDate(monday);
		NormalTask source = project.createScriptedTask();
		NormalTask target = project.createScriptedTask();
		NormalTask other = project.createScriptedTask();
		source.setDuration(hour);
		target.setDuration(hour);
		other.setDuration(hour / 2);
		if ("manual".equals(mode)) other.setManuallyScheduled(true);
		if ("inactive".equals(mode)) other.setInactiveTask(true);
		if (!"ASAP".equals(mode)) other.setScheduleConstraint(ConstraintType.Kind.ALAP, 0L);
		var service = DependencyService.getInstance();
		var link = service.newDependency(source, target, DependencyType.Kind.SS, -hour, project);
		project.recalculate();
		for (long duration : new long[] {hour, 3 * hour, hour}) {
			setDuration(source, duration);
			for (int pass = 0; pass < 2; pass++) {
				if (pass == 1) project.recalculate();
				assertEquals(monday + duration, project.getEnd());
				assertEquals(monday, source.getLateStart());
				assertEquals(monday + duration, source.getLateFinish());
				assertEquals(0L, source.getTotalSlack());
				assertTrue(source.isCritical());
				assertEquals(monday + duration, target.getLateFinish());
				assertEquals(duration, target.getFreeSlack());
				assertFalse(target.isCritical());
				assertEquals(monday + duration, project.getEnd());
			}
		}
		service.remove(link, this, true, project);
		assertEquals(monday, target.getStart());
		undo.undo();
		assertEquals(Instant.parse("2026-12-11T16:00:00Z").toEpochMilli(), target.getStart());
		assertEquals(monday + hour, project.getEnd());
		assertEquals(monday + hour, source.getLateFinish());
		undo.redo();
		assertEquals(monday, target.getStart());
		assertEquals(monday + hour, project.getEnd());
	}

	@ParameterizedTest
	@ValueSource(strings = {"deadline", "markTaskAsMilestone"})
	void ssCompletionSurvivesSheetMetadataEdits(String field) throws Exception {
		long hour = 3_600_000L;
		long monday = Instant.parse("2026-12-14T08:00:00Z").toEpochMilli();
		long future = Instant.parse("2026-12-17T17:00:00Z").toEpochMilli();
		boolean deadline = "deadline".equals(field);
		FieldContext context = new FieldContext();
		context.setTaskSheetUpdate(true);
		for (int hours : new int[] {1, 4}) {
			var undo = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("SS", undo), undo);
			project.initialize(false, false);
			project.setStartDate(monday);
			NormalTask source = project.createScriptedTask();
			NormalTask target = project.createScriptedTask();
			NormalTask other = project.createScriptedTask();
			source.setDuration(3 * hour);
			target.setDuration(hour);
			other.setDuration(hours * hour);
			DependencyService.getInstance().newDependency(source, target, DependencyType.Kind.SS, 0L, project);
			project.recalculate();
			long finish = hours == 1 ? source.getEnd() : other.getEnd();
			for (NormalTask edited : List.of(source, target)) {
				for (Object value : deadline ? List.of(future, monday + hour / 2, 0L) : List.of(true, false)) {
					Configuration.getFieldFromId("Field." + field).setValue(edited, this, value, context);
					if (deadline) assertEquals(value, edited.getDeadline());
					else assertEquals(value, edited.isMarkTaskAsMilestone());
					boolean missed = deadline && value.equals(monday + hour / 2);
					for (int pass = 0; pass < 2; pass++) {
						if (pass == 1) project.recalculate();
						assertEquals(finish, project.getEnd());
						assertEquals(finish, source.getLateFinish());
						assertEquals(hours == 1 ? 0L : hour, source.getTotalSlack());
						assertEquals(missed || edited == source && hours == 1, edited.isCritical());
						assertEquals(missed, new ScheduleDiagnosticsService().diagnose(edited).stream()
							.anyMatch(issue -> issue.type() == ScheduleDiagnosticsService.Type.MISSED_DEADLINE));
					}
				}
			}
			project.dispose();
		}
	}

	/** #2437: an FS chain that runs back up the row order across summaries is updated by one duration edit. */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void durationEditPropagatesAlongAnFsChainAgainstTheRowOrderAcrossSummaries(boolean mergeIntoB1) throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("cross-summary", undoController), undoController);
		project.initialize(false, false);
		long start = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		project.setStart(start);
		project.setStartConstraint(start);
		Node aNode = project.createLocalTaskNode(null);
		NormalTask a1 = (NormalTask) project.createLocalTaskNode(aNode).getImpl();
		NormalTask a2 = (NormalTask) project.createLocalTaskNode(aNode).getImpl();
		Node bNode = project.createLocalTaskNode(null);
		NormalTask b1 = (NormalTask) project.createLocalTaskNode(bNode).getImpl();
		NormalTask b2 = (NormalTask) project.createLocalTaskNode(bNode).getImpl();
		NormalTask a = (NormalTask) aNode.getImpl(), b = (NormalTask) bNode.getImpl();
		for (NormalTask task : List.of(a1, a2, b1, b2))
			task.setDuration(2 * day());
		b2.setDuration(5 * day());
		List<NormalTask[]> links = new ArrayList<>();
		links.add(new NormalTask[] { b2, a1 });
		links.add(new NormalTask[] { a1, a2 });
		links.add(new NormalTask[] { a2, b1 });
		if (mergeIntoB1)
			links.add(new NormalTask[] { b2, b1 });
		for (NormalTask[] link : links)
			DependencyService.getInstance().newDependency(link[0], link[1], DependencyType.FS, 0L, this);
		project.recalculate();
		undoController.discardAllEdits();

		setDuration(b2, 8 * day());
		for (NormalTask[] link : links)
			assertTrue(link[1].getStart() >= link[0].getEnd(), "successor starts at "
				+ Instant.ofEpochMilli(link[1].getStart()) + " before its predecessor ends at " + Instant.ofEpochMilli(link[0].getEnd()));
		assertTrue(a.getEnd() >= a2.getEnd() && b.getEnd() >= b1.getEnd(), "summaries cover their children");
		List<Long> incremental = dates(project, a, b, a1, a2, b1, b2);
		project.recalculate();
		assertEquals(incremental, dates(project, a, b, a1, a2, b1, b2), "no manual recalculation is needed");
		project.recalculate();
		assertEquals(incremental, dates(project, a, b, a1, a2, b1, b2));

		undoController.undo();
		List<Long> undone = dates(project, a, b, a1, a2, b1, b2);
		project.recalculate();
		assertEquals(undone, dates(project, a, b, a1, a2, b1, b2), "Undo also needs no manual recalculation");
		undoController.redo();
		assertEquals(incremental, dates(project, a, b, a1, a2, b1, b2));
	}

	private static List<Long> dates(Project project, NormalTask... tasks) {
		List<Long> dates = new ArrayList<>();
		dates.add(project.getEnd());
		for (NormalTask task : tasks) {
			dates.add(task.getStart());
			dates.add(task.getEnd());
		}
		return dates;
	}

	/**
	 * A summary shows the actual start of its first started child. That date must neither hold its unstarted children
	 * nor release them from the predecessor of the summary.
	 */
	@Test
	void aStartedChildDoesNotMoveItsUnstartedSiblings() throws Exception {
		Fixture f = new Fixture(true);
		NormalTask late = (NormalTask) f.project.createLocalTaskNode(f.phase1Node).getImpl();
		NormalTask open = (NormalTask) f.project.createLocalTaskNode(f.phase1Node).getImpl();
		NormalTask early = (NormalTask) f.project.createLocalTaskNode(f.phase2Node).getImpl();
		NormalTask held = (NormalTask) f.project.createLocalTaskNode(f.phase2Node).getImpl();
		for (NormalTask task : List.of(late, open, early, held)) task.setDuration(day());
		DependencyService.getInstance().newDependency(f.a[2], f.phase2, DependencyType.FS, 0L, this);
		late.setScheduleConstraint(ConstraintType.Kind.SNET, f.a[1].getStart());
		f.project.recalculate();
		long openStart = open.getStart(), heldStart = held.getStart(), phase1Start = f.phase1.getStart();
		assertEquals(f.a[0].getStart(), openStart);
		assertTrue(heldStart >= f.a[2].getEnd());

		late.setPercentComplete(0.5D);
		early.setPercentComplete(0.5D);
		early.setActualStart(openStart);
		for (int i = 0; i < 2; i++) {
			f.project.recalculate();
			assertEquals(late.getActualStart(), f.phase1.getActualStart());
			assertTrue(late.getActualStart() > openStart);
			assertEquals(openStart, early.getActualStart());
			assertEquals(openStart, open.getStart());
			assertEquals(phase1Start, f.phase1.getStart());
			assertEquals(heldStart, held.getStart());
		}
	}
}

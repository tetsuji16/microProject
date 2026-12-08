/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.collaboration.OperationLog;
import com.microproject.collaboration.ProjectMergeService;
import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.model.task.TaskSplitInterval;
import com.microproject.node.Node;
import com.microproject.options.CalendarOption;
import com.microproject.schedule.IntervalDragRequest;
import com.microproject.schedule.IntervalIdentity;
import com.microproject.schedule.ScheduleInterval;
import com.microproject.schedule.ScheduleService;
import com.microproject.schedule.SchedulingType;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.testsupport.ProjectInvariants;
import com.microproject.undo.DataFactoryUndoController;

/**
 * A project the user opens is read by different code than the code that builds one in memory, and
 * the reader writes through different setters (issue #2096; #2088 was found only on loaded tasks).
 * This builds one project, saves and reloads it through MPO and MSPDI, applies the same edits to all
 * three and requires the per-task schedule state to stay equal.
 */
class LoadedVersusCreatedParityTest {
	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	private static final long MONDAY = Instant.parse("2026-06-08T08:00:00Z").toEpochMilli();

	@Test
	void mpoReloadDatesMatchesCreatedAfterLoad() throws Exception {
		assertParity(Format.MPO, false, Attribute.DATES);
	}

	@Test
	void mpoReloadWorkMatchesCreatedAfterLoad() throws Exception {
		assertParity(Format.MPO, false, Attribute.WORK);
	}

	@Test
	void mpoReloadProgressMatchesCreatedAfterLoad() throws Exception {
		assertParity(Format.MPO, false, Attribute.PROGRESS);
	}

	@Test
	void mpoReloadAssignmentsMatchesCreatedAfterLoad() throws Exception {
		assertParity(Format.MPO, false, Attribute.ASSIGNMENTS);
	}

	@Test
	void mpoReloadConstraintMatchesCreatedAfterLoad() throws Exception {
		assertParity(Format.MPO, false, Attribute.CONSTRAINT);
	}

	@Test
	void mpoReloadDatesMatchesCreatedAfterTheSameEdits() throws Exception {
		assertParity(Format.MPO, true, Attribute.DATES);
	}

	@Test
	void mpoReloadWorkMatchesCreatedAfterTheSameEdits() throws Exception {
		assertParity(Format.MPO, true, Attribute.WORK);
	}

	@ParameterizedTest
	@EnumSource(NativeWorkEdit.class)
	void nativeFullRateWorkFollowsEachEditAfterTwoFileOpens(NativeWorkEdit edit, @TempDir Path temp)
			throws Exception {
		Project fresh = buildProject();
		long day = CalendarOption.getInstance().getMillisPerDay();
		Path archive = temp.resolve("work.mpo");
		writeMpoFile(fresh, archive);

		// A no-op Save of an opened archive must not manufacture collaboration operations.
		byte[] operations = operationLog(archive);
		writeMpoFile(opened.open(readMpoFile(archive)), archive);
		assertArrayEquals(operations, operationLog(archive), "restoring a flat rate is not an edit");

		for (int pass = 0; pass < 2; pass++) {
			Project loaded = opened.open(readMpoFile(archive));
			NormalTask freshTask = find(fresh, edit.taskName);
			NormalTask loadedTask = find(loaded, edit.taskName);
			long planned = freshTask.getWork(null);
			assertEquals(planned, loadedTask.getWork(null), "opening alone must retain saved Work");
			opened.open(fresh);
			applyNativeWorkEdit(fresh, freshTask, edit, day);
			opened.open(loaded);
			applyNativeWorkEdit(loaded, loadedTask, edit, day);
			long expected = edit == NativeWorkEdit.SPLIT_SEGMENT ? planned : planned + day;
			assertAll(edit + " pass " + (pass + 1),
				() -> assertEquals(expected, freshTask.getWork(null), "fixture must exercise the intended Work change"),
				() -> assertEquals(expected, loadedTask.getWork(null), "same edit of the reopened task"),
				() -> assertEquals(expected, loadedTask.getRemainingWork(null), "no actual work"),
				() -> assertEquals(freshTask.getStart(), loadedTask.getStart()),
				() -> assertEquals(freshTask.getEnd(), loadedTask.getEnd()),
				() -> assertEquals(freshTask.getDuration(), loadedTask.getDuration()),
				() -> assertEquals(freshTask.getTaskSplitIntervals(), loadedTask.getTaskSplitIntervals()));
			writeMpoFile(loaded, archive);
		}
		NormalTask finalReopen = find(opened.open(readMpoFile(archive)), edit.taskName);
		NormalTask finalFresh = find(fresh, edit.taskName);
		assertEquals(finalFresh.getWork(null), finalReopen.getWork(null));
		assertEquals(finalFresh.getStart(), finalReopen.getStart());
		assertEquals(finalFresh.getEnd(), finalReopen.getEnd());
		assertEquals(finalFresh.getTaskSplitIntervals(), finalReopen.getTaskSplitIntervals());
	}

	@Test
	void nativeFullRateWorkUsesWorkCalendarAcrossSpringWeekendAndTaskHoliday(@TempDir Path temp) throws Exception {
		long friday = Instant.parse("2026-03-06T08:00:00Z").toEpochMilli();
		long mondayHoliday = Instant.parse("2026-03-09T00:00:00Z").toEpochMilli();
		long tuesdayFinish = Instant.parse("2026-03-10T17:00:00Z").toEpochMilli();
		long wednesdayFinish = Instant.parse("2026-03-11T17:00:00Z").toEpochMilli();
		Project fresh = buildProject(friday);
		NormalTask task = find(fresh, NativeWorkEdit.SHEET_FINISH.taskName);
		long day = CalendarOption.getInstance().getMillisPerDay();
		WorkingCalendar calendar = WorkingCalendar.getInstanceBasedOn(fresh.getWorkCalendar());
		calendar.setName("No work on March 9");
		calendar.addOrReplaceException(new WorkDay(mondayHoliday));
		task.setWorkCalendar(calendar);
		task.setDuration(2L * day);
		fresh.recalculate();
		assertEquals(friday, task.getStart());
		assertEquals(tuesdayFinish, task.getEnd(), "the working span skips both the DST weekend and Monday's exception");

		Path archive = temp.resolve("holiday.mpo");
		writeMpoFile(fresh, archive);
		Project loaded = opened.open(readMpoFile(archive));
		NormalTask reopened = find(loaded, task.getName());
		assertEquals(tuesdayFinish, reopened.getEnd());
		applyNativeWorkEdit(loaded, reopened, NativeWorkEdit.SHEET_FINISH, day);
		assertEquals(friday, reopened.getStart());
		assertEquals(wednesdayFinish, reopened.getEnd());
		assertEquals(3L * day, reopened.getWork(null));
	}


	@Test
	void nativeFileKeepsAnIndependentWorkPercentWithoutInferringAnUnstartedRate(@TempDir Path temp)
			throws Exception {
		Project fresh = buildProject();
		NormalTask task = find(fresh, NativeWorkEdit.SHEET_FINISH.taskName);
		Assignment assignment = (Assignment) task.getAssignments().getFirst();
		assignment.forceUnits(0.5D);
		long work = task.getDurationMillis();
		long assignmentRemaining = assignment.getRemainingWork(null);
		task.restoreMpoUnassignedWork(work);
		task.setImportedPercentWorkComplete(0.37D);
		assertEquals(0D, task.getPercentComplete(), "only the independent work ratio is declared");
		assertEquals(0L, task.getActualStart());
		assertEquals(0L, assignment.getActualWork(null));
		assertTrue(assignmentRemaining < work, "fixture must not already have the full rate");

		Path archive = temp.resolve("work-progress.mpo");
		writeMpoFile(fresh, archive);
		byte[] operations = operationLog(archive);
		for (int i = 0; i < 2; i++) {
			Project reopened = opened.open(readMpoFile(archive));
			NormalTask loaded = find(reopened, task.getName());
			Assignment loadedAssignment = (Assignment) loaded.getAssignments().getFirst();
			assertAll(
				() -> assertEquals(0.37D, loaded.getPercentWorkComplete(), 1e-9),
				() -> assertEquals(0D, loaded.getPercentComplete()),
				() -> assertEquals(0L, loaded.getActualStart()),
				() -> assertEquals(0L, loaded.getStop()),
				() -> assertEquals(0D, loadedAssignment.getPercentComplete()),
				() -> assertEquals(0L, loadedAssignment.getActualDuration()),
				() -> assertEquals(0L, loadedAssignment.getActualWork(null)),
				() -> assertEquals(work, loaded.getWork(null)),
				() -> assertEquals(0.5D, loadedAssignment.getUnits(), "do not infer a new rate from duration"),
				() -> assertEquals(assignmentRemaining, loadedAssignment.getRemainingWork(null)));
			writeMpoFile(reopened, archive);
			assertArrayEquals(operations, operationLog(archive), "read/save must not author progress operations");
		}
	}

	@ParameterizedTest
	@EnumSource(NativeWorkException.class)
	void nativeWorkRestoreLeavesOtherShapesAtTheirLegacyRate(NativeWorkException exception) throws Exception {
		Project project = buildProject();
		NormalTask task = find(project, NativeWorkEdit.SHEET_FINISH.taskName);
		Assignment assignment = (Assignment) task.getAssignments().getFirst();
		switch (exception) {
			case MANUAL -> task.setManuallyScheduled(true);
			case FIXED_DURATION -> task.setSchedulingType(SchedulingType.Kind.FIXED_DURATION);
			case FIXED_WORK -> task.setSchedulingType(SchedulingType.Kind.FIXED_WORK);
			case STARTED -> task.setPercentComplete(0.5d);
			case CONTOURED -> assignment.setWorkContourTypeKind(ContourTypes.Kind.BACK_LOADED);
			case ZERO, UNEQUAL, NO_SCALAR -> { }
		}
		// This is the ordinary default rate reduced by the embedded snapshot reader. The
		// following scalar is the native sidecar's contribution before reconciliation.
		assignment.forceUnits(0.5d);
		long restoredScalar = switch (exception) {
			case ZERO -> 0L;
			case UNEQUAL -> 3_600_000L;
			default -> task.getDurationMillis();
		};
		if (exception != NativeWorkException.NO_SCALAR) task.restoreMpoUnassignedWork(restoredScalar);
		long priorWork = task.getWork(null);
		long priorActual = task.getActualWork(null);
		long priorRemaining = task.getRemainingWork(null);
		var priorContour = assignment.getWorkContourTypeKind();
		task.reconcileMpoUnassignedWork();

		assertEquals(0.5d, assignment.getUnits(), "do not infer a full rate for " + exception);
		assertEquals(priorWork, task.getWork(null));
		assertEquals(priorActual, task.getActualWork(null));
		assertEquals(priorRemaining, task.getRemainingWork(null));
		assertEquals(priorContour, assignment.getWorkContourTypeKind());
	}

	private enum NativeWorkException {
		MANUAL, FIXED_DURATION, FIXED_WORK, STARTED, CONTOURED, ZERO, UNEQUAL, NO_SCALAR
	}

	private enum NativeWorkEdit {
		SHEET_FINISH("Unassigned B"),
		BAR_END("Unassigned B"),
		SPLIT_SEGMENT("Split");

		private final String taskName;

		NativeWorkEdit(String taskName) {
			this.taskName = taskName;
		}
	}

	private static void applyNativeWorkEdit(Project project, NormalTask task, NativeWorkEdit edit, long day)
			throws Exception {
		long extendedFinish = task.getEffectiveWorkCalendar().add(task.getEnd(), day, true);
		switch (edit) {
			case SHEET_FINISH -> {
				FieldContext sheet = new FieldContext();
				sheet.setTaskSheetUpdate(true);
				setDate(task, "Field.finish", extendedFinish, sheet);
			}
			case BAR_END -> {
				ScheduleInterval bar = firstInterval(task);
				assertTrue(ScheduleService.getInstance().setInterval(project, task, bar.getStart(), extendedFinish,
					bar, null, IntervalDragRequest.resize(IntervalDragRequest.Operation.RESIZE_END,
						IntervalIdentity.of(0, intervalCount(task)))));
			}
			case SPLIT_SEGMENT -> {
				ScheduleInterval first = firstInterval(task);
				long hour = 3_600_000L;
				assertTrue(ScheduleService.getInstance().setInterval(project, task, first.getStart() + hour,
					first.getEnd() + hour, first, null, IntervalDragRequest.move(IntervalIdentity.of(0, intervalCount(task)))));
			}
		}
		project.recalculate();
	}

	private static void writeMpoFile(Project project, Path path) throws Exception {
		MpoFileImporter writer = new MpoFileImporter();
		writer.setFileName(path.toString());
		writer.setProject(project);
		writer.setProjectFactory(ProjectFactory.getInstance());
		writer.exportFile();
	}

	private static byte[] operationLog(Path path) throws Exception {
		try (ZipFile archive = new ZipFile(path.toFile());
				var operations = archive.getInputStream(archive.getEntry(MpoFileImporter.OPERATIONS_ENTRY))) {
			return operations.readAllBytes();
		}
	}

	private static Project readMpoFile(Path path) throws Exception {
		byte[] bytes = Files.readAllBytes(path);
		MpoFileImporter reader = new MpoFileImporter();
		reader.setFileName(path.toString());
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.importFile();
		assertArrayEquals(bytes, Files.readAllBytes(path), "opening must not rewrite the archive");
		return reader.getProject();
	}

	@Test
	void mpoReloadProgressMatchesCreatedAfterTheSameEdits() throws Exception {
		assertParity(Format.MPO, true, Attribute.PROGRESS);
	}

	@Test
	void mpoReloadAssignmentsMatchesCreatedAfterTheSameEdits() throws Exception {
		assertParity(Format.MPO, true, Attribute.ASSIGNMENTS);
	}

	@Test
	void mpoReloadConstraintMatchesCreatedAfterTheSameEdits() throws Exception {
		assertParity(Format.MPO, true, Attribute.CONSTRAINT);
	}

	@Test
	@Disabled("#2158")
	void mspdiReloadDatesMatchesCreatedAfterLoad() throws Exception {
		assertParity(Format.MSPDI, false, Attribute.DATES);
	}

	@Test
	void mspdiReloadWorkMatchesCreatedAfterLoad() throws Exception {
		assertParity(Format.MSPDI, false, Attribute.WORK);
	}

	@Test
	void mspdiReloadProgressMatchesCreatedAfterLoad() throws Exception {
		assertParity(Format.MSPDI, false, Attribute.PROGRESS);
	}

	@Test
	void mspdiReloadAssignmentsMatchesCreatedAfterLoad() throws Exception {
		assertParity(Format.MSPDI, false, Attribute.ASSIGNMENTS);
	}

	@Test
	void mspdiReloadConstraintMatchesCreatedAfterLoad() throws Exception {
		assertParity(Format.MSPDI, false, Attribute.CONSTRAINT);
	}

	@Test
	@Disabled("#2158")
	void mspdiReloadDatesMatchesCreatedAfterTheSameEdits() throws Exception {
		assertParity(Format.MSPDI, true, Attribute.DATES);
	}

	@Test
	void mspdiReloadWorkMatchesCreatedAfterTheSameEdits() throws Exception {
		assertParity(Format.MSPDI, true, Attribute.WORK);
	}

	@Test
	void mspdiReloadProgressMatchesCreatedAfterTheSameEdits() throws Exception {
		assertParity(Format.MSPDI, true, Attribute.PROGRESS);
	}

	@Test
	void mspdiReloadAssignmentsMatchesCreatedAfterTheSameEdits() throws Exception {
		assertParity(Format.MSPDI, true, Attribute.ASSIGNMENTS);
	}

	@Test
	void mspdiReloadConstraintMatchesCreatedAfterTheSameEdits() throws Exception {
		assertParity(Format.MSPDI, true, Attribute.CONSTRAINT);
	}

	@ParameterizedTest
	@EnumSource(Format.class)
	void loadedManualSummaryKeepsManualDatesButRollsUpChildProgress(Format format) throws Exception {
		Project created = opened.open(buildProject());
		find(created, "Summary").setManuallyScheduled(true);
		Project loaded = opened.open(reload(created, format));
		NormalTask summary = find(loaded, "Summary");
		assertTrue(summary.isManuallyScheduled(), "fixture must round-trip as a manual summary");
		long start = summary.getStart();
		long end = summary.getEnd();

		enterHalfCompleteOnChild(loaded);
		loaded.recalculate();

		assertEquals(0.2D, summary.getPercentComplete(), 1.0e-9);
		assertEquals(start, summary.getStart(), "child progress must not replace the manual start");
		assertEquals(end, summary.getEnd(), "child progress must not replace the manual finish");
	}

	@ParameterizedTest
	@EnumSource(Format.class)
	void loadedInactiveSummaryRetainsItsFrozenImportedProgress(Format format) throws Exception {
		Project created = opened.open(buildProject());
		NormalTask original = find(created, "Summary");
		original.setInactiveTask(true);
		original.setImportedPercentComplete(0.65D);
		Project loaded = opened.open(reload(created, format));
		NormalTask summary = find(loaded, "Summary");
		assertTrue(summary.isInactiveTask(), "fixture must round-trip as inactive");

		enterHalfCompleteOnChild(loaded);
		loaded.recalculate();

		assertEquals(0.5D, find(loaded, "Child 1").getPercentComplete(), 1.0e-9);
		assertEquals(0.65D, summary.getPercentComplete(), 1.0e-9,
			"inactive summaries must keep imported progress, not roll up a local edit");
	}

	@Test
	void mpoSaveLogsTheEditedChildButNotItsDerivedSummaryProgress() throws Exception {
		Project created = opened.open(buildProject());
		Project loaded = opened.open(reloadThroughMpo(created));

		enterHalfCompleteOnChild(loaded);
		loaded.recalculate();

		NormalTask child = find(loaded, "Child 1");
		NormalTask summary = find(loaded, "Summary");
		assertEquals(0.2D, summary.getPercentComplete(), 1.0e-9);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(loaded, out));
		List<OperationLog.Operation> operations = mpoOperations(out.toByteArray());
		assertTrue(operations.stream().anyMatch(operation -> updatesProgress(operation, child)
			&& Double.valueOf(0.5D).equals(operation.payload().get("percentComplete"))),
			"the child edit is still a replayable operation");
		assertFalse(operations.stream().anyMatch(operation -> updatesProgress(operation, summary)),
			"replaying a synthetic parent progress edit could mutate its other children");
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void collaborationRefreshDoesNotTouchTheLockedSiblingOfAProgressEdit(
		boolean updateSummaryNote, @TempDir Path folder) throws Exception {
		Project created = opened.open(buildProject());
		Project local = opened.open(reloadThroughMpo(created));
		Project remote = opened.open(reloadThroughMpo(created));
		NormalTask remoteSummary = find(remote, "Summary");
		NormalTask changedChild = find(remote, "Child 1");
		ProjectMergeService merge = new ProjectMergeService();
		var baseline = merge.captureTaskStates(List.of(remoteSummary, changedChild));

		enterHalfCompleteOnChild(remote);
		if (updateSummaryNote)
			remoteSummary.setNotes("A remote note on the summary");
		remote.recalculate();
		Path incoming = folder.resolve("remote.mpo");
		try (var out = Files.newOutputStream(incoming)) {
			assertTrue(new MpoFileImporter().saveProject(remote, out));
		}

		opened.open(local);
		NormalTask lockedChild = find(local, "Child 2");
		FieldContext sheet = new FieldContext();
		sheet.setTaskSheetUpdate(true);
		setText(lockedChild, "Field.percentComplete", "50", sheet);
		local.recalculate();
		List<Long> lockedDates = List.of(lockedChild.getStart(), lockedChild.getEnd(),
			lockedChild.getActualStart(), lockedChild.getStop());
		double lockedPercent = lockedChild.getPercentComplete();

		var result = merge.applyExternalTaskUpdates(local, incoming.toString(), Set.of(lockedChild.getUniqueId()));
		assertFalse(result.hasLoadFailure());
		assertEquals(0.5D, find(local, "Child 1").getPercentComplete(), 1.0e-9,
			"a real child edit must still apply");
		assertEquals(lockedPercent, lockedChild.getPercentComplete(), 1.0e-9,
			"derived summary progress must not be written through to a locked child");
		assertEquals(lockedDates, List.of(lockedChild.getStart(), lockedChild.getEnd(),
			lockedChild.getActualStart(), lockedChild.getStop()), "locked sibling dates must stay unchanged");
		assertEquals(0.5D, find(local, "Summary").getPercentComplete(), 1.0e-9,
			"the summary rolls up the independent local and incoming child progress");
		if (updateSummaryNote)
			assertEquals("A remote note on the summary", find(local, "Summary").getNotes(),
				"a legitimate summary update must not be dropped");

		var conflicts = merge.findTaskConflicts(incoming.toString(), baseline);
		assertFalse(conflicts.hasLoadFailure());
		assertEquals(updateSummaryNote
				? Set.of(changedChild.getUniqueId(), remoteSummary.getUniqueId()) : Set.of(changedChild.getUniqueId()),
			conflicts.getChangedTaskIds(), "a derived rollup alone must not look like a conflicting summary edit");
	}

	private static List<OperationLog.Operation> mpoOperations(byte[] archive) throws Exception {
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
			for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
				if (MpoFileImporter.OPERATIONS_ENTRY.equals(entry.getName()))
					return new OperationLog().readJsonl(zip.readAllBytes()).operations();
			}
		}
		throw new AssertionError("MPO archive has no operation log");
	}

	private static boolean updatesProgress(OperationLog.Operation operation, Task task) {
		return "task.update".equals(operation.kind()) && operation.payload().containsKey("percentComplete")
			&& operation.payload().get("legacyUniqueId") instanceof Number id
			&& id.longValue() == task.getUniqueId();
	}

	private static void enterHalfCompleteOnChild(Project project) throws Exception {
		FieldContext sheet = new FieldContext();
		sheet.setTaskSheetUpdate(true);
		setText(find(project, "Child 1"), "Field.percentComplete", "50", sheet);
	}

	private static Project reload(Project project, Format format) throws Exception {
		return format == Format.MPO ? reloadThroughMpo(project) : reloadThroughMspdi(project);
	}

	private enum Format {
		MPO, MSPDI
	}

	/** The per-task state that must be equal; each group is its own test so one difference disables only its own case. */
	private enum Attribute {
		/** Start, finish and duration. */
		DATES,
		WORK,
		/** Remaining duration and percent complete. */
		PROGRESS,
		/** Start and finish of each assignment. */
		ASSIGNMENTS,
		CONSTRAINT
	}

	/** Builds the project, reloads it through {@code format}, optionally applies the edits to both and compares. */
	private void assertParity(Format format, boolean edit, Attribute attribute) throws Exception {
		Project created = opened.open(buildProject());
		Project loaded = opened.open(reload(created, format));
		ProjectInvariants.assertConsistent(loaded);
		if (edit) {
			for (Project project : List.of(created, loaded)) {
				opened.open(project);
				applyEdits(project);
				project.recalculate();
				ProjectInvariants.assertConsistent(project);
			}
		}
		if (edit && attribute == Attribute.PROGRESS) {
			NormalTask summary = find(created, "Summary");
			assertEquals(0.2D, summary.getPercentComplete(), 1.0e-9,
				"half of a two-day child contributes one completed day out of five");
			assertEquals(115_200_000L, Duration.millis(summary.getRemainingDuration()),
				"four work days remain in the summary");
		}
		compare(format + (edit ? " after edits" : " after load") + " " + attribute,
			snapshot(created, attribute), snapshot(loaded, attribute));
	}

	private Project buildProject() throws Exception {
		return buildProject(MONDAY);
	}

	private Project buildProject(long projectStart) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("parity", undo), undo);
		project.initialize(false, false);
		opened.open(project);
		project.setStart(projectStart);
		project.setStartConstraint(projectStart);
		long day = CalendarOption.getInstance().getMillisPerDay();
		long hour = day / 8L;

		NormalTask unassignedA = task(project, null, "Unassigned A", 3L * day);
		NormalTask unassignedB = task(project, null, "Unassigned B", 2L * day);

		NormalTask assigned = task(project, null, "Assigned", 4L * day);
		Resource worker = project.getResourcePool().newResourceInstance();
		worker.setName("Worker");
		Assignment assignment = AssignmentService.getInstance().newAssignment(assigned, worker, 1D, 0L, project);
		assignment.setWork(4L * day, null);

		NormalTask delayed = task(project, null, "Delayed", 2L * day);
		Assignment delayedAssignment = AssignmentService.getInstance().newAssignment(delayed, worker, 1D, 0L, project);
		delayedAssignment.setWork(2L * day, null);
		delayedAssignment.setDelay(Duration.millis(4L * hour));

		NormalTask split = task(project, null, "Split", 5L * day);
		split.restoreTaskSplitIntervals(project, List.of(new TaskSplitInterval(day, 2L * day)));

		Node summaryNode = project.createLocalTaskNode(null);
		((NormalTask) summaryNode.getImpl()).setName("Summary");
		task(project, summaryNode, "Child 1", 2L * day);
		task(project, summaryNode, "Child 2", 3L * day);

		NormalTask milestone = task(project, null, "Milestone", 0L);

		DependencyService.getInstance().newDependency(unassignedA, assigned, DependencyType.FS, 0L, project);
		DependencyService.getInstance().newDependency(assigned, milestone, DependencyType.FS, 0L, project);
		assertEquals("Unassigned B", unassignedB.getName());
		project.recalculate();
		return project;
	}

	private static NormalTask task(Project project, Node parentNode, String name, long duration) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(parentNode).getImpl();
		task.setName(name);
		task.setDuration(duration);
		return task;
	}

	private static Project reloadThroughMpo(Project project) throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		org.junit.jupiter.api.Assertions.assertTrue(new MpoFileImporter().saveProject(project, out));
		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		return reader.loadProject(new ByteArrayInputStream(out.toByteArray()));
	}

	private static Project reloadThroughMspdi(Project project) throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		new MSPDISerializer().saveProjectOrThrow(project, out);
		return new MspImporter().importProject(new ByteArrayInputStream(out.toByteArray()), "xml",
			(progress, label) -> { });
	}

	/** The same edits a user makes in the task sheet and on the Gantt chart, by task name. */
	private static void applyEdits(Project project) throws Exception {
		long day = CalendarOption.getInstance().getMillisPerDay();
		FieldContext sheet = new FieldContext();
		sheet.setTaskSheetUpdate(true);

		setDate(find(project, "Unassigned A"), "Field.start", MONDAY + 7L * 24L * 3_600_000L, sheet);
		setDate(find(project, "Unassigned B"), "Field.finish", MONDAY + 11L * 24L * 3_600_000L + 9L * 3_600_000L, sheet);
		setText(find(project, "Assigned"), "Field.duration", "6", sheet);
		setText(find(project, "Delayed"), "Field.remainingDuration", "1", sheet);
		setText(find(project, "Child 1"), "Field.percentComplete", "50", sheet);
		setDate(find(project, "Child 2"), "Field.actualStart", MONDAY + 3_600_000L * 24L * 2L, sheet);
		DependencyService.getInstance().newDependency(find(project, "Unassigned B"), find(project, "Split"),
			DependencyType.FS, 0L, project);
		project.recalculate();

		NormalTask moved = find(project, "Split");
		ScheduleInterval bar = firstInterval(moved);
		ScheduleService.getInstance().setInterval(project, moved, bar.getStart() + day, bar.getEnd() + day, bar, null,
			IntervalDragRequest.move(IntervalIdentity.of(0, intervalCount(moved))));
		NormalTask dragged = find(project, "Unassigned B");
		ScheduleInterval draggedBar = firstInterval(dragged);
		ScheduleService.getInstance().setInterval(project, dragged, draggedBar.getStart(), draggedBar.getEnd() + day,
			draggedBar, null, IntervalDragRequest.resize(IntervalDragRequest.Operation.RESIZE_END,
				IntervalIdentity.of(0, intervalCount(dragged))));
	}

	private static void setText(Task task, String fieldId, String text, FieldContext context)
			throws Exception {
		Field field = Configuration.getFieldFromId(fieldId);
		field.setText(task, text, context);
	}

	private static void setDate(Task task, String fieldId, long millis, FieldContext context)
			throws Exception {
		Field field = Configuration.getFieldFromId(fieldId);
		field.setText(task, field.getFormat(task).format(new Date(millis)), context);
	}

	private static NormalTask find(Project project, String name) {
		for (Iterator<?> it = project.getTaskOutlineIterator(); it.hasNext();) {
			Task task = (Task) it.next();
			if (name.equals(task.getName())) return (NormalTask) task;
		}
		throw new AssertionError("No task named " + name);
	}

	private static List<ScheduleInterval> intervals(NormalTask task) {
		List<ScheduleInterval> result = new ArrayList<>();
		task.consumeIntervals(result::add);
		return result;
	}

	private static ScheduleInterval firstInterval(NormalTask task) {
		return intervals(task).get(0);
	}

	private static int intervalCount(NormalTask task) {
		return intervals(task).size();
	}

	private static void compare(String stage, Map<String, String> expected, Map<String, String> actual) {
		List<org.junit.jupiter.api.function.Executable> checks = new ArrayList<>();
		checks.add(() -> assertEquals(expected.keySet(), actual.keySet(), stage + ": task names"));
		for (Map.Entry<String, String> entry : expected.entrySet()) {
			checks.add(() -> assertEquals(entry.getValue(), actual.get(entry.getKey()),
				stage + ": loaded differs from created for task '" + entry.getKey() + "'"));
		}
		assertAll(checks);
	}

	private static Map<String, String> snapshot(Project project, Attribute attribute) {
		Map<String, String> result = new LinkedHashMap<>();
		for (Iterator<?> it = project.getTaskOutlineIterator(); it.hasNext();) {
			NormalTask task = (NormalTask) it.next();
			result.put(task.getName(), switch (attribute) {
				case DATES -> "start=" + task.getStart() + " end=" + task.getEnd()
					+ " duration=" + Duration.millis(task.getDuration());
				case WORK -> "work=" + task.getWork(null);
				case PROGRESS -> "remaining=" + Duration.millis(task.getRemainingDuration())
					+ " percent=" + task.getPercentComplete();
				case ASSIGNMENTS -> assignmentSpans(task);
				case CONSTRAINT -> "constraint=" + task.getConstraintType() + "@" + task.getConstraintDate();
			});
		}
		return result;
	}

	/** A summary's own default assignment is an artifact of how it was created, so only leaves are compared. */
	private static String assignmentSpans(NormalTask task) {
		if (task.isWbsParent()) return "summary";
		StringBuilder spans = new StringBuilder("assignments=[");
		for (Object association : task.getAssignments()) {
			if (association instanceof Assignment assignment) {
				spans.append(assignment.getStart()).append('-').append(assignment.getFinish()).append(' ');
			}
		}
		return spans.toString().trim() + "]";
	}
}

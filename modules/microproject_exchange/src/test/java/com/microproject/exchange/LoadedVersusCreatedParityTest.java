/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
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
	@Disabled("#2155")
	void mpoReloadWorkMatchesCreatedAfterLoad() throws Exception {
		assertParity(Format.MPO, false, Attribute.WORK);
	}

	@Test
	void mpoReloadProgressMatchesCreatedAfterLoad() throws Exception {
		assertParity(Format.MPO, false, Attribute.PROGRESS);
	}

	@Test
	@Disabled("#2155")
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
	@Disabled("#2155, #2156")
	void mpoReloadWorkMatchesCreatedAfterTheSameEdits() throws Exception {
		assertParity(Format.MPO, true, Attribute.WORK);
	}

	@Test
	@Disabled("#2157")
	void mpoReloadProgressMatchesCreatedAfterTheSameEdits() throws Exception {
		assertParity(Format.MPO, true, Attribute.PROGRESS);
	}

	@Test
	@Disabled("#2155")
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
	@Disabled("#2155, #2158")
	void mspdiReloadWorkMatchesCreatedAfterLoad() throws Exception {
		assertParity(Format.MSPDI, false, Attribute.WORK);
	}

	@Test
	void mspdiReloadProgressMatchesCreatedAfterLoad() throws Exception {
		assertParity(Format.MSPDI, false, Attribute.PROGRESS);
	}

	@Test
	@Disabled("#2155")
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
	@Disabled("#2155, #2158")
	void mspdiReloadWorkMatchesCreatedAfterTheSameEdits() throws Exception {
		assertParity(Format.MSPDI, true, Attribute.WORK);
	}

	@Test
	@Disabled("#2157")
	void mspdiReloadProgressMatchesCreatedAfterTheSameEdits() throws Exception {
		assertParity(Format.MSPDI, true, Attribute.PROGRESS);
	}

	@Test
	@Disabled("#2155")
	void mspdiReloadAssignmentsMatchesCreatedAfterTheSameEdits() throws Exception {
		assertParity(Format.MSPDI, true, Attribute.ASSIGNMENTS);
	}

	@Test
	void mspdiReloadConstraintMatchesCreatedAfterTheSameEdits() throws Exception {
		assertParity(Format.MSPDI, true, Attribute.CONSTRAINT);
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
		Project loaded = opened.open(format == Format.MPO ? reloadThroughMpo(created) : reloadThroughMspdi(created));
		ProjectInvariants.assertConsistent(loaded);
		if (edit) {
			for (Project project : List.of(created, loaded)) {
				opened.open(project);
				applyEdits(project);
				project.recalculate();
				ProjectInvariants.assertConsistent(project);
			}
		}
		compare(format + (edit ? " after edits" : " after load") + " " + attribute,
			snapshot(created, attribute), snapshot(loaded, attribute));
	}

	private Project buildProject() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("parity", undo), undo);
		project.initialize(false, false);
		opened.open(project);
		project.setStart(MONDAY);
		project.setStartConstraint(MONDAY);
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

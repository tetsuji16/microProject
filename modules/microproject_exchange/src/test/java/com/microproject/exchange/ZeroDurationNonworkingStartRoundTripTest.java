/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.model.task.TaskSnapshot;
import com.microproject.node.Node;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/**
 * #4270: a plan with a task without duration that starts outside working hours can be opened after saving, also
 * when an earlier version saved it with a finish before the start. The 7th of June 2030 is a Friday.
 */
class ZeroDurationNonworkingStartRoundTripTest {
	private static final String FRIDAY = "2030-06-07T17:30:00Z", SUNDAY = "2030-06-02T18:00:00Z";
	private static final String BEFORE_FRIDAY = "2030-06-07T17:00:00Z";
	private static final Integer BASELINE = Integer.valueOf(Snapshottable.BASELINE);

	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@TempDir Path directory;

	@ParameterizedTest
	@CsvSource({ FRIDAY + ", false", FRIDAY + ", true", SUNDAY + ", false", SUNDAY + ", true" })
	void everyKindOfTaskWithoutDurationOpensAsSaved(String start, boolean baseline) throws Exception {
		Project project = project(start);
		Node phase = project.createLocalTaskNode(null);
		((NormalTask) phase.getImpl()).setName("Phase");
		gate(project, phase, "In phase");
		NormalTask plain = gate(project, null, "Plain");
		for (ResourceType.Kind kind : new ResourceType.Kind[] { ResourceType.Kind.WORK, ResourceType.Kind.MATERIAL, ResourceType.Kind.COST }) {
			ResourceImpl resource = project.getResourcePool().newResourceInstance();
			resource.setName(kind.name());
			resource.setResourceTypeKind(kind);
			AssignmentService.getInstance().newAssignment(gate(project, null, kind.name()), resource, 1D, 0L, this);
		}
		project.recalculate();
		DependencyService.getInstance().newDependency(plain, gate(project, null, "Next"), DependencyType.FS, 0L, this);
		project.recalculate();
		if (baseline)
			for (Task task : project.getTaskList()) task.saveCurrentToSnapshot(BASELINE);
		for (int pass = 0; pass < 2; pass++) {
			assertGates(project, 7, start, baseline);
			project = open(save(project));
			assertFalse(project.isDirty());
			assertGates(project, 7, start, baseline);
			project.recalculate();
		}
	}

	/** The fixture holds dates that an earlier version wrote; its README section says how. */
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void aFileOfAnEarlierVersionWithTheFinishBeforeTheStartOpens(boolean withTaskSchedules) throws Exception {
		Path file = fixture();
		String content = new String(MpoArchives.entries(file).get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8);
		assertTrue(content.contains("<Start>2030-06-07T17:30:00</Start><Finish>2030-06-07T17:00:00</Finish><Duration>PT0H0M0S</Duration>"));
		if (!withTaskSchedules) {
			Path older = directory.resolve("older.mpo");
			MpoArchives.rewrite(file, older, MpoFileImporter.TASK_SCHEDULES_ENTRY, null);
			file = older;
		}
		Project project = open(Files.readAllBytes(file));
		for (int pass = 0; pass < 2; pass++) {
			assertFalse(project.isDirty());
			assertOldPlan(project);
			project.recalculate();
			assertOldPlan(project);
			project = open(save(project));
		}
		// The same content exported as Project XML.
		assertOldPlan(opened.open(new MspImporter().importProject(
			new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)), "xml", (progress, label) -> { })));
	}

	@Test
	void aTaskWithDurationMustStillFinishAfterItsStart() throws Exception {
		Project project = project("2030-06-03T08:00:00Z");
		NormalTask work = (NormalTask) project.createLocalTaskNode(null).getImpl();
		project.recalculate();
		long finish = work.getEnd();
		Path broken = withEntry(save(project), MpoFileImporter.TASK_SCHEDULES_ENTRY, "\"finish\":" + finish,
			"\"finish\":" + (work.getStart() - 1000L));
		var refused = assertThrows(IOException.class, () -> open(Files.readAllBytes(broken)));
		assertEquals("Invalid mpo task schedule boundaries", refused.getMessage());
	}

	/** The dates of a predecessor in another document are kept in the file of the successor. */
	@Test
	void datesOfAnExternalTaskWithoutDurationOpen() throws Exception {
		Project other = project(FRIDAY), project = project(FRIDAY);
		other.setUniqueId(321);
		project.setUniqueId(888);
		other.setMaster(true);
		project.setMaster(true);
		NormalTask gate = gate(other, null, "Gate");
		other.recalculate();
		gate.setUniqueId(917);
		gate.setProjectId(321);
		gate.setId(87);
		gate.setExternalProjectFile("C:/missing/peer.mpo");
		NormalTask work = (NormalTask) project.createLocalTaskNode(null).getImpl();
		work.setName("Work");
		project.recalculate();
		DependencyService.getInstance().newDependency(gate, work, DependencyType.FS, 0L, this);
		project.recalculate();
		byte[] saved = save(project);
		String date = "\"finish\":" + millis(FRIDAY);
		assertExternal(open(saved));
		assertExternal(open(Files.readAllBytes(withEntry(saved, MpoExternalPredecessors.DATES_ENTRY, date,
			"\"finish\":" + millis(BEFORE_FRIDAY)))));
		// Working time between the two dates is damage and not the earlier calculation.
		Path damaged = withEntry(saved, MpoExternalPredecessors.DATES_ENTRY, date, "\"finish\":" + millis("2030-06-07T16:00:00Z"));
		assertThrows(IOException.class, () -> open(Files.readAllBytes(damaged)));
	}

	private static void assertExternal(Project project) {
		NormalTask external = (NormalTask) project.getTaskList().stream().filter(Task::isExternal).findFirst().orElseThrow();
		for (int pass = 0; pass < 2; pass++) {
			assertSpan(FRIDAY, FRIDAY, external);
			assertSpan("2030-06-10T08:00:00Z", "2030-06-10T17:00:00Z", named(project, "Work"));
			project.recalculate();
		}
	}

	private static void assertOldPlan(Project project) {
		for (String name : new String[] { "Phase", "Gate in phase", "Gate with baseline", "Assigned gate" })
			assertSpan(FRIDAY, FRIDAY, named(project, name));
		assertSpan("2030-06-10T08:00:00Z", "2030-06-10T17:00:00Z", named(project, "Work"));
		assertEquals(8 * 3_600_000L, named(project, "Work").getDurationMillis());
		assertBaseline(FRIDAY, named(project, "Gate with baseline"));
	}

	private static void assertGates(Project project, int count, String date, boolean baseline) {
		assertEquals(count, project.getTaskList().size());
		for (Task task : project.getTaskList()) {
			assertSpan(date, date, (NormalTask) task);
			if (!task.isWbsParent())
				for (Object value : ((NormalTask) task).getAssignments()) {
					Assignment assignment = (Assignment) value;
					assertEquals(Instant.parse(date), Instant.ofEpochMilli(assignment.getStart()), task.getName());
					assertEquals(Instant.parse(date), Instant.ofEpochMilli(assignment.getEnd()), task.getName());
				}
			if (baseline) assertBaseline(date, (NormalTask) task);
		}
	}

	private static void assertBaseline(String date, NormalTask task) {
		var schedule = ((TaskSnapshot) task.getSnapshot(BASELINE)).getCurrentSchedule();
		assertEquals(Instant.parse(date), Instant.ofEpochMilli(schedule.getStart()), task.getName());
		assertEquals(Instant.parse(date), Instant.ofEpochMilli(schedule.getFinish()), task.getName());
	}

	private static void assertSpan(String start, String finish, NormalTask task) {
		assertEquals(Instant.parse(start), Instant.ofEpochMilli(task.getStart()), task.getName());
		assertEquals(Instant.parse(finish), Instant.ofEpochMilli(task.getEnd()), task.getName());
	}

	private static NormalTask named(Project project, String name) {
		return (NormalTask) project.getTaskList().stream().filter(task -> name.equals(task.getName())).findFirst().orElseThrow();
	}

	private static NormalTask gate(Project project, Node parent, String name) {
		NormalTask gate = (NormalTask) project.createLocalTaskNode(parent).getImpl();
		gate.setName(name);
		gate.setDuration(0L);
		return gate;
	}

	private Project project(String start) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("zero duration", undo), undo);
		project.initialize(false, false);
		opened.open(project);
		project.setStart(millis(start));
		project.setStartConstraint(millis(start));
		return project;
	}

	private static long millis(String date) {
		return Instant.parse(date).toEpochMilli();
	}

	private static byte[] save(Project project) throws Exception {
		var saved = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, saved));
		return saved.toByteArray();
	}

	private Project open(byte[] file) throws Exception {
		return opened.open(new MpoFileImporter().loadProject(new ByteArrayInputStream(file)));
	}

	private Path withEntry(byte[] file, String entry, String text, String replacement) throws Exception {
		Path source = Files.write(Files.createTempFile(directory, "saved", ".mpo"), file);
		String json = new String(MpoArchives.entries(source).get(entry), StandardCharsets.UTF_8);
		assertTrue(json.contains(text), json);
		Path target = Files.createTempFile(directory, "changed", ".mpo");
		MpoArchives.rewrite(source, target, entry, json.replace(text, replacement).getBytes(StandardCharsets.UTF_8));
		return target;
	}

	private static Path fixture() {
		Path fixture = Path.of("modules", "microproject_exchange", "testdata", "mpo", "zero-duration-previous-writer.mpo");
		return Files.isRegularFile(fixture) ? fixture : Path.of("testdata", "mpo", "zero-duration-previous-writer.mpo");
	}
}

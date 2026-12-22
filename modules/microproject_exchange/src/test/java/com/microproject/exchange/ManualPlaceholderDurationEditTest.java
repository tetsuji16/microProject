/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.Configuration;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.node.model.NodeModel;

/** Duration edits of a manual task whose only assignment is the zero-work placeholder. */
class ManualPlaceholderDurationEditTest {
	private static final long HOUR = 3_600_000L;
	private static final Path SOURCE = Path.of("testdata/mpxj/project2019/task-links-project2019-mpp14.mpp");

	@ParameterizedTest
	@CsvSource({"3d, 24", "4h, 4", "1d, 8"})
	void durationEditKeepsThePlaceholderOnTheTaskWindow(String input, long hours) throws Exception {
		Project project = load();
		NormalTask task = task(project);
		long start = task.getStart();
		assertPlaceholderWindow(task, 8L * HOUR);

		edit(project, task, "Field.duration", input);

		assertEquals(start, task.getStart());
		assertPlaceholderWindow(task, hours * HOUR);
		assertEquals(task.getEffectiveWorkCalendar().add(start, hours * HOUR, true), task.getEnd());
	}

	@Test
	void shorteningAfterLengtheningKeepsTheWindow() throws Exception {
		Project project = load();
		NormalTask task = task(project);
		edit(project, task, "Field.duration", "3d");
		long longFinish = task.getEnd();

		edit(project, task, "Field.duration", "2h");

		assertTrue(task.getEnd() < longFinish);
		assertPlaceholderWindow(task, 2L * HOUR);
	}

	@Test
	void returningFromZeroDurationRestoresTheWindow() throws Exception {
		Project project = load();
		NormalTask task = task(project);
		edit(project, task, "Field.duration", "0d");
		assertEquals(0L, task.getDurationMillis());

		edit(project, task, "Field.duration", "3d");

		assertPlaceholderWindow(task, 24L * HOUR);
	}

	@Test
	void undoRedoThenWorkEditSurviveNativeReload(@TempDir Path temp) throws Exception {
		Project project = load();
		NormalTask task = task(project);
		long start = task.getStart();
		long originalFinish = task.getEnd();

		edit(project, task, "Field.duration", "3d");
		long newFinish = task.getEnd();
		assertTrue(newFinish > originalFinish);
		project.getUndoController().undo();
		assertEquals(start, task.getStart());
		assertEquals(originalFinish, task.getEnd());
		assertPlaceholderWindow(task, 8L * HOUR);
		project.getUndoController().redo();
		assertEquals(newFinish, task.getEnd());
		assertPlaceholderWindow(task, 24L * HOUR);

		long work = 65L * 60_000L;
		edit(project, task, "Field.work", "65m");
		assertWorkWindow(task, start, newFinish, work);

		Path nativeFile = temp.resolve("manual-duration.mpo");
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(nativeFile.toString());
		writer.exportFile();
		var reader = new MpoFileImporter();
		reader.setFileName(nativeFile.toString());
		reader.setProjectFactory(ProjectFactory.getInstance());
		try (var stream = Files.newInputStream(nativeFile)) {
			NormalTask reopened = task(reader.loadProject(stream));
			assertTrue(reopened.isManuallyScheduled());
			assertWorkWindow(reopened, start, newFinish, work);
		}
	}

	@Test
	void unworkedDurationSurvivesNativeReload() throws Exception {
		Project project = load();
		NormalTask task = task(project);
		edit(project, task, "Field.duration", "3d");
		long start = task.getStart();
		long finish = task.getEnd();

		var snapshot = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, snapshot));
		NormalTask reopened = task(new MpoFileImporter()
				.loadProject(new ByteArrayInputStream(snapshot.toByteArray())));

		assertEquals(start, reopened.getStart());
		assertEquals(finish, reopened.getEnd());
		assertPlaceholderWindow(reopened, 24L * HOUR);
	}

	@Test
	void automaticTaskKeepsTheExistingAssignmentRule() throws Exception {
		Project project = load();
		NormalTask task = task(project);
		task.setManuallyScheduled(false);
		project.recalculate();

		edit(project, task, "Field.duration", "3d");

		assertEquals(24L * HOUR, task.getDurationMillis());
		assertEquals(0L, ((Assignment) task.getAssignments().getFirst()).getDurationMillis());
	}

	@Test
	void progressedTaskKeepsTheExistingAssignmentRule() throws Exception {
		Project project = load();
		NormalTask task = task(project);
		task.setPercentComplete(0.5D);
		project.recalculate();

		edit(project, task, "Field.duration", "3d");

		assertEquals(24L * HOUR, task.getDurationMillis());
		assertEquals(4L * HOUR, ((Assignment) task.getAssignments().getFirst()).getDurationMillis());
	}

	@Test
	void realAssignmentStillDerivesWorkFromDuration() throws Exception {
		Project project = load();
		NormalTask task = task(project);
		var resource = project.getResourcePool().newResourceInstance();
		resource.setName("Worker");
		AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, project);
		assertTrue(task.hasRealAssignments());

		edit(project, task, "Field.duration", "3d");

		var assignment = (Assignment) task.getAssignments().getFirst();
		assertFalse(assignment.isDefault());
		assertEquals(24L * HOUR, assignment.getDurationMillis());
		assertEquals(24L * HOUR, task.getWork(null));
	}

	private static Project load() throws Exception {
		Project project = new MspImporter().importProject(SOURCE.toAbsolutePath().toString(), (v, label) -> {});
		NormalTask task = task(project);
		assertTrue(task.isManuallyScheduled());
		assertEquals(0L, task.getWork(null));
		return project;
	}

	private static NormalTask task(Project project) {
		return (NormalTask) project.findByUniqueId(1);
	}

	private void edit(Project project, NormalTask task, String fieldId, String value) throws Exception {
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);
		var model = project.getTaskModel();
		model.setFieldValue(Configuration.getFieldFromId(fieldId), model.search(task), this, value, context,
				NodeModel.NORMAL);
	}

	private static void assertPlaceholderWindow(NormalTask task, long duration) {
		assertEquals(duration, task.getDurationMillis());
		assertEquals(0L, task.getWork(null));
		assertFalse(task.hasRealAssignments());
		assertEquals(1, task.getAssignments().size());
		var assignment = (Assignment) task.getAssignments().getFirst();
		assertTrue(assignment.isDefault());
		assertEquals(task.getStart(), assignment.getStart());
		assertEquals(task.getEnd(), assignment.getEnd());
		assertEquals(duration, assignment.getDurationMillis());
		assertEquals(0L, assignment.getWork(null));
	}

	private static void assertWorkWindow(NormalTask task, long start, long finish, long work) {
		assertEquals(start, task.getStart());
		assertEquals(finish, task.getEnd());
		assertEquals(24L * HOUR, task.getDurationMillis());
		assertEquals(work, task.getWork(null));
		assertEquals(work, task.getRemainingWork());
		assertEquals(0L, task.getActualWork(null));
		assertFalse(task.hasRealAssignments());
		var assignment = (Assignment) task.getAssignments().getFirst();
		assertEquals(start, assignment.getStart());
		assertEquals(finish, assignment.getEnd());
		assertEquals(work, assignment.getWork(null));
		assertEquals(work, assignment.getRemainingWork(null));
	}
}

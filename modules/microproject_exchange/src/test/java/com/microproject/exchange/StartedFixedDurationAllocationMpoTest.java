/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.node.model.NodeModel;
import com.microproject.schedule.SchedulingType;
import com.microproject.undo.DataFactoryUndoController;

/** Issue #2403: a started fixed-duration task keeps its recorded work and explicit rate through MPO reloads. */
class StartedFixedDurationAllocationMpoTest {
	private static final long HOUR = 3_600_000L;
	private static final Pattern UNITS = Pattern.compile("<Assignment>.*?<Units>([^<]*)</Units>", Pattern.DOTALL);

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void halfRateSurvivesSaveAsAndSamePathReloads(boolean direct, @TempDir Path folder) throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Fixed duration", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		long monday = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		project.setStart(monday);
		project.setStartConstraint(monday);
		pool.createScriptedResource().setName("Alpha");
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Started");
		task.getCurrentSchedule().setStart(monday);
		task.setSchedulingType(SchedulingType.Kind.FIXED_DURATION);
		task.setEffortDriven(false);
		task.setDuration(Duration.setAsDays(80L * HOUR));
		project.recalculate();
		edit(project, task, "Field.actualWork", new Duration(8L * HOUR));
		long finish = task.getEnd();
		if (!direct) edit(project, task, "Field.resourceNames", "Alpha");
		edit(project, task, "Field.resourceNames", "Alpha[50%]");
		assertHalf(task, finish);

		Path file = folder.resolve("started.mpo");
		save(project, file);
		assertEquals("0.5", xmlUnits(file));
		for (int reload = 0; reload < 2; reload++) {
			var reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			reader.setFileName(file.toString());
			reader.importFile();
			byte[] opened = Files.readAllBytes(file);
			Project reopened = reader.getProject();
			var same = reopened.getTaskList().stream().filter(t -> "Started".equals(t.getName()))
				.map(NormalTask.class::cast).findFirst().orElseThrow();
			assertHalf(same, finish);
			assertEquals("Alpha[50%]", same.getResourceNames());
			assertArrayEquals(opened, Files.readAllBytes(file), "opening must not rewrite the file");
			save(reopened, file);
			assertEquals("0.5", xmlUnits(file), "reload " + reload);
			project.dispose();
			project = reopened;
		}
		project.dispose();
	}

	private static void assertHalf(NormalTask task, long finish) {
		var assignment = (Assignment) task.getAssignments().getFirst();
		assertEquals(0.5D, assignment.getUnits());
		assertEquals(44L * HOUR, task.getWork(null));
		assertEquals(8L * HOUR, task.getActualWork(null));
		assertEquals(36L * HOUR, task.getRemainingWork(null));
		assertEquals(80L * HOUR, Duration.millis(task.getDuration()));
		assertEquals(finish, task.getEnd());
	}

	private static String xmlUnits(Path file) throws Exception {
		try (var zip = new ZipFile(file.toFile())) {
			String xml = new String(zip.getInputStream(zip.getEntry("content.xml")).readAllBytes(), StandardCharsets.UTF_8);
			var matcher = UNITS.matcher(xml);
			return matcher.find() ? matcher.group(1) : null;
		}
	}

	private static void save(Project project, Path file) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
	}

	private void edit(Project project, NormalTask task, String field, Object value) throws Exception {
		var model = project.getTaskModel();
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);
		project.runModelCommand(mark -> {
			mark.run();
			model.setFieldValue(Configuration.getFieldFromId(field), model.search(task), this, value, context, NodeModel.NORMAL);
			return true;
		}, Boolean.TRUE::equals, result -> true);
		project.recalculate();
	}
}

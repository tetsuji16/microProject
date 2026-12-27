/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.schedule.ConstraintType;
import com.microproject.exchange.mpx.converter.MpxDates;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** The resource links of a split assignment survive an MPO save and reopen (#3352). */
class CcpmSplitAssignmentRoundTripTest {
	private static final long HOUR = 3_600_000L;

	@TempDir Path directory;
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void reopenedSplitAssignmentKeepsItsLinks() throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("split-ccpm", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStart(wall("2030-06-03T08:00"));
		project.setStartConstraint(wall("2030-06-03T08:00"));
		ResourceImpl resource = pool.newResourceInstance();
		resource.setName("Engineer");
		NormalTask split = task(project, "A", 16L, resource);
		NormalTask inGap = task(project, "B", 8L, resource);
		NormalTask after = task(project, "C", 8L, resource);
		split.split(this, wall("2030-06-04T08:00"), wall("2030-06-05T08:00"));
		inGap.setScheduleConstraintAndUpdate(ConstraintType.Kind.SNET, wall("2030-06-04T08:00"));
		after.setScheduleConstraintAndUpdate(ConstraintType.Kind.SNET, wall("2030-06-05T08:00"));
		project.recalculate();

		var service = new CriticalChainService();
		var settings = service.settings(project);
		settings.setEnabled(true);
		settings.setLevelAssignments(false);
		var links = service.preview(project, null, settings).resourcePredecessors();
		assertEquals(List.of(split.getUniqueId()), links.get(after.getUniqueId()));
		assertEquals(null, links.get(inGap.getUniqueId()), "B works only in the gap of A");
		var before = names(project, links);

		Path file = directory.resolve("split.mpo");
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(file.toString());
		reader.importFile();
		opened.open(reader.getProject());
		var reopened = new CriticalChainService();
		var again = reopened.settings(reader.getProject());
		again.setEnabled(true);
		again.setLevelAssignments(false);

		assertEquals(before, names(reader.getProject(),
			reopened.preview(reader.getProject(), null, again).resourcePredecessors()));
	}

	/** Unique ids can be renumbered by a save, names cannot. */
	private static Map<String, List<String>> names(Project project, Map<Long, List<Long>> links) {
		return links.entrySet().stream().collect(Collectors.toMap(link -> name(project, link.getKey()),
			link -> link.getValue().stream().map(id -> name(project, id)).toList()));
	}

	private static String name(Project project, long id) {
		return ((NormalTask) project.findByUniqueId(id)).getName();
	}

	private NormalTask task(Project project, String name, long hours, ResourceImpl resource) {
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.setDuration(hours * HOUR);
		AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		project.recalculate();
		return task;
	}

	private static long wall(String date) {
		return MpxDates.toModelWallTime(LocalDateTime.parse(date));
	}
}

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
import java.time.Instant;

import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

class ImportedMilestoneAssignmentTest {
	private static final long WORK_DAY = 8L * 3_600_000L;
	private static final long START = Instant.parse("2026-06-08T08:00:00Z").toEpochMilli();
	private static final String MILESTONE = "Acceptance gate";

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	private enum Format { MPO, MSPDI }

	@ParameterizedTest
	@EnumSource(Format.class)
	void zeroDurationMilestoneHasZeroWorkAndAnInstantaneousDefaultAssignment(Format format) throws Exception {
		Project source = project(0L, false);
		NormalTask created = milestone(source);
		assertInstantaneous(created);
		Project loaded = reopen(source, format);
		NormalTask reopened = milestone(loaded);
		assertEquals(created.getStart(), reopened.getStart());
		assertInstantaneous(reopened);
		assertInstantaneous(milestone(reopen(loaded, format)));

		opened.open(source);
		created.setDuration(WORK_DAY);
		source.recalculate();
		opened.open(loaded);
		reopened.setDuration(WORK_DAY);
		loaded.recalculate();
		assertFalse(reopened.isMilestone());
		assertEquals(WORK_DAY, reopened.getWork(null));
		assertEquals(created.getWork(null), reopened.getWork(null));
		assertEquals(created.getEnd(), reopened.getEnd());
	}

	@ParameterizedTest
	@EnumSource(Format.class)
	void taskMarkedAsMilestoneWithPositiveDurationKeepsItsWork(Format format) throws Exception {
		Project source = project(WORK_DAY, true);
		NormalTask created = milestone(source);
		assertTrue(created.isMarkTaskAsMilestone());
		assertEquals(WORK_DAY, created.getWork(null));
		NormalTask loaded = milestone(reopen(source, format));
		assertTrue(loaded.isMarkTaskAsMilestone());
		assertEquals(WORK_DAY, loaded.getDurationMillis());
		assertEquals(WORK_DAY, loaded.getWork(null));
	}

	@ParameterizedTest
	@EnumSource(Format.class)
	void completedZeroDurationMilestoneKeepsProgressWithNoPhantomWork(Format format) throws Exception {
		Project source = project(0L, false);
		NormalTask created = milestone(source);
		created.setPercentComplete(1.0D);
		source.recalculate();
		assertEquals(1.0D, created.getPercentComplete());
		NormalTask loaded = milestone(reopen(source, format));
		assertInstantaneous(loaded);
		assertEquals(1.0D, loaded.getPercentComplete());
		assertEquals(0L, loaded.getActualWork(null));
		assertEquals(0L, loaded.getRemainingWork());
	}

	private static void assertInstantaneous(NormalTask task) {
		assertTrue(task.isMilestone());
		assertFalse(task.hasRealAssignments());
		assertEquals(1, task.getAssignments().size());
		Assignment implicit = (Assignment) task.getAssignments().iterator().next();
		assertTrue(implicit.isDefault());
		assertEquals(task.getStart(), task.getEnd());
		assertEquals(task.getStart(), implicit.getStart());
		assertEquals(task.getStart(), implicit.getEnd(), "milestone must not keep a one-day implicit assignment");
		assertEquals(0L, implicit.getDurationMillis());
		assertEquals(0L, implicit.getWork(null));
		assertEquals(0L, task.getWork(null));
	}

	private Project project(long duration, boolean markMilestone) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("milestone import", undo), undo);
		project.initialize(false, false);
		opened.open(project);
		project.setStart(START);
		project.setStartConstraint(START);
		NormalTask milestone = (NormalTask) project.createLocalTaskNode(null).getImpl();
		milestone.setName(MILESTONE);
		milestone.setDuration(duration);
		milestone.setMarkTaskAsMilestone(markMilestone);
		project.recalculate();
		return project;
	}

	private Project reopen(Project project, Format format) throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		if (format == Format.MPO) {
			assertTrue(new MpoFileImporter().saveProject(project, out));
			MpoFileImporter reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			return opened.open(reader.loadProject(new ByteArrayInputStream(out.toByteArray())));
		}
		new MSPDISerializer().saveProjectOrThrow(project, out);
		MicrosoftImporter reader = new MicrosoftImporter();
		reader.setFileName("milestones.xml");
		reader.setProjectFactory(ProjectFactory.getInstance());
		return opened.open(reader.loadProject(new ByteArrayInputStream(out.toByteArray())));
	}

	private static NormalTask milestone(Project project) {
		return project.getTaskList().stream().filter(task -> MILESTONE.equals(task.getName()))
			.map(NormalTask.class::cast).findFirst().orElseThrow();
	}
}

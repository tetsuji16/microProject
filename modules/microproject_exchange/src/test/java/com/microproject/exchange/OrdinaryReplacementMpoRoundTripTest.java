/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.awt.EventQueue;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.ArrayList;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.EnterpriseResource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectEvent;
import com.microproject.model.task.ProjectListener;
import com.microproject.model.task.ProjectFactory;
import com.microproject.schedule.SchedulingType;
import com.microproject.undo.DataFactoryUndoController;

class OrdinaryReplacementMpoRoundTripTest {
	@Test
	void actualMpoFilePreservesOddSecondReplacementWindowsOnBothReopens(@TempDir Path folder) throws Exception {
		long monday = Instant.parse("2026-11-23T08:00:00Z").toEpochMilli();
		long hour = WorkCalendar.MILLIS_IN_HOUR;
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Task replacement", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStart(monday);
		project.setStartConstraint(monday);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Odd-second allocation");
		task.getCurrentSchedule().setStart(monday);
		task.setDuration(8L * hour);
		task.setSchedulingType(SchedulingType.Kind.FIXED_UNITS);
		task.setEffortDriven(false);
		var original = pool.newResourceInstance();
		original.setName("Original");
		var first = pool.newResourceInstance();
		first.setName("Replacement 1");
		var second = pool.newResourceInstance();
		second.setName("Replacement 2");
		var control = pool.newResourceInstance();
		control.setName("Untouched");
		var service = AssignmentService.getInstance();
		Assignment old = service.newAssignment(task, original, 1D, 0L, this);
		Assignment peer = service.newAssignment(task, control, 1D, 0L, this);
		old.setDelay(4L * hour - 60_000L);
		old.adjustRemainingDuration(121_000L, false);
		project.recalculate();
		long plannedStart = old.getStart(), plannedFinish = old.getEnd();
		var peerBefore = values(peer);
		var replacements = service.replaceAssignment(old, List.of(first, second), this, true);
		assertEquals(60_000L, replacements.getFirst().getRemainingWork());
		assertEquals(61_000L, replacements.getLast().getRemainingWork());

		var firstExpected = values(replacements.getFirst());
		var secondExpected = values(replacements.getLast());
		assertEquals(plannedStart, replacements.getFirst().getStart());
		assertEquals(plannedFinish, replacements.getLast().getEnd());
		for (int cycle = 0; cycle < 2; cycle++) {
			Path file = folder.resolve("replacement-" + cycle + ".mpo");
			var writer = new MpoFileImporter();
			writer.setProject(project);
			writer.setFileName(file.toString());
			writer.exportFile();
			byte[] saved = Files.readAllBytes(file);
			var reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			reader.setFileName(file.toString());
			reader.importFile();
			Project reopened = reader.getProject();
			var sameTask = reopened.getTaskList().stream().filter(row -> "Odd-second allocation".equals(row.getName()))
				.map(NormalTask.class::cast).findFirst().orElseThrow();
			assertNull(find(sameTask, "Original"));
			assertEquals(firstExpected, values(find(sameTask, "Replacement 1")));
			assertEquals(secondExpected, values(find(sameTask, "Replacement 2")));
			assertEquals(peerBefore, values(find(sameTask, "Untouched")));
			assertArrayEquals(saved, Files.readAllBytes(file));
			project = reopened;
		}
	}

	@Test
	void lateRefusalFromTwoEditorsLeavesAnActuallySavedMpoCleanAndUnchanged(@TempDir Path folder) throws Exception {
		long monday = Instant.parse("2026-11-23T08:00:00Z").toEpochMilli();
		long hour = WorkCalendar.MILLIS_IN_HOUR;
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Saved task replacement", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStart(monday);
		project.setStartConstraint(monday);
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Recorded work");
		task.getCurrentSchedule().setStart(monday);
		task.setDuration(8L * hour);
		task.setSchedulingType(SchedulingType.Kind.FIXED_DURATION);
		task.setEffortDriven(false);
		var original = pool.newResourceInstance();
		original.setName("Original");
		var invalid = new ResourceImpl(new EnterpriseResource(pool)) {
			@Override public void addAssignment(Assignment assignment) {
				super.addAssignment(assignment);
				// Force a mismatch after staging, not an initial preflight refusal.
				task.setEffortDriven(true);
			}
		};
		pool.addAndInitializeId(invalid);
		invalid.setName("Late rejection");
		var service = AssignmentService.getInstance();
		var source = service.newAssignment(task, original, 1D, 0L, this);
		source.setActualWork(2L * hour, null);
		project.recalculate();
		var expected = values(source);
		Path file = folder.resolve("previously-saved.mpo");
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
		byte[] saved = Files.readAllBytes(file);
		// Acknowledge the successful disk save before testing the edit policy.
		source.setDirty(false);
		task.setDirty(false);
		project.markSaved();
		undo.clear();
		var notices = new ArrayList<Boolean>();
		project.addProjectListener(new ProjectListener() {
			@Override public void groupDirtyChanged(ProjectEvent event) { notices.add(project.isGroupDirty()); }
			@Override public void nameChanged(ProjectEvent event) { }
		});
		var editor = new CollaborationSession(project, file.toString(), "first editor");
		var verifier = new CollaborationSession(project, file.toString(), "second editor");
		project.setCollaborationSession(editor);
		try {
			EventQueue.invokeAndWait(() -> {
				assertThrows(AssignmentService.ReplacementCannotPreserveException.class,
					() -> service.replaceAssignment(source, List.of(invalid), this, true));
				assertEquals(Set.of(), editor.getLocalLocks());
				assertTrue(verifier.tryAcquireTaskLock(task));
			});
			assertSame(source, task.findAssignment(original));
			assertNull(task.findAssignment(invalid));
			assertEquals(expected, values(source));
			assertFalse(project.needsSaving());
			assertFalse(task.isDirty());
			assertFalse(source.isDirty());
			assertFalse(undo.canUndo());
			assertTrue(notices.isEmpty());
			assertArrayEquals(saved, Files.readAllBytes(file));
			var reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			reader.setFileName(file.toString());
			reader.importFile();
			var restored = reader.getProject().getTaskList().stream().filter(row -> "Recorded work".equals(row.getName()))
				.map(NormalTask.class::cast).findFirst().orElseThrow();
			assertEquals(expected, values(find(restored, "Original")));
			assertNull(find(restored, "Late rejection"));
		} finally {
			project.setCollaborationSession(null);
			editor.stop();
			verifier.stop();
			project.dispose();
		}
	}

	private static Assignment find(NormalTask task, String name) {
		for (Object value : task.getAssignments()) {
			if (value instanceof Assignment assignment && name.equals(assignment.getResource().getName())) return assignment;
		}
		return null;
	}

	private static List<Object> values(Assignment assignment) {
		return List.of(assignment.getStart(), assignment.getEnd(), assignment.getWork(null), assignment.getRemainingWork(),
			assignment.getActualWork(null), assignment.getUnits(), assignment.getDelay());
	}
}

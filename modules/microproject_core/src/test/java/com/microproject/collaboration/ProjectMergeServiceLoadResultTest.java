/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.collaboration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.AccessDeniedException;
import java.nio.file.NoSuchFileException;
import java.io.IOException;
import java.util.Arrays;
import java.util.Set;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

import org.junit.jupiter.api.Test;

class ProjectMergeServiceLoadResultTest {
	@Test
	void changedTaskWithoutOutlineNodeStillPublishesScheduleRefresh() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("refresh-target", undo), undo);
		project.initialize(false, false);
		AtomicInteger scheduleEvents = new AtomicInteger();
		project.addScheduleListener(event -> scheduleEvents.incrementAndGet());

		project.runAtomicModelCommand(mark -> {
			var batch = new com.microproject.model.task.TaskDurationBatchService(project,
				com.microproject.model.task.ProjectTaskSnapshot.capture(project));
			project.beginExternalTaskRefresh(batch).finish(Arrays.asList((com.microproject.node.Node) null), false);
			return true;
		}, Boolean.TRUE::equals, changed -> true);

		assertEquals(1, scheduleEvents.get());
	}

	@Test
	void accessDeniedFilesystemFailuresRemainDistinctFromInvalidProjectContent() {
		assertEquals(ProjectMergeService.LoadStatus.ACCESS_DENIED,
			ProjectMergeService.loadFailureStatus(new AccessDeniedException("locked.mpo")));
	}

	@Test
	void filesystemFailureClassificationKeepsMissingAndTransientFailuresDistinct() {
		assertEquals(ProjectMergeService.LoadStatus.NOT_FOUND,
			ProjectMergeService.loadFailureStatus(new NoSuchFileException("disappeared.mpo")));
		assertEquals(ProjectMergeService.LoadStatus.TRANSIENT_FAILURE,
			ProjectMergeService.loadFailureStatus(new IOException("file is still being written")));
	}

	@Test
	void importerFormatErrorsWrappedAsIoExceptionAreInvalidFiles() {
		assertEquals(ProjectMergeService.LoadStatus.INVALID_FILE,
			ProjectMergeService.loadFailureStatus(new IOException(
				"An MPOF file must contain META-INF/manifest.xml and content.xml.")));
	}

	@Test
	void brokenMpoContainerIsReportedAsAnInvalidProjectFile() throws Exception {
		Path file = Files.createTempFile("invalid-external-project-", ".mpo");
		try {
			Files.writeString(file, "not a ZIP archive");
			ProjectMergeService.ExternalProjectLoadResult result = new ProjectMergeService()
				.loadExternalProjectResult(file.toString());

			assertEquals(ProjectMergeService.LoadStatus.INVALID_FILE, result.getStatus());
			assertFalse(result.isSuccess());
			assertFalse(result.getCause() == null);
		} finally {
			Files.deleteIfExists(file);
		}
	}

	@Test
	void missingExternalProjectIsNotReportedAsSuccess() {
		ProjectMergeService.ExternalProjectLoadResult result = new ProjectMergeService()
			.loadExternalProjectResult("does-not-exist-" + System.nanoTime() + ".xml");

		assertEquals(ProjectMergeService.LoadStatus.NOT_FOUND, result.getStatus());
		assertFalse(result.isSuccess());
	}

	@Test
	void malformedExternalProjectIncludesFailureCause() throws Exception {
		Path file = Files.createTempFile("microproject-invalid-", ".xml");
		try {
			Files.writeString(file, "not a project file");
			ProjectMergeService.ExternalProjectLoadResult result = new ProjectMergeService()
				.loadExternalProjectResult(file.toString());

			assertEquals(ProjectMergeService.LoadStatus.INVALID_FILE, result.getStatus());
			assertFalse(result.isSuccess());
			assertFalse(result.getCause() == null);
		} finally {
			Files.deleteIfExists(file);
		}
	}

	@Test
	void deletedTaskCheckExposesLoadFailureInsteadOfReturningAnAmbiguousEmptySet() throws Exception {
		ProjectMergeService.DeletedTasksResult result = new ProjectMergeService().findDeletedTasksResult(
			"missing-external-project-" + System.nanoTime() + ".xml", Set.of(1L));

		assertEquals(ProjectMergeService.LoadStatus.NOT_FOUND, result.getLoadStatus());
		assertFalse(result.getDeletedTaskIds().contains(1L));
		assertTrue(result.hasLoadFailure());
	}
}

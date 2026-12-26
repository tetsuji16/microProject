/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import com.microproject.application.AutoRecoveryStore;
import com.microproject.model.task.Project;
import com.microproject.session.LoadOptions;

class RecoveryLoadCallbackTest {
	@Test
	void asynchronousSuccessRestoresFilenameButDoesNotBindSnapshotIdentity(
			@org.junit.jupiter.api.io.TempDir Path directory) throws Exception {
		var entry = new AutoRecoveryStore.Entry(42, "Plan", "original.pod", Instant.now(),
			Path.of("snapshot.pod"), Path.of("metadata"), false);
		var options = new AtomicReference<LoadOptions>();
		var outcomes = new ArrayList<Project>();
		var initialized = new ArrayList<Project>();
		AutoRecoveryManager.loadRecoveryDocument(entry, "user", options::set, initialized::add, outcomes::add);
		assertFalse(options.get().isSync());
		assertFalse(options.get().shouldBindOpenedFileIdentity());
		assertTrue(outcomes.isEmpty());
		Project project = Project.getDummy();
		String oldFileName = project.getFileName();
		var oldIdentity = project.getOpenedFileIdentity();
		var snapshot = java.nio.file.Files.createFile(directory.resolve("snapshot.mpo"));
		project.setOpenedFileIdentity(com.microproject.util.OpenProjectFileIdentity.capture(snapshot.toString()));
		assertNotNull(project.getOpenedFileIdentity());
		boolean oldDirty = project.isGroupDirty();
		try {
			options.get().getEndSwingClosure().accept(project);
			options.get().getEndSwingClosure().accept(null);
			assertEquals("original.pod", project.getFileName());
			assertNull(project.getOpenedFileIdentity());
			assertTrue(project.isGroupDirty());
			assertEquals(java.util.List.of(project), initialized);
			assertEquals(1, outcomes.size());
			assertSame(project, outcomes.getFirst());
		} finally {
			project.setFileName(oldFileName);
			project.setOpenedFileIdentity(oldIdentity);
			project.setGroupDirty(oldDirty);
		}
	}

	@Test
	void failedLoadCompletesOnceWithoutInitializing() {
		var entry = new AutoRecoveryStore.Entry(42, "Plan", null, Instant.now(),
			Path.of("snapshot.pod"), Path.of("metadata"), false);
		var options = new AtomicReference<LoadOptions>();
		var outcomes = new ArrayList<Project>();
		AutoRecoveryManager.loadRecoveryDocument(entry, "user", options::set, project -> fail("unexpected project"), outcomes::add);
		options.get().getEndSwingClosure().accept(null);
		options.get().getEndSwingClosure().accept(null);
		assertEquals(1, outcomes.size());
		assertNull(outcomes.getFirst());
	}
	@Test
	void initializationFailureCompletesOnceAsFailure() {
		var entry = new AutoRecoveryStore.Entry(42, "Plan", "original.pod", Instant.now(),
			Path.of("snapshot.pod"), Path.of("metadata"), false);
		var options = new AtomicReference<LoadOptions>();
		var outcomes = new ArrayList<Project>();
		AutoRecoveryManager.loadRecoveryDocument(entry, "user", options::set,
			project -> { throw new IllegalStateException("injected"); }, outcomes::add);
		Project project = Project.getDummy();
		String oldFileName = project.getFileName();
		boolean oldDirty = project.isGroupDirty();
		try {
			options.get().getEndSwingClosure().accept(project);
			options.get().getEndSwingClosure().accept(null);
			assertEquals(1, outcomes.size());
			assertNull(outcomes.getFirst());
		} finally { project.setFileName(oldFileName); project.setGroupDirty(oldDirty); }
	}

}

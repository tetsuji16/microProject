/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.junit.jupiter.api.function.Executable;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.model.resource.ResourcePool;
import com.microproject.util.OpenProjectFileIdentity;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class LocaleFixtureCollaborationCleanupTest {
	@Test
	void twoFixtureSessionsCannotRecreateDeletedDirectoriesButAnotherOwnerRemainsLive(@TempDir Path parent) throws Exception {
		List<Project> owners = new ArrayList<>();
		try {
			Project first = boundProject(parent.resolve("first"), owners);
			Project second = boundProject(parent.resolve("second"), owners);
			Project unrelated = boundProject(parent.resolve("unrelated"), owners);
			CollaborationSession a = first.getCollaborationSession();
			CollaborationSession b = second.getCollaborationSession();
			CollaborationSession other = unrelated.getCollaborationSession();
			LocaleFixtureCollaborationCleanup cleanup = new LocaleFixtureCollaborationCleanup();
			cleanup.capture(first);
			cleanup.capture(second);
			cleanup.capture(first); // same model can be returned by both portfolio and frame
			cleanup.stopAndAwait();
			deleteTree(parent.resolve("first"));
			deleteTree(parent.resolve("second"));
			// Force the exact heartbeat path that can run after teardown, without relying on timing.
			poll(a);
			poll(b);
			assertFalse(Files.exists(parent.resolve("first")), "first fixture session recreated its deleted directory");
			assertFalse(Files.exists(parent.resolve("second")), "second fixture session recreated its deleted directory");
			deleteTree(parent.resolve("unrelated"));
			poll(other);
			assertTrue(Files.isRegularFile(Path.of(other.getSidecarFileName())), "unrelated active session must still work");
		} finally {
			// Independent safety net, even if constructing the second/third session or
			// the helper itself fails. Do not use the helper being tested here.
			List<Executable> cleanup = new ArrayList<>();
			for (Project owner : owners) {
				CollaborationSession session = owner.getCollaborationSession();
				if (session != null) cleanup.add(() -> assertTrue(session.stopAndAwaitClose(CollaborationSession.CLOSE_OPERATION_WAIT_TIMEOUT_MS)));
				cleanup.add(owner::disconnect);
			}
			assertAll("release all test session owners", cleanup);
		}
	}

	private static Project boundProject(Path directory, List<Project> owners) throws Exception {
		Files.createDirectories(directory);
		Path file = Files.createFile(directory.resolve("project.mpo"));
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(directory.toString(), undo), undo);
		project.initialize(false, false);
		owners.add(project);
		project.setFileName(file.toString());
		project.setOpenedFileIdentity(OpenProjectFileIdentity.capture(file.toString()));
		CollaborationSession session = CollaborationSession.create(project, file.toString(), "fixture-user");
		assertNotNull(session);
		project.setCollaborationSession(session);
		session.start();
		assertTrue(Files.isRegularFile(Path.of(session.getSidecarFileName())));
		return project;
	}

	private static void poll(CollaborationSession session) throws ReflectiveOperationException {
		var method = CollaborationSession.class.getDeclaredMethod("pollAt", long.class);
		method.setAccessible(true);
		method.invoke(session, System.currentTimeMillis() + 60_000L);
	}

	private static void deleteTree(Path root) throws Exception {
		try (var paths = Files.walk(root)) {
			for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
		}
	}
}

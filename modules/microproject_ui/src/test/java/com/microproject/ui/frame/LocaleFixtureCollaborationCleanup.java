/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Set;

import org.junit.jupiter.api.function.Executable;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.TestAwait;

/** Stops exactly the collaboration sessions owned by a locale-rebuild test fixture. */
final class LocaleFixtureCollaborationCleanup {
	private final Set<CollaborationSession> sessions = Collections.newSetFromMap(new IdentityHashMap<>());
	private final Set<String> sidecars = new HashSet<>();

	void capture(Project project) {
		if (project == null) return;
		CollaborationSession session = project.getCollaborationSession();
		if (session != null && sessions.add(session)) sidecars.add(session.getSidecarFileName());
	}

	void stopAndAwait() {
		var checks = new ArrayList<Executable>();
		for (CollaborationSession session : sessions) {
			checks.add(() -> assertTrue(session.stopAndAwaitClose(CollaborationSession.CLOSE_OPERATION_WAIT_TIMEOUT_MS),
				"Fixture collaboration did not finish: " + session.getSidecarFileName()));
		}
		// A successful close finalizer can still overlap the last in-flight metadata poll.
		checks.add(() -> TestAwait.awaitTrue(() -> CollaborationSession.stoppedSessionsStillHoldingFiles().stream()
			.noneMatch(sidecars::contains), Duration.ofSeconds(10), "fixture collaboration sidecar release: " + sidecars));
		assertAll("fixture collaboration shutdown", checks);
	}
}

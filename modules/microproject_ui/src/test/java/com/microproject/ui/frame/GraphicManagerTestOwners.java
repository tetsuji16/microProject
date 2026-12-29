/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.function.Executable;

/** Tracks only managers explicitly created by one test, not the application's other active managers. */
public final class GraphicManagerTestOwners implements AfterEachCallback {
	private final List<GraphicManager> owned = new ArrayList<>();

	public <T extends GraphicManager> T own(T manager) {
		owned.add(manager);
		return manager;
	}

	@Override public void afterEach(ExtensionContext context) throws Exception {
		List<GraphicManager> closing = List.copyOf(owned);
		owned.clear();
		List<Executable> cleanup = new ArrayList<>();
		for (GraphicManager manager : closing.reversed()) {
			cleanup.add(() -> HeadlessDocumentFixture.onEdt(() -> {
				if (GraphicManager.getGraphicManagers().stream().anyMatch(existing -> existing == manager))
					manager.cleanUpForWorkspaceRebuild();
				assertFalse(GraphicManager.getGraphicManagers().stream().anyMatch(existing -> existing == manager),
					"Test-owned manager must be removed from the desktop registry");
			}));
		}
		cleanup.add(() -> HeadlessDocumentFixture.onEdt(() -> {}));
		assertAll("test-owned graphic manager cleanup", cleanup);
	}
}

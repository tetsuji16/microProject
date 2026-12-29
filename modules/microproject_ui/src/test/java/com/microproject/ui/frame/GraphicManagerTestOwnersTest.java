/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JPanel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class GraphicManagerTestOwnersTest {
	@RegisterExtension final GraphicManagerTestOwners lifetime = new GraphicManagerTestOwners();

	@Test void releasesOnlyExplicitOwnedManagersAndKeepsAnUnrelatedActiveOwner() throws Exception {
		List<GraphicManager> before = GraphicManager.getGraphicManagers();
		var active = new AtomicReference<GraphicManager>();
		var first = new AtomicReference<GraphicManager>();
		var second = new AtomicReference<GraphicManager>();
		var scope = new GraphicManagerTestOwners();
		try {
			HeadlessDocumentFixture.onEdt(() -> {
				active.set(lifetime.own(new GraphicManager(new JPanel())));
				first.set(scope.own(new GraphicManager(new JPanel())));
				second.set(scope.own(new GraphicManager(new JPanel())));
				active.get().setMeAsLastGraphicManager();
				assertSame(active.get(), GraphicManager.getInstance());
			});
		} finally {
			scope.afterEach(null);
		}
		scope.afterEach(null); // Closing an emptied owned scope is idempotent.
		assertSame(active.get(), GraphicManager.getInstance());
		List<GraphicManager> after = GraphicManager.getGraphicManagers();
		assertTrue(after.stream().anyMatch(manager -> manager == active.get()));
		assertFalse(after.stream().anyMatch(manager -> manager == first.get() || manager == second.get()));
		assertTrue(before.stream().allMatch(manager -> after.stream().anyMatch(other -> other == manager)),
			"Pre-existing desktop owners must never be swept up by the test helper");
	}
}

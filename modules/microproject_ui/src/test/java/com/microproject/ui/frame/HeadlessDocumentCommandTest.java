/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.microproject.model.task.Project;
import com.microproject.ribbon.CommandId;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.util.Environment;

class HeadlessDocumentCommandTest {
	@Test
	void indentMakesSelectedTaskChildOfPredecessorAndUndoRedoRestoreIt() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First", "Second")) {
			var first = fx.task(0);
			var second = fx.task(1);
			assertNull(second.getWbsParentTask());

			fx.select(second);
			RibbonCommandResult result = fx.run(CommandId.INDENT);
			assertEquals(RibbonCommandResult.Status.CHANGED, result.status());
			assertSame(first, second.getWbsParentTask());

			fx.undo();
			assertNull(second.getWbsParentTask());

			fx.redo();
			assertSame(first, second.getWbsParentTask());
		}
	}

	@Test
	void nestedFixturesRestoreExactManagerOwnershipAndEnvironment() throws Exception {
		var before = GraphicManager.getGraphicManagers();
		var active = GraphicManager.getInstance();
		boolean oldLook = Environment.isNewLook();
		Environment.setNewLook(false);
		try {
			try (var outer = new HeadlessDocumentFixture("Outer")) {
				var outerManagers = GraphicManager.getGraphicManagers();
				assertSame(outer.manager, GraphicManager.getInstance());
				assertTrue(Environment.isNewLook());
				try (var inner = new HeadlessDocumentFixture("Inner")) {
					assertSame(inner.manager, GraphicManager.getInstance());
					inner.close();
					assertEquals(outerManagers, GraphicManager.getGraphicManagers());
					assertSame(outer.manager, GraphicManager.getInstance());
					assertNull(inner.frame.getProject());
					assertNull(inner.manager.getFrameManager());
					assertSame(outer.project, outer.frame.getProject());
					assertTrue(Environment.isNewLook(), "inner close must restore the outer fixture's new look");
				}
				assertEquals(outerManagers, GraphicManager.getGraphicManagers(), "repeated close must be harmless");
				assertSame(outer.manager, GraphicManager.getInstance());
			}
			assertEquals(before, GraphicManager.getGraphicManagers());
			assertSame(active, GraphicManager.getInstance());
			assertEquals(false, Environment.isNewLook());
		} finally {
			Environment.setNewLook(oldLook);
		}
	}

	@Test
	void failingSetupReleasesTheConstructedOwnerAndDocument() throws Exception {
		var before = GraphicManager.getGraphicManagers();
		var active = GraphicManager.getInstance();
		boolean oldLook = Environment.isNewLook();
		AtomicReference<GraphicManager> constructed = new AtomicReference<>();
		AtomicReference<DocumentFrame> added = new AtomicReference<>();
		var injected = new IllegalStateException("fixture setup failed after adding the frame");
		var failure = assertThrows(IllegalStateException.class, () -> new HeadlessDocumentFixture(host -> {
			var manager = new GraphicManager(host) {
				@Override public DocumentFrame addProjectFrame(Project project) {
					added.set(super.addProjectFrame(project));
					throw injected;
				}
			};
			constructed.set(manager);
			return manager;
		}, "Partial setup"));
		assertSame(injected, failure, "preserve the actual initialization failure");
		assertEquals(0, failure.getSuppressed().length, "cleanup must not fail");
		assertNull(added.get().getProject());
		assertNull(constructed.get().getFrameManager());
		assertEquals(before, GraphicManager.getGraphicManagers());
		assertSame(active, GraphicManager.getInstance());
		assertEquals(oldLook, Environment.isNewLook());
	}

}

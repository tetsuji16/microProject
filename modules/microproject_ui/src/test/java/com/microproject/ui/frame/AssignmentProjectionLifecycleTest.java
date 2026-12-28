/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Component;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.view.model.cache.NodeCache;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.model.cache.VisibleNodes;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.undo.DataFactoryUndoController;

/** #3698: the assignment sheet owns a private filtered projection, never the document reference. */
class AssignmentProjectionLifecycleTest {
	@ParameterizedTest
	@ValueSource(strings = { "TASK_ASSIGNMENTS", "RESOURCE_ASSIGNMENTS" })
	void replacingTheAssignmentProjectionReleasesOnlyItsPreviousView(String perspectiveName) throws Exception {
		try (var fx = new HeadlessDocumentFixture("A")) {
			HeadlessDocumentFixture.onEdt(() -> {
				var undo = new DataFactoryUndoController();
				var peer = Project.createProject(ResourcePool.createRourcePool("Other", undo), undo);
				peer.initialize(false, false);
				peer.createScriptedTask().setName("B");
				peer.recalculate();
				var second = fx.manager.addProjectFrame(peer);
				fx.manager.setCurrentFrame(fx.frame);
				var normalTask = fx.frame.getReferenceCache(true);
				var normalResource = fx.frame.getReferenceCache(false);
				var taskBaseline = bound(normalTask);
				var resourceBaseline = bound(normalResource);
				var peerTask = second.getReferenceCache(true);
				var peerResource = second.getReferenceCache(false);
				var peerTaskBaseline = bound(peerTask);
				var peerResourceBaseline = bound(peerResource);
				var support = support(perspectiveName);
				var sheet = support.create(fx.frame);
				assertNotNull(sheet);
				var initial = sheet.getCache();
				assertTrue(bound(initial.getReference()).contains(initial.getVisibleNodes()));
				support.select(sheet, fx.frame);
				var rebound = sheet.getCache();
				assertNotSame(initial, rebound);
				assertFalse(bound(initial.getReference()).contains(initial.getVisibleNodes()), "same-document rebind must release old view");
				assertTrue(bound(rebound.getReference()).contains(rebound.getVisibleNodes()));

				support.select(sheet, second);
				var other = sheet.getCache();
				assertNotSame(rebound, other);
				assertFalse(bound(rebound.getReference()).contains(rebound.getVisibleNodes()), "cross-document rebind must detach previous view");
				assertTrue(bound(other.getReference()).contains(other.getVisibleNodes()));
				assertEquals(taskBaseline, bound(normalTask));
				assertEquals(resourceBaseline, bound(normalResource));

				support.select(sheet, fx.frame);
				var current = sheet.getCache();
				assertNotSame(other, current);
				assertFalse(bound(other.getReference()).contains(other.getVisibleNodes()));
				assertEquals(peerTaskBaseline, bound(peerTask));
				assertEquals(peerResourceBaseline, bound(peerResource));
				assertTrue(bound(current.getReference()).contains(current.getVisibleNodes()));
				// Hiding a reusable dialog does not revoke its active projection.
				sheet.setVisible(false);
				assertTrue(bound(current.getReference()).contains(current.getVisibleNodes()));
				sheet.setVisible(true);
				// Both real Information dialog dispose hooks delegate to this terminal release.
				support.release(sheet);
				support.release(sheet);
				assertFalse(bound(current.getReference()).contains(current.getVisibleNodes()));
				assertEquals(taskBaseline, bound(normalTask));
				assertEquals(resourceBaseline, bound(normalResource));
				support.select(sheet, second); // stale document-selection notification after release
				assertSame(current, sheet.getCache(), "disposed sheet must not create a new projection");
				assertEquals(peerTaskBaseline, bound(peerTask));
				assertEquals(peerResourceBaseline, bound(peerResource));
			});
		}
	}

	@org.junit.jupiter.api.Test
	void notificationFailureAfterRebindKeepsInstalledProjectionAndReleasesOldOne() throws Exception {
		try (var fx = new HeadlessDocumentFixture("A")) {
			HeadlessDocumentFixture.onEdt(() -> {
				var support = support("TASK_ASSIGNMENTS");
				var sheet = support.create(fx.frame);
				var previous = sheet.getCache();
				javax.swing.event.TableModelListener refusal = event -> { throw new IllegalStateException("table notification refused"); };
				sheet.getModel().addTableModelListener(refusal);
				try {
					var failure = assertThrows(java.lang.reflect.InvocationTargetException.class,
						() -> support.select(sheet, fx.frame));
					assertInstanceOf(IllegalStateException.class, failure.getCause());
					var installed = sheet.getCache();
					assertNotSame(previous, installed);
					assertFalse(bound(previous.getReference()).contains(previous.getVisibleNodes()));
					assertTrue(bound(installed.getReference()).contains(installed.getVisibleNodes()));
				} finally {
					sheet.getModel().removeTableModelListener(refusal);
					support.release(sheet);
				}
			});
		}
	}

	// Package-private real dialog helper, accessed without making product internals public for tests.
	private record Support(Object perspective, Method create, Method select) {
		SpreadSheet create(Component owner) throws Exception { return (SpreadSheet) create.invoke(null, owner, perspective); }
		void select(SpreadSheet sheet, DocumentFrame document) throws Exception { select.invoke(null, sheet, document, perspective); }
		void release(SpreadSheet sheet) throws Exception {
			Method release = create.getDeclaringClass().getDeclaredMethod("release", SpreadSheet.class);
			release.setAccessible(true);
			release.invoke(null, sheet);
		}
	}

	private static Support support(String name) throws Exception {
		var helper = Class.forName("com.microproject.ui.dialog.AssignmentSpreadsheetSupport");
		var type = Class.forName("com.microproject.ui.dialog.AssignmentSpreadsheetSupport$Perspective");
		Object perspective = Arrays.stream(type.getEnumConstants()).filter(value -> name.equals(value.toString())).findFirst().orElseThrow();
		Method create = helper.getDeclaredMethod("create", Component.class, type);
		Method select = helper.getDeclaredMethod("selectDocument", SpreadSheet.class, DocumentFrame.class, type);
		create.setAccessible(true);
		select.setAccessible(true);
		return new Support(perspective, create, select);
	}

	private static List<VisibleNodes> bound(ReferenceNodeModelCache reference) throws Exception {
		var field = ReferenceNodeModelCache.class.getDeclaredField("nodeCache");
		field.setAccessible(true);
		return List.copyOf(((NodeCache) field.get(reference)).getVisibleElements());
	}
}

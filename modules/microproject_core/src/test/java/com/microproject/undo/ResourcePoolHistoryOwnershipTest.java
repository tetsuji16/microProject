/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.undo;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.configuration.Configuration;
import com.microproject.field.FieldContext;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.model.NodeModel;

@org.junit.jupiter.api.parallel.Isolated("process-wide resource pool defaults")
class ResourcePoolHistoryOwnershipTest {
	@TempDir Path folder;

	@Test void acceptedTransferRetiresOnlyOldResourceStepsAndKeepsTaskUndoAndRedo() throws Exception {
		try (var f = new Fixture(folder)) {
			f.renameTask("Task older");
			f.renameResource("Before transfer");
			f.renameTask("Task newer");
			f.oldUndo.undo();
			assertEquals("Task older", f.task.getName());
			assertTrue(f.oldUndo.canRedo());
			var unrelatedRedo = f.oldUndo.nextEdit(false);
			f.share();
			assertSame(f.target, f.resource.getResourcePool());
			assertSame(unrelatedRedo, f.oldUndo.nextEdit(false), "Unrelated redo identity and cursor survive retirement");
			assertEquals(2, f.oldUndo.getEditNames().size());
			f.renameCurrentResource("Newer shared name");
			var targetStep = f.newUndo.nextEdit(true);
			assertNotNull(targetStep);
			f.oldUndo.undo();
			assertEquals("Task", f.task.getName());
			assertEquals("Newer shared name", f.resource.getName(), "Source Undo cannot replay a transferred resource");
			f.oldUndo.redo();
			assertEquals("Task older", f.task.getName());
			f.oldUndo.redo();
			assertEquals("Task newer", f.task.getName());
			assertEquals("Newer shared name", f.resource.getName());
			assertSame(targetStep, f.newUndo.nextEdit(true));
			f.share(); // Same binding: no second retirement of the current pool's valid history.
			assertSame(targetStep, f.newUndo.nextEdit(true));
			f.newUndo.undo();
			assertEquals("Before transfer", f.resource.getName());
			f.newUndo.redo();
			assertEquals("Newer shared name", f.resource.getName());
		}
	}

	@Test void rollbackDoesNotRetireResourceHistoryOrMoveTheCursor() throws Exception {
		try (var f = new Fixture(folder)) {
			f.renameTask("Task older");
			f.renameResource("Before transfer");
			List<String> history = f.oldUndo.getEditNames();
			var top = f.oldUndo.nextEdit(true);
			try (var scope = SharedResourcePoolService.getInstance().beginResolutionTransaction()) {
				f.share();
				assertSame(f.target, f.source.getResourcePool());
				assertSame(top, f.oldUndo.nextEdit(true), "Uncommitted resolution may not retire history");
				scope.rollback();
			}
			assertSame(f.origin, f.source.getResourcePool());
			assertSame(f.origin, f.resource.getResourcePool());
			assertEquals(history, f.oldUndo.getEditNames());
			assertSame(top, f.oldUndo.nextEdit(true));
			f.oldUndo.undo();
			assertEquals("Local original", f.resource.getName());
			f.oldUndo.redo();
			assertEquals("Before transfer", f.resource.getName());
			assertEquals("Task older", f.task.getName());
		}
	}

	@Test void mixedTaskAndDetachedResourceUndoRefusesAsOneStepWithoutMovingHistory() throws Exception {
		try (var f = new Fixture(folder)) {
			f.mixedEdit();
			var mixed = f.oldUndo.nextEdit(true);
			assertNotNull(mixed);
			f.share();
			assertSame(mixed, f.oldUndo.nextEdit(true), "Mixed command cannot be silently removed");
			f.renameCurrentResource("Newer shared name");
			var guard = EditSupport.userReplayGuard(mixed);
			assertNotNull(guard);
			assertEquals("Message.resourceHistoryOwnerChanged", guard.refusalMessageKey());
			assertFalse(guard.permitsReplay(true));
			long sourceRevision = f.source.getMutationState().revision();
			long targetRevision = f.peer.getMutationState().revision();
			var sourceDirty = f.source.captureDirtyState();
			var targetDirty = f.peer.captureDirtyState();
			f.oldUndo.undo();
			assertSame(mixed, f.oldUndo.nextEdit(true));
			assertNull(f.oldUndo.nextEdit(false));
			assertEquals("Task mixed", f.task.getName());
			assertEquals("Newer shared name", f.resource.getName());
			assertEquals(sourceRevision, f.source.getMutationState().revision());
			assertEquals(targetRevision, f.peer.getMutationState().revision());
			assertEquals(sourceDirty, f.source.captureDirtyState());
			assertEquals(targetDirty, f.peer.captureDirtyState());
		}
	}

	@Test void mixedDetachedResourceRedoCannotMoveCursorOrPartiallyRedoTask() throws Exception {
		try (var f = new Fixture(folder)) {
			f.mixedEdit();
			var mixed = f.oldUndo.nextEdit(true);
			f.oldUndo.undo();
			assertEquals("Task", f.task.getName(), "Mixed command can replay normally before transfer");
			assertEquals("Local original", f.resource.getName());
			assertSame(mixed, f.oldUndo.nextEdit(false));
			f.share();
			f.renameCurrentResource("Newer shared name");
			assertSame(mixed, f.oldUndo.nextEdit(false));
			assertFalse(EditSupport.userReplayGuard(mixed).permitsReplay(false));
			long revision = f.source.getMutationState().revision();
			f.oldUndo.redo();
			assertSame(mixed, f.oldUndo.nextEdit(false));
			assertNull(f.oldUndo.nextEdit(true));
			assertEquals("Task", f.task.getName());
			assertEquals("Newer shared name", f.resource.getName());
			assertEquals(revision, f.source.getMutationState().revision());
		}
	}

	@Test void acceptedTransferAlsoRetiresWhollyResourceStepsOnRedoSide() throws Exception {
		try (var f = new Fixture(folder)) {
			f.renameTask("Task older");
			f.renameResource("Before transfer");
			f.oldUndo.undo();
			assertTrue(f.oldUndo.canRedo());
			assertEquals("Local original", f.resource.getName());
			var keep = f.oldUndo.nextEdit(true);
			f.share();
			assertFalse(f.oldUndo.canRedo(), "A detached resource redo cannot be offered");
			assertSame(keep, f.oldUndo.nextEdit(true));
			f.renameCurrentResource("Newer shared name");
			f.oldUndo.undo();
			assertEquals("Task", f.task.getName());
			assertEquals("Newer shared name", f.resource.getName());
		}
	}

	@Test void acceptedDialogWhollyResourceStepRetiresButMixedDialogRemainsAtomic() throws Exception {
		try (var f = new Fixture(folder)) {
			var source = new Object();
			var first = f.oldUndo.beginSession(source);
			UndoController.enterDialogEditScope(source);
			try {
				f.renameResource("Dialog first");
				f.renameResource("Dialog second");
			} finally { UndoController.exitDialogEditScope(); }
			first.commit();
			assertFalse(first.hasEdits(), "A closed session releases its recorded edit identities");
			assertEquals(1, f.oldUndo.getEditNames().size());
			var second = f.oldUndo.beginSession(source);
			UndoController.enterDialogEditScope(source);
			try {
				f.renameTask("Task mixed");
				f.renameResource("Resource mixed");
			} finally { UndoController.exitDialogEditScope(); }
			second.commit();
			assertFalse(first.hasEdits(), "Later edits with the same dialog source do not rejoin a closed session");
			assertFalse(second.hasEdits());
			assertEquals(2, f.oldUndo.getEditNames().size());
			var mixed = f.oldUndo.nextEdit(true);
			f.share();
			assertEquals(1, f.oldUndo.getEditNames().size());
			assertSame(mixed, f.oldUndo.nextEdit(true));
			f.renameCurrentResource("Newer shared name");
			assertFalse(EditSupport.userReplayGuard(mixed).permitsReplay(true));
			f.oldUndo.undo();
			assertSame(mixed, f.oldUndo.nextEdit(true));
			assertEquals("Task mixed", f.task.getName());
			assertEquals("Newer shared name", f.resource.getName());
		}
	}

	@Test void activeDialogRollbackReportsMixedHistoryRefusalInsteadOfSuccess() throws Exception {
		try (var f = new Fixture(folder)) {
			var source = new Object();
			var session = f.oldUndo.beginSession(source);
			UndoController.enterDialogEditScope(source);
			try { f.mixedEdit(); }
			finally { UndoController.exitDialogEditScope(); }
			var mixed = f.oldUndo.nextEdit(true);
			assertNotNull(mixed);
			assertTrue(session.hasEdits());
			f.share();
			f.renameCurrentResource("Newer shared name");
			long sourceRevision = f.source.getMutationState().revision();
			long targetRevision = f.peer.getMutationState().revision();
			var sourceDirty = f.source.captureDirtyState();
			var targetDirty = f.peer.captureDirtyState();
			var targetTop = f.newUndo.nextEdit(true);
			assertFalse(session.rollback(), "A guarded no-op is not a completed dialog rollback");
			assertFalse(session.hasEdits(), "Closed session no longer owns recorded edits");
			assertSame(mixed, f.oldUndo.nextEdit(true));
			assertNull(f.oldUndo.nextEdit(false));
			assertEquals("Task mixed", f.task.getName());
			assertEquals("Newer shared name", f.resource.getName());
			assertEquals(sourceRevision, f.source.getMutationState().revision());
			assertEquals(targetRevision, f.peer.getMutationState().revision());
			assertEquals(sourceDirty, f.source.captureDirtyState());
			assertEquals(targetDirty, f.peer.captureDirtyState());
			assertSame(targetTop, f.newUndo.nextEdit(true));
		}
	}

	@Test void retiredAppliedResourceDialogCannotReportSuccessfulCancel() throws Exception {
		try (var f = new Fixture(folder)) {
			var source = new Object();
			var session = f.oldUndo.beginSession(source);
			UndoController.enterDialogEditScope(source);
			try { f.renameResource("Pending dialog resource"); }
			finally { UndoController.exitDialogEditScope(); }
			assertTrue(session.hasEdits());
			f.share();
			assertFalse(f.oldUndo.canUndo(), "The standalone stale entry has been retired");
			assertTrue(session.hasEdits(), "Retiring applied history is not the same as undoing its value");
			f.renameCurrentResource("Newer shared name");
			long sourceRevision = f.source.getMutationState().revision();
			var targetTop = f.newUndo.nextEdit(true);
			assertFalse(session.rollback(), "An originally applied but retired edit cannot be rolled back");
			assertFalse(session.hasEdits(), "Closed session releases the exact retired edit");
			assertFalse(f.oldUndo.canUndo());
			assertFalse(f.oldUndo.canRedo());
			assertEquals("Newer shared name", f.resource.getName());
			assertSame(targetTop, f.newUndo.nextEdit(true));
			assertEquals(sourceRevision, f.source.getMutationState().revision());
		}
	}

	@Test void retiredAlreadyUndoneDialogResourceIsStillAnOrdinarySuccessfulCancel() throws Exception {
		try (var f = new Fixture(folder)) {
			var source = new Object();
			var session = f.oldUndo.beginSession(source);
			UndoController.enterDialogEditScope(source);
			try { f.renameResource("Pending dialog resource"); }
			finally { UndoController.exitDialogEditScope(); }
			f.oldUndo.undo();
			assertFalse(session.hasEdits());
			assertTrue(f.oldUndo.canRedo());
			f.share();
			assertFalse(f.oldUndo.canRedo());
			assertFalse(session.hasEdits(), "Retired redo was not still effective");
			assertTrue(session.rollback());
			assertEquals("Local original", f.resource.getName());
			UndoController.enterDialogEditScope(source);
			try { f.renameTask("After close"); }
			finally { UndoController.exitDialogEditScope(); }
			assertFalse(session.hasEdits(), "Same-source input cannot reenter the closed session");
			assertTrue(f.oldUndo.canUndo());
		}
	}

	private static final class Fixture implements AutoCloseable {
		final java.lang.reflect.Field globalField = globalPoolField();
		final Object priorGlobal = previousGlobal(globalField);
		final DataFactoryUndoController oldUndo = new DataFactoryUndoController();
		final DataFactoryUndoController newUndo = new DataFactoryUndoController();
		final ResourcePool origin = ResourcePool.createRourcePool("source", oldUndo);
		final Project source = Project.createProject(origin, oldUndo);
		final ResourcePool target = ResourcePool.createRourcePool("target", newUndo);
		final Project peer = Project.createProject(target, newUndo);
		final ResourceImpl resource;
		final NormalTask task;
		Fixture(Path folder) {
			source.initialize(false, false); peer.initialize(false, false);
			source.setName("Source"); peer.setName("Target");
			source.setFileName(folder.resolve("source.mpo").toString());
			peer.setFileName(folder.resolve("target.mpo").toString());
			task = source.createScriptedTask(); task.setName("Task");
			resource = (ResourceImpl) origin.createScriptedResource(); resource.setName("Local original");
			origin.setResourceUniqueId(resource, 901L);
			var targetResource = target.createScriptedResource(); targetResource.setName("Other");
			target.setResourceUniqueId(targetResource, 902L);
			source.recalculate(); peer.recalculate();
			oldUndo.clear(); newUndo.clear();
		}
		void renameTask(String text) throws Exception { rename(source.getTaskModel(), task, text); }
		void renameResource(String text) throws Exception { rename(origin.getResourceOutline(), resource, text); }
		void renameCurrentResource(String text) throws Exception {
			rename(target.getResourceOutline(), resource, text);
		}
		void rename(NodeModel model, Object value, String name) throws Exception {
			var node = model.search(value);
			assertNotNull(node, "resource/task must belong to the requested actual model");
			model.setFieldValue(Configuration.getFieldFromId("Field.name"), node, this, name, new FieldContext(), NodeModel.NORMAL);
		}
		void mixedEdit() throws Exception {
			oldUndo.beginUpdate();
			try {
				renameTask("Task mixed");
				renameResource("Resource mixed");
			} finally { oldUndo.endUpdate(); }
			assertEquals(1, oldUndo.getEditNames().size(), "Both edits belong to one command");
		}
		void share() {
			SharedResourcePoolService.getInstance().share(source, peer, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
		}
		private static java.lang.reflect.Field globalPoolField() {
			try {
				var field = ResourcePool.class.getDeclaredField("globalPool");
				field.setAccessible(true);
				return field;
			} catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
		}
		private static Object previousGlobal(java.lang.reflect.Field field) {
			try { return field.get(null); }
			catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
		}
		@Override public void close() throws Exception {
			try { source.dispose(); } finally {
				try { peer.dispose(); } finally { globalField.set(null, priorGlobal); }
			}
		}
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.association.InvalidAssociationException;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.dependency.DependencyType.Kind;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.HeadlessDialogPanels;
import com.microproject.undo.DataFactoryUndoController;

class DependencyDialogCommandContractTest {
	@Test
	void acceptingUntouchedRenderedLagDoesNotQuantizeOrRecordUndo() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				long exactLag = Duration.getInstance(-7.9984D, TimeUnit.HOURS, f.project.getDurationDefaults());
				Dependency edge = f.link(Kind.FS, exactLag);
				long revision = f.project.getMutationState().revision();
				var dirty = f.project.captureDirtyState();
				DependencyDialog dialog = dialog(edge);
				assertTrue(dialog.bind(false));
				assertEquals(exactLag, edge.getLag(), "accepting the rounded display must not rewrite typed lag precision");
				assertEquals(revision, f.project.getMutationState().revision());
				assertEquals(dirty, f.project.captureDirtyState());
				assertFalse(f.undo.canUndo());
				dialog.typeCombo.setSelectedItem(DependencyType.mapValueToString(Kind.SS.code()));
				assertTrue(dialog.bind(false));
				assertEquals(Kind.SS, edge.getDependencyKind());
				assertEquals(exactLag, edge.getLag());
				assertEquals(revision + 1, f.project.getMutationState().revision());
				f.undo.undo();
				assertEquals(Kind.FS, edge.getDependencyKind());
				assertEquals(exactLag, edge.getLag());
				assertFalse(f.undo.canUndo());
				f.undo.redo();
				assertEquals(Kind.SS, edge.getDependencyKind());
			}
		});
	}

	@Test
	void propertiesApplyCannotOverwriteAnEdgeThatBecameReadOnly() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				Dependency edge = f.link(Kind.FS, 0L);
				DependencyDialog dialog = dialog(edge);
				dialog.typeCombo.setSelectedItem(DependencyType.mapValueToString(Kind.SS.code()));
				f.project.setReadOnly(true);
				long revision = f.project.getMutationState().revision();
				assertFalse(dialog.bind(false), "late read-only transition must refuse the write");
				assertEquals(Kind.FS, edge.getDependencyKind());
				assertEquals(0L, edge.getLag());
				assertEquals(revision, f.project.getMutationState().revision());
				assertFalse(f.undo.canUndo());
			}
		});
	}

	@Test
	void taskInfoAddDoesNotWriteThroughAnExistingPeerLease(@TempDir Path temporary) throws Exception {
		Path doc = Files.writeString(temporary.resolve("normal-project.mpo"), "Ordinary local project");
		edt(() -> {
			try (Fixture f = new Fixture()) {
				var alice = new CollaborationSession(f.project, doc.toString(), "Alice");
				var bob = new CollaborationSession(f.project, doc.toString(), "Bob");
				f.project.setCollaborationSession(alice);
				try {
					assertTrue(bob.tryAcquireTaskLock(f.after));
					f.undo.clear();
					long revision = f.project.getMutationState().revision();
					assertThrows(InvalidAssociationException.class,
						() -> TaskInformationDialog.createDependency(f.before, f.after, false, Kind.SF, 0L, doc));
					assertNull(f.after.getPredecessorList().findLeft(f.before));
					assertEquals(Set.of(), alice.getLocalLocks());
					assertEquals(Set.of(f.after.getUniqueId()), bob.getLocalLocks());
					assertEquals(revision, f.project.getMutationState().revision());
					assertFalse(f.undo.canUndo());
				} finally {
					f.project.setCollaborationSession(null);
					alice.stop();
					bob.stop();
				}
			}
		});
	}

	@Test
	void typedTaskInfoAddUsesOneUndoAndIdenticalDuplicatePreservesExactLink() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				long lag = Duration.getInstance(-1.0D, TimeUnit.DAYS, f.project.getDurationDefaults());
				f.undo.clear();
				long before = f.project.getMutationState().revision();
				Dependency edge = TaskInformationDialog.createDependency(f.after, f.before, true, Kind.SF, lag, f);
				assertSame(edge, f.after.getPredecessorList().findLeft(f.before));
				assertEquals(Kind.SF, edge.getDependencyKind());
				assertEquals(lag, edge.getLag());
				assertSame(edge, TaskInformationDialog.createDependency(f.after, f.before, true, Kind.SF, lag, f));
				assertThrows(InvalidAssociationException.class,
					() -> TaskInformationDialog.createDependency(f.after, f.before, true, Kind.SS, lag, f));
				assertEquals(before + 1, f.project.getMutationState().revision());
				f.undo.undo();
				assertNull(f.after.getPredecessorList().findLeft(f.before));
				assertFalse(f.undo.canUndo());
				f.undo.redo();
				assertSame(edge, f.after.getPredecessorList().findLeft(f.before));
			}
		});
	}

	@Test
	void propertiesParsesSignedOwnersDayAndOnlyRemovesStillCurrentEdge() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				Dependency edge = f.link(Kind.FS, 0L);
				DependencyDialog stale = dialog(edge);
				DependencyDialog current = dialog(edge);
				current.lagTextField.setText("-1d");
				assertTrue(current.bind(false));
				assertTrue(current.didModifyDependency());
				long lag = Duration.getInstance(-1.0D, TimeUnit.DAYS, f.project.getDurationDefaults());
				assertEquals(lag, edge.getLag());
				assertEquals(-6L * 60L * 60L * 1000L, Duration.millis(edge.getLag()));
				f.undo.clear();
				long revision = f.project.getMutationState().revision();
				var dirty = f.project.captureDirtyState();
				stale.typeCombo.setSelectedItem(DependencyType.mapValueToString(Kind.SS.code()));
				assertFalse(stale.bind(false), "older dialog must not erase a recently committed lag");
				assertFalse(stale.removeDependency(), "older dialog must not unlink the edited dependency");
				assertSame(edge, f.after.getPredecessorList().findLeft(f.before));
				assertEquals(lag, edge.getLag());
				assertEquals(revision, f.project.getMutationState().revision());
				assertEquals(dirty, f.project.captureDirtyState());
				assertFalse(f.undo.canUndo());
				DependencyDialog freshlyOpened = dialog(edge);
				assertTrue(freshlyOpened.removeDependency());
				assertTrue(freshlyOpened.didModifyDependency());
				assertEquals(revision + 1, f.project.getMutationState().revision());
				assertNull(f.after.getPredecessorList().findLeft(f.before));
				assertNull(f.before.getSuccessorList().findRight(f.after));
				f.undo.undo();
				assertSame(edge, f.after.getPredecessorList().findLeft(f.before));
				assertEquals(lag, edge.getLag());
				assertFalse(f.undo.canUndo());
				f.undo.redo();
				assertNull(f.after.getPredecessorList().findLeft(f.before));
			}
		});
	}

	@Test
	void propertiesNoOpAndRefusedEditDoNotAcquirePeerWorkOrChangeModel(@TempDir Path temporary) throws Exception {
		Path doc = Files.writeString(temporary.resolve("property-edit.mpo"), "Ordinary local project");
		edt(() -> {
			try (Fixture f = new Fixture()) {
				Dependency edge = f.link(Kind.FS, 0L);
				var alice = new CollaborationSession(f.project, doc.toString(), "Alice");
				var bob = new CollaborationSession(f.project, doc.toString(), "Bob");
				f.project.setCollaborationSession(alice);
				try {
					assertTrue(bob.tryAcquireTaskLock(f.after));
					DependencyDialog dialog = dialog(edge);
					assertTrue(dialog.bind(false), "no change does not require a peer loan");
					assertFalse(dialog.didModifyDependency());
					long revision = f.project.getMutationState().revision();
					var dirty = f.project.captureDirtyState();
					dialog.typeCombo.setSelectedItem(DependencyType.mapValueToString(Kind.SS.code()));
					assertFalse(dialog.bind(false));
					assertFalse(dialog.removeDependency());
					assertEquals(Set.of(), alice.getLocalLocks());
					assertEquals(Set.of(f.after.getUniqueId()), bob.getLocalLocks());
					assertEquals(Kind.FS, edge.getDependencyKind());
					assertSame(edge, f.after.getPredecessorList().findLeft(f.before));
					assertEquals(revision, f.project.getMutationState().revision());
					assertEquals(dirty, f.project.captureDirtyState());
					assertFalse(f.undo.canUndo());
				} finally {
					f.project.setCollaborationSession(null);
					alice.stop();
					bob.stop();
				}
			}
		});
	}

	@Test
	void propertiesRefusesWhenLocalEndpointMovesToAnotherOwnerWhileDialogIsOpen() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture(); Fixture other = new Fixture()) {
				Dependency edge = f.link(Kind.FS, 0L);
				DependencyDialog dialog = dialog(edge);
				f.after.setOwningProject(other.project);
				try {
					long revision = f.project.getMutationState().revision();
					var dirty = f.project.captureDirtyState();
					dialog.typeCombo.setSelectedItem(DependencyType.mapValueToString(Kind.SS.code()));
					assertFalse(dialog.bind(false), "a previously local editing session must not fall back to a different document");
					assertFalse(dialog.removeDependency());
					assertSame(edge, f.after.getPredecessorList().findLeft(f.before));
					assertEquals(Kind.FS, edge.getDependencyKind());
					assertEquals(revision, f.project.getMutationState().revision());
					assertEquals(dirty, f.project.captureDirtyState());
					assertFalse(f.undo.canUndo());
				} finally {
					f.after.setOwningProject(f.project);
				}
			}
		});
	}

	@Test
	void propertiesDoesNotRetargetAReboundDependencyObject() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				Dependency edge = f.link(Kind.FS, 0L);
				DependencyDialog dialog = dialog(edge);
				NormalTask replacement = f.project.createScriptedTask();
				f.after.setExternal(true);
				DependencyService.getInstance().resolveExternalTask(f.after, replacement, this);
				assertSame(edge, replacement.getPredecessorList().findLeft(f.before));
				assertNull(f.after.getPredecessorList().findLeft(f.before));
				assertSame(replacement, edge.getSuccessor());
				f.undo.clear();
				long revision = f.project.getMutationState().revision();
				var dirty = f.project.captureDirtyState();
				dialog.typeCombo.setSelectedItem(DependencyType.mapValueToString(Kind.SS.code()));
				assertFalse(dialog.bind(false), "a rebound link with identical type and lag is still a stale target");
				assertFalse(dialog.removeDependency());
				assertSame(edge, replacement.getPredecessorList().findLeft(f.before));
				assertEquals(Kind.FS, edge.getDependencyKind());
				assertEquals(revision, f.project.getMutationState().revision());
				assertEquals(dirty, f.project.captureDirtyState());
				assertFalse(f.undo.canUndo());
			}
		});
	}

	private static DependencyDialog dialog(Dependency edge) {
		var dialog = HeadlessDialogPanels.allocate(DependencyDialog.class);
		HeadlessDialogPanels.set(dialog, "removeButton", new JButton());
		dialog.dependency = edge;
		dialog.preLabel = new JLabel();
		dialog.sucLabel = new JLabel();
		dialog.lagTextField = new JTextField();
		dialog.typeCombo = new JComboBox<>(new String[] { DependencyType.mapValueToString(Kind.FS.code()), DependencyType.mapValueToString(Kind.SS.code()) });
		assertTrue(dialog.bind(true));
		return dialog;
	}

	private static void edt(Step step) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			try { step.run(); } catch (Exception exception) { throw new AssertionError(exception); }
		});
	}

	@FunctionalInterface
	private interface Step { void run() throws Exception; }

	private static final class Fixture implements AutoCloseable {
		final DataFactoryUndoController undo = new DataFactoryUndoController();
		final Project project = Project.createProject(ResourcePool.createRourcePool("normal dependencies", undo), undo);
		final NormalTask before;
		final NormalTask after;

		Fixture() {
			project.getResourcePool().setLocal(true);
			project.initialize(false, false);
			project.setDurationDefaults(new DurationDefaults(360.0, 1800.0, 20.0, TimeUnit.HOURS, TimeUnit.HOURS));
			before = project.createScriptedTask();
			after = project.createScriptedTask();
		}

		Dependency link(Kind type, long lag) throws Exception {
			Dependency edge = DependencyService.getInstance().newDependency(before, after, type, lag, this);
			undo.clear();
			return edge;
		}

		@Override public void close() { project.dispose(); }
	}
}

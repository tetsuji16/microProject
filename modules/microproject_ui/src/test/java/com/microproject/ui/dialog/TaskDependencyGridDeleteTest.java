/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import javax.swing.JComponent;
import javax.swing.JRootPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.document.ObjectEvent;
import com.microproject.i18n.Messages;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType.Kind;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.options.GeneralOption;
import com.microproject.schedule.ScheduleEventListener;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.view.spreadsheet.DialogSpreadSheetShortcuts;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;

class TaskDependencyGridDeleteTest {
	@Test
	void predecessorRemoveAndSuccessorDeleteKeyCommitOnlySelectedLinksInOneStep() throws Exception {
		onEdt(() -> {
			for (var direction : TaskDependencySpreadsheet.Direction.values())
				try (var f = new Fixture(direction); var prompt = new Prompt(true)) {
					f.select();
					Node survivor = f.row(f.keep);
					long before = f.revision();
					if (direction.isPredecessors())
						f.removeButtonAction();
					else
						f.deleteKey();
					assertEquals(1, prompt.confirmations);
					assertTrue(prompt.warnings.isEmpty());
					assertNull(present(f.first));
					assertNull(present(f.second));
					f.assertUnselected();
					assertEquals(before + 1, f.revision());
					assertEquals(List.of(new Fact(f.first, true, before + 1), new Fact(f.second, true, before + 1)), f.facts);
					assertSame(survivor, f.row(f.keep), "keyboard-compatible refresh keeps the other row object");
					// Both selected links are gone, so no link stays selected. Before #2736 the second
					// removal was published with a stale row number and the selection slid onto the
					// unselected link.
					assertEquals(List.of(), f.grid.getSelectedNodesImpl());
					assertEquals(List.of(f.keep), f.gridEdges());
					assertTrue(f.undo.canUndo());

					// Exercise the existing live dialog refresh contract, which uses owner.isJustModified().
					// Creating the outer JDialog itself would require a display.
					ScheduleEventListener refresh = event -> {
						if (f.owner.isJustModified()) TaskDependencySpreadsheet.update(f.grid, f.owner, direction);
					};
					f.project.addScheduleListener(refresh);
					try {
						f.undo.undo();
						assertEquals(before + 2, f.revision());
						assertSame(f.first, present(f.first));
						assertSame(f.second, present(f.second));
						assertEquals(f.firstLag, f.first.getLag());
						assertEquals(f.secondLag, f.second.getLag());
						assertEquals(Kind.FS, f.first.getDependencyKind());
						assertEquals(Kind.SS, f.second.getDependencyKind());
						assertTrue(f.gridEdges().containsAll(List.of(f.first, f.second, f.keep)));
						assertEquals(3, f.gridEdges().size());
						assertFalse(f.undo.canUndo());
						f.undo.redo();
						assertEquals(before + 3, f.revision());
						assertNull(present(f.first));
						assertNull(present(f.second));
						assertEquals(List.of(f.keep), f.gridEdges());
						assertFalse(f.undo.canRedo());
						f.assertUnselected();

						f.undo.undo();
						f.select(); // the existing refresh cleared and reinstalls the shared action map
						f.deleteKey();
						assertEquals(before + 5, f.revision());
						assertEquals(2, prompt.confirmations);
						assertEquals(List.of(f.keep), f.gridEdges());
						assertNull(present(f.first));
						assertNull(present(f.second));
						f.assertUnselected();
					} finally {
						f.project.removeScheduleListener(refresh);
					}
				}
		});
	}

	@Test
	void declinedConfirmationDoesNotChangeTheSelectionGraphOrRevision() throws Exception {
		onEdt(() -> {
			try (var f = new Fixture(); var prompt = new Prompt(false)) {
				f.select();
				var selected = List.copyOf(f.grid.getSelectedDeletableRows());
				long before = f.revision();
				var dirty = f.project.captureDirtyState();
				f.removeButtonAction();
				assertEquals(1, prompt.confirmations);
				assertTrue(prompt.warnings.isEmpty());
				assertEquals(selected, f.grid.getSelectedDeletableRows());
				f.assertNoDeletion(before);
				assertEquals(dirty, f.project.captureDirtyState());
				assertSame(f.first, present(f.first));
			}
		});
	}

	@Test
	void sameValueReplacementDuringConfirmationRefusesTheEntireSelection() throws Exception {
		onEdt(() -> {
			try (var f = new Fixture(); var prompt = new Prompt(true)) {
				f.select();
				AtomicReference<Dependency> replacement = new AtomicReference<>();
				AtomicReference<Project.DirtyState> dirty = new AtomicReference<>();
				long[] before = new long[1];
				prompt.onConfirm = () -> {
					f.service.remove(f.first, f, false, f.project);
					replacement.set(f.connect(f.a, f.owner, Kind.FS, f.firstLag));
					assertNotSame(f.first, replacement.get());
					assertEquals(List.of(f.first, f.second), f.grid.getSelectedNodesImpl());
					before[0] = f.afterOtherOperation();
					dirty.set(f.project.captureDirtyState());
					return true;
				};
				f.removeButtonAction();
				f.assertNoDeletion(before[0]);
				assertEquals(dirty.get(), f.project.captureDirtyState());
				assertSame(replacement.get(), present(f.first));
				assertEquals(List.of(Messages.getString("Message.dependencySelectionChanged")), prompt.warnings);
			}
		});
	}

	@Test
	void sameObjectWithDifferentRawLagDuringConfirmationAlsoRefusesWholeSelection() throws Exception {
		onEdt(() -> {
			try (var f = new Fixture(); var prompt = new Prompt(true)) {
				f.select();
				long changed = Duration.getInstance(-7.99845, TimeUnit.HOURS, f.project.getDurationDefaults());
				long[] before = new long[1];
				prompt.onConfirm = () -> {
					try { f.service.setFields(f.first, changed, Kind.FS, f); }
					catch (Exception failure) { throw new AssertionError(failure); }
					before[0] = f.afterOtherOperation();
					return true;
				};
				f.deleteKey();
				f.assertNoDeletion(before[0]);
				assertSame(f.first, present(f.first));
				assertEquals(changed, f.first.getLag());
				assertEquals(1, prompt.warnings.size());
			}
		});
	}

	@Test
	void rebindingTheGridOrSelectingADifferentRowWhileConfirmingDoesNotDeleteEitherLink() throws Exception {
		onEdt(() -> {
			for (boolean rebind : new boolean[] {true, false})
				try (var f = new Fixture(); var prompt = new Prompt(true)) {
					f.select();
					long before = f.revision();
					prompt.onConfirm = () -> {
						if (rebind) TaskDependencySpreadsheet.update(f.grid, f.unselectedSuccessor, f.direction);
						else {
							int visible = f.viewRow(f.keep);
							f.grid.setRowSelectionInterval(visible, visible);
						}
						return true;
					};
					f.removeButtonAction();
					f.assertNoDeletion(before);
					assertSame(f.first, present(f.first));
					assertEquals(1, prompt.warnings.size());
					assertEquals(rebind ? List.of(f.opposite) : List.of(f.first, f.keep, f.second), f.gridEdges());
				}
		});
	}

	@Test
	void sharedPoolMetadataRetainsTheExistingOutsideScopeDeleteRoute() throws Exception {
		onEdt(() -> {
			try (var f = new Fixture(); var prompt = new Prompt(true)) {
				f.project.setSharedResourcePoolFile("existing-shared-pool.mpo");
				f.select();
				long before = f.revision();
				f.removeButtonAction();
				assertEquals(before + 2, f.revision(), "scope does not replace a shared pool's existing route");
				assertEquals(1, prompt.confirmations);
				f.undo.undo();
				assertNotNull(present(f.second));
				assertNull(present(f.first));
				assertTrue(f.undo.canUndo());
				f.assertUnselected();
			}
		});
	}

	private static Dependency present(Dependency original) {
		Dependency found = (Dependency)original.getSuccessor().getPredecessorList().findLeft(original.getPredecessor());
		assertSame(found, original.getPredecessor().getSuccessorList().findRight(original.getSuccessor()));
		return found;
	}

	@FunctionalInterface
	private interface Checked { void run() throws Exception; }

	private static void onEdt(Checked action) throws Exception {
		var failure = new AtomicReference<Exception>();
		SwingUtilities.invokeAndWait(() -> {
			try { action.run(); } catch (Exception exception) { failure.set(exception); }
		});
		if (failure.get() != null) throw failure.get();
	}

	private record Fact(Dependency edge, boolean delete, long revision) { }

	private static final class Fixture implements AutoCloseable {
		final DataFactoryUndoController undo = new DataFactoryUndoController();
		final DependencyService service = DependencyService.getInstance();
		final Project project;
		final NormalTask a, owner, c, d, unselectedSuccessor;
		final Dependency first, second, keep, opposite;
		final long firstLag, secondLag;
		final TaskDependencySpreadsheet.Direction direction;
		final TaskDependencySpreadsheet grid;
		final List<Fact> facts = new ArrayList<>();
		final List<Long> scheduleFacts = new ArrayList<>();
		final ScheduleEventListener scheduleListener = e -> scheduleFacts.add(e.getPublicationRevision());
		final ObjectEvent.Listener listen = e -> {
			if (e.getObject() instanceof Dependency edge && (e.isDelete() || e.isCreate()))
				facts.add(new Fact(edge, e.isDelete(), e.getPublicationRevision()));
		};

		Fixture() { this(TaskDependencySpreadsheet.Direction.PREDECESSORS); }

		Fixture(TaskDependencySpreadsheet.Direction direction) {
			this.direction = direction;
			var pool = ResourcePool.createRourcePool("dependency selection", undo);
			pool.setLocal(true);
			project = Project.createProject(pool, undo);
			project.initialize(false, false);
			pool.addProject(project); // exact standalone membership set by Portfolio after opening or creating
			a = task("Selected A"); owner = task("Current"); c = task("Selected C");
			d = task("Unselected D"); unselectedSuccessor = task("Unselected E");
			firstLag = Duration.getInstance(-7.99840, TimeUnit.HOURS, project.getDurationDefaults());
			secondLag = Duration.getInstance(-2, TimeUnit.HOURS, project.getDurationDefaults());
			first = sameSide(a, Kind.FS, firstLag);
			keep = sameSide(d, Kind.FF, 0);
			second = sameSide(c, Kind.SS, secondLag);
			opposite = direction.isPredecessors() ? connect(owner, unselectedSuccessor, Kind.SF, 0)
				: connect(unselectedSuccessor, owner, Kind.SF, 0);
			project.markSaved();
			undo.clear();
			grid = TaskDependencySpreadsheet.create(null, direction, owner);
			project.getObjectEventManager().addListener(listen);
			project.addScheduleListener(scheduleListener);
		}

		NormalTask task(String name) {
			var task = project.createScriptedTask();
			task.setName(name);
			return task;
		}

		Dependency sameSide(NormalTask other, Kind kind, long lag) {
			return direction.isPredecessors() ? connect(other, owner, kind, lag) : connect(owner, other, kind, lag);
		}

		Dependency connect(NormalTask from, NormalTask to, Kind kind, long lag) {
			try { return service.newDependency(from, to, kind, lag, this); }
			catch (Exception failure) { throw new AssertionError(failure); }
		}

		SpreadSheetModel model() { return (SpreadSheetModel)grid.getModel(); }
		List<Dependency> gridEdges() {
			return java.util.stream.IntStream.range(0, model().getRowCount())
				.mapToObj(i -> (Dependency)model().getNodeForDisplayRow(i).getImpl()).toList();
		}

		Node row(Dependency edge) {
			for (int i = 0; i < model().getRowCount(); i++) {
				Node row = model().getNodeForDisplayRow(i);
				if (row.getImpl() == edge) return row;
			}
			throw new AssertionError("edge not projected");
		}

		int viewRow(Dependency edge) {
			for (int i = 0; i < model().getRowCount(); i++)
				if (model().getNodeForDisplayRow(i).getImpl() == edge) return grid.convertRowIndexToView(i);
			throw new AssertionError("edge not projected");
		}

		void select() {
			int one = viewRow(first), two = viewRow(second);
			grid.setRowSelectionInterval(one, one);
			grid.addRowSelectionInterval(one, one);
			grid.addRowSelectionInterval(two, two);
			grid.addRowSelectionInterval(two, two);
			var selected = grid.getSelectedNodesImpl();
			assertEquals(2, selected.size());
			assertTrue(selected.stream().anyMatch(link -> link == first));
			assertTrue(selected.stream().anyMatch(link -> link == second));
		}

		void removeButtonAction() { grid.executeAction(MenuActionConstants.ACTION_DELETE); }

		void deleteKey() {
			var root = new JRootPane();
			root.getContentPane().add(grid);
			DialogSpreadSheetShortcuts.install(root);
			var key = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0));
			assertNotNull(key);
			root.getActionMap().get(key).actionPerformed(new ActionEvent(root, ActionEvent.ACTION_PERFORMED, "Delete"));
			root.getContentPane().remove(grid);
		}

		long revision() { return project.getMutationState().revision(); }
		long afterOtherOperation() {
			undo.clear();
			facts.clear();
			scheduleFacts.clear();
			return revision();
		}

		void assertNoDeletion(long expectedRevision) {
			assertEquals(expectedRevision, revision());
			assertSame(second, present(second));
			assertUnselected();
			assertFalse(undo.canUndo());
			assertTrue(facts.isEmpty());
			assertTrue(scheduleFacts.isEmpty());
		}

		void assertUnselected() {
			assertSame(keep, present(keep));
			assertSame(opposite, present(opposite));
		}

		@Override public void close() {
			project.getObjectEventManager().removeListener(listen);
			project.removeScheduleListener(scheduleListener);
			grid.cleanUp();
			project.getResourcePool().removeProject(project);
			project.dispose();
		}
	}

	private static final class Prompt implements AlertPresenter, AutoCloseable {
		final boolean previousConfirm = GeneralOption.getInstance().isConfirmDeletes();
		final boolean previousClient = Environment.isClientSide();
		final boolean previousBatch = Environment.isBatchMode();
		final AlertPresenter previous;
		final List<String> warnings = new ArrayList<>();
		BooleanSupplier onConfirm;
		int confirmations;

		Prompt(boolean accept) throws Exception {
			var field = Alert.class.getDeclaredField("presenter");
			field.setAccessible(true);
			previous = (AlertPresenter)field.get(null);
			onConfirm = () -> accept;
			Environment.setClientSide(true);
			Environment.setBatchMode(false);
			GeneralOption.getInstance().setConfirmDeletes(true);
			Alert.setPresenter(this);
		}
		@Override public void warn(Object message, Object parent) {
			assertFalse(ProjectMutationState.isCoordinatorHeldByCurrentThread(), "present after releasing the model");
			warnings.add(String.valueOf(message));
		}
		@Override public void error(Object message, Object parent) { throw new AssertionError(message); }
		@Override public boolean okCancel(Object message) {
			assertFalse(ProjectMutationState.isCoordinatorHeldByCurrentThread(), "no modal under the model coordinator");
			assertEquals(Messages.getString("Message.confirmDeleteRows"), message);
			confirmations++;
			return onConfirm.getAsBoolean();
		}
		@Override public int confirmYesNo(Object message) { throw new AssertionError(message); }
		@Override public int confirm(Object message) { throw new AssertionError(message); }
		@Override public String renameProject(String name, Set<String> projectNames, boolean saveAs) {
			throw new AssertionError(name);
		}
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { warn(message, parent); }
		@Override public void close() {
			Alert.setPresenter(previous);
			GeneralOption.getInstance().setConfirmDeletes(previousConfirm);
			Environment.setClientSide(previousClient);
			Environment.setBatchMode(previousBatch);
		}
	}
}

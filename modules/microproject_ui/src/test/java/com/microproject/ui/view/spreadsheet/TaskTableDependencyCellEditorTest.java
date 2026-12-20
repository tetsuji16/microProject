/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.event.InputMethodEvent;
import java.text.AttributedString;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeEvent;
import javax.swing.table.TableCellEditor;

import org.junit.jupiter.api.Test;

import com.microproject.association.InvalidAssociationException;
import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.TimeUnit;
import com.microproject.field.FieldParseException;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType.Kind;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.command.TaskCommandGateway;
import com.microproject.ui.view.spreadsheet.command.TaskCommandResult;
import com.microproject.ui.view.spreadsheet.editor.DependencySuggestionSupport;
import com.microproject.ui.view.spreadsheet.editor.SpreadSheetCellEditorAdapter;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

class TaskTableDependencyCellEditorTest {
	@Test
	void anIndependentSummaryIsALegalPeerButItsOwnChildCannotLinkToIt() throws Exception {
		edt(() -> {
			for (boolean predecessors : new boolean[] { true, false }) try (Fixture f = new Fixture()) {
				var outline = f.project.getTaskModel();
				outline.indent(List.of(outline.search(f.b)), 1, NodeModel.NORMAL);
				f.cache.update();
				assertTrue(f.a.isWbsParent());
				assertSame(f.a, f.b.getWbsParentTask());
				if (!predecessors)
					assertTrue(f.sheet.insertColumn(f.sheet.getFieldArray().size(), Configuration.getFieldFromId("Field.successors")));
				String field = predecessors ? "Field.predecessors" : "Field.successors";
				f.undo.clear();
				long revision = f.project.getMutationState().revision();
				f.type(f.b, field, Long.toString(f.a.getId()));
				assertInstanceOf(FieldParseException.class, f.sheet.getLastException());
				assertFalse(f.undo.canUndo());
				assertEquals(revision, f.project.getMutationState().revision());
				f.type(f.c, field, Long.toString(f.a.getId()));
				assertNull(f.sheet.getLastException());
				Task from = predecessors ? f.a : f.c, to = predecessors ? f.c : f.a;
				var edge = from.getSuccessorList().findRight(to);
				assertNotNull(edge);
				assertSame(edge, to.getPredecessorList().findLeft(from));
				f.undo.undo();
				assertNull(from.getSuccessorList().findRight(to));
				assertFalse(f.undo.canUndo());
				f.undo.redo();
				assertSame(edge, to.getPredecessorList().findLeft(from));
			}
		});
	}

	@Test
	void undoRestoresEncounterOrderOnBothSidesOfAReverseOrderedLink() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				var service = DependencyService.getInstance();
				var removed = service.newDependency(f.c, f.b, Kind.SS, 0L, f);
				var kept = service.newDependency(f.a, f.b, Kind.FS, 0L, f);
				var other = service.newDependency(f.c, f.a, Kind.FS, 0L, f);
				assertEquals(List.of(removed, kept), f.b.getPredecessorList().stream().toList());
				assertEquals(List.of(removed, other), f.c.getSuccessorList().stream().toList());
				f.undo.clear();
				f.type(f.b, "Field.predecessors", Long.toString(f.a.getId()));
				assertNull(f.sheet.getLastException());
				assertNull(f.c.getSuccessorList().findRight(f.b));
				f.undo.undo();
				assertEquals(List.of(removed, kept), f.b.getPredecessorList().stream().toList());
				assertEquals(List.of(removed, other), f.c.getSuccessorList().stream().toList());
				assertFalse(f.undo.canUndo());
				f.undo.redo();
				assertNull(f.c.getSuccessorList().findRight(f.b));
				assertSame(other, f.c.getSuccessorList().findRight(f.a));
				assertFalse(f.undo.canRedo());
			}
		});
	}

	@Test
	void typedStepStaysSeparateFromAdjacentCompoundsAndRejectsANestedCell() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				var counter = new java.util.concurrent.atomic.AtomicInteger();
				class OtherEdit extends javax.swing.undo.AbstractUndoableEdit {
					@Override public void undo() { super.undo(); counter.decrementAndGet(); }
					@Override public void redo() { super.redo(); counter.incrementAndGet(); }
				}
				for (int side = 0; side < 2; side++) {
					f.undo.beginUpdate();
					try {
						for (int i = 0; i < 2; i++) {
							f.undo.getEditSupport().postEdit(new OtherEdit());
							counter.incrementAndGet();
						}
						if (side == 0) {
							var dirty = f.project.captureDirtyState();
							long revision = f.project.getMutationState().revision();
							f.type(f.b, "Field.predecessors", Long.toString(f.c.getId()));
							assertNull(f.c.getSuccessorList().findRight(f.b));
							assertEquals(revision, f.project.getMutationState().revision());
							assertEquals(dirty, f.project.captureDirtyState());
						}
					} finally { f.undo.endUpdate(); }
					if (side == 0) {
						f.type(f.b, "Field.predecessors", Long.toString(f.a.getId()));
						assertNotNull(f.edge());
					}
				}
				assertEquals(3, f.undo.getUndoNames(5).size());
				var edge = f.edge();
				f.undo.undo();
				assertEquals(2, counter.get());
				assertSame(edge, f.edge());
				f.undo.undo();
				assertEquals(2, counter.get());
				assertNull(f.edge());
				f.undo.undo();
				assertEquals(0, counter.get());
				assertFalse(f.undo.canUndo());
				f.undo.redo();
				assertEquals(2, counter.get());
				assertNull(f.edge());
				f.undo.redo();
				assertSame(edge, f.edge());
				assertEquals(2, counter.get());
				f.undo.redo();
				assertEquals(4, counter.get());
				assertSame(edge, f.edge());
				assertFalse(f.undo.canRedo());
			}
		});
	}

	@Test
	void addingALinkKeepsUneditedDayLagOnBothSidesOfTheFridayBoundary() throws Exception {
		edt(() -> {
			for (boolean predecessors : new boolean[] { true, false }) try (Fixture f = new Fixture()) {
				if (!predecessors)
					assertTrue(f.sheet.insertColumn(f.sheet.getFieldArray().size(), Configuration.getFieldFromId("Field.successors")));
				f.project.setDurationDefaults(DurationDefaults.PRODUCT_DEFAULTS);
				f.project.setStartDate(java.time.Instant.parse("2026-10-19T08:00:00Z").toEpochMilli());
				f.a.setDuration(40L * 3_600_000L);
				f.b.setDuration(435L * 60_000L);
				long exact = Duration.getInstance(0.09375, TimeUnit.DAYS, f.project.getDurationDefaults());
				var original = DependencyService.getInstance().newDependency(f.a, f.b, Kind.FS, exact, f);
				f.project.recalculate();
				assertEquals(2_700_000L, Duration.millis(exact));
				long finish = java.time.Instant.parse("2026-10-26T17:00:00Z").toEpochMilli();
				assertEquals(finish, f.b.getEnd());
				f.undo.clear();
				Task owner = predecessors ? f.b : f.a;
				String field = predecessors ? "Field.predecessors" : "Field.successors";
				JTextField cell = f.open(owner, field);
				String rendered = cell.getText();
				Dependency rounded = (Dependency)owner.previewTaskTableDependencyList(rendered, predecessors).getFirst();
				assertTrue(Duration.millis(rounded.getLag()) > Duration.millis(exact));
				cell.getDocument().insertString(rendered.length(), ";" + f.c.getId(), null);
				f.sheet.getCellEditor().stopCellEditing();
				assertNull(f.sheet.getLastException());
				assertEquals(TaskCommandResult.Status.CHANGED, f.outcome.get());
				for (int step = 0; step < 3; step++) {
					if (step == 1) f.undo.undo();
					if (step == 2) f.undo.redo();
					f.project.recalculate();
					assertSame(original, f.edge());
					assertEquals(exact, original.getLag());
					assertEquals(finish, f.b.getEnd());
					assertEquals(step != 1, f.undo.canUndo());
					assertEquals(step == 1, f.undo.canRedo());
					assertEquals(step != 1, (predecessors ? f.c.getSuccessorList().findRight(f.b)
						: f.c.getPredecessorList().findLeft(f.a)) != null);
				}
			}
		});
	}

	@Test
	void mixedCellChangeAndDeletionUseOneStepAndPreserveTheUneditedSuffix() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				long exact = Duration.getInstance(1.23456, TimeUnit.HOURS, f.project.getDurationDefaults());
				var first = DependencyService.getInstance().newDependency(f.a, f.b, Kind.FS, exact, f);
				String rendered = f.b.getPredecessors();
				var second = DependencyService.getInstance().newDependency(f.c, f.b, Kind.FF, exact, f);
				f.undo.clear();
				long rev = f.project.getMutationState().revision();
				f.type(f.b, "Field.predecessors", rendered.replace("FS", "SS"));
				assertNull(f.sheet.getLastException());
				assertEquals(rev + 1, f.project.getMutationState().revision());
				assertEquals(Kind.SS, first.getDependencyKind());
				assertEquals(exact, first.getLag());
				assertNull(f.c.getSuccessorList().findRight(f.b));
				f.undo.undo();
				assertSame(first, f.edge());
				assertEquals(Kind.FS, first.getDependencyKind());
				assertEquals(exact, first.getLag());
				assertSame(second, f.c.getSuccessorList().findRight(f.b));
				assertEquals(exact, second.getLag());
				assertFalse(f.undo.canUndo());
				f.undo.redo();
				assertEquals(Kind.SS, first.getDependencyKind());
				assertEquals(exact, first.getLag());
				assertNull(f.c.getSuccessorList().findRight(f.b));
				assertFalse(f.undo.canRedo());
			}
		});
	}

	@Test
	void predecessorAliasIsANoopWithTheSameDirectedEdgeAndNoUndo() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				f.type(f.b, "Field.predecessors", Long.toString(f.a.getId()));
				assertNull(f.sheet.getLastException());
				Dependency original = f.edge();
				assertNotNull(original);
				assertEquals(Kind.FS, original.getDependencyKind());
				assertEquals(0L, original.getLag());
				assertEquals(TaskCommandResult.Status.CHANGED, f.outcome.get());
				assertTrue(f.undo.canUndo());
				f.undo.undo();
				assertNull(f.edge());
				assertFalse(f.undo.canUndo());
				f.undo.redo();
				assertNotNull(f.edge());
				original = f.edge();
				f.undo.clear();
				long revision = f.project.getMutationState().revision();
				var dirty = f.project.captureDirtyState();

				f.type(f.b, "Field.predecessors", f.a.getId() + "FS");
				assertNull(f.sheet.getLastException());
				assertEquals(TaskCommandResult.Status.NO_CHANGE, f.outcome.get());
				assertSame(original, f.edge());
				assertEquals(0L, original.getLag());
				assertEquals(revision, f.project.getMutationState().revision());
				assertEquals(dirty, f.project.captureDirtyState());
				assertFalse(f.undo.canUndo());

				assertEquals(TaskCommandResult.Status.NO_CHANGE, f.explicit(f.a, f.b).status());
				assertEquals(revision, f.project.getMutationState().revision());
			}
		});
	}

	@Test
	void circularInputPreservesTheExistingEdgesAndRevision() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				f.type(f.b, "Field.predecessors", Long.toString(f.a.getId()));
				assertNull(f.sheet.getLastException());
				Dependency original = f.edge();
				assertNotNull(original);
				f.undo.clear();
				long revision = f.project.getMutationState().revision();
				var dirty = f.project.captureDirtyState();
				f.type(f.a, "Field.predecessors", Long.toString(f.b.getId()));
				assertInstanceOf(FieldParseException.class, f.sheet.getLastException());
				assertNull(f.a.getPredecessorList().findLeft(f.b));
				assertSame(original, f.edge());
				assertEquals(revision, f.project.getMutationState().revision());
				assertEquals(dirty, f.project.captureDirtyState());
				assertFalse(f.undo.canUndo());
				assertThrows(InvalidAssociationException.class, () -> f.explicit(f.b, f.a));
				assertEquals(revision, f.project.getMutationState().revision());

			}
		});
	}

	@Test
	void malformedInputPreservesTheExistingEdgesAndRevision() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				f.type(f.b, "Field.predecessors", Long.toString(f.a.getId()));
				assertNull(f.sheet.getLastException());
				Dependency original = f.edge();
				assertNotNull(original);
				f.undo.clear();
				long revision = f.project.getMutationState().revision();
				var dirty = f.project.captureDirtyState();
				f.type(f.b, "Field.predecessors", "not a task");
				assertInstanceOf(FieldParseException.class, f.sheet.getLastException());
				assertSame(original, f.edge());
				assertEquals(revision, f.project.getMutationState().revision());
				assertEquals(dirty, f.project.captureDirtyState());
				assertFalse(f.undo.canUndo());
			}
		});
	}

	@Test
	void localizedListSeparatorKeepsOrderedTypedLinksAndExactRawLag() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				f.type(f.b, "Field.predecessors", f.a.getId() + "FS-1d;" + f.c.getId() + "SS");
				assertNull(f.sheet.getLastException());
				Dependency first = f.edge();
				Dependency second = (Dependency)f.b.getPredecessorList().findLeft(f.c);
				assertNotNull(first);
				assertNotNull(second);
				long lag = Duration.getInstance(-1, TimeUnit.DAYS, f.project.getDurationDefaults());
				assertEquals(lag, first.getLag());
				assertEquals(Kind.SS, second.getDependencyKind());
				var list = f.b.getPredecessorList().stream().toList();
				f.undo.clear();
				long revision = f.project.getMutationState().revision();
				f.type(f.b, "Field.predecessors", f.a.getId() + "FS-1d，" + f.c.getId() + "SS");
				assertNull(f.sheet.getLastException());
				assertEquals(TaskCommandResult.Status.NO_CHANGE, f.outcome.get());
				assertSame(first, f.edge());
				assertSame(second, f.b.getPredecessorList().findLeft(f.c));
				assertEquals(list, f.b.getPredecessorList().stream().toList());
				assertEquals(lag, first.getLag());
				assertEquals(revision, f.project.getMutationState().revision());
				assertFalse(f.undo.canUndo());
			}
		});
	}

	@Test
	void successorEditKeepsExactTypedLagAndRetainsOneUndoForAChange() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				assertTrue(f.sheet.insertColumn(f.sheet.getFieldArray().size(), Configuration.getFieldFromId("Field.successors")));
				f.type(f.a, "Field.successors", Long.toString(f.b.getId()));
				assertNull(f.sheet.getLastException());
				assertNotNull(f.edge());
				f.undo.clear();
				long revision = f.project.getMutationState().revision();
				f.type(f.a, "Field.successors", f.b.getId() + "FS");
				assertEquals(TaskCommandResult.Status.NO_CHANGE, f.outcome.get());
				assertEquals(revision, f.project.getMutationState().revision());
				assertFalse(f.undo.canUndo());

				f.type(f.a, "Field.successors", f.b.getId() + "SS-1d");
				assertNull(f.sheet.getLastException());
				assertEquals(TaskCommandResult.Status.CHANGED, f.outcome.get());
				Dependency typed = f.edge();
				assertNotNull(typed);
				assertEquals(Kind.SS, typed.getDependencyKind());
				long lag = Duration.getInstance(-1, TimeUnit.DAYS, f.project.getDurationDefaults());
				assertEquals(lag, typed.getLag());
				assertEquals(-6L * 3_600_000L, Duration.millis(typed.getLag()));
				assertEquals(revision + 1, f.project.getMutationState().revision());
				f.undo.undo();
				assertEquals(Kind.FS, f.edge().getDependencyKind());
				assertEquals(0L, f.edge().getLag());
				assertFalse(f.undo.canUndo());
				f.undo.redo();
				assertEquals(Kind.SS, f.edge().getDependencyKind());
				assertEquals(lag, f.edge().getLag());
			}
		});
	}

	@Test
	void predecessorHistoryRestoresExactRawLagsForBothEdgesInOneStep() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				long firstOld = Duration.getInstance(-7.99845, TimeUnit.HOURS, f.project.getDurationDefaults());
				long secondOld = Duration.getInstance(1.23456, TimeUnit.HOURS, f.project.getDurationDefaults());
				Dependency first = DependencyService.getInstance().newDependency(f.a, f.b, Kind.FS, firstOld, f);
				Dependency second = DependencyService.getInstance().newDependency(f.c, f.b, Kind.SS, secondOld, f);
				assertTrue(f.b.previewTaskTableDependencyList(f.b.getPredecessors(), true).stream()
					.anyMatch(value -> ((Dependency) value).getLag() != (value.getLeft() == f.a ? firstOld : secondOld)),
					"fixture must actually lose precision if history uses the display");
				f.undo.clear();
				long beforeRevision = f.project.getMutationState().revision();
				f.type(f.b, "Field.predecessors", f.a.getId() + "SS-2h;" + f.c.getId() + "FF+3h");
				assertNull(f.sheet.getLastException());
				assertEquals(TaskCommandResult.Status.CHANGED, f.outcome.get());
				long firstNew = Duration.getInstance(-2, TimeUnit.HOURS, f.project.getDurationDefaults());
				long secondNew = Duration.getInstance(3, TimeUnit.HOURS, f.project.getDurationDefaults());
				assertEquals(firstNew, first.getLag());
				assertEquals(secondNew, second.getLag());
				assertEquals(beforeRevision + 1, f.project.getMutationState().revision());
				f.undo.undo();
				assertEquals(firstOld, first.getLag(), "history must restore the original 1.620 seconds hidden by display rounding");
				assertEquals(secondOld, second.getLag());
				assertEquals(Kind.FS, first.getDependencyKind());
				assertEquals(Kind.SS, second.getDependencyKind());
				assertSame(first, f.edge());
				assertSame(second, f.c.getSuccessorList().findRight(f.b));
				assertEquals(beforeRevision + 2, f.project.getMutationState().revision());
				assertFalse(f.undo.canUndo());
				f.undo.redo();
				assertEquals(firstNew, first.getLag());
				assertEquals(secondNew, second.getLag());
				assertEquals(Kind.SS, first.getDependencyKind());
				assertEquals(Kind.FF, second.getDependencyKind());
				assertEquals(beforeRevision + 3, f.project.getMutationState().revision());
				assertFalse(f.undo.canRedo());
			}
		});
	}

	@Test
	void successorUndoRedoUsesCommittedRawLagRatherThanReparsingWithCurrentHoursPerDay() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				assertTrue(f.sheet.insertColumn(f.sheet.getFieldArray().size(), Configuration.getFieldFromId("Field.successors")));
				long originalLag = Duration.getInstance(1, TimeUnit.HOURS, f.project.getDurationDefaults());
				Dependency edge = DependencyService.getInstance().newDependency(f.a, f.b, Kind.FS, originalLag, f);
				long disabledLag = Duration.getInstance(-7.99845, TimeUnit.HOURS, f.project.getDurationDefaults());
				Dependency disabled = DependencyService.getInstance().newDependency(f.c, f.b, Kind.FF, disabledLag, f);
				disabled.setDisabled(true);
				f.undo.clear();
				long initialRevision = f.project.getMutationState().revision();
				f.type(f.a, "Field.successors", f.a.getSuccessors());
				assertEquals(TaskCommandResult.Status.NO_CHANGE, f.outcome.get());
				assertEquals(initialRevision, f.project.getMutationState().revision());
				assertFalse(f.undo.canUndo());
				long committedLag = Duration.getInstance(-1, TimeUnit.DAYS, f.project.getDurationDefaults());
				f.type(f.a, "Field.successors", f.b.getId() + "SS-1d");
				assertNull(f.sheet.getLastException());
				assertEquals(committedLag, edge.getLag());
				assertEquals(Kind.SS, edge.getDependencyKind());
				f.undo.undo();
				assertEquals(originalLag, edge.getLag());
				assertEquals(Kind.FS, edge.getDependencyKind());
				f.project.setDurationDefaults(new DurationDefaults(480, 2400, 20, TimeUnit.HOURS, TimeUnit.HOURS));
				assertTrue(committedLag != Duration.getInstance(-1, TimeUnit.DAYS, f.project.getDurationDefaults()));
				f.undo.redo();
				assertSame(edge, f.edge());
				assertEquals(committedLag, edge.getLag(), "redo restores the raw value that was committed");
				assertEquals(Kind.SS, edge.getDependencyKind());
				assertFalse(f.undo.canRedo());
				assertSame(disabled, f.b.getPredecessorList().findLeft(f.c));
				assertTrue(disabled.isDisabled());
				assertEquals(Kind.FF, disabled.getDependencyKind());
				assertEquals(disabledLag, disabled.getLag());
			}
		});
	}

	@Test
	void stalePrecisionUndoDoesNotMoveHistoryOrRevisionAndCanBeRetried() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				var service = DependencyService.getInstance();
				long original = Duration.getInstance(-1, TimeUnit.HOURS, f.project.getDurationDefaults());
				Dependency edge = service.newDependency(f.a, f.b, Kind.FS, original, f);
				f.undo.clear();
				String priorName = f.c.getName();
				f.type(f.c, "Field.name", "Unrelated earlier step");
				assertEquals("Unrelated earlier step", f.c.getName());
				f.type(f.b, "Field.predecessors", f.a.getId() + "SS-7.99845h");
				assertNull(f.sheet.getLastException());
				long committed = edge.getLag();
				long different = Duration.getInstance(-7.99840, TimeUnit.HOURS, f.project.getDurationDefaults());
				assertTrue(different != committed);
				String displayed = f.b.getPredecessors();
				service.setFields(edge, different, Kind.SS, null); // external update without a new Undo entry
				assertEquals(displayed, f.b.getPredecessors());
				assertTrue(f.undo.canUndo());
				prepareCleanReplayBaseline(f);
				assertRefusedWithoutHistoryMutation(f, f.undo::undo, edge, different, Kind.SS);
				assertEquals("Unrelated earlier step", f.c.getName(), "must not skip to an older history item");
				service.setFields(edge, committed, Kind.SS, null);
				long retriedRevision = f.project.getMutationState().revision();
				f.undo.undo();
				assertEquals(original, edge.getLag());
				assertEquals(Kind.FS, edge.getDependencyKind());
				assertEquals(retriedRevision + 1, f.project.getMutationState().revision());
				assertTrue(f.undo.canRedo());
				f.undo.undo();
				assertEquals(priorName, f.c.getName());
				assertEquals(original, edge.getLag());
			}
		});
	}

	@Test
	void readOnlyRedoDoesNotMoveHistoryOrRevisionAndCanBeRetried() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				long original = Duration.getInstance(-7.99845, TimeUnit.HOURS, f.project.getDurationDefaults());
				Dependency edge = DependencyService.getInstance().newDependency(f.a, f.b, Kind.FS, original, f);
				f.undo.clear();
				f.type(f.b, "Field.predecessors", f.a.getId() + "SS-2h");
				assertNull(f.sheet.getLastException());
				long committed = edge.getLag();
				f.undo.undo();
				assertEquals(original, edge.getLag());
				assertTrue(f.undo.canRedo());
				prepareCleanReplayBaseline(f);
				f.project.setReadOnly(true);
				assertRefusedWithoutHistoryMutation(f, f.undo::redo, edge, original, Kind.FS);
				f.project.setReadOnly(false);
				long retriedRevision = f.project.getMutationState().revision();
				f.undo.redo();
				assertEquals(committed, edge.getLag());
				assertEquals(Kind.SS, edge.getDependencyKind());
				assertEquals(retriedRevision + 1, f.project.getMutationState().revision());
				assertTrue(f.undo.canUndo());
			}
		});
	}

	private record ReplayState(long revision, Project.DirtyState dirty, java.util.Date modified,
			boolean undo, boolean redo, String undoName, String redoName) {
		static ReplayState capture(Fixture f) {
			return new ReplayState(f.project.getMutationState().revision(), f.project.captureDirtyState(),
					f.project.getLastModificationDate(), f.undo.canUndo(), f.undo.canRedo(), f.undo.getUndoName(), f.undo.getRedoName());
		}
	}

	private static void prepareCleanReplayBaseline(Fixture f) {
		f.project.markSaved();
		f.project.setLastModificationDate(new java.util.Date(1_234_567L));
	}

	private static void assertRefusedWithoutHistoryMutation(Fixture f, Runnable action, Dependency edge,
			long lag, Kind kind) {
		ReplayState before = ReplayState.capture(f);
		RuntimeException failure = null;
		try { action.run(); } catch (RuntimeException thrown) { failure = thrown; }
		assertEquals(lag, edge.getLag());
		assertEquals(kind, edge.getDependencyKind());
		assertSame(edge, f.edge());
		assertEquals(before, ReplayState.capture(f), "refusal must preserve history cursor, revision, dirty and modification state");
		assertNull(failure, "the rejected history step is an ordinary no-op, not an uncaught Swing action error");
	}

	@Test
	void staleOpenEditorCannotReplaceAnExactLagThatChangedBehindItsUnchangedDisplay() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				long before = Duration.getInstance(-7.99840, TimeUnit.HOURS, f.project.getDurationDefaults());
				long after = Duration.getInstance(-7.99845, TimeUnit.HOURS, f.project.getDurationDefaults());
				assertTrue(before != after);
				Dependency initial = DependencyService.getInstance().newDependency(f.a, f.b, Kind.FS, before, f);
				String display = f.b.getPredecessors();
				JTextField editor = f.open(f.b, "Field.predecessors");
				DependencyService.getInstance().setFields(initial, after, Kind.FS, f);
				assertEquals(display, f.b.getPredecessors(), "both raw values really have the same rendered text");
				assertTrue(f.sheet.isEditing());
				f.undo.clear();
				long revision = f.project.getMutationState().revision();

				editor.setText(f.a.getId() + "SS-2h");
				f.sheet.getCellEditor().stopCellEditing();
				assertNotNull(f.sheet.getLastException());
				assertEquals(TaskCommandResult.Status.STALE_VALUE, f.outcome.get());
				assertSame(initial, f.edge());
				assertEquals(Kind.FS, initial.getDependencyKind());
				assertEquals(after, initial.getLag());
				assertEquals(revision, f.project.getMutationState().revision());
				assertFalse(f.undo.canUndo());
			}
		});
	}

	@Test
	void aLateNotificationFromACancelledEditorCannotCommitTheActiveDependencyCell() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				f.open(f.c, "Field.name");
				var discarded = eventSource(f.sheet.getCellEditor());
				f.sheet.getCellEditor().cancelCellEditing();
				assertFalse(f.sheet.isEditing());
				var active = f.open(f.b, "Field.predecessors");
				var activeEditor = f.sheet.getCellEditor();
				assertNotSame(eventSource(activeEditor), discarded);
				active.setText(f.a.getId() + "SS-1d");
				long revision = f.project.getMutationState().revision();

				// Deterministically deliver an old editor's notification to the real JTable listener.
				f.sheet.editingStopped(new ChangeEvent(discarded));

				assertSame(activeEditor, f.sheet.getCellEditor());
				assertNull(f.edge());
				assertNull(f.outcome.get());
				assertEquals(revision, f.project.getMutationState().revision());
				assertFalse(f.undo.canUndo());

				activeEditor.stopCellEditing();
				assertNull(f.sheet.getLastException());
				assertEquals(TaskCommandResult.Status.CHANGED, f.outcome.get());
				assertEquals(Kind.SS, f.edge().getDependencyKind());
				assertEquals(revision + 1, f.project.getMutationState().revision());
				assertTrue(f.undo.canUndo());
			}
		});
	}

	@Test
	void staleProjectionCannotWriteToAnExactNodeNoLongerAttachedToTheOutline() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				int row = f.row(f.b);
				var target = f.model.getNodeForDisplayRow(row);
				var active = f.open(f.b, "Field.predecessors");
				// Silent removal exercises the window between an outline change and a projection refresh.
				f.project.getTaskModel().remove(target, NodeModel.SILENT);
				assertNull(target.getParent());
				assertSame(target, f.model.getNodeForDisplayRow(row));
				assertSame(f.project, f.b.getOwningProject());
				assertTrue(f.sheet.isEditing());
				long revision = f.project.getMutationState().revision();
				f.undo.clear();

				active.setText(f.a.getId() + "SS");
				f.sheet.getCellEditor().stopCellEditing();

				assertEquals(TaskCommandResult.Status.STALE_PROJECTION, f.outcome.get());
				assertNotNull(f.sheet.getLastException());
				assertNull(f.edge());
				assertEquals(revision, f.project.getMutationState().revision());
				assertFalse(f.undo.canUndo());
			}
		});
	}

	@Test
	void cancellingAndOpeningAgainCapturesTheNewLagInsteadOfAnOldEditorDraft() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				long previous = Duration.getInstance(-1, TimeUnit.HOURS, f.project.getDurationDefaults());
				long current = Duration.getInstance(-2, TimeUnit.HOURS, f.project.getDurationDefaults());
				Dependency edge = DependencyService.getInstance().newDependency(f.a, f.b, Kind.FS, previous, f);
				f.open(f.b, "Field.predecessors");
				DependencyService.getInstance().setFields(edge, current, Kind.FS, f);
				assertTrue(f.sheet.isEditing(), "normal cache notification reopens the existing cell");
				f.sheet.getCellEditor().cancelCellEditing(); // same JTable contract as Escape
				assertFalse(f.sheet.isEditing());
				f.undo.clear();
				long revision = f.project.getMutationState().revision();

				f.type(f.b, "Field.predecessors", f.a.getId() + "SS-2h");

				assertNull(f.sheet.getLastException());
				assertEquals(TaskCommandResult.Status.CHANGED, f.outcome.get());
				assertEquals(Kind.SS, f.edge().getDependencyKind());
				assertEquals(revision + 1, f.project.getMutationState().revision());
				f.undo.undo();
				assertEquals(Kind.FS, f.edge().getDependencyKind());
				assertEquals(current, f.edge().getLag());
				assertFalse(f.undo.canUndo());
			}
		});
	}

	private static Object eventSource(TableCellEditor editor) {
		return editor instanceof SpreadSheetCellEditorAdapter adapter ? adapter.getDelegate() : editor;
	}

	@Test
	void aDirectModelWriteStillUsesTheOriginalNonEditorRoute() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				f.type(f.b, "Field.predecessors", Long.toString(f.a.getId()));
				f.undo.clear();
				long revision = f.project.getMutationState().revision();
				// Clipboard/multi-cell callers are not re-routed through the active-cell specialization.
				f.model.setValueAt(f.a.getId() + "FS", f.row(f.b), f.column("Field.predecessors"));
				assertNotNull(f.edge());
				assertEquals(TaskCommandResult.Status.CHANGED, f.outcome.get());
				assertEquals(revision + 1, f.project.getMutationState().revision());
				assertTrue(f.undo.canUndo());
			}
		});
	}

	@Test
	void currentMpoKeepsTheRepresentableLagAfterOrdinaryPredecessorCellEdits() throws Exception {
		var initial = new AtomicReference<byte[]>();
		edt(() -> {
			try (Fixture original = new Fixture()) {
				original.project.setDurationDefaults(DurationDefaults.PRODUCT_DEFAULTS);
				original.project.setStartDate(java.time.Instant.parse("2026-10-19T08:00:00Z").toEpochMilli());
				original.a.setName("C7 predecessor A");
				original.b.setName("C7 successor B");
				original.c.setName("C7 predecessor C");
				original.a.setDuration(40L * 3_600_000L);
				original.b.setDuration(405L * 60_000L);
				original.c.setDuration(8L * 3_600_000L);
				long originLag = Duration.getInstance(75D / 480D, TimeUnit.DAYS, original.project.getDurationDefaults());
				DependencyService.getInstance().newDependency(original.a, original.b, Kind.FS, originLag, original);
				original.project.recalculate();
				initial.set(writeCurrentMpo(original.project));
			}
		});
		Project opened = openThroughLocalMpoJob(initial.get());
		edt(() -> {
			try (Fixture f = new Fixture(opened)) {
				assertTrue(f.project.isLocal());
				assertTrue(f.project.isMaster());
				assertNotNull(TaskCommandGateway.captureDependencyCellEdit(
					f.model, f.row(f.b), f.column("Field.predecessors")), "the normal Open job must admit the ordinary local cell");
				var retained = f.edge();
				assertNotNull(retained);
				long lag = retained.getLag();
				assertEquals(4_500_000L, Duration.millis(lag));
				long originalFinish = f.b.getEnd();
				long originalStart = f.b.getStart();
				assertEquals(java.time.Instant.parse("2026-10-26T17:00:00Z").toEpochMilli(), originalFinish);
				assertEquals(java.time.Instant.parse("2026-10-26T09:15:00Z").toEpochMilli(), originalStart);
				f.undo.clear();
				f.open(f.b, "Field.predecessors");
				assertTrue(f.sheet.getCellEditor().stopCellEditing());
				assertNull(f.sheet.getLastException());
				assertEquals(lag, retained.getLag());
				assertFalse(f.undo.canUndo());

				String unchanged = f.b.getPredecessors();
				// Do not silently coalesce two spellings of the same endpoint.
				long revision = f.project.getMutationState().revision();
				f.type(f.b, "Field.predecessors", unchanged + ";" + f.a.getId());
				assertInstanceOf(FieldParseException.class, f.sheet.getLastException());
				assertSame(retained, f.edge());
				assertEquals(lag, retained.getLag());
				assertEquals(revision, f.project.getMutationState().revision());
				assertFalse(f.undo.canUndo());

				var editor = f.open(f.b, "Field.predecessors");
				assertEquals(unchanged, editor.getText());
				var rounded = (Dependency) f.b.previewTaskTableDependencyList(unchanged, true).getFirst();
				assertEquals(4_500_000L, Duration.millis(lag));
				assertEquals(4_492_800L, Duration.millis(rounded.getLag()), "the displayed value alone loses 7.2 seconds");
				editor.getDocument().insertString(unchanged.length(), ";" + f.c.getId(), null);
				assertTrue(f.sheet.getCellEditor().stopCellEditing());
				assertNull(f.sheet.getLastException());
				assertEquals(TaskCommandResult.Status.CHANGED, f.outcome.get());
				assertSame(retained, f.edge());
				assertEquals(lag, retained.getLag());
				assertMpoPredecessors(f.project, true, 4_500_000L, originalStart, originalFinish);

				f.undo.undo();
				assertNull(f.b.getPredecessorList().findLeft(f.c));
				assertEquals(lag, retained.getLag());
				assertFalse(f.undo.canUndo());
				f.undo.redo();
				assertNotNull(f.b.getPredecessorList().findLeft(f.c));
				assertEquals(lag, retained.getLag());
				assertFalse(f.undo.canRedo());

				f.type(f.b, "Field.predecessors", unchanged);
				assertNull(f.sheet.getLastException());
				assertEquals(TaskCommandResult.Status.CHANGED, f.outcome.get());
				assertSame(retained, f.edge());
				assertEquals(lag, retained.getLag(), "deleting the other link must not reparse the retained lag");
				assertNull(f.b.getPredecessorList().findLeft(f.c));
				assertMpoPredecessors(f.project, false, 4_500_000L, originalStart, originalFinish);
				f.undo.undo();
				assertNotNull(f.b.getPredecessorList().findLeft(f.c));
				assertEquals(lag, retained.getLag());

				// An explicitly different lag must be honored while the second link is deleted.
				f.type(f.b, "Field.predecessors", f.a.getId() + "FS+0.25d");
				assertNull(f.sheet.getLastException());
				assertEquals(TaskCommandResult.Status.CHANGED, f.outcome.get());
				assertSame(retained, f.edge());
				assertEquals(7_200_000L, Duration.millis(retained.getLag()));
				assertNull(f.b.getPredecessorList().findLeft(f.c));
				f.project.recalculate();
				long changedStart = f.b.getStart();
				long changedFinish = f.b.getEnd();
				assertTrue(changedFinish > originalFinish);
				assertMpoPredecessors(f.project, false, 7_200_000L, changedStart, changedFinish);

				f.undo.undo();
				assertEquals(lag, retained.getLag());
				assertNotNull(f.b.getPredecessorList().findLeft(f.c));
				assertMpoPredecessors(f.project, true, 4_500_000L, originalStart, originalFinish);
				f.undo.redo();
				assertEquals(7_200_000L, Duration.millis(retained.getLag()));
				assertNull(f.b.getPredecessorList().findLeft(f.c));
				assertMpoPredecessors(f.project, false, 7_200_000L, changedStart, changedFinish);
			}
		});
	}

	private static void assertMpoPredecessors(Project project, boolean hasC, long lag, long start, long finish)
			throws Exception {
		Project reopened = roundTripCurrentMpo(project);
		try {
			Task a = c7Task(reopened, "C7 predecessor A");
			Task b = c7Task(reopened, "C7 successor B");
			Task c = c7Task(reopened, "C7 predecessor C");
			for (boolean recalculate : new boolean[] { false, true }) {
				if (recalculate) reopened.recalculate();
				var retained = (Dependency) b.getPredecessorList().findLeft(a);
				assertNotNull(retained);
				assertSame(retained, a.getSuccessorList().findRight(b));
				assertEquals(Kind.FS, retained.getDependencyKind());
				assertEquals(lag, Duration.millis(retained.getLag()), "assert an exactly representable native lag; do not test #2114");
				assertEquals(hasC, b.getPredecessorList().findLeft(c) != null);
				assertEquals(hasC ? 2 : 1, b.getPredecessorList().size());
				assertEquals(start, b.getStart());
				assertEquals(finish, b.getEnd());
			}
		} finally {
			reopened.dispose();
		}
	}

	private static byte[] writeCurrentMpo(Project project) throws Exception {
		var bytes = new java.io.ByteArrayOutputStream();
		assertTrue(new com.microproject.exchange.MpoFileImporter().saveProject(project, bytes));
		return bytes.toByteArray();
	}

	private static Project openThroughLocalMpoJob(byte[] bytes) throws Exception {
		var options = new com.microproject.session.LoadOptions();
		options.setLocal(true);
		options.setFileName("isolated-c7-round-trip.mpo");
		options.setFileInputStream(new java.io.ByteArrayInputStream(bytes));
		var local = new com.microproject.session.LocalSession();
		local.setJobQueue(new com.microproject.job.JobQueue("c7-local-mpo-open", false));
		var job = local.getLoadProjectJob(options);
		job.addSync();
		job.execute();
		return assertInstanceOf(Project.class, job.waitResult());
	}

	private static Project roundTripCurrentMpo(Project project) throws Exception {
		var importer = new com.microproject.exchange.MpoFileImporter();
		importer.setProjectFactory(com.microproject.model.task.ProjectFactory.getInstance());
		return importer.loadProject(new java.io.ByteArrayInputStream(writeCurrentMpo(project)));
	}

	private static NormalTask c7Task(Project project, String name) {
		return (NormalTask) project.getTaskList().stream().filter(task -> name.equals(task.getName())).findFirst().orElseThrow();
	}

	@Test
	void sameNamedTasksAreFilteredByWbsAndOnlyTheChosenIdIsLinkedWithNoModelChangeUntilCommit() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				f.a.setName("Design");
				f.b.setName("Design");
				f.c.setName("Follower");
				f.a.setWbs("1.1");
				f.b.setWbs("2.4");
				f.cache.update();
				f.undo.clear();
				long revision = f.project.getMutationState().revision();
				JTextField field = f.open(f.c, "Field.predecessors");
				var support = DependencySuggestionSupport.of(field);
				assertNotNull(support);
				field.setText("Design");
				support.refresh();
				assertEquals(List.of(f.a.getId(), f.b.getId()), support.candidates().stream().map(DependencySuggestionSupport.Candidate::id).toList());
				assertNotEquals(support.candidates().get(0).wbs(), support.candidates().get(1).wbs());
				assertTrue(support.candidates().get(1).label().contains("2.4"), "ID, WBS and name are all shown");
				// A WBS fragment narrows the same list down to the intended task.
				field.setText("2.4");
				support.refresh();
				assertEquals(List.of(f.b.getId()), support.candidates().stream().map(DependencySuggestionSupport.Candidate::id).toList());
				assertTrue(support.candidates().stream().noneMatch(candidate -> candidate.id() == f.c.getId()), "the row's own task is never offered");
				field.setText("Design");
				support.refresh();
				assertTrue(press(field, java.awt.event.KeyEvent.VK_DOWN));
				assertTrue(press(field, java.awt.event.KeyEvent.VK_DOWN));
				assertEquals(1, support.selectedIndex());
				assertEquals("Design", field.getText(), "navigating the list does not touch the text");
				assertTrue(press(field, java.awt.event.KeyEvent.VK_ENTER));
				assertEquals(Long.toString(f.b.getId()), field.getText());
				assertFalse(support.isOpen());
				assertNull(f.b.getSuccessorList().findRight(f.c));
				assertEquals(revision, f.project.getMutationState().revision());
				assertFalse(f.undo.canUndo());
				assertTrue(press(field, java.awt.event.KeyEvent.VK_ENTER)); // the editor's own Enter commits
				assertFalse(sheetEditing(f));
				assertNull(f.sheet.getLastException());
				assertNotNull(f.b.getSuccessorList().findRight(f.c));
				assertNull(f.a.getSuccessorList().findRight(f.c));
				f.undo.undo();
				assertNull(f.b.getSuccessorList().findRight(f.c));
				assertFalse(f.undo.canUndo());
				f.undo.redo();
				assertNotNull(f.b.getSuccessorList().findRight(f.c));
			}
		});
	}

	@Test
	void choosingACandidateReplacesOnlyTheItemAtTheCaretAndKeepsTypeLagAndOtherItems() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				f.a.setName("Design");
				f.b.setName("Build");
				f.c.setName("Follower");
				f.cache.update();
				f.undo.clear();
				JTextField field = f.open(f.c, "Field.predecessors");
				var support = DependencySuggestionSupport.of(field);
				field.setText(f.b.getId() + "FF;DesignSS+1d");
				field.setCaretPosition(field.getText().indexOf("Design") + 3);
				support.refresh();
				assertEquals(List.of(f.a.getId()), support.candidates().stream().map(DependencySuggestionSupport.Candidate::id).toList());
				assertTrue(press(field, java.awt.event.KeyEvent.VK_DOWN));
				assertTrue(press(field, java.awt.event.KeyEvent.VK_ENTER));
				assertEquals(f.b.getId() + "FF;" + f.a.getId() + "SS+1d", field.getText());
				f.sheet.getCellEditor().stopCellEditing();
				assertNull(f.sheet.getLastException());
				var first = f.c.getPredecessorList().findLeft(f.b);
				var second = f.c.getPredecessorList().findLeft(f.a);
				assertEquals(Kind.FF, ((Dependency) first).getDependencyKind());
				assertEquals(Kind.SS, ((Dependency) second).getDependencyKind());
				assertTrue(((Dependency) second).getLag() != 0L);
				f.undo.undo();
				assertNull(f.c.getPredecessorList().findLeft(f.b));
				assertNull(f.c.getPredecessorList().findLeft(f.a));
				assertFalse(f.undo.canUndo());
			}
		});
	}

	@Test
	void escapeClosesTheListFirstTabAndEnterWithoutSelectionAdoptNothingAndImeCompositionBlocksTheList() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				f.a.setName("Design");
				f.c.setName("Follower");
				f.cache.update();
				f.undo.clear();
				long revision = f.project.getMutationState().revision();
				JTextField field = f.open(f.c, "Field.predecessors");
				var support = DependencySuggestionSupport.of(field);
				field.setText("Des");
				support.refresh();
				assertTrue(support.isOpen());
				assertTrue(press(field, java.awt.event.KeyEvent.VK_ESCAPE));
				assertFalse(support.isOpen());
				assertEquals("Des", field.getText());
				assertFalse(press(field, java.awt.event.KeyEvent.VK_ESCAPE), "the second Esc is left to the editor's own cancel");
				assertTrue(sheetEditing(f));
				// A composition in progress never opens the list or applies a candidate.
				deliverComposition(field, 1);
				field.setText("Desi");
				support.refresh();
				assertFalse(support.isOpen());
				deliverComposition(field, 2);
				support.refresh();
				assertTrue(support.isOpen());
				deliverComposition(field, 1);
				assertTrue(press(field, java.awt.event.KeyEvent.VK_DOWN));
				assertTrue(press(field, java.awt.event.KeyEvent.VK_ENTER));
				assertEquals("Desi", field.getText());
				deliverComposition(field, 2);
				assertEquals(revision, f.project.getMutationState().revision());
				assertFalse(f.undo.canUndo());
				assertNull(f.a.getSuccessorList().findRight(f.c));
				// Plain typed ID input still commits through the existing route.
				field.setText(Long.toString(f.a.getId()));
				support.refresh();
				assertTrue(press(field, java.awt.event.KeyEvent.VK_ENTER));
				assertNull(f.sheet.getLastException());
				assertNotNull(f.a.getSuccessorList().findRight(f.c));
			}
		});
	}

	/** AWT listener-level coverage; the Windows Robot journey supplies the native composition. */
	private static void deliverComposition(JTextField field, int committed) {
		var event = new InputMethodEvent(field, InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
			new AttributedString("設計").getIterator(), committed, null, null);
		for (var listener : field.getInputMethodListeners()) listener.inputMethodTextChanged(event);
	}

	@Test
	void aCandidateThatWouldCloseACycleIsRejectedByTheExistingCommitAndLeavesTheModelAlone() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				f.a.setName("Design");
				f.b.setName("Build");
				f.cache.update();
				f.explicit(f.a, f.b);
				f.undo.clear();
				long revision = f.project.getMutationState().revision();
				JTextField field = f.open(f.a, "Field.predecessors");
				var support = DependencySuggestionSupport.of(field);
				field.setText("Build");
				support.refresh();
				assertTrue(press(field, java.awt.event.KeyEvent.VK_DOWN));
				assertTrue(press(field, java.awt.event.KeyEvent.VK_ENTER));
				assertEquals(Long.toString(f.b.getId()), field.getText());
				assertEquals(revision, f.project.getMutationState().revision());
				f.sheet.getCellEditor().stopCellEditing();
				assertInstanceOf(FieldParseException.class, f.sheet.getLastException());
				assertEquals(revision, f.project.getMutationState().revision());
				assertFalse(f.undo.canUndo());
			}
		});
	}

	@Test
	void aLinkChosenFromTheCandidateListSurvivesCurrentMpoSaveAndReload() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				f.a.setName("C7 predecessor A");
				f.b.setName("C7 successor B");
				f.c.setName("C7 predecessor C");
				f.cache.update();
				JTextField field = f.open(f.b, "Field.predecessors");
				var support = DependencySuggestionSupport.of(field);
				field.setText("predecessor A");
				support.refresh();
				assertEquals(1, support.candidates().size());
				assertTrue(press(field, java.awt.event.KeyEvent.VK_DOWN));
				assertTrue(press(field, java.awt.event.KeyEvent.VK_ENTER));
				assertTrue(press(field, java.awt.event.KeyEvent.VK_ENTER));
				assertNull(f.sheet.getLastException());
				Project reopened = roundTripCurrentMpo(f.project);
				try {
					Task a = c7Task(reopened, "C7 predecessor A");
					Task b = c7Task(reopened, "C7 successor B");
					Task c = c7Task(reopened, "C7 predecessor C");
					assertNotNull(b.getPredecessorList().findLeft(a));
					assertNull(b.getPredecessorList().findLeft(c));
					assertEquals(1, b.getPredecessorList().size());
				} finally {
					reopened.dispose();
				}
			}
		});
	}
	private static boolean press(JTextField field, int keyCode) {
		Object name = field.getInputMap(javax.swing.JComponent.WHEN_FOCUSED).get(javax.swing.KeyStroke.getKeyStroke(keyCode, 0));
		javax.swing.Action action = name == null ? null : field.getActionMap().get(name);
		if (action == null || !action.isEnabled()) return false;
		action.actionPerformed(new java.awt.event.ActionEvent(field, java.awt.event.ActionEvent.ACTION_PERFORMED, null));
		return true;
	}

	private static boolean sheetEditing(Fixture f) { return f.sheet.isEditing(); }
	private static void edt(Checked action) throws Exception {
		var failure = new AtomicReference<Exception>();
		SwingUtilities.invokeAndWait(() -> {
			try { action.run(); } catch (Exception exception) { failure.set(exception); }
		});
		if (failure.get() != null) throw failure.get();
	}

	@FunctionalInterface
	private interface Checked { void run() throws Exception; }

	private static JTextField textField(Component component) {
		if (component instanceof JTextField text) return text;
		if (component instanceof Container parent)
			for (Component child : parent.getComponents()) {
				JTextField found = textField(child);
				if (found != null) return found;
			}
		return null;
	}

	@Test
	void dependencyCommitDoesNotReopenItsEditorDuringSynchronousRefresh() throws Exception {
		edt(() -> {
			try (Fixture f = new Fixture()) {
				f.type(f.b, "Field.predecessors", Long.toString(f.a.getId()));
				assertNull(f.sheet.getLastException());
				assertNotNull(f.edge());
				assertEquals(0, f.sheet.restartsDuringCommit,
					"refresh must not restart the editor while its value is being committed");
			}
		});
	}

	private static final class TrackingSheet extends SpreadSheet {
		private boolean committing;
		private int restartsDuringCommit;
		@Override public void editingStopped(ChangeEvent event) {
			committing = true;
			try { super.editingStopped(event); } finally { committing = false; }
		}
		@Override public boolean editCellAt(int row, int column, java.util.EventObject event) {
			if (committing) restartsDuringCommit++;
			return super.editCellAt(row, column, event);
		}
	}
	private static final class Fixture implements AutoCloseable {
		final DataFactoryUndoController undo;
		final Project project;
		final NormalTask a, b, c;
		final NodeModelCache cache;
		final TrackingSheet sheet = new TrackingSheet();
		final SpreadSheetModel model;
		final AtomicReference<TaskCommandResult.Status> outcome = new AtomicReference<>();

		Fixture() { this(null); }

		Fixture(Project reopened) {
			if (reopened == null) {
				undo = new DataFactoryUndoController();
				ResourcePool pool = ResourcePool.createRourcePool("direct dependency editor", undo);
				pool.setLocal(true);
				project = Project.createProject(pool, undo);
				project.initialize(false, false);
				project.setDurationDefaults(new DurationDefaults(360, 1800, 20, TimeUnit.HOURS, TimeUnit.HOURS));
				a = project.createScriptedTask();
				b = project.createScriptedTask();
				c = project.createScriptedTask();
			} else {
				project = reopened;
				undo = project.getUndoController();
				a = c7Task(project, "C7 predecessor A");
				b = c7Task(project, "C7 successor B");
				c = c7Task(project, "C7 predecessor C");
			}
			cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "task-field-edit", null);
			cache.update();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.entry", true);
			model = (SpreadSheetModel)sheet.getModel();
			model.setTaskFieldEditOutcomeHandler(new SpreadSheetModel.TaskFieldEditOutcomeHandler() {
				@Override public SpreadSheetModel.TaskFieldEditOutcomeContext capture() {
					return new SpreadSheetModel.TaskFieldEditOutcomeContext(List.of());
				}
				@Override public void publish(TaskCommandResult result, Task task, SpreadSheetModel.TaskFieldEditOutcomeContext context) {
					outcome.set(result.status());
				}
			});
			undo.clear();
		}

		Dependency edge() { return (Dependency)b.getPredecessorList().findLeft(a); }

		TaskCommandResult explicit(Task from, Task to) throws InvalidAssociationException {
			return TaskCommandGateway.createExplicitDependency(cache,
				(GraphicNode)cache.getGraphicNode(project.getTaskModel().search(from)),
				(GraphicNode)cache.getGraphicNode(project.getTaskModel().search(to)), sheet, sheet);
		}

		void type(Task owner, String field, String text) {
			open(owner, field).setText(text);
			sheet.getCellEditor().stopCellEditing();
		}

		JTextField open(Task owner, String field) {
			assertTrue(SwingUtilities.isEventDispatchThread());
			outcome.set(null);
			assertTrue(sheet.editCellAt(sheet.convertRowIndexToView(row(owner)), sheet.convertColumnIndexToView(column(field))));
			JTextField loaded = textField(sheet.getEditorComponent());
			assertNotNull(loaded);
			return loaded;
		}

		int row(Task desired) {
			for (int i = 0; i < model.getRowCount(); i++)
				if (model.getNodeForDisplayRow(i).getImpl() == desired) return i;
			throw new AssertionError("missing fixture row");
		}

		int column(String name) {
			for (int i = 1; i < model.getColumnCount(); i++)
				if (model.getFieldInColumn(i).getId().equals(name)) return i;
			throw new AssertionError("missing fixture column " + name);
		}

		@Override public void close() { sheet.cleanUp(); project.dispose(); }
	}
}

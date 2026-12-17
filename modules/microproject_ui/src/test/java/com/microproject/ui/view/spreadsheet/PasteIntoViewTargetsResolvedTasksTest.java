/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.FieldDictionary;
import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.node.transform.filtering.ColumnValueFilter;
import com.microproject.node.transform.sorting.TaskSortSpec;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.common.transfer.NodeListTransferable;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

/**
 * Issue #2057: a cell paste writes to the tasks that were selected (or that the pasted block covers) when the
 * paste began. With a name sort or a name filter active, the first write moves or hides its row; the next
 * values must still reach the tasks they were resolved to, not whatever task now sits on the same row index.
 */
class PasteIntoViewTargetsResolvedTasksTest {
	private static final String NONE = "none";
	private static final String SORTED = "sorted";
	private static final String FILTERED = "filtered";

	private record Fixture(Project project, SpreadSheet sheet, NormalTask a, NormalTask b, NormalTask c, NormalTask hidden) {
		List<NormalTask> all() {
			return List.of(a, b, c, hidden);
		}

		List<String> names() {
			return all().stream().map(NormalTask::getName).toList();
		}
	}

	private static NormalTask createTask(Project project, String name) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		return task;
	}

	private static Fixture createFixture(String view) {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("paste-targets-" + view, undo), undo);
		project.initialize(false, false);
		project.setLocal(true);
		NormalTask a = createTask(project, "A");
		NormalTask b = createTask(project, "B");
		NormalTask c = createTask(project, "C");
		NormalTask hidden = createTask(project, "Hidden");
		Field nameField = FieldDictionary.getInstance().getFieldFromId("Field.name");
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "paste-targets-" + view,
			transformer -> {
				ViewTransformer transform = (ViewTransformer) transformer;
				if (SORTED.equals(view)) {
					transform.setTaskSortSpec(new TaskSortSpec(List.of(new TaskSortSpec.Key("Sorter.Name", false)), true));
				} else if (FILTERED.equals(view)) {
					ColumnValueFilter filter = new ColumnValueFilter(nameField);
					filter.setAcceptedValues(List.of("A", "B", "C"), false, false);
					transform.setHiddenFilter(filter);
				}
			});
		SpreadSheet sheet = new SpreadSheet();
		sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
		SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
			"Spreadsheet.Task.entry", true);
		cache.update();
		return new Fixture(project, sheet, a, b, c, hidden);
	}

	private static int nameColumn(SpreadSheet sheet) {
		for (int column = 0; column < sheet.getColumnCount(); column++)
			if (sheet.isNameFieldColumn(column))
				return column;
		throw new IllegalStateException("no name column");
	}

	/** The tasks shown in the first three view rows, in view order. */
	private static List<NormalTask> firstThreeShown(Fixture fixture) {
		SpreadSheetModel model = (SpreadSheetModel) fixture.sheet().getModel();
		List<NormalTask> shown = new ArrayList<>();
		for (int row = 0; row < 3; row++) {
			Node node = model.getNodeForDisplayRow(fixture.sheet().convertRowIndexToModel(row));
			shown.add(fixture.all().stream().filter(task -> task == node.getImpl()).findFirst().orElseThrow());
		}
		return shown;
	}

	/** Pasted names that move the written row to the end of a name sort, or out of the name filter. */
	private static String[] pastedNames(String view) {
		return FILTERED.equals(view) ? new String[] { "Z1", "Z2", "Z3" } : new String[] { "0a", "0b", "0c" };
	}

	private static void run(Runnable action) throws Exception {
		SwingUtilities.invokeAndWait(action);
	}

	/**
	 * Pastes a three-row name column over the first three shown rows and checks that exactly the tasks shown in
	 * those rows before the paste received the values, in order, and that one Undo restores them.
	 */
	@ParameterizedTest(name = "view={0}, route={1}")
	@CsvSource({ "none,anchor", "sorted,anchor", "filtered,anchor", "none,selection", "sorted,selection",
		"filtered,selection" })
	void pasteWritesTheTasksResolvedBeforeTheFirstWrite(String view, String route) throws Exception {
		var setup = new AtomicReference<Fixture>();
		run(() -> setup.set(createFixture(view)));
		Fixture fixture = setup.get();
		SpreadSheet sheet = fixture.sheet();
		var targets = new AtomicReference<List<NormalTask>>();
		var result = new AtomicReference<Boolean>();
		String[] names = pastedNames(view);
		String text = String.join("\n", names);
		List<String> before = fixture.names();
		var expected = new ArrayList<String>(before);
		run(() -> {
			targets.set(firstThreeShown(fixture));
			for (int i = 0; i < 3; i++)
				expected.set(fixture.all().indexOf(targets.get().get(i)), names[i]);
			int column = nameColumn(sheet);
			fixture.project().getUndoController().clear();
			if ("anchor".equals(route)) {
				result.set(NodeListTransferable.pasteString(text, sheet, 0, column));
			} else {
				sheet.setRowSelectionInterval(0, 2);
				sheet.setColumnSelectionInterval(column, column);
				result.set(NodeListTransferable.pasteString(text, sheet));
			}
		});

		assertTrue(result.get(), "the paste must succeed");
		assertEquals(expected, fixture.names(),
			"each pasted value must reach the task that was shown in its row when the paste began");
		assertTrue(fixture.project().getUndoController().canUndo());
		run(() -> fixture.project().getUndoController().undo());
		assertEquals(before, fixture.names(), "one Undo restores every pasted name");
		assertFalse(fixture.project().getUndoController().canUndo(), "the paste is one Undo unit");
	}

	private static int column(SpreadSheet sheet, String id) {
		var model = (SpreadSheetModel) sheet.getModel();
		for (int c = 0; c < sheet.getColumnCount(); c++)
			if (id.equals(model.getFieldInViewColumn(c).getId())) return c;
		throw new IllegalArgumentException(id);
	}

	@ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({"false,false", "true,false", "false,true", "true,true"})
	void failedFinalCalculationRestoresClipboardGraphAndUndo(boolean after, boolean multi) throws Exception {
		run(() -> {
			var f = createFixture(NONE);
			var project = f.project();
			var fail = new java.util.concurrent.atomic.AtomicBoolean();
			project.setInitialized(false);
			var cp = new com.microproject.schedule.criticalpath.CriticalPath(project) {
				@Override public synchronized void multipleTransaction(com.microproject.transaction.MultipleTransaction event) {
					if (!after && event.isFinalEnd() && fail.getAndSet(false))
						throw new IllegalStateException("Final calculation refused");
					super.multipleTransaction(event);
					// Also fail after the real calculation has moved the successor and project end.
					if (event.isFinalEnd() && fail.getAndSet(false))
						throw new IllegalStateException("Failed final calculation");
				}
			};
			cp.initialize(project);
			project.setInitialized(true);
			var a = f.a(); var b = f.b();
			a.setDuration(28_800_000L); b.setDuration(28_800_000L);
			if (multi) {
				try { a.setPredecessors(Long.toString(b.getId())); }
				catch (com.microproject.field.FieldParseException failure) { throw new AssertionError(failure); }
			}
			project.recalculate();
			var sheet = f.sheet();
			int name = column(sheet, "Field.name"), link = column(sheet, "Field.predecessors");
			sheet.setRowSelectionInterval(multi ? 0 : 1, 1);
			sheet.setColumnSelectionInterval(name, name);
			sheet.addColumnSelectionInterval(link, link);
			var undo = project.getUndoController();
			undo.clear();
			var events = new java.util.concurrent.atomic.AtomicInteger();
			project.addObjectListener(event -> events.incrementAndGet());
			project.addScheduleListener(event -> events.incrementAndGet());
			undo.getEditSupport().addEditListener(edit -> events.incrementAndGet());
			java.util.function.Supplier<List<?>> snapshot = () -> List.of(
				project.getMutationState().revision(), project.isDirty(), project.getStart(), project.getEnd(),
				cp.getCalculationStateCount(), cp.getEarliestStart(), cp.getLatestFinish(),
				f.all().stream().map(t -> List.of(t.getName(), t.getStart(), t.getEnd(), t.isDirty(),
					t.getEarlySchedule().getStart(), t.getLateSchedule().getFinish(), t.getCalculationStateCount(),
					List.copyOf(t.getPredecessorList()), List.copyOf(t.getSuccessorList()))).toList(),
				events.get(), undo.canUndo(), undo.canRedo());
			var before = snapshot.get();
			String clip = (multi ? "Reversed\t\n" : "") + "Renamed\t" + a.getId();
			fail.set(true);
			assertFalse(NodeListTransferable.pasteString(clip, sheet));
			assertFalse(fail.get());
			assertEquals(before, snapshot.get());
			assertTrue(NodeListTransferable.pasteString(clip, sheet));
			assertTrue(b.getStart() >= a.getEnd());
			var edge = b.getPredecessorList().getFirst();
			var pasted = snapshot.get();
			fail.set(true);
			org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, undo::undo);
			assertEquals(pasted, snapshot.get());
			org.junit.jupiter.api.Assertions.assertSame(edge, b.getPredecessorList().getFirst());
			undo.undo();
			assertEquals("B", b.getName());
			assertTrue(b.getPredecessorList().isEmpty());
			if (multi) {
				assertEquals("A", a.getName());
				assertTrue(a.getPredecessorList().findLeft(b) != null);
				assertTrue(a.getStart() >= b.getEnd());
			}
			var undone = snapshot.get();
			fail.set(true);
			org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, undo::redo);
			assertEquals(undone, snapshot.get());
			undo.redo();
			assertEquals("Renamed", b.getName());
			assertTrue(b.getStart() >= a.getEnd());
		});
	}

	@ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = {"suspended", "readOnly", "malformed", "cycle", "duplicate"})
	void refusesBeforeRenamingAndKeepsHistory(String reason) throws Exception {
		run(() -> {
			var f = createFixture(NONE);
			var project = f.project();
			var sheet = f.sheet();
			if (reason.equals("cycle")) {
				try { f.a().setPredecessors(String.valueOf(f.b().getId())); }
				catch (com.microproject.field.FieldParseException failure) { throw new AssertionError(failure); }
			}
			if (reason.equals("duplicate")) f.c().setUniqueId(f.a().getUniqueId());
			int transaction = reason.equals("suspended") ? project.fireMultipleTransaction(0,true) : -1;
			try {
				if (reason.equals("readOnly")) project.setReadOnly(true);
				var undo = project.getUndoController();
				undo.clear();
				long revision = project.getMutationState().revision();
				sheet.setRowSelectionInterval(1,1);
				sheet.setColumnSelectionInterval(column(sheet,"Field.name"),column(sheet,"Field.name"));
				sheet.addColumnSelectionInterval(column(sheet,"Field.predecessors"),column(sheet,"Field.predecessors"));
				String text = reason.equals("malformed") ? "not-a-task" : String.valueOf(f.a().getId());
				assertFalse(NodeListTransferable.pasteString("Renamed\t" + text, sheet));
				assertEquals("B",f.b().getName());
				assertTrue(f.b().getPredecessorList().isEmpty());
				assertEquals(revision,project.getMutationState().revision());
				assertFalse(undo.canUndo());
				assertFalse(undo.canRedo());
			} finally {
				if (reason.equals("suspended")) project.fireMultipleTransaction(transaction,false);
			}
		});
	}

	@ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = {"object", "schedule", "undo"})
	void observerFailureCannotRevertCommittedSchedule(String stage) throws Exception {
		run(() -> {
			var f = createFixture(NONE);
			var project = f.project();
			var sheet = f.sheet();
			f.a().setDuration(28_800_000L);
			f.b().setDuration(28_800_000L);
			project.recalculate();
			var undo = project.getUndoController();
			undo.clear();
			long revision = project.getMutationState().revision();
			var fired = new java.util.concurrent.atomic.AtomicBoolean();
			Runnable observer = () -> {
				if (!fired.getAndSet(true)) {
					assertEquals("Renamed",f.b().getName());
					assertTrue(f.b().getStart() >= f.a().getEnd());
					assertEquals(revision + 1,project.getMutationState().revision());
					throw new IllegalStateException("Post-commit observer");
				}
			};
			switch (stage) {
				case "object" -> project.addObjectListener(event -> observer.run());
				case "schedule" -> project.addScheduleListener(event -> observer.run());
				case "undo" -> undo.getEditSupport().addEditListener(event -> observer.run());
				default -> throw new AssertionError(stage);
			}
			sheet.setRowSelectionInterval(1,1);
			sheet.setColumnSelectionInterval(column(sheet,"Field.name"),column(sheet,"Field.name"));
			sheet.addColumnSelectionInterval(column(sheet,"Field.predecessors"),column(sheet,"Field.predecessors"));
			assertTrue(NodeListTransferable.pasteString("Renamed\t" + f.a().getId(),sheet));
			assertTrue(fired.get());
			assertTrue(undo.canUndo());
			undo.undo();
			assertEquals("B",f.b().getName());
			assertFalse(undo.canUndo());
			project.setReadOnly(true);
			undo.redo();
			assertEquals("B",f.b().getName());
			assertTrue(undo.canRedo());
			project.setReadOnly(false);
			undo.redo();
			assertEquals("Renamed",f.b().getName());
			assertTrue(f.b().getStart() >= f.a().getEnd());
		});
	}

	@ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {false,true})
	void multirowDependencyPasteUsesFinalGraph(boolean reverse) throws Exception {
		run(() -> {
			var f = createFixture(NONE);
			var sheet = f.sheet();
			var a = f.a();
			var b = f.b();
			if (reverse) try { b.setPredecessors(Long.toString(a.getId())); }
			catch (com.microproject.field.FieldParseException fail) { throw new AssertionError(fail); }
			sheet.setRowSelectionInterval(0,1);
			int name = column(sheet, "Field.name"), link = column(sheet, "Field.predecessors");
			sheet.setColumnSelectionInterval(name,name);
			sheet.addColumnSelectionInterval(link,link);
			var undo=f.project().getUndoController();
			undo.clear(); long revision=f.project().getMutationState().revision();
			boolean pasted=NodeListTransferable.pasteString("First\t"+b.getId()+"\nSecond\t"+(reverse?"":a.getId()),sheet);
			if (reverse) {
				assertTrue(pasted);
				assertEquals(revision + 1, f.project().getMutationState().revision());
				assertEquals("First",a.getName());assertEquals("Second",b.getName());
				assertTrue(a.getPredecessorList().findLeft(b)!=null);
				assertTrue(b.getPredecessorList().isEmpty());
				undo.undo();
				assertEquals("A",a.getName());assertEquals("B",b.getName());
				assertTrue(b.getPredecessorList().findLeft(a)!=null);
				assertFalse(undo.canUndo());
				undo.redo();
				assertEquals("First",a.getName());
				assertEquals("Second",b.getName());
				assertTrue(a.getPredecessorList().findLeft(b)!=null);
				assertTrue(b.getPredecessorList().isEmpty());
			} else {
				assertFalse(pasted);
				assertEquals("A",a.getName());assertEquals("B",b.getName());
				assertTrue(a.getPredecessorList().isEmpty());assertTrue(b.getPredecessorList().isEmpty());
				assertEquals(revision,f.project().getMutationState().revision());
				assertFalse(undo.canUndo());
			}
		});
	}

	@org.junit.jupiter.api.Test
	void sharedPeerRetainsOriginalOrderAcrossUndo() throws Exception {
		run(() -> {
			var f = createFixture(NONE);
			var sheet = f.sheet();
			try {
				for (var t : List.of(f.b(), f.hidden(), f.a()))
					t.setPredecessors(Long.toString(f.c().getId()));
			} catch (com.microproject.field.FieldParseException failure) { throw new AssertionError(failure); }
			var before = List.copyOf(f.c().getSuccessorList());
			var undo = f.project().getUndoController();
			undo.clear();
			sheet.setRowSelectionInterval(0, 1);
			int name = column(sheet, "Field.name"), link = column(sheet, "Field.predecessors");
			sheet.setColumnSelectionInterval(name, name);
			sheet.addColumnSelectionInterval(link, link);
			assertTrue(NodeListTransferable.pasteString("First\t\nSecond\t", sheet));
			assertEquals(1, f.c().getSuccessorList().size());
			undo.undo();
			assertEquals(before, List.copyOf(f.c().getSuccessorList()));
			undo.redo();
			assertEquals(1, f.c().getSuccessorList().size());
		});
	}
}

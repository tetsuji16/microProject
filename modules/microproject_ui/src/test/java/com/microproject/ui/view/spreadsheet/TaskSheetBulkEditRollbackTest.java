/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.configuration.Configuration;
import com.microproject.configuration.FieldDictionary;
import com.microproject.field.Field;
import com.microproject.field.FieldParseException;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.ui.view.views.SearchContext;
import com.microproject.undo.AllOrNothingEdit;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.view.configuration.SpreadSheetCategories;

/** #3361, #3389: a paste, fill, replace or clear that any cell refuses changes nothing in the project or its history. */
class TaskSheetBulkEditRollbackTest {
	private static final long HOUR = 3_600_000L;

	@ParameterizedTest
	@ValueSource(ints = {1, 2, 3})
	void aFillThatOneCellRefusesChangesNothing(int completedIndex) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = createChainedProject(undo, completedIndex);
		SpreadSheet sheet = createSheet(project, "fill-" + completedIndex,
			List.of("Field.id", "Field.name", "Field.complete"));
		List<NormalTask> tasks = tasks(project);
		History history = prepareEarlierEditAndUndo(sheet, project, undo, tasks.get(0));
		List<String> before = state(project);
		int[] rows = tasks.stream().mapToInt(task -> rowOf(sheet, task)).toArray();
		int nameColumn = column(sheet, "Field.name");
		int completeColumn = column(sheet, "Field.complete");

		try (Alerts alerts = new Alerts()) {
			edt(() -> {
				sheet.setRowSelectionInterval(rows[0], rows[0]);
				for (int i = 1; i < rows.length; i++)
					sheet.addRowSelectionInterval(rows[i], rows[i]);
				sheet.setColumnSelectionInterval(nameColumn, completeColumn);
				sheet.fillSelection(FillCommand.FillDirection.DOWN);
			});
			assertEquals(before, state(project), "values, actuals, dates and dependencies");
			history.assertUnchanged(undo);
			assertClean(project);
			assertTrue(alerts.errors.stream().anyMatch(
				error -> error.contains(Messages.getString("Message.clearCompleteNeedsProgress"))),
				"the refusal reason is shown: " + alerts.errors);
		}
	}

	@ParameterizedTest
	@ValueSource(ints = {0, 1, 2})
	void aClearThatOneCellRefusesChangesNothing(int completedIndex) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = createChainedProject(undo, completedIndex);
		SpreadSheet sheet = createSheet(project, "clear-" + completedIndex,
			List.of("Field.id", "Field.name", "Field.complete"));
		List<NormalTask> tasks = tasks(project);
		History history = prepareEarlierEditAndUndo(sheet, project, undo, tasks.get(3));
		List<String> before = state(project);
		int[] rows = tasks.subList(0, 3).stream().mapToInt(task -> rowOf(sheet, task)).toArray();
		int[] columns = { column(sheet, "Field.name"), column(sheet, "Field.complete") };

		try (Alerts alerts = new Alerts()) {
			boolean[] cleared = { true };
			edt(() -> cleared[0] = sheet.clearSelectedCellValues(rows, columns));
			assertFalse(cleared[0]);
			assertEquals(before, state(project), "values, actuals, dates and dependencies");
			history.assertUnchanged(undo);
			assertClean(project);
			assertTrue(alerts.errors.stream().anyMatch(
				error -> error.contains(Messages.getString("Message.clearCompleteNeedsProgress"))),
				"the refusal reason is shown: " + alerts.errors);
		}
	}

	@ParameterizedTest
	@ValueSource(ints = {0, 1, 2})
	void aReplaceThatOneCellRefusesChangesNothing(int refusedTarget) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = createStarProject(undo);
		SpreadSheet sheet = createSheet(project, "replace-" + refusedTarget,
			List.of("Field.id", "Field.name", "Field.predecessors"));
		List<NormalTask> tasks = tasks(project);
		List<NormalTask> targets = List.of(tasks.get(1), tasks.get(2), tasks.get(3));
		long sourceId = tasks.get(0).getId();
		String replacement = Long.toString(targets.get(refusedTarget).getId());
		Field predecessors = Configuration.getFieldFromId("Field.predecessors");
		History history = prepareEarlierEditAndUndo(sheet, project, undo, tasks.get(0));
		List<String> before = state(project);

		try (Alerts alerts = new Alerts()) {
			int[] replaced = { -1 };
			edt(() -> {
				SearchContext context = new SearchContext() { };
				context.setField(predecessors);
				context.setSearchValue(Long.toString(sourceId));
				replaced[0] = sheet.replace(context, replacement, true);
			});
			assertEquals(0, replaced[0]);
			assertEquals(before, state(project), "values, actuals, dates and dependencies");
			history.assertUnchanged(undo);
			assertClean(project);
			assertTrue(alerts.errors.stream().anyMatch(error -> error.contains(Messages.getString("Message.cannotLinkToSummary"))
				|| error.contains(Messages.getString("Message.cantLinkToSelf"))),
				"the refusal reason is shown: " + alerts.errors);
		}
	}

	/** #3361: the text of every cell can be read, but clearing Complete on finished work is refused. */
	@ParameterizedTest(name = "aPasteThatOneCellRefusesChangesNothing[{index}] {arguments}")
	@CsvSource({"0,false", "1,false", "2,false", "3,false", "0,true", "2,true"})
	void aPasteThatOneCellRefusesChangesNothing(int completedIndex, boolean menuPaste) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = createChainedProject(undo, completedIndex);
		SpreadSheet sheet = createSheet(project, "paste-" + completedIndex + menuPaste,
			List.of("Field.id", "Field.name", "Field.duration", "Field.complete"));
		List<NormalTask> tasks = tasks(project);
		History history = prepareEarlierEditAndUndo(sheet, project, undo, tasks.get(0));
		List<String> before = state(project);
		long revision = project.getMutationState().revision();
		int[] rows = tasks.stream().mapToInt(task -> rowOf(sheet, task)).toArray();
		String text = java.util.stream.IntStream.range(0, tasks.size())
			.mapToObj(i -> "Pasted " + i + "\t" + (i == completedIndex ? "1 day\tNo" : "2 days\tYes"))
			.collect(java.util.stream.Collectors.joining("\n"));
		int[] announced = { 0 };
		project.addObjectListener(event -> announced[0]++);
		project.addScheduleListener(event -> announced[0]++);

		try (Alerts alerts = new Alerts()) {
			boolean[] pasted = { true };
			int[][] selection = new int[2][];
			edt(() -> {
				select(sheet, rows, column(sheet, "Field.name"), column(sheet, "Field.complete"));
				selection[0] = sheet.getSelectedRows();
				pasted[0] = paste(sheet, text, menuPaste);
				selection[1] = sheet.getSelectedRows();
			});
			assertFalse(pasted[0]);
			assertEquals(before, state(project), "values, actuals, dates and dependencies");
			assertEquals(revision, project.getMutationState().revision());
			assertEquals(0, announced[0], "no view hears of a refused paste");
			history.assertUnchanged(undo);
			assertClean(project);
			assertArrayEquals(selection[0], selection[1], "the selection stays");
			assertEquals(values(project), savedAndReopened(project), "the saved file holds the state before the paste");
			assertArrayEquals(rows, tasks.stream().mapToInt(task -> rowOf(sheet, task)).toArray(), "the rows stay");
			assertEquals(List.of(Messages.getString("Message.clearCompleteNeedsProgress")), alerts.errors);
		}
	}

	@Test
	void aPasteWithALinkThatIsRefusedChangesNothing() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = createChainedProject(undo, 3);
		project.setLocal(true); // links are pasted into documents on this computer only
		SpreadSheet sheet = createSheet(project, "paste-link",
			List.of("Field.id", "Field.name", "Field.predecessors", "Field.complete"));
		List<NormalTask> tasks = tasks(project);
		History history = prepareEarlierEditAndUndo(sheet, project, undo, tasks.get(0));
		List<String> before = state(project);
		int[] rows = { rowOf(sheet, tasks.get(2)), rowOf(sheet, tasks.get(3)) };
		String text = "C2\t" + tasks.get(0).getId() + "," + tasks.get(1).getId() + "\tYes\nD2\t" + tasks.get(2).getId() + "\tNo";

		try (Alerts alerts = new Alerts()) {
			edt(() -> {
				select(sheet, rows, column(sheet, "Field.name"), column(sheet, "Field.complete"));
				assertFalse(paste(sheet, text, false));
			});
			assertEquals(before, state(project), "values, actuals, dates and dependencies");
			history.assertUnchanged(undo);
			assertClean(project);
			assertEquals(List.of(Messages.getString("Message.clearCompleteNeedsProgress")), alerts.errors);
		}
	}

	@Test
	void textThatCannotBeReadIsReportedAsInvalidInput() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = createChainedProject(undo, 1);
		SpreadSheet sheet = createSheet(project, "paste-syntax", List.of("Field.id", "Field.name", "Field.complete"));
		List<NormalTask> tasks = tasks(project);
		History history = prepareEarlierEditAndUndo(sheet, project, undo, tasks.get(0));
		List<String> before = state(project);
		int complete = column(sheet, "Field.complete");
		int[] rows = { rowOf(sheet, tasks.get(0)), rowOf(sheet, tasks.get(1)) };

		try (Alerts alerts = new Alerts()) {
			edt(() -> {
				select(sheet, rows, complete, complete);
				assertFalse(paste(sheet, "Yes\nNo", false)); // refused by the model
				assertFalse(paste(sheet, "Yes\nNot a boolean", false)); // cannot be read
			});
			assertEquals(before, state(project));
			history.assertUnchanged(undo);
			assertEquals(List.of(Messages.getString("Message.clearCompleteNeedsProgress"),
				Messages.getString("Message.invalidInput")), alerts.errors);
		}
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void aPreflightDateRefusalReportsTheModelReasonBeforeAnyWrite(boolean menuPaste) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = createSimpleProject(undo);
		SpreadSheet sheet = createSheet(project, "date-refusal", List.of("Field.id", "Field.name", "Field.actualFinish"));
		NormalTask task = tasks(project).get(1);
		long start = task.getStart();
		task.setActualStart(start); project.recalculate();
		assertTrue(task.getActualStart() > 0L);
		undo.clear(); makeClean(project);
		List<String> before = state(project);
		String date = com.microproject.options.EditOption.getInstance().getShortDateFormat().format(new java.util.Date(start - 3L * 86_400_000L));
		try (Alerts alerts = new Alerts()) {
			edt(() -> {
				int row = rowOf(sheet, task), col = column(sheet, "Field.actualFinish");
				select(sheet, new int[]{row}, col, col);
				assertFalse(paste(sheet, date, menuPaste));
				assertArrayEquals(new int[]{row}, sheet.getSelectedRows());
				assertArrayEquals(new int[]{col}, sheet.getSelectedColumns());
			});
			assertEquals(List.of(Messages.getString("Message.invalidDate")), alerts.errors);
		}
		assertEquals(before, state(project));
		assertClean(project);
		assertFalse(undo.canUndo()); assertFalse(undo.canRedo());
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void aPasteThatIsAcceptedIsOneUndoStepAndOneRevision(boolean menuPaste) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = createChainedProject(undo, 0);
		SpreadSheet sheet = createSheet(project, "paste-undo" + menuPaste,
			List.of("Field.id", "Field.name", "Field.duration", "Field.complete"));
		List<NormalTask> tasks = tasks(project);
		undo.clear();
		makeClean(project);
		List<String> before = values(project);
		long revision = project.getMutationState().revision();
		int[] rows = { rowOf(sheet, tasks.get(1)), rowOf(sheet, tasks.get(2)), rowOf(sheet, tasks.get(3)) };

		try (Alerts alerts = new Alerts()) {
			edt(() -> {
				select(sheet, rows, column(sheet, "Field.name"), column(sheet, "Field.complete"));
				assertTrue(paste(sheet, "B2\t2 days\tYes\nC2\t3 days\tYes\nD2\t1 day\tNo", menuPaste));
			});
			assertEquals(List.of(), alerts.errors);
		}
		List<String> pasted = values(project);
		assertEquals(List.of("A", "B2", "C2", "D2"), tasks.stream().map(NormalTask::getName).toList());
		assertEquals(List.of(1D, 1D, 1D, 0D), tasks.stream().map(NormalTask::getPercentComplete).toList());
		assertTrue(tasks.get(3).getStart() >= tasks.get(2).getEnd(), "the dates follow the pasted durations");
		assertEquals(revision + 1L, project.getMutationState().revision());
		undo.undo();
		assertEquals(before, values(project));
		assertFalse(undo.canUndo(), "one Undo restores the whole paste");
		undo.redo();
		assertEquals(pasted, values(project));
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void localizedBooleanLabelsAndTrailingBlankKeepTheMultiCellPasteContract(boolean menuPaste) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = createChainedProject(undo, 0);
		SpreadSheet sheet = createSheet(project, "localized-boolean", List.of("Field.id", "Field.name", "Field.complete"));
		List<NormalTask> tasks = tasks(project);
		undo.clear(); makeClean(project);
		var before = values(project);
		String yes = com.microproject.field.BooleanText.label("Field.complete", true);
		String no = com.microproject.field.BooleanText.label("Field.complete", false);
		try (Alerts alerts = new Alerts()) {
			edt(() -> {
				int[] rows = {rowOf(sheet, tasks.get(1)), rowOf(sheet, tasks.get(2)), rowOf(sheet, tasks.get(3))};
				select(sheet, rows, column(sheet, "Field.name"), column(sheet, "Field.complete"));
				assertTrue(paste(sheet, "B2\t" + yes + "\nC2\t" + no + "\nD2\t", menuPaste));
			});
			assertEquals(List.of(), alerts.errors);
		}
		assertEquals(List.of("A", "B2", "C2", "D2"), tasks.stream().map(NormalTask::getName).toList());
		assertEquals(List.of(1D, 1D, 0D, 0D), tasks.stream().map(NormalTask::getPercentComplete).toList());
		var after = values(project);
		undo.undo();
		assertEquals(before, values(project));
		assertFalse(undo.canUndo());
		undo.redo();
		assertEquals(after, values(project));
	}

	@Test
	void theSheetRendersTheRestoredNameWhileTheRecoveryWarningIsOpen() throws Exception {
		Project project = createSimpleProject(new DataFactoryUndoController());
		SpreadSheet sheet = createSheet(project, "recovery-warning", List.of("Field.id", "Field.name"));
		NormalTask first = tasks(project).getFirst();
		int row = rowOf(sheet, first);
		int name = column(sheet, "Field.name");
		List<String> rendered = new ArrayList<>();
		try (Alerts alerts = new Alerts()) {
			alerts.duringError = () -> {
				var cell = (NameCellComponent) sheet.prepareRenderer(sheet.getCellRenderer(row, name), row, name);
				rendered.add(cell.getText());
			};
			edt(() -> {
				var failure = assertThrows(IllegalStateException.class, () -> project.runModelCommand(edit -> {
					edit.run();
					first.setName("Pending");
					assertEquals("Pending", first.getName());
					project.beforeRestore(() -> { throw new IllegalStateException("restore failed"); });
					throw new IllegalStateException("edit failed");
				}, Boolean.TRUE::equals, changed -> Boolean.TRUE));
				assertEquals("edit failed", failure.getMessage());
			});
			assertEquals(List.of(Messages.format("Message.contentUncertain", project.getName())), alerts.errors);
			assertEquals(List.of("A"), rendered);
		} finally {
			project.dispose();
		}
	}

	@Test
	void aRefusedPasteOverAnInsertedProjectKeepsTheUndoOfThatProject() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController(), childUndo = new DataFactoryUndoController();
		Project master = createProjectWithWorker(undo, "bulk-rollback-master");
		Project child = createProjectWithWorker(childUndo, "bulk-rollback-child");
		List<NormalTask> inserted = tasks(child);
		inserted.get(1).setPercentComplete(1D);
		child.recalculate();
		DefaultSubProj row = new DefaultSubProj(master, child.getUniqueId());
		Node node = NodeFactory.getInstance().createNode(row);
		master.connectTask(row);
		master.addToDefaultOutline(null, node);
		master.getSubprojectHandler().addSubproject(child, node, true, true);
		master.recalculate();
		SpreadSheet sheet = createSheet(master, "bulk-rollback-master-sheet",
			List.of("Field.id", "Field.name", "Field.percentComplete", "Field.complete"));
		undo.clear();
		childUndo.clear();
		makeClean(master);
		makeClean(child);
		int[] rows = { rowOf(sheet, inserted.get(0)), rowOf(sheet, inserted.get(1)) };
		try (Alerts alerts = new Alerts()) {
			edt(() -> {
				select(sheet, rows, column(sheet, "Field.percentComplete"), column(sheet, "Field.complete"));
				assertFalse(paste(sheet, "50%\tNo\n100%\tNo", true));
			});
			assertEquals(List.of(Messages.getString("Message.clearCompleteNeedsProgress")), alerts.errors);
		}
		assertClean(master);
		assertClean(child);
		assertFalse(childUndo.canUndo());
		assertEquals(0D, inserted.get(0).getPercentComplete());
		SpreadSheet childSheet = createSheet(child, "bulk-rollback-child-sheet", List.of("Field.id", "Field.name"));
		edt(() -> childSheet.setValueAt("New row", 0, column(childSheet, "Field.name")));
		assertTrue(childUndo.canUndo());
	}

	@Test
	void aRefusedPasteThatNamesANewResourceLeavesNoRowInTheResourceSheet() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = createProjectWithWorker(undo, "bulk-rollback-new-resource");
		ResourcePool pool = project.getResourcePool();
		pool.addProject(project);
		List<NormalTask> tasks = tasks(project);
		tasks.get(1).setPercentComplete(1D);
		project.recalculate();
		SpreadSheet sheet = createSheet(project, "bulk-rollback-new-resource-tasks",
			List.of("Field.id", "Field.name", "Field.resourceNames", "Field.complete"));
		SpreadSheet resources = createResourceSheet(project, "bulk-rollback-resources");
		List<Resource> before = pool.getResourceList();
		List<String> shown = shownResources(resources);
		int[] announced = { 0 };
		pool.addObjectListener(event -> announced[0]++);
		int[] rows = { rowOf(sheet, tasks.get(0)), rowOf(sheet, tasks.get(1)) };
		try (Alerts alerts = new Alerts()) {
			edt(() -> {
				select(sheet, rows, column(sheet, "Field.resourceNames"), column(sheet, "Field.complete"));
				assertFalse(paste(sheet, "Brand new\tNo\nWorker\tNo", true));
			});
		}
		assertEquals(before, pool.getResourceList());
		assertEquals(shown, shownResources(resources));
		assertEquals(0, announced[0], "a refused paste announces nothing");
		edt(() -> sheet.setValueAt("Second new", rows[0], column(sheet, "Field.resourceNames")));
		assertTrue(shownResources(resources).stream().anyMatch(row -> row.endsWith("Second new")), "an accepted name shows");
	}

	/** Keeping the state of the plan takes time, so it happens once for a paste and not once for each cell. */
	@Test
	void aPasteIntoTheResourceSheetIsOneCommandOfTheProject() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = createProjectWithWorker(undo, "bulk-rollback-resource-paste");
		ResourcePool pool = project.getResourcePool();
		pool.addProject(project);
		List<ResourceImpl> resources = List.of((ResourceImpl) pool.newResourceInstance(), (ResourceImpl) pool.newResourceInstance());
		undo.clear();
		long revision = project.getMutationState().revision();
		NodeModel outline = pool.getResourceOutline();
		assertTrue(AllOrNothingEdit.apply(outline, () -> rename(outline, resources, "New name ") && project.getMutationState().revision() == revision));
		assertEquals(List.of("New name 0", "New name 1"), resources.stream().map(ResourceImpl::getName).toList());
		assertEquals(revision + 1L, project.getMutationState().revision());
		undo.undo();
		assertEquals(List.of("", ""), resources.stream().map(ResourceImpl::getName).toList());
		assertFalse(undo.canUndo(), "the paste is one step");

		assertFalse(AllOrNothingEdit.apply(outline, () -> !rename(outline, resources, "Refused ")));
		assertEquals(List.of("", ""), resources.stream().map(ResourceImpl::getName).toList());
		assertTrue(undo.canRedo(), "a refused paste keeps the step that can be repeated");
	}

	private static boolean rename(NodeModel outline, List<ResourceImpl> resources, String name) {
		try {
			for (int i = 0; i < resources.size(); i++)
				outline.setFieldValue(Configuration.getFieldFromId("Field.name"), NodeFactory.getInstance().createNode(resources.get(i)),
					outline, name + i, null, NodeModel.NORMAL);
			return true;
		} catch (FieldParseException failure) {
			throw new AssertionError(failure);
		}
	}

	private static SpreadSheet createResourceSheet(Project project, String name) throws Exception {
		SpreadSheet[] result = new SpreadSheet[1];
		edt(() -> {
			SpreadSheet sheet = new SpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.resourceSpreadsheetCategory);
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createResourceNodeModelCache(project.getResourcePool(), project.getResourceModel()), name, null);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.resourceSpreadsheetCategory,
				"Spreadsheet.Resource.entryWorkResources", true);
			cache.update();
			result[0] = sheet;
		});
		return result[0];
	}

	private static List<String> shownResources(SpreadSheet sheet) throws Exception {
		List<String> shown = new ArrayList<>();
		edt(() -> {
			SpreadSheetModel rows = (SpreadSheetModel) sheet.getModel();
			for (int row = 0; row < rows.getRowCount(); row++) {
				Node node = rows.getNodeForDisplayRow(row);
				if (node != null && !node.isVoid()) shown.add(String.valueOf(node.getImpl()));
			}
		});
		return shown;
	}

	private static List<String> savedAndReopened(Project project) throws Exception {
		var bytes = new java.io.ByteArrayOutputStream();
		var file = new com.microproject.exchange.MpoFileImporter();
		assertTrue(file.saveProject(project, bytes));
		return values(file.loadProject(new java.io.ByteArrayInputStream(bytes.toByteArray())));
	}

	private static List<String> values(Project project) {
		List<String> values = state(project);
		values.removeLast(); // the unsaved mark follows its own rules in Undo
		return values;
	}

	private static void select(SpreadSheet sheet, int[] rows, int firstColumn, int lastColumn) {
		sheet.setRowSelectionInterval(rows[0], rows[0]);
		for (int i = 1; i < rows.length; i++)
			sheet.addRowSelectionInterval(rows[i], rows[i]);
		sheet.setColumnSelectionInterval(firstColumn, lastColumn);
	}

	/** Ctrl+V and the menu go through the transfer handler; Paste Values has its own entry. */
	private static boolean paste(SpreadSheet sheet, String text, boolean menuPaste) {
		var clipboard = new java.awt.datatransfer.StringSelection(text);
		return menuPaste ? sheet.pasteClipboardContents(clipboard) : sheet.pasteClipboardAsValues(clipboard);
	}

	@Test
	void aReplaceThatIsAcceptedIsOneUndoStep() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = createSimpleProject(undo);
		SpreadSheet sheet = createSheet(project, "replace-undo", List.of("Field.id", "Field.name"));
		List<NormalTask> tasks = tasks(project);
		tasks.get(1).setName("x1");
		tasks.get(2).setName("x2");
		undo.clear();
		List<String> before = List.of(tasks.get(1).getName(), tasks.get(2).getName());

		edt(() -> {
			SearchContext context = new SearchContext() { };
			context.setField(Configuration.getFieldFromId("Field.name"));
			context.setSearchValue("x");
			assertEquals(2, sheet.replace(context, "y", true));
		});
		assertEquals(List.of("y1", "y2"), List.of(tasks.get(1).getName(), tasks.get(2).getName()));
		assertTrue(undo.canUndo());
		undo.undo();
		assertEquals(before, List.of(tasks.get(1).getName(), tasks.get(2).getName()));
		assertFalse(undo.canUndo(), "one Undo restores the whole replace");
		undo.redo();
		assertEquals(List.of("y1", "y2"), List.of(tasks.get(1).getName(), tasks.get(2).getName()));
	}

	private record History(boolean canUndo, boolean canRedo, List<String> undoNames, List<String> redoNames) {
		void assertUnchanged(DataFactoryUndoController undo) {
			assertEquals(canUndo, undo.canUndo(), "no history was added");
			assertEquals(canRedo, undo.canRedo(), "the earlier redo is kept");
			assertEquals(undoNames, undo.getUndoNames(5));
			assertEquals(redoNames, undo.getRedoNames(5));
		}
	}

	/** Keeps the sheet's state, cuts an earlier edit, undoes it so Redo exists, and cleans the dirty flags. */
	private static History prepareEarlierEditAndUndo(SpreadSheet sheet, Project project, DataFactoryUndoController undo,
			NormalTask task) throws Exception {
		List<String> before = state(project);
		int row = rowOf(sheet, task);
		int name = column(sheet, "Field.name");
		edt(() -> sheet.setValueAt("Earlier", row, name));
		undo.undo();
		assertEquals(before, state(project));
		makeClean(project);
		History history = new History(undo.canUndo(), undo.canRedo(), undo.getUndoNames(5), undo.getRedoNames(5));
		assertTrue(history.canRedo(), "the undone earlier edit stays redoable");
		return history;
	}

	private static void makeClean(Project project) {
		project.setGroupDirty(false);
		for (Object value : project.getTaskList()) {
			NormalTask task = (NormalTask) value;
			task.setDirty(false);
			for (Object entry : task.getAssignments())
				((Assignment) entry).setDirty(false);
		}
	}

	private static void assertClean(Project project) {
		assertFalse(project.isGroupDirty(), "the project keeps its unsaved state");
		for (Object value : project.getTaskList()) {
			NormalTask task = (NormalTask) value;
			assertFalse(task.isDirty(), "task " + task.getName() + " keeps its unsaved state");
			for (Object entry : task.getAssignments())
				assertFalse(((Assignment) entry).isDirty(), "the assignment keeps its unsaved state");
		}
	}

	private static Project createChainedProject(DataFactoryUndoController undo, int completedIndex) throws Exception {
		Project project = createProjectWithWorker(undo, "bulk-rollback-fill");
		NormalTask previous = null;
		for (Object value : project.getTaskList()) {
			NormalTask task = (NormalTask) value;
			if (previous != null)
				DependencyService.getInstance().newDependency(previous, task, DependencyType.Kind.FS.code(), 0L, project);
			previous = task;
		}
		project.recalculate();
		((NormalTask) project.getTaskList().get(completedIndex)).setPercentComplete(1D);
		project.recalculate();
		return project;
	}

	/** A is the predecessor of B, C and D, so each of their predecessor cells holds the same text. */
	private static Project createStarProject(DataFactoryUndoController undo) throws Exception {
		Project project = createProjectWithWorker(undo, "bulk-rollback-replace");
		NormalTask a = (NormalTask) project.getTaskList().get(0);
		for (int i = 1; i < project.getTaskList().size(); i++)
			DependencyService.getInstance().newDependency(a, (NormalTask) project.getTaskList().get(i),
				DependencyType.Kind.FS.code(), 0L, project);
		project.recalculate();
		a.setPercentComplete(1D);
		project.recalculate();
		return project;
	}

	private static Project createSimpleProject(DataFactoryUndoController undo) throws Exception {
		Project project = createProjectWithWorker(undo, "bulk-rollback-simple");
		project.recalculate();
		return project;
	}

	private static Project createProjectWithWorker(DataFactoryUndoController undo, String name) throws Exception {
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.initialize(false, false);
		var worker = project.getResourcePool().newResourceInstance();
		worker.setName("Worker");
		for (String taskName : new String[] {"A", "B", "C", "D"}) {
			NormalTask task = project.createScriptedTask();
			task.setName(taskName);
			AssignmentService.getInstance().newAssignment(task, worker, 1D, 0L, project);
			task.setDuration(8L * HOUR);
		}
		return project;
	}

	private static List<NormalTask> tasks(Project project) {
		List<NormalTask> tasks = new ArrayList<>();
		for (Object value : project.getTaskList())
			tasks.add((NormalTask) value);
		return tasks;
	}

	private static SpreadSheet createSheet(Project project, String name, List<String> fieldIds) throws Exception {
		SpreadSheet[] result = new SpreadSheet[1];
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = new SpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), name, null);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.entry", true);
			FieldDictionary fields = FieldDictionary.getInstance();
			ArrayList<Field> fieldArray = new ArrayList<>();
			for (String id : fieldIds)
				fieldArray.add(fields.getFieldFromId(id));
			sheet.setFieldArray(fieldArray);
			cache.update();
			result[0] = sheet;
		});
		return result[0];
	}

	private static int column(SpreadSheet sheet, String fieldId) {
		for (int column = 0; column < sheet.getColumnCount(); column++)
			if (fieldId.equals(((Field) sheet.getColumnModel().getColumn(column).getIdentifier()).getId()))
				return column;
		throw new AssertionError("Missing column for " + fieldId);
	}

	private static int rowOf(SpreadSheet sheet, Task task) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		var node = sheet.getCache().getModel().search(task);
		int modelRow = model.findGraphicNodeRow(sheet.getCache().getGraphicNode(node));
		return sheet.convertRowIndexToView(modelRow);
	}

	private static List<String> state(Project project) {
		List<String> result = new ArrayList<>();
		for (Object value : project.getTaskList()) {
			NormalTask task = (NormalTask) value;
			result.add(task.getName() + " start=" + task.getStart() + " end=" + task.getEnd() + " actual="
				+ task.getActualStart() + "/" + task.getActualFinish() + " %=" + task.getPercentComplete()
				+ " work=" + task.getWork(null) + "/" + task.getActualWork(null)
				+ " pred=" + task.getPredecessors() + " succ=" + task.getSuccessors());
			for (Object entry : task.getAssignments()) {
				Assignment assignment = (Assignment) entry;
				result.add("  work=" + assignment.getWork(null) + "/" + assignment.getActualWork(null)
					+ " start=" + assignment.getStart() + " end=" + assignment.getEnd());
			}
		}
		result.add("dirty=" + project.isGroupDirty());
		return result;
	}

	private static void edt(CheckedRunnable action) throws Exception {
		var failure = new AtomicReference<Exception>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				action.run();
			} catch (Exception exception) {
				failure.set(exception);
			}
		});
		if (failure.get() != null)
			throw failure.get();
	}

	@FunctionalInterface
	private interface CheckedRunnable {
		void run() throws Exception;
	}

	private static final class Alerts implements AutoCloseable {
		final List<String> errors = new ArrayList<>();
		Runnable duringError = () -> { };
		private final boolean previousClientSide;
		private final AlertPresenter previousPresenter;

		Alerts() {
			previousClientSide = Environment.isClientSide();
			previousPresenter = readPresenter();
			Environment.setClientSide(true);
			Alert.setPresenter(new AlertPresenter() {
				@Override
				public void warn(Object message, Object parent) {
				}

				@Override
				public void error(Object message, Object parent) {
					errors.add(String.valueOf(message));
					duringError.run();
				}

				@Override
				public int confirmYesNo(Object message) {
					return Alert.YES_OPTION;
				}

				@Override
				public int confirm(Object message) {
					return Alert.OK_OPTION;
				}

				@Override
				public boolean okCancel(Object message) {
					return true;
				}

				@Override
				public void warnWithOnceOption(Object message, String preference, Object parent) {
				}
			});
		}

		@Override
		public void close() {
			Alert.setPresenter(previousPresenter);
			Environment.setClientSide(previousClientSide);
		}

		private static AlertPresenter readPresenter() {
			try {
				var field = Alert.class.getDeclaredField("presenter");
				field.setAccessible(true);
				return (AlertPresenter) field.get(null);
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException(e);
			}
		}
	}
}

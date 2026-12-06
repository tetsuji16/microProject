/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import javax.swing.SwingUtilities;
import javax.swing.undo.UndoableEdit;

import org.junit.jupiter.api.Test;

import com.microproject.field.FieldParseException;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.model.transform.NodeCacheTransformer;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

/**
 * The validation path of a paste or clear (parse and range checks only) must never reach the write dispatch:
 * no void-row materialization, no project rename, no Undo edit, whatever row kind the value is aimed at.
 */
class SpreadSheetValidationPathTest {
	private record Fixture(Project project, SpreadSheet sheet, GraphicNode summaryRow, List<Object> postedEdits) { }

	private static Fixture createFixture() {
		List<Object> posted = new ArrayList<>();
		var undo = new DataFactoryUndoController() {
			@Override
			public void editPosted(UndoableEdit edit) {
				posted.add(edit);
				super.editPosted(edit);
			}
		};
		var pool = ResourcePool.createRourcePool("validation-path-test", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setName("Validation Path Test");
		NormalTask task = project.newNormalTaskInstance();
		task.setName("One task");
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "validation-path-test", null);
		((NodeCacheTransformer) cache.getVisibleNodes().getTransformer()).setShowProjectSummaryTask(true);
		SpreadSheet sheet = new SpreadSheet();
		sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
		SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
			"Spreadsheet.Task.entry", true);
		GraphicNode summaryRow = cache.getVisibleNodes().getElements().stream()
			.filter(node -> node.getNode().getImpl() instanceof Project).findFirst().orElseThrow();
		return new Fixture(project, sheet, summaryRow, posted);
	}

	private static Fixture fixture() throws Exception {
		var setup = new AtomicReference<Fixture>();
		SwingUtilities.invokeAndWait(() -> setup.set(createFixture()));
		return setup.get();
	}

	private static int column(SpreadSheetModel model, String fieldId) {
		for (int column = 1; column < model.getColumnCount(); column++)
			if (fieldId.equals(model.getFieldInColumn(column).getId()))
				return column;
		throw new IllegalArgumentException("Missing field " + fieldId);
	}

	private static int voidRow(SpreadSheetModel model) {
		for (int row = 0; row < model.getRowCount(); row++)
			if (model.getNodeForDisplayRow(row).isVoid())
				return row;
		throw new IllegalStateException("the entry sheet must offer a blank row");
	}

	@Test
	void validatingTheProjectSummaryRowNeverRenamesOrPostsUndo() throws Exception {
		Fixture fixture = fixture();
		var model = (SpreadSheetModel) fixture.sheet().getModel();
		int row = model.findGraphicNodeRow(fixture.summaryRow());
		int nameColumn = column(model, "Field.name");
		boolean dirty = fixture.project().isDirty();
		SwingUtilities.invokeAndWait(() -> model.validateValueAt("Renamed project", row, nameColumn));
		assertEquals("Validation Path Test", fixture.project().getName());
		assertEquals(dirty, fixture.project().isDirty());
		assertEquals(List.of(), fixture.postedEdits());
	}

	@Test
	void validatingABlankRowNeverMaterializesANode() throws Exception {
		Fixture fixture = fixture();
		var model = (SpreadSheetModel) fixture.sheet().getModel();
		int row = voidRow(model);
		int nameColumn = column(model, "Field.name");
		int rows = model.getRowCount();
		int tasks = fixture.project().getTaskList().size();
		Node blank = model.getNodeForDisplayRow(row);
		SwingUtilities.invokeAndWait(() -> model.validateValueAt("Pasted task", row, nameColumn));
		assertEquals(tasks, fixture.project().getTaskList().size());
		assertEquals(rows, model.getRowCount());
		assertTrue(blank.isVoid());
		assertTrue(model.getNodeForDisplayRow(row).isVoid());
		assertEquals(List.of(), fixture.postedEdits());
	}

	@Test
	void validatingATaskRowNeverChangesItOrPostsUndo() throws Exception {
		Fixture fixture = fixture();
		var model = (SpreadSheetModel) fixture.sheet().getModel();
		int nameColumn = column(model, "Field.name");
		int row = -1;
		for (int r = 0; r < model.getRowCount(); r++)
			if (model.getNodeForDisplayRow(r).getImpl() instanceof NormalTask)
				row = r;
		int taskRow = row;
		SwingUtilities.invokeAndWait(() -> model.validateValueAt("Other name", taskRow, nameColumn));
		assertEquals("One task", fixture.project().getTaskList().get(0).getName());
		assertEquals(List.of(), fixture.postedEdits());
	}

	@Test
	void validationRejectsAnInvalidValueLikeTheWriteWould() throws Exception {
		Fixture fixture = fixture();
		var model = (SpreadSheetModel) fixture.sheet().getModel();
		int durationColumn = column(model, "Field.duration");
		int row = voidRow(model);
		AtomicReference<Throwable> failure = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				model.validateValueAt("not a duration", row, durationColumn);
			} catch (RuntimeException e) {
				failure.set(e);
			}
		});
		assertTrue(failure.get() != null && failure.get().getCause() instanceof FieldParseException);
		assertEquals(List.of(), fixture.postedEdits());
	}

	@Test
	void validatingNeverTouchesTheSharedFieldContext() throws Exception {
		Fixture fixture = fixture();
		var model = (SpreadSheetModel) fixture.sheet().getModel();
		int row = voidRow(model);
		SwingUtilities.invokeAndWait(() -> model.validateValueAt("x", row, column(model, "Field.name")));
		assertFalse(model.getFieldContext().isParseOnly());
		assertFalse(model.getFieldContext().isRound());
	}

	@Test
	void clearValidationRejectsNothingNeededAndWritesNothing() throws Exception {
		Fixture fixture = fixture();
		var model = (SpreadSheetModel) fixture.sheet().getModel();
		var field = model.getFieldInColumn(column(model, "Field.name"));
		SwingUtilities.invokeAndWait(() -> {
			try {
				model.validateClear(field);
			} catch (FieldParseException e) {
				throw new IllegalStateException(e);
			}
		});
		assertEquals("One task", fixture.project().getTaskList().get(0).getName());
		assertEquals(List.of(), fixture.postedEdits());
	}

	@Test
	void anInvalidPasteIsRejectedBeforeAnythingIsAppliedToABlankOrSummaryRow() throws Exception {
		Fixture fixture = fixture();
		var model = (SpreadSheetModel) fixture.sheet().getModel();
		int nameColumn = column(model, "Field.name");
		int durationColumn = column(model, "Field.duration");
		int summary = model.findGraphicNodeRow(fixture.summaryRow());
		int blank = voidRow(model);
		int tasks = fixture.project().getTaskList().size();
		int[] applied = new int[1];
		PasteValuesCommand.Host host = new PasteValuesCommand.Host() {
			@Override
			public boolean applying(BooleanSupplier pass) {
				applied[0]++;
				return pass.getAsBoolean();
			}
		};
		SheetCellResolver resolver = SheetCellResolver.of(fixture.sheet());
		var result = new AtomicReference<Boolean>();
		SwingUtilities.invokeAndWait(() -> result.set(PasteValuesCommand.pasteIntoSelection(resolver, host,
			new String[][] { { "Renamed project", "5 days" }, { "Pasted task", "not a duration" } },
			new int[] { fixture.sheet().convertRowIndexToView(summary), fixture.sheet().convertRowIndexToView(blank) },
			new int[] { fixture.sheet().convertColumnIndexToView(nameColumn),
				fixture.sheet().convertColumnIndexToView(durationColumn) })));
		assertFalse(result.get());
		assertEquals(0, applied[0]);
		assertEquals("Validation Path Test", fixture.project().getName());
		assertEquals(tasks, fixture.project().getTaskList().size());
		assertEquals(List.of(), fixture.postedEdits());
	}
}

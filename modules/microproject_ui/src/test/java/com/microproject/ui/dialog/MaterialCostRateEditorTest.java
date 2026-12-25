/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.datatype.TimeUnit;
import com.microproject.model.costing.CostRate;
import com.microproject.model.costing.CostRateIndex;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.Project;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.undo.DataFactoryUndoController;

class MaterialCostRateEditorTest {
	@Test
	void costsSheetReopensAndCommitsTheUnroundedMaterialRateWithoutChangingWorkUnits() throws Exception {
		AtomicReference<Throwable> failure = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				var undo = new DataFactoryUndoController();
				Project project = Project.createProject(ResourcePool.createRourcePool("Rate editor test", undo), undo);
				project.initialize(false, false);
				project.getResourcePool().addProject(project);
				var resource = project.getResourcePool().newResourceInstance();
				resource.setResourceTypeKind(ResourceType.Kind.MATERIAL);
				resource.setMaterialLabel("kg");
				var table = resource.getCostRateTable(CostRateIndex.Kind.B);
				var initial = (CostRate) table.getList().getFirst();
				var later = (CostRate) table.newValueObject(Instant.parse("2030-01-01T00:00:00Z").toEpochMilli());
				SpreadSheet sheet = new SpreadSheet();
				sheet.setSpreadSheetCategory("costRates");
				sheet.setCanSelectFieldArray(false);
				SpreadSheetUtils.createCollectionSpreadSheet(sheet, table.getList(), "View.ResourceInformation.CostRate",
					"costRates", "Spreadsheet.costRates", false, table, 1);
				ResourceInformationDialog.trackTableEdits(sheet, () -> resource);
				int column = standardRateColumn(sheet);
				int overtimeColumn = fieldColumn(sheet, "Field.overtimeRate");
				assertTrue(overtimeColumn < 0 || !sheet.isCellEditable(0, overtimeColumn));
				assertTrue(overtimeColumn < 0 || !sheet.isCellEditable(1, overtimeColumn));
				for (int row = 0; row < 2; row++) {
					assertTrue(sheet.editCellAt(row, column));
					var text = ((JTextField) sheet.getEditorComponent()).getText();
					assertFalse(text.contains("/"), "default material zero has no temporal suffix: " + text);
					assertTrue(sheet.getCellEditor().stopCellEditing());
				}
				assertEquals(TimeUnit.NON_TEMPORAL, initial.getStandardRate().getTimeUnit());
				assertEquals(TimeUnit.NON_TEMPORAL, later.getStandardRate().getTimeUnit());
				edit(sheet, 0, column, "9.755");
				edit(sheet, 1, column, "17.255");
				assertEquals(TimeUnit.NON_TEMPORAL, initial.getStandardRate().getTimeUnit());
				assertEquals(TimeUnit.NON_TEMPORAL, later.getStandardRate().getTimeUnit());
				assertEquals(9.755D, initial.getStandardRate().getValue());
				assertEquals(17.255D, later.getStandardRate().getValue());

				// Committing the pre-filled text without changing it must not round it to two places.
				assertTrue(sheet.editCellAt(1, column));
				assertTrue(sheet.getCellEditor().stopCellEditing());
				assertEquals(17.255D, later.getStandardRate().getValue());

				// The same retained editor/table must pick up a resource type change.
				edit(sheet, 0, column, "0");
				org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
					() -> resource.setResourceTypeKind(ResourceType.Kind.WORK));
				assertEquals(ResourceType.Kind.MATERIAL, resource.getResourceTypeKind());
				assertEquals(TimeUnit.NON_TEMPORAL, initial.getStandardRate().getTimeUnit());
				assertEquals(17.255D, later.getStandardRate().getValue(), "declined type edit keeps the original alternate price");
				edit(sheet, 1, column, "0");
				resource.setResourceTypeKind(ResourceType.Kind.WORK);
				assertEquals(TimeUnit.HOURS, initial.getStandardRate().getTimeUnit());
				assertEquals(TimeUnit.HOURS, later.getStandardRate().getTimeUnit());
				assertEquals(0D, later.getStandardRate().getValue());
				int workOvertimeColumn = fieldColumn(sheet, "Field.overtimeRate");
				assertTrue(workOvertimeColumn >= 0 && sheet.isCellEditable(1, workOvertimeColumn));
				edit(sheet, 1, workOvertimeColumn, "84");
				assertEquals(TimeUnit.HOURS, later.getOvertimeRate().getTimeUnit());
				assertEquals(84D / 3_600_000D, later.getOvertimeRate().getValue(), 1e-15);
				edit(sheet, 1, column, "56");
				assertEquals(TimeUnit.HOURS, later.getStandardRate().getTimeUnit());
				assertEquals(56D / 3_600_000D, later.getStandardRate().getValue(), 1e-15);
			} catch (Throwable problem) {
				failure.set(problem);
			}
		});
		if (failure.get() != null) throw new AssertionError(failure.get());
	}

	@Test
	void legacyCostCellCorrectionUsesOwningProjectUndoAndRedo() throws Exception {
		AtomicReference<Throwable> failure = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				var undo = new DataFactoryUndoController();
				Project project = Project.createProject(ResourcePool.createRourcePool("Legacy rate editor", undo), undo);
				project.initialize(false, false);
				project.getResourcePool().addProject(project);
				var resource = (com.microproject.model.resource.ResourceImpl) project.getResourcePool().createScriptedResource();
				resource.setResourceTypeKind(ResourceType.Kind.MATERIAL);
				resource.setMaterialLabel("kg");
				var table = resource.getCostRateTable(CostRateIndex.Kind.E);
				var row = (CostRate) table.getList().getFirst();
				row.getOvertimeRate().setValue(7D / 3_600_000D);
				row.getOvertimeRate().setTimeUnit(TimeUnit.HOURS);
				row.getStandardRate().setValue(12D / 3_600_000D);
				row.getStandardRate().setTimeUnit(TimeUnit.HOURS);
				SpreadSheet sheet = new SpreadSheet();
				sheet.setSpreadSheetCategory("costRates");
				sheet.setCanSelectFieldArray(false);
				SpreadSheetUtils.createCollectionSpreadSheet(sheet, table.getList(), "View.ResourceInformation.CostRate",
					"costRates", "Spreadsheet.costRates", false, table, 1);
				ResourceInformationDialog.trackTableEdits(sheet, () -> resource);
				int overtime = fieldColumn(sheet, "Field.overtimeRate");
				assertTrue(overtime >= 0 && sheet.isCellEditable(0, overtime));
				assertTrue(sheet.getCache().getModel().getUndoController() == null, "cost table has no private history");
				project.markSaved(); undo.clear();
				edit(sheet, 0, overtime, "0");
				assertEquals(0D, row.getOvertimeRate().getValue());
				assertFalse(sheet.isCellEditable(0, overtime));
				assertTrue(undo.canUndo());
				undo.undo();
				assertEquals(7D / 3_600_000D, row.getOvertimeRate().getValue());
				assertEquals(TimeUnit.HOURS, row.getOvertimeRate().getTimeUnit());
				assertTrue(sheet.isCellEditable(0, overtime));
				undo.redo();
				assertEquals(TimeUnit.NON_TEMPORAL, row.getOvertimeRate().getTimeUnit());
				assertEquals(0D, row.getOvertimeRate().getValue());
				assertFalse(sheet.isCellEditable(0, overtime));

				int standard = standardRateColumn(sheet);
				assertTrue(sheet.editCellAt(0, standard));
				assertTrue(((JTextField) sheet.getEditorComponent()).getText().contains("/"));
				sheet.getCellEditor().cancelCellEditing();
				edit(sheet, 0, standard, "17.25");
				assertEquals(17.25D, row.getStandardRate().getValue());
				undo.undo();
				assertEquals(12D / 3_600_000D, row.getStandardRate().getValue());
				assertEquals(TimeUnit.HOURS, row.getStandardRate().getTimeUnit());
				undo.redo();
				assertEquals(17.25D, row.getStandardRate().getValue());
				assertEquals(TimeUnit.NON_TEMPORAL, row.getStandardRate().getTimeUnit());
				assertTrue(project.isDirty() || project.isGroupDirty());
			} catch (Throwable problem) { failure.set(problem); }
		});
		if (failure.get() != null) throw new AssertionError(failure.get());
	}

	private static int standardRateColumn(SpreadSheet sheet) {
		int column = fieldColumn(sheet, "Field.standardRate");
		if (column < 0) throw new AssertionError("resource costs sheet did not expose Standard Rate");
		return column;
	}

	private static int fieldColumn(SpreadSheet sheet, String fieldId) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int column = 1; column < model.getColumnCount(); column++)
			if (fieldId.equals(model.getFieldInColumn(column).getId()))
				return sheet.convertColumnIndexToView(column);
		return -1;
	}

	private static void edit(SpreadSheet sheet, int row, int column, String text) {
		assertTrue(sheet.editCellAt(row, column));
		var editor = (JTextField) sheet.getEditorComponent();
		assertNotNull(editor);
		editor.setText(text);
		assertTrue(sheet.getCellEditor().stopCellEditing());
	}
}

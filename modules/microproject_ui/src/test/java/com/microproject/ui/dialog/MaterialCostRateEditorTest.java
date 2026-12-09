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
				resource.setResourceTypeKind(ResourceType.Kind.WORK);
				assertEquals(TimeUnit.HOURS, initial.getStandardRate().getTimeUnit());
				assertEquals(17.255D, later.getStandardRate().getValue(), "do not convert an existing nonzero alternate rate");
				edit(sheet, 1, column, "56");
				assertEquals(TimeUnit.HOURS, later.getStandardRate().getTimeUnit());
				assertEquals(56D / 3_600_000D, later.getStandardRate().getValue(), 1e-15);
			} catch (Throwable problem) {
				failure.set(problem);
			}
		});
		if (failure.get() != null) throw new AssertionError(failure.get());
	}

	private static int standardRateColumn(SpreadSheet sheet) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int column = 1; column < model.getColumnCount(); column++)
			if ("Field.standardRate".equals(model.getFieldInColumn(column).getId()))
				return sheet.convertColumnIndexToView(column);
		throw new AssertionError("resource costs sheet did not expose Standard Rate");
	}

	private static void edit(SpreadSheet sheet, int row, int column, String text) {
		assertTrue(sheet.editCellAt(row, column));
		var editor = (JTextField) sheet.getEditorComponent();
		assertNotNull(editor);
		editor.setText(text);
		assertTrue(sheet.getCellEditor().stopCellEditing());
	}
}

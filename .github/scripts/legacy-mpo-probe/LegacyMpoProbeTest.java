/*
 * Copyright (c) 2026 microProject
 * SPDX-License-Identifier: MIT
 */
import java.lang.reflect.Method;
import javax.swing.JTable;
import javax.swing.table.DefaultTableColumnModel;
import javax.swing.table.TableColumn;

/** Regression for the hidden model column that precedes the visible task fields. */
public final class LegacyMpoProbeTest {
	public static final class Field {
		private final String id;
		Field(String id) { this.id = id; }
		public String getId() { return id; }
	}

	public static final class Columns extends DefaultTableColumnModel {
		public Field getFieldInColumn(int model) {
			return new Field(model == 0 ? "Field.finish" : "Field.start");
		}
		public Field getFieldInViewColumn(int view) {
			return getFieldInColumn(getColumn(view).getModelIndex());
		}
	}

	public static void main(String[] args) throws Exception {
		Columns columns = new Columns();
		columns.addColumn(new TableColumn(1));
		JTable table = new JTable();
		table.setColumnModel(columns);
		Method fieldId = LegacyMpoProbe.class.getDeclaredMethod("fieldId", JTable.class, int.class);
		fieldId.setAccessible(true);
		String actual = (String) fieldId.invoke(null, table, 0);
		if (!"Field.start".equals(actual)) throw new AssertionError("View column 0 resolved to " + actual);
		System.out.println("PASS: visible start field resolves through the view column index");
		// Exercise the exact association receipt predicate on a real Swing table in a clipped viewport.
		JTable rows = new JTable(3, 1);
		rows.setRowHeight(20);
		rows.setSize(140, 60);
		javax.swing.JViewport viewport = new javax.swing.JViewport();
		viewport.setSize(140, 20);
		viewport.setView(rows);
		var values = java.util.List.<java.util.Map<String,Object>>of(
			java.util.Map.of("row", 0, "name", "Shown", "start", "2030-06-03"),
			java.util.Map.of("row", 1, "name", "Hidden", "start", "2030-06-04"),
			java.util.Map.of("row", 0, "name", "Blank", "start", ""));
		if (!LegacyMpoProbe.visibleAssociationRow(rows, 0, values, "Shown"))
			throw new AssertionError("Visible row rejected");
		if (LegacyMpoProbe.visibleAssociationRow(rows, 0, values, "Hidden")
			|| LegacyMpoProbe.visibleAssociationRow(rows, 0, values, "Blank")
			|| LegacyMpoProbe.visibleAssociationRow(rows, 0, values, "Missing")
			|| LegacyMpoProbe.visibleAssociationRow(rows, -1, values, "Shown"))
			throw new AssertionError("Nonvisible, absent or undated association row accepted");
		System.out.println("PASS: association row must be visible, named and dated");
	}
}

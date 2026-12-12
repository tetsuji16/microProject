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
	}
}

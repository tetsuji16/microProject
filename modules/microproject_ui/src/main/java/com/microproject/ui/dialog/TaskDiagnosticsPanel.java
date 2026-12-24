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
package com.microproject.ui.dialog;

import java.awt.Component;
import java.util.Locale;

import javax.swing.BorderFactory;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;

import com.microproject.model.task.ScheduleDiagnosticsService;
import com.microproject.model.task.Task;
import com.microproject.i18n.Messages;

/** Read-only diagnostics table for a task's current schedule. */
final class TaskDiagnosticsPanel extends JScrollPane {
	private static final long serialVersionUID = 1L;
	private static final int SEVERITY_WIDTH = 70;

	TaskDiagnosticsPanel(Task task) {
		super(createTable(task));
		setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
	}

	private static JTable createTable(Task task) {
		String[] columns = {
			Messages.getString("TaskInformationDialog.Severity"),
			Messages.getString("TaskInformationDialog.Issue"),
			Messages.getString("TaskInformationDialog.Cause"),
			Messages.getString("TaskInformationDialog.Recommendation")
		};
		DefaultTableModel model = new DefaultTableModel(columns, 0) {
			private static final long serialVersionUID = 1L;
			@Override public boolean isCellEditable(int row, int column) { return false; }
			@Override public Class<?> getColumnClass(int column) {
				return column == 0 ? ScheduleDiagnosticsService.Severity.class : String.class;
			}
		};
		for (var issue : new ScheduleDiagnosticsService().diagnose(task)) {
			String key = "diagnostic." + issue.type().name().toLowerCase(Locale.ROOT);
			model.addRow(new Object[] { issue.severity(), UsabilityStrings.text(key + ".summary"),
					UsabilityStrings.text(key + ".cause"), UsabilityStrings.text(key + ".recommendation") });
		}
		JTable table = new JTable(model) {
			private static final long serialVersionUID = 1L;
			@Override public void doLayout() {
				super.doLayout();
				fitRowHeights(this);
			}
		};
		WrappedTextRenderer renderer = new WrappedTextRenderer();
		table.setDefaultRenderer(ScheduleDiagnosticsService.Severity.class, renderer);
		table.setDefaultRenderer(String.class, renderer);
		TableColumn severity = table.getColumnModel().getColumn(0);
		severity.setPreferredWidth(SEVERITY_WIDTH);
		severity.setMaxWidth(SEVERITY_WIDTH + 10);
		table.setAutoCreateRowSorter(true);
		table.getAccessibleContext().setAccessibleName(Messages.getString("TaskInformationDialog.Diagnostics"));
		return table;
	}

	/** The word for the severity in the language of the user interface. */
	static String severityName(ScheduleDiagnosticsService.Severity severity) {
		return UsabilityStrings.text("diagnostic.severity." + severity.name().toLowerCase(Locale.ROOT));
	}

	/** One problem as a paragraph: severity, summary and advice. */
	static String describe(ScheduleDiagnosticsService.Issue issue) {
		String key = "diagnostic." + issue.type().name().toLowerCase(Locale.ROOT);
		return Messages.format("Format.labelValue", severityName(issue.severity()), UsabilityStrings.text(key + ".summary"))
			+ "\n" + UsabilityStrings.text(key + ".recommendation");
	}

	private static void fitRowHeights(JTable table) {
		for (int row = 0; row < table.getRowCount(); row++) {
			int height = 24;
			for (int column = 0; column < table.getColumnCount(); column++)
				height = Math.max(height, table.prepareRenderer(table.getCellRenderer(row, column), row, column).getPreferredSize().height);
			if (table.getRowHeight(row) != height) table.setRowHeight(row, height);
		}
	}

	/** Shows the whole text of a cell on as many lines as the column needs. */
	private static final class WrappedTextRenderer extends JTextArea implements TableCellRenderer {
		private static final long serialVersionUID = 1L;

		WrappedTextRenderer() {
			setLineWrap(true);
			setWrapStyleWord(true);
			setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
		}

		@Override
		public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focused, int row, int column) {
			setText(value instanceof ScheduleDiagnosticsService.Severity severity ? severityName(severity) : String.valueOf(value));
			setFont(table.getFont());
			setForeground(selected ? table.getSelectionForeground() : table.getForeground());
			setBackground(selected ? table.getSelectionBackground() : table.getBackground());
			// The width decides how many lines there are, and so the preferred height.
			setSize(table.getColumnModel().getColumn(column).getWidth(), Short.MAX_VALUE);
			return this;
		}
	}
}

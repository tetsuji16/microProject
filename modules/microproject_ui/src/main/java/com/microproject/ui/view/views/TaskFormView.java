/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.text.FieldPosition;
import java.text.NumberFormat;
import java.util.ResourceBundle;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.table.DefaultTableModel;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationFormat;
import com.microproject.field.Field;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.undo.UndoController;
import com.microproject.workspace.WorkspaceSetting;

import static com.microproject.ui.menu.MenuActionConstants.ACTION_TASK_FORM;

/** The Task Form belongs to one document; it never uses the application's last selected task. */
public final class TaskFormView extends JPanel implements BaseView {
	private static final long serialVersionUID = 1L;
	private static final String[] TASK_FIELDS = {
		"Field.name", "Field.duration", "Field.start", "Field.finish", "Field.effortDriven"
	};
	private final Project project;
	private final JLabel rowState = new JLabel();
	private final JTextField[] fields = new JTextField[TASK_FIELDS.length];
	private final DefaultTableModel assignments;
	private final DefaultTableModel predecessors;

	public TaskFormView(Project project) {
		super(new BorderLayout(0, 6));
		this.project = project;
		setName(ACTION_TASK_FORM);
		setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
		JPanel header = new JPanel(new BorderLayout(0, 4));
		JPanel fieldList = new JPanel(new GridLayout(2, fields.length, 6, 2));
		for (int i = 0; i < fields.length; i++) {
			JLabel label = new JLabel(Messages.getString(TASK_FIELDS[i]));
			JTextField input = new JTextField(8);
			input.setName(TASK_FIELDS[i]);
			input.setEditable(false);
			label.setLabelFor(input);
			fieldList.add(label);
			fields[i] = input;
		}
		for (JTextField field : fields)
			fieldList.add(field);
		header.add(rowState, BorderLayout.NORTH);
		header.add(fieldList, BorderLayout.CENTER);
		add(header, BorderLayout.NORTH);

		assignments = readModel(label("TaskForm.resources"), label("TaskForm.units"));
		predecessors = readModel(label("TaskForm.predecessors"), label("TaskForm.dependencyType"),
			Messages.getString("Field.lag"));
		JPanel grids = new JPanel(new GridLayout(1, 2, 6, 0));
		grids.add(table("TaskForm.assignments", assignments));
		grids.add(table("TaskForm.dependencies", predecessors));
		add(grids, BorderLayout.CENTER);
		showSelection(null);
	}

	private static String label(String key) {
		return ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString(key);
	}

	private static DefaultTableModel readModel(String... columns) {
		return new DefaultTableModel(columns, 0) {
			@Override public boolean isCellEditable(int row, int col) { return false; }
		};
	}

	private static JScrollPane table(String name, DefaultTableModel model) {
		JTable table = new JTable(model);
		table.setName(name);
		table.setFillsViewportHeight(true);
		return new JScrollPane(table);
	}

	public void showSelection(Node row) {
		Task task = row != null && !row.isVoid() && row.getImpl() instanceof Task selected ? selected : null;
		rowState.setText(task == null ? label("TaskForm.selectTask") : task.getId() + "  " + task.getName());
		for (int i = 0; i < fields.length; i++) {
			Field field = Configuration.getFieldFromId(TASK_FIELDS[i]);
			fields[i].setText(task == null || field == null ? "" : field.getText(task, null));
		}
		assignments.setRowCount(0);
		predecessors.setRowCount(0);
		if (task instanceof NormalTask normal) {
			for (var value : normal.getAssignments()) {
				if (value instanceof Assignment assignment && assignment.getResource() != null
						&& !assignment.isDefault()) {
					assignments.addRow(new Object[] { assignment.getResource().getName(),
						NumberFormat.getPercentInstance().format(assignment.getUnits()) });
				}
			}
		}
		if (task != null) {
			for (var value : task.getPredecessorList()) {
				if (value instanceof Dependency relation && relation.getPredecessor() instanceof Task prior) {
					String lag = ((DurationFormat) DurationFormat.getSignedInstance()).format(
						new Duration(relation.getLag()), new StringBuffer(), new FieldPosition(0),
						task.getProject().getDurationDefaults()).toString();
					predecessors.addRow(new Object[] { prior.getId() + "  " + prior.getName(),
						DependencyType.mapValueToString(relation.getDependencyType()), lag });
				}
			}
		}
	}

	@Override public UndoController getUndoController() { return project.getUndoController(); }
	@Override public void zoomIn() {}
	@Override public void zoomOut() {}
	@Override public void scrollToTask() {}
	@Override public boolean canZoomIn() { return false; }
	@Override public boolean canZoomOut() { return false; }
	@Override public boolean canScrollToTask() { return false; }
	@Override public int getScale() { return -1; }
	@Override public SpreadSheet getSpreadSheet() { return null; }
	@Override public boolean hasNormalMinWidth() { return true; }
	@Override public String getViewName() { return ACTION_TASK_FORM; }
	@Override public boolean showsTasks() { return true; }
	@Override public boolean showsResources() { return false; }
	@Override public void onActivate(boolean activate) { if (!activate) showSelection(null); }
	@Override public boolean isPrintable() { return false; }
	@Override public void cleanUp() { removeAll(); }
	@Override public NodeModelCache getCache() { return null; }
	@Override public WorkspaceSetting createWorkspace(int context) { return null; }
	@Override public void restoreWorkspace(WorkspaceSetting workspace, int context) {}
}

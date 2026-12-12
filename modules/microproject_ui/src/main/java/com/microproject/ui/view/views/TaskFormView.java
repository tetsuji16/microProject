/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.text.FieldPosition;
import java.text.NumberFormat;
import java.text.ParseException;
import java.util.ResourceBundle;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.InputVerifier;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.DurationFormat;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.model.task.TaskSheetScheduleWorkflow;
import com.microproject.node.Node;
import com.microproject.ui.frame.DocumentFrame;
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

	// Editing support
	private final UndoController undoController;
	private final DocumentFrame documentFrame;
	private UndoController.Session editSession;
	private Task editingTask;
	private boolean accepting;
	private JButton okButton;
	private JButton nextButton;
	private JButton cancelButton;
	private JPanel buttonPanel;
	private boolean hasUncommittedEdits;

	public TaskFormView(Project project, DocumentFrame documentFrame) {
		super(new BorderLayout(0, 6));
		this.project = project;
		this.documentFrame = documentFrame;
		this.undoController = project.getUndoController();
		setName(ACTION_TASK_FORM);
		setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));

		// Header with task fields
		JPanel header = new JPanel(new BorderLayout(0, 4));
		JPanel fieldList = new JPanel(new GridLayout(2, fields.length, 6, 2));
		for (int i = 0; i < fields.length; i++) {
			JLabel label = new JLabel(Messages.getString(TASK_FIELDS[i]));
			JTextField input = new JTextField(8);
			input.setName(TASK_FIELDS[i]);
			input.setEditable(true); // Make editable for Task Form
			label.setLabelFor(input);
			fieldList.add(label);
			fields[i] = input;
			// Add input verifier for validation
			addFieldVerifier(input, TASK_FIELDS[i]);
			// Track edits via document listener
			input.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
				@Override public void insertUpdate(javax.swing.event.DocumentEvent e) { onFieldEdited(); }
				@Override public void removeUpdate(javax.swing.event.DocumentEvent e) { onFieldEdited(); }
				@Override public void changedUpdate(javax.swing.event.DocumentEvent e) { onFieldEdited(); }
			});
		}
		for (JTextField field : fields) {
			fieldList.add(field);
		}
		header.add(rowState, BorderLayout.NORTH);
		header.add(fieldList, BorderLayout.CENTER);
		add(header, BorderLayout.NORTH);

		// Assignments and predecessors tables (read-only for now)
		assignments = readModel(label("TaskForm.resources"), label("TaskForm.units"));
		predecessors = readModel(label("TaskForm.predecessors"), label("TaskForm.dependencyType"),
			Messages.getString("Field.lag"));
		JPanel grids = new JPanel(new GridLayout(1, 2, 6, 0));
		grids.add(table("TaskForm.assignments", assignments));
		grids.add(table("TaskForm.dependencies", predecessors));
		add(grids, BorderLayout.CENTER);

		// Button panel (OK, Next, Cancel)
		buttonPanel = new JPanel();
		buttonPanel.setLayout(new BoxLayout(buttonPanel, BoxLayout.X_AXIS));
		buttonPanel.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
		buttonPanel.add(Box.createHorizontalGlue());

		okButton = new JButton(Messages.getString("TaskForm.button.ok"));
		okButton.addActionListener(e -> onOk());
		buttonPanel.add(okButton);

		nextButton = new JButton(Messages.getString("TaskForm.button.next"));
		nextButton.addActionListener(e -> onNext());
		buttonPanel.add(Box.createHorizontalStrut(6));
		buttonPanel.add(nextButton);

		cancelButton = new JButton(Messages.getString("TaskForm.button.cancel"));
		cancelButton.addActionListener(e -> onCancel());
		buttonPanel.add(Box.createHorizontalStrut(6));
		buttonPanel.add(cancelButton);

		add(buttonPanel, BorderLayout.SOUTH);

		showSelection(null);
		updateButtonState();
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

	private void addFieldVerifier(JTextField textField, String fieldId) {
		textField.setInputVerifier(new InputVerifier() {
			@Override
			public boolean verify(JComponent input) {
				if (!isEnabled()) return true;
				String text = ((JTextField) input).getText();
				Field field = Configuration.getFieldFromId(fieldId);
				if (field == null) return true;
				try {
					// Use a FieldContext with task sheet rules for schedule fields
					FieldContext context = new FieldContext();
					if (TaskSheetScheduleWorkflow.isScheduleField(fieldId)) {
						context.setTaskSheetUpdate(true);
					}
					context.setDurationDefaultsResolver(project::getDurationDefaults);
					field.setText(editingTask, text, context);
					return true;
				} catch (FieldParseException e) {
					input.setToolTipText(e.getMessage());
					return false;
				}
			}

			@Override
			public boolean shouldYieldFocus(JComponent input) {
				if (!verify(input)) {
					JOptionPane.showMessageDialog(TaskFormView.this,
						((JTextField) input).getToolTipText(),
						Messages.getString("Message.invalidInput"),
						JOptionPane.ERROR_MESSAGE);
					return false;
				}
				return true;
			}
		});
	}

	public void showSelection(Node row) {
		// If there are uncommitted edits, prompt before switching
		if (hasUncommittedEdits && editingTask != null) {
			if (row == null || row.getImpl() != editingTask) {
				if (!promptDiscardChanges()) {
					return; // User chose to continue editing
				}
				// User chose to discard - rollback and continue
				rollbackEdits();
			}
		}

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

		editingTask = task;
		hasUncommittedEdits = false;
		updateButtonState();
	}

	private boolean promptDiscardChanges() {
		int result = JOptionPane.showConfirmDialog(this,
			Messages.getString("TaskForm.discardChanges"),
			Messages.getString("TaskForm.discardChanges.title"),
			JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
		return result == JOptionPane.YES_OPTION;
	}

	private void beginEditSession() {
		if (editSession != null || editingTask == null) return;
		editSession = undoController.beginSession();
	}

	private void endEditSession(boolean accept) {
		if (editSession == null) return;
		try {
			if (accept) editSession.commit(); else editSession.rollback();
		} catch (RuntimeException failure) {
			// Log but don't crash
		} finally {
			editSession = null;
		}
	}

	private void rollbackEdits() {
		endEditSession(false);
		hasUncommittedEdits = false;
		// Refresh the display with original values
		if (editingTask != null) {
			for (int i = 0; i < fields.length; i++) {
				Field field = Configuration.getFieldFromId(TASK_FIELDS[i]);
				fields[i].setText(field == null ? "" : field.getText(editingTask, null));
			}
		}
	}

	private void onOk() {
		if (!commitPendingEdits()) return;
		accepting = true;
		try {
			// Apply the field changes
			applyFieldChanges();
			endEditSession(true);
			hasUncommittedEdits = false;
		} finally {
			accepting = false;
		}
		updateButtonState();
	}

	private void onNext() {
		if (hasUncommittedEdits) {
			if (!commitPendingEdits()) return;
			accepting = true;
			try {
				applyFieldChanges();
				endEditSession(true);
				hasUncommittedEdits = false;
			} finally {
				accepting = false;
			}
		}
		// Move to next task in the top view
		moveToNextTask();
		updateButtonState();
	}

	private void onCancel() {
		if (hasUncommittedEdits) {
			rollbackEdits();
		}
		// Clear selection
		showSelection(null);
	}

	private boolean commitPendingEdits() {
		// Verify any pending text field edits
		for (JTextField field : fields) {
			if (field.getInputVerifier() != null && !field.getInputVerifier().shouldYieldFocus(field)) {
				return false;
			}
		}
		return true;
	}

	private void applyFieldChanges() {
		if (editingTask == null) return;
		// Apply field changes using Field.setText
		for (int i = 0; i < fields.length; i++) {
			String fieldId = TASK_FIELDS[i];
			Field field = Configuration.getFieldFromId(fieldId);
			if (field != null) {
				String text = fields[i].getText();
				try {
					FieldContext context = new FieldContext();
					if (TaskSheetScheduleWorkflow.isScheduleField(fieldId)) {
						context.setTaskSheetUpdate(true);
					}
					context.setDurationDefaultsResolver(project::getDurationDefaults);
					field.setText(editingTask, text, context);
				} catch (FieldParseException e) {
					// Invalid input - should have been caught by verifier
				}
			}
		}
	}

	private void moveToNextTask() {
		// Find the top spreadsheet and move selection to next task
		SpreadSheet sheet = getTopSpreadSheet();
		if (sheet != null && editingTask != null) {
			int currentRow = -1;
			for (int i = 0; i < sheet.getRowCount(); i++) {
				Node node = sheet.getNodeAtViewRow(i);
				if (node != null && node.getImpl() == editingTask) {
					currentRow = i;
					break;
				}
			}
			if (currentRow >= 0 && currentRow < sheet.getRowCount() - 1) {
				// Select next row
				sheet.setRowSelectionInterval(currentRow + 1, currentRow + 1);
				// The selection listener will call showSelection with the new task
			}
		}
	}

	private SpreadSheet getTopSpreadSheet() {
		if (documentFrame != null) {
			return documentFrame.getTopSpreadSheet();
		}
		return null;
	}

	private void updateButtonState() {
		boolean hasTask = editingTask != null;
		boolean readOnly = hasTask && (editingTask.isReadOnly() || editingTask.getOwningProject() == null);
		okButton.setEnabled(hasTask && !readOnly && hasUncommittedEdits);
		nextButton.setEnabled(hasTask && !readOnly);
		cancelButton.setEnabled(hasTask || hasUncommittedEdits);
		for (JTextField field : fields) {
			field.setEnabled(hasTask && !readOnly);
		}
	}

	// Called when a field is edited
	public void onFieldEdited() {
		if (editingTask != null && !editingTask.isReadOnly()) {
			hasUncommittedEdits = true;
			beginEditSession();
			updateButtonState();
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

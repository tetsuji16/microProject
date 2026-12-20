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
import java.util.List;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.logging.Level;
import java.util.logging.Logger;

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
import javax.swing.table.DefaultTableModel;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationFormat;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldConverter;
import com.microproject.field.FieldParseException;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.model.task.ProjectTaskSnapshot;
import com.microproject.model.task.TaskSheetScheduleWorkflow;
import com.microproject.node.model.NodeModel;
import com.microproject.undo.ScheduleEdit;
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
	private static final String[] STANDARD_FIELDS = {
		"Field.name", "Field.duration", "Field.start", "Field.finish", "Field.effortDriven"
	};
	private static final String[] DETAIL_FIELDS = {
		"Field.name", "Field.duration", "Field.start", "Field.finish", "Field.effortDriven",
		"Field.constraintType", "Field.constraintDate", "Field.deadline", "Field.wbs",
		"Field.actualStart", "Field.actualFinish", "Field.percentComplete"
	};
	private final String viewName;
	private final String[] taskFields;
	private final Project project;
	private final JLabel rowState = new JLabel();
	private final JTextField[] fields;
	private final DefaultTableModel assignments;
	private final DefaultTableModel predecessors;
	private final DefaultTableModel successors;

	// Editing support
	private static final Logger LOG = Logger.getLogger(TaskFormView.class.getName());
	private final String[] initial;
	private final Object[] expected;
	private Node editingRow;
	private long editingId;
	private boolean rendering;
	private final DocumentFrame documentFrame;
	private Task editingTask;
	private boolean accepting;
	private JButton okButton;
	private JButton nextButton;
	private JButton cancelButton;
	private JPanel buttonPanel;
	private boolean hasUncommittedEdits;

	public TaskFormView(Project project, DocumentFrame documentFrame) {
		this(project, documentFrame, false);
	}

	public TaskFormView(Project project, DocumentFrame documentFrame, boolean detailed) {
		super(new BorderLayout(0, 6));
		viewName = detailed ? "TaskDetailsForm" : ACTION_TASK_FORM;
		taskFields = detailed ? DETAIL_FIELDS : STANDARD_FIELDS;
		fields = new JTextField[taskFields.length];
		initial = new String[taskFields.length];
		expected = new Object[taskFields.length];
		this.project = project;
		this.documentFrame = documentFrame;
		setName(viewName);
		setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));

		// Header with task fields
		JPanel header = new JPanel(new BorderLayout(0, 4));
		int columns = detailed ? 4 : fields.length;
		JPanel fieldList = new JPanel(new GridLayout(detailed ? 0 : 2, columns, 6, 2));
		for (int i = 0; i < fields.length; i++) {
			JLabel label = new JLabel(Messages.getString(taskFields[i]));
			JTextField input = new JTextField(8);
			input.setName(taskFields[i]);
			input.setEditable(true);
			label.setLabelFor(input);
			if (detailed) {
				JPanel cell = new JPanel(new BorderLayout(0, 2));
				cell.add(label, BorderLayout.NORTH);
				cell.add(input, BorderLayout.CENTER);
				fieldList.add(cell);
			} else fieldList.add(label);
			fields[i] = input;
			// Add input verifier for validation
			addFieldVerifier(input, i);
			// Track edits via document listener
			input.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
				@Override public void insertUpdate(javax.swing.event.DocumentEvent e) { onFieldEdited(); }
				@Override public void removeUpdate(javax.swing.event.DocumentEvent e) { onFieldEdited(); }
				@Override public void changedUpdate(javax.swing.event.DocumentEvent e) { onFieldEdited(); }
			});
		}
		if (!detailed) for (JTextField field : fields) fieldList.add(field);
		header.add(rowState, BorderLayout.NORTH);
		header.add(fieldList, BorderLayout.CENTER);
		add(header, BorderLayout.NORTH);

		// Assignments and predecessors tables (read-only for now)
		assignments = readModel(label("TaskForm.resources"), label("TaskForm.units"));
		predecessors = readModel(label("TaskForm.predecessors"), label("TaskForm.dependencyType"),
			Messages.getString("Field.lag"));
		successors = detailed ? readModel(Messages.getString("Field.successors"), label("TaskForm.dependencyType"),
			Messages.getString("Field.lag")) : null;
		JPanel grids = new JPanel(new GridLayout(1, detailed ? 3 : 2, 6, 0));
		grids.add(table("TaskForm.assignments", assignments));
		grids.add(table("TaskForm.dependencies", predecessors));
		if (successors != null) grids.add(table("TaskDetailsForm.successors", successors));
		add(grids, BorderLayout.CENTER);

		// Button panel (OK, Next, Cancel)
		buttonPanel = new JPanel();
		buttonPanel.setLayout(new BoxLayout(buttonPanel, BoxLayout.X_AXIS));
		buttonPanel.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
		buttonPanel.add(Box.createHorizontalGlue());

		okButton = new JButton(label("TaskForm.button.ok"));
		okButton.setName("TaskForm.button.ok");
		okButton.addActionListener(e -> onOk());
		buttonPanel.add(okButton);

		nextButton = new JButton(label("TaskForm.button.next"));
		nextButton.setName("TaskForm.button.next");
		nextButton.addActionListener(e -> onNext());
		buttonPanel.add(Box.createHorizontalStrut(6));
		buttonPanel.add(nextButton);

		cancelButton = new JButton(label("TaskForm.button.cancel"));
		cancelButton.setName("TaskForm.button.cancel");
		cancelButton.setVerifyInputWhenFocusTarget(false);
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

	private FieldContext context() {
		FieldContext context = new FieldContext();
		context.setTaskSheetUpdate(true);
		context.setDurationDefaultsResolver(project::getDurationDefaults);
		return context;
	}

	private static Object currentValue(Task task, Field field, FieldContext context) {
		// The raw duration drops explicit display units (e.g. 1d vs 8h).
		return field.isDuration() && task instanceof NormalTask normal
			? normal.getDurationForDisplay() : field.getValue(task, context);
	}

	private boolean changed(int index) {
		return !Objects.equals(initial[index], fields[index].getText());
	}

	private Object validateDraft(int index, Field field, FieldContext context) throws FieldParseException {
		String text = fields[index].getText();
		Object value = field.isBoolean() ? field.parseYesNo(text) : text;
		// Compare durations and dates in the same units and representation
		// used by Field.setValue, rather than comparing text to a typed value.
		if (field.isDuration() || field.isDate())
			value = FieldConverter.convert(value, field.getDisplayType(), context);
		field.validateValue(value, context);
		return value;
	}

	private void addFieldVerifier(JTextField input, int index) {
		input.setInputVerifier(new InputVerifier() {
			@Override public boolean verify(JComponent component) {
				if (editingTask == null || !changed(index)) return true;
				try {
					validateDraft(index, Configuration.getFieldFromId(taskFields[index]), context());
					input.setToolTipText(null);
					return true;
				} catch (FieldParseException failure) {
					input.setToolTipText(failure.getMessage());
					return false;
				}
			}

			// Allow moving away from an invalid draft, especially to correct or cancel it.
			@Override public boolean shouldYieldFocus(JComponent source, JComponent target) {
				verify(source);
				return true;
			}
		});
	}

	public void showSelection(Node row) {
		if (accepting || rendering) return;
		if (hasUncommittedEdits && editingTask != null) {
			if (sameTask(row) || !promptDiscardChanges()) {
				updateButtonState();
				return;
			}
		}
		load(row);
	}

	private void load(Node row) {
		rendering = true;
		try {
			render(row);
		} finally {
			rendering = false;
		}
	}

	private void render(Node row) {
		Task task = row != null && !row.isVoid() && row.getImpl() instanceof Task selected ? selected : null;
		rowState.setText(task == null ? label("TaskForm.selectTask") : task.getId() + "  " + task.getName());
		for (int i = 0; i < fields.length; i++) {
			Field field = Configuration.getFieldFromId(taskFields[i]);
			fields[i].setText(task == null || field == null ? "" : field.getText(task, context()));
			fields[i].setToolTipText(null);
			initial[i] = fields[i].getText();
			expected[i] = task == null || field == null ? null : currentValue(task, field, context());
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
		if (successors != null) successors.setRowCount(0);
		if (task != null) {
			for (var value : task.getPredecessorList())
				if (value instanceof Dependency relation && relation.getPredecessor() instanceof Task prior)
					addRelation(predecessors, task, relation, prior);
			if (successors != null) {
				for (var value : task.getSuccessorList())
					if (value instanceof Dependency relation && relation.getSuccessor() instanceof Task next)
						addRelation(successors, task, relation, next);
			}
		}

		editingTask = task;
		editingRow = task == null ? null : row;
		editingId = task == null ? 0 : task.getUniqueId();
		hasUncommittedEdits = false;
		updateButtonState();
	}

	private static void addRelation(DefaultTableModel target, Task task, Dependency relation, Task other) {
		String lag = ((DurationFormat) DurationFormat.getSignedInstance()).format(
			new Duration(relation.getLag()), new StringBuffer(), new FieldPosition(0),
			task.getProject().getDurationDefaults()).toString();
		target.addRow(new Object[] { other.getId() + "  " + other.getName(),
			DependencyType.mapValueToString(relation.getDependencyType()), lag });
	}

	private boolean promptDiscardChanges() {
		String[] options = { javax.swing.UIManager.getString("OptionPane.yesButtonText"),
			javax.swing.UIManager.getString("OptionPane.noButtonText") };
		return JOptionPane.showOptionDialog(this, label("TaskForm.discardChanges"),
			label("TaskForm.discardChanges.title"), JOptionPane.YES_NO_OPTION,
			JOptionPane.WARNING_MESSAGE, null, options, options[1]) == 0;
	}

	private boolean sameTask(Node row) {
		return row != null && !row.isVoid() && row.getImpl() == editingTask && editingTask != null
			&& editingTask.getUniqueId() == editingId;
	}

	private Node selectedRow() {
		if (documentFrame == null) return editingRow;
		SpreadSheet sheet = getTopSpreadSheet();
		if (sheet == null || documentFrame.getActiveBottomView() != this) return null;
		int lead = sheet.getSelectionModel().getLeadSelectionIndex();
		int index = lead >= 0 && lead < sheet.getRowCount() && sheet.isRowSelected(lead) ? lead : sheet.getSelectedRow();
		return index < 0 || index >= sheet.getRowCount() ? null : sheet.getNodeAtViewRow(index);
	}

	private boolean writable() {
		return editingTask instanceof NormalTask task && sameTask(editingRow)
			&& task.getOwningProject() == project && task.getProject() == project
			&& !project.isReadOnly() && !task.isReadOnly() && !task.hasHistoricalFlatSchedule()
			&& !editingRow.isInSubproject() && project.getTaskModel().search(task) == editingRow
			&& project.getUndoController() != null;
	}

	private void onOk() {
		if (!hasUncommittedEdits || accepting) return;
		accepting = true;
		boolean[] committed = { false };
		long revision = project.getMutationState().revision();
		try {
			CollaborationSession session = project.getCollaborationSession();
			if (!writable() || !sameTask(selectedRow())) {
				rowState.setText(Messages.getString("Message.readOnlyTask"));
				return;
			}
			// Acquire the lease outside the project mutation barrier. A veto or invalid
			// draft releases only a newly acquired lease, not a pre-existing one.
			boolean accepted = session == null ? commit(null, committed)
				: session.runWithTaskEditLock(editingTask, () -> commit(session, committed), () -> committed[0]);
			if (!accepted) return;
		} catch (RuntimeException failure) {
			LOG.log(Level.WARNING, "Task form update failed", failure);
			if (!committed[0] || project.getMutationState().revision() == revision) {
				rowState.setText(Messages.getString("Message.invalidInput"));
				return;
			}
		} finally {
			accepting = false;
			updateButtonState();
		}
		load(selectedRow());
	}

	private boolean commit(CollaborationSession session, boolean[] committed) {
		try {
			project.runAtomicModelCommand(mark -> {
				// Never enter while another operation has deferred the scheduler.
				// Its final calculation would run outside this rollback boundary.
				if (project.getMultipleTransactionManager().getDepth() != 0
					|| !writable() || !sameTask(selectedRow()) || project.getCollaborationSession() != session)
					throw new FieldParseException(Messages.getString("Message.readOnlyTask"));
				FieldContext context = context();
				Object[] values = new Object[fields.length];
				boolean schedule = false;
				for (int i = 0; i < fields.length; i++) {
					Field field = Configuration.getFieldFromId(taskFields[i]);
					if (field == null || !Objects.deepEquals(expected[i], currentValue(editingTask, field, context)))
						throw new FieldParseException(Messages.getString("Message.invalidInput"));
					if (!changed(i)) continue;
					if (!supportsDraftField(i) || field.isReadOnly(editingRow, project.getTaskModel(), context))
						throw new FieldParseException(Messages.getString("Message.readOnlyTask"));
					Object value = validateDraft(i, field, context);
					if (Objects.deepEquals(value, expected[i])) continue;
					// Date-only formats omit the time of day. An alternative spelling
					// of the displayed date should not move the task to a default hour.
					if (field.isDate() && !initial[i].isBlank()
						&& value.equals(FieldConverter.convert(initial[i], field.getDisplayType(), context))) continue;
					values[i] = value;
					schedule |= snapshotScheduleField(taskFields[i]);
				}
				if (java.util.Arrays.stream(values).allMatch(Objects::isNull)) return false;
				apply(values, schedule, context);
				mark.run();
				committed[0] = true;
				return true;
			}, Boolean.TRUE::equals, result -> result);
			return true;
		} catch (FieldParseException invalid) {
			rowState.setText(invalid.getMessage());
			return false;
		}
	}

	private void apply(Object[] values, boolean schedule, FieldContext context) throws FieldParseException {
		// A duration or date can change other tasks. Capture the exact schedule once,
		// not per field. Scalar-only edits use their ordinary model history.
		String oldName = editingTask.getName();
		NormalTask task = (NormalTask) editingTask;
		boolean oldEffort = task.isEffortDriven();
		long oldDeadline = task.getDeadline();
		ProjectTaskSnapshot before = schedule ? ProjectTaskSnapshot.capture(project) : null;
		var states = schedule ? ProjectTaskSnapshot.captureCalculationStates(project) : null;
		context.setNoDirty(true);
		try {
			for (int i = 0; i < fields.length; i++) {
				if (values[i] == null) continue;
				Field field = Configuration.getFieldFromId(taskFields[i]);
				if (field.isReadOnly(editingRow, project.getTaskModel(), context))
					throw new FieldParseException(Messages.getString("Message.readOnlyTask"));
				boolean scheduled = snapshotScheduleField(taskFields[i]);
				project.getTaskModel().setFieldValue(field, editingRow, this, values[i], context,
					scheduled ? NodeModel.EVENT : NodeModel.NORMAL);
			}
			if (schedule)
				ScheduleEdit.postExactProjectSnapshotEdit(project, before, states,
					ProjectTaskSnapshot.captureCalculationStates(project), this, List.of(editingTask));
			editingTask.setDirty(true);
		} catch (FieldParseException | RuntimeException | Error failure) {
			if (before != null) {
				before.restoreExact(project, this);
				states.forEach(Task::setCalculationStateCount);
			}
			if (!Objects.equals(oldName, editingTask.getName())) editingTask.setName(oldName);
			if (oldEffort != task.isEffortDriven()) task.setEffortDriven(oldEffort);
			if (oldDeadline != task.getDeadline()) task.setDeadline(oldDeadline);
			throw failure;
		} finally {
			context.setNoDirty(false);
		}
	}

	private void onNext() {
		if (!hasUncommittedEdits && sameTask(selectedRow())) moveToNextTask();
	}

	private void onCancel() {
		load(selectedRow());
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
			if (currentRow < 0) return;
			for (int i = currentRow + 1; i < sheet.getRowCount(); i++) {
				Node row = sheet.getNodeAtViewRow(i);
				if (row != null && !row.isVoid() && row.getImpl() instanceof Task) {
					sheet.setRowSelectionInterval(i, i);
					sheet.scrollRectToVisible(sheet.getCellRect(i, 0, true));
					return;
				}
			}
		}
	}

	private SpreadSheet getTopSpreadSheet() {
		if (documentFrame != null) {
			return documentFrame.getTopSpreadSheet();
		}
		return null;
	}

	private boolean supportsDraftField(int index) {
		if (index < STANDARD_FIELDS.length || "Field.deadline".equals(taskFields[index])) return true;
		if (!"Field.constraintDate".equals(taskFields[index]) || editingTask == null) return false;
		var kind = editingTask.getConstraintTypeKind();
		return kind != com.microproject.schedule.ConstraintType.Kind.ASAP
			&& kind != com.microproject.schedule.ConstraintType.Kind.ALAP;
	}

	private static boolean snapshotScheduleField(String id) {
		return TaskSheetScheduleWorkflow.isScheduleField(id) || "Field.constraintDate".equals(id);
	}

	private void updateButtonState() {
		boolean editable = writable();
		okButton.setEnabled(editable && hasUncommittedEdits && sameTask(selectedRow()));
		nextButton.setEnabled(editingTask != null && !hasUncommittedEdits);
		cancelButton.setEnabled(hasUncommittedEdits);
		for (int i = 0; i < fields.length; i++) {
			Field field = Configuration.getFieldFromId(taskFields[i]);
			boolean writableField = editable && supportsDraftField(i) && field != null
				&& !field.isReadOnly(editingRow, project.getTaskModel(), context());
			fields[i].setEnabled(writableField || i >= STANDARD_FIELDS.length && editingTask != null && field != null);
			fields[i].setEditable(writableField);
		}
	}

	public void onFieldEdited() {
		if (rendering || accepting || editingTask == null) return;
		hasUncommittedEdits = false;
		for (int i = 0; i < fields.length; i++) hasUncommittedEdits |= changed(i);
		updateButtonState();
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
	@Override public String getViewName() { return viewName; }
	@Override public boolean showsTasks() { return true; }
	@Override public boolean showsResources() { return false; }
	@Override public void onActivate(boolean activate) { if (!activate) showSelection(null); }
	@Override public boolean isPrintable() { return false; }
	@Override public void cleanUp() { removeAll(); }
	@Override public NodeModelCache getCache() { return null; }
	@Override public WorkspaceSetting createWorkspace(int context) { return null; }
	@Override public void restoreWorkspace(WorkspaceSetting workspace, int context) {}
}

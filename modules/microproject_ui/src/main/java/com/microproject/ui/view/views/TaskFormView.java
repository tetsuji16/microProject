/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.text.FieldPosition;
import java.text.MessageFormat;
import java.text.NumberFormat;
import java.util.ArrayList;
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
import javax.swing.JComboBox;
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
import com.microproject.field.FieldTextParser;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.model.task.ProjectTaskSnapshot;
import com.microproject.model.task.TaskSheetScheduleWorkflow;
import com.microproject.node.model.NodeModel;
import com.microproject.undo.ScheduleEdit;
import com.microproject.node.Node;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.spreadsheet.SheetNameTarget;
import com.microproject.ui.util.DateFieldSupport;
import com.microproject.ui.view.spreadsheet.SheetCellResolver;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.undo.UndoController;
import com.microproject.workspace.WorkspaceSetting;

import static com.microproject.ui.menu.MenuActionConstants.ACTION_TASK_DETAILS_FORM;
import static com.microproject.ui.menu.MenuActionConstants.ACTION_TASK_FORM;

/** The Task Form belongs to one document; it never uses the application's last selected task. */
public final class TaskFormView extends JPanel implements BaseView {

	private static final long serialVersionUID = 1L;
	private static final String[] BASIC_FIELDS = {
		"Field.name", "Field.duration", "Field.start", "Field.finish", "Field.effortDriven"
	};
	/** The Task Details Form adds tracking and scheduling fields to the Task Form fields. */
	private static final String[] DETAIL_FIELDS = {
		"Field.name", "Field.duration", "Field.start", "Field.finish", "Field.effortDriven",
		"Field.constraintType", "Field.constraintDate", "Field.deadline", "Field.percentComplete",
		"Field.priority", "Field.wbs"
	};
	/**
	 * Fields that {@link TaskSheetScheduleWorkflow#isScheduleField} does not cover but whose change
	 * can still move this or other tasks in this form, so they are undone as one exact schedule snapshot.
	 */
	private static final java.util.Set<String> DETAIL_SCHEDULE_EXTRAS = java.util.Set.of(
		"Field.constraintType", "Field.constraintDate", "Field.percentComplete");
	private final String[] TASK_FIELDS;
	private final String viewName;
	private final Project project;
	private final JLabel rowState = new JLabel();
	private final JTextField[] fields;
	private final DefaultTableModel assignments;
	private final DefaultTableModel predecessors;
	/** Null on the basic Task Form, which lists predecessors only. */
	private final DefaultTableModel successors;

	// Editing support
	private static final Logger LOG = Logger.getLogger(TaskFormView.class.getName());
	private final JComboBox<Object>[] choices;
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

	/** @param details true for the Task Details Form, false for the basic Task Form */
	public TaskFormView(Project project, DocumentFrame documentFrame, boolean details) {
		super(new BorderLayout(0, 6));
		this.project = project;
		this.documentFrame = documentFrame;
		this.TASK_FIELDS = details ? DETAIL_FIELDS : BASIC_FIELDS;
		this.viewName = details ? ACTION_TASK_DETAILS_FORM : ACTION_TASK_FORM;
		this.fields = new JTextField[TASK_FIELDS.length];
		@SuppressWarnings("unchecked") JComboBox<Object>[] boxes = new JComboBox[TASK_FIELDS.length];
		this.choices = boxes;
		this.initial = new String[TASK_FIELDS.length];
		this.expected = new Object[TASK_FIELDS.length];
		setName(viewName);
		setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));

		// Header with task fields
		JPanel header = new JPanel(new BorderLayout(0, 4));
		int perRow = Math.min(fields.length, 6);
		int groups = (fields.length + perRow - 1) / perRow;
		JPanel fieldList = new JPanel(new GridLayout(2 * groups, perRow, 6, 2));
		JLabel[] labels = new JLabel[fields.length];
		for (int i = 0; i < fields.length; i++) {
			labels[i] = new JLabel(Messages.getString(TASK_FIELDS[i]));
			JTextField input = new JTextField(8);
			input.setName(TASK_FIELDS[i]);
			input.setEditable(true);
			labels[i].setLabelFor(input);
			fields[i] = input;
			Field selectField = Configuration.getFieldFromId(TASK_FIELDS[i]);
			if ("Field.constraintType".equals(TASK_FIELDS[i]) && selectField != null && selectField.getOptions(null) != null) {
				// Constraint type is a drop-down, filled from the field's own option list as in the task sheet.
				JComboBox<Object> box = new JComboBox<>(selectField.getOptions(null));
				box.setEditable(false);
				box.setSelectedItem(null);
				box.setName(TASK_FIELDS[i]);
				input.setName(TASK_FIELDS[i] + ".draft");
				labels[i].setLabelFor(box);
				choices[i] = box;
				box.addActionListener(e -> {
					if (!rendering && box.getSelectedItem() != null) input.setText(String.valueOf(box.getSelectedItem()));
				});
			}
			// Add input verifier for validation
			addFieldVerifier(input, i);
			// Track edits via document listener
			input.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
				@Override public void insertUpdate(javax.swing.event.DocumentEvent e) { onFieldEdited(); }
				@Override public void removeUpdate(javax.swing.event.DocumentEvent e) { onFieldEdited(); }
				@Override public void changedUpdate(javax.swing.event.DocumentEvent e) { onFieldEdited(); }
			});
		}
		for (int start = 0; start < fields.length; start += perRow) {
			for (int c = 0; c < perRow; c++)
				fieldList.add(start + c < fields.length ? labels[start + c] : new JLabel());
			for (int c = 0; c < perRow; c++)
				fieldList.add(start + c >= fields.length ? new JLabel()
					: choices[start + c] != null ? choices[start + c] : fields[start + c]);
		}
		header.add(rowState, BorderLayout.NORTH);
		header.add(fieldList, BorderLayout.CENTER);
		add(header, BorderLayout.NORTH);

		// Assignments and dependency tables (read-only for now)
		assignments = readModel(label("TaskForm.resources"), label("TaskForm.units"));
		predecessors = dependencyModel("TaskForm.predecessors");
		successors = details ? dependencyModel("TaskForm.successors") : null;
		JPanel grids = new JPanel(new GridLayout(1, details ? 3 : 2, 6, 0));
		grids.add(table("TaskForm.assignments", assignments));
		grids.add(table("TaskForm.dependencies", predecessors));
		if (successors != null) grids.add(table("TaskForm.successorDependencies", successors));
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

	private static boolean isScheduleAffecting(String id) {
		return TaskSheetScheduleWorkflow.isScheduleField(id) || DETAIL_SCHEDULE_EXTRAS.contains(id);
	}

	private static String label(String key) {
		return ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString(key);
	}

	private static DefaultTableModel readModel(String... columns) {
		return new DefaultTableModel(columns, 0) {
			@Override public boolean isCellEditable(int row, int col) { return false; }
		};
	}

	private static DefaultTableModel dependencyModel(String titleKey) {
		return readModel(label(titleKey), label("TaskForm.dependencyType"), Messages.getString("Field.lag"));
	}

	private static void addDependencyRow(DefaultTableModel model, Task selected, Task other, Dependency relation) {
		String lag = ((DurationFormat) DurationFormat.getSignedInstance()).format(
			new Duration(relation.getLag()), new StringBuffer(), new FieldPosition(0),
			selected.getProject().getDurationDefaults()).toString();
		model.addRow(new Object[] { other.getId() + "  " + other.getName(),
			DependencyType.mapValueToString(relation.getDependencyType()), lag });
	}

	private static JScrollPane table(String name, DefaultTableModel model) {
		JTable table = new JTable(model);
		table.setName(name);
		table.setFillsViewportHeight(true);
		table.setPreferredScrollableViewportSize(new Dimension(150, 4 * table.getRowHeight()));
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

	private java.util.Date referenceDate(Field field, FieldContext context) {
		// Follow the owning top sheet's visible row order, even for a form-only (hidden) column.
		SpreadSheet sheet = getTopSpreadSheet();
		java.util.Date previous = null;
		if (sheet != null) {
			for (int row = 0; row < sheet.getRowCount(); row++) {
				Node node = sheet.getNodeAtViewRow(row);
				if (node != editingRow) continue;
				SheetCellResolver resolver = SheetCellResolver.of(sheet);
				var cell = resolver == null ? null : resolver.resolve(row, field);
				if (cell != null) return DateFieldSupport.referenceDateFromPreviousRows(sheet, row, cell.viewColumn());
				// A hidden column still follows the same grouped/filtered sheet projection and context.
				if (!(sheet.getModel() instanceof com.microproject.ui.view.spreadsheet.SpreadSheetModel model)
						|| model.getCache() == null) return null;
				for (int prior = row - 1; prior >= 0; prior--) {
					Node previousNode = sheet.getNodeAtViewRow(prior);
					if (previousNode == null || previousNode.isVoid()) continue;
					Object value = field.getValue(previousNode, model.getCache().getWalkersModel(), model.getFieldContext());
					if (value instanceof java.util.Date date && !com.microproject.util.DateTime.getZeroDate().equals(date)) return date;
				}
				return null;
			}
			return null;
		}
		var nodes = project.getTaskModel().iterator();
		while (nodes.hasNext()) {
			Node node = nodes.next();
			if (node == editingRow) return previous;
			previous = priorDate(node, field, context, previous);
		}
		return null;
	}

	private java.util.Date priorDate(Node node, Field field, FieldContext context, java.util.Date previous) {
		if (node == null || !(node.getImpl() instanceof Task)) return previous;
		Object value = field.getValue(node, project.getTaskModel(), context);
		return value instanceof java.util.Date date && !com.microproject.util.DateTime.getZeroDate().equals(date) ? date : previous;
	}

	private Object validateDraft(int index, Field field, FieldContext context) throws FieldParseException {
		return validateInput(fields[index].getText(), field, context);
	}

	private Object validateInput(String text, Field field, FieldContext context) throws FieldParseException {
		Object value = field.isBoolean() ? field.parseYesNo(text) : text;
		// Compare durations and dates in the same units and representation
		// used by Field.setValue, rather than comparing text to a typed value.
		if (field.isDate()) {
			try {
				value = DateFieldSupport.resolveYearless(field, text, () -> referenceDate(field, context));
			} catch (IllegalArgumentException invalid) {
				throw new FieldParseException(invalid.getMessage(), invalid);
			}
		}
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
					validateDraft(index, Configuration.getFieldFromId(TASK_FIELDS[index]), context());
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
			Field field = Configuration.getFieldFromId(TASK_FIELDS[i]);
			fields[i].setText(task == null || field == null ? "" : field.getText(task, context()));
			fields[i].setToolTipText(null);
			if (choices[i] != null) choices[i].setSelectedItem(fields[i].getText().isEmpty() ? null : fields[i].getText());
			initial[i] = fields[i].getText();
			expected[i] = task == null || field == null ? null : currentValue(task, field, context());
		}
		assignments.setRowCount(0);
		predecessors.setRowCount(0);
		if (successors != null) successors.setRowCount(0);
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
				if (value instanceof Dependency relation && relation.getPredecessor() instanceof Task prior)
					addDependencyRow(predecessors, task, prior, relation);
			}
		}
		if (task != null && successors != null) {
			for (var value : task.getSuccessorList()) {
				if (value instanceof Dependency relation && relation.getSuccessor() instanceof Task next)
					addDependencyRow(successors, task, next, relation);
			}
		}

		editingTask = task;
		editingRow = task == null ? null : row;
		editingId = task == null ? 0 : task.getUniqueId();
		hasUncommittedEdits = false;
		updateButtonState();
	}

	/** Whether hiding this form would lose input that OK has not confirmed. */
	public boolean hasDraft() {
		return hasUncommittedEdits && editingTask != null;
	}

	/** Asks whether the draft may be dropped because the form is about to be hidden. */
	public boolean confirmDiscardOnClose() {
		return promptDiscardChanges("TaskForm.discardOnClose");
	}

	/**
	 * Asks whether the draft may be dropped because its document is about to close. Quitting can ask this for a
	 * document that is not in front, so the question names the document.
	 */
	public boolean confirmDiscardOnDocumentClose() {
		return promptDiscard(MessageFormat.format(label("TaskForm.discardOnDocumentClose"),
			ProjectFactory.getDisplayNameForSavePrompt(project)));
	}

	public void discardDraft() {
		load(null);
	}

	/** Drops the draft and shows the selected task again, for a form that stays open. */
	public void resetDraft() {
		load(selectedRow());
	}

	/**
	 * Input that OK has not confirmed, for the form of a rebuilt screen. {@code expected} holds the task values the
	 * input was typed over, so OK still refuses it when the task has changed since.
	 */
	public record Draft(Node row, List<Object> expected, List<Input> inputs) {
		/** @param value what the text means, or null when the field cannot read it */
		record Input(int index, String text, Object value) { }
	}

	/** @return the draft, or null when there is none; the form keeps it */
	public Draft captureDraft() {
		if (!hasDraft()) return null;
		List<Draft.Input> inputs = new ArrayList<>();
		for (int i = 0; i < fields.length; i++)
			if (changed(i))
				inputs.add(new Draft.Input(i, fields[i].getText(),
					meaning(Configuration.getFieldFromId(TASK_FIELDS[i]), fields[i].getText())));
		return new Draft(editingRow, java.util.Arrays.asList(expected.clone()), inputs);
	}

	/** Shows the task of {@code draft} with the input that another instance of this form held. */
	public void restoreDraft(Draft draft) {
		load(draft.row());
		draft.expected().toArray(expected);
		for (Draft.Input input : draft.inputs()) {
			int i = input.index();
			String text = textFor(input, Configuration.getFieldFromId(TASK_FIELDS[i]));
			if (choices[i] != null) choices[i].setSelectedItem(text);
			fields[i].setText(text);
		}
	}

	private Object meaning(Field field, String text) {
		if (field == null) return null;
		try {
			Object value = validateInput(text, field, context());
			if (field.hasOptions()) return field.mapStringToValue(text);
			return field.isPercent() ? FieldTextParser.parsePercentText(text) : value;
		} catch (FieldParseException unreadable) {
			return null;
		}
	}

	/**
	 * The input for the language now on screen, which can read the typed text as another date or number. Keeps the
	 * text as typed where it still means the same, and otherwise takes the first spelling that does.
	 */
	private String textFor(Draft.Input input, Field field) {
		Object value = input.value();
		if (value == null || value instanceof String) return input.text();
		String shown = field.toExternalText(value, null, context());
		// The typed Yes or No reads in every language, but only one belongs to the screen.
		if (value instanceof Boolean) return shown;
		List<String> spellings = new ArrayList<>();
		addNumberSpellings(spellings, input.text());
		// The unit belongs to the language it was typed in.
		if (value instanceof com.microproject.datatype.Duration)
			addNumberSpellings(spellings, input.text().replaceFirst("\\D+$", "") + shown.replaceFirst(".*\\d", ""));
		spellings.add(shown);
		if (field.isPercent()) {
			NumberFormat percent = NumberFormat.getPercentInstance(); // the field itself shows whole percents only
			percent.setMaximumFractionDigits(6);
			spellings.add(percent.format(value));
			// Some languages read a percent sign only after a certain space, but every one reads the bare number.
			addNumberSpellings(spellings, input.text().replaceAll("[%\\p{Zs}]", ""));
		} else if (value instanceof java.util.Date date) {
			// Every language reads this one, and it keeps the century that a two-digit year drops.
			spellings.add(java.time.format.DateTimeFormatter.ofPattern("uuuu/MM/dd", java.util.Locale.ROOT)
				.format(date.toInstant().atOffset(java.time.ZoneOffset.UTC)));
		}
		return spellings.stream().filter(text -> value.equals(meaning(field, text))).findFirst()
			// The field can show fewer digits than it reads, so rather keep input that OK then refuses.
			.orElseGet(() -> meaning(field, input.text()) == null ? input.text() : shown);
	}

	/** The number as typed, and with the decimal separator of the language now on screen. */
	private static void addNumberSpellings(List<String> spellings, String text) {
		char decimal = java.text.DecimalFormatSymbols.getInstance().getDecimalSeparator();
		spellings.add(text);
		text = text.replaceAll("(?<=\\d)[\\p{Zs}'\u2019](?=\\d)", ""); // some languages group digits with these
		spellings.addAll(List.of(text, text.replace('.', decimal), text.replace(',', decimal),
			text.replace(",", "").replace('.', decimal), text.replace(".", "").replace(',', decimal)));
	}

	private boolean promptDiscardChanges() {
		return promptDiscardChanges("TaskForm.discardChanges");
	}

	private boolean promptDiscardChanges(String promptKey) {
		return promptDiscard(label(promptKey));
	}

	private boolean promptDiscard(String question) {
		String[] options = { javax.swing.UIManager.getString("OptionPane.yesButtonText"),
			javax.swing.UIManager.getString("OptionPane.noButtonText") };
		return JOptionPane.showOptionDialog(this, question,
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
			&& SheetNameTarget.canEditTask(project, editingRow, task);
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
					Field field = Configuration.getFieldFromId(TASK_FIELDS[i]);
					if (field == null || !Objects.deepEquals(expected[i], currentValue(editingTask, field, context)))
						throw new FieldParseException(Messages.getString("Message.invalidInput"));
					if (!changed(i)) continue;
					if (field.isReadOnly(editingRow, project.getTaskModel(), context))
						throw new FieldParseException(Messages.getString("Message.readOnlyTask"));
					Object value = validateDraft(i, field, context);
					if (Objects.deepEquals(value, expected[i])) continue;
					// Date-only formats omit the time of day. An alternative spelling
					// of the displayed date should not move the task to a default hour.
					if (field.isDate() && !initial[i].isBlank()
						&& value.equals(FieldConverter.convert(initial[i], field.getDisplayType(), context))) continue;
					values[i] = value;
					schedule |= isScheduleAffecting(TASK_FIELDS[i]);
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
		ProjectTaskSnapshot before = schedule ? ProjectTaskSnapshot.capture(project) : null;
		var states = schedule ? ProjectTaskSnapshot.captureCalculationStates(project) : null;
		context.setNoDirty(true);
		try {
			for (int i = 0; i < fields.length; i++) {
				if (values[i] == null) continue;
				Field field = Configuration.getFieldFromId(TASK_FIELDS[i]);
				if (field.isReadOnly(editingRow, project.getTaskModel(), context))
					throw new FieldParseException(Messages.getString("Message.readOnlyTask"));
				boolean scheduled = isScheduleAffecting(TASK_FIELDS[i]);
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
			throw failure;
		} finally {
			context.setNoDirty(false);
		}
	}

	private void onNext() {
		if (!hasUncommittedEdits && sameTask(selectedRow())) moveToNextTask();
	}

	private void onCancel() {
		resetDraft();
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

	/** OK is off while the draft belongs to a row that is no longer selected. */
	public void updateButtonState() {
		boolean editable = writable();
		okButton.setEnabled(editable && hasUncommittedEdits && sameTask(selectedRow()));
		nextButton.setEnabled(editingTask != null && !hasUncommittedEdits);
		cancelButton.setEnabled(hasUncommittedEdits);
		for (int i = 0; i < fields.length; i++) {
			Field field = Configuration.getFieldFromId(TASK_FIELDS[i]);
			boolean enabled = editable && field != null && !field.isReadOnly(editingRow, project.getTaskModel(), context());
			fields[i].setEnabled(enabled);
			if (choices[i] != null) choices[i].setEnabled(enabled);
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

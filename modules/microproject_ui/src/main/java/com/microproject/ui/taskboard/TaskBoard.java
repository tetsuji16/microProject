/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.taskboard;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.KeyEvent;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.JTextArea;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.TransferHandler;

import com.microproject.configuration.Configuration;
import com.microproject.field.FieldParseException;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.i18n.Messages;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.model.workboard.WorkBoardData;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;

/**
 * Local task board of one project (issue #4061). Columns are 次に実施, 進行中 and 完了 by
 * default and can be added or renamed. Cards are tasks, and moving a card changes only
 * the card's column in the daily-management data: the task's percent complete and the
 * schedule are never written. The task sheet and the Gantt chart show the same task,
 * so edits there appear on the board at the next refresh and opening a card selects
 * the same task in the Gantt chart.
 *
 * <p>Every board change is one undoable edit on the project's undo controller.
 */
public final class TaskBoard extends JPanel {
	private static final long serialVersionUID = 1L;

	public static final String COLUMN_TODO = "todo";
	public static final String COLUMN_DOING = "doing";
	public static final String COLUMN_DONE = "done";

	public static final List<String> BASIC_FIELDS = List.of("name", "finish", "percentComplete", "start");
	public static final List<String> OPTIONAL_FIELDS = List.of("duration", "labels", "checklist");
	public static final List<String> ALL_FIELDS = List.of("name", "start", "finish", "percentComplete",
			"duration", "labels", "checklist");
	public static final int MAX_CARD_FIELDS = 5;
	private static final List<String> DEFAULT_FIELDS = List.of("name", "finish", "percentComplete");

	/** The routes a board card needs outside the board: open the task, and the current sheet selection. */
	public interface Host {
		/** Opens the task in the Gantt chart or task sheet. */
		void openTask(long taskId);

		/** Task unique IDs selected in the sheet or Gantt chart; empty when there is no selection. */
		default List<Long> selectedTaskIds() {
			return List.of();
		}

		/** Opens the task and reports whether its row could be shown. */
		default boolean revealTask(long taskId) {
			openTask(taskId);
			return true;
		}
	}

	private final transient Project project;
	private final transient Host host;
	private final JPanel columnsPanel = new ColumnStrip();
    /** The strip scrolls horizontally; each list owns its own vertical scrolling.
     * Keep card actions inside the viewport rather than below a 360px-tall preferred list. */
    private static final class ColumnStrip extends JPanel implements javax.swing.Scrollable {
        private static final long serialVersionUID = 1L;
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public boolean getScrollableTracksViewportWidth() { return false; }
        @Override public boolean getScrollableTracksViewportHeight() { return true; }
        @Override public int getScrollableUnitIncrement(java.awt.Rectangle r, int orientation, int direction) {
            return Math.max(1, getFontMetrics(getFont()).getHeight());
        }
        @Override public int getScrollableBlockIncrement(java.awt.Rectangle r, int orientation, int direction) {
            int extent = orientation == javax.swing.SwingConstants.HORIZONTAL ? r.width : r.height;
            return Math.max(1, extent - getScrollableUnitIncrement(r, orientation, direction));
        }
    }
	private final Map<String, JList<String>> cardLists = new LinkedHashMap<>();
	/** The tasks behind the entries of each card list, as last shown. */
	private final transient Map<String, List<Long>> shownTaskIds = new LinkedHashMap<>();
	private final Map<String, DefaultListModel<String>> listModels = new LinkedHashMap<>();
	private final transient JButton addColumnButton = new JButton(Messages.getString("TaskBoard.addColumn"));
	private final transient JButton renameColumnButton = new JButton(Messages.getString("TaskBoard.renameColumn"));
	private final transient JButton settingsButton = new JButton(Messages.getString("TaskBoard.cardSettings"));
	private final transient JButton undoButton = new JButton(Messages.getString("TaskBoard.undo"));
	private final transient JButton redoButton = new JButton(Messages.getString("TaskBoard.redo"));

	/** Gives a card list the keyboard focus; replaceable because headless tests have no focus. */
	transient java.util.function.Consumer<JList<String>> focusRequester = JList::requestFocusInWindow;

	private final JButton limitButton = new JButton(limitText("limitButton"));
	private final JComboBox<OrderChoice> orderBox = new JComboBox<>();
	private BoardInsight.Order order = BoardInsight.Order.MANUAL;
	private transient BoardInsight insight;
	private transient BoardInsight.Stamp insightStamp;
	/** How often the plan was analysed; for tests. */
	transient int analyses;
	/** True while the order box is refilled, whose events are not a choice of the user. */
	private boolean offeringOrders;

	/** Shows a message to the user. */
	transient java.util.function.Consumer<String> notifier = text -> JOptionPane.showMessageDialog(this, text);

	public TaskBoard(Project project) {
		this(project, null);
	}

	public TaskBoard(Project project, Host host) {
		super(new BorderLayout(0, 6));
		this.project = project;
		this.host = host;
		setName("TaskBoard");
		setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
		if (project.isWorkBoardUnreadable()) {
			JLabel reason = new JLabel(Messages.getString("TaskBoard.unreadable"), JLabel.CENTER);
			reason.setName("taskBoardUnreadable");
			add(reason, BorderLayout.CENTER);
			return;
		}
		add(createToolbar(), BorderLayout.NORTH);
		columnsPanel.setLayout(new BoxLayout(columnsPanel, BoxLayout.X_AXIS));
		add(new JScrollPane(columnsPanel), BorderLayout.CENTER);
		bindShortcut(KeyEvent.VK_Z, "taskBoardUndo", this::undo);
		bindShortcut(KeyEvent.VK_Y, "taskBoardRedo", this::redo);
		refresh();
	}

	/** Undo and redo from anywhere in the board window, except while a text field is being edited. */
	private void bindShortcut(int key, String name, Runnable action) {
		getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
				.put(KeyStroke.getKeyStroke(key, java.awt.event.InputEvent.CTRL_DOWN_MASK), name);
		getActionMap().put(name, new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public boolean isEnabled() {
				java.awt.Component focus = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
				return !project.isReadOnly()
						&& !(focus instanceof javax.swing.text.JTextComponent text && text.isEditable());
			}

			@Override public void actionPerformed(java.awt.event.ActionEvent e) {
				action.run();
			}
		});
	}

	private JComponent createToolbar() {
		JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
		JLabel title = new JLabel(Messages.getString("TaskBoard.title"));
		title.setName("taskBoardTitle");
		JButton addColumn = addColumnButton;
		addColumn.setName("taskBoardAddColumn");
		addColumn.addActionListener(e -> promptAddColumn());
		JButton renameColumn = renameColumnButton;
		renameColumn.setName("taskBoardRenameColumn");
		renameColumn.addActionListener(e -> promptRenameColumn());
		JButton settings = settingsButton;
		settings.setName("taskBoardCardSettings");
		settings.addActionListener(e -> promptCardSettings());
		undoButton.setName("taskBoardUndo");
		undoButton.addActionListener(e -> undo());
		redoButton.setName("taskBoardRedo");
		redoButton.addActionListener(e -> redo());
		bar.add(title);
		bar.add(addColumn);
		bar.add(renameColumn);
		bar.add(settings);
		bar.add(undoButton);
		bar.add(redoButton);
		limitButton.setName("taskBoardWipLimit");
		limitButton.addActionListener(e -> promptWipLimit());
		JPanel second = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
		JLabel orderLabel = new JLabel(limitText("order"));
		orderLabel.setLabelFor(orderBox);
		orderBox.setName("taskBoardOrder");
		orderBox.addActionListener(e -> {
			if (!offeringOrders && orderBox.getSelectedItem() instanceof OrderChoice choice && choice.order() != order)
				setOrder(choice.order());
		});
		second.add(limitButton);
		second.add(orderLabel);
		second.add(orderBox);
		JPanel rows = new JPanel();
		rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
		rows.add(bar);
		rows.add(second);
		return rows;
	}

	/** Offers the orders the plan can give; consumption order needs buffers. */
	private void updateOrderChoices() {
		List<BoardInsight.Order> offered = new ArrayList<>(List.of(BoardInsight.Order.MANUAL, BoardInsight.Order.RECOMMENDED));
		if (insight.hasBuffers()) offered.add(BoardInsight.Order.BUFFER);
		if (!offered.contains(order)) order = BoardInsight.Order.MANUAL;
		offeringOrders = true;
		try {
			if (orderBox.getItemCount() != offered.size()) {
				orderBox.removeAllItems();
				offered.forEach(value -> orderBox.addItem(new OrderChoice(value)));
			}
			orderBox.setSelectedIndex(offered.indexOf(order));
		} finally {
			offeringOrders = false;
		}
	}

	private record OrderChoice(BoardInsight.Order order) {
		@Override public String toString() {
			return limitText("order." + order);
		}
	}

	/** Shows the cards in this order. The stored board and the plan keep theirs. */
	void setOrder(BoardInsight.Order chosen) {
		order = chosen;
		showCards();
	}

	static String limitText(String key, Object... arguments) {
		String pattern = java.util.ResourceBundle.getBundle("com.microproject.ui.taskboard.BoardLimits").getString(key);
		return arguments.length == 0 ? pattern : java.text.MessageFormat.format(pattern, arguments);
	}

	// ----- WIP limits -----

	/** Every card of the column, also the ones the filter hides. */
	private int cardCount(String columnId) {
		int count = 0;
		for (Task task : project.getTaskList())
			if (!task.isSummary() && task.getUniqueId() != 0L && columnOf(task.getUniqueId()).equals(columnId)) count++;
		return count;
	}

	/** The one check of every route that puts a card into a column; says why when it refuses. */
	private boolean admits(String columnId, boolean alreadyThere) {
		for (WorkBoardData.Column column : columns()) {
			if (!column.id().equals(columnId)) continue;
			if (BoardLimits.admits(column.wipLimit(), cardCount(columnId), alreadyThere)) return true;
			notifier.accept(limitText("refused", shownName(column), column.wipLimit()));
			return false;
		}
		return true;
	}

	/** Sets the most cards a column takes, or removes the limit with null. */
	public boolean setWipLimit(String columnId, Integer limit) {
		if (project.isReadOnly() || limit != null && (limit < 1 || limit > BoardLimits.MAX_LIMIT)) return false;
		WorkBoardData data = normalized();
		List<WorkBoardData.Column> columns = new ArrayList<>(data.columns().size());
		boolean changed = false;
		for (WorkBoardData.Column column : data.columns()) {
			if (column.id().equals(columnId) && !java.util.Objects.equals(column.wipLimit(), limit)) {
				columns.add(new WorkBoardData.Column(column.id(), column.name(), column.visible(), limit));
				changed = true;
			} else columns.add(column);
		}
		return changed && apply(withColumns(data, columns));
	}

	private String shownName(WorkBoardData.Column column) {
		return PrivacyDisplayMode.isMasked(project)
				? java.text.MessageFormat.format(TaskDiscussion.text("maskedColumn"), columns().indexOf(column) + 1)
				: column.name();
	}

	private void promptWipLimit() {
		List<WorkBoardData.Column> columns = visibleColumns();
		JComboBox<String> column = new JComboBox<>(columns.stream().map(this::shownName).toArray(String[]::new));
		column.setName("taskBoardLimitColumn");
		javax.swing.JTextField value = new javax.swing.JTextField(6);
		value.setName("taskBoardLimitValue");
		column.addActionListener(e -> {
			Integer limit = columns.get(column.getSelectedIndex()).wipLimit();
			value.setText(limit == null ? "" : limit.toString());
		});
		column.setSelectedIndex(0);
		JPanel panel = new JPanel(new java.awt.GridLayout(0, 1, 0, 4));
		JLabel columnLabel = new JLabel(limitText("limitColumn"));
		columnLabel.setLabelFor(column);
		JLabel valueLabel = new JLabel(limitText("limitValue"));
		valueLabel.setLabelFor(value);
		panel.add(columnLabel);
		panel.add(column);
		panel.add(valueLabel);
		panel.add(value);
		if (JOptionPane.showConfirmDialog(this, panel, limitText("limitTitle"), JOptionPane.OK_CANCEL_OPTION,
				JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
		String entered = value.getText().trim();
		Integer limit = null;
		if (!entered.isEmpty()) {
			try {
				limit = Integer.valueOf(entered);
			} catch (NumberFormatException refused) {
				limit = Integer.valueOf(0);
			}
			if (limit < 1 || limit > BoardLimits.MAX_LIMIT) {
				notifier.accept(limitText("limitInvalid", Integer.toString(BoardLimits.MAX_LIMIT)));
				return;
			}
		}
		setWipLimit(columns.get(column.getSelectedIndex()).id(), limit);
	}

	// ----- delay trial -----

	/** What a delay of the task would do, in words; the document stays as it is. */
	String delayReport(long taskId, int workingDays) {
		Task task = findTask(taskId);
		if (task == null || BoardLimits.trialBlock(project, task) == BoardLimits.TrialBlock.UNSUPPORTED)
			return limitText("delayUnsupported");
		BoardLimits.DelayTrial trial;
		try {
			trial = BoardLimits.tryDelay(project, task, workingDays);
		} catch (IllegalArgumentException | IllegalStateException refused) {
			return limitText("delayFailed", refused.getMessage());
		}
		StringBuilder text = new StringBuilder(limitText("delayNothing")).append("\n\n")
				.append(limitText("delayCase", PrivacyDisplayMode.taskName(project, task), Integer.toString(workingDays)))
				.append('\n');
		text.append(trial.movedMillis() == 0L ? limitText("delaySame", date(trial.finish()))
				: limitText("delayFinish", date(trial.finish()), date(trial.trialFinish()),
						UsabilityStrings.ccpmDuration(trial.movedMillis())));
		if (trial.start() != trial.trialStart())
			text.append('\n').append(limitText("delayStart", date(trial.start()), date(trial.trialStart())));
		var now = trial.buffer();
		var then = trial.trialBuffer();
		text.append('\n').append(now == null || then == null ? limitText("delayNoBuffer")
				: limitText("delayBuffer", UsabilityStrings.ccpmDuration(now.remainingMillis()),
						UsabilityStrings.ccpmDuration(then.remainingMillis()), used(now), used(then)));
		return text.toString();
	}

	private static String used(BoardLimits.ProjectBuffer buffer) {
		return buffer.plannedMillis() <= 0L ? "—" : Math.round(100.0 * buffer.consumedMillis() / buffer.plannedMillis()) + "%";
	}

	private void promptDelay(long taskId) {
		Task task = findTask(taskId);
		if (task == null) return;
		javax.swing.JSpinner days = new javax.swing.JSpinner(
				new javax.swing.SpinnerNumberModel(1, 1, BoardLimits.MAX_DELAY_DAYS, 1));
		days.setName("taskBoardDelayDays");
		JPanel panel = new JPanel(new java.awt.GridLayout(0, 1, 0, 4));
		JLabel label = new JLabel();
		label.putClientProperty("html.disable", Boolean.TRUE);
		label.setText(limitText("delayDays", PrivacyDisplayMode.taskName(project, task)));
		label.setLabelFor(days);
		panel.add(label);
		panel.add(days);
		if (JOptionPane.showConfirmDialog(this, panel, limitText("delayTitle"), JOptionPane.OK_CANCEL_OPTION,
				JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
		JTextArea report = new JTextArea(delayReport(taskId, ((Number) days.getValue()).intValue()));
		report.setName("taskBoardDelayReport");
		report.setEditable(false);
		report.setOpaque(false);
		report.setLineWrap(true);
		report.setWrapStyleWord(true);
		report.setColumns(44);
		JOptionPane.showMessageDialog(this, report, limitText("delayTitle"), JOptionPane.PLAIN_MESSAGE);
	}

	/** The block reasons and buffer of a card, one line each. */
	private String insightText(long taskId) {
		StringBuilder text = new StringBuilder();
		var reasons = insight.blocks(taskId);
		if (!reasons.isEmpty()) {
			var labels = java.util.ResourceBundle.getBundle("com.microproject.ui.view.views.CcpmManagement");
			text.append("\n").append(limitText("blocked", reasons.stream()
					.map(reason -> labels.getString("daily.reason." + reason))
					.collect(java.util.stream.Collectors.joining(" · "))));
		}
		var buffer = insight.buffer(taskId);
		if (buffer != null)
			text.append("\n").append(limitText("buffer." + buffer.kind(),
					UsabilityStrings.ccpmDuration(buffer.remainingMillis())));
		return text.toString();
	}

	// ----- model operations -----

	/** The stored data with the default columns filled in for the current display language. */
	private WorkBoardData normalized() {
		WorkBoardData data = project.getWorkBoardData();
		if (!data.columns().isEmpty()) return data;
		return withColumns(data, defaultColumns());
	}

	public List<WorkBoardData.Column> columns() {
		return normalized().columns();
	}

	public List<WorkBoardData.Column> visibleColumns() {
		List<WorkBoardData.Column> visible = normalized().columns().stream()
				.filter(WorkBoardData.Column::visible).toList();
		return visible.isEmpty() ? normalized().columns() : visible;
	}

	public List<String> cardFields() {
		List<String> fields = normalized().cardFields();
		return fields.isEmpty() ? DEFAULT_FIELDS : fields;
	}

	/** The column of the task; a task without a stored column is in the first column. */
	public String columnOf(long taskId) {
		List<WorkBoardData.Column> columns = columns();
		if (columns.isEmpty()) return COLUMN_TODO;
		for (WorkBoardData.TaskDetails details : normalized().tasks())
			if (details.taskId() == taskId && columns.stream().anyMatch(c -> c.id().equals(details.columnId())))
				return details.columnId();
		return columns.getFirst().id();
	}

	/** Tasks shown in the column, in project order. Cards follow the task sheet: name and progress are read live. */
	public List<Task> cardsFor(String columnId) {
		List<Task> result = new ArrayList<>();
		List<Long> filter = normalized().visibleTaskIds();
		for (Task task : project.getTaskList()) {
			if (task.isSummary() || task.getUniqueId() == 0L) continue;
			if (!filter.isEmpty() && !filter.contains(Long.valueOf(task.getUniqueId()))) continue;
			if (columnOf(task.getUniqueId()).equals(columnId)) result.add(task);
		}
		return result;
	}

	/** Moves one card to another column. Percent complete and the schedule are not changed. */
	public boolean moveCard(long taskId, String targetColumnId) {
		Task task = findTask(taskId);
		if (task == null || project.isReadOnly()) return false;
		WorkBoardData data = normalized();
		if (data.columns().stream().noneMatch(column -> column.id().equals(targetColumnId))) return false;
		String current = columnOf(taskId);
		if (current.equals(targetColumnId) || !admits(targetColumnId, false)) return false;
		List<WorkBoardData.TaskDetails> tasks = new ArrayList<>(data.tasks().size() + 1);
		boolean replaced = false;
		for (WorkBoardData.TaskDetails details : data.tasks()) {
			if (details.taskId() == taskId) {
				tasks.add(new WorkBoardData.TaskDetails(taskId, targetColumnId, details.labelIds(), details.checklist()));
				replaced = true;
			} else tasks.add(details);
		}
		if (!replaced) tasks.add(new WorkBoardData.TaskDetails(taskId, targetColumnId, List.of(), List.of()));
		return apply(new WorkBoardData(data.projectId(), data.columns(), data.visibleTaskIds(), data.cardFields(),
				data.todayLists(), tasks, data.labels(), data.sprints(), data.actuals(), data.goals(),
				data.comments(), data.attachments(), data.history()));
	}

	/** Keyboard move: -1 is the previous column, +1 is the next column. */
	public boolean moveCardByKey(long taskId, int direction) {
		if (direction != -1 && direction != 1) return false;
		List<WorkBoardData.Column> columns = visibleColumns();
		int index = -1;
		for (int i = 0; i < columns.size(); i++)
			if (columns.get(i).id().equals(columnOf(taskId))) index = i;
		int target = index + direction;
		if (index < 0 || target < 0 || target >= columns.size()) return false;
		return moveCard(taskId, columns.get(target).id());
	}

	/** Appends a column; returns its ID, or null when the name is blank. */
	public String addColumn(String name) {
		String trimmed = trimmedName(name);
		if (trimmed == null || project.isReadOnly()) return null;
		WorkBoardData data = normalized();
		String id = nextColumnId(data.columns());
		List<WorkBoardData.Column> columns = new ArrayList<>(data.columns());
		columns.add(new WorkBoardData.Column(id, trimmed, true, null));
		return apply(withColumns(data, columns)) ? id : null;
	}

	/** Renames a column; blank names and unknown columns are refused. */
	public boolean renameColumn(String columnId, String name) {
		String trimmed = trimmedName(name);
		if (trimmed == null || columnId == null || project.isReadOnly()) return false;
		WorkBoardData data = normalized();
		List<WorkBoardData.Column> columns = new ArrayList<>(data.columns().size());
		boolean changed = false;
		for (WorkBoardData.Column column : data.columns()) {
			if (column.id().equals(columnId)) {
				if (column.name().equals(trimmed)) return false;
				columns.add(new WorkBoardData.Column(column.id(), trimmed, column.visible(), column.wipLimit()));
				changed = true;
			} else columns.add(column);
		}
		return changed && apply(withColumns(data, columns));
	}

	/** Adds a task card: creates the task in the plan and puts it in the column as one user action. */
	public long addCard(String title, String columnId) {
		String trimmed = trimmedName(title);
		if (trimmed == null || project.isReadOnly()) return 0L;
		WorkBoardData data = normalized();
		List<WorkBoardData.Column> columns = data.columns();
		String target = columns.stream().anyMatch(column -> column.id().equals(columnId)) ? columnId : columns.getFirst().id();
		if (!admits(target, false)) return 0L;
		var support = project.getUndoController() == null ? null : project.getUndoController().getEditSupport();
		long taskId = 0L;
		// The new task and its column are one undo step.
		if (support != null) support.beginUpdate();
		try {
			taskId = createTask(trimmed);
			if (taskId != 0L) placeCard(taskId, target);
		} finally {
			if (support != null) support.endUpdate();
		}
		refresh();
		return taskId;
	}

	/** Adds a task as a name typed into a new sheet row does, so that it can be undone and the views hear it. */
	private long createTask(String name) {
		NodeModel model = project.getTaskModel();
		Node row = model.newNode((Node) model.getHierarchy().getRoot(), -1, NodeModel.NORMAL);
		try {
			Node created = model.replaceImplAndSetFieldValue(row, null, Configuration.getFieldFromId("Field.name"),
					this, name, null, NodeModel.NORMAL);
			return ((Task) created.getImpl()).getUniqueId();
		} catch (FieldParseException refused) {
			model.remove(row, NodeModel.NORMAL);
			notifier.accept(refused.getMessage());
			return 0L;
		}
	}

	private void placeCard(long taskId, String columnId) {
		WorkBoardData data = normalized();
		List<WorkBoardData.TaskDetails> tasks = new ArrayList<>(data.tasks());
		tasks.removeIf(details -> details.taskId() == taskId);
		tasks.add(new WorkBoardData.TaskDetails(taskId, columnId, List.of(), List.of()));
		List<Long> visible = new ArrayList<>(data.visibleTaskIds());
		// An empty list shows every task; a filter must not hide the card just added.
		if (!visible.isEmpty() && !visible.contains(Long.valueOf(taskId))) visible.add(Long.valueOf(taskId));
		apply(new WorkBoardData(data.projectId(), data.columns(), visible, data.cardFields(),
				data.todayLists(), tasks, data.labels(), data.sprints(), data.actuals(), data.goals(),
				data.comments(), data.attachments(), data.history()));
	}

	/** Card settings: selected fields, at most five; unknown or repeated fields are refused. */
	public boolean setCardFields(List<String> fields) {
		if (fields == null || project.isReadOnly()) return false;
		Set<String> unique = new LinkedHashSet<>(fields);
		if (unique.size() != fields.size() || unique.isEmpty() || unique.size() > MAX_CARD_FIELDS
				|| !ALL_FIELDS.containsAll(unique)) return false;
		WorkBoardData data = normalized();
		List<String> order = new ArrayList<>();
		for (String field : DEFAULT_FIELDS) if (unique.contains(field)) order.add(field);
		for (String field : ALL_FIELDS) if (unique.contains(field) && !order.contains(field)) order.add(field);
		if (order.equals(data.cardFields())) return false;
		WorkBoardData updated = new WorkBoardData(data.projectId(), data.columns(), data.visibleTaskIds(), order,
				data.todayLists(), data.tasks(), data.labels(), data.sprints(), data.actuals(), data.goals(),
				data.comments(), data.attachments(), data.history());
		return apply(updated);
	}

	/** Limits the board to the given tasks; an empty list shows every task in the plan. */
	public boolean setVisibleTaskIds(List<Long> taskIds) {
		if (taskIds == null || project.isReadOnly()) return false;
		WorkBoardData data = normalized();
		List<Long> ids = new ArrayList<>(new LinkedHashSet<>(taskIds));
		if (ids.equals(data.visibleTaskIds())) return false;
		WorkBoardData updated = new WorkBoardData(data.projectId(), data.columns(), ids, data.cardFields(),
				data.todayLists(), data.tasks(), data.labels(), data.sprints(), data.actuals(), data.goals(),
				data.comments(), data.attachments(), data.history());
		return apply(updated);
	}

	/** Opens the task in the Gantt chart or task sheet: the board and the sheet show the same task. */
	public void openTask(long taskId) {
		if (host != null && !host.revealTask(taskId)) notifier.accept(Messages.getString("TaskBoard.taskHidden"));
	}

	/** Card text from the selected fields, read live from the task. */
	public String cardText(Task task) {
		StringBuilder text = new StringBuilder();
		for (String field : cardFields()) {
			String value = fieldValue(task, field);
			if (value.isEmpty()) continue;
			if (text.length() > 0) text.append("\n");
			if (!"name".equals(field)) text.append(Messages.getString("TaskBoard.field." + field)).append(": ");
			text.append(value);
		}
		return text.toString();
	}

	private String fieldValue(Task task, String field) {
		return switch (field) {
			case "name" -> java.util.Objects.toString(PrivacyDisplayMode.taskName(project, task), "");
			case "start" -> date(task.getStart());
			case "finish" -> date(task.getEnd());
			case "percentComplete" -> Math.round(task.getPercentComplete() * 100.0) + "%";
			case "duration" -> duration(com.microproject.datatype.Duration.millis(task.getDuration()));
			case "labels" -> PrivacyDisplayMode.isMasked(project) ? "" : labelNames(task.getUniqueId());
			case "checklist" -> checklistText(task.getUniqueId());
			default -> "";
		};
	}

	private WorkBoardData.TaskDetails detailsOf(long taskId) {
		for (WorkBoardData.TaskDetails details : normalized().tasks())
			if (details.taskId() == taskId) return details;
		return null;
	}

	private String labelNames(long taskId) {
		WorkBoardData.TaskDetails details = detailsOf(taskId);
		if (details == null || details.labelIds().isEmpty()) return "";
		List<String> names = new ArrayList<>();
		for (String labelId : details.labelIds())
			for (WorkBoardData.Label label : normalized().labels())
				if (label.id().equals(labelId)) names.add(label.name());
		return String.join(", ", names);
	}

	private String checklistText(long taskId) {
		WorkBoardData.TaskDetails details = detailsOf(taskId);
		if (details == null || details.checklist().isEmpty()) return "";
		int done = 0;
		for (WorkBoardData.ChecklistItem item : details.checklist()) if (item.done()) done++;
		return done + "/" + details.checklist().size();
	}

	private static String date(long millis) {
		if (millis <= 0) return "";
		// Schedule values are wall-clock times stored as GMT.
		return DateTimeFormatter.ISO_LOCAL_DATE.format(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC));
	}

	private static String duration(long millis) {
		if (millis <= 0) return "";
		long minutes = Math.round(millis / 60_000.0);
		if (minutes < 60) return minutes + "m";
		return (minutes / 60) + "h " + (minutes % 60) + "m";
	}

	// ----- undo and storage -----

	private boolean apply(WorkBoardData after) {
		WorkBoardData before = project.getWorkBoardData();
		if (before.equals(after)) return false;
		project.setWorkBoardData(after);
		if (project.getUndoController() != null)
			project.getUndoController().getEditSupport()
					.postEdit(new TaskBoardEdit(project, before, after, this::refresh));
		project.setDirty(true);
		refresh();
		return true;
	}

	private WorkBoardData withColumns(WorkBoardData data, List<WorkBoardData.Column> columns) {
		return new WorkBoardData(data.projectId(), columns, data.visibleTaskIds(), data.cardFields(),
				data.todayLists(), data.tasks(), data.labels(), data.sprints(), data.actuals(), data.goals(),
				data.comments(), data.attachments(), data.history());
	}

	private static List<WorkBoardData.Column> defaultColumns() {
		return List.of(
				new WorkBoardData.Column(COLUMN_TODO, Messages.getString("TaskBoard.column.todo"), true, null),
				new WorkBoardData.Column(COLUMN_DOING, Messages.getString("TaskBoard.column.doing"), true, null),
				new WorkBoardData.Column(COLUMN_DONE, Messages.getString("TaskBoard.column.done"), true, null));
	}

	private static String nextColumnId(List<WorkBoardData.Column> columns) {
		Set<String> used = new LinkedHashSet<>();
		for (WorkBoardData.Column column : columns) used.add(column.id());
		for (int i = 1; ; i++) {
			String id = "col-" + i;
			if (!used.contains(id)) return id;
		}
	}

	private Task findTask(long taskId) {
		if (taskId == 0L) return null;
		for (Task task : project.getTaskList())
			if (task.getUniqueId() == taskId && !task.isSummary()) return task;
		return null;
	}

	private static String trimmedName(String value) {
		if (value == null) return null;
		String trimmed = value.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}

	// ----- display -----

	/** Undoes the last project edit; the board refreshes from the project data. */
	public boolean undo() {
		if (project.getUndoController() == null || !project.getUndoController().canUndo()) return false;
		project.getUndoController().undo();
		insightStamp = null;
		refresh();
		return true;
	}

	/** Redoes the last undone project edit; the board refreshes from the project data. */
	public boolean redo() {
		if (project.getUndoController() == null || !project.getUndoController().canRedo()) return false;
		project.getUndoController().redo();
		insightStamp = null;
		refresh();
		return true;
	}

	/** Rebuilds the columns and cards from the project's current data, task names and progress. */
	public void refresh() {
		BoardInsight.Stamp stamp = BoardInsight.Stamp.of(project);
		if (!stamp.equals(insightStamp)) {
			insight = BoardInsight.capture(project);
			insightStamp = stamp;
			analyses++;
		}
		showCards();
	}

	/** Another order of the same document state needs no new analysis. */
	private void showCards() {
		long selected = 0L;
		boolean focused = false;
		for (var shown : cardLists.entrySet()) {
			int index = shown.getValue().getSelectedIndex();
			if (index < 0) continue;
			selected = shownTaskIds.get(shown.getKey()).get(index);
			focused = shown.getValue().isFocusOwner();
			if (focused) break;
		}
		shownTaskIds.clear();
		columnsPanel.removeAll();
		cardLists.clear();
		listModels.clear();
		for (WorkBoardData.Column column : visibleColumns()) {
			addColumnPanel(column);
			List<Long> ids = shownTaskIds.get(column.id());
			JList<String> list = cardLists.get(column.id());
			if (selected == 0L || !ids.contains(selected)) continue;
			list.setSelectedIndex(ids.indexOf(selected));
			if (focused) focusRequester.accept(list);
		}
		boolean canUndo = project.getUndoController() != null && project.getUndoController().canUndo();
		boolean canRedo = project.getUndoController() != null && project.getUndoController().canRedo();
		boolean editable = !project.isReadOnly();
		addColumnButton.setEnabled(editable);
		renameColumnButton.setEnabled(editable && !PrivacyDisplayMode.isMasked(project));
		settingsButton.setEnabled(editable);
		undoButton.setEnabled(editable && canUndo);
		redoButton.setEnabled(editable && canRedo);
		limitButton.setEnabled(editable);
		updateOrderChoices();
		columnsPanel.revalidate();
		columnsPanel.repaint();
	}

	/** True while an edit can be undone on this board's project. */
	public boolean canUndo() {
		return project.getUndoController() != null && project.getUndoController().canUndo();
	}

	/** True while an undone edit can be redone on this board's project. */
	public boolean canRedo() {
		return project.getUndoController() != null && project.getUndoController().canRedo();
	}

	TaskDiscussionPanel discussionFor(long id) {
		return new TaskDiscussionPanel(project, id, this::apply);
	}

	private void addColumnPanel(WorkBoardData.Column column) {
		JPanel panel = new JPanel(new BorderLayout(0, 4));
		panel.setName("taskBoardColumn-" + column.id());
		panel.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 8));
		DefaultListModel<String> model = new DefaultListModel<>();
		List<Long> ids = new ArrayList<>();
		for (Task task : insight.sort(cardsFor(column.id()), order)) {
			model.addElement(cardText(task) + insightText(task.getUniqueId()));
			ids.add(Long.valueOf(task.getUniqueId()));
		}
		shownTaskIds.put(column.id(), List.copyOf(ids));
		JList<String> list = new JList<>(model);
		list.setName("taskBoardCards-" + column.id());
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setCellRenderer(new CardRenderer());
		list.addComponentListener(new java.awt.event.ComponentAdapter() {
			@Override public void componentResized(java.awt.event.ComponentEvent e) {
				// The list keeps the card heights; measure them again for the new width.
				list.setFixedCellHeight(1);
				list.setFixedCellHeight(-1);
			}
		});
		if (!java.awt.GraphicsEnvironment.isHeadless()) list.setDragEnabled(!project.isReadOnly());
		list.setTransferHandler(new CardTransferHandler(column.id(), ids));
		bindKeys(list, ids);
		list.addMouseListener(new java.awt.event.MouseAdapter() {
			@Override public void mouseClicked(java.awt.event.MouseEvent e) {
				if (e.getClickCount() == 2 && list.getSelectedIndex() >= 0 && list.getSelectedIndex() < ids.size())
					openTask(ids.get(list.getSelectedIndex()).longValue());
			}
		});
		JPanel header = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
		String visibleName = shownName(column);
		int count = cardCount(column.id());
		JLabel name = new JLabel();
		name.putClientProperty("html.disable", Boolean.TRUE);
		name.setText(visibleName + " ("
				+ (column.wipLimit() == null ? Integer.toString(model.size()) : count + " / " + column.wipLimit()) + ")");
		name.setName("taskBoardColumnName-" + column.id());
		JButton add = new JButton(Messages.getString("TaskBoard.addCard"));
		add.setName("taskBoardAddCard-" + column.id());
		add.setEnabled(!project.isReadOnly());
		add.addActionListener(e -> promptAddCard(column.id()));
		header.add(name);
		header.add(add);
		JButton discussion = new JButton(TaskDiscussion.text("title"));
		discussion.setName("taskBoardDiscussion-" + column.id());
		discussion.setEnabled(false);
		list.addListSelectionListener(e -> discussion.setEnabled(list.getSelectedIndex() >= 0));
		discussion.addActionListener(e -> {
			int selected = list.getSelectedIndex();
			if (selected < 0 || selected >= ids.size()) return;
			long taskId = ids.get(selected);
			Task task = findTask(taskId);
			if (task == null) return;
			showDiscussion(taskId, task);
		});
		JButton delay = new JButton(limitText("delayButton"));
		delay.setName("taskBoardDelay-" + column.id());
		delay.setEnabled(false);
		delay.setToolTipText(limitText("delaySelect"));
		list.addListSelectionListener(e -> {
			int selected = list.getSelectedIndex();
			Task task = selected < 0 || selected >= ids.size() ? null : findTask(ids.get(selected));
			BoardLimits.TrialBlock block = task == null ? null : BoardLimits.trialBlock(project, task);
			delay.setEnabled(block == BoardLimits.TrialBlock.NONE);
			delay.setToolTipText(block == null ? limitText("delaySelect") : switch (block) {
				case NONE -> null;
				case COMPLETED -> limitText("delayCompleted");
				case UNSUPPORTED -> limitText("delayUnsupported");
			});
		});
		delay.addActionListener(e -> {
			int selected = list.getSelectedIndex();
			if (selected >= 0 && selected < ids.size()) promptDelay(ids.get(selected));
		});
		JPanel footer = new JPanel(new java.awt.GridLayout(0, 1, 0, 2));
		footer.add(discussion);
		footer.add(delay);
		panel.add(footer, BorderLayout.SOUTH);
		JPanel top = new JPanel(new BorderLayout());
		top.add(header, BorderLayout.CENTER);
		BoardLimits.Level level = BoardLimits.level(column.wipLimit(), count);
		if (level != BoardLimits.Level.FREE) {
			JLabel state = new JLabel(limitText(level == BoardLimits.Level.REACHED ? "limitReached" : "limitExceeded"));
			state.setName("taskBoardColumnLimit-" + column.id());
			state.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 0));
			top.add(state, BorderLayout.SOUTH);
		}
		panel.add(top, BorderLayout.NORTH);
		JScrollPane scroll = new JScrollPane(list);
		scroll.setPreferredSize(new Dimension(220, 360));
		panel.add(scroll, BorderLayout.CENTER);
		columnsPanel.add(panel);
		cardLists.put(column.id(), list);
		listModels.put(column.id(), model);
	}

    private void showDiscussion(long taskId, Task task) {
        var owner = javax.swing.SwingUtilities.getWindowAncestor(this);
        var title = TaskDiscussion.text("title") + ": " + PrivacyDisplayMode.taskName(project, task);
        var dialog = new com.microproject.ui.util.FlatLafDialog(owner, title, java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setName("taskDiscussionDialog");
        dialog.setDefaultCloseOperation(javax.swing.WindowConstants.DISPOSE_ON_CLOSE);
        var content = new JPanel(new BorderLayout(0, 5));
        content.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        content.add(discussionFor(taskId), BorderLayout.CENTER);
        var footer = new JPanel(new FlowLayout(FlowLayout.TRAILING));
        var close = new JButton(Messages.getString("TaskBoard.close"));
        close.setName("taskDiscussionClose");
        close.addActionListener(event -> dialog.dispose());
        footer.add(close);
        content.add(footer, BorderLayout.SOUTH);
        dialog.setContentPane(content);
        com.microproject.ui.util.PopupDialogSupport.bindEscapeToDispose(dialog);
        dialog.pack();
        // Long resource names may increase the ComboBox's own preferred width, not the screen.
        var preferred = dialog.getSize();
        preferred.width = Math.min(preferred.width, 760);
        com.microproject.ui.dialog.DialogSizing.applyInitialSize(dialog, new Dimension(320, 120), preferred, owner);
        dialog.setVisible(true);
    }

    /** Draws each card on several lines: the selected card fields stay readable. */
	private static final int CARD_WIDTH = 200;

	private static final class CardRenderer extends JTextArea implements ListCellRenderer<String> {
		private static final long serialVersionUID = 1L;

		CardRenderer() {
			setLineWrap(true);
			setWrapStyleWord(true);
			setEditable(false);
			setOpaque(true);
			setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
		}

		@Override public java.awt.Component getListCellRendererComponent(JList<? extends String> list, String value,
				int index, boolean isSelected, boolean cellHasFocus) {
			setText(value == null ? "" : value);
			setFont(list.getFont());
			// Wrapped lines need the width before the list asks for the height.
			setSize(list.getWidth() > 0 ? list.getWidth() : CARD_WIDTH, Short.MAX_VALUE);
			setForeground(isSelected ? list.getSelectionForeground() : list.getForeground());
			setBackground(isSelected ? list.getSelectionBackground() : list.getBackground());
			return this;
		}
	}

	private void bindKeys(JList<String> list, List<Long> ids) {
		bind(list, KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, 0), "taskBoardMovePrev", -1, ids);
		bind(list, KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, 0), "taskBoardMoveNext", 1, ids);
		bind(list, KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, java.awt.event.InputEvent.CTRL_DOWN_MASK), "taskBoardMovePrevCtrl", -1, ids);
		bind(list, KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, java.awt.event.InputEvent.CTRL_DOWN_MASK), "taskBoardMoveNextCtrl", 1, ids);
		list.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "taskBoardOpen");
		list.getActionMap().put("taskBoardOpen", new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(java.awt.event.ActionEvent e) {
				int index = list.getSelectedIndex();
				if (index >= 0 && index < ids.size()) openTask(ids.get(index).longValue());
			}
		});
	}

	private void bind(JList<String> list, KeyStroke key, String name, int direction, List<Long> ids) {
		list.getInputMap(JComponent.WHEN_FOCUSED).put(key, name);
		list.getActionMap().put(name, new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public boolean isEnabled() {
				return !project.isReadOnly();
			}

			@Override public void actionPerformed(java.awt.event.ActionEvent e) {
				int index = list.getSelectedIndex();
				if (index < 0 || index >= ids.size()) return;
				long taskId = ids.get(index).longValue();
				if (moveCardByKey(taskId, direction)) selectTask(taskId);
			}
		});
	}

	private void selectTask(long taskId) {
		for (Map.Entry<String, JList<String>> entry : cardLists.entrySet()) {
			if (!entry.getKey().equals(columnOf(taskId))) continue;
			List<Long> cards = shownTaskIds.get(entry.getKey());
			for (int index = 0; index < cards.size(); index++) {
				if (cards.get(index).longValue() != taskId) continue;
				entry.getValue().setSelectedIndex(index);
				entry.getValue().ensureIndexIsVisible(index);
				focusRequester.accept(entry.getValue());
			}
		}
	}

	/** The card list of a column, for tests and focus routes. */
	JList<String> cardList(String columnId) {
		return cardLists.get(columnId);
	}

	@Override public Dimension getPreferredSize() {
		Dimension size = super.getPreferredSize();
		return new Dimension(Math.max(720, size.width), Math.max(420, size.height));
	}

	// ----- drag and drop -----

	private final class CardTransferHandler extends TransferHandler {
		private static final long serialVersionUID = 1L;
		private final String targetColumnId;
		private final List<Long> ids;

		CardTransferHandler(String targetColumnId, List<Long> ids) {
			this.targetColumnId = targetColumnId;
			this.ids = ids;
		}

		@Override public int getSourceActions(JComponent component) {
			return MOVE;
		}

		@Override protected Transferable createTransferable(JComponent component) {
			if (!(component instanceof JList<?> list)) return null;
			int index = list.getSelectedIndex();
			if (index < 0 || index >= ids.size()) return null;
			return new StringSelection(Long.toString(ids.get(index).longValue()));
		}

		@Override public boolean canImport(TransferSupport support) {
			return !project.isReadOnly() && support.isDataFlavorSupported(DataFlavor.stringFlavor);
		}

		@Override public boolean importData(TransferSupport support) {
			try {
				String value = (String) support.getTransferable().getTransferData(DataFlavor.stringFlavor);
				java.util.function.Consumer<String> tell = notifier;
				notifier = text -> javax.swing.SwingUtilities.invokeLater(() -> tell.accept(text));
				try {
					return moveCard(Long.parseLong(value.trim()), targetColumnId);
				} finally {
					notifier = tell;
				}
			} catch (Exception refused) {
				return false;
			}
		}
	}

	// ----- prompts -----

	private void promptAddColumn() {
		String name = JOptionPane.showInputDialog(this, Messages.getString("TaskBoard.columnName"),
				Messages.getString("TaskBoard.addColumn"), JOptionPane.PLAIN_MESSAGE);
		if (name != null && addColumn(name) == null && trimmedName(name) != null)
			JOptionPane.showMessageDialog(this, Messages.getString("TaskBoard.invalidName"));
	}

	private void promptRenameColumn() {
		if (PrivacyDisplayMode.isMasked(project)) return;
		List<WorkBoardData.Column> columns = visibleColumns();
		if (columns.isEmpty()) return;
		Object[] choices = columnChoices();
		ColumnChoice selected = (ColumnChoice) JOptionPane.showInputDialog(this,
				Messages.getString("TaskBoard.renameColumn"), Messages.getString("TaskBoard.renameColumn"),
				JOptionPane.PLAIN_MESSAGE, null, choices, choices[0]);
		if (selected == null) return;
		String name = JOptionPane.showInputDialog(this, Messages.getString("TaskBoard.columnName"),
				selected.column().name());
		if (name != null) renameColumn(selected.column().id(), name);
	}

	/** The entries of the Rename column chooser. */
	Object[] columnChoices() {
		return PrivacyDisplayMode.isMasked(project) ? new Object[0] : visibleColumns().stream().map(ColumnChoice::new).toArray();
	}

	/** One chooser entry, shown by name; columns with the same name stay different entries. */
	private record ColumnChoice(WorkBoardData.Column column) {
		@Override public String toString() {
			return column.name();
		}
	}

	private void promptAddCard(String columnId) {
		String title = JOptionPane.showInputDialog(this, Messages.getString("TaskBoard.newCard"),
				Messages.getString("TaskBoard.addCard"), JOptionPane.PLAIN_MESSAGE);
		if (title != null) addCard(title, columnId);
	}

	private void promptCardSettings() {
		JPanel panel = new JPanel();
		panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
		Map<String, JCheckBox> boxes = new LinkedHashMap<>();
		Set<String> selected = new LinkedHashSet<>(cardFields());
		for (String field : ALL_FIELDS) {
			JCheckBox box = new JCheckBox(Messages.getString("TaskBoard.field." + field), selected.contains(field));
			box.setName("taskBoardField-" + field);
			boxes.put(field, box);
			panel.add(box);
		}
		JCheckBox onlySelected = new JCheckBox(Messages.getString("TaskBoard.visibleOnly"),
				!normalized().visibleTaskIds().isEmpty());
		onlySelected.setName("taskBoardOnlySelected");
		panel.add(onlySelected);
		int choice = JOptionPane.showConfirmDialog(this, panel, Messages.getString("TaskBoard.settingsTitle"),
				JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
		if (choice != JOptionPane.OK_OPTION) return;
		List<String> fields = new ArrayList<>();
		for (Map.Entry<String, JCheckBox> entry : boxes.entrySet())
			if (entry.getValue().isSelected()) fields.add(entry.getKey());
		if (fields.size() > MAX_CARD_FIELDS) {
			JOptionPane.showMessageDialog(this, Messages.getString("TaskBoard.tooManyFields"));
			return;
		}
		applyCardSettings(fields, onlySelected.isSelected());
	}

	/** Applies the accepted card settings dialog. */
	void applyCardSettings(List<String> fields, boolean onlySelected) {
		var support = project.getUndoController() == null ? null : project.getUndoController().getEditSupport();
		// One OK is one undo step.
		if (support != null) support.beginUpdate();
		try {
			if (!setCardFields(fields)) refresh();
			// An untouched checkbox keeps the stored filter, whatever is selected now.
			if (onlySelected != normalized().visibleTaskIds().isEmpty()) return;
			List<Long> visible = onlySelected && host != null ? host.selectedTaskIds() : List.of();
			if (onlySelected && visible.isEmpty()) {
				notifier.accept(Messages.getString("TaskBoard.visibleOnly"));
				return;
			}
			setVisibleTaskIds(visible);
		} finally {
			if (support != null) support.endUpdate();
		}
		refresh();
	}
}

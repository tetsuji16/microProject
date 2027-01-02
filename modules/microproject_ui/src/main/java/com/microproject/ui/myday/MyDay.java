/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.myday;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.function.Supplier;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.Resource;
import com.microproject.model.task.DailyWorkPlanner;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.model.workboard.WorkBoardData;
import com.microproject.schedule.ccpm.CriticalChainDailyWorkService;
import com.microproject.schedule.ccpm.CriticalChainDailyWorkService.Reason;
import com.microproject.schedule.ccpm.CriticalChainDailyWorkService.Row;
import com.microproject.schedule.ccpm.CriticalChainDailyWorkService.State;
import com.microproject.schedule.ccpm.CriticalChainManagementSnapshot;
import com.microproject.schedule.ccpm.CriticalChainService;

/**
 * Daily work view of one project (issue #4062): Home, My Tasks and Today's schedule.
 * The assignee is a work resource of the opened plan and every list shows only work
 * assigned to that resource.
 *
 * <p>The situation day, the start decision and the reason text come from
 * {@link CriticalChainDailyWorkService} (#4053), so the CC PM management view and My Day
 * agree on the day and on why work is ready or blocked. Recommended work keeps that
 * shared default order. The consumption order of {@link DailyWorkPlanner} (#4059) is a
 * separate ordering that respects a WIP limit.
 *
 * <p>Overdue and due-today are judged against the situation day. The selected day keys
 * only the manual today list, so a date change switches the manual list and keeps
 * incomplete overdue work visible. Viewing the plan, changing selection or day, and
 * editing the manual list never write task dates or progress. Only the today lists of
 * the daily-management data change, as one undoable edit per user action.
 */
public final class MyDay extends JPanel {
	private static final long serialVersionUID = 1L;

	/** Default WIP limit of the alternative consumption order. */
	public static final int DEFAULT_WIP_LIMIT = 3;

	private static final String CCPM_BUNDLE = "com.microproject.ui.view.views.CcpmManagement";
	private static final List<Reason> DEPENDENCY_REASONS = List.of(Reason.PREDECESSOR, Reason.LAG,
			Reason.FINISH_LINK, Reason.FORECAST_LEAD);

	/** The route a MyDay row needs outside the panel: open the task in the Gantt chart. */
	public interface Host {
		void openTask(long taskId);
	}

	private final transient Project project;
	private final transient Host host;
	private transient boolean updating;
	private transient long assigneeId;
	private transient LocalDate selectedDate;
	private transient CriticalChainDailyWorkService.Snapshot snapshot;
	private transient CriticalChainManagementSnapshot management;
	private transient JList<String> openTarget;

	private final transient JComboBox<Resource> assigneeCombo;
	private final transient JLabel dateLabel = new JLabel();
	private final transient JTabbedPane tabs = new JTabbedPane();
	private final transient JButton undoButton = new JButton(Messages.getString("MyDay.undo"));
	private final transient JButton redoButton = new JButton(Messages.getString("MyDay.redo"));
	private final transient List<JButton> editButtons = new ArrayList<>();
	private final transient Map<JList<String>, Supplier<List<Task>>> openRoutes = new IdentityHashMap<>();

	private final transient DefaultListModel<String> overdueModel = new DefaultListModel<>();
	private final transient DefaultListModel<String> dueTodayModel = new DefaultListModel<>();
	private final transient DefaultListModel<String> recommendedModel = new DefaultListModel<>();
	private final transient DefaultListModel<String> consumptionModel = new DefaultListModel<>();
	private final transient DefaultListModel<String> myTasksModel = new DefaultListModel<>();
	private final transient DefaultListModel<String> todayModel = new DefaultListModel<>();

	private final transient JList<String> overdueList = new JList<>(overdueModel);
	private final transient JList<String> dueTodayList = new JList<>(dueTodayModel);
	private final transient JList<String> recommendedList = new JList<>(recommendedModel);
	private final transient JList<String> consumptionList = new JList<>(consumptionModel);
	private final transient JList<String> myTasksList = new JList<>(myTasksModel);
	private final transient JList<String> todayList = new JList<>(todayModel);

	public MyDay(Project project) {
		this(project, null);
	}

	public MyDay(Project project, Host host) {
		super(new BorderLayout(0, 6));
		this.project = project;
		this.host = host;
		this.snapshot = captureSnapshot();
		this.selectedDate = snapshot.day();
		List<Resource> resources = assignees();
		this.assigneeId = resources.isEmpty() ? 0L : resources.getFirst().getUniqueId();
		this.assigneeCombo = new JComboBox<>(resources.toArray(new Resource[0]));
		setName("MyDay");
		setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
		add(createHeader(), BorderLayout.NORTH);
		tabs.setName("myDayTabs");
		tabs.addTab(Messages.getString("MyDay.tab.home"), createHomeTab());
		tabs.addTab(Messages.getString("MyDay.tab.myTasks"), createMyTasksTab());
		tabs.addTab(Messages.getString("MyDay.tab.today"), createTodayTab());
		add(tabs, BorderLayout.CENTER);
		refresh();
	}

	private JComponent createHeader() {
		JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
		JLabel title = new JLabel(Messages.getString("MyDay.title"));
		title.setName("myDayTitle");
		JLabel assigneeLabel = new JLabel(Messages.getString("MyDay.assignee"));
		assigneeCombo.setName("myDayAssignee");
		assigneeCombo.setRenderer((list, value, index, isSelected, cellHasFocus) -> {
			JLabel label = new JLabel(value == null ? "" : value.getName());
			label.setOpaque(true);
			label.setForeground(isSelected ? list.getSelectionForeground() : list.getForeground());
			label.setBackground(isSelected ? list.getSelectionBackground() : list.getBackground());
			return label;
		});
		assigneeCombo.addActionListener(e -> {
			if (updating) return;
			Resource selected = (Resource) assigneeCombo.getSelectedItem();
			if (selected != null) selectAssignee(selected.getUniqueId());
		});
		JButton previousDay = new JButton(Messages.getString("MyDay.prevDay"));
		previousDay.setName("myDayPrevDay");
		previousDay.addActionListener(e -> setDate(selectedDate.minusDays(1)));
		JButton nextDay = new JButton(Messages.getString("MyDay.nextDay"));
		nextDay.setName("myDayNextDay");
		nextDay.addActionListener(e -> setDate(selectedDate.plusDays(1)));
		JButton situationDay = new JButton(Messages.getString("MyDay.today"));
		situationDay.setName("myDayToday");
		situationDay.addActionListener(e -> setDate(situationDate()));
		dateLabel.setName("myDayDate");
		undoButton.setName("myDayUndo");
		undoButton.addActionListener(e -> undo());
		redoButton.setName("myDayRedo");
		redoButton.addActionListener(e -> redo());
		bar.add(title);
		bar.add(assigneeLabel);
		bar.add(assigneeCombo);
		bar.add(previousDay);
		bar.add(dateLabel);
		bar.add(nextDay);
		bar.add(situationDay);
		bar.add(undoButton);
		bar.add(redoButton);
		return bar;
	}

	private JComponent createHomeTab() {
		JPanel panel = new JPanel(new BorderLayout(0, 6));
		panel.setName("myDayHome");
		JPanel lists = new JPanel(new java.awt.GridLayout(2, 2, 6, 6));
		lists.add(listSection("MyDay.overdue", overdueList, this::overdueTasks));
		lists.add(listSection("MyDay.dueToday", dueTodayList, this::dueTodayTasks));
		lists.add(listSection("MyDay.recommended", recommendedList, this::recommendedTasks));
		lists.add(listSection("MyDay.consumption", consumptionList, () -> consumptionOrder(DEFAULT_WIP_LIMIT)));
		panel.add(lists, BorderLayout.CENTER);
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
		JButton open = new JButton(Messages.getString("MyDay.openTask"));
		open.setName("myDayOpenFromHome");
		open.addActionListener(e -> openSelected(openTarget));
		buttons.add(open);
		panel.add(buttons, BorderLayout.SOUTH);
		return panel;
	}

	private JComponent createMyTasksTab() {
		JPanel panel = new JPanel(new BorderLayout(0, 6));
		panel.setName("myDayMyTasks");
		panel.add(listSection("MyDay.myTasks", myTasksList, this::myTasks), BorderLayout.CENTER);
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
		JButton add = new JButton(Messages.getString("MyDay.addToToday"));
		add.setName("myDayAddToToday");
		add.addActionListener(e -> addSelectedToToday());
		JButton open = new JButton(Messages.getString("MyDay.openTask"));
		open.setName("myDayOpenFromTasks");
		open.addActionListener(e -> openSelected(myTasksList));
		buttons.add(add);
		buttons.add(open);
		editButtons.add(add);
		panel.add(buttons, BorderLayout.SOUTH);
		return panel;
	}

	private JComponent createTodayTab() {
		JPanel panel = new JPanel(new BorderLayout(0, 6));
		panel.setName("myDayTodayTab");
		panel.add(listSection("MyDay.todayList", todayList, this::todayTasks), BorderLayout.CENTER);
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
		JButton up = new JButton(Messages.getString("MyDay.moveUp"));
		up.setName("myDayMoveUp");
		up.addActionListener(e -> moveSelectedToday(-1));
		JButton down = new JButton(Messages.getString("MyDay.moveDown"));
		down.setName("myDayMoveDown");
		down.addActionListener(e -> moveSelectedToday(1));
		JButton remove = new JButton(Messages.getString("MyDay.remove"));
		remove.setName("myDayRemove");
		remove.addActionListener(e -> removeSelectedToday());
		JButton open = new JButton(Messages.getString("MyDay.openTask"));
		open.setName("myDayOpenFromToday");
		open.addActionListener(e -> openSelected(todayList));
		buttons.add(up);
		buttons.add(down);
		buttons.add(remove);
		buttons.add(open);
		editButtons.add(up);
		editButtons.add(down);
		editButtons.add(remove);
		panel.add(buttons, BorderLayout.SOUTH);
		return panel;
	}

	private JComponent listSection(String titleKey, JList<String> list, Supplier<List<Task>> tasks) {
		JPanel panel = new JPanel(new BorderLayout(0, 4));
		JLabel title = new JLabel(Messages.getString(titleKey));
		panel.add(title, BorderLayout.NORTH);
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setName("myDayList-" + titleKey);
		openRoutes.put(list, tasks);
		list.addMouseListener(new MouseAdapter() {
			@Override public void mouseClicked(MouseEvent event) {
				if (event.getClickCount() == 2 && javax.swing.SwingUtilities.isLeftMouseButton(event)) openSelected(list);
			}
		});
		list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "myDayOpen");
		list.getActionMap().put("myDayOpen", new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) { openSelected(list); }
		});
		list.addListSelectionListener(event -> {
			if (!event.getValueIsAdjusting() && list.getSelectedIndex() >= 0) openTarget = list;
		});
		JScrollPane scroll = new JScrollPane(list);
		scroll.setPreferredSize(new Dimension(380, 200));
		panel.add(scroll, BorderLayout.CENTER);
		return panel;
	}

	// ----- selection and dates -----

	/** Work resources of the opened plan that can be selected as the assignee. */
	public List<Resource> assignees() {
		List<Resource> result = new ArrayList<>();
		for (Resource resource : project.getResourcePool().getResourceList())
			if (resource != null && resource.isLabor() && resource.getUniqueId() != 0L) result.add(resource);
		return result;
	}

	public long assigneeId() {
		return assigneeId;
	}

	/** Selects one resource of the plan; 0 clears the selection, unknown IDs are refused. */
	public boolean selectAssignee(long resourceId) {
		if (resourceId != 0L && assignees().stream().noneMatch(r -> r.getUniqueId() == resourceId)) return false;
		assigneeId = resourceId;
		refresh();
		return true;
	}

	/** The plan's situation day, shared with the CCPM daily work view (#4053). */
	public LocalDate situationDate() {
		return snapshot().day();
	}

	/** The selected day of the manual today list. */
	public LocalDate date() {
		return selectedDate;
	}

	/** Changes the day of the manual today list; overdue and due-today stay on the situation day. */
	public boolean setDate(LocalDate date) {
		if (date == null) return false;
		selectedDate = date;
		refresh();
		return true;
	}

	// ----- assignee-scoped lists -----

	/** Normal tasks assigned to the selected assignee, in project order. */
	public List<Task> myTasks() {
		List<Task> result = new ArrayList<>();
		for (Task task : project.getTaskList()) {
			Row row = row(task);
			if (row != null && assignedTo(row, assigneeId)) result.add(task);
		}
		return result;
	}

	/** Unfinished assigned tasks whose finish is before the situation day. */
	public List<Task> overdueTasks() {
		LocalDate situation = situationDate();
		List<Task> result = new ArrayList<>();
		for (Task task : myTasks()) {
			LocalDate finish = utcDate(task.getEnd());
			if (!isComplete(task) && finish != null && finish.isBefore(situation)) result.add(task);
		}
		return result;
	}

	/** Unfinished assigned tasks whose finish is the situation day. */
	public List<Task> dueTodayTasks() {
		LocalDate situation = situationDate();
		List<Task> result = new ArrayList<>();
		for (Task task : myTasks()) {
			LocalDate finish = utcDate(task.getEnd());
			if (!isComplete(task) && finish != null && finish.isEqual(situation)) result.add(task);
		}
		return result;
	}

	/** The manual today list for the selected assignee and day, in stored order. */
	public List<Task> todayTasks() {
		WorkBoardData.TodayList entry = todayListEntry();
		if (entry == null) return List.of();
		Map<Long, Task> assigned = new LinkedHashMap<>();
		for (Task task : myTasks()) assigned.put(Long.valueOf(task.getUniqueId()), task);
		List<Task> result = new ArrayList<>();
		for (Long id : entry.taskIds()) {
			Task task = assigned.get(id);
			if (task != null && !result.contains(task)) result.add(task);
		}
		return result;
	}

	/** Recommended ready work in the shared default CCPM order (#4053). */
	public List<Task> recommendedTasks() {
		List<Task> result = new ArrayList<>();
		for (Row row : snapshot().rows()) {
			if (!assignedTo(row, assigneeId)) continue;
			if (row.state() != State.ACTIVE && row.state() != State.READY) continue;
			Task task = findTask(row.taskId());
			if (task != null) result.add(task);
		}
		return result;
	}

	/** The alternative WIP-aware consumption order of #4059; separate from the default order. */
	public List<Task> consumptionOrder(int wipLimit) {
		String key = Long.toString(assigneeId);
		CriticalChainManagementSnapshot management = managementSnapshot();
		List<DailyWorkPlanner.Candidate> candidates = new ArrayList<>();
		Map<String, Task> byId = new LinkedHashMap<>();
		for (Task task : myTasks()) {
			Row row = row(task);
			DailyWorkPlanner.State state = row == null ? DailyWorkPlanner.State.BLOCKED : switch (row.state()) {
				case DONE -> DailyWorkPlanner.State.DONE;
				case ACTIVE -> DailyWorkPlanner.State.ACTIVE;
				case ADJUST -> DailyWorkPlanner.State.BLOCKED;
				case READY -> DailyWorkPlanner.State.READY;
			};
			String id = String.format("%019d", task.getUniqueId());
			candidates.add(new DailyWorkPlanner.Candidate(id, key, state, utcDate(task.getStart()),
					utcDate(task.getEnd()), bufferPercent(management, task)));
			byId.put(id, task);
		}
		DailyWorkPlanner.Queue queue = DailyWorkPlanner.plan(candidates, key, situationDate(), wipLimit);
		List<Task> result = new ArrayList<>();
		for (DailyWorkPlanner.Candidate candidate : queue.active()) result.add(byId.get(candidate.id()));
		for (DailyWorkPlanner.Candidate candidate : queue.suggested()) result.add(byId.get(candidate.id()));
		return result;
	}

	// ----- shared start decision, warnings and reasons -----

	/** Whether the task is finished. */
	public boolean isComplete(Task task) {
		return task != null && (task.getPercentComplete() >= 1.0 || task.getActualFinish() > 0L);
	}

	/** The shared start decision of #4053 for the task, or null when it is not in the analysis. */
	public State stateOf(Task task) {
		Row row = row(task);
		return row == null ? null : row.state();
	}

	/** Localized predecessor warnings from the shared #4053 reasons of the task. */
	public List<String> predecessorWarnings(Task task) {
		Row row = row(task);
		if (row == null) return List.of();
		List<String> warnings = new ArrayList<>();
		for (Reason reason : row.reasons())
			if (DEPENDENCY_REASONS.contains(reason)) warnings.add(ccpmText("daily.reason." + reason));
		return warnings;
	}

	/** Localized recommendation reason from the shared #4053 state, tier and reasons. */
	public String recommendationReason(Task task) {
		Row row = row(task);
		if (row == null) return "";
		List<String> parts = new ArrayList<>();
		parts.add(ccpmText(provisional(row) ? "daily.state.provisional" : "daily.state." + row.state()));
		if (row.state() == State.ACTIVE || row.state() == State.READY) parts.add(ccpmText("daily.tier." + row.tier()));
		for (Reason reason : row.reasons()) parts.add(ccpmText("daily.reason." + reason));
		return String.join(" · ", parts);
	}

	public int progressOf(Task task) {
		return (int) Math.round(task.getPercentComplete() * 100.0);
	}

	/** One display line of a task: name, progress, finish, warnings and reason. */
	public String taskText(Task task) {
		StringBuilder text = new StringBuilder(task.getName() == null ? "" : task.getName());
		text.append("  ").append(progressOf(task)).append("%");
		LocalDate finish = utcDate(task.getEnd());
		if (finish != null) text.append("  ").append(DateTimeFormatter.ISO_LOCAL_DATE.format(finish));
		List<String> warnings = predecessorWarnings(task);
		if (!warnings.isEmpty()) text.append("  ").append(Messages.format("MyDay.warning", String.join(", ", warnings)));
		text.append("  - ").append(recommendationReason(task));
		return text.toString();
	}

	// ----- manual today list -----

	/** Adds a task assigned to the selected assignee to the manual list of the selected day. */
	public boolean addToToday(long taskId) {
		Task task = findTask(taskId);
		if (task == null || project.isReadOnly() || !myTasks().contains(task)) return false;
		List<Long> ids = currentTodayIds();
		if (ids.contains(Long.valueOf(taskId))) return false;
		ids.add(Long.valueOf(taskId));
		return applyTodayList(ids);
	}

	/** Removes one task from the manual list of the selected day. */
	public boolean removeFromToday(long taskId) {
		if (project.isReadOnly()) return false;
		List<Long> ids = currentTodayIds();
		if (!ids.remove(Long.valueOf(taskId))) return false;
		return applyTodayList(ids);
	}

	/** Moves one task in the manual list: -1 is up (earlier) and +1 is down (later). */
	public boolean moveToday(long taskId, int direction) {
		if (project.isReadOnly() || (direction != -1 && direction != 1)) return false;
		List<Long> ids = currentTodayIds();
		int index = ids.indexOf(Long.valueOf(taskId));
		int target = index + direction;
		if (index < 0 || target < 0 || target >= ids.size()) return false;
		Long moved = ids.remove(index);
		ids.add(target, moved);
		return applyTodayList(ids);
	}

	/** Opens the task in the Gantt chart through the host. */
	public void openTask(long taskId) {
		if (host != null) host.openTask(taskId);
	}

	/** Titles of the Home, My Tasks and Today tabs, in display order. */
	public List<String> tabTitles() {
		List<String> titles = new ArrayList<>();
		for (int i = 0; i < tabs.getTabCount(); i++) titles.add(tabs.getTitleAt(i));
		return titles;
	}

	// ----- undo and storage -----

	public boolean undo() {
		if (project.getUndoController() == null || !project.getUndoController().canUndo()) return false;
		project.getUndoController().undo();
		refresh();
		return true;
	}

	public boolean redo() {
		if (project.getUndoController() == null || !project.getUndoController().canRedo()) return false;
		project.getUndoController().redo();
		refresh();
		return true;
	}

	public boolean canUndo() {
		return project.getUndoController() != null && project.getUndoController().canUndo();
	}

	public boolean canRedo() {
		return project.getUndoController() != null && project.getUndoController().canRedo();
	}

	/** Rebuilds every list from the project data; runs on the EDT for user actions. */
	public void refresh() {
		snapshot = captureSnapshot();
		updating = true;
		try {
			fill(overdueModel, overdueTasks());
			fill(dueTodayModel, dueTodayTasks());
			fill(recommendedModel, recommendedTasks());
			fill(consumptionModel, consumptionOrder(DEFAULT_WIP_LIMIT));
			fill(myTasksModel, myTasks());
			fill(todayModel, todayTasks());
			dateLabel.setText(selectedDate == null ? "" : DateTimeFormatter.ISO_LOCAL_DATE.format(selectedDate));
			undoButton.setEnabled(canUndo());
			redoButton.setEnabled(canRedo());
			for (JButton button : editButtons) button.setEnabled(!project.isReadOnly());
			Resource selected = null;
			for (int i = 0; i < assigneeCombo.getItemCount(); i++) {
				Resource item = assigneeCombo.getItemAt(i);
				if (item.getUniqueId() == assigneeId) {
					selected = item;
					break;
				}
			}
			assigneeCombo.setSelectedItem(selected);
		} finally {
			updating = false;
		}
		revalidate();
		repaint();
	}

	private void fill(DefaultListModel<String> model, List<Task> tasks) {
		model.clear();
		for (Task task : tasks) model.addElement(taskText(task));
	}

	private boolean applyTodayList(List<Long> ids) {
		WorkBoardData before = project.getWorkBoardData();
		long day = selectedDate.toEpochDay();
		List<WorkBoardData.TodayList> lists = new ArrayList<>();
		boolean replaced = false;
		for (WorkBoardData.TodayList list : before.todayLists()) {
			if (list.assigneeId() == assigneeId && list.date() == day) {
				replaced = true;
				if (!ids.isEmpty()) lists.add(new WorkBoardData.TodayList(assigneeId, day, ids));
			} else lists.add(list);
		}
		if (!replaced && !ids.isEmpty()) lists.add(new WorkBoardData.TodayList(assigneeId, day, ids));
		WorkBoardData after = new WorkBoardData(before.projectId(), before.columns(), before.visibleTaskIds(),
				before.cardFields(), lists, before.tasks(), before.labels(), before.sprints(), before.actuals(),
				before.goals(), before.comments(), before.attachments(), before.history());
		if (before.equals(after)) return false;
		project.setWorkBoardData(after);
		if (project.getUndoController() != null)
			project.getUndoController().getEditSupport().postEdit(new MyDayEdit(project, before, after, this::refresh));
		project.setDirty(true);
		refresh();
		return true;
	}

	private WorkBoardData.TodayList todayListEntry() {
		long day = selectedDate.toEpochDay();
		for (WorkBoardData.TodayList list : project.getWorkBoardData().todayLists())
			if (list.assigneeId() == assigneeId && list.date() == day) return list;
		return null;
	}

	private List<Long> currentTodayIds() {
		List<Long> ids = new ArrayList<>();
		for (Task task : todayTasks()) ids.add(Long.valueOf(task.getUniqueId()));
		return ids;
	}

	private void addSelectedToToday() {
		int index = myTasksList.getSelectedIndex();
		List<Task> tasks = myTasks();
		if (index < 0 || index >= tasks.size()) return;
		addToToday(tasks.get(index).getUniqueId());
	}

	private void moveSelectedToday(int direction) {
		int index = todayList.getSelectedIndex();
		List<Task> tasks = todayTasks();
		if (index < 0 || index >= tasks.size()) return;
		long taskId = tasks.get(index).getUniqueId();
		if (moveToday(taskId, direction)) {
			int moved = todayTasks().indexOf(findTask(taskId));
			if (moved >= 0) todayList.setSelectedIndex(moved);
		}
	}

	private void removeSelectedToday() {
		int index = todayList.getSelectedIndex();
		List<Task> tasks = todayTasks();
		if (index < 0 || index >= tasks.size()) return;
		removeFromToday(tasks.get(index).getUniqueId());
	}

	private void openSelected(JList<String> list) {
		if (list == null) return;
		Supplier<List<Task>> tasks = openRoutes.get(list);
		int index = list.getSelectedIndex();
		if (tasks == null || index < 0) return;
		List<Task> rows = tasks.get();
		if (index < rows.size()) openTask(rows.get(index).getUniqueId());
	}

	// ----- helpers -----

	private CriticalChainDailyWorkService.Snapshot snapshot() {
		if (snapshot == null) snapshot = captureSnapshot();
		return snapshot;
	}

	private CriticalChainDailyWorkService.Snapshot captureSnapshot() {
		try {
			CriticalChainManagementSnapshot captured = CriticalChainManagementSnapshot.current(project);
			if (captured == null) captured = CriticalChainManagementSnapshot.capture(project, new CriticalChainService());
			management = captured;
			return CriticalChainDailyWorkService.capture(project, captured);
		} catch (IllegalArgumentException | IllegalStateException unavailable) {
			management = null;
			long asOf = project.isStatusDateSet() ? project.getStatusDate() : project.context().today();
			LocalDate day = Instant.ofEpochMilli(asOf).atZone(ZoneOffset.UTC).toLocalDate();
			return new CriticalChainDailyWorkService.Snapshot(day, List.of());
		}
	}

	private CriticalChainManagementSnapshot managementSnapshot() {
		if (management != null) return management;
		CriticalChainManagementSnapshot current = CriticalChainManagementSnapshot.current(project);
		if (current != null) return current;
		try {
			return CriticalChainManagementSnapshot.capture(project, new CriticalChainService());
		} catch (IllegalArgumentException | IllegalStateException unavailable) {
			return null;
		}
	}

	private Row row(Task task) {
		if (task == null) return null;
		long taskId = task.getUniqueId();
		for (Row row : snapshot().rows())
			if (row.taskId() == taskId) return row;
		return null;
	}

	private static boolean assignedTo(Row row, long resourceId) {
		if (resourceId == 0L) return false;
		for (CriticalChainDailyWorkService.Assignee assignee : row.assignees())
			if (assignee.id() == resourceId) return true;
		return false;
	}

	private static boolean provisional(Row row) {
		if (row.state() != State.READY) return false;
		return row.reasons().contains(Reason.UNASSIGNED) || row.reasons().contains(Reason.UNKNOWN_CAPACITY)
				|| row.reasons().contains(Reason.FORECAST_LEAD);
	}

	private Task findTask(long taskId) {
		if (taskId == 0L) return null;
		for (Task task : project.getTaskList())
			if (task.getUniqueId() == taskId && !task.isSummary()) return task;
		return null;
	}

	private static LocalDate utcDate(long millis) {
		if (millis <= 0L) return null;
		return Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate();
	}

	private static double bufferPercent(CriticalChainManagementSnapshot management, Task task) {
		if (management == null || !management.summary().applied()) return 0.0;
		var facts = management.row(task.getUniqueId());
		Long planned = null;
		Long remaining = null;
		if (facts.criticalChain()) {
			planned = management.summary().bufferPlannedMillis();
			remaining = management.summary().bufferRemainingMillis();
		} else if (facts.mergeBufferMillis() != null) {
			planned = facts.mergeBufferMillis();
			remaining = facts.mergeBufferRemainingMillis();
		}
		if (planned == null || planned <= 0L || remaining == null) return 0.0;
		return 100.0 * (planned - remaining) / planned;
	}

	private static String ccpmText(String key) {
		return ResourceBundle.getBundle(CCPM_BUNDLE).getString(key);
	}
}

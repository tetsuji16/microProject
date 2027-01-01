/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.taskboard;

import com.microproject.i18n.Messages;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.model.workboard.TaskHistory;
import com.microproject.model.workboard.WorkBoardData;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

/** One project, no scheduling setters. The board's existing apply operation owns goal edits. */
final class TaskHistoryPanel extends JPanel {
    private final Project project;
    private final Predicate<WorkBoardData> apply;
    private final DefaultTableModel history = tableModel("date", "task", "field", "before", "after");
    private final DefaultTableModel goals = tableModel("goal", "progress");
    private final JTable goalTable = new JTable(goals);
    private List<WorkBoardData.Goal> shownGoals = List.of();

    TaskHistoryPanel(Project project, Predicate<WorkBoardData> apply) {
        super(new BorderLayout(8,8));
        this.project = project;
        this.apply = apply;
        var tabs = new JTabbedPane();
        JPanel historyTab = new JPanel(new BorderLayout(4,4));
        JLabel note = new JLabel("<html>" + text("note") + "</html>");
        historyTab.add(note, BorderLayout.NORTH);
        JTable historyTable = new JTable(history);
        historyTable.setName("taskHistoryTable");
        historyTab.add(new JScrollPane(historyTable), BorderLayout.CENTER);
        tabs.addTab(text("history"), historyTab);
        JPanel goalTab = new JPanel(new BorderLayout());
        goalTable.setName("taskGoalsTable");
        goalTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        goalTab.add(new JScrollPane(goalTable), BorderLayout.CENTER);
        var buttons = new JPanel();
        JButton add = new JButton(text("add"));
        JButton edit = new JButton(text("edit"));
        add.setEnabled(!project.isReadOnly() && !PrivacyDisplayMode.isMasked(project));
        edit.setEnabled(!project.isReadOnly() && !PrivacyDisplayMode.isMasked(project));
        add.addActionListener(e -> editGoal(null));
        edit.addActionListener(e -> {
            int row = goalTable.getSelectedRow();
            if (row >= 0) editGoal(shownGoals.get(row));
        });
        buttons.add(add); buttons.add(edit);
        goalTab.add(buttons, BorderLayout.SOUTH);
        tabs.addTab(text("goals"), goalTab);
        add(tabs);
        setPreferredSize(new Dimension(700, 420));
        refresh();
    }

    void refresh() {
        WorkBoardData data = project.findWorkBoardData();
        history.setRowCount(0); goals.setRowCount(0);
        if (PrivacyDisplayMode.isMasked(project)) { shownGoals = List.of(); return; }
        shownGoals = data == null ? List.of() : data.goals();
        var live = TaskHistory.eligible(project);
        if (data != null) for (var entry : data.history().reversed()) {
            Task task = live.get(entry.taskId());
            if (task == null) continue;
            history.addRow(new Object[] { Instant.ofEpochMilli(entry.at()).toString(),
                task.getName(), label(entry.field()), displayed(entry.field(), entry.before()), displayed(entry.field(), entry.after()) });
        }
        for (var goal : shownGoals) {
            var value = TaskHistory.progress(project, goal);
            goals.addRow(new Object[] {goal.name(),
                value.percent() == null ? text("notCounted") :
                    value.completed() + "/" + value.total() + " (" + value.percent() + "%)" });
        }
    }

    private void editGoal(WorkBoardData.Goal goal) {
        if (project.isReadOnly() || PrivacyDisplayMode.isMasked(project)) return;
        var tasks = List.copyOf(TaskHistory.eligible(project).values());
        JTextField name = new JTextField(goal == null ? "" : goal.name(), 25);
        var names = new JList<>(tasks.stream().map(t -> t.getId() + " " + t.getName()).toArray(String[]::new));
        names.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        if (goal != null) names.setSelectedIndices(java.util.stream.IntStream.range(0, tasks.size())
            .filter(i -> goal.taskIds().contains(tasks.get(i).getUniqueId())).toArray());
        JPanel form = new JPanel(new BorderLayout());
        form.add(name, BorderLayout.NORTH);
        form.add(new JScrollPane(names), BorderLayout.CENTER);
        if (JOptionPane.showConfirmDialog(this, form, goal == null ? text("add") : text("edit"),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        if (PrivacyDisplayMode.isMasked(project)) return;
        WorkBoardData data = project.findWorkBoardData();
        if (data == null) data = WorkBoardData.empty(project.getUniqueId());
        if (goal != null && !data.goals().contains(goal)) { refresh(); return; }
        List<Long> ids = java.util.Arrays.stream(names.getSelectedIndices()).mapToObj(i -> tasks.get(i).getUniqueId()).toList();
        var next = TaskHistory.withGoal(project, data, goal == null ? UUID.randomUUID().toString() : goal.id(), name.getText(), ids);
        if (!next.equals(data)) apply.test(next);
        refresh();
    }

    private static DefaultTableModel tableModel(String... keys) {
        return new DefaultTableModel(java.util.Arrays.stream(keys).map(TaskHistoryPanel::text).toArray(String[]::new), 0) {
            @Override public boolean isCellEditable(int row, int column) { return false; }
        };
    }

    private static String displayed(String field, String value) {
        if (!"Field.percentComplete".equals(field)) return value;
        try {
            return java.text.NumberFormat.getPercentInstance().format(Double.parseDouble(value));
        } catch (NumberFormatException invalid) {
            return value;
        }
    }

    private static String label(String field) {
        return switch(field) {
            case "board.column" -> text("column");
            case "Field.name", "Field.percentComplete" -> Messages.getString(field);
            default -> field;
        };
    }
    private static String text(String key) { return Messages.getString("TaskHistory." + key); }
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.workboard;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;

/** Detached work-board changes and live goal progress. Neither reads nor creates scheduling state. */
public final class TaskHistory {
    private TaskHistory() {}
    private static final int MAX_HISTORY = 2_000;
    private static final int MAX_TEXT = 1_024;
    public record Progress(int completed, int total) {
        public Integer percent() {
            return total == 0 ? null : (int) Math.round(completed * 100.0 / total);
        }
    }

    /** Do not resolve detached, masked, linked or foreign tasks by a coincident numeric ID. */
    public static Map<Long, Task> eligible(Project project) {
        Map<Long, Task> tasks = new LinkedHashMap<>();
        for (Task task : project.getTaskList()) {
            if (task.getUniqueId() != 0L && task.getOwningProject() == project
                    && !task.isSummary() && !task.isExternal() && !task.isSubproject()
                    && !task.isHiddenTask())
                tasks.put(task.getUniqueId(), task);
        }
        return tasks;
    }

    public static Progress progress(Project project, WorkBoardData.Goal goal) {
        Map<Long, Task> live = eligible(project);
        int completed = 0, total = 0;
        for (Long id : new java.util.LinkedHashSet<>(goal.taskIds())) {
            Task task = live.get(id);
            if (task == null) continue;
            total++;
            if (task.isComplete()) completed++;
        }
        return new Progress(completed, total);
    }

    public static WorkBoardData withGoal(Project project, WorkBoardData data, String id,
            String name, List<Long> taskIds) {
        if (!owns(project, data) || project.isReadOnly() || name == null || name.isBlank()
                || name.length() > 512 || id == null || id.isBlank()) return data;
        var distinct = new java.util.LinkedHashSet<>(taskIds);
        if (!eligible(project).keySet().containsAll(distinct)) return data;
        var goals = new ArrayList<>(data.goals());
        var replacement = new WorkBoardData.Goal(id, name.strip(), List.copyOf(distinct));
        for (int i = 0; i < goals.size(); i++) {
            if (goals.get(i).id().equals(id)) {
                goals.set(i, replacement);
                return copy(data, goals, data.history());
            }
        }
        goals.add(replacement);
        return copy(data, goals, data.history());
    }

    /** Common pure history receipt. The caller supplies only its committed, unmasked field. */
    public static WorkBoardData record(Project project, WorkBoardData data, Task task,
            String field, String before, String after, Clock clock) {
        if (!owns(project, data) || task == null || eligible(project).get(task.getUniqueId()) != task
                || data.history().size() >= MAX_HISTORY || (before != null && before.length() > MAX_TEXT)
                || (after != null && after.length() > MAX_TEXT)
                || Objects.equals(before, after) || before == null || after == null
                || !List.of("Field.name", "Field.percentComplete", "board.column").contains(field))
            return data;
        var entries = new ArrayList<>(data.history());
        entries.add(new WorkBoardData.HistoryEntry(UUID.randomUUID().toString(),
            task.getUniqueId(), clock.millis(), field, before, after));
        return copy(data, data.goals(), entries);
    }

    /** Board Undo can change its arrangement without rewriting completed historical facts. */
    public static WorkBoardData preserveHistory(WorkBoardData desired, WorkBoardData current) {
        return copy(desired, desired.goals(), current.history());
    }

    public static String fieldValue(Task task, String field) {
        return switch (field) {
            case "Field.name" -> Objects.toString(task.getName(), "");
            case "Field.percentComplete" -> Double.toString(task.getPercentComplete());
            default -> null;
        };
    }

    /** Called after settling a real task edit. The rollback receipt is a metadata-only restoration. */
    public static void appendCommitted(Project project, Task task, String field, String before) {
        String after = fieldValue(task, field);
        if (Objects.equals(before, after)) return;
        WorkBoardData stored = project.findWorkBoardData();
        WorkBoardData data = stored == null ? WorkBoardData.empty(project.getUniqueId()) : stored;
        WorkBoardData result = record(project, data, task, field, before, after, Clock.systemUTC());
        if (result == data) return;
        project.beforeRestore(() -> project.setWorkBoardData(stored));
        project.setWorkBoardData(result);
    }

    private static boolean owns(Project project, WorkBoardData data) {
        return data.projectId() == project.getUniqueId()
            || (project.findWorkBoardData() != null
                && project.findWorkBoardData().projectId() == data.projectId());
    }

    private static WorkBoardData copy(WorkBoardData data, List<WorkBoardData.Goal> goals,
            List<WorkBoardData.HistoryEntry> history) {
        return new WorkBoardData(data.projectId(), data.columns(), data.visibleTaskIds(),
            data.cardFields(), data.todayLists(), data.tasks(), data.labels(), data.sprints(),
            data.actuals(), goals, data.comments(), data.attachments(), history);
    }
}

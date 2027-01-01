/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.workboard;

import java.util.List;

/**
 * Daily-management data that has no MSPDI projection: board columns and card
 * settings, assignee today lists, per-task checklist and labels, labels,
 * sprints and actuals, goals, comments, local attachment references and task
 * change history.
 *
 * <p>The value is immutable. The project's stable ID and the task stable IDs
 * (task unique IDs) connect this data to the plan without changing it.
 */
public record WorkBoardData(long projectId, List<Column> columns, List<Long> visibleTaskIds,
		List<String> cardFields, List<TodayList> todayLists, List<TaskDetails> tasks,
		List<Label> labels, List<Sprint> sprints, List<Actual> actuals, List<Goal> goals,
		List<Comment> comments, List<Attachment> attachments, List<HistoryEntry> history) {

	/** Native daily-management record limits, shared by editors and the file codec. */
	public static final int MAX_RECORDS = 100_000;
	public static final int MAX_TEXT_CHARS = 1_048_576;

	public WorkBoardData {
		columns = List.copyOf(columns);
		visibleTaskIds = List.copyOf(visibleTaskIds);
		cardFields = List.copyOf(cardFields);
		todayLists = List.copyOf(todayLists);
		tasks = List.copyOf(tasks);
		labels = List.copyOf(labels);
		sprints = List.copyOf(sprints);
		actuals = List.copyOf(actuals);
		goals = List.copyOf(goals);
		comments = List.copyOf(comments);
		attachments = List.copyOf(attachments);
		history = List.copyOf(history);
	}

	/** A project without saved daily-management data. */
	public static WorkBoardData empty(long projectId) {
		return new WorkBoardData(projectId, List.of(), List.of(), List.of(), List.of(), List.of(),
				List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
	}

	public WorkBoardData withProjectId(long id) {
		return new WorkBoardData(id, columns, visibleTaskIds, cardFields, todayLists, tasks, labels,
				sprints, actuals, goals, comments, attachments, history);
	}

	/** True when the document has no daily-management data to save. */
	public boolean isEmpty() {
		return columns.isEmpty() && visibleTaskIds.isEmpty() && cardFields.isEmpty()
				&& todayLists.isEmpty() && tasks.isEmpty() && labels.isEmpty() && sprints.isEmpty()
				&& actuals.isEmpty() && goals.isEmpty() && comments.isEmpty() && attachments.isEmpty()
				&& history.isEmpty();
	}

	/** A board column; list order defines column order. */
	public record Column(String id, String name, boolean visible, Integer wipLimit) {
		public Column {
			java.util.Objects.requireNonNull(id);
			java.util.Objects.requireNonNull(name);
			if (wipLimit != null && wipLimit.intValue() < 0)
				throw new IllegalArgumentException("WIP limit must not be negative");
		}
	}

	/** Per-task board column, checklist and color labels. An empty column id uses the first column. */
	public record TaskDetails(long taskId, String columnId, List<String> labelIds,
			List<ChecklistItem> checklist) {
		public TaskDetails {
			java.util.Objects.requireNonNull(columnId);
			labelIds = List.copyOf(labelIds);
			checklist = List.copyOf(checklist);
		}
	}

	/** One checklist item in display order. */
	public record ChecklistItem(String id, String text, boolean done) {
		public ChecklistItem {
			java.util.Objects.requireNonNull(id);
			java.util.Objects.requireNonNull(text);
		}
	}

	/** A color label. */
	public record Label(String id, String name, String color) {
		public Label {
			java.util.Objects.requireNonNull(id);
			java.util.Objects.requireNonNull(name);
			java.util.Objects.requireNonNull(color);
		}
	}

	/** One assignee's manually ordered list for a civil day (epoch day). */
	public record TodayList(long assigneeId, long date, List<Long> taskIds) {
		public TodayList {
			taskIds = List.copyOf(taskIds);
		}
	}

	/** A sprint with its period and assigned tasks. */
	public record Sprint(String id, String name, long start, long finish, List<Long> taskIds) {
		public Sprint {
			java.util.Objects.requireNonNull(id);
			java.util.Objects.requireNonNull(name);
			taskIds = List.copyOf(taskIds);
		}
	}

	/** Estimate and actual quantity for a task, optionally within a sprint. */
	public record Actual(long taskId, String sprintId, long estimate, long actual,
			boolean completed, long completedAt) {
		public Actual {
			java.util.Objects.requireNonNull(sprintId);
		}
	}

	/** A goal with its related tasks. */
	public record Goal(String id, String name, List<Long> taskIds) {
		public Goal {
			java.util.Objects.requireNonNull(id);
			java.util.Objects.requireNonNull(name);
			taskIds = List.copyOf(taskIds);
		}
	}

	/** A task comment with mentions and attachment references. */
	public record Comment(String id, long taskId, long authorId, String text, long createdAt,
			List<Long> mentions, List<String> attachmentIds) {
		public Comment {
			java.util.Objects.requireNonNull(id);
			java.util.Objects.requireNonNull(text);
			mentions = List.copyOf(mentions);
			attachmentIds = List.copyOf(attachmentIds);
		}
	}

	/** A local attachment reference, stored as a relative path. */
	public record Attachment(String id, String name, String path) {
		public Attachment {
			java.util.Objects.requireNonNull(id);
			java.util.Objects.requireNonNull(name);
			java.util.Objects.requireNonNull(path);
		}
	}

	/** One recorded field change, with text before and after. */
	public record HistoryEntry(String id, long taskId, long at, String field, String before, String after) {
		public HistoryEntry {
			java.util.Objects.requireNonNull(id);
			java.util.Objects.requireNonNull(field);
			java.util.Objects.requireNonNull(before);
			java.util.Objects.requireNonNull(after);
		}
	}
}

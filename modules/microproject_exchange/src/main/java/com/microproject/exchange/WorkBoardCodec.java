/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongUnaryOperator;

import com.microproject.model.task.Project;
import com.microproject.model.workboard.WorkBoardData;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Versioned, bounded codec for daily-management data stored in the optional
 * {@value #ENTRY} MPO sidecar. A file without the entry opens with
 * {@link WorkBoardData#empty(long)} defaults. The data never edits tasks or
 * their schedule.
 */
public final class WorkBoardCodec {
	public static final String ENTRY = "microproject/work-board-v1.json";
	private static final int VERSION = 1;
	private static final ObjectMapper JSON = MpoFileImporter.JSON;
	private static final int MAX_RECORDS = 100_000;

	private static final Set<String> ROOT_FIELDS = Set.of("version", "projectId", "columns",
			"visibleTaskIds", "cardFields", "todayLists", "tasks", "labels", "sprints", "actuals",
			"goals", "comments", "attachments", "history");
	private static final Set<String> COLUMN_FIELDS = Set.of("id", "name", "visible", "wipLimit");
	private static final Set<String> TASK_FIELDS = Set.of("taskId", "columnId", "labelIds", "checklist");
	private static final Set<String> CHECK_FIELDS = Set.of("id", "text", "done");
	private static final Set<String> LABEL_FIELDS = Set.of("id", "name", "color");
	private static final Set<String> TODAY_FIELDS = Set.of("assigneeId", "date", "taskIds");
	private static final Set<String> SPRINT_FIELDS = Set.of("id", "name", "start", "finish", "taskIds");
	private static final Set<String> ACTUAL_FIELDS = Set.of("taskId", "sprintId", "estimate", "actual",
			"completed", "completedAt");
	private static final Set<String> GOAL_FIELDS = Set.of("id", "name", "taskIds");
	private static final Set<String> COMMENT_FIELDS = Set.of("id", "taskId", "authorId", "text",
			"createdAt", "mentions", "attachmentIds");
	private static final Set<String> ATTACHMENT_FIELDS = Set.of("id", "name", "path");
	private static final Set<String> HISTORY_FIELDS = Set.of("id", "taskId", "at", "field", "before", "after");

	private WorkBoardCodec() { }

	/** Encodes the data and re-reads the bytes as a self-check. */
	public static byte[] write(WorkBoardData data) throws IOException {
		if (data == null) throw new IOException("Missing work board data");
		try {
			ObjectNode root = JSON.createObjectNode();
			root.put("version", VERSION);
			root.put("projectId", data.projectId());
			ArrayNode columns = root.putArray("columns");
			for (WorkBoardData.Column column : data.columns()) {
				ObjectNode node = columns.addObject();
				node.put("id", column.id());
				node.put("name", column.name());
				node.put("visible", column.visible());
				if (column.wipLimit() == null) node.putNull("wipLimit");
				else node.put("wipLimit", column.wipLimit().intValue());
			}
			longIds(root.putArray("visibleTaskIds"), data.visibleTaskIds());
			strings(root.putArray("cardFields"), data.cardFields());
			ArrayNode today = root.putArray("todayLists");
			for (WorkBoardData.TodayList list : data.todayLists()) {
				ObjectNode node = today.addObject();
				node.put("assigneeId", list.assigneeId());
				node.put("date", list.date());
				longIds(node.putArray("taskIds"), list.taskIds());
			}
			ArrayNode tasks = root.putArray("tasks");
			for (WorkBoardData.TaskDetails details : data.tasks()) {
				ObjectNode node = tasks.addObject();
				node.put("taskId", details.taskId());
				node.put("columnId", details.columnId());
				strings(node.putArray("labelIds"), details.labelIds());
				ArrayNode checklist = node.putArray("checklist");
				for (WorkBoardData.ChecklistItem item : details.checklist()) {
					ObjectNode check = checklist.addObject();
					check.put("id", item.id());
					check.put("text", item.text());
					check.put("done", item.done());
				}
			}
			ArrayNode labels = root.putArray("labels");
			for (WorkBoardData.Label label : data.labels()) {
				ObjectNode node = labels.addObject();
				node.put("id", label.id());
				node.put("name", label.name());
				node.put("color", label.color());
			}
			ArrayNode sprints = root.putArray("sprints");
			for (WorkBoardData.Sprint sprint : data.sprints()) {
				ObjectNode node = sprints.addObject();
				node.put("id", sprint.id());
				node.put("name", sprint.name());
				node.put("start", sprint.start());
				node.put("finish", sprint.finish());
				longIds(node.putArray("taskIds"), sprint.taskIds());
			}
			ArrayNode actuals = root.putArray("actuals");
			for (WorkBoardData.Actual actual : data.actuals()) {
				ObjectNode node = actuals.addObject();
				node.put("taskId", actual.taskId());
				node.put("sprintId", actual.sprintId());
				node.put("estimate", actual.estimate());
				node.put("actual", actual.actual());
				node.put("completed", actual.completed());
				node.put("completedAt", actual.completedAt());
			}
			ArrayNode goals = root.putArray("goals");
			for (WorkBoardData.Goal goal : data.goals()) {
				ObjectNode node = goals.addObject();
				node.put("id", goal.id());
				node.put("name", goal.name());
				longIds(node.putArray("taskIds"), goal.taskIds());
			}
			ArrayNode comments = root.putArray("comments");
			for (WorkBoardData.Comment comment : data.comments()) {
				ObjectNode node = comments.addObject();
				node.put("id", comment.id());
				node.put("taskId", comment.taskId());
				node.put("authorId", comment.authorId());
				node.put("text", comment.text());
				node.put("createdAt", comment.createdAt());
				longIds(node.putArray("mentions"), comment.mentions());
				strings(node.putArray("attachmentIds"), comment.attachmentIds());
			}
			ArrayNode attachments = root.putArray("attachments");
			for (WorkBoardData.Attachment attachment : data.attachments()) {
				ObjectNode node = attachments.addObject();
				node.put("id", attachment.id());
				node.put("name", attachment.name());
				node.put("path", attachment.path());
			}
			ArrayNode history = root.putArray("history");
			for (WorkBoardData.HistoryEntry entry : data.history()) {
				ObjectNode node = history.addObject();
				node.put("id", entry.id());
				node.put("taskId", entry.taskId());
				node.put("at", entry.at());
				node.put("field", entry.field());
				node.put("before", entry.before());
				node.put("after", entry.after());
			}
			byte[] bytes = MpoFileImporter.jsonBytes(root);
			if (bytes.length > MpoFileImporter.MAX_ENTRY_BYTES)
				throw new IOException("MPO work board data exceeds entry size limit");
			read(bytes);
			return bytes;
		} catch (RuntimeException exception) {
			throw new IOException("Could not encode MPO work board data", exception);
		}
	}

	/** Decodes one stored sidecar. Legacy files without the entry use defaults instead. */
	public static WorkBoardData read(byte[] bytes) throws IOException {
		if (bytes == null || bytes.length == 0) throw new IOException("Empty MPO work board entry");
		if (bytes.length > MpoFileImporter.MAX_ENTRY_BYTES)
			throw new IOException("MPO work board data exceeds entry size limit");
		JsonNode root = MpoFileImporter.readTree(bytes);
		requireObject(root, ROOT_FIELDS, "work board data");
		if (requiredInt(root, "version") != VERSION) throw new IOException("Unsupported MPO work board version");
		long projectId = requiredLongValue(root, "projectId");

		List<WorkBoardData.Column> columns = new ArrayList<>();
		Set<String> columnIds = new HashSet<>();
		for (JsonNode item : array(root, "columns")) {
			requireObject(item, COLUMN_FIELDS, "work board column");
			String id = requiredId(item, "id");
			if (!columnIds.add(id)) throw new IOException("Duplicate work board column id");
			columns.add(new WorkBoardData.Column(id, requiredText(item, "name"),
					requiredBoolean(item, "visible"), optionalWipLimit(item)));
		}

		Set<String> cardFields = new LinkedHashSet<>();
		for (JsonNode item : array(root, "cardFields"))
			if (!cardFields.add(requiredTextValue(item, "cardField")))
				throw new IOException("Duplicate work board card field");
		List<String> fieldList = List.copyOf(cardFields);

		Set<String> labelIds = new HashSet<>();
		Map<String, WorkBoardData.Label> labels = new LinkedHashMap<>();
		for (JsonNode item : array(root, "labels")) {
			requireObject(item, LABEL_FIELDS, "work board label");
			String id = requiredId(item, "id");
			if (!labelIds.add(id)) throw new IOException("Duplicate work board label id");
			labels.put(id, new WorkBoardData.Label(id, requiredText(item, "name"), requiredText(item, "color")));
		}

		Set<String> attachmentIds = new HashSet<>();
		List<WorkBoardData.Attachment> attachments = new ArrayList<>();
		for (JsonNode item : array(root, "attachments")) {
			requireObject(item, ATTACHMENT_FIELDS, "work board attachment");
			String id = requiredId(item, "id");
			if (!attachmentIds.add(id)) throw new IOException("Duplicate work board attachment id");
			attachments.add(new WorkBoardData.Attachment(id, requiredText(item, "name"), requiredText(item, "path")));
		}

		Set<String> sprintIds = new HashSet<>();
		List<WorkBoardData.Sprint> sprints = new ArrayList<>();
		for (JsonNode item : array(root, "sprints")) {
			requireObject(item, SPRINT_FIELDS, "work board sprint");
			String id = requiredId(item, "id");
			if (!sprintIds.add(id)) throw new IOException("Duplicate work board sprint id");
			long start = requiredNonNegativeLong(item, "start");
			long finish = requiredNonNegativeLong(item, "finish");
			if (finish < start) throw new IOException("Invalid work board sprint period");
			sprints.add(new WorkBoardData.Sprint(id, requiredText(item, "name"), start, finish,
					uniqueTaskIds(item, "taskIds")));
		}

		Set<String> goalIds = new HashSet<>();
		List<WorkBoardData.Goal> goals = new ArrayList<>();
		for (JsonNode item : array(root, "goals")) {
			requireObject(item, GOAL_FIELDS, "work board goal");
			String id = requiredId(item, "id");
			if (!goalIds.add(id)) throw new IOException("Duplicate work board goal id");
			goals.add(new WorkBoardData.Goal(id, requiredText(item, "name"), uniqueTaskIds(item, "taskIds")));
		}

		Set<String> todayKeys = new HashSet<>();
		List<WorkBoardData.TodayList> todayLists = new ArrayList<>();
		for (JsonNode item : array(root, "todayLists")) {
			requireObject(item, TODAY_FIELDS, "work board today list");
			long assigneeId = requiredNonZeroLong(item, "assigneeId");
			long date = requiredNonNegativeLong(item, "date");
			if (!todayKeys.add(assigneeId + "|" + date))
				throw new IOException("Duplicate work board today list");
			todayLists.add(new WorkBoardData.TodayList(assigneeId, date, uniqueTaskIds(item, "taskIds")));
		}

		Set<Long> taskDetails = new HashSet<>();
		List<WorkBoardData.TaskDetails> tasks = new ArrayList<>();
		for (JsonNode item : array(root, "tasks")) {
			// Entries written before boards had columns for tasks carry no column.
			if (item instanceof ObjectNode details && !details.has("columnId")) details.put("columnId", "");
			requireObject(item, TASK_FIELDS, "work board task details");
			long taskId = requiredNonZeroLong(item, "taskId");
			if (!taskDetails.add(Long.valueOf(taskId))) throw new IOException("Duplicate work board task details");
			String columnId = requiredText(item, "columnId");
			if (!columnId.isEmpty() && !columnIds.contains(columnId))
				throw new IOException("Dangling work board column reference");
			Set<String> taskLabelIds = new LinkedHashSet<>();
			for (JsonNode value : array(item, "labelIds")) {
				String labelId = requiredTextValue(value, "label reference");
				if (!labels.containsKey(labelId)) throw new IOException("Dangling work board label reference");
				if (!taskLabelIds.add(labelId)) throw new IOException("Duplicate work board task label");
			}
			Set<String> checkIds = new HashSet<>();
			List<WorkBoardData.ChecklistItem> checklist = new ArrayList<>();
			for (JsonNode check : array(item, "checklist")) {
				requireObject(check, CHECK_FIELDS, "work board checklist item");
				String id = requiredId(check, "id");
				if (!checkIds.add(id)) throw new IOException("Duplicate work board checklist item id");
				checklist.add(new WorkBoardData.ChecklistItem(id, requiredText(check, "text"),
						requiredBoolean(check, "done")));
			}
			tasks.add(new WorkBoardData.TaskDetails(taskId, columnId, List.copyOf(taskLabelIds), checklist));
		}

		Set<String> actualKeys = new HashSet<>();
		List<WorkBoardData.Actual> actuals = new ArrayList<>();
		for (JsonNode item : array(root, "actuals")) {
			requireObject(item, ACTUAL_FIELDS, "work board actual");
			long taskId = requiredNonZeroLong(item, "taskId");
			String sprintId = requiredText(item, "sprintId");
			if (!sprintId.isEmpty() && !sprintIds.contains(sprintId))
				throw new IOException("Dangling work board sprint reference");
			if (!actualKeys.add(taskId + "|" + sprintId)) throw new IOException("Duplicate work board actual");
			long estimate = requiredNonNegativeLong(item, "estimate");
			long actual = requiredNonNegativeLong(item, "actual");
			boolean completed = requiredBoolean(item, "completed");
			long completedAt = requiredNonNegativeLong(item, "completedAt");
			if (!completed && completedAt != 0L) throw new IOException("Incomplete work board actual has a completion time");
			actuals.add(new WorkBoardData.Actual(taskId, sprintId, estimate, actual, completed, completedAt));
		}

		Set<String> commentIds = new HashSet<>();
		List<WorkBoardData.Comment> comments = new ArrayList<>();
		for (JsonNode item : array(root, "comments")) {
			requireObject(item, COMMENT_FIELDS, "work board comment");
			String id = requiredId(item, "id");
			if (!commentIds.add(id)) throw new IOException("Duplicate work board comment id");
			long taskId = requiredNonZeroLong(item, "taskId");
			long authorId = requiredNonZeroLong(item, "authorId");
			String text = requiredText(item, "text");
			long createdAt = requiredNonNegativeLong(item, "createdAt");
			List<Long> mentions = uniqueNonZeroLongs(array(item, "mentions"), "mention");
			Set<String> references = new LinkedHashSet<>();
			for (JsonNode value : array(item, "attachmentIds")) {
				String attachmentId = requiredTextValue(value, "attachment reference");
				if (!attachmentIds.contains(attachmentId)) throw new IOException("Dangling work board attachment reference");
				if (!references.add(attachmentId)) throw new IOException("Duplicate work board comment attachment");
			}
			comments.add(new WorkBoardData.Comment(id, taskId, authorId, text, createdAt, mentions,
					List.copyOf(references)));
		}

		Set<String> historyIds = new HashSet<>();
		List<WorkBoardData.HistoryEntry> history = new ArrayList<>();
		for (JsonNode item : array(root, "history")) {
			requireObject(item, HISTORY_FIELDS, "work board history entry");
			String id = requiredId(item, "id");
			if (!historyIds.add(id)) throw new IOException("Duplicate work board history id");
			history.add(new WorkBoardData.HistoryEntry(id, requiredNonZeroLong(item, "taskId"),
					requiredNonNegativeLong(item, "at"), requiredText(item, "field"),
					requiredText(item, "before"), requiredText(item, "after")));
		}

		return new WorkBoardData(projectId, columns, uniqueTaskIds(root, "visibleTaskIds"),
				fieldList, todayLists, tasks, List.copyOf(labels.values()), sprints, actuals, goals, comments,
				attachments, history);
	}

	/**
	 * Encodes the project's daily-management state, or returns null when it has none.
	 * References are written with the ids that content.xml uses (the maps of model id
	 * to serialized UID); the live data is not changed. Without state, an unreadable
	 * {@code existing} entry is kept.
	 */
	static byte[] capture(Project project, Map<Long, Long> taskIds, Map<Long, Long> resourceIds, byte[] existing)
			throws IOException {
		WorkBoardData data = project.findWorkBoardData();
		if (!com.microproject.model.workboard.WorkBoardAvailability.canEdit(project)) {
			if (data != null && !data.isEmpty())
				throw new IOException("Cannot replace unreadable work-board data");
			if (existing == null) throw new IOException("Cannot preserve unreadable work-board data");
			return existing.clone();
		}
		if (data != null) {
			WorkBoardData bound = data.withProjectId(project.getUniqueId());
			if (!bound.isEmpty()) return write(serialized(bound, taskIds, resourceIds));
		}
		return existing != null && decode(existing) == null ? existing.clone() : null;
	}

	/**
	 * Restores the sidecar into the project. An absent or unreadable entry keeps the
	 * defaults and never creates a model edit.
	 */
	public static void restore(Project project, byte[] bytes) throws IOException {
		WorkBoardData data = decode(bytes);
		if (data == null) {
			com.microproject.model.workboard.WorkBoardAvailability.received(project, bytes != null);
			project.removeTransientDocumentState(WorkBoardData.class);
			return;
		}
		long expected = project.getUniqueId();
		if (data.projectId() != expected && (data.projectId() != 0L || expected != 0L))
			throw new IOException("MPO work board project id does not match content.xml");
		com.microproject.model.workboard.WorkBoardAvailability.received(project, false);
		project.removeTransientDocumentState(WorkBoardData.class);
		project.getOrCreateTransientDocumentState(WorkBoardData.class, () -> data);
	}

	private static WorkBoardData decode(byte[] bytes) {
		if (bytes == null) return null;
		try {
			return read(bytes);
		} catch (IOException | RuntimeException unreadable) {
			return null;
		}
	}

	private static WorkBoardData serialized(WorkBoardData data, Map<Long, Long> taskIds, Map<Long, Long> resourceIds) {
		LongUnaryOperator task = serializedId(taskIds);
		LongUnaryOperator person = serializedId(resourceIds);
		return new WorkBoardData(data.projectId(), data.columns(), map(data.visibleTaskIds(), task), data.cardFields(),
				data.todayLists().stream().map(list -> new WorkBoardData.TodayList(
						person.applyAsLong(list.assigneeId()), list.date(), map(list.taskIds(), task))).toList(),
				data.tasks().stream().map(details -> new WorkBoardData.TaskDetails(
						task.applyAsLong(details.taskId()), details.columnId(), details.labelIds(), details.checklist())).toList(),
				data.labels(),
				data.sprints().stream().map(sprint -> new WorkBoardData.Sprint(sprint.id(), sprint.name(),
						sprint.start(), sprint.finish(), map(sprint.taskIds(), task))).toList(),
				data.actuals().stream().map(actual -> new WorkBoardData.Actual(task.applyAsLong(actual.taskId()),
						actual.sprintId(), actual.estimate(), actual.actual(), actual.completed(),
						actual.completedAt())).toList(),
				data.goals().stream().map(goal -> new WorkBoardData.Goal(goal.id(), goal.name(),
						map(goal.taskIds(), task))).toList(),
				data.comments().stream().map(comment -> new WorkBoardData.Comment(comment.id(),
						task.applyAsLong(comment.taskId()), person.applyAsLong(comment.authorId()), comment.text(),
						comment.createdAt(), map(comment.mentions(), person), comment.attachmentIds())).toList(),
				data.attachments(),
				data.history().stream().map(entry -> new WorkBoardData.HistoryEntry(entry.id(),
						task.applyAsLong(entry.taskId()), entry.at(), entry.field(), entry.before(),
						entry.after())).toList());
	}

	/**
	 * A reference to a removed object is retained, but moved out of the way when the
	 * export gives its number to another object.
	 */
	private static LongUnaryOperator serializedId(Map<Long, Long> identities) {
		Set<Long> used = new HashSet<>(identities.values());
		return id -> {
			Long mapped = identities.get(id);
			if (mapped != null) return mapped;
			return used.contains(id) ? Long.MIN_VALUE + id : id;
		};
	}

	private static List<Long> map(List<Long> ids, LongUnaryOperator mapping) {
		return ids.stream().map(mapping::applyAsLong).toList();
	}

	private static void longIds(ArrayNode node, List<Long> ids) {
		for (long id : ids) node.add(id);
	}

	private static void strings(ArrayNode node, List<String> values) {
		for (String value : values) node.add(value);
	}

	private static List<Long> uniqueTaskIds(JsonNode node, String field) throws IOException {
		List<Long> ids = uniqueLongs(array(node, field), "task reference");
		for (long id : ids) if (id == 0L) throw new IOException("Invalid zero work board task id");
		return ids;
	}

	private static List<Long> uniqueNonZeroLongs(JsonNode array, String name) throws IOException {
		List<Long> ids = uniqueLongs(array, name);
		for (long id : ids) if (id == 0L) throw new IOException("Invalid zero work board " + name);
		return ids;
	}

	private static List<Long> uniqueLongs(JsonNode array, String name) throws IOException {
		List<Long> result = new ArrayList<>(array.size());
		Set<Long> seen = new HashSet<>();
		for (JsonNode value : array) {
			if (!value.isIntegralNumber() || !value.canConvertToLong())
				throw new IOException("Invalid work board " + name);
			long id = value.longValue();
			if (!seen.add(Long.valueOf(id))) throw new IOException("Duplicate work board " + name);
			result.add(Long.valueOf(id));
		}
		return result;
	}

	private static JsonNode array(JsonNode node, String field) throws IOException {
		JsonNode result = node.path(field);
		if (!result.isArray()) throw new IOException("Invalid work board " + field);
		if (result.size() > MAX_RECORDS) throw new IOException("Work board " + field + " exceeds record limit");
		return result;
	}

	private static void requireObject(JsonNode node, Set<String> fields, String description) throws IOException {
		if (!node.isObject() || node.size() != fields.size() || !fields.stream().allMatch(node::has))
			throw new IOException("Invalid fields in " + description);
	}

	private static int requiredInt(JsonNode node, String field) throws IOException {
		JsonNode value = node.get(field);
		if (value == null || !value.isIntegralNumber() || !value.canConvertToInt())
			throw new IOException("Invalid work board " + field);
		return value.intValue();
	}

	private static long requiredLongValue(JsonNode node, String field) throws IOException {
		JsonNode value = node.get(field);
		if (value == null || !value.isIntegralNumber() || !value.canConvertToLong())
			throw new IOException("Invalid work board " + field);
		return value.longValue();
	}

	private static long requiredNonNegativeLong(JsonNode node, String field) throws IOException {
		long value = requiredLongValue(node, field);
		if (value < 0L) throw new IOException("Invalid work board " + field);
		return value;
	}

	private static long requiredNonZeroLong(JsonNode node, String field) throws IOException {
		long value = requiredLongValue(node, field);
		if (value == 0L) throw new IOException("Invalid zero work board " + field);
		return value;
	}

	private static boolean requiredBoolean(JsonNode node, String field) throws IOException {
		JsonNode value = node.get(field);
		if (value == null || !value.isBoolean()) throw new IOException("Invalid work board " + field);
		return value.booleanValue();
	}

	private static Integer optionalWipLimit(JsonNode node) throws IOException {
		JsonNode value = node.get("wipLimit");
		if (value == null || value.isNull()) return null;
		if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < 0)
			throw new IOException("Invalid work board wipLimit");
		return Integer.valueOf(value.intValue());
	}

	/** Text that may be empty but must be present and bounded. */
	private static String requiredText(JsonNode node, String field) throws IOException {
		JsonNode value = node.get(field);
		if (value == null || !value.isTextual()) throw new IOException("Invalid work board " + field);
		String text = value.textValue();
		if (text.length() > MpoFileImporter.MAX_JSON_STRING_CHARS)
			throw new IOException("Work board " + field + " exceeds string limit");
		return text;
	}

	private static String requiredTextValue(JsonNode value, String name) throws IOException {
		if (value == null || !value.isTextual() || value.textValue().isEmpty())
			throw new IOException("Invalid work board " + name);
		if (value.textValue().length() > MpoFileImporter.MAX_JSON_STRING_CHARS)
			throw new IOException("Work board " + name + " exceeds string limit");
		return value.textValue();
	}

	private static String requiredId(JsonNode node, String field) throws IOException {
		JsonNode value = node.get(field);
		if (value == null || !value.isTextual() || value.textValue().isBlank())
			throw new IOException("Invalid work board " + field);
		if (value.textValue().length() > MpoFileImporter.MAX_JSON_STRING_CHARS)
			throw new IOException("Work board " + field + " exceeds string limit");
		return value.textValue();
	}
}

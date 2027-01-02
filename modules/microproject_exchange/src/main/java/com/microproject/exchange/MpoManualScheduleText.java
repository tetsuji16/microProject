/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static com.microproject.exchange.MpoJsonValues.integralLong;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.microproject.model.task.ManualScheduleText;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Text in place of the start, finish or duration of a manually scheduled task (#4211). content.xml holds the dates
 * the schedule uses. An older application keeps this entry without reading it, so a record counts only while its
 * task still has the schedule it was saved with: an edit made there wins, and a deleted task is skipped.
 */
final class MpoManualScheduleText {
	static final String ENTRY = "microproject/manual-schedule-text.json";
	/** The elements of an MSPDI task that tell whether it is the saved task with the saved schedule. */
	private static final List<String> SCHEDULE = List.of("CreateDate", "Manual", "Start", "Finish", "Duration");

	private MpoManualScheduleText() {
	}

	/** Returns null when no task has such text, so that an ordinary file has no entry. */
	static byte[] capture(Project project, byte[] projectXml, String taskIdentities) throws IOException {
		boolean any = false;
		for (java.util.Iterator<Task> tasks = MpoSidecarJson.writtenOutline(project); tasks.hasNext() && !any;)
			any = !tasks.next().getManualScheduleText().isNone();
		if (!any) return null;
		JsonNode identities = MpoFileImporter.readTree(taskIdentities);
		Map<Long, String> schedules = schedules(projectXml);
		ObjectNode root = MpoFileImporter.JSON.createObjectNode();
		root.put("version", 1);
		var records = root.putArray("tasks");
		for (java.util.Iterator<Task> tasks = MpoSidecarJson.writtenOutline(project); tasks.hasNext();) {
			Task task = tasks.next();
			ManualScheduleText text = task.getManualScheduleText();
			if (text.isNone()) continue;
			JsonNode uid = identities.path(String.valueOf(task.getUniqueId()));
			String schedule = uid.canConvertToLong() ? schedules.get(Long.valueOf(uid.longValue())) : null;
			if (schedule == null) throw new IOException("Missing serialized task identity for manual schedule text");
			ObjectNode node = records.addObject();
			node.put("taskUid", uid.longValue());
			node.put("xml", schedule);
			if (text.start() != null) node.put("start", text.start());
			if (text.finish() != null) node.put("finish", text.finish());
			if (text.duration() != null) node.put("duration", text.duration());
		}
		if (records.size() > MpoFileImporter.MAX_RECORD_COUNT)
			throw new IOException("MPO cannot hold the manual schedule text of so large a project");
		return MpoFileImporter.jsonBytes(root);
	}

	static void restore(Project project, byte[] bytes, byte[] projectXml) throws IOException {
		if (bytes == null) return;
		JsonNode root = MpoFileImporter.readTree(bytes);
		JsonNode records = root.path("tasks");
		if (!root.path("version").isInt() || root.path("version").intValue() != 1 || !records.isArray()
				|| records.size() > MpoFileImporter.MAX_RECORD_COUNT) throw invalid();
		Map<Long, String> schedules = schedules(projectXml);
		Map<Long, Task> tasks = MpoSidecarJson.tasksByUniqueId(project);
		java.util.HashSet<Long> seen = new java.util.HashSet<>();
		for (JsonNode node : records) {
			Long uid = Long.valueOf(integralLong(node.path("taskUid"), "taskUid"));
			JsonNode saved = node.path("xml");
			ManualScheduleText text = ManualScheduleText.of(text(node, "start"), text(node, "finish"), text(node, "duration"));
			if (!seen.add(uid) || !saved.isTextual() || text.isNone()) throw invalid();
			Task task = tasks.get(uid);
			if (task != null && saved.textValue().equals(schedules.get(uid))) task.setManualScheduleText(text);
		}
	}

	private static String text(JsonNode node, String name) throws IOException {
		JsonNode value = node.get(name);
		if (value == null) return null;
		if (!value.isTextual()) throw invalid();
		return value.textValue();
	}

	/** Per task UID, the text of the {@link #SCHEDULE} elements of content.xml. */
	private static Map<Long, String> schedules(byte[] projectXml) throws IOException {
		Map<Long, String> result = new HashMap<>();
		MpoXml.forEachRecord(projectXml, "Tasks", "Task", values -> {
			StringBuilder text = new StringBuilder();
			for (String name : SCHEDULE) text.append(values.getOrDefault(name, "")).append('|');
			result.put(MpoXml.uid(values), text.toString());
		}, name -> "UID".equals(name) || SCHEDULE.contains(name));
		return result;
	}

	private static IOException invalid() {
		return new IOException("Invalid MPO manual schedule text");
	}
}

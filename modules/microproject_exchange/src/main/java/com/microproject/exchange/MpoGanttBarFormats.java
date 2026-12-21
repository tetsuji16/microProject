/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.microproject.model.task.Project;
import com.microproject.view.configuration.GanttBarFormatOverrides;
import com.microproject.view.configuration.GanttBarFormatOverrides.BarFormat;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** Native optional per-task display state, independent of the interchange snapshot. */
final class MpoGanttBarFormats {
	static final String ENTRY = "microproject/gantt-bar-formats.json";
	private static final int VERSION = 1;
	private static final List<String> VIEWS = List.of(GanttBarFormatOverrides.STANDARD_VIEW,
		GanttBarFormatOverrides.TRACKING_VIEW);

	private MpoGanttBarFormats() {}

	static byte[] capture(Project project, GanttBarFormatOverrides.Snapshot formats, String taskIdentities) throws IOException {
		if (formats.isEmpty()) return null;
		var identities = MpoSidecarJson.readTaskIdentities(taskIdentities.getBytes(StandardCharsets.UTF_8));
		// Deleted tasks may retain their appearance for Undo. A visible task whose
		// appearance was edited but has no wire identity must not be silently lost.
		var liveTasks = MpoSidecarJson.tasksByUniqueId(project);
		for (var task : project.getTaskList()) liveTasks.putIfAbsent(task.getUniqueId(), task);
		for (long live : liveTasks.keySet()) {
			if (!identities.containsKey(live) && hasFormat(formats, live))
				throw new IOException("Cannot save a Gantt bar override without an MPO task identity");
		}
		// Use the .mpo snapshot's task identifiers, and write stable ordering for save receipts/merges.
		var wireToLive = new TreeMap<Long, Long>();
		for (Map.Entry<Long, Long> identity : identities.entrySet()) {
			long live = identity.getKey();
			if (!hasFormat(formats, live)) continue;
			if (wireToLive.put(identity.getValue(), live) != null)
				throw new IOException("Duplicate MPO task identity for Gantt bar formats");
		}
		if (wireToLive.isEmpty() && !formats.standardUsesTracking() && !formats.trackingUsesStandard()) return null;
		var root = MpoFileImporter.JSON.createObjectNode();
		root.put("version", VERSION);
		if (formats.standardUsesTracking()) root.put("standardUsesTracking", true);
		if (formats.trackingUsesStandard()) root.put("trackingUsesStandard", true);
		var values = root.putArray("barFormats");
		for (var task : wireToLive.entrySet()) {
			for (String view : VIEWS) {
				var format = formats.get(view, task.getValue());
				if (format.isAutomatic()) continue;
				var value = values.addObject();
				value.put("taskUid", task.getKey().longValue());
				value.put("view", view);
				putColor(value, "startRgb", format.getStartRgb());
				putColor(value, "middleRgb", format.getMiddleRgb());
				putColor(value, "endRgb", format.getEndRgb());
				if (format.getMilestoneShapeName() != null) value.put("milestoneShape", format.getMilestoneShapeName());
			}
		}
		return MpoFileImporter.jsonBytes(root);
	}

	static void restore(Project project, byte[] bytes, String taskIdentities) throws IOException {
		if (bytes == null) return; // Legacy and unformatted MPOs retain automatic formatting.
		var root = MpoFileImporter.readTree(bytes);
		if (root == null || !root.isObject() || !root.path("version").isIntegralNumber()
				|| !root.path("version").canConvertToInt() || root.path("version").intValue() != VERSION
				|| !root.path("barFormats").isArray() || taskIdentities == null)
			throw new IOException("Invalid MPO Gantt bar formats");
		var serialized = new HashSet<>(MpoSidecarJson.readTaskIdentities(
			taskIdentities.getBytes(StandardCharsets.UTF_8)).values());
		var tasks = MpoSidecarJson.tasksByUniqueId(project);
		for (var task : project.getTaskList()) tasks.putIfAbsent(task.getUniqueId(), task);
		var processed = new HashSet<ViewTask>();
		var restored = new GanttBarFormatOverrides();
		for (String name : List.of("standardUsesTracking", "trackingUsesStandard")) {
			if (root.has(name) && !root.get(name).isBoolean())
				throw new IOException("Invalid Gantt bar profile: " + name);
		}
		restored.setTrackingProfile(false, root.path("standardUsesTracking").asBoolean(false));
		restored.setTrackingProfile(true, !root.path("trackingUsesStandard").asBoolean(false));
		for (JsonNode value : root.path("barFormats")) {
			JsonNode uid = value.path("taskUid");
			if (!uid.isIntegralNumber() || !uid.canConvertToLong() || !value.path("view").isTextual())
				throw new IOException("Invalid MPO Gantt bar format task or view");
			long wireId = uid.longValue();
			String view = value.path("view").asText();
			if (!serialized.contains(wireId) || !VIEWS.contains(view) || !processed.add(new ViewTask(view, wireId)))
				throw new IOException("Unknown or duplicate MPO Gantt bar format task/view");
			var task = tasks.get(wireId);
			// The document can style a native external-predecessor placeholder locally.
			// This does not edit the referenced project or the schedule of the placeholder.
			if (task == null)
				throw new IOException("MPO Gantt bar format task is not in this project");
			JsonNode shapeNode = value.get("milestoneShape");
			String shape = shapeNode == null || shapeNode.isNull() ? null : BarFormat.normalizeMilestoneShapeName(shapeNode.asText());
			if (shapeNode != null && !shapeNode.isNull() && (!shapeNode.isTextual() || shape == null))
				throw new IOException("Invalid MPO Gantt milestone shape");
			restored.set(view, wireId, new BarFormat(readColor(value, "startRgb"), readColor(value, "middleRgb"),
				readColor(value, "endRgb"), shape));
		}
		project.setGanttBarFormatOverrides(restored);
	}

	private static boolean hasFormat(GanttBarFormatOverrides.Snapshot formats, long taskUid) {
		return VIEWS.stream().anyMatch(view -> !formats.get(view, taskUid).isAutomatic());
	}

	private static void putColor(ObjectNode node, String name, Integer rgb) {
		if (rgb != null) node.put(name, rgb.intValue());
	}

	private static Integer readColor(JsonNode parent, String name) throws IOException {
		JsonNode value = parent.get(name);
		if (value == null || value.isNull()) return null;
		if (!value.isIntegralNumber() || !value.canConvertToInt()
				|| value.intValue() < 0 || value.intValue() > 0xFFFFFF)
			throw new IOException("Invalid MPO Gantt bar color: " + name);
		return value.intValue();
	}

	private record ViewTask(String view, long taskUid) {}
}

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

	static byte[] capture(GanttBarFormatOverrides.Snapshot formats, String taskIdentities) throws IOException {
		if (formats.isEmpty()) return null;
		var identities = MpoSidecarJson.readTaskIdentities(taskIdentities.getBytes(StandardCharsets.UTF_8));
		// Use the .mpo snapshot's task identifiers, and write stable ordering for save receipts/merges.
		var wireToLive = new TreeMap<Long, Long>();
		for (Map.Entry<Long, Long> identity : identities.entrySet()) {
			long live = identity.getKey();
			if (VIEWS.stream().noneMatch(view -> !formats.get(view, live).isAutomatic())) continue;
			if (wireToLive.put(identity.getValue(), live) != null)
				throw new IOException("Duplicate MPO task identity for Gantt bar formats");
		}
		if (wireToLive.isEmpty()) return null;
		var root = MpoFileImporter.JSON.createObjectNode();
		root.put("version", VERSION);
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
		var processed = new HashSet<ViewTask>();
		var restored = new GanttBarFormatOverrides();
		for (JsonNode value : root.path("barFormats")) {
			JsonNode uid = value.path("taskUid");
			if (!uid.isIntegralNumber() || !uid.canConvertToLong() || !value.path("view").isTextual())
				throw new IOException("Invalid MPO Gantt bar format task or view");
			long wireId = uid.longValue();
			String view = value.path("view").asText();
			if (!serialized.contains(wireId) || !VIEWS.contains(view) || !processed.add(new ViewTask(view, wireId)))
				throw new IOException("Unknown or duplicate MPO Gantt bar format task/view");
			var task = tasks.get(wireId);
			if (task == null || task.isExternal())
				throw new IOException("MPO Gantt bar format task is not in this project");
			JsonNode shapeNode = value.get("milestoneShape");
			String shape = shapeNode == null ? null : BarFormat.normalizeMilestoneShapeName(shapeNode.asText());
			if (shapeNode != null && (!shapeNode.isTextual() || shape == null))
				throw new IOException("Invalid MPO Gantt milestone shape");
			restored.set(view, wireId, new BarFormat(readColor(value, "startRgb"), readColor(value, "middleRgb"),
				readColor(value, "endRgb"), shape));
		}
		project.setGanttBarFormatOverrides(restored);
	}

	private static void putColor(ObjectNode node, String name, Integer rgb) {
		if (rgb != null) node.put(name, rgb.intValue());
	}

	private static Integer readColor(JsonNode parent, String name) throws IOException {
		JsonNode value = parent.get(name);
		if (value == null) return null;
		if (!value.isIntegralNumber() || !value.canConvertToInt()
				|| value.intValue() < 0 || value.intValue() > 0xFFFFFF)
			throw new IOException("Invalid MPO Gantt bar color: " + name);
		return value.intValue();
	}

	private record ViewTask(String view, long taskUid) {}
}

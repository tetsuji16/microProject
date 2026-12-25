/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import com.microproject.model.gantt.GanttDrawing;
import com.microproject.model.gantt.GanttDrawings;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.model.format.SheetTextFormat;
import com.microproject.model.format.SheetTextStyleCategory;
import com.microproject.model.format.SheetTextStyles;
import com.microproject.model.format.SheetColumnWraps;
import com.microproject.view.network.PertManualPositions;
import static com.microproject.exchange.MpoJsonValues.*;
import static com.microproject.exchange.MpoSidecarJson.*;
import static com.microproject.exchange.MpoJsonValues.*;

/** Writes and reads the view-state sidecars: layout, visibility, column wraps, sheet text styles, Gantt drawings and Network Diagram positions (#2576). */
final class MpoViewStateJson {
	private static final ObjectMapper JSON = MpoFileImporter.JSON;

	private MpoViewStateJson() {
	}

	static byte[] layoutJson(Project project) throws IOException {
		return MpoLayoutCodec.layoutJson(project);
	}

	static java.util.Set<String> taskCellWrapFields(byte[] layout) throws IOException {
		return MpoLayoutCodec.taskCellWrapFields(layout);
	}

	static void restoreLayout(Project project, byte[] bytes) throws IOException {
		MpoLayoutCodec.restoreLayout(project, bytes);
	}

	/** Optional body wrapping for the three sheet views outside the shared task layout. */
	static byte[] sheetColumnWrapsJson(Project project) throws IOException {
		ObjectNode root = JSON.createObjectNode();
		root.put("version", 1);
		for (SheetColumnWraps.View view : SheetColumnWraps.View.values()) {
			var fields = SheetColumnWraps.get(project, view);
			if (!fields.isEmpty()) {
				var entries = root.putArray(view.name());
				fields.stream().sorted().forEach(entries::add);
			}
		}
		return root.size() == 1 ? null : MpoFileImporter.jsonBytes(root);
	}

	static void restoreSheetColumnWraps(Project project, byte[] bytes) throws IOException {
		JsonNode root = MpoFileImporter.readTree(bytes);
		if (root == null || !root.isObject() || requiredInt(root, "version") != 1)
			throw new IOException("Invalid MPO sheet column wraps version");
		var byView = new java.util.EnumMap<SheetColumnWraps.View, java.util.Set<String>>(SheetColumnWraps.View.class);
		for (SheetColumnWraps.View view : SheetColumnWraps.View.values()) {
			JsonNode entries = root.get(view.name());
			var fields = new java.util.HashSet<String>();
			if (entries != null) {
				if (!entries.isArray() || entries.size() > 512)
					throw new IOException("Invalid MPO sheet column wraps list for " + view);
				for (JsonNode entry : entries) {
					if (!entry.isTextual() || entry.textValue().isBlank() || entry.textValue().length() > 512
							|| !fields.add(entry.textValue()))
						throw new IOException("Invalid MPO wrapped field id for " + view);
				}
			}
			byView.put(view, fields);
		}
		byView.forEach((view, fields) -> SheetColumnWraps.set(project, view, fields));
	}

	static byte[] visibilityJson(Project project, String taskIdentities) throws IOException {
		try {
			JsonNode identities = MpoFileImporter.readTree(taskIdentities);
			if (!identities.isObject()) throw new IOException("Invalid mpo task identity map");
			ObjectNode root = JSON.createObjectNode();
			root.put("version", 1);
			tools.jackson.databind.node.ArrayNode hidden = root.putArray("hiddenTaskUniqueIds");
			java.util.Map<Long, Task> tasks = tasksByUniqueId(project);
			for (java.util.Map.Entry<String, JsonNode> entry : identities.properties()) {
				long sourceId = Long.parseLong(entry.getKey());
				Task task = tasks.get(Long.valueOf(sourceId));
				if (task != null && task.isHiddenTask())
					hidden.add(entry.getValue().longValue());
			}
			return MpoFileImporter.jsonBytes(root);
		} catch (NumberFormatException exception) {
			throw new IOException("Invalid mpo task identity", exception);
		}
	}

	static void restoreVisibility(Project project, byte[] bytes) throws IOException {
		JsonNode root = MpoFileImporter.readTree(bytes);
		JsonNode hidden = root.path("hiddenTaskUniqueIds");
		if (requiredInt(root, "version") != 1 || !hidden.isArray())
			throw new IOException("Invalid mpo visibility state");
		java.util.Map<Long, Task> byUniqueId = MpoSidecarJson.tasksByUniqueId(project);
		for (JsonNode entry : hidden) {
			long serializedId = integralLong(entry, "taskUid");
			Task task = byUniqueId.get(Long.valueOf(serializedId));
			if (task != null) task.setHiddenTask(true);
		}
	}

	/** Serializes project-level sheet text styles; an empty set has no sidecar entry. */
	static byte[] sheetTextStylesJson(Project project) throws IOException {
		SheetTextStyles styles = project.getSheetTextStyles();
		if (styles == null || styles.isEmpty()) return null;
		ObjectNode root = JSON.createObjectNode();
		root.put("version", 1);
		for (SheetTextStyleCategory category : SheetTextStyleCategory.values()) {
			SheetTextFormat format = styles.get(category);
			if (format == null) continue;
			ObjectNode node = root.putObject(category.name());
			if (format.family() != null) node.put("fontFamily", format.family());
			node.put("fontSize", format.size());
			if (format.color() != null) node.put("fontColor", format.color());
			node.put("bold", format.bold());
			node.put("italic", format.italic());
			node.put("strikethrough", format.strikethrough());
			if (format.underline()) node.put("underline", true);
			if (format.background() != null) node.put("fillColor", format.background());
		}
		return root.size() == 1 ? null : MpoFileImporter.jsonBytes(root);
	}

	/** Restores project-level sheet text styles. Unknown categories are ignored for forward compatibility. */
	static void restoreSheetTextStyles(Project project, byte[] bytes) throws IOException {
		JsonNode root = MpoFileImporter.readTree(bytes);
		if (root == null || !root.isObject() || requiredInt(root, "version") != 1)
			throw new IOException("Invalid mpo sheet text styles version");
		SheetTextStyles styles = SheetTextStyles.empty();
		for (SheetTextStyleCategory category : SheetTextStyleCategory.values()) {
			JsonNode node = root.get(category.name());
			if (node == null) continue;
			if (!node.isObject()) throw new IOException("Invalid MPO sheet text style for category " + category.name());
			JsonNode family = node.get("fontFamily");
			JsonNode size = node.get("fontSize");
			JsonNode color = node.get("fontColor");
			JsonNode bold = node.get("bold");
			JsonNode italic = node.get("italic");
			JsonNode strike = node.get("strikethrough");
			JsonNode underline = node.get("underline");
			JsonNode fill = node.get("fillColor");
			if ((family != null && !family.isTextual()) || size == null || !size.isIntegralNumber()
					|| !size.canConvertToInt() || size.intValue() < 0 || size.intValue() > 72
					|| !validColor(color) || bold == null || !bold.isBoolean() || italic == null || !italic.isBoolean()
					|| strike == null || !strike.isBoolean() || (underline != null && !underline.isBoolean())
					|| !validColor(fill))
				throw new IOException("Invalid MPO sheet text style values for category " + category.name());
			styles.set(category, new SheetTextFormat(family == null ? null : family.textValue(), size.intValue(),
					color == null ? null : color.intValue(), bold.booleanValue(), italic.booleanValue(),
					strike.booleanValue(), underline != null && underline.booleanValue(),
					fill == null ? null : fill.intValue()));
		}
		Project.DirtyState dirtyState = project.captureDirtyState();
		project.setSheetTextStyles(styles);
		project.restoreDirtyState(dirtyState);
	}

	private static boolean validColor(JsonNode value) {
		return value == null || value.isIntegralNumber() && value.canConvertToInt()
				&& value.intValue() >= 0 && value.intValue() <= 0xFFFFFF;
	}

	/** Serializes the project's Gantt drawings; a document without any has no sidecar entry. */
	static byte[] ganttDrawingsJson(Project project, String taskIdentities) throws IOException {
		GanttDrawings drawings = project.findGanttDrawings();
		if (drawings == null || drawings.isEmpty()) return null;
		JsonNode identities = MpoFileImporter.readTree(taskIdentities);
		if (identities == null || !identities.isObject()) throw new IOException("Invalid mpo task identity map");
		ObjectNode root = JSON.createObjectNode();
		root.put("version", 1);
		tools.jackson.databind.node.ArrayNode values = root.putArray("drawings");
		for (GanttDrawing drawing : drawings.getDrawings()) {
			JsonNode serializedUid = identities.path(String.valueOf(drawing.anchorTaskUniqueId()));
			if (!serializedUid.canConvertToLong()) continue;
			ObjectNode value = values.addObject();
			value.put("id", drawing.id());
			value.put("kind", drawing.kind().name());
			value.put("taskUid", serializedUid.longValue());
			value.put("anchor", drawing.anchorSide().name());
			value.put("x", drawing.x());
			value.put("y", drawing.y());
			value.put("width", drawing.width());
			value.put("height", drawing.height());
			value.put("lineColor", drawing.lineColor());
			value.put("fillColor", drawing.fillColor());
			value.put("text", drawing.text());
		}
		if (values.isEmpty()) return null;
		return MpoFileImporter.jsonBytes(root);
	}

	/** Restores Gantt drawings; a document without the entry has none. */
	static void restoreGanttDrawings(Project project, byte[] bytes, String taskIdentities) throws IOException {
		JsonNode root = MpoFileImporter.readTree(bytes);
		if (root == null || !root.isObject() || requiredInt(root, "version") != 1)
			throw new IOException("Invalid mpo gantt drawings version");
		JsonNode values = root.path("drawings");
		if (!values.isArray()) throw new IOException("Invalid mpo gantt drawings array");
		JsonNode identities = taskIdentities == null ? null : MpoFileImporter.readTree(taskIdentities);
		java.util.Set<Long> serializedTaskIds = new java.util.HashSet<>();
		if (identities != null) {
			if (!identities.isObject()) throw new IOException("Invalid mpo task identity map");
			for (JsonNode value : identities.values()) {
				if (value.canConvertToLong()) serializedTaskIds.add(value.longValue());
			}
		}
		List<GanttDrawing> restored = new ArrayList<>();
		for (JsonNode value : values) {
			if (!value.isObject()) throw new IOException("Invalid mpo gantt drawing");
			JsonNode idNode = value.path("id");
			JsonNode taskUidNode = value.path("taskUid");
			if (!idNode.canConvertToLong() || !taskUidNode.canConvertToLong()) continue;
			long taskUid = taskUidNode.longValue();
			if (!serializedTaskIds.isEmpty() && !serializedTaskIds.contains(taskUid)) continue;
			GanttDrawing.Kind kind;
			GanttDrawing.AnchorSide anchor;
			try {
				kind = GanttDrawing.Kind.valueOf(value.path("kind").asText());
				anchor = GanttDrawing.AnchorSide.valueOf(value.path("anchor").asText());
				restored.add(new GanttDrawing(idNode.longValue(), kind, taskUid, anchor,
						value.path("x").asDouble(), value.path("y").asDouble(),
						value.path("width").asDouble(), value.path("height").asDouble(),
						value.path("lineColor").asInt(), value.path("fillColor").asInt(), value.path("text").asText("")));
			} catch (IllegalArgumentException invalid) {
				continue; // A record this build does not understand is dropped, not fatal.
			}
		}
		project.getGanttDrawings().setDrawings(restored);
	}

	/** Serializes Network Diagram (PERT) manual box positions to JSON. */
	static byte[] pertManualPositionsJson(Project project, String taskIdentities) throws IOException {
		try {
			PertManualPositions pmp = project.findTransientDocumentState(PertManualPositions.class);
			if (pmp == null || pmp.isEmpty()) {
				return null; // No manual positions to save
			}
			JsonNode identities = MpoFileImporter.readTree(taskIdentities);
			if (!identities.isObject()) throw new IOException("Invalid mpo task identity map");
			ObjectNode root = JSON.createObjectNode();
			root.put("version", 1);
			tools.jackson.databind.node.ArrayNode positions = root.putArray("positions");

			for (Map.Entry<Long, PertManualPositions.Position> entry : pmp.getPositions().entrySet()) {
				Long taskUid = entry.getKey();
				PertManualPositions.Position pos = entry.getValue();
				// Find the serialized UID for this task
				JsonNode serializedUid = identities.path(String.valueOf(taskUid));
				if (!serializedUid.canConvertToLong()) {
					continue; // Skip tasks not in the identity map
				}
				ObjectNode posNode = positions.addObject();
				posNode.put("taskUid", serializedUid.longValue());
				posNode.put("x", pos.x());
				posNode.put("y", pos.y());
			}

			if (positions.isEmpty()) {
				return null; // No valid positions to save
			}

			return MpoFileImporter.jsonBytes(root);
		} catch (IOException exception) {
			throw exception;
		} catch (Exception exception) {
			throw new IOException("Unable to serialize mpo pert manual positions", exception);
		}
	}

	/** Restores Network Diagram (PERT) manual box positions from JSON. */
	static void restorePertManualPositions(Project project, byte[] bytes, String taskIdentities) throws IOException {
		JsonNode root = MpoFileImporter.readTree(bytes);
		if (requiredInt(root, "version") != 1) throw new IOException("Invalid mpo pert manual positions version");
		JsonNode positions = root.path("positions");
		if (!positions.isArray()) throw new IOException("Invalid mpo pert manual positions array");

		JsonNode identities = taskIdentities == null ? null : MpoFileImporter.readTree(taskIdentities);
		if (identities != null && !identities.isObject()) throw new IOException("Invalid mpo task identity map");
		java.util.Set<Long> serializedTaskIds = new java.util.HashSet<>();
		if (identities != null) {
			for (JsonNode value : identities.values()) {
				if (value.canConvertToLong()) serializedTaskIds.add(value.longValue());
			}
		}
		PertManualPositions pmp = project.getOrCreateTransientDocumentState(PertManualPositions.class, PertManualPositions::new);
		pmp.clear();

		for (JsonNode posNode : positions) {
			JsonNode taskUidNode = posNode.path("taskUid");
			JsonNode xNode = posNode.path("x");
			JsonNode yNode = posNode.path("y");
			if (!taskUidNode.canConvertToLong() || !xNode.isNumber() || !yNode.isNumber()) {
				continue;
			}
			long serializedUid = taskUidNode.longValue();
			if (serializedTaskIds.contains(serializedUid)) {
				pmp.putPosition(serializedUid, new PertManualPositions.Position(xNode.asDouble(), yNode.asDouble()));
			}
		}
	}
}

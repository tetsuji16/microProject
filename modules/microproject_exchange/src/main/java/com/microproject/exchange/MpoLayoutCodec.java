/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import com.microproject.configuration.SpreadsheetCategoryIds;
import com.microproject.field.Field;
import com.microproject.model.assignment.TimeDistributedHelper;
import com.microproject.model.task.Project;
import com.microproject.view.configuration.SpreadSheetFieldArray;

/** Reads and writes the shared task-column layout entry in an MPO container. */
final class MpoLayoutCodec {
	private MpoLayoutCodec() {
	}

	static byte[] layoutJson(Project project) throws IOException {
		SpreadSheetFieldArray fields = project.getFieldArray();
		if (fields == null || fields.isEmpty()) return null;
		ObjectNode root = MpoFileImporter.JSON.createObjectNode();
		var serializedFields = root.putArray("fields");
		for (int index = 0; index < fields.size(); index++) {
			Field field = fields.get(index);
			ObjectNode serialized = serializedFields.addObject();
			serialized.put("id", TimeDistributedHelper.getIdForObject(field));
			serialized.put("width", fields.getWidth(index));
			serialized.put("manual", fields.isManualWidth(index));
			// Optional key, written only when wrapping is switched off so default layouts stay byte-identical.
			if (!fields.isHeaderWrap(index)) serialized.put("wrapHeader", false);
			if (fields.isCellWrap(index)) serialized.put("wrapCell", true);
			// Same rule for the alignment override: absent means the column keeps its default alignment.
			if (fields.getAlignment(index) != SpreadSheetFieldArray.ALIGN_DEFAULT) serialized.put("align", fields.getAlignment(index));
		}
		return MpoFileImporter.jsonBytes(root);
	}

	/** Only the new body-wrap bits, ignoring unrelated layout differences. */
	static java.util.Set<String> taskCellWrapFields(byte[] layout) throws IOException {
		if (layout == null) return java.util.Set.of();
		var fields = new java.util.HashSet<String>();
		for (JsonNode entry : MpoFileImporter.readTree(layout).path("fields"))
			if (entry.path("wrapCell").asBoolean(false)) fields.add(entry.path("id").asText());
		return java.util.Set.copyOf(fields);
	}

	static void restoreLayout(Project project, byte[] bytes) throws IOException {
		JsonNode entries = MpoFileImporter.readTree(bytes).path("fields");
		if (!entries.isArray() || entries.size() == 0 || entries.size() > 512) {
			throw new IOException("Invalid MPO layout field list");
		}
		SpreadSheetFieldArray fields = new SpreadSheetFieldArray();
		var widths = new java.util.ArrayList<Integer>();
		var manualWidths = new java.util.ArrayList<Boolean>();
		var headerWraps = new java.util.ArrayList<Boolean>();
		var cellWraps = new java.util.ArrayList<Boolean>();
		var alignments = new java.util.ArrayList<Integer>();
		for (JsonNode entry : entries) {
			String id = entry.path("id").asText(null);
			if (id == null || id.isBlank()) throw new IOException("Invalid MPO layout field id");
			Object field = TimeDistributedHelper.getObjectFromId(id);
			if (!(field instanceof Field)) throw new IOException("Unknown MPO layout field: " + id);
			int width = entry.path("width").asInt(-1);
			if (width < -1 || width > 100000) throw new IOException("Invalid MPO layout width");
			fields.add((Field) field);
			widths.add(width);
			manualWidths.add(entry.path("manual").asBoolean(false));
			headerWraps.add(entry.path("wrapHeader").asBoolean(true));
			cellWraps.add(entry.path("wrapCell").asBoolean(false));
			alignments.add(entry.path("align").asInt(SpreadSheetFieldArray.ALIGN_DEFAULT));
		}
		fields.setWidths(widths);
		fields.setManualWidths(manualWidths);
		fields.setHeaderWraps(headerWraps);
		fields.setCellWraps(cellWraps);
		fields.setAlignments(alignments);
		fields.setCategory(SpreadsheetCategoryIds.TASK);
		fields.setName(project.getName());
		project.setFieldArray(fields);
	}
}

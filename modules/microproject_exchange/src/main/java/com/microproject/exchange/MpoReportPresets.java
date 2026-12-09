/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import com.microproject.model.task.Project;

import tools.jackson.databind.JsonNode;

/** Project-scoped report presets stored as opaque name/value strings, not interpreted report code. */
final class MpoReportPresets {
	static final String ENTRY = "microproject/report-presets-v1.json";
	private static final int VERSION = 1;
	private static final int MAX_PRESETS = 512;
	private static final int MAX_NAME_CHARS = 1024;
	private static final int MAX_VALUE_CHARS = 65536;
	private static final int MAX_TOTAL_CHARS = 512 * 1024;
	private static final int MAX_BYTES = 4 * 1024 * 1024;

	private MpoReportPresets() {
	}

	static byte[] capture(Project project, byte[] existing) throws IOException {
		Map<String, String> current = project.getCustomReportPresets();
		if (existing != null && decode(existing) == null) {
			if (!current.isEmpty())
				throw new IOException("Cannot replace unreadable report presets in " + ENTRY);
			return existing.clone();
		}
		// A readable sidecar is just the old baseline; the live map is authoritative.
		return current.isEmpty() ? null : encode(current);
	}

	static void restore(Project project, byte[] data) {
		Map<String, String> restored = decode(data);
		if (restored == null) return; // The archive retains the original optional bytes as an extension.
		project.getCustomReportPresets().clear();
		project.getCustomReportPresets().putAll(restored);
	}

	private static byte[] encode(Map<String, String> presets) throws IOException {
		if (presets.size() > MAX_PRESETS) throw limitExceeded();
		Map<String, String> sorted = new TreeMap<>();
		long chars = 0;
		for (Map.Entry<?, ?> entry : presets.entrySet()) {
			if (!(entry.getKey() instanceof String name) || !(entry.getValue() instanceof String value)
				|| !withinLimits(name, value)) throw limitExceeded();
			chars += name.length() + value.length();
			if (chars > MAX_TOTAL_CHARS) throw limitExceeded();
			sorted.put(name, value);
		}
		var document = MpoFileImporter.JSON.createObjectNode();
		document.put("version", VERSION);
		var entries = document.putArray("presets");
		sorted.forEach((name, value) -> entries.addObject().put("name", name).put("data", value));
		byte[] result = MpoFileImporter.jsonBytes(document);
		if (result.length > MAX_BYTES) throw limitExceeded();
		return result;
	}

	/** Null means absent, unsupported, or malformed, so callers can preserve bytes without applying partial records. */
	private static Map<String, String> decode(byte[] data) {
		if (data == null || data.length > MAX_BYTES) return null;
		try {
			JsonNode root = MpoFileImporter.readTree(data);
			if (root == null || !root.isObject() || root.size() != 2
				|| !root.path("version").isInt() || root.path("version").intValue() != VERSION) return null;
			JsonNode entries = root.path("presets");
			if (!entries.isArray() || entries.size() > MAX_PRESETS) return null;
			Map<String, String> result = new LinkedHashMap<>();
			long chars = 0;
			for (JsonNode entry : entries) {
				if (!entry.isObject() || entry.size() != 2
					|| !entry.path("name").isTextual() || !entry.path("data").isTextual()) return null;
				String name = entry.path("name").asText(), value = entry.path("data").asText();
				if (!withinLimits(name, value)) return null;
				chars += name.length() + value.length();
				if (chars > MAX_TOTAL_CHARS || result.putIfAbsent(name, value) != null) return null;
			}
			return result;
		} catch (IOException invalid) {
			return null;
		}
	}

	private static boolean withinLimits(String name, String value) {
		return name != null && value != null && name.length() <= MAX_NAME_CHARS && value.length() <= MAX_VALUE_CHARS;
	}

	private static IOException limitExceeded() {
		return new IOException("Report presets exceed native MPO limits or contain a missing name or value");
	}
}

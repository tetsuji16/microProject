/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.exchange;

import java.io.IOException;
import java.util.Objects;

import com.microproject.model.costing.ExpenseType;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectStatus;
import com.microproject.model.task.ProjectType;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Project Information values that MSPDI has no project-level element for
 * (issue #2383).  No entry means an older file: the values keep their defaults.
 * Once written, the entry is always rewritten so returning a value to its
 * default is saved too.
 */
final class MpoProjectFields {
	static final String ENTRY = "microproject/project-fields-v1.json";
	private static final int VERSION = 1;
	private static final int MAX_BYTES = 256 * 1024;
	private static final int MAX_TEXT_CHARS = 32 * 1024;

	record Values(int priority, int status, int type, int expenseType, String division, String group,
			double netPresentValue, int benefit, double risk) {
		static Values of(Project project) {
			return new Values(project.getPriority(), project.getProjectStatusKind().code(),
				project.getProjectTypeKind().code(), project.getExpenseKind().code(), text(project.getDivision()),
				text(project.getGroup()), project.getNetPresentValue(), project.getBenefit(), project.getRisk());
		}

		boolean isDefault() {
			return equals(DEFAULTS);
		}
	}

	private static final Values DEFAULTS = new Values(500, ProjectStatus.Kind.PLANNING.code(),
		ProjectType.Kind.OTHER.code(), ExpenseType.Kind.NONE.code(), "", "", 0.0D, 0, 0.0D);

	private MpoProjectFields() {
	}

	static byte[] capture(Project project, byte[] existing) throws IOException {
		return capture(Values.of(project), existing);
	}

	/** Encodes values read once, so the save receipt can hold exactly what was written. */
	static byte[] capture(Values values, byte[] existing) throws IOException {
		if (existing == null && values.isDefault()) return null;
		if (existing != null && decode(existing) == null && values.isDefault()) return existing.clone();
		return encode(values);
	}

	/** An absent or unreadable entry leaves the defaults; unreadable bytes stay in the archive. */
	static void restore(Project project, byte[] data) {
		Values values = decode(data);
		if (values == null) return;
		project.setPriority(values.priority());
		project.setProjectStatusKind(ProjectStatus.Kind.fromCode(values.status()));
		project.setProjectTypeKind(ProjectType.Kind.fromCode(values.type()));
		project.setExpenseKind(ExpenseType.Kind.fromCode(values.expenseType()));
		project.setDivision(values.division().isEmpty() ? null : values.division());
		project.setGroup(values.group().isEmpty() ? null : values.group());
		project.setNetPresentValue(values.netPresentValue());
		project.setBenefit(values.benefit());
		project.setRisk(values.risk());
	}

	private static byte[] encode(Values values) throws IOException {
		if (values.division().length() > MAX_TEXT_CHARS || values.group().length() > MAX_TEXT_CHARS
				|| !Double.isFinite(values.netPresentValue()) || !Double.isFinite(values.risk()))
			throw new IOException("Project fields exceed native MPO limits");
		ObjectNode document = MpoFileImporter.JSON.createObjectNode();
		document.put("version", VERSION);
		document.put("priority", values.priority());
		document.put("status", values.status());
		document.put("type", values.type());
		document.put("expenseType", values.expenseType());
		document.put("division", values.division());
		document.put("group", values.group());
		document.put("netPresentValue", values.netPresentValue());
		document.put("benefit", values.benefit());
		document.put("risk", values.risk());
		return MpoFileImporter.jsonBytes(document);
	}

	/** Null when the bytes are not a complete, valid version 1 record. */
	static Values decode(byte[] data) {
		if (data == null || data.length > MAX_BYTES) return null;
		try {
			JsonNode root = MpoFileImporter.readTree(data);
			if (root == null || !root.isObject() || root.size() != 10 || !root.path("version").isInt()
					|| root.path("version").intValue() != VERSION) return null;
			for (String field : new String[] { "priority", "status", "type", "expenseType", "benefit" })
				if (!root.path(field).isInt()) return null;
			for (String field : new String[] { "division", "group" })
				if (!root.path(field).isTextual() || root.path(field).asText().length() > MAX_TEXT_CHARS) return null;
			for (String field : new String[] { "netPresentValue", "risk" })
				if (!root.path(field).isNumber() || !Double.isFinite(root.path(field).doubleValue())) return null;
			Values values = new Values(root.path("priority").intValue(), root.path("status").intValue(),
				root.path("type").intValue(), root.path("expenseType").intValue(), root.path("division").asText(),
				root.path("group").asText(), root.path("netPresentValue").doubleValue(), root.path("benefit").intValue(),
				root.path("risk").doubleValue());
			ProjectStatus.Kind.fromCode(values.status());
			ProjectType.Kind.fromCode(values.type());
			ExpenseType.Kind.fromCode(values.expenseType());
			if (values.priority() < 0 || values.priority() > 1000) return null;
			return values;
		} catch (IOException | IllegalArgumentException invalid) {
			return null;
		}
	}

	private static String text(String value) {
		return Objects.requireNonNullElse(value, "");
	}
}

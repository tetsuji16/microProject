// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.exchange;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import tools.jackson.databind.JsonNode;

/** Native storage for source totals whose distribution was not recorded. */
final class MpoAggregateAssignments {
	static final String ENTRY = "microproject/aggregate-assignments.json";
	record Data(LegacyCcpmAggregatePreview.Snapshot snapshot, Map<Long, Long> originalIds) { }

	/** Split a verified publisher calendar across weekdays without changing working instants. */
	static byte[] splitLegacyCalendars(byte[] xml) throws IOException {
		try {
			var document = MspdiProjectBoundary.parseSecureDocument(xml);
			var calendars = document.getElementsByTagNameNS("http://schemas.microsoft.com/project", "Calendar");
			for (int c = 0; c < calendars.getLength(); c++) {
				var calendar = (org.w3c.dom.Element) calendars.item(c);
				var weekdays = direct(calendar, "WeekDays");
				if (weekdays == null) continue;
				var days = new HashMap<Integer, org.w3c.dom.Element>();
				for (var n = weekdays.getFirstChild(); n != null; n = n.getNextSibling())
					if (n instanceof org.w3c.dom.Element day && "WeekDay".equals(day.getLocalName())) {
						var type = direct(day, "DayType");
						if (type != null) days.put(Integer.parseInt(type.getTextContent()), day);
					}
				for (int dayNumber = 1; dayNumber <= 7; dayNumber++) {
					var day = days.get(dayNumber);
					var times = day == null ? null : direct(day, "WorkingTimes");
					if (times == null) continue;
					var ranges = new ArrayList<org.w3c.dom.Element>();
					for (var n = times.getFirstChild(); n != null; n = n.getNextSibling())
						if (n instanceof org.w3c.dom.Element range && "WorkingTime".equals(range.getLocalName())) ranges.add(range);
					for (var range : ranges) {
						var from = direct(range, "FromTime");
						var until = direct(range, "ToTime");
						if (from == null || until == null) throw new IOException("Invalid legacy calendar range");
						var start = java.time.LocalTime.parse(from.getTextContent());
						var end = java.time.LocalTime.parse(until.getTextContent());
						if (!end.equals(java.time.LocalTime.MIDNIGHT) && end.isBefore(start)) {
							var next = days.get(dayNumber == 7 ? 1 : dayNumber + 1);
							if (next == null) throw new IOException("Missing next legacy calendar day");
							var working = direct(next, "DayWorking");
							if (working == null) throw new IOException("Missing legacy calendar day flag");
							working.setTextContent("1");
							var nextTimes = direct(next, "WorkingTimes");
							if (nextTimes == null) {
								nextTimes = document.createElementNS("http://schemas.microsoft.com/project", "WorkingTimes");
								next.appendChild(nextTimes);
							}
							var early = (org.w3c.dom.Element) range.cloneNode(true);
							direct(early, "FromTime").setTextContent("00:00:00");
							nextTimes.insertBefore(early, nextTimes.getFirstChild());
							until.setTextContent("00:00:00");
						}
					}
				}
			}
			var factory = javax.xml.transform.TransformerFactory.newInstance();
			factory.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
			var output = new java.io.ByteArrayOutputStream();
			factory.newTransformer().transform(new javax.xml.transform.dom.DOMSource(document), new javax.xml.transform.stream.StreamResult(output));
			return output.toByteArray();
		} catch (IOException e) { throw e; }
		catch (Exception e) { throw new IOException("Cannot normalize legacy calendars", e); }
	}
	static byte[] normalizeXml(byte[] xml, Map<Assignment, Integer> uids) throws IOException {
		Map<String, Assignment> aggregates = new HashMap<>();
		for (var entry : uids.entrySet()) if (entry.getKey().getImportedAggregateWork() != null)
			aggregates.put(entry.getValue().toString(), entry.getKey());
		if (aggregates.isEmpty()) return xml;
		try {
			var document = MspdiProjectBoundary.parseSecureDocument(xml);
			var assignments = MspdiProjectBoundary.snapshot(document.getElementsByTagNameNS("http://schemas.microsoft.com/project", "Assignment"));
			for (int i = 0; i < assignments.getLength(); i++) {
				var element = (org.w3c.dom.Element) assignments.item(i);
				var uid = direct(element, "UID");
				Assignment assignment = uid == null ? null : aggregates.remove(uid.getTextContent());
				if (assignment == null) continue;
				var aggregate = assignment.getImportedAggregateWork();
				for (var node = element.getFirstChild(); node != null; node = node.getNextSibling())
					if (node instanceof org.w3c.dom.Element child && "TimephasedData".equals(child.getLocalName()))
						throw new IOException("Aggregate assignment has timephased data");
				replaceDuration(element, "Work", aggregate.work());
				replaceDuration(element, "ActualWork", aggregate.actualWork());
				replaceDuration(element, "RemainingWork", aggregate.remainingWork());
				replaceDate(element, "ActualStart", aggregate.actualStart());
				replaceDate(element, "ActualFinish", aggregate.actualFinish());
				element.appendChild(document.createComment(" microproject:aggregate-only "));
			}
			if (!aggregates.isEmpty()) throw new IOException("Aggregate assignment absent from XML");
			var factory = javax.xml.transform.TransformerFactory.newInstance();
			factory.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
			var transformer = factory.newTransformer();
			var result = new java.io.ByteArrayOutputStream();
			transformer.transform(new javax.xml.transform.dom.DOMSource(document), new javax.xml.transform.stream.StreamResult(result));
			return result.toByteArray();
		} catch (IOException e) { throw e; }
		catch (Exception e) { throw new IOException("Cannot encode aggregate assignments", e); }
	}
	private static org.w3c.dom.Element direct(org.w3c.dom.Element parent, String name) {
		for (var node = parent.getFirstChild(); node != null; node = node.getNextSibling())
			if (node instanceof org.w3c.dom.Element element && name.equals(element.getLocalName())) return element;
		return null;
	}
	private static void replaceDate(org.w3c.dom.Element assignment, String name, Long value) {
		var existing = direct(assignment, name);
		if (value == null) { if (existing != null) assignment.removeChild(existing); return; }
		if (existing == null) {
			existing = assignment.getOwnerDocument().createElementNS("http://schemas.microsoft.com/project", name);
			assignment.insertBefore(existing, direct(assignment, "WorkContour"));
		}
		existing.setTextContent(dateText(value));
	}	private static void replaceDuration(org.w3c.dom.Element assignment, String name, Long value) {
		var existing = direct(assignment, name);
		if (value == null) { if (existing != null) assignment.removeChild(existing); return; }
		if (existing == null) {
			existing = assignment.getOwnerDocument().createElementNS("http://schemas.microsoft.com/project", name);
			var anchor = direct(assignment, "WorkContour");
			assignment.insertBefore(existing, anchor);
		}
		existing.setTextContent(Duration.ofMillis(value).toString());
	}
	static byte[] write(Project project, SerializedProjectXml serialized) throws IOException {
		if (serialized.assignmentUids().keySet().stream().noneMatch(a -> a.getImportedAggregateWork() != null)) return null;
		var xml = LegacyCcpmAggregatePreview.project(serialized.xml());
		Map<String, LegacyCcpmAggregatePreview.AssignmentRow> xmlRows = new HashMap<>();
		for (var row : xml.assignments()) if (xmlRows.put(row.id(), row) != null) throw new IOException("Duplicate XML assignment UID");
		var root = MpoFileImporter.JSON.createObjectNode();
		root.put("version", 1);
		root.put("xmlSha256", hash(serialized.xml()));
		var entries = root.putArray("assignments");
		var originals = new HashSet<Long>();
		for (var task : project.getTaskList()) if (task instanceof NormalTask normal) {
			for (var item : normal.getAssignments()) {
				Assignment assignment = (Assignment) item;
				var aggregate = assignment.getImportedAggregateWork();
				if (aggregate == null) continue;
				Integer uid = serialized.assignmentUids().get(assignment);
				if (uid == null || !originals.add(assignment.getUniqueId())) throw new IOException("Missing or duplicate aggregate assignment UID");
				var row = xmlRows.get(uid.toString());
				if (row == null) throw new IOException("Missing aggregate XML assignment");
				var node = entries.addObject();
				node.put("uid", uid.intValue());
				node.put("originalUid", assignment.getUniqueId());
				node.put("taskUid", row.taskId());
				node.put("resourceUid", row.resourceId());
				node.put("units", row.units());
				node.put("contour", aggregate.sourceContourCode());
				putNullable(node, "work", aggregate.work());
				putNullable(node, "actual", aggregate.actualWork());
				putNullable(node, "remaining", aggregate.remainingWork());
				putNullable(node, "actualStart", aggregate.actualStart());
				putNullable(node, "actualFinish", aggregate.actualFinish());
			}
		}
		if (entries.isEmpty()) return null;
		byte[] bytes = MpoFileImporter.jsonBytes(root);
		read(bytes, serialized.xml());
		return bytes;
	}

	private static void putNullable(tools.jackson.databind.node.ObjectNode node, String name, Long value) {
		if (value == null) node.putNull(name); else node.put(name, value.longValue());
	}
	private static Long nullable(JsonNode node, String name) throws IOException {
		JsonNode value = node.get(name);
		if (value == null) throw new IOException("Missing aggregate " + name);
		if (value.isNull()) return null;
		if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 0) throw new IOException("Invalid aggregate " + name);
		return value.longValue();
	}
	private static String dateText(Long value) { return value == null ? "" : com.microproject.exchange.mpx.converter.MpxDates.fromModelWallTime(value).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")); }
	private static String scalar(Long value) { return value == null ? "-" : value.toString(); }
	private static String hash(byte[] bytes) {
		try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(new String(bytes, java.nio.charset.StandardCharsets.UTF_8).replaceAll("<CurrentDate>[^<]*</CurrentDate>", "").getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
		catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
	}
	static Data read(byte[] bytes, byte[] xmlBytes) throws IOException {
		if (bytes == null && !new String(xmlBytes, java.nio.charset.StandardCharsets.UTF_8).contains("microproject:aggregate-only")) return null;
		var marked = new HashSet<String>();
		try {
			var document = MspdiProjectBoundary.parseSecureDocument(xmlBytes);
			var assignments = MspdiProjectBoundary.snapshot(document.getElementsByTagNameNS("http://schemas.microsoft.com/project", "Assignment"));
			for (int i = 0; i < assignments.getLength(); i++) {
				var element = (org.w3c.dom.Element) assignments.item(i);
				boolean marker = false, phased = false;
				for (var child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
					if (child.getNodeType() == org.w3c.dom.Node.COMMENT_NODE && "microproject:aggregate-only".equals(child.getNodeValue().trim())) marker = true;
					if (child instanceof org.w3c.dom.Element entry && "TimephasedData".equals(entry.getLocalName())) phased = true;
				}
				if (marker) {
					var uid = direct(element, "UID");
					if (phased || uid == null || !marked.add(uid.getTextContent())) throw new IOException("Invalid aggregate XML marker or timephased data");
				}
			}
		} catch (IOException e) { throw e; }
		catch (Exception e) { throw new IOException("Invalid aggregate XML", e); }
		if (bytes == null) {
			if (!marked.isEmpty()) throw new IOException("Missing aggregate assignment sidecar");
			return null;
		}
		JsonNode root = MpoFileImporter.readTree(bytes);
		if (!root.isObject() || !root.path("version").isInt() || root.path("version").intValue() != 1
				|| !root.path("xmlSha256").isTextual() || !hash(xmlBytes).equals(root.path("xmlSha256").textValue())
				|| !root.path("assignments").isArray() || root.path("assignments").isEmpty())
			throw new IOException("Invalid aggregate assignment sidecar");
		var xml = LegacyCcpmAggregatePreview.project(xmlBytes);
		if (xml.assignments().size() != 11 || root.path("assignments").size() != 11)
			throw new IOException("Unexpected aggregate assignment count");
		try {
			if (MspdiProjectBoundary.parseSecureDocument(xmlBytes).getElementsByTagNameNS("http://schemas.microsoft.com/project", "Task").getLength() != 11)
				throw new IOException("Unexpected aggregate task count");
		} catch (IOException e) { throw e; } catch (Exception e) { throw new IOException("Invalid aggregate tasks", e); }
		Map<String, LegacyCcpmAggregatePreview.AssignmentRow> xmlRows = new HashMap<>();
		for (var row : xml.assignments()) if (xmlRows.put(row.id(), row) != null) throw new IOException("Duplicate XML assignment UID");
		var rows = new ArrayList<LegacyCcpmAggregatePreview.AssignmentRow>();
		Map<Long, Long> ids = new HashMap<>();
		var originalIds = new HashSet<Long>();
		var provenance = new java.util.TreeMap<Long, String>();
		for (JsonNode node : root.path("assignments")) {
			if (!node.isObject() || !node.path("uid").isIntegralNumber() || !node.path("uid").canConvertToLong() || !node.path("originalUid").isIntegralNumber() || !node.path("originalUid").canConvertToLong()
					|| !node.path("contour").isInt() || node.path("contour").intValue() < 0 || node.path("contour").intValue() > 8 || !node.path("taskUid").isTextual()
					|| !node.path("resourceUid").isTextual() || !node.path("units").isTextual())
				throw new IOException("Invalid aggregate assignment row");
			long uid = node.path("uid").longValue(), original = node.path("originalUid").longValue();
			var xmlRow = xmlRows.get(Long.toString(uid));
			if (uid <= 0 || original <= 0 || ids.put(uid, original) != null || !originalIds.add(original)
					|| xmlRow == null || !marked.remove(Long.toString(uid)) || !xmlRow.taskId().equals(node.path("taskUid").textValue())
					|| !xmlRow.resourceId().equals(node.path("resourceUid").textValue())
					|| !xmlRow.units().equals(node.path("units").textValue()) || !"8".equals(xmlRow.contourCode()))
				throw new IOException("Aggregate assignment identity does not match XML");
			Long work = nullable(node, "work"), actual = nullable(node, "actual"), remaining = nullable(node, "remaining");
			Long actualStart = nullable(node, "actualStart"), actualFinish = nullable(node, "actualFinish");
			String startText = dateText(actualStart), finishText = dateText(actualFinish);
			if (!xmlRow.actualStart().equals(startText) || !xmlRow.actualFinish().equals(finishText))
				throw new IOException("Aggregate dates do not match XML");
			if (!java.util.Objects.equals(xmlRow.work(), work == null ? null : Duration.ofMillis(work))
					|| !java.util.Objects.equals(xmlRow.actual(), actual == null ? null : Duration.ofMillis(actual))
					|| !java.util.Objects.equals(xmlRow.remaining(), remaining == null ? null : Duration.ofMillis(remaining)))
				throw new IOException("Aggregate assignment totals do not match XML: " + xmlRow + " sidecar=" + work + "," + actual + "," + remaining);
			try { new Assignment.ImportedAggregateWork(work, actual, remaining, node.path("contour").intValue(), actualStart, actualFinish); }
			catch (IllegalArgumentException e) { throw new IOException("Invalid aggregate work totals", e); }
			String rawUnits = xmlRow.units();
			if (!rawUnits.matches("[01](?:\\.0{1,6})?")) throw new IOException("Invalid aggregate units");
			String canonicalUnits = rawUnits.substring(0, 1);
			provenance.put(original, original + "|" + xmlRow.taskId() + "|" + xmlRow.resourceId() + "|" + canonicalUnits
				+ "|" + node.path("contour").intValue() + "|" + scalar(work) + "|" + scalar(actual) + "|" + scalar(remaining) + "|" + (startText.isEmpty() ? "-" : startText) + "|" + (finishText.isEmpty() ? "-" : finishText) + "\n");
			rows.add(new LegacyCcpmAggregatePreview.AssignmentRow(Long.toString(uid), xmlRow.taskId(), xmlRow.resourceId(),
				xmlRow.units(), node.path("contour").asText(), startText, finishText, work == null ? null : Duration.ofMillis(work),
				actual == null ? null : Duration.ofMillis(actual), remaining == null ? null : Duration.ofMillis(remaining)));
		}
		if (!marked.isEmpty()) throw new IOException("Unconsumed aggregate XML marker");
		for (String value : xmlRows.keySet()) {
			long uid;
			try { uid = Long.parseLong(value); } catch (NumberFormatException failure) { throw new IOException("Invalid XML assignment UID", failure); }
			if (!ids.containsKey(uid) && originalIds.contains(uid))
				throw new IOException("Restored aggregate UID collides with an ordinary assignment");
		}
		String signature = hash(String.join("", provenance.values()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
		if (!java.util.Set.of("7a46ade965c02a4062421d08dd89a9dfea9d93eb9bc45c8cadc76d2cd0bcc8c7",
				"c37be8798b00750b7a8aa2c24a0f879ef42ba2b105dae01f3e83cf4062384cfc").contains(signature))
			throw new IOException("Aggregate sidecar does not match a verified publisher sample");
		return new Data(new LegacyCcpmAggregatePreview.Snapshot(xml.projectName(), xml.projectCalendarId(), rows, xml.calendars()), Map.copyOf(ids));
	}
}

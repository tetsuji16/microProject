// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.exchange;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.zip.ZipInputStream;
import org.w3c.dom.Element;

/** Read-only projection of two exact historical publisher archives. Not an MPO importer. */
public final class LegacyCcpmAggregatePreview {
	private static final String MSPDI = "http://schemas.microsoft.com/project";
	private static final int XML_LIMIT = 128 * 1024;

	public record AssignmentRow(String id, String taskId, String resourceId, String units, String contourCode, String actualStart, String actualFinish,
			Duration work, Duration actual, Duration remaining) { }
	public record CalendarRow(String id, String name, String day, String from, String until) { }
	public record Snapshot(String projectName, String projectCalendarId, List<AssignmentRow> assignments,
			List<CalendarRow> calendars) {
		public Snapshot {
			assignments = List.copyOf(assignments);
			calendars = List.copyOf(calendars);
		}
	}

	private LegacyCcpmAggregatePreview() { }

	/** Reads a bounded candidate from a file and identifies it by its full archive bytes. */
	public static Optional<Snapshot> inspect(Path source) throws IOException {
		if (!Files.isRegularFile(source)) return Optional.empty();
		long length = Files.size(source);
		if (publisherSha256(length) == null) return Optional.empty();
		try (var input = Files.newInputStream(source)) {
			byte[] candidate = input.readNBytes((int) length + 1);
			return candidate.length == length ? inspect(candidate) : Optional.empty();
		}
	}

	/** Verifies and parses the same bounded snapshot without modifying the caller's bytes. */
	public static Optional<Snapshot> inspect(byte[] candidate) throws IOException {
		String expected = publisherSha256(candidate.length);
		if (expected == null) return Optional.empty();
		byte[] original = candidate.clone();
		if (!expected.equals(sha256(original))) return Optional.empty();
		try (var archive = new ZipInputStream(new ByteArrayInputStream(original))) {
			for (var entry = archive.getNextEntry(); entry != null; entry = archive.getNextEntry()) {
				if (!"content.xml".equals(entry.getName()) || entry.isDirectory()) continue;
				byte[] xml = archive.readNBytes(XML_LIMIT + 1);
				if (xml.length > XML_LIMIT) throw new IOException("Archived sample projection exceeded its expected size");
				return Optional.of(project(xml));
			}
		}
		throw new IOException("Missing project data in archived sample");
	}

	private static String publisherSha256(long length) {
		// Original publisher archives: 89fbbd8bfa856c4e5aa4cc57cdaf27ef7c4f5bca, under samples/.
		if (length == 5087) return "efaf823a64311b8266a66404eb2b91ec0e3ea5a76acdfcc10e2e57050daaafcc";
		if (length == 5759) return "dc3d95e147b684891655dec8d82ca3e3b13df2591f86e3caa6d35c19790be877";
		return null;
	}

	static Snapshot project(byte[] xml) throws IOException {
		try {
			Element root = MspdiProjectBoundary.parseSecureDocument(xml).getDocumentElement();
			List<AssignmentRow> assignments = new ArrayList<>();
			for (Element row : children(child(root, "Assignments"), "Assignment")) {
				assignments.add(new AssignmentRow(value(row, "UID"), value(row, "TaskUID"),
					value(row, "ResourceUID"), value(row, "Units"), value(row, "WorkContour"), value(row, "ActualStart"), value(row, "ActualFinish"),
					duration(row, "Work"), duration(row, "ActualWork"), duration(row, "RemainingWork")));
			}
			List<CalendarRow> calendars = new ArrayList<>();
			for (Element calendar : children(child(root, "Calendars"), "Calendar")) {
				String id = value(calendar, "UID"), name = value(calendar, "Name");
				boolean times = false;
				for (Element day : children(child(calendar, "WeekDays"), "WeekDay")) {
					for (Element hours : children(child(day, "WorkingTimes"), "WorkingTime")) {
						calendars.add(new CalendarRow(id, name, value(day, "DayType"),
							value(hours, "FromTime"), value(hours, "ToTime")));
						times = true;
					}
				}
				if (!times) calendars.add(new CalendarRow(id, name, "", "", ""));
			}
			return new Snapshot(value(root, "Name"), value(root, "CalendarUID"), assignments, calendars);
		} catch (Exception failure) {
			throw new IOException("Could not inspect archived sample", failure);
		}
	}

	// Null is deliberately preserved for fields omitted by the old writer.
	private static Duration duration(Element row, String name) {
		String stored = value(row, name);
		return stored.isEmpty() ? null : Duration.parse(stored);
	}

	private static String value(Element element, String name) {
		Element field = child(element, name);
		return field == null ? "" : field.getTextContent();
	}

	private static Element child(Element element, String name) {
		for (var node = element == null ? null : element.getFirstChild(); node != null; node = node.getNextSibling()) {
			if (node instanceof Element entry && MSPDI.equals(entry.getNamespaceURI()) && name.equals(entry.getLocalName()))
				return entry;
		}
		return null;
	}

	private static List<Element> children(Element element, String name) {
		List<Element> result = new ArrayList<>();
		for (var node = element == null ? null : element.getFirstChild(); node != null; node = node.getNextSibling()) {
			if (node instanceof Element entry && MSPDI.equals(entry.getNamespaceURI()) && name.equals(entry.getLocalName()))
				result.add(entry);
		}
		return result;
	}

	private static String sha256(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		} catch (NoSuchAlgorithmException impossible) {
			throw new IllegalStateException("SHA-256 is required by Java", impossible);
		}
	}
}

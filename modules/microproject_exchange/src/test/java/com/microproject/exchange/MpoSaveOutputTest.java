/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Issue #3286: making the save faster must not change what it writes. The fixture was saved by the code
 * before the change: the input was itself opened and saved by it, and the expected file is its save of the input.
 * Both hold version 1 baseline profiles; what is written now is version 2 (#3348) and must expand to the same.
 * Both also hold an indented project XML, which is now written without the indentation (#3348).
 */
class MpoSaveOutputTest {
	private static final Path INPUT = Path.of("testdata", "save-output-3286-input.mpo");
	private static final Path EXPECTED = Path.of("testdata", "save-output-3286-expected.mpo");

	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@TempDir Path dir;

	@Test void savingTheOpenedFixtureWritesTheSameContent() throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(INPUT.toAbsolutePath().toString());
		reader.importFile();
		var writer = new MpoFileImporter();
		writer.setProject(opened.open(reader.getProject()));
		Path saved = dir.resolve("saved.mpo");
		writer.setFileName(saved.toString());
		writer.exportFile();

		Map<String, String> expected = contents(EXPECTED);
		Map<String, String> actual = contents(saved);
		assertEquals(expected.keySet(), actual.keySet());
		for (var entry : expected.entrySet()) {
			if (entry.getKey().equals(MpoFileImporter.BASELINE_PROFILES_ENTRY))
				assertEquals(MpoFileImporter.JSON.readTree(entry.getValue()), asVersion1(actual.get(entry.getKey())));
			else if (entry.getKey().equals(MpoFileImporter.PROJECT_ENTRY))
				assertEquals(withoutLegacyFlexibleConstraintDates(MpoArchives.withoutIndentation(entry.getValue())),
					actual.get(entry.getKey()));
			else assertEquals(entry.getValue(), actual.get(entry.getKey()), entry.getKey());
		}
	}

	/** The fixed legacy fixture contains fourteen ASAP rows with a synthetic epoch date.
	 * #4108 deliberately omits that nonexistent date. Only transform the historical
	 * expectation, never the actual output; every other persisted byte remains checked. */
	private static String withoutLegacyFlexibleConstraintDates(String expected) {
		String flexible = "<ConstraintType>0</ConstraintType><CalendarUID>-1</CalendarUID>";
		String legacy = flexible + "<ConstraintDate>1970-01-01T00:00:00</ConstraintDate>";
		assertEquals(14, expected.split(java.util.regex.Pattern.quote(legacy), -1).length - 1);
		return expected.replace(legacy, flexible);
	}

	/** Puts every referenced calendar back where version 1 repeats it. */
	private static JsonNode asVersion1(String version2) throws Exception {
		ObjectNode root = (ObjectNode) MpoFileImporter.JSON.readTree(version2);
		assertEquals(2, root.path("version").intValue());
		var definitions = new HashMap<Integer, JsonNode>();
		for (JsonNode item : root.remove("calendars")) definitions.put(item.path("id").intValue(), item.path("calendar"));
		root.put("version", 1);
		for (JsonNode task : root.path("tasks")) {
			inline((ObjectNode) task, "fixedCostCalendar", definitions);
			for (JsonNode profile : task.path("profiles")) inline((ObjectNode) profile, "calendar", definitions);
			for (JsonNode cost : task.path("rolledUpFixedCosts")) inline((ObjectNode) cost, "calendar", definitions);
		}
		return root;
	}

	private static void inline(ObjectNode node, String field, Map<Integer, JsonNode> definitions) {
		node.set(field, definitions.get(node.remove(field + "Ref").intValue()));
	}

	/** Every entry except those that name the moment of saving, with the XML save stamps removed. */
	static Map<String, String> contents(Path file) throws Exception {
		var result = new TreeMap<String, String>();
		try (var zip = new ZipFile(file.toFile())) {
			for (var entry : java.util.Collections.list(zip.entries())) {
				String name = entry.getName();
				if (name.equals(MpoFileImporter.MANIFEST_ENTRY) || name.equals(MpoFileImporter.META_ENTRY)
						|| name.equals(MpoFileImporter.OPERATIONS_ENTRY)) continue;
				result.put(name, new String(zip.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8)
						.replace("\r\n", "\n").replaceAll("<(CreationDate|LastSaved|CurrentDate)>[^<]*</\\1>", ""));
			}
		}
		return result;
	}
}

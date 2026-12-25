/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;

/**
 * Issue #3286: making the save faster must not change what it writes. The fixture was saved by the code
 * before the change: the input was itself opened and saved by it, and the expected file is its save of the input.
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
		for (var entry : expected.entrySet()) assertEquals(entry.getValue(), actual.get(entry.getKey()), entry.getKey());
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

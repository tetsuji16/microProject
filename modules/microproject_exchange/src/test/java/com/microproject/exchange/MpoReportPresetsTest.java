/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.undo.DataFactoryUndoController;

class MpoReportPresetsTest {
	@Test
	void syntheticLegacyPodPresetsSurviveFirstMpoSaveAndFreshOpen(@TempDir Path directory) throws Exception {
		Map<String, String> expected = new LinkedHashMap<>();
		expected.put("Work, planned & actual",
			"template=chart\r\ncolumns=Field.name,Field.work,Field.actualWork\r\nlegacy.custom= keep \t");
		expected.put("進捗表「月次」",
			"template=comparison\ncolumns=Field.name,Field.baselineStart\ncustom.例= そのまま 😀");

		Project original = project();
		original.getCustomReportPresets().putAll(expected);
		Path pod = directory.resolve("synthetic-legacy.pod");
		LocalFileImporter podWriter = new LocalFileImporter();
		podWriter.setProject(original);
		podWriter.setFileName(pod.toString());
		podWriter.exportFile();
		byte[] protectedPod = Files.readAllBytes(pod);
		LocalFileImporter podReader = new LocalFileImporter();
		podReader.setFileName(pod.toString());
		podReader.importFile();
		Project imported = podReader.getProject();
		assertEquals(expected, imported.getCustomReportPresets(), "fixture must contain both exact POD presets");

		Path latest = directory.resolve("converted.mpo");
		save(imported, latest);
		assertEquals(expected, imported.getCustomReportPresets(), "Save As must not alter the in-memory presets");
		assertArrayEquals(protectedPod, Files.readAllBytes(pod), "reading and converting must never rewrite the old POD");

		byte[] writtenMpo = Files.readAllBytes(latest);
		Project reopened = open(latest);
		assertArrayEquals(writtenMpo, Files.readAllBytes(latest), "ordinary reading must not rewrite a native file");
		assertEquals(expected, reopened.getCustomReportPresets(), "fresh MPO load must preserve the exact filters, names, and opaque lines");
		assertEquals("Task kept during conversion", reopened.getTaskList().getFirst().getName());
		byte[] sidecar = entry(latest, MpoReportPresets.ENTRY);
		assertNotNull(sidecar);
		String manifest = new String(entry(latest, MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		assertTrue(manifest.contains("path=\"" + MpoReportPresets.ENTRY + "\" sha256=\""
			+ MpoFileImporter.sha256(sidecar) + "\""), "native archive manifest must checksum the new sidecar");
	}

	@Test
	void sameTargetSavesKeepEditsAndNeverResurrectDeletedPresets(@TempDir Path directory) throws Exception {
		Path nativeFile = directory.resolve("same-document.mpo");
		Project live = project();
		live.getCustomReportPresets().put("Z last", "format=legacy\t");
		live.getCustomReportPresets().put("A first", "line\r\n日本語");
		save(live, nativeFile);
		byte[] first = entry(nativeFile, MpoReportPresets.ENTRY);

		// The same map in reverse insertion order has the same storage bytes.
		live.getCustomReportPresets().clear();
		live.getCustomReportPresets().put("A first", "line\r\n日本語");
		live.getCustomReportPresets().put("Z last", "format=legacy\t");
		save(live, nativeFile);
		assertArrayEquals(first, entry(nativeFile, MpoReportPresets.ENTRY));

		live.getCustomReportPresets().remove("A first");
		live.getCustomReportPresets().put("Z last", "updated");
		save(live, nativeFile);
		assertEquals(Map.of("Z last", "updated"), open(nativeFile).getCustomReportPresets());

		live.getCustomReportPresets().clear();
		save(live, nativeFile);
		save(live, nativeFile);
		assertNull(entry(nativeFile, MpoReportPresets.ENTRY), "a removed entry must not be copied from the previous archive");
		assertTrue(open(nativeFile).getCustomReportPresets().isEmpty());
	}

	@Test
	void missingLegacySidecarAndVersionedFutureSlotRemainReadable(@TempDir Path directory) throws Exception {
		Path nativeFile = directory.resolve("no-v1-presets.mpo");
		Project project = project();
		String futurePath = "microproject/report-presets-v2.json";
		byte[] future = "{\"encoding\":\"future-model\",\"payload\":\"未来\"}".getBytes(StandardCharsets.UTF_8);
		project.getOrCreateTransientDocumentState(MpoExtensions.class, MpoExtensions::new).entries.put(futurePath, future);
		save(project, nativeFile);
		byte[] untouched = Files.readAllBytes(nativeFile);
		assertNull(entry(nativeFile, MpoReportPresets.ENTRY));

		Project reopened = open(nativeFile);
		assertTrue(reopened.getCustomReportPresets().isEmpty());
		assertArrayEquals(untouched, Files.readAllBytes(nativeFile), "nothing is added or rewritten on open");
		reopened.getCustomReportPresets().put("My chart", "template=chart");
		save(reopened, nativeFile);
		assertArrayEquals(future, entry(nativeFile, futurePath));
		assertEquals(Map.of("My chart", "template=chart"), open(nativeFile).getCustomReportPresets());
	}

	@ParameterizedTest
	@ValueSource(strings = {
		"{\"version\":1,\"presets\":",
		"{\"version\":2,\"presets\":[]}",
		"{\"version\":1,\"presets\":[{\"name\":\"valid\",\"data\":\"line\"},{\"name\":\"invalid\",\"data\":null}]}",
		"{\"version\":1,\"presets\":[{\"name\":\"duplicate\",\"data\":\"first\"},{\"name\":\"duplicate\",\"data\":\"second\"}]}"
	})
	void unreadableReservedEntryIsOpaqueAndCannotBeOverwritten(String raw, @TempDir Path directory) throws Exception {
		Path nativeFile = directory.resolve("opaque-presets.mpo");
		byte[] opaque = raw.getBytes(StandardCharsets.UTF_8);
		Project project = project();
		project.getOrCreateTransientDocumentState(MpoExtensions.class, MpoExtensions::new)
			.entries.put(MpoReportPresets.ENTRY, opaque);
		save(project, nativeFile);

		byte[] protectedBytes = Files.readAllBytes(nativeFile);
		Project reopened = open(nativeFile);
		assertTrue(reopened.getCustomReportPresets().isEmpty(), "an invalid sidecar must never install partial values");
		assertArrayEquals(protectedBytes, Files.readAllBytes(nativeFile));
		reopened.setName("An unrelated title change");
		save(reopened, nativeFile);
		assertEquals("An unrelated title change", open(nativeFile).getName());
		assertArrayEquals(opaque, entry(nativeFile, MpoReportPresets.ENTRY), "an unrelated save must retain the unreadable bytes");

		byte[] beforeCollision = Files.readAllBytes(nativeFile);
		reopened.getCustomReportPresets().put("Recognized", "template=chart");
		IOException conflict = assertThrows(IOException.class, () -> save(reopened, nativeFile));
		assertTrue(conflict.getMessage().contains(MpoReportPresets.ENTRY));
		assertArrayEquals(beforeCollision, Files.readAllBytes(nativeFile), "an overwrite collision must leave the original archive intact");
		assertEquals(Map.of("Recognized", "template=chart"), reopened.getCustomReportPresets(),
			"overwrite refusal must not discard the in-memory edit");
	}

	@Test
	void activePresetConflictPreservesTargetAndLocalRecovery(@TempDir Path directory) throws Exception {
		Path nativeFile = directory.resolve("shared.mpo");
		Project live = project();
		live.getCustomReportPresets().put("Report", "base");
		save(live, nativeFile);

		Project remote = open(nativeFile);
		remote.getCustomReportPresets().put("Report", "remote");
		save(remote, nativeFile);
		byte[] protectedRemote = Files.readAllBytes(nativeFile);

		live.getCustomReportPresets().put("Report", "local");
		MpoConflictRecoveryException conflict = assertThrows(MpoConflictRecoveryException.class, () -> save(live, nativeFile));
		assertTrue(conflict.conflicts().stream()
			.anyMatch(candidate -> ("mpo-sidecar:" + MpoReportPresets.ENTRY).equals(candidate.entityId())));
		assertArrayEquals(protectedRemote, Files.readAllBytes(nativeFile));
		assertEquals(Map.of("Report", "remote"), open(nativeFile).getCustomReportPresets());
		assertEquals(Map.of("Report", "local"), open(conflict.recoveryCopy()).getCustomReportPresets());
		assertEquals(Map.of("Report", "local"), live.getCustomReportPresets());
	}

	@Test
	void preservesOpaqueLegacyJavaTextWithoutReplacingCodeUnits(@TempDir Path directory) throws Exception {
		Path nativeFile = directory.resolve("raw-text.mpo");
		Project project = project();
		String name = "unknown " + (char) 0xD800 + " name";
		String value = "raw" + (char) 0x0000 + "text " + (char) 0xDC00 + " end";
		project.getCustomReportPresets().put(name, value);
		save(project, nativeFile);
		assertEquals(Map.of(name, value), open(nativeFile).getCustomReportPresets());
	}

	private static byte[] entry(Path archive, String name) throws IOException {
		try (ZipFile zip = new ZipFile(archive.toFile(), StandardCharsets.UTF_8)) {
			var entry = zip.getEntry(name);
			if (entry == null) return null;
			try (var in = zip.getInputStream(entry)) {
				return in.readAllBytes();
			}
		}
	}

	private static Project project() {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("legacy presets regression", undo), undo);
		project.initialize(false, false);
		project.setName("Synthetic legacy report presets");
		Task task = (Task) project.createLocalTaskNode(null).getImpl();
		task.setName("Task kept during conversion");
		return project;
	}

	private static Project open(Path file) throws Exception {
		var importer = new MpoFileImporter();
		importer.setFileName(file.toString());
		importer.importFile();
		return importer.getProject();
	}

	private static void save(Project project, Path file) throws Exception {
		var exporter = new MpoFileImporter();
		exporter.setProject(project);
		exporter.setFileName(file.toString());
		exporter.exportFile();
	}
}

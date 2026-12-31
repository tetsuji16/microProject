/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;

class MpoFormatVersionTest {
	@Test
	void currentReaderAcceptsLegacyAndCurrentAdditiveMinorVersions() throws Exception {
		assertTrue(MpoFormatVersion.parse("1.0").isReadableBy(MpoFormatVersion.CURRENT));
		assertTrue(MpoFormatVersion.parse("1.99").isReadableBy(MpoFormatVersion.CURRENT));
		assertTrue(MpoFormatVersion.parse("2.0").isReadableBy(MpoFormatVersion.CURRENT));
		assertTrue(MpoFormatVersion.parse("2.99").isReadableBy(MpoFormatVersion.CURRENT));
		assertFalse(MpoFormatVersion.parse("3.0").isReadableBy(MpoFormatVersion.CURRENT));
		assertFalse(MpoFormatVersion.parse("2.0").isReadableBy(MpoFormatVersion.parse("1.0")));
	}

	@Test
	void legacyReaderRejectsManualProfileAndNewReaderKeepsOlderGenerations() throws Exception {
		assertFalse(MpoFormatVersion.parse("4.0").isReadableBy(MpoFormatVersion.CURRENT));
		assertFalse(MpoFormatVersion.parse("4.0").isReadableBy(MpoFormatVersion.HISTORICAL_FLAT));
		for (String earlier : java.util.List.of("1.0", "2.0", "3.0", "4.0"))
			assertTrue(MpoFormatVersion.parse(earlier).isReadableBy(MpoFormatVersion.MANUAL_ACTUAL_COSTS));
		assertFalse(MpoFormatVersion.parse("5.0").isReadableBy(MpoFormatVersion.MANUAL_ACTUAL_COSTS));
	}

	@Test
	void markerTracksModeAndHistoricalSidecarWithoutChangingOrdinaryArchives() throws Exception {
		var entries = new java.util.LinkedHashMap<String, byte[]>();
		byte[] manual = "<Project xmlns=\"http://schemas.microsoft.com/project\"><EditableActualCosts>1</EditableActualCosts></Project>"
			.getBytes(java.nio.charset.StandardCharsets.UTF_8);
		byte[] automatic = "<Project xmlns=\"http://schemas.microsoft.com/project\"><EditableActualCosts>0</EditableActualCosts></Project>"
			.getBytes(java.nio.charset.StandardCharsets.UTF_8);
		MpoFormatVersion.protectManualCosts(entries, automatic, java.util.List.of());
		org.junit.jupiter.api.Assertions.assertEquals("2.0", MpoFormatVersion.forArchive(entries).toString());
		entries.put(MpoFileImporter.HISTORICAL_FLAT_ENTRY, new byte[0]);
		org.junit.jupiter.api.Assertions.assertEquals("3.0", MpoFormatVersion.forArchive(entries).toString());
		MpoFormatVersion.protectManualCosts(entries, manual, java.util.List.of());
		org.junit.jupiter.api.Assertions.assertEquals("4.0", MpoFormatVersion.forArchive(entries).toString());
		MpoFormatVersion.validateManualMarker("4.0", entries);
		assertThrows(IOException.class, () -> MpoFormatVersion.validateManualMarker("3.0", entries));
		assertTrue(entries.containsKey(MpoFileImporter.HISTORICAL_FLAT_ENTRY));
		entries.put(MpoFormatVersion.MANUAL_COST_ENTRY, new byte[] { 1 });
		assertThrows(IOException.class, () -> MpoFormatVersion.validateManualMarker("4.0", entries));
		MpoFormatVersion.protectManualCosts(entries, automatic, java.util.List.of());
		org.junit.jupiter.api.Assertions.assertEquals("3.0", MpoFormatVersion.forArchive(entries).toString());
		assertFalse(entries.containsKey(MpoFormatVersion.MANUAL_COST_ENTRY));
		assertThrows(IOException.class, () -> MpoFormatVersion.validateManualMarker("4.0", entries));
	}

	@Test
	void streamingManualModeUsesOnlyTheProjectHeaderAndRejectsDuplicateValues() throws Exception {
		String opening = "<Project xmlns=\"http://schemas.microsoft.com/project\">";
		String closing = "</Project>";
		java.util.function.Function<String, byte[]> xml = body -> (opening + body + closing)
			.getBytes(java.nio.charset.StandardCharsets.UTF_8);
		assertFalse(MpoFormatVersion.manualMode(xml.apply("<Tasks><Task><EditableActualCosts>1</EditableActualCosts></Task></Tasks>")));
		assertTrue(MpoFormatVersion.manualMode(xml.apply("<EditableActualCosts>true</EditableActualCosts>")));
		assertFalse(MpoFormatVersion.manualMode(xml.apply("<EditableActualCosts>false</EditableActualCosts>")));
		assertThrows(IOException.class, () -> MpoFormatVersion.manualMode(xml.apply(
			"<EditableActualCosts>0</EditableActualCosts><EditableActualCosts>1</EditableActualCosts>")));
		assertThrows(IOException.class, () -> MpoFormatVersion.manualMode(xml.apply("<EditableActualCosts>other</EditableActualCosts>")));
	}

	@Test
	void malformedVersionsCannotSilentlyChangeCompatibility() {
		assertThrows(IOException.class, () -> MpoFormatVersion.parse("1"));
		assertThrows(IOException.class, () -> MpoFormatVersion.parse("1.-1"));
	}

	@Test
	void formatFiveComposesProfilesAndIsSelectedOnlyForGenerationPayloads() throws Exception {
		var entries = new LinkedHashMap<String, byte[]>();
		assertTrue(MpoFormatVersion.forArchive(entries).toString().equals("2.0"));
		entries.put(MpoFileImporter.HISTORICAL_FLAT_ENTRY, new byte[0]);
		assertTrue(MpoFormatVersion.forArchive(entries).toString().equals("3.0"));
		entries.put(MpoFormatVersion.MANUAL_COST_ENTRY, "manual-actual-costs:1\n".getBytes(StandardCharsets.US_ASCII));
		assertTrue(MpoFormatVersion.forArchive(entries).toString().equals("4.0"));
		entries.put(MpoFileImporter.CCPM_GENERATIONS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
		assertEquals("5.0", MpoFormatVersion.forArchive(entries).toString());
		assertTrue(MpoFormatVersion.parse("4.0").isReadableBy(MpoFormatVersion.CCPM_GENERATIONS));
		assertFalse(MpoFormatVersion.parse("5.0").isReadableBy(MpoFormatVersion.MANUAL_ACTUAL_COSTS));
		assertTrue(MpoFormatVersion.parse("5.0").isReadableBy(MpoFormatVersion.CCPM_GENERATIONS));
		assertThrows(IOException.class, () -> MpoFormatVersion.validateManualMarker("5.0", Map.of(
			MpoFormatVersion.MANUAL_COST_ENTRY, new byte[] { 1 })));
	}

	@Test
	void embeddedGenerationChildPromotesParentButEmptySyntheticChildDoesNot() throws Exception {
		byte[] generationsChild = archive(Map.of(MpoFileImporter.CCPM_GENERATIONS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8)));
		var child = new EmbeddedProject("child.mpo", MpoFileImporter.EMBEDDED_PROJECT_PREFIX + "child.mpo", generationsChild, null);
		assertEquals("5.0", MpoFormatVersion.forArchive(Map.of(), List.of(child)).toString());
		var emptyChild = new EmbeddedProject("empty.mpo", MpoFileImporter.EMBEDDED_PROJECT_PREFIX + "empty.mpo", new byte[0], null);
		assertEquals("2.0", MpoFormatVersion.forArchive(Map.of(), List.of(emptyChild)).toString());
	}

	@Test
	void vFiveRequiresAProtectedGenerationPayloadAndMetadataVersionMatches() throws Exception {
		byte[] project = projectXml();
		String unsupported = MpoManifest.manifestFor(project, "doc", 9L, null, List.of(), Map.of(), 0L, 0L,
			MpoFormatVersion.CCPM_GENERATIONS);
		assertThrows(IOException.class, () -> MpoManifest.readManifest(unsupported.getBytes(StandardCharsets.UTF_8), project));

		var entries = new LinkedHashMap<String, byte[]>();
		entries.put(MpoFileImporter.MIMETYPE_ENTRY, MpoFormatIdentifiers.WRITE_AND_READ_MIME_TYPE.getBytes(StandardCharsets.US_ASCII));
		entries.put(MpoFileImporter.META_ENTRY, MpoManifest.metaXml(MpoFormatVersion.CCPM_GENERATIONS).getBytes(StandardCharsets.UTF_8));
		entries.put(MpoFileImporter.PROJECT_ENTRY, project);
		entries.put(MpoFileImporter.CCPM_GENERATIONS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
		byte[] manifestBytes = MpoManifest.manifestFor(project, "doc", 9L, null, List.of(), entries, 0L, 0L,
			MpoFormatVersion.CCPM_GENERATIONS).getBytes(StandardCharsets.UTF_8);
		ManifestData manifest = MpoManifest.readManifest(manifestBytes, project);
		byte[] oldMeta = MpoManifest.metaXml(MpoFormatVersion.CURRENT).getBytes(StandardCharsets.UTF_8);
		assertThrows(IOException.class, () -> MpoManifest.validateArchiveChecksums(manifest, entries.get(MpoFileImporter.MIMETYPE_ENTRY),
			oldMeta, null, null, null, null, null, null, null, null, project,
			Map.of(MpoFileImporter.CCPM_GENERATIONS_ENTRY, entries.get(MpoFileImporter.CCPM_GENERATIONS_ENTRY))));
	}

	@Test
	void vFiveCannotOmitHistoricalOrManualChecksumsAndCannotBeProtectedByOnlyLegacyChildren() throws Exception {
		byte[] project = projectXml();
		var entries = new LinkedHashMap<String, byte[]>();
		entries.put(MpoFileImporter.CCPM_GENERATIONS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
		byte[] manifestBytes = MpoManifest.manifestFor(project, "doc", 9L, null, List.of(), entries, 0L, 0L,
			MpoFormatVersion.CCPM_GENERATIONS).getBytes(StandardCharsets.UTF_8);
		ManifestData manifest = MpoManifest.readManifest(manifestBytes, project);
		var withHistorical = new LinkedHashMap<>(entries);
		withHistorical.put(MpoFileImporter.HISTORICAL_FLAT_ENTRY, new byte[] { 1 });
		assertThrows(IOException.class, () -> MpoManifest.validateArchiveChecksums(manifest, null, null, null, null, null,
			null, null, null, null, null, project, withHistorical));
		var withUnprotectedManualMarker = new LinkedHashMap<>(entries);
		withUnprotectedManualMarker.put(MpoFormatVersion.MANUAL_COST_ENTRY, "manual-actual-costs:1\n".getBytes(StandardCharsets.US_ASCII));
		assertThrows(IOException.class, () -> MpoManifest.validateArchiveChecksums(manifest, null, null, null, null, null,
			null, null, null, null, null, project, withUnprotectedManualMarker));

		byte[] legacyChild = archive(Map.of());
		var embedded = new EmbeddedProject("child.mpo", MpoFileImporter.EMBEDDED_PROJECT_PREFIX + "child.mpo", legacyChild, null);
		String parentXml = MpoManifest.manifestFor(project, "doc", 9L, null, List.of(embedded), Map.of(), 0L, 0L,
			MpoFormatVersion.CCPM_GENERATIONS);
		ManifestData parent = MpoManifest.readManifest(parentXml.getBytes(StandardCharsets.UTF_8), project);
		assertThrows(IOException.class, () -> MpoEmbeddedProjects.validateEmbeddedProjects(parent, Map.of(embedded.entryName(), legacyChild)));
	}

	private static byte[] projectXml() {
		return "<Project xmlns=\"http://schemas.microsoft.com/project\"><EditableActualCosts>0</EditableActualCosts></Project>"
			.getBytes(StandardCharsets.UTF_8);
	}

	private static byte[] archive(Map<String, byte[]> extensions) throws IOException {
		byte[] project = projectXml();
		var entries = new LinkedHashMap<String, byte[]>();
		entries.put(MpoFileImporter.MIMETYPE_ENTRY, MpoFormatIdentifiers.WRITE_AND_READ_MIME_TYPE.getBytes(StandardCharsets.US_ASCII));
		entries.put(MpoFileImporter.META_ENTRY, MpoManifest.metaXml(extensions).getBytes(StandardCharsets.UTF_8));
		entries.put(MpoFileImporter.PROJECT_ENTRY, project);
		entries.putAll(extensions);
		entries.put(MpoDependencyLags.ENTRY, "{\"version\":1,\"links\":[]}".getBytes(StandardCharsets.UTF_8));
		byte[] manifest = MpoManifest.manifestFor(project, "child", 1L, null, List.of(), entries, 0L, 0L).getBytes(StandardCharsets.UTF_8);
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
			for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
				zip.putNextEntry(new ZipEntry(entry.getKey()));
				zip.write(entry.getValue());
				zip.closeEntry();
			}
			zip.putNextEntry(new ZipEntry(MpoFileImporter.MANIFEST_ENTRY));
			zip.write(manifest);
			zip.closeEntry();
		}
		return bytes.toByteArray();
	}
}

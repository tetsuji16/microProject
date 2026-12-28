/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MpoArchiveContractTest {
	@org.junit.jupiter.api.extension.RegisterExtension
	final com.microproject.testsupport.OpenedProjectContext opened = new com.microproject.testsupport.OpenedProjectContext();
	@Test
	void snapshotDefensivelyCopiesArchiveBytesAndSeparatesProjections() {
		var bytes = new byte[] {1, 2};
		var entries = new HashMap<String, byte[]>();
		entries.put("project.xml", bytes);
		var projection = new MpoArchiveSnapshot.MspProjection("p1", "Plan", "<project/>");
		var metadata = new MpoArchiveSnapshot.MpofMetadata("1", "doc-1", List.of("p2"));
		var snapshot = new MpoArchiveSnapshot(entries, projection, metadata);
		bytes[0] = 9;
		entries.get("project.xml")[1] = 9;

		assertEquals(1, snapshot.entries().get("project.xml")[0]);
		assertEquals(2, snapshot.entries().get("project.xml")[1]);
		assertEquals(projection, snapshot.mspProjection());
		assertEquals(metadata, snapshot.metadata());
		assertThrows(UnsupportedOperationException.class,
				() -> snapshot.metadata().embeddedProjectIds().add("p3"));
	}

	@Test
	void diagnosticAndMergePlanAreStableAndDefensive() {
		var diagnostic = new MpoValidationDiagnostic(MpoValidationDiagnostic.Severity.ERROR,
				"entry-too-large", "decompressed budget exceeded", "project.xml");
		var operations = new ArrayList<MpoMergePlan.Operation>();
		operations.add(new MpoMergePlan.Operation("project.xml", MpoMergePlan.Action.UPDATE));
		var conflicts = new ArrayList<MpoMergePlan.Conflict>();
		conflicts.add(new MpoMergePlan.Conflict("tasks", "changed on disk"));
		var plan = new MpoMergePlan(new MpoArchiveSnapshot.MspProjection("p", "t", "xml"),
				new MpoArchiveSnapshot.MpofMetadata("1", "d", List.of()), operations, conflicts);
		operations.clear();
		conflicts.clear();

		assertEquals("entry-too-large", diagnostic.code());
		assertTrue(plan.operations().contains(new MpoMergePlan.Operation("project.xml",
				MpoMergePlan.Action.UPDATE)));
		assertEquals(1, plan.conflicts().size());
		assertThrows(UnsupportedOperationException.class,
				() -> plan.operations().add(new MpoMergePlan.Operation("x", MpoMergePlan.Action.ADD)));
	}

	@Test
	void writePlanUsesOnlyProjectionAndMetadataWithoutCopyingEntryPayloads() throws Exception {
		byte[] xml = "<Project/>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
		var entries = new HashMap<String, byte[]>() {
			@Override public void forEach(java.util.function.BiConsumer<? super String, ? super byte[]> action) {
				throw new AssertionError("write-plan validation must not traverse and clone entry payloads");
			}
			@Override public java.util.Set<Map.Entry<String, byte[]>> entrySet() {
				throw new AssertionError("write-plan validation must not iterate payload entries");
			}
			@Override public java.util.Collection<byte[]> values() {
				throw new AssertionError("write-plan validation must not iterate payload values");
			}
			@Override public byte[] get(Object key) {
				throw new AssertionError("write-plan validation may inspect key presence, not payloads");
			}
		};
		entries.put(MpoFileImporter.PROJECT_ENTRY, xml);
		var document = new MpoDocumentMetadata("doc-1", 1L, "Plan", null, 0L, 0L, Map.of(), null);
		var embedded = List.of(new EmbeddedProject("child.mpo", "embedded/child.mpo", new byte[0], "child"));
		var operations = new ArrayList<>(List.of(new MpoMergePlan.Operation(
				MpoFileImporter.PROJECT_ENTRY, MpoMergePlan.Action.KEEP)));

		var plan = MpoExternalMerge.planForWrite(document, xml, entries, embedded, operations);
		assertEquals(new MpoArchiveSnapshot.MspProjection("doc-1", "Plan", "<Project/>"), plan.mspProjection());
		assertEquals(new MpoArchiveSnapshot.MpofMetadata("2.0", "doc-1", List.of("child.mpo")), plan.metadata());
		assertEquals(operations, plan.operations());
		assertTrue(plan.conflicts().isEmpty());
		MpoExternalMerge.validateMergePlan(plan);
		operations.clear();
		assertEquals(1, plan.operations().size());

		entries.put(MpoFileImporter.HISTORICAL_FLAT_ENTRY, new byte[0]);
		var historical = MpoExternalMerge.planForWrite(document, xml, entries, embedded, plan.operations());
		assertEquals("3.0", historical.metadata().formatVersion(), "format policy remains shared");
		assertEquals(plan.mspProjection(), historical.mspProjection());
		MpoExternalMerge.validateMergePlan(historical);
	}

	@Test
	void existingLegitimateArchiveSavesAndReopensWithTheSameSchedule() throws Exception {
		var source = java.nio.file.Path.of("samples", "CCPM sample English.mpo");
		if (!java.nio.file.Files.isRegularFile(source)) source = java.nio.file.Path.of("..", "..", source.toString());
		byte[] original = java.nio.file.Files.readAllBytes(source);
		var project = opened.open(new MpoFileImporter().loadProject(new java.io.ByteArrayInputStream(original)));
		var before = project.getTaskList().stream().map(MpoArchiveContractTest::witness).toList();
		assertTrue(before.size() > 1, "fixture is a real multi-task project");
		var saved = new java.io.ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, saved));
		byte[] archive = saved.toByteArray();
		assertTrue(MpoArchiveBudgetValidator.validate(archive, MpoArchiveBudgetValidator.DEFAULT_BUDGET).valid());

		var names = new java.util.HashSet<String>();
		try (var zip = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(archive))) {
			java.util.zip.ZipEntry entry;
			while ((entry = zip.getNextEntry()) != null) {
				assertTrue(names.add(entry.getName()), "duplicate output entry");
				zip.closeEntry();
			}
		}
		assertTrue(names.containsAll(List.of(MpoFileImporter.MIMETYPE_ENTRY, MpoFileImporter.MANIFEST_ENTRY,
				MpoFileImporter.PROJECT_ENTRY, MpoFileImporter.CCPM_HISTORY_ENTRY, MpoFileImporter.OPERATIONS_ENTRY)));
		var reopened = opened.open(new MpoFileImporter().loadProject(new java.io.ByteArrayInputStream(archive)));
		assertEquals(project.getName(), reopened.getName());
		assertEquals(before, reopened.getTaskList().stream().map(MpoArchiveContractTest::witness).toList());
		org.junit.jupiter.api.Assertions.assertArrayEquals(original, java.nio.file.Files.readAllBytes(source));
	}

	private record TaskWitness(String name, long start, long end, long duration) { }
	private static TaskWitness witness(com.microproject.model.task.Task task) {
		return new TaskWitness(task.getName(), task.getStart(), task.getEnd(), task.getDuration());
	}
}

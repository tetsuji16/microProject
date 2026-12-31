/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipOutputStream;
import java.util.Map;
import com.microproject.collaboration.OperationLog;
import com.microproject.model.task.Project;

/**
	* Merges externally changed MPO archives with the local document and owns the
	* operation-state records that a capture writes and an export commits.
	*/
final class MpoExternalMerge {

	private MpoExternalMerge() {
	}

	static void writeCapture(MpoCapture capture, OutputStream out, MpoOperationState operationState) throws Exception {
		MpoFileImporter.ensureOperationCount(operationState.operations);
		MpoDocumentMetadata metadata = capture.metadata();
		byte[] projectXml = capture.serialized().xml();
		java.util.List<EmbeddedProject> embeddedProjects = MpoEmbeddedProjects.readEmbeddedProjects(metadata.embeddedSources());
		java.util.LinkedHashMap<String, byte[]> archiveEntries = new java.util.LinkedHashMap<>();
		archiveEntries.put(MpoFileImporter.MIMETYPE_ENTRY, MpoFormatIdentifiers.WRITE_AND_READ_MIME_TYPE.getBytes(StandardCharsets.US_ASCII));
		archiveEntries.put(MpoFileImporter.META_ENTRY, new byte[0]);
		archiveEntries.put(MpoFileImporter.PROJECT_ENTRY, projectXml);
		for (EmbeddedProject embedded : embeddedProjects)
			archiveEntries.put(embedded.entryName(), embedded.contents());
		archiveEntries.putAll(capture.entries());
		var version = MpoFormatVersion.protectManualCosts(archiveEntries, projectXml, embeddedProjects);
		archiveEntries.put(MpoFileImporter.META_ENTRY, MpoManifest.metaXml(version).getBytes(StandardCharsets.UTF_8));
		byte[] origin = archiveEntries.get(MpoNativeOrigin.ENTRY);
		if (origin != null)
			archiveEntries.put(MpoNativeOrigin.ENTRY, MpoNativeOrigin.seal(origin, projectXml));
		archiveEntries.put(MpoFileImporter.OPERATIONS_ENTRY, operationState.json);
		byte[] manifest = MpoManifest.manifestFor(projectXml, metadata.documentId(), metadata.uniqueId(),
					metadata.sharedResourcePoolFile(), embeddedProjects, archiveEntries,
					metadata.sharedResourcePoolProjectId(), metadata.statusDate(), version).getBytes(StandardCharsets.UTF_8);
		checkWriteBudget(archiveEntries.values(), manifest, MpoArchiveBudgetValidator.DEFAULT_BUDGET, MpoFileImporter.MAX_ENTRY_BYTES);
		java.util.List<MpoMergePlan.Operation> writeOperations = archiveEntries.keySet().stream()
				.map(name -> new MpoMergePlan.Operation(name, MpoMergePlan.Action.KEEP)).toList();
		validateMergePlan(planForWrite(metadata, projectXml, version, embeddedProjects, writeOperations));
		try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
			MpoFileImporter.writeMimetypeEntry(zip);
			MpoFileImporter.writeEntry(zip, MpoFileImporter.MANIFEST_ENTRY, manifest);
			for (java.util.Map.Entry<String, byte[]> entry : archiveEntries.entrySet()) {
				if (!MpoFileImporter.MANIFEST_ENTRY.equals(entry.getKey()) && !MpoFileImporter.MIMETYPE_ENTRY.equals(entry.getKey()))
					MpoFileImporter.writeEntry(zip, entry.getKey(), entry.getValue());
			}
		}
	}
	/** Validate the exact uncompressed output, including its manifest, before writing the first ZIP byte. */
	static void checkWriteBudget(java.util.Collection<byte[]> entries, byte[] manifest,
			MpoArchiveBudgetValidator.Budget budget, int maxEntryBytes) throws IOException {
		if ((long) entries.size() + 1 > budget.maxEntries()) throw new IOException("MPOF output exceeds entry-count-limit");
		long total = manifest.length;
		if (total > maxEntryBytes) throw new IOException("MPOF manifest exceeds entry-size-limit");
		for (byte[] value : entries) {
			if (value.length > maxEntryBytes) throw new IOException("MPOF output exceeds entry-size-limit");
			total += value.length;
		}
		if (total > budget.maxDecompressedBytes()) throw new IOException("MPOF output exceeds decompressed-size-limit");
	}

	/** Validate an archive already owned by this writer; no detached entry-byte copy is needed. */
	static MpoMergePlan planForWrite(MpoDocumentMetadata metadata, byte[] projectXml,
			java.util.Map<String, byte[]> archiveEntries, java.util.List<EmbeddedProject> embeddedProjects,
			java.util.List<MpoMergePlan.Operation> operations) throws IOException {
		return planForWrite(metadata, projectXml, MpoFormatVersion.forArchive(archiveEntries, embeddedProjects),
			embeddedProjects, operations);
	}

	private static MpoMergePlan planForWrite(MpoDocumentMetadata metadata, byte[] projectXml,
			MpoFormatVersion version, java.util.List<EmbeddedProject> embeddedProjects,
			java.util.List<MpoMergePlan.Operation> operations) {
		String documentId = metadata.documentId() == null ? "" : metadata.documentId();
		java.util.List<String> embedded = embeddedProjects.stream().map(EmbeddedProject::sourcePath).toList();
		return new MpoMergePlan(
				new MpoArchiveSnapshot.MspProjection(documentId, metadata.name(), new String(projectXml, StandardCharsets.UTF_8)),
				new MpoArchiveSnapshot.MpofMetadata(version.toString(), documentId, embedded),
				operations, java.util.List.of());
	}

	static MpoOperationState workingOperationStateFor(Project project) throws IOException {
		MpoOperationState current = project.findTransientDocumentState(MpoOperationState.class);
		if (current == null) {
			MpoOperationState created = new MpoOperationState();
			created.documentId = project.getDocumentId();
			created.json = new OperationLog().writeJsonl(created.documentId, java.util.List.of());
			created.capture(project);
			return created;
		}
		return current.copy();
	}
	static void commitOperationState(Project project, MpoOperationState plan) throws IOException {
		MpoOperationState current = project.findTransientDocumentState(MpoOperationState.class);
		if (current == null)
			current = project.getOrCreateTransientDocumentState(MpoOperationState.class, MpoOperationState::new);
		current.commitFrom(plan);
	}
	static ExternalMpo externalOperations(File target) throws IOException {
		return MpoFileImporter.readExternalArchive(target);
	}
	static MpoArchiveSnapshot snapshotOf(ManifestData manifest, byte[] projectXml,
			java.util.Map<String, byte[]> extensions) {
		java.util.LinkedHashMap<String, byte[]> entries = new java.util.LinkedHashMap<>();
		entries.put(MpoFileImporter.PROJECT_ENTRY, projectXml);
		if (extensions != null) entries.putAll(extensions);
		String documentId = manifest.documentId() == null ? "" : manifest.documentId();
		java.util.List<String> embedded = manifest.embeddedProjects().stream()
				.map(EmbeddedProjectReference::sourcePath).toList();
		return new MpoArchiveSnapshot(entries,
				new MpoArchiveSnapshot.MspProjection(documentId, "", new String(projectXml, StandardCharsets.UTF_8)),
				new MpoArchiveSnapshot.MpofMetadata(manifest.formatVersion(), documentId, embedded));
	}
	static MpoMergePlan planFor(MpoArchiveSnapshot snapshot,
			java.util.List<MpoMergePlan.Operation> operations,
			java.util.List<MpoMergePlan.Conflict> conflicts) {
		return new MpoMergePlan(snapshot.mspProjection(), snapshot.metadata(), operations, conflicts);
	}
	static void validateMergePlan(MpoMergePlan plan) throws IOException {
		java.util.List<MpoValidationDiagnostic> diagnostics = new java.util.ArrayList<>();
		if (!plan.mspProjection().scheduleXml().contains("<"))
			diagnostics.add(new MpoValidationDiagnostic(MpoValidationDiagnostic.Severity.ERROR,
				"MPO_PROJECT_XML", "MPOF project snapshot is empty", MpoFileImporter.PROJECT_ENTRY));
		for (MpoMergePlan.Operation operation : plan.operations()) {
			try {
				MpoArchiveBudgetValidator.validateEntryName(operation.entryName(), MpoArchiveBudgetValidator.DEFAULT_BUDGET);
			} catch (IOException exception) {
				diagnostics.add(new MpoValidationDiagnostic(MpoValidationDiagnostic.Severity.ERROR,
						"MPO_ENTRY_NAME", exception.getMessage(), operation.entryName()));
			}
		}
		for (MpoMergePlan.Conflict conflict : plan.conflicts())
			diagnostics.add(new MpoValidationDiagnostic(MpoValidationDiagnostic.Severity.ERROR,
				"MPO_CONFLICT", conflict.reason(), conflict.entryName()));
		if (diagnostics.stream().anyMatch(diagnostic -> diagnostic.severity() == MpoValidationDiagnostic.Severity.ERROR)) {
			MpoValidationDiagnostic diagnostic = diagnostics.stream()
					.filter(value -> value.severity() == MpoValidationDiagnostic.Severity.ERROR).findFirst().orElseThrow();
			throw new IOException("MPOF validation failed [" + diagnostic.code() + "]: " + diagnostic.message());
		}
	}
}

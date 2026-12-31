/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import java.util.Map;
import com.microproject.model.task.Project;
import com.microproject.model.task.LinkedSubprojectPathPolicy;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.SubProj;
import com.microproject.model.task.Task;
import com.microproject.util.temporary.TemporaryCleanupQueue;
import com.microproject.util.SafeFileReplace;

/**
	* Reads, validates and rewrites the embedded and linked project entries of an
	* MPOF v1.0 master archive, including their extraction into a workspace and the
	* rewrite of cross-project references inside extracted child archives.
	*/
final class MpoEmbeddedProjects {

	private MpoEmbeddedProjects() {
	}

	static java.util.Map<String, String> embeddedSourcesFor(Project master) {
		if (master == null)
			return java.util.Map.of();
		java.util.Map<String, String> sourcePaths = new java.util.LinkedHashMap<String, String>();
		if (master.getSharedResourcePoolFile() != null && !master.getSharedResourcePoolFile().isBlank())
			sourcePaths.put(master.getSharedResourcePoolFile(), null);
		// Embedding belongs to this document's saved outline subtree, not a desktop
		// view flag. Raw imports do not set isMaster(); an opened child starts its
		// iterator at its own subtree, excluding its parent and siblings. Retain
		// linked descendants so the bundle's canonical extracted copies are shared.
		for (java.util.Iterator<Task> tasks = master.getTaskOutlineIterator(); tasks.hasNext();) {
			if (tasks.next() instanceof SubProj reference) {
				if (reference.getSubprojectFile() != null && !reference.getSubprojectFile().isBlank())
					sourcePaths.putIfAbsent(reference.getSubprojectFile(), reference.getReferenceId());
				Project child = reference.getSubproject();
				if (child != null && child.getSharedResourcePoolFile() != null && !child.getSharedResourcePoolFile().isBlank())
					sourcePaths.putIfAbsent(child.getSharedResourcePoolFile(), null);
			}
		}
		return sourcePaths;
	}
	static java.util.List<EmbeddedProject> readEmbeddedProjects(java.util.Map<String, String> sourcePaths) throws IOException {
		java.util.List<EmbeddedProject> embedded = new java.util.ArrayList<EmbeddedProject>();
		int index = 0;
		java.util.Map<String, String> seen = new java.util.LinkedHashMap<>();
		for (java.util.Map.Entry<String, String> sourceEntry : sourcePaths.entrySet()) {
			String sourcePath = sourceEntry.getKey();
			File source = new File(sourcePath).getCanonicalFile();
			if (!source.isFile())
				throw new IOException("Cannot embed linked project or resource pool because its file is unavailable: " + sourcePath);
			String previous = seen.putIfAbsent(source.getPath(), sourcePath);
			if (previous != null) {
				// A manifest entry can store only one authored source key. Distinct
				// aliases of an extracted file can disappear with the owner, so
				// accepting such a save would leave an unresolvable reference.
				if ((LinkedSubprojectPathPolicy.isExtractionPath(previous)
						|| LinkedSubprojectPathPolicy.isExtractionPath(sourcePath))
						&& !new File(previous).equals(new File(sourcePath)))
					throw new IOException("Cannot preserve multiple reference paths to the same extracted project: " + sourcePath);
				continue;
			}
			byte[] contents = Files.readAllBytes(source.toPath());
			if (contents.length > MpoFileImporter.MAX_ENTRY_BYTES)
				throw new IOException("Linked subproject exceeds MPOF entry limit: " + sourcePath);
			String name = source.getName().replaceAll("[^A-Za-z0-9._-]", "_");
			if (name.isBlank()) name = "project.mpo";
			// A session-owned extracted reference has already been written into the
			// master and its child XML parts. A redirected workspace may resolve to a
			// different physical path while the file exists, and no longer resolve
			// after the owner closes it. Keep the captured reference as the archive
			// lookup key; continue reading and deduplicating by the real file.
			// Ordinary linked files retain their canonical archive paths.
			String archiveSource = LinkedSubprojectPathPolicy.isExtractionPath(sourcePath)
				? sourcePath : source.getPath();
			embedded.add(new EmbeddedProject(archiveSource, MpoFileImporter.EMBEDDED_PROJECT_PREFIX + (++index) + "-" + name, contents,
					sourceEntry.getValue()));
		}
		return embedded;
	}
	static java.util.Map<String, SubProj.LoadStatus> validateEmbeddedProjects(ManifestData manifest,
			java.util.Map<String, byte[]> entries) throws IOException {
		if (manifest.embeddedProjects().size() > MpoFileImporter.MAX_ENTRIES)
			throw new IOException("MPOF manifest has too many embedded projects");
		java.util.Set<String> seen = new java.util.HashSet<String>();
		java.util.Map<String, SubProj.LoadStatus> failures = new java.util.LinkedHashMap<String, SubProj.LoadStatus>();
		boolean generationChild = false;
		boolean unverifiedChild = false;
		for (EmbeddedProjectReference reference : manifest.embeddedProjects()) {
			if (!seen.add(reference.entryName()))
				throw new IOException("MPOF manifest has a duplicate embedded project entry: " + reference.entryName());
			byte[] contents = entries.get(reference.entryName());
			if (contents == null) {
				unverifiedChild = true;
				failures.put(reference.sourcePath(), SubProj.LoadStatus.MISSING);
			} else if (!MpoFileImporter.sha256(contents).equals(reference.sha256())) {
				unverifiedChild = true;
				failures.put(reference.sourcePath(), SubProj.LoadStatus.INVALID);
			} else {
				try {
					MpoFormatVersion version = validateEmbeddedProjectPayload(contents);
					int parentMajor = MpoFormatVersion.parse(manifest.formatVersion()).major();
					int childMajor = version.major();
					if (childMajor == MpoFormatVersion.CCPM_GENERATIONS.major()) generationChild = true;
					if (childMajor == MpoFormatVersion.CCPM_GENERATIONS.major()
							&& parentMajor != MpoFormatVersion.CCPM_GENERATIONS.major())
						throw new IOException("Embedded CCPM generations require a protected parent format");
					boolean childHasManualCosts = requiresManualCostProfile(contents);
					boolean parentProtectsManualCosts = manifest.checksums().containsKey(MpoFormatVersion.MANUAL_COST_ENTRY);
					if (childHasManualCosts && !parentProtectsManualCosts)
						throw new IOException("Embedded manual actual costs require a protected parent format");
				} catch (IOException invalidPayload) {
					unverifiedChild = true;
					failures.put(reference.sourcePath(), SubProj.LoadStatus.INVALID);
				}
			}
		}
		if (MpoFormatVersion.parse(manifest.formatVersion()).major() == MpoFormatVersion.CCPM_GENERATIONS.major()
				&& !manifest.checksums().containsKey(MpoFileImporter.CCPM_GENERATIONS_ENTRY)
				&& !generationChild && !unverifiedChild)
			throw new IOException("MPOF 5.x has no protected CCPM generations payload");
		return failures;
	}
	/**
	 * Only probe the declared generation on save. Invalid legacy children remain
	 * recoverable references as before; a declared new capability must validate.
	 */
	static boolean requiresManualCostProfile(byte[] contents) throws IOException {
		return profile(contents).manualCosts();
	}

	record Profile(boolean manualCosts, boolean generations) {
		static final Profile LEGACY = new Profile(false, false);
	}

	static Profile profile(byte[] contents) throws IOException {
		MpoArchiveBudgetValidator.Result budget = MpoArchiveBudgetValidator.validate(contents,
			MpoArchiveBudgetValidator.DEFAULT_BUDGET);
		if (!budget.valid()) return Profile.LEGACY;
		byte[] manifest = null, projectXml = null;
		int[] total = new int[1];
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(contents), StandardCharsets.UTF_8)) {
			ZipEntry entry;
			while ((entry = zip.getNextEntry()) != null) {
				if (entry.isDirectory()) continue;
				if (MpoFileImporter.MANIFEST_ENTRY.equals(entry.getName())) {
					if (manifest != null) throw new IOException("Duplicate embedded manifest");
					manifest = MpoFileImporter.readEntry(zip, total);
				} else if (MpoFileImporter.PROJECT_ENTRY.equals(entry.getName())) {
					if (projectXml != null) throw new IOException("Duplicate embedded project payload");
					projectXml = MpoFileImporter.readEntry(zip, total);
				}
			}
		} catch (IOException invalidLegacy) { return Profile.LEGACY; }
		if (manifest == null) return Profile.LEGACY;
		String version;
		try {
			String document = new String(manifest, StandardCharsets.UTF_8).trim();
			if (document.startsWith("{"))
				version = MpoFileImporter.text(MpoFileImporter.object(document, MpoFileImporter.MANIFEST_ENTRY), "formatVersion");
			else
				version = MpoXmlRewriter.parse(manifest).getDocumentElement().getAttribute("formatVersion");
		} catch (IOException invalidLegacy) { return Profile.LEGACY; }
		MpoFormatVersion declared;
		try { declared = MpoFormatVersion.parse(version); }
		catch (IOException invalidLegacy) { return Profile.LEGACY; }
		if (!declared.isReadableBy(MpoFormatVersion.CCPM_GENERATIONS))
			throw new IOException("Unsupported embedded MPOF format: " + version);
		if (declared.major() == MpoFormatVersion.MANUAL_ACTUAL_COSTS.major()) {
			validateEmbeddedProjectPayload(contents);
			return new Profile(true, false);
		}
		if (declared.major() == MpoFormatVersion.CCPM_GENERATIONS.major()) {
			validateEmbeddedProjectPayload(contents);
			boolean manual = MpoManifest.readManifest(manifest, projectXml).checksums()
				.containsKey(MpoFormatVersion.MANUAL_COST_ENTRY);
			return new Profile(manual, true);
		}
		// Legacy containers may have retained or externally supplied the standard
		// manual-cost header before the application protected its meaning.
		// Promote the parent on its next save, without rewriting the child.
		if (projectXml == null) return Profile.LEGACY;
		try { return new Profile(MpoFormatVersion.manualMode(projectXml), false); }
		catch (IOException invalidLegacy) { return Profile.LEGACY; }
	}

	static MpoFormatVersion validateEmbeddedProjectPayload(byte[] contents) throws IOException {
		MpoArchiveBudgetValidator.Result budget = MpoArchiveBudgetValidator.validate(contents,
			MpoArchiveBudgetValidator.DEFAULT_BUDGET);
		if (!budget.valid())
			throw new IOException("Embedded MPOF archive budget rejected: " + budget.reason());
		byte[] mimetype = null; byte[] manifest = null; byte[] projectXml = null; byte[] meta = null;
		byte[] settings = null; byte[] history = null; byte[] layout = null; byte[] visibility = null; byte[] draftCcpm = null;
		byte[] operations = null; byte[] draftOperations = null; byte[] taskIdentities = null;
		MpoExtensions extensions = new MpoExtensions();
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(contents), StandardCharsets.UTF_8)) {
			ZipEntry entry;
			int count = 0; int[] totalBytes = new int[] { 0 };
			while ((entry = zip.getNextEntry()) != null) {
				MpoArchiveBudgetValidator.validateEntryName(entry.getName(), MpoArchiveBudgetValidator.DEFAULT_BUDGET);
				if (++count > MpoFileImporter.MAX_ENTRIES) throw new IOException("Embedded MPOF has too many entries");
				if (entry.isDirectory()) continue;
				if (MpoFileImporter.MIMETYPE_ENTRY.equals(entry.getName())) { if (mimetype != null) throw new IOException("Embedded MPOF has duplicate mimetype"); mimetype = MpoFileImporter.readEntry(zip, totalBytes); }
				else if (MpoFileImporter.MANIFEST_ENTRY.equals(entry.getName())) { if (manifest != null) throw new IOException("Embedded MPOF has duplicate manifest"); manifest = MpoFileImporter.readEntry(zip, totalBytes); }
				else if (MpoFileImporter.PROJECT_ENTRY.equals(entry.getName())) { if (projectXml != null) throw new IOException("Embedded MPOF has duplicate project payload"); projectXml = MpoFileImporter.readEntry(zip, totalBytes); }
				else if (MpoFileImporter.META_ENTRY.equals(entry.getName())) { if (meta != null) throw new IOException("Embedded MPOF has duplicate meta"); meta = MpoFileImporter.readEntry(zip, totalBytes); }
				else if (MpoFileImporter.SETTINGS_ENTRY.equals(entry.getName())) { if (settings != null) throw new IOException("Embedded MPOF has duplicate settings"); settings = MpoFileImporter.readEntry(zip, totalBytes); }
				else if (MpoFileImporter.CCPM_HISTORY_ENTRY.equals(entry.getName())) { if (history != null) throw new IOException("Embedded MPOF has duplicate CCPM history"); history = MpoFileImporter.readEntry(zip, totalBytes); }
				else if (MpoFileImporter.LAYOUT_ENTRY.equals(entry.getName())) { if (layout != null) throw new IOException("Embedded MPOF has duplicate layout"); layout = MpoFileImporter.readEntry(zip, totalBytes); }
				else if (MpoFileImporter.VISIBILITY_ENTRY.equals(entry.getName())) { if (visibility != null) throw new IOException("Embedded MPOF has duplicate visibility"); visibility = MpoFileImporter.readEntry(zip, totalBytes); }
				else if (MpoFileImporter.DRAFT_CCPM_ENTRY.equals(entry.getName())) { if (draftCcpm != null) throw new IOException("Embedded MPOF has duplicate draft CCPM settings"); draftCcpm = MpoFileImporter.readEntry(zip, totalBytes); }
				else if (MpoFileImporter.OPERATIONS_ENTRY.equals(entry.getName())) { if (operations != null) throw new IOException("Embedded MPOF has duplicate operations"); operations = MpoFileImporter.readEntry(zip, totalBytes); }
				else if (MpoFileImporter.DRAFT_OPERATIONS_ENTRY.equals(entry.getName())) { if (draftOperations != null) throw new IOException("Embedded MPOF has duplicate draft operations"); draftOperations = MpoFileImporter.readEntry(zip, totalBytes); }
				else if (MpoFileImporter.TASK_IDENTITIES_ENTRY.equals(entry.getName())) { if (taskIdentities != null) throw new IOException("Embedded MPOF has duplicate task identities"); taskIdentities = MpoFileImporter.readEntry(zip, totalBytes); }
				else { MpoFileImporter.validateExtensionName(entry.getName()); if (extensions.entries.put(entry.getName(), MpoFileImporter.readEntry(zip, totalBytes)) != null) throw new IOException("Embedded MPOF has duplicate extension: " + entry.getName()); }
			}
		}
		if (manifest == null || projectXml == null)
			throw new IOException("Embedded MPOF is missing its manifest or project payload");
		if (mimetype != null && !MpoFormatIdentifiers.WRITE_AND_READ_MIME_TYPE.equals(new String(mimetype, StandardCharsets.UTF_8).trim()))
			throw new IOException("Embedded MPOF has an invalid mimetype");
		ManifestData embeddedManifest = MpoManifest.readManifest(manifest, projectXml);
		if (MpoDependencyLags.isRequired(embeddedManifest.formatVersion())
				&& (!extensions.entries.containsKey(MpoDependencyLags.ENTRY)
					|| !embeddedManifest.checksums().containsKey(MpoDependencyLags.ENTRY)))
			throw new IOException("Embedded MPOF 2.x is missing its exact dependency lag entry");
		MpoManifest.validateArchiveChecksums(embeddedManifest, mimetype, meta, settings, history, layout, visibility, draftCcpm,
				operations, draftOperations, taskIdentities, projectXml, extensions.entries);
		if (settings != null && draftCcpm != null) throw new IOException("Embedded MPOF has both current and draft CCPM settings");
		if (operations != null && draftOperations != null) throw new IOException("Embedded MPOF has both current and draft operations");
		if (history != null) MpoFileImporter.validateCcpmHistory(history);
		if (operations != null) MpoFileImporter.readBoundedOperationLog(operations, false);
		else if (draftOperations != null) MpoFileImporter.readBoundedOperationLog(draftOperations, true);
		try {
			MpoFileImporter.secureDocumentBuilderFactory().newDocumentBuilder().parse(new ByteArrayInputStream(projectXml));
		} catch (Exception invalidXml) {
			throw new IOException("Embedded MPOF project payload is not valid XML", invalidXml);
		}
		return MpoFormatVersion.parse(embeddedManifest.formatVersion());
	}
	static void restoreEmbeddedProjectReferences(Project master, ManifestData manifest,
			java.util.Map<String, byte[]> entries, java.util.Map<String, SubProj.LoadStatus> failures) throws IOException {
		if (manifest.embeddedProjects().isEmpty())
			return;
		MpoExtractionSession session = MpoExtractionSession.open(MpoFileImporter.extractionWorkspaceRoot == null
				? MpoExtractionSession.defaultWorkspaceRoot() : MpoFileImporter.extractionWorkspaceRoot);
		try {
		java.util.Map<String, String> extractedBySource = new java.util.LinkedHashMap<String, String>();
		for (EmbeddedProjectReference reference : manifest.embeddedProjects()) {
			if (failures.containsKey(reference.sourcePath()))
				continue;
			byte[] contents = entries.remove(reference.entryName());
			if (contents == null)
				throw new IOException("Missing embedded MPOF entry: " + reference.entryName());
			Path target = session.extract(reference.entryName(), contents);
			extractedBySource.put(reference.sourcePath(), target.toString());
		}
		// Embedded projects can themselves contain cross-project task placeholders
		// or shared-pool references.  Rewrite those references to the extracted
		// archive members before a child is opened, otherwise moving a complete
		// MPO bundle still leaves its internal links pointing at the old machine.
		java.util.Map<String, Long> embeddedProjectIdsBySource = new java.util.LinkedHashMap<String, Long>();
		java.util.Map<String, String> embeddedReferenceIdsBySource = new java.util.LinkedHashMap<String, String>();
		for (EmbeddedProjectReference embedded : manifest.embeddedProjects())
			if (embedded.referenceId() != null && !embedded.referenceId().isBlank())
				embeddedReferenceIdsBySource.put(embedded.sourcePath(), embedded.referenceId());
		for (java.util.Map.Entry<String, String> extracted : extractedBySource.entrySet())
			embeddedProjectIdsBySource.put(extracted.getKey(),
					rewriteExtractedProjectReferences(Path.of(extracted.getValue()), extractedBySource));
		// The master snapshot also contains external-task placeholders.  Those
		// references do not belong to an embedded child archive, so rewrite them
		// on the already-loaded master model as well.
		for (java.util.Iterator<?> tasks = master.getTaskOutlineIterator(); tasks.hasNext();) {
			Object value = tasks.next();
			if (!(value instanceof Task task) || task.getExternalProjectFile() == null)
				continue;
			for (java.util.Map.Entry<String, String> extracted : extractedBySource.entrySet())
				if (sameCanonicalPath(task.getExternalProjectFile(), extracted.getKey())) {
					task.setExternalProjectFile(extracted.getValue());
					break;
				}
		}
		for (java.util.Iterator<?> tasks = master.getTaskOutlineIterator(); tasks.hasNext();) {
			Object value = tasks.next();
			if (!(value instanceof DefaultSubProj reference))
				continue;
			SubProj.LoadStatus failure = embeddedFailureFor(reference.getSubprojectFile(), failures);
			if (failure != null) {
				reference.setLoadStatus(failure);
				continue;
			}
			for (java.util.Map.Entry<String, String> extracted : extractedBySource.entrySet()) {
				if (sameCanonicalPath(reference.getSubprojectFile(), extracted.getKey())) {
					reference.setSubprojectFile(extracted.getValue());
					String referenceId = embeddedReferenceIdsBySource.get(extracted.getKey());
					if (referenceId != null) reference.setReferenceId(referenceId);
					Long subprojectId = embeddedProjectIdsBySource.get(extracted.getKey());
					if (subprojectId != null && subprojectId.longValue() > 0L)
						reference.setSubprojectUniqueId(subprojectId.longValue());
					break;
				}
			}
		}
		for (java.util.Map.Entry<String, String> extracted : extractedBySource.entrySet()) {
			if (sameCanonicalPath(manifest.sharedResourcePoolPath(), extracted.getKey())) {
				master.setSharedResourcePoolFile(extracted.getValue());
				break;
			}
		}
		if (extractedBySource.isEmpty()) {
			session.close();
		} else {
			MpoExtractionOwnershipRegistry.attach(master, session);
			session = null;
		}
		} finally {
			if (session != null)
				session.close();
		}
	}
	static long rewriteExtractedProjectReferences(Path extractedFile,
			java.util.Map<String, String> extractedBySource) throws IOException {
		java.util.Map<String, byte[]> entries = new java.util.LinkedHashMap<String, byte[]>();
		int[] totalBytes = new int[1];
		int entryCount = 0;
		try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(extractedFile), StandardCharsets.UTF_8)) {
			ZipEntry entry;
			while ((entry = zip.getNextEntry()) != null) {
				if (++entryCount > MpoArchiveBudgetValidator.DEFAULT_BUDGET.maxEntries())
					throw new IOException("Embedded project exceeds " + MpoArchiveBudgetValidator.DEFAULT_BUDGET.maxEntries() + " entries");
				MpoArchiveBudgetValidator.validateEntryName(entry.getName(), MpoArchiveBudgetValidator.DEFAULT_BUDGET);
				if (entry.isDirectory()) continue;
				if (entries.put(entry.getName(), MpoFileImporter.readEntry(zip, totalBytes)) != null)
					throw new IOException("Embedded project has duplicate entry: " + entry.getName());
			}
		}
		byte[] projectXml = entries.get(MpoFileImporter.PROJECT_ENTRY);
		byte[] manifestXml = entries.get(MpoFileImporter.MANIFEST_ENTRY);
		if (projectXml == null || manifestXml == null)
			throw new IOException("Embedded project is not an MPOF archive: " + extractedFile.getFileName());
		ManifestData originalManifest = MpoManifest.readManifest(manifestXml, projectXml);
		byte[] rewrittenProject;
		try {
			rewrittenProject = rewriteEmbeddedXml(projectXml, extractedBySource);
		} catch (java.io.UncheckedIOException failure) {
			throw failure.getCause();
		}
		org.w3c.dom.Document manifestDocument = MpoXmlRewriter.parse(manifestXml);
		boolean manifestChanged = MpoXmlRewriter.rewritePaths(manifestDocument, extractedBySource);
		if (java.util.Arrays.equals(projectXml, rewrittenProject) && !manifestChanged)
			return originalManifest.projectUniqueId() == null ? 0L : originalManifest.projectUniqueId().longValue();
		// A master archive owns the canonical extracted copy of every linked
		// project.  Do not leave nested embedded copies inside a child archive:
		// reopening that child would extract a second copy and its links would no
		// longer point at the master's shared project instance.
		java.util.Set<String> nestedEntries = new java.util.HashSet<String>();
		for (EmbeddedProjectReference nested : originalManifest.embeddedProjects()) {
			entries.remove(nested.entryName());
			nestedEntries.add(nested.entryName());
		}
		// New MPOF manifests also checksum every payload entry.  Keep the
		// content.xml checksum in sync after portable path rewriting.
		String rewrittenProjectSha = MpoFileImporter.sha256(rewrittenProject);
		// The saved dates of external predecessors are keyed by the same reference as the links (#3345).
		byte[] rewrittenDates = MpoExternalPredecessors.rewriteDates(entries.get(MpoExternalPredecessors.DATES_ENTRY), extractedBySource);
		org.w3c.dom.Element manifestRoot = manifestDocument.getDocumentElement();
		java.util.List<org.w3c.dom.Element> nestedElements = new java.util.ArrayList<org.w3c.dom.Element>();
		for (org.w3c.dom.Node node = manifestRoot.getFirstChild(); node != null; node = node.getNextSibling()) {
			if (!(node instanceof org.w3c.dom.Element child)) continue;
			if ("embeddedProject".equals(child.getTagName()) && nestedEntries.contains(child.getAttribute("entry"))
				|| "entry".equals(child.getTagName()) && nestedEntries.contains(child.getAttribute("path")))
				nestedElements.add(child);
		}
		for (org.w3c.dom.Element nested : nestedElements) MpoXmlRewriter.removeWithIndentation(nested);
		manifestRoot.setAttribute("projectSha256", rewrittenProjectSha);
		for (org.w3c.dom.Node child = manifestRoot.getFirstChild(); child != null; child = child.getNextSibling()) {
			if (!(child instanceof org.w3c.dom.Element entry) || !"entry".equals(entry.getTagName()) || !entry.hasAttribute("sha256"))
				continue;
			if (MpoFileImporter.PROJECT_ENTRY.equals(entry.getAttribute("path")))
				entry.setAttribute("sha256", rewrittenProjectSha);
			else if (rewrittenDates != null && MpoExternalPredecessors.DATES_ENTRY.equals(entry.getAttribute("path")))
				entry.setAttribute("sha256", MpoFileImporter.sha256(rewrittenDates));
		}
		byte[] rewrittenManifest = MpoXmlRewriter.serialize(manifestDocument);
		entries.put(MpoFileImporter.PROJECT_ENTRY, rewrittenProject);
		entries.put(MpoFileImporter.MANIFEST_ENTRY, rewrittenManifest);
		if (rewrittenDates != null) entries.put(MpoExternalPredecessors.DATES_ENTRY, rewrittenDates);
		Path temporary = Files.createTempFile(extractedFile.getParent(), extractedFile.getFileName().toString(), ".tmp");
		boolean moved = false;
		try {
			try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(temporary, StandardOpenOption.TRUNCATE_EXISTING), StandardCharsets.UTF_8)) {
				for (java.util.Map.Entry<String, byte[]> entry : entries.entrySet())
					MpoFileImporter.writeEntry(zip, entry.getKey(), entry.getValue());
			}
			SafeFileReplace.replaceDurably(temporary, extractedFile, true);
			moved = true;
		} finally {
			if (!moved) TemporaryCleanupQueue.deleteOrEnqueue(temporary);
		}
		return originalManifest.projectUniqueId() == null ? 0L : originalManifest.projectUniqueId().longValue();
	}
	/**
	 * Rewrites the original path of every extracted project in the text and attribute values of an XML part.
	 * Returns the input unchanged when nothing matches; otherwise the re-serialized document.
	 */
	static byte[] rewriteEmbeddedXml(byte[] xml, java.util.Map<String, String> extractedBySource) {
		try {
			org.w3c.dom.Document document = MpoXmlRewriter.parse(xml);
			return MpoXmlRewriter.rewritePaths(document, extractedBySource) ? MpoXmlRewriter.serialize(document) : xml;
		} catch (IOException failure) {
			throw new java.io.UncheckedIOException(failure);
		}
	}
	static SubProj.LoadStatus embeddedFailureFor(String sourcePath,
			java.util.Map<String, SubProj.LoadStatus> failures) {
		for (java.util.Map.Entry<String, SubProj.LoadStatus> entry : failures.entrySet())
			if (sameCanonicalPath(sourcePath, entry.getKey()))
				return entry.getValue();
		return null;
	}
	static boolean sameCanonicalPath(String first, String second) {
		if (first == null || second == null)
			return false;
		File left = new File(first), right = new File(second);
		// The literal captured key remains valid even if its backing file is
		// gone; canonical lookup is the fallback for existing aliases or 8.3 names.
		if (left.equals(right)) return true;
		try {
			return left.getCanonicalFile().equals(right.getCanonicalFile());
		} catch (IOException exception) {
			return left.getAbsoluteFile().equals(right.getAbsoluteFile());
		}
	}
	static void validateEmbeddedEntryName(String name) throws IOException {
		MpoFileImporter.validateExtensionName(name);
		if (!name.startsWith(MpoFileImporter.EMBEDDED_PROJECT_PREFIX) || name.length() <= MpoFileImporter.EMBEDDED_PROJECT_PREFIX.length())
			throw new IOException("Invalid MPOF embedded project entry");
	}
}

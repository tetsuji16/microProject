/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.model.task.ProgressLineSettings;
import com.microproject.model.task.Project;
import com.microproject.model.task.SubProj;
import com.microproject.model.assignment.Assignment;

/**
	* Reads, writes and validates the MPOF v2.0 container manifest, its meta and
	* settings documents, the archive checksums and the legacy metadata migrations.
	*/
final class MpoManifest {

	private MpoManifest() {
	}

	static String manifestFor(byte[] projectXml) {
		return manifestFor(projectXml, null, null);
	}

	static String manifestFor(byte[] projectXml, String documentId, Long projectUniqueId) {
		return manifestFor(projectXml, documentId, projectUniqueId, null, java.util.List.of());
	}

	static String manifestFor(byte[] projectXml, String documentId, Long projectUniqueId,
			String sharedResourcePoolPath, java.util.List<EmbeddedProject> embeddedProjects) {
		return manifestFor(projectXml, documentId, projectUniqueId, sharedResourcePoolPath, embeddedProjects, null);
	}

	static String manifestFor(byte[] projectXml, String documentId, Long projectUniqueId,
			String sharedResourcePoolPath, java.util.List<EmbeddedProject> embeddedProjects,
			java.util.Map<String, byte[]> archiveEntries) {
		return manifestFor(projectXml, documentId, projectUniqueId, sharedResourcePoolPath, embeddedProjects,
				archiveEntries, 0L);
	}

	static String manifestFor(byte[] projectXml, String documentId, Long projectUniqueId,
			String sharedResourcePoolPath, java.util.List<EmbeddedProject> embeddedProjects,
			java.util.Map<String, byte[]> archiveEntries, long sharedResourcePoolProjectId) {
		return manifestFor(projectXml, documentId, projectUniqueId, sharedResourcePoolPath, embeddedProjects,
				archiveEntries, sharedResourcePoolProjectId, 0L);
	}

	static String manifestFor(byte[] projectXml, String documentId, Long projectUniqueId,
			String sharedResourcePoolPath, java.util.List<EmbeddedProject> embeddedProjects,
			java.util.Map<String, byte[]> archiveEntries, long sharedResourcePoolProjectId, long statusDate) {
		return manifestFor(projectXml, documentId, projectUniqueId, sharedResourcePoolPath, embeddedProjects,
			archiveEntries, sharedResourcePoolProjectId, statusDate, MpoFormatVersion.forArchive(archiveEntries));
	}

	static String manifestFor(byte[] projectXml, String documentId, Long projectUniqueId,
			String sharedResourcePoolPath, java.util.List<EmbeddedProject> embeddedProjects,
			java.util.Map<String, byte[]> archiveEntries, long sharedResourcePoolProjectId, long statusDate,
			MpoFormatVersion formatVersion) {
		boolean hasEmbedded = embeddedProjects != null && !embeddedProjects.isEmpty();
		boolean hasArchiveChecksums = archiveEntries != null && !archiveEntries.isEmpty();
		return MpoXml.document(writer -> {
			if (hasEmbedded || hasArchiveChecksums) writer.writeStartElement("manifest");
			else writer.writeEmptyElement("manifest");
			writer.writeAttribute("format", "mpof");
			writer.writeAttribute("formatVersion", formatVersion.toString());
			writer.writeAttribute("projectEntry", MpoFileImporter.PROJECT_ENTRY);
			writer.writeAttribute("projectSha256", MpoFileImporter.sha256(projectXml));
			if (documentId != null) writer.writeAttribute("documentId", documentId);
			if (documentId != null && projectUniqueId != null) MpoXml.attribute(writer, "projectUniqueId", projectUniqueId.longValue());
			if (sharedResourcePoolPath != null && !sharedResourcePoolPath.isBlank())
				writer.writeAttribute("sharedResourcePoolPath", sharedResourcePoolPath);
			if (sharedResourcePoolProjectId != 0L) MpoXml.attribute(writer, "sharedResourcePoolProjectId", sharedResourcePoolProjectId);
			if (statusDate > 0L) MpoXml.attribute(writer, "statusDate", statusDate);
			if (!hasEmbedded && !hasArchiveChecksums) return;
			if (embeddedProjects != null) for (EmbeddedProject embedded : embeddedProjects) {
				writer.writeCharacters("\n  ");
				writer.writeEmptyElement("embeddedProject");
				writer.writeAttribute("entry", embedded.entryName());
				writer.writeAttribute("sourcePath", embedded.sourcePath());
				writer.writeAttribute("sha256", MpoFileImporter.sha256(embedded.contents()));
				if (embedded.referenceId() != null && !embedded.referenceId().isBlank())
					writer.writeAttribute("referenceId", embedded.referenceId());
			}
			if (archiveEntries != null) for (java.util.Map.Entry<String, byte[]> entry : archiveEntries.entrySet()) {
				if (MpoFileImporter.MANIFEST_ENTRY.equals(entry.getKey())) continue;
				writer.writeCharacters("\n  ");
				writer.writeEmptyElement("entry");
				writer.writeAttribute("path", entry.getKey());
				writer.writeAttribute("sha256", MpoFileImporter.sha256(entry.getValue()));
			}
			writer.writeCharacters("\n");
			writer.writeEndElement();
		});
	}
	static void requireReadableFormatVersion(String value) throws IOException {
		if (value == null || value.isBlank()) throw new IOException("MPOF manifest is missing formatVersion");
		MpoFormatVersion version = MpoFormatVersion.parse(value);
		if (!version.isReadableBy(MpoFormatVersion.CCPM_GENERATIONS)) {
			throw new IOException("Unsupported MPOF format version " + value + "; this build reads 1.x through CCPM generations 5.x");
		}
	}
	static void validateManifest(String manifest, byte[] projectXml) throws IOException {
		readManifest(manifest.getBytes(StandardCharsets.UTF_8), projectXml);
	}
	static ManifestData readManifest(byte[] manifestBytes, byte[] projectXml) throws IOException {
		String document = new String(manifestBytes, StandardCharsets.UTF_8).trim();
		if (document.startsWith("{")) return readDraftJsonManifest(document, projectXml);
		try {
			javax.xml.parsers.DocumentBuilderFactory factory = MpoFileImporter.secureDocumentBuilderFactory();
			org.w3c.dom.Element root = factory.newDocumentBuilder().parse(new ByteArrayInputStream(manifestBytes)).getDocumentElement();
			if (!"manifest".equals(root.getTagName()) || !MpoFileImporter.FORMAT_ID.equals(root.getAttribute("format")) || !MpoFileImporter.PROJECT_ENTRY.equals(root.getAttribute("projectEntry"))) throw new IOException("Unsupported or invalid MPOF manifest");
			String formatVersion = root.getAttribute("formatVersion");
			requireReadableFormatVersion(formatVersion);
			if (!MpoFileImporter.sha256(projectXml).equals(MpoFileImporter.requiredAttribute(root, "projectSha256"))) throw new IOException("content.xml checksum does not match its MPOF manifest");
			String documentId = root.getAttribute("documentId");
			Long projectUniqueId = root.hasAttribute("projectUniqueId") ? Long.valueOf(root.getAttribute("projectUniqueId")) : null;
			Long statusDate = root.hasAttribute("statusDate") ? Long.valueOf(root.getAttribute("statusDate")) : null;
			Project.validatePersistedStatusDate(statusDate == null ? 0L : statusDate.longValue());
			Long sharedResourcePoolProjectId = root.hasAttribute("sharedResourcePoolProjectId")
					? Long.valueOf(root.getAttribute("sharedResourcePoolProjectId")) : null;
			java.util.List<EmbeddedProjectReference> embeddedProjects = new java.util.ArrayList<EmbeddedProjectReference>();
			java.util.Map<String, String> checksums = new java.util.LinkedHashMap<>();
			org.w3c.dom.NodeList children = root.getChildNodes();
			for (int index = 0; index < children.getLength(); index++) {
				if (!(children.item(index) instanceof org.w3c.dom.Element child))
					continue;
				if ("embeddedProject".equals(child.getTagName())) {
					String entry = MpoFileImporter.requiredAttribute(child, "entry");
					MpoEmbeddedProjects.validateEmbeddedEntryName(entry);
					String checksum = MpoFileImporter.requiredAttribute(child, "sha256");
					if (!checksum.matches("[0-9a-fA-F]{64}")) throw new IOException("Invalid MPOF embedded project checksum");
					String referenceId = child.hasAttribute("referenceId") ? child.getAttribute("referenceId") : null;
					if (referenceId != null && !referenceId.isBlank()) java.util.UUID.fromString(referenceId);
					embeddedProjects.add(new EmbeddedProjectReference(MpoFileImporter.requiredAttribute(child, "sourcePath"), entry,
						checksum, referenceId));
				} else if ("entry".equals(child.getTagName())) {
					String path = MpoFileImporter.requiredAttribute(child, "path");
					if (MpoFileImporter.MANIFEST_ENTRY.equals(path) || checksums.put(path, MpoFileImporter.requiredAttribute(child, "sha256")) != null)
						throw new IOException("Duplicate MPOF checksum entry: " + path);
				} else throw new IOException("Unsupported MPOF manifest entry: " + child.getTagName());
			}
			requireProfile(formatVersion, checksums.containsKey(MpoFileImporter.HISTORICAL_FLAT_ENTRY));
			int major = MpoFormatVersion.parse(formatVersion).major();
			boolean hasManualMarker = checksums.containsKey(MpoFormatVersion.MANUAL_COST_ENTRY);
			if (major == MpoFormatVersion.MANUAL_ACTUAL_COSTS.major() && !hasManualMarker
					|| hasManualMarker && major < MpoFormatVersion.MANUAL_ACTUAL_COSTS.major())
				throw new IOException("MPOF manual actual costs profile requires a checksummed marker");
			boolean hasGenerations = checksums.containsKey(MpoFileImporter.CCPM_GENERATIONS_ENTRY);
			if (major == MpoFormatVersion.CCPM_GENERATIONS.major() && !hasGenerations && embeddedProjects.isEmpty())
				throw new IOException("MPOF 5.x requires a checksummed CCPM generations entry or a protected child project");
			if (major != MpoFormatVersion.CCPM_GENERATIONS.major() && hasGenerations)
				throw new IOException("MPOF CCPM generations entry requires format 5.x");
			String sharedResourcePoolPath = root.getAttribute("sharedResourcePoolPath");
			return new ManifestData(formatVersion, documentId.isBlank() ? null : documentId, projectUniqueId, statusDate,
				sharedResourcePoolProjectId,
				sharedResourcePoolPath.isBlank() ? null : sharedResourcePoolPath, embeddedProjects, checksums);
		} catch (IOException exception) { throw exception; }
		catch (Exception exception) { throw new IOException("Invalid MPOF manifest", exception); }
	}
	static ManifestData readDraftJsonManifest(String manifest, byte[] projectXml) throws IOException {
		JsonNode root = MpoFileImporter.object(manifest, MpoFileImporter.MANIFEST_ENTRY);
		String format = root.path("format").isTextual() ? root.path("format").textValue() : null;
		if (!MpoFileImporter.FORMAT_ID.equals(format) || !MpoFileImporter.PROJECT_ENTRY.equals(MpoFileImporter.text(root, "projectEntry"))) throw new IOException("Unsupported or invalid draft MPOF manifest: format=" + format);
		String formatVersion = MpoFileImporter.text(root, "formatVersion");
		requireReadableFormatVersion(formatVersion);
		requireProfile(formatVersion, false); // Draft JSON has no entry checksums.
		if (MpoFormatVersion.parse(formatVersion).major() == MpoFormatVersion.MANUAL_ACTUAL_COSTS.major())
			throw new IOException("MPOF manual actual costs profile requires an XML manifest");
		if (MpoFormatVersion.parse(formatVersion).major() == MpoFormatVersion.CCPM_GENERATIONS.major())
			throw new IOException("MPOF CCPM generations profile requires an XML manifest");
		if (!MpoFileImporter.sha256(projectXml).equals(MpoFileImporter.text(root, "projectSha256"))) throw new IOException("content.xml checksum does not match its draft MPOF manifest");
		String documentId = root.path("documentId").isTextual() ? root.path("documentId").textValue() : null;
		Long projectUniqueId = root.path("projectUniqueId").canConvertToLong() ? Long.valueOf(root.path("projectUniqueId").longValue()) : null;
		return new ManifestData(formatVersion, documentId, projectUniqueId, null, null, null, java.util.List.of(), java.util.Map.of());
	}
	private static void requireProfile(String version, boolean hasHistoricalSource) throws IOException {
		int major = MpoFormatVersion.parse(version).major();
		if (major != MpoFormatVersion.MANUAL_ACTUAL_COSTS.major()
				&& major != MpoFormatVersion.CCPM_GENERATIONS.major()
				&& (major == MpoFormatVersion.HISTORICAL_FLAT.major()) != hasHistoricalSource)
			throw new IOException("Unsupported MPOF format version " + version
				+ " for this archive: only 3.x requires a checksummed historical flat source");
	}

	static void validateArchiveChecksums(ManifestData manifest, byte[] mimetype, byte[] meta,
			byte[] settings, byte[] history, byte[] layout, byte[] visibility, byte[] draftCcpm, byte[] operations,
			byte[] draftOperations, byte[] taskIdentities, byte[] projectXml,
			java.util.Map<String, byte[]> extensions) throws IOException {
		boolean historical = extensions.containsKey(MpoFileImporter.HISTORICAL_FLAT_ENTRY);
		MpoFormatVersion.validateManualMarker(manifest.formatVersion(), extensions);
		boolean hasManualEntry = extensions.containsKey(MpoFormatVersion.MANUAL_COST_ENTRY);
		boolean hasManualChecksum = manifest.checksums().containsKey(MpoFormatVersion.MANUAL_COST_ENTRY);
		if (hasManualEntry != hasManualChecksum)
			throw new IOException("MPOF manual actual costs marker must be checksummed");
		boolean hasGenerationEntry = extensions.containsKey(MpoFileImporter.CCPM_GENERATIONS_ENTRY);
		boolean hasGenerationChecksum = manifest.checksums().containsKey(MpoFileImporter.CCPM_GENERATIONS_ENTRY);
		int major = MpoFormatVersion.parse(manifest.formatVersion()).major();
		if (hasGenerationEntry != hasGenerationChecksum
				|| hasGenerationEntry && major != MpoFormatVersion.CCPM_GENERATIONS.major())
			throw new IOException("MPOF CCPM generations entry must be checksummed by format 5.x");
		if (major == MpoFormatVersion.CCPM_GENERATIONS.major() && !hasGenerationEntry && manifest.embeddedProjects().isEmpty())
			throw new IOException("MPOF 5.x requires a checksummed CCPM generations entry or a protected child project");
		if (historical && major >= MpoFormatVersion.MANUAL_ACTUAL_COSTS.major()
				&& !manifest.checksums().containsKey(MpoFileImporter.HISTORICAL_FLAT_ENTRY))
			throw new IOException("MPOF historical flat source requires a checksum");
		requireProfile(manifest.formatVersion(), historical);
		if (meta != null) {
			String metaVersion = validateMeta(meta);
			requireProfile(metaVersion, historical);
			if ((MpoFormatVersion.parse(metaVersion).major() == MpoFormatVersion.CCPM_GENERATIONS.major())
					!= (major == MpoFormatVersion.CCPM_GENERATIONS.major()))
				throw new IOException("MPOF manifest and metadata CCPM generation versions disagree");
			if ((MpoFormatVersion.parse(metaVersion).major() == MpoFormatVersion.MANUAL_ACTUAL_COSTS.major())
					!= (MpoFormatVersion.parse(manifest.formatVersion()).major() == MpoFormatVersion.MANUAL_ACTUAL_COSTS.major()))
				throw new IOException("MPOF manifest and metadata manual cost versions disagree");
		}
		if (manifest.checksums().isEmpty()) return; // Older MPOF versions only checksum content.xml and children.
		java.util.Map<String, byte[]> actual = new java.util.LinkedHashMap<>();
		if (mimetype != null) actual.put(MpoFileImporter.MIMETYPE_ENTRY, mimetype);
		if (meta != null) actual.put(MpoFileImporter.META_ENTRY, meta);
		if (settings != null) actual.put(MpoFileImporter.SETTINGS_ENTRY, settings);
		if (history != null) actual.put(MpoFileImporter.CCPM_HISTORY_ENTRY, history);
		if (layout != null) actual.put(MpoFileImporter.LAYOUT_ENTRY, layout);
		if (visibility != null) actual.put(MpoFileImporter.VISIBILITY_ENTRY, visibility);
		if (draftCcpm != null) actual.put(MpoFileImporter.DRAFT_CCPM_ENTRY, draftCcpm);
		if (operations != null) actual.put(MpoFileImporter.OPERATIONS_ENTRY, operations);
		if (draftOperations != null) actual.put(MpoFileImporter.DRAFT_OPERATIONS_ENTRY, draftOperations);
		if (taskIdentities != null) actual.put(MpoFileImporter.TASK_IDENTITIES_ENTRY, taskIdentities);
		actual.put(MpoFileImporter.PROJECT_ENTRY, projectXml);
		actual.putAll(extensions);
		for (java.util.Map.Entry<String, String> checksum : manifest.checksums().entrySet()) {
			// Embedded children are recoverable units: a bad child must be reported on
			// its SubProj reference while the valid siblings and master remain open.
			if (checksum.getKey().startsWith(MpoFileImporter.EMBEDDED_PROJECT_PREFIX)) continue;
			byte[] bytes = actual.get(checksum.getKey());
			if (bytes == null)
				throw new IOException("MPOF manifest checksum entry is missing from archive: " + checksum.getKey());
			if (!MpoFileImporter.sha256(bytes).equals(checksum.getValue()))
				throw new IOException("MPOF entry checksum does not match: " + checksum.getKey());
		}
	}
	static String metaXml() {
		return metaXml(MpoFormatVersion.forArchive(null));
	}
	static String metaXml(java.util.Map<String, byte[]> archiveEntries) {
		return metaXml(MpoFormatVersion.forArchive(archiveEntries));
	}
	static String metaXml(MpoFormatVersion formatVersion) {
		String version = com.microproject.util.VersionUtils.getVersion();
		return MpoXml.document(writer -> {
			writer.writeEmptyElement("meta");
			writer.writeAttribute("formatVersion", formatVersion.toString());
			writer.writeAttribute("generator", "microProject");
			writer.writeAttribute(MpoFileImporter.LEVELING_DELAY_UNIT_ATTRIBUTE, MpoFileImporter.LEVELING_DELAY_UNIT_MINUTES);
			writer.writeAttribute(MpoFileImporter.ASSIGNMENT_BASELINE_COST_UNIT_ATTRIBUTE, MpoFileImporter.ASSIGNMENT_BASELINE_COST_UNIT_HUNDREDTHS);
			if (version != null) writer.writeAttribute("applicationVersion", version);
		});
	}
	static boolean isLegacyMicroprojectAssignmentBaselineCost(byte[] xmlBytes) throws IOException {
		try {
			javax.xml.parsers.DocumentBuilderFactory factory = MpoFileImporter.secureDocumentBuilderFactory();
			org.w3c.dom.Element root = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xmlBytes)).getDocumentElement();
			return "microProject".equals(root.getAttribute("generator"))
				&& !MpoFileImporter.ASSIGNMENT_BASELINE_COST_UNIT_HUNDREDTHS.equals(
					root.getAttribute(MpoFileImporter.ASSIGNMENT_BASELINE_COST_UNIT_ATTRIBUTE));
		} catch (Exception exception) { throw new IOException("Invalid meta.xml", exception); }
	}
	static byte[] migrateLegacyAssignmentBaselineCosts(byte[] xmlBytes) throws IOException {
		String xml = new String(xmlBytes, StandardCharsets.UTF_8);
		Pattern assignment = Pattern.compile("(<Assignment(?:\\s[^>]*)?>)([\\s\\S]*?)(</Assignment>)");
		Matcher matcher = assignment.matcher(xml);
		StringBuilder migrated = new StringBuilder(xml.length());
		while (matcher.find()) {
			String assignmentBody = matcher.group(2);
			Pattern row = Pattern.compile("(<TimephasedData(?:\\s[^>]*)?>[\\s\\S]*?<Type>)(\\d+)(</Type>[\\s\\S]*?<Value>)([^<]+)(</Value>[\\s\\S]*?</TimephasedData>)");
			Matcher rows = row.matcher(assignmentBody);
			StringBuilder migratedRows = new StringBuilder(assignmentBody.length());
			while (rows.find()) {
				int type;
				try { type = Integer.parseInt(rows.group(2)); }
				catch (NumberFormatException exception) { throw new IOException("Invalid legacy assignment baseline cost type", exception); }
				boolean baselineCost = false;
				for (int slot = 0; slot <= 10; slot++)
					if (type == com.microproject.exchange.mpx.converter.MpxImportState
							.assignmentBaselineCostType(slot)) { baselineCost = true; break; }
				if (!baselineCost) continue;
				String value;
				try {
					value = new java.math.BigDecimal(rows.group(4)).multiply(java.math.BigDecimal.valueOf(100L))
						.stripTrailingZeros().toPlainString();
				} catch (NumberFormatException exception) {
					throw new IOException("Invalid legacy assignment baseline cost value", exception);
				}
				rows.appendReplacement(migratedRows, Matcher.quoteReplacement(rows.group(1) + rows.group(2)
					+ rows.group(3) + value + rows.group(5)));
			}
			rows.appendTail(migratedRows);
			matcher.appendReplacement(migrated, Matcher.quoteReplacement(matcher.group(1)
				+ migratedRows + matcher.group(3)));
		}
		matcher.appendTail(migrated);
		return migrated.toString().getBytes(StandardCharsets.UTF_8);
	}
	static boolean isLegacyMicroprojectLevelingDelay(byte[] xmlBytes) throws IOException {
		try {
			javax.xml.parsers.DocumentBuilderFactory factory = MpoFileImporter.secureDocumentBuilderFactory();
			org.w3c.dom.Element root = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xmlBytes)).getDocumentElement();
			return "microProject".equals(root.getAttribute("generator"))
				&& !MpoFileImporter.LEVELING_DELAY_UNIT_MINUTES.equals(root.getAttribute(MpoFileImporter.LEVELING_DELAY_UNIT_ATTRIBUTE));
		} catch (Exception exception) { throw new IOException("Invalid meta.xml", exception); }
	}
	static byte[] migrateLegacyLevelingDelays(byte[] xmlBytes) throws IOException {
		String xml = new String(xmlBytes, StandardCharsets.UTF_8);
		Matcher matcher = MpoFileImporter.LEVELING_DELAY.matcher(xml);
		StringBuilder migrated = new StringBuilder(xml.length());
		while (matcher.find()) {
			try {
				// MPXJ serializes a minute-format leveling delay in tenths of a
				// minute. Normalize both the value and its format rather than relying
				// on the stale format written by the legacy serializer.
				long serializedMinutes = Long.parseLong(matcher.group(1)) / 6000L;
				matcher.appendReplacement(migrated, Matcher.quoteReplacement("<LevelingDelay>" + serializedMinutes + "</LevelingDelay>"));
			} catch (NumberFormatException exception) {
				throw new IOException("Invalid legacy LevelingDelay", exception);
			}
		}
		matcher.appendTail(migrated);
		return MpoFileImporter.LEVELING_DELAY_FORMAT.matcher(migrated).replaceAll("<LevelingDelayFormat>" + MpoFileImporter.LEVELING_DELAY_FORMAT_MINUTES + "</LevelingDelayFormat>")
			.getBytes(StandardCharsets.UTF_8);
	}
	static String validateMeta(byte[] xmlBytes) throws IOException {
		try {
			javax.xml.parsers.DocumentBuilderFactory factory = MpoFileImporter.secureDocumentBuilderFactory();
			org.w3c.dom.Element root = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xmlBytes)).getDocumentElement();
			if (!"meta".equals(root.getTagName()) || root.getAttribute("generator").isBlank()) throw new IOException("Invalid meta.xml");
			requireReadableFormatVersion(root.getAttribute("formatVersion"));
			String baselineCostUnit = root.getAttribute(MpoFileImporter.ASSIGNMENT_BASELINE_COST_UNIT_ATTRIBUTE);
			if (!baselineCostUnit.isEmpty()
					&& !MpoFileImporter.ASSIGNMENT_BASELINE_COST_UNIT_HUNDREDTHS.equals(baselineCostUnit))
				throw new IOException("Unsupported MPO assignment baseline cost unit: " + baselineCostUnit);
			return root.getAttribute("formatVersion");
		} catch (IOException exception) { throw exception; }
		catch (Exception exception) { throw new IOException("Invalid meta.xml", exception); }
	}
	static String settingsXml(CriticalChainService.Settings settings, CriticalChainService.Baseline baseline, Project project) {
		return settingsXml(settings, baseline, project == null ? null : project.getProgressLineSettings(),
			project == null ? null : project.getGanttAnnotationState().current(), project != null && project.isNewTasksManual());
	}

	static String settingsXml(CriticalChainService.Settings settings, CriticalChainService.Baseline baseline,
			com.microproject.model.task.ProgressLineSettings progress, Project.GanttAnnotation annotation) {
		return settingsXml(settings, baseline, progress, annotation, false);
	}

	static String settingsXml(CriticalChainService.Settings settings, CriticalChainService.Baseline baseline,
			com.microproject.model.task.ProgressLineSettings progress, Project.GanttAnnotation annotation,
			boolean newTasksManual) {
		return MpoXml.document(writer -> {
			writer.writeStartElement("settings");
			writer.writeAttribute("schemaVersion", "1");
			if (newTasksManual) {
				// Absent means automatic, so files written before #1841 keep their behavior.
				writer.writeEmptyElement("newTasks");
				MpoXml.attribute(writer, "manual", true);
			}
			if (annotation != null) {
				writer.writeEmptyElement("ganttAnnotation");
				MpoXml.attribute(writer, "value", annotation);
			}
			if (progress != null) {
				writer.writeEmptyElement("progressLines");
				MpoXml.attribute(writer, "showCurrentLine", progress.showCurrentLine());
				MpoXml.attribute(writer, "referenceDate", progress.referenceDate());
				MpoXml.attribute(writer, "showRecurringLines", progress.showRecurringLines());
				MpoXml.attribute(writer, "recurringInterval", progress.recurringInterval());
				MpoXml.attribute(writer, "recurringIntervalUnit", progress.recurringIntervalUnit());
				if (progress.resumeMode() != null)
					MpoXml.attribute(writer, "resumeMode", progress.resumeMode());
			}
			if (settings != null) {
				writer.writeStartElement("ccpm");
				MpoXml.attribute(writer, "enabled", settings.isEnabled());
				MpoXml.attribute(writer, "bufferFraction", settings.getBufferFraction());
				MpoXml.attribute(writer, "levelingOrder", settings.getLevelingOrder());
				MpoXml.attribute(writer, "onlyWithinAvailableSlack", settings.isOnlyWithinAvailableSlack());
				MpoXml.attribute(writer, "allowTaskSplits", settings.isAllowTaskSplits());
				MpoXml.attribute(writer, "levelAssignments", settings.isLevelAssignments());
				MpoXml.attribute(writer, "includeProposedResources", settings.isIncludeProposedResources());
				MpoXml.attribute(writer, "levelManuallyScheduledTasks", settings.isLevelManuallyScheduledTasks());
				MpoXml.attribute(writer, "sensitivity", settings.getSensitivity());
				if (baseline != null) {
					MpoFileImporter.checkedBufferLengths(baseline);
					writer.writeStartElement("baseline");
					MpoXml.attribute(writer, "projectFinishMillis", baseline.projectFinishMillis());
					MpoXml.attribute(writer, "projectBufferMillis", baseline.projectBufferMillis());
					MpoXml.attribute(writer, "bufferFraction", baseline.bufferFraction());
					MpoXml.attribute(writer, "allResources", baseline.allResources());
					writeIds(writer, "criticalTaskIds", baseline.criticalTaskIds());
					writeTaskValues(writer, "feedingTaskStartMillis", baseline.feedingTaskStartMillis());
					writeTaskValues(writer, "feedingBufferMillis", baseline.feedingBufferMillis());
					writeIds(writer, "resourceIds", baseline.resourceIds());
					writer.writeEndElement();
				}
				writer.writeEndElement();
			}
			writer.writeEndElement();
		});
	}
	private static void writeIds(javax.xml.stream.XMLStreamWriter writer, String name, java.util.List<Long> ids)
			throws javax.xml.stream.XMLStreamException {
		writer.writeStartElement(name);
		for (Long id : ids) {
			writer.writeStartElement("id");
			writer.writeCharacters(String.valueOf(id));
			writer.writeEndElement();
		}
		writer.writeEndElement();
	}
	private static void writeTaskValues(javax.xml.stream.XMLStreamWriter writer, String name, java.util.Map<Long, Long> values)
			throws javax.xml.stream.XMLStreamException {
		writer.writeStartElement(name);
		for (java.util.Map.Entry<Long, Long> entry : values.entrySet()) {
			writer.writeStartElement("value");
			MpoXml.attribute(writer, "taskId", entry.getKey());
			writer.writeCharacters(String.valueOf(entry.getValue()));
			writer.writeEndElement();
		}
		writer.writeEndElement();
	}
	static void applySettings(CriticalChainService.Settings target, CriticalChainService.Settings settings) {
		target.setEnabled(settings.isEnabled());
		target.setBufferFraction(settings.getBufferFraction());
		target.setLevelingOrder(settings.getLevelingOrder());
		target.setOnlyWithinAvailableSlack(settings.isOnlyWithinAvailableSlack());
		target.setAllowTaskSplits(settings.isAllowTaskSplits());
		target.setLevelAssignments(settings.isLevelAssignments());
		target.setIncludeProposedResources(settings.isIncludeProposedResources());
		target.setLevelManuallyScheduledTasks(settings.isLevelManuallyScheduledTasks());
		target.setSensitivity(settings.getSensitivity());
	}
	private static org.w3c.dom.Element settingsRoot(byte[] xmlBytes)
			throws IOException, javax.xml.parsers.ParserConfigurationException, org.xml.sax.SAXException {
		var root = MpoFileImporter.secureDocumentBuilderFactory().newDocumentBuilder()
			.parse(new ByteArrayInputStream(xmlBytes)).getDocumentElement();
		if (!"settings".equals(root.getTagName()) || !"1".equals(root.getAttribute("schemaVersion")))
			throw new IOException("Unsupported settings.xml schemaVersion");
		return root;
	}

	record GanttSettings(Project.GanttAnnotation annotation, ProgressLineSettings progressLines) { }

	static GanttSettings readGanttSettings(byte[] xmlBytes) throws IOException {
		if (xmlBytes == null) return new GanttSettings(null, null);
		try {
			var root = settingsRoot(xmlBytes);
			return new GanttSettings(ganttAnnotation(root), progressLines(root));
		} catch (Exception exception) {
			throw new IOException("Invalid settings.xml", exception);
		}
	}

	private static Project.GanttAnnotation ganttAnnotation(org.w3c.dom.Element root) throws IOException {
		var nodes = root.getElementsByTagName("ganttAnnotation");
		if (nodes.getLength() > 1) throw new IOException("Duplicate ganttAnnotation setting");
		if (nodes.getLength() == 0) return null;
		var annotation = (org.w3c.dom.Element) nodes.item(0);
		if (annotation.getParentNode() != root) throw new IOException("Invalid ganttAnnotation parent");
		return Project.GanttAnnotation.valueOf(MpoFileImporter.requiredAttribute(annotation, "value"));
	}

	private static ProgressLineSettings progressLines(org.w3c.dom.Element root) throws IOException {
		var nodes = root.getElementsByTagName("progressLines");
		if (nodes.getLength() > 1) throw new IOException("Duplicate progressLines setting");
		if (nodes.getLength() == 0) return null;
		var progress = (org.w3c.dom.Element) nodes.item(0);
		return new ProgressLineSettings(
			Boolean.parseBoolean(MpoFileImporter.requiredAttribute(progress, "showCurrentLine")),
			ProgressLineSettings.ReferenceDate.valueOf(MpoFileImporter.requiredAttribute(progress, "referenceDate")),
			Boolean.parseBoolean(MpoFileImporter.requiredAttribute(progress, "showRecurringLines")),
			Integer.parseInt(MpoFileImporter.requiredAttribute(progress, "recurringInterval")),
			ProgressLineSettings.IntervalUnit.valueOf(MpoFileImporter.requiredAttribute(progress, "recurringIntervalUnit")),
			progress.hasAttribute("resumeMode")
				? ProgressLineSettings.ResumeMode.valueOf(progress.getAttribute("resumeMode")) : null);
	}

	private static boolean newTasksManual(org.w3c.dom.Element root) throws IOException {
		var nodes = root.getElementsByTagName("newTasks");
		if (nodes.getLength() > 1) throw new IOException("Duplicate newTasks setting");
		if (nodes.getLength() == 0) return false;
		return Boolean.parseBoolean(MpoFileImporter.requiredAttribute((org.w3c.dom.Element) nodes.item(0), "manual"));
	}

	static void restoreSettings(Project project, byte[] xmlBytes) throws IOException {
		try {
			org.w3c.dom.Element root = settingsRoot(xmlBytes);
			project.restoreGanttAnnotation(ganttAnnotation(root));
			project.restoreNewTasksManual(newTasksManual(root));
			var progress = progressLines(root);
			if (progress != null) project.setProgressLineSettings(progress);
			org.w3c.dom.NodeList nodes = root.getElementsByTagName("ccpm");
			if (nodes.getLength() == 0) return;
			org.w3c.dom.Element value = (org.w3c.dom.Element) nodes.item(0);
			CriticalChainService.Settings settings = new CriticalChainService.Settings();
			settings.setEnabled(Boolean.parseBoolean(MpoFileImporter.requiredAttribute(value, "enabled")));
			settings.setBufferFraction(Double.parseDouble(MpoFileImporter.requiredAttribute(value, "bufferFraction")));
			settings.setLevelingOrder(com.microproject.model.resource.ResourceLevelingService.Order.valueOf(MpoFileImporter.requiredAttribute(value, "levelingOrder")));
			settings.setOnlyWithinAvailableSlack(Boolean.parseBoolean(MpoFileImporter.requiredAttribute(value, "onlyWithinAvailableSlack")));
			settings.setAllowTaskSplits(Boolean.parseBoolean(MpoFileImporter.requiredAttribute(value, "allowTaskSplits")));
			settings.setLevelAssignments(value.hasAttribute("levelAssignments")
				? Boolean.parseBoolean(value.getAttribute("levelAssignments")) : true);
			settings.setIncludeProposedResources(value.hasAttribute("includeProposedResources")
				&& Boolean.parseBoolean(value.getAttribute("includeProposedResources")));
			settings.setLevelManuallyScheduledTasks(value.hasAttribute("levelManuallyScheduledTasks")
				&& Boolean.parseBoolean(value.getAttribute("levelManuallyScheduledTasks")));
			settings.setSensitivity(value.hasAttribute("sensitivity")
				? com.microproject.model.resource.ResourceLevelingService.Sensitivity.valueOf(value.getAttribute("sensitivity"))
				: com.microproject.model.resource.ResourceLevelingService.Sensitivity.DAY);
			CriticalChainService service = new CriticalChainService();
			applySettings(service.settings(project), settings);
			org.w3c.dom.NodeList baselines = value.getElementsByTagName("baseline");
			if (baselines.getLength() > 0) {
				org.w3c.dom.Element baseline = (org.w3c.dom.Element) baselines.item(0);
				// Only the ids under criticalTaskIds: the resource scope uses the same element name.
				java.util.List<Long> critical = MpoFileImporter.xmlLongList(baseline, "criticalTaskIds");
				java.util.List<Long> resources = MpoFileImporter.xmlLongList(baseline, "resourceIds");
				boolean allResources = !baseline.hasAttribute("allResources") || Boolean.parseBoolean(MpoFileImporter.requiredAttribute(baseline, "allResources"));
				service.restoreBaseline(project, MpoFileImporter.checkedBufferLengths(new CriticalChainService.Baseline(
					Long.parseLong(MpoFileImporter.requiredAttribute(baseline, "projectFinishMillis")),
					Long.parseLong(MpoFileImporter.requiredAttribute(baseline, "projectBufferMillis")),
					Double.parseDouble(MpoFileImporter.requiredAttribute(baseline, "bufferFraction")), critical,
					MpoFileImporter.xmlLongMap(baseline, "feedingTaskStartMillis"),
					MpoFileImporter.xmlLongMap(baseline, "feedingBufferMillis"), allResources, resources)));
			}
		} catch (Exception exception) { throw new IOException("Invalid settings.xml", exception); }
	}
}

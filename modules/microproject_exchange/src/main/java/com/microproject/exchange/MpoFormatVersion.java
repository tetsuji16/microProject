/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;

/**
 * Central compatibility policy for the MPOF container version.
 *
 * <p>Minor revisions are additive and remain readable inside a major version.
 * A future incompatible revision adds its major version here, together with its
 * reader/migration, rather than scattering version checks through the importer.
 */
final class MpoFormatVersion {
	// Ordinary documents do not need the incompatible historical-assignments profile.
	static final MpoFormatVersion CURRENT = new MpoFormatVersion(2, 0);
	static final MpoFormatVersion HISTORICAL_FLAT = new MpoFormatVersion(3, 0);

	static final MpoFormatVersion MANUAL_ACTUAL_COSTS = new MpoFormatVersion(4, 0);
	static final MpoFormatVersion CCPM_GENERATIONS = new MpoFormatVersion(5, 0);
	static final String MANUAL_COST_ENTRY = "microproject/manual-actual-costs-v1";
	private static final byte[] MANUAL_COST_MARKER = "manual-actual-costs:1\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

	/** Recompute, rather than propagating a stale retained marker. */
	static MpoFormatVersion protectManualCosts(java.util.Map<String, byte[]> entries, byte[] projectXml,
			java.util.List<EmbeddedProject> embeddedProjects) throws IOException {
		boolean required = manualMode(projectXml);
		boolean generations = entries.containsKey(MpoFileImporter.CCPM_GENERATIONS_ENTRY);
		for (EmbeddedProject child : embeddedProjects) {
			// Existing bounded inspection reads only the actual embedded bytes, never
			// opens a path found in the child's XML, and does not recurse.
			var profile = MpoEmbeddedProjects.profile(child.contents());
			required |= profile.manualCosts();
			generations |= profile.generations();
		}
		entries.remove(MANUAL_COST_ENTRY);
		if (required) entries.put(MANUAL_COST_ENTRY, MANUAL_COST_MARKER.clone());
		return forArchive(entries, generations);
	}

	static boolean manualMode(byte[] projectXml) throws IOException {
		// The cost mode is a single project header field. Do not allocate another
		// DOM for a potentially large native project just to inspect this value.
		javax.xml.stream.XMLInputFactory factory = javax.xml.stream.XMLInputFactory.newFactory();
		factory.setProperty(javax.xml.stream.XMLInputFactory.SUPPORT_DTD, false);
		factory.setProperty(javax.xml.stream.XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
		try {
			var reader = factory.createXMLStreamReader(new java.io.ByteArrayInputStream(projectXml));
			try {
				int depth = 0;
				String namespace = null;
				Boolean result = null;
				while (reader.hasNext()) {
					int event = reader.next();
					if (event == javax.xml.stream.XMLStreamConstants.START_ELEMENT) {
						depth++;
						if (depth == 1) namespace = reader.getNamespaceURI();
						else if (depth == 2 && "EditableActualCosts".equals(reader.getLocalName())
								&& java.util.Objects.equals(namespace, reader.getNamespaceURI())) {
							if (result != null) throw new IOException("Duplicate EditableActualCosts value");
							String value = reader.getElementText().trim();
							depth--;
							if ("1".equals(value) || "true".equals(value)) result = Boolean.TRUE;
							else if ("0".equals(value) || "false".equals(value)) result = Boolean.FALSE;
							else throw new IOException("Invalid EditableActualCosts value");
						}
					} else if (event == javax.xml.stream.XMLStreamConstants.END_ELEMENT) depth--;
					else if (event == javax.xml.stream.XMLStreamConstants.DTD) throw new IOException("Invalid MPO project header");
				}
				return Boolean.TRUE.equals(result);
			} finally { reader.close(); }
		} catch (javax.xml.stream.XMLStreamException invalid) {
			throw new IOException("Invalid MPO project header", invalid);
		}
	}
	static void validateManualMarker(String version, java.util.Map<String, byte[]> entries) throws IOException {
		byte[] marker = entries.get(MANUAL_COST_ENTRY);
		int major = parse(version).major();
		boolean manualProfile = major == MANUAL_ACTUAL_COSTS.major();
		boolean markerAllowed = major == MANUAL_ACTUAL_COSTS.major() || major == CCPM_GENERATIONS.major();
		if (manualProfile && marker == null || marker != null && (!markerAllowed || !java.util.Arrays.equals(marker, MANUAL_COST_MARKER)))
			throw new IOException("Invalid MPOF manual actual costs capability marker");
	}

	static MpoFormatVersion forArchive(java.util.Map<String, byte[]> entries) {
		return forArchive(entries, entries != null && entries.containsKey(MpoFileImporter.CCPM_GENERATIONS_ENTRY));
	}

	static MpoFormatVersion forArchive(java.util.Map<String, byte[]> entries,
			java.util.List<EmbeddedProject> embeddedProjects) throws IOException {
		boolean generations = entries != null && entries.containsKey(MpoFileImporter.CCPM_GENERATIONS_ENTRY);
		if (!generations && embeddedProjects != null) {
			for (EmbeddedProject child : embeddedProjects) {
				if (MpoEmbeddedProjects.profile(child.contents()).generations()) {
					generations = true;
					break;
				}
			}
		}
		return forArchive(entries, generations);
	}

	private static MpoFormatVersion forArchive(java.util.Map<String, byte[]> entries, boolean generations) {
		if (generations) return CCPM_GENERATIONS;
		if (entries != null && entries.containsKey(MANUAL_COST_ENTRY)) return MANUAL_ACTUAL_COSTS;
		return entries != null && entries.containsKey(MpoFileImporter.HISTORICAL_FLAT_ENTRY)
			? HISTORICAL_FLAT : CURRENT;
	}
	private final int major;
	private final int minor;

	private MpoFormatVersion(int major, int minor) {
		this.major = major;
		this.minor = minor;
	}

	static MpoFormatVersion parse(String value) throws IOException {
		if (value == null || !value.matches("[0-9]{1,4}\\.[0-9]{1,4}"))
			throw new IOException("Invalid MPOF formatVersion: " + value);
		String[] parts = value.split("\\.", -1);
		return new MpoFormatVersion(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
	}

	boolean isReadableBy(MpoFormatVersion reader) {
		return major == reader.major || reader.major == 2 && major == 1
			|| reader.major == HISTORICAL_FLAT.major && (major == 1 || major == 2)
			|| reader.major == MANUAL_ACTUAL_COSTS.major && (major >= 1 && major <= 3)
			|| reader.major == CCPM_GENERATIONS.major && major >= 1 && major <= CCPM_GENERATIONS.major;
	}

	int major() { return major; }

	@Override public String toString() { return major + "." + minor; }
}

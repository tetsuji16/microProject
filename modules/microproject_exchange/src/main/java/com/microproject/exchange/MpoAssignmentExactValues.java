/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Assignment values that MSPDI rounds (units, work through the duration, delays) or has no element for
 * (request/demand type), issue #3224.  The cost rate table has its own MSPDI element.  The stored values
 * are applied without rescheduling, and only while the assignment in content.xml is still the one that was
 * saved, so that an edit made by another program wins.  No entry means an older file, which opens as before.
 */
final class MpoAssignmentExactValues {
	static final String ENTRY = "microproject/assignment-exact-values.json";
	/** A quarter of the size limit of one entry; the whole archive has a limit too. */
	private static final int MAX_BYTES = MpoFileImporter.MAX_ENTRY_BYTES / 4;
	/** The elements of an MSPDI assignment that the stored values are a more exact form of. */
	private static final List<String> PROJECTION = List.of("TaskUID", "ResourceUID", "Units", "Work", "ActualWork",
		"RemainingWork", "PercentWorkComplete", "Start", "Finish", "ActualStart", "ActualFinish", "Delay",
		"LevelingDelay", "WorkContour");
	// A versioned material projection keeps the existing v1 labor signature readable.
	// Older readers cannot apply material exact values to the old ordinary signature.
	private static final List<String> MATERIAL_PROJECTION = List.of("HasFixedRateUnits", "RateScale", "Stop");

	private record XmlProjection(String ordinary, String materialFields) {
		String forAssignment(Assignment assignment) {
			if (!assignment.getResource().isMaterial()) return ordinary;
			int unit = assignment.getRate().getTimeUnit();
			// Only the actual basis owns the exact rate and contour. A fixed quantity, or a
			// per-hour quantity, is independent of unrelated day/week/month settings.
			double factor = assignment.isTemporal() && unit != com.microproject.datatype.TimeUnit.PERCENT
				? com.microproject.datatype.Duration.timeUnitFactor(unit, assignment.getProject().getDurationDefaults()) : 1D;
			return "material/1|" + ordinary + materialFields + factor + "|";
		}
	}

	private MpoAssignmentExactValues() {
	}

	static byte[] capture(Project project, byte[] projectXml, Map<Assignment, Integer> serializedUids)
			throws IOException {
		Map<Long, XmlProjection> written = projections(projectXml);
		ObjectNode root = MpoFileImporter.JSON.createObjectNode();
		root.put("version", 1);
		var assignments = root.putArray("assignments");
		boolean contours = false;
		for (java.util.Iterator<?> tasks = MpoSidecarJson.writtenOutline(project); tasks.hasNext();) {
			if (!(tasks.next() instanceof NormalTask task)) continue;
			for (Object value : task.getAssignments()) {
				Assignment assignment = (Assignment) value;
				if (assignment.isDefault()) continue;
				Integer uid = serializedUids.get(assignment);
				XmlProjection projection = uid == null ? null : written.get(Long.valueOf(uid.intValue()));
				boolean materialContour = assignment.getResource().isMaterial() && assignment.getWorkContour().isPersonal();
				if (projection == null) {
					if (materialContour) throw new IOException("MPO cannot identify a material assignment contour");
					continue;
				}
				ObjectNode node = assignments.addObject();
				node.put("assignmentUid", uid.intValue());
				node.put("requestDemandType", assignment.getRequestDemandType());
				// Unknown work distributions have their own exact storage.
				if (assignment.getImportedAggregateWork() != null) {
					if (materialContour) throw new IOException("MPO cannot preserve both material contour and aggregate work");
					continue;
				}
				Assignment.StoredValues stored = assignment.storedValues();
				node.put("xml", projection.forAssignment(assignment));
				node.put("units", stored.units());
				node.put("duration", stored.duration());
				node.put("delay", stored.delay());
				node.put("levelingDelay", stored.levelingDelay());
				node.put("percentComplete", stored.percentComplete());
				// content.xml has no place for the personal contour of a material assignment.
				if (materialContour) {
					MpoBaselineProfilesJson.writeContour(node.putObject("contour"), assignment.storedWorkContour());
					contours = true;
				}
			}
		}
		// A project beyond the limits of the reader keeps the rounded values, so that it can always be reopened.
		if (assignments.isEmpty()) return null;
		byte[] bytes = assignments.size() > MpoFileImporter.MAX_RECORD_COUNT ? null : MpoFileImporter.jsonBytes(root);
		if (bytes != null && bytes.length <= MAX_BYTES) return bytes;
		// Rounded values can be left out; a contour cannot.
		if (contours) throw new IOException("MPO cannot hold the material assignment contours of so large a project");
		return null;
	}

	/** Exact assignment data is independent evidence and must agree with a repaired legacy moment. */
	static void validateLegacyMoments(java.util.Set<NormalTask> repaired, byte[] bytes) throws IOException {
		if (repaired.isEmpty() || bytes == null) return;
		var ids = new java.util.HashSet<Long>();
		for (NormalTask task : repaired)
			for (Object value : task.getAssignments())
				ids.add(((Assignment) value).getUniqueId());
		for (JsonNode node : MpoFileImporter.readTree(bytes).path("assignments")) {
			if (!ids.contains(node.path("assignmentUid").longValue())) continue;
			var saved = storedValues(node);
			if (saved.duration() != 0L || saved.percentComplete() != 0D
					|| saved.delay() != 0L || saved.levelingDelay() != 0L || node.has("contour"))
				throw new IOException("Conflicting exact values in repaired legacy zero-duration assignment");
		}
	}

	/** An older application keeps this entry without reading it, so unknown assignments are skipped. */
	static void restore(Project project, byte[] bytes, byte[] projectXml) throws IOException {
		if (bytes == null) return;
		JsonNode root = MpoFileImporter.readTree(bytes);
		JsonNode records = root.path("assignments");
		if (!root.path("version").isInt() || root.path("version").intValue() != 1 || !records.isArray()
				|| records.size() > MpoFileImporter.MAX_RECORD_COUNT) throw invalid();
		Map<Long, Assignment> assignments = new HashMap<>();
		for (java.util.Iterator<?> tasks = MpoSidecarJson.writtenOutline(project); tasks.hasNext();) {
			if (!(tasks.next() instanceof NormalTask task)) continue;
			for (Object value : task.getAssignments()) {
				Assignment assignment = (Assignment) value;
				if (!assignment.isDefault()) assignments.put(Long.valueOf(assignment.getUniqueId()), assignment);
			}
		}
		Map<Long, XmlProjection> current = projections(projectXml);
		java.util.HashSet<Long> seen = new java.util.HashSet<>();
		Project.DirtyState dirtyState = project.captureDirtyState();
		try {
			for (JsonNode node : records) {
				JsonNode uidNode = node.path("assignmentUid");
				JsonNode demand = node.path("requestDemandType");
				if (!uidNode.isIntegralNumber() || !demand.isInt()) throw invalid();
				Long uid = Long.valueOf(uidNode.longValue());
				if (!seen.add(uid)) throw invalid();
				Assignment assignment = assignments.get(uid);
				if (assignment == null) continue;
				boolean wasDirty = assignment.isDirty();
				if (assignment.getRequestDemandType() != demand.intValue())
					assignment.setRequestDemandType(demand.intValue());
				JsonNode projection = node.get("xml");
				XmlProjection expected = current.get(uid);
				if (projection != null && expected != null && projection.asString().equals(expected.forAssignment(assignment))) {
					JsonNode contour = node.get("contour");
					if (contour != null && assignment.getResource().isMaterial())
						assignment.restoreStoredWorkContour(MpoBaselineProfilesJson.readContour(contour));
					restoreValues(assignment, storedValues(node), expected.ordinary());
				}
				if (!wasDirty) assignment.setDirty(false);
			}
		} finally {
			project.restoreDirtyState(dirtyState);
		}
	}

	private static void restoreValues(Assignment assignment, Assignment.StoredValues saved, String projection) {
		Assignment.StoredValues loaded = assignment.storedValues();
		// Timephased rows carry the duration and the progress of their assignment themselves.
		if (assignment.hasImportedTimephasedWork())
			saved = new Assignment.StoredValues(saved.units(), loaded.duration(), saved.delay(), saved.levelingDelay(),
				loaded.percentComplete());
		long work = assignment.getWork(null);
		long actualWork = assignment.getActualWork(null);
		assignment.restoreStoredValues(saved);
		// The stored values can be on another basis than the work that content.xml carries, after timephased
		// rows were edited for instance.  Keep them only if they refine the work rather than change it.
		// Work rebuilt from the four-decimal Units of content.xml can be seconds away from the Work it states,
		// so the values that reproduce the stated Work are kept too (#3278).
		if (!(sameWork(work, assignment.getWork(null)) && sameWork(actualWork, assignment.getActualWork(null)))
				&& !(sameWork(written(projection, "Work"), assignment.getWork(null))
					&& sameWork(written(projection, "ActualWork"), assignment.getActualWork(null))))
			assignment.restoreStoredValues(loaded);
	}

	/** A work value of the projection; an absent one is no work. */
	private static long written(String projection, String name) {
		String value = projection.split("\\|", -1)[PROJECTION.indexOf(name)];
		return value.isEmpty() ? 0L : java.time.Duration.parse(value).toMillis();
	}

	/** Whether two amounts of work differ by no more than the rounding of the MSPDI values. */
	private static boolean sameWork(long first, long second) {
		long difference = Math.abs(com.microproject.datatype.Duration.millis(first)
			- com.microproject.datatype.Duration.millis(second));
		return difference <= 1_000L;
	}

	private static Assignment.StoredValues storedValues(JsonNode node) throws IOException {
		JsonNode units = node.path("units");
		JsonNode percent = node.path("percentComplete");
		if (!units.isNumber() || !Double.isFinite(units.doubleValue()) || units.doubleValue() < 0.0D
				|| !percent.isNumber() || !(percent.doubleValue() >= 0.0D && percent.doubleValue() <= 1.0D))
			throw invalid();
		for (String name : List.of("duration", "delay", "levelingDelay"))
			if (!node.path(name).isIntegralNumber() || !node.path(name).canConvertToLong()) throw invalid();
		return new Assignment.StoredValues(units.doubleValue(), node.path("duration").longValue(),
			node.path("delay").longValue(), node.path("levelingDelay").longValue(), percent.doubleValue());
	}

	/** Per assignment UID, the text of the {@link #PROJECTION} elements of content.xml. */
	private static Map<Long, XmlProjection> projections(byte[] projectXml) throws IOException {
		XMLInputFactory factory = XMLInputFactory.newFactory();
		factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
		factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
		Map<Long, XmlProjection> result = new HashMap<>();
		try {
			XMLStreamReader reader = factory.createXMLStreamReader(new ByteArrayInputStream(projectXml));
			try {
				// Depth: Project 1, Assignments 2, Assignment 3, its values 4; baselines lie deeper.
				int depth = 0;
				boolean inAssignments = false;
				Map<String, String> values = null;
				while (reader.hasNext()) {
					int event = reader.next();
					if (event == XMLStreamConstants.END_ELEMENT) {
						if (depth == 3 && values != null) {
							put(result, values);
							values = null;
						}
						depth--;
						continue;
					}
					if (event != XMLStreamConstants.START_ELEMENT) continue;
					depth++;
					String name = reader.getLocalName();
					if (depth == 2) inAssignments = "Assignments".equals(name);
					else if (depth == 3 && inAssignments && "Assignment".equals(name)) values = new HashMap<>();
					else if (depth == 4 && values != null && ("UID".equals(name) || PROJECTION.contains(name) || MATERIAL_PROJECTION.contains(name))) {
						values.put(name, reader.getElementText());
						depth--;
					}
				}
			} finally {
				reader.close();
			}
		} catch (XMLStreamException exception) {
			throw new IOException("Unable to read the assignments of content.xml", exception);
		}
		return result;
	}

	private static void put(Map<Long, XmlProjection> result, Map<String, String> values) throws IOException {
		StringBuilder text = new StringBuilder();
		for (String name : PROJECTION) text.append(values.getOrDefault(name, "")).append('|');
		String ordinary = text.toString();
		StringBuilder material = new StringBuilder();
		for (String name : MATERIAL_PROJECTION) material.append(values.getOrDefault(name, "")).append('|');
		try {
			result.put(Long.valueOf(values.getOrDefault("UID", "").trim()), new XmlProjection(ordinary, material.toString()));
		} catch (NumberFormatException invalid) {
			throw new IOException("Invalid MSPDI assignment identity", invalid);
		}
	}

	private static IOException invalid() {
		return new IOException("Invalid MPO exact assignment values");
	}
}

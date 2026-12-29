/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.exchange;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;
import com.microproject.model.task.Project;
import com.microproject.util.OpenProjectFileIdentity;

/** Optional native GMT-read model start, distinct from the interoperable task and project projections. */
final class MpoNativeOrigin {
	static final String ENTRY = "microproject/schedule-origin.json";
	private static final Set<String> BOUNDARY = Set.of("ScheduleFromStart", "StartDate", "FinishDate");
	private MpoNativeOrigin() { }

	static Long value(Project project) {
		Long input = project.getNativeScheduleInput();
		return input != null && project.isForward() && input == project.getStart() && input > 0L
			&& input <= 253402300799999L ? input : null;
	}
	// Evidence of authorship and permission to override the legacy lower bound
	// are different. A neutral document can acquire its first lead after reopen.
	private record Evidence(long input, boolean hasEarlierSuccessor, boolean hasEarlierAuthoredTask) { }

	private static Evidence evidence(Project project, byte[] xml) {
		Long input = value(project);
		if (input == null || xml.length > 1024 * 1024) return null;
		try {
			if (project.getContainingSubprojectTask() != null || project.isResourcePoolProject() || !project.getReferringSubprojectTasks().isEmpty()
				|| project.getSharedResourcePoolFile() != null || project.getSharedResourcePoolProjectId() != 0L
				|| !MpoEmbeddedProjects.embeddedSourcesFor(project).isEmpty() || input % 1000L != 0L
				|| project.getEffectiveWorkCalendar().adjustInsideCalendar(input, false) != input) return null;
			if (!("1:" + input).equals(rawBoundary(xml))) return null;
			Evidence ordinary = ordinaryEvidence(project, input);
			return ordinary != null ? ordinary : authoredEarlierEvidence(project, input, xml);
		} catch (RuntimeException unsupported) {
			return null; // optional evidence; ordinary save remains available
		}
	}
	private static Evidence ordinaryEvidence(Project project, long input) {
		boolean explainedEarlierTask = false;
		boolean otherLinks = false;
		for (var task : project.getTaskList()) {
			if (!(task instanceof com.microproject.model.task.NormalTask normal) || task.getOwningProject() != project
				|| task.getUniqueId() <= 0 || task.isExternal() || task.isSubproject() || task.isSummary()
				|| task.isInactiveTask() || task.isManuallyScheduled() || task.getActualStart() != 0
				|| task.getConstraintType() != com.microproject.schedule.ConstraintType.ASAP || task.getConstraintDate() != 0
				|| normal.isDurationPinnedByScheduleEdit() || !normal.getTaskSplitIntervals().isEmpty()
				|| task.getEffectiveWorkCalendar() != project.getEffectiveWorkCalendar() || (!normal.getAssignments().isEmpty() && normal.hasRealAssignments())) return null;
			for (Object o : task.getSuccessorList())
				if (!(o instanceof com.microproject.model.dependency.Dependency d) || d.isCrossProject()
					|| !(d.getSuccessor() instanceof com.microproject.model.task.Task next) || next.getOwningProject() != project) return null;
			if (task.getStart() >= input) {
				if (!task.getPredecessorList().isEmpty()) otherLinks = true;
			} else {
				if (!MpoFileImporter.isOrdinaryLead(project, task, input)) return null;
				explainedEarlierTask = true;
			}
		}
		// Keep the narrow active gate: no unrelated predecessor links
		// when an earlier task would otherwise alter the project start.
		if (explainedEarlierTask && otherLinks) return null;
		return new Evidence(input, explainedEarlierTask, false);
	}

	/**
	 * A separate, narrow declaration for an explicitly moved ordinary leaf,
	 * with only ordinary same-owner neutral peers and local zero-lag FS links.
	 * The negative-lead declaration above retains its original gate.
	 */
	private static Evidence authoredEarlierEvidence(Project project, long input, byte[] xml) {
		// A local task's negative model ID is not the positive UID written to native XML.
		// Require the actual export identity mapping before admitting that authored origin.
		if (project.getTaskList().stream().anyMatch(task -> task.getUniqueId() < 0L)
				&& !hasCompleteExportedTaskIdentities(project, xml)) return null;
		boolean earlier = false;
		boolean authored = false;
		boolean earlierActual = false;
		boolean expandedPeers = false;
		for (var task : project.getTaskList()) {
			if (!(task instanceof com.microproject.model.task.NormalTask normal) || task.getOwningProject() != project
				|| task.getUniqueId() == 0L || task.isExternal() || task.isSubproject() || task.isSummary()
				|| task.isInactiveTask() || task.isManuallyScheduled() || normal.isDurationPinnedByScheduleEdit()
				|| task.isMilestone() || normal.hasHistoricalFlatSchedule()
				|| com.microproject.datatype.Duration.millis(task.getLevelingDelay()) != 0L
				|| !normal.getTaskSplitIntervals().isEmpty() || task.getEffectiveWorkCalendar() != project.getEffectiveWorkCalendar()
				|| !ordinaryAuthoredLinks(project, task, input)) return null;
			if (!task.getPredecessorList().isEmpty() || !task.getSuccessorList().isEmpty()) expandedPeers = true;
			if (task.getStart() >= input) {
				if (task.getActualStart() != 0L) return null;
				if (task.getConstraintType() == com.microproject.schedule.ConstraintType.ASAP && task.getConstraintDate() == 0L) {
					if (!ordinaryNeutralAssignments(project, normal, input)) return null;
					if (normal.hasRealAssignments()) expandedPeers = true;
					continue;
				}
				if (normal.hasRealAssignments() || !task.getPredecessorList().isEmpty() || !task.getSuccessorList().isEmpty()) return null;
				// Recalculation may legitimately normalize a planned SNET row back to the project start.
				// Keep a passive declaration so a later explicit edit still has its authored anchor.
				if (task.getStart() != input || task.getConstraintTypeKind() != com.microproject.schedule.ConstraintType.Kind.SNET
					|| task.getConstraintDate() <= 0L || task.getConstraintDate() >= input) return null;
				authored = true;
				continue;
			}
			if (task.getStart() <= 0L || task.getStart() != task.getConstraintDate()) return null;
			if (task.getActualStart() == 0L) {
				if (task.getConstraintTypeKind() != com.microproject.schedule.ConstraintType.Kind.SNET
					|| normal.hasRealAssignments()) return null;
			} else {
				if (task.getActualStart() != task.getStart() || task.getConstraintTypeKind() != com.microproject.schedule.ConstraintType.Kind.SNLT
					|| !normal.hasRealAssignments() || normal.getAssignments().size() != 1
					|| !(normal.getAssignments().iterator().next() instanceof com.microproject.model.assignment.Assignment assignment)
					|| assignment.getTask() != task || assignment.getResource() == null || !assignment.getResource().isLabor()
					|| project.getResourcePool().getResourceList().stream().noneMatch(resource -> resource == assignment.getResource())
					|| assignment.hasHistoricalFlatWork() || assignment.getActualWork(null) <= 0L
					|| assignment.getActualStart() != task.getActualStart()) return null;
				earlierActual = true;
			}
			earlier = true;
			authored = true;
		}
		return authored && (!expandedPeers || earlierActual) ? new Evidence(input, false, earlier) : null;
	}

	private static boolean ordinaryNeutralAssignments(Project project, com.microproject.model.task.NormalTask task, long input) {
		if (!task.hasRealAssignments()) return true;
		for (Object candidate : task.getAssignments()) {
			if (!(candidate instanceof com.microproject.model.assignment.Assignment assignment)
					|| assignment.getTask() != task || assignment.getOwningProject() != project
					|| assignment.getResource() == null || !assignment.getResource().isLabor()
					|| project.getResourcePool().getResourceList().stream().noneMatch(resource -> resource == assignment.getResource())
					|| assignment.hasHistoricalFlatWork() || assignment.getActualStart() != 0L
					|| assignment.getActualFinish() != 0L || assignment.getActualWork(null) != 0L
					|| assignment.getRemainingWork(null) != assignment.getWork(null) || assignment.getDelay() != 0L
					|| assignment.getStart() < input) return false;
		}
		return true;
	}

	private static boolean ordinaryAuthoredLinks(Project project, com.microproject.model.task.Task task, long input) {
		for (Object candidate : task.getPredecessorList())
			if (!(candidate instanceof com.microproject.model.dependency.Dependency dependency)
					|| dependency.getSuccessor() != task || !ordinaryAuthoredLink(project, dependency, input)) return false;
		for (Object candidate : task.getSuccessorList())
			if (!(candidate instanceof com.microproject.model.dependency.Dependency dependency)
					|| dependency.getPredecessor() != task || !ordinaryAuthoredLink(project, dependency, input)) return false;
		return true;
	}

	private static boolean ordinaryAuthoredLink(Project project, com.microproject.model.dependency.Dependency dependency, long input) {
		// An ordinary FS successor at/after the authored boundary cannot account for an
		// earlier task. Every earlier row still has to prove its explicit input separately.
		return !dependency.isCrossProject()
				&& dependency.getDependencyKind() == com.microproject.model.dependency.DependencyType.Kind.FS
				&& dependency.getLag() == 0L
				&& dependency.getPredecessor() instanceof com.microproject.model.task.Task predecessor
				&& predecessor.getOwningProject() == project
				&& dependency.getSuccessor() instanceof com.microproject.model.task.Task successor
				&& successor.getOwningProject() == project && successor.getStart() >= input;
	}

	private static boolean hasCompleteExportedTaskIdentities(Project project, byte[] xml) {
		try {
			var identities = MpoSidecarJson.readTaskIdentities(
				MpoSidecarJson.taskIdentitiesFor(project, xml).getBytes(java.nio.charset.StandardCharsets.UTF_8));
			Set<Long> sourceIds = new java.util.HashSet<>(), exportedIds = new java.util.HashSet<>();
			for (var task : project.getTaskList()) {
				long id = task.getUniqueId();
				Long exported = identities.get(id);
				if (id == 0L || !sourceIds.add(id) || exported == null || exported <= 0L || !exportedIds.add(exported)) return false;
			}
			return true;
		} catch (IOException invalidMapping) {
			return false; // No optional override without a valid export identity receipt.
		}
	}

	static Long eligible(Project project, byte[] projection) {
		return override(evidence(project, projection));
	}
	private static Long override(Evidence declaration) {
		return declaration != null && (declaration.hasEarlierSuccessor() || declaration.hasEarlierAuthoredTask()) ? declaration.input() : null;
	}
	static Long activeInput(byte[] bytes) throws IOException {
		return override(readEvidence(bytes));
	}
	/** The normal XML path already chose the date. Do not move a task or an endpoint. */
	static void restoreDeclaration(Project project, byte[] bytes) throws IOException {
		Evidence declaration = readEvidence(bytes);
		if (declaration != null && override(declaration) == null && project.isForward()
				&& project.getStart() == declaration.input())
			project.recordNativeScheduleInput(declaration.input());
	}
	static byte[] encode(Project project, byte[] projection) throws IOException {
		return entry(evidence(project, projection), null);
	}
	/** Projection bytes include a serializer clock: bind only the final archive, never the live fingerprint. */
	static byte[] seal(byte[] bytes, byte[] projection) throws IOException {
		return entry(readEvidence(bytes), MpoFileImporter.sha256(projection));
	}
	private static byte[] entry(Evidence value, String projectionSha256) throws IOException {
		if (value == null) return null;
		var json = MpoFileImporter.JSON.createObjectNode();
		json.put("version", 1);
		json.put("forwardStartMillis", value.input());
		json.put("hasEarlierSuccessor", value.hasEarlierSuccessor());
		if (value.hasEarlierAuthoredTask()) json.put("hasEarlierAuthoredTask", true);
		// Older writers retain unknown extension bytes, even when rewriting the XML.
		// Bind the meaning of this native input to this snapshot, not its file name.
		if (projectionSha256 != null) json.put("projectionSha256", projectionSha256);
		return MpoFileImporter.jsonBytes(json);
	}
	static Long decode(byte[] bytes) throws IOException {
		Evidence declaration = readEvidence(bytes);
		return declaration == null ? null : declaration.input();
	}
	private static Evidence readEvidence(byte[] bytes) throws IOException {
		if (bytes == null) return null;
		var root = MpoFileImporter.readTree(bytes);
		if (root == null || !root.isObject() || !root.path("version").isInt() || root.path("version").intValue() != 1)
			throw new IOException("Invalid native schedule origin version");
		var value = root.path("forwardStartMillis");
		if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0
			|| value.longValue() > 253402300799999L) throw new IOException("Invalid native forward start");
		var earlier = root.path("hasEarlierSuccessor");
		if (!earlier.isBoolean()) throw new IOException("Invalid native origin use");
		var authored = root.get("hasEarlierAuthoredTask");
		if (authored != null && !authored.isBoolean()) throw new IOException("Invalid native authored task origin");
		boolean hasAuthoredEarlier = authored != null && authored.booleanValue();
		if (earlier.booleanValue() && hasAuthoredEarlier) throw new IOException("Conflicting native origin uses");
		return new Evidence(value.longValue(), earlier.booleanValue(), hasAuthoredEarlier);
	}

	static void discardStale(java.util.Map<String, byte[]> entries, ManifestData manifest, byte[] projection) throws IOException {
		byte[] bytes = entries.get(ENTRY);
		if (bytes == null) return;
		Long input = decode(bytes);
		var stamp = MpoFileImporter.readTree(bytes).get("projectionSha256");
		if (stamp == null || !stamp.isTextual() || !stamp.textValue().matches("[0-9a-f]{64}"))
			throw new IOException("Invalid native schedule origin projection");
		// No trusted provenance after another writer changed the projection, or in
		// an old manifest without the new entry's checksum. Keep its legacy reader.
		if (!manifest.checksums().containsKey(ENTRY)
			|| !stamp.textValue().equals(manifest.checksums().get(MpoFileImporter.PROJECT_ENTRY))
			|| !("1:" + input).equals(rawBoundary(projection)))
			entries.remove(ENTRY);
	}

	// A recorded physical write is not a clean-save acknowledgement. An autosave to B
	// must not grant authority over a changed A; these origins belong to individual paths.
	private record Witness(Long marker, String rawBoundary, String links) {}
	private final Map<Path, Witness> written = new LinkedHashMap<>();
	/**
	 * Remember only the declared input, never a task-derived minimum. No second file read.
	 * The elements are at the start of the file, so its size does not matter; a limit would make the
	 * same document known or unknown depending on how compactly it was written (#3348).
	 */
	static String rawBoundary(byte[] xml) {
		if (xml == null) return null;
		try {
			XMLInputFactory factory = XMLInputFactory.newFactory();
			factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
			factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
			XMLStreamReader reader = factory.createXMLStreamReader(new ByteArrayInputStream(xml));
			try {
				return boundary(reader);
			} finally {
				reader.close();
			}
		} catch (Exception unsupported) { return null; }
	}

	private static String boundary(XMLStreamReader reader) throws Exception {
		reader.nextTag();
		String namespace = reader.getNamespaceURI();
		Map<String, String> values = new LinkedHashMap<>();
		int depth = 1;
		while (depth > 0) {
			int event = reader.next();
			if (event == XMLStreamConstants.END_ELEMENT) depth--;
			if (event != XMLStreamConstants.START_ELEMENT) continue;
			String name = reader.getLocalName();
			if (depth > 1 || !BOUNDARY.contains(name) || !Objects.equals(namespace, reader.getNamespaceURI())) {
				depth++;
				continue;
			}
			values.putIfAbsent(name, reader.getElementText());
			String mode = values.get("ScheduleFromStart");
			String date = values.get("0".equals(mode) ? "FinishDate" : "StartDate");
			if (mode != null && date != null) return mode + ":" + MspdiProjectBoundary.parseWallTime(date);
		}
		return null;
	}
	private Path first;
	private static final int MAX_PATHS = 8;
	static void remember(Project project, Path file, byte[] bytes, byte[] xml, String links) throws IOException {
		var verified = file == null ? null : OpenProjectFileIdentity.capture(file.toString());
		if (verified == null) return; // streams carry no authority over a named file
		Path key = verified.path();
		Witness value = new Witness(decode(bytes), rawBoundary(xml), links);
		var state = project.getOrCreateTransientDocumentState(MpoNativeOrigin.class, MpoNativeOrigin::new);
		synchronized (state) {
			if (state.first == null) state.first = key;
			state.written.remove(key);
			state.written.put(key, value);
			var identity = project.getOpenedFileIdentity();
			Path active = identity == null ? state.first : identity.path();
			// Repeated recovery snapshots must neither evict the active document's
			// receipt nor make bookkeeping grow throughout the life of the window.
			if (state.written.size() > MAX_PATHS)
				state.written.keySet().stream().filter(p -> !p.equals(active) && !p.equals(key)).findFirst()
					.ifPresent(state.written::remove);
		}
	}
	// Foreign link identities, like the raw project origin, belong to this physical file only.
	static boolean canWriteLinks(Project project, Path file, String local, String remote) {
		if (local != null && local.equals(remote)) return true;
		// A new resource pool has a model-only pool flag: its archive can report an empty
		// standalone projection. Never equate that scope change with any actual link.
		boolean linkedScope = local == null || remote == null;
		// A document opened from a linked file keeps its placeholders when it loses its last subproject or
		// shared pool, or gains one again (#3530). On either change it still finds its own file as it was before.
		if (linkedScope && (hasLinks(local) || hasLinks(remote)) && !MpoExternalPredecessors.openedFromLinkedFile(project))
			return false;
		var state = project.findTransientDocumentState(MpoNativeOrigin.class);
		var verified = OpenProjectFileIdentity.capture(file.toString());
		if (state == null || verified == null) return linkedScope && !hasLinks(remote);
		synchronized (state) {
			var receipt = state.written.get(verified.path());
			if (linkedScope && !hasLinks(remote)) return receipt == null || !hasLinks(receipt.links());
			return receipt != null && remote.equals(receipt.links());
		}
	}

	private static boolean hasLinks(String signature) {
		return signature != null && !signature.isEmpty();
	}

	static boolean canWrite(Project project, Path file, byte[] local, byte[] remote, String remoteBoundary) throws IOException {
		Long l = decode(local), r = decode(remote);
		var state = project.findTransientDocumentState(MpoNativeOrigin.class);
		var verified = OpenProjectFileIdentity.capture(file.toString());
		if (state != null && verified != null) synchronized (state) {
			Path path = verified.path();
			if (state.written.containsKey(path)) {
				Witness known = state.written.get(path);
				if (known.marker() != null && r == null) return false;
				// Without markers the XML boundary is the only evidence of a remote move.
				if (l == null && r == null) return Objects.equals(known.rawBoundary(), remoteBoundary);
				if (r == null)
					return known.rawBoundary() != null && known.rawBoundary().equals(remoteBoundary);
				return Objects.equals(known.marker(), r) || Objects.equals(l, r);
			}
		}
		return Objects.equals(l, r);
	}
}


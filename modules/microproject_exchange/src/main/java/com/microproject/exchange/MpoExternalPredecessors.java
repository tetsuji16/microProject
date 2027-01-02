/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.exchange;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.microproject.i18n.Messages;
import com.microproject.model.costing.ExpenseType;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory.SubprojectAdmission;
import com.microproject.model.task.Task;
import tools.jackson.databind.node.ObjectNode;

/** Native MSPDI materializes a foreign predecessor as a placeholder in the local outline.
 * Keep its imported reference, never synthesize a foreign row from the local display ID. */
public final class MpoExternalPredecessors {
	private record Reference(String file, int row, long projectId, String path, long uid, String name, int priority) {}
	private final Map<Task, Reference> references = new IdentityHashMap<>();
	/** True when the opened file was a master or used a shared resource pool (issue #3530). There a placeholder
	 * with data of its own is written as a row, where a standalone document refuses to save. */
	private final boolean linkedFile;
	/** Dates restored from {@link #DATES_ENTRY}; they pin a placeholder where the other document had its task. */
	private final Map<Task, long[]> pinned = new IdentityHashMap<>();
	/** Placeholders whose dates the opened file did not carry (issues #3345, #3529). */
	private final Set<Task> undated = Collections.newSetFromMap(new IdentityHashMap<>());

	/**
	 * Start and finish of each external predecessor when the document was saved (issue #2374).
	 * MSPDI carries only the link, so without this a reloaded placeholder starts at the project
	 * start and recalculation pulls a finish-to-start successor earlier. Keyed by the same
	 * {@code file\row} reference that the link carries. A link without saved dates, one that the entry leaves
	 * out or any link of an older file without the entry, is reported when the file is opened (#3345, #3529).
	 */
	static final String DATES_ENTRY = "microproject/external-predecessor-dates-v1.json";
	private static final int DATES_VERSION = 1;
	private static final int MAX_DATES_BYTES = 1024 * 1024;
	private static final int MAX_LISTED_LINKS = 10;

	private MpoExternalPredecessors(boolean linkedFile) {
		this.linkedFile = linkedFile;
	}

	/** LocalSession looks through wrapped serialization errors for actionable save guidance. */
	static final class Refusal extends IOException implements com.microproject.port.SaveFailureFeedback {
		private static final long serialVersionUID = 1L;
		private final String key;
		Refusal(String key) {
			super(key);
			this.key = key;
		}
		@Override public String userFacingMessage() { return com.microproject.i18n.Messages.getString(key); }
	}

	public static void remember(Project project, Task task, org.mpxj.Task source, String reference) {
		String file = source.getSubprojectFile();
		Integer row = source.getSubprojectTaskID();
		if (file == null || file.isBlank() || row == null || row <= 0
				|| !reference.equals(file + "\\" + row))
			throw new IllegalArgumentException("Ambiguous native external predecessor");
		project.getOrCreateTransientDocumentState(SubprojectAdmission.class, () -> MpoExternalPredecessors::preventsAttachment);
		remember(project, task, file, row, false);
	}

	/** Same for a master or a file that uses a shared resource pool. Such a file always opened with whatever its
	 * links say, so this does not refuse one. */
	public static void rememberLinked(Project project, Task task, org.mpxj.Task source, String reference) {
		String file = source.getSubprojectFile();
		Integer row = source.getSubprojectTaskID();
		if (file == null || file.isBlank() || row == null || row <= 0 || !reference.equals(referenceKey(file, row))) return;
		remember(project, task, file, row, true);
	}

	private static void remember(Project project, Task task, String file, int row, boolean linkedFile) {
		project.getOrCreateTransientDocumentState(MpoExternalPredecessors.class, () -> new MpoExternalPredecessors(linkedFile))
			.references.put(task, new Reference(file, row, task.getProjectId(), task.getExternalProjectFile(), task.getUniqueId(), task.getName(), task.getPriority()));
	}

	/** Null for a task that is written as a row of this document. */
	private Reference reference(Task task) throws IOException {
		var ref = references.get(task);
		if (ref == null || isUnchanged(task, ref)) return ref;
		// A linked file writes a placeholder that carries more than its link as an ordinary row, as it always did.
		if (linkedFile) return null;
		throw new Refusal("Message.saveExternalReference");
	}

	private boolean isUnchanged(Task task, Reference ref) {
		return task.isExternal() && task.isReadOnly() && !task.isWbsParent() && task.getPredecessorList().isEmpty()
			&& task instanceof NormalTask normal && !normal.hasRealAssignments() && !hasLocalData(normal, ref)
			&& !(task.getSuccessorList().isEmpty() && (hasOrphanData(normal) || linkedFile && hasOrphanAppearance(normal)))
			&& task.getUniqueId() == ref.uid() && task.getProjectId() == ref.projectId()
			// Opening a master moves the paths of its embedded projects to where they were extracted.
			&& (linkedFile || Objects.equals(task.getExternalProjectFile(), ref.path()));
	}

	/** True when saving writes this task as a link only, without a row of its own. */
	private boolean isWrittenAsLink(Task task) {
		Reference ref = references.get(task);
		return ref != null && (!linkedFile || isUnchanged(task, ref));
	}

	/** The project part of the link, following an embedded project to where it was extracted. */
	private static String currentFile(Task task, Reference ref) {
		String path = task.getExternalProjectFile();
		return path == null || path.isBlank() || path.equals(ref.path()) ? ref.file() : path;
	}

	/** Refuse a new desktop attachment before changing either project. A live cross-document
	 * edge can precede the first reload, so it may not have a synthetic row yet. */
	public static boolean preventsAttachment(Project project) {
		if (project == null) return false;
		var state = project.findTransientDocumentState(MpoExternalPredecessors.class);
		if (state != null && !state.linkedFile && project.getTaskList().stream().anyMatch(state.references::containsKey))
			return true;
		var session = project.getCollaborationSession();
		if (session == null || !session.isActiveBindingFor(project, project.getOpenedFileIdentity())
				|| !isStandalone(project)) return false;
		for (var task : project.getTaskList()) {
			for (var edge : task.getPredecessorList()) {
				var dependency = (com.microproject.model.dependency.Dependency) edge;
				if (dependency.getPredecessor() instanceof Task predecessor && predecessor.getOwningProject() != project)
					return true;
			}
		}
		return false;
	}

	public static MpoExternalPredecessors forSave(Project project) throws IOException {
		var state = project.findTransientDocumentState(MpoExternalPredecessors.class);
		if (state == null || state.linkedFile || isStandalone(project)) return state;
		// Never feed an already imported synthetic row into a different resolver or flatten it
		// as a local task, even when saving to a new path.
		if (project.getTaskList().stream().anyMatch(state.references::containsKey))
			throw new Refusal("Message.saveExternalScope");
		return null;
	}

	/** True when unresolved links of this document came from a file that was a master or used a shared pool. */
	static boolean openedFromLinkedFile(Project project) {
		var state = project.findTransientDocumentState(MpoExternalPredecessors.class);
		return state != null && state.linkedFile;
	}

	static boolean isStandalone(Project project) {
		// Ordinary File/Open also sets isMaster(); only actual linked context is ineligible.
		return !project.isOpenedAsSubproject() && project.getContainingSubprojectTask() == null
			&& !project.isResourcePoolProject()
			&& project.getReferringSubprojectTasks().isEmpty() && project.getSharedResourcePoolFile() == null
			&& project.getSharedResourcePoolProjectId() == 0L && project.getTaskList().stream().noneMatch(Task::isSubproject);
	}

	/** MPXJ generated this read-only row from a link, with no local XML record. Once detached,
	 * omit it only from the detached projection and only if nothing has been attached to it. */
	private static boolean hasOrphanData(NormalTask task) {
		Project p = task.getOwningProject();
		var drawings = p.findGanttDrawings();
		var positions = p.findTransientDocumentState(com.microproject.view.network.PertManualPositions.class);
		if (task.isHiddenTask() || task.isMarked() || task.isLevelingCanSplit() || task.isLevelAssignments()
				|| task.isIgnoreWarnings() || task.isRecurringTask() || task.getLevelingManualDateState() != null
				|| !task.getTaskSplitIntervals().isEmpty() || !task.getImportedTaskSplitIntervals().isEmpty()
				|| task.isDurationPinnedByScheduleEdit() || task.getActualStart() != 0 || task.getPercentComplete() != 0
				|| task.getActualWork(null) != 0 || !isPinnedSchedule(p, task) && (task.getConstraintType() != 0
					|| task.getConstraintDate() != 0 || task.getStart() != task.getEnd())
				|| drawings != null && drawings.getDrawings().stream().anyMatch(d -> d.anchorTaskUniqueId() == task.getUniqueId())
				|| positions != null && positions.getPositions().containsKey(task.getUniqueId())) return true;
		// Text styles still pass through the strict missing-identity check in perTaskOptionsJson.
		return false;
	}

	/** What the user gave this row that is saved by task identity, which a placeholder without a link does not get. */
	private static boolean hasOrphanAppearance(NormalTask task) {
		return MpoGanttBarFormats.hasFormat(task.getOwningProject().getGanttBarFormatOverrides().snapshot(), task.getUniqueId())
			|| !MpoTaskExtensionsJson.hasDefaultTextStyle(task) || task.getExpenseKind() != ExpenseType.Kind.NONE;
	}

	private static boolean hasLocalData(NormalTask task, Reference ref) {
		if (!Objects.equals(task.getName(), ref.name()) || task.getNotes() != null && !task.getNotes().isEmpty()
				|| task.getDeadline() != 0 || task.getFixedCost() != 0 || task.getLevelingDelay() != 0
				|| task.getPriority() != ref.priority() || task.isMarkTaskAsMilestone() || task.isIgnoreResourceCalendar())
			return true;
		// Whole-project baselining used to copy the read-only synthetic predecessor's
		// schedule into a local baseline. That residue does not turn this remembered
		// link into an authored task; all other local data checks still apply.
		var fields = task.getCustomFields();
		for (int i = 0; i < 30; i++) {
			if (fields.getCustomText(i) != null && !fields.getCustomText(i).isEmpty()) return true;
			if (i < 20 && (fields.getCustomFlag(i) || fields.getCustomNumber(i) != 0)) return true;
			if (i < 10 && (fields.getCustomCost(i) != 0 || fields.getCustomDate(i) != 0
				|| fields.getCustomDuration(i) != 0 || fields.getCustomStart(i) != 0 || fields.getCustomFinish(i) != 0))
				return true;
		}
		return false;
	}

	private static boolean isPinnedSchedule(Project project, NormalTask task) {
		var state = project.findTransientDocumentState(MpoExternalPredecessors.class);
		long[] dates = state == null ? null : state.pinned.get(task);
		return dates != null && task.getConstraintType() == 0 && task.getConstraintDate() == 0
			&& task.getStart() == dates[0] && task.getEnd() == dates[1];
	}

	private static String referenceKey(String file, long row) {
		return file + "\\" + row;
	}

	/** The reference the native writer emits for this predecessor, or null for a task of this document. */
	private static String referenceOf(Project project, MpoExternalPredecessors state, Task predecessor) {
		if (state != null) {
			Reference ref = state.references.get(predecessor);
			if (ref != null) return state.isWrittenAsLink(predecessor) ? referenceKey(currentFile(predecessor, ref), ref.row()) : null;
		}
		if (predecessor.getOwningProject() == project && !predecessor.isExternal()) return null;
		String file = predecessor.getExternalProjectFile();
		return referenceKey(file == null || file.isBlank() ? Long.toString(predecessor.getProjectId()) : file,
			(int) predecessor.getId());
	}

	/** Two open versions of one emitted reference must agree; a single date entry
	 * cannot represent a conflict. Do not choose a date by traversal order. */
	private static void rememberLiveDates(Map<String, long[]> dates, String key, Task predecessor) throws Refusal {
		long[] current = { predecessor.getStart(), predecessor.getEnd() };
		long[] previous = dates.putIfAbsent(key, current);
		if (previous != null && !java.util.Arrays.equals(previous, current))
			throw new Refusal("Message.saveExternalDatesConflict");
	}

	/** Null when the document has no link to another document. */
	static byte[] captureDates(Project project) throws IOException {
		var state = project.findTransientDocumentState(MpoExternalPredecessors.class);
		var dates = new java.util.TreeMap<String, long[]>();
		var liveDates = new HashMap<String, long[]>();
		var disagreements = new java.util.HashSet<String>();
		boolean incomplete = false;
		for (Task task : project.getTaskList()) {
			if (task.isExternal() || !MpoSidecarJson.isWritten(project, task)) continue;
			for (Object association : task.getPredecessorList()) {
				if (!(((com.microproject.model.dependency.Dependency) association).getPredecessor() instanceof Task predecessor))
					continue;
				String key = referenceOf(project, state, predecessor);
				if (key == null) continue;
				if (!predecessor.isExternal() && (state == null || !state.references.containsKey(predecessor)))
					rememberLiveDates(liveDates, key, predecessor);
				// The placeholder stands at the project start only because its dates are unknown. Writing
				// that down would turn the gap into dates that the next reader has to believe.
				if (state != null && state.undated.contains(predecessor)) incomplete = true;
				else {
					long[] current = { predecessor.getStart(), predecessor.getEnd() };
					long[] previous = dates.putIfAbsent(key, current);
					if (previous != null && !java.util.Arrays.equals(previous, current)) disagreements.add(key);
				}
			}
		}
		// Every live reference must agree with the snapshot which is about to
		// be written. This also covers capture routes with no loaded placeholders.
		for (var live : liveDates.entrySet())
			if (disagreements.contains(live.getKey()) || !java.util.Arrays.equals(live.getValue(), dates.get(live.getKey())))
				throw new Refusal("Message.saveExternalDatesConflict");
		if (dates.isEmpty() && !incomplete) return null;
		ObjectNode document = MpoFileImporter.JSON.createObjectNode();
		document.put("version", DATES_VERSION);
		var links = document.putArray("links");
		for (var entry : dates.entrySet()) {
			ObjectNode link = links.addObject();
			link.put("reference", entry.getKey());
			link.put("start", entry.getValue()[0]);
			link.put("finish", entry.getValue()[1]);
		}
		byte[] encoded = MpoFileImporter.jsonBytes(document);
		// The reader cannot restore dates beyond this same byte limit. Refuse
		// before publishing the archive rather than silently lose schedules.
		if (encoded.length > MAX_DATES_BYTES)
			throw new IOException("MPO external predecessor dates exceed " + MAX_DATES_BYTES + " bytes: " + encoded.length);
		return encoded;
	}

	/** Pins each placeholder read from this document's links to the dates saved with them. A document that
	 * was reopened before it was saved also keeps each placeholder in its task schedules, which fill a gap. */
	static void restoreDates(Project project, byte[] data, byte[] taskSchedules) throws IOException {
		var state = project.findTransientDocumentState(MpoExternalPredecessors.class);
		if (state == null) return;
		if (data == null) {
			// An older file: nobody wrote down where its predecessors were. Its task schedules hold the project
			// start that the older version put there, so they are not a source either (#3529).
			state.undated.addAll(state.references.keySet());
			state.warnAboutUndated(project);
			return;
		}
		// Going on without saved dates would silently reschedule the successors (#3345).
		if (data.length > MAX_DATES_BYTES) throw unreadableDates(null);
		var dates = new HashMap<String, long[]>();
		try {
			var root = MpoFileImporter.readTree(data);
			if (root == null || !root.isObject() || root.path("version").intValue() != DATES_VERSION
					|| !root.path("links").isArray()) throw unreadableDates(null);
			for (var link : root.path("links")) {
				if (!link.path("reference").isTextual() || !link.path("start").isIntegralNumber()
						|| !link.path("finish").isIntegralNumber()) throw unreadableDates(null);
				long start = link.path("start").longValue(), finish = link.path("finish").longValue();
				if (start <= 0) throw unreadableDates(null);
				if (finish < start) {
					if (!state.endsAtTheWorkingTimeBefore(link.path("reference").asText(), start, finish))
						throw unreadableDates(null);
					finish = start;
				}
				dates.put(link.path("reference").asText(), new long[] { start, finish });
			}
		} catch (IOException invalid) {
			throw unreadableDates(invalid);
		}
		Map<Long, long[]> scheduled = null;
		for (var entry : state.references.entrySet()) {
			long[] saved = dates.get(referenceKey(entry.getValue().file(), entry.getValue().row()));
			if (saved == null) {
				if (scheduled == null) scheduled = MpoTaskSchedulesJson.savedDates(taskSchedules);
				saved = scheduled.get(entry.getValue().uid());
			}
			if (saved == null) state.undated.add(entry.getKey());
			if (saved == null || !(entry.getKey() instanceof NormalTask placeholder)) continue;
			state.pin(placeholder, saved);
		}
		state.warnAboutUndated(project);
	}

	/**
	 * Earlier versions gave a task without duration that starts outside working hours a finish at the working time
	 * before it (#4270). The entry holds no duration, but there is no working time between two such dates.
	 */
	private boolean endsAtTheWorkingTimeBefore(String reference, long start, long finish) {
		for (var entry : references.entrySet())
			if (finish > 0 && reference.equals(referenceKey(entry.getValue().file(), entry.getValue().row())))
				return entry.getKey().getEffectiveWorkCalendar().compare(start, finish, false) == 0L;
		return false;
	}

	private void pin(NormalTask placeholder, long[] dates) {
		placeholder.setRawDuration(placeholder.getEffectiveWorkCalendar().compare(dates[1], dates[0], false));
		// The scheduler does not move an external task: place it where the other document had it.
		placeholder.getCurrentSchedule().setStart(dates[0]);
		placeholder.getCurrentSchedule().setEnd(dates[1]);
		pinned.put(placeholder, dates.clone());
		undated.remove(placeholder);
	}

	/**
	 * A link made to an opened project carries the dates that project has now. An older link to the same task still
	 * has a placeholder with the dates saved with it, and the dates entry holds one value per reference (#3567). Gives
	 * such a placeholder the newer dates and reschedules, so that what is saved agrees with them. Call on the model
	 * thread before saving.
	 */
	static void followNewerDates(Project project) throws IOException {
		var state = project.findTransientDocumentState(MpoExternalPredecessors.class);
		if (state == null) return;
		var newer = new HashMap<String, long[]>();
		var older = new HashMap<String, java.util.List<NormalTask>>();
		for (Task task : project.getTaskList()) {
			if (task.isExternal() || !MpoSidecarJson.isWritten(project, task)) continue;
			for (Object association : task.getPredecessorList()) {
				if (!(((Dependency) association).getPredecessor() instanceof Task predecessor)) continue;
				String key = referenceOf(project, state, predecessor);
				if (key == null) continue;
				if (state.references.containsKey(predecessor)) {
					if (predecessor instanceof NormalTask placeholder)
						older.computeIfAbsent(key, ignored -> new ArrayList<>()).add(placeholder);
				} else if (!predecessor.isExternal()) {
					rememberLiveDates(newer, key, predecessor);
				}
			}
		}
		boolean moved = false;
		for (var entry : older.entrySet()) {
			long[] dates = newer.get(entry.getKey());
			if (dates == null) continue;
			for (NormalTask placeholder : entry.getValue()) {
				if (placeholder.getStart() == dates[0] && placeholder.getEnd() == dates[1]
						&& !state.undated.contains(placeholder)) continue;
				state.pin(placeholder, dates);
				moved = true;
			}
		}
		if (moved) project.recalculate();
	}

	/** The file opens, but recalculation can move the successors of a predecessor without dates: name them. */
	private void warnAboutUndated(Project project) {
		if (undated.isEmpty()) return;
		var links = new ArrayList<String>();
		for (Task task : project.getTaskList()) {
			for (Object association : task.getPredecessorList()) {
				if (((Dependency) association).getPredecessor() instanceof Task predecessor && undated.contains(predecessor)) {
					Reference ref = references.get(predecessor);
					links.add(Messages.format("Message.externalDatesMissingLink",
						Objects.requireNonNullElse(task.getName(), ""), referenceKey(ref.file(), ref.row())));
				}
			}
		}
		if (links.isEmpty()) return;
		var message = new StringBuilder(Messages.format("Message.externalDatesMissing", links.size()));
		links.stream().limit(MAX_LISTED_LINKS).forEach(link -> message.append('\n').append(link));
		if (links.size() > MAX_LISTED_LINKS)
			message.append('\n').append(Messages.format("Message.assignmentsNotRestoredMore", links.size() - MAX_LISTED_LINKS));
		project.addLoadWarning(message.toString());
	}

	/** The dates entry of an extracted project, following its links to where the linked projects now are. */
	static byte[] rewriteDates(byte[] data, Map<String, String> extractedBySource) throws IOException {
		// An entry that restoreDates refuses stays as it is, so that it is still refused.
		if (data == null || data.length > MAX_DATES_BYTES) return data;
		tools.jackson.databind.JsonNode root;
		try {
			root = MpoFileImporter.readTree(data);
		} catch (IOException invalid) {
			return data;
		}
		if (!(root instanceof ObjectNode document)) return data;
		var rewriter = MpoXmlRewriter.referenceRewriter(extractedBySource);
		boolean changed = false;
		for (var link : document.path("links")) {
			if (!(link instanceof ObjectNode saved) || !saved.path("reference").isTextual()) continue;
			String reference = saved.path("reference").asText();
			String rewritten = rewriter.apply(reference);
			if (rewritten.equals(reference)) continue;
			saved.put("reference", rewritten);
			changed = true;
		}
		if (!changed) return data;
		byte[] encoded = MpoFileImporter.jsonBytes(document);
		// Longer paths must not turn a readable entry into a refused one; its links then count as undated.
		return encoded.length > MAX_DATES_BYTES ? data : encoded;
	}

	private static IOException unreadableDates(IOException cause) {
		return new IOException(com.microproject.i18n.Messages.getString("Message.openExternalDates"), cause);
	}

	/** True when nothing says where the other document had this predecessor; its position here is made up. */
	static boolean isUndated(Project project, Task task) {
		var state = project.findTransientDocumentState(MpoExternalPredecessors.class);
		return state != null && state.undated.contains(task) && state.isWrittenAsLink(task);
	}

	/** A baseline of a remembered synthetic row has no local record to attach to. */
	static boolean isLinkOnlyReference(Project project, Task task) {
		var state = project.findTransientDocumentState(MpoExternalPredecessors.class);
		return state != null && state.isWrittenAsLink(task);
	}

	static boolean isOrphan(Project project, Task task) {
		var state = project.findTransientDocumentState(MpoExternalPredecessors.class);
		return state != null && task.getSuccessorList().isEmpty() && state.isWrittenAsLink(task);
	}

	/** A reference is not a local resource-bearing task. MPXJ emits it on PredecessorLink only. */
	public boolean projectReference(Task task, org.mpxj.Task target) throws IOException {
		Reference ref = reference(task);
		if (ref == null) return false;
		target.setExternalTask(true);
		target.setSubprojectFile(currentFile(task, ref));
		target.setSubprojectTaskID(ref.row());
		return true;
	}

	static boolean isStandalone(ManifestData manifest) {
		return manifest.embeddedProjects().isEmpty() && manifest.sharedResourcePoolPath() == null
			&& manifest.sharedResourcePoolProjectId() == null;
	}

	static String signature(MpoCapture capture) throws IOException {
		var data = capture.metadata();
		if (!data.embeddedSources().isEmpty() || data.sharedResourcePoolFile() != null
				|| data.sharedResourcePoolProjectId() != 0L) return null;
		return signature(capture.serialized().xml());
	}

	/** Per-file receipt for a multiset of synthetic links. Subprojects and declared external rows
	 * have their own identity rules. A linked archive must never authorize a standalone edit. */
	static String signature(byte[] xml) throws IOException {
		// The native writer emits UTF-8, but a zero byte may indicate a UTF-16 import.
		String text = new String(xml, java.nio.charset.StandardCharsets.UTF_8);
		if (!text.contains("CrossProjectName") && text.indexOf('\0') < 0) return "";
		try {
			var edges = new ArrayList<String>();
			collect(MspdiProjectBoundary.parseSecureDocument(xml), edges, false);
			if (edges.isEmpty()) return "";
			edges.sort(null);
			return MpoFileImporter.sha256(String.join("\0", edges).getBytes(java.nio.charset.StandardCharsets.UTF_8));
		} catch (Exception invalid) {
			throw new IOException("Cannot verify native external predecessors", invalid);
		}
	}

	public static Map<Long, String> linkOnlyReferences(org.w3c.dom.Document xml) throws IOException {
		return collect(xml, null, false);
	}

	/** The same references in a master or a file with shared resources. Such a file always opened with
	 * whatever its links say, so an ambiguous one only leaves its placeholders without a reference. */
	public static Map<Long, String> linkedFileReferences(org.w3c.dom.Document xml) {
		try {
			return collect(xml, null, true);
		} catch (IOException | NumberFormatException ambiguous) {
			return Map.of();
		}
	}

	private static java.util.List<org.w3c.dom.Element> children(org.w3c.dom.Element parent, String name) {
		var result = new ArrayList<org.w3c.dom.Element>();
		for (var child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
			if (child instanceof org.w3c.dom.Element e && MspdiProjectBoundary.isNamedElement(e, name, parent.getNamespaceURI()))
				result.add(e);
		}
		return result;
	}

	private static String text(org.w3c.dom.Element e, String name) {
		return MspdiProjectBoundary.childText(e, name, e.getNamespaceURI());
	}

	private static boolean flag(org.w3c.dom.Element e, String name) {
		String value = text(e, name);
		return value != null && ("1".equals(value.trim()) || "true".equalsIgnoreCase(value.trim()));
	}

	/** Only Project/Tasks/Task/PredecessorLink participates. Ignore similarly named extension data.
	 * Inspect all declared rows before validating synthetic UIDs; never infer identity from a suffix. */
	private static Map<Long, String> collect(org.w3c.dom.Document xml, java.util.List<String> edges, boolean subprojects)
			throws IOException {
		var root = xml.getDocumentElement();
		if (!MspdiProjectBoundary.isNamedElement(root, "Project", root.getNamespaceURI())) return Map.of();
		var rows = new ArrayList<org.w3c.dom.Element>();
		var declared = new HashMap<Long, Boolean>();
		for (var tasks : children(root, "Tasks")) {
			for (var task : children(tasks, "Task")) {
				if (!subprojects && (text(task, "SubprojectName") != null || flag(task, "IsSubproject"))) return Map.of();
				String id = text(task, "UID");
				if (id != null) declared.put(Long.valueOf(id.trim()), flag(task, "ExternalTask"));
				rows.add(task);
			}
		}
		var external = new HashMap<Long, String>();
		for (var row : rows) {
			for (var link : children(row, "PredecessorLink")) {
				if (!flag(link, "CrossProject")) continue;
				String key = text(link, "PredecessorUID"), name = text(link, "CrossProjectName");
				if (key == null || name == null || name.isBlank()) continue;
				Long uid = Long.valueOf(key.trim());
				if (Boolean.TRUE.equals(declared.get(uid))) continue;
				if (declared.containsKey(uid)) throw new IOException("External predecessor collides with a local task");
				String previous = external.putIfAbsent(uid, name);
				if (previous != null && !previous.equals(name))
					throw new IOException("Conflicting native external predecessor references");
				// NUL is forbidden in XML 1.0, including as a character reference.
				if (edges != null) edges.add(String.join("\0", text(row, "UID"), key, name, text(link, "Type"),
					text(link, "LinkLag"), text(link, "LagFormat")));
			}
		}
		return external;
	}

	/** Do not pair a placeholder with the next local XML row. It keeps the UID written on the link. */
	static Iterator<Task> localOutline(Project project, org.w3c.dom.Document xml, ObjectNode identities) throws IOException {
		var state = forSave(project);
		var outline = MpoSidecarJson.writtenOutline(project);
		if (state == null) return outline;
		var external = state.linkedFile ? linkedFileReferences(xml) : linkOnlyReferences(xml);
		var local = new ArrayList<Task>();
		while (outline.hasNext()) {
			Task task = outline.next();
			Reference ref = state.reference(task);
			if (ref == null) {
				local.add(task);
			} else {
				if (task.getSuccessorList().isEmpty()) continue;
				String key = Long.toString(ref.uid());
				if (!referenceKey(currentFile(task, ref), ref.row()).equals(external.get(ref.uid())))
					throw new Refusal("Message.saveExternalReference");
				identities.put(key, ref.uid());
			}
		}
		return local.iterator();
	}
}

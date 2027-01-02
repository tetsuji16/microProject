/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.exchange;

import com.microproject.persistence.FileImporter;

import com.microproject.exchange.mpp.Mpp14SourceData;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import com.microproject.util.UiDispatch;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import com.microproject.job.Job;
import com.microproject.collaboration.OperationLog;
import com.microproject.collaboration.MpoTaskOperationService;
import com.microproject.job.JobRunnable;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.PlanGenerations;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.model.task.DocumentAdmission;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.SubProj;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Task;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.datatype.Duration;
import com.microproject.exchange.normalize.ExternalDuration;
import com.microproject.core.time.TimeUtil;
import com.microproject.schedule.ConstraintType;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkRange;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.datatype.DurationDefaults;
import com.microproject.model.resource.Resource;
import com.microproject.model.format.SheetTextStyles;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.session.SessionFactory;
import com.microproject.i18n.Messages;
import com.microproject.util.temporary.TemporaryCleanupQueue;
import com.microproject.session.FileHelper.NativeArchiveStamp;
import com.microproject.util.RetirableFileLock;
import com.microproject.util.SafeFileReplace;

/**
* Reads MPOF 1.x/2.x and writes MPOF 2.0 containers. An mpo file is a ZIP containing a
* UTF-8 manifest and a standards-based MSPDI XML snapshot; it never embeds a
* Java serialized object.
*/
public class MpoFileImporter extends FileImporter {
	/**
	 * JVM-wide save serialization.  A semaphore (not a monitor) so that an EDT
	 * waiter can keep dispatching events: the holder may need the EDT to commit
	 * merged operations while it holds the guard.
	 */
	private static final java.util.concurrent.Semaphore EXPORT_LOCK_GUARD = new java.util.concurrent.Semaphore(1);
	private static final int CAPTURE_ATTEMPTS = 3;
	private static final Pattern SERIALIZER_CLOCK = Pattern.compile("<CurrentDate>[^<]*</CurrentDate>");
	private boolean replaceDifferentDocument;
	private volatile boolean committed;
	private long committedAuthoredProgressRevision;
	private long committedResolutionGeneration;
	private MpoCapture.ProjectHeader committedHeader;
	private MpoTaskValues committedTaskValues;
	/** The document-owned task-table layout written to the archive (issue #2405). */
	private byte[] committedLayout;
	private byte[] committedProjectSummaryVisibility;
	// A replacement attempt supersedes old receipts, even for an A -> B -> A edit.
	private static final class LastReplacement { Object ticket; }
	private Object ticket;
	private Project.GanttAnnotationState capturedGanttAnnotation;
	private Project.GanttAnnotation committedGanttAnnotation;
	private NativeArchiveStamp committedNativeArchive;

	@Override public NativeArchiveStamp getCommittedNativeArchive() { return committedNativeArchive; }
	static volatile Path extractionWorkspaceRoot;
	static final String MIMETYPE_ENTRY = "mimetype";
	static final String MANIFEST_ENTRY = "META-INF/manifest.xml";
	static final String PROJECT_ENTRY = "content.xml";
	static final String META_ENTRY = "meta.xml";
	static final String SETTINGS_ENTRY = "settings.xml";
	static final String CCPM_GENERATIONS_ENTRY = "ccpm/generations.json";
	static final String CCPM_HISTORY_ENTRY = "ccpm/history.jsonl";
	static final String LAYOUT_ENTRY = "layout.json";
	/** Native task-view state that MSPDI does not represent. */
	static final String VISIBILITY_ENTRY = "microproject/visibility.json";
	/** Task-owned Gantt split intervals not represented by the MSPDI schema. */
	static final String TASK_SPLITS_ENTRY = "microproject/task-splits.json";
	static final String TASK_LEVELING_OPTIONS_ENTRY = "microproject/task-leveling-options.json";
	/** Per-task text style (Text Styles, Format Painter); MSPDI has no task-level font fields. */
	static final String TASK_TEXT_STYLES_ENTRY = "microproject/task-text-styles.json";
	/** Marked task values are stored here because MSPDI snapshots are recomputed on load. */
	static final String TASK_MARKED_ENTRY = "microproject/task-marked.json";
	/** Task expense types and full-precision custom numbers/durations; MSPDI rounds or omits them. */
	static final String TASK_EXACT_VALUES_ENTRY = "microproject/task-exact-values.json";
	/** Exact resource custom values and maximum units that MSPDI rounds (#3216). */
	static final String RESOURCE_EXACT_VALUES_ENTRY = "microproject/resource-exact-values.json";
	/** Per-category sheet text styles (Text Styles dialog); not represented by MSPDI. */
	static final String SHEET_TEXT_STYLES_ENTRY = "microproject/sheet-text-styles.json";
	static final String SHEET_COLUMN_WRAPS_ENTRY = "microproject/sheet-column-wraps.json";
	private static final java.util.List<String> ACTIVE_SIDECAR_BASELINES = java.util.List.of(
		MpoGanttBarFormats.ENTRY,
		TASK_MARKED_ENTRY, SHEET_TEXT_STYLES_ENTRY, SHEET_COLUMN_WRAPS_ENTRY, MpoReportPresets.ENTRY,
		MpoProjectNotes.ENTRY, MpoProjectFields.ENTRY, MpoDependencyLags.ENTRY, MpoCivilFinishDay.ENTRY,
		MpoProjectSummaryVisibility.ENTRY,
		WorkBoardCodec.ENTRY);
	/** Exact native schedule values needed when MSPDI import recalculates assignments. */
	// This historical MSPDI snapshot contains contradictory calendar definitions.
	// Identify the payload read from the validated ZIP, not its path or title.
	private static final String HISTORICAL_FLAT_XML = "857d29b261ccee2b61c88bea148cb44922c3d4d1417d9c9334228931006f62ea";
	static final String HISTORICAL_FLAT_ENTRY = "microproject/historical-flat-source.xml";
	static final String TASK_SCHEDULES_ENTRY = "microproject/task-schedules.json";
	/** Detached saved-baseline assignment profiles not representable in MSPDI assignments. */
	static final String BASELINE_PROFILES_ENTRY = "microproject/baseline-profiles.json";
	/** Assignment-level generated split ownership not represented by MSPDI. */
		static final String ASSIGNMENT_LEVELING_SPLITS_ENTRY = "microproject/assignment-leveling-splits.json";
		/** Network Diagram (PERT) manual box positions; MSPDI has no equivalent. */
		static final String PERT_MANUAL_POSITIONS_ENTRY = "microproject/pert-manual-positions.json";
		/** Gantt drawings anchored to task bars; MSPDI has no equivalent. */
		static final String GANTT_DRAWINGS_ENTRY = "microproject/gantt-drawings.json";

		/** View tables of an imported MPP, kept for a later MPP export. */
		static final String MPP_VIEWS_ENTRY = "microproject/mpp-views-v1.bin";
static final String DURATION_DEFAULTS_ENTRY = "microproject/duration-defaults.json";
		/** MPOF v2.0 container layout (ODF conventions). */
	static final String FORMAT_ID = "mpof";
	/** Container version this build writes; every save rewrites the file at this version. */
	static final String FORMAT_VERSION = MpoFormatVersion.CURRENT.toString();
	/**
	* MPOF 2.x adds a required exact dependency-lag sidecar. This reader also imports
	* MPOF 1.x and upgrades it on save; older readers reject 2.x before writing.
	*/
	static final int SUPPORTED_FORMAT_MAJOR = MpoFormatVersion.CCPM_GENERATIONS.major();
	/** Marker added once MPOF snapshots use the MSPDI minute-based delay unit. */
	static final String LEVELING_DELAY_UNIT_ATTRIBUTE = "levelingDelayUnit";
	static final String LEVELING_DELAY_UNIT_MINUTES = "minutes";
	static final String ASSIGNMENT_BASELINE_COST_UNIT_ATTRIBUTE = "assignmentBaselineCostUnit";
	static final String ASSIGNMENT_BASELINE_COST_UNIT_HUNDREDTHS = "mspdi-hundredths";
	static final String LEVELING_DELAY_FORMAT_MINUTES = "3";
	static final Pattern LEVELING_DELAY = Pattern.compile("<LevelingDelay>(-?\\d+)</LevelingDelay>");
	static final Pattern LEVELING_DELAY_FORMAT = Pattern.compile("<LevelingDelayFormat>\\d+</LevelingDelayFormat>");
	static final String OPERATIONS_ENTRY = "operations/log.jsonl";
	/** Read-only aliases for MPOF drafts written before the XML/JSONL layout was settled. */
	static final String DRAFT_CCPM_ENTRY = "ccpm.json";
	static final String DRAFT_OPERATIONS_ENTRY = "changes/operations.json";
	static final String TASK_IDENTITIES_ENTRY = "changes/task-identities.json";
	/** Raw linked project files carried by a portable master-project archive. */
	static final String EMBEDDED_PROJECT_PREFIX = "projects/";
	static final int MAX_ENTRY_BYTES = 64 * 1024 * 1024;
	private static final int MAX_TOTAL_BYTES = 128 * 1024 * 1024;
	static final int MAX_ENTRIES = 128;
	/**
	 * Record ceiling relative to the 64 MiB decompressed JSON entry budget (#3249).
	 * The raw byte limit is not a bound on parser or model heap use. Taking 16 bytes per
	 * writer-produced record as a conservative aggregate bound avoids rejecting large valid
	 * sidecars by count alone, while retaining an explicit ceiling for malformed arrays.
	 */
	static final int MAX_RECORD_COUNT = MAX_ENTRY_BYTES / 16;
	/** Semantic limits are independent of the compressed/archive byte budget. */
	static final int MAX_OPERATION_COUNT = 100_000;
	static final int MAX_OPERATION_PARENTS = 256;
	static final int MAX_OPERATION_PAYLOAD_FIELDS = 256;
	// Keep normal task notes/actor labels compatible while bounding pathological
	// single-field allocations independently from the 64 MiB entry budget.
	static final int MAX_JSON_STRING_CHARS = 1_048_576;
	static final int MAX_JSON_NESTING = 32;
	static final int MAX_CCPM_HISTORY_ENTRIES = 100_000;
	static final int MAX_CCPM_HISTORY_LINE_CHARS = 64 * 1024;
	static final ObjectMapper JSON = JsonMapper.builderWithJackson2Defaults()
		.enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
		.enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
		.build();

	/** Jackson 3 reports parse failures as unchecked exceptions; keep the IOException contract. */
	static JsonNode readTree(String value) throws IOException {
		try {
			return JSON.readTree(value);
		} catch (JacksonException exception) {
			throw new IOException("Unable to read mpo JSON", exception);
		}
	}

	static JsonNode readTree(byte[] value) throws IOException {
		try {
			return JSON.readTree(value);
		} catch (JacksonException exception) {
			throw new IOException("Unable to read mpo JSON", exception);
		}
	}

	/** Jackson 3 reports write failures as unchecked exceptions; keep the IOException contract. */
	static String jsonText(ObjectNode value) throws IOException {
		try {
			return JSON.writeValueAsString(value);
		} catch (JacksonException exception) {
			throw new IOException("Unable to write mpo JSON", exception);
		}
	}

	static byte[] jsonBytes(ObjectNode value) throws IOException {
		try {
			return JSON.writeValueAsBytes(value);
		} catch (JacksonException exception) {
			throw new IOException("Unable to write mpo JSON", exception);
		}
	}

	/**
	* Configures the application-owned root used for extracted embedded projects.
	* The path is copied as a normalized absolute path; passing {@code null}
	* restores the platform default.  This bridge keeps exchange independent of
	* the application TemporaryWorkspace implementation.
	*/
	public static void setExtractionWorkspaceRoot(Path root) {
		extractionWorkspaceRoot = root == null ? null : root.toAbsolutePath().normalize();
	}

	private Path verifiedFileReadPath;

	@Override
	public void setVerifiedFileReadPath(Path path) {
		verifiedFileReadPath = path;
	}

	@Override
	public void importFile() throws Exception {
		Path verifiedSource = verifiedFileReadPath;
		verifiedFileReadPath = null;
		if (fileInputStream == null) {
			if (fileName == null) throw new IOException("MPOF preflight validation failed: source-null");
			File source = verifiedSource == null ? new File(fileName) : verifiedSource.toFile();
			long size = Files.size(source.toPath());
			if (size == 5087 || size == 5759) {
				byte[] candidate;
				try (InputStream input = Files.newInputStream(source.toPath())) {
					candidate = input.readNBytes(5760);
				}
				if (LegacyCcpmAggregatePreview.inspect(candidate).isPresent())
					project = loadProject(new ByteArrayInputStream(candidate));
				else
					project = finishArchive(readFileArchive(source));
			} else {
				project = finishArchive(readFileArchive(source));
			}
		} else {
			// The stream is supplied by the session/application and remains owned by
			// that caller.  loadProject(InputStream) follows the same non-closing
			// contract, so closing a ZIP parser must never close the session stream.
			project = loadProject(fileInputStream);
		}
	}

	/**
	 * Uses one central directory for file opens and for reading the existing
	 * destination during a save. Legacy data descriptors cannot always be read
	 * sequentially. Bounds and semantic archive validation remain shared with
	 * the true stream reader.
	 */
	private static ArchiveParts readFileArchive(File source) throws IOException {
		ArchiveParts parts = new ArchiveParts();
		parts.sourcePath = source.toPath();
		try (ZipFile zip = new ZipFile(source, StandardCharsets.UTF_8)) {
			MpoValidationResult preflight = MpoArchiveValidator.validateRequiredEntries(zip);
			if (!preflight.valid())
				throw new IOException("MPOF preflight validation failed: " + preflight.reason());
			MpoArchiveBudgetValidator.Result budget = MpoArchiveBudgetValidator.validate(zip,
				MpoArchiveBudgetValidator.DEFAULT_BUDGET);
			if (!budget.valid())
				throw new IOException("MPOF archive budget rejected: " + budget.reason());
			java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
			while (entries.hasMoreElements()) {
				ZipEntry entry = entries.nextElement();
				MpoArchiveBudgetValidator.validateEntryName(entry.getName(), MpoArchiveBudgetValidator.DEFAULT_BUDGET);
				if (entry.isDirectory()) {
					parts.accept(entry.getName(), true, null);
				} else {
					// ZipFile can read legacy descriptors, but does not itself
					// verify entry CRCs as ZipInputStream does on exhaustion.
					CRC32 crc = new CRC32();
					int priorBytes = parts.totalBytes[0];
					try (InputStream entryInput = new CheckedInputStream(zip.getInputStream(entry), crc)) {
						parts.accept(entry.getName(), false, entryInput);
					}
					if (parts.totalBytes[0] - priorBytes != entry.getSize() || crc.getValue() != entry.getCrc())
						throw new IOException("MPOF entry size or checksum mismatch: " + entry.getName());
				}
			}
		}
		return parts;
	}

	@Override
	public Project loadProject(InputStream in) throws Exception {
		Objects.requireNonNull(in, "in");
		ArchiveParts parts = new ArchiveParts();
		// Inspect exactly the bytes fed to the archive parser, with bounded lookahead.
		byte[] prefix = in.readNBytes(5760);
		parts.legacyAggregate = LegacyCcpmAggregatePreview.inspect(prefix).orElse(null);
		InputStream archiveInput = new java.io.SequenceInputStream(new ByteArrayInputStream(prefix), new NonClosingInputStream(in));
		// ZipInputStream.close() also closes its source.  Shield the public input
		// stream so callers can reuse/close it according to their own lifecycle.
		try (ZipInputStream zip = new ZipInputStream(new NonClosingInputStream(archiveInput), StandardCharsets.UTF_8)) {
			ZipEntry entry;
			while ((entry = zip.getNextEntry()) != null) {
				MpoArchiveBudgetValidator.validateEntryName(entry.getName(), MpoArchiveBudgetValidator.DEFAULT_BUDGET);
				parts.accept(entry.getName(), entry.isDirectory(), zip);
				zip.closeEntry();
			}
		}
		return finishArchive(parts);
	}

	private static java.util.Map<Long, String> aggregateRows(Project project) throws IOException {
		java.util.Map<Long, String> rows = new java.util.TreeMap<>();
		for (Task task : project.getTaskList()) if (task instanceof NormalTask normal) {
			for (Object value : normal.getAssignments()) {
				Assignment assignment = (Assignment) value;
				var aggregate = assignment.getImportedAggregateWork();
				if (aggregate == null) continue;
				String row = task.getUniqueId() + ":" + assignment.getResource().getUniqueId() + ":" + assignment.getUnits() + ":" + aggregate;
				if (rows.put(assignment.getUniqueId(), row) != null) throw new IOException("Duplicate aggregate UID");
			}
		}
		return rows;
	}
	private static String aggregateCalendarState(Project project) throws IOException {
		var state = project.findTransientDocumentState(LegacyAggregateCalendars.class);
		if (state == null) throw new IOException("Missing aggregate calendars");
		var rows = new java.util.TreeMap<Long, String>();
		for (WorkingCalendar calendar : state.calendars()) {
			StringBuilder row = new StringBuilder(calendar.getName());
			for (int day = 0; day < 7; day++) {
				WorkDay workDay = calendar.getWeekDay(day);
				row.append('|');
				if (workDay == null || workDay.getWorkingHours() == null) continue;
				for (WorkRange range : workDay.getWorkingHours().getIntervals())
					if (range != null) row.append(range.getStart()).append('-').append(range.getEnd()).append(',');
			}
			if (rows.put(calendar.getId(), row.toString()) != null) throw new IOException("Duplicate aggregate calendar UID");
		}
		StringBuilder refs = new StringBuilder(rows.toString()).append("|project=").append(calendarRef(project.getWorkCalendar()));
		for (Task task : project.getTaskList()) refs.append("|t").append(task.getUniqueId()).append('=').append(calendarRef(task.getWorkCalendar()));
		for (Resource resource : project.getResourcePool().getResourceList()) refs.append("|r").append(resource.getUniqueId()).append('=').append(calendarRef(resource.getWorkCalendar()));
		return refs.toString();
	}
	private static String calendarRef(com.microproject.model.calendar.WorkCalendar calendar) {
		return calendar instanceof WorkingCalendar working ? working.getId() + ":" + working.getName() : "none";
	}
	private record AggregateWitness(String fingerprint) { }

	private record ValidatedArchive(ManifestData manifest, OperationLog.DocumentLog operationLog,
			java.util.Map<Long, Long> taskIdentities, MpoArchiveSnapshot snapshot, PlanGenerations generations) { }

	private static ValidatedArchive validateArchive(ArchiveParts parts) throws IOException {
		if (parts.manifest == null || parts.projectXml == null)
			throw new IOException("An MPOF file must contain " + MANIFEST_ENTRY + " and " + PROJECT_ENTRY);
		if (parts.settings != null && parts.draftCcpm != null)
			throw new IOException("MPOF contains both current and draft CCPM settings");
		ManifestData manifest = MpoManifest.readManifest(parts.manifest, parts.projectXml);
		if (MpoDependencyLags.isRequired(manifest.formatVersion())
				&& (!parts.extensions.entries.containsKey(MpoDependencyLags.ENTRY)
					|| !manifest.checksums().containsKey(MpoDependencyLags.ENTRY)))
			throw new IOException("MPOF 2.x is missing its exact dependency lag entry");
		MpoManifest.validateArchiveChecksums(manifest, parts.mimetype, parts.meta, parts.settings,
			parts.ccpmHistory, parts.layout, parts.visibility, parts.draftCcpm, parts.operations,
			parts.draftOperations, parts.taskIdentities, parts.projectXml, parts.extensions.entries);
		historicalTasks(parts.extensions.entries.get(HISTORICAL_FLAT_ENTRY), parts.projectXml);
		MpoNativeOrigin.discardStale(parts.extensions.entries, manifest, parts.projectXml);
		if (!manifest.checksums().containsKey(MpoCivilFinishDay.ENTRY)
				|| !MpoCivilFinishDay.matchesProjection(parts.extensions.entries.get(MpoCivilFinishDay.ENTRY), parts.projectXml))
			parts.extensions.entries.remove(MpoCivilFinishDay.ENTRY);
		if (parts.operations != null && parts.draftOperations != null)
			throw new IOException("MPOF contains both current and draft operation logs");
		byte[] operations = parts.operations == null ? parts.draftOperations : parts.operations;
		// Check semantic record limits before creating a model or merging changes.
		OperationLog.DocumentLog operationLog = operations == null ? null
			: readBoundedOperationLog(operations, parts.draftOperations == operations);
		if (operationLog != null && manifest.documentId() != null
				&& !manifest.documentId().equals(operationLog.documentId()))
			throw new IOException("MPOF operation log document identity does not match its manifest");
		java.util.Map<Long, Long> taskIdentities = parts.taskIdentities == null ? null
			: MpoSidecarJson.readTaskIdentities(parts.taskIdentities);
		if (parts.extensions.entries.containsKey(MpoAggregateAssignments.ENTRY) && !manifest.checksums().containsKey(MpoAggregateAssignments.ENTRY))
			throw new IOException("Aggregate sidecar must have a manifest checksum");
		MpoAggregateAssignments.read(parts.extensions.entries.get(MpoAggregateAssignments.ENTRY), parts.projectXml);
		if (parts.ccpmHistory != null) validateCcpmHistory(parts.ccpmHistory);
		MpoArchiveSnapshot snapshot = MpoExternalMerge.snapshotOf(manifest, parts.projectXml, parts.extensions.entries);
		MpoExternalMerge.validateMergePlan(MpoExternalMerge.planFor(snapshot, java.util.List.of(), java.util.List.of()));
		byte[] plans = parts.extensions.entries.get(CCPM_GENERATIONS_ENTRY);
		if (plans != null && !manifest.checksums().containsKey(CCPM_GENERATIONS_ENTRY))
			throw new IOException("Missing CCPM generations checksum");
		return new ValidatedArchive(manifest, operationLog, taskIdentities, snapshot,
			plans == null ? null : MpoPlanGenerationsJson.read(plans));
	}

	/** Uses the file reader without loading a second mutable model or extracting projects. */
	static ExternalMpo readExternalArchive(File target) throws IOException {
		ArchiveParts parts = readFileArchive(target);
		ValidatedArchive archive = validateArchive(parts);
		if (archive.operationLog() == null)
			throw new IOException("Cannot merge MPOF without an operation log");
		ManifestData manifest = archive.manifest();
		parts.extensions.taskCellWrapFields = MpoViewStateJson.taskCellWrapFields(parts.layout);
		return new ExternalMpo(archive.operationLog(), parts.extensions, manifest.documentId(),
			manifest.projectUniqueId(), archive.taskIdentities(), archive.snapshot(),
			MpoManifest.readGanttSettings(parts.settings), MpoNativeOrigin.rawBoundary(parts.projectXml),
			MpoExternalPredecessors.isStandalone(manifest) ? MpoExternalPredecessors.signature(parts.projectXml) : null);
	}

	/** One admission covers the embedded XML and every sidecar: the document is accepted only when all were valid. */
	private Project finishArchive(ArchiveParts parts) throws Exception {
		Project previous = project;
		try (DocumentAdmission admission = DocumentAdmission.begin()) {
			return admission.accept(restoreArchive(parts));
		} catch (Exception | Error refused) {
			if (project != previous) MpoExtractionOwnershipRegistry.close(project);
			project = previous;
			throw refused;
		}
	}

	private Project restoreArchive(ArchiveParts parts) throws Exception {
		ValidatedArchive archive = validateArchive(parts);
		ManifestData manifestData = archive.manifest();
		OperationLog.DocumentLog operationLog = archive.operationLog();
		java.util.Map<Long, Long> taskIdentityMap = archive.taskIdentities();
		byte[] projectXml = parts.projectXml;
		byte[] meta = parts.meta;
		byte[] settings = parts.settings;
		byte[] ccpmHistory = parts.ccpmHistory;
		byte[] layout = parts.layout;
		byte[] visibility = parts.visibility;
		byte[] draftCcpm = parts.draftCcpm;
		byte[] taskIdentities = parts.taskIdentities;
		MpoExtensions extensions = parts.extensions;
		java.util.Map<String, SubProj.LoadStatus> embeddedProjectFailures =
			MpoEmbeddedProjects.validateEmbeddedProjects(manifestData, extensions.entries);
		if (meta != null && MpoManifest.isLegacyMicroprojectLevelingDelay(meta))
			projectXml = MpoManifest.migrateLegacyLevelingDelays(projectXml);
		if (meta != null && MpoManifest.isLegacyMicroprojectAssignmentBaselineCost(meta))
			projectXml = MpoManifest.migrateLegacyAssignmentBaselineCosts(projectXml);
		MicrosoftImporter delegate = new MicrosoftImporter();
		delegate.setFileName(PROJECT_ENTRY);
		// Native unassigned Work belongs to the MPO task extension, not this XML snapshot.
		boolean standalone = MpoExternalPredecessors.isStandalone(manifestData);
		delegate.setEmbeddedMpoSnapshot(standalone);
		delegate.setLegacyAggregate(parts.legacyAggregate);
		MpoAggregateAssignments.Data aggregateData = MpoAggregateAssignments.read(parts.extensions.entries.get(MpoAggregateAssignments.ENTRY), projectXml);
		if (parts.legacyAggregate != null && aggregateData != null) throw new IOException("Conflicting aggregate sources");
		delegate.setAggregateSidecar(aggregateData);
		byte[] origin = aggregateData == null && parts.legacyAggregate == null ? extensions.entries.get(MpoNativeOrigin.ENTRY) : null;
		delegate.setNativeForwardInput(MpoNativeOrigin.activeInput(origin));
		delegate.setNativeResourceKinds(MpoTaskExtensionsJson.resourceKinds(extensions.entries.get(RESOURCE_EXACT_VALUES_ENTRY)));
		delegate.setImportTaskWorkSplits(false);
		delegate.setProjectFactory(projectFactory);
		if (parts.legacyAggregate != null) projectXml = MpoAggregateAssignments.splitLegacyCalendars(projectXml);
		project = delegate.loadProject(new ByteArrayInputStream(projectXml));
		if (MpoDependencyLags.isRequired(manifestData.formatVersion()))
			MpoDependencyLags.restore(project, extensions.entries.get(MpoDependencyLags.ENTRY), taskIdentities);
		MpoNativeOrigin.restoreDeclaration(project, origin);
		if (manifestData.documentId() != null) try {
			project.setDocumentId(manifestData.documentId());
		} catch (IllegalArgumentException exception) {
			throw new IOException("Invalid MPOF document identity", exception);
		}
		if (manifestData.projectUniqueId() != null && manifestData.projectUniqueId().longValue() != 0L)
			project.setUniqueId(manifestData.projectUniqueId().longValue());
		// The MPO manifest is authoritative for the explicit/NA distinction.
		// The embedded MSP project XML may contain an effective date even when the
		// user selected NA, so clear the delegate's value before applying it.
		project.restoreStatusDate(manifestData.statusDate() == null ? 0L : manifestData.statusDate().longValue());
		// The shared resource pool path is stored as a reference only; nothing opens it automatically
		// when the sharer opens (reviewed for #1879). Linked subproject paths go through
		// LinkedSubprojectPathPolicy in ProjectFactory.restoreLinkedLocalSubprojects.
		if (manifestData.sharedResourcePoolPath() != null && !manifestData.sharedResourcePoolPath().isBlank())
			project.setSharedResourcePoolFile(manifestData.sharedResourcePoolPath());
		if (manifestData.sharedResourcePoolProjectId() != null && manifestData.sharedResourcePoolProjectId().longValue() != 0L)
			project.setSharedResourcePoolProjectId(manifestData.sharedResourcePoolProjectId().longValue());
		// The embedded MSPDI header's NewTasksAreManual is not authoritative for MPO: earlier writers stored
		// MPXJ's default there although every task they created was automatic. The settings sidecar holds
		// the value, and a file without it is automatic (#1841).
		project.restoreNewTasksManual(false);
		if (settings != null) {
			MpoManifest.restoreSettings(project, settings);
		} else if (draftCcpm != null) {
			restoreCcpm(project, new String(draftCcpm, StandardCharsets.UTF_8));
		}
		if (ccpmHistory != null) restoreCcpmHistory(project, ccpmHistory);
		if (archive.generations() != null) {
			var generations = archive.generations();
			var service = new CriticalChainService();
			var stored = service.findBaseline(project);
			var active = generations.active() == null ? null : generations.active().baseline();
			if (stored != null && active != null) stored = stored.withObservationId(active.id());
			if (!java.util.Objects.equals(active, stored))
				throw new IOException("CCPM baseline does not match its generation");
			service.restoreBaseline(project, active);
			generations.restore(project);
		}
		if (layout != null) MpoViewStateJson.restoreLayout(project, layout);
		if (visibility != null) MpoViewStateJson.restoreVisibility(project, visibility);
		if (operationLog != null) {
			if (manifestData.documentId() == null) project.setDocumentId(operationLog.documentId());
			java.util.List<OperationLog.Operation> normalized = taskIdentities == null ? operationLog.operations()
				: remapTaskOperations(operationLog.operations(), taskIdentityMap);
			// The snapshot is authoritative: it already represents the advertised
			// document state.  The operation log is retained as collaboration history
			// for a later explicit merge, but must not be replayed during an ordinary
			// open or it can duplicate an already-materialized change.
			MpoOperationState state = project.getOrCreateTransientDocumentState(MpoOperationState.class, MpoOperationState::new);
			state.documentId = project.getDocumentId();
			state.operations.addAll(normalized);
			state.appliedOperationIds.addAll(operationLog.appliedOperationIds());
			normalized.forEach(operation -> state.loadedOperationIds.add(operation.id()));
			state.json = new OperationLog().writeJsonl(state.documentId, normalized, state.appliedOperationIds);
			state.capture(project);
		}
		if (parts.projectXml.length == 46_725 && HISTORICAL_FLAT_XML.equals(sha256(parts.projectXml)))
			extensions.entries.put(HISTORICAL_FLAT_ENTRY, parts.projectXml.clone());
		if (extensions.entries.containsKey(HISTORICAL_FLAT_ENTRY))
			project.addLoadWarning(Messages.getString("HistoricalFlat.protectedSchedule"));
		if (!extensions.entries.isEmpty() || layout != null) {
			MpoExtensions baseline = project.getOrCreateTransientDocumentState(MpoExtensions.class, MpoExtensions::new);
			baseline.entries.putAll(extensions.entries);
			baseline.taskCellWrapFields = MpoViewStateJson.taskCellWrapFields(layout);
		}
		MpoSidecarReceipts.remember(project, parts.sourcePath, project.getDocumentId(),
			extensions.entries.get(MpoProjectNotes.ENTRY), project.getProgressLineSettings(),
			sidecarReceiptEntries(extensions.entries), MpoViewStateJson.taskCellWrapFields(layout));
		MpoNativeOrigin.remember(project, parts.sourcePath, origin, parts.projectXml,
			standalone ? MpoExternalPredecessors.signature(parts.projectXml) : null);
		MpoEmbeddedProjects.restoreEmbeddedProjectReferences(project, manifestData, extensions.entries, embeddedProjectFailures);
		String taskIdentitiesStr = taskIdentities == null ? null : new String(taskIdentities, StandardCharsets.UTF_8);
		restoreTaskExtensions(project, extensions.entries, taskIdentitiesStr, delegate, parts.projectXml);
		// After restoring native task schedules from the MPO sidecar, recompute the
		// project end from the finish sentinel so it matches the scheduler's view of
		// the restored dates (issue #1564).
		project.getSchedulingAlgorithm().recomputeProjectEndFromRestoredSchedules();
		if (parts.legacyAggregate != null || aggregateData != null) {
			project.setReadOnly(true);
			project.addLoadWarning(Messages.getString("AggregateOnly.readOnlyWarning"));
			String witness = aggregateWitnessOf(captureModel(project, MpoSidecarJson.serializeProject(project)));
			project.getOrCreateTransientDocumentState(AggregateWitness.class, () -> new AggregateWitness(witness));
		}
		return project;
	}

	// A passive provenance entry must never freeze newly created rows or restore
	// outdated values over edits. Compare the independently serialized assignments
	// with the authenticated source on save as well as on every reopen.
	private static java.util.Set<Long> historicalTasks(byte[] original, byte[] current) throws IOException {
		if (original == null) return java.util.Set.of();
		if (!HISTORICAL_FLAT_XML.equals(sha256(original)))
			throw new IOException("Unknown historical assignment source");
		try {
			var expected = historicalRows(original, null);
			if (!expected.equals(historicalRows(current, expected.keySet())))
				throw new IOException(Messages.getString("HistoricalFlat.protectedSchedule"));
			return java.util.Set.copyOf(expected.keySet());
		} catch (IOException e) {
			throw e;
		} catch (Exception e) {
			throw new IOException("Cannot verify historical assignments", e);
		}
	}

	private static java.util.Map<Long, java.util.List<String>> historicalRows(byte[] xml, java.util.Set<Long> selected)
			throws Exception {
		var root = MspdiProjectBoundary.parseSecureDocument(xml).getDocumentElement();
		String ns = root.getNamespaceURI();
		var rows = MspdiProjectBoundary.snapshot(root.getElementsByTagNameNS(ns, "Assignment"));
		var result = new java.util.HashMap<Long, java.util.List<String>>();
		for (int i = 0; i < rows.getLength(); i++) {
			var row = (org.w3c.dom.Element) rows.item(i);
			long id = Long.parseLong(MspdiProjectBoundary.childText(row, "TaskUID", ns));
			if (selected != null && !selected.contains(id)) continue;
			var values = java.util.List.of("UID", "ResourceUID", "Units", "WorkContour", "Start", "Finish",
				"ActualStart", "ActualFinish", "Work", "ActualWork", "RemainingWork").stream()
				.map(field -> MspdiProjectBoundary.childText(row, field, ns)).toList();
			if (result.put(id, values) != null)
				throw new IOException(Messages.getString("HistoricalFlat.protectedSchedule"));
		}
		var tasks = MspdiProjectBoundary.snapshot(root.getElementsByTagNameNS(ns, "Task"));
		for (int i = 0; i < tasks.getLength(); i++) {
			var task = (org.w3c.dom.Element) tasks.item(i);
			long id = Long.parseLong(MspdiProjectBoundary.childText(task, "UID", ns));
			if (!result.containsKey(id)) continue;
			var fields = new java.util.ArrayList<>(result.get(id));
			for (String field : java.util.List.of("Start", "Finish", "ActualStart", "ActualFinish", "Duration",
					"ActualDuration", "PercentComplete", "ConstraintType"))
				fields.add(MspdiProjectBoundary.childText(task, field, ns));
			if (!"0".equals(MspdiProjectBoundary.childText(task, "ConstraintType", ns)))
				fields.add(MspdiProjectBoundary.childText(task, "ConstraintDate", ns));
			result.put(id, fields);
		}
		return result;
	}

	/** Applies native document data MSPDI cannot hold; opening a file and copying a model must agree on it. */
	private static void restoreTaskExtensions(Project project, java.util.Map<String, byte[]> entries,
			String taskIdentities, MicrosoftImporter delegate, byte[] projectXml) throws IOException {
		MpoReportPresets.restore(project, entries.get(MpoReportPresets.ENTRY));
		WorkBoardCodec.restore(project, entries.get(WorkBoardCodec.ENTRY));
		MpoProjectNotes.restore(project, entries.get(MpoProjectNotes.ENTRY));
		MpoProjectFields.restore(project, entries.get(MpoProjectFields.ENTRY));
		Mpp14SourceData.loadViews(project, entries.get(MPP_VIEWS_ENTRY));
		MpoMppDocumentFields.restore(project, entries.get(MpoMppDocumentFields.ENTRY));
		MpoMppResourceFields.restore(project, entries.get(MpoMppResourceFields.ENTRY));
		MpoCivilFinishDay.restore(project, entries.get(MpoCivilFinishDay.ENTRY), projectXml);
		MpoExternalPredecessors.restoreDates(project, entries.get(MpoExternalPredecessors.DATES_ENTRY), entries.get(TASK_SCHEDULES_ENTRY));
		if (entries.containsKey(TASK_SPLITS_ENTRY))
			MpoTaskExtensionsJson.restoreTaskSplits(project, entries.get(TASK_SPLITS_ENTRY));
		if (entries.containsKey(TASK_LEVELING_OPTIONS_ENTRY))
			MpoTaskExtensionsJson.restoreTaskLevelingOptions(project, entries.get(TASK_LEVELING_OPTIONS_ENTRY));
		else
			MpoTaskExtensionsJson.resetLegacyTaskLevelingDefaults(project);
		if (entries.containsKey(TASK_TEXT_STYLES_ENTRY))
			MpoTaskExtensionsJson.restoreTaskTextStyles(project, entries.get(TASK_TEXT_STYLES_ENTRY));
		if (entries.containsKey(TASK_MARKED_ENTRY))
			MpoTaskExtensionsJson.restoreTaskMarked(project, entries.get(TASK_MARKED_ENTRY));
		if (entries.containsKey(TASK_EXACT_VALUES_ENTRY))
			MpoTaskExtensionsJson.restoreTaskExactValues(project, entries.get(TASK_EXACT_VALUES_ENTRY));
		if (entries.containsKey(RESOURCE_EXACT_VALUES_ENTRY))
			MpoTaskExtensionsJson.restoreResourceExactValues(project, entries.get(RESOURCE_EXACT_VALUES_ENTRY));
		if (entries.containsKey(SHEET_TEXT_STYLES_ENTRY))
			MpoViewStateJson.restoreSheetTextStyles(project, entries.get(SHEET_TEXT_STYLES_ENTRY));
		else
			project.setSheetTextStyles(SheetTextStyles.empty());
		MpoProjectSummaryVisibility.restore(project, entries.get(MpoProjectSummaryVisibility.ENTRY));
		if (entries.containsKey(SHEET_COLUMN_WRAPS_ENTRY))
			MpoViewStateJson.restoreSheetColumnWraps(project, entries.get(SHEET_COLUMN_WRAPS_ENTRY));
		java.util.Map<NormalTask, MpoTaskSchedulesJson.RestoredZeroWindow> repairedLegacyMoments = entries.containsKey(TASK_SCHEDULES_ENTRY)
			? MpoTaskSchedulesJson.restoreTaskSchedules(project, entries.get(TASK_SCHEDULES_ENTRY), projectXml)
			: java.util.Map.of();
		delegate.installNativeTimephasedWork();
		if (entries.containsKey(BASELINE_PROFILES_ENTRY))
			MpoBaselineProfilesJson.restoreBaselineProfiles(project, entries.get(BASELINE_PROFILES_ENTRY));
		if (entries.containsKey(ASSIGNMENT_LEVELING_SPLITS_ENTRY))
			MpoTaskExtensionsJson.restoreAssignmentLevelingSplits(project, entries.get(ASSIGNMENT_LEVELING_SPLITS_ENTRY));
		if (entries.containsKey(PERT_MANUAL_POSITIONS_ENTRY))
			MpoViewStateJson.restorePertManualPositions(project, entries.get(PERT_MANUAL_POSITIONS_ENTRY), taskIdentities);
		MpoGanttBarFormats.restore(project, entries.get(MpoGanttBarFormats.ENTRY), taskIdentities);
		if (entries.containsKey(GANTT_DRAWINGS_ENTRY))
			MpoViewStateJson.restoreGanttDrawings(project, entries.get(GANTT_DRAWINGS_ENTRY), taskIdentities);

if (entries.containsKey(DURATION_DEFAULTS_ENTRY))
			restoreDurationDefaults(project, entries.get(DURATION_DEFAULTS_ENTRY));
		MpoCalendarOptions.restore(project, entries.get(MpoCalendarOptions.ENTRY), projectXml);

		// Restore explicit assignment dates after the native task schedule and calendar sidecars.
		delegate.restoreNativeAssignmentSchedules(historicalTasks(entries.get(HISTORICAL_FLAT_ENTRY), projectXml),
			!entries.containsKey(TASK_SCHEDULES_ENTRY));
		// Last, so that no import step reschedules over the saved values.
		MpoAssignmentExactValues.validateLegacyMoments(repairedLegacyMoments.keySet(), entries.get(MpoAssignmentExactValues.ENTRY));
		MpoAssignmentExactValues.restore(project, entries.get(MpoAssignmentExactValues.ENTRY), projectXml);
		if (entries.containsKey(TASK_SCHEDULES_ENTRY)) {
			for (Task task : project.getTaskList()) {
				if (task instanceof NormalTask normalTask)
					normalTask.reconcileMpoUnassignedWork();
			}
		}
		// Later restoration can reveal facts not yet installed when the raw moment was repaired.
		// Reject a contradictory model before publishing it; never discard authored history.
		for (var recovered : repairedLegacyMoments.entrySet()) {
			NormalTask task = recovered.getKey();
			var window = recovered.getValue();
			if (task.getStart() != window.start() || task.getEnd() != window.finish() || task.getDurationMillis() != 0L
					|| task.getWork(null) != 0L || task.getActualWork(null) != 0L
					|| task.getActualStart() != window.actualStart() || task.getActualFinish() != 0L
					|| !task.getManualTaskSplitIntervals().isEmpty() || !task.getLevelingTaskSplitIntervals().isEmpty()
					|| !task.getImportedTaskSplitIntervals().isEmpty())
				throw new IOException("Conflicting history in restored legacy zero-effort task");
			for (Object value : task.getAssignments()) {
				var row = (com.microproject.model.assignment.Assignment) value;
				if (row.getImportedAggregateWork() != null || row.hasHistoricalFlatWork()
						|| row.hasImportedTimephasedWork() || row.getDurationMillis() != 0L
						|| row.getStart() != window.start() || row.getEnd() != window.finish()
						|| row.getLevelingSplitState() != null
						|| row.getWork(null) != 0L || row.getActualWork(null) != 0L
						|| row.getActualStart() != 0L || row.getActualFinish() != 0L)
					throw new IOException("Conflicting history in restored legacy zero-effort assignment");
			}
		}
	}

	@Override
	public void exportFile() throws Exception {
		committed = false;
		committedNativeArchive = null;
		requireCommittedSnapshot(project);
		File target = new File(fileName);
		Path parent = target.toPath().toAbsolutePath().getParent();
		if (parent == null) {
			throw new IOException("MPO save target has no parent directory: " + target);
		}
		// Save As can target a newly created subfolder.  Create it before opening
		// the transaction lock; otherwise FileChannel.open reports only the
		// generic save error and the archive is never attempted.
		Files.createDirectories(parent);
		Path lockPath = target.toPath().toAbsolutePath().resolveSibling(target.getName() + ".lock");
		// OneDrive can start two desktop writers at nearly the same time.  Lock a
		// sidecar (rather than the atomically replaced mpo inode) so the
		// read/merge/write transaction is serialized across JVMs as well.  The
		// sidecar exists only for that transaction and is removed at its end.
		acquireExportGuard();
		try {
			RetirableFileLock transactionLock;
			try {
				transactionLock = RetirableFileLock.acquire(lockPath, FileChannel::lock);
			} catch (IOException lockFailure) {
				throw persistLockFailureRecovery(target, lockFailure);
			}
			try (transactionLock) {
				try {
					cleanupAbandonedTemporaryFiles(target);
					exportFileLocked(target);
					if (committed) committedNativeArchive = NativeArchiveStamp.read(target.toPath());
				} finally {
					transactionLock.retire();
				}
			}
		} finally {
			EXPORT_LOCK_GUARD.release();
		}
	}

	private static void protectPublisherOriginal(Path target) throws IOException {
		if (LegacyCcpmAggregatePreview.inspect(target).isPresent())
			throw new IOException("This original sample is protected. Use Save As to create a separate MPO file.");
	}
	/**
	 * Acquires the save guard.  The holder can be waiting for the EDT while it
	 * commits merged operations, so an EDT caller must not block: it waits in a
	 * secondary loop that keeps dispatching events (including the holder's
	 * commit) until the guard is free.
	 */
	private static void acquireExportGuard() throws IOException {
		if (EXPORT_LOCK_GUARD.tryAcquire()) return;
		try {
			UiDispatch.awaitPermit(EXPORT_LOCK_GUARD);
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while waiting for another MPO save", exception);
		}
	}

	/** Best-effort cleanup of this MPO's generated stages left by a crashed writer. */
	private void cleanupAbandonedTemporaryFiles(File target) {
		Path absoluteTarget = target.toPath().toAbsolutePath();
		Path parent = absoluteTarget.getParent();
		if (parent == null) return;
		String prefix = target.getName() + ".";
		long staleBefore = System.currentTimeMillis() - java.time.Duration.ofDays(1).toMillis();
		try (java.util.stream.Stream<Path> siblings = Files.list(parent)) {
			for (Path sibling : siblings.toList()) {
				String name = sibling.getFileName().toString();
				if (!name.startsWith(prefix) || !name.endsWith(".tmp")) continue;
				String generatedSuffix = name.substring(prefix.length(), name.length() - ".tmp".length());
				if (generatedSuffix.length() < 3
						|| !generatedSuffix.chars().allMatch(Character::isLetterOrDigit)) continue;
				try {
					if (Files.isRegularFile(sibling, LinkOption.NOFOLLOW_LINKS)
							&& Files.getLastModifiedTime(sibling, LinkOption.NOFOLLOW_LINKS).toMillis() < staleBefore)
						Files.deleteIfExists(sibling);
				} catch (IOException ignored) {
					// A stale artifact must not prevent a valid save when cleanup is denied.
				}
			}
		} catch (IOException ignored) {
			// Directory listing is best-effort; the transaction itself remains authoritative.
		}
	}

	private MpoConflictRecoveryException persistLockFailureRecovery(File target, IOException lockFailure) throws IOException {
		MpoCapture captured = captureLiveModel(project);
		MpoOperationState operationState = captured.operationState();
		Path recoveryCopy = persistRecoveryCopy(target, captured, operationState,
				new java.util.ArrayList<>(operationState.operations), null);
		return MpoConflictRecoveryException.lockUnavailable(recoveryCopy, lockFailure);
	}

	/**
	* The one save protocol shared by ordinary saves, recovery snapshots and
	* merges: capture the live model, build and replace the archive from that
	* detached capture with no model barrier held, then commit only if the live
	* model still equals what was captured.
	*/
	private void exportFileLocked(File target) throws Exception {
		long resolutionGeneration = requireCommittedSnapshot(project);
		protectPublisherOriginal(target.toPath());
		followNewerExternalDates(project);
		MpoCapture captured = captureLiveModel(project);
		if (resolutionGeneration != requireCommittedSnapshot(project))
			throw new IOException(Messages.getString("Message.saveRevisionNotConfirmed"));
		MpoOperationState operationState = captured.operationState();
		if (project.findTransientDocumentState(AggregateWitness.class) != null && Files.exists(target.toPath(), LinkOption.NOFOLLOW_LINKS))
			throw new IOException("Choose a new file for this read-only aggregate project");
		Long capturedOrigin = captured.header().nativeStart();
		String links = MpoExternalPredecessors.isStandalone(project) ? MpoExternalPredecessors.signature(captured) : null;
		MpoMergePreparation merge = target.isFile() && target.length() > 0L
				? prepareExternalMerge(target, captured, operationState, links) : null;
		MpoCapture output = captured;
		MpoTaskValues.Replay replay = null;
		boolean appliesExternalOperations = merge != null && merge.replayOperations().stream()
				.anyMatch(operation -> !merge.alreadyAppliedOperationIds().contains(operation.id()));
		// The capture already contains all local edits. Only materialize a second
		// project if the validated merge has something to add to that capture.
		if (merge != null && (appliesExternalOperations || !merge.extensions().entries.isEmpty()
				|| merge.ganttAnnotation() != captured.ganttAnnotation().current())) try (var _ = DocumentAdmission.begin()) {
			// Apply concurrent operations only to an isolated candidate that is never
			// accepted.  The live Project and its operation state are committed after the archive replace.
			Project outputProject = copyOfCapture(captured);
			boolean structural = merge.replayOperations().stream().anyMatch(op ->
				!merge.alreadyAppliedOperationIds().contains(op.id())
				&& ("task.create".equals(op.kind()) || "task.delete".equals(op.kind())));
			var beforeReplay = structural ? MpoTaskValues.capture(outputProject) : null;
			applyMergedOperationsOnEdt(outputProject, merge.replayOperations(), merge.alreadyAppliedOperationIds());
			if (structural) replay = new MpoTaskValues.Replay(beforeReplay, MpoTaskValues.capture(outputProject));
			merge.applyExtensions(outputProject);
			outputProject.restoreGanttAnnotation(merge.ganttAnnotation());
			// Merging may apply operations from a concurrent editor.  Serialize only
			// after that merge so content.xml and the journal describe the same state.
			output = captureModel(outputProject, MpoSidecarJson.serializeProject(outputProject));
			if (links != null && !links.equals(MpoExternalPredecessors.signature(output)))
				throw new MpoExternalPredecessors.Refusal("Message.saveExternalChanged");
		}
		if (merge != null) {
			operationState.operations.clear();
			operationState.operations.addAll(merge.mergedOperations());
			operationState.appliedOperationIds.clear();
			operationState.appliedOperationIds.addAll(merge.appliedOperationIds());
			operationState.remapTaskIds(MpoSidecarJson.readTaskIdentities(output.entries().get(TASK_IDENTITIES_ENTRY)));
		}
		File temporary = createTemporaryFile(target);
		boolean completed = false;
		try (OutputStream out = new FileOutputStream(temporary)) {
			MpoExternalMerge.writeCapture(output, out, operationState);
			completed = true;
		} finally {
			if (!completed) {
				TemporaryCleanupQueue.deleteOrEnqueue(temporary.toPath());
			}
		}
		boolean moved = false;
		try {
			if (merge != null) {
				// Validate before replacement; failures must also clean up the stage.
				verifyMergeApplicability(project, captured, merge.replayOperations(), merge.alreadyAppliedOperationIds());
			}
			if (!Objects.equals(capturedOrigin, MpoNativeOrigin.value(project)))
				throw new IOException("The native project start changed before replacement");
						protectPublisherOriginal(target.toPath());
			if (project.findTransientDocumentState(AggregateWitness.class) != null) {
				Project verified;
				try (var _ = DocumentAdmission.begin(); InputStream input = Files.newInputStream(temporary.toPath())) {
					verified = new MpoFileImporter().loadProject(input);
				}
				if (!aggregateRows(project).equals(aggregateRows(verified)) || !aggregateCalendarState(project).equals(aggregateCalendarState(verified)))
					throw new IOException("Staged aggregate values do not match the source project");
				if (!aggregateWitnessOf(captured).equals(aggregateWitnessOf(captureModel(project, MpoSidecarJson.serializeProject(project)))))
					throw new IOException("Read-only aggregate project changed during save");
				reserveReplacement(captured, resolutionGeneration);
				LegacyCcpmSampleRepair.publishNew(temporary.toPath(), target.toPath());
				TemporaryCleanupQueue.deleteOrEnqueue(temporary.toPath());
			} else {
				reserveReplacement(captured, resolutionGeneration);
				project.requireLastGoodFileKept(target);
				moveTemporary(temporary.toPath(), target.toPath());
			}
			moved = true;
		} finally {
			// A preflight or replacement failure must not leave a staged archive.
			// The destination was never touched when moveTemporary fails.
			if (!moved) TemporaryCleanupQueue.deleteOrEnqueue(temporary.toPath());
		}
		// Only this path was physically replaced; a later failed ACK must not change another path's baseline.
		MpoSidecarReceipts.remember(project, target.toPath(), output.metadata().documentId(),
			output.entries().get(MpoProjectNotes.ENTRY), output.metadata().progressLines(),
			sidecarReceiptEntries(output.entries()), MpoViewStateJson.taskCellWrapFields(output.entries().get(LAYOUT_ENTRY)));
		MpoNativeOrigin.remember(project, target.toPath(), output.entries().get(MpoNativeOrigin.ENTRY), output.serialized().xml(), links);
		// Serialization can take seconds, so the full comparison stays off the EDT.
		verifyLiveModelUnchanged(target, captured);
		MpoCapture committedCapture = output;
		MpoTaskValues.Replay acceptedReplay = replay;
		var committedTaskCellWraps = MpoViewStateJson.taskCellWrapFields(committedCapture.entries().get(LAYOUT_ENTRY));
		IoAction commit = () -> commitReplacedArchive(target, merge, operationState, appliesExternalOperations,
			committedCapture, committedTaskCellWraps, captured, acceptedReplay, resolutionGeneration);
		if (appliesExternalOperations) runOnModelThread(commit);
		else commit.run();
	}

	/**
	 * Linearize with a preceding ACK before entering filesystem code. If an
	 * earlier save already cleared a reverted edit during staging, do not
	 * replace its file with the stale staged values. Otherwise deny old ACKs
	 * from now on, even if the move later throws with an uncertain result.
	 */
	private void reserveReplacement(MpoCapture captured, long resolutionGeneration) throws IOException {
		requireCommittedSnapshot(project);
		boolean ready;
		try {
			ready = ProjectMutationState.coordinated(() -> {
				boolean sameLayout;
				try {
					sameLayout = layoutMatches(captured.entries().get(LAYOUT_ENTRY))
						&& MpoProjectSummaryVisibility.matches(project, captured.entries().get(MpoProjectSummaryVisibility.ENTRY));
				} catch (IOException failure) {
					throw new UncheckedIOException(failure);
				}
				if (!snapshotGenerationMatches(project, resolutionGeneration)
						|| !captured.header().matches(project) || !captured.taskValues().matches(project, false) || !sameLayout) return false;
				ticket = new Object();
				project.getOrCreateTransientDocumentState(LastReplacement.class, LastReplacement::new).ticket = ticket;
				return true;
			});
		} catch (UncheckedIOException failure) {
			throw failure.getCause();
		}
		if (!ready) throw new IOException("Project values changed while staging the MPO file");
	}

	private void commitReplacedArchive(File target, MpoMergePreparation merge,
			MpoOperationState plan, boolean appliesExternalOperations, MpoCapture committedCapture,
			java.util.Set<String> committedTaskCellWraps, MpoCapture captured, MpoTaskValues.Replay replay,
			long resolutionGeneration) throws IOException {
		try {
			ProjectMutationState.coordinated(() -> {
				try {
					commitReplacedArchiveCoordinated(target, merge, plan, appliesExternalOperations,
						committedCapture, committedTaskCellWraps, captured, replay, resolutionGeneration);
				} catch (IOException failure) {
					throw new UncheckedIOException(failure);
				}
			});
		} catch (UncheckedIOException failure) {
			throw failure.getCause();
		}
	}

	private void commitReplacedArchiveCoordinated(File target, MpoMergePreparation merge,
			MpoOperationState plan, boolean appliesExternalOperations, MpoCapture committedCapture,
			java.util.Set<String> committedTaskCellWraps, MpoCapture captured, MpoTaskValues.Replay replay,
			long resolutionGeneration) throws IOException {
		// The capture belongs to the original live document, not the detached merged
		// output. Progress actuals may change without producing a different journal scalar.
		if (!snapshotGenerationMatches(project, resolutionGeneration)
				|| authoredProgressChanged(captured.authoredProgressRevision()) || !captured.header().matches(project)
				|| hasUnjournaledChanges(project) || !captured.taskValues().matches(project, false)
				|| !layoutMatches(captured.entries().get(LAYOUT_ENTRY))
				|| !MpoProjectSummaryVisibility.matches(project, captured.entries().get(MpoProjectSummaryVisibility.ENTRY)))
			throw new MpoPartialApplyException(target.toPath(),
					new IOException("The project changed while it was being saved"));
		if (merge != null) {
			// This is deterministic after the isolated candidate succeeded.  No
			// mutation occurs on any read/write/move failure above.  If the final
			// in-memory phase fails, preserve the detached operation state and
			// expose a retryable, explicit partial-apply result.
			try {
				if (appliesExternalOperations)
					applyMergedOperationsOnEdt(project, merge.replayOperations(), merge.alreadyAppliedOperationIds());
				merge.applyExtensions(project);
			} catch (RuntimeException | IOException exception) {
				throw new MpoPartialApplyException(target.toPath(), exception);
			}
		}
		try {
			committedTaskValues = captured.taskValues().afterReplay(replay);
			committedLayout = captured.entries().get(LAYOUT_ENTRY);
			committedProjectSummaryVisibility = captured.entries().get(MpoProjectSummaryVisibility.ENTRY);
		} catch (IOException | RuntimeException failure) {
			throw new MpoPartialApplyException(target.toPath(), failure);
		}
		// The baseline describes the live model, never the MSPDI copy, whose values
		// can round differently and would then look like an edit on the next save.
		if (appliesExternalOperations) plan.capture(project);
		MpoExternalMerge.commitOperationState(project, plan);
		MpoExtensions extensions = project.getOrCreateTransientDocumentState(MpoExtensions.class, MpoExtensions::new);
		extensions.taskCellWrapFields = committedTaskCellWraps;
		for (String key : ACTIVE_SIDECAR_BASELINES) {
			byte[] value = committedCapture.entries().get(key);
			if (value == null) extensions.entries.remove(key);
			else extensions.entries.put(key, value.clone());
		}
		committedAuthoredProgressRevision = captured.authoredProgressRevision();
		committedResolutionGeneration = resolutionGeneration;
		committedHeader = captured.header();
		capturedGanttAnnotation = captured.ganttAnnotation();
		committedGanttAnnotation = committedCapture.ganttAnnotation().current();
		committed = true;
	}

	private boolean authoredProgressChanged(long capturedAuthoredProgressRevision) {
		return project.getMutationState().authoredProgressRevision() != capturedAuthoredProgressRevision;
	}

	/** Compares the model with the journal baseline; cheap enough for the EDT. */
	/** A column layout changed after the archive was written is not acknowledged as saved. */
	private boolean layoutMatches(byte[] written) throws IOException {
		return java.util.Arrays.equals(written, MpoViewStateJson.layoutJson(project));
	}

	private static boolean hasUnjournaledChanges(Project project) throws IOException {
		MpoOperationState probe = MpoExternalMerge.workingOperationStateFor(project);
		int before = probe.operations.size();
		probe.appendChanges(project);
		return probe.operations.size() != before;
	}

	private void verifyLiveModelUnchanged(File target, MpoCapture captured) throws IOException {
		String current;
		try {
			current = fingerprintOf(project);
		} catch (RuntimeException | IOException unreadable) {
			// A structural edit can invalidate the read itself.
			throw new MpoPartialApplyException(target.toPath(), unreadable);
		}
		if (authoredProgressChanged(captured.authoredProgressRevision()) || !captured.header().matches(project) || !captured.fingerprint().equals(current))
			throw new MpoPartialApplyException(target.toPath(),
					new IOException("The project changed while it was being saved"));
	}

	/**
	* Reads one stable generation of the live model and reserves its operation
	* IDs.  No lock is held while reading, because serialization can take seconds
	* and edits on the EDT must not wait for it.  The archive content itself is
	* read twice and compared instead, so an edit through any setter is detected
	* and no list of writers has to be kept complete.
	*/
	private static long requireCommittedSnapshot(Project project) throws IOException {
        // The native stream API reports invalid snapshot input as an IOException
        // with its underlying cause, on both the model thread and other callers.
        if (project == null)
            throw new IOException("Unable to serialize mpo project snapshot", new NullPointerException("project"));
		try { return project.getMutationState().committedSnapshotGeneration(); }
		catch (IllegalStateException speculative) {
			throw new IOException(Messages.getString("Message.saveRevisionNotConfirmed"), speculative);
		}
	}

	private static boolean snapshotGenerationMatches(Project project, long generation) {
		try { return project.getMutationState().committedSnapshotGeneration() == generation; }
		catch (IllegalStateException speculative) { return false; }
	}

	private static MpoCapture captureLiveModel(Project project) throws IOException {
		requireCommittedSnapshot(project);
		Exception last = null;
		for (int attempt = 0; attempt < CAPTURE_ATTEMPTS; attempt++) {
			try {
				MpoCapture captured = captureOnce(project);
				if (captured != null) return captured;
			} catch (UncheckedIOException exception) {
				throw exception.getCause();
			} catch (RuntimeException concurrentEdit) {
				// Reading a list while the EDT restructures it fails rather than tears.
				last = concurrentEdit;
			}
		}
		throw new IOException("The project kept changing while it was being saved; save again", last);
	}

	/** Validates an existing MPO merge target without replacing it or reserving live operation IDs. */
	@Override public void preflightSaveCandidate() throws IOException {
		if (project == null || fileName == null || fileName.isBlank())
			throw new IOException("MPO save preflight has no project or target");
		long committedGeneration = requireCommittedSnapshot(project);
		File target = new File(fileName);
		if (!target.isFile() || target.length() == 0L) return;
		followNewerExternalDates(project);
		MpoTaskValues taskValues = MpoTaskValues.capture(project);
		long revision = ProjectMutationState.coordinated(() -> project.getMutationState().authoredProgressRevision());
		MpoCapture base = captureModel(project, MpoSidecarJson.serializeProject(project));
		MpoOperationState operationState = MpoExternalMerge.workingOperationStateFor(project);
		operationState.appendChanges(project);
		ensureOperationCount(operationState.operations);
		operationState.remapTaskIds(MpoSidecarJson.readTaskIdentities(base.entries().get(TASK_IDENTITIES_ENTRY)));
		if (committedGeneration != requireCommittedSnapshot(project)
				|| revision != project.getMutationState().authoredProgressRevision()
				|| !base.header().matches(project) || !taskValues.matches(project, true)
				|| !base.fingerprint().equals(fingerprintOf(project)))
			throw new IOException("The project changed during linked MPO save preflight");
		MpoCapture captured = new MpoCapture(base.serialized(), base.entries(), base.metadata(), base.fingerprint(),
			operationState, revision, base.ganttAnnotation(), base.header(), taskValues);
		String links = MpoExternalPredecessors.isStandalone(project) ? MpoExternalPredecessors.signature(captured) : null;
		MpoMergePreparation merge = prepareExternalMerge(target, captured, operationState, links);
		if (merge != null)
			verifyMergeApplicability(project, captured, merge.replayOperations(), merge.alreadyAppliedOperationIds());
	}

	/** @return the capture, or {@code null} when the model changed while it was read */
	private static MpoCapture captureOnce(Project project) throws IOException {
		long committedGeneration = requireCommittedSnapshot(project);
		// Bracket both model reads, including ABA changes, without holding the coordinator during I/O.
		var taskValues = MpoTaskValues.capture(project);
		long authoredProgressRevision = ProjectMutationState.coordinated(
			() -> project.getMutationState().authoredProgressRevision());
		MpoCapture captured = captureModel(project, MpoSidecarJson.serializeProject(project));
		AggregateWitness witness = project.findTransientDocumentState(AggregateWitness.class);
		if (witness != null && !witness.fingerprint().equals(aggregateWitnessOf(captured)))
			throw new IOException("Read-only aggregate project changed; refusing to save inconsistent data");
		java.util.Map<Long, Long> taskIdentities = MpoSidecarJson.readTaskIdentities(captured.entries().get(TASK_IDENTITIES_ENTRY));
		MpoOperationState reservation = ProjectMutationState.coordinated(() -> {
			try {
				MpoOperationState working = MpoExternalMerge.workingOperationStateFor(project);
				working.appendChanges(project);
				ensureOperationCount(working.operations);
				return working;
			} catch (IOException exception) {
				throw new UncheckedIOException(exception);
			}
		});
		if (!captured.fingerprint().equals(fingerprintOf(project))) return null;
		reservation.remapTaskIds(taskIdentities);
		// Reserve live operation IDs only while this progress generation still matches
		// both content reads. A detached merge capture must not replace this witness.
		try {
			return ProjectMutationState.coordinated(() -> {
				if (project.getMutationState().committedSnapshotGeneration() != committedGeneration
						|| project.getMutationState().authoredProgressRevision() != authoredProgressRevision
						|| !captured.header().matches(project) || !taskValues.matches(project, true))
					return null;
				try {
					MpoExternalMerge.commitOperationState(project, reservation);
					return new MpoCapture(captured.serialized(), captured.entries(), captured.metadata(),
						captured.fingerprint(), reservation.copy(), authoredProgressRevision, captured.ganttAnnotation(), captured.header(), taskValues);
				} catch (IOException failure) {
					throw new UncheckedIOException(failure);
				}
			});
		} catch (UncheckedIOException failure) {
			throw failure.getCause();
		}
	}

	@FunctionalInterface
	private interface IoAction {
		void run() throws IOException;
	}

	private static void followNewerExternalDates(Project project) throws IOException {
		runOnModelThread(() -> MpoExternalPredecessors.followNewerDates(project));
	}

	private static void runOnModelThread(IoAction action) throws IOException {
		if (UiDispatch.isDispatchThread()) {
			action.run();
			return;
		}
		try {
			// A detached candidate is changed there too, and what that registers stays unpublished.
			UiDispatch.invokeAndWait(DocumentAdmission.onBehalfOfThisThread(() -> {
				try {
					action.run();
				} catch (IOException exception) {
					throw new UncheckedIOException(exception);
				}
			}));
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while applying merged MPO operations", exception);
		} catch (java.lang.reflect.InvocationTargetException exception) {
			if (exception.getCause() instanceof UncheckedIOException ioException)
				throw ioException.getCause();
			throw new IOException("Could not apply merged MPO operations", exception.getCause());
		}
	}

	@Override
	public void setReplaceDifferentDocument(boolean replaceDifferentDocument) {
		this.replaceDifferentDocument = replaceDifferentDocument;
	}

	/** Checks only in-memory save witnesses; the final dirty-flag acknowledgment revalidates. */
	@Override
	public boolean confirmSavedState() {
		return ProjectMutationState.coordinated(this::isSaveCurrentCoordinated);
	}

	private boolean isSaveCurrentCoordinated() {
		if (!committed || project == null) return false;
		if (!snapshotGenerationMatches(project, committedResolutionGeneration)) return false;
		LastReplacement last = project.findTransientDocumentState(LastReplacement.class);
		if (last == null
				|| last.ticket != ticket || authoredProgressChanged(committedAuthoredProgressRevision)
				|| !committedHeader.matches(project)) return false;
		try {
			return !hasUnjournaledChanges(project) && committedTaskValues.matches(project, false)
				&& layoutMatches(committedLayout)
				&& MpoProjectSummaryVisibility.matches(project, committedProjectSummaryVisibility);
		} catch (RuntimeException | IOException exception) {
			return false;
		}
	}

	@Override
	public boolean markSavedAfterConfirmation(Project savedProject) {
		if (!committed || savedProject == null || savedProject != project
				|| !snapshotGenerationMatches(savedProject, committedResolutionGeneration)) return false;
		return savedProject.markSavedIfCurrent(() -> {
			if (Thread.currentThread().isInterrupted() || !isSaveCurrentCoordinated()) return false;
			savedProject.acknowledgeGanttAnnotationSave(capturedGanttAnnotation, committedGanttAnnotation);
			return true;
		});
	}

	protected void verifyMergeApplicability(Project source, MpoCapture captured,
			java.util.List<OperationLog.Operation> operations,
			java.util.Set<String> alreadyAppliedOperationIds) throws IOException {
		if (operations.stream().allMatch(operation -> alreadyAppliedOperationIds.contains(operation.id()))) return;
		SerializedProjectXml preflightXml = MpoSidecarJson.serializeProject(source);
		try (var _ = DocumentAdmission.begin()) {
			Project preflight = copyProjectForTransaction(source, preflightXml.xml(),
				MpoAggregateAssignments.write(source, preflightXml), MpoNativeOrigin.eligible(source, preflightXml.xml()),
				captured.entries().get(RESOURCE_EXACT_VALUES_ENTRY)).project();
			MpoDependencyLags.restore(preflight, captured.entries().get(MpoDependencyLags.ENTRY),
				captured.entries().get(TASK_IDENTITIES_ENTRY));
			// Preflight is an internal validation pass.  Keep it independent from
			// the overridable commit-stage seam so an injected commit failure cannot
			// accidentally make the archive replacement happen later than intended.
			applyMergedOperationsOnEdtInternal(preflight, operations, alreadyAppliedOperationIds);
		}
	}

	/** Test seam for proving that a failed atomic replacement is non-destructive. */
	protected File createTemporaryFile(File target) throws IOException {
		return File.createTempFile(target.getName() + ".", ".tmp", target.getAbsoluteFile().getParentFile());
	}

	/** Replaces the destination only after the complete archive has been written. */
	protected void moveTemporary(Path temporary, Path target) throws IOException {
		SafeFileReplace.replaceDurably(temporary, target, true);
	}

	@Override
	public boolean saveProject(Project project, OutputStream out) throws Exception {
		requireCommittedSnapshot(project);
		followNewerExternalDates(project);
		MpoCapture captured = captureLiveModel(project);
		MpoExternalMerge.writeCapture(captured, out, captured.operationState());
		if (!captured.fingerprint().equals(fingerprintOf(project)))
			throw new IOException("The project changed while it was being saved");
		return true;
	}

private static void restoreDurationDefaults(Project project, byte[] bytes) throws IOException {
	JsonNode root = readTree(bytes);
	if (root == null || !root.isObject() || requiredInt(root, "version") != 1)
		throw new IOException("Invalid mpo duration defaults version");
	double minutesPerDay = requiredFiniteDouble(root, "minutesPerDay");
	double minutesPerWeek = requiredFiniteDouble(root, "minutesPerWeek");
	double daysPerMonth = requiredFiniteDouble(root, "daysPerMonth");
	int durationEnteredIn = requiredInt(root, "durationEnteredIn");
	int workUnit = requiredInt(root, "workUnit");
	// New native files store the three whole-number lengths exactly in MSPDI. If another
	// program edits that header, the edited lengths own all per-time material rates.
	// Older version-one sidecars without this marker keep their original behavior.
	DurationDefaults saved = new DurationDefaults(minutesPerDay, minutesPerWeek, daysPerMonth, durationEnteredIn, workUnit);
	JsonNode headerOwnsLengths = root.get("headerOwnsLengths");
	if (headerOwnsLengths != null && !headerOwnsLengths.isBoolean())
		throw new IOException("Invalid mpo duration defaults header ownership");
	if (headerOwnsLengths != null && headerOwnsLengths.booleanValue()) {
		DurationDefaults header = project.getDurationDefaults();
		saved = new DurationDefaults(header.minutesPerDay(), header.minutesPerWeek(), header.daysPerMonth(), durationEnteredIn, workUnit);
	}
	project.restoreImportedDurationDefaults(saved);
}

private static int requiredInt(JsonNode node, String name) throws IOException {
	JsonNode value = node.path(name);
	if (value.isMissingNode() || !value.isInt())
		throw new IOException("Missing or invalid " + name);
	return value.intValue();
}

private static double requiredFiniteDouble(JsonNode node, String name) throws IOException {
	JsonNode value = node.path(name);
	if (value.isMissingNode() || !value.isNumber())
		throw new IOException("Missing or invalid " + name);
	double d = value.asDouble();
	if (!Double.isFinite(d))
		throw new IOException("Non-finite " + name);
	return d;
}

	/** Protect schedule data while excluding open-path identity and per-user layout. */
	private static String aggregateWitnessOf(MpoCapture capture) throws IOException {
		try {
			var document = MspdiProjectBoundary.parseSecureDocument(capture.serialized().xml());
			var root = document.getDocumentElement();
			for (var node = root.getFirstChild(); node != null;) {
				var next = node.getNextSibling();
				if (node instanceof org.w3c.dom.Element element && java.util.Set.of("Name", "Title", "CurrentDate").contains(element.getLocalName()))
					root.removeChild(node);
				node = next;
			}
			var transformerFactory = javax.xml.transform.TransformerFactory.newInstance();
			transformerFactory.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
			var xml = new ByteArrayOutputStream();
			transformerFactory.newTransformer().transform(new javax.xml.transform.dom.DOMSource(document), new javax.xml.transform.stream.StreamResult(xml));
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			digest.update(xml.toByteArray());
			for (String name : java.util.List.of(MpoAggregateAssignments.ENTRY, TASK_SCHEDULES_ENTRY, TASK_SPLITS_ENTRY,
					TASK_LEVELING_OPTIONS_ENTRY, BASELINE_PROFILES_ENTRY, ASSIGNMENT_LEVELING_SPLITS_ENTRY)) {
				byte[] value = capture.entries().get(name);
				if (value == null) continue;
				if (MpoAggregateAssignments.ENTRY.equals(name)) {
					var aggregate = (ObjectNode) readTree(value);
					aggregate.remove("xmlSha256");
					value = jsonBytes(aggregate);
				}
				digest.update(name.getBytes(StandardCharsets.UTF_8));
				digest.update(value);
			}
			return java.util.HexFormat.of().formatHex(digest.digest());
		} catch (IOException e) { throw e; }
		catch (Exception e) { throw new IOException("Cannot validate aggregate project witness", e); }
	}
	private static String fingerprintOf(Project project) throws IOException {
		return captureModel(project, MpoSidecarJson.serializeProject(project)).fingerprint();
	}

	/** Reads everything an archive takes from the model, into detached bytes. */
	private static MpoCapture captureModel(Project project, SerializedProjectXml serialized) throws IOException {
		byte[] projectXml = serialized.xml();
		java.util.LinkedHashMap<String, byte[]> entries = new java.util.LinkedHashMap<>();
		CriticalChainService.Settings ccpm = existingCcpm(project);
		CriticalChainService.Baseline baseline = ccpm == null ? null : new CriticalChainService().findBaseline(project);
		String taskIdentities = MpoSidecarJson.taskIdentitiesFor(project, projectXml);
		PlanGenerations plans = PlanGenerations.read(project);
		if (plans.active() != null || !plans.archived().isEmpty()) {
			if (plans.active() != null) {
				if (!plans.active().baseline().equals(baseline))
					throw new IOException("Inconsistent CCPM plan generation");
				plans = MpoPlanIdentities.forExport(plans,
					MpoSidecarJson.readTaskIdentities(taskIdentities.getBytes(StandardCharsets.UTF_8)),
					MpoSidecarJson.resourceIdentitiesForMpo(project));
				baseline = plans.active().baseline();
			}
			entries.put(CCPM_GENERATIONS_ENTRY, MpoPlanGenerationsJson.write(plans));
		}
		var settings = ccpm == null ? null : ccpm.copy();
		var progress = project.getProgressLineSettings();
		var annotation = project.getGanttAnnotationState();
		byte[] origin = MpoNativeOrigin.encode(project, projectXml);
		if (origin != null) entries.put(MpoNativeOrigin.ENTRY, origin);
		byte[] civilFinish = MpoCivilFinishDay.capture(project, projectXml);
		if (civilFinish != null) entries.put(MpoCivilFinishDay.ENTRY, civilFinish);
		boolean newTasksManual = project.isNewTasksManual();
		byte[] modelSettings = MpoManifest.settingsXml(settings, baseline, progress, null, newTasksManual).getBytes(StandardCharsets.UTF_8);
		entries.put(SETTINGS_ENTRY, annotation.current() == null ? modelSettings
			: MpoManifest.settingsXml(settings, baseline, progress, annotation.current(), newTasksManual).getBytes(StandardCharsets.UTF_8));
		byte[] layout = MpoViewStateJson.layoutJson(project);
		if (layout != null) entries.put(LAYOUT_ENTRY, layout);
		// Filled from the operation plan when written; the journal is not model content.
		entries.put(OPERATIONS_ENTRY, new byte[0]);
		entries.put(TASK_IDENTITIES_ENTRY, taskIdentities.getBytes(StandardCharsets.UTF_8));
		entries.put(MpoDependencyLags.ENTRY, MpoDependencyLags.capture(project, taskIdentities));
		entries.put(VISIBILITY_ENTRY, MpoViewStateJson.visibilityJson(project, taskIdentities));
		entries.put(TASK_SPLITS_ENTRY, MpoTaskExtensionsJson.taskSplitsJson(project, taskIdentities));
		entries.put(TASK_LEVELING_OPTIONS_ENTRY, MpoTaskExtensionsJson.taskLevelingOptionsJson(project, taskIdentities));
		entries.put(TASK_TEXT_STYLES_ENTRY, MpoTaskExtensionsJson.taskTextStylesJson(project, taskIdentities));
		byte[] markedTasks = MpoTaskExtensionsJson.taskMarkedJson(project, taskIdentities);
		if (markedTasks != null) entries.put(TASK_MARKED_ENTRY, markedTasks);
		byte[] exactTaskValues = MpoTaskExtensionsJson.taskExactValuesJson(project, taskIdentities);
		if (exactTaskValues != null) entries.put(TASK_EXACT_VALUES_ENTRY, exactTaskValues);
		byte[] exactResourceValues = MpoTaskExtensionsJson.resourceExactValuesJson(project,
			MpoSidecarJson.resourceIdentitiesForMpo(project));
		if (exactResourceValues != null) entries.put(RESOURCE_EXACT_VALUES_ENTRY, exactResourceValues);
		byte[] sheetTextStyles = MpoViewStateJson.sheetTextStylesJson(project);
		if (sheetTextStyles != null) entries.put(SHEET_TEXT_STYLES_ENTRY, sheetTextStyles);
		byte[] projectSummary = MpoProjectSummaryVisibility.write(project);
		if (projectSummary != null) entries.put(MpoProjectSummaryVisibility.ENTRY, projectSummary);
		byte[] sheetColumnWraps = MpoViewStateJson.sheetColumnWrapsJson(project);
		if (sheetColumnWraps != null) entries.put(SHEET_COLUMN_WRAPS_ENTRY, sheetColumnWraps);
		byte[] exactAssignmentValues = MpoAssignmentExactValues.capture(project, projectXml, serialized.assignmentUids());
		if (exactAssignmentValues != null) entries.put(MpoAssignmentExactValues.ENTRY, exactAssignmentValues);
		byte[] aggregates = MpoAggregateAssignments.write(project, serialized);
		if (aggregates != null) entries.put(MpoAggregateAssignments.ENTRY, aggregates);
		entries.put(TASK_SCHEDULES_ENTRY, MpoTaskSchedulesJson.taskSchedulesJson(project, taskIdentities));
		entries.put(BASELINE_PROFILES_ENTRY, MpoBaselineProfilesJson.baselineProfilesJson(project, taskIdentities,
					MpoSidecarJson.resourceIdentitiesForMpo(project)));
			entries.put(ASSIGNMENT_LEVELING_SPLITS_ENTRY, MpoTaskExtensionsJson.assignmentLevelingSplitsJson(project, serialized.assignmentUids()));
			byte[] pertManualPositions = MpoViewStateJson.pertManualPositionsJson(project, taskIdentities);
			if (pertManualPositions != null) entries.put(PERT_MANUAL_POSITIONS_ENTRY, pertManualPositions);
			byte[] ganttDrawings = MpoViewStateJson.ganttDrawingsJson(project, taskIdentities);
			if (ganttDrawings != null) entries.put(GANTT_DRAWINGS_ENTRY, ganttDrawings);
		var writtenBarFormats = project.getGanttBarFormatOverrides().snapshot();
		byte[] ganttBarFormats = MpoGanttBarFormats.capture(project, writtenBarFormats, taskIdentities);
		if (ganttBarFormats != null) entries.put(MpoGanttBarFormats.ENTRY, ganttBarFormats);
DurationDefaults durationDefaults = project.getDurationDefaults();
			ObjectNode durationDefaultsNode = JSON.createObjectNode();
			durationDefaultsNode.put("version", 1);
			durationDefaultsNode.put("headerOwnsLengths", true);
			durationDefaultsNode.put("minutesPerDay", durationDefaults.minutesPerDay());
			durationDefaultsNode.put("minutesPerWeek", durationDefaults.minutesPerWeek());
			durationDefaultsNode.put("daysPerMonth", durationDefaults.daysPerMonth());
			durationDefaultsNode.put("durationEnteredIn", durationDefaults.durationEnteredIn());
			durationDefaultsNode.put("workUnit", durationDefaults.workUnit());
			entries.put(DURATION_DEFAULTS_ENTRY, MpoFileImporter.jsonBytes(durationDefaultsNode));
		MpoExtensions retained = project.findTransientDocumentState(MpoExtensions.class);
		byte[] workBoard = WorkBoardCodec.capture(project, MpoSidecarJson.readTaskIdentities(
				taskIdentities.getBytes(StandardCharsets.UTF_8)),
				project.findWorkBoardData() == null ? java.util.Map.of() : MpoSidecarJson.resourceIdentitiesForMpo(project),
				retained == null ? null : retained.entries.get(WorkBoardCodec.ENTRY));
		if (workBoard != null) entries.put(WorkBoardCodec.ENTRY, workBoard);
		byte[] calendarOptions = MpoCalendarOptions.capture(project, projectXml);
		if (calendarOptions != null) entries.put(MpoCalendarOptions.ENTRY, calendarOptions);
						entries.put(CCPM_HISTORY_ENTRY, ccpmHistoryJson(project));
		MpoExtensions extensions = project.findTransientDocumentState(MpoExtensions.class);
		Map<String, String> writtenPresets = project.snapshotCustomReportPresets();
		byte[] reportPresets = MpoReportPresets.capture(writtenPresets,
			extensions == null ? null : extensions.entries.get(MpoReportPresets.ENTRY));
		if (reportPresets != null) entries.put(MpoReportPresets.ENTRY, reportPresets);
		MpoProjectFields.Values writtenFields = MpoProjectFields.Values.of(project);
		byte[] projectFields = MpoProjectFields.capture(writtenFields,
			extensions == null ? null : extensions.entries.get(MpoProjectFields.ENTRY));
		if (projectFields != null) entries.put(MpoProjectFields.ENTRY, projectFields);
		byte[] views = Mpp14SourceData.saveViews(project);
		if (views != null) entries.put(MPP_VIEWS_ENTRY, views);
		byte[] mppDocument = MpoMppDocumentFields.capture(project);
		if (mppDocument != null) entries.put(MpoMppDocumentFields.ENTRY, mppDocument);
		byte[] mppResources = MpoMppResourceFields.capture(project);
		if (mppResources != null) entries.put(MpoMppResourceFields.ENTRY, mppResources);
		byte[] externalDates = MpoExternalPredecessors.captureDates(project);
		if (externalDates != null) entries.put(MpoExternalPredecessors.DATES_ENTRY, externalDates);
		if (extensions != null) for (java.util.Map.Entry<String, byte[]> extension : extensions.entries.entrySet()) {
			if (MpoReportPresets.ENTRY.equals(extension.getKey()) || MpoProjectFields.ENTRY.equals(extension.getKey())
					|| MPP_VIEWS_ENTRY.equals(extension.getKey()) || MpoMppDocumentFields.ENTRY.equals(extension.getKey()) || MpoMppResourceFields.ENTRY.equals(extension.getKey())
					|| MpoExternalPredecessors.DATES_ENTRY.equals(extension.getKey())
					|| MpoAggregateAssignments.ENTRY.equals(extension.getKey())
					|| MpoNativeOrigin.ENTRY.equals(extension.getKey())
					|| MpoCivilFinishDay.ENTRY.equals(extension.getKey())) continue;
			// This sidecar is regenerated from the current transient document state above.
			// Never let bytes retained from an older archive override a move or a clear.
			if (PERT_MANUAL_POSITIONS_ENTRY.equals(extension.getKey())) continue;
			if (GANTT_DRAWINGS_ENTRY.equals(extension.getKey())) continue;
			if (MpoGanttBarFormats.ENTRY.equals(extension.getKey())) continue;
if (DURATION_DEFAULTS_ENTRY.equals(extension.getKey())) continue;
			if (MIMETYPE_ENTRY.equals(extension.getKey()) || MANIFEST_ENTRY.equals(extension.getKey()) || META_ENTRY.equals(extension.getKey()) || SETTINGS_ENTRY.equals(extension.getKey()) || CCPM_HISTORY_ENTRY.equals(extension.getKey()) || LAYOUT_ENTRY.equals(extension.getKey()) || VISIBILITY_ENTRY.equals(extension.getKey()) || TASK_SPLITS_ENTRY.equals(extension.getKey()) || TASK_LEVELING_OPTIONS_ENTRY.equals(extension.getKey()) || TASK_TEXT_STYLES_ENTRY.equals(extension.getKey()) || TASK_MARKED_ENTRY.equals(extension.getKey()) || TASK_EXACT_VALUES_ENTRY.equals(extension.getKey()) || RESOURCE_EXACT_VALUES_ENTRY.equals(extension.getKey()) || SHEET_TEXT_STYLES_ENTRY.equals(extension.getKey()) || SHEET_COLUMN_WRAPS_ENTRY.equals(extension.getKey()) || MpoProjectSummaryVisibility.ENTRY.equals(extension.getKey()) || TASK_SCHEDULES_ENTRY.equals(extension.getKey()) || BASELINE_PROFILES_ENTRY.equals(extension.getKey()) || ASSIGNMENT_LEVELING_SPLITS_ENTRY.equals(extension.getKey()) || PROJECT_ENTRY.equals(extension.getKey()) || OPERATIONS_ENTRY.equals(extension.getKey()) || TASK_IDENTITIES_ENTRY.equals(extension.getKey()) || MpoDependencyLags.ENTRY.equals(extension.getKey()) || extension.getKey().startsWith(EMBEDDED_PROJECT_PREFIX)) continue;
			if (MpoCalendarOptions.ENTRY.equals(extension.getKey())) continue;
			if (MpoFormatVersion.MANUAL_COST_ENTRY.equals(extension.getKey()) || CCPM_GENERATIONS_ENTRY.equals(extension.getKey())) continue;
			if (MpoAssignmentExactValues.ENTRY.equals(extension.getKey())) continue;
			if (WorkBoardCodec.ENTRY.equals(extension.getKey())) continue;
			entries.put(extension.getKey(), extension.getValue().clone());
		}
		historicalTasks(entries.get(HISTORICAL_FLAT_ENTRY), projectXml);
		// Write the live note after all passive bytes so a prior value cannot revive a clear.
		byte[] note = MpoProjectNotes.capture(project, extensions != null && extensions.entries.containsKey(MpoProjectNotes.ENTRY));
		if (note != null) entries.put(MpoProjectNotes.ENTRY, note);
		MpoDocumentMetadata metadata = new MpoDocumentMetadata(project.getDocumentId(), project.getUniqueId(),
				String.valueOf(project.getName()), project.getSharedResourcePoolFile(),
				project.getSharedResourcePoolProjectId(), project.isStatusDateSet() ? project.getStatusDate() : 0L,
				MpoEmbeddedProjects.embeddedSourcesFor(project), progress);
		return new MpoCapture(serialized, entries, metadata, fingerprint(projectXml, entries, metadata, modelSettings),
			null, -1L, annotation, MpoCapture.ProjectHeader.of(project, writtenFields, writtenPresets, writtenBarFormats), null);
	}

	/** The journal and the independently acknowledged Gantt annotation are not scheduling edits. */
	static String fingerprint(byte[] projectXml, java.util.Map<String, byte[]> entries,
			MpoDocumentMetadata metadata, byte[] modelSettings) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			digest.update(metadata.toString().getBytes(StandardCharsets.UTF_8));
			// The serializer stamps the wall clock here; that is not model content.
			digest.update(SERIALIZER_CLOCK.matcher(new String(projectXml, StandardCharsets.UTF_8)).replaceAll("")
				.getBytes(StandardCharsets.UTF_8));
			for (java.util.Map.Entry<String, byte[]> entry : entries.entrySet()) {
				digest.update((byte) 0);
				digest.update(entry.getKey().getBytes(StandardCharsets.UTF_8));
				digest.update((byte) 0);
				// Archive authenticity witnesses retain the literal serialized XML. In the
				// live-model receipt, compare the semantic civil value instead, so its archive
				// witness cannot reintroduce a CurrentDate stamp normalized just above.
				digest.update(SETTINGS_ENTRY.equals(entry.getKey()) ? modelSettings
					: comparableSidecar(entry.getKey(), entry.getValue()));
			}
			return java.util.HexFormat.of().formatHex(digest.digest());
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is required by the Java runtime", exception);
		}
	}

	/** Writes a detached capture; only linked files are read, and no model state. */
	static void ensureOperationCount(java.util.Collection<OperationLog.Operation> operations) throws IOException {
		if (operations != null && operations.size() > MAX_OPERATION_COUNT)
			throw new IOException("MPOF operation log exceeds " + MAX_OPERATION_COUNT + " operations");
	}

	/** Creates a detached operation-state plan.  Callers commit it only after
		* their output transaction has completed successfully. */
		/** The candidate written to an existing file: the document as reopening the capture would show it. */
		private Project copyOfCapture(MpoCapture captured) throws IOException {
			byte[] origin = captured.entries().get(MpoNativeOrigin.ENTRY);
			TransactionProject transaction = copyProjectForTransaction(project, captured.serialized().xml(),
				captured.entries().get(MpoAggregateAssignments.ENTRY), MpoNativeOrigin.activeInput(origin),
				captured.entries().get(RESOURCE_EXACT_VALUES_ENTRY));
			Project copy = transaction.project();
			MpoNativeOrigin.restoreDeclaration(copy, origin);
			MpoViewStateJson.restoreVisibility(copy, captured.entries().get(VISIBILITY_ENTRY));
			copy.restoreGanttAnnotation(captured.ganttAnnotation().current());
			// Use the immutable value that produced settings.xml, not a later edit to the live project.
			copy.setProgressLineSettings(captured.metadata().progressLines());
			// content.xml stores whole seconds; the manifest value is the exact native instant.
			copy.restoreStatusDate(captured.metadata().statusDate());
			byte[] taskIdentitiesBytes = captured.entries().get(TASK_IDENTITIES_ENTRY);
			String taskIdentitiesStr = taskIdentitiesBytes == null ? null : new String(taskIdentitiesBytes, StandardCharsets.UTF_8);
			MpoDependencyLags.restore(copy, captured.entries().get(MpoDependencyLags.ENTRY), taskIdentitiesBytes);
			restoreTaskExtensions(copy, captured.entries(), taskIdentitiesStr, transaction.importer(), captured.serialized().xml());
			byte[] plans = captured.entries().get(CCPM_GENERATIONS_ENTRY);
			if (plans != null) {
				var generations = MpoPlanGenerationsJson.read(plans);
				generations.restore(copy);
				new CriticalChainService().restoreBaseline(copy,
					generations.active() == null ? null : generations.active().baseline());
			}
			return copy;
		}

	private record TransactionProject(Project project, MicrosoftImporter importer) {}

	private TransactionProject copyProjectForTransaction(Project source, byte[] xml, byte[] aggregates, Long origin,
			byte[] resourceValues) throws IOException {
		MicrosoftImporter delegate = new MicrosoftImporter();
		delegate.setFileName(PROJECT_ENTRY);
		// Native unassigned Work belongs to the MPO task extension, not this XML snapshot.
		delegate.setEmbeddedMpoSnapshot(MpoExternalPredecessors.isStandalone(source));
		delegate.setAggregateSidecar(MpoAggregateAssignments.read(aggregates, xml));
		delegate.setImportTaskWorkSplits(false);
		delegate.setNativeForwardInput(origin);
		delegate.setNativeResourceKinds(MpoTaskExtensionsJson.resourceKinds(resourceValues));
		delegate.setProjectFactory(projectFactory == null ? ProjectFactory.getInstance() : projectFactory);
		try (InputStream in = new ByteArrayInputStream(xml)) {
			Project copy = delegate.loadProject(in);
			copy.setDocumentId(source.getDocumentId());
			copy.setUniqueId(source.getUniqueId());
			copy.setFileName(source.getFileName());
			copy.setMaster(source.isMaster());
			copy.setLocal(source.isLocal());
			copy.setReadOnly(source.isReadOnly());
			copy.setSharedResourcePoolFile(source.getSharedResourcePoolFile());
			copy.setSharedResourcePoolProjectId(source.getSharedResourcePoolProjectId());
			copy.setFieldArray(source.getFieldArray());
			CriticalChainService service = new CriticalChainService();
			CriticalChainService.Settings settings = service.findSettings(source);
			if (settings != null)
				copy.getOrCreateTransientDocumentState(CriticalChainService.Settings.class, settings::copy);
			CriticalChainService.Baseline baseline = service.findBaseline(source);
			if (baseline != null)
				copy.getOrCreateTransientDocumentState(CriticalChainService.Baseline.class,
					() -> new CriticalChainService.Baseline(baseline.projectFinishMillis(), baseline.projectBufferMillis(),
						baseline.bufferFraction(), baseline.criticalTaskIds(), baseline.feedingTaskStartMillis(),
						baseline.feedingBufferMillis(), baseline.allResources(), baseline.resourceIds(), baseline.observationId()));
			CriticalChainBufferHistory history = source.findTransientDocumentState(CriticalChainBufferHistory.class);
			if (history != null) {
				CriticalChainBufferHistory clonedHistory = copy.getOrCreateTransientDocumentState(
					CriticalChainBufferHistory.class, CriticalChainBufferHistory::new);
				for (CriticalChainBufferHistory.Point point : history.points()) clonedHistory.add(point);
				for (CriticalChainBufferHistory.Retraction retraction : history.retractions()) clonedHistory.recordRetraction(retraction);
			}
			MpoExtensions extensions = source.findTransientDocumentState(MpoExtensions.class);
			if (extensions != null) {
				MpoExtensions cloned = copy.getOrCreateTransientDocumentState(MpoExtensions.class, MpoExtensions::new);
				for (java.util.Map.Entry<String, byte[]> entry : extensions.entries.entrySet())
					cloned.entries.put(entry.getKey(), entry.getValue().clone());
			}
			return new TransactionProject(copy, delegate);
		} catch (Exception exception) {
			if (exception instanceof IOException io) throw io;
			throw new IOException("Unable to create isolated MPO transaction project", exception);
		}
	}

	static java.util.List<OperationLog.Operation> remapTaskOperations(java.util.List<OperationLog.Operation> operations, java.util.Map<Long, Long> identities) {
		java.util.List<OperationLog.Operation> result = new java.util.ArrayList<>(operations.size());
		for (OperationLog.Operation operation : operations) {
			java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>(operation.payload());
			for (String key : java.util.List.of("legacyUniqueId", "parentLegacyUniqueId", "predecessorLegacyUniqueId", "successorLegacyUniqueId", "taskLegacyUniqueId")) {
				Object raw = payload.get(key);
				if (raw instanceof Number) {
					Long mapped = identities.get(Long.valueOf(((Number) raw).longValue()));
					if (mapped != null) payload.put(key, mapped);
				}
			}
			result.add(new OperationLog.Operation(operation.id(), operation.actorId(), operation.sequence(), operation.parents(), operation.kind(), operation.entityId(), payload));
		}
		return result;
	}

	/** Sidecars whose file baseline is kept per path; notes keep their own digest receipt. */
	private static java.util.Map<String, byte[]> sidecarReceiptEntries(java.util.Map<String, byte[]> entries) {
		java.util.Map<String, byte[]> result = new java.util.LinkedHashMap<>();
		for (String key : ACTIVE_SIDECAR_BASELINES)
			if (!MpoProjectNotes.ENTRY.equals(key)) result.put(key, comparableSidecar(key, entries.get(key)));
		return result;
	}

	/** The XML snapshot witness authenticates the declaration but is not part of its semantic identity. */
	private static byte[] comparableSidecar(String key, byte[] raw) {
		return MpoCivilFinishDay.ENTRY.equals(key) ? MpoCivilFinishDay.comparisonBytes(raw) : raw;
	}

	private boolean knowsRemoteSidecar(MpoExtensions baselineExtensions, File target, String key, byte[] remote) {
		if (MpoProjectNotes.ENTRY.equals(key)) return MpoSidecarReceipts.knowsNotes(project, target.toPath(), remote);
		Boolean known = MpoSidecarReceipts.knowsSidecar(project, target.toPath(), key, remote);
		if (known != null) return known;
		// A stream or unresolvable path has no receipt; keep the document-wide baseline there.
		byte[] base = baselineExtensions == null ? null : baselineExtensions.entries.get(key);
		return java.util.Arrays.equals(comparableSidecar(key, base), remote);
	}

	private MpoMergePreparation prepareExternalMerge(File target, MpoCapture captured, MpoOperationState local, String links) throws IOException {
		ExternalMpo external = MpoExternalMerge.externalOperations(target);
		// An explicit Save As over another document replaces it; there is nothing to merge.
		if (replaceDifferentDocument && !(local.documentId.equals(external.document().documentId())
				&& local.documentId.equals(external.manifestDocumentId()))) return null;
		if (!local.documentId.equals(external.document().documentId())) throw new IOException("Cannot merge mpo files with different document IDs");
		if (!local.documentId.equals(external.manifestDocumentId())) throw new IOException("Cannot merge mpo with mismatched manifest document ID");
		if (!MpoNativeOrigin.canWriteLinks(project, target.toPath(), links, external.externalLinks()))
			throw new MpoExternalPredecessors.Refusal("Message.saveExternalChanged");
		// The numeric Project unique id is an in-memory/importer identifier and is
		// intentionally not used as a collaboration identity: MSPDI reloads may
		// allocate a different value for the same document.  The stable mpo
		// documentId above is the authoritative identity at this boundary.
		java.util.List<OperationLog.Operation> all = new java.util.ArrayList<OperationLog.Operation>(local.operations);
		java.util.Set<String> locallyAppliedOperationIds = new java.util.LinkedHashSet<String>(local.appliedOperationIds);
		all.addAll(external.taskIdentities() == null ? external.document().operations()
			: remapTaskOperations(external.document().operations(), external.taskIdentities()));
		if (all.size() > MAX_OPERATION_COUNT)
			throw new IOException("MPOF merged operation log exceeds " + MAX_OPERATION_COUNT + " operations");
		try {
			OperationLog.MergeResult merged = new OperationLog().merge(all);
			// New operations carry no parents and each session has its own actor, so the log alone
			// reports an edit as concurrent with the history it was made on top of.
			java.util.List<OperationLog.Conflict> conflicts = merged.conflicts().stream()
					.filter(conflict -> conflict.operationIds().stream().noneMatch(local.loadedOperationIds::contains))
					.toList();
			java.util.List<MpoMergePlan.Conflict> planConflicts = conflicts.stream()
					.map(conflict -> new MpoMergePlan.Conflict(conflict.entityId(),
							"Concurrent " + conflict.kind() + " operations: " + conflict.operationIds()))
					.toList();
			java.util.List<OperationLog.Conflict> allConflicts = new java.util.ArrayList<>(conflicts);
			byte[] nativeLocal = captured.entries().get(MpoNativeOrigin.ENTRY);
			byte[] nativeRemote = external.extensions().entries.get(MpoNativeOrigin.ENTRY);
			if (!MpoNativeOrigin.canWrite(project, target.toPath(), nativeLocal, nativeRemote, external.rawBoundary()))
				allConflicts.add(new OperationLog.Conflict("mpo-sidecar:" + MpoNativeOrigin.ENTRY,
					"native project origin", java.util.List.of()));
			// The baseline is what this owner last read or wrote at this target. A recovery
			// snapshot or Save As writes another file and must not move it (#2719).
			MpoExtensions baselineExtensions = project.findTransientDocumentState(MpoExtensions.class);
			for (String key : ACTIVE_SIDECAR_BASELINES) {
				byte[] remote = comparableSidecar(key, external.extensions().entries.get(key));
				byte[] current = comparableSidecar(key, captured.entries().get(key));
				if (!java.util.Arrays.equals(current, remote) && !knowsRemoteSidecar(baselineExtensions, target, key, remote)) {
					String entity = "mpo-sidecar:" + key;
					allConflicts.add(new OperationLog.Conflict(entity, "sidecar", java.util.List.of()));
				}
			}
			var remoteTaskWraps = external.extensions().taskCellWrapFields;
			var currentTaskWraps = MpoViewStateJson.taskCellWrapFields(captured.entries().get(LAYOUT_ENTRY));
			Boolean knownTaskWraps = MpoSidecarReceipts.knowsTaskCellWraps(project, target.toPath(), remoteTaskWraps);
			if (knownTaskWraps == null) knownTaskWraps = (baselineExtensions == null ? java.util.Set.of()
				: baselineExtensions.taskCellWrapFields).equals(remoteTaskWraps);
			if (!knownTaskWraps && !currentTaskWraps.equals(remoteTaskWraps)) {
				allConflicts.add(new OperationLog.Conflict("mpo-sidecar:" + LAYOUT_ENTRY + "#wrapCell",
						"sidecar", java.util.List.of()));
			}
			// No operation or pending-choice marker covers progress lines. Never silently
			// overwrite an unobserved remote value, including an explicit clear.
			var remoteProgress = external.gantt().progressLines();
			if (!Objects.equals(captured.metadata().progressLines(), remoteProgress)
					&& !MpoSidecarReceipts.knowsProgressLines(project, target.toPath(), remoteProgress))
				allConflicts.add(new OperationLog.Conflict("mpo-sidecar:" + SETTINGS_ENTRY + "#progressLines",
					"sidecar", java.util.List.of()));
			var localAnnotation = captured.ganttAnnotation();
			var remoteAnnotation = external.gantt().annotation();
			var mergedAnnotation = localAnnotation.current();
			if (remoteAnnotation != null && remoteAnnotation != localAnnotation.saved()
					&& remoteAnnotation != localAnnotation.current()) {
				if (!localAnnotation.pending()) mergedAnnotation = remoteAnnotation;
				else allConflicts.add(new OperationLog.Conflict("mpo-sidecar:" + SETTINGS_ENTRY + "#ganttAnnotation",
					"sidecar", java.util.List.of()));
			}
			if (allConflicts.size() != conflicts.size()) {
				java.util.Set<String> alreadyPlanned = planConflicts.stream().map(MpoMergePlan.Conflict::entryName)
						.collect(java.util.stream.Collectors.toSet());
				java.util.List<MpoMergePlan.Conflict> extendedConflicts = new java.util.ArrayList<>(planConflicts);
				for (OperationLog.Conflict conflict : allConflicts) if (alreadyPlanned.add(conflict.entityId()))
					extendedConflicts.add(new MpoMergePlan.Conflict(conflict.entityId(),
						"Concurrent MPO sidecar changes require manual resolution"));
				planConflicts = extendedConflicts;
			}
			java.util.List<MpoMergePlan.Operation> plannedOperations = merged.ready().stream()
					.filter(operation -> external.document().appliedOperationIds().contains(operation.id()))
					.filter(operation -> !locallyAppliedOperationIds.contains(operation.id()))
					.map(operation -> new MpoMergePlan.Operation(operation.id(), MpoMergePlan.Action.UPDATE))
					.toList();
			MpoMergePlan plan = MpoExternalMerge.planFor(external.snapshot(), plannedOperations, planConflicts);
			if (!allConflicts.isEmpty()) {
				java.util.List<OperationLog.Operation> conflictOperations = new java.util.ArrayList<>(merged.ready());
				conflictOperations.addAll(merged.pending());
				Path recoveryCopy = persistRecoveryCopy(target, captured, local, conflictOperations,
						external.extensions());
				throw new MpoConflictRecoveryException(recoveryCopy, allConflicts);
			}
			MpoExternalMerge.validateMergePlan(plan);
			// The snapshot already contains every local operation.  Replaying that
			// history is not idempotent for moves (the original parent may no longer
			// exist), so apply only operations introduced by the external archive.
		// A causally dependent external operation still sees its local parent in
			// the current snapshot.
			java.util.Set<String> mergedAppliedIds = new java.util.LinkedHashSet<String>(locallyAppliedOperationIds);
			mergedAppliedIds.addAll(external.document().appliedOperationIds());
			java.util.List<OperationLog.Operation> replayOperations = merged.ready().stream()
					.filter(operation -> mergedAppliedIds.contains(operation.id()))
					.toList();
			java.util.List<OperationLog.Operation> mergedOperations = new java.util.ArrayList<>(merged.ready());
			mergedOperations.addAll(merged.pending());
			// applyExtensions uses putIfAbsent. Drop already retained entries here
			// so large baseline profiles are not held twice while staging.
			if (baselineExtensions != null)
				external.extensions().entries.keySet().removeAll(baselineExtensions.entries.keySet());
			return new MpoMergePreparation(replayOperations, mergedOperations, locallyAppliedOperationIds,
					mergedAppliedIds, external.extensions(), mergedAnnotation);
		} catch (IllegalArgumentException exception) {
			throw new IOException("Cannot merge conflicting mpo operation logs", exception);
		}
	}

	/**
	 * Only used after a rejected save. Re-importing the local projection into the
	 * throwaway copy can promote an SS successor's earlier start into the header.
	 * Use the captured declaration, never the remote file or a later live edit.
	 */
	private Project copyForRecovery(MpoCapture captured) throws IOException {
		Project copy = copyOfCapture(captured);
		try {
			if (!project.getReferringSubprojectTasks().isEmpty() || !copy.isForward()
					|| !copy.getDocumentId().equals(captured.metadata().documentId())
					|| !captured.metadata().embeddedSources().isEmpty()
					|| captured.metadata().sharedResourcePoolProjectId() != 0L
					|| captured.metadata().sharedResourcePoolFile() != null) return copy;
			byte[] xml = captured.serialized().xml();
			// Keep this optional inspection bounded even during failure recovery.
			if (xml.length > 1024 * 1024) return copy;
			var root = MspdiProjectBoundary.parseSecureDocument(xml).getDocumentElement();
			String ns = root.getNamespaceURI();
			if (!"1".equals(MspdiProjectBoundary.childText(root, "ScheduleFromStart", ns))) return copy;
			long input = MspdiProjectBoundary.parseWallTime(MspdiProjectBoundary.childText(root, "StartDate", ns));
			long finish = MspdiProjectBoundary.parseWallTime(MspdiProjectBoundary.childText(root, "FinishDate", ns));
			if (input <= copy.getStart() || finish < input || input % 1000L != 0L
					|| !stableHeaderTime(input) || !stableHeaderTime(finish)
					|| copy.getEffectiveWorkCalendar().adjustInsideCalendar(input, false) != input) return copy;
			var ids = MpoSidecarJson.readTaskIdentities(captured.entries().get(TASK_IDENTITIES_ENTRY));
			if (ids.size() != copy.getTaskList().size()) return copy;
			long earliest = input;
			for (Task task : copy.getTaskList()) {
				long uid = task.getUniqueId();
				if (uid <= 0L || !ids.remove(uid, uid)
						|| !(task instanceof NormalTask normal) || task.getOwningProject() != copy
						|| task.isExternal() || task.isSubproject() || task.isSummary() || task.isInactiveTask()
						|| task.isManuallyScheduled() || task.getActualStart() != 0L
						|| task.getConstraintType() != ConstraintType.ASAP || task.getConstraintDate() != 0L
						|| normal.isDurationPinnedByScheduleEdit() || !normal.getTaskSplitIntervals().isEmpty()
						|| task.getEffectiveWorkCalendar() != copy.getEffectiveWorkCalendar()) return copy;
				if (task.getStart() >= input) {
					if (!task.getPredecessorList().isEmpty()) return copy;
					continue;
				}
				if (!isOrdinaryLead(copy, task, input)) return copy;
				earliest = Math.min(earliest, task.getStart());
			}
			// Restore the pair: keeping the copy's recalculated finish could invert
			// the interval. Unlike setStartDate, these setters do not reschedule.
			if (earliest == copy.getStart()) {
				copy.setStart(input);
				copy.setEnd(finish);
			}
		} catch (Exception unsupported) {
			// An optional correction must never prevent the existing recovery copy.
			return copy;
		}
		return copy;
	}

	private static boolean stableHeaderTime(long wallTime) {
		// MPXConverter.toMpxDate subtracts the offset and renders in the host zone.
		// Across a DST transition a second projection may shift a captured value again.
		return TimeUtil.addTimeZoneOffset(TimeUtil.removeTimeZoneOffset(wallTime)) == wallTime;
	}

	static boolean isOrdinaryLead(Project copy, Task task, long input) {
		var links = task.getPredecessorList();
		if (links.size() != 1 || !(links.iterator().next() instanceof Dependency link)
				|| link.getSuccessor() != task || !(link.getPredecessor() instanceof Task from)
				|| from.getOwningProject() != copy || from.getStart() != input || link.isCrossProject()
				|| !link.isEffectiveForScheduling() || link.getDependencyKind() != DependencyType.Kind.SS) return false;
		long lag = link.getLag();
		if (Duration.isElapsed(lag) || Duration.isPercent(lag) || Duration.millis(lag) >= 0L
				|| task.isMilestone() || task.isWbsParent() || Duration.millis(task.getLevelingDelay()) != 0L
				|| Duration.isElapsed(task.getRawDuration()) || Duration.millis(task.getRawDuration()) <= 0L) return false;
		long boundary = link.calcForwardDependencyBoundary(from.getStart(), from.getEnd(), true);
		// TaskSchedule normalizes a working successor at the end of a work interval,
		// e.g. a noon boundary schedules the start after the lunch break.
		return task.getEffectiveWorkCalendar().add(boundary, 0L, false) == task.getStart();
	}

	/** The recovery copy is written to a file and never opened, so its admission is not accepted. */
	private MpoCapture captureRecovery(MpoCapture captured, MpoExtensions externalExtensions) throws IOException {
		try (var _ = DocumentAdmission.begin()) {
			Project recoveryProject = copyForRecovery(captured);
			if (externalExtensions != null && !externalExtensions.entries.isEmpty()) {
				MpoExtensions recoveryExtensions = recoveryProject.getOrCreateTransientDocumentState(MpoExtensions.class,
						MpoExtensions::new);
				for (java.util.Map.Entry<String, byte[]> entry : externalExtensions.entries.entrySet()) {
					// The destination retains its own report presets. The conflict
					// copy must describe the captured local project, not revive the remote slot.
					if (MpoReportPresets.ENTRY.equals(entry.getKey()) || MpoProjectNotes.ENTRY.equals(entry.getKey())
						|| MpoProjectFields.ENTRY.equals(entry.getKey())
						|| WorkBoardCodec.ENTRY.equals(entry.getKey())
						|| MpoNativeOrigin.ENTRY.equals(entry.getKey())
						|| MpoCivilFinishDay.ENTRY.equals(entry.getKey())) continue;
					recoveryExtensions.entries.putIfAbsent(entry.getKey(), entry.getValue().clone());
				}
			}
			return captureModel(recoveryProject, MpoSidecarJson.serializeProject(recoveryProject));
		}
	}

	private Path persistRecoveryCopy(File target, MpoCapture captured, MpoOperationState local,
			java.util.List<OperationLog.Operation> mergedOperations, MpoExtensions externalExtensions) throws IOException {
		MpoOperationState recoveryState = local.copy();
		recoveryState.operations.clear();
		recoveryState.operations.addAll(mergedOperations);
		try {
			recoveryState.json = new OperationLog().writeJsonl(recoveryState.documentId,
				recoveryState.operations, recoveryState.appliedOperationIds);
			MpoCapture recoveryCapture = captureRecovery(captured, externalExtensions);
			recoveryState.remapTaskIds(MpoSidecarJson.readTaskIdentities(recoveryCapture.entries().get(TASK_IDENTITIES_ENTRY)));
			File temporary = createTemporaryFile(target);
			boolean moved = false;
			try {
				try (OutputStream out = new FileOutputStream(temporary)) {
					MpoExternalMerge.writeCapture(recoveryCapture, out, recoveryState);
				}
				Path recovery = target.toPath().toAbsolutePath().resolveSibling(target.getName()
					+ ".conflict-" + java.util.UUID.randomUUID() + ".mpo");
				SafeFileReplace.replaceDurably(temporary.toPath(), recovery, false);
				moved = true;
				return recovery;
			} finally {
				if (!moved) TemporaryCleanupQueue.deleteOrEnqueue(temporary.toPath());
			}
		} catch (Exception exception) {
			if (exception instanceof IOException ioException) throw ioException;
			throw new IOException("Could not create MPOF conflict recovery copy", exception);
		}
	}

	@Override
	public Job getImportFileJob() {
		return job("importFile", Messages.getString("MicrosoftImporter.Importing"), new JobRunnable("Import mpo", 1.0f) {
			public Object run() throws Exception {
				importFile();
				setProgress(1.0f);
				return null;
			}
		});
	}

	@Override
	public Job getExportFileJob() {
		return job("exportFile", Messages.getString("LocalFileImporter.Exporting"), new JobRunnable("Export mpo", 1.0f) {
			public Object run() throws Exception {
				exportFile();
				setProgress(1.0f);
				return null;
			}
		});
	}

	private Job job(String name, String title, JobRunnable runnable) {
		Job job = new Job(SessionFactory.getInstance().getLocalSession().getJobQueue(), name, title, true);
		job.addRunnable(runnable);
		return job;
	}

	/** Reads an operation log and enforces archive-specific semantic limits. */
	static OperationLog.DocumentLog readBoundedOperationLog(byte[] bytes, boolean draft)
			throws IOException {
		Objects.requireNonNull(bytes, "operation log");
		if (!draft) validateJsonlOperationShape(bytes);
		OperationLog.DocumentLog result = draft ? new OperationLog().readDocument(bytes)
			: new OperationLog().readJsonl(bytes);
		if (result.operations().size() > MAX_OPERATION_COUNT)
			throw new IOException("MPOF operation log exceeds " + MAX_OPERATION_COUNT + " operations");
		for (OperationLog.Operation operation : result.operations()) {
			if (operation.parents().size() > MAX_OPERATION_PARENTS)
				throw new IOException("MPOF operation has too many parents");
			if (operation.payload().size() > MAX_OPERATION_PAYLOAD_FIELDS)
				throw new IOException("MPOF operation payload has too many fields");
			validateStringLength(operation.id(), "operation id");
			validateStringLength(operation.actorId(), "operation actor");
			validateStringLength(operation.entityId(), "operation entity");
			validateStringLength(operation.kind(), "operation kind");
			for (String parent : operation.parents()) validateStringLength(parent, "operation parent");
			validateJsonValue(operation.payload(), 0, "operation payload");
		}
		return result;
	}

	/** Performs a bounded line-by-line pass before OperationLog allocates its list. */
	private static void validateJsonlOperationShape(byte[] bytes) throws IOException {
		int count = 0;
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(
				new ByteArrayInputStream(bytes), StandardCharsets.UTF_8))) {
			String line;
			boolean first = true;
			while ((line = reader.readLine()) != null) {
				if (line.length() > MAX_ENTRY_BYTES)
					throw new IOException("MPOF operation record is too large");
				if (first) {
					first = false;
					continue;
				}
				if (line.isBlank()) throw new IOException("Invalid blank JSONL operation record");
				if (++count > MAX_OPERATION_COUNT)
					throw new IOException("MPOF operation log exceeds " + MAX_OPERATION_COUNT + " operations");
				JsonNode value = readTree(line);
				if (value == null || !value.isObject() || value.has("type"))
					throw new IOException("Invalid JSONL operation record");
				validateOperationNodeShape(value);
			}
			if (first) throw new IOException("Invalid JSONL operation log header");
		} catch (IOException exception) {
			throw exception;
		}
	}

	private static void validateOperationNodeShape(JsonNode value) throws IOException {
		JsonNode parents = value.get("parents");
		if (parents != null && (!parents.isArray() || parents.size() > MAX_OPERATION_PARENTS))
			throw new IOException("MPOF operation has too many parents");
		JsonNode payload = value.get("payload");
		if (payload != null && (!payload.isObject() || payload.size() > MAX_OPERATION_PAYLOAD_FIELDS))
			throw new IOException("MPOF operation payload has too many fields");
		validateJsonNode(value, 0, "operation");
	}

	private static void validateJsonNode(JsonNode value, int depth, String description) throws IOException {
		if (value == null) return;
		if (depth > MAX_JSON_NESTING) throw new IOException("MPOF " + description + " is too deeply nested");
		if (value.isTextual()) {
			validateStringLength(value.textValue(), description);
		} else if (value.isObject()) {
			if (value.size() > MAX_OPERATION_PAYLOAD_FIELDS)
				throw new IOException("MPOF " + description + " has too many fields");
			for (Map.Entry<String, JsonNode> field : value.properties()) {
				validateStringLength(field.getKey(), description + " field name");
				validateJsonNode(field.getValue(), depth + 1, description + "." + field.getKey());
			}
		} else if (value.isArray()) {
			if (value.size() > MAX_OPERATION_COUNT)
				throw new IOException("MPOF " + description + " array is too large");
			for (JsonNode child : value) validateJsonNode(child, depth + 1, description + "[]");
		}
	}

	private static void validateJsonValue(Object value, int depth, String description) throws IOException {
		if (value == null) return;
		if (depth > MAX_JSON_NESTING) throw new IOException("MPOF " + description + " is too deeply nested");
		if (value instanceof String string) {
			validateStringLength(string, description);
		} else if (value instanceof Map<?, ?> map) {
			if (map.size() > MAX_OPERATION_PAYLOAD_FIELDS)
				throw new IOException("MPOF " + description + " has too many fields");
			for (Map.Entry<?, ?> entry : map.entrySet()) {
				if (entry.getKey() != null) validateStringLength(String.valueOf(entry.getKey()), description + " field name");
				validateJsonValue(entry.getValue(), depth + 1, description);
			}
		} else if (value instanceof Iterable<?> iterable) {
			int count = 0;
			for (Object child : iterable) {
				if (++count > MAX_OPERATION_COUNT) throw new IOException("MPOF " + description + " array is too large");
				validateJsonValue(child, depth + 1, description + "[]");
			}
		}
	}

	private static void validateStringLength(String value, String description) throws IOException {
		if (value != null && value.length() > MAX_JSON_STRING_CHARS)
			throw new IOException("MPOF " + description + " is too long");
	}

	static void validateCcpmHistory(byte[] bytes) throws IOException {
		int count = 0;
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(
				new ByteArrayInputStream(bytes), StandardCharsets.UTF_8))) {
			String line;
			while ((line = reader.readLine()) != null) {
				if (line.isBlank()) continue;
				if (line.length() > MAX_CCPM_HISTORY_LINE_CHARS)
					throw new IOException("MPOF CCPM history entry is too large");
				if (++count > MAX_CCPM_HISTORY_ENTRIES)
					throw new IOException("MPOF CCPM history exceeds " + MAX_CCPM_HISTORY_ENTRIES + " entries");
				JsonNode value = readTree(line);
				if (value == null || !value.isObject()) throw new IOException("Invalid CCPM history entry");
				validateJsonNode(value, 0, "CCPM history");
				validateCcpmHistoryEntry(value, line);
			}
		}
	}

	private static java.util.UUID historyEntryId(JsonNode value, String source) {
		return value.hasNonNull("id") ? java.util.UUID.fromString(value.path("id").asText())
			: java.util.UUID.nameUUIDFromBytes(source.getBytes(StandardCharsets.UTF_8));
	}

	private static CriticalChainBufferHistory.Retraction retractionFrom(JsonNode value, java.util.UUID id) {
		return new CriticalChainBufferHistory.Retraction(id,
			Instant.parse(value.path("retractedAt").asText()), value.path("actorId").asText("unknown"),
			value.path("actorName").asText("unknown"), value.path("reason").asText());
	}

	private static CriticalChainBufferHistory.Point pointFrom(JsonNode value, java.util.UUID id) {
		return new CriticalChainBufferHistory.Point(id, Instant.parse(value.path("observedAt").asText()),
			value.path("actorId").asText("unknown"), value.path("actorName").asText("unknown"),
			value.path("progressPercent").asDouble(), value.path("consumptionPercent").asDouble(),
			value.path("zone").asText("UNKNOWN"), value.path("baselineId").asText(""));
	}

	private static void validateCcpmHistoryEntry(JsonNode value, String source) throws IOException {
		try {
			java.util.UUID id = historyEntryId(value, source);
			if ("retraction".equals(value.path("kind").asText())) retractionFrom(value, id);
			else pointFrom(value, id);
		} catch (RuntimeException exception) {
			throw new IOException("Invalid CCPM history entry", exception);
		}
	}

	static byte[] readEntry(InputStream in, int[] totalBytes) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buffer = new byte[8192];
		int total = 0;
		int read;
		while ((read = in.read(buffer)) != -1) {
			total += read;
			if (total > MAX_ENTRY_BYTES) {
				throw new IOException("mpo entry exceeds " + MAX_ENTRY_BYTES + " bytes");
			}
			totalBytes[0] += read;
			if (totalBytes[0] > MAX_TOTAL_BYTES) throw new IOException("mpo exceeds " + MAX_TOTAL_BYTES + " bytes");
			out.write(buffer, 0, read);
		}
		return out.toByteArray();
	}

	static void writeEntry(ZipOutputStream zip, String name, byte[] data) throws IOException {
		ZipEntry entry = new ZipEntry(name);
		entry.setTime(0L);
		zip.putNextEntry(entry);
		zip.write(data);
		zip.closeEntry();
	}

	/** ODF convention: the first ZIP entry is an uncompressed {@code mimetype}. */
	static void writeMimetypeEntry(ZipOutputStream zip) throws IOException {
		ZipEntry entry = new ZipEntry(MIMETYPE_ENTRY);
		entry.setTime(0L);
		zip.putNextEntry(entry);
		zip.write(MpoFormatIdentifiers.WRITE_AND_READ_MIME_TYPE.getBytes(StandardCharsets.US_ASCII));
		zip.closeEntry();
	}

	/**
	* Reads MPOF 1.x and 2.x; writes the current MPOF major version.
	* Files written by an older or newer minor revision load unchanged and are rewritten at
	* {@link #FORMAT_VERSION} the next time they are saved, so opening and saving upgrades a
	* file to the current layout (issue #356). A different major version cannot be read
	* safely and is reported as such instead of as a generic invalid-manifest error.
	*/
	/** Linked files to embed, read from the model without touching the disk. */
	/**
	* The master snapshot remains authoritative when one optional embedded child
	* is damaged.  Structural manifest defects still fail the archive, while
	* absent or tampered child payloads are reported on their corresponding
	* master reference so every other project can be opened and repaired.
	*/
	/** Operation replay mutates tasks and can repaint an open spreadsheet, so it must use the EDT. */
	/**
	* Applies the already validated domain phase of an MPOF transaction.  This
	* is deliberately a protected stage seam: callers cannot pass a mutable
	* archive into it, while transaction tests can inject a transient failure
	* and prove that a subsequent export retries the apply phase.
	*/
	/** Applies a merged history while skipping operations already present in the project snapshot. */
	protected void applyMergedOperationsOnEdt(Project project,
			java.util.List<OperationLog.Operation> operations,
			java.util.Set<String> alreadyAppliedOperationIds) throws IOException {
		applyMergedOperationsOnEdtInternal(project, operations, alreadyAppliedOperationIds);
	}

	private static void applyMergedOperationsOnEdtInternal(Project project,
			java.util.List<OperationLog.Operation> operations,
			java.util.Set<String> alreadyAppliedOperationIds) throws IOException {
		runOnModelThread(() -> new MpoTaskOperationService().apply(project, operations, alreadyAppliedOperationIds));
	}

	private static CriticalChainService.Settings existingCcpm(Project project) {
		return new CriticalChainService().findSettings(project);
	}

	private static String ccpmJson(CriticalChainService.Settings settings, CriticalChainService.Baseline baseline) {
		ObjectNode ccpm = JSON.createObjectNode();
		ccpm.put("schemaVersion", 1);
		ccpm.put("enabled", settings.isEnabled());
		ccpm.put("bufferFraction", settings.getBufferFraction());
		ccpm.put("levelingOrder", settings.getLevelingOrder().name());
		ccpm.put("onlyWithinAvailableSlack", settings.isOnlyWithinAvailableSlack());
		ccpm.put("allowTaskSplits", settings.isAllowTaskSplits());
		ccpm.put("levelManuallyScheduledTasks", settings.isLevelManuallyScheduledTasks());
		ccpm.put("levelAssignments", settings.isLevelAssignments());
		ccpm.put("sensitivity", settings.getSensitivity().name());
		if (baseline != null) {
			ObjectNode value = ccpm.putObject("baseline");
			value.put("projectFinishMillis", baseline.projectFinishMillis());
			value.put("projectBufferMillis", baseline.projectBufferMillis());
			value.put("bufferFraction", baseline.bufferFraction());
			tools.jackson.databind.node.ArrayNode critical = value.putArray("criticalTaskIds");
			for (Long id : baseline.criticalTaskIds()) critical.add(id.longValue());
			longMap(value.putObject("feedingTaskStartMillis"), baseline.feedingTaskStartMillis());
			longMap(value.putObject("feedingBufferMillis"), baseline.feedingBufferMillis());
			value.put("allResources", baseline.allResources());
			tools.jackson.databind.node.ArrayNode resources = value.putArray("resourceIds");
			for (Long id : baseline.resourceIds()) resources.add(id.longValue());
		}
		return json(ccpm);
	}

	private static void longMap(ObjectNode target, java.util.Map<Long, Long> source) {
		for (java.util.Map.Entry<Long, Long> entry : source.entrySet()) target.put(Long.toString(entry.getKey().longValue()), entry.getValue().longValue());
	}

	private static void restoreCcpm(Project project, String json) throws IOException {
		try {
			JsonNode root = object(json, "ccpm.json");
			if (!root.path("schemaVersion").canConvertToInt() || root.path("schemaVersion").intValue() != 1) throw new IOException("Unsupported ccpm.json schemaVersion");
			CriticalChainService.Settings settings = new CriticalChainService.Settings();
			settings.setEnabled(bool(root, "enabled"));
			settings.setBufferFraction(number(root, "bufferFraction"));
			settings.setLevelingOrder(com.microproject.model.resource.ResourceLevelingService.Order.valueOf(text(root, "levelingOrder")));
			settings.setOnlyWithinAvailableSlack(bool(root, "onlyWithinAvailableSlack"));
			settings.setAllowTaskSplits(bool(root, "allowTaskSplits"));
			settings.setLevelAssignments(root.has("levelAssignments") ? bool(root, "levelAssignments") : true);
			settings.setIncludeProposedResources(root.has("includeProposedResources")
				? bool(root, "includeProposedResources") : false);
			settings.setLevelManuallyScheduledTasks(root.has("levelManuallyScheduledTasks")
				? bool(root, "levelManuallyScheduledTasks") : false);
			settings.setSensitivity(root.has("sensitivity")
				? com.microproject.model.resource.ResourceLevelingService.Sensitivity.valueOf(text(root, "sensitivity"))
				: com.microproject.model.resource.ResourceLevelingService.Sensitivity.DAY);
			CriticalChainService service = new CriticalChainService();
			MpoManifest.applySettings(service.settings(project), settings);
			JsonNode baseline = root.get("baseline");
			if (baseline != null) service.restoreBaseline(project, baseline(baseline));
		} catch (RuntimeException e) {
			throw new IOException("Invalid ccpm.json", e);
		}
	}

	/** Validates checksums for the complete archive when written by a checksum-aware MPOF writer. */
	/**
	* MPOF snapshots written before the unit marker stored the engine's raw
	* millisecond value in MSPDI's serialized delay field. Restrict conversion to these
	* microProject files: ordinary MSPDI imports remain standards-compliant.
	*/
	static javax.xml.parsers.DocumentBuilderFactory secureDocumentBuilderFactory() throws javax.xml.parsers.ParserConfigurationException {
		return MspdiProjectBoundary.secureDocumentBuilderFactory(false);
	}

	static java.util.Map<Long, Long> xmlLongMap(org.w3c.dom.Element parent, String name) {
		java.util.Map<Long, Long> result = new java.util.LinkedHashMap<>(); org.w3c.dom.NodeList values = ((org.w3c.dom.Element) parent.getElementsByTagName(name).item(0)).getElementsByTagName("value");
		for (int i = 0; i < values.getLength(); i++) { org.w3c.dom.Element value = (org.w3c.dom.Element) values.item(i); result.put(Long.valueOf(value.getAttribute("taskId")), Long.valueOf(value.getTextContent())); }
		return result;
	}
	static java.util.List<Long> xmlLongList(org.w3c.dom.Element parent, String name) {
		java.util.List<Long> result = new java.util.ArrayList<>(); org.w3c.dom.NodeList parents = parent.getElementsByTagName(name);
		if (parents.getLength() == 0) return result;
		org.w3c.dom.NodeList ids = ((org.w3c.dom.Element) parents.item(0)).getElementsByTagName("id");
		for (int i = 0; i < ids.getLength(); i++) result.add(Long.valueOf(ids.item(i).getTextContent()));
		return result;
	}

	static String requiredAttribute(org.w3c.dom.Element element, String name) throws IOException {
		String value = element.getAttribute(name); if (value == null || value.isBlank()) throw new IOException("Missing settings.xml attribute: " + name); return value;
	}
	private static byte[] ccpmHistoryJson(Project project) throws IOException {
		CriticalChainBufferHistory history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
		if (history == null || (history.points().isEmpty() && history.retractions().isEmpty())) return new byte[0];
		StringBuilder jsonl = new StringBuilder();
		for (CriticalChainBufferHistory.Point point : history.points()) {
			ObjectNode value = JSON.createObjectNode();
			value.put("kind", "observation");
			value.put("id", point.observationId().toString());
			value.put("observedAt", point.observedAt().toString());
			value.put("actorId", point.actorId()); value.put("actorName", point.actorName());
			value.put("progressPercent", point.progressPercent()); value.put("consumptionPercent", point.consumptionPercent());
			value.put("zone", point.zone()); value.put("baselineId", point.baselineId());
			jsonl.append(jsonText(value)).append('\n');
		}
		for (CriticalChainBufferHistory.Retraction retraction : history.retractions()) {
			ObjectNode value = JSON.createObjectNode();
			value.put("kind", "retraction");
			value.put("id", retraction.observationId().toString());
			value.put("retractedAt", retraction.retractedAt().toString());
			value.put("actorId", retraction.actorId()); value.put("actorName", retraction.actorName());
			value.put("reason", retraction.reason());
			jsonl.append(jsonText(value)).append('\n');
		}
		byte[] bytes = jsonl.toString().getBytes(StandardCharsets.UTF_8);
		// Refuse here what opening would refuse, before the previous file is replaced.
		validateCcpmHistory(bytes);
		return bytes;
	}

	private static void restoreCcpmHistory(Project project, byte[] bytes) throws IOException {
		CriticalChainBufferHistory history = project.getOrCreateTransientDocumentState(CriticalChainBufferHistory.class, CriticalChainBufferHistory::new);
		int count = 0;
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(
				new ByteArrayInputStream(bytes), StandardCharsets.UTF_8))) {
		String line;
		while ((line = reader.readLine()) != null) {
			if (line.isBlank()) continue;
			if (++count > MAX_CCPM_HISTORY_ENTRIES)
				throw new IOException("MPOF CCPM history exceeds " + MAX_CCPM_HISTORY_ENTRIES + " entries");
			try {
				JsonNode value = readTree(line);
				java.util.UUID id = historyEntryId(value, line);
				if ("retraction".equals(value.path("kind").asText())) history.recordRetraction(retractionFrom(value, id));
				else history.add(pointFrom(value, id));
			} catch (RuntimeException | IOException exception) {
				throw new IOException("Invalid CCPM history entry", exception);
			}
		}
		}
	}

	private static CriticalChainService.Baseline baseline(JsonNode value) throws IOException {
		if (!value.isObject()) throw new IOException("Invalid CCPM baseline");
		long projectFinish = wholeNumberField(value, "projectFinishMillis");
		long projectBuffer = wholeNumberField(value, "projectBufferMillis");
		double fraction = number(value, "bufferFraction");
		if (!value.path("criticalTaskIds").isArray() || !value.path("feedingTaskStartMillis").isObject() || !value.path("feedingBufferMillis").isObject()) throw new IOException("Invalid CCPM baseline");
		java.util.List<Long> critical = new java.util.ArrayList<Long>();
		for (JsonNode id : value.path("criticalTaskIds")) critical.add(Long.valueOf(wholeNumber(id, "critical task ID")));
		java.util.List<Long> resources = new java.util.ArrayList<>();
		JsonNode resourceIds = value.get("resourceIds");
		if (resourceIds != null) { if (!resourceIds.isArray()) throw new IOException("Invalid CCPM resource scope"); for (JsonNode id : resourceIds) resources.add(Long.valueOf(wholeNumber(id, "resource ID"))); }
		boolean allResources = !value.has("allResources") || bool(value, "allResources");
		return checkedBufferLengths(new CriticalChainService.Baseline(projectFinish, projectBuffer, fraction, critical,
			longMap(value.path("feedingTaskStartMillis")), longMap(value.path("feedingBufferMillis")), allResources, resources));
	}

	/** Current settings.xml and legacy ccpm.json store buffer lengths in plain milliseconds. */
	static CriticalChainService.Baseline checkedBufferLengths(CriticalChainService.Baseline baseline) {
		if (!ExternalDuration.supportsMillis(baseline.projectBufferMillis())
				|| baseline.feedingBufferMillis().values().stream().anyMatch(value -> !ExternalDuration.supportsMillis(value)))
			throw new IllegalArgumentException("Invalid CCPM baseline");
		return baseline;
	}

	private static java.util.Map<Long, Long> longMap(JsonNode value) throws IOException {
		java.util.Map<Long, Long> result = new java.util.LinkedHashMap<Long, Long>();
		for (java.util.Map.Entry<String, JsonNode> field : value.properties()) {
			try { result.put(Long.valueOf(Long.parseLong(field.getKey())), Long.valueOf(wholeNumber(field.getValue(), "baseline value"))); }
			catch (NumberFormatException exception) { throw new IOException("Invalid CCPM baseline task ID", exception); }
		}
		return result;
	}

	private static long wholeNumberField(JsonNode object, String field) throws IOException {
		return wholeNumber(object.get(field), field);
	}

	private static long wholeNumber(JsonNode value, String field) throws IOException {
		if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()) throw new IOException("Missing or invalid " + field);
		return value.longValue();
	}

	private static String json(ObjectNode value) {
		try {
			return jsonText(value) + "\n";
		} catch (IOException e) {
			throw new IllegalStateException("Unable to write mpo JSON", e);
		}
	}

	static JsonNode object(String json, String name) throws IOException {
		JsonNode root = readTree(json);
		if (root == null || !root.isObject()) throw new IOException(name + " must be a JSON object");
		return root;
	}

	static String text(JsonNode object, String field) throws IOException {
		JsonNode value = object.get(field);
		if (value == null || !value.isTextual()) throw new IOException("Missing or invalid " + field);
		return value.textValue();
	}

	private static boolean bool(JsonNode object, String field) throws IOException {
		JsonNode value = object.get(field);
		if (value == null || !value.isBoolean()) throw new IOException("Missing or invalid " + field);
		return value.booleanValue();
	}

	private static double number(JsonNode object, String field) throws IOException {
		JsonNode value = object.get(field);
		if (value == null || !value.isNumber() || !Double.isFinite(value.doubleValue())) throw new IOException("Missing or invalid " + field);
		return value.doubleValue();
	}

	static void validateExtensionName(String name) throws IOException {
		if (name == null || name.isEmpty() || name.startsWith("/") || name.indexOf('\\') >= 0 || name.contains(".."))
			throw new IOException("Unsafe mpo extension name");
	}

	/** Mutable only while an archive is being collected; handed off once complete. */
	private static final class ArchiveParts {
		private LegacyCcpmAggregatePreview.Snapshot legacyAggregate;
		private byte[] manifest;
		private byte[] projectXml;
		private byte[] meta;
		private byte[] settings;
		private byte[] ccpmHistory;
		private byte[] layout;
		private byte[] visibility;
		private java.nio.file.Path sourcePath;
		private byte[] draftCcpm;
		private byte[] operations;
		private byte[] draftOperations;
		private byte[] taskIdentities;
		private byte[] mimetype;
		private final MpoExtensions extensions = new MpoExtensions();
		private final int[] totalBytes = new int[] { 0 };
		private int entryCount;

		private void accept(String name, boolean directory, InputStream input) throws IOException {
			if (++entryCount > MAX_ENTRIES) throw new IOException("MPOF file has too many entries");
			if (directory) {
				if (!name.endsWith("/")) throw new IOException("Invalid mpo directory entry");
				return;
			}
			// Reject traversal/absolute extension names before reading their bytes.
			// This keeps malformed entries from consuming the per-entry memory budget.
			if (!isStandardEntry(name)) validateExtensionName(name);
			byte[] value = readEntry(Objects.requireNonNull(input, "input"), totalBytes);
			if (MIMETYPE_ENTRY.equals(name)) {
				if (mimetype != null) throw new IOException("Duplicate mpo entry: " + MIMETYPE_ENTRY);
				mimetype = value;
				String mime = new String(value, StandardCharsets.UTF_8).trim();
				if (!MpoFormatIdentifiers.WRITE_AND_READ_MIME_TYPE.equals(mime)) throw new IOException("Invalid MPOF mimetype entry: " + mime);
			} else if (MANIFEST_ENTRY.equals(name)) {
				if (manifest != null) throw new IOException("Duplicate manifest entry");
				manifest = value;
			} else if (PROJECT_ENTRY.equals(name)) {
				if (projectXml != null) throw new IOException("Duplicate project snapshot entry");
				projectXml = value;
			} else if (META_ENTRY.equals(name)) {
				if (meta != null) throw new IOException("Duplicate mpo entry: " + META_ENTRY);
				meta = value;
			} else if (SETTINGS_ENTRY.equals(name)) {
				if (settings != null) throw new IOException("Duplicate mpo entry: " + SETTINGS_ENTRY);
				settings = value;
			} else if (CCPM_HISTORY_ENTRY.equals(name)) {
				if (ccpmHistory != null) throw new IOException("Duplicate mpo entry: " + CCPM_HISTORY_ENTRY);
				ccpmHistory = value;
			} else if (LAYOUT_ENTRY.equals(name)) {
				if (layout != null) throw new IOException("Duplicate mpo entry: " + LAYOUT_ENTRY);
				layout = value;
			} else if (VISIBILITY_ENTRY.equals(name)) {
				if (visibility != null) throw new IOException("Duplicate mpo entry: " + VISIBILITY_ENTRY);
				visibility = value;
			} else if (DRAFT_CCPM_ENTRY.equals(name)) {
				if (draftCcpm != null) throw new IOException("Duplicate draft mpo entry: " + DRAFT_CCPM_ENTRY);
				draftCcpm = value;
			} else if (OPERATIONS_ENTRY.equals(name)) {
				if (operations != null) throw new IOException("Duplicate mpo entry: " + OPERATIONS_ENTRY);
				operations = value;
			} else if (DRAFT_OPERATIONS_ENTRY.equals(name)) {
				if (draftOperations != null) throw new IOException("Duplicate draft mpo entry: " + DRAFT_OPERATIONS_ENTRY);
				draftOperations = value;
			} else if (TASK_IDENTITIES_ENTRY.equals(name)) {
				if (taskIdentities != null) throw new IOException("Duplicate mpo entry: " + TASK_IDENTITIES_ENTRY);
				taskIdentities = value;
			} else {
				validateExtensionName(name);
				if (extensions.entries.put(name, value) != null) throw new IOException("Duplicate mpo extension: " + name);
			}
		}

		private static boolean isStandardEntry(String name) {
			return MIMETYPE_ENTRY.equals(name) || MANIFEST_ENTRY.equals(name) || PROJECT_ENTRY.equals(name)
				|| META_ENTRY.equals(name) || SETTINGS_ENTRY.equals(name) || CCPM_HISTORY_ENTRY.equals(name)
				|| LAYOUT_ENTRY.equals(name) || VISIBILITY_ENTRY.equals(name) || DRAFT_CCPM_ENTRY.equals(name)
				|| OPERATIONS_ENTRY.equals(name) || DRAFT_OPERATIONS_ENTRY.equals(name)
				|| TASK_IDENTITIES_ENTRY.equals(name);
		}
	}

	private static final class NonClosingInputStream extends FilterInputStream {
		private NonClosingInputStream(InputStream delegate) { super(delegate); }
		@Override public void close() { /* caller owns the wrapped stream */ }
	}

	static String sha256(byte[] data) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
			StringBuilder text = new StringBuilder(digest.length * 2);
			for (byte value : digest) {
				text.append(String.format(Locale.ROOT, "%02x", Byte.valueOf(value)));
			}
			return text.toString();
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is required by the Java runtime", e);
		}
	}
}

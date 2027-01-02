/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.exchange.mpx;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.mpxj.AssignmentField;
import org.mpxj.Duration;
import org.mpxj.ProjectCalendar;
import org.mpxj.ProjectFile;
import org.mpxj.Relation;
import org.mpxj.ResourceAssignment;
import org.mpxj.TaskField;
import org.mpxj.mpp.MPPReader;
import org.mpxj.mpx.MPXReader;
import org.mpxj.reader.AbstractProjectReader;
import org.mpxj.planner.PlannerReader;
import com.microproject.exchange.xlsx.MicroProjectXlsxReader;

import com.microproject.exchange.mpx.converter.MpxAssignmentConverter;
import com.microproject.exchange.mpx.converter.MpxDates;
import com.microproject.exchange.mpx.converter.type.MpxAccrueTypeConverter;
import com.microproject.exchange.mpx.converter.MpxCalendarConverter;
import com.microproject.exchange.mpx.converter.MpxDependencyConverter;
import com.microproject.exchange.mpx.converter.MpxImportState;
import com.microproject.exchange.mpx.converter.MpxProjectConverter;
import com.microproject.exchange.mpx.converter.MpxResourceConverter;
import com.microproject.exchange.mpx.converter.MpxTaskConverter;
import com.microproject.exchange.mpx.converter.MpxUtils;
import com.microproject.exchange.converter.type.DateUTCConverter;
import com.microproject.datatype.DurationDefaults;
import com.microproject.exchange.MspdiProjectBoundary;
import com.microproject.exchange.BoundedInput;
import com.microproject.i18n.Messages;
import com.microproject.node.Node;
import com.microproject.util.Alert;
import com.microproject.node.NodeFactory;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.EnterpriseResource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.task.ImportedBaselinePeriod;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.task.Project;
import com.microproject.model.task.BulkScheduleBuilder;
import com.microproject.model.task.Task;
import com.microproject.model.task.TaskSnapshot;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.SubProj;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.schedule.criticalpath.TaskSchedule;
import com.microproject.session.FileHelper;
import com.microproject.undo.DataFactoryUndoController;

/**
 * @author Laurent Chretienneau
 *
 */
public class MspImporter {
	private static final Logger logger = Logger.getLogger(MspImporter.class.getName());
	protected ProjectFile mpxProjectFile;
	protected MpxImportState state=new MpxImportState();
	protected AbstractProjectReader reader;
	/** Native microProject XLSX payload, when present and valid. */
	protected Project nativeProject;
	protected long earliestTaskStart=-1L;
	protected org.mpxj.Task mpxRootTask=null;
	private boolean standaloneMpo;
	private Map<Long, String> nativeLinkOnly = Map.of();

	public void setStandaloneMpo(boolean standaloneMpo) { this.standaloneMpo = standaloneMpo; }

	private MspdiProjectBoundary.Declarations rawProjectBoundary = MspdiProjectBoundary.Declarations.NONE;
	private boolean rawScheduleFromOmitted;
	// MPXJ returns ASAP for an omitted MSPDI ConstraintType, even in a finish-scheduled file.
	private Map<Long, RawTaskConstraint> rawTaskConstraints = Map.of();
	private record RawManualCost(String name, double amount) {}
	private Map<Long, RawManualCost> rawManualAssignmentCosts = Map.of();
	private Map<Long, List<ImportedBaselinePeriod>> rawTaskBaselinePeriods = Map.of();
	private Map<Long, List<ImportedBaselinePeriod>> rawResourceBaselinePeriods = Map.of();
	/** Owners with baseline rows of a Type that belongs to another kind of owner. */
	private Set<Long> misplacedTaskBaselineRows = Set.of();
	private Set<Long> misplacedResourceBaselineRows = Set.of();
	private final List<String> importWarnings = new ArrayList<>();
	private final java.util.Map<Long, com.microproject.exchange.LegacyCcpmAggregatePreview.AssignmentRow> legacyRows = new java.util.HashMap<>();
	private java.util.Map<Long, Long> legacyOriginalIds = java.util.Map.of();
	private final java.util.Map<Long, Assignment> legacyTargets = new java.util.HashMap<>();

	public void setLegacyAggregate(com.microproject.exchange.LegacyCcpmAggregatePreview.Snapshot snapshot, java.util.Map<Long, Long> originalIds) {
		legacyOriginalIds = originalIds == null ? java.util.Map.of() : java.util.Map.copyOf(originalIds);
		state.setAggregateSnapshot(snapshot != null);
		legacyRows.clear();
		legacyTargets.clear();
		if (snapshot == null) return;
		for (var row : snapshot.assignments()) {
			long id = Long.parseLong(row.id());
			if (legacyRows.put(id, row) != null) throw new IllegalArgumentException("Duplicate legacy assignment UID");
		}
	}

	public void restoreLegacyAggregates() {
		if (!legacyRows.keySet().equals(legacyTargets.keySet()))
			throw new IllegalArgumentException("Unconsumed legacy assignment");
		legacyRows.forEach((id, row) -> {
			Assignment target = legacyTargets.get(id);
			target.setUniqueId(legacyOriginalIds.getOrDefault(id, id));
			target.restoreImportedAggregateWork(new Assignment.ImportedAggregateWork(
				row.work() == null ? null : row.work().toMillis(),
				row.actual() == null ? null : row.actual().toMillis(),
				row.remaining() == null ? null : row.remaining().toMillis(),
				row.contourCode().isEmpty() ? 0 : Integer.parseInt(row.contourCode()),
				row.actualStart().isEmpty() ? null : com.microproject.exchange.mpx.converter.MpxDates.toModelWallTime(java.time.LocalDateTime.parse(row.actualStart())),
				row.actualFinish().isEmpty() ? null : com.microproject.exchange.mpx.converter.MpxDates.toModelWallTime(java.time.LocalDateTime.parse(row.actualFinish()))));
		});
	}
	private final List<ImportedAssignmentScheduleDelays> importedAssignmentScheduleDelays = new ArrayList<>();
	private com.microproject.exchange.mpp.Mpp14SourceData mppSource;
	private boolean importTaskWorkSplits = true;
	private boolean importMspdiUnassignedWork = true;

	public void setImportTaskWorkSplits(boolean importTaskWorkSplits) {
		this.importTaskWorkSplits = importTaskWorkSplits;
	}

	public void setImportMspdiUnassignedWork(boolean importMspdiUnassignedWork) {
		this.importMspdiUnassignedWork = importMspdiUnassignedWork;
	}

	private Long nativeForwardInput;
	public void setNativeForwardInput(Long input) { nativeForwardInput = input; }

	public void setNativeMpoSnapshot(boolean nativeMpoSnapshot) {
		state.setNativeMpoSnapshot(nativeMpoSnapshot);
	}

	public void setNativeResourceKinds(Map<Long, com.microproject.model.resource.ResourceType.Kind> kinds) {
		state.setNativeResourceKinds(kinds);
	}

	private record ImportedAssignmentScheduleDelays(ResourceAssignment source, Assignment target) {}
	
	public Project importProject(String name, ProgressClosure progress) throws Exception{
		progress.updateProgress(0.0f, "Start");
		parseProject(name);
		return importProject_(progress);		
	}

	public Project importProject(InputStream in, String extension, ProgressClosure progress) throws Exception{
		progress.updateProgress(0.0f, "Start");
		parseProject(in,extension);
		return importProject_(progress);		
	}

	/** Import for a caller that reports native workbook progress and adopts the saved model itself. */
	public Project importWorkbook(InputStream in, ProgressClosure convertedProgress) throws Exception {
		parseProject(in, "xlsx");
		if (hasNativeXlsxProject())
			return nativeProject;
		convertedProgress.updateProgress(0.0f, "Start");
		return importProject_(convertedProgress);
	}

	public boolean hasNativeXlsxProject() {
		return nativeProject != null;
	}

	private Project importProject_(ProgressClosure progress) throws Exception{
		if (nativeProject != null) {
			progress.updateProgress(1f, "Completed");
			return nativeProject;
		}
		progress.updateProgress(0.2f, "File parsed");
		rejectSourceManualCostProfiles();
		state.initializeMpxTimephasedMap();
		importedAssignmentScheduleDelays.clear();

		DataFactoryUndoController undo = new DataFactoryUndoController();
		if (!mpxProjectFile.getProjectProperties().getEditableActualCosts()) {
			// Leave established non-manual import behavior unchanged.
			ResourcePool pool = ResourcePool.createRourcePool("imported", undo);
			return finishImportedProject(progress, createImportedProject(pool, undo));
		}
		try (ResourcePool.TentativePool tentative = ResourcePool.createTentativePool("imported", undo)) {
			Project project = createImportedProject(tentative.pool(), undo);
			try {
				Project result = finishImportedProject(progress, project);
				tentative.commit();
				return result;
			} catch (Exception | Error failure) {
				// This model was never admitted to the document factory. Dispose
				// only its own initialized listeners/content, not an existing owner.
				try { project.disconnect(); }
				catch (RuntimeException | Error cleanup) { if (cleanup != failure) failure.addSuppressed(cleanup); }
				try { project.dispose(); }
				catch (RuntimeException | Error cleanup) { if (cleanup != failure) failure.addSuppressed(cleanup); }
				throw failure;
			}
		}
	}

	private Project createImportedProject(ResourcePool pool, DataFactoryUndoController undo) {
		// Task creation precedes the rest of the header. Start with the file's
		// duration defaults, not settings for a new, empty desktop project.
		return Project.createImportedProject(pool, undo,
			MpxProjectConverter.durationDefaults(mpxProjectFile.getProjectProperties()));
	}

	private Project finishImportedProject(ProgressClosure progress, Project project) throws Exception {
		importOptions(project);
		progress.updateProgress(0.3f, "Options converted");
		importCalendars(project);
		progress.updateProgress(0.4f, "Calendars converted");
		if (hasDeclaredProjectBoundary()) {
			// Source schedule mode changes can recalculate immediately while tasks are
			// still being imported. Apply a declared source boundary before that happens;
			// the final header pass below still applies inferred defaults and task fixes.
			importProjectHeader(project);
		}
		importResourcePool(project);
		progress.updateProgress(0.5f, "Resources converted");
		importTasks(project);
		// An MPO states the unassigned share itself, in its baseline profiles.
		if (!state.isNativeMpoSnapshot()) importUnassignedBaselineShares(project);
		importWarnings.addAll(state.drainImportWarnings());
		progress.updateProgress(0.7f, "Tasks converted");
		importDependencies(project);
		progress.updateProgress(0.8f, "Dependencies converted");
		importProjectHeader(project); // Reapply the header after tasks to correct the project start.
		progress.updateProgress(0.9f, "Project headers converted");
		// Tasks and links are created while importing is active, so their normal
		// incremental scheduling callbacks are intentionally suppressed.  Restore
		// the same initialized, calculated state as a persisted native project
		// before exposing this imported project to a Gantt view.
		BulkScheduleBuilder.initialize(project, false, false);
		captureImportedBaselineFixedCostProfiles(project);
		installImportedBaselinePeriods();
		restoreImportedAssignmentScheduleDelays();
		restoreManualActualCosts(project);
		// An MPO has its own rates and units, and restores its saved task dates after this import; its timephased
		// work waits for them.
		if (!state.isNativeMpoSnapshot()) {
			keepResourceAmounts();
			validateManualActualCosts(project);
			state.validatePostSchedule();
			warnOvertimeNotKept();
		}

		if (mpxProjectFile.getProjectProperties().getMppFileType() != null) {
			if (mppSource != null) mppSource.attach(project);
			com.microproject.exchange.mpp.MppDocumentFields.capture(project, mpxProjectFile.getProjectProperties());
			com.microproject.exchange.mpp.MppAssignmentFields.capturePlaceholders(project, mpxProjectFile);
			for (var source : mpxProjectFile.getResources()) {
				var resource = state.getResource(source);
				if (resource != null && resource != ResourceImpl.getUnassignedInstance()) {
					com.microproject.exchange.mpp.MppResourceFields.capture(project, resource, source);
				}
			}
		}
		progress.updateProgress(1f, "Completed");
		return project;
	}

	/** Installed after every task baseline, because storing a baseline drops the rows stated for it. */
	private void installImportedBaselinePeriods() {
		Set<String> lost = new java.util.LinkedHashSet<>();
		for (org.mpxj.Task source : mpxProjectFile.getTasks()) {
			if (source.getUniqueID() == null) continue;
			List<ImportedBaselinePeriod> periods = rawTaskBaselinePeriods.get(source.getUniqueID().longValue());
			if (misplacedTaskBaselineRows.contains(source.getUniqueID().longValue())) lost.add(source.getName());
			if (periods == null) continue;
			if (state.getTask(source) instanceof NormalTask task && !task.isExternal()) task.setImportedBaselinePeriods(periods);
			else if (statesAnAmount(periods)) lost.add(source.getName()); // such as the project summary task, UID 0
		}
		for (org.mpxj.Resource source : mpxProjectFile.getResources()) {
			if (source.getUniqueID() == null) continue;
			List<ImportedBaselinePeriod> periods = rawResourceBaselinePeriods.get(source.getUniqueID().longValue());
			if (misplacedResourceBaselineRows.contains(source.getUniqueID().longValue())) lost.add(source.getName());
			if (periods == null) continue;
			if (state.getResource(source) instanceof ResourceImpl resource && resource != ResourceImpl.getUnassignedInstance())
				resource.setImportedBaselinePeriods(periods);
			else if (statesAnAmount(periods)) lost.add(source.getName());
		}
		if (lost.isEmpty()) return;
		String warning = MessageFormat.format(Messages.getString("Message.baselinePeriodsNotImported"),
			lost.stream().map(name -> name == null ? "?" : name).collect(java.util.stream.Collectors.joining(", ")));
		importWarnings.add(warning);
		Alert.warn(warning);
	}

	private static boolean statesAnAmount(List<ImportedBaselinePeriod> periods) {
		return periods.stream().anyMatch(period -> period.value().signum() != 0);
	}

	/**
	 * MPXJ's raw actual-cost list contains source rows, not an inferred
	 * allocation. The model cannot preserve authored date buckets yet.
	 * Fail before creating a model and never offer a lossy save.
	 */
	private void rejectSourceManualCostProfiles() throws IOException {
		if (!mpxProjectFile.getProjectProperties().getEditableActualCosts()) return;
		Map<Long, RawManualCost> unseen = new HashMap<>(rawManualAssignmentCosts);
		for (ResourceAssignment source : mpxProjectFile.getResourceAssignments()) {
			Long uid = source.getUniqueID() == null ? null : source.getUniqueID().longValue();
			RawManualCost expected = unseen.remove(uid);
			if (expected != null && (!(source.getCachedValue(AssignmentField.ACTUAL_COST) instanceof Number amount)
					|| amount.doubleValue() != expected.amount()))
				throw new IOException("Unrepresented manual actual cost: " + expected.name() + ": " + expected.amount());
			if (!source.getRawTimephasedActualCost().isEmpty())
				throw new IOException("Unsupported manual timephased actual cost: " + assignmentName(source)
					+ ": " + source.getRawTimephasedActualCost().getFirst().getTotalAmount());
		}
		if (!unseen.isEmpty()) {
			RawManualCost missing = unseen.values().iterator().next();
			throw new IOException("Unrepresented manual actual cost: " + missing.name() + ": " + missing.amount());
		}
	}

	/** The raw XML can contain rows that the reader filters (for example missing dates). */
	private void rejectRawManualCostProfiles(org.w3c.dom.Document document, String namespace)
			throws IOException {
		String mode = xmlChildText(document.getDocumentElement(), "EditableActualCosts", namespace);
		if (mode == null || !"1".equals(mode.trim()) && !"true".equals(mode.trim())) return;
		rejectMisplacedManualCostPeriods(document.getDocumentElement(), namespace);
		var assignments = MspdiProjectBoundary.snapshot(document.getElementsByTagNameNS(namespace, "Assignment"));
		Map<Long, RawManualCost> authored = new HashMap<>();
		Map<String, String> tasks = xmlSourceNames(document, namespace, "Task");
		Map<String, String> resources = xmlSourceNames(document, namespace, "Resource");
		for (int index = 0; index < assignments.getLength(); index++) {
			org.w3c.dom.Element source = (org.w3c.dom.Element) assignments.item(index);
			String taskUid = xmlChildText(source, "TaskUID", namespace);
			String resourceUid = xmlChildText(source, "ResourceUID", namespace);
			String task = tasks.getOrDefault(taskUid == null ? "" : taskUid.trim(), "Task UID " + taskUid);
			String resource = resources.getOrDefault(resourceUid == null ? "" : resourceUid.trim(), "Resource UID " + resourceUid);
			String name = task + " (" + resource + ")";
			for (org.w3c.dom.Element row : xmlDirectChildren(source, "TimephasedData", namespace)) {
				String type = xmlChildText(row, "Type", namespace);
				if (type == null || type.isBlank()) continue;
				java.math.BigInteger number = mspdiType(type);
				if (number != null && !number.equals(java.math.BigInteger.valueOf(6))) continue;
				String value = xmlChildText(row, "Value", namespace);
				throw new IOException((number == null ? "Unreadable manual timephased data type \"" + type + "\": "
					: "Unsupported manual timephased actual cost: ") + name
					+ ": " + value + " (source MSPDI currency units)");
			}
			var fields = xmlDirectChildren(source, "ActualCost", namespace);
			if (fields.isEmpty()) continue;
			String uid = xmlChildText(source, "UID", namespace);
			if (fields.size() != 1 || uid == null)
				throw new IOException("Ambiguous manual actual cost: " + name);
			double value = parseMspdiCurrency(fields.getFirst().getTextContent(), "manual ActualCost");
			if (authored.put(Long.valueOf(uid.trim()), new RawManualCost(name, value)) != null)
				throw new IOException("Duplicate manual actual cost assignment: " + name);
		}
		rawManualAssignmentCosts = Map.copyOf(authored);
	}

	/** Only Assignment/TimephasedData can own a Type 6 row. Never guess an assignment from a task total. */
	private static void rejectMisplacedManualCostPeriods(org.w3c.dom.Element project, String namespace) throws IOException {
		for (String kind : List.of("Task", "Resource", "Assignment")) {
			for (var container : xmlDirectChildren(project, kind + "s", namespace)) {
				for (var owner : xmlDirectChildren(container, kind, namespace)) {
					String identity = kind + " UID " + xmlChildText(owner, "UID", namespace);
					if (!"Assignment".equals(kind))
						rejectManualCostRows(owner, identity, namespace);
					for (var baseline : xmlDirectChildren(owner, "Baseline", namespace))
						rejectManualCostRows(baseline, identity + "/Baseline", namespace);
				}
			}
		}
	}

	private static void rejectManualCostRows(org.w3c.dom.Element owner, String identity, String namespace)
			throws IOException {
		for (var row : xmlDirectChildren(owner, "TimephasedData", namespace)) {
			String type = xmlChildText(row, "Type", namespace);
			if (type != null && java.math.BigInteger.valueOf(6).equals(mspdiType(type)))
				throw new IOException(MessageFormat.format(Messages.getString("Message.misplacedManualActualCost"),
					identity, xmlChildText(row, "Value", namespace)));
		}
	}

	private record RawTaskConstraint(org.mpxj.ConstraintType type, java.time.LocalDateTime date) { }

	/** Read authored wall time before MPXJ can discard it or replace a missing constraint with ASAP. */
	private static RawTaskConstraint readConstraint(long uid, String rawType, String rawDate,
			javax.xml.datatype.DatatypeFactory xmlDates) throws IOException {
		var code = mspdiType(rawType);
		if (code == null || code.signum() < 0 || code.compareTo(java.math.BigInteger.valueOf(7)) > 0)
			throw new IOException("Invalid MSPDI ConstraintType for task UID " + uid);
		var type = org.mpxj.ConstraintType.getInstance(code.intValue());
		if (code.intValue() < 2) return new RawTaskConstraint(type, null); // Flexible constraints have no date.
		if (rawDate != null) {
			try {
				var date = xmlDates.newXMLGregorianCalendar(rawDate.trim());
				if (date.isValid() && javax.xml.datatype.DatatypeConstants.DATETIME.equals(date.getXMLSchemaType())
						// Project desktop's documented calculation range ends in 2149 (2010: 2049).
						&& date.getEon() == null && date.getYear() >= 1984 && date.getYear() <= 2149
						// Standalone MSPDI round trips cannot preserve nonzero fractions or leap seconds.
						&& date.getSecond() < 60
						&& (date.getFractionalSecond() == null || date.getFractionalSecond().signum() == 0))
					return new RawTaskConstraint(type, java.time.LocalDateTime.of(date.getYear(), date.getMonth(),
						date.getDay(), date.getHour(), date.getMinute(), date.getSecond()));
			} catch (IllegalArgumentException | IllegalStateException invalid) {
				// Report the task rather than silently changing its schedule.
			}
		}
		throw new IOException("Missing, unsupported or invalid MSPDI ConstraintDate for task UID " + uid + " (type " + code + ")");
	}

	/** Reads a timephased Type as an XML Schema integer; null when the text is not one. */
	private static java.math.BigInteger mspdiType(String text) {
		if (text == null) return null;
		var matcher = MSPDI_INTEGER.matcher(text);
		return matcher.matches() ? new java.math.BigInteger(matcher.group(1)) : null;
	}

	private static final java.util.regex.Pattern MSPDI_INTEGER =
		java.util.regex.Pattern.compile("[ \\t\\r\\n]*([+-]?[0-9]+)[ \\t\\r\\n]*");

	private static Map<String, String> xmlSourceNames(org.w3c.dom.Document document, String namespace, String element) {
		Map<String, String> names = new HashMap<>();
		var nodes = document.getElementsByTagNameNS(namespace, element);
		for (int index = 0; index < nodes.getLength(); index++) {
			org.w3c.dom.Element node = (org.w3c.dom.Element) nodes.item(index);
			String uid = xmlChildText(node, "UID", namespace);
			String name = xmlChildText(node, "Name", namespace);
			if (uid != null && name != null) names.put(uid.trim(), name);
		}
		return names;
	}

	private static String assignmentName(ResourceAssignment source) {
		return (source.getTask() == null ? "" : source.getTask().getName())
			+ " (" + (source.getResource() == null ? "unassigned" : source.getResource().getName()) + ")";
	}

	private Assignment manualCostTarget(ResourceAssignment source, Map<ResourceAssignment, Assignment> targets) {
		Assignment target = targets.get(source);
		if (target == null && isUnassignedAssignment(source)
				&& state.getTask(source.getTask()) instanceof NormalTask task)
			target = task.findAssignment(ResourceImpl.getUnassignedInstance());
		return target;
	}

	private Map<ResourceAssignment, Assignment> manualCostTargets() {
		Map<ResourceAssignment, Assignment> targets = new java.util.IdentityHashMap<>();
		for (ImportedAssignmentScheduleDelays imported : importedAssignmentScheduleDelays)
			targets.put(imported.source(), imported.target());
		return targets;
	}

	/** Install the authored scalar after attachment and schedule initialization. */
	private void restoreManualActualCosts(Project project) throws IOException {
		boolean manual = mpxProjectFile.getProjectProperties().getEditableActualCosts();
		project.setManualActualCostMode(manual);
		if (!manual) return;
		Map<ResourceAssignment, Assignment> targets = manualCostTargets();
		Set<Assignment> handled = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		for (ResourceAssignment source : mpxProjectFile.getResourceAssignments()) {
			Assignment target = manualCostTarget(source, targets);
			Object raw = source.getCachedValue(AssignmentField.ACTUAL_COST);
			if (raw instanceof Number amount) {
				double cost = amount.doubleValue();
				if (target != null && handled.add(target) && Double.isFinite(cost))
					target.setManualActualCost(Double.valueOf(cost));
				else
					throw new IOException("Unrepresented manual actual cost: " + assignmentName(source) + ": " + amount);
			}
		}
	}

	/** Refuse mismatched authored totals rather than allow an import to save recomputed amounts. */
	private void validateManualActualCosts(Project project) throws IOException {
		if (!project.isManualActualCostMode()) return;
		Map<ResourceAssignment, Assignment> targets = manualCostTargets();
		for (ResourceAssignment source : mpxProjectFile.getResourceAssignments()) {
			Assignment target = manualCostTarget(source, targets);
			if (target == null) continue;
			String name = assignmentName(source);
			requireManualAmount(name, "actual cost", source.getCachedValue(AssignmentField.ACTUAL_COST), target.getActualCost(null));
			requireManualAmount(name, "remaining cost", source.getCachedValue(AssignmentField.REMAINING_COST), target.getRemainingCost(null));
			requireManualAmount(name, "cost", source.getCachedValue(AssignmentField.COST), target.getCost(null));
		}
		for (org.mpxj.Task source : mpxProjectFile.getTasks()) {
			if (!(state.getTask(source) instanceof NormalTask task)) continue;
			String name = source.getName();
			requireManualAmount(name, "actual cost", source.getCachedValue(TaskField.ACTUAL_COST), task.getActualCost(null));
			requireManualAmount(name, "remaining cost", source.getCachedValue(TaskField.REMAINING_COST), task.getRemainingCost(null));
			requireManualAmount(name, "cost", source.getCachedValue(TaskField.COST), task.getCost(null));
		}
	}

	private static void requireManualAmount(String name, String field, Object raw, double actual) throws IOException {
		if (raw instanceof Number source && (!Double.isFinite(source.doubleValue()) || !Double.isFinite(actual)
				|| Math.abs(actual - source.doubleValue()) >= 0.005D))
			throw new IOException("Unrepresented manual " + field + ": " + name + ": source " + source + ", computed " + actual);
	}

	private static void captureImportedBaselineFixedCostProfiles(Project project) {
		for (Task task : project.getTaskList()) {
			if (!(task instanceof NormalTask summary)) continue;
			for (int slot = 0; slot <= 10; slot++) {
				if (!(summary.getSnapshot(Integer.valueOf(slot)) instanceof TaskSnapshot snapshot)) continue;
				java.util.ArrayList<TaskSnapshot.FixedCostProfile> profiles = new java.util.ArrayList<>();
				collectImportedBaselineFixedCosts(summary, slot, profiles);
				snapshot.setRolledUpFixedCostProfiles(profiles);
			}
		}
	}

	private static void collectImportedBaselineFixedCosts(NormalTask summary, int slot,
		java.util.List<TaskSnapshot.FixedCostProfile> profiles) {
		java.util.Collection<com.microproject.node.Node> children = summary.getWbsChildrenNodes();
		if (children == null) return;
		for (com.microproject.node.Node node : children) {
			if (!(node.getImpl() instanceof NormalTask child)) continue;
			if (child.getSnapshot(Integer.valueOf(slot)) instanceof TaskSnapshot childSnapshot) {
				TaskSnapshot.FixedCostProfile profile = childSnapshot.captureOwnFixedCostProfile(
					child.getEffectiveWorkCalendar());
				if (profile != null) profiles.add(profile);
			}
			collectImportedBaselineFixedCosts(child, slot, profiles);
		}
	}

	private void keepResourceAmounts() {
		var assignments = importedAssignmentScheduleDelays.stream()
			.map(imported -> new CostResourceAmounts.Imported(imported.source(), imported.target())).toList();
		List<String> lost = new ArrayList<>(state.drainLostAmounts());
		lost.addAll(CostResourceAmounts.apply(assignments));
		lost.addAll(CostResourceAmounts.differingMaterials(assignments));
		if (lost.isEmpty()) return;
		String warning = MessageFormat.format(Messages.getString("Message.resourceAmountsNotImported"),
			String.join(", ", lost));
		importWarnings.add(warning);
		Alert.warn(warning);
	}

	private void warnOvertimeNotKept() {
		if (!state.getIgnoredOvertime().isEmpty())
			Alert.warn(MpxImportState.ignoredOvertimeWarning(state.getIgnoredOvertime()));
		MpxAssignmentConverter converter = new MpxAssignmentConverter();
		List<String> names = importedAssignmentScheduleDelays.stream()
			.filter(imported -> state.isOvertimeNotKept(imported.target())
				|| converter.overtimeChanged(imported.source(), imported.target(), state))
			.map(imported -> imported.target().getTask().getName() + " (" + imported.target().getResource().getName() + ")")
			.toList();
		if (names.isEmpty()) return;
		String warning = MessageFormat.format(Messages.getString("Message.overtimeNotKept"), String.join(", ", names));
		importWarnings.add(warning);
		Alert.warn(warning);
	}

	/** Installs and checks the timephased work of an MPO once its saved task dates are back (#3278). */
	public void installNativeTimephasedWork() {
		state.validatePostSchedule();
	}

	private void restoreImportedAssignmentScheduleDelays() {
		MpxAssignmentConverter converter = new MpxAssignmentConverter();
		for (ImportedAssignmentScheduleDelays imported : importedAssignmentScheduleDelays) {
			converter.restoreScheduleDelays(imported.source(), imported.target(), state);
		}
	}
	
	
	public void parseProject(InputStream in, String extension) throws Exception {
		try (InputStream input = in) {
			resetRawMspdiInputState();
			boolean xlsx = "xlsx".equalsIgnoreCase(extension);
			// All these formats build an in-memory model. Read under the limit for
			// the requested input once, before inspecting or parsing those bytes.
			byte[] data = xlsx ? BoundedInput.readXlsxImport(input) : BoundedInput.readMspImport(input);
			if (xlsx && !hasMspdiPrefix(data)) {
				parseWorkbook(data);
				return;
			}

			// Some external callers have historically supplied plain MSPDI with
			// an XLSX suffix. Keep that XML path, using the original bounded bytes.
			String effectiveExtension = xlsx ? "xml" : extension;
			if ("xml".equalsIgnoreCase(effectiveExtension))
				applyRawMspdiData(data);
			else if ("mpx".equalsIgnoreCase(effectiveExtension))
				validateMpxProjectHeader(data);

			reader = createReader(effectiveExtension);
			mpxProjectFile = readProjectFile(prepareProjectStream(new ByteArrayInputStream(data)));
			if (reader instanceof MPPReader && java.util.Arrays.asList(9, 12, 14).contains(mpxProjectFile.getProjectProperties().getMppFileType())) {
				try {
					mppSource = com.microproject.exchange.mpp.Mpp14SourceData.read(data, mpxProjectFile);
				} catch (java.io.IOException | RuntimeException ex) {
					// Optional data only: a damaged stream must not stop the project from opening.
					importWarnings.add("Cannot retain optional MPP view and work streams: " + ex.getMessage());
				}
			}
			applyScheduleFromDefault();
			if ("xml".equalsIgnoreCase(effectiveExtension)) finishInstantsWhenTheyStart();
			state.setMpxProjectFile(mpxProjectFile);
		}
	}

	/** The MSPDI schema's default for ScheduleFromStart is true; MPXJ reads a missing element as false (#3383). */
	private void applyScheduleFromDefault() {
		if (rawScheduleFromOmitted)
			mpxProjectFile.getProjectProperties().setScheduleFrom(org.mpxj.ScheduleFrom.START);
		rawTaskConstraints.forEach((uid, constraint) -> {
			var task = mpxProjectFile.getTaskByUniqueID(Math.toIntExact(uid));
			if (task != null) {
				task.setConstraintType(constraint.type());
				task.setConstraintDate(constraint.date());
			}
		});
	}

	/**
	 * Earlier versions saved a task without duration that starts outside working hours with a finish at the working
	 * time before it. Such a task, and a baseline of it, finishes when it starts (#4270).
	 */
	private void finishInstantsWhenTheyStart() {
		for (org.mpxj.Task task : mpxProjectFile.getTasks()) {
			if (isFinishedBeforeItsStart(task.getStart(), task.getFinish(), task.getDuration()))
				task.setFinish(task.getStart());
			if (isFinishedBeforeItsStart(task.getBaselineStart(), task.getBaselineFinish(), task.getBaselineDuration()))
				task.setBaselineFinish(task.getBaselineStart());
			for (int slot = 1; slot <= 10; slot++)
				if (isFinishedBeforeItsStart(task.getBaselineStart(slot), task.getBaselineFinish(slot), task.getBaselineDuration(slot)))
					task.setBaselineFinish(slot, task.getBaselineStart(slot));
		}
	}

	private static boolean isFinishedBeforeItsStart(java.time.LocalDateTime start, java.time.LocalDateTime finish, Duration duration) {
		return start != null && finish != null && finish.isBefore(start) && (duration == null || duration.getDuration() == 0D);
	}

	private void parseWorkbook(byte[] data) throws Exception {
		MicroProjectXlsxReader workbookReader = new MicroProjectXlsxReader();
		switch (workbookReader.readForImport(data)) {
			case MicroProjectXlsxReader.NativeWorkbook nativeWorkbook -> nativeProject = nativeWorkbook.project();
			case MicroProjectXlsxReader.ConvertedWorkbook converted -> {
				byte[] embeddedMspdiXml = converted.embeddedMspdiXml();
				if (embeddedMspdiXml != null) {
					// The fallback sheet is an interchange document, not a native XLSX snapshot.
					applyRawMspdiData(embeddedMspdiXml);
					state.setMspdi(true);
				}
				reader = workbookReader;
				mpxProjectFile = converted.projectFile();
				applyScheduleFromDefault();
				if (embeddedMspdiXml != null) finishInstantsWhenTheyStart();
				state.setMpxProjectFile(mpxProjectFile);
			}
		}
	}

	private static void validateMpxProjectHeader(byte[] data) throws org.mpxj.MPXJException {
		String text = new String(data, StandardCharsets.ISO_8859_1);
		for (String line : text.split("\\r?\\n")) {
			if (line.startsWith("30,")) {
				return;
			}
		}
		throw new org.mpxj.MPXJException("Invalid MPX file: missing Project Header record (30)");
	}

	private void resetRawMspdiInputState() {
		importWarnings.clear();
		mppSource = null;
		nativeLinkOnly = Map.of();
		rawProjectBoundary = MspdiProjectBoundary.Declarations.NONE;
		rawScheduleFromOmitted = false;
		rawTaskConstraints = Map.of();
		rawManualAssignmentCosts = Map.of();
		mpxProjectFile = null;
		nativeProject = null;
		reader = null;
		state.setMpxProjectFile(null);
		state.resetCalendarMappings();
		earliestTaskStart = -1L;
		mpxRootTask = null;
		state.setMspdi(false);
		state.setRawMspdiAssignmentWork(Map.of());
		state.setRawMspdiAssignmentBaselineWork(Map.of());
		state.setRawMspdiAssignmentBaselineCost(Map.of());
		state.setRawMspdiAssignmentBaselines(Map.of());
		state.setRawMspdiTaskBaselines(Map.of());
		rawTaskBaselinePeriods = Map.of();
		rawResourceBaselinePeriods = Map.of();
		misplacedTaskBaselineRows = Set.of();
		misplacedResourceBaselineRows = Set.of();
		state.setRawMspdiResourceRates(Map.of());
		state.setRawMspdiRateRows(Map.of());
		state.setRawMpoMaterialRates(Map.of());
		state.setRawMpoMaterialAssignments(Map.of());
		state.setVariableRateAssignments(Set.of());
	}

	private boolean hasDeclaredProjectBoundary() {
		return rawProjectBoundary.appliesTo(mpxProjectFile.getProjectProperties().getScheduleFrom());
	}

	private void applyRawMspdiData(byte[] xml) throws Exception {
		RawMspdiData rawData = parseRawMspdiData(xml);
		rawProjectBoundary = rawData.projectBoundary();
		rawScheduleFromOmitted = rawData.scheduleFromOmitted();
		state.setRawMspdiAssignmentWork(rawData.assignmentWork());
		state.setRawMspdiAssignmentBaselineWork(rawData.assignmentBaselineWork());
		state.setRawMspdiAssignmentBaselineCost(rawData.assignmentBaselineCost());
		state.setRawMspdiAssignmentBaselines(rawData.assignmentBaselines());
		state.setRawMspdiTaskBaselines(rawData.taskBaselines());
		rawTaskBaselinePeriods = rawData.taskBaselinePeriods();
		rawResourceBaselinePeriods = rawData.resourceBaselinePeriods();
		misplacedTaskBaselineRows = rawData.misplacedTaskBaselineRows();
		misplacedResourceBaselineRows = rawData.misplacedResourceBaselineRows();
		state.setRawMspdiResourceRates(rawData.resourceRates());
		state.setRawMspdiRateRows(rawData.rateRows());
		state.setRawMpoMaterialRates(rawData.materialRates());
		state.setRawMpoMaterialAssignments(rawData.materialAssignments());
		state.setVariableRateAssignments(rawData.variableRateAssignments());
		if (!rawData.droppedAssignmentFieldIds().isEmpty()) {
			String warning = MessageFormat.format(Messages.getString("Message.mspdiAssignmentCustomFieldsNotImported"),
				String.join(", ", rawData.droppedAssignmentFieldIds()));
			importWarnings.add(warning);
			Alert.warn(warning);
		}
	}

	/** Values of the file that this import could not keep, as the messages already shown to the user. */
	public List<String> getImportWarnings() {
		return List.copyOf(importWarnings);
	}

	private AbstractProjectReader createReader(String extension) {
		if (extension == null) {
			throw new IllegalArgumentException("Unsupported import extension: null");
		}
		if (isMspdiExtension(extension)) {
			state.setMspdi(true);
			return new org.mpxj.mspdi.MSPDIReader();
		}
		if (extension.equals("mpp"))
			return new MPPReader();
		if (extension.equals("mpx"))
			return new MPXReader();
		if (extension.equals("planner"))
			return new PlannerReader();
		throw new IllegalArgumentException("Unsupported import extension: " + extension);
	}

	private boolean isMspdiExtension(String extension) {
		if (extension == null) {
			return false;
		}
		return extension.equals("xml") || extension.equals("pod");
	}

	private ProjectFile readProjectFile(InputStream source) throws Exception {
		return reader.read(source);
	}

	private InputStream prepareProjectStream(InputStream in) {
		if (in instanceof BufferedInputStream) {
			return in;
		}
		return new BufferedInputStream(in);
	}

	private record RawMspdiData(MspdiProjectBoundary.Declarations projectBoundary,
		Map<Long, MpxImportState.RawMspdiAssignmentWork> assignmentWork,
		Map<Long, Map<Integer, List<MpxImportState.RawMspdiWorkInterval>>> assignmentBaselineWork,
		Map<Long, Map<Integer, List<MpxImportState.RawMspdiCostInterval>>> assignmentBaselineCost,
		Map<Long, Map<Integer, MpxImportState.RawMspdiAssignmentBaseline>> assignmentBaselines,
		Map<Long, Map<Integer, MpxImportState.RawMspdiTaskBaseline>> taskBaselines,
		Map<Long, List<ImportedBaselinePeriod>> taskBaselinePeriods,
		Map<Long, List<ImportedBaselinePeriod>> resourceBaselinePeriods,
		Set<Long> misplacedTaskBaselineRows,
		Set<Long> misplacedResourceBaselineRows,
		Map<Long, MpxImportState.RawMspdiResourceRates> resourceRates,
		Map<Long, Map<MpxImportState.RateRowKey, MpxImportState.RawMspdiRateRow>> rateRows,
		Map<Long, List<MpxImportState.RawMpoMaterialRate>> materialRates,
		Map<Long, MpxImportState.RawMpoMaterialAssignment> materialAssignments,
		Set<Long> variableRateAssignments, List<String> droppedAssignmentFieldIds, boolean scheduleFromOmitted) { }

	private RawMspdiData parseRawMspdiData(byte[] xml)
			throws Exception {
		org.w3c.dom.Document document = MspdiProjectBoundary.parseSecureDocument(xml);
		if (state.isNativeMpoSnapshot())
			nativeLinkOnly = standaloneMpo ? com.microproject.exchange.MpoExternalPredecessors.linkOnlyReferences(document)
				: com.microproject.exchange.MpoExternalPredecessors.linkedFileReferences(document);
		MspdiProjectBoundary.Declarations projectBoundary = MspdiProjectBoundary.declarations(document);
		String namespace = document.getDocumentElement().getNamespaceURI();
		rejectRawManualCostProfiles(document, namespace);
		List<String> droppedAssignmentFieldIds = com.microproject.exchange.mpx.converter.MpxCustomFieldsConverter
			.validateMspdiValues(document, namespace);
		org.w3c.dom.NodeList assignments = MspdiProjectBoundary.snapshot(document.getElementsByTagNameNS(namespace, "Assignment"));
		Map<Long, MpxImportState.RawMspdiAssignmentWork> result = new HashMap<>();
		Map<Long, Map<Integer, List<MpxImportState.RawMspdiWorkInterval>>> assignmentBaselineWork = new HashMap<>();
		Map<Long, Map<Integer, List<MpxImportState.RawMspdiCostInterval>>> assignmentBaselineCost = new HashMap<>();
		Map<Long, Map<Integer, MpxImportState.RawMspdiAssignmentBaseline>> assignmentBaselines = new HashMap<>();
		Map<Long, Map<Integer, MpxImportState.RawMspdiTaskBaseline>> taskBaselines = new HashMap<>();
		Map<Long, List<ImportedBaselinePeriod>> taskBaselinePeriods = new HashMap<>();
		Map<Long, List<ImportedBaselinePeriod>> resourceBaselinePeriods = new HashMap<>();
		Set<Long> misplacedTaskBaselineRows = new java.util.HashSet<>();
		Set<Long> misplacedResourceBaselineRows = new java.util.HashSet<>();
		Map<Long, MpxImportState.RawMspdiResourceRates> resourceRates = new HashMap<>();
		Map<Long, Map<MpxImportState.RateRowKey, MpxImportState.RawMspdiRateRow>> rateRows = new HashMap<>();
		Map<Long, List<MpxImportState.RawMpoMaterialRate>> materialRates = new HashMap<>();
		Map<Long, MpxImportState.RawMpoMaterialAssignment> materialAssignments = new HashMap<>();
		Set<Long> variableRateAssignments = new java.util.HashSet<>();
		org.w3c.dom.NodeList resources = MspdiProjectBoundary.snapshot(document.getElementsByTagNameNS(namespace, "Resource"));
		for (int index = 0; index < resources.getLength(); index++) {
			org.w3c.dom.Element resource = (org.w3c.dom.Element) resources.item(index);
			String rawUid = xmlChildText(resource, "UID", namespace);
			if (rawUid == null) continue;
			String type = xmlChildText(resource, "Type", namespace);
			boolean material = state.isNativeMpoSnapshot() && type != null && "0".equals(type.trim())
				// MSPDI writes a cost resource as type 0 as well.
				&& !"1".equals(xmlChildText(resource, "IsCostResource", namespace));
			if (material && materialRates.put(Long.valueOf(rawUid.trim()), readMpoMaterialRates(resource, namespace)) != null)
				throw new IllegalArgumentException("MPO contains duplicate material resource UIDs");
			if (!material) rateRows.put(Long.valueOf(rawUid.trim()), readMspdiRateRows(resource, namespace));
			readOwnerBaselinePeriods(resource, namespace, MpxImportState::resourceBaselineWorkType,
				Long.parseLong(rawUid.trim()), resourceBaselinePeriods, misplacedResourceBaselineRows);
			MpxImportState.RawMspdiResourceRates rates = new MpxImportState.RawMspdiResourceRates(
				parseMspdiResourceRate(xmlChildText(resource, "StandardRate", namespace),
					xmlChildText(resource, "StandardRateFormat", namespace)),
				parseMspdiResourceRate(xmlChildText(resource, "OvertimeRate", namespace),
					xmlChildText(resource, "OvertimeRateFormat", namespace)),
				material ? readMpoMaterialCostPerUse(resource, namespace)
					: parseMspdiResourceCost(xmlChildText(resource, "CostPerUse", namespace)));
			if ((rates.standardRate() != null || rates.overtimeRate() != null || rates.costPerUse() != null)
				&& resourceRates.put(Long.valueOf(rawUid), rates) != null)
				throw new IllegalArgumentException("MSPDI contains duplicate resource UIDs with scalar rates");
		}
		String scheduleFromStart = xmlChildText(document.getDocumentElement(), "ScheduleFromStart", namespace);
		boolean fromFinish = scheduleFromStart != null && Set.of("0", "false").contains(scheduleFromStart.trim());
		Map<Long, RawTaskConstraint> taskConstraints = new HashMap<>();
		var xmlDates = javax.xml.datatype.DatatypeFactory.newDefaultInstance();
		org.w3c.dom.NodeList tasks = MspdiProjectBoundary.snapshot(document.getElementsByTagNameNS(namespace, "Task"));
		for (int index = 0; index < tasks.getLength(); index++) {
			org.w3c.dom.Element task = (org.w3c.dom.Element) tasks.item(index);
			String rawUid = xmlChildText(task, "UID", namespace);
			if (rawUid == null) continue;
			long uid = Long.parseLong(rawUid);
			String rawConstraint = xmlChildText(task, "ConstraintType", namespace);
			String rawDate = xmlChildText(task, "ConstraintDate", namespace);
			if (fromFinish && rawConstraint == null)
				taskConstraints.put(uid, new RawTaskConstraint(org.mpxj.ConstraintType.AS_LATE_AS_POSSIBLE, null));
			else if (rawConstraint != null && !state.isNativeMpoSnapshot())
				taskConstraints.put(uid, readConstraint(uid, rawConstraint, rawDate, xmlDates));
			readOwnerBaselinePeriods(task, namespace, MpxImportState::taskBaselineWorkType, uid, taskBaselinePeriods,
				misplacedTaskBaselineRows);
			Map<Integer, MpxImportState.RawMspdiTaskBaseline> baselines = new HashMap<>();
			java.util.Set<Integer> seenBaselineSlots = new java.util.HashSet<>();
			for (org.w3c.dom.Element baseline : xmlDirectChildren(task, "Baseline", namespace)) {
				String rawNumber = xmlChildText(baseline, "Number", namespace);
				String rawFormat = xmlChildText(baseline, "DurationFormat", namespace);
				String rawDuration = xmlChildText(baseline, "Duration", namespace);
				String rawBaselineCost = xmlChildText(baseline, "Cost", namespace);
				String rawFixedCost = xmlChildText(baseline, "FixedCost", namespace);
				if (rawNumber == null) continue;
				if (rawBaselineCost != null) parseMspdiCurrency(rawBaselineCost, "MSPDI baseline Cost");
				int slot = Integer.parseInt(rawNumber);
				if (slot < 0 || slot > 10) throw new IllegalArgumentException("MSPDI baseline number is outside 0..10");
				if (!seenBaselineSlots.add(Integer.valueOf(slot)))
					throw new IllegalArgumentException("MSPDI task contains duplicate baseline slots");
				Long durationMillis = null;
				Integer durationFormat = null;
				if (rawFormat != null && rawDuration != null) {
					int parsedFormat = Integer.parseInt(rawFormat);
					if (declaredDurationUnit(parsedFormat) != com.microproject.datatype.TimeUnit.NONE) {
						long parsedDuration = parseMspdiDuration(rawDuration);
						if (parsedDuration < 0L)
							throw new IllegalArgumentException("MSPDI baseline duration cannot be negative");
						durationMillis = Long.valueOf(parsedDuration);
						durationFormat = Integer.valueOf(parsedFormat);
					}
				}
				Double fixedCost = rawFixedCost == null ? null
					: Double.valueOf(parseMspdiCurrency(rawFixedCost, "MSPDI baseline FixedCost"));
				String rawWork = xmlChildText(baseline, "Work", namespace);
				Long workMillis = parseMspdiDuration(rawWork);
				if (workMillis != null && workMillis.longValue() < 0L)
					throw new IllegalArgumentException("MSPDI baseline work cannot be negative");
				if (workMillis != null && workMillis.longValue() == 0L) workMillis = null;
				if (durationMillis == null && fixedCost == null && workMillis == null) continue;
				MpxImportState.RawMspdiTaskBaseline previous = baselines.put(Integer.valueOf(slot),
					new MpxImportState.RawMspdiTaskBaseline(durationMillis, durationFormat, fixedCost, workMillis));
				if (previous != null) throw new IllegalArgumentException("MSPDI task contains duplicate baseline slots");
			}
			if (!baselines.isEmpty() && taskBaselines.put(Long.valueOf(uid), Map.copyOf(baselines)) != null)
				throw new IllegalArgumentException("MSPDI contains duplicate task UIDs with baseline durations");
		}
		for (int index = 0; index < assignments.getLength(); index++) {
			org.w3c.dom.Element assignment = (org.w3c.dom.Element) assignments.item(index);
			String rawAssignmentUid = xmlChildText(assignment, "UID", namespace);
			if (rawAssignmentUid == null) continue;
			long assignmentUid = Long.parseLong(rawAssignmentUid);
			String fixedUnits = xmlChildText(assignment, "HasFixedRateUnits", namespace);
			if (fixedUnits != null && ("0".equals(fixedUnits.trim()) || "false".equals(fixedUnits.trim())))
				variableRateAssignments.add(Long.valueOf(assignmentUid));
			String rawResourceUid = xmlChildText(assignment, "ResourceUID", namespace);
			if (!materialRates.isEmpty() && rawResourceUid != null
					&& materialRates.containsKey(Long.valueOf(rawResourceUid.trim()))) {
				String rawQuantity = xmlChildText(assignment, "Units", namespace);
				if (rawQuantity == null)
					throw new IllegalArgumentException("MPO material requires explicit fixed Units");
				// The XML value is the quantity. MPXJ's in-memory Units multiplies this by 100.
				double quantity = parseFiniteDecimal(rawQuantity, "MPO material Units");
				long start = readMaterialAssignmentDate(assignment, namespace, "Start");
				long finish = readMaterialAssignmentDate(assignment, namespace, "Finish");
				var material = new MpxImportState.RawMpoMaterialAssignment(quantity, start, finish,
					readMaterialAssignmentDate(assignment, namespace, "ActualStart"),
					readMaterialAssignmentDate(assignment, namespace, "ActualFinish"),
					readMaterialAssignmentDate(assignment, namespace, "Stop"));
				if (quantity < 0D || start == 0L || finish == 0L || finish < start
						|| materialAssignments.put(Long.valueOf(assignmentUid), material) != null)
					throw new IllegalArgumentException("Invalid or duplicate MPO material assignment bounds or quantity");
			}
			Map<Integer, List<MpxImportState.RawMspdiWorkInterval>> baselineSlots = new HashMap<>();
			Map<Integer, List<MpxImportState.RawMspdiCostInterval>> baselineCostSlots = new HashMap<>();
			Map<Integer, MpxImportState.RawMspdiAssignmentBaseline> scalarBaselineSlots = new HashMap<>();
			for (org.w3c.dom.Element baseline : xmlDirectChildren(assignment, "Baseline", namespace)) {
				String rawNumber = xmlChildText(baseline, "Number", namespace);
				if (rawNumber == null) continue;
				int slot = Integer.parseInt(rawNumber);
				if (slot < 0 || slot > 10)
					throw new IllegalArgumentException("MSPDI assignment baseline number is outside 0..10");
				String rawStart = xmlChildText(baseline, "Start", namespace);
				String rawFinish = xmlChildText(baseline, "Finish", namespace);
				String rawWork = xmlChildText(baseline, "Work", namespace);
				if (rawStart != null || rawFinish != null || rawWork != null) {
					MpxImportState.RawMspdiAssignmentBaseline scalar =
						new MpxImportState.RawMspdiAssignmentBaseline(
							parseNullableMspdiWallTime(rawStart), parseNullableMspdiWallTime(rawFinish),
							parseMspdiDuration(rawWork));
					if (scalarBaselineSlots.put(Integer.valueOf(slot), scalar) != null)
						throw new IllegalArgumentException("MSPDI assignment contains duplicate baseline scalar slots");
				}
				List<MpxImportState.RawMspdiWorkInterval> intervals = new ArrayList<>();
				int expectedType = MpxImportState.assignmentBaselineWorkType(slot);
				List<MpxImportState.RawMspdiCostInterval> costIntervals = new ArrayList<>();
				int expectedCostType = MpxImportState.assignmentBaselineCostType(slot);
				for (org.w3c.dom.Element row : xmlDirectChildren(baseline, "TimephasedData", namespace)) {
					String rawType = xmlChildText(row, "Type", namespace);
					if (rawType == null) continue;
					java.math.BigInteger number = mspdiType(rawType);
					if (number == null || number.bitLength() >= Integer.SIZE)
						throw new NumberFormatException("For input string: \"" + rawType + "\"");
					int type = number.intValue();
					if (type != expectedType && type != expectedCostType) continue;
					if (!"2".equals(xmlChildText(row, "Unit", namespace)))
						throw new IllegalArgumentException("Assignment baseline rows require per-day units");
					long start = parseMspdiWallTime(xmlChildText(row, "Start", namespace));
					long finish = parseMspdiWallTime(xmlChildText(row, "Finish", namespace));
					if (finish <= start)
						throw new IllegalArgumentException("Assignment baseline row has invalid bounds");
					String rawValue = xmlChildText(row, "Value", namespace);
					if (type == expectedType) {
						Long rowWork = parseMspdiDuration(rawValue);
						if (rowWork == null || rowWork.longValue() < 0L)
							throw new IllegalArgumentException("Assignment baseline work row has invalid value");
						intervals.add(new MpxImportState.RawMspdiWorkInterval(expectedType, start, finish,
							rowWork.longValue()));
					} else {
						double rowCost = parseMspdiCost(rawValue);
						costIntervals.add(new MpxImportState.RawMspdiCostInterval(expectedCostType, start, finish, rowCost));
					}
				}
				if (!intervals.isEmpty() && baselineSlots.put(Integer.valueOf(slot), List.copyOf(intervals)) != null)
					throw new IllegalArgumentException("MSPDI assignment contains duplicate baseline work slots");
				if (!costIntervals.isEmpty() && baselineCostSlots.put(Integer.valueOf(slot), List.copyOf(costIntervals)) != null)
					throw new IllegalArgumentException("MSPDI assignment contains duplicate baseline cost slots");
			}
			readDirectAssignmentBaselineRows(assignment, namespace, scalarBaselineSlots.keySet(), baselineSlots, baselineCostSlots);
			if (!baselineSlots.isEmpty() && assignmentBaselineWork.put(Long.valueOf(assignmentUid),
				Map.copyOf(baselineSlots)) != null)
				throw new IllegalArgumentException("MSPDI contains duplicate assignment UIDs with baseline work");
			if (!baselineCostSlots.isEmpty() && assignmentBaselineCost.put(Long.valueOf(assignmentUid),
				Map.copyOf(baselineCostSlots)) != null)
				throw new IllegalArgumentException("MSPDI contains duplicate assignment UIDs with baseline cost");
			if (assignmentBaselines.put(Long.valueOf(assignmentUid), Map.copyOf(scalarBaselineSlots)) != null)
				throw new IllegalArgumentException("MSPDI contains duplicate assignment UIDs with baseline scalars");
			String rawWorkContour = xmlChildText(assignment, "WorkContour", namespace);
			boolean customContour = "8".equals(rawWorkContour);
			if (!customContour && !state.isNativeMpoSnapshot()) continue;
			long uid = assignmentUid;
			Long assignmentStart = parseNullableMspdiWallTime(xmlChildText(assignment, "Start", namespace));
			Long assignmentFinish = parseNullableMspdiWallTime(xmlChildText(assignment, "Finish", namespace));
			Long assignmentStop = parseNullableMspdiWallTime(xmlChildText(assignment, "Stop", namespace));
			Long work = parseMspdiDuration(xmlChildText(assignment, "Work", namespace));
			Long actual = parseMspdiDuration(xmlChildText(assignment, "ActualWork", namespace));
			Long remaining = parseMspdiDuration(xmlChildText(assignment, "RemainingWork", namespace));
			List<MpxImportState.RawMspdiWorkInterval> intervals = new ArrayList<>();
			if (customContour) {
				for (org.w3c.dom.Element row : xmlDirectChildren(assignment, "TimephasedData", namespace)) {
					String rawType = xmlChildText(row, "Type", namespace);
					java.math.BigInteger number = mspdiType(rawType);
					int type = number == null || number.bitLength() >= Integer.SIZE ? 0 : number.intValue();
					if (type == 3) {
						// Actual overtime by period only helps to take it out of the other rows; a bad row is skipped.
						String value = xmlChildText(row, "Value", namespace);
						String from = xmlChildText(row, "Start", namespace);
						String to = xmlChildText(row, "Finish", namespace);
						Long stated = parseMspdiDuration(xmlChildText(assignment, "OvertimeWork", namespace));
						if (stated != null && stated > 0L && value != null && from != null && to != null) {
							long start = parseMspdiWallTime(from);
							long finish = parseMspdiWallTime(to);
							long rowWork = parseMspdiDuration(value);
							if (finish > start && rowWork > 0L)
								intervals.add(new MpxImportState.RawMspdiWorkInterval(3, start, finish, rowWork));
						}
						continue;
					}
					if (type != 1 && type != 2) continue;
					if (!"2".equals(xmlChildText(row, "Unit", namespace)))
						throw new IllegalArgumentException("Custom MSPDI work rows require per-day units");
					long start = parseMspdiWallTime(xmlChildText(row, "Start", namespace));
					long finish = parseMspdiWallTime(xmlChildText(row, "Finish", namespace));
					Long rowWork = parseMspdiDuration(xmlChildText(row, "Value", namespace));
					boolean omitted = rowWork == null && !state.isNativeMpoSnapshot() && "-65535".equals(rawResourceUid)
						&& java.util.Objects.equals(work, 0L) && java.util.Objects.equals(actual, 0L)
						&& java.util.Objects.equals(remaining, 0L) && xmlDirectChildren(row, "Value", namespace).isEmpty();
					if (finish <= start || rowWork == null && !omitted || rowWork != null && rowWork.longValue() < 0L)
						throw new IllegalArgumentException("Custom MSPDI work row has invalid bounds or value");
					intervals.add(new MpxImportState.RawMspdiWorkInterval(type,
						start, finish, omitted ? 0L : rowWork.longValue(), omitted));
				}
			}
			if (result.put(Long.valueOf(uid), new MpxImportState.RawMspdiAssignmentWork(
				assignmentStart, assignmentFinish, assignmentStop, work, actual, remaining, intervals, "-65535".equals(rawResourceUid))) != null)
				throw new IllegalArgumentException("MSPDI contains duplicate assignment UIDs");
		}
		rawTaskConstraints = Map.copyOf(taskConstraints);
		return new RawMspdiData(projectBoundary, Map.copyOf(result), Map.copyOf(assignmentBaselineWork),
			Map.copyOf(assignmentBaselineCost), Map.copyOf(assignmentBaselines), Map.copyOf(taskBaselines),
			Map.copyOf(taskBaselinePeriods), Map.copyOf(resourceBaselinePeriods),
			Set.copyOf(misplacedTaskBaselineRows), Set.copyOf(misplacedResourceBaselineRows),
			Map.copyOf(resourceRates), Map.copyOf(rateRows), Map.copyOf(materialRates), Map.copyOf(materialAssignments),
			Set.copyOf(variableRateAssignments), droppedAssignmentFieldIds,
			MspdiProjectBoundary.childText(document.getDocumentElement(), "ScheduleFromStart", namespace) == null);
	}

	/**
	 * Adds the baseline rows stated directly under an Assignment, outside any Baseline element.
	 * Their Unit is only the bucket granularity; Value is the total of the row.
	 */
	private static void readDirectAssignmentBaselineRows(org.w3c.dom.Element assignment, String namespace,
			Set<Integer> scalarSlots,
			Map<Integer, List<MpxImportState.RawMspdiWorkInterval>> workSlots,
			Map<Integer, List<MpxImportState.RawMspdiCostInterval>> costSlots) {
		Map<Integer, List<MpxImportState.RawMspdiWorkInterval>> work = new HashMap<>();
		Map<Integer, List<MpxImportState.RawMspdiCostInterval>> cost = new HashMap<>();
		for (org.w3c.dom.Element row : xmlDirectChildren(assignment, "TimephasedData", namespace)) {
			Integer type = xmlInteger(xmlChildText(row, "Type", namespace));
			if (type == null || xmlDirectChildren(row, "Value", namespace).isEmpty()) continue;
			for (int slot = 0; slot <= 10; slot++) {
				boolean isWork = type.intValue() == MpxImportState.assignmentBaselineWorkType(slot);
				if (!isWork && type.intValue() != MpxImportState.assignmentBaselineCostType(slot)) continue;
				long[] bounds = parseBaselineRowBounds(row, namespace);
				long start = bounds[0];
				long finish = bounds[1];
				String rawValue = xmlChildText(row, "Value", namespace);
				// A milestone states nothing at one instant; there is no period to keep.
				if (finish == start) {
					if ((isWork ? parseBaselineRowWork(rawValue) : parseMspdiCost(rawValue)) == 0) continue;
					throw new IllegalArgumentException("Assignment baseline row has invalid bounds");
				}
				if (isWork) {
					long rowWork = parseBaselineRowWork(rawValue);
					work.computeIfAbsent(slot, key -> new ArrayList<>())
						.add(new MpxImportState.RawMspdiWorkInterval(type, start, finish, rowWork));
				} else {
					cost.computeIfAbsent(slot, key -> new ArrayList<>())
						.add(new MpxImportState.RawMspdiCostInterval(type, start, finish, parseMspdiCost(rawValue)));
				}
			}
		}
		// Zeros alone state no baseline; installing them would copy the current work into the slot.
		Set<Integer> empty = new java.util.HashSet<>(work.keySet());
		empty.addAll(cost.keySet());
		empty.removeIf(slot -> scalarSlots.contains(slot) || workSlots.containsKey(slot) || costSlots.containsKey(slot)
			|| work.getOrDefault(slot, List.of()).stream().anyMatch(row -> row.work() != 0L)
			|| cost.getOrDefault(slot, List.of()).stream().anyMatch(row -> row.cost() != 0.0D));
		work.keySet().removeAll(empty);
		cost.keySet().removeAll(empty);
		mergeDirectBaselineRows(workSlots, work, java.util.Comparator
			.comparingLong(MpxImportState.RawMspdiWorkInterval::start)
			.thenComparingLong(MpxImportState.RawMspdiWorkInterval::finish)
			.thenComparingLong(MpxImportState.RawMspdiWorkInterval::work));
		mergeDirectBaselineRows(costSlots, cost, java.util.Comparator
			.comparingLong(MpxImportState.RawMspdiCostInterval::start)
			.thenComparingLong(MpxImportState.RawMspdiCostInterval::finish)
			.thenComparingDouble(MpxImportState.RawMspdiCostInterval::cost));
	}

	/** Checks the unit of a baseline row, if it states one, and returns its start and finish, which a milestone can have at one instant. */
	private static long[] parseBaselineRowBounds(org.w3c.dom.Element row, String namespace) {
		String unit = xmlChildText(row, "Unit", namespace);
		if (unit != null && !Set.of("0", "1", "2", "3", "5", "8").contains(unit.trim()))
			throw new IllegalArgumentException("Baseline row has an invalid unit");
		long start = parseMspdiWallTime(xmlChildText(row, "Start", namespace));
		long finish = parseMspdiWallTime(xmlChildText(row, "Finish", namespace));
		if (finish < start)
			throw new IllegalArgumentException("Baseline row has invalid bounds");
		return new long[] { start, finish };
	}

	private static long parseBaselineRowWork(String value) {
		Long work = parseMspdiDuration(value);
		if (work == null || work.longValue() < 0L)
			throw new IllegalArgumentException("Baseline work row has invalid value");
		return work.longValue();
	}

	/** Baseline 0 has the types 4, 5 and 7 to 10; baselines 1 to 10 have six each from 16. */
	private static boolean isBaselineRowType(int type) {
		return type == 4 || type == 5 || type >= 7 && type <= 10 || type >= 16 && type <= 75;
	}

	/** Reads the baseline rows a Task or Resource states about itself. Rows of another owner's types are only noted. */
	private static void readOwnerBaselinePeriods(org.w3c.dom.Element owner, String namespace,
			java.util.function.IntUnaryOperator workType, long uid,
			Map<Long, List<ImportedBaselinePeriod>> result, Set<Long> misplaced) {
		List<ImportedBaselinePeriod> periods = new ArrayList<>();
		for (org.w3c.dom.Element row : xmlDirectChildren(owner, "TimephasedData", namespace)) {
			Integer type = xmlInteger(xmlChildText(row, "Type", namespace));
			if (type == null || xmlDirectChildren(row, "Value", namespace).isEmpty()) continue;
			boolean known = false;
			for (int slot = 0; slot <= 10; slot++) {
				boolean cost = type.intValue() == workType.applyAsInt(slot) + 1;
				if (!cost && type.intValue() != workType.applyAsInt(slot)) continue;
				known = true;
				long[] bounds = parseBaselineRowBounds(row, namespace);
				String rawValue = xmlChildText(row, "Value", namespace);
				java.math.BigDecimal value;
				if (cost) {
					parseMspdiCost(rawValue);
					value = new java.math.BigDecimal(rawValue.trim()).movePointLeft(2);
				} else {
					value = java.math.BigDecimal.valueOf(parseBaselineRowWork(rawValue));
				}
				String unit = xmlChildText(row, "Unit", namespace);
				periods.add(new ImportedBaselinePeriod(slot, cost, bounds[0], bounds[1], value,
					unit == null ? null : Integer.valueOf(unit.trim())));
			}
			if (!known && isBaselineRowType(type.intValue())) misplaced.add(uid);
		}
		if (!periods.isEmpty() && result.put(uid, List.copyOf(periods)) != null)
			throw new IllegalArgumentException("MSPDI contains duplicate UIDs with baseline rows");
	}

	/** The same rows stated in both places count once; different ones leave no way to choose. */
	private static <R> void mergeDirectBaselineRows(Map<Integer, List<R>> nested, Map<Integer, List<R>> direct,
			java.util.Comparator<R> order) {
		direct.forEach((slot, rows) -> {
			// Each row is positioned from the ones before it.
			List<R> stated = nested.putIfAbsent(slot, rows.stream().sorted(order).toList());
			if (stated != null && !stated.stream().sorted(order).toList()
					.equals(rows.stream().sorted(order).toList()))
				throw new IllegalArgumentException("MSPDI assignment states different baseline rows twice");
		});
	}

	/** An XML integer such as 16, 016 or +16; null when the value is not one. */
	private static Integer xmlInteger(String value) {
		java.math.BigInteger number = mspdiType(value);
		return number == null || number.bitLength() >= Integer.SIZE ? null : Integer.valueOf(number.intValue());
	}

	private static Map<MpxImportState.RateRowKey, MpxImportState.RawMspdiRateRow> readMspdiRateRows(
			org.w3c.dom.Element resource, String namespace) {
		Map<MpxImportState.RateRowKey, MpxImportState.RawMspdiRateRow> result = new HashMap<>();
		for (org.w3c.dom.Element rates : xmlDirectChildren(resource, "Rates", namespace)) {
			for (org.w3c.dom.Element row : xmlDirectChildren(rates, "Rate", namespace)) {
				String table = xmlChildText(row, "RateTable", namespace);
				if (table == null) continue;
				Long start;
				try {
					start = parseMpoRateDate(xmlChildText(row, "RatesFrom", namespace),
						org.mpxj.common.LocalDateTimeHelper.START_DATE_NA);
				} catch (java.time.format.DateTimeParseException unusual) {
					continue; // keep what the library reads
				}
				result.put(new MpxImportState.RateRowKey(Integer.parseInt(table.trim()), start),
					new MpxImportState.RawMspdiRateRow(
						parseMspdiResourceRate(xmlChildText(row, "StandardRate", namespace),
							xmlChildText(row, "StandardRateFormat", namespace)),
						parseMspdiResourceRate(xmlChildText(row, "OvertimeRate", namespace),
							xmlChildText(row, "OvertimeRateFormat", namespace))));
			}
		}
		return result;
	}


	/** MPXJ rounds material rates on read; retain precise rows keyed by table and date in each resource. */
	private static List<MpxImportState.RawMpoMaterialRate> readMpoMaterialRates(
			org.w3c.dom.Element resource, String namespace) {
		readMpoMaterialRate(resource, namespace);
		Map<MpxImportState.RateRowKey, MpxImportState.RawMpoMaterialRate> result = new HashMap<>();
		for (org.w3c.dom.Element rates : xmlDirectChildren(resource, "Rates", namespace)) {
			for (org.w3c.dom.Element row : xmlDirectChildren(rates, "Rate", namespace)) {
				String rawTable = xmlChildText(row, "RateTable", namespace);
				if (rawTable == null) throw new IllegalArgumentException("MPO material rate row is missing its table");
				int table = Integer.parseInt(rawTable.trim());
				if (table < 0 || table >= org.mpxj.CostRateTable.MAX_TABLES)
					throw new IllegalArgumentException("Invalid MPO material rate table");
				Long start = parseMpoRateDate(xmlChildText(row, "RatesFrom", namespace),
					org.mpxj.common.LocalDateTimeHelper.START_DATE_NA);
				Long finish = parseMpoRateDate(xmlChildText(row, "RatesTo", namespace),
					org.mpxj.common.LocalDateTimeHelper.END_DATE_NA);
				if (start != null && finish != null && finish.longValue() <= start.longValue())
					throw new IllegalArgumentException("Invalid MPO material rate date interval");
				double amount = readMpoMaterialRate(row, namespace);
				Double costPerUse = readMpoMaterialCostPerUse(row, namespace);
				var rate = new MpxImportState.RawMpoMaterialRate(table, start, finish, amount,
					costPerUse == null ? 0D : costPerUse.doubleValue());
				if (result.put(new MpxImportState.RateRowKey(table, start), rate) != null)
					throw new IllegalArgumentException("MPO has duplicate material rate table and effective date");
			}
		}
		return result.values().stream().sorted(java.util.Comparator.comparingInt(MpxImportState.RawMpoMaterialRate::table)
			.thenComparing(MpxImportState.RawMpoMaterialRate::effectiveStart,
				java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder()))).toList();
	}

	private static Long parseMpoRateDate(String value, java.time.LocalDateTime openBoundary) {
		if (value == null || value.isBlank()) return null;
		java.time.LocalDateTime date = java.time.LocalDateTime.parse(value.trim());
		return openBoundary.equals(date) ? null : MpxDates.toModelWallTime(date);
	}

	private static long readMaterialAssignmentDate(org.w3c.dom.Element assignment, String namespace, String field) {
		String value = xmlChildText(assignment, field, namespace);
		if (value == null) return 0L;
		var date = java.time.LocalDateTime.parse(value.trim());
		if (date.getNano() % 1_000_000 != 0)
			throw new IllegalArgumentException("MPO material " + field + " must have millisecond precision");
		return MpxDates.toModelWallTime(date);
	}

	private static Double readMpoMaterialCostPerUse(org.w3c.dom.Element node, String namespace) {
		String value = xmlChildText(node, "CostPerUse", namespace);
		// MSPDI CostPerUse is measured in hundredths; convert before moving to a binary double.
		return value == null ? null : Double.valueOf(parseFiniteDecimal(value, "MPO material CostPerUse", 2));
	}

	private static double readMpoMaterialRate(org.w3c.dom.Element scalarOrRow, String namespace) {
		String rawStandard = xmlChildText(scalarOrRow, "StandardRate", namespace);
		String rawOvertime = xmlChildText(scalarOrRow, "OvertimeRate", namespace);
		double standard = rawStandard == null ? 0D : parseFiniteDecimal(rawStandard, "MPO material StandardRate");
		String format = xmlChildText(scalarOrRow, "StandardRateFormat", namespace);
		if (standard != 0D && (format == null || !"8".equals(format.trim())))
			throw new IllegalArgumentException("MPO material rate must be per unit");
		if (rawOvertime != null && parseFiniteDecimal(rawOvertime, "MPO material OvertimeRate") != 0D)
			throw new IllegalArgumentException("MPO material overtime rates are not supported");
		return standard;
	}

	/**
	 * The stored amount is always per hour, except for a material's amount per unit; the format only
	 * names the unit the rate is displayed in
	 * (https://learn.microsoft.com/en-us/office-project/xml-data-interchange/standardrateformat-element).
	 */
	private static com.microproject.datatype.Rate parseMspdiResourceRate(String rawValue, String rawFormat) {
		if (rawValue == null) return null;
		double amount = new java.math.BigDecimal(rawValue.trim()).doubleValue();
		int format = rawFormat == null ? 2 : Integer.parseInt(rawFormat.trim());
		int unit = switch (format) {
			case 1 -> com.microproject.datatype.TimeUnit.MINUTES;
			case 2 -> com.microproject.datatype.TimeUnit.HOURS;
			case 3 -> com.microproject.datatype.TimeUnit.DAYS;
			case 4 -> com.microproject.datatype.TimeUnit.WEEKS;
			case 5 -> com.microproject.datatype.TimeUnit.MONTHS;
			case 7 -> com.microproject.datatype.TimeUnit.YEARS;
			case 8 -> com.microproject.datatype.TimeUnit.NON_TEMPORAL;
			default -> com.microproject.datatype.TimeUnit.NONE;
		};
		if (unit == com.microproject.datatype.TimeUnit.NONE) return null;
		double factor = unit == com.microproject.datatype.TimeUnit.NON_TEMPORAL ? 1.0D
			: 60D * 60D * 1000D;
		return new com.microproject.datatype.Rate(amount / factor, unit);
	}

	private static Double parseMspdiResourceCost(String rawValue) {
		return rawValue == null ? null
			: Double.valueOf(parseMspdiCurrency(rawValue, "MSPDI resource CostPerUse"));
	}

	private static double parseMspdiCurrency(String rawValue, String fieldName) {
		return org.mpxj.mspdi.DatatypeConverter.parseCurrency(Double.valueOf(parseFiniteDecimal(rawValue, fieldName))).doubleValue();
	}

	private static double parseFiniteDecimal(String rawValue, String fieldName) {
		return parseFiniteDecimal(rawValue, fieldName, 0);
	}

	private static double parseFiniteDecimal(String rawValue, String fieldName, int scale) {
		double parsed;
		try {
			parsed = new java.math.BigDecimal(rawValue.trim()).movePointLeft(scale).doubleValue();
		} catch (NumberFormatException exception) {
			throw new IllegalArgumentException(fieldName + " must be numeric", exception);
		}
		if (!Double.isFinite(parsed)) throw new IllegalArgumentException(fieldName + " must be finite");
		return parsed;
	}

	private static double parseMspdiCost(String value) {
		if (value == null)
			throw new IllegalArgumentException("Assignment baseline cost row has no value");
		double parsed = parseMspdiCurrency(value, "Assignment baseline cost");
		if (parsed < 0.0D)
			throw new IllegalArgumentException("Assignment baseline cost must be nonnegative");
		return parsed;
	}

	private static String xmlChildText(org.w3c.dom.Element parent, String name, String namespace) {
		for (org.w3c.dom.Node child = parent.getFirstChild(); child != null; child = child.getNextSibling())
			if (child instanceof org.w3c.dom.Element element && name.equals(element.getLocalName())
					&& namespace.equals(element.getNamespaceURI())) return element.getTextContent();
		return null;
	}

	private static List<org.w3c.dom.Element> xmlDirectChildren(org.w3c.dom.Element parent, String name,
		String namespace) {
		List<org.w3c.dom.Element> result = new ArrayList<>();
		for (org.w3c.dom.Node child = parent.getFirstChild(); child != null; child = child.getNextSibling())
			if (child instanceof org.w3c.dom.Element element && name.equals(element.getLocalName())
					&& namespace.equals(element.getNamespaceURI())) result.add(element);
		return result;
	}

	private static Long parseMspdiDuration(String value) {
		return com.microproject.exchange.normalize.ExternalDuration.parseMspdiMillis(value);
	}

	private static int declaredDurationUnit(int durationFormat) {
		return switch (durationFormat) {
			case 4, 36 -> com.microproject.datatype.TimeUnit.ELAPSED_MINUTES;
			case 6, 38 -> com.microproject.datatype.TimeUnit.ELAPSED_HOURS;
			case 8, 40 -> com.microproject.datatype.TimeUnit.ELAPSED_DAYS;
			case 10, 42 -> com.microproject.datatype.TimeUnit.ELAPSED_WEEKS;
			case 12, 44 -> com.microproject.datatype.TimeUnit.ELAPSED_MONTHS;
			// Working units: MPXJ would otherwise re-express the value in the task's duration unit,
			// changing the encoded unit (and the displayed text) across an MPO save/reload.
			case 3, 35 -> com.microproject.datatype.TimeUnit.MINUTES;
			case 5, 37 -> com.microproject.datatype.TimeUnit.HOURS;
			case 7, 39 -> com.microproject.datatype.TimeUnit.DAYS;
			case 9, 41 -> com.microproject.datatype.TimeUnit.WEEKS;
			case 11, 43 -> com.microproject.datatype.TimeUnit.MONTHS;
			default -> com.microproject.datatype.TimeUnit.NONE;
		};
	}

	private static long toRawBaselineDuration(MpxImportState.RawMspdiTaskBaseline baseline,
		com.microproject.datatype.DurationDefaults defaults) {
		int unit = declaredDurationUnit(baseline.durationFormat().intValue());
		double value = baseline.durationMillis().longValue()
			/ com.microproject.datatype.Duration.timeUnitFactor(unit, defaults);
		long duration = com.microproject.datatype.Duration.getInstance(value, unit, defaults);
		if (baseline.durationFormat().intValue() >= 35)
			duration = com.microproject.datatype.Duration.setAsEstimated(duration, true);
		return duration;
	}

	private static long parseMspdiWallTime(String value) {
		if (value == null) throw new IllegalArgumentException("Custom MSPDI work row is missing a date bound");
		return MspdiProjectBoundary.parseWallTime(value);
	}

	private static Long parseNullableMspdiWallTime(String value) {
		return value == null || value.isBlank() ? null : Long.valueOf(parseMspdiWallTime(value));
	}

	private static boolean hasMspdiPrefix(byte[] data) {
		String prefix = new String(data, 0, Math.min(data.length, 256), StandardCharsets.UTF_8).trim();
		return prefix.startsWith("<?xml") || prefix.startsWith("<Project");
	}

	protected void parseProject(String fileName) throws Exception {
		fileName=fileName.trim();
		String extension = FileHelper.getFileExtension(fileName, "xml"); //$NON-NLS-1$
		try (FileInputStream input = new FileInputStream(fileName)) {
			parseProject(input, extension);
		}
	}
	
	
	protected void importOptions(Project project) {
		// Obsolete CalendarOptions conversion removed (see issue #154).
	}
	
	protected void importProjectHeader(Project project) {
		MpxProjectConverter converter=new MpxProjectConverter();
		converter.from(mpxProjectFile.getProjectProperties(), mpxProjectFile.getCalendars(), project, state);

		if (nativeForwardInput != null && project.isForward()) {
			// Only a native container supplies this GMT-read model input. A predecessor's
			// lead may legitimately schedule a task before it; that task is an output.
			project.setStart(nativeForwardInput.longValue());
			project.setStartConstraint(nativeForwardInput.longValue());
			project.recordNativeScheduleInput(nativeForwardInput.longValue());
			return;
		}
		if (earliestTaskStart==-1L) // no task carries a start: keep the converted header start
			return;
		long start = earliestTaskStart; // fix project start
		// A start-scheduled project keeps the StartDate of the header (the scheduler's input)
		// when every task starts after it; a task that starts before it moves the boundary
		// earlier.  The header value is used as written: an unrounded value saved by an earlier
		// session would otherwise move on every reload.
		java.time.LocalDateTime headerStart = mpxProjectFile.getProjectProperties().getStartDate();
		if (project.isForward() && headerStart != null) {
			long header = DateUTCConverter.toModelTime(com.microproject.exchange.mpx.converter.MpxDates.toDate(headerStart));
			if (header < start)
				start = header;
		}
		project.setStart(start);
	}

	
	/**
	 * Appends a calendar after the parents it derives from that are in the same file. Each calendar is
	 * added once; a parent cycle stops at the calendar already being visited, which then keeps the
	 * converter's existing fallback for an unresolved parent.
	 */
	private static void addParentsFirst(ProjectCalendar calendar, java.util.Set<ProjectCalendar> sourceCalendars,
			java.util.Set<ProjectCalendar> visited, java.util.List<ProjectCalendar> ordered) {
		if (!visited.add(calendar))
			return;
		ProjectCalendar parent = calendar.isDerived() ? calendar.getParent() : null;
		if (parent != null && sourceCalendars.contains(parent))
			addParentsFirst(parent, sourceCalendars, visited, ordered);
		ordered.add(calendar);
	}

	protected void importCalendars(Project project) {
		state.setProjectTitle(mpxProjectFile.getProjectProperties().getProjectTitle());

		MpxCalendarConverter converter = new MpxCalendarConverter();
		WorkCalendar standardBaseCalendar = null;
		// BaseCalendarUID names the parent by UID, not by position: convert each parent in the file before
		// the calendars derived from it, so a derived calendar listed first still inherits its parent.
		java.util.Set<ProjectCalendar> sourceCalendars = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		sourceCalendars.addAll(mpxProjectFile.getCalendars());
		java.util.Set<ProjectCalendar> visited = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		java.util.List<ProjectCalendar> ordered = new java.util.ArrayList<>();
		for (ProjectCalendar mpxBaseCalendar : mpxProjectFile.getCalendars())
			addParentsFirst(mpxBaseCalendar, sourceCalendars, visited, ordered);
		for (ProjectCalendar mpxBaseCalendar : ordered) {
			WorkingCalendar calendar = !legacyRows.isEmpty() && !mpxBaseCalendar.isDerived()
				? WorkingCalendar.getInstance() : WorkingCalendar.getStandardBasedInstance();
			if (ProjectCalendar.DEFAULT_BASE_CALENDAR_NAME.equals(mpxBaseCalendar.getName())) {
				state.setMpxStandardBaseCalendar(mpxBaseCalendar);
				standardBaseCalendar = calendar;
			}
			converter.from(mpxBaseCalendar, calendar, state);
			if (!legacyRows.isEmpty() && !mpxBaseCalendar.isDerived()) project.getOrCreateTransientDocumentState(
				com.microproject.exchange.LegacyAggregateCalendars.class, com.microproject.exchange.LegacyAggregateCalendars::new).add(calendar);
			// register into the global calendar service via the import bridge
			state.getImportedCalendarService().addImportedCalendar(calendar, mpxBaseCalendar);
			state.mapBaseCalendar(calendar, mpxBaseCalendar);
		}
		if (standardBaseCalendar == null) {
			standardBaseCalendar = CalendarService.getInstance().getStandardInstance();
		}
		state.setProjectBaseCalendar(standardBaseCalendar);
		WorkCalendar sourceDefaultCalendar = MpxProjectConverter.sourceDefaultCalendar(
			mpxProjectFile.getProjectProperties(), mpxProjectFile.getCalendars(), state);
		if (sourceDefaultCalendar != null)
			standardBaseCalendar = sourceDefaultCalendar;
		state.setProjectBaseCalendar(standardBaseCalendar);
		try {
			project.setBaseCalendar(standardBaseCalendar);
		} catch (com.microproject.configuration.CircularDependencyException e) {
			// ignore: a self-referential base calendar is not expected here
		}
		project.setWorkCalendar(standardBaseCalendar);
	}
	
	protected void importResourcePool(Project project) {
		ResourcePool resourcePool = project.getResourcePool();
		state.setResourcePool(resourcePool);
		importResources(resourcePool);
	}

	protected void importResources(ResourcePool resourcePool) {
		state.setResourcePool(resourcePool);
		MpxResourceConverter converter=new MpxResourceConverter();
		for (org.mpxj.Resource mpxResource : mpxProjectFile.getResources()){
			if (shouldSkipResource(mpxResource)) {
				logSkippedResource(mpxResource);
				continue;
			}
			Resource resource;
			if (mpxResource.getID()==0) {
				resource=ResourceImpl.getUnassignedInstance();
				state.mapResource(mpxResource, resource);
				continue;
			}
			resource=resourcePool.createScriptedResource();
			converter.from(mpxResource, resource, state);
			state.mapResource(mpxResource, resource);
		}
	}

	private boolean shouldSkipResource(org.mpxj.Resource mpxResource) {
		return mpxResource.getNull() || mpxResource.getID() == null;
	}

	private void logSkippedResource(org.mpxj.Resource mpxResource) {
		logger.log(Level.FINE, "Skipping resource with missing identity: {0}", mpxResource);
	}
	
	protected void importTasks(Project project) {
		for (org.mpxj.Task mpxTask : mpxProjectFile.getChildTasks()){
			importTasks(project,mpxTask,null);
		}
		// MPXJ materializes a cross-project predecessor as an external task
		// placeholder. These placeholders are present in getTasks() but need not
		// be reachable from the normal task hierarchy, so import them explicitly
		// before resolving predecessor links.
		for (org.mpxj.Task mpxTask : mpxProjectFile.getTasks()) {
			if (mpxTask.getExternalTask() && state.getTask(mpxTask)==null && !shouldSkipTask(mpxTask))
				importRegularTask(project,mpxTask,null);
		}
		restoreBlankRows(project);
	}
	
	protected void importTasks(Project project,org.mpxj.Task mpxTask, Task parentTask) {
		if (mpxTask.getID()==null) {
			logSkippedTask(mpxTask);
			return;
		}

		Task task = null;
		if (mpxTask.getNull()) {
			task = parentTask; // restoreBlankRows places the row itself
		} else if (isRootTask(mpxTask)) {
			registerRootTask(mpxTask);
		} else {
			task = importRegularTask(project, mpxTask, parentTask);
		}
		
		for (org.mpxj.Task mpxChildTask : mpxTask.getChildTasks()){
			importTasks(project,mpxChildTask,task);
		}
	}

	/**
	 * MPXJ lists blank rows after the task hierarchy, so their place comes from
	 * the row order: each goes directly before the next real task.  A blank row
	 * with no task after it is end-of-table filler and is not kept.
	 */
	private void restoreBlankRows(Project project) {
		int pendingBlankRows = 0;
		for (org.mpxj.Task mpxTask : mpxProjectFile.getTasks()) {
			if (mpxTask.getID() == null || mpxTask.getExternalTask()) continue;
			if (mpxTask.getNull()) {
				pendingBlankRows++;
				continue;
			}
			Task task = state.getTask(mpxTask);
			if (task == null || pendingBlankRows == 0) continue;
			Node node = project.getTaskModel().search(task);
			Node parent = (Node) node.getParent();
			int position = parent.getIndex(node);
			for (; pendingBlankRows > 0; pendingBlankRows--) {
				project.addToDefaultOutline(parent, NodeFactory.getInstance().createVoidNode(), position, false);
			}
		}
	}

	private boolean shouldSkipTask(org.mpxj.Task mpxTask) {
		return mpxTask.getNull() || mpxTask.getID()==null;
	}

	private void logSkippedTask(org.mpxj.Task mpxTask) {
		logger.log(Level.FINE, "Skipping task with missing identity: {0}", mpxTask);
	}

	private boolean isRootTask(org.mpxj.Task mpxTask) {
		return mpxTask.getOutlineNumber()!=null && mpxTask.getOutlineLevel() == 0;
	}

	private void registerRootTask(org.mpxj.Task mpxTask) {
		if (mpxRootTask==null)
			mpxRootTask=mpxTask;
	}

	private Task importRegularTask(Project project, org.mpxj.Task mpxTask, Task parentTask) {
		Task task = createTask(project, mpxTask, parentTask);
		if (mpxTask.getExternalTask()) {
			task.setExternal(true);
			task.setProjectId(externalProjectId(mpxTask));
			task.setExternalProjectFile(externalProjectFile(mpxTask));
			// The link UID is assigned in this document, not authenticated by the other project.
			// Registering it for auto-resolution can silently bind to an unrelated remote task.
			String reference = mpxTask.getUniqueID() == null ? null : nativeLinkOnly.get(mpxTask.getUniqueID().longValue());
			if (reference == null) {
				project.addExternalTask(task);
			} else {
				if (standaloneMpo)
					com.microproject.exchange.MpoExternalPredecessors.remember(project, task, mpxTask, reference);
				else
					com.microproject.exchange.MpoExternalPredecessors.rememberLinked(project, task, mpxTask, reference);
				task.markTaskAsNeedingRecalculation();
			}
		}
		updateEarliestTaskStart(task, com.microproject.exchange.mpx.converter.MpxDates.toDate(mpxTask.getStart()));
		state.mapTask(mpxTask, task);
		importTaskSnapshots(mpxTask, task);
		if (importTaskWorkSplits && task instanceof NormalTask normalTask)
			MpxTaskConverter.importWorkSplits(mpxTask, normalTask, state);
		// Preserve the dates recorded in MPP when a single continuous work range
		// is recalculated against a different imported calendar.
		if (Integer.valueOf(9).equals(mpxProjectFile.getProjectProperties().getMppFileType())
				&& task instanceof NormalTask imported && mpxTask.getStart() != null && mpxTask.getFinish() != null
				&& mpxTask.getWorkSplits() != null && mpxTask.getWorkSplits().size() == 1) {
			long start = com.microproject.exchange.mpx.converter.MpxDates.toModelWallTime(mpxTask.getStart());
			long finish = com.microproject.exchange.mpx.converter.MpxDates.toModelWallTime(mpxTask.getFinish());
			state.addPostScheduleValidation(() -> {
				imported.getCurrentSchedule().setStart(start);
				imported.getCurrentSchedule().setFinish(finish);
			});
		}
		importAssignments(mpxTask, task);
		matchDefaultAssignmentToImportedDuration(mpxTask, task);
		// MS Project stores task % complete separately from assignment % work
		// complete. Restore it after assignments have been imported.
		if (task instanceof NormalTask && mpxTask.getPercentageComplete() != null)
			((NormalTask) task).setImportedPercentComplete(mpxTask.getPercentageComplete().doubleValue() / 100.0D);
		if (task instanceof NormalTask && mpxTask.getPercentageWorkComplete() != null)
			((NormalTask) task).setImportedPercentWorkComplete(mpxTask.getPercentageWorkComplete().doubleValue() / 100.0D);
		return task;
	}

	private long externalProjectId(org.mpxj.Task mpxTask) {
		String externalProject=mpxTask.getProject();
		if (externalProject==null)
			externalProject=mpxTask.getSubprojectFile();
		if (externalProject==null)
			return 0L;
		try {
			return Long.parseLong(externalProject);
		} catch (NumberFormatException e) {
			return 0L;
		}
	}

	private String externalProjectFile(org.mpxj.Task mpxTask) {
		String externalProject = mpxTask.getProject();
		if (isFileReference(externalProject))
			return externalProject;
		String subprojectFile = mpxTask.getSubprojectFile();
		return isFileReference(subprojectFile) ? subprojectFile : null;
	}

	private boolean isFileReference(String value) {
		if (value == null || value.isBlank())
			return false;
		try {
			Long.parseLong(value);
			return false;
		} catch (NumberFormatException e) {
			return true;
		}
	}

	private Task createTask(Project project, org.mpxj.Task mpxTask, Task parentTask) {
		MpxTaskConverter converter=new MpxTaskConverter();
		Node parentNode = parentTask == null ? null : project.getTaskModel().search(parentTask);
		Node node = project.createLocalTaskNode(parentNode, false);
		Task task = (Task) node.getImpl();
		if (mpxTask.getSubprojectFile() != null && !mpxTask.getExternalTask()) {
			project.getTasks().remove(task);
			SubProj subproject = project.getSubprojectHandler().createSubProj(0L);
			task = (Task) subproject;
			node.setImpl(task);
			project.connectTask(task);
			task.setWbsParent(parentTask);
		}
		converter.from(mpxTask, task, state);
		if (task instanceof SubProj subproject) {
			task.setSubprojectFile(mpxTask.getSubprojectFile());
			((DefaultSubProj) subproject).setSubprojectReadOnly(mpxTask.getSubprojectReadOnly());
		}
		return task;
	}

	private void updateEarliestTaskStart(Task task, Date importedStart) {
		// Task.setStart() records a scheduling constraint while importing instead
		// of directly setting the calculated schedule. Read MPXJ's source date here
		// so a task before the project header start can move the project boundary
		// before the final recalculation. Reading task.getStart() at this point
		// only sees the default project start and loses the imported earlier date.
		final long taskStart = importedStart == null ? task.getStart()
			: DateUTCConverter.toModelTime(importedStart);
		if (taskStart == 0L) {
			return;
		}
		if (earliestTaskStart == -1L || taskStart < earliestTaskStart)
			earliestTaskStart = taskStart;
	}

	private void importTaskSnapshots(org.mpxj.Task mpxTask, Task task) {
		// Slot 11 is the current snapshot. MSPDI baseline 0..10 map directly to
		// the microProject baseline indices 0..10; keep the live schedule intact.
		for (int snapshotId = 0; snapshotId <= 10; snapshotId++) {
			Date start = getTaskBaselineStart(mpxTask, snapshotId);
			Date finish = getTaskBaselineFinish(mpxTask, snapshotId);
			Duration duration = getTaskBaselineDuration(mpxTask, snapshotId);
			Number fixedCost = snapshotId == 0 ? mpxTask.getBaselineFixedCost()
				: mpxTask.getBaselineFixedCost(snapshotId);
			Number baselineCost = snapshotId == 0 ? mpxTask.getBaselineCost()
				: mpxTask.getBaselineCost(snapshotId);
			// MSPDI defines FixedCostAccrual on Task, not inside each Baseline
			// element. Apply the task-level rule when importing its baseline amount.
			org.mpxj.AccrueType fixedCostAccrual = mpxTask.getFixedCostAccrual();
			MpxImportState.RawMspdiTaskBaseline rawBaseline = state.getRawMspdiTaskBaseline(
				mpxTask.getUniqueID() == null ? null : Long.valueOf(mpxTask.getUniqueID().longValue()), snapshotId);
			if (fixedCost == null && rawBaseline != null && rawBaseline.fixedCost() != null)
				fixedCost = rawBaseline.fixedCost();
			if (baselineCost != null && !Double.isFinite(baselineCost.doubleValue()))
				throw new IllegalArgumentException("Imported baseline cost must be finite");
			if (start == null && finish == null && duration == null && fixedCost == null && baselineCost == null
					&& rawBaseline == null)
				continue;

			TaskSnapshot snapshot = new TaskSnapshot();
			// Snapshot clone and serialization helpers expect the assignment holder
			// to be initialized even when this baseline contains task dates only.
			snapshot.getHasAssignments();
			TaskSchedule schedule = new TaskSchedule(task, TaskSchedule.Kind.CURRENT);
			if (start != null)
				schedule.setStart(DateUTCConverter.toModelTime(start));
			if (finish != null)
				schedule.setFinish(DateUTCConverter.toModelTime(finish));
			if (rawBaseline != null && rawBaseline.durationMillis() != null && rawBaseline.durationFormat() != null) {
				schedule.setRawDuration(toRawBaselineDuration(rawBaseline, task.getProject().getDurationDefaults()));
			} else if (duration != null) {
				schedule.setRawDuration(MpxUtils.toProjectDuration(duration, task.getProject().getDurationDefaults()));
			}
			snapshot.setCurrentSchedule(schedule);
			snapshot.setFixedCostCalendar(task.getEffectiveWorkCalendar());
			if (fixedCost != null) snapshot.setFixedCost(fixedCost.doubleValue());
			if (baselineCost != null) snapshot.setImportedBaselineCost(Double.valueOf(baselineCost.doubleValue()));
			if (fixedCostAccrual != null)
				snapshot.setFixedCostAccrual(((Integer) new MpxAccrueTypeConverter().from(fixedCostAccrual)).intValue());
			task.setSnapshot(Integer.valueOf(snapshotId), snapshot);
		}
	}

	/**
	 * A task Baseline/Work beyond what its assignments' baselines add up to was set while no resource was
	 * assigned (#3391). A summary's value is a roll-up of its subtasks and is never taken as such a share.
	 */
	private void importUnassignedBaselineShares(Project project) {
		for (org.mpxj.Task mpxTask : mpxProjectFile.getTasks()) {
			Integer uid = mpxTask.getUniqueID();
			if (uid == null || mpxTask.getSummary() || !mpxTask.getChildTasks().isEmpty()
					|| !(state.getTask(mpxTask) instanceof NormalTask task)) continue;
			for (int slot = 0; slot <= 10; slot++) {
				var raw = state.getRawMspdiTaskBaseline(Long.valueOf(uid.longValue()), slot);
				if (raw == null || raw.workMillis() == null
						|| !(task.getSnapshot(Integer.valueOf(slot)) instanceof TaskSnapshot snapshot)) continue;
				// The task scalar is authoritative when present. An external file
				// does not prove historical assignment ownership: retain a positive
				// residual as the unassigned share, at the same precision as Work.
				BaselineLaborWork stated = statedLaborBaselineWork(mpxTask, snapshot, slot);
				long share = raw.workMillis().longValue() - stated.total();
				if (share <= 0L) continue;
				Assignment unassigned = task.getBaselineAssignment(ResourceImpl.getUnassignedInstance(),
						Integer.valueOf(slot), true);
				long start = unassigned.getStart();
				long finish = snapshot.getCurrentSchedule().getFinish();
				boolean dated = finish != 0L && task.getEffectiveWorkCalendar().compare(finish, start, false) > 0L;
				unassigned.importBaselineValues((Long) null, dated ? Long.valueOf(finish) : null,
						Long.valueOf(Math.addExact(share, stated.unassigned())));
			}
		}
	}

	/** Use the same scalar/interval precedence as the exporter; effective model work
	 * can differ by a fraction after duration-to-rate conversion. Never turn that
	 * difference into historical unassigned work when the source rows state it.
	 */
	private record BaselineLaborWork(long total, long unassigned) { }

	private BaselineLaborWork statedLaborBaselineWork(org.mpxj.Task mpxTask, TaskSnapshot snapshot, int slot) {
		long total = 0L;
		long unassigned = 0L;
		for (org.mpxj.ResourceAssignment row : mpxTask.getResourceAssignments()) {
			boolean placeholder = isUnassignedAssignment(row);
			Resource resource = placeholder ? ResourceImpl.getUnassignedInstance() : state.getResource(row.getResource());
			if (resource == null) {
				// Preserve the existing effective fallback for an unresolved owner.
				Assignment defaultRow = snapshot.findAssignment(ResourceImpl.getUnassignedInstance());
				return new BaselineLaborWork(snapshot.work(0L, Long.MAX_VALUE),
						defaultRow == null ? 0L : defaultRow.work(0L, Long.MAX_VALUE));
			}
			if (!resource.isLabor()) continue;
			Long uid = row.getUniqueID() == null ? null : Long.valueOf(row.getUniqueID().longValue());
			var raw = state.getRawMspdiAssignmentBaseline(uid, slot);
			Long work = raw == null ? null : raw.work();
			if (work == null) {
				var intervals = state.getRawMspdiAssignmentBaselineWork(uid, slot);
				if (intervals != null) {
					long sum = 0L;
					for (var interval : intervals) sum = Math.addExact(sum, interval.work());
					work = Long.valueOf(sum);
				}
			}
			if (work == null) {
				Assignment baseline = snapshot.findAssignment(resource);
				work = Long.valueOf(baseline == null ? 0L : baseline.work(0L, Long.MAX_VALUE));
			}
			total = Math.addExact(total, work.longValue());
			if (placeholder) unassigned = Math.addExact(unassigned, work.longValue());
		}
		return new BaselineLaborWork(total, unassigned);
	}

	private Date getTaskBaselineStart(org.mpxj.Task mpxTask, int snapshotId) {
		if (snapshotId==0)
			return com.microproject.exchange.mpx.converter.MpxDates.toDate(mpxTask.getBaselineStart());
		return com.microproject.exchange.mpx.converter.MpxDates.toDate(mpxTask.getBaselineStart(snapshotId));
	}

	private Date getTaskBaselineFinish(org.mpxj.Task mpxTask, int snapshotId) {
		if (snapshotId==0)
			return com.microproject.exchange.mpx.converter.MpxDates.toDate(mpxTask.getBaselineFinish());
		return com.microproject.exchange.mpx.converter.MpxDates.toDate(mpxTask.getBaselineFinish(snapshotId));
	}

	private Duration getTaskBaselineDuration(org.mpxj.Task mpxTask, int snapshotId) {
		if (snapshotId==0)
			return mpxTask.getBaselineDuration();
		return mpxTask.getBaselineDuration(snapshotId);
	}
	
	/**
	 * MPP stores the shape of a split task without resources as duration-based work on a placeholder
	 * assignment, while the task's own Work is an explicit zero (#2901). The gaps are already on the task.
	 */
	private boolean scheduleOnlyMppSplit(org.mpxj.Task source, ResourceAssignment row, NormalTask task) {
		return reader instanceof MPPReader && isUnassignedAssignment(row) && source.getResourceAssignments().size() == 1
			&& !source.getSummary() && source.getChildTasks().isEmpty() && !source.getExternalTask()
			&& !task.isSubproject() && !task.getImportedTaskSplitIntervals().isEmpty() && task.getDurationMillis() > 0L
			&& declaredMppTaskWork(source) instanceof Duration work && work.getDuration() == 0D
			&& absentOrZeroWork(source.getCachedValue(TaskField.ACTUAL_WORK))
			&& absentOrZeroWork(source.getCachedValue(TaskField.REMAINING_WORK));
	}

	/**
	 * Gives the flat zero-effort placeholder of a split task the progress of the task itself. The stored
	 * actual duration is exact; the percentage is rounded, so it is only the fallback.
	 */
	private void restoreZeroEffortSplitProgress(org.mpxj.Task source, NormalTask task, Assignment placeholder) {
		long duration = placeholder.getDurationMillis();
		double fraction = source.getPercentageComplete() == null ? 0D : source.getPercentageComplete().doubleValue() / 100D;
		if (fraction <= 0D || duration <= 0L) return;
		if (fraction < 1D && source.getCachedValue(TaskField.ACTUAL_DURATION) instanceof Duration actual
				&& actual.getDuration() > 0D) {
			long completed = com.microproject.datatype.Duration.millis(
				MpxUtils.toMillis(actual, MpxUtils.timeUnitDefaults(mpxProjectFile)));
			if (Math.abs((double) completed / duration - fraction) <= 0.01D) fraction = (double) completed / duration;
		}
		placeholder.setPercentComplete(fraction);
	}

	/** Only a lone, explicitly zero-effort placeholder can encode schedule instead of labor. */
	private boolean scheduleOnlySplit(org.mpxj.Task source, ResourceAssignment row, NormalTask task) {
		if (!state.isMspdi() || state.isNativeMpoSnapshot() || row.getUniqueID() == null
				|| !isUnassignedAssignment(row)) return false;
		var raw = state.getRawMspdiAssignmentWork(row.getUniqueID().longValue());
		if (raw == null || !raw.explicitUnassignedResource() || !java.util.Objects.equals(raw.work(), 0L) || !java.util.Objects.equals(raw.actualWork(), 0L)
				|| !java.util.Objects.equals(raw.remainingWork(), 0L) || raw.intervals().isEmpty()) return false;
		boolean shape = source.getResourceAssignments().size() == 1 && !source.getSummary()
			&& source.getStart() != null && source.getFinish() != null
			&& (row.getActualStart() == null || row.getActualStart().equals(source.getStart()))
			&& (row.getActualFinish() == null || row.getActualFinish().equals(source.getFinish()))
			&& absentOrZeroWork(source.getCachedValue(TaskField.ACTUAL_WORK))
			&& absentOrZeroWork(source.getCachedValue(TaskField.REMAINING_WORK))
			&& absentOrZeroWork(row.getCachedValue(AssignmentField.OVERTIME_WORK))
			&& !hasRows(row.getRawTimephasedActualOvertimeWork()) && !hasRows(row.getRawTimephasedRemainingOvertimeWork())
			&& !source.getExternalTask() && source.getPercentageComplete() != null
			&& (source.getActualStart() == null || source.getActualStart().equals(source.getStart()))
			&& (source.getActualFinish() == null || source.getActualFinish().equals(source.getFinish()))
			&& source.getCachedValue(TaskField.WORK) instanceof Duration declared && declared.getDuration() == 0D
			&& !task.getImportedTaskSplitIntervals().isEmpty() && raw.start() != null && raw.finish() != null
			&& raw.start().longValue() == MpxDates.toModelWallTime(source.getStart())
			&& raw.finish().longValue() == MpxDates.toModelWallTime(source.getFinish());
		long total = 0L, completed = 0L, previous = raw.start() == null ? 0L : raw.start();
		if (shape) {
			var calendar = task.getEffectiveWorkCalendar();
			for (var interval : raw.intervals()) {
				long working = calendar.compare(interval.finish(), interval.start(), false);
				// Completed rows (type 2) form a prefix; planned rows (type 1) follow them.
				if (interval.type() == 2 && completed != total || interval.start() < previous || interval.finish() > raw.finish()
						|| interval.omitted() && working != 0L || interval.work() > 0L && interval.work() != working) {
					shape = false;
					break;
				}
				total = Math.addExact(total, interval.work());
				if (interval.type() == 2) completed = total;
				previous = interval.finish();
			}
			shape &= total > 0L && total == task.getDurationMillis()
				&& Math.abs(100D * completed / total - source.getPercentageComplete().doubleValue()) <= 1D;
		}
		if (!shape && raw.intervals().stream().anyMatch(MpxImportState.RawMspdiWorkInterval::omitted))
			throw new IllegalArgumentException("Missing MSPDI work value outside a proven nonworking split bucket");
		return shape;
	}

	protected void importAssignments(org.mpxj.Task mpxTask, Task task) {
		for (org.mpxj.ResourceAssignment mpxAssignment : mpxTask.getResourceAssignments()) {
			boolean unassigned = isUnassignedAssignment(mpxAssignment);
			var legacy = mpxAssignment.getUniqueID() == null ? null : legacyRows.get(mpxAssignment.getUniqueID().longValue());
			if (unassigned && legacy == null && !com.microproject.exchange.mpxj.MpxjApi.hasCustomWorkContour(mpxAssignment)) {
				// The default assignment already stands for this row, but only the row carries its baselines (#3388).
				Assignment placeholder = task instanceof NormalTask normal
						? normal.findAssignment(ResourceImpl.getUnassignedInstance()) : null;
				if (placeholder != null) new MpxAssignmentConverter().importBaselines(mpxAssignment, placeholder, state);
				continue;
			}
			MpxAssignmentConverter converter = new MpxAssignmentConverter();
			Assignment assignment;
			if (unassigned) {
				assignment = ((NormalTask) task).findAssignment(ResourceImpl.getUnassignedInstance());
				if (assignment == null)
					throw new IllegalStateException("Task is missing its default assignment before source work import");
				assignment.setWork(0L, null);
				if (legacy == null && (scheduleOnlySplit(mpxTask, mpxAssignment, (NormalTask) task)
						|| scheduleOnlyMppSplit(mpxTask, mpxAssignment, (NormalTask) task))) {
					// Task gaps already came from MPXJ's working periods. The positive buckets describe
					// elapsed schedule, not resource effort. Do retain ordinary assignment identity/details.
					assignment.setNotes(mpxAssignment.getNotes());
					assignment.setUniqueId(mpxAssignment.getUniqueID().longValue());
				} else if (legacy == null) converter.from(mpxAssignment, assignment, state, task, 0);
				else converter.fromLegacyAggregate(mpxAssignment, assignment, state, task);
			} else {
				assignment = Assignment.getInstance(task, ResourceImpl.getUnassignedInstance(), 0, 0);
				if (legacy == null) converter.from(mpxAssignment, assignment, state, task, 0);
				else converter.fromLegacyAggregate(mpxAssignment, assignment, state, task);
				((NormalTask) task).addAssignment(assignment);
				assignment.getResource().addAssignment(assignment);
			}
			if (legacy != null) {
				long id = mpxAssignment.getUniqueID().longValue();
				if (Long.parseLong(legacy.taskId()) != task.getUniqueId()
						|| (mpxAssignment.getResourceUniqueID() == null
							? Long.parseLong(legacy.resourceId()) != EnterpriseResource.UNASSIGNED_ID
							: Long.parseLong(legacy.resourceId()) != mpxAssignment.getResourceUniqueID().longValue())
						|| legacyTargets.put(id, assignment) != null)
					throw new IllegalArgumentException("Legacy assignment identity mismatch: row=" + legacy + " modelTask=" + task.getUniqueId() + " sourceResource=" + mpxAssignment.getResourceUniqueID());
			}			// Attaching a non-default assignment can copy the default assignment's
			// detail object and erase this imported value.
			converter.restoreScheduleDelays(mpxAssignment, assignment, state);
			converter.importBaselines(mpxAssignment, assignment, state);
			importedAssignmentScheduleDelays.add(new ImportedAssignmentScheduleDelays(mpxAssignment, assignment));
		}
	}

	/**
	 * A task without imported assignments keeps the 1-day default assignment its constructor
	 * created, while the converter stored the imported duration with {@code setRawDuration},
	 * which leaves assignments alone.  Later progress edits clip to the assignment, so stretch
	 * the default assignment to the imported duration, as {@code setDuration} does for a new task.
	 */
	private void matchDefaultAssignmentToImportedDuration(org.mpxj.Task mpxTask, Task task) {
		if (!(task instanceof NormalTask normalTask) || normalTask.isWbsParent() || normalTask.hasRealAssignments())
			return;
		long duration = com.microproject.datatype.Duration.millis(normalTask.getRawDuration());
		// Child nodes are attached after this call, so the target model alone
		// cannot certify that this is a leaf.
		boolean sourceLeaf = !mpxTask.getSummary() && mpxTask.getChildTasks().isEmpty() && !normalTask.isSubproject();
		boolean zeroDurationMilestone = state.isMspdi() && duration == 0L && sourceLeaf
			&& !normalTask.isExternal() && isInstantaneousMilestone(mpxTask);
		boolean markedMilestone = state.isMspdi() && sourceLeaf && !normalTask.isExternal()
			&& normalTask.isMarkTaskAsMilestone() && duration > 0L
			&& mpxTask.getCachedValue(TaskField.DURATION) instanceof Duration sourceDuration
			&& sourceDuration.getDuration() > 0D;
		if (!normalTask.isNormal() && !zeroDurationMilestone && !markedMilestone)
			return;
		boolean scheduleOnly = false;
		for (org.mpxj.ResourceAssignment mpxAssignment : mpxTask.getResourceAssignments()) {
			if (mpxAssignment.getUniqueID() != null && legacyRows.containsKey(mpxAssignment.getUniqueID().longValue())) return;
			boolean unassigned = isUnassignedAssignment(mpxAssignment);
			boolean custom = com.microproject.exchange.mpxj.MpxjApi.hasCustomWorkContour(mpxAssignment);
			scheduleOnly = unassigned && custom && (scheduleOnlySplit(mpxTask, mpxAssignment, normalTask)
				|| scheduleOnlyMppSplit(mpxTask, mpxAssignment, normalTask));
			if (!unassigned || custom && !scheduleOnly)
				return; // imported source work already shapes the default assignment
			if (markedMilestone && (com.microproject.exchange.mpxj.MpxjApi.workContourId(mpxAssignment) != 0
					|| hasExplicitCurrentWorkRows(mpxAssignment)))
				return; // a declared shape cannot be restored as a flat scalar
		}
		Assignment assignment = normalTask.findAssignment(ResourceImpl.getUnassignedInstance());
		if (assignment == null)
			return;
		if (zeroDurationMilestone) {
			// Keep the default assignment and its units, but remove the constructor's
			// one-day span. The task still schedules normally if a duration is entered later.
			assignment.adjustRemainingDuration(0L, false);
			return;
		}
		if (duration <= 0L)
			return;
		// MPO's regular unassigned leaf Work is in the native task extension. Marked
		// milestones use the same embedded Task/Work as standalone MSPDI so legacy
		// readers do not encounter a sidecar value they would refuse to load.
		// Microsoft Project keeps a placeholder assignment for a task without resources, and in
		// MPP its Work is duration-based; the task's own Work (0 hours when no resource is
		// assigned) is what Project shows. Read that instead of keeping the 1-day constructor work.
		Duration sourceWork = sourceLeaf && state.isMspdi() && (importMspdiUnassignedWork || markedMilestone)
			? declaredUnassignedWork(mpxTask)
			: sourceLeaf && reader instanceof MPPReader ? declaredMppTaskWork(mpxTask) : null;
		if (markedMilestone && sourceWork == null)
			return; // retain the legacy fallback if neither row declared Work
		long work = sourceWork != null
			? com.microproject.datatype.Duration.millis(MpxUtils.toMillis(sourceWork, MpxUtils.timeUnitDefaults(mpxProjectFile)))
			: assignment.getWork(null);
		assignment.adjustRemainingDuration(duration, false);
		long stretchedWork = assignment.getWork(null);
		// Change the rate, not the already imported duration. With no declared Work,
		// preserve the old constructor-work fallback; an explicit zero sets the rate to zero.
		if (work >= 0L && (sourceWork != null || work > 0L) && stretchedWork > 0L && stretchedWork != work)
			assignment.forceUnits(assignment.getUnits() * work / stretchedWork);
		if (scheduleOnly) restoreZeroEffortSplitProgress(mpxTask, normalTask, assignment);
		// Keeping the total but discarding declared actual work would incorrectly turn it
		// all into remaining work. Restore the flat assignment's completion prefix only
		// when the explicitly stored totals and stop agree; leave contours and split tasks alone.
		if (sourceWork != null && state.isMspdi() && mpxTask.getStart() != null && normalTask.getTaskSplitIntervals().isEmpty()) {
			if (markedMilestone) restoreMarkedMilestoneStop(mpxTask, assignment, work);
			else if (work > 0L) restoreUnassignedActualWork(mpxTask, assignment, work);
		}
	}

	/**
	 * Restore the marked milestone's flat progress only when the explicit stop and
	 * both halves of the working span corroborate the Task and Assignment values.
	 * The model truncates actual and remaining independently; requiring them to
	 * sum to Work would reject legitimate small quantities. Percent alone never
	 * establishes the stop.
	 */
	private void restoreMarkedMilestoneStop(org.mpxj.Task source, Assignment target, long work) {
		if (work < 0L || source.getResourceAssignments().size() != 1
				|| !(source.getCachedValue(TaskField.START) instanceof java.time.LocalDateTime start)
				|| !(source.getCachedValue(TaskField.FINISH) instanceof java.time.LocalDateTime finish)
				|| !(source.getCachedValue(TaskField.STOP) instanceof java.time.LocalDateTime stop)
				|| !start.equals(source.getCachedValue(TaskField.ACTUAL_START))) return;
		ResourceAssignment row = source.getResourceAssignments().getFirst();
		if (!Integer.valueOf(EnterpriseResource.UNASSIGNED_ID).equals(row.getResourceUniqueID())
				|| !start.equals(row.getCachedValue(AssignmentField.START))
				|| !finish.equals(row.getCachedValue(AssignmentField.FINISH))
				|| !start.equals(row.getCachedValue(AssignmentField.ACTUAL_START))
				|| !absentOrZeroWork(row.getCachedValue(AssignmentField.OVERTIME_WORK))) return;
		Object taskActualFinish = source.getCachedValue(TaskField.ACTUAL_FINISH);
		Object assignmentActualFinish = row.getCachedValue(AssignmentField.ACTUAL_FINISH);
		Object assignmentStop = row.getCachedValue(AssignmentField.STOP);
		if (assignmentStop != null && !stop.equals(assignmentStop)) return;
		if (stop.equals(finish) ? !finish.equals(taskActualFinish) || !finish.equals(assignmentActualFinish)
				: taskActualFinish != null || assignmentActualFinish != null) return;

		long startMillis = nativeModelTime(start);
		long endMillis = nativeModelTime(finish);
		long stopMillis = nativeModelTime(stop);
		if (startMillis != target.getStart() || endMillis != target.getEnd()
				|| stopMillis <= startMillis || stopMillis > endMillis || target.getWork(null) != work) return;
		long completed = target.getEffectiveWorkCalendar().compare(stopMillis, startMillis, false);
		long duration = target.getDurationMillis();
		if (completed <= 0L || completed > duration
				|| target.getEffectiveWorkCalendar().add(startMillis, completed, true) != stopMillis) return;
		Object workValue = source.getCachedValue(TaskField.WORK);
		Object percentComplete = source.getCachedValue(TaskField.PERCENT_COMPLETE);
		if (work == 0L && (workValue == null || !isExplicitZero(source.getCachedValue(TaskField.PERCENT_WORK_COMPLETE))
				|| !isExplicitZero(row.getCachedValue(AssignmentField.PERCENT_WORK_COMPLETE))
				|| percentComplete == null)) return;
		if (percentComplete != null && (!(percentComplete instanceof Number percent)
				|| !Double.isFinite(percent.doubleValue())
				|| Math.abs(percent.doubleValue() - 100D * completed / duration) > 0.5D)) return;
		var defaults = MpxUtils.timeUnitDefaults(mpxProjectFile);
		long actual = target.work(startMillis, stopMillis);
		long remaining = stopMillis == endMillis ? 0L : target.work(stopMillis, endMillis);
		if (workValue != null && explicitWorkMillis(workValue, defaults) != work
				|| !matchesDeclaredWork(row.getCachedValue(AssignmentField.WORK), work, defaults)
				|| !matchesDeclaredWork(source.getCachedValue(TaskField.ACTUAL_WORK), actual, defaults)
				|| !matchesDeclaredWork(row.getCachedValue(AssignmentField.ACTUAL_WORK), actual, defaults)
				|| !matchesDeclaredWork(source.getCachedValue(TaskField.REMAINING_WORK), remaining, defaults)
				|| !matchesDeclaredWork(row.getCachedValue(AssignmentField.REMAINING_WORK), remaining, defaults))
			return;
		target.setStop(stopMillis);
	}

	private static boolean matchesDeclaredWork(Object value, long work, org.mpxj.TimeUnitDefaultsContainer defaults) {
		return work >= 0L && (value == null ? work == 0L : explicitWorkMillis(value, defaults) == work);
	}

	private static boolean absentOrZeroWork(Object value) {
		return value == null || value instanceof Duration work && work.getDuration() == 0D;
	}

	private static boolean isExplicitZero(Object value) {
		return value instanceof Number number && number.doubleValue() == 0D;
	}

	private static boolean isInstantaneousMilestone(org.mpxj.Task source) {
		// Legacy imports can pair a zero Duration with a nonzero date span or Work.
		// Avoid changing that explicitly stored data when fixing a phantom assignment.
		Object start = source.getCachedValue(TaskField.START);
		if (start == null || !start.equals(source.getCachedValue(TaskField.FINISH))
				|| hasPositiveWork(source.getCachedValue(TaskField.WORK))) return false;
		for (ResourceAssignment assignment : source.getResourceAssignments()) {
			if (hasPositiveWork(assignment.getCachedValue(AssignmentField.WORK))) return false;
		}
		return true;
	}

	private static boolean hasPositiveWork(Object value) {
		return value instanceof Duration work && work.getDuration() > 0D;
	}

	private void restoreUnassignedActualWork(org.mpxj.Task source, Assignment assignment, long work) {
		if (!(source.getCachedValue(TaskField.ACTUAL_WORK) instanceof Duration actual) || actual.getDuration() <= 0D
				|| !(source.getCachedValue(TaskField.STOP) instanceof java.time.LocalDateTime declaredStop))
			return;
		var defaults = MpxUtils.timeUnitDefaults(mpxProjectFile);
		long actualMillis = com.microproject.datatype.Duration.millis(MpxUtils.toMillis(actual, defaults));
		if (actualMillis <= 0L || actualMillis > work) return;
		if (source.getCachedValue(TaskField.REMAINING_WORK) instanceof Duration remaining) {
			long remainingMillis = com.microproject.datatype.Duration.millis(MpxUtils.toMillis(remaining, defaults));
			if (remainingMillis != work - actualMillis) return;
		}
		long stop = DateUTCConverter.toModelTime(com.microproject.exchange.mpx.converter.MpxDates.toDate(declaredStop));
		long start = assignment.getStart();
		// Duration percent and work percent need not be equal. Do not infer a
		// different stop when the implicit flat contour cannot match both.
		if (stop > start && stop <= assignment.getEnd() && assignment.work(start, stop) == actualMillis)
			assignment.setStop(stop);
	}

	/** Runs after native task schedules/calendars have restored their effective dates. */
	public void restoreNativeFixedMaterialBounds() {
		if (!state.isNativeMpoSnapshot()) return;
		for (ImportedAssignmentScheduleDelays imported : importedAssignmentScheduleDelays) {
			var material = state.getRawMpoMaterialAssignment(imported.source().getUniqueID());
			if (material == null) continue;
			imported.target().restoreImportedFixedMaterialBounds(
				material.start(), material.finish(), material.actualStart(), material.actualFinish(), material.stop());
			if (imported.source().getVariableRateUnits() != null) {
				// Duration defaults of older native archives can have been restored since the first
				// import pass. Normalize rate magnitude against the effective file's own defaults.
				Assignment target = imported.target();
				int unit = target.getRate().getTimeUnit();
				double rate = material.quantity() / com.microproject.datatype.Duration.timeUnitFactor(unit, target.getProject().getDurationDefaults());
				// Exact numeric identity, not a tolerance; canonicalize both signed zeros only for comparison.
				if (Double.compare(rate + 0D, target.getUnits() + 0D) != 0) target.forceUnits(rate);
				validateNativeMaterialTotals(target, state.getRawMspdiAssignmentWork(
					Long.valueOf(imported.source().getUniqueID().longValue())));
			}
		}
	}

	/** The standard material Work fields are quantities encoded as hours, not labor effort. */
	private static void validateNativeMaterialTotals(Assignment assignment, MpxImportState.RawMspdiAssignmentWork raw) {
		if (raw == null) throw new IllegalArgumentException("Missing MPO material assignment quantities");
		double rate = assignment.getUnits();
		double quantity = rate * assignment.getDurationMillis();
		// XML work amounts are rounded to a second of an hour. The imported effective bounds can also
		// be off by less than a second of scheduling time before the exact delay is restored.
		double tolerance = 1D / 3600D + Math.abs(rate) * 1000D + Math.ulp(quantity) * 4D;
		if (!Double.isFinite(quantity) || !matchesMaterialTotal(raw.work(), quantity, tolerance)
				|| !matchesMaterialTotal(raw.remainingWork(), quantity, tolerance)
				|| raw.work() != null && raw.remainingWork() != null
					&& Math.abs(raw.work().doubleValue() - raw.remainingWork().doubleValue()) > 1000D
				|| raw.actualWork() != null && raw.actualWork().longValue() != 0L)
			throw new IllegalArgumentException("MPO per-time material assignment quantities disagree");
	}

	private static boolean matchesMaterialTotal(Long xmlMillis, double quantity, double tolerance) {
		return xmlMillis == null || xmlMillis.longValue() >= 0L
			&& Math.abs(xmlMillis.doubleValue() / 3_600_000D - quantity) <= tolerance;
	}

	/** Restores started standard-contour rows after the native task and calendar schedules are final. */
	public void restoreNativeStandardAssignmentActuals() {
		if (!state.isNativeMpoSnapshot() || mpxProjectFile == null) return;
		for (org.mpxj.Task sourceTask : mpxProjectFile.getTasks()) {
			if (!(state.getTask(sourceTask) instanceof NormalTask target)
					|| target.getSchedulingType() != com.microproject.schedule.SchedulingType.Kind.FIXED_WORK.code())
				continue;
			for (ResourceAssignment source : sourceTask.getResourceAssignments()) {
				if (com.microproject.exchange.mpxj.MpxjApi.hasCustomWorkContour(source)) continue;
				int contour = com.microproject.exchange.mpxj.MpxjApi.workContourId(source);
				if (contour == com.microproject.model.assignment.contour.ContourTypes.Kind.FLAT.code()
						|| contour == com.microproject.model.assignment.contour.ContourTypes.Kind.CONTOURED.code()) continue;
				var sourceUid = source.getUniqueID() == null ? null
					: Long.valueOf(source.getUniqueID().longValue());
				var raw = state.getRawMspdiAssignmentWork(sourceUid);
				if (raw == null || raw.work() == null || raw.actualWork() == null || raw.remainingWork() == null
						|| raw.actualWork().longValue() <= 0L || raw.actualWork().longValue() >= raw.work().longValue())
					continue;
				Assignment assignment = null;
				for (Object candidate : target.getAssignments()) {
					if (candidate instanceof Assignment row && sourceUid != null
							&& row.getUniqueId() == sourceUid.longValue()) {
						assignment = row;
						break;
					}
				}
				if (assignment == null) continue;
				if (raw.stop() != null) assignment.setStop(raw.stop().longValue());
				else assignment.setActualWork(raw.actualWork().longValue(), null);
				if (!withinOneSecond(raw.work().longValue(), assignment.getWork(null))
						|| !withinOneSecond(raw.actualWork().longValue(), assignment.getActualWork(null))
						|| !withinOneSecond(raw.remainingWork().longValue(), assignment.getRemainingWork()))
					throw new IllegalArgumentException("Native MPO assignment Work, ActualWork, and RemainingWork "
						+ "cannot be represented by its standard contour and Stop");
			}
		}
	}

	/** Called only for a verified native historical flat schedule, never for ordinary MSPDI imports. */
	public void restoreHistoricalFlatRows(java.util.Set<Long> historicalTaskIds) {
		if (!state.isNativeMpoSnapshot() || mpxProjectFile == null || !legacyRows.isEmpty())
			throw new IllegalStateException("Expected a native flat schedule");
		var pending = new java.util.HashSet<>(historicalTaskIds);
		var defaults = MpxUtils.timeUnitDefaults(mpxProjectFile);
		for (org.mpxj.Task source : mpxProjectFile.getTasks()) {
			if (source.getUniqueID() == null || !historicalTaskIds.contains(source.getUniqueID().longValue())) continue;
			if (!pending.remove(source.getUniqueID().longValue()) || !(state.getTask(source) instanceof NormalTask task)
					|| task.getUniqueId() != source.getUniqueID().longValue() || !task.hasRealAssignments()
					|| task.getAssignments().size() != 1 || source.getResourceAssignments().size() != 1
					|| !task.getTaskSplitIntervals().isEmpty())
				throw new IllegalArgumentException("Unexpected historical task assignments");
			ResourceAssignment row = source.getResourceAssignments().getFirst();
			if (!(task.getAssignments().iterator().next() instanceof Assignment target)
					|| row.getUniqueID() == null || row.getUniqueID().longValue() != target.getUniqueId()
					// This is an exact round-trip invariant, not a tolerance on calculated work.
					|| row.getUnits() == null || !Double.isFinite(target.getUnits()) || target.getUnits() <= 0D
					|| Double.compare(row.getUnits().doubleValue() / 100D, target.getUnits()) != 0
					|| !org.mpxj.WorkContour.FLAT.equals(row.getCachedValue(AssignmentField.WORK_CONTOUR))
					|| hasExplicitCurrentWorkRows(row) || hasPositiveWork(row.getCachedValue(AssignmentField.OVERTIME_WORK))
					|| !(row.getCachedValue(AssignmentField.START) instanceof java.time.LocalDateTime start)
					|| !(row.getCachedValue(AssignmentField.FINISH) instanceof java.time.LocalDateTime finish))
				throw new IllegalArgumentException("Unexpected historical flat assignment: " + row.getUniqueID());

			var raw = state.getRawMspdiAssignmentWork(target.getUniqueId());
			if (raw == null || !raw.intervals().isEmpty())
				throw new IllegalArgumentException("Missing historical assignment fields: " + row.getUniqueID());
			// Native XML omits zero values. Do not allocate the scalar totals to calendar buckets.
			var totals = new Assignment.ImportedAggregateWork(raw.work() == null ? 0L : raw.work(),
				raw.actualWork() == null ? 0L : raw.actualWork(), raw.remainingWork() == null ? 0L : raw.remainingWork(),
				com.microproject.model.assignment.contour.ContourTypes.Kind.FLAT.code(),
				MpxDates.toModelWallTime((java.time.LocalDateTime) row.getCachedValue(AssignmentField.ACTUAL_START)),
				MpxDates.toModelWallTime((java.time.LocalDateTime) row.getCachedValue(AssignmentField.ACTUAL_FINISH)));
			if (source.getStart() == null || source.getFinish() == null || source.getFinish().isBefore(source.getStart()))
				throw new IllegalArgumentException("Invalid historical task dates: " + source.getUniqueID());
			long encodedDuration = task.getRawDuration();
			// The schedule importer normally snaps date constraints to working hours.
			// Such a projection is not authoritative for this historical calendar.
			long constraintDate = source.getConstraintDate() == null ? 0L : MpxDates.toModelWallTime(source.getConstraintDate());
			task.restoreMpoScheduleSnapshot(task.getConstraintType(), constraintDate,
				MpxDates.toModelWallTime(source.getStart()), MpxDates.toModelWallTime(source.getFinish()),
				source.getActualStart() == null ? 0L : MpxDates.toModelWallTime(source.getActualStart()));
			long duration = explicitWorkMillis(source.getCachedValue(TaskField.DURATION), defaults);
			long actual = explicitWorkMillis(source.getCachedValue(TaskField.ACTUAL_DURATION), defaults);
			if (duration < 0L || actual > duration || source.getPercentageComplete() == null)
				throw new IllegalArgumentException("Invalid historical task progress: " + source.getUniqueID());
			// Restoring the magnitude must not discard the stored unit or estimate bit.
			long withUnit = com.microproject.datatype.Duration.useTimeUnitOfInNone(duration, encodedDuration);
			task.setRawDuration(com.microproject.datatype.Duration.setAsEstimated(withUnit,
				com.microproject.datatype.Duration.isEstimated(encodedDuration)));
			double fraction = actual >= 0L && duration > 0L
				? (double) actual / duration : source.getPercentageComplete().doubleValue() / 100D;
			task.restoreImportedPercentCompleteOverride(fraction);
			target.restoreHistoricalFlatWork(MpxDates.toModelWallTime(start), MpxDates.toModelWallTime(finish), totals);
		}
		if (!pending.isEmpty()) throw new IllegalArgumentException("Missing historical tasks " + pending);
	}

	private static boolean withinOneSecond(long first, long second) {
		return first >= second ? first - second <= 1_000L : second - first <= 1_000L;
	}

	/**
	 * The native task sidecar and embedded assignment answer different questions.
	 * Keep the restored task-level Work, and hydrate an implicit assignment only
	 * when the original native XML explicitly supplies its compatible flat actual prefix.
	 * Called after native calendars, schedules and split sidecars have been applied.
	 */
	/**
	 * An MPO without task-schedules.json is recalculated on open. A task date that
	 * only moved to the other side of nonworking time keeps its saved value (#3174).
	 */
	public void restoreSavedTaskDates() {
		for (org.mpxj.Task source : mpxProjectFile.getTasks()) {
			if (!(state.getTask(source) instanceof NormalTask task)
					|| source.getStart() == null || source.getFinish() == null) continue;
			long start = savedIfSameWorkingInstant(task, task.getStart(), MpxDates.toModelWallTime(source.getStart()));
			long finish = savedIfSameWorkingInstant(task, task.getEnd(), MpxDates.toModelWallTime(source.getFinish()));
			if (start != task.getStart() || finish != task.getEnd()) task.restoreMpoDates(start, finish);
		}
	}

	/** The assignments' calendars are the ones that scheduled the task. */
	private static long savedIfSameWorkingInstant(NormalTask task, long calculated, long saved) {
		if (task.getAssignments().isEmpty() && task.getEffectiveWorkCalendar().compare(saved, calculated, false) != 0)
			return calculated;
		for (Object assignment : task.getAssignments())
			if (((Assignment) assignment).getEffectiveWorkCalendar().compare(saved, calculated, false) != 0)
				return calculated;
		return saved;
	}

	public void restoreNativeImplicitActuals() {
		if (importMspdiUnassignedWork || mpxProjectFile == null || !state.isMspdi()) return;
		var defaults = MpxUtils.timeUnitDefaults(mpxProjectFile);
		for (org.mpxj.Task source : mpxProjectFile.getTasks()) {
			if (state.getTask(source) instanceof NormalTask split && restoreNativeZeroEffortSplit(source, split)) continue;
			if (state.getTask(source) instanceof NormalTask manual && manual.isManuallyScheduled()
					&& source.getActualStart() == null && source.getActualFinish() == null) {
				restoreNativeManualFlatWork(source, manual, defaults);
				continue;
			}
			if (!(state.getTask(source) instanceof NormalTask target) || !target.isNormal()
					|| target.isWbsParent() || target.isSubproject() || target.isExternal()
					|| target.isInactiveTask()
					|| target.hasRealAssignments() || target.getAssignments().size() != 1
					|| source.getSummary() || !source.getChildTasks().isEmpty()
					|| !target.getTaskSplitIntervals().isEmpty()
					|| source.getResourceAssignments().size() != 1) continue;

			ResourceAssignment row = source.getResourceAssignments().getFirst();
			if (!Integer.valueOf(EnterpriseResource.UNASSIGNED_ID).equals(row.getResourceUniqueID())
					|| !org.mpxj.WorkContour.FLAT.equals(row.getCachedValue(AssignmentField.WORK_CONTOUR))
					|| hasExplicitCurrentWorkRows(row)
					|| !(row.getCachedValue(AssignmentField.ASSIGNMENT_UNITS) instanceof Number units)
					|| !(row.getCachedValue(AssignmentField.START) instanceof java.time.LocalDateTime start)
					|| !(row.getCachedValue(AssignmentField.FINISH) instanceof java.time.LocalDateTime finish)
					|| !start.equals(source.getCachedValue(TaskField.START))
					|| !finish.equals(source.getCachedValue(TaskField.FINISH))
					|| !start.equals(row.getCachedValue(AssignmentField.ACTUAL_START))
					|| !start.equals(source.getCachedValue(TaskField.ACTUAL_START))
					|| hasPositiveWork(row.getCachedValue(AssignmentField.OVERTIME_WORK))) continue;

			long work = explicitWorkMillis(row.getCachedValue(AssignmentField.WORK), defaults);
			long actual = explicitWorkMillis(row.getCachedValue(AssignmentField.ACTUAL_WORK), defaults);
			if (work <= 0L || actual <= 0L || actual > work
					|| explicitWorkMillis(source.getCachedValue(TaskField.ACTUAL_WORK), defaults) != actual)
				continue;

			Object rowRemaining = row.getCachedValue(AssignmentField.REMAINING_WORK);
			Object taskRemaining = source.getCachedValue(TaskField.REMAINING_WORK);
			Object rowActualFinish = row.getCachedValue(AssignmentField.ACTUAL_FINISH);
			Object taskActualFinish = source.getCachedValue(TaskField.ACTUAL_FINISH);
			Object taskStop = source.getCachedValue(TaskField.STOP);
			java.time.LocalDateTime stop;
			if (actual == work) {
				// The native writer may omit zero RemainingWork. Two explicit matching
				// actual finishes and positive Work == ActualWork prove full completion.
				if (!finish.equals(rowActualFinish) || !finish.equals(taskActualFinish)
						|| (taskStop != null && !finish.equals(taskStop))
						|| (rowRemaining != null && explicitWorkMillis(rowRemaining, defaults) != 0L)
						|| (taskRemaining != null && explicitWorkMillis(taskRemaining, defaults) != 0L))
					continue;
				stop = finish;
			} else {
				if (!(taskStop instanceof java.time.LocalDateTime partialStop)
						|| rowActualFinish != null || taskActualFinish != null
						|| explicitWorkMillis(rowRemaining, defaults) != work - actual
						|| explicitWorkMillis(taskRemaining, defaults) != work - actual)
					continue;
				stop = partialStop;
			}
			long startMillis = nativeModelTime(start);
			long finishMillis = nativeModelTime(finish);
			long stopMillis = nativeModelTime(stop);
			if (target.getActualStart() != startMillis) continue;
			Assignment assignment = target.findAssignment(ResourceImpl.getUnassignedInstance());
			if (assignment != null)
				assignment.restoreMpoFlatImplicitActualPrefix(startMillis, finishMillis, stopMillis,
					work, actual, units.doubleValue() / 100D);
		}
	}

	/** The embedded assignment, not a task-only sidecar scalar, certifies this flat window. */
	private void restoreNativeManualFlatWork(org.mpxj.Task source, NormalTask task,
			org.mpxj.TimeUnitDefaultsContainer defaults) {
		if (!state.isNativeMpoSnapshot() || source.getSummary() || !source.getChildTasks().isEmpty()
				|| source.getResourceAssignments().size() != 1
				|| source.getActualStart() != null || source.getActualFinish() != null)
			return;
		ResourceAssignment row = source.getResourceAssignments().getFirst();
		var raw = state.getRawMspdiAssignmentWork(row.getUniqueID() == null ? null : row.getUniqueID().longValue());
		if (raw == null || raw.actualWork() != null && raw.actualWork() != 0L || !raw.intervals().isEmpty()
				|| raw.start() == null || raw.finish() == null || raw.finish() <= raw.start()
				|| !Integer.valueOf(EnterpriseResource.UNASSIGNED_ID).equals(row.getResourceUniqueID())
				|| row.getActualStart() != null || row.getActualFinish() != null
				|| !org.mpxj.WorkContour.FLAT.equals(row.getCachedValue(AssignmentField.WORK_CONTOUR))
				|| hasExplicitCurrentWorkRows(row) || !absentOrZeroWork(row.getCachedValue(AssignmentField.OVERTIME_WORK))
				|| !(row.getCachedValue(AssignmentField.ASSIGNMENT_UNITS) instanceof Number units)
				|| !absentOrZeroWork(source.getCachedValue(TaskField.ACTUAL_WORK)))
			return;
		long duration = task.getDurationMillis();
		if (duration <= 0L || !Double.isFinite(units.doubleValue()) || units.doubleValue() < 0D) return;
		Object declaredTaskWork = source.getCachedValue(TaskField.WORK);
		long work = raw.work() == null ? 0L : raw.work();
		if (work == 0L) {
			// The snapshot omits zero Work/Remaining but writes the zero allocation explicitly.
			if ((raw.remainingWork() != null && raw.remainingWork() != 0L)
					|| Double.compare(units.doubleValue(), 0D) != 0 || !absentOrZeroWork(declaredTaskWork))
				return;
		} else {
			// MSPDI writes allocation percentage to two decimal places. It corroborates,
			// but never replaces, the assignment's exact scalar Work and Remaining Work.
			if (work < 0L || raw.remainingWork() == null || raw.remainingWork() != work
					|| explicitWorkMillis(declaredTaskWork, defaults) != work
					|| Math.round(units.doubleValue() * 100D) != Math.round(10_000D * work / duration))
				return;
		}
		task.restoreMpoManualAssignmentWork(work, raw.start(), raw.finish());
	}

	// Native MPO's split sidecar owns the shape. The embedded flat placeholder's
	// explicit zero Units must survive the initial one-day constructor fallback.
	private boolean restoreNativeZeroEffortSplit(org.mpxj.Task source, NormalTask task) {
		if (!state.isNativeMpoSnapshot() || !task.isNormal() || task.isWbsParent() || task.isSubproject()
				|| task.isExternal() || task.hasRealAssignments() || task.getImportedTaskSplitIntervals().isEmpty()
				|| task.getWork(null) != 0L
				|| task.getAssignments().size() != 1 || source.getResourceAssignments().size() != 1) return false;
		var row = source.getResourceAssignments().getFirst();
		var raw = row.getUniqueID() == null ? null : state.getRawMspdiAssignmentWork(row.getUniqueID().longValue());
		if (raw == null || !raw.explicitUnassignedResource() || !raw.intervals().isEmpty()
				|| raw.work() != null && raw.work() != 0L || raw.actualWork() != null && raw.actualWork() != 0L
				|| raw.remainingWork() != null && raw.remainingWork() != 0L
				|| !(row.getCachedValue(AssignmentField.ASSIGNMENT_UNITS) instanceof Number units)
				|| units.doubleValue() != 0D || !org.mpxj.WorkContour.FLAT.equals(row.getWorkContour())) return false;
		Assignment assignment = task.findAssignment(ResourceImpl.getUnassignedInstance());
		if (assignment == null) return false;
		assignment.forceUnits(0D);
		// Assignment progress resets the task percentages, which the native snapshot has already restored.
		Double percentComplete = task.getImportedPercentCompleteOverride();
		double percentWorkComplete = task.getPercentWorkComplete();
		restoreZeroEffortSplitProgress(source, task, assignment);
		task.restoreImportedPercentCompleteOverride(percentComplete);
		task.setImportedPercentWorkComplete(percentWorkComplete);
		return true;
	}

	private static boolean hasExplicitCurrentWorkRows(ResourceAssignment row) {
		return hasRows(row.getRawTimephasedPlannedWork())
			|| hasRows(row.getRawTimephasedActualRegularWork())
			|| hasRows(row.getRawTimephasedRemainingRegularWork())
			|| hasRows(row.getRawTimephasedActualOvertimeWork())
			|| hasRows(row.getRawTimephasedRemainingOvertimeWork());
	}

	private static boolean hasRows(List<?> rows) {
		return rows != null && !rows.isEmpty();
	}

	private static long nativeModelTime(java.time.LocalDateTime value) {
		return com.microproject.exchange.mpx.converter.MpxDates.toModelWallTime(value);
	}

	private static long explicitWorkMillis(Object value, org.mpxj.TimeUnitDefaultsContainer defaults) {
		return value instanceof Duration work && Double.isFinite(work.getDuration()) && work.getDuration() >= 0D
			? com.microproject.datatype.Duration.millis(MpxUtils.toMillis(work, defaults)) : -1L;
	}

	/** The task Work stored in an MPP file; the placeholder assignment's Work is not used. */
	private static Duration declaredMppTaskWork(org.mpxj.Task mpxTask) {
		return mpxTask.getCachedValue(TaskField.WORK) instanceof Duration taskWork && taskWork.getDuration() >= 0D
			? taskWork : null;
	}

	private static Duration declaredUnassignedWork(org.mpxj.Task mpxTask) {
		// Prefer values read from XML, not MPXJ's calculated getters (absence is
		// different from an explicit zero). The caller has ruled out real and custom assignments.
		if (mpxTask.getCachedValue(TaskField.WORK) instanceof Duration taskWork && taskWork.getDuration() >= 0D)
			return taskWork;

		Duration defaultWork = null;
		for (ResourceAssignment source : mpxTask.getResourceAssignments()) {
			if (!Integer.valueOf(EnterpriseResource.UNASSIGNED_ID).equals(source.getResourceUniqueID())
					|| !(source.getCachedValue(AssignmentField.WORK) instanceof Duration assignmentWork)
					|| assignmentWork.getDuration() < 0D)
				continue;
			if (defaultWork != null) return null; // ambiguous fallback: multiple placeholder rows
			defaultWork = assignmentWork;
		}
		return defaultWork;
	}

	private boolean isUnassignedAssignment(org.mpxj.ResourceAssignment assignment) {
		Integer resourceUniqueId = assignment.getResourceUniqueID();
		return resourceUniqueId == null || resourceUniqueId.intValue() == EnterpriseResource.UNASSIGNED_ID;
	}

	private Date getAssignmentBaselineStart(org.mpxj.ResourceAssignment mpxAssignment, int snapshotId) {
		if (snapshotId==0)
			return com.microproject.exchange.mpx.converter.MpxDates.toDate(mpxAssignment.getBaselineStart());
		return com.microproject.exchange.mpx.converter.MpxDates.toDate(mpxAssignment.getBaselineStart(snapshotId));
	}

	private Date getAssignmentBaselineFinish(org.mpxj.ResourceAssignment mpxAssignment, int snapshotId) {
		if (snapshotId==0)
			return com.microproject.exchange.mpx.converter.MpxDates.toDate(mpxAssignment.getBaselineFinish());
		return com.microproject.exchange.mpx.converter.MpxDates.toDate(mpxAssignment.getBaselineFinish(snapshotId));
	}

	private Duration getAssignmentBaselineWork(org.mpxj.ResourceAssignment mpxAssignment, int snapshotId) {
		if (snapshotId==0)
			return mpxAssignment.getBaselineWork();
		return mpxAssignment.getBaselineWork(snapshotId);
	}
	
	protected void importDependencies(Project project) {
		MpxDependencyConverter converter=new MpxDependencyConverter();
		for (org.mpxj.Task mpxTask : mpxProjectFile.getTasks()){
			if (mpxTask==mpxRootTask)
				continue;
			List<Relation> mpxRelations=mpxTask.getPredecessors();
			if (mpxRelations==null) {
				logger.log(Level.FINE, "Task has no predecessors to import: {0}", mpxTask);
				continue;
			}
			for (Relation mpxRelation : mpxRelations){
				Dependency dependency=converter.from(mpxRelation, state);
				if (dependency!=null) {
					// dependency registered via DependencyService in converter
			}
		}
	}
	}

	public interface ProgressClosure{
		public void updateProgress(float progress, String label);
	}

	
	

	
	

}

/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import com.microproject.model.task.Project;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Task;
import com.microproject.model.calendar.WorkingCalendar;
import static com.microproject.exchange.MpoCalendarJson.*;
import static com.microproject.exchange.MpoJsonValues.*;
import static com.microproject.exchange.MpoSidecarJson.*;
import static com.microproject.exchange.MpoJsonValues.*;
import static com.microproject.exchange.MpoCalendarJson.*;

/** Writes and reads the native task schedule sidecar and its schedule calendars (#2576). */
final class MpoTaskSchedulesJson {
	private static final ObjectMapper JSON = MpoFileImporter.JSON;
	private static final int MAX_RECORD_COUNT = MpoFileImporter.MAX_RECORD_COUNT;

	private MpoTaskSchedulesJson() {
	}

	static byte[] taskSchedulesJson(Project project, String taskIdentities) throws IOException {
		try {
			JsonNode identities = MpoFileImporter.readTree(taskIdentities);
			ObjectNode root = JSON.createObjectNode();
			root.put("version", 1);
			root.set("projectCalendar", scheduleCalendarJson(
				(WorkingCalendar) project.getWorkCalendar(), null));
			tools.jackson.databind.node.ArrayNode tasks = root.putArray("tasks");
			java.util.Set<Long> seenSerializedIds = new java.util.HashSet<>();
			java.util.Map<Long, Task> modelTasks = tasksByUniqueId(project);
			for (java.util.Map.Entry<String, JsonNode> identity : identities.properties()) {
				long sourceId = Long.parseLong(identity.getKey());
				JsonNode serializedUid = identity.getValue();
				if (!serializedUid.canConvertToLong()) throw new IOException("Invalid serialized task identity for schedule snapshot");
				if (!seenSerializedIds.add(serializedUid.longValue())) continue;
				if (!(modelTasks.get(Long.valueOf(sourceId)) instanceof NormalTask normalTask)) continue;
				if (MpoExternalPredecessors.isUndated(project, normalTask)) continue;
				ObjectNode taskNode = tasks.addObject();
				taskNode.put("taskUid", serializedUid.longValue());
				if (normalTask.isDurationPinnedByScheduleEdit())
					taskNode.put("durationPinnedByScheduleEdit", true);
				taskNode.put("constraintType", normalTask.getConstraintType());
				taskNode.put("constraintDate", normalTask.getConstraintDate());
				if (normalTask.getEnd() < normalTask.getStart())
					throw new IOException("Invalid mpo task schedule boundaries");
				taskNode.put("start", normalTask.getStart());
				taskNode.put("finish", normalTask.getEnd());
				taskNode.put("actualStart", normalTask.getActualStart());
				if (normalTask.getWorkCalendar() != null)
					taskNode.set("calendar", scheduleCalendarJson((WorkingCalendar) normalTask.getWorkCalendar(),
						project.getWorkCalendar()));
				if (!normalTask.isWbsParent())
					taskNode.put("percentComplete", normalTask.getPercentComplete());
				if (normalTask.isNormal() && !normalTask.hasRealAssignments())
					taskNode.put("unassignedWork", normalTask.getWork(null));
			}
			return MpoFileImporter.jsonBytes(root);
		} catch (IOException exception) {
			throw exception;
		} catch (Exception exception) {
			throw new IOException("Unable to serialize mpo task schedules", exception);
		}
	}

	static ObjectNode scheduleCalendarJson(WorkingCalendar calendar,
		com.microproject.model.calendar.WorkCalendar projectCalendar) {
		ObjectNode node = JSON.createObjectNode();
		node.put("name", calendar.getName());
		node.put("uniqueId", calendar.getUniqueId());
		if (calendar.getBaseCalendar() == projectCalendar && projectCalendar != null)
			node.put("baseProjectCalendar", true);
		else if (calendar.getBaseCalendar() != null)
			node.set("baseCalendar", scheduleCalendarJson((WorkingCalendar) calendar.getBaseCalendar(), projectCalendar));
		writeCalendarBody(node, calendar::getWeekDay, calendar.getExceptionDays(), calendar.getWorkWeekPeriods(),
			calendar.getRecurringExceptions());
		return node;
	}

	static WorkingCalendar readScheduleCalendar(JsonNode node,
		ScheduleCalendarReadState state, int depth) throws IOException {
		if (depth > 64) throw new IOException("MPO calendar inheritance exceeds maximum depth");
		JsonNode uniqueIdNode = node.get("uniqueId");
		Long uniqueId = null;
		if (uniqueIdNode != null) uniqueId = Long.valueOf(integralLong(uniqueIdNode, "uniqueId"));
		if (uniqueId != null && state.byId.containsKey(uniqueId)) {
			if (!state.definitions.get(uniqueId).equals(node))
				throw new IOException("Conflicting MPO schedule calendar definitions for uniqueId=" + uniqueId);
			return state.byId.get(uniqueId);
		}
		com.microproject.model.calendar.WorkCalendar base = null;
		boolean hasProjectBase = node.has("baseProjectCalendar");
		boolean hasNestedBase = node.has("baseCalendar");
		if (hasProjectBase && hasNestedBase)
			throw new IOException("MPO schedule calendar declares multiple base calendars");
		if (hasProjectBase) {
			JsonNode projectBaseNode = node.get("baseProjectCalendar");
			if (!projectBaseNode.isBoolean() || !projectBaseNode.booleanValue() || state.projectCalendar == null)
				throw new IOException("Invalid mpo schedule calendar project base");
			base = state.projectCalendar;
		}
		WorkingCalendar calendar = readCalendarDefinition(node, "schedule");
		if (uniqueId != null) {
			calendar.setUniqueId(uniqueId.longValue());
			state.byId.put(uniqueId, calendar);
			state.definitions.put(uniqueId, node.deepCopy());
		}
		if (hasNestedBase) base = readScheduleCalendar(node.path("baseCalendar"), state, depth + 1);
		state.pendingBases.add(new PendingCalendarBase(calendar, base));
		return calendar;
	}

	/** Start and finish saved for each task UID. {@link #restoreTaskSchedules} validates the entry itself. */
	static Map<Long, long[]> savedDates(byte[] bytes) throws IOException {
		var dates = new HashMap<Long, long[]>();
		if (bytes == null) return dates;
		for (JsonNode task : MpoFileImporter.readTree(bytes).path("tasks")) {
			long start = task.path("start").longValue(0L), finish = task.path("finish").longValue(0L);
			if (task.path("taskUid").canConvertToLong() && start > 0L && finish >= start)
				dates.put(task.path("taskUid").longValue(), new long[] { start, finish });
		}
		return dates;
	}

	static Map<NormalTask, RestoredZeroWindow> restoreTaskSchedules(Project project, byte[] bytes, byte[] projectXml) throws IOException {
		JsonNode root = MpoFileImporter.readTree(bytes);
		JsonNode tasks = root.path("tasks");
		if (requiredInt(root, "version") != 1 || !tasks.isArray())
			throw new IOException("Invalid mpo task schedule data");
		ScheduleCalendarReadState calendarState = new ScheduleCalendarReadState();
		WorkingCalendar projectCalendar = root.has("projectCalendar")
			? readScheduleCalendar(root.path("projectCalendar"), calendarState, 0) : null;
		calendarState.projectCalendar = projectCalendar;
		java.util.Set<Long> seen = new java.util.HashSet<>();
		java.util.Map<Long, Task> byUniqueId = MpoSidecarJson.tasksByUniqueId(project);
		java.util.ArrayList<TaskScheduleSnapshot> snapshots = new java.util.ArrayList<>();
		Map<Long, LegacyMoment> legacyZeroDurationDates = null;
		Map<NormalTask, RestoredZeroWindow> repaired = new java.util.IdentityHashMap<>();
		for (JsonNode taskNode : tasks) {
			if (snapshots.size() >= MAX_RECORD_COUNT) throw new IOException("MPO contains too many task schedule records");
			JsonNode uidNode = taskNode.path("taskUid");
			JsonNode constraintTypeNode = taskNode.path("constraintType");
			JsonNode constraintDateNode = taskNode.path("constraintDate");
			JsonNode startNode = taskNode.path("start");
			JsonNode finishNode = taskNode.path("finish");
			JsonNode actualStartNode = taskNode.path("actualStart");
			long serializedId = integralLong(uidNode, "taskUid");
			int constraintType = integralInt(constraintTypeNode, "constraintType");
			long constraintDate = integralLong(constraintDateNode, "constraintDate");
			long start = integralLong(startNode, "start");
			long finish = integralLong(finishNode, "finish");
			long actualStart = integralLong(actualStartNode, "actualStart");
			Double percentComplete = null;
			if (taskNode.has("percentComplete")) {
				JsonNode percentNode = taskNode.get("percentComplete");
				if (percentNode == null || !percentNode.isNumber())
					throw new IOException("Invalid mpo task schedule percent complete");
				double value = percentNode.doubleValue();
				if (!Double.isFinite(value) || value < 0D || value > 1D)
					throw new IOException("Invalid mpo task schedule percent complete");
				percentComplete = Double.valueOf(value);
			}
			Long unassignedWork = null;
			if (taskNode.has("unassignedWork")) {
				JsonNode workNode = taskNode.get("unassignedWork");
				if (workNode == null || !workNode.isIntegralNumber() || !workNode.canConvertToLong()
						|| workNode.longValue() < 0L)
					throw new IOException("Invalid mpo task schedule unassigned work");
				unassignedWork = Long.valueOf(workNode.longValue());
			}
			boolean durationPinnedByScheduleEdit = false;
			if (taskNode.has("durationPinnedByScheduleEdit")) {
				JsonNode pinNode = taskNode.get("durationPinnedByScheduleEdit");
				if (pinNode == null || !pinNode.isBoolean())
					throw new IOException("Invalid mpo task schedule duration pin");
				durationPinnedByScheduleEdit = pinNode.booleanValue();
			}
			if (!seen.add(serializedId)) throw new IOException("Duplicate task schedule record in MPO");
			Task task = byUniqueId.get(Long.valueOf(serializedId));
			if (!(task instanceof NormalTask normalTask))
				throw new IOException("MPO task schedule references an unknown task uid=" + serializedId
					+ " found=" + (task == null ? "null" : task.getClass().getName()));
			if (com.microproject.schedule.ConstraintType.Kind.fromCodeOrNull(constraintType) == null)
				throw new IOException("Invalid mpo task schedule constraint type");
			boolean repairDefaultAssignment = false;
			if (finish < start) {
				// Only the old native projection with an explicitly authored zero duration is repairable.
				// Never infer a zero duration from invalid boundaries, an omitted duration or a milestone flag.
				if (legacyZeroDurationDates == null) legacyZeroDurationDates = explicitZeroDurationDates(projectXml);
				LegacyMoment original = legacyZeroDurationDates.get(serializedId);
				if (original != null && original.actualStart() == 0L && original.start() == start && original.finish() == finish && start > 0L
						&& !normalTask.isWbsParent() && !normalTask.isManuallyScheduled() && !normalTask.isExternal()
						&& actualStart == 0L && (percentComplete == null || percentComplete == 0D)
						&& (!taskNode.has("actualFinish") || integralLong(taskNode.get("actualFinish"), "actualFinish") == 0L)
						&& normalTask.getActualWork(null) == 0L && (unassignedWork == null || unassignedWork == 0L)
						&& com.microproject.datatype.Duration.millis(normalTask.getRawDuration()) == 0L) {
					if (original.defaultAssignment() == normalTask.hasRealAssignments())
						throw new IOException("MPO legacy assignment projection differs from the model");
					for (Object value : normalTask.getAssignments()) {
						var assignment = (com.microproject.model.assignment.Assignment) value;
						if (assignment.getImportedAggregateWork() != null || assignment.hasHistoricalFlatWork()
								|| assignment.hasImportedTimephasedWork() || assignment.getActualWork(null) != 0L)
							throw new IOException("MPO legacy assignment contains historical work");
					}
					repairDefaultAssignment = original.defaultAssignment();
					repaired.put(normalTask, new RestoredZeroWindow(start, start, 0L));
					finish = start;
				} else throw new IOException("Invalid mpo task schedule boundaries");
			} else if (finish > start && start > 0L && actualStart == start
					&& !normalTask.isWbsParent() && !normalTask.isManuallyScheduled() && !normalTask.isExternal()
					&& !normalTask.isSubproject() && !normalTask.isMarkTaskAsMilestone()
					&& !normalTask.hasRealAssignments() && percentComplete != null && percentComplete == 0D
					&& com.microproject.datatype.Duration.millis(normalTask.getRawDuration()) == 0L
					&& unassignedWork == null
					&& (!taskNode.has("actualFinish") || integralLong(taskNode.get("actualFinish"), "actualFinish") == 0L)) {
				// A started, unmarked zero-effort task with a positive saved window is
				// not an instantaneous point. Preserve the authored window and reset only
				// the implicit assignment's synthesized work if both raw projections prove zero.
				if (legacyZeroDurationDates == null) legacyZeroDurationDates = explicitZeroDurationDates(projectXml);
				LegacyMoment original = legacyZeroDurationDates.get(serializedId);
				if (original != null && original.actualStart() == actualStart && original.start() == start
						&& original.finish() == finish && original.defaultAssignment()) {
					if (normalTask.getAssignments().size() != 1 || normalTask.getActualWork(null) != 0L)
						throw new IOException("MPO started zero-effort projection differs from the model");
					var assignment = (com.microproject.model.assignment.Assignment) normalTask.getAssignments().getFirst();
					if (!assignment.isDefault() || assignment.getImportedAggregateWork() != null
							|| assignment.hasHistoricalFlatWork() || assignment.hasImportedTimephasedWork()
							|| assignment.getActualWork(null) != 0L)
						throw new IOException("MPO started zero-effort assignment contains historical work");
					repairDefaultAssignment = true;
					repaired.put(normalTask, new RestoredZeroWindow(start, finish, actualStart));
				}
			}
			if (percentComplete != null && normalTask.isWbsParent())
				throw new IOException("MPO task schedule percent complete is only valid for leaf tasks");
			if (unassignedWork != null && (!normalTask.isNormal() || normalTask.hasRealAssignments()))
				throw new IOException("MPO task schedule unassigned work is only valid for unassigned leaf tasks");
			WorkingCalendar taskCalendar = taskNode.has("calendar")
				? readScheduleCalendar(taskNode.path("calendar"), calendarState, 0) : null;
			snapshots.add(new TaskScheduleSnapshot(normalTask, constraintType, constraintDate, start, finish, actualStart,
				percentComplete, unassignedWork, durationPinnedByScheduleEdit, taskCalendar,
				taskNode.has("calendar") || projectCalendar != null, repairDefaultAssignment));
		}
		validateCalendarBaseGraph(calendarState.pendingBases);
		for (PendingCalendarBase pending : calendarState.pendingBases) {
			if (pending.base() != null) {
				try {
					pending.calendar().setBaseCalendar(pending.base());
				} catch (com.microproject.configuration.CircularDependencyException exception) {
					throw new IOException("Invalid MPO schedule calendar inheritance", exception);
				}
			}
		}
		if (projectCalendar != null) project.setWorkCalendar(projectCalendar);
		for (TaskScheduleSnapshot snapshot : snapshots) {
			if (snapshot.hasCalendar()) snapshot.task().setWorkCalendar(snapshot.calendar());
			snapshot.task().restoreMpoScheduleSnapshot(snapshot.constraintType(), snapshot.constraintDate(),
				snapshot.start(), snapshot.finish(), snapshot.actualStart());
			// The MSPDI importer creates a default assignment from an absent Work field;
			// its synthesized duration is not evidence of authored work. Only the explicit
			// legacy zero-duration and zero-work assignment witness allows this repair.
			if (snapshot.repairDefaultAssignment()) {
				for (Object value : snapshot.task().getAssignments()) {
					var assignment = (com.microproject.model.assignment.Assignment) value;
					if (assignment.isDefault() && assignment.getDurationMillis() != 0L) {
						var old = assignment.storedValues();
						assignment.restoreStoredValues(new com.microproject.model.assignment.Assignment.StoredValues(
							old.units(), 0L, old.delay(), old.levelingDelay(), old.percentComplete()));
					}
				}
			}
			snapshot.task().restoreMpoDurationPin(snapshot.durationPinnedByScheduleEdit());
			if (snapshot.percentComplete() != null)
				snapshot.task().setImportedPercentComplete(snapshot.percentComplete().doubleValue());
			if (snapshot.unassignedWork() != null) {
				try {
					snapshot.task().restoreMpoUnassignedWork(snapshot.unassignedWork().longValue());
				} catch (IllegalArgumentException exception) {
					throw new IOException("Invalid mpo task schedule unassigned work target", exception);
				}
			}
		}
		return repaired;
	}

	/** Read independent MSPDI evidence only for a reversed point or a started zero-effort window. */
	private static Map<Long, LegacyMoment> explicitZeroDurationDates(byte[] projectXml) throws IOException {
		try {
			var document = MspdiProjectBoundary.parseSecureDocument(projectXml);
			String namespace = document.getDocumentElement().getNamespaceURI();
			if (!"http://schemas.microsoft.com/project".equals(namespace))
				throw new IOException("Invalid legacy MPO task projection");
			var tasks = MspdiProjectBoundary.snapshot(document.getElementsByTagNameNS(namespace, "Task"));
			Map<Long, LegacyMoment> result = new HashMap<>();
			java.util.Set<Long> seen = new java.util.HashSet<>();
			for (int i = 0; i < tasks.getLength(); i++) {
				var task = (org.w3c.dom.Element) tasks.item(i);
				String uid = MspdiProjectBoundary.childText(task, "UID", namespace);
				if (uid == null) continue;
				if (!seen.add(Long.valueOf(uid))) throw new IOException("Duplicate legacy MPO task projection");
				if (!"PT0H0M0S".equals(MspdiProjectBoundary.childText(task, "Duration", namespace))) continue;
				// Zero work alone never establishes an instantaneous task or authorizes
				// rewriting imported actual/history values.
				if (!zeroWork(task, namespace) || !zeroPercent(task, "PercentComplete", namespace)
						|| task.getElementsByTagNameNS(namespace, "TimephasedData").getLength() != 0) continue;
				String start = MspdiProjectBoundary.childText(task, "Start", namespace);
				String finish = MspdiProjectBoundary.childText(task, "Finish", namespace);
				String actual = MspdiProjectBoundary.childText(task, "ActualStart", namespace);
				if (start == null || finish == null || MspdiProjectBoundary.childText(task, "ActualFinish", namespace) != null) continue;
				long first = MspdiProjectBoundary.parseWallTime(start);
				long last = MspdiProjectBoundary.parseWallTime(finish);
				long started = actual == null ? 0L : MspdiProjectBoundary.parseWallTime(actual);
				if (last < first) {
					if (actual != null) continue;
				} else if (last > first) {
					String milestone = MspdiProjectBoundary.childText(task, "Milestone", namespace);
					if (started <= 0L || started != first || !("0".equals(milestone) || "false".equals(milestone))) continue;
				} else continue;
				if (result.putIfAbsent(Long.valueOf(uid), new LegacyMoment(first, last, started, false)) != null)
					throw new IOException("Duplicate legacy MPO task projection");
			}
			var assignments = MspdiProjectBoundary.snapshot(document.getElementsByTagNameNS(namespace, "Assignment"));
			java.util.Set<Long> assignmentUids = new java.util.HashSet<>();
			java.util.Set<Long> witnessed = new java.util.HashSet<>();
			java.util.Set<Long> defaults = new java.util.HashSet<>();
			java.util.Set<Long> real = new java.util.HashSet<>();
			for (int i = 0; i < assignments.getLength(); i++) {
				var row = (org.w3c.dom.Element) assignments.item(i);
				String taskUid = MspdiProjectBoundary.childText(row, "TaskUID", namespace);
				if (taskUid == null) continue;
				Long owner = Long.valueOf(taskUid);
				LegacyMoment moment = result.get(owner);
				if (moment == null) continue;
				String uid = MspdiProjectBoundary.childText(row, "UID", namespace);
				String resource = MspdiProjectBoundary.childText(row, "ResourceUID", namespace);
				String start = MspdiProjectBoundary.childText(row, "Start", namespace);
				String finish = MspdiProjectBoundary.childText(row, "Finish", namespace);
				if (uid == null || resource == null || start == null || finish == null
						|| !assignmentUids.add(Long.valueOf(uid))
						|| MspdiProjectBoundary.parseWallTime(start) != moment.start()
						|| MspdiProjectBoundary.parseWallTime(finish) != moment.finish()
						|| !zeroWorkAndNoActualDates(row, namespace) || !zeroPercent(row, "PercentWorkComplete", namespace)
						|| row.getElementsByTagNameNS(namespace, "TimephasedData").getLength() != 0) {
					result.remove(owner);
					continue;
				}
				witnessed.add(owner);
				if (Long.parseLong(resource) == com.microproject.model.resource.EnterpriseResource.UNASSIGNED_ID) {
					if (!defaults.add(owner) || real.contains(owner)) result.remove(owner);
					else result.put(owner, new LegacyMoment(moment.start(), moment.finish(), moment.actualStart(), true));
				} else {
					if (moment.actualStart() != 0L || defaults.contains(owner)) result.remove(owner);
					real.add(owner);
				}
			}
			result.keySet().retainAll(witnessed);
			return result;
		} catch (Exception exception) {
			throw new IOException("Invalid legacy MPO task projection", exception);
		}
	}

	private static boolean zeroWork(org.w3c.dom.Element row, String namespace) {
		for (String field : List.of("Work", "ActualWork", "RemainingWork")) {
			String value = MspdiProjectBoundary.childText(row, field, namespace);
			if (value != null && !"PT0H0M0S".equals(value)) return false;
		}
		return true;
	}

	private static boolean zeroPercent(org.w3c.dom.Element row, String field, String namespace) {
		String value = MspdiProjectBoundary.childText(row, field, namespace);
		return value == null || new java.math.BigDecimal(value).signum() == 0;
	}

	private static boolean zeroWorkAndNoActualDates(org.w3c.dom.Element row, String namespace) {
		return zeroWork(row, namespace) && MspdiProjectBoundary.childText(row, "ActualStart", namespace) == null
			&& MspdiProjectBoundary.childText(row, "ActualFinish", namespace) == null;
	}

	static void validateCalendarBaseGraph(java.util.List<PendingCalendarBase> pendingBases) throws IOException {
		java.util.IdentityHashMap<WorkingCalendar, WorkingCalendar> bases = new java.util.IdentityHashMap<>();
		for (PendingCalendarBase pending : pendingBases) bases.put(pending.calendar(), (WorkingCalendar) pending.base());
		java.util.Set<WorkingCalendar> complete = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		for (WorkingCalendar start : bases.keySet()) {
			java.util.Set<WorkingCalendar> path = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
			WorkingCalendar current = start;
			while (current != null && !complete.contains(current)) {
				if (!path.add(current)) throw new IOException("Circular MPO schedule calendar inheritance");
				current = bases.get(current);
			}
			complete.addAll(path);
		}
	}

	private static final class ScheduleCalendarReadState {
		private WorkingCalendar projectCalendar;
		private final java.util.Map<Long, WorkingCalendar> byId = new java.util.HashMap<>();
		private final java.util.Map<Long, JsonNode> definitions = new java.util.HashMap<>();
		private final java.util.List<PendingCalendarBase> pendingBases = new java.util.ArrayList<>();
	}

	private record PendingCalendarBase(WorkingCalendar calendar,
		com.microproject.model.calendar.WorkCalendar base) { }

	private record TaskScheduleSnapshot(NormalTask task, int constraintType, long constraintDate, long start,
		long finish, long actualStart, Double percentComplete, Long unassignedWork,
		boolean durationPinnedByScheduleEdit,
		WorkingCalendar calendar, boolean hasCalendar, boolean repairDefaultAssignment) { }

	private record LegacyMoment(long start, long finish, long actualStart, boolean defaultAssignment) { }

	record RestoredZeroWindow(long start, long finish, long actualStart) { }
}

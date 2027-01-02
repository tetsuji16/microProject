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

	static void restoreTaskSchedules(Project project, byte[] bytes, byte[] projectXml) throws IOException {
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
		Map<Long, long[]> legacyZeroDurationDates = null;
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
			if (finish < start) {
				// Only the old native projection with an explicitly authored zero duration is repairable.
				// Never infer a zero duration from invalid boundaries, an omitted duration or a milestone flag.
				if (legacyZeroDurationDates == null) legacyZeroDurationDates = explicitZeroDurationDates(projectXml);
				long[] original = legacyZeroDurationDates.get(serializedId);
				if (original != null && original[0] == start && original[1] == finish && start > 0L
						&& !normalTask.isWbsParent() && !normalTask.isManuallyScheduled() && !normalTask.isExternal()
						&& actualStart == 0L && (percentComplete == null || percentComplete == 0D)
						&& normalTask.getActualWork(null) == 0L
						&& com.microproject.datatype.Duration.millis(normalTask.getRawDuration()) == 0L) finish = start;
				else throw new IOException("Invalid mpo task schedule boundaries");
			}
			if (percentComplete != null && normalTask.isWbsParent())
				throw new IOException("MPO task schedule percent complete is only valid for leaf tasks");
			if (unassignedWork != null && (!normalTask.isNormal() || normalTask.hasRealAssignments()))
				throw new IOException("MPO task schedule unassigned work is only valid for unassigned leaf tasks");
			WorkingCalendar taskCalendar = taskNode.has("calendar")
				? readScheduleCalendar(taskNode.path("calendar"), calendarState, 0) : null;
			snapshots.add(new TaskScheduleSnapshot(normalTask, constraintType, constraintDate, start, finish, actualStart,
				percentComplete, unassignedWork, durationPinnedByScheduleEdit, taskCalendar,
				taskNode.has("calendar") || projectCalendar != null));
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
	}

	/** Read the independent MSPDI declaration, and only on a malformed native schedule. */
	private static Map<Long, long[]> explicitZeroDurationDates(byte[] projectXml) throws IOException {
		try {
			var document = MspdiProjectBoundary.parseSecureDocument(projectXml);
			String namespace = document.getDocumentElement().getNamespaceURI();
			if (!"http://schemas.microsoft.com/project".equals(namespace))
				throw new IOException("Invalid legacy MPO task projection");
			var tasks = MspdiProjectBoundary.snapshot(document.getElementsByTagNameNS(namespace, "Task"));
			Map<Long, long[]> result = new HashMap<>();
			for (int i = 0; i < tasks.getLength(); i++) {
				var task = (org.w3c.dom.Element) tasks.item(i);
				if (!"PT0H0M0S".equals(MspdiProjectBoundary.childText(task, "Duration", namespace))) continue;
				// The recovered shape is an unstarted milestone, not a historical receipt.
				String actualWork = MspdiProjectBoundary.childText(task, "ActualWork", namespace);
				if (actualWork != null && !"PT0H0M0S".equals(actualWork)) continue;
				if (MspdiProjectBoundary.childText(task, "ActualStart", namespace) != null
						|| MspdiProjectBoundary.childText(task, "ActualFinish", namespace) != null) continue;
				String uid = MspdiProjectBoundary.childText(task, "UID", namespace);
				String start = MspdiProjectBoundary.childText(task, "Start", namespace);
				String finish = MspdiProjectBoundary.childText(task, "Finish", namespace);
				if (uid == null || start == null || finish == null) continue;
				long first = MspdiProjectBoundary.parseWallTime(start);
				long last = MspdiProjectBoundary.parseWallTime(finish);
				if (last >= first) continue;
				if (result.putIfAbsent(Long.valueOf(uid), new long[] { first, last }) != null)
					throw new IOException("Duplicate legacy MPO task projection");
			}
			return result;
		} catch (Exception exception) {
			throw new IOException("Invalid legacy MPO task projection", exception);
		}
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
		WorkingCalendar calendar, boolean hasCalendar) { }
}

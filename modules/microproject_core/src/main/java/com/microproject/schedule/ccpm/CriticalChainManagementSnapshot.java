/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.schedule.ccpm;

import java.util.ArrayList;
import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.microproject.transaction.ProjectMutationState;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.Resource;
import com.microproject.i18n.Messages;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectHierarchyQueries;
import com.microproject.model.task.Task;

/** One immutable analysis projection for CCPM management rows and summary. */
public final class CriticalChainManagementSnapshot {
	public enum Status { UNAPPLIED, ON_TRACK, REVIEW, MISSING }

	public record Row(long taskId, boolean criticalChain, Long fixedFinishMillis, Long signedPlanDifferenceMillis,
		Long bufferDeltaMillis, Long bufferPlannedMillis, Long bufferConsumedMillis, Long bufferRemainingMillis,
		Double bufferConsumptionPercent, List<Long> resourcePredecessorIds, List<String> resourcePredecessorNames,
		List<Long> competingTaskIds, List<String> competingTaskNames,
		Integer resourceConflictCount, Long mergeBufferMillis, Long mergeBufferRemainingMillis,
		String actionableReason, boolean unfinished, boolean resourceConflictAssessed, Status status) {
		public Row {
			resourcePredecessorIds = List.copyOf(resourcePredecessorIds);
			resourcePredecessorNames = List.copyOf(resourcePredecessorNames);
			competingTaskIds = List.copyOf(competingTaskIds);
			competingTaskNames = List.copyOf(competingTaskNames);
		}
		public boolean actionable() { return actionableReason != null; }
		public boolean resourceConflict() { return resourceConflictCount != null && resourceConflictCount.intValue() > 0; }
	}

	public record Summary(String generationId, boolean applied, Long baselineFinishMillis, Long forecastFinishMillis,
		Double progressPercent, Long remainingCriticalChainMillis, Long plannedCriticalChainMillis,
		Long bufferPlannedMillis, Long bufferConsumedMillis, Long bufferRemainingMillis,
		Double bufferConsumptionPercent, Double reconstructedConsumptionRatio, Long overrunMillis,
		int completedTaskCount, String warning) { }

	// Every open document owns a distinct mutation state, even for equal names. The weak
	// token also prevents republishing an asynchronous result after the document is disposed.
	private final WeakReference<ProjectMutationState> owner;
	private final Map<Long, Integer> attentionCounts;
	private final long revision;
	private final Summary summary;
	private final Map<Long, Row> rows;

	private CriticalChainManagementSnapshot(ProjectMutationState owner, long revision, Summary summary, Map<Long, Row> rows, Map<Long, Integer> counts) {
		this.owner = new WeakReference<>(owner);
		this.attentionCounts = Map.copyOf(counts);
		this.revision = revision;
		this.summary = summary;
		this.rows = Map.copyOf(rows);
	}

	/** Captures current schedule and one analysis/replay pass; it never applies a plan. */
	public static CriticalChainManagementSnapshot capture(Project project, CriticalChainService service) {
		if (project == null || service == null) throw new IllegalArgumentException("Project and service are required");
		var owner = project.getMutationState();
		long revision = owner.revision();
		CriticalChainService.Baseline baseline = service.findBaseline(project);
		boolean applied = baseline != null && service.findSettings(project) != null && service.findSettings(project).isEnabled();
		PlanGenerations.Plan generation = PlanGenerations.read(project).active();
		CriticalChainService.Analysis analysis = applied ? service.analysis(project) : null;
		if (!applied && !project.getTaskList().isEmpty()) {
			var settings = service.findSettings(project);
			var trial = settings == null ? new CriticalChainService.Settings() : settings.copy();
			trial.setEnabled(true);
			try {
				analysis = service.preview(project, null, trial);
			} catch (IllegalArgumentException | IllegalStateException unavailable) {
				// Incomplete input must still allow editing the task sheet.
				analysis = null;
			}
		}
		CriticalChainReplay.Replay replay = applied ? service.reconstructHistory(project) : null;
		Map<Long, Task> tasks = new LinkedHashMap<>();
		for (Task task : ProjectHierarchyQueries.outline(project))
			if (!task.isSummary() && !task.isSubproject()) tasks.putIfAbsent(task.getUniqueId(), task);
		Map<Long, List<CriticalChainService.AppliedBuffer>> appliedBuffers = new LinkedHashMap<>();
		if (applied) for (CriticalChainService.AppliedBuffer value : service.appliedBuffers(project))
			appliedBuffers.computeIfAbsent(value.task().getUniqueId(), unused -> new ArrayList<>()).add(value);
		Set<Long> chain = generation != null ? Set.copyOf(generation.baseline().criticalTaskIds())
			: baseline != null ? Set.copyOf(baseline.criticalTaskIds())
			: analysis == null ? Set.of() : Set.copyOf(analysis.criticalTaskIds());
		Map<Long, Set<Long>> conflicts = new LinkedHashMap<>();
		Map<Long, List<Long>> predecessors = new LinkedHashMap<>();
		if (generation != null) {
			for (var activity : generation.activities().values())
				predecessors.put(activity.id(), activity.resourcePredecessors());
		} else if (analysis != null) predecessors.putAll(analysis.resourcePredecessors());
		predecessors.forEach((successor, ids) -> {
			for (Long predecessor : ids) {
				conflicts.computeIfAbsent(successor, unused -> new LinkedHashSet<>()).add(predecessor);
				conflicts.computeIfAbsent(predecessor, unused -> new LinkedHashSet<>()).add(successor);
			}
		});
		Map<Long, Row> rows = new LinkedHashMap<>();
		Map<Long, String> taskNames = new LinkedHashMap<>();
		for (Task task : tasks.values()) taskNames.put(Long.valueOf(task.getUniqueId()), java.util.Objects.toString(task.getName(), ""));
		long completedCritical = 0L;
		long remainingCritical = 0L;
		int completedCount = 0;
		Set<Long> assigned = assignedLaborTasks(baseline, project);
		boolean hasAssignedLabor = false;
		CriticalChainService.Buffer projectBuffer = null;
		Long terminalTaskId = null;
		for (var buffers : appliedBuffers.values()) for (var value : buffers) {
			if (value.buffer().kind() == CriticalChainService.BufferKind.PROJECT) {
				projectBuffer = value.buffer();
				terminalTaskId = value.task().getUniqueId();
			}
		}
		Map<Long, CriticalChainReplay.Point> taskPoints = new LinkedHashMap<>();
		if (replay != null) for (CriticalChainReplay.Point point : replay.points())
			for (Long completedId : point.completedTaskIds()) taskPoints.putIfAbsent(completedId, point);
		for (Task task : tasks.values()) {
			long id = task.getUniqueId();
			PlanGenerations.Activity fixed = generation == null ? null : generation.activities().get(id);
			Long fixedFinish = fixed == null ? null : Long.valueOf(fixed.finish());
			Long difference = fixedFinish == null || task.getEnd() <= 0L ? null
				: Long.valueOf(fixed.calendar().workingMillis(fixedFinish, task.getEnd()));
			boolean finished = task.getActualFinish() > 0L;
			if (finished) completedCount++;
			if (chain.contains(id) && fixed != null) {
				if (finished) completedCritical = Math.addExact(completedCritical, fixed.durationMillis());
				else remainingCritical = Math.addExact(remainingCritical, fixed.durationMillis());
			}
			boolean assignedLabor = assigned.contains(id);
			hasAssignedLabor |= assignedLabor;
			List<Long> resourcePredecessors = predecessors.getOrDefault(id, List.of());
			Set<Long> competitors = conflicts.getOrDefault(Long.valueOf(id), Set.of());
			Integer conflictCount = assignedLabor && (generation != null || analysis != null) ? Integer.valueOf(competitors.size()) : null;
			List<CriticalChainService.AppliedBuffer> taskBuffers = appliedBuffers.getOrDefault(id, List.of());
			long plannedValue = 0L, consumedValue = 0L, remainingValue = 0L;
			boolean hasTaskBuffer = false;
			Long mergePlanned = null, mergeRemaining = null;
			String projectBufferStatus = null;
			for (CriticalChainService.AppliedBuffer appliedBuffer : taskBuffers) {
				CriticalChainService.Buffer buffer = appliedBuffer.buffer();
				if (buffer.kind() == CriticalChainService.BufferKind.FEEDING) {
					mergePlanned = Long.valueOf(buffer.plannedMillis());
					mergeRemaining = Long.valueOf(buffer.remainingMillis());
				}
				if (projectBufferStatus == null || buffer.status().ordinal()
					> CriticalChainService.BufferStatus.valueOf(projectBufferStatus).ordinal()) projectBufferStatus = buffer.status().name();
				plannedValue = Math.addExact(plannedValue, buffer.plannedMillis());
				consumedValue = Math.addExact(consumedValue, buffer.consumedMillis());
				remainingValue = Math.addExact(remainingValue, buffer.remainingMillis());
				hasTaskBuffer = true;
			}
			CriticalChainReplay.Point taskPoint = taskPoints.get(Long.valueOf(id));
			Long delta = taskPoint == null || !taskPoint.measurable() ? null : taskPoint.deltaConsumedMillis();
			Long bufferPlanned = taskPoint == null ? hasTaskBuffer ? Long.valueOf(plannedValue) : null
				: taskPoint.measurable() && baseline != null ? Long.valueOf(baseline.projectBufferMillis()) : null;
			Long bufferConsumed = taskPoint == null ? hasTaskBuffer ? Long.valueOf(consumedValue) : null
				: taskPoint.measurable() ? taskPoint.consumedMillis() : null;
			Long bufferRemaining = taskPoint == null ? hasTaskBuffer ? Long.valueOf(remainingValue) : null
				: taskPoint.measurable() ? taskPoint.remainingMillis() : null;
			Double bufferPercent = bufferPlanned == null || bufferPlanned.longValue() <= 0L || bufferConsumed == null ? null
				: Double.valueOf((double) bufferConsumed.longValue() / (double) bufferPlanned.longValue());
			String reason = actionableReason(applied, analysis != null, generation, replay, projectBufferStatus, fixed, task, taskPoint);
			boolean zeroProjectBuffer = baseline != null && baseline.projectBufferMillis() <= 0L && terminalTaskId != null && id == terminalTaskId;
			if (reason == null && zeroProjectBuffer) reason = Messages.getString("CCPM.Reason.ZeroBuffer");
			Status status = !applied ? Status.UNAPPLIED : generation == null || analysis == null || replay == null
				|| replay.missingReason() != null || taskPoint != null && !taskPoint.measurable() || zeroProjectBuffer ? Status.MISSING
				: reason == null ? Status.ON_TRACK : Status.REVIEW;
			rows.put(Long.valueOf(id), new Row(id, chain.contains(id), fixedFinish, difference, delta,
				bufferPlanned, bufferConsumed, bufferRemaining, bufferPercent, resourcePredecessors,
				taskNames(resourcePredecessors, taskNames), List.copyOf(competitors), taskNames(List.copyOf(competitors), taskNames),
				conflictCount, mergePlanned, mergeRemaining, reason, !finished, assignedLabor, status));
		}
		Long baselineFinish = baseline == null ? null : Long.valueOf(baseline.projectFinishMillis());
		Long forecastFinish = project.getEnd() > 0L ? Long.valueOf(project.getEnd()) : null;
		Long plannedChain = null;
		Double progress = null;
		if (generation != null && !chain.isEmpty()) {
			long total = 0L;
			for (Long id : chain) {
				PlanGenerations.Activity activity = generation.activities().get(id);
				if (activity != null) total = Math.addExact(total, activity.durationMillis());
			}
			if (total > 0L) {
				plannedChain = Long.valueOf(total);
				progress = Double.valueOf((double) completedCritical / (double) total);
			}
		}
		Long bufferPlanned = projectBuffer == null ? null : Long.valueOf(projectBuffer.plannedMillis());
		Long bufferConsumed = projectBuffer == null ? null : Long.valueOf(projectBuffer.consumedMillis());
		Long bufferRemaining = projectBuffer == null ? null : Long.valueOf(projectBuffer.remainingMillis());
		Double bufferPercent = projectBuffer == null || projectBuffer.plannedMillis() <= 0L ? null
			: Double.valueOf(projectBuffer.consumptionRatio());
		Double reconstructedRatio = null;
		if (replay != null && !replay.points().isEmpty()) {
			CriticalChainReplay.Point latest = replay.points().getLast();
			if (latest.measurable() && latest.consumptionPercent() != null)
				reconstructedRatio = Double.valueOf(latest.consumptionPercent().doubleValue() / 100D);
		}
		Long overrun = null;
		if (baseline != null && project.getEffectiveWorkCalendar() != null && forecastFinish != null) {
			long rawDelay = Math.max(0L, project.getEffectiveWorkCalendar().compare(forecastFinish.longValue(),
				baseline.projectFinishMillis(), false));
			overrun = Long.valueOf(Math.max(0L, rawDelay - baseline.projectBufferMillis()));
		}
		String warning = !applied ? Messages.getString("CCPM.Reason.Unapplied")
			: baseline.projectBufferMillis() == 0L ? Messages.getString("CCPM.Reason.ZeroBuffer")
			: generation == null ? Messages.getString("CCPM.Reason.GenerationMissing")
			: analysis == null ? Messages.getString("CCPM.Reason.AnalysisUnavailable")
			: replay != null && replay.missingReason() != null
				? Messages.getString("CCPM.Reason.ReplayUnavailable") + ": " + replay.missingReason()
			: !hasAssignedLabor ? Messages.getString("CCPM.Reason.NoResourceAssignments") : null;
		String generationId = generation == null ? null : generation.id().toString();
		Summary summary = new Summary(generationId, applied, baselineFinish, forecastFinish, progress,
			generation == null ? null : Long.valueOf(remainingCritical), plannedChain, bufferPlanned, bufferConsumed,
			bufferRemaining, bufferPercent, reconstructedRatio, overrun, completedCount, warning);
		Map<Long, Integer> counts = new LinkedHashMap<>();
		for (Task task : tasks.values()) {
			if (!rows.get(task.getUniqueId()).actionable()) continue;
			Set<Long> ancestors = new LinkedHashSet<>();
			for (Task parent = task.getWbsParentTask(); parent != null && ancestors.add(parent.getUniqueId());
					parent = parent.getWbsParentTask())
				counts.merge(parent.getUniqueId(), 1, Integer::sum);
		}
		return new CriticalChainManagementSnapshot(owner, revision, summary, rows, counts);
	}

	public static void publish(Project project, CriticalChainManagementSnapshot snapshot) {
		if (project == null) return;
		synchronized (project) {
			var owner = project.findTransientDocumentState(ProjectMutationState.class);
			if (snapshot != null && (owner == null || snapshot.owner.get() != owner))
				throw new IllegalArgumentException("CCPM snapshot belongs to a different or closed document");
			// A late background result must not displace a newer, still valid projection.
			if (snapshot != null && snapshot.revision != owner.revision()) return;
			project.removeTransientDocumentState(CriticalChainManagementSnapshot.class);
			if (snapshot != null)
				project.getOrCreateTransientDocumentState(CriticalChainManagementSnapshot.class, () -> snapshot);
		}
	}

	public static CriticalChainManagementSnapshot current(Project project) {
		if (project == null) return null;
		synchronized (project) {
			var snapshot = project.findTransientDocumentState(CriticalChainManagementSnapshot.class);
			var owner = project.findTransientDocumentState(ProjectMutationState.class);
			return snapshot != null && owner != null && snapshot.owner.get() == owner && snapshot.revision == owner.revision() ? snapshot : null;
		}
	}

	public static Row rowFor(Task task) {
		if (task == null) return missingRow(0L);
		CriticalChainManagementSnapshot snapshot = current(task.getProject());
		return snapshot == null ? missingRow(task.getUniqueId()) : snapshot.row(task.getUniqueId());
	}

	public int attentionCount(long summaryId) { return attentionCounts.getOrDefault(summaryId, 0); }
	public Summary summary() { return summary; }
	public Map<Long, Row> rows() { return rows; }
	public Row row(long taskId) { return rows.getOrDefault(Long.valueOf(taskId), missingRow(taskId)); }

	private static Row missingRow(long taskId) {
		return new Row(taskId, false, null, null, null, null, null, null, null, List.of(), List.of(), List.of(), List.of(), null,
			null, null, Messages.getString("CCPM.Reason.ProjectionUnavailable"), true, false, Status.MISSING);
	}

	private static List<String> taskNames(List<Long> ids, Map<Long, String> names) {
		List<String> result = new ArrayList<>(ids.size());
		for (Long id : ids) result.add(names.getOrDefault(id, id.toString()));
		return List.copyOf(result);
	}

	private static Set<Long> assignedLaborTasks(CriticalChainService.Baseline baseline, Project project) {
		Set<Long> tasks = new LinkedHashSet<>();
		if (project.getResourcePool() == null) return tasks;
		Set<Long> selected = baseline == null || baseline.allResources() ? null : Set.copyOf(baseline.resourceIds());
		for (Resource resource : project.getResourcePool().getResourceList()) {
			if (!resource.isLabor() || selected != null && !selected.contains(Long.valueOf(resource.getUniqueId()))) continue;
			for (Object value : resource.getAssignments())
				if (value instanceof Assignment assignment && assignment.getTask() != null)
					tasks.add(assignment.getTask().getUniqueId());
		}
		return tasks;
	}

	private static String actionableReason(boolean applied, boolean analysisAvailable, PlanGenerations.Plan generation,
		CriticalChainReplay.Replay replay, String bufferStatus, PlanGenerations.Activity fixed, Task task,
		CriticalChainReplay.Point taskPoint) {
		if (!applied) return Messages.getString("CCPM.Reason.Unapplied");
		if (!analysisAvailable) return Messages.getString("CCPM.Reason.AnalysisUnavailable");
		if (generation == null) return Messages.getString("CCPM.Reason.GenerationMissing");
		if (replay != null && replay.missingReason() != null)
			return Messages.getString("CCPM.Reason.ReplayUnavailable") + ": " + replay.missingReason();
		if (taskPoint != null && !taskPoint.measurable())
			return Messages.getString("CCPM.Reason.ReplayUnavailable") + ": " + taskPoint.missingReason();
		if (fixed == null) return Messages.getString("CCPM.Reason.TaskMissing");
		if ("RED".equals(bufferStatus)) return Messages.getString("CCPM.Reason.BufferAttention");
		if ("AMBER".equals(bufferStatus)) return Messages.getString("CCPM.Reason.BufferConsumed");
		if (task.getEnd() > fixed.finish()) return Messages.getString("CCPM.Reason.ForecastLate");
		return null;
	}
}

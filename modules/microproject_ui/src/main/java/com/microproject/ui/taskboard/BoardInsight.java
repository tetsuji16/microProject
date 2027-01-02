/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.taskboard;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.microproject.model.task.DailyWorkPlanner;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.schedule.ccpm.CriticalChainDailyWorkService;
import com.microproject.schedule.ccpm.CriticalChainManagementSnapshot;
import com.microproject.schedule.ccpm.CriticalChainService;

/** What the CCPM analysis says about the cards, computed once for one state of the document. */
final class BoardInsight {
	/** The card order. It only changes what the board shows. */
	enum Order { MANUAL, RECOMMENDED, BUFFER }

	enum BufferKind { PROJECT, FEEDING }

	record CardBuffer(BufferKind kind, long remainingMillis) { }

	private static final BoardInsight NONE = new BoardInsight();

	private final Map<Long, List<CriticalChainDailyWorkService.Reason>> blocks = new HashMap<>();
	private final Map<Long, CardBuffer> buffers = new HashMap<>();
	private final Map<Long, Integer> recommended = new HashMap<>();
	private final Map<Long, Integer> consumption = new HashMap<>();

	private BoardInsight() { }

	/**
	 * What the analysis was computed from. The document revision alone is not enough: the status date, the CCPM
	 * settings, an applied or undone plan and restored dates can change without a new revision.
	 */
	record Stamp(long revision, long asOf, Object baseline, List<Object> settings, long tasks) {
		static Stamp of(Project project) {
			var service = new CriticalChainService();
			var settings = service.findSettings(project);
			long tasks = 1L;
			for (Task task : project.getTaskList()) {
				for (long value : new long[] { task.getUniqueId(), task.getStart(), task.getEnd(), task.getRawDuration(),
						Double.doubleToLongBits(task.getPercentComplete()), task.getPriority(), task.getActualStart(),
						task.getActualFinish(), task.getConstraintDate() })
					tasks = 31L * tasks + value;
			}
			return new Stamp(project.getMutationState().revision(),
					project.isStatusDateSet() ? project.getStatusDate() : project.context().today(),
					service.findBaseline(project),
					settings == null ? List.of() : List.of(settings.isEnabled(), settings.getBufferFraction(),
							settings.getLevelingOrder(), settings.isOnlyWithinAvailableSlack(), settings.isAllowTaskSplits(),
							settings.isLevelAssignments(), settings.isIncludeProposedResources(),
							settings.isLevelManuallyScheduledTasks(), settings.getSensitivity()),
					tasks);
		}
	}

	static BoardInsight capture(Project project) {
		try {
			return read(project);
		} catch (IllegalArgumentException | IllegalStateException unavailable) {
			// Incomplete input must still leave a usable board.
			return NONE;
		}
	}

	private static BoardInsight read(Project project) {
		var management = CriticalChainManagementSnapshot.current(project);
		if (management == null)
			management = CriticalChainManagementSnapshot.capture(project, new CriticalChainService());
		var daily = CriticalChainDailyWorkService.capture(project, management);
		BoardInsight insight = new BoardInsight();
		var summary = management.summary();
		var ends = new HashMap<Long, Long>();
		for (Task task : project.getTaskList()) ends.put(task.getUniqueId(), task.getEnd());
		var candidates = new EnumMap<CriticalChainDailyWorkService.Group, List<DailyWorkPlanner.Candidate>>(
				CriticalChainDailyWorkService.Group.class);
		// Startable work first, then blocked, then finished; the shared CCPM order within each.
		var rows = daily.rows().stream().sorted(Comparator.comparing(
				(CriticalChainDailyWorkService.Row row) -> row.state().group())).toList();
		for (var row : rows) {
			insight.recommended.put(row.taskId(), insight.recommended.size());
			if (row.state() == CriticalChainDailyWorkService.State.DONE) continue;
			var reasons = row.reasons().stream().filter(CriticalChainDailyWorkService.Reason::blocks).toList();
			if (!reasons.isEmpty()) insight.blocks.put(row.taskId(), reasons);
			if (!summary.applied()) continue;
			var facts = management.row(row.taskId());
			Long planned = null;
			Long remaining = null;
			BufferKind kind = null;
			if (facts.criticalChain()) {
				planned = summary.bufferPlannedMillis();
				remaining = summary.bufferRemainingMillis();
				kind = BufferKind.PROJECT;
			} else if (facts.mergeBufferMillis() != null) {
				planned = facts.mergeBufferMillis();
				remaining = facts.mergeBufferRemainingMillis();
				kind = BufferKind.FEEDING;
			}
			double percent = 0D;
			if (planned != null && planned > 0L && remaining != null) {
				insight.buffers.put(row.taskId(), new CardBuffer(kind, remaining));
				percent = 100D * (planned - remaining) / planned;
			}
			long end = ends.getOrDefault(row.taskId(), 0L);
			LocalDate due = end <= 0L ? null : Instant.ofEpochMilli(end).atZone(ZoneOffset.UTC).toLocalDate();
			// The planner breaks ties by the text of the ID, so pad it to sort as a number.
			candidates.computeIfAbsent(row.state().group(), unused -> new ArrayList<>()).add(new DailyWorkPlanner.Candidate(String.format("%019d", row.taskId()), "",
					DailyWorkPlanner.State.READY, null, due, percent));
		}
		if (!insight.buffers.isEmpty()) {
			for (var group : candidates.values())
				for (var candidate : DailyWorkPlanner.byPriority(group))
					insight.consumption.put(Long.parseLong(candidate.id()), insight.consumption.size());
			for (var row : rows)
				if (row.state() == CriticalChainDailyWorkService.State.DONE)
					insight.consumption.put(row.taskId(), insight.consumption.size());
		}
		return insight;
	}

	List<CriticalChainDailyWorkService.Reason> blocks(long taskId) {
		return blocks.getOrDefault(taskId, List.of());
	}

	CardBuffer buffer(long taskId) {
		return buffers.get(taskId);
	}

	/** Consumption order needs an applied plan with buffers. */
	boolean hasBuffers() {
		return !buffers.isEmpty();
	}

	List<Task> sort(List<Task> tasks, Order order) {
		Map<Long, Integer> ranks = order == Order.RECOMMENDED ? recommended : order == Order.BUFFER ? consumption : null;
		if (ranks == null) return tasks;
		// Tasks the analysis does not cover stay last, in project order.
		return tasks.stream().sorted(Comparator.comparingInt(
				(Task task) -> ranks.getOrDefault(task.getUniqueId(), Integer.MAX_VALUE))).toList();
	}
}

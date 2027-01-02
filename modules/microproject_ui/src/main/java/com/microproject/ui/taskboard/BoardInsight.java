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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.microproject.model.task.DailyWorkPlanner;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.schedule.ccpm.CriticalChainDailyWorkService;
import com.microproject.schedule.ccpm.CriticalChainManagementSnapshot;
import com.microproject.schedule.ccpm.CriticalChainService;

/** What the CCPM analysis says about the cards, computed once for one refresh of the board. */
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
		var candidates = new ArrayList<DailyWorkPlanner.Candidate>();
		for (var row : daily.rows()) {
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
			candidates.add(new DailyWorkPlanner.Candidate(String.format("%019d", row.taskId()), "",
					DailyWorkPlanner.State.READY, null, due, percent));
		}
		if (!insight.buffers.isEmpty())
			for (var candidate : DailyWorkPlanner.byPriority(candidates))
				insight.consumption.put(Long.parseLong(candidate.id()), insight.consumption.size());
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
		// Finished tasks have no rank in the buffer order; they stay last, in project order.
		return tasks.stream().sorted(Comparator.comparingInt(
				(Task task) -> ranks.getOrDefault(task.getUniqueId(), Integer.MAX_VALUE))).toList();
	}
}

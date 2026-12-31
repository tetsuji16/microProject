/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.microproject.schedule.ccpm.CriticalChainService.Baseline;
import com.microproject.schedule.ccpm.PlanGenerations;
import com.microproject.schedule.ccpm.PlanGenerations.Activity;
import com.microproject.schedule.ccpm.PlanGenerations.Link;
import com.microproject.schedule.ccpm.PlanGenerations.Plan;

/** Only the active plan follows the UIDs exported to content.xml. Archived IDs are local to their generation. */
final class MpoPlanIdentities {
	private MpoPlanIdentities() { }

	static PlanGenerations forExport(PlanGenerations value, Map<Long, Long> tasks,
			Map<Long, Long> resources) throws IOException {
		Plan source = value.active();
		Map<Long, Activity> activities = new LinkedHashMap<>();
		for (Activity task : source.activities().values()) {
			long id = tasks.getOrDefault(task.id(), task.id());
			List<Link> links = task.dependencies().stream().map(link -> new Link(
				tasks.getOrDefault(link.predecessor(), link.predecessor()), link.type(), link.lag())).toList();
			var exported = new Activity(id, task.name(), task.start(), task.finish(), task.durationMillis(),
				task.constraintType(), task.constraintDate(), task.slack(), task.calendar(),
				links, mapped(task.resourcePredecessors(), tasks));
			if (activities.put(id, exported) != null)
				throw new IOException("Conflicting task IDs in active CCPM generation");
		}
		Baseline old = source.baseline();
		var baseline = new Baseline(old.projectFinishMillis(), old.projectBufferMillis(), old.bufferFraction(),
			mapped(old.criticalTaskIds(), tasks), mappedKeys(old.feedingTaskStartMillis(), tasks),
			mappedKeys(old.feedingBufferMillis(), tasks), old.allResources(), mapped(old.resourceIds(), resources)).withObservationId(old.id());
		return new PlanGenerations(new Plan(source.id(), baseline, source.calendar(), activities,
			source.priorObservations()), value.archived());
	}

	private static List<Long> mapped(List<Long> values, Map<Long, Long> ids) {
		return values.stream().map(id -> ids.getOrDefault(id, id)).toList();
	}

	private static Map<Long, Long> mappedKeys(Map<Long, Long> values, Map<Long, Long> ids) throws IOException {
		Map<Long, Long> result = new LinkedHashMap<>();
		for (var entry : values.entrySet()) {
			Long id = entry.getKey();
			if (result.put(ids.getOrDefault(id, id), entry.getValue()) != null)
				throw new IOException("Conflicting feeding task IDs in active CCPM generation");
		}
		return result;
	}
}

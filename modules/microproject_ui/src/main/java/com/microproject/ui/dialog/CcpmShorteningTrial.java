/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import java.text.MessageFormat;
import java.text.ParsePosition;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationFormat;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.resource.Resource;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.DurationCompressionPlan;

/** One shortening trial for the typed choices. An invalid value is left out of the trial and reported. */
record CcpmShorteningTrial(CriticalChainService.CompressionProposal proposal, List<Row> rows, String invalid) {
	enum Reason { NONE, STARTED, MILESTONE, NOT_EDITABLE, FIXED_WORK }

	/** Durations are plain working milliseconds. */
	record Row(CriticalChainService.Movement movement, long original, long proposed, Reason reason) {
		Task task() { return movement.task(); }
		boolean editable() { return reason == Reason.NONE; }
		long takenOut() { return original - proposed; }
	}

	static CcpmShorteningTrial of(Project project, CriticalChainService service, List<Resource> scope,
			CriticalChainService.Settings settings, CcpmShorteningSection choices) {
		Map<Long, DurationCompressionPlan.Activity> activities = new HashMap<>();
		for (var activity : DurationCompressionPlan.captureActivities(project, null))
			activities.put(activity.id(), activity);
		choices.retain(project.getTaskList());

		String invalid = null;
		Double uniform = 0D;
		if (choices.mode() == CcpmShorteningSection.Mode.UNIFORM) {
			uniform = choices.uniformFraction();
			if (uniform == null) {
				invalid = CcpmLevelingPanel.text("shorten.invalidUniform");
				uniform = 0D;
			}
		}
		Double share = choices.shareFraction();
		if (share == null) {
			invalid = CcpmLevelingPanel.text("shorten.invalidShare");
			share = 0.5D;
		}
		Set<Long> excluded = new HashSet<>();
		choices.excluded.forEach(task -> excluded.add(task.getUniqueId()));
		Map<Long, Long> individual = new HashMap<>();
		if (choices.mode() == CcpmShorteningSection.Mode.PER_TASK)
			for (var entry : choices.typed.entrySet()) {
				Task task = entry.getKey();
				var activity = activities.get(task.getUniqueId());
				if (activity == null || reason(activity) != Reason.NONE || excluded.contains(task.getUniqueId())) continue;
				Long value = parse(project, entry.getValue());
				if (value != null && value.longValue() == activity.durationMillis()) continue;
				if (value == null || value <= 0L || value > activity.durationMillis())
					// The number only: this message stays on screen when names get masked later.
					invalid = MessageFormat.format(CcpmLevelingPanel.text("shorten.invalidDuration"),
						String.valueOf(task.getId()), entry.getValue());
				else individual.put(task.getUniqueId(), value);
			}

		var proposal = service.prepareCompression(project, scope, settings,
			new DurationCompressionPlan.Options(uniform, individual, excluded, share));
		List<Row> rows = new ArrayList<>(proposal.movements().size());
		for (var movement : proposal.movements()) {
			var activity = activities.get(movement.task().getUniqueId());
			long original = Duration.millis(movement.task().getDuration());
			Long proposed = proposal.durations().proposedDurations().get(movement.task().getUniqueId());
			rows.add(new Row(movement, original, proposed == null ? original : Math.min(original, proposed),
				activity == null ? Reason.NOT_EDITABLE : reason(activity)));
		}
		return new CcpmShorteningTrial(proposal, List.copyOf(rows), invalid);
	}

	private static Reason reason(DurationCompressionPlan.Activity activity) {
		if (activity.started()) return Reason.STARTED;
		if (activity.milestone()) return Reason.MILESTONE;
		if (!activity.editable()) return Reason.NOT_EDITABLE;
		return activity.fixedWork() ? Reason.FIXED_WORK : Reason.NONE;
	}

	long shortenedTasks() {
		return rows.stream().filter(row -> row.takenOut() > 0L).count();
	}

	long takenOut() {
		return rows.stream().mapToLong(Row::takenOut).sum();
	}

	/** The working time of a typed duration in the app's notation, or null. Elapsed time and percentages do not fit. */
	private static Long parse(Project project, String typed) {
		Object parsed = DurationFormat.getProjectInstance().parseObject(typed.strip(), new ParsePosition(0),
			project.getDurationDefaults());
		if (!(parsed instanceof Duration duration)) return null;
		long encoded = duration.getEncodedMillis();
		return Duration.isPercent(encoded) || Duration.isElapsed(encoded) ? null : Duration.millis(encoded);
	}

	static String format(Project project, long millis, int unit) {
		int type = unit == TimeUnit.NONE || unit == TimeUnit.PERCENT ? TimeUnit.DAYS : unit;
		return DurationFormat.getProjectInstance().format(new Duration(Duration.setAsTimeUnit(millis, type)),
			project.getDurationDefaults());
	}
}

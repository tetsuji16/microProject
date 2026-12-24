/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.time.LocalDateTime;
import java.util.Objects;

import org.mpxj.Duration;
import org.mpxj.ProjectFile;
import org.mpxj.Task;
import org.mpxj.TimeUnit;

/** Recreate the Project summary from the current outline, excluding nested subtotals. */
record MppSummary(String name, LocalDateTime created) {
	void restore(ProjectFile data) {
		if (data.getTaskByUniqueID(0) != null || data.getTasks().isEmpty()) return;
		var roots = data.getChildTasks().stream().filter(t -> !t.getNull()).toList();
		if (roots.isEmpty() || data.getDefaultCalendar() == null) return;
		var start = roots.stream().map(Task::getStart).filter(Objects::nonNull).min(LocalDateTime::compareTo).orElse(null);
		var finish = roots.stream().map(Task::getFinish).filter(Objects::nonNull).max(LocalDateTime::compareTo).orElse(null);
		if (start == null || finish == null || finish.isBefore(start)) return;
		var summary = data.addTask();
		summary.setID(0);
		summary.setUniqueID(0);
		summary.setOutlineLevel(0);
		summary.setName(name);
		summary.setCreateDate(created);
		summary.setSummary(true);
		summary.setStart(start);
		summary.setFinish(finish);
		var span = data.getDefaultCalendar().getWork(start, finish, TimeUnit.DAYS);
		summary.setDuration(span);
		double work = 0, actual = 0, remaining = 0, cost = 0, actualCost = 0, remainingCost = 0;
		double duration = 0, completed = 0;
		for (var task : roots) {
			work += hours(task.getWork(), data);
			actual += hours(task.getActualWork(), data);
			remaining += hours(task.getRemainingWork(), data);
			cost += number(task.getCost());
			actualCost += number(task.getActualCost());
			remainingCost += number(task.getRemainingCost());
			double weight = hours(task.getDuration(), data);
			duration += weight;
			completed += weight * number(task.getPercentageComplete());
		}
		summary.setWork(Duration.getInstance(work, TimeUnit.HOURS));
		summary.setActualWork(Duration.getInstance(actual, TimeUnit.HOURS));
		summary.setRemainingWork(Duration.getInstance(remaining, TimeUnit.HOURS));
		summary.setCost(cost);
		summary.setActualCost(actualCost);
		summary.setRemainingCost(remainingCost);
		double percent = duration == 0 ? 0 : completed / duration;
		summary.setPercentageComplete(Math.round(percent));
		summary.setPercentageWorkComplete(work == 0 ? 0 : Math.round(actual * 100 / work));
		summary.setActualDuration(Duration.getInstance(span.getDuration() * percent / 100, span.getUnits()));
		summary.setRemainingDuration(Duration.getInstance(span.getDuration() * (100 - percent) / 100, span.getUnits()));
		summary.setActualStart(roots.stream().map(Task::getActualStart).filter(Objects::nonNull)
			.min(LocalDateTime::compareTo).orElse(null));
		if (roots.stream().allMatch(t -> t.getActualFinish() != null)) {
			summary.setActualFinish(roots.stream().map(Task::getActualFinish).max(LocalDateTime::compareTo).orElse(null));
		}
		data.updateStructure();
	}

	private static double number(Number value) {
		return value == null ? 0 : value.doubleValue();
	}

	private static double hours(Duration value, ProjectFile data) {
		return value == null ? 0 : value.convertUnits(TimeUnit.HOURS, data.getProjectProperties()).getDuration();
	}
}

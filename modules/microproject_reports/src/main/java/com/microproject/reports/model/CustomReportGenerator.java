// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.reports.model;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;

import com.microproject.field.Field;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Task;

/** Builds the table, printable rows and totals from the same ordered selection. */
public final class CustomReportGenerator {
	private CustomReportGenerator() { }

	public record Result(ReportModel model, double totalCost, long totalWork) { }

	public static Result generate(String title, String projectName, List<Field> selected, List<Task> tasks,
			String groupColumn, Function<Task, String> groupValue, BiFunction<Field, Task, String> text) {
		List<Field> columns = new ArrayList<>();
		boolean grouped = groupColumn != null;
		if (grouped) {
			Field field = new Field();
			field.setName(groupColumn);
			columns.add(field);
		}
		columns.addAll(selected);
		List<List<Object>> rows = new ArrayList<>();
		List<Object> keys = new ArrayList<>();
		for (Task task : tasks) {
			String key = grouped ? groupValue.apply(task) : null;
			List<Object> row = new ArrayList<>(columns.size());
			if (grouped) row.add(key);
			for (Field field : selected) row.add(text.apply(field, task));
			rows.add(row);
			keys.add(key);
		}

		TaskAggregation aggregation = aggregateTasks(tasks);
		double cost = aggregation.summaryOwnFixedCost();
		long work = 0L;
		for (Task task : aggregation.tasks()) {
			if (task instanceof NormalTask normal) {
				cost += normal.getCost(null);
				work += normal.getWork(null);
			}
		}
		int[] widths = columns.stream().mapToInt(field -> Math.max(60, field.getColumnWidth())).toArray();
		return new Result(new ReportModel(title, columns, rows, widths, grouped ? 0 : -1, keys,
				projectName, false, false, false), cost, work);
	}

	public static TaskAggregation aggregateTasks(List<? extends Task> visibleTasks) {
		List<Task> included = new ArrayList<>(visibleTasks.size());
		java.util.Set<Task> visible = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		visible.addAll(visibleTasks);
		double summaryOwnFixedCost = 0D;
		for (Task task : visibleTasks) {
			if (task instanceof NormalTask normal && task.isSummary()
					&& !normal.hasRealAssignments() && hasVisibleDescendant(task, visible)) {
				summaryOwnFixedCost += normal.getFixedCost(null);
			} else {
				included.add(task);
			}
		}
		return new TaskAggregation(List.copyOf(included), summaryOwnFixedCost);
	}

	private static boolean hasVisibleDescendant(Task summary, java.util.Set<Task> visibleTasks) {
		for (Task candidate : visibleTasks) {
			for (Task parent = candidate.getWbsParentTask(); parent != null; parent = parent.getWbsParentTask())
				if (parent == summary) return true;
		}
		return false;
	}

	public record TaskAggregation(List<Task> tasks, double summaryOwnFixedCost) { }
}

/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport.review;

import java.util.Calendar;
import java.util.List;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.DateTime;

/**
 * The one project of the screen review. It holds what makes screens look rough: long names, Japanese next to
 * English, tasks of one day, tasks that overlap, and a resource with too much work.
 */
public record ReviewProject(Project project, DataFactoryUndoController undo, List<NormalTask> tasks, List<ResourceImpl> resources) {
	private record Row(String name, double days, int resource, int after) {
	}

	private static final List<Row> ROWS = List.of(
		new Row("要件の整理と確認", 1, 0, -1),
		new Row("Development of the import and export functions for older files", 5, 1, 0),
		new Row("基本設計", 1, 0, 0),
		new Row("画面と帳票の詳細設計およびレビュー指摘への対応（第 2 版）", 8, 2, 2),
		new Row("Kick-off", 0, -1, -1),
		new Row("結合テスト", 1, 1, 1),
		new Row("System test", 3, 1, 1),
		new Row("利用者向けの説明資料を作る", 2, 2, 3),
		new Row("Release", 0, -1, 7));

	/** Creates the project; call it on the event dispatch thread. */
	public static ReviewProject create() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("screen-review", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setName("新しい販売管理システムの導入 Phase 1");
		project.setForward(true);
		project.setStartDate(DateTime.calendarInstance(2026, Calendar.JANUARY, 5).getTimeInMillis());
		List<ResourceImpl> resources = List.of("佐藤", "Engineering team (external)", "設計と品質管理の担当グループ").stream().map(name -> {
			ResourceImpl resource = (ResourceImpl) pool.createScriptedResource();
			resource.setName(name);
			return resource;
		}).toList();
		List<NormalTask> tasks = new java.util.ArrayList<>();
		for (Row row : ROWS) {
			NormalTask task = (NormalTask) project.createScriptedTask();
			task.setName(row.name());
			task.setDuration((long) (row.days() * CalendarOption.getInstance().getMillisPerDay()));
			if (row.resource() >= 0)
				AssignmentService.getInstance().newAssignment(task, resources.get(row.resource()), 1D, 0L, project, false);
			if (row.after() >= 0) link(tasks.get(row.after()), task);
			task.setDisplayOnTimeline(true);
			tasks.add(task);
		}
		tasks.get(0).setPercentComplete(1);
		tasks.get(1).setPercentComplete(0.4);
		project.recalculate();
		project.setStatusDate(DateTime.calendarInstance(2026, Calendar.JANUARY, 9).getTimeInMillis());
		return new ReviewProject(project, undo, List.copyOf(tasks), resources);
	}

	private static void link(NormalTask before, NormalTask after) {
		try {
			DependencyService.getInstance().newDependency(before, after, DependencyType.FS, 0L, ReviewProject.class);
		} catch (com.microproject.association.InvalidAssociationException failure) {
			throw new IllegalStateException(failure);
		}
	}
}

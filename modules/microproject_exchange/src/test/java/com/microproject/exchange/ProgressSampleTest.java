/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.testsupport.OpenedProjectContext;

class ProgressSampleTest {
	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void progressCasesSurviveOpenAndResave() throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(Path.of("..", "..", "samples", "進捗確認 境界値と予定差.mpo").toAbsolutePath().toString());
		reader.importFile();
		Project project = opened.open(reader.getProject());
		checkCases(project);

		var out = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, out));
		var second = new MpoFileImporter();
		second.setProjectFactory(ProjectFactory.getInstance());
		checkCases(opened.open(second.loadProject(new ByteArrayInputStream(out.toByteArray()))));
	}

	private static void checkCases(Project project) {
		long status = project.getStatusDate();
		assertEquals(Instant.parse("2026-10-16T17:00:00Z"), Instant.ofEpochMilli(status));
		assertEquals(20, project.getTaskList().size());
		checkProgress(project, "要件確認", 0);
		checkProgress(project, "仕様書作成", 1);
		checkProgress(project, "画面設計", 10);
		checkProgress(project, "データ設計", 33);
		checkProgress(project, "単体テスト", 67);
		checkProgress(project, "操作説明書", 90);
		checkProgress(project, "環境構築", 100);
		assertTrue(task(project, "要件確認").getEnd() < status);
		assertTrue(checkProgress(project, "移行準備", 99).getEnd() < status);
		Task waiting = checkProgress(project, "着手待ち", 0);
		assertTrue(waiting.getStart() < status && status < waiting.getEnd());
		assertTrue(checkProgress(project, "次期作業", 0).getStart() > status);

		// Five of ten working days have elapsed for all three tasks.
		for (Task t : new Task[] {checkProgress(project, "機能設計", 25),
				checkProgress(project, "実装", 50), checkProgress(project, "結合テスト", 75)}) {
			assertEquals(Instant.parse("2026-10-12T08:00:00Z"), Instant.ofEpochMilli(t.getStart()));
			assertEquals(Instant.parse("2026-10-23T17:00:00Z"), Instant.ofEpochMilli(t.getEnd()));
		}
		for (Task gate : new Task[] {checkProgress(project, "設計承認", 100), checkProgress(project, "出荷判定", 0)}) {
			assertTrue(gate.isMilestone(), gate.getName());
			assertEquals(gate.getStart(), gate.getEnd());
		}
		Task parent = task(project, "受入工程");
		assertSame(parent, checkProgress(project, "受入準備", 100).getWbsParentTask());
		assertSame(parent, checkProgress(project, "受入実施", 50).getWbsParentTask());
		assertEquals(0.75D, parent.getPercentComplete(), 0.00001D);
	}

	private static Task checkProgress(Project project, String name, int percent) {
		Task task = task(project, name);
		assertEquals(percent / 100D, task.getPercentComplete(), 0.00001D, name);
		assertEquals(percent > 0, task.getActualStart() != 0, name);
		assertEquals(percent == 100, task.getActualFinish() != 0, name);
		return task;
	}

	private static Task task(Project project, String name) {
		return project.getTaskList().stream().filter(t -> name.equals(t.getName())).findFirst().orElseThrow();
	}
}

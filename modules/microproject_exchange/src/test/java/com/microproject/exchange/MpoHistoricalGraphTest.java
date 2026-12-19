// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.exchange;

import static com.microproject.schedule.ccpm.CriticalChainService.ChainEdge.Kind.DEPENDENCY;
import static com.microproject.schedule.ccpm.CriticalChainService.ChainEdge.Kind.RESOURCE_CONSTRAINT;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.configuration.Configuration;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.CriticalChainService.ChainEdge;

/** A second process must not need cached state (or a manual recalculation) to reconstruct the plan. */
class MpoHistoricalGraphTest {
	@Test
	void historicalScheduleAndTypedEdgesSurviveFreshProcess(@TempDir Path dir) throws Exception {
		Path original = dir.resolve("source.mpo");
		try (var in = getClass().getResourceAsStream("legacy/ccpm-sample-english-before-2090.mpo")) {
			assertNotNull(in);
			Files.copy(in, original);
		}
		byte[] source = Files.readAllBytes(original);
		assertEquals("b6c88bcadcb98660493f188e81f471b449b3393ba8983197c396d86724aaf862", MpoFileImporter.sha256(source));
		Path saved = dir.resolve("new.mpo");
		Project project = open(original);
		try {
			check(project);
			var writer = new MpoFileImporter();
			writer.setProject(project);
			writer.setFileName(saved.toString());
			writer.exportFile();
			assertTrue(writer.confirmSavedState());
		} finally {
			project.dispose();
		}
		assertArrayEquals(source, Files.readAllBytes(original));
		byte[] current = Files.readAllBytes(saved);
		Path log = dir.resolve("reopen.log");
		String binary = java.io.File.separatorChar == '\\' ? "java.exe" : "java";
		var worker = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", binary).toString(),
			"-Djava.awt.headless=true", "-Dfile.encoding=UTF-8", "-Duser.timezone=" + java.util.TimeZone.getDefault().getID(),
			"-Djava.util.prefs.userRoot=" + dir.resolve("prefs"), "-cp", System.getProperty("java.class.path"),
			MpoHistoricalGraphTest.class.getName(), saved.toString()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
		try {
			assertTrue(worker.waitFor(90, TimeUnit.SECONDS), "fresh process timed out");
			if (worker.exitValue() != 0) fail(Files.readString(log));
		} finally {
			if (worker.isAlive()) worker.destroyForcibly();
		}
		assertArrayEquals(current, Files.readAllBytes(saved));
	}

	private static Project open(Path path) throws Exception {
		var reader = new MpoFileImporter();
		reader.setFileName(path.toString());
		reader.setProjectFactory(ProjectFactory.createInstance());
		reader.importFile();
		return reader.getProject();
	}

	public static void main(String[] args) throws Exception {
		Project reopened = open(Path.of(args[0]));
		try {
			check(reopened);
			reopened.recalculate();
			check(reopened);
			reopened.recalculate();
			check(reopened);
		} finally {
			reopened.dispose();
		}
	}

	private static void check(Project project) {
		MpoLegacyPathCompatibilityTest.assertHistoricalRows(project);
		var analysis = new CriticalChainService().analysis(project);
		assertEquals(List.of(18L, 85L, 19L, 20L, 21L, 22L, 23L), analysis.criticalTaskIds());
		var edges = Set.of(new ChainEdge(19, 20, DEPENDENCY), new ChainEdge(20, 21, DEPENDENCY),
			new ChainEdge(21, 22, DEPENDENCY), new ChainEdge(22, 23, DEPENDENCY),
			new ChainEdge(18, 85, RESOURCE_CONSTRAINT), new ChainEdge(19, 20, RESOURCE_CONSTRAINT),
			new ChainEdge(20, 21, RESOURCE_CONSTRAINT), new ChainEdge(19, 22, RESOURCE_CONSTRAINT));
		assertEquals(edges.size(), analysis.graphEdges().size());
		assertEquals(edges, Set.copyOf(analysis.graphEdges()));
	}

	@Test
	void protectOnlyHistoricalSchedulesAndRefuseStaleCopies(@TempDir Path dir) throws Exception {
		Path original = dir.resolve("original.mpo");
		try (var in = getClass().getResourceAsStream("legacy/ccpm-sample-english-before-2090.mpo")) {
			assertNotNull(in);
			Files.copy(in, original);
		}
		Project project = open(original);
		try {
			var historical = (NormalTask) project.findByUniqueId(21L);
			var duration = Configuration.getFieldFromId("Field.duration");
			var name = Configuration.getFieldFromId("Field.name");
			assertTrue(duration.isReadOnly(historical, null));
			assertFalse(name.isReadOnly(historical, null));
			assertFalse(Configuration.getFieldFromId("Field.notes").isReadOnly(historical, null));
			assertFalse(historical.isAssignable());
			var row = (com.microproject.model.assignment.Assignment) historical.getAssignments().getFirst();
			var progress = historical.getPercentComplete();
			assertThrows(IllegalStateException.class, () -> historical.setPercentComplete(0.5));
			assertEquals(progress, historical.getPercentComplete());
			assertThrows(IllegalStateException.class, () -> historical.setDuration(3_600_000L));
			assertThrows(IllegalStateException.class, () -> historical.setEnd(historical.getStart()));
			assertThrows(IllegalStateException.class, () -> historical.removeAssignment(row));
			assertThrows(com.microproject.field.FieldParseException.class, () -> historical.setResourceNames(""));
			assertFalse(com.microproject.model.task.TaskSheetScheduleWorkflow.apply(historical, "Field.start", 0L));
			com.microproject.model.assignment.AssignmentService.getInstance().remove(row, this, true);
			MpoLegacyPathCompatibilityTest.assertHistoricalRows(project);
			name.setText(historical, "Safe rename", null);
			var added = project.createScriptedTask();
			added.setName("Independent");
			assertFalse(duration.isReadOnly(added, null));
			added.setDuration(7_200_000L);
			project.recalculate();
			MpoLegacyPathCompatibilityTest.assertHistoricalRows(project);

			var writer = new MpoFileImporter();
			writer.setProject(project);
			Path copy = dir.resolve("copy.mpo");
			writer.setFileName(copy.toString());
			writer.exportFile();
			assertTrue(writer.confirmSavedState());
			Project reopened = open(copy);
			try {
				assertEquals("Safe rename", reopened.findByUniqueId(21L).getName());
				var fresh = reopened.getTaskList().stream().filter(t -> "Independent".equals(t.getName())).findFirst().orElseThrow();
				assertFalse(duration.isReadOnly(fresh, null));
				MpoLegacyPathCompatibilityTest.assertHistoricalRows(reopened);
			} finally {
				reopened.dispose();
			}

			// A low-level mutation bypassing field protection must not replace the last valid file.
			byte[] before = Files.readAllBytes(copy);
			Object backup = historical.backupDetail();
			historical.setRawDuration(3_600_000L);
			var failure = assertThrows(java.io.IOException.class, writer::exportFile);
			assertEquals(com.microproject.i18n.Messages.getString("HistoricalFlat.protectedSchedule"), failure.getMessage());
			assertArrayEquals(before, Files.readAllBytes(copy));
			historical.restoreDetail(this, backup, true);
			MpoLegacyPathCompatibilityTest.assertHistoricalRows(project);
		} finally {
			project.dispose();
		}
	}
}

/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import org.mpxj.mpp.MPPReader;

import com.microproject.exchange.mpx.MspImporter;

class Mpp14CorpusTest {
	@TestFactory
	List<DynamicTest> editAndReopenProject2019Corpus(@TempDir Path dir) throws Exception {
		try (var files = Files.list(Path.of("testdata/mpxj/project2019"))) {
			var fixtures = files.filter(path -> path.toString().endsWith(".mpp")).sorted().toList();
			assertEquals(21, fixtures.size());
			return fixtures.stream().map(path -> DynamicTest.dynamicTest(path.getFileName().toString(),
				() -> roundTrip(path, dir.resolve(path.getFileName())))).toList();
		}
	}

	private void roundTrip(Path path, Path output) throws Exception {
		var before = new MPPReader().read(path.toFile());
		var model = new MspImporter().importProject(path.toAbsolutePath().toString(), (v, l) -> {});
		var edited = before.getTasks().stream().filter(t -> t.getUniqueID() > 0 && t.getName() != null).findFirst().orElse(null);
		if (edited != null) {
			model.findByUniqueId(edited.getUniqueID()).setName("変更済み " + edited.getName());
		}

		new Mpp14Writer().write(Mpp14Export.snapshot(model), output.toFile());
		var after = new MPPReader().read(output.toFile());
		assertTrue(after.getIgnoredErrors().isEmpty());
		assertEquals(before.getTasks().stream().filter(t -> t.getUniqueID() > 0 && !t.getNull()).count(),
			after.getTasks().stream().filter(t -> t.getUniqueID() > 0 && !t.getNull()).count(), () -> before.getTasks() + " -> " + after.getTasks());
		for (var task : before.getTasks()) {
			if (task.getUniqueID() <= 0 || task.getNull()) continue;
			var other = after.getTaskByUniqueID(task.getUniqueID());
			assertNotNull(other, "task " + task.getUniqueID());
			assertEquals(task == edited ? "変更済み " + task.getName() : task.getName(), other.getName());
			assertEquals(task.getStart(), other.getStart(), "start " + task.getUniqueID());
			assertEquals(task.getFinish(), other.getFinish(), "finish " + task.getUniqueID());
			for (int i = 1; i <= 30; i++) {
				assertEquals(task.getText(i), other.getText(i), "text " + i);
				if (i <= 20) {
					assertEquals(task.getFlag(i), other.getFlag(i), "flag " + i);
					assertEquals(task.getNumber(i), other.getNumber(i), "number " + i);
				}
				if (i <= 10) {
					assertEquals(task.getStart(i), other.getStart(i), "start " + i);
					assertEquals(task.getFinish(i), other.getFinish(i), "finish " + i);
					assertEquals(task.getCost(i), other.getCost(i), "cost " + i);
					assertEquals(task.getDate(i), other.getDate(i), "date " + i);
					assertEquals(task.getDuration(i), other.getDuration(i), "duration " + i);
				}
			}
			assertEquals(task.getPercentageComplete(), other.getPercentageComplete());
		}
		assertEquals(before.getResourceAssignments().size(), after.getResourceAssignments().size(), "assignment count");
		for (var r : before.getResources()) {
			if (r.getUniqueID() <= 0) continue;
			var copy = after.getResourceByUniqueID(r.getUniqueID());
			assertNotNull(copy, "resource " + r.getUniqueID());
			assertEquals(r.getName(), copy.getName());
			for (int i = 1; i <= 30; i++) {
				assertEquals(r.getText(i), copy.getText(i), "resource text " + i);
				if (i <= 20) {
					assertEquals(r.getFlag(i), copy.getFlag(i), "resource flag " + i);
					assertEquals(r.getNumber(i), copy.getNumber(i), "resource number " + i);
				}
			}
		}
		for (var a : before.getResourceAssignments()) {
			if (a.getResourceUniqueID() == null || a.getResourceUniqueID() <= 0) continue;
			var copy = after.getTaskByUniqueID(a.getTaskUniqueID()).getResourceAssignments().stream()
				.filter(b -> Objects.equals(a.getResourceUniqueID(), b.getResourceUniqueID())).findFirst().orElseThrow();
			for (int i = 1; i <= 30; i++) {
				assertEquals(a.getText(i), copy.getText(i), "assignment text " + i);
				if (i <= 20) assertEquals(a.getFlag(i), copy.getFlag(i), "assignment flag " + i);
			}
		}
	}
}

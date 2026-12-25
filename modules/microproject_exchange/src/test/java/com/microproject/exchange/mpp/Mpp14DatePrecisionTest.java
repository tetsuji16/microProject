/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mpxj.mpp.MPPReader;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.mpx.converter.MpxDates;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.Project;

/** A calculated finish finer than the tenth of a minute that MPP14 stores can still be saved (#3339). */
class Mpp14DatePrecisionTest {
	private static final Path SOURCE = Path.of("testdata/mpxj/mpp9timephasedsegments.mpp");
	private static final LocalDateTime STORED = LocalDateTime.of(2011, 2, 25, 10, 17, 6);
	private static final long CALCULATED = MpxDates.toModelWallTime(LocalDateTime.of(2011, 2, 25, 10, 17, 8, 570_000_000));

	@Test
	void savesImportedRecalculatedAndLinkedProjects() throws Exception {
		Project project = load();
		assertEquals(STORED, savedFinish(project));

		project.recalculate();
		assertEquals(CALCULATED, project.findByUniqueId(16).getEnd());
		assertEquals(STORED, savedFinish(project));
		assertEquals(CALCULATED, project.findByUniqueId(16).getEnd(), "saving must not move the project");

		Project linked = load();
		var successor = linked.createScriptedTask();
		successor.setName("Successor");
		successor.setDuration(8L * 3_600_000L);
		DependencyService.getInstance().newDependency(linked.findByUniqueId(17), successor, DependencyType.FS, 0L, this);
		linked.recalculate();
		assertEquals(STORED, savedFinish(linked));
	}

	@Test
	void savesARecalculatedSplitProject() throws Exception {
		Project project = load();
		var task = (com.microproject.model.task.NormalTask) project.findByUniqueId(17);
		task.split(this, task.getStart() + 86_400_000L, task.getStart() + 2 * 86_400_000L);
		project.recalculate();
		var read = new MPPReader().read(new ByteArrayInputStream(write(project)));
		assertEquals(STORED, read.getTaskByUniqueID(16).getFinish());
		assertEquals(LocalDateTime.of(2011, 2, 21, 17, 0), read.getTaskByUniqueID(17).getFinish());
	}

	@Test
	void stillRefusesARealMismatchAndKeepsTheExistingFile(@TempDir Path directory) throws Exception {
		var data = Mpp14Export.snapshot(load());
		data.getTaskByUniqueID(16).setFinish(STORED.plusSeconds(1));
		Path output = directory.resolve("existing.mpp");
		byte[] existing = { 1, 2, 3 };
		Files.write(output, existing);
		assertThrows(IOException.class, () -> new Mpp14Writer().write(data, output.toFile()));
		assertArrayEquals(existing, Files.readAllBytes(output));
	}

	private static Project load() throws Exception {
		return new MspImporter().importProject(SOURCE.toAbsolutePath().toString(), (v, l) -> {});
	}

	private static byte[] write(Project project) throws Exception {
		var out = new ByteArrayOutputStream();
		new Mpp14Writer().write(Mpp14Export.snapshot(project), out);
		return out.toByteArray();
	}

	private static LocalDateTime savedFinish(Project project) throws Exception {
		return new MPPReader().read(new ByteArrayInputStream(write(project))).getTaskByUniqueID(16).getFinish();
	}
}

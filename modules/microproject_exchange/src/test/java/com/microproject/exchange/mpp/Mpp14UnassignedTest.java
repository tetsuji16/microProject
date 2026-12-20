/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mpxj.mpp.MPPReader;

class Mpp14UnassignedTest {
	@Test
	void explicitWorkEditOverridesImportedZeroWork() throws Exception {
		var file = Path.of("testdata/mpxj/project2019/task-links-project2019-mpp14.mpp");
		var model = new com.microproject.exchange.mpx.MspImporter()
			.importProject(file.toAbsolutePath().toString(), (v, label) -> {});
		var task = (com.microproject.model.task.NormalTask) model.findByUniqueId(1);
		var assignment = (com.microproject.model.assignment.Assignment) task.getAssignments().iterator().next();
		assignment.setWork(16L * 3600000L, null);
		var output = new java.io.ByteArrayOutputStream();
		new Mpp14Writer().write(Mpp14Export.snapshot(model), output);
		var result = new MPPReader().read(new java.io.ByteArrayInputStream(output.toByteArray()));
		assertEquals(16.0, result.getTaskByUniqueID(0).getWork().getDuration(), 0.001);
		assertEquals(16.0, result.getTaskByUniqueID(1).getWork().getDuration(), 0.001);
	}

	@Test
	void preservesAssignmentCountsAcrossLegacyImports(@TempDir Path directory) throws Exception {
		for (String version : new String[] { "2003", "2007" }) {
			String format = version.equals("2003") ? "8" : "12";
			Path source = Path.of("testdata/mpxj/project" + version + "/task-links-project" + version + "-mpp" + format + ".mpp");
			var original = new MPPReader().read(source.toFile());
			Path output = directory.resolve(version + ".mpp");
			Mpp14Export.export(source, output);
			var result = new MPPReader().read(output.toFile());
			assertEquals(original.getResourceAssignments().size(), result.getResourceAssignments().size(), version);
		}
	}
}

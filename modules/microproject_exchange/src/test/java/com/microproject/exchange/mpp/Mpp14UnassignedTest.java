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

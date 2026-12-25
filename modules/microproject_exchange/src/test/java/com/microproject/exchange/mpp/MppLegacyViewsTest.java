/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mpxj.TaskField;
import org.mpxj.mpp.MPPReader;

class MppLegacyViewsTest {
	@Test
	void convertsLegacyViewsAndTableColumns(@TempDir Path directory) throws Exception {
		for (String fixture : new String[] { "mpp9timephasedsegments.mpp", "project2007/task-links-project2007-mpp12.mpp" }) {
			Path input = Path.of("testdata/mpxj", fixture);
			var original = new MPPReader().read(input.toFile());
			Path output = directory.resolve(input.getFileName());
			Mpp14Export.export(input, output);
			var converted = new MPPReader().read(output.toFile());
			assertTrue(converted.getIgnoredErrors().isEmpty());
			assertEquals(original.getViews().stream().map(v -> v.getName()).toList(),
				converted.getViews().stream().map(v -> v.getName()).toList(), fixture);
			assertEquals(original.getTables().stream().map(t -> t.getName()).toList(),
				converted.getTables().stream().map(t -> t.getName()).toList(), fixture);
			for (int i = 0; i < original.getTables().size(); i++) {
				var expected = original.getTables().get(i).getColumns();
				var actual = converted.getTables().get(i).getColumns();
				// Legacy numeric Duration is the scheduled duration in MPP14.
				assertEquals(expected.stream().map(c -> c.getFieldType() == TaskField.DURATION
					? TaskField.SCHEDULED_DURATION : c.getFieldType()).toList(),
					actual.stream().map(c -> c.getFieldType()).toList(), fixture);
				assertEquals(expected.stream().map(c -> c.getWidth()).toList(),
					actual.stream().map(c -> c.getWidth()).toList(), fixture);
				assertEquals(expected.stream().map(c -> c.getTitle()).toList(),
					actual.stream().map(c -> c.getTitle()).toList(), fixture);
			}
		}
	}
}

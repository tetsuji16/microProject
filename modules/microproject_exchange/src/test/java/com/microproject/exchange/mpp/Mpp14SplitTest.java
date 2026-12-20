/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mpxj.mpp.MPPReader;

import com.microproject.exchange.mpx.MspImporter;

class Mpp14SplitTest {
	@Test
	void preservesContinuousWorkRangeFinishOnMppExport(@TempDir Path directory) throws Exception {
		Path source = Path.of("testdata/mpxj/mpp9timephasedsegments.mpp").toAbsolutePath();
		var raw = new MPPReader().read(source.toFile()).getTaskByUniqueID(8);
		assertEquals(LocalDateTime.of(2011, 2, 18, 17, 0), raw.getFinish());
		var project = new MspImporter().importProject(source.toString(), (v, l) -> {});
		project.findByUniqueId(8).setName("Edited");
		Path output = directory.resolve("copy.mpp");
		new Mpp14Writer().write(Mpp14Export.snapshot(project), output.toFile());
		var saved = new MPPReader().read(output.toFile()).getTaskByUniqueID(8);
		assertEquals("Edited", saved.getName());
		assertEquals(raw.getStart(), saved.getStart());
		assertEquals(raw.getFinish(), saved.getFinish());
		var task = project.findByUniqueId(8);
		var changedFinish = raw.getFinish().plusDays(1);
		task.setEnd(com.microproject.exchange.mpx.converter.MpxDates.toModelWallTime(changedFinish));
		assertEquals(changedFinish, Mpp14Export.snapshot(project).getTaskByUniqueID(8).getFinish());
	}
}

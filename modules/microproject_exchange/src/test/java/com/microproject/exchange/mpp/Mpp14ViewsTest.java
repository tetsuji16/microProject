/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;

import org.apache.poi.poifs.filesystem.DirectoryNode;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.junit.jupiter.api.Test;
import org.mpxj.ProjectFile;
import org.mpxj.mpp.GanttChartView;
import org.mpxj.mpp.MPPReader;

import com.microproject.exchange.mpx.MspImporter;

class Mpp14ViewsTest {
	@Test
	void preservesViewsAndGanttFormattingButExcludesVbaAndCommands() throws Exception {
		var path = Path.of("testdata/mpxj/project2019/task-links-project2019-mpp14.mpp");
		var original = new MPPReader().read(path.toFile());
		var model = new MspImporter().importProject(path.toAbsolutePath().toString(), (p, label) -> {});
		model.findByUniqueId(1).setName("変更済み");
		var bytes = new ByteArrayOutputStream();
		new Mpp14Writer().write(Mpp14Export.snapshot(model), bytes);
		var read = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray()));
		assertEquals("変更済み", read.getTaskByUniqueID(1).getName());
		assertEquals(3, read.getViews().size());
		assertEquals(original.getViews().stream().map(v -> v.getName()).toList(),
			read.getViews().stream().map(v -> v.getName()).toList());
		assertEquals(original.getTables().size(), read.getTables().size());
		var expected = gantt(original);
		var actual = gantt(read);
		assertEquals(expected.getGanttBarHeight(), actual.getGanttBarHeight());
		assertEquals(expected.getTimescaleSize(), actual.getTimescaleSize());
		assertEquals(expected.getShowBarSplits(), actual.getShowBarSplits());
		assertEquals(expected.getBarStyles().length, actual.getBarStyles().length);
		assertEquals(expected.getTableWidth(), actual.getTableWidth());
		var font = expected.getSummaryTasksFontStyle();
		var savedFont = actual.getSummaryTasksFontStyle();
		assertEquals(font.getBold(), savedFont.getBold());
		assertEquals(font.getFontBase().getName(), savedFont.getFontBase().getName());
		assertEquals(font.getFontBase().getSize(), savedFont.getFontBase().getSize());
		try (var source = new POIFSFileSystem(path.toFile(), true);
				var output = new POIFSFileSystem(new ByteArrayInputStream(bytes.toByteArray()))) {
			var inputViews = (DirectoryNode) source.getRoot().getEntry("   214");
			var outputViews = (DirectoryNode) output.getRoot().getEntry("   214");
			assertTrue(inputViews.hasEntry("CVba"));
			assertFalse(outputViews.hasEntry("CVba"));
			assertFalse(outputViews.hasEntry("CCommandBar"));
			for (String table : java.util.List.of("CV_iew", "CTable", "CGrouping", "CFilter")) {
				for (String stream : java.util.List.of("FixedMeta", "FixedData", "VarMeta", "Var2Data")) {
					try (var before = ((DirectoryNode) inputViews.getEntry(table)).createDocumentInputStream(stream);
							var after = ((DirectoryNode) outputViews.getEntry(table)).createDocumentInputStream(stream)) {
						assertArrayEquals(before.readAllBytes(), after.readAllBytes(), table + "/" + stream);
					}
				}
			}
		}
	}

	@Test
	void viewsSurviveNativeReloadAndInvalidLengthsAreRejected() throws Exception {
		var path = Path.of("testdata/mpxj/project2019/task-links-project2019-mpp14.mpp");
		var model = new MspImporter().importProject(path.toAbsolutePath().toString(), (p, label) -> {});
		var bytes = new ByteArrayOutputStream();
		var mpo = new com.microproject.exchange.MpoFileImporter();
		mpo.setProjectFactory(com.microproject.model.task.ProjectFactory.getInstance());
		mpo.saveProject(model, bytes);
		var reopened = mpo.loadProject(new ByteArrayInputStream(bytes.toByteArray()));
		assertArrayEquals(Mpp14SourceData.saveViews(model), Mpp14SourceData.saveViews(reopened));
		bytes.reset();
		new Mpp14Writer().write(Mpp14Export.snapshot(reopened), bytes);
		var read = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray()));
		assertEquals(3, read.getViews().size());
		var expected = gantt(new MPPReader().read(path.toFile())).getSummaryTasksFontStyle().getFontBase();
		assertEquals(expected.getName(), gantt(read).getSummaryTasksFontStyle().getFontBase().getName());
		assertEquals(expected.getSize(), gantt(read).getSummaryTasksFontStyle().getFontBase().getSize());
		assertThrows(java.io.IOException.class, () -> Mpp14SourceData.loadViews(reopened,
			new byte[] { 0, 0, 0, 1, 127, -1, -1, -1 }));
	}

	private static GanttChartView gantt(ProjectFile file) {
		return file.getViews().stream().filter(GanttChartView.class::isInstance)
			.map(GanttChartView.class::cast).findFirst().orElseThrow();
	}
}

/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;


import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Array;
import java.nio.file.Path;
import java.util.Objects;

import org.junit.jupiter.api.Test;
import org.mpxj.mpp.ColorType;
import org.mpxj.mpp.FontBase;
import org.mpxj.mpp.FontStyle;
import org.mpxj.mpp.GanttBarCommonStyle;
import org.mpxj.mpp.GanttChartView;
import org.mpxj.mpp.GridLines;
import org.mpxj.mpp.MPPReader;
import org.mpxj.mpp.TimescaleTier;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.model.task.ProjectFactory;

class MppLegacyGanttTest {
	// Microsoft Support, "Change the timescale in a Project view in Project desktop"
	// and "Format the bar chart of a Gantt Chart view" describe independent tier
	// settings and bar text/appearance. Compare those properties, not just view names.
	@Test
	void keepsGanttFormattingAndAllThreeTiersAcrossNativeSave() throws Exception {
		for (String fixture : new String[] {"mpp9barstyle.mpp", "mpp12gantt.mpp", "mpp9timephasedsegments.mpp", "project2007/task-links-project2007-mpp12.mpp"}) {
			var input = Path.of("testdata/mpxj", fixture);
			var original = new MPPReader().read(input.toFile());
			var model = new MspImporter().importProject(input.toAbsolutePath().toString(), (value, label) -> {});
			var mpo = new MpoFileImporter();
			mpo.setProjectFactory(ProjectFactory.getInstance());
			var bytes = new ByteArrayOutputStream();
			mpo.saveProject(model, bytes);
			var reopened = mpo.loadProject(new ByteArrayInputStream(bytes.toByteArray()));
			bytes.reset();
			new Mpp14Writer().write(Mpp14Export.snapshot(reopened), bytes);
			var saved = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray()));
			assertTrue(saved.getIgnoredErrors().isEmpty());
			var before = (GanttChartView) original.getViews().getFirst();
			var after = (GanttChartView) saved.getViews().getFirst();
			assertTrue(before.getBarStyles().length > 0);
			assertTrue(before.getTimescaleTopTier() != null && before.getTimescaleMiddleTier() != null
				&& before.getTimescaleBottomTier() != null);
			compare(before, after, fixture);
		}
	}

	// Traverse the read-only style properties only. The MPXJ view implementations
	// differ by version and the style classes do not implement value equality.
	private static void compare(Object expected, Object actual, String path) throws Exception {
		if (expected == org.mpxj.TaskField.DURATION && path.endsWith(".getFieldType")) {
			assertEquals(org.mpxj.TaskField.DURATION_TEXT, actual, path);
		} else if (expected != null && actual != null && expected.getClass().isArray()) {
			assertEquals(Array.getLength(expected), Array.getLength(actual), path);
			for (int i = 0; i < Array.getLength(expected); i++)
				compare(Array.get(expected, i), Array.get(actual, i), path + "[" + i + "]");
		} else if (expected instanceof org.mpxj.Table table && actual instanceof org.mpxj.Table saved) {
			// The per-column comparison lives in MppLegacyViewsTest.
			assertEquals(table.getID(), saved.getID(), path);
			assertEquals(table.getName(), saved.getName(), path);
		} else if (expected instanceof org.mpxj.Filter filter && actual instanceof org.mpxj.Filter saved) {
			assertEquals(filter.getID(), saved.getID(), path);
			assertEquals(filter.getName(), saved.getName(), path);
		} else if (actual != null && (expected instanceof GanttChartView || expected instanceof TimescaleTier
				|| expected instanceof GanttBarCommonStyle || expected instanceof FontStyle
				|| expected instanceof FontBase || expected instanceof GridLines)) {
			var type = expected instanceof GanttChartView ? GanttChartView.class : expected.getClass();
			for (var method : type.getMethods()) {
				if (!method.getName().startsWith("get") || method.getParameterCount() != 0
					|| method.isAnnotationPresent(Deprecated.class) || method.getDeclaringClass() == Object.class) continue;
				compare(method.invoke(expected), method.invoke(actual), path + "." + method.getName());
			}
		} else {
			assertTrue(Objects.deepEquals(expected, actual), () -> path + " expected " + expected + " but got " + actual);
		}
	}

	@Test
	void convertsProgressDatesAndColumnFontsAndRejectsTruncation() throws Exception {
		var lines = Mpp14Binary.buffer(76);
		lines.putShort(50, (short) 2).put(64, (byte) ColorType.RED.getValue()).put(65, (byte) 2);
		lines.putInt(72, 0x12345678);
		var saved = MppLegacyGantt.progress(lines.array());
		assertEquals(255, Byte.toUnsignedInt(saved[92]));
		assertEquals(2, saved[104]);
		assertEquals(0x78, saved[144]);
		assertEquals(0x12, saved[147]);
		byte[] columns = new byte[32];
		columns[24] = 4;
		columns[25] = 7;
		columns[28] = 31;
		var result = MppLegacyGantt.columns(columns);
		assertEquals(4, result[52]);
		assertEquals(7, result[55]);
		assertEquals(31, result[84]);
		assertThrows(IOException.class, () -> MppLegacyGantt.columns(new byte[15]));
		assertThrows(IOException.class, () -> MppLegacyGantt.progress(new byte[71]));
		assertThrows(IOException.class, () -> MppLegacyGantt.style(new byte[1190], new byte[60]));
	}
}

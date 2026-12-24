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
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.poi.poifs.filesystem.DirectoryNode;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.mpxj.TaskField;
import org.mpxj.TestOperator;
import org.mpxj.common.FieldTypeHelper;
import org.mpxj.mpp.ColorType;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mpxj.Filter;
import org.mpxj.Group;
import org.mpxj.mpp.MPPReader;

class MppLegacyFiltersTest {
	@Test
	void rejectsInvalidGroupCountAndFilterOffsets() {
		byte[] group = new byte[8];
		group[6] = 1;
		assertThrows(IOException.class, () -> MppLegacyFilters.group(group));
		assertThrows(IOException.class, () -> MppLegacyFilters.criteria(predicate(), 21));
		byte[] data = predicate();
		data[16] = 10;
		assertThrows(IOException.class, () -> MppLegacyFilters.criteria(data, 20));
		assertThrows(IOException.class, () -> MppLegacyFilters.autoFilters(new byte[15], 9));
	}

	// Defaults in the sample files have no grouping clauses or restrictive predicates.
	// Populate a real legacy container so both readers have to interpret the data.
	@Test
	void namedPredicateAndGroupClauseSurviveConversion(@TempDir Path directory) throws Exception {
		for (int version : new int[] {9, 12}) {
			var source = Path.of("testdata/mpxj", version == 9 ? "mpp9timephasedsegments.mpp"
				: "project2007/task-links-project2007-mpp12.mpp");
			var input = directory.resolve("source" + version + ".mpp");
			try (var fs = new POIFSFileSystem(new ByteArrayInputStream(Files.readAllBytes(source)))) {
				var settings = (DirectoryNode) fs.getRoot().getEntry(version == 9 ? "   29" : "   212");
				definition(settings, "CFilter", combinedPredicate());
				addAutomaticFilter(settings);
				var group = Mpp14Binary.buffer(56);
				group.putInt(1).putShort((short) 1).putShort((short) 1);
				group.putInt(FieldTypeHelper.getFieldID(TaskField.PERCENT_COMPLETE));
				group.put(12, (byte) 1).put(17, (byte) 3);
				group.put(18, (byte) ColorType.RED.getValue()).put(20, (byte) ColorType.BLUE.getValue());
				group.putInt(32, 10).putInt(48, 25);
				definition(settings, "CGrouping", group.array());
				try (var out = Files.newOutputStream(input)) { fs.writeFilesystem(out); }
			}
			var output = directory.resolve("copy" + version + ".mpp");
			Mpp14Export.export(input, output);
			for (var path : java.util.List.of(input, output)) {
				var file = new MPPReader().read(path.toFile());
				assertTrue(file.getIgnoredErrors().isEmpty());
				var criteria = file.getFilters().getTaskFilters().getFirst().getCriteria();
				assertEquals(TestOperator.AND, criteria.getOperator());
				assertEquals(2, criteria.getCriteriaList().size());
				assertEquals(TaskField.PERCENT_COMPLETE, criteria.getCriteriaList().getLast().getLeftValue());
				assertEquals(75.0, criteria.getCriteriaList().getLast().getValue(0));
				criteria = criteria.getCriteriaList().getFirst();
				assertEquals(TaskField.NAME, criteria.getLeftValue());
				assertEquals(TestOperator.EQUALS, criteria.getOperator());
				assertEquals("レビュー", criteria.getValue(0));
				var clause = file.getGroups().getFirst().getGroupClauses().getFirst();
				assertEquals(TaskField.PERCENT_COMPLETE, clause.getField());
				assertTrue(clause.getAscending());
				assertEquals(10, clause.getStartAt());
				assertEquals(25, clause.getGroupInterval());
				var gantt = (org.mpxj.mpp.GanttChartView) file.getViews().getFirst();
				var filter = gantt.getAutoFilterByType(TaskField.NAME);
				assertEquals("レビュー", filter.getCriteria().getValue(0));
				assertEquals(ColorType.BLUE.getColor(), clause.getCellBackgroundColor());
			}
		}
	}

	private static byte[] combinedPredicate() {
		byte[] simple = predicate();
		var data = Mpp14Binary.buffer(simple.length + 320);
		data.put(simple, 0, 20).putShort(16, (short) 580);
		data.putShort(20, (short) 0x19).putShort(94, (short) 100);
		data.position(100).put(simple, 20, 240);
		data.putShort(174, (short) 180).putShort(176, (short) 340).putShort(256, (short) 260);
		data.putShort(340, (short) (0x3e7 + TestOperator.EQUALS.getValue())).putShort(414, (short) 420);
		data.put(420, (byte) 7).putInt(460, FieldTypeHelper.getFieldID(TaskField.PERCENT_COMPLETE)).putShort(496, (short) 500);
		data.put(500, (byte) 1).putShort(532, (short) 75);
		data.position(580).put(simple, 260, simple.length - 260);
		return data.array();
	}

	private static void addAutomaticFilter(DirectoryNode settings) throws Exception {
		var dir = (DirectoryNode) settings.getEntry("CV_iew");
		byte[] data;
		try (var values = dir.createDocumentInputStream("Var2Data")) { data = values.readAllBytes(); }
		int length = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).getInt();
		var simple = predicate();
		// Use an indirect root at offset 260 to exercise the legacy entry pointer.
		var auto = Mpp14Binary.buffer(20 + simple.length + 80);
		auto.putShort(8, (short) 1).putShort(16, (short) (auto.capacity() - 16));
		auto.position(20).put(simple, 0, 260);
		auto.putShort(28, (short) 260).putShort(36, (short) 340);
		auto.put(280, (byte) 11).putShort(354, (short) 20);
		auto.position(360).put(simple, 260, simple.length - 260);
		var props = Mpp14Binary.buffer(length + 12 + auto.capacity());
		props.put(data, 4, length);
		props.putInt(0, props.capacity() - 4).putInt(4, props.capacity() - 4);
		props.putShort(12, (short) (props.getShort(12) + 1));
		props.putInt(auto.capacity()).putInt(574619669).putInt(0).put(auto.array());
		definition(settings, "CV_iew", props.array());
	}

	private static byte[] predicate() {
		byte[] text = "レビュー\0".getBytes(StandardCharsets.UTF_16LE);
		var data = Mpp14Binary.buffer(260 + text.length);
		data.putInt(1).putShort((short) 1);
		data.putShort(16, (short) 260);
		data.putShort(20, (short) (0x3e7 + TestOperator.EQUALS.getValue())).putShort(94, (short) 100);
		data.put(100, (byte) 7).putInt(140, FieldTypeHelper.getFieldID(TaskField.NAME)).putShort(176, (short) 180);
		data.put(180, (byte) 1);
		data.position(260).put(text);
		return data.array();
	}

	private static void definition(DirectoryNode settings, String name, byte[] definition) throws Exception {
		var dir = (DirectoryNode) settings.getEntry(name);
		byte[] data;
		byte[] meta;
		try (var values = dir.createDocumentInputStream("Var2Data");
				var index = dir.createDocumentInputStream("VarMeta")) {
			data = values.readAllBytes();
			meta = index.readAllBytes();
		}
		var out = new ByteArrayOutputStream();
		out.write(data);
		out.write(Mpp14Binary.buffer(4).putInt(definition.length).array());
		out.write(definition);
		ByteBuffer.wrap(meta).order(ByteOrder.LITTLE_ENDIAN).putInt(28, data.length).putInt(20, out.size());
		dir.createOrUpdateDocument("Var2Data", new ByteArrayInputStream(out.toByteArray()));
		dir.createOrUpdateDocument("VarMeta", new ByteArrayInputStream(meta));
	}

	@Test
	void preservesFilterAndGroupDefinitions(@TempDir Path directory) throws Exception {
		for (String fixture : new String[] {"mpp9filter.mpp", "mpp9filterlogic.mpp", "mpp12group.mpp", "mpp9timephasedsegments.mpp", "project2007/task-links-project2007-mpp12.mpp"}) {
			var input = Path.of("testdata/mpxj", fixture);
			var original = new MPPReader().read(input.toFile());
			var output = directory.resolve(input.getFileName());
			Mpp14Export.export(input, output);
			var saved = new MPPReader().read(output.toFile());
			assertTrue(saved.getIgnoredErrors().isEmpty());
			assertTrue(!original.getGroups().isEmpty());
			assertEquals(original.getGroups().stream().map(Group::getName).toList(),
				saved.getGroups().stream().map(Group::getName).toList());
			for (int i = 0; i < original.getGroups().size(); i++) {
				var a = original.getGroups().get(i);
				var b = saved.getGroups().get(i);
				assertEquals(a.getShowSummaryTasks(), b.getShowSummaryTasks());
				assertEquals(a.getGroupClauses().size(), b.getGroupClauses().size());
				for (int j = 0; j < a.getGroupClauses().size(); j++) {
					var x = a.getGroupClauses().get(j);
					var y = b.getGroupClauses().get(j);
					assertEquals(x.getField(), y.getField());
					assertEquals(x.getAscending(), y.getAscending());
					assertEquals(x.getGroupOn(), y.getGroupOn());
					assertEquals(x.getStartAt(), y.getStartAt());
					assertEquals(x.getGroupInterval(), y.getGroupInterval());
					assertEquals(x.getPattern(), y.getPattern());
					assertEquals(x.getCellBackgroundColor(), y.getCellBackgroundColor());
				}
			}
			compareFilters(original.getFilters().getTaskFilters(), saved.getFilters().getTaskFilters());
			compareFilters(original.getFilters().getResourceFilters(), saved.getFilters().getResourceFilters());
		}
	}

	@Test
	void preservesAutomaticPredicatesWithShortLastBlock(@TempDir Path directory) throws Exception {
		var input = Path.of("testdata/mpxj/mpp9autofilter-from12.mpp");
		var output = directory.resolve("copy.mpp");
		Mpp14Export.export(input, output);
		var before = new MPPReader().read(input.toFile());
		var after = new MPPReader().read(output.toFile());
		var original = (org.mpxj.mpp.GanttChartView) before.getViews().getFirst();
		var saved = (org.mpxj.mpp.GanttChartView) after.getViews().getFirst();
		assertEquals(14, original.getAutoFilters().size());
		compareFilters(original.getAutoFilters(), saved.getAutoFilters());
		// This down-saved file has two indexed 230-byte rows, despite the
		// MPP9 reader assuming 110 bytes and exposing only the first one.
		assertEquals(2, after.getGroups().size());
	}

	private static void compareFilters(java.util.List<Filter> a, java.util.List<Filter> b) {
		assertEquals(a.stream().map(Filter::getName).toList(), b.stream().map(Filter::getName).toList());
		for (int i = 0; i < a.size(); i++) {
			assertEquals(a.get(i).getShowRelatedSummaryRows(), b.get(i).getShowRelatedSummaryRows());
			assertEquals(String.valueOf(a.get(i).getCriteria()), String.valueOf(b.get(i).getCriteria()));
		}
	}
}

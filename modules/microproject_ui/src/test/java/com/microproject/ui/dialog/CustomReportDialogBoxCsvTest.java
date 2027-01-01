package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.swing.table.DefaultTableModel;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.jfree.data.category.CategoryDataset;
import org.jfree.data.gantt.TaskSeriesCollection;

import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.field.Field;
import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.undo.DataFactoryUndoController;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.microproject.reports.model.CustomReportGenerator;
import com.microproject.reports.model.ReportCsvWriter;
import com.microproject.reports.model.ReportModel;

class CustomReportDialogBoxCsvTest {
	private static final long HOUR = 60L * 60L * 1000L;
	@Test
	void taskInformationEarnedValueStarterUsesTaskRowsAndRespectsTheProjection() {
		var project = newProject();
		var expected = java.util.stream.IntStream.rangeClosed(1, 5).mapToObj(i -> "EVM task " + i).toList();
		assertTrue(CustomReportDialogBox.matchingTasks(project, ReportPresetChoices.Filter.ALL,
			false, "", false, 0, 0, 0).isEmpty());
		expected.forEach(name -> task(project, name));
		var fields = CustomReportDialogBox.earnedValueCostFields();
		assertFalse(fields.isEmpty(), "must read the configured Task Information preset");
		assertTrue(CustomReportDialogBox.reportFields().containsAll(fields));
		assertTrue(fields.stream().map(Field::getId).toList()
			.containsAll(List.of("Field.name", "Field.bcws", "Field.bcwp", "Field.cv", "Field.bac", "Field.eac")));
		var tasks = CustomReportDialogBox.matchingTasks(project, ReportPresetChoices.Filter.ALL,
			false, "", false, 0, 0, 0);
		assertEquals(expected, tasks.stream().map(Task::getName).toList());
		assertTrue(CustomReportDialogBox.matchingTasks(project, ReportPresetChoices.Filter.ALL,
			false, "excluded by this condition", false, 0, 0, 0).isEmpty());
	}

	@Test
	void earnedValueStarterKeepsConfiguredFieldIdsAcrossBothLanguageDirections() {
		var prior = java.util.Locale.getDefault();
		try {
			java.util.List<String> expected = null;
			for (var language : java.util.List.of(java.util.Locale.ENGLISH, java.util.Locale.JAPANESE, java.util.Locale.ENGLISH)) {
				java.util.Locale.setDefault(language);
				com.microproject.i18n.Messages.reset();
				var fields = CustomReportDialogBox.earnedValueCostFields();
				var ids = fields.stream().map(Field::getId).toList();
				assertTrue(ids.containsAll(List.of("Field.name", "Field.bcws", "Field.bcwp", "Field.cv", "Field.bac", "Field.eac")));
				assertTrue(CustomReportDialogBox.reportFields().containsAll(fields));
				if (expected == null) expected = ids;
				else assertEquals(expected, ids, "switching display language must not replace the configured columns");
			}
		} finally {
			java.util.Locale.setDefault(prior);
			com.microproject.i18n.Messages.reset();
		}
	}

	@Test
	void earnedValueFieldsAreAvailableAsOptionalReportColumns() {
		List<String> availableIds = CustomReportDialogBox.reportFields().stream().map(Field::getId).toList();
		assertTrue(availableIds.containsAll(List.of("Field.bcws", "Field.bcwp", "Field.acwp", "Field.cv",
			"Field.sv", "Field.cpi", "Field.spi")));
	}

	@Test
	void earnedValueReportFieldsAndCsvUseKnownTaskValues() throws Exception {
		Project project = newProject();
		NormalTask task = task(project, "EVM report task");
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(10L * day);
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		resource.setStandardRate(new Rate(60.0D, TimeUnit.HOURS));
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0D, 0L, this);
		assignment.setWork(10L * day, null);
		project.saveCurrentToSnapshot(Snapshottable.BASELINE, true, null);
		assignment.setWork(20L * day, null);
		assignment.setActualWork(5L * day, null);
		project.setStatusDate(task.getStart() + 3L * day);

		List<String> ids = List.of("Field.bcws", "Field.bcwp", "Field.acwp", "Field.cv", "Field.sv", "Field.cpi", "Field.spi");
		List<Field> columns = CustomReportDialogBox.reportFields().stream()
			.filter(field -> ids.contains(field.getId())).toList();
		assertEquals(ids, columns.stream().map(Field::getId).toList());
		assertTrue(task.getBcws(null) > 0.0D);
		assertTrue(task.getBcwp(null) > 0.0D);
		assertTrue(task.getAcwp(null) > 0.0D);
		List<String> values = columns.stream().map(field -> field.getText(task, null)).toList();
		assertTrue(values.stream().noneMatch(String::isBlank), "every calculated EVM field must have a rendered value");
		ReportModel report = new ReportModel("EVM", columns, List.of(new java.util.ArrayList<>(values)),
			columns.stream().mapToInt(field -> Math.max(60, field.getColumnWidth())).toArray(), -1,
			java.util.Collections.singletonList(null), project.getName(), false, false, false);

		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ReportCsvWriter.write(report, output);
		try (CSVParser parser = CSVParser.parse(bodyWithoutBom(output), CSVFormat.RFC4180)) {
			List<CSVRecord> records = parser.getRecords();
			assertEquals(2, records.size());
			assertEquals(columns.stream().map(Field::getName).toList(), records.get(0).toList());
			assertEquals(values, records.get(1).toList());
			for (int column = 0; column < values.size(); column++) {
				assertFalse(values.get(column).isBlank());
				assertEquals(columns.get(column).getText(task, null), records.get(1).get(column));
			}
		}
	}

	@Test
	void reportDialogSubscribesToScheduleChangesAndCleansUpOnDispose() throws Exception {
		String source = reportDialogSource();
		assertTrue(source.contains("implements ScheduleEventListener"));
		assertTrue(source.contains("project.addScheduleListener(this)"));
		assertTrue(source.contains("SwingUtilities.invokeLater"));
		assertTrue(source.contains("project.removeScheduleListener(this)"));
	}

	private static String reportDialogSource() throws java.io.IOException {
		for (java.nio.file.Path current = java.nio.file.Path.of("").toAbsolutePath(); current != null; current = current.getParent()) {
			java.nio.file.Path source = current.resolve(
				"modules/microproject_ui/src/main/java/com/microproject/ui/dialog/CustomReportDialogBox.java");
			if (java.nio.file.Files.isRegularFile(source))
				return java.nio.file.Files.readString(source);
		}
		throw new java.nio.file.NoSuchFileException("CustomReportDialogBox.java");
	}

	@Test
	void reportTemplatesExposeTheFourMicrosoftProjectStartingPoints() {
		assertEquals(List.of(), CustomReportDialogBox.ReportTemplate.BLANK.fieldIds());
		assertEquals(List.of("Field.name", "Field.work", "Field.actualWork", "Field.remainingWork"),
			CustomReportDialogBox.ReportTemplate.CHART.fieldIds());
		assertEquals(CustomReportDialogBox.ReportTemplate.TABLE,
			CustomReportDialogBox.ReportTemplate.fromCode("unknown"));
		assertEquals(CustomReportDialogBox.ReportTemplate.COMPARISON,
			CustomReportDialogBox.ReportTemplate.fromCode("comparison"));
	}

	@Test
	void customReportPresetRoundTripsWithoutGlobalPreferences() {
		Map<String, String> original = new LinkedHashMap<>();
		original.put("columns", "Field.name,Field.start");
		original.put("filter", "未完了");
		original.put("group", "リソース");
		original.put("sort", "Field.start");
		original.put("summary", "true");

		assertEquals(original, CustomReportDialogBox.decodePreset(CustomReportDialogBox.encodePreset(original)));
		assertNull(CustomReportDialogBox.decodePreset("not-a-preset"));
	}

	@Test
	void generationKeepsGroupSlotsAndExportsTheChosenPreview(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
			throws Exception {
		var project = newProject();
		var task = task(project, "edited");
		task.setFixedCost(7D);
		var field = new Field();
		field.setName("Name");
		var grouped = CustomReportGenerator.generate("Report", "Project", List.of(field), List.of(task),
				"Group", row -> "G", (column, row) -> "a,\"b\"\nc");
		assertEquals(7D, grouped.totalCost(), 0.001D);
		assertEquals(List.of("G"), grouped.model().groupKeys());
		assertEquals(List.of("Group", "Name"), grouped.model().displayLabels());
		assertEquals(1, new com.microproject.reports.render.ReportPrintable(grouped.model()).getNumberOfPages());
		var plain = CustomReportGenerator.generate("Report", "Project", List.of(field), List.of(task),
				null, row -> { throw new AssertionError(); }, (column, row) -> "new");
		assertNull(plain.model().groupKeys().getFirst());
		assertEquals(-1, plain.model().groupColumn());
		assertEquals(1, new com.microproject.reports.render.ReportPrintable(plain.model()).getNumberOfPages());

		var reports = new com.microproject.application.ReportWorkflow<ReportModel>(ReportCsvWriter::writeCustom);
		var snapshot = reports.generate(() -> grouped, CustomReportGenerator.Result::model).model();
		reports.generate(plain::model);
		var file = dir.resolve("preview.csv");
		reports.exportSnapshot(null, snapshot);
		assertFalse(java.nio.file.Files.exists(file));
		reports.exportSnapshot(file.toString(), snapshot);
		assertArrayEquals("\uFEFFGroup,Name\r\nG,\"a,\"\"b\"\"\nc\"\r\n".getBytes(StandardCharsets.UTF_8),
				java.nio.file.Files.readAllBytes(file));

		var standard = new com.microproject.application.ReportWorkflow<ReportModel>(ReportCsvWriter::write);
		standard.generate(grouped::model);
		standard.generate(plain::model);
		standard.exportCurrent(file.toString());
		assertArrayEquals("\uFEFFName\r\nnew\r\n".getBytes(StandardCharsets.UTF_8), java.nio.file.Files.readAllBytes(file));
		standard.clear();
		standard.exportCurrent(dir.resolve("blank.csv").toString());
		assertFalse(java.nio.file.Files.exists(dir.resolve("blank.csv")));
	}

	@Test
	void chartTemplateBuildsTheMicrosoftProjectWorkSeries() {
		CategoryDataset dataset = CustomReportDialogBox.createWorkChart(List.of()).getCategoryPlot().getDataset();
		assertEquals(3, dataset.getRowCount());
		List<String> labels = switch(java.util.Locale.getDefault().getLanguage()) {
			case "ja" -> List.of("作業時間", "実績作業時間", "残存作業時間", "プロジェクト", "時間");
			case "de" -> List.of("Aufwand", "Ist-Aufwand", "Restlicher Aufwand", "Projekt", "Stunden");
			case "en" -> List.of("Work", "Actual Work", "Remaining Work", "Project", "Hours");
			default -> java.util.stream.Stream.of("Field.work","Field.actualWork","Field.remainingWork","Field.project","ReportView.WorkHours")
				.map(com.microproject.i18n.Messages::getString).toList();
		};
		assertEquals(labels.subList(0,3), dataset.getRowKeys());
		assertEquals(List.of(labels.get(3)), dataset.getColumnKeys());
		for (int i=0;i<3;i++) assertEquals(0D, dataset.getValue(i,0).doubleValue());
		assertEquals(labels.get(4),CustomReportDialogBox.createWorkChart(List.of()).getCategoryPlot().getRangeAxis().getLabel());
	}

	@Test
	void aggregationDeduplicatesVisibleSummaryRollupsAndPreservesOwnFixedCosts() {
		Project project = newProject();
		NormalTask summary = task(project, "Summary");
		NormalTask nested = task(project, "Nested");
		NormalTask first = task(project, "First");
		NormalTask second = task(project, "Second");
		attach(summary, nested, second);
		attach(nested, first);
		summary.setFixedCost(5D);
		nested.setFixedCost(7D);
		first.setFixedCost(11D);
		second.setFixedCost(13D);
		setAssignment(first, 8L * HOUR, 2L * HOUR);
		setAssignment(second, 4L * HOUR, 1L * HOUR);

		CustomReportGenerator.TaskAggregation aggregation = CustomReportGenerator.aggregateTasks(
			List.of(summary, nested, first, second));
		assertEquals(List.of(first, second), aggregation.tasks());
		assertEquals(12D, aggregation.summaryOwnFixedCost(), 0.001D);
		assertEquals(36D, aggregation.summaryOwnFixedCost() + aggregation.tasks().stream()
			.mapToDouble(task -> ((NormalTask) task).getCost(null)).sum(), 0.001D);
		var dataset = CustomReportDialogBox.createWorkChart(List.of(summary, nested, first, second))
			.getCategoryPlot().getDataset();
		assertEquals(12D, dataset.getValue(0, 0).doubleValue(), 0.000001D);
		assertEquals(3D, dataset.getValue(1, 0).doubleValue(), 0.000001D);
		assertEquals(9D, dataset.getValue(2, 0).doubleValue(), 0.000001D);
	}

	@Test
	void assignedSummaryAndSummaryOnlyRowsKeepTheirOwnRollupValues() {
		Project project = newProject();
		NormalTask assignedSummary = task(project, "Assigned summary");
		NormalTask child = task(project, "Child");
		attach(assignedSummary, child);
		assignedSummary.setFixedCost(17D);
		child.setFixedCost(19D);
		setAssignment(assignedSummary, 10L * HOUR, 4L * HOUR);
		setAssignment(child, 6L * HOUR, 2L * HOUR);

		CustomReportGenerator.TaskAggregation visibleChildren = CustomReportGenerator.aggregateTasks(
			List.of(assignedSummary, child));
		assertEquals(List.of(assignedSummary, child), visibleChildren.tasks());
		assertEquals(0D, visibleChildren.summaryOwnFixedCost());
		CustomReportGenerator.TaskAggregation summaryOnly = CustomReportGenerator.aggregateTasks(List.of(assignedSummary));
		assertEquals(List.of(assignedSummary), summaryOnly.tasks());
		assertEquals(0D, summaryOnly.summaryOwnFixedCost());
		var dataset = CustomReportDialogBox.createWorkChart(List.of(assignedSummary, child))
			.getCategoryPlot().getDataset();
		assertEquals(16D, dataset.getValue(0, 0).doubleValue(), 0.000001D);
		assertEquals(6D, dataset.getValue(1, 0).doubleValue(), 0.000001D);
		assertEquals(10D, dataset.getValue(2, 0).doubleValue(), 0.000001D);
	}

	/** #2451: the "Name contains" condition is saved with a preset; a preset without one clears it. */
	@Test
	void presetNameConditionIsSavedAndALegacyPresetHasNone() throws Exception {
		Project project = newProject();
		NormalTask alpha = task(project, "Alpha design");
		NormalTask beta = task(project, "Beta review");
		Map<String, String> saved = new LinkedHashMap<>();
		saved.put("columns", "Field.name");
		saved.put("summary", "false");
		saved.put(CustomReportDialogBox.NAME_CONTAINS, "Alpha");
		Map<String, String> loaded = CustomReportDialogBox.decodePreset(CustomReportDialogBox.encodePreset(saved));
		assertEquals("Alpha", CustomReportDialogBox.presetNameCondition(loaded));
		String applied = CustomReportDialogBox.presetNameCondition(loaded);
		List<String> rows = List.of(alpha, beta).stream()
			.filter(task -> CustomReportDialogBox.matchesName(task, applied)).map(Task::getName).toList();
		assertEquals(List.of("Alpha design"), rows);
		Map<String, String> legacy = new LinkedHashMap<>(saved);
		legacy.remove(CustomReportDialogBox.NAME_CONTAINS);
		String legacyCondition = CustomReportDialogBox.presetNameCondition(
			CustomReportDialogBox.decodePreset(CustomReportDialogBox.encodePreset(legacy)));
		assertEquals("", legacyCondition, "a preset without a condition does not add one");
		assertTrue(CustomReportDialogBox.matchesName(alpha, legacyCondition));
		assertTrue(CustomReportDialogBox.matchesName(beta, legacyCondition));
		assertTrue(CustomReportDialogBox.matchesName(alpha, "  ALPHA "), "trimmed and case-insensitive as before");
		assertFalse(CustomReportDialogBox.matchesName(beta, "Alpha"));
	}

	@Test
	void chartIsASelectableFrozenFigureAndStyleBelongsToOnlyOneSavedPreset() throws Exception {
		Project p = newProject(); NormalTask alpha = task(p, "Keep"); task(p, "Exclude");
		var resource = p.getResourcePool().newResourceInstance();
		var assignment = AssignmentService.getInstance().newAssignment(alpha,resource,1.0D,0L,this);
		assignment.setWork(6*HOUR,null); assignment.setActualWork(2*HOUR,null);
		var values = Map.of("template","chart","columns","Field.name,Field.work,Field.actualWork,Field.remainingWork",
			"filterId","all","groupId","none","nameContains","Keep","futureKey","unchanged");
		var original = CustomReportProjection.encodePreset(values);
		p.putCustomReportPreset("Chart A",original); p.putCustomReportPreset("Chart B",original);
		var object = new CustomReportProjection.NamedChart("Chart A");
		assertEquals(List.of(object,new CustomReportProjection.NamedChart("Chart B")),CustomReportProjection.namedObjects(p));
		var first = CustomReportProjection.workspaceProjection(p,object,"Masked");
		assertEquals(1,first.model().rows().size()); assertEquals("Keep",first.model().rows().getFirst().getFirst());
		assertEquals("Masked",first.model().projectName());
		assertNotNull(first.chart().getLegend());
		var data = first.chart().getCategoryPlot().getDataset();
		assertEquals(List.of(6d,2d,4d), java.util.stream.IntStream.range(0,3).mapToObj(i -> data.getValue(i,0).doubleValue()).toList());
		var off = CustomReportProjection.withChartLegend(original,false);
		assertEquals("unchanged",CustomReportProjection.decodePreset(off).get("futureKey"));
		assertTrue(p.replaceCustomReportPreset("Chart A",p.customReportPresetVersion("Chart A"),off));
		var styled = CustomReportProjection.workspaceProjection(p,object,"Masked"); assertNull(styled.chart().getLegend());
		assertNotNull(first.chart().getLegend(), "previous printed snapshot remains frozen");
		assertEquals(first.model().rows(),styled.model().rows()); assertEquals(original,p.snapshotCustomReportPresets().get("Chart B"));
		var printable = new com.microproject.reports.render.ReportPrintable(styled.model(),false,styled.figure());
		assertTrue(printable.tableBounds(0).isEmpty()); assertFalse(printable.objectBounds(0).isEmpty());
		assertEquals(1,printable.getNumberOfPages());
		var image=new java.awt.image.BufferedImage(800,800,java.awt.image.BufferedImage.TYPE_INT_RGB);
		var g=image.createGraphics();
		try { assertEquals(java.awt.print.Printable.PAGE_EXISTS,printable.print(g,printable.getPageFormat(0),0)); }
		finally {g.dispose();}
		var bytes = new java.io.ByteArrayOutputStream();
		var mpo = new com.microproject.exchange.MpoFileImporter();
		assertTrue(mpo.saveProject(p,bytes));
		var reopened=mpo.loadProject(new java.io.ByteArrayInputStream(bytes.toByteArray()));
		assertNull(CustomReportProjection.workspaceProjection(reopened,object,"Masked").chart().getLegend());
		assertEquals(original,reopened.snapshotCustomReportPresets().get("Chart B"));
		assertNull(CustomReportProjection.withBandedRows(off,true)); assertNull(CustomReportProjection.withChartLegend(
			CustomReportProjection.encodePreset(Map.of("template","chart","chartLegend","invalid")),true));
	}

	@Test
	void namedTableUsesExactlyTheSavedBuilderProjectionWithoutRewritingPresets() {
		Project project = newProject();
		task(project, "Alpha");
		task(project, "Beta");
		Map<String, String> alpha = Map.of("template", "table", "columns", "Field.name,Field.duration",
			"filterId", "all", "groupId", "none", "sort", "Field.name", "nameContains", "Alpha");
		Map<String, String> beta = Map.of("columns", "Field.name", "filter", "すべてのタスク",
			"group", "なし", "nameContains", "Beta");
		project.putCustomReportPreset("Alpha report", CustomReportProjection.encodePreset(alpha));
		project.putCustomReportPreset("Beta report", CustomReportProjection.encodePreset(beta));
		project.putCustomReportPreset("Hidden chart", CustomReportProjection.encodePreset(Map.of(
			"template", "chart", "columns", "Field.name", "filterId", "all", "groupId", "none")));
		project.putCustomReportPreset("Unknown field", CustomReportProjection.encodePreset(Map.of(
			"template", "table", "columns", "Field.missing", "filterId", "all", "groupId", "none")));
		project.putCustomReportPreset("Unknown filter", CustomReportProjection.encodePreset(Map.of(
			"template", "table", "columns", "Field.name", "filterId", "future", "groupId", "none")));
		project.markSaved();
		var before = project.snapshotCustomReportPresets();

		assertEquals(List.of("Alpha report", "Beta report"), CustomReportProjection.namedTables(project)
			.stream().map(CustomReportProjection.NamedTable::name).toList());
		var a = CustomReportProjection.namedTable(project, new CustomReportProjection.NamedTable("Alpha report"), "Project 01");
		var b = CustomReportProjection.namedTable(project, new CustomReportProjection.NamedTable("Beta report"), project.getName());
		assertEquals(List.of("Field.name", "Field.duration"), a.columns().stream().map(Field::getId).toList());
		assertEquals("Alpha report", a.title());
		assertEquals("Project 01", a.projectName(), "the caller owns workspace display metadata");
		assertEquals(project.getName(), b.projectName());
		assertEquals(List.of("Alpha"), a.rows().stream().map(row -> row.getFirst()).toList());
		assertEquals(List.of(List.of("Beta")), b.rows());
		var builder = CustomReportProjection.generate(project, "builder", project.getName(), a.columns(), ReportPresetChoices.Filter.ALL,
			ReportPresetChoices.Group.NONE, a.columns().getFirst(), false, "Alpha", false, 0, 0, 0);
		assertEquals(builder.result().model().rows(), a.rows());
		assertEquals(project.getName(), builder.result().model().projectName(), "builder retains its own display-name behavior");
		assertNull(CustomReportProjection.namedTable(project, new CustomReportProjection.NamedTable("Unknown field"), project.getName()));
		assertEquals(before, project.snapshotCustomReportPresets());
		assertFalse(project.needsSaving(), "viewing named reports must not dirty the project");
	}

	@Test
	void bandedStyleIsNamedAndSameNameSavePreservesItWithoutBorrowingAnotherStyle() throws Exception {
		var project = newProject();
		project.createScriptedTask().setName("One");
		Map<String, String> original = Map.of("template", "table", "columns", "Field.name",
			"filterId", "all", "groupId", "none", "futureValue", "preserve exactly");
		String encoded = CustomReportProjection.encodePreset(original);
		String styled = CustomReportProjection.withBandedRows(encoded, true);
		var decoded = CustomReportProjection.decodePreset(styled);
		assertEquals("true", decoded.remove("bandedRows"));
		assertEquals(original, decoded);
		assertEquals(styled, CustomReportProjection.withBandedRows(styled, true));
		assertNull(CustomReportProjection.withBandedRows(CustomReportProjection.encodePreset(Map.of("template", "chart")), true));
		var fresh = new LinkedHashMap<>(original);
		fresh.put("nameContains", "One");
		CustomReportProjection.preserveNamedTableStyle(styled, fresh);
		assertEquals("true", fresh.get("bandedRows"));
		assertEquals("One", fresh.get("nameContains"));
		var other = CustomReportProjection.preserveNamedTableStyle(encoded, new LinkedHashMap<>(original));
		assertFalse(other.containsKey("bandedRows"));
		project.putCustomReportPreset("Styled", CustomReportProjection.encodePreset(fresh));
		project.putCustomReportPreset("Other", encoded);
		var selected = CustomReportProjection.namedProjection(project, new CustomReportProjection.NamedTable("Styled"), project.getName());
		var plain = CustomReportProjection.namedProjection(project, new CustomReportProjection.NamedTable("Other"), project.getName());
		assertTrue(selected.bandedRows());
		assertFalse(plain.bandedRows());
		assertEquals(List.of(List.of("One")), selected.model().rows());
		assertEquals(plain.model().rows(), selected.model().rows());

		// Persist the exact two authored presets through the real native MPO writer and reader.
		var expectedPresets = project.snapshotCustomReportPresets();
		var bytes = new ByteArrayOutputStream();
		var mpo = new com.microproject.exchange.MpoFileImporter();
		assertTrue(mpo.saveProject(project, bytes));
		Project reopened = mpo.loadProject(new java.io.ByteArrayInputStream(bytes.toByteArray()));
		try {
			assertEquals(expectedPresets, reopened.snapshotCustomReportPresets());
			var reopenedStyled = CustomReportProjection.namedProjection(reopened, new CustomReportProjection.NamedTable("Styled"), reopened.getName());
			var reopenedPlain = CustomReportProjection.namedProjection(reopened, new CustomReportProjection.NamedTable("Other"), reopened.getName());
			assertTrue(reopenedStyled.bandedRows());
			assertFalse(reopenedPlain.bandedRows());
			assertEquals(selected.model().rows(), reopenedStyled.model().rows());
			assertEquals(plain.model().rows(), reopenedPlain.model().rows());
		} finally { reopened.dispose(); project.dispose(); }
	}

	@Test
	void builderRetainsIdentityOnlyForValidSameTableEdits() {
		Project project = newProject();
		try {
			Map<String, String> table = new LinkedHashMap<>(Map.of("template", "table", "columns", "Field.name",
				"filterId", "all", "groupId", "none"));
			CustomReportProjection.saveNamedPreset(project, "Alpha", new LinkedHashMap<>(table));
			var initial = project.customReportPresetVersion("Alpha");
			String styled = CustomReportProjection.withBandedRows(initial.encoded(), true);
			assertTrue(project.replaceCustomReportPreset("Alpha", initial, styled));
			table.put("nameContains", "Updated filter");
			CustomReportProjection.saveNamedPreset(project, "Alpha", new LinkedHashMap<>(table));
			var amended = project.customReportPresetVersion("Alpha");
			org.junit.jupiter.api.Assertions.assertSame(initial.identity(), amended.identity());
			assertEquals("true", CustomReportProjection.decodePreset(amended.encoded()).get("bandedRows"));
			assertEquals("Updated filter", CustomReportProjection.decodePreset(amended.encoded()).get("nameContains"));
			CustomReportProjection.saveNamedPreset(project, "Alpha", new LinkedHashMap<>(Map.of("template", "chart")));
			assertFalse(initial.identity().isActive());
			CustomReportProjection.saveNamedPreset(project, "Alpha", new LinkedHashMap<>(table));
			org.junit.jupiter.api.Assertions.assertNotSame(initial.identity(), project.customReportPresetVersion("Alpha").identity());
			assertFalse(CustomReportProjection.namedProjection(project, new CustomReportProjection.NamedTable("Alpha"), project.getName()).bandedRows());
		} finally { project.dispose(); }
	}

	private Project newProject() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("report-test", undo), undo);
		project.initialize(false, false);
		return project;
	}

	private NormalTask task(Project project, String name) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		project.connectTask(task);
		return task;
	}

	private void attach(NormalTask parent, NormalTask... children) {
		java.util.ArrayList<com.microproject.node.Node> nodes = new java.util.ArrayList<>();
		for (NormalTask child : children) {
			child.setWbsParent(parent);
			nodes.add(com.microproject.node.NodeFactory.getInstance().createNode(child));
		}
		parent.setWbsChildrenNodes(nodes);
	}

	private void setAssignment(NormalTask task, long work, long actualWork) {
		ResourceImpl resource = task.getProject().getResourcePool().newResourceInstance();
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		assignment.setWork(work, null);
		assignment.setActualWork(actualWork, null);
	}

	@Test
	void comparisonTemplateBuildsSeparateCurrentAndBaselineTimelineSeries() {
		TaskSeriesCollection dataset = (TaskSeriesCollection) CustomReportDialogBox.createComparisonChart(List.of())
			.getCategoryPlot().getDataset();
		assertEquals(2, dataset.getSeriesCount());
		assertTrue(!dataset.getSeries(0).getKey().equals(dataset.getSeries(1).getKey()));
		assertEquals(0, dataset.getSeries(0).getItemCount());
		assertEquals(0, dataset.getSeries(1).getItemCount());
	}

	private static String bodyWithoutBom(ByteArrayOutputStream out) {
		byte[] bytes = out.toByteArray();
		return StandardCharsets.UTF_8.decode(ByteBuffer.wrap(bytes, 3, bytes.length - 3)).toString();
	}

	private static void writeCsv(DefaultTableModel model, ByteArrayOutputStream out) throws java.io.IOException {
		List<String> headers = java.util.stream.IntStream.range(0, model.getColumnCount())
			.mapToObj(model::getColumnName).toList();
		List<? extends List<?>> rows = java.util.stream.IntStream.range(0, model.getRowCount())
			.mapToObj(row -> java.util.stream.IntStream.range(0, model.getColumnCount())
				.mapToObj(column -> model.getValueAt(row, column)).toList()).toList();
		ReportCsvWriter.write(headers, rows, out);
	}

	@Test
	void nullCellsBecomeEmptyFieldsAndSpecialValuesRoundTrip() throws Exception {
		DefaultTableModel model = new DefaultTableModel(new Object[]{"Name", "Note"}, 0);
		model.addRow(new Object[]{"Task A", "plain"});
		model.addRow(new Object[]{null, "comma, inside"});
		model.addRow(new Object[]{"quote \" inside", "line\nbreak"});
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		writeCsv(model, out);
		byte[] bytes = out.toByteArray();
		assertArrayEquals(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}, java.util.Arrays.copyOf(bytes, 3), "UTF-8 BOM must prefix the file for Excel");
		List<CSVRecord> records;
		try (CSVParser parser = CSVParser.parse(bodyWithoutBom(out), CSVFormat.RFC4180)) {
			records = parser.getRecords();
		}
		assertEquals(4, records.size());
		assertEquals("Name", records.get(0).get(0));
		assertEquals("Note", records.get(0).get(1));
		assertEquals("Task A", records.get(1).get(0));
		assertEquals("plain", records.get(1).get(1));
		assertEquals("", records.get(2).get(0), "null cell must become an empty field, not the literal \"null\"");
		assertEquals("comma, inside", records.get(2).get(1));
		assertEquals("quote \" inside", records.get(3).get(0));
		assertEquals("line\nbreak", records.get(3).get(1), "embedded newline must survive the round-trip");
	}

	@Test
	void emptyModelProducesHeaderOnly() throws Exception {
		DefaultTableModel model = new DefaultTableModel(new Object[]{"A", "B"}, 0);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		writeCsv(model, out);
		assertEquals("A,B\r\n", bodyWithoutBom(out), "RFC 4180 uses CRLF record separators");
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.microproject.configuration.Configuration;
import com.microproject.field.Field;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectHierarchyQueries;
import com.microproject.model.task.Task;
import com.microproject.reports.model.CustomReportGenerator;
import com.microproject.reports.model.ReportModel;
import com.microproject.ui.dialog.ReportPresetChoices.Filter;
import com.microproject.ui.dialog.ReportPresetChoices.Group;
import com.microproject.util.DateTime;
import com.microproject.view.configuration.SpreadSheetFieldArray;

/** One custom-report projection for the builder and the saved-table report workspace. */
public final class CustomReportProjection {
	private static final String EARNED_VALUE_COST_PRESET = "Spreadsheet.Task.earnedValueCostIndicators";
	private static final String NAME_CONTAINS = "nameContains";
	private static final String BANDED_ROWS = "bandedRows";
	private CustomReportProjection() { }

	/** Distinguishes a saved project report from a built-in report with the same display name. */
	public sealed interface NamedObject permits NamedTable, NamedChart { String name(); }

	public record NamedChart(String name) implements NamedObject {
		@Override public String toString() { return Messages.format("ReportView.NamedChart", name); }
	}

	public record NamedTable(String name) implements NamedObject {
		@Override public String toString() { return Messages.format("ReportView.NamedTable", name); }
	}

	record Projection(List<Task> tasks, CustomReportGenerator.Result result) { }
	private record Settings(List<Field> columns, ReportPresetChoices choices, Field sort, boolean includeSummary, String nameCondition, boolean bandedRows, boolean legend) { }
	public record NamedProjection(ReportModel model, boolean bandedRows) { }

	static Projection generate(Project project, String title, String displayProjectName, List<Field> columns, Filter filter, Group group, Field sort,
			boolean includeSummary, String text, boolean dateRange, long from, long to, long statusDate) {
		List<Task> tasks = matchingTasks(project, filter, includeSummary, text, dateRange, from, to, statusDate);
		if (sort != null) tasks.sort(Comparator.comparing(task -> safeText(sort, task), String.CASE_INSENSITIVE_ORDER));
		return new Projection(tasks, CustomReportGenerator.generate(title, displayProjectName, columns, tasks,
			group == Group.NONE ? null : t("report.groupColumn"), task -> groupValue(group, task), CustomReportProjection::safeText));
	}

	/** Only saved, recognized TABLE presets with usable fields are offered here. Other templates remain in the builder. */
	public static List<NamedTable> namedTables(Project project) {
		List<Field> fields = reportFields();
		return project.snapshotCustomReportPresets().entrySet().stream()
			.filter(entry -> settings(entry.getValue(), fields) != null).map(entry -> new NamedTable(entry.getKey()))
			.sorted(Comparator.comparing(NamedTable::name, String.CASE_INSENSITIVE_ORDER).thenComparing(NamedTable::name)).toList();
	}

	/** Null means unavailable. Never silently substitute an unrelated report or rewrite an old preset. */
	public static ReportModel namedTable(Project project, NamedTable table, String displayProjectName) {
		NamedProjection result = namedProjection(project, table, displayProjectName);
		return result == null ? null : result.model();
	}

	public static NamedProjection namedProjection(Project project, NamedTable table, String displayProjectName) {
		Settings settings = settings(project.snapshotCustomReportPresets().get(table.name()), reportFields());
		if (settings == null) return null;
		return new NamedProjection(project(project, table.name(), displayProjectName, settings).result().model(), settings.bandedRows);
	}

	private static Projection project(Project owner, String name, String displayProjectName, Settings settings) {
		long status = owner.getStatusDate();
		return generate(owner, name, displayProjectName, settings.columns, settings.choices.filter(), settings.choices.group(), settings.sort,
			settings.includeSummary, settings.nameCondition, false, 0, 0, status > 0L ? status : DateTime.localNow());
	}

	public record WorkspaceProjection(ReportModel model, boolean bandedRows, org.jfree.chart.JFreeChart chart, boolean legend) {
		/** JFreeChart keeps scratch layout state; preview and background PDF can paint the same captured figure. */
		public com.microproject.reports.render.ReportPrintable.Figure figure() {
			return chart == null ? null : (graphics, bounds) -> {
				synchronized (chart) { chart.draw(graphics, bounds); }
			};
		}
	}

	/** Both representations use the builder's filtered task snapshot; the chart never traverses the whole project independently. */
	public static WorkspaceProjection workspaceProjection(Project owner, NamedObject object, String displayName) {
		return workspaceProjection(owner, object, displayName, owner.customReportPresetVersion(object.name()));
	}
	public static WorkspaceProjection workspaceProjection(Project owner, NamedObject object, String displayName,
			Project.CustomReportPresetVersion expected) {
		if (expected == null) return null;
		var settings = settings(expected.encoded(), reportFields(),
			object instanceof NamedChart ? "chart" : "table");
		if (settings == null) return null;
		var projection = project(owner, object.name(), displayName, settings);
		var chart = object instanceof NamedChart ? CustomReportDialogBox.createWorkChart(projection.tasks(), settings.legend) : null;
		return new WorkspaceProjection(projection.result().model(), settings.bandedRows && chart == null, chart, settings.legend);
	}

	public static List<NamedObject> namedObjects(Project owner) {
		var fields = reportFields();
		List<NamedObject> objects = new ArrayList<>();
		owner.snapshotCustomReportPresets().forEach((name, encoded) -> {
			if (settings(encoded, fields, "table") != null) objects.add(new NamedTable(name));
			else if (settings(encoded, fields, "chart") != null) objects.add(new NamedChart(name));
		});
		objects.sort(Comparator.comparing(NamedObject::name, String.CASE_INSENSITIVE_ORDER).thenComparing(NamedObject::name));
		return List.copyOf(objects);
	}

	private static Settings settings(String encoded, List<Field> fields) { return settings(encoded, fields, "table"); }
	private static Settings settings(String encoded, List<Field> fields, String kind) {
		Map<String, String> values = decodePreset(encoded);
		if (values == null || !kind.equals(values.getOrDefault("template", "table"))) return null;
		ReportPresetChoices choices = ReportPresetChoices.read(values);
		if (choices == null) return null;
		List<String> ids = Arrays.asList(values.getOrDefault("columns", "").split(",", -1));
		List<Field> columns = fields.stream().filter(field -> ids.contains(field.getId())).toList();
		if (columns.isEmpty() || ids.size() != columns.size()) return null;
		String sortId = values.getOrDefault("sort", "");
		Field sort = sortId.isEmpty() ? fields.stream().findFirst().orElse(null)
			: fields.stream().filter(field -> sortId.equals(field.getId())).findFirst().orElse(null);
		if (!sortId.isEmpty() && sort == null) return null;
		String banding = values.getOrDefault(BANDED_ROWS, "false");
		if ("table".equals(kind) && !"true".equals(banding) && !"false".equals(banding)) return null;
		String legend = values.getOrDefault("chartLegend", "true");
		if (kind.equals("chart") && !"true".equals(legend) && !"false".equals(legend)) return null;
		return new Settings(columns, choices, sort, Boolean.parseBoolean(values.getOrDefault("summary", "false")), presetNameCondition(values), Boolean.parseBoolean(banding), Boolean.parseBoolean(legend));
	}

	/** Replaces only the known style key of a supported named table, preserving the other encoded settings. */
	public static String withBandedRows(String encoded, boolean enabled) {
		if (settings(encoded, reportFields()) == null) return null;
		Map<String, String> values = decodePreset(encoded);
		if (Boolean.parseBoolean(values.getOrDefault(BANDED_ROWS, "false")) == enabled) return encoded;
		values.put(BANDED_ROWS, Boolean.toString(enabled));
		return encodePreset(values);
	}

	/** Patch only the object style. Unknown payload settings and their original order survive the edit. */
	public static String withChartLegend(String encoded, boolean visible) {
		if (settings(encoded, reportFields(), "chart") == null) return null;
		var values = decodePreset(encoded);
		if (Boolean.parseBoolean(values.getOrDefault("chartLegend", "true")) == visible) return encoded;
		values.put("chartLegend", Boolean.toString(visible));
		return encodePreset(values);
	}

	/** An explicit same-name Table save preserves the object's style, not the style of another selected preset. */
	static Map<String, String> preserveNamedTableStyle(String existing, Map<String, String> fresh) {
		Map<String, String> old = decodePreset(existing);
		if (old != null && "table".equals(old.getOrDefault("template", "table"))
			&& "table".equals(fresh.getOrDefault("template", "table")) && old.containsKey(BANDED_ROWS))
			fresh.put(BANDED_ROWS, old.get(BANDED_ROWS));
		if (old != null && "chart".equals(old.get("template")) && "chart".equals(fresh.get("template")) && old.containsKey("chartLegend"))
			fresh.put("chartLegend", old.get("chartLegend"));
		return fresh;
	}

	/** Same-name valid Table builder edits retain the report identity. A conversion or new report does not. */
	static void saveNamedPreset(Project project, String name, Map<String, String> fresh) {
		com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			var previous = project.customReportPresetVersion(name);
			String old = previous == null ? null : previous.encoded();
			String encoded = encodePreset(preserveNamedTableStyle(old, fresh));
			List<Field> fields = reportFields();
			String kind = fresh.getOrDefault("template", "table");
			if (("table".equals(kind) || "chart".equals(kind)) && settings(old, fields, kind) != null && settings(encoded, fields, kind) != null) {
				if (!project.replaceCustomReportPreset(name, previous, encoded))
					throw new IllegalStateException("Report preset changed during save");
			} else project.putCustomReportPreset(name, encoded);
		});
	}

	static List<Field> reportFields() {
		List<String> standard = List.of("Field.name", "Field.wbs", "Field.start", "Field.finish", "Field.duration",
			"Field.percentComplete", "Field.work", "Field.actualWork", "Field.remainingWork", "Field.cost", "Field.resourceNames", "Field.priority",
			"Field.deadline", "Field.totalSlack", "Field.manuallyScheduled", "Field.inactiveTask",
			"Field.bcws", "Field.bcwp", "Field.acwp", "Field.cv", "Field.sv", "Field.cpi", "Field.spi");
		List<Field> taskFields = Configuration.getInstance().getFieldDictionary().getTaskFields();
		List<Field> result = new ArrayList<>(standard.size() + taskFields.size());
		for (String id : standard) { Field field = Configuration.getFieldFromId(id); if (field != null) result.add(field); }
		for (Field field : earnedValueCostFields())
			if (!result.contains(field)) result.add(field);
		taskFields.stream().filter(Field::isCustom)
			.sorted(Comparator.comparing(Field::getName)).forEach(result::add);
		return List.copyOf(result);
	}

	static List<Field> earnedValueCostFields() {
		var preset = SpreadSheetFieldArray.getConfiguredFromId("taskSpreadsheet", EARNED_VALUE_COST_PRESET);
		return preset == null ? List.of() : List.copyOf(preset);
	}

	static List<Task> matchingTasks(Project project, Filter selected, boolean includeSummary, String text,
			boolean dateRange, long lower, long upper, long statusDate) {
		List<Task> result = new ArrayList<>();
		for (Task task : ProjectHierarchyQueries.outline(project)) {
			if (!includeSummary && task.isSummary()) continue;
			if (!matchesName(task, text)) continue;
			if (dateRange && (task.getStart() < lower || task.getStart() > upper)) continue;
			boolean accepted = switch (selected) {
			case ALL -> true;
			case INCOMPLETE -> !task.isComplete();
			case LATE -> !task.isComplete() && task.getEnd() < statusDate;
			case MILESTONES -> task.isMilestone();
			case CRITICAL -> task.isCritical();
			case MANUAL -> task.isManuallyScheduled();
			case INACTIVE -> task.isInactiveTask();
			};
			if (accepted) result.add(task);
		}
		return result;
	}

	private static String groupValue(Group grouping, Task task) {
		return switch (grouping) {
		case NONE -> null;
		case STATUS -> task.isInactiveTask() ? t("report.inactive") : task.isComplete() ? t("report.complete")
			: task.inProgress() ? t("report.inProgress") : t("report.notStarted");
		case RESOURCE -> resourceGroupValue(task);
		};
	}

	private static String resourceGroupValue(Task task) {
		if (!(task instanceof com.microproject.model.task.NormalTask normal)) return t("report.unassigned");
		List<String> names = new ArrayList<>(); for (Object value : normal.getAssignments()) { Assignment assignment = (Assignment) value; if (assignment.getResource() != null) names.add(assignment.getResource().getName()); }
		return names.isEmpty() ? t("report.unassigned") : String.join(", ", names);
	}

	private static String safeText(Field field, Task task) { try { String value = field.getText(task, null); return value == null ? "" : value; } catch (RuntimeException error) { return ""; } }

	static String presetNameCondition(Map<String, String> values) {
		return values == null ? "" : values.getOrDefault(NAME_CONTAINS, "");
	}

	static boolean matchesName(Task task, String condition) {
		String text = condition == null ? "" : condition.trim().toLowerCase(Locale.ROOT);
		return text.isEmpty() || task.getName() != null && task.getName().toLowerCase(Locale.ROOT).contains(text);
	}

	static String encodePreset(Map<String, String> values) {
		return values.entrySet().stream().map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue())).collect(java.util.stream.Collectors.joining("\n"));
	}

	static Map<String, String> decodePreset(String encoded) {
		if (encoded == null) return null;
		Map<String, String> values = new LinkedHashMap<>();
		try {
			for (String line : encoded.split("\\n", -1)) {
				int separator = line.indexOf('=');
				if (separator <= 0 || values.putIfAbsent(decode(line.substring(0, separator)), decode(line.substring(separator + 1))) != null)
					return null;
			}
			return values;
		} catch (IllegalArgumentException error) {
			return null;
		}
	}

	private static String encode(String value) { return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8)); }

	private static String decode(String value) { return new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8); }

	private static String t(String key) { return UsabilityStrings.text(key); }
}

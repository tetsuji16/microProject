/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.reports.model;

import java.util.List;

import com.microproject.configuration.ReportColumns;
import com.microproject.configuration.ReportDefinition;
import com.microproject.field.Field;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.model.WalkersNodeModel;
import com.microproject.node.transform.filtering.PredicatedNodeFilterIterator;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.reports.adapter.ReportDataSource;
import com.microproject.reports.adapter.DataSourceProvider;

/** Turns the existing view.xml report definitions and selected rows into models. */
public final class ReportModelFactory {
	private record ProjectDetailField(String id, String label) { }
	private static final List<List<ProjectDetailField>> PROJECT_DETAILS_SECTIONS = List.of(
		List.of(detail("Field.start", "start"), detail("Field.baselineStart", "baselineStart"),
			detail("Field.actualStart", "actualStart"), detail("Field.finish", "finish"),
			detail("Field.baselineFinish", "baselineFinish"), detail("Field.actualFinish", "actualFinish")),
		List.of(detail("Field.duration", "scheduled"), detail("Field.baselineDuration", "baseline"),
			detail("Field.remainingDuration", "remaining"), detail("Field.actualDuration", "actual"),
			detail("Field.percentComplete", "percentComplete")),
		List.of(detail("Field.work", "scheduled"), detail("Field.baselineWork", "baseline"),
			detail("Field.remainingWork", "remaining"), detail("Field.actualWork", "actual")),
		List.of(detail("Field.cost", "scheduled"), detail("Field.baselineCost", "baseline"),
			detail("Field.cv", "variance"), detail("Field.remainingCost", "remaining"),
			detail("Field.actualCost", "actual")),
		List.of(detail("Field.notes", "notes")));
	private static final List<String> PROJECT_DETAILS_SECTION_NAMES = List.of("dates", "duration", "work", "costs", "notes");
	private static ProjectDetailField detail(String id, String label) { return new ProjectDetailField(id, label); }
	static List<Field> projectDetailsFields() {
		return PROJECT_DETAILS_SECTIONS.stream().flatMap(List::stream).map(ProjectDetailField::id)
			.map(com.microproject.configuration.Configuration::getFieldFromId).filter(java.util.Objects::nonNull).toList();
	}
	private ReportModelFactory() { }

	public static ReportModel standard(ReportDefinition definition, SpreadSheetFieldArray selected,
			Project project, PredicatedNodeFilterIterator iterator, WalkersNodeModel model, String projectName) {
		int type = definition.getCollectionType();
		ReportDataSource source = type == DataSourceProvider.PROJECT
				? DataSourceProvider.createProjectDataSource(project, definition.isTimeBased())
				: DataSourceProvider.createDataSource(type, project, iterator, model, definition.isTimeBased());
		return create(definition, selected, source, projectName);
	}

	public static ReportModel create(ReportDefinition definition, SpreadSheetFieldArray selected,
			ReportDataSource source, String projectName) {
		java.util.ArrayList<ReportColumns> columnSets = definition.getColumnsList();
		if ("Report.ResourceCostBreakdown".equals(definition.getId())) {
			return resourceCostBreakdown(definition, source, projectName);
		}
		if (columnSets.isEmpty()) {
			java.util.ResourceBundle labelsBundle = java.util.ResourceBundle.getBundle(
				"com.microproject.reports.model.ReportLabels", source.locale());
			java.util.ArrayList<Field> fields = new java.util.ArrayList<>();
			java.util.ArrayList<String> labels = new java.util.ArrayList<>();
			java.util.ArrayList<ReportModel.Section> sections = new java.util.ArrayList<>();
			for (int section = 0; section < PROJECT_DETAILS_SECTIONS.size(); section++) {
				int start = fields.size();
				for (ProjectDetailField item : PROJECT_DETAILS_SECTIONS.get(section)) {
					Field field = com.microproject.configuration.Configuration.getFieldFromId(item.id());
					if (field != null) {
						fields.add(field);
						labels.add(labelsBundle.getString(item.label()));
					}
				}
				if (fields.size() > start) sections.add(new ReportModel.Section(
					labelsBundle.getString(PROJECT_DETAILS_SECTION_NAMES.get(section)), start, fields.size()));
			}
			ReportDataSource.Row row = source.rows(fields, true, null).stream().findFirst().orElse(null);
			List<List<Object>> rows = row == null ? List.of() : List.of(row.values());
			return new ReportModel(definition.getDisplayName(), fields, rows,
				fields.stream().mapToInt(field -> Math.max(1, field.getColumnWidth())).toArray(),
				-1, row == null ? List.of() : java.util.Collections.singletonList(row.groupKey()),
				projectName, false, true, true, labels, sections, source.locale());
		}
		boolean grouped = columnSets.size() == 2;
		List<Field> columns = DataSourceProvider.fieldsFor(definition, selected);
		String groupId = grouped ? columnSets.get(0).getGroupbyField() : null;
		List<com.microproject.reports.adapter.ReportDataSource.Row> extracted = source.rows(columns, true, groupId);
		java.util.ArrayList<List<Object>> rows = new java.util.ArrayList<>();
		java.util.ArrayList<Object> groupKeys = new java.util.ArrayList<>();
		boolean hasSums = columns.stream().anyMatch(field -> field.getSummaryForGroup() == Field.SUM);
		Object currentGroup = null;
		java.util.ArrayList<com.microproject.reports.adapter.ReportDataSource.Row> groupRows = new java.util.ArrayList<>();
		for (var row : extracted) {
			if (grouped && !groupRows.isEmpty() && !java.util.Objects.equals(currentGroup, row.groupKey())) {
				appendSummary(columns, groupRows, currentGroup, source, rows, groupKeys, hasSums);
				groupRows.clear();
			}
			currentGroup = row.groupKey();
			groupRows.add(row);
			rows.add(row.values());
			groupKeys.add(row.groupKey());
		}
		if (hasSums && !groupRows.isEmpty()) appendSummary(columns, groupRows, currentGroup, source, rows, groupKeys, true);
		else if (hasSums && !grouped && !extracted.isEmpty()) appendSummary(columns, groupRows, null, source, rows, groupKeys, true);
		int[] widths = columns.stream().mapToInt(field -> Math.max(1, field.getColumnWidth())).toArray();
		int groupColumn = grouped ? 0 : -1;
		if (groupId != null) {
			for (int i = 0; i < columns.size(); i++) {
				if (groupId.equals(columns.get(i).getId())) { groupColumn = i; break; }
			}
		}
		return new ReportModel(definition.getDisplayName(), columns, rows, widths, groupColumn, groupKeys,
			projectName, false, false, false, columns.stream().map(Field::getName).toList(), List.of(), source.locale());
	}

	private static ReportModel resourceCostBreakdown(ReportDefinition definition, ReportDataSource source,
			String projectName) {
		Field typeField = com.microproject.configuration.Configuration.getFieldFromId("Field.resourceType");
		Field costField = com.microproject.configuration.Configuration.getFieldFromId("Field.cost");
		Field actualCostField = com.microproject.configuration.Configuration.getFieldFromId("Field.actualCost");
		List<Field> columns = List.of(typeField, costField, actualCostField);
		java.util.EnumMap<ResourceType.Kind, double[]> totals = new java.util.EnumMap<>(ResourceType.Kind.class);
		java.util.EnumMap<ResourceType.Kind, Integer> resourceCounts = new java.util.EnumMap<>(ResourceType.Kind.class);
		for (var kind : ResourceType.Kind.values()) {
			totals.put(kind, new double[2]);
			resourceCounts.put(kind, Integer.valueOf(0));
		}
		while (source.next()) {
			Object current = source.currentRow();
			if (current instanceof Node node) current = node.getImpl();
			if (!(current instanceof ResourceImpl resource)) continue;
			ResourceType.Kind kind;
			try {
				kind = ResourceType.Kind.fromCode(resource.getResourceType());
			} catch (IllegalArgumentException ignored) {
				continue;
			}
			double[] amounts = totals.get(kind);
			resourceCounts.put(kind, Integer.valueOf(resourceCounts.get(kind).intValue() + 1));
			Object costValue = source.rawValue(costField);
			Object actualCostValue = source.rawValue(actualCostField);
			Object[] values = {costValue, actualCostValue};
			for (int i = 0; i < amounts.length; i++) {
				if (values[i] instanceof Number amount) amounts[i] += amount.doubleValue();
			}
		}
		java.util.ResourceBundle labels = java.util.ResourceBundle.getBundle(
			"com.microproject.reports.model.ReportLabels", source.locale());
		java.util.ResourceBundle messages = java.util.ResourceBundle.getBundle("com.microproject.i18n.client", source.locale());
		List<ResourceType.Kind> requestedKinds = List.of(ResourceType.Kind.WORK, ResourceType.Kind.MACHINE,
			ResourceType.Kind.MATERIAL, ResourceType.Kind.COST);
		java.util.ArrayList<List<Object>> rows = new java.util.ArrayList<>();
		double[] grandTotal = new double[2];
		for (var kind : requestedKinds) {
			double[] amounts = totals.get(kind);
			grandTotal[0] += amounts[0];
			grandTotal[1] += amounts[1];
			rows.add(List.of(messages.getString("ResourceType." + kind.name().charAt(0)
				+ kind.name().substring(1).toLowerCase(java.util.Locale.ROOT)),
				source.formatAggregate(costField, amounts[0]), source.formatAggregate(actualCostField, amounts[1])));
		}
		double[] other = new double[2];
		for (var kind : List.of(ResourceType.Kind.LOCATION, ResourceType.Kind.OTHER)) {
			for (int i = 0; i < other.length; i++) other[i] += totals.get(kind)[i];
		}
		if (resourceCounts.get(ResourceType.Kind.LOCATION).intValue() > 0
				|| resourceCounts.get(ResourceType.Kind.OTHER).intValue() > 0) {
			grandTotal[0] += other[0];
			grandTotal[1] += other[1];
			rows.add(List.of(labels.getString("otherResourceTypes"), source.formatAggregate(costField, other[0]),
				source.formatAggregate(actualCostField, other[1])));
		}
		rows.add(List.of(labels.getString("total"), source.formatAggregate(costField, grandTotal[0]),
			source.formatAggregate(actualCostField, grandTotal[1])));
		return new ReportModel(definition.getDisplayName(), columns, rows,
			new int[] {Math.max(1, typeField.getColumnWidth()), Math.max(1, costField.getColumnWidth()),
				Math.max(1, actualCostField.getColumnWidth())}, -1, java.util.Collections.nCopies(rows.size(), null),
			projectName, false, false, true,
			List.of(labels.getString("category"), labels.getString("cost"), labels.getString("actualCost")),
			List.of(), source.locale());
	}

	private static void appendSummary(List<Field> columns,
			List<com.microproject.reports.adapter.ReportDataSource.Row> groupRows, Object groupKey,
			ReportDataSource source, List<List<Object>> rows, List<Object> groupKeys, boolean hasSums) {
		if (!hasSums || groupRows.isEmpty()) return;
		java.util.ArrayList<Object> values = new java.util.ArrayList<>(columns.size());
		for (int column = 0; column < columns.size(); column++) {
			Field field = columns.get(column);
			if (field.getSummaryForGroup() != Field.SUM) { values.add(null); continue; }
			double sum = 0d;
			for (var row : groupRows) if (row.rawValues().get(column) instanceof Number number) sum += number.doubleValue();
			values.add(source.formatAggregate(field, Double.valueOf(sum)));
		}
		rows.add(values);
		groupKeys.add(new ReportModel.GroupKey(groupKey, true));
	}

}

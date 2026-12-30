/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.reports.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Iterator;
import java.util.List;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.configuration.Dictionary;
import com.microproject.configuration.ReportDefinition;
import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.field.Field;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.model.NodeModel;
import com.microproject.node.transform.filtering.PredicatedNodeFilterIterator;
import com.microproject.reports.adapter.DataSourceProvider;
import com.microproject.undo.DataFactoryUndoController;

class ResourceCostBreakdownTest {
	@Test
	void resourceCostBreakdownSeparatesAllFourKindsAndKeepsTotals() {
		Configuration.getInstance();
		Dictionary.getInstance();
		var resources = new java.util.ArrayList<ResourceImpl>();
		Project project = fixtureProject(resources);
		ReportDefinition definition = java.util.Arrays.stream(DataSourceProvider.getReportDefinitions())
			.map(ReportDefinition.class::cast).filter(report -> "Report.ResourceCostBreakdown".equals(report.getId()) )
			.findFirst().orElse(null);
		assertNotNull(definition, "cost breakdown is available through the configured report list");
		NodeModel model = project.getResourceModel();
		ReportModel report = ReportModelFactory.standard(definition, null, project,
			new ModelIterator(model.iterator()), model, project.getName());

		assertEquals(List.of("Field.resourceType", "Field.cost", "Field.actualCost"),
			report.columns().stream().map(Field::getId).toList());
		assertEquals(List.of("Category", "Cost", "Actual Cost"), report.displayLabels());
		assertEquals(6, report.rows().size(), "four requested kinds, extension types, and one total: " + report.rows());
		assertEquals(List.of("Work", "Machine", "Material", "Cost", "Other resource types", "Total"),
			report.rows().stream().map(row -> row.get(0)).toList());
		assertTrue(report.rows().subList(0, 5).stream().allMatch(row -> row.size() == 3));
		var currency = java.text.NumberFormat.getCurrencyInstance(report.locale());
		double total = 0;
		double actual = 0;
		for (int i = 0; i < resources.size(); i++) {
			ResourceImpl resource = resources.get(i);
			double cost = resource.getCost(null);
			double actualCost = resource.getActualCost(null);
			assertEquals(currency.format(cost), report.rows().get(i).get(1), resource.getName());
			assertEquals(currency.format(actualCost), report.rows().get(i).get(2), resource.getName());
			total += cost;
			actual += actualCost;
		}
		assertEquals(currency.format(total), report.rows().get(5).get(1));
		assertEquals(currency.format(actual), report.rows().get(5).get(2));
		String zeroCost = java.text.NumberFormat.getCurrencyInstance(report.locale()).format(0d);
		assertTrue(report.rows().subList(0, 4).stream().allMatch(row -> !zeroCost.equals(row.get(1))),
			"every requested category carries an assignment cost: " + report.rows());
		assertTrue(!zeroCost.equals(report.rows().get(5).get(2)), "actual cost total is present: " + report.rows());
		assertTrue(!report.rows().get(0).get(1).equals(report.rows().get(1).get(1)),
			"Work and Machine remain distinct: " + report.rows());
		assertTrue(report.title().contains("Cost") || report.title().contains("費用"));
	}

	private static Project fixtureProject(List<ResourceImpl> resources) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(com.microproject.model.resource.ResourcePool.createRourcePool("cost-report", undo), undo);
		project.initialize(false, false);
		ResourceType.Kind[] kinds = {ResourceType.Kind.WORK, ResourceType.Kind.MACHINE,
			ResourceType.Kind.MATERIAL, ResourceType.Kind.COST, ResourceType.Kind.LOCATION};
		for (int i = 0; i < kinds.length; i++) {
			ResourceImpl resource = (ResourceImpl) project.getResourcePool().createScriptedResource();
			resources.add(resource);
			resource.setName(kinds[i].name());
			resource.setResourceType(kinds[i].code());
			resource.setCostPerUse(kinds[i] == ResourceType.Kind.COST ? 1D : 0D);
			resource.setStandardRate(new Rate(i + 1D,
				kinds[i] == ResourceType.Kind.WORK || kinds[i] == ResourceType.Kind.MACHINE
					? TimeUnit.HOURS : TimeUnit.NON_TEMPORAL));
			if (kinds[i] == ResourceType.Kind.LOCATION) continue;
			NormalTask task = (NormalTask) project.createScriptedTask();
			task.setName("task-" + kinds[i].name());
			double units = kinds[i] == ResourceType.Kind.COST ? 42.75D : 1D;
			Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, units, 0L, undo);
			assignment.setWork(kinds[i] == ResourceType.Kind.MATERIAL ? 5L : 28_800_000L, null);
			assignment.setActualWork(kinds[i] == ResourceType.Kind.MATERIAL ? 3L : 14_400_000L, null);
		}
		return project;
	}

	private static final class ModelIterator implements PredicatedNodeFilterIterator {
		private final Iterator<?> delegate;
		private Predicate<Object> predicate = ignored -> true;
		private Object next;
		private boolean prepared;
		private boolean nodeBased;
		private ModelIterator(Iterator<?> delegate) { this.delegate = delegate; }
		@Override public void setPredicate(Predicate<Object> predicate) { this.predicate = predicate; }
		@Override public void setNodeBased(boolean nodeBased) { this.nodeBased = nodeBased; }
		@Override public boolean hasNext() {
			while (!prepared && delegate.hasNext()) {
				Object candidate = delegate.next();
				Object value = candidate instanceof com.microproject.node.Node node ? node.getImpl() : candidate;
				if (predicate.test(value)) { next = candidate; prepared = true; }
			}
			return prepared;
		}
		@Override public Object next() {
			if (!hasNext()) throw new java.util.NoSuchElementException();
			prepared = false;
			return !nodeBased && next instanceof com.microproject.node.Node node ? node.getImpl() : next;
		}
	}
}

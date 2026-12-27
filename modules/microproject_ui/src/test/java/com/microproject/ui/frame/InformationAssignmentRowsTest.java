package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.association.AssociationList;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.Resource;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.ui.view.views.UsageDetailView;

/** The assignment lists of Task Information and Resource Information show the assignments they are given (#3610). */
class InformationAssignmentRowsTest {
	@Test
	void theListsOfTheInformationDialogsShowTheirAssignments() throws Exception {
		try (var fx = new HeadlessDocumentFixture("First", "Second")) {
			HeadlessDocumentFixture.onEdt(() -> {
				Resource carpenter = resource(fx, "Carpenter");
				Resource painter = resource(fx, "Painter");
				assign(fx, 0, carpenter);
				assign(fx, 0, painter);
				assign(fx, 1, carpenter);
				assertEquals(List.of("First-Carpenter", "First-Painter"),
					shown(fx, false, "View.TaskInformation.Assignments",
						UsageDetailView.resourceAssignmentSpreadsheetCategory, fx.task(0).getAssignments()));
				assertEquals(List.of("First-Carpenter", "Second-Carpenter"),
					shown(fx, true, "View.ResourceInformation.Assignments",
						UsageDetailView.taskAssignmentSpreadsheetCategory, carpenter.getAssignments()));
			});
		}
	}

	private static Resource resource(HeadlessDocumentFixture fx, String name) {
		Resource resource = fx.project.getResourcePool().createScriptedResource();
		resource.setName(name);
		return resource;
	}

	private void assign(HeadlessDocumentFixture fx, int task, Resource resource) {
		AssignmentService.getInstance().newAssignment(fx.task(task), resource, 1D, 0L, this);
	}

	private static List<String> shown(HeadlessDocumentFixture fx, boolean tasks, String view, String category,
			AssociationList assignments) {
		SpreadSheet sheet = SpreadSheetUtils.createFilteredSpreadsheet(fx.frame, tasks, view, category,
			UsageDetailView.getUsageAssignmentSpreadsheetId(tasks), !tasks, new String[0]);
		SpreadSheetUtils.updateFilteredSpreadsheet(sheet, assignments);
		return java.util.stream.IntStream.range(0, sheet.getRowCount())
			.mapToObj(row -> (Assignment) ((GraphicNode) sheet.getCache().getElementAt(row)).getNode().getImpl())
			.map(assignment -> assignment.getTask().getName() + "-" + assignment.getResource().getName()).sorted().toList();
	}
}

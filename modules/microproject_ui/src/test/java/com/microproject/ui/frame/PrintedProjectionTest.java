/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import javax.print.PrintService;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.Resource;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.node.transform.TransformParameter;
import com.microproject.node.transform.TransformParameterDialogServices;
import com.microproject.node.transform.filtering.ColumnValueFilter;
import com.microproject.ui.print.PrintDocumentFactory;
import com.microproject.ui.view.model.cache.NodeModelCache;

/** A printout shows the rows of the view it was made from, in the same order. */
class PrintedProjectionTest {
	@AfterEach
	void restore() { TransformParameterDialogServices.setProvider(null); }

	@Test
	void printingTheResourceSheetKeepsItsSortOrder() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("A1")) {
			HeadlessDocumentFixture.onEdt(() -> {
				for (String name : List.of("Bravo", "Alpha")) fx.project.getResourcePool().createScriptedResource().setName(name);
				fx.frame.activateView("Resources");
				fx.frame.getResourceView().applySortOrder("Field.name", true);
				assertEquals(List.of("Alpha", "Bravo"), names(fx.frame.getResourceView().getCache()));
				var document = PrintDocumentFactory.getInstance().createDocument(fx.frame, false, true, new PrintService[0], null);
				assertEquals(List.of("Alpha", "Bravo"), names(document.getRenderer().getParams().getCache()), "printed order");
			});
		}
	}

	@Test
	void printingWithADateRangeFilterDoesNotAskForTheDatesAgain() throws Exception {
		int[] asked = new int[1];
		TransformParameterDialogServices.setProvider(() -> transform -> {
			asked[0]++;
			for (TransformParameter parameter : transform.getParameters()) {
				parameter.setValue(asked[0] == 1 ? 1L : 2L);
				transform.setParameter(parameter);
			}
		});
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("A1")) {
			HeadlessDocumentFixture.onEdt(() -> {
				fx.frame.getGanttView().getViewConfiguration().getTransform().setUserFilterId("Filter.DateRange");
				assertEquals(1, asked[0]);
				PrintDocumentFactory.getInstance().createDocument(fx.frame, false, true, new PrintService[0], null).cleanUp();
				assertEquals(1, asked[0], "date prompts after Print");
			});
		}
	}

	@Test
	void thePrintoutShowsTheAssignmentRowsOfTheChart() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("A1")) {
			HeadlessDocumentFixture.onEdt(() -> {
				Resource resource = fx.project.getResourcePool().createScriptedResource();
				resource.setName("Worker");
				AssignmentService.getInstance().newAssignment(fx.task(0), resource, 1D, 0L, this);
				NodeModelCache chart = fx.frame.getGanttView().getCache();
				assertEquals(List.of("A1"), names(chart));
				fx.frame.getGanttView().getViewConfiguration().getTransform().setAssignmentRows(true);
				assertEquals(List.of("A1", "Worker"), names(chart));
				var document = PrintDocumentFactory.getInstance().createDocument(fx.frame, false, true, new PrintService[0], null);
				try {
					assertEquals(List.of("A1", "Worker"), names(document.getRenderer().getParams().getCache()));
				} finally {
					document.cleanUp();
				}
			});
		}
	}

	/** #3418: the values chosen in a column header narrow the rows of the view and leave its own conditions alone. */
	@Test
	void aColumnFilterNarrowsTheRowsAndGivesThemBack() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("A1", "A2")) {
			HeadlessDocumentFixture.onEdt(() -> {
				Resource resource = fx.project.getResourcePool().createScriptedResource();
				resource.setName("Worker");
				AssignmentService.getInstance().newAssignment(fx.task(0), resource, 1D, 0L, this);
				var transform = fx.frame.getGanttView().getViewConfiguration().getTransform();
				assertRows(fx, "A1", "A2");
				ColumnValueFilter filter = new ColumnValueFilter(Configuration.getFieldFromId("Field.name"));
				filter.setAcceptedValues(List.of("A2"), false, false);
				transform.setColumnFilter(filter);
				assertRows(fx, "A2");
				filter = new ColumnValueFilter(Configuration.getFieldFromId("Field.name"));
				filter.setAcceptedValues(List.of("A1"), false, false);
				transform.setColumnFilter(filter);
				assertRows(fx, "A1");
				transform.setAssignmentRows(true);
				assertRows(fx, "A1", "Worker");
				transform.setAssignmentRows(false);
				assertRows(fx, "A1");
				transform.setColumnFilter(null);
				assertRows(fx, "A1", "A2");
				transform.setAssignmentRows(true);
				assertRows(fx, "A1", "Worker", "A2");
			});
		}
	}

	/** On the screen and in the printout. */
	private static void assertRows(HeadlessDocumentFixture fx, String... rows) {
		assertEquals(List.of(rows), names(fx.frame.getGanttView().getCache()));
		var document = PrintDocumentFactory.getInstance().createDocument(fx.frame, false, true, new PrintService[0], null);
		try {
			assertEquals(List.of(rows), names(document.getRenderer().getParams().getCache()), "printed");
		} finally {
			document.cleanUp();
		}
	}

	@Test
	void thePrintoutHidesTheSummaryTasksThatTheDiagramHides() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("Phase", "Step 1", "Step 2")) {
			HeadlessDocumentFixture.onEdt(() -> {
				NodeModel model = fx.project.getTaskModel();
				model.indent(List.of((Node) model.search(fx.task(1)), (Node) model.search(fx.task(2))), 1, NodeModel.SILENT);
				fx.project.recalculate();
				fx.frame.activateView("Network");
				var view = fx.frame.getPertView();
				view.applyLayoutChoice(false, 1, false); // Format > Layout, "Show summary tasks" unticked
				assertEquals(List.of("Step 1", "Step 2"), names(view.getCache()));
				var document = PrintDocumentFactory.getInstance().createDocument(fx.frame, false, true, new PrintService[0], null);
				try {
					assertEquals(names(view.getCache()), names(document.getRenderer().getParams().getCache()),
						"the printout shows the boxes of the screen");
				} finally {
					document.cleanUp();
				}
			});
		}
	}

	private static List<String> names(NodeModelCache cache) {
		List<String> names = new ArrayList<>();
		for (var i = cache.getIterator(); i.hasNext();) {
			Object row = i.next().getNode().getImpl();
			if (row instanceof Resource resource) names.add(resource.getName());
			else if (row instanceof Task task) names.add(task.getName());
			else if (row instanceof Assignment assignment) names.add(assignment.getResource().getName());
		}
		return names;
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.transform.TransformParameter;
import com.microproject.node.transform.TransformParameterDialogServices;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheetModel;
import com.microproject.undo.DataFactoryUndoController;

/** #411: a filter works on the view that chose it, also when another document shows the same view. */
class TwoDocumentFilterTest {
	private static long[] answer;

	@AfterEach
	void restore() {
		TransformParameterDialogServices.setProvider(null);
	}

	@Test
	void theDatesTypedInOneDocumentStayThere() throws Exception {
		TransformParameterDialogServices.setProvider(() -> transform -> {
			int i = 0;
			for (TransformParameter parameter : transform.getParameters()) {
				parameter.setValue(answer[i++]);
				transform.setParameter(parameter);
			}
		});
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("A1", "A2")) {
			DocumentFrame b = second(fx);
			answer = new long[] {0L, Long.MAX_VALUE}; // everything fits
			filter(fx.frame);
			assertEquals(List.of("A1", "A2"), ganttRows(fx.frame));
			answer = new long[] {0L, 1L}; // nothing fits
			filter(b);
			assertEquals(List.of(), ganttRows(b));
			assertEquals(List.of("A1", "A2"), ganttRows(fx.frame));
			// any later edit in the first document reads its rows again
			HeadlessDocumentFixture.onEdt(() -> fx.frame.getGanttView().getCache().update());
			assertEquals(List.of("A1", "A2"), ganttRows(fx.frame), "the first document keeps the dates typed for it");
		}
	}

	@Test
	void theUsagePaneStillFollowsItsOwnTableWhileAnotherDocumentShowsTheSamePane() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("A1", "A2")) {
			usage(fx.frame);
			select(fx.frame, "A1");
			assertEquals(List.of("A1"), usageRows(fx.frame));
			DocumentFrame b = second(fx);
			usage(b);
			select(b, "B1");
			assertEquals(List.of("B1"), usageRows(b));
			select(fx.frame, "A2");
			assertEquals(List.of("A2"), usageRows(fx.frame));
		}
	}

	@Test
	void theUsagePaneStillFollowsAfterTheOtherDocumentWasClosed() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("A1", "A2")) {
			usage(fx.frame);
			select(fx.frame, "A1");
			DocumentFrame b = second(fx);
			usage(b);
			select(b, "B1");
			HeadlessDocumentFixture.onEdt(() -> fx.manager.closeProjectArtifacts(b.getProject()));
			HeadlessDocumentFixture.onEdt(() -> { });
			select(fx.frame, "A2");
			assertEquals(List.of("A2"), usageRows(fx.frame));
		}
	}

	@Test
	void selectingInOneDocumentDoesNotEmptyTheUsagePaneOfTheOther() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("A1", "A2")) {
			usage(fx.frame);
			select(fx.frame, "A1");
			DocumentFrame b = second(fx);
			usage(b);
			select(b, "B1");
			select(fx.frame, "A2");
			assertEquals(List.of("B1"), usageRows(b));
		}
	}

	@Test
	void bothDocumentsFollowTheSwitch() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("A1")) {
			DocumentFrame b = second(fx);
			HeadlessDocumentFixture.onEdt(() -> {
				outsider(fx.project, "Alpha outsider");
				outsider(b.getProject(), "Beta outsider");
				fx.frame.activateView("ResourceUsageDetail");
				b.activateView("ResourceUsageDetail");
			});
			HeadlessDocumentFixture.onEdt(() -> { });
			List<String> before = resourceRows(fx.frame);
			List<String> beforeB = resourceRows(b);
			HeadlessDocumentFixture.onEdt(() -> fx.manager.getPreferences()
				.setShowProjectResourcesOnly(!fx.manager.getPreferences().isShowProjectResourcesOnly()));
			HeadlessDocumentFixture.onEdt(() -> { });
			assertEquals(beforeB.isEmpty() ? List.of("Beta outsider") : List.of(), resourceRows(b));
			assertEquals(before.isEmpty() ? List.of("Alpha outsider") : List.of(), resourceRows(fx.frame), "first document follows");
		}
	}

	private static void usage(DocumentFrame frame) throws Exception {
		HeadlessDocumentFixture.onEdt(() -> frame.activateView("TaskUsage"));
		HeadlessDocumentFixture.onEdt(() -> { });
	}

	private static DocumentFrame second(HeadlessDocumentFixture fx) throws Exception {
		DocumentFrame[] frame = new DocumentFrame[1];
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("second", undo), undo);
		project.initialize(false, false);
		project.setName("second");
		for (String name : List.of("B1", "B2")) ((NormalTask) project.createScriptedTask()).setName(name);
		project.recalculate();
		HeadlessDocumentFixture.onEdt(() -> {
			frame[0] = fx.manager.addProjectFrame(project);
			frame[0].activateGanttView();
		});
		HeadlessDocumentFixture.onEdt(() -> { });
		return frame[0];
	}

	private static void select(DocumentFrame frame, String name) throws Exception {
		HeadlessDocumentFixture.onEdt(() -> {
			frame.getGraphicManager().setCurrentFrame(frame);
			SpreadSheet sheet = frame.getTopSpreadSheet();
			CommonSpreadSheetModel model = (CommonSpreadSheetModel) sheet.getModel();
			for (int i = 0; i < sheet.getRowCount(); i++) {
				GraphicNode node = model.getNode(i);
				if (node != null && node.getNode().getImpl() instanceof Task task && name.equals(task.getName())) {
					sheet.setRowSelectionInterval(i, i);
					return;
				}
			}
			throw new AssertionError(name + " is not visible");
		});
		HeadlessDocumentFixture.onEdt(() -> { });
	}

	private static List<String> usageRows(DocumentFrame frame) throws Exception {
		List<String> names = new ArrayList<>();
		HeadlessDocumentFixture.onEdt(() -> {
			for (var i = frame.getTaskUsageView().getCache().getIterator(); i.hasNext();)
				if (i.next().getNode().getImpl() instanceof Task task) names.add(task.getName());
		});
		return names;
	}

	private static void filter(DocumentFrame frame) throws Exception {
		HeadlessDocumentFixture.onEdt(() -> frame.getGanttView().getViewConfiguration().getTransform()
			.setUserFilterId("Filter.DateRange"));
	}

	private static List<String> ganttRows(DocumentFrame frame) throws Exception {
		List<String> names = new ArrayList<>();
		HeadlessDocumentFixture.onEdt(() -> {
			for (var i = frame.getGanttView().getCache().getIterator(); i.hasNext();)
				if (i.next().getNode().getImpl() instanceof Task task) names.add(task.getName());
		});
		return names;
	}

	private static void outsider(Project project, String name) {
		ResourceImpl resource = (ResourceImpl) project.getResourcePool().createScriptedResource();
		resource.setName(name);
		resource.setRole(com.microproject.user.ApplicationUser.INACTIVE);
	}

	private static List<String> resourceRows(DocumentFrame frame) throws Exception {
		List<String> names = new ArrayList<>();
		HeadlessDocumentFixture.onEdt(() -> {
			for (var i = frame.getResourceUsageDetailView().getCache().getIterator(); i.hasNext();)
				if (i.next().getNode().getImpl() instanceof Resource resource) names.add(resource.getName());
		});
		return names;
	}
}

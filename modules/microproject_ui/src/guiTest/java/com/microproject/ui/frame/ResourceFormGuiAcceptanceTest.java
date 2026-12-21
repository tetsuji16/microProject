/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;

import javax.swing.JLabel;
import javax.swing.JList;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.collaboration.CollaborationUserIdentity;
import com.microproject.configuration.Configuration;
import com.microproject.datatype.Rate;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.views.ResourceView;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.workspace.SavableToWorkspace;
import com.microproject.workspace.WorkspaceSetting;

class ResourceFormGuiAcceptanceTest {
	@Test
	void physicalSelectionAndWorkspaceRestorePreserveResourceFacts(@TempDir Path temp) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop is required");
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("Resource form proof", undo), undo);
		project.initialize(false, false);
		Resource first = project.getResourcePool().createScriptedResource();
		Resource second = project.getResourcePool().createScriptedResource();
		Resource idle = project.getResourcePool().createScriptedResource();
		first.setName("Same resource");
		second.setName("Same resource");
		idle.setName("Unassigned");
		first.setStandardRate(new Rate(100));
		second.setStandardRate(new Rate(200));
		var taskA = (com.microproject.model.task.NormalTask) project.createLocalTaskNode(null).getImpl();
		var taskB = (com.microproject.model.task.NormalTask) project.createLocalTaskNode(null).getImpl();
		taskA.setName("First assignment");
		taskB.setName("Second assignment");
		AssignmentService.getInstance().newAssignment(taskA, first, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(taskB, second, 1D, 0L, this);
		project.recalculate();
		Path file = temp.resolve("resource-form.mpo");
		WorkspaceSetting layout;
		try (GuiProjectWindow window = GuiProjectWindow.open(project)) {
			window.activate();
			undo.discardAllEdits();
			List<String> history = List.copyOf(undo.getEditNames());
			SpreadSheet sheet = openResourceSheet(window);
			select(window, sheet, first, false);
			openForm(window);
			assertForm(window, first, List.of("First assignment"));
			select(window, sheet, second, false);
			assertForm(window, second, List.of("Second assignment"));
			select(window, sheet, idle, false);
			assertForm(window, idle, List.of());
			select(window, sheet, first, false);
			select(window, sheet, second, true);
			GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.getSelectedRowCount() == 2 && name(window).isEmpty()), "Multiple selection must clear details");
			select(window, sheet, second, false);
			assertForm(window, second, List.of("Second assignment"));
			selectBlank(window, sheet);
			GuiAcceptanceSupport.await(() -> onEdt(() -> name(window).isEmpty()), "Blank selection must clear details");
			assertEquals(history, undo.getEditNames(), "Viewing the form must not create Undo edits");
			layout = onEdt(() -> window.manager().getCurrentFrame().createWorkspace(SavableToWorkspace.VIEW));
			var exporter = new MpoFileImporter();
			exporter.setProject(project);
			exporter.setFileName(file.toString());
			exporter.exportFile();
		}
		String user = CollaborationUserIdentity.currentUserKey();
		var writer = new CollaborationSession(null, file.toString(), user);
		try {
			writer.loadWorkspace();
			assertTrue(writer.saveWorkspace(layout));
		} finally {
			writer.stop();
		}
		WorkspaceSetting saved;
		var reader = new CollaborationSession(null, file.toString(), user);
		try {
			saved = reader.loadWorkspace();
			assertEquals("ResourceForm", ((DocumentFrame.Workspace) saved).getBottomViewName());
		} finally {
			reader.stop();
		}
		var importer = new MpoFileImporter();
		importer.setFileName(file.toString());
		importer.importFile();
		Project reopened = importer.getProject();
		reopened.setReadOnly(true);
		try (GuiProjectWindow window = GuiProjectWindow.open(reopened)) {
			window.activate();
			onEdt(() -> {
				window.manager().getCurrentFrame().restoreWorkspace(saved, SavableToWorkspace.VIEW);
				return null;
			});
			GuiAcceptanceSupport.await(() -> onEdt(() -> window.manager().getCurrentFrame().getMainView()
				.getBottomComponent() != null && find(window, "ResourceForm.assignments") instanceof JList<?>),
				"Resource Form must return through the document workspace restoration path");
			assertTrue(reopened.isReadOnly());
		}
	}

	private static SpreadSheet openResourceSheet(GuiProjectWindow window) throws Exception {
		var tab = GuiAcceptanceSupport.findShowingButtonByText(window.window(),
			ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title"));
		if (!onEdt(tab::isSelected)) click(window.robot(), screenBounds(tab));
		GuiAcceptanceSupport.await(() -> onEdt(tab::isSelected), "View tab did not activate");
		RibbonGuiSupport.clickSplitPrimary(window.robot(), RibbonGuiSupport.findVisibleOrExpand(window.robot(), window.window(), "RibbonResources"));
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.manager().getCurrentFrame().getActiveTopView() instanceof ResourceView),
			"Resource Sheet did not open");
		return onEdt(() -> ((ResourceView) window.manager().getCurrentFrame().getActiveTopView()).getSpreadSheet());
	}

	private static void openForm(GuiProjectWindow window) throws Exception {
		click(window.robot(), screenBounds(RibbonGuiSupport.openAndFindLowerView(window.robot(), window.window(), "RibbonResourceForm")));
		GuiAcceptanceSupport.await(() -> onEdt(() -> find(window, "ResourceForm.assignments") instanceof JList<?>),
			"Resource Form did not open");
	}

	private static void select(GuiProjectWindow window, SpreadSheet sheet, Resource resource, boolean extend) throws Exception {
		Rectangle bounds = onEdt(() -> {
			var model = (SpreadSheetModel) sheet.getModel();
			for (int row = 0; row < sheet.getRowCount(); row++) {
				var node = model.getNode(sheet.convertRowIndexToModel(row));
				if (node != null && node.getNode() != null && node.getNode().getImpl() == resource) {
					Rectangle rect = sheet.getCellRect(row, 0, true);
					var point = sheet.getLocationOnScreen();
					rect.translate(point.x, point.y);
					return rect;
				}
			}
			throw new AssertionError("Resource row not visible");
		});
		if (extend) window.robot().keyPress(java.awt.event.KeyEvent.VK_SHIFT);
		try { click(window.robot(), bounds); }
		finally { if (extend) window.robot().keyRelease(java.awt.event.KeyEvent.VK_SHIFT); }
	}

	private static void selectBlank(GuiProjectWindow window, SpreadSheet sheet) {
		Rectangle bounds = onEdt(() -> {
			for (int row = 0; row < sheet.getRowCount(); row++) {
				var node = sheet.getNodeAtViewRow(row);
				if (node == null || node.isVoid()) {
					Rectangle rect = sheet.getCellRect(row, 0, true);
					var point = sheet.getLocationOnScreen();
					rect.translate(point.x, point.y);
					return rect;
				}
			}
			throw new AssertionError("A blank resource row must be visible");
		});
		click(window.robot(), bounds);
	}

	private static java.awt.Component find(GuiProjectWindow window, String name) {
		var bottom = window.manager().getCurrentFrame().getMainView().getBottomComponent();
		if (bottom == null) return null;
		return UiComponentWalker.flatten(bottom).stream().filter(c -> name.equals(c.getName())).findFirst().orElse(null);
	}

	private static String name(GuiProjectWindow window) {
		return find(window, "Field.name") instanceof JLabel label ? label.getText() : "";
	}

	private static void assertForm(GuiProjectWindow window, Resource resource, List<String> assignments) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> resource.getName().equals(name(window))), "Resource name did not refresh");
		onEdt(() -> {
			var context = new com.microproject.field.FieldContext();
			context.setDurationDefaultsResolver(window.project()::getDurationDefaults);
			assertEquals(Configuration.getFieldFromId("Field.standardRate").getText(resource, context),
				((JLabel) find(window, "Field.standardRate")).getText());
			var list = (JList<?>) find(window, "ResourceForm.assignments");
			var values = new ArrayList<Object>();
			for (int i = 0; i < list.getModel().getSize(); i++) values.add(list.getModel().getElementAt(i));
			assertEquals(assignments, values);
			return null;
		});
	}
}

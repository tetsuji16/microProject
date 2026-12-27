/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.MouseInfo;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import javax.swing.AbstractButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.ui.dialog.PreferencesDialogBox;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.UiServices;

/** Row-line preferences seed new views; the sheet format belongs to each document's local workspace. */
class ResourceSheetGridlinesWorkspaceGuiAcceptanceTest {
	@Test
	void physicalPreferencesApplyPreservesExistingTaskAndResourceChoicesAndOnlySeedsNewViews() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "a desktop is required");
		Project openProject = newProject("Explicit row lines");
		try (GuiProjectWindow app = GuiProjectWindow.open(openProject)) {
			var preferences = onEdt(app.manager()::getPreferences);
			boolean original = onEdt(preferences::isShowRowLines);
			try {
				DocumentFrame explicit = onEdt(app.manager()::getCurrentFrame);
				DocumentFrame dormant = onEdt(() -> {
					preferences.setShowRowLines(true);
					ChartStyleCommands.applySheetGridVisibility(explicit.getGanttView(), false);
					ChartStyleCommands.applySheetGridVisibility(explicit.getResourceView(), true);
					return app.manager().addProjectFrame(newProject("Dormant row lines"));
				});
				assertNull(onEdt(() -> dormant.resourceView), "the dormant resource sheet is not open yet");
				assertSheetLines(explicit, false, true);

				SwingUtilities.invokeLater(() -> PreferencesDialogBox.showDialog(app.window(), preferences, null,
					null, PreferencesDialogBox.CATEGORY_DISPLAY));
				GuiAcceptanceSupport.await(() -> onEdt(() -> preferencesDialog() != null),
					"the real Preferences dialog did not open");
				PreferencesDialogBox dialog = onEdt(ResourceSheetGridlinesWorkspaceGuiAcceptanceTest::preferencesDialog);
				JCheckBox defaultLines = onEdt(() -> visibleCheckBox(dialog, UsabilityStrings.text("preferences.rowLines")));
				assertTrue(onEdt(defaultLines::isSelected));
				click(app, screenBounds(defaultLines));
				GuiAcceptanceSupport.await(() -> onEdt(() -> !defaultLines.isSelected()), "row-line default not changed");
				click(app, screenBounds(GuiAcceptanceSupport.findShowingButtonByText(dialog,
					UsabilityStrings.text("preferences.apply"))));
				GuiAcceptanceSupport.await(() -> onEdt(() -> !dialog.isShowing() && !preferences.isShowRowLines()),
					"Preferences Apply did not store the changed default");

				assertAll("applying a default does not change existing views",
					() -> assertSheetLines(explicit, false, true),
					() -> assertNull(onEdt(() -> dormant.resourceView),
						"applying a preference must not build an inactive sheet"));
				assertFalse(onEdt(() -> dormant.getResourceView().getSpreadSheet().isGridVisible()),
					"a newly opened resource view in an existing document must use the new default");
				DocumentFrame newDocument = onEdt(() -> app.manager().addProjectFrame(newProject("New row lines")));
				assertSheetLines(newDocument, false, false);
			} finally {
				onEdt(() -> { preferences.setShowRowLines(original); return null; });
			}
		}
	}

	@Test
	void physicalResourceFormatSurvivesNativeSaveAsAndReopenAtTheSamePath(@TempDir Path temp) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "a desktop is required");
		Project project = newProject("Saved resource row lines");
		Path target = temp.resolve("resource-gridlines.mpo");
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			var preferences = onEdt(app.manager()::getPreferences);
			boolean originalPreference = onEdt(preferences::isShowRowLines);
			try {
				DocumentFrame original = onEdt(app.manager()::getCurrentFrame);
				onEdt(() -> {
					preferences.setShowRowLines(true);
					ChartStyleCommands.applySheetGridVisibility(original.getGanttView(), true);
					return null;
				});
				chooseTab(app, "ViewRibbonTask.title");
				clickCommand(app, "RibbonResources");
				GuiAcceptanceSupport.await(() -> onEdt(() -> MenuActionConstants.ACTION_RESOURCES
					.equals(original.getTopViewId())), "Resource Sheet did not activate");
				chooseTab(app, "ResourceSheetFormatRibbonTask.title");
				clickCommand(app, "RibbonSheetGridlines");
				String gridlinesText = onEdt(() -> app.manager().getMenuManager().getString("RibbonSheetGridlines.text"));
				GuiAcceptanceSupport.await(() -> onEdt(() -> gridlinesDialog(gridlinesText) != null),
					"Resource Sheet Format did not open the gridline chooser");
				JDialog dialog = onEdt(() -> gridlinesDialog(gridlinesText));
				JCheckBox gridlines = onEdt(() -> visibleCheckBox(dialog, gridlinesText));
				assertTrue(onEdt(gridlines::isSelected));
				click(app, screenBounds(gridlines));
				GuiAcceptanceSupport.await(() -> onEdt(() -> !gridlines.isSelected()), "gridline checkbox did not clear");
				click(app, screenBounds(GuiAcceptanceSupport.findShowingButtonByText(dialog,
					UIManager.getString("OptionPane.okButtonText"))));
				GuiAcceptanceSupport.await(() -> onEdt(() -> !dialog.isShowing()
					&& !original.getResourceView().getSpreadSheet().isGridVisible()), "resource gridlines did not hide");
				assertSheetLines(original, true, false);

				UiServices.setFileChooserProvider((save, selected, owner) -> save ? target.toString() : null);
				chooseTab(app, "FileRibbonTask.title");
				click(app, screenBounds(awaitNamed(app, "officeBackstageNav-saveAs")));
				click(app, screenBounds(awaitNamed(app, "officeBackstageCommand-RibbonSaveProjectAs")));
				GuiAcceptanceSupport.await(() -> Files.isRegularFile(target) && onEdt(() ->
					!project.isDirty() && !app.manager().getJobQueue().hasExecutingJobs()), "native Save As did not finish");
				byte[] saved = Files.readAllBytes(target);

				close(app, project);
				DocumentFrame reopened = open(app, target);
				assertNotSame(project, reopened.getProject());
				assertSheetLines(reopened, true, false);
				close(app, reopened.getProject());
				assertArrayEquals(saved, Files.readAllBytes(target), "opening and closing must not rewrite the MPO");

				Path portable = Files.copy(target, temp.resolve("portable-copy.mpo"));
				DocumentFrame copy = open(app, portable);
				assertSheetLines(copy, true, true);
				close(app, copy.getProject());
				assertArrayEquals(saved, Files.readAllBytes(portable), "local row lines must not be embedded in the MPO");
			} finally {
				onEdt(() -> { preferences.setShowRowLines(originalPreference); return null; });
			}
		}
	}

	private static void assertSheetLines(DocumentFrame frame, boolean task, boolean resource) throws Exception {
		assertEquals(task, onEdt(() -> frame.getGanttView().getSpreadSheet().isGridVisible()),
			"the task sheet's independent row-line setting");
		assertEquals(resource, onEdt(() -> frame.getResourceView().getSpreadSheet().isGridVisible()),
			"the resource sheet's independent row-line setting");
	}

	private static PreferencesDialogBox preferencesDialog() {
		for (Window window : Window.getWindows())
			if (window instanceof PreferencesDialogBox dialog && dialog.isShowing()) return dialog;
		return null;
	}

	private static JDialog gridlinesDialog(String title) {
		for (Window window : Window.getWindows())
			if (window instanceof JDialog dialog && dialog.isShowing() && title.equals(dialog.getTitle())
					&& visibleCheckBox(dialog, title) != null) return dialog;
		return null;
	}

	private static JCheckBox visibleCheckBox(JDialog dialog, String text) {
		return UiComponentWalker.flatten(dialog).stream().filter(JCheckBox.class::isInstance)
			.map(JCheckBox.class::cast).filter(b -> b.isShowing() && text.equals(b.getText())).findFirst().orElse(null);
	}

	private static void chooseTab(GuiProjectWindow app, String resourceKey) throws Exception {
		var menu = MenuDefinitionSupport.menuBundle(Locale.getDefault());
		var tab = GuiAcceptanceSupport.findShowingButtonByText(app.window(), menu.getString(resourceKey));
		click(app, screenBounds(tab));
		if (!"FileRibbonTask.title".equals(resourceKey))
			GuiAcceptanceSupport.await(() -> onEdt(tab::isSelected), "ribbon tab not selected: " + resourceKey);
	}

	private static void clickCommand(GuiProjectWindow app, String id) throws Exception {
		click(app, screenBounds(RibbonGuiSupport.findVisibleOrExpand(app.robot(), app.window(), id)));
	}

	private static void click(GuiProjectWindow app, Rectangle bounds) throws Exception {
		var robot = app.robot();
		robot.mouseMove(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
		GuiAcceptanceSupport.await(() -> bounds.contains(MouseInfo.getPointerInfo().getLocation()),
			"the physical pointer did not reach the requested control");
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static AbstractButton awaitNamed(GuiProjectWindow app, String name) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> named(app, name) != null), "Backstage command not shown: " + name);
		return onEdt(() -> named(app, name));
	}

	private static AbstractButton named(GuiProjectWindow app, String name) {
		return UiComponentWalker.flatten(app.window()).stream().filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast).filter(b -> b.isShowing() && b.isEnabled() && name.equals(b.getName()))
			.findFirst().orElse(null);
	}

	private static DocumentFrame open(GuiProjectWindow app, Path target) throws Exception {
		GraphicManager manager = app.manager();
		onEdt(() -> { manager.openLocalProjectsSequentially(new String[] { target.toString() }); return null; });
		GuiAcceptanceSupport.await(() -> onEdt(() -> {
			DocumentFrame frame = manager.findFrameForProjectFile(target.toString());
			return frame != null && frame == manager.getCurrentFrame() && !manager.getJobQueue().hasExecutingJobs();
		}), "native file did not reopen: " + target.getFileName());
		return onEdt(() -> manager.findFrameForProjectFile(target.toString()));
	}

	private static void close(GuiProjectWindow app, Project project) throws Exception {
		GraphicManager manager = app.manager();
		onEdt(() -> { manager.closeProject(project); return null; });
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getFrameForProject(project) == null
			&& !manager.getJobQueue().hasExecutingJobs()), "native file did not close");
	}

	private static Project newProject(String name) {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("resource-gridlines", undo), undo);
		project.initialize(false, false);
		project.setName(name);
		ProjectFactory.getInstance().addProject(project, false, false);
		return project;
	}
}

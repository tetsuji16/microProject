/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JCheckBox;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JDialog;
import javax.swing.JList;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.WindowConstants;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.MicrosoftImporter;
import com.microproject.field.Field;
import com.microproject.ui.theme.ThemeManager;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.view.views.UsageDetailView;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.ribbon.RibbonController;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;
import com.microproject.util.UiServices;

/** Task Usage Format tab: detail-row toggles, the last-row guard and the Add Details dialog. */
class UsageDetailRibbonGuiAcceptanceTest {
	private MainRibbonFrame window;
	private GraphicManager manager;
	private boolean previousNewLook;
	private RibbonDisplayMode previousRibbonDisplayMode;

	@AfterEach
	void closeWindow() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (Window owned : Window.getWindows())
				if (owned instanceof JDialog dialog && dialog.isShowing()) dialog.dispose();
			if (manager != null) manager.cleanUp();
			if (window != null) window.dispose();
		});
		Environment.setNewLook(previousNewLook);
		if (previousRibbonDisplayMode != null) RibbonDisplayPreferences.save(previousRibbonDisplayMode);
	}

	@Test
	void costToggleLastRowGuardAndAddDetailsDialogWorkOnTaskUsage() throws Exception {
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for usage ribbon coverage.");
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		showProject(project());
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.isShowing() && manager.getCurrentFrame() != null),
			"project window did not become visible");

		AbstractButton viewTab = GuiAcceptanceSupport.findShowingButtonByText(window,
			ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title"));
		click(robot, screenBounds(viewTab));
		GuiAcceptanceSupport.await(() -> onEdt(viewTab::isSelected), "View tab click did not select the View ribbon");
		clickCommand(robot, "RibbonTaskUsageDetail");
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame().getActiveTopView() instanceof UsageDetailView),
			"Task Usage did not open");
		UsageDetailView view = onEdt(() -> (UsageDetailView) manager.getCurrentFrame().getActiveTopView());
		GuiAcceptanceSupport.await(() -> onEdt(() -> !visibleIds(view).isEmpty()), "usage detail rows did not initialize");

		AbstractButton formatTab = GuiAcceptanceSupport.findShowingButtonByText(window,
			ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("TaskUsageFormat.contextualTitle"));
		click(robot, screenBounds(formatTab));
		GuiAcceptanceSupport.await(() -> onEdt(formatTab::isSelected), "Task Usage Format tab click did not select the tab");

		// Cost toggles on and off again.
		boolean initial = onEdt(() -> view.isDetailFieldVisible("Field.cost"));
		clickCommand(robot, "RibbonUsageDetailCost");
		GuiAcceptanceSupport.await(() -> onEdt(() -> view.isDetailFieldVisible("Field.cost") != initial),
			"Cost toggle did not change the detail row");
		clickCommand(robot, "RibbonUsageDetailCost");
		GuiAcceptanceSupport.await(() -> onEdt(() -> view.isDetailFieldVisible("Field.cost") == initial),
			"second Cost toggle did not restore the detail row");

		// Hide every row but one; the last one cannot be removed.
		List<String> visible = onEdt(() -> visibleIds(view));
		assertFalse(visible.isEmpty(), "usage grid must show at least one detail row");
		for (int i = 0; i < visible.size() - 1; i++) {
			String id = visible.get(i);
			onEdt(() -> view.toggleDetailField(id));
		}
		List<String> remaining = onEdt(() -> visibleIds(view));
		assertEquals(1, remaining.size());
		String last = remaining.get(0);
		onEdt(() -> view.toggleDetailField(last));
		assertEquals(List.of(last), onEdt(() -> visibleIds(view)), "the last detail row must stay visible");

		// Add Details opens its (modal) dialog; the click returns once the mouse is released.
		clickCommand(robot, "RibbonUsageDetailsAdd");
		GuiAcceptanceSupport.await(() -> onEdt(() -> {
			for (Window w : Window.getWindows())
				if (w instanceof JDialog d && d.isShowing() && containsList(d.getContentPane())) return true;
			return false;
		}), "Add Details did not open its dialog");
	}

	@Test
	void selectedSplitButtonIsHighlightedAsOneControlInBothThemes() throws Exception {
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for ribbon coverage.");
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		boolean wasDark = ThemeManager.isDark();
		try {
			ThemeManager.applyTheme(false);
			showProject(project());
			Robot robot = new GuiRobot();
			robot.setAutoDelay(45);
			GuiAcceptanceSupport.await(() -> onEdt(() -> window.isShowing() && manager.getCurrentFrame() != null),
				"project window did not become visible");
			AbstractButton viewTab = GuiAcceptanceSupport.findShowingButtonByText(window,
				ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title"));
			click(robot, screenBounds(viewTab));
			GuiAcceptanceSupport.await(() -> onEdt(viewTab::isSelected), "View tab click did not select the View ribbon");
			clickCommand(robot, "RibbonTaskUsageDetail");
			for (boolean dark : new boolean[] { false, true }) {
				ThemeManager.applyTheme(dark);
				String theme = dark ? "dark" : "light";
				AbstractButton usage = RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonTaskUsageDetail");
				GuiAcceptanceSupport.await(() -> onEdt(usage::isSelected), "Task Usage is not shown as selected");
				Rectangle bounds = screenBounds(usage);
				Rectangle arrow = onEdt(() -> FlatUiSupport.ribbonSplitArrowBounds(usage));
				Point arrowEnd = new Point(bounds.x + arrow.x + arrow.width - 4, bounds.y + arrow.y + arrow.height - 5);
				Color selected = onEdt(() -> FlatUiSupport.commandButtonSelectedBackground(usage));
				robot.mouseMove(bounds.x + bounds.width / 2, bounds.y + 300);
				robot.waitForIdle();
				GuiAcceptanceSupport.await(() -> selected.equals(robot.getPixelColor(arrowEnd.x, arrowEnd.y))
					&& selected.equals(robot.getPixelColor(bounds.x + 4, bounds.y + 4)),
					"the selected color must cover the body and the arrow side: " + theme);
				captureRibbon(robot, theme + "-selected");
				robot.mouseMove(bounds.x + bounds.width / 3, bounds.y + bounds.height / 2);
				robot.waitForIdle();
				captureRibbon(robot, theme + "-body-hovered");
				robot.mouseMove(arrowEnd.x, arrowEnd.y);
				robot.waitForIdle();
				captureRibbon(robot, theme + "-arrow-hovered");
				robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
				robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
				GuiAcceptanceSupport.await(() -> onEdt(() -> Boolean.TRUE.equals(
					usage.getClientProperty(FlatUiSupport.POPUP_OPEN_PROPERTY))), "the arrow did not open its menu");
				captureRibbon(robot, theme + "-menu-open");
				robot.keyPress(KeyEvent.VK_ESCAPE);
				robot.keyRelease(KeyEvent.VK_ESCAPE);
				GuiAcceptanceSupport.await(() -> onEdt(() -> !Boolean.TRUE.equals(
					usage.getClientProperty(FlatUiSupport.POPUP_OPEN_PROPERTY))), "Escape did not close the menu");
			}
		} finally {
			ThemeManager.applyTheme(wasDark);
		}
	}

	private void captureRibbon(Robot robot, String name) throws Exception {
		Rectangle bounds = onEdt(() -> window.getBounds());
		Path directory = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/reports/guiTest-artifacts"));
		Files.createDirectories(directory);
		ImageIO.write(robot.createScreenCapture(new Rectangle(bounds.x + 8, bounds.y, bounds.width - 16, 260)), "png",
			directory.resolve("split-button-" + name + ".png").toFile());
	}

	@Test
	void robotTogglesUsageGridlinesOnTopAndSplitWithoutChangingTheOtherPane() throws Exception {
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for usage gridlines.");
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		Project project = project();
		var resource = project.getResourcePool().createScriptedResource();
		resource.setName("Usage gridlines resource");
		for (var task : project.getTasks())
			if (task instanceof NormalTask normal)
				AssignmentService.getInstance().newAssignment(normal, resource, 1D, 0L, this);
		showProject(project);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.isShowing() && manager.getCurrentFrame() != null),
			"project window did not become visible");
		DocumentFrame frame = onEdt(manager::getCurrentFrame);

		assertTopUsageGridlines(robot, frame, MenuActionConstants.ACTION_TASK_USAGE_DETAIL, "TaskUsageFormat.contextualTitle");
		assertTopUsageGridlines(robot, frame, MenuActionConstants.ACTION_RESOURCE_USAGE_DETAIL, "ResourceUsageFormat.contextualTitle");
		assertSplitUsageGridlines(robot, frame, MenuActionConstants.ACTION_GANTT, MenuActionConstants.ACTION_TASK_USAGE);
		assertSplitUsageGridlines(robot, frame, MenuActionConstants.ACTION_RESOURCES, MenuActionConstants.ACTION_RESOURCE_USAGE);
	}

	@Test
	void firstNativeSaveAsPersistsUsageGridlinesForNewAndImportedDocuments(@TempDir Path temp) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Save As.");
		previousNewLook = Environment.isNewLook();
		for (boolean imported : new boolean[] { false, true }) {
			Project project = imported ? importedUsageProject(temp) : project();
			Path target = temp.resolve(imported ? "imported.mpo" : "new.mpo");
			ProjectFactory.getInstance().addProject(project, false, false);
			try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
				GraphicManager mgr = app.manager();
				UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
					@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) {
						return save ? target.toString() : null;
					}
				});
				SwingUtilities.invokeAndWait(() -> {
					mgr.preferences = new GlobalPreferences() {
						@Override public boolean isShowRowLines() { return true; }
					};
					DocumentFrame frame = mgr.getCurrentFrame();
					frame.activateView(MenuActionConstants.ACTION_TASK_USAGE_DETAIL);
					var view = (UsageDetailView) frame.getActiveTopView();
					ChartStyleCommands.applySheetGridVisibility(view, false);
					assertFalse(view.getSpreadSheet().isGridVisible());
					frame.activateGanttView(); // only the active Gantt view is constructed on reopen
					project.setDirty(true);
					org.junit.jupiter.api.Assertions.assertTrue(mgr.saveLocalProject(true));
				});
				GuiAcceptanceSupport.await(() -> Files.isRegularFile(target)
					&& onEdt(() -> !project.isDirty() && !mgr.getJobQueue().hasExecutingJobs()),
					"the desktop Save As did not complete: " + target.getFileName());

				SwingUtilities.invokeAndWait(() -> mgr.closeProject(project));
				GuiAcceptanceSupport.await(() -> onEdt(() -> mgr.getFrameForProject(project) == null),
					"the saved project did not close");
				SwingUtilities.invokeAndWait(() -> mgr.openLocalProjectsSequentially(new String[] { target.toString() }));
				GuiAcceptanceSupport.await(() -> onEdt(() -> {
					DocumentFrame reopened = mgr.findFrameForProjectFile(target.toString());
					return reopened != null && reopened.getProject() != project
							&& reopened.getProject().getCollaborationSession() != null
							&& !mgr.getJobQueue().hasExecutingJobs();
				}), "the saved MPO did not reopen");
				SwingUtilities.invokeAndWait(() -> {
					DocumentFrame reopened = mgr.findFrameForProjectFile(target.toString());
					assertFalse(reopened.getTaskUsageDetailView().getSpreadSheet().isGridVisible(),
						"the first save must persist settings for " + target.getFileName());
					mgr.closeProject(reopened.getProject());
				});
				GuiAcceptanceSupport.await(() -> onEdt(() -> mgr.findFrameForProjectFile(target.toString()) == null),
					"the reopened project did not close");
			}
		}
	}

	private static Project importedUsageProject(Path temp) throws Exception {
		Path sample = Path.of(System.getProperty("microproject.project.dir", "."), "samples", "sampledata.mpp");
		Path imported = Files.copy(sample, temp.resolve("usage-import.mpp"));
		MicrosoftImporter importer = new MicrosoftImporter();
		importer.setFileName(imported.toString());
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.importFile();
		Project project = importer.getProject();
		project.setFileName(imported.toString());
		return project;
	}

	private void assertTopUsageGridlines(Robot robot, DocumentFrame frame, String viewId, String tabKey) throws Exception {
		UsageDetailView view = onEdt(() -> {
			frame.activateView(viewId);
			var usage = (UsageDetailView) frame.getActiveTopView();
			usage.setSpreadsheetGridVisible(true);
			return usage;
		});
		AbstractButton format = GuiAcceptanceSupport.findShowingButtonByText(window,
			ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString(tabKey));
		click(robot, screenBounds(format));
		GuiAcceptanceSupport.await(() -> onEdt(format::isSelected), "Format tab did not select for " + viewId);
		clickCommand(robot, "RibbonSheetGridlines");
		GuiAcceptanceSupport.await(() -> onEdt(() -> showingGridlinesDialog() != null),
			"Gridlines dialog did not open for " + viewId);
		JDialog dialog = onEdt(UsageDetailRibbonGuiAcceptanceTest::showingGridlinesDialog);
		JCheckBox box = onEdt(() -> findCheckBox(dialog));
		click(robot, screenBounds(box));
		AbstractButton ok = GuiAcceptanceSupport.findShowingButtonByText(dialog, UIManager.getString("OptionPane.okButtonText"));
		click(robot, screenBounds(ok));
		GuiAcceptanceSupport.await(() -> onEdt(() -> !dialog.isShowing() && !view.getSpreadSheet().isGridVisible()),
			"Gridlines dialog did not update " + viewId);
		assertFalse(onEdt(view::isSpreadsheetGridVisible));
	}

	private void assertSplitUsageGridlines(Robot robot, DocumentFrame frame, String top, String split) throws Exception {
		UsageDetailView bottom = onEdt(() -> {
			frame.activateView(top);
			frame.getTopSpreadSheet().setRowSelectionInterval(0, 0);
			frame.activateView(split);
			var view = (UsageDetailView) frame.getActiveBottomView();
			view.setSpreadsheetGridVisible(true);
			return view;
		});
		var topSheet = onEdt(frame::getTopSpreadSheet);
		boolean topGridlines = onEdt(topSheet::isGridVisible);
		var bottomSheet = bottom.getSpreadSheet();
		GuiAcceptanceSupport.await(() -> onEdt(() -> bottomSheet.isShowing() && bottomSheet.getRowCount() > 0),
			"split must show a grid row before invoking Gridlines: " + split);
		Point screen = onEdt(bottomSheet::getLocationOnScreen);
		Rectangle cell = onEdt(() -> bottomSheet.getCellRect(0, 0, true));
		robot.mouseMove(screen.x + cell.x + Math.min(10, cell.width / 2),
			screen.y + cell.y + Math.min(10, cell.height / 2));
		robot.mousePress(InputEvent.BUTTON3_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK);
		GuiAcceptanceSupport.await(() -> onEdt(() -> popupGridlines(bottom) != null),
			"split must offer a visible Gridlines checkbox: " + split);
		click(robot, screenBounds(onEdt(() -> popupGridlines(bottom))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> !bottomSheet.isGridVisible()), "Gridlines did not update " + split);
		assertFalse(onEdt(bottom::isSpreadsheetGridVisible));
		assertEquals(topGridlines, onEdt(topSheet::isGridVisible), "the split popup must not change the top sheet");
	}

	private static JCheckBoxMenuItem popupGridlines(UsageDetailView view) {
		var popup = view.getSpreadSheet().getPopup();
		if (popup != null && popup.isShowing()) {
			for (Component item : popup.getComponents())
				if (item instanceof JCheckBoxMenuItem checkbox
						&& MenuActionConstants.ACTION_SHEET_GRIDLINES.equals(item.getName()))
					return checkbox;
		}
		return null;
	}

	private static JDialog showingGridlinesDialog() {
		for (Window window : Window.getWindows())
			if (window instanceof JDialog dialog && dialog.isShowing() && findCheckBox(dialog) != null)
				return dialog;
		return null;
	}

	private static JCheckBox findCheckBox(Container container) {
		for (Component item : container.getComponents()) {
			if (item instanceof JCheckBox checkbox) return checkbox;
			if (item instanceof Container child) {
				JCheckBox nested = findCheckBox(child);
				if (nested != null) return nested;
			}
		}
		return null;
	}

	private static boolean containsList(Container container) {
		for (Component c : container.getComponents()) {
			if (c instanceof JList<?>) return true;
			if (c instanceof Container child && containsList(child)) return true;
		}
		return false;
	}

	private static List<String> visibleIds(UsageDetailView view) {
		List<String> ids = new ArrayList<>();
		if (view.getTimeSpreadSheet() == null) return ids;
		for (Object selected : view.getTimeSpreadSheet().getSelectedFieldArray())
			if (selected instanceof Field field) ids.add(field.getId());
		return ids;
	}

	private void showProject(Project project) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject - usage detail acceptance", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			RibbonController ribbon = findRibbonController(window);
			if (ribbon == null) throw new AssertionError("application ribbon controller was not installed");
			ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
			manager.addProjectFrame(project);
			window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
			window.setSize(1600, 700);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(false);
			window.setVisible(true);
			window.toFront();
			window.requestFocus();
		});
	}

	private static Project project() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("usage-detail", undo), undo);
		project.initialize(false, false);
		for (int index = 0; index < 3; index++) {
			NormalTask task = project.createScriptedTask();
			task.setName("Usage task " + index);
			project.connectTask(task);
			project.getTaskOutlines().addToAll(task, null);
		}
		return project;
	}

	private void clickCommand(Robot robot, String commandId) throws Exception {
		AbstractButton button = RibbonGuiSupport.findVisibleOrExpand(robot, window, commandId);
		click(robot, screenBounds(button));
	}

	private static RibbonController findRibbonController(Container container) {
		for (Component component : container.getComponents()) {
			if (component instanceof RibbonController ribbon) return ribbon;
			if (component instanceof Container child) {
				RibbonController found = findRibbonController(child);
				if (found != null) return found;
			}
		}
		return null;
	}
}

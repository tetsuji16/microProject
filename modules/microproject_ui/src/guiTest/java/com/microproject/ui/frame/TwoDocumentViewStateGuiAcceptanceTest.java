/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.Callable;

import javax.swing.AbstractButton;
import javax.swing.JMenu;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.options.CalendarOption;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiPhysicalRouteAdapter;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.views.ResourceView;
import com.microproject.undo.DataFactoryUndoController;

/** #403, #411: what one view or project window filters, sorts and edits never disturbs another one. */
class TwoDocumentViewStateGuiAcceptanceTest {
	private GraphicManager manager;
	private Robot robot;

	@Test
	void filterSortAndUndoStayWithTheirWindowWhenTheOtherOneChangesAndCloses() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Project alpha = project("View state Alpha");
		Project beta = project("View state Beta");
		try (var application = GuiProjectWindow.open(alpha)) {
			manager = application.manager();
			robot = application.robot();
			DocumentFrame a = onEdt(manager::getCurrentFrame);
			DocumentFrame b = onEdt(() -> manager.addProjectFrame(beta));
			arrange(a, b);
			List<String> all = List.of("Finished", "Open");
			assertEquals(all, rows(a));
			assertEquals(all, rows(b));

			bringToFront(a);
			chooseFilter(a, "Filter.IncompleteTasks");
			awaitRows(a, List.of("Open"));
			assertEquals(all, rows(b), "the other window keeps its rows");
			bringToFront(b);
			assertEquals(all, rows(b), "activating the other window does not bring the filter along");
			chooseFilter(b, "Filter.CompletedTasks");
			awaitRows(b, List.of("Finished"));
			assertEquals(List.of("Open"), rows(a));
			robot.waitForIdle();
			assertEquals(Messages.getString("Filter.IncompleteTasks"), filterLabel(a), "each ribbon names its own filter");
			assertEquals(Messages.getString("Filter.CompletedTasks"), filterLabel(b));
			DialogScreenshotArtifacts.captureScreen(
				GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds(), "two-documents-two-filters");

			bringToFront(a);
			assertEquals(List.of("Open"), rows(a), "returning to a window keeps its filter");
			retype(a, "Open", "Renamed");
			awaitRows(a, List.of("Renamed"));
			assertEquals(List.of("Finished"), rows(b));
			assertEquals(List.of("Finished", "Open"), taskNames(beta));

			showResources(a);
			showResources(b);
			assertEquals(List.of("Bravo", "Alpha"), rows(a));
			bringToFront(a);
			clickNameHeader(a);
			awaitRows(a, List.of("Alpha", "Bravo"));
			bringToFront(b);
			retype(b, "Alpha", "Aaron"); // a change makes the other window read its rows again
			awaitRows(b, List.of("Bravo", "Aaron"));
			assertEquals(List.of("Alpha", "Bravo"), rows(a));

			onEdt(() -> {
				beta.markSaved();
				Window window = SwingUtilities.getWindowAncestor(b);
				window.dispatchEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSING));
				return null;
			});
			GuiAcceptanceSupport.await(() -> manager.getFrameForProject(beta) == null, "the second project window must close");
			bringToFront(a);
			assertEquals(List.of("Alpha", "Bravo"), rows(a), "closing the other window keeps this one sorted");
			shortcut(KeyEvent.VK_Z);
			GuiAcceptanceSupport.await(() -> taskNames(alpha).equals(List.of("Finished", "Open")),
				"Ctrl+Z must take back the edit of this window");
			shortcut(KeyEvent.VK_Y);
			GuiAcceptanceSupport.await(() -> taskNames(alpha).equals(List.of("Finished", "Renamed")),
				"Ctrl+Y must repeat the edit of this window");
		}
	}

	@Test
	void viewsOfOneDocumentShareTheTasksButNotTheirFilter() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Project project = project("One document");
		try (var application = GuiProjectWindow.open(project)) {
			manager = application.manager();
			robot = application.robot();
			DocumentFrame document = onEdt(manager::getCurrentFrame);
			activate(document, MenuActionConstants.ACTION_NETWORK);
			var network = onEdt(() -> document.getActiveTopView().getCache());
			activate(document, MenuActionConstants.ACTION_GANTT);
			bringToFront(document);
			chooseFilter(document, "Filter.IncompleteTasks");
			awaitRows(document, List.of("Open"));
			assertEquals(List.of("Finished", "Open"), onEdt(() -> names(network)), "the network keeps its own rows");

			click(onEdt(document::getActiveSpreadSheet), onEdt(() -> document.getActiveSpreadSheet().getCellRect(0, 0, true)));
			activate(document, MenuActionConstants.ACTION_TASK_USAGE);
			var usage = onEdt(() -> document.getActiveBottomView().getSpreadSheet());
			assertEquals(List.of("Open"), onEdt(() -> names(usage)), "the lower view shows the selected task");
			SpreadSheet table = onEdt(document::getTopSpreadSheet);
			retype(table, "Open", "Renamed");
			for (int step = 0; step < 3; step++) {
				String name = step == 1 ? "Open" : "Renamed"; // typed, undone, repeated
				awaitRows(document, List.of(name));
				GuiAcceptanceSupport.awaitMultiClickIntervalElapsed(robot);
				click(table, onEdt(() -> table.getCellRect(0, 0, true))); // Enter went on to the next row
				GuiAcceptanceSupport.await(() -> names(usage).equals(List.of(name))
					&& names(network).equals(List.of("Finished", name)), "every view must show " + name);
				if (step < 2) shortcut(step == 0 ? KeyEvent.VK_Z : KeyEvent.VK_Y);
			}

			activate(document, MenuActionConstants.ACTION_NO_SUB_WINDOW);
			awaitRows(document, List.of("Renamed"));
			retype(table, "Renamed", "Last");
			awaitRows(document, List.of("Last"));
			assertEquals(List.of("Finished", "Last"), onEdt(() -> names(network)));
			shortcut(KeyEvent.VK_Z);
			awaitRows(document, List.of("Renamed"));
		}
	}

	private static void activate(DocumentFrame document, String view) throws Exception {
		onEdt(() -> {
			document.activateView(view);
			SwingUtilities.getWindowAncestor(document).validate();
			return null;
		});
	}

	/** Side by side where the desktop has room for two ribbons, otherwise both on the whole desktop. */
	private void arrange(DocumentFrame a, DocumentFrame b) throws Exception {
		Rectangle area = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
		boolean room = area.width >= 2400;
		onEdt(() -> {
			int width = room ? area.width / 2 : area.width;
			SwingUtilities.getWindowAncestor(a).setBounds(area.x, area.y, width, area.height);
			SwingUtilities.getWindowAncestor(b).setBounds(area.x + (room ? width : 0), area.y, width, area.height);
			return null;
		});
		GuiAcceptanceSupport.await(() -> a.isShowing() && b.isShowing() && a.getActiveSpreadSheet() != null
			&& b.getActiveSpreadSheet() != null, "both project windows must show their task table");
	}

	private void bringToFront(DocumentFrame document) throws Exception {
		Window window = SwingUtilities.getWindowAncestor(document);
		onEdt(() -> {
			window.toFront();
			window.requestFocus();
			manager.activateDocumentWindow(document);
			return null;
		});
		GuiAcceptanceSupport.await(() -> window.isActive() && manager.getCurrentFrame() == document,
			"the window of " + document.getProject().getName() + " must become active");
	}

	private void chooseFilter(DocumentFrame document, String filter) throws Exception {
		var ribbon = ((MainRibbonFrame) SwingUtilities.getWindowAncestor(document)).getRibbonPanel();
		String view = ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title");
		WindowAcceptanceAssertions.clickComponent(robot, button(ribbon, view));
		AbstractButton chooser = GuiPhysicalRouteAdapter.visibleButton(robot, ribbon, "RibbonChooseFilter");
		JPopupMenu popup = chooser instanceof JMenu menu ? menu.getPopupMenu()
			: (JPopupMenu) chooser.getClientProperty("MicroProject.ribbon.controlMenu");
		var arrow = (AbstractButton) chooser.getClientProperty("MicroProject.ribbon.controlMenuButton");
		WindowAcceptanceAssertions.clickComponent(robot, arrow == null ? chooser : arrow);
		GuiAcceptanceSupport.await(popup::isShowing, "the filter list must open");
		WindowAcceptanceAssertions.clickComponent(robot, button(popup, Messages.getString(filter)));
	}

	/** A narrow ribbon folds the group into a popup, so the button need not be on the screen. */
	private static String filterLabel(DocumentFrame document) throws Exception {
		var ribbon = ((MainRibbonFrame) SwingUtilities.getWindowAncestor(document)).getRibbonPanel();
		return onEdt(() -> UiComponentWalker.flatten(ribbon).stream().filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast).filter(one -> "RibbonChooseFilter".equals(one.getActionCommand())
				|| "RibbonChooseFilter".equals(one.getName())).findFirst().orElseThrow().getText());
	}

	private static AbstractButton button(java.awt.Container root, String text) throws Exception {
		return onEdt(() -> UiComponentWalker.flatten(root).stream().filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast).filter(one -> one.isShowing() && text.equals(one.getText()))
			.findFirst().orElseThrow());
	}

	private void showResources(DocumentFrame document) throws Exception {
		bringToFront(document);
		SwingUtilities.invokeLater(document::activateResourceView);
		GuiAcceptanceSupport.await(() -> noticeShowing() || document.getActiveTopView() instanceof ResourceView,
			"the Resource Sheet must become active");
		robot.waitForIdle();
		if (onEdt(TwoDocumentViewStateGuiAcceptanceTest::noticeShowing)) { // shown once for ordinary projects
			robot.keyPress(KeyEvent.VK_ENTER);
			robot.keyRelease(KeyEvent.VK_ENTER);
		}
		GuiAcceptanceSupport.await(() -> !noticeShowing() && document.getActiveTopView() instanceof ResourceView,
			"the Resource Sheet notice must close");
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "Resource Sheet painted");
	}

	private static boolean noticeShowing() {
		return java.util.Arrays.stream(Window.getWindows()).anyMatch(one -> one instanceof java.awt.Dialog && one.isShowing());
	}

	private void clickNameHeader(DocumentFrame document) throws Exception {
		SpreadSheet sheet = onEdt(document::getActiveSpreadSheet);
		Rectangle header = onEdt(() -> sheet.getTableHeader().getHeaderRect(nameColumn(sheet)));
		click(sheet.getTableHeader(), header);
	}

	private void retype(DocumentFrame document, String name, String replacement) throws Exception {
		retype(onEdt(document::getActiveSpreadSheet), name, replacement);
	}

	private void retype(SpreadSheet sheet, String name, String replacement) throws Exception {
		Rectangle cell = onEdt(() -> sheet.getCellRect(names(sheet).indexOf(name), nameColumn(sheet), true));
		click(sheet, cell);
		GuiAcceptanceSupport.await(sheet::isFocusOwner, "the clicked table must own the keyboard");
		for (int i = 0; i < replacement.length(); i++) {
			char character = replacement.charAt(i);
			if (Character.isUpperCase(character)) robot.keyPress(KeyEvent.VK_SHIFT);
			robot.keyPress(KeyEvent.getExtendedKeyCodeForChar(character));
			robot.keyRelease(KeyEvent.getExtendedKeyCodeForChar(character));
			if (Character.isUpperCase(character)) robot.keyRelease(KeyEvent.VK_SHIFT);
			if (i == 0) GuiAcceptanceSupport.await(sheet::isEditing, "typing must open the cell editor");
		}
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "Enter must finish the edit");
	}

	private void shortcut(int key) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(key);
		robot.keyRelease(key);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.waitForIdle();
	}

	private void click(java.awt.Component component, Rectangle area) throws Exception {
		java.awt.Point origin = onEdt(component::getLocationOnScreen);
		robot.mouseMove(origin.x + area.x + Math.min(60, area.width / 2), origin.y + area.y + area.height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private static void awaitRows(DocumentFrame document, List<String> expected) throws Exception {
		GuiAcceptanceSupport.await(() -> names(document.getTopSpreadSheet()).equals(expected),
			document.getProject().getName() + " must show " + expected);
	}

	private static List<String> rows(DocumentFrame document) throws Exception {
		return onEdt(() -> names(document.getTopSpreadSheet()));
	}

	private static List<String> names(SpreadSheet sheet) {
		List<String> names = new ArrayList<>();
		for (int row = 0; row < sheet.getRowCount(); row++) {
			var node = sheet.getNodeAtViewRow(row);
			if (node != null && node.getImpl() instanceof Task task) names.add(task.getName());
			else if (node != null && node.getImpl() instanceof Resource resource) names.add(resource.getName());
		}
		return names;
	}

	private static List<String> names(NodeModelCache cache) {
		List<String> names = new ArrayList<>();
		for (var row : cache.getVisibleNodes().getProjectionIndex().nodes())
			if (row.getNode().getImpl() instanceof Task task) names.add(task.getName());
		return names;
	}

	private static int nameColumn(SpreadSheet sheet) {
		for (int column = 0; column < sheet.getColumnCount(); column++) if (sheet.isNameFieldColumn(column)) return column;
		throw new AssertionError("the table shows no name column");
	}

	private static List<String> taskNames(Project project) {
		return project.getTaskList().stream().map(Task::getName).toList();
	}

	private static Project project(String name) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool(name, undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setName(name);
		for (String resource : List.of("Bravo", "Alpha")) pool.createScriptedResource().setName(resource);
		for (String taskName : List.of("Finished", "Open")) {
			NormalTask task = project.createScriptedTask();
			task.setName(taskName);
			task.setDuration(CalendarOption.getInstance().getMillisPerDay());
		}
		((NormalTask) project.getTaskList().get(0)).setPercentComplete(1D);
		project.recalculate();
		undo.clear();
		assertTrue(project.getTaskList().size() == 2);
		return project;
	}

	private static <T> T onEdt(Callable<T> read) throws Exception {
		Object[] value = new Object[1];
		Exception[] failure = new Exception[1];
		SwingUtilities.invokeAndWait(() -> {
			try { value[0] = read.call(); } catch (Exception e) { failure[0] = e; }
		});
		if (failure[0] != null) throw failure[0];
		@SuppressWarnings("unchecked") T result = (T) value[0];
		return result;
	}
}

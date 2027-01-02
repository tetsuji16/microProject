/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Predicate;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JList;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.ui.dialog.CriticalChainStatusDialogBox;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.view.model.cache.ViewNodeModelCache;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.views.CriticalChainGraphPanel;
import com.microproject.undo.DataFactoryUndoController;

class CcpmRelatedJourneyGuiAcceptanceTest {
	private static final long DAY = 28_800_000L;

	@Test
	@GuiJourney(GuiJourney.InputMechanism.DIALOG_ROW_JUMP)
	void relatedTasksAreFollowedFromSheetToNetworkToChartAndBack() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Project project = project();
		List<NormalTask> tasks = project.getTaskList().stream().map(NormalTask.class::cast).toList();
		NormalTask design = tasks.get(0);
		NormalTask build = tasks.get(1);
		NormalTask review = tasks.get(3);
		try (var window = GuiProjectWindow.open(project)) {
			window.activate();
			Robot robot = window.robot();
			DocumentFrame frame = onEdt(() -> window.manager().getCurrentFrame());
			long revision = onEdt(() -> project.getMutationState().revision());
			boolean dirty = onEdt(project::needsSaving);
			boolean undo = onEdt(() -> project.getUndoController().canUndo());
			long finish = onEdt(design::getEnd);

			// Table: selecting a row explains it and marks the related rows.
			SwingUtilities.invokeAndWait(() -> assertTrue(frame.activateView(MenuActionConstants.ACTION_CCPM_MANAGEMENT)));
			SpreadSheet sheet = onEdt(frame::getTopSpreadSheet);
			click(robot, onEdt(() -> row(sheet, frame, build)), 1);
			GuiAcceptanceSupport.await(() -> onEdt(() -> ((Map<?,?>) sheet.getClientProperty("ccpm.marks")).size() > 0),
				"no related rows were marked");
			capture(robot, window.window(), "1-table");

			// Network: the same task is selected there; another node selects its row.
			click(robot, onEdt(() -> bounds(find(window.window(), "ccpm.selection.network"))), 1);
			GuiAcceptanceSupport.await(() -> onEdt(() -> graph(window.window()) != null
				&& ("task:" + build.getUniqueId()).equals(graph(window.window()).getSelectedNodeKey())),
				"the network did not select the table's task");
			CriticalChainGraphPanel graph = onEdt(() -> graph(window.window()));
			capture(robot, window.window(), "2-network");
			SwingUtilities.invokeAndWait(() -> {
				Point hidden = graph.screenPointForNode("task:" + design.getUniqueId());
				SwingUtilities.convertPointFromScreen(hidden, graph);
				graph.scrollRectToVisible(new Rectangle(hidden.x - 100, hidden.y - 60, 200, 120));
			});
			robot.waitForIdle();
			capture(robot, window.window(), "2b-network-conflict");
			Point node = onEdt(() -> graph.screenPointForNode("task:" + design.getUniqueId()));
			click(robot, new Rectangle(node.x - 1, node.y - 1, 2, 2), 1);
			GuiAcceptanceSupport.await(() -> onEdt(() -> ("task:" + design.getUniqueId()).equals(graph.getSelectedNodeKey())),
				"the node was not selected");

			// Analysing again keeps the chosen node and its row, not the task the view was opened with.
			var embedded = onEdt(() -> (CriticalChainStatusDialogBox) ((javax.swing.JComponent) find(window.window(),
				component -> component instanceof javax.swing.JComponent panel && panel.getClientProperty(
					CriticalChainStatusDialogBox.EMBEDDED_DIALOG_PROPERTY) != null)).getClientProperty(
						CriticalChainStatusDialogBox.EMBEDDED_DIALOG_PROPERTY));
			SwingUtilities.invokeAndWait(embedded::refreshEmbeddedNetwork);
			GuiAcceptanceSupport.await(() -> onEdt(() -> graph(window.window()) != null && graph(window.window()) != graph
				&& graph(window.window()).getSelectedNodeKey() != null), "the network was not analysed again");
			CriticalChainGraphPanel again = onEdt(() -> graph(window.window()));
			assertEquals("task:" + design.getUniqueId(), onEdt(again::getSelectedNodeKey));
			assertEquals(design, onEdt(() -> sheet.singleSelectedNode().getImpl()));

			// A node whose row is filtered out says so instead of leaving another row selected silently.
			NormalTask filtered = tasks.get(5);
			SwingUtilities.invokeAndWait(() -> {
				var cache = (ViewNodeModelCache) sheet.getCache();
				var transformer = (com.microproject.ui.view.model.transform.NodeCacheTransformer) cache.getVisibleNodes()
					.getTransformer();
				transformer.setCcpmTaskFilter(value -> value.getImpl() != filtered);
				cache.update();
				again.selectTask(filtered.getUniqueId());
			});
			assertTrue(onEdt(() -> find(window.window(), component -> component instanceof javax.swing.JLabel label
				&& label.isShowing() && UsabilityStrings.text("ccpm.impact.hidden").equals(label.getText())) != null),
				"no hidden-row message");
			SwingUtilities.invokeAndWait(() -> {
				var cache = (ViewNodeModelCache) sheet.getCache();
				((com.microproject.ui.view.model.transform.NodeCacheTransformer) cache.getVisibleNodes().getTransformer())
					.setCcpmTaskFilter(null);
				cache.update();
				again.selectTask(design.getUniqueId());
			});
			SwingUtilities.invokeAndWait(() -> assertTrue(frame.activateView(MenuActionConstants.ACTION_CCPM_MANAGEMENT)));
			GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.singleSelectedNode() != null
				&& sheet.singleSelectedNode().getImpl() == design), "the node's row was not selected");

			// A sorted and scrolled sheet: ending the reveal restores selection and scroll position.
			SwingUtilities.invokeAndWait(() -> {
				assertTrue(frame.activateView(MenuActionConstants.ACTION_GANTT));
				var cache = (ViewNodeModelCache) sheet.getCache();
				cache.getViewTransformer().setUserSorter("Sorter.Name", true);
				cache.update();
				select(sheet, frame, tasks.get(tasks.size() - 1));
				sheet.scrollRectToVisible(sheet.getCellRect(sheet.getRowCount() - 1, 0, true));
			});
			var viewport = (javax.swing.JViewport) onEdt(() -> sheet.getParent());
			Point scrolled = onEdt(viewport::getViewPosition);
			assertTrue(scrolled.y > 0, "the fixture must be long enough to scroll");

			// Chart: selecting only reports; the button shows the task.
			SwingUtilities.invokeLater(() -> CriticalChainStatusDialogBox.show(window.window(), project,
				CriticalChainStatusDialogBox.Surface.BUFFER_STATUS));
			Window dialog = openDialog(robot, project, "task", 0);
			assertEquals(tasks.get(tasks.size() - 1), onEdt(() -> sheet.singleSelectedNode().getImpl()),
				"selecting a bar must not move the sheet");
			capture(robot, dialog, "3-chart");
			click(robot, onEdt(() -> bounds(find(dialog, "ccpm.trend.show"))), 1);
			GuiAcceptanceSupport.await(() -> onEdt(() -> !dialog.isShowing()
				&& sheet.singleSelectedNode() != null && sheet.singleSelectedNode().getImpl() == review),
				"the bar's task was not revealed");
			assertRowsLevel(frame, sheet);
			SwingUtilities.invokeAndWait(() -> frame.getGanttView().setDividerLocation(
				frame.getGanttView().getDividerLocation() + 80));
			robot.waitForIdle();
			assertRowsLevel(frame, sheet);
			robot.delay(2_000);
			assertEquals(List.of(), onEdt(CcpmRelatedJourneyGuiAcceptanceTest::emptyToolTips));
			capture(robot, window.window(), "4-revealed");
			click(robot, onEdt(() -> bounds(find(window.window(), "ccpm.navigation.restore"))), 1);
			GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.singleSelectedNode() != null
				&& sheet.singleSelectedNode().getImpl() == tasks.get(tasks.size() - 1)
				&& viewport.getViewPosition().equals(scrolled)), "selection and scroll position were not restored");
			robot.waitForIdle();
			assertRowsLevel(frame, sheet);

			// Several tasks in one bar are chosen from a list, with names still masked.
			SwingUtilities.invokeAndWait(() -> PrivacyDisplayMode.toggle(project));
			try {
				SwingUtilities.invokeLater(() -> CriticalChainStatusDialogBox.show(window.window(), project,
					CriticalChainStatusDialogBox.Surface.BUFFER_STATUS));
				Window masked = openDialog(robot, project, "task", 1);
				click(robot, onEdt(() -> bounds(find(masked, "ccpm.trend.show"))), 1);
				GuiAcceptanceSupport.await(() -> onEdt(() -> chooser() != null), "the chooser did not open");
				JList<?> list = onEdt(() -> (JList<?>) find(chooser(), "ccpm.trend.choose"));
				assertEquals(2, onEdt(() -> list.getModel().getSize()).intValue());
				assertFalse(onEdt(() -> list.getModel().getElementAt(0).toString()).contains("Test"));
				GuiAcceptanceSupport.await(() -> onEdt(list::isFocusOwner), "the chooser list has no focus");
				capture(robot, onEdt(CcpmRelatedJourneyGuiAcceptanceTest::chooser), "5-chooser-masked");
				press(robot, KeyEvent.VK_ESCAPE);
				GuiAcceptanceSupport.await(() -> onEdt(() -> chooser() == null), "Escape did not close the chooser");
				SwingUtilities.invokeAndWait(masked::dispose);
				SwingUtilities.invokeAndWait(() -> assertTrue(frame.activateView(MenuActionConstants.ACTION_CCPM_NETWORK)));
				GuiAcceptanceSupport.await(() -> onEdt(() -> graph(window.window()) != null), "no masked network");
				CriticalChainGraphPanel maskedGraph = onEdt(() -> graph(window.window()));
				SwingUtilities.invokeAndWait(() -> maskedGraph.selectTask(build.getUniqueId()));
				capture(robot, window.window(), "6-network-masked");
			} finally {
				SwingUtilities.invokeAndWait(() -> PrivacyDisplayMode.toggle(project));
			}

			assertEquals(revision, onEdt(() -> project.getMutationState().revision()).longValue());
			assertEquals(dirty, onEdt(project::needsSaving).booleanValue());
			assertEquals(undo, onEdt(() -> project.getUndoController().canUndo()).booleanValue());
			assertEquals(finish, onEdt(design::getEnd).longValue());
			assertNotEquals(0, onEdt(sheet::getRowCount).intValue());
		}
	}

	/** The selected sheet row and its chart row share one y in the window. */
	private static void assertRowsLevel(DocumentFrame frame, SpreadSheet sheet) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var gantt = frame.getGanttView().getGantt();
			int row = sheet.getSelectedRow();
			int top = 0;
			for (int above = 0; above < row; above++) top += gantt.getRowHeights().heightOf(above);
			var window = SwingUtilities.getWindowAncestor(sheet);
			assertEquals(SwingUtilities.convertPoint(sheet, 0, sheet.getCellRect(row, 0, true).y, window).y,
				SwingUtilities.convertPoint(gantt, 0, top, window).y, "sheet and chart rows are out of line");
		});
	}

	/** Visible tooltips with nothing to say, which look like an empty box. */
	private static List<String> emptyToolTips() {
		var found = new java.util.ArrayList<String>();
		for (Window window : Window.getWindows()) {
			if (!window.isShowing()) continue;
			find((Container) window, component -> {
				if (component instanceof javax.swing.JToolTip tip && tip.isShowing()) {
					if (tip.getTipText() == null || tip.getTipText().isBlank()) found.add(window.getClass().getName());
				}
				return false;
			});
		}
		return found;
	}

	/** Waits for the buffer dialog, opens a plan view and selects one of its rows. */
	private static Window openDialog(Robot robot, Project project, String view, int row) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> find(statusDialog(), "ccpm.trend.tabs") != null),
			"plan views did not appear");
		Window dialog = onEdt(CcpmRelatedJourneyGuiAcceptanceTest::statusDialog);
		SwingUtilities.invokeAndWait(() -> { dialog.setAlwaysOnTop(true); dialog.toFront(); });
		var tabs = (JTabbedPane) onEdt(() -> find(dialog, "ccpm.trend.tabs"));
		click(robot, onEdt(() -> {
			Rectangle bounds = tabs.getBoundsAt(3);
			Point origin = tabs.getLocationOnScreen();
			bounds.translate(origin.x, origin.y);
			return bounds;
		}), 1);
		var table = (JTable) onEdt(() -> find(dialog, "ccpm.trend." + view + ".table"));
		GuiAcceptanceSupport.await(() -> onEdt(() -> table.isShowing() && table.getHeight() > 0), "no trend table");
		SwingUtilities.invokeAndWait(() -> table.scrollRectToVisible(table.getCellRect(row, 0, true)));
		click(robot, onEdt(() -> {
			Rectangle cell = table.getCellRect(row, 1, true);
			Point origin = table.getLocationOnScreen();
			cell.translate(origin.x, origin.y);
			return cell;
		}), 1);
		GuiAcceptanceSupport.await(() -> onEdt(() -> table.getSelectedRow() == row), "the row was not selected");
		return dialog;
	}

	private static void select(SpreadSheet sheet, DocumentFrame frame, NormalTask task) {
		sheet.restoreTaskRowSelection(List.of(frame.getProject().getTaskModel().search(task)));
	}

	private static Rectangle row(SpreadSheet sheet, DocumentFrame frame, NormalTask task) {
		int row = sheet.taskNodeToViewRow(frame.getProject().getTaskModel().search(task));
		int column = 0;
		Rectangle cell = sheet.getCellRect(row, column, true);
		Point origin = sheet.getLocationOnScreen();
		cell.translate(origin.x, origin.y);
		return cell;
	}

	private static Rectangle bounds(Component component) {
		return new Rectangle(component.getLocationOnScreen(), component.getSize());
	}

	private static void click(Robot robot, Rectangle target, int count) {
		robot.mouseMove(target.x + target.width / 2, target.y + target.height / 2);
		for (int i = 0; i < count; i++) {
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		}
		robot.waitForIdle();
	}

	private static void press(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
		robot.waitForIdle();
	}

	/** Window-only evidence for review; written only when a directory is given. */
	private static void capture(Robot robot, Window window, String name) throws Exception {
		String directory = System.getenv("CCPM_SHOT_DIR");
		if (directory == null) return;
		robot.delay(500);
		ImageIO.write(robot.createScreenCapture(onEdt(window::getBounds)), "png", new File(directory, name + "-"
			+ System.getProperty("user.language") + ".png"));
	}

	private static CriticalChainGraphPanel graph(Window window) {
		return (CriticalChainGraphPanel) find(window, component -> component instanceof CriticalChainGraphPanel
			&& component.isShowing());
	}

	private static Window statusDialog() {
		for (Window window : Window.getWindows())
			if (window instanceof CriticalChainStatusDialogBox && window.isShowing()) return window;
		return null;
	}

	private static Window chooser() {
		for (Window window : Window.getWindows())
			if (window.isShowing() && find(window, "ccpm.trend.choose") != null) return window;
		return null;
	}

	private static Component find(Container parent, String name) {
		return parent == null ? null : find(parent, component -> name.equals(component.getName()) && component.isShowing());
	}

	private static Component find(Container parent, Predicate<Component> match) {
		for (Component child : parent.getComponents()) {
			if (match.test(child)) return child;
			if (child instanceof Container nested) {
				Component found = find(nested, match);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static <T> T onEdt(Callable<T> value) {
		var result = new java.util.concurrent.atomic.AtomicReference<T>();
		var failure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
		try {
			SwingUtilities.invokeAndWait(() -> {
				try { result.set(value.call()); }
				catch (Throwable thrown) { failure.set(thrown); }
			});
		} catch (Exception thrown) {
			throw new AssertionError(thrown);
		}
		if (failure.get() != null) throw new AssertionError(failure.get());
		return result.get();
	}

	/**
	 * Design leads the chain, Build shares its engineer, Review merges into Release, and Test and
	 * Release finished together after Review; enough extra tasks follow to make the sheet scroll.
	 */
	private static Project project() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("ccpm-related", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName("CCPM related tasks acceptance");
		project.setForward(true);
		var created = new java.util.ArrayList<NormalTask>();
		for (String name : new String[] {"Design", "Build", "Test", "Review", "Release"}) {
			var task = (NormalTask) project.createScriptedTask();
			task.setName(name);
			task.setDuration(5L * DAY);
			created.add(task);
		}
		var links = DependencyService.getInstance();
		links.newDependency(created.get(0), created.get(2), DependencyType.FS, 0L, project);
		links.newDependency(created.get(1), created.get(2), DependencyType.FS, 0L, project);
		links.newDependency(created.get(2), created.get(4), DependencyType.FS, 0L, project);
		links.newDependency(created.get(3), created.get(4), DependencyType.FS, 0L, project);
		for (int extra = 1; extra <= 60; extra++) {
			var task = (NormalTask) project.createScriptedTask();
			task.setName("Zeta " + extra);
			task.setDuration(DAY);
		}
		Resource engineer = project.getResourcePool().createScriptedResource();
		engineer.setName("Engineer");
		AssignmentService.getInstance().newAssignment(created.get(0), engineer, 1.0D, 0L, project);
		AssignmentService.getInstance().newAssignment(created.get(1), engineer, 1.0D, 0L, project);
		for (int shared = 0; shared < 2; shared++) created.get(shared).setDuration(5L * DAY);
		var service = new CriticalChainService();
		var settings = service.settings(project);
		settings.setEnabled(true);
		service.apply(project, null, settings);
		created.get(3).setActualFinish(created.get(3).getEnd());
		long together = created.get(2).getEnd() + 2L * 86_400_000L;
		created.get(2).setActualFinish(together);
		created.get(4).setActualFinish(together);
		return project;
	}
}

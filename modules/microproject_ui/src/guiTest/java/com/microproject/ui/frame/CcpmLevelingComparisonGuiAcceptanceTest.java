/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;

import java.awt.event.KeyEvent;
import java.util.List;

import javax.swing.JTable;


import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.Window;
import java.util.ResourceBundle;

import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.ribbon.RibbonController;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

class CcpmLevelingComparisonGuiAcceptanceTest {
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
	@GuiJourney(GuiJourney.InputMechanism.RIBBON_CLICK)
	void planButtonComparesAboveTheSheetAppliesOnceAndUndoRestores() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		Project project = project();
		showProject(project);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.isShowing() && manager.getCurrentFrame() != null),
			"project window did not become visible");
		selectTab(robot, "ProjectRibbonTask.title");
		clickCommand(robot, "RibbonCCPMManagement");
		GuiAcceptanceSupport.await(() -> onEdt(() -> findButton(window, "ccpm.plan") != null),
			"CCPM management toolbar did not appear");
		var sheet = onEdt(() -> manager.getCurrentFrame().getTopSpreadSheet());
		var dates = onEdt(() -> dates(project));
		long revision = onEdt(() -> project.getMutationState().revision());

		click(robot, screenBounds(onEdt(() -> findButton(window, "ccpm.plan"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> showing("ccpm.leveling.rows") != null), "comparison did not appear");
		JTable table = onEdt(() -> (JTable) showing("ccpm.leveling.rows"));
		assertEquals(2, onEdt(table::getRowCount).intValue());
		assertEquals(revision, onEdt(() -> project.getMutationState().revision()).longValue());
		click(robot, onEdt(() -> {
			var bounds = table.getCellRect(1, 0, true);
			var origin = table.getLocationOnScreen();
			bounds.translate(origin.x, origin.y);
			return bounds;
		}));
		GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.getSelectedRow() >= 0
			&& sheet.getNodeAtViewRow(sheet.getSelectedRow()).getImpl() == project.getTaskList().get(2)),
			"selecting a row did not select the task in the sheet");
		robot.keyPress(KeyEvent.VK_ESCAPE);
		robot.keyRelease(KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> onEdt(() -> showing("ccpm.leveling") == null), "Escape did not cancel");

		click(robot, screenBounds(onEdt(() -> findButton(window, "ccpm.plan"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> findButton(window, "ccpm.leveling.settings") != null),
			"comparison did not reopen");
		click(robot, screenBounds(onEdt(() -> findButton(window, "ccpm.leveling.settings"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> dialogButton("ccpm.leveling.useSettings") != null),
			"settings dialog did not open");
		click(robot, screenBounds(onEdt(() -> dialogButton("ccpm.leveling.useSettings"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> dialogButton("ccpm.leveling.useSettings") == null
			&& findButton(window, "ccpm.leveling.apply") != null), "settings did not return to the comparison");
		assertEquals(revision, onEdt(() -> project.getMutationState().revision()).longValue());
		assertEquals(dates, onEdt(() -> dates(project)));
		capture("b4052-comparison.png");

		click(robot, screenBounds(onEdt(() -> findButton(window, "ccpm.leveling.apply"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> showing("ccpm.leveling.result") != null
			&& showing("ccpm.leveling.rows") == null), "apply did not show its result");
		assertNotEquals(dates, onEdt(() -> dates(project)));
		capture("b4052-applied.png");
		onEdt(() -> { sheet.requestFocusInWindow(); return true; });
		GuiAcceptanceSupport.await(() -> onEdt(sheet::isFocusOwner), "sheet did not take focus");
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> onEdt(() -> dates.equals(dates(project))), "Undo did not restore the dates");

		selectTab(robot, "ViewRibbonTask.title");
		clickCommand(robot, "RibbonTaskSheet");
		GuiAcceptanceSupport.await(() -> onEdt(() -> showing("ccpm.leveling") == null), "leaving the view must close it");
	}

	@Test
	@GuiJourney(GuiJourney.InputMechanism.RIBBON_CLICK)
	void shorteningOneTaskIsTriedConfirmedAppliedAndUndone() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		Project project = project();
		showProject(project);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.isShowing() && manager.getCurrentFrame() != null),
			"project window did not become visible");
		selectTab(robot, "ProjectRibbonTask.title");
		clickCommand(robot, "RibbonCCPMManagement");
		GuiAcceptanceSupport.await(() -> onEdt(() -> findButton(window, "ccpm.plan") != null),
			"CCPM management toolbar did not appear");
		var dates = onEdt(() -> dates(project));
		long revision = onEdt(() -> project.getMutationState().revision());
		click(robot, screenBounds(onEdt(() -> findButton(window, "ccpm.plan"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> showing("ccpm.leveling.rows") != null), "comparison did not appear");
		capture("b4057-plain.png");

		click(robot, screenBounds(onEdt(() -> findButton(window, "ccpm.leveling.shorten"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> showing("ccpm.leveling.shorten.mode") != null),
			"shortening section did not open");
		click(robot, screenBounds(onEdt(() -> showing("ccpm.leveling.shorten.mode"))));
		for (int key : new int[] { KeyEvent.VK_DOWN, KeyEvent.VK_DOWN, KeyEvent.VK_ENTER }) press(robot, key);
		JTable table = onEdt(() -> (JTable) showing("ccpm.leveling.rows"));
		GuiAcceptanceSupport.await(() -> onEdt(() -> table.getRowCount() == 3 && table.isCellEditable(0, 2)),
			"per task shortening was not offered");
		click(robot, onEdt(() -> cell(table, 0, 2)));
		press(robot, KeyEvent.VK_F2);
		robot.keyPress(KeyEvent.VK_CONTROL);
		press(robot, KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		int separator = java.text.DecimalFormatSymbols.getInstance().getDecimalSeparator() == ','
			? KeyEvent.VK_COMMA : KeyEvent.VK_PERIOD;
		for (int key : new int[] { KeyEvent.VK_0, separator, KeyEvent.VK_5 }) press(robot, key);
		press(robot, KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> onEdt(() -> findButton(window, "ccpm.leveling.apply").isEnabled()),
			"the typed duration was not tried");
		assertEquals(revision, onEdt(() -> project.getMutationState().revision()).longValue());
		assertEquals(dates, onEdt(() -> dates(project)));
		capture("b4057-shortening.png");

		click(robot, screenBounds(onEdt(() -> findButton(window, "ccpm.leveling.apply"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> optionButton() != null), "shortening was not confirmed first");
		assertEquals(dates, onEdt(() -> dates(project)));
		click(robot, screenBounds(onEdt(CcpmLevelingComparisonGuiAcceptanceTest::optionButton)));
		GuiAcceptanceSupport.await(() -> onEdt(() -> showing("ccpm.leveling.result") != null
			&& showing("ccpm.leveling.rows") == null), "apply did not show its result");
		assertEquals(4L * 3_600_000L, onEdt(() -> com.microproject.datatype.Duration.millis(
			((NormalTask) project.getTaskList().getFirst()).getDuration())).longValue());
		capture("b4057-applied.png");
		var sheet = onEdt(() -> manager.getCurrentFrame().getTopSpreadSheet());
		onEdt(() -> { sheet.requestFocusInWindow(); return true; });
		GuiAcceptanceSupport.await(() -> onEdt(sheet::isFocusOwner), "sheet did not take focus");
		robot.keyPress(KeyEvent.VK_CONTROL);
		press(robot, KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> onEdt(() -> dates.equals(dates(project))), "Undo did not restore the dates");
	}

	private static void press(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
	}

	private static java.awt.Rectangle cell(JTable table, int row, int column) {
		var bounds = table.getCellRect(row, column, true);
		var origin = table.getLocationOnScreen();
		bounds.translate(origin.x, origin.y);
		return bounds;
	}

	/** The first button of the open confirmation, which is "Yes". */
	private static AbstractButton optionButton() {
		for (Window w : Window.getWindows())
			if (w instanceof JDialog dialog && dialog.isShowing()) {
				var pane = find(dialog, javax.swing.JOptionPane.class);
				if (pane != null) return find(pane, AbstractButton.class);
			}
		return null;
	}

	private static <T> T find(Container parent, Class<T> type) {
		for (Component child : parent.getComponents()) {
			if (type.isInstance(child) && child.isShowing()) return type.cast(child);
			if (child instanceof Container nested) {
				var found = find(nested, type);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static List<String> dates(Project project) {
		return project.getTaskList().stream().map(task -> task.getStart() + "/" + task.getEnd()).toList();
	}

	/** Paints only the application window, never the desktop. */
	private void capture(String name) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var image = new java.awt.image.BufferedImage(window.getWidth(), window.getHeight(),
				java.awt.image.BufferedImage.TYPE_INT_RGB);
			var graphics = image.createGraphics();
			window.paintAll(graphics);
			graphics.dispose();
			try {
				var folder = new java.io.File("build/gui-screenshots");
				folder.mkdirs();
				javax.imageio.ImageIO.write(image, "png", new java.io.File(folder, name));
			} catch (java.io.IOException failure) {
				throw new java.io.UncheckedIOException(failure);
			}
		});
	}

	private Component showing(String name) {
		return named(window, name);
	}

	private static AbstractButton dialogButton(String name) {
		for (Window w : Window.getWindows())
			if (w instanceof JDialog dialog && dialog.isShowing()) {
				var button = findButton(dialog, name);
				if (button != null) return button;
			}
		return null;
	}

	private static Component named(Container container, String name) {
		for (Component child : container.getComponents()) {
			if (!child.isShowing()) continue;
			if (name.equals(child.getName())) return child;
			if (child instanceof Container nested) {
				var result = named(nested, name);
				if (result != null) return result;
			}
		}
		return null;
	}

	private void selectTab(Robot robot, String key) throws Exception {
		ResourceBundle menu = ResourceBundle.getBundle("com.microproject.ui.menu.menu");
		AbstractButton tab = GuiAcceptanceSupport.findShowingButtonByText(window, menu.getString(key));
		click(robot, screenBounds(tab));
		GuiAcceptanceSupport.await(() -> onEdt(tab::isSelected), "ribbon tab did not open: " + key);
	}

	private static AbstractButton findButton(Container parent, String name) {
		for (Component child : parent.getComponents()) {
			if (!child.isShowing()) continue;
			if (child instanceof AbstractButton button && name.equals(button.getName())) return button;
			if (child instanceof Container nested) {
				var found = findButton(nested, name);
				if (found != null) return found;
			}
		}
		return null;
	}

	private void showProject(Project project) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject - CCPM comparison", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			RibbonController ribbon = findRibbonController(window);
			if (ribbon == null) throw new AssertionError("application ribbon controller was not installed");
			ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
			manager.addProjectFrame(project);
			window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
			window.setSize(1180, 820);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(false);
			window.setVisible(true);
			window.toFront();
			window.requestFocus();
		});
	}

	/** First and Second compete for one resource; Third follows Second. */
	private static Project project() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("ccpm-comparison", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStartDate(java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli());
		var resource = pool.newResourceInstance();
		resource.setName("Designer");
		resource.setBookingTypeKind(com.microproject.model.resource.BookingType.Kind.COMMITTED);
		var tasks = new java.util.ArrayList<NormalTask>();
		for (String name : new String[] { "Survey", "Design", "Review" }) {
			var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setName(name);
			task.getCurrentSchedule().setStart(project.getStart());
			// Set once: a second change before a calculation would be lost when the resource is assigned.
			task.setDuration((name.equals("Survey") ? 4L : 1L) * 8L * 3_600_000L);
			tasks.add(task);
		}
		tasks.get(0).setPriority(900);
		for (int index = 0; index < 2; index++)
			com.microproject.model.assignment.AssignmentService.getInstance().newAssignment(tasks.get(index), resource, 1.0, 0L, project);
		com.microproject.model.dependency.DependencyService.getInstance().newDependency(tasks.get(1), tasks.get(2),
			com.microproject.model.dependency.DependencyType.FS, 0L, project);
		project.recalculate();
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

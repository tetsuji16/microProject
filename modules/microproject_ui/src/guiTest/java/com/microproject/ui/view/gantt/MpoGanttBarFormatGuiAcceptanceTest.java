/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.*;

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
import java.nio.file.Path;
import java.util.zip.ZipFile;
import tools.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import javax.swing.JColorChooser;
import javax.swing.JDialog;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.options.CalendarOption;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MpoGanttBarFormatGuiAcceptanceTest {
	private MainRibbonFrame window;
	private GraphicManager manager;

	@Test
	void physicalFormatBarColorUndoRedoAndReopenedMpoRenderTheSameTask(@TempDir Path directory) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Desktop Robot coverage requires a display");
		var preferences = new GlobalPreferences();
		boolean tips = preferences.isShowTaskBarTooltip();
		boolean ribbon = Environment.isRibbonUI();
		boolean newLook = Environment.isNewLook();
		try {
			Environment.setRibbonUI(true);
			Environment.setNewLook(true);
			preferences.setShowTaskBarTooltip(true);
			var undo = new DataFactoryUndoController();
			var project = Project.createProject(ResourcePool.createRourcePool("formatted bar", undo), undo);
			project.initialize(false, false);
			project.setLocal(true);
			var target = project.createScriptedTask();
			target.setName("Own format target");
			target.setUniqueId(-91011L);
			target.setDuration(5L * CalendarOption.getInstance().getMillisPerDay());
			var other = project.createScriptedTask();
			other.setName("Unedited neighbor");
			other.setUniqueId(-91012L);
			other.setDuration(5L * CalendarOption.getInstance().getMillisPerDay());
			project.recalculate();
			var dates = taskDates(project);
			long uid = target.getUniqueId();
			long otherUid = other.getUniqueId();

			var robot = new GuiRobot();
			robot.setAutoDelay(45);
			Gantt chart = show(project, robot);
			int oldColor = edt(() -> chart.getDisplayedBarColors(target).middleRgb());
			int automaticTrack = new com.microproject.ui.util.MicrosoftProjectGanttPalette()
				.getProgressTrackColor(new java.awt.Color(oldColor)).getRGB() & 0xFFFFFF;
			assertPaints(robot, chart, target, automaticTrack);
			var otherBefore = edt(() -> chart.getBarFormat(other));
			Rectangle targetArea = barArea(chart, target.getName());
			rightClick(robot, targetArea);
			String formatTitle = Messages.getString("Gantt.FormatBar.title");
			GuiAcceptanceSupport.await(() -> edt(() -> activeMenuItem(formatTitle) != null),
				"right-click on the actual bar did not expose Format Bar");
			WindowAcceptanceAssertions.clickComponent(robot, edt(() -> activeMenuItem(formatTitle)));
			GuiAcceptanceSupport.await(() -> edt(() -> showingDialogWith(BarColorEditorPanel.class) != null),
				"Format Bar dialog was not shown");
			JDialog format = edt(() -> showingDialogWith(BarColorEditorPanel.class));
			var middle = edt(() -> first(format, BarColorEditorPanel.class).getMiddle());
			var palette = edt(() -> ((com.microproject.ui.util.ColorChoiceButton) middle.getSwatchButton()).getPalette());
			Integer rgbBefore = edt(middle::getRgb);
			WindowAcceptanceAssertions.clickComponent(robot, edt(middle::getSwatchButton));
			GuiAcceptanceSupport.await(() -> edt(palette::isShowing), "the middle swatch did not open the palette");
			robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
			robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> edt(() -> !palette.isShowing()), "Escape did not close the palette");
			assertTrue(edt(format::isShowing), "Escape on the palette must not close the Format Bar dialog");
			assertTrue(edt(() -> java.util.Objects.equals(rgbBefore, middle.getRgb())), "Escape must not change the color");
			WindowAcceptanceAssertions.clickComponent(robot, edt(middle::getSwatchButton));
			GuiAcceptanceSupport.await(() -> edt(palette::isShowing), "the palette did not reopen");
			WindowAcceptanceAssertions.clickComponent(robot, edt(() -> (javax.swing.JComponent) java.util.Arrays
				.stream(((javax.swing.JComponent) palette.getComponent(0)).getComponents())
				.filter(child -> child.getName() != null && child.getName().endsWith(".more-colors"))
				.findFirst().orElseThrow()));
			GuiAcceptanceSupport.await(() -> edt(() -> showingDialogWith(JColorChooser.class) != null),
				"the middle swatch did not open a real color chooser");
			JDialog colorDialog = edt(() -> showingDialogWith(JColorChooser.class));
			JColorChooser chooser = edt(() -> first(colorDialog, JColorChooser.class));
			Component swatches = edt(() -> mainSwatches(chooser));
			assertNotNull(swatches, "the stock chooser must expose its visible main swatches");
			Rectangle mainPalette = WindowAcceptanceAssertions.boundsOnScreen(swatches);
			click(robot, new Point(mainPalette.x + mainPalette.width * 2 / 3, mainPalette.y + mainPalette.height / 3),
				InputEvent.BUTTON1_DOWN_MASK);
			GuiAcceptanceSupport.await(() -> edt(() -> (chooser.getColor().getRGB() & 0xFFFFFF) != oldColor),
				"the selected color must differ from the original bar color");
			int chosen = edt(() -> chooser.getColor().getRGB() & 0xFFFFFF);
			enterDefault(robot, colorDialog);
			GuiAcceptanceSupport.await(() -> edt(() -> !colorDialog.isShowing() && Integer.valueOf(chosen).equals(middle.getRgb())),
				"the chooser did not update the middle color control");
			enterDefault(robot, format);
			GuiAcceptanceSupport.await(() -> edt(() -> !format.isShowing()
				&& Integer.valueOf(chosen).equals(chart.getBarFormat(target).getMiddleRgb())),
				"Format Bar did not commit the selected color");
			assertPaints(robot, chart, target, chosen);
			assertEquals(otherBefore, edt(() -> chart.getBarFormat(other)));

			edt(() -> { chart.requestFocusInWindow(); return null; });
			GuiAcceptanceSupport.await(chart::isFocusOwner, "chart did not regain focus for Undo");
			ctrl(robot, KeyEvent.VK_Z);
			GuiAcceptanceSupport.await(() -> edt(() -> chart.getBarFormat(target).isAutomatic()),
				"one Undo did not reset the individual format");
			assertPaints(robot, chart, target, automaticTrack);
			ctrl(robot, KeyEvent.VK_Y);
			GuiAcceptanceSupport.await(() -> edt(() -> Integer.valueOf(chosen).equals(chart.getBarFormat(target).getMiddleRgb())),
				"one Redo did not restore the individual format");
			assertPaints(robot, chart, target, chosen);

			Path file = directory.resolve("bar-color.mpo");
			var writer = new MpoFileImporter();
			writer.setProject(project);
			writer.setFileName(file.toString());
			writer.exportFile();
			assertNotNull(writer.getCommittedNativeArchive());
			assertTrue(writer.markSavedAfterConfirmation(project));
			long storedUid = archivedTaskUid(file, uid);
			long storedOtherUid = archivedTaskUid(file, otherUid);
			assertNotEquals(storedUid, storedOtherUid);
			closeWindow();

			var reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			reader.setFileName(file.toString());
			reader.importFile();
			Project reopened = reader.getProject();
			assertEquals(dates, taskDates(reopened));
			Task same = reopened.getTaskList().stream().filter(t -> t.getUniqueId() == storedUid).findFirst().orElseThrow();
			Task sameNeighbor = reopened.getTaskList().stream().filter(t -> t.getUniqueId() == storedOtherUid).findFirst().orElseThrow();
			assertEquals(target.getName(), same.getName());
			assertEquals(other.getName(), sameNeighbor.getName());
			reopened.setReadOnly(true);
			Gantt reopenedChart = show(reopened, robot);
			assertEquals(otherBefore, edt(() -> reopenedChart.getBarFormat(sameNeighbor)));
			assertEquals(Integer.valueOf(chosen), edt(() -> reopenedChart.getBarFormat(same).getMiddleRgb()));
			assertPaints(robot, reopenedChart, same, chosen);
			rightClick(robot, barArea(reopenedChart, same.getName()));
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "read-only context menu release");
			JMenuItem readOnlyFormat = edt(() -> activeMenuItem(formatTitle));
			assertNotNull(readOnlyFormat, "the read-only Format Bar label remains discoverable");
			assertFalse(edt(readOnlyFormat::isEnabled), "read-only bar must not enable the formatting action");
			String fillColorTitle = Messages.getString("Gantt.FormatBar.fillColor");
			JMenuItem readOnlyColor = edt(() -> activeMenuItem(fillColorTitle));
			assertNotNull(readOnlyColor);
			assertFalse(edt(readOnlyColor::isEnabled), "read-only bar must not enable the fill color action");
			WindowAcceptanceAssertions.clickDisabledComponent(robot, readOnlyFormat);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "disabled Format Bar click");
			assertNull(edt(() -> showingDialogWith(BarColorEditorPanel.class)));
			assertEquals(Integer.valueOf(chosen), edt(() -> reopenedChart.getBarFormat(same).getMiddleRgb()));
		} finally {
			closeWindow();
			preferences.setShowTaskBarTooltip(tips);
			Environment.setRibbonUI(ribbon);
			Environment.setNewLook(newLook);
		}
	}

	private Gantt show(Project project, Robot robot) throws Exception {
		Gantt graph = edt(() -> {
			window = new MainRibbonFrame("Gantt Format Bar round trip", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			var document = manager.addProjectFrame(project);
			window.setBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
			window.setVisible(true);
			document.activateGanttView();
			return document.getGanttView().getGantt();
		});
		GuiAcceptanceSupport.activateAndAwaitRenderedWindow(window, window.getContentPane(), robot, true,
			"MPO Gantt Format Bar");
		return graph;
	}

	private void closeWindow() throws Exception {
		edt(() -> {
			if (window != null) window.dispose();
			if (manager != null) manager.cleanUp();
			window = null;
			manager = null;
			return null;
		});
	}

	private static long archivedTaskUid(Path file, long sourceUid) throws Exception {
		try (ZipFile archive = new ZipFile(file.toFile())) {
			var entry = archive.getEntry("changes/task-identities.json");
			assertNotNull(entry, "the saved MPO must contain the native task identity map");
			try (var input = archive.getInputStream(entry)) {
				var stored = new ObjectMapper().readTree(input.readAllBytes()).get(Long.toString(sourceUid));
				assertNotNull(stored, "the task must have a canonical archive identity");
				assertTrue(stored.isIntegralNumber() && stored.canConvertToLong() && stored.longValue() > 0);
				return stored.longValue();
			}
		}
	}

	private static List<List<Long>> taskDates(Project project) {
		return project.getTaskList().stream().map(t -> List.of(t.getStart(), t.getEnd())).toList();
	}

	private static Rectangle barArea(Gantt chart, String taskName) throws Exception {
		Rectangle[] area = new Rectangle[1];
		GuiAcceptanceSupport.await(() -> edt(() -> {
			Rectangle visible = chart.getVisibleRect(), matched = null;
			var projection = chart.getCache().getVisibleNodes().getProjectionIndex();
			int row = -1;
			for (int i = 0; i < projection.size(); i++) {
				var node = projection.nodeAt(i);
				if (node != null && node.getNode().getImpl() instanceof Task task
						&& taskName.equals(task.getName())) { row = i; break; }
			}
			if (row < 0) return false;
			int top = chart.getRowHeights().yOf(row);
			int bottom = top + chart.getRowHeights().heightOf(row);
			for (int y = Math.max(visible.y, top); y < Math.min(visible.y + visible.height, bottom); y += 2) {
				for (int x = visible.x; x < visible.x + visible.width; x += 2) {
					String tip = chart.getTaskBarTooltipAt(new Point(x, y));
					if (tip == null || !tip.contains(taskName)) continue;
					if (matched == null) matched = new Rectangle(x, y, 1, 1);
					else matched.add(x, y);
				}
			}
			if (matched == null || matched.width < 4 || matched.height < 2) return false;
			Point origin = chart.getLocationOnScreen();
			matched.translate(origin.x, origin.y);
			area[0] = matched;
			return true;
		}), "could not locate the visible task bar: " + taskName);
		return area[0];
	}

	private static void assertPaints(Robot robot, Gantt chart, Task task, int rgb) throws Exception {
		Rectangle area = barArea(chart, task.getName());
		GuiAcceptanceSupport.await(() -> {
			var image = robot.createScreenCapture(area);
			for (int y = 0; y < image.getHeight(); y++)
				for (int x = 0; x < image.getWidth(); x++)
					if ((image.getRGB(x, y) & 0xFFFFFF) == rgb) return true;
			return false;
		}, "bar pixels did not contain " + Integer.toHexString(rgb));
	}

	private static JMenuItem activeMenuItem(String label) {
		for (var element : MenuSelectionManager.defaultManager().getSelectedPath()) {
			if (element instanceof JPopupMenu popup) {
				for (var child : popup.getComponents())
					if (child instanceof JMenuItem item && label.equals(item.getText())) return item;
			}
		}
		return null;
	}

	private static <T extends Component> T first(Component root, Class<T> type) {
		if (type.isInstance(root)) return type.cast(root);
		if (root instanceof Container container)
			for (Component child : container.getComponents()) {
				T found = first(child, type);
				if (found != null) return found;
			}
		return null;
	}

	private static JDialog showingDialogWith(Class<? extends Component> type) {
		for (Window candidate : Window.getWindows())
			if (candidate instanceof JDialog dialog && dialog.isShowing() && first(dialog, type) != null) return dialog;
		return null;
	}

	private static Component mainSwatches(Component root) {
		if (root.isShowing() && root.getClass().getSimpleName().equals("MainSwatchPanel")) return root;
		if (root instanceof Container container)
			for (Component child : container.getComponents()) {
				Component found = mainSwatches(child);
				if (found != null) return found;
			}
		return null;
	}

	private static void rightClick(Robot robot, Rectangle area) {
		click(robot, WindowAcceptanceAssertions.robotPointFor(area), InputEvent.BUTTON3_DOWN_MASK);
	}

	private static void click(Robot robot, Point point, int button) {
		robot.mouseMove(point.x, point.y);
		robot.mousePress(button);
		robot.mouseRelease(button);
	}

	private static void enterDefault(Robot robot, JDialog dialog) throws Exception {
		var button = edt(() -> dialog.getRootPane().getDefaultButton());
		assertNotNull(button, "the dialog has no default confirmation button");
		WindowAcceptanceAssertions.clickComponent(robot, button);
	}

	private static void ctrl(Robot robot, int key) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		try {
			robot.keyPress(key);
			robot.keyRelease(key);
		} finally {
			robot.keyRelease(KeyEvent.VK_CONTROL);
		}
	}

	private static <T> T edt(Callable<T> action) {
		var task = new FutureTask<>(action);
		try {
			if (SwingUtilities.isEventDispatchThread()) task.run();
			else SwingUtilities.invokeAndWait(task);
			return task.get();
		} catch (Exception failure) {
			throw new IllegalStateException(failure);
		}
	}
}

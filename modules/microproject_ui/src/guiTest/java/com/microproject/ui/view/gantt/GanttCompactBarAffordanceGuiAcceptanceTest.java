/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.KeyboardFocusManager;
import java.awt.event.KeyEvent;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.AbstractButton;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.Task;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.views.GanttView;

class GanttCompactBarAffordanceGuiAcceptanceTest {
	@Test
	void physicalRibbonEscapeAndTimelineToggleRetireTheExactVisibleSplit(@TempDir Path directory) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Robot requires an interactive desktop");
		Path sample = Path.of(System.getProperty("microproject.project.dir"), "samples",
			"CCPM 標準システム導入 20タスク（履歴付き）.mpo");
		Path input = Files.copy(sample, directory.resolve("ribbon-split.mpo"));
		var bytes = Files.readAllBytes(input);
		var mtime = Files.getLastModifiedTime(input);
		var importer = new MpoFileImporter();
		importer.setFileName(input.toString());
		importer.importFile();
		var project = importer.getProject();
		try (var ui = GuiProjectWindow.open(project)) {
			var document = ui.manager().getCurrentFrame();
			var chart = document.getGanttView().getGantt();
			var robot = ui.robot();
			String tabName = ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("TaskRibbonTask.title");
			AtomicReference<AbstractButton> taskTab = new AtomicReference<>();
			SwingUtilities.invokeAndWait(() -> {
				for (var component : UiComponentWalker.flatten(ui.window().getRibbonPanel()))
					if (component instanceof AbstractButton tab && tab.isShowing() && tabName.equals(tab.getText())) {
						taskTab.set(tab);
						break;
					}
			});
			assertNotNull(taskTab.get(), "the actual Task ribbon tab must be visible");
			WindowAcceptanceAssertions.clickComponent(robot, taskTab.get());
			var splitButton = RibbonGuiSupport.findVisibleOrExpand(robot, ui.window(), "RibbonTaskSplit");
			var undo = project.getUndoController();
			var beforeHistory = undo.getEditNames();
			boolean dirty = project.needsSaving();
			WindowAcceptanceAssertions.clickComponent(robot, splitButton);
			GuiAcceptanceSupport.await(() -> chart.isShowing() && chart.getInteractor().isSplitMode(),
				"the real Ribbon command must arm Split on its visible chart");
			// Some Look & Feels favor the chart after the click. Use a real
			// focusable stock Ribbon tab to exercise the retained-toolbar case.
			SwingUtilities.invokeAndWait(() -> taskTab.get().requestFocusInWindow());
			GuiAcceptanceSupport.await(() -> taskTab.get().isFocusOwner()
				&& KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusedWindow() == ui.window()
				&& ui.manager().getCurrentFrame() == document, "the exact document window and Ribbon button must own physical focus");
			assertTrue(chart.getInteractor().isSplitMode(), "another stock Ribbon button does not retire Split");
			robot.keyPress(KeyEvent.VK_ESCAPE);
			robot.keyRelease(KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> !chart.getInteractor().isSplitMode(),
				"the stock root Escape must cancel Split from actual Ribbon focus");
			assertEquals(Cursor.DEFAULT_CURSOR, chart.getCursor().getType());

			WindowAcceptanceAssertions.clickComponent(robot,
				RibbonGuiSupport.findVisibleOrExpand(robot, ui.window(), "RibbonTaskSplit"));
			GuiAcceptanceSupport.await(() -> chart.isShowing() && chart.getInteractor().isSplitMode(),
				"the Ribbon must re-arm Split on the same chart");
			var viewTab = GuiAcceptanceSupport.findShowingButtonByText(ui.window(),
				ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title"));
			WindowAcceptanceAssertions.clickComponent(robot, viewTab);
			GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(viewTab::isSelected),
				"the real View ribbon tab must become selected");
			assertTrue(chart.getInteractor().isSplitMode(), "the Ribbon still holds Split before the real Timeline toggle");
			WindowAcceptanceAssertions.clickComponent(robot,
				RibbonGuiSupport.findVisibleOrExpand(robot, ui.window(), "RibbonTimeline"));
			GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() ->
				!chart.isShowing() && !chart.getInteractor().isSplitMode() && document.getEmbeddedTimelineDialog() != null
					&& document.getActiveTopView() == document.getTimelineView()),
				"the actual embedded Timeline must replace the chart and retire Split");
			WindowAcceptanceAssertions.clickComponent(robot,
				RibbonGuiSupport.findVisibleOrExpand(robot, ui.window(), "RibbonTimeline"));
			GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() ->
				chart.isShowing() && !chart.getInteractor().isSplitMode()
					&& document.getActiveTopView() == document.getGanttView()),
				"the real Timeline toggle must restore Gantt without re-arming Split");
			assertEquals(beforeHistory, undo.getEditNames());
			assertEquals(dirty, project.needsSaving());
		}
		assertArrayEquals(bytes, Files.readAllBytes(input));
		assertEquals(mtime, Files.getLastModifiedTime(input));
	}

	@Test
	void robotCanSeeAndUseAnUpperLinkEdgeWithoutChangingProgress(@TempDir Path directory) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		Path sample = Path.of(System.getProperty("microproject.project.dir"), "samples",
			"CCPM 標準システム導入 20タスク（履歴付き）.mpo");
		Path copy = Files.copy(sample, directory.resolve("compact-bar.mpo"));
		var importer = new MpoFileImporter();
		importer.setFileName(copy.toString());
		importer.importFile();
		var project = importer.getProject();
		Task source = project.getTaskList().stream().filter(t -> t.getId() == 6).findFirst().orElseThrow();
		Task target = project.getTaskList().stream().filter(t -> t.getId() == 7).findFirst().orElseThrow();
		try (var ui = GuiProjectWindow.open(project)) {
			var view = (GanttView) ui.manager().getCurrentFrame().getActiveTopView();
			var gantt = view.getGantt();
			GuiAcceptanceSupport.await(gantt::isShowing, "the sample Gantt must be visible");
			SwingUtilities.invokeAndWait(() -> {
				// Arrange the window before physical input; no task or schedule is mutated.
				view.setDividerLocation(view.getWidth() - 265);
				var sheet = view.getSpreadSheet();
				var model = (SpreadSheetModel) sheet.getModel();
				for (int column = 0; column < model.getColumnCount(); column++) {
					var field = model.getFieldInColumn(column);
					if (field == null || !field.isNameField()) continue;
					for (int row = 0; row < sheet.getRowCount(); row++) {
						if (target.getName().equals(String.valueOf(model.getValueAt(row, column)))) {
							sheet.changeSelection(row, sheet.convertColumnIndexToView(column), false, false);
							return;
						}
					}
				}
				throw new AssertionError("the sample target row must exist");
			});
			Robot robot = ui.robot();
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "compact Gantt fixture layout");
			SwingUtilities.invokeAndWait(view::zoomToSelectedTasks);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "compact Gantt fixture scale");
			SwingUtilities.invokeAndWait(() -> {
				view.setDividerLocation(Math.max(400, view.getWidth() / 2));
				var viewport = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, gantt);
				var position = viewport.getViewPosition();
				position.x = Math.max(0, (int) Math.round(gantt.getCoord().toX(source.getStart())) - 145);
				viewport.setViewPosition(position);
			});
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "route away from Gantt auto-scroll edges");

			Aim aim = aim(gantt, source, target);
			robot.mouseMove(aim.center().x - 50, aim.center().y);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "pointer away from compact bar");
			List<Color> before = bandPixels(robot, aim.upperEdge());
			robot.mouseMove(aim.center().x, aim.center().y);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "pointer hovering compact bar");
			GuiAcceptanceSupport.await(() -> !before.equals(bandPixels(robot, aim.upperEdge())),
				"hover must visibly mark the existing upper-edge target");
			String hover = tooltipAt(gantt, aim.center());
			boolean japanese = Locale.JAPANESE.getLanguage().equals(Locale.getDefault().getLanguage());
			assertTrue(hover.contains(japanese ? "バーの上端" : "upper edge"), hover);
			assertTrue(hover.contains(japanese ? "中央を横" : "center horizontally"), hover);
			assertTrue(hover.contains(source.getName()) && hover.contains("0%"), "keep the existing task ScreenTip details: " + hover);

			SwingUtilities.invokeAndWait(() -> assertTrue(gantt.getInteractor().setSplitMode()));
			robot.mouseMove(aim.center().x - 50, aim.center().y);
			robot.mouseMove(aim.center().x, aim.center().y);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "hover on compact bar while Split is armed");
			assertTrue(gantt.getInteractor().isSplitMode());
			assertEquals(before, bandPixels(robot, aim.upperEdge()), "Split mode must not show a link handle");
			String splitTip = tooltipAt(gantt, aim.center());
			assertTrue(splitTip.contains(source.getName()), "Split still shows ordinary task details");
			assertTrue(!splitTip.contains(japanese ? "バーの上端" : "upper edge"), "Split must not advertise linking");
			robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
			robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> !gantt.getInteractor().isSplitMode(), "Escape must still end Split mode");

			int links = target.getPredecessorList().size();
			long start = source.getStart(), finish = source.getEnd(), beforeTarget = target.getStart();
			assertEquals(0D, source.getPercentComplete());
			drag(robot, aim.center(), aim.target());
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "center vertical drag");
			assertEquals(links, target.getPredecessorList().size(), "progress hit target must not secretly create a link");
			assertEquals(beforeTarget, target.getStart());
			assertEquals(0D, source.getPercentComplete());

			drag(robot, aim.upperEdge(), aim.target());
			GuiAcceptanceSupport.await(() -> target.getPredecessorList().size() == links + 1, "the marked edge must start the real Gantt link");
			assertTrue(target.getPredecessorList().stream().map(Dependency.class::cast)
				.anyMatch(link -> link.getPredecessor() == source && link.getDependencyType() == DependencyType.FS));
			long expectedStart = Instant.parse("2026-07-22T08:00:00Z").toEpochMilli();
			GuiAcceptanceSupport.await(() -> target.getStart() == expectedStart,
				"the scheduler did not move the successor to the next working period after linking");
			assertEquals(start, source.getStart());
			assertEquals(finish, source.getEnd());
			assertEquals(0D, source.getPercentComplete(), "linking on the visible shoulder must not edit progress");
		}
	}

	private static Aim aim(Gantt gantt, Task source, Task target) throws Exception {
		var result = new AtomicReference<Aim>();
		SwingUtilities.invokeAndWait(() -> {
			GanttUI ui = (GanttUI) gantt.getUI();
			var coord = gantt.getCoord();
			assertTrue(coord.toX(source.getEnd()) - coord.toX(source.getStart()) <= 6.0d,
				"fixture must exercise the short zero-percent overlap");
			int x = (int) Math.round((coord.toX(source.getStart()) + coord.toX(source.getEnd())) / 2.0d);
			int sourceRow = rowFor(gantt, ui, source);
			int targetRow = rowFor(gantt, ui, target);
			GraphicNode sourceNode = ui.getTaskRowAt(gantt.getRowHeights().contentYOf(sourceRow));
			GraphicNode targetNode = ui.getTaskRowAt(gantt.getRowHeights().contentYOf(targetRow));
			double top = ui.getBarY(sourceRow) + sourceNode.getGanttShapeOffset();
			int centerY = (int) Math.round(top + sourceNode.getGanttShapeHeight() / 2.0d);
			int targetY = (int) Math.round(ui.getBarY(targetRow) + targetNode.getGanttShapeOffset() + targetNode.getGanttShapeHeight() / 2.0d);
			int shoulderY = (int) Math.ceil(top) + 1;
			var centerHit = ui.getNodeAt(x, centerY);
			var shoulderHit = ui.getNodeAt(x, shoulderY);
			var targetHit = ui.getNodeAt(x, targetY);
			assertNotNull(centerHit); assertNotNull(shoulderHit); assertNotNull(targetHit);
			assertEquals(sourceNode, centerHit.getObject());
			assertEquals(GanttUI.PROGRESS_BAR_ZONE_ID, centerHit.getZoneId());
			assertEquals(sourceNode, shoulderHit.getObject());
			assertEquals(0, shoulderHit.getZoneId());
			assertEquals(targetNode, targetHit.getObject());
			assertTrue(gantt.getVisibleRect().contains(x - 45, centerY) && gantt.getVisibleRect().contains(x + 100, targetY));
			Point origin = gantt.getLocationOnScreen();
			result.set(new Aim(new Point(origin.x + x, origin.y + centerY),
				new Point(origin.x + x, origin.y + shoulderY), new Point(origin.x + x, origin.y + targetY)));
		});
		return result.get();
	}

	private static int rowFor(Gantt gantt, GanttUI ui, Task task) {
		for (int row = 0; row < gantt.getCache().getSize(); row++) {
			int y = gantt.getRowHeights().contentYOf(row);
			GraphicNode node = ui.getTaskRowAt(y);
			if (node != null && node.getNode().getImpl() == task) return row;
		}
		throw new AssertionError("missing Gantt row: " + task.getName());
	}

	private static String tooltipAt(Gantt gantt, Point point) throws Exception {
		var text = new AtomicReference<String>();
		SwingUtilities.invokeAndWait(() -> {
			Point local = new Point(point);
			SwingUtilities.convertPointFromScreen(local, gantt);
			text.set(gantt.getTaskBarTooltipAt(local));
		});
		return text.get();
	}

	private static List<Color> bandPixels(Robot robot, Point center) {
		List<Color> pixels = new ArrayList<>();
		for (int dx = -1; dx <= 1; dx++) pixels.add(robot.getPixelColor(center.x + dx, center.y));
		return pixels;
	}

	private static void drag(Robot robot, Point from, Point to) {
		robot.mouseMove(from.x, from.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		for (int i = 1; i <= 8; i++) robot.mouseMove(from.x + (to.x - from.x) * i / 8, from.y + (to.y - from.y) * i / 8);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private record Aim(Point center, Point upperEdge, Point target) { }
}

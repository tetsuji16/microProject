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
import java.awt.Component;
import java.awt.Cursor;
import java.awt.KeyboardFocusManager;
import java.awt.event.ActionEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.AbstractAction;
import javax.swing.AbstractButton;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JLayeredPane;
import javax.swing.JPopupMenu;
import javax.swing.JRootPane;
import javax.swing.JToolTip;
import javax.swing.KeyStroke;
import javax.swing.MenuSelectionManager;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.Task;
import com.microproject.model.task.NormalTask;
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
			var document = SwingUiDispatcher.callAndWait(ui.manager()::getCurrentFrame);
			var chart = SwingUiDispatcher.callAndWait(() -> document.getGanttView().getGantt());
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
			var splitPopup = SwingUiDispatcher.callAndWait(() ->
				(JPopupMenu) SwingUtilities.getAncestorOfClass(JPopupMenu.class, splitButton));
			var undo = SwingUiDispatcher.callAndWait(project::getUndoController);
			var beforeHistory = SwingUiDispatcher.callAndWait(undo::getEditNames);
			boolean dirty = SwingUiDispatcher.callAndWait(project::needsSaving);
			WindowAcceptanceAssertions.clickComponent(robot, splitButton);
			GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() -> chart.isShowing() && chart.getInteractor().isSplitMode()),
				"the real Ribbon command must arm Split on its visible chart");
			String popupReceipt = focusTaskTabWithoutSplitPopup(ui, document, chart, taskTab.get(), splitPopup);
			System.out.println(popupReceipt);
			GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() -> taskTab.get().isFocusOwner()
				&& KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusedWindow() == ui.window()
				&& ui.manager().getCurrentFrame() == document),
				"the exact document window and Ribbon button must own physical focus; " + popupReceipt);
			try (var observed = SwingUiDispatcher.callAndWait(() -> new RibbonEscapeObservation(
					ui.window().getRootPane(), ui.manager(), document, chart, taskTab.get()))) {
				try {
					SwingUiDispatcher.runAndWait(observed::assertReadyForSingleEscape);
					robot.keyPress(KeyEvent.VK_ESCAPE);
					robot.keyRelease(KeyEvent.VK_ESCAPE);
					GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() -> !chart.getInteractor().isSplitMode()),
						"the stock root Escape must cancel Split from actual Ribbon focus");
					SwingUiDispatcher.runAndWait(observed::assertOwnSingleEscape);
					assertEquals(Cursor.DEFAULT_CURSOR, SwingUiDispatcher.callAndWait(() -> chart.getCursor().getType()));
					System.out.println(SwingUiDispatcher.callAndWait(observed::describe));
				} catch (AssertionError failure) {
					throw new AssertionError(failure.getMessage() + "\n" + popupReceipt + "\n"
						+ SwingUiDispatcher.callAndWait(observed::describe), failure);
				}
			}

			WindowAcceptanceAssertions.clickComponent(robot,
				RibbonGuiSupport.findVisibleOrExpand(robot, ui.window(), "RibbonTaskSplit"));
			GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() -> chart.isShowing() && chart.getInteractor().isSplitMode()),
				"the Ribbon must re-arm Split on the same chart");
			var viewTab = GuiAcceptanceSupport.findShowingButtonByText(ui.window(),
				ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title"));
			WindowAcceptanceAssertions.clickComponent(robot, viewTab);
			GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(viewTab::isSelected),
				"the real View ribbon tab must become selected");
			assertTrue(SwingUiDispatcher.callAndWait(() -> chart.getInteractor().isSplitMode()),
				"the Ribbon still holds Split before the real Timeline toggle");
			WindowAcceptanceAssertions.clickComponent(robot,
				RibbonGuiSupport.findVisibleOrExpand(robot, ui.window(), "RibbonTimeline"));
			GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() ->
				chart.isShowing() && !chart.getInteractor().isSplitMode() && document.getEmbeddedTimelineDialog() != null
					&& document.getActiveTopView() == document.getGanttView() && document.getTimelineView().isShowing()
					&& document.getTimelineView().getLocationOnScreen().y + document.getTimelineView().getHeight() <= chart.getLocationOnScreen().y),
				"Timeline and Gantt must be visible together, with Timeline above Gantt and Split retired");
			WindowAcceptanceAssertions.clickComponent(robot,
				RibbonGuiSupport.findVisibleOrExpand(robot, ui.window(), "RibbonTimeline"));
			GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() ->
				chart.isShowing() && !chart.getInteractor().isSplitMode()
					&& document.getActiveTopView() == document.getGanttView() && !document.isTimelineVisible()),
				"the real Timeline toggle must restore Gantt without re-arming Split");
			// Showing the pane from Tracking is not navigation to Standard. The selected
			// sheet cell, scroll position and working Gantt instance remain owned by Tracking.
			SwingUtilities.invokeAndWait(document::activateTrackingGanttView);
			var sheet = SwingUiDispatcher.callAndWait(document::getTopSpreadSheet);
			SwingUtilities.invokeAndWait(() -> {
				sheet.changeSelection(12, 1, false, false);
				sheet.scrollRectToVisible(sheet.getCellRect(12, 1, true));
			});
			var selected = SwingUiDispatcher.callAndWait(sheet::getSelectedRow);
			var leading = SwingUiDispatcher.callAndWait(() -> sheet.getSelectionModel().getLeadSelectionIndex());
			var scroll = SwingUiDispatcher.callAndWait(() -> ((JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, sheet)).getViewPosition());
			for (boolean shown : new boolean[]{true, false}) {
				WindowAcceptanceAssertions.clickComponent(robot, RibbonGuiSupport.findVisibleOrExpand(robot, ui.window(), "RibbonTimeline"));
				GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() -> document.isTimelineVisible() == shown
						&& chart.isShowing() && document.getActiveTopView() == document.getGanttView() && document.getGanttView().isTracking()),
					"Timeline must not leave Tracking");
				assertEquals(selected, SwingUiDispatcher.callAndWait(sheet::getSelectedRow));
				assertEquals(leading, SwingUiDispatcher.callAndWait(() -> sheet.getSelectionModel().getLeadSelectionIndex()));
				assertEquals(scroll, SwingUiDispatcher.callAndWait(() -> ((JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, sheet)).getViewPosition()));
			}
			assertEquals(beforeHistory, SwingUiDispatcher.callAndWait(undo::getEditNames));
			assertEquals(dirty, SwingUiDispatcher.callAndWait(project::needsSaving));
		}
		assertArrayEquals(bytes, Files.readAllBytes(input));
		assertEquals(mtime, Files.getLastModifiedTime(input));
	}

	/** Assert the real Split command has released its popup; do not dismiss it for the product. */
	private static String focusTaskTabWithoutSplitPopup(GuiProjectWindow ui, DocumentFrame document, Gantt chart,
			AbstractButton tab, JPopupMenu splitPopup) throws Exception {
		GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() ->
			(splitPopup == null || !splitPopup.isShowing())
				&& MenuSelectionManager.defaultManager().getSelectedPath().length == 0),
			"Split must close its responsive command popup without a second click or Escape");
		SwingUiDispatcher.runAndWait(() -> {
			JRootPane root = ui.window().getRootPane();
			assertTrue(ui.manager().getCurrentFrame() == document && SwingUtilities.getRootPane(document) == root
				&& SwingUtilities.getRootPane(chart) == root && chart.getInteractor().isSplitMode()
				&& tab.isShowing() && tab.isSelected() && SwingUtilities.getRootPane(tab) == root
				&& KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusedWindow() == ui.window()
				&& visibleModalLayers(root).isEmpty(), "The same unobscured document must keep its Split armed");
			tab.requestFocusInWindow();
		});
		return "Split command popup captured=" + (splitPopup != null) + "; no popup before document Escape";
	}

	private static List<String> visibleModalLayers(JRootPane root) {
		return Arrays.stream(root.getLayeredPane().getComponentsInLayer(JLayeredPane.MODAL_LAYER.intValue()))
			.filter(Component::isVisible).map(component -> component.getClass().getName()).toList();
	}

	/** Observes only the owning stock tab and its already-installed action during one test key press. */
	private static final class RibbonEscapeObservation implements AutoCloseable {
		private static final KeyStroke ESCAPE = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
		private static final int MAX_TRACE_EVENTS = 6;
		private final JRootPane root;
		private final GraphicManager manager;
		private final DocumentFrame document;
		private final Gantt chart;
		private final AbstractButton tab;
		private final Object binding;
		private final Action original;
		private final Action observation;
		private final String before;
		private final List<String> events = new ArrayList<>();
		private final KeyAdapter tabKeys;
		private int tabPresses;
		private int rootCalls;
		private int exactRootCalls;
		private int exactTabFocusCalls;

		private RibbonEscapeObservation(JRootPane root, GraphicManager manager, DocumentFrame document,
				Gantt chart, AbstractButton tab) {
			this.root = root;
			this.manager = manager;
			this.document = document;
			this.chart = chart;
			this.tab = tab;
			binding = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(ESCAPE);
			original = binding == null ? null : root.getActionMap().get(binding);
			tabKeys = new KeyAdapter() {
				@Override public void keyPressed(KeyEvent event) {
					if (event.getKeyCode() != KeyEvent.VK_ESCAPE) return;
					tabPresses++;
					record("tabPressed modifiers=" + event.getModifiersEx() + " consumed=" + event.isConsumed()
						+ " exactTabSource=" + (event.getSource() == tab) + " " + snapshot());
					// Never consume, implement, or re-dispatch a key here.
				}
			};
			observation = original == null ? null : new AbstractAction() {
				@Override public boolean isEnabled() { return original.isEnabled(); }
				@Override public Object getValue(String key) { return original.getValue(key); }
				@Override public boolean accept(Object sender) { return original.accept(sender); }
				@Override public void actionPerformed(ActionEvent event) {
					rootCalls++;
					if (event.getSource() == root) exactRootCalls++;
					if (KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() == tab)
						exactTabFocusCalls++;
					record("rootBefore sourceExact=" + (event.getSource() == root) + " " + snapshot());
					original.actionPerformed(event);
					record("rootAfter " + snapshot());
				}
			};
			before = snapshot();
			if (observation != null) root.getActionMap().put(binding, observation);
			tab.addKeyListener(tabKeys);
		}

		private void record(String event) {
			if (events.size() < MAX_TRACE_EVENTS) events.add(event);
		}

		private void assertReadyForSingleEscape() {
			var keyboard = KeyboardFocusManager.getCurrentKeyboardFocusManager();
			assertTrue(chart.getInteractor().isSplitMode() && keyboard.getFocusOwner() == tab
				&& keyboard.getFocusedWindow() == SwingUtilities.getWindowAncestor(root) && manager.getCurrentFrame() == document
				&& MenuSelectionManager.defaultManager().getSelectedPath().length == 0 && visibleModalLayers(root).isEmpty(),
				"One Escape requires the same exact focused, unobscured, armed document");
		}

		private void assertOwnSingleEscape() {
			assertEquals(1, tabPresses, "one real Escape press must reach the actual Task ribbon tab");
			assertEquals(1, rootCalls, "that Escape must dispatch the existing document root action once");
			assertEquals(1, exactRootCalls, "the action's source must be the registering JRootPane");
			assertEquals(1, exactTabFocusCalls, "the same Task tab must still own focus at document dispatch");
		}

		private String snapshot() {
			var kb = KeyboardFocusManager.getCurrentKeyboardFocusManager();
			Component focus = kb.getFocusOwner();
			var workspace = manager.getFrameManager();
			var view = document.getActiveTopView();
			var top = document.getActiveSpreadSheet();
			return "focusedWindowExact=" + (kb.getFocusedWindow() == SwingUtilities.getWindowAncestor(root))
				+ " focusIsTab=" + (focus == tab)
				+ " focusClass=" + (focus == null ? "none" : focus.getClass().getName())
				+ " focusRootExact=" + (focus != null && SwingUtilities.getRootPane(focus) == root)
				+ " rootShowing=" + root.isShowing() + " activeFrameExact=" + (manager.getCurrentFrame() == document)
				+ " workspaceActive=" + (workspace != null && workspace.isActive())
				+ " graphicManagerExact=" + (document.getGraphicManager() == manager)
				+ " registeredProjectExact=" + (manager.getFrameForProject(document.getProject()) == document)
				+ " documentRootExact=" + (SwingUtilities.getRootPane(document) == root)
				+ " menuDepth=" + MenuSelectionManager.defaultManager().getSelectedPath().length
				+ " visibleModalLayers=" + visibleModalLayers(root)
				+ " activeTableEditing=" + (top != null && top.isEditing())
				+ " activeChartExact=" + (view instanceof GanttView gantt && gantt.getGantt() == chart)
				+ " taskSheet=" + (view instanceof GanttView gantt && gantt.isTaskSheet())
				+ " rightPaneVisible=" + (view instanceof GanttView gantt && gantt.getRightScrollPane() != null
					&& gantt.getRightScrollPane().isVisible())
				+ " chartProjectExact=" + (chart.getProject() == document.getProject())
				+ " chartRootExact=" + (SwingUtilities.getRootPane(chart) == root)
				+ " chartShowing=" + chart.isShowing() + " split=" + chart.getInteractor().isSplitMode()
				+ " actionRegistered=" + (original != null);
		}

		private String describe() {
			return "Escape observation: tabPresses=" + tabPresses + " rootCalls=" + rootCalls + " exactRootCalls=" + exactRootCalls
				+ " exactTabFocusCalls=" + exactTabFocusCalls + "\nbefore " + before
				+ "\nevents " + events + "\nafter " + snapshot();
		}

		@Override public void close() {
			SwingUiDispatcher.runAndWait(() -> {
				tab.removeKeyListener(tabKeys);
				if (observation != null && root.getActionMap().get(binding) == observation)
					root.getActionMap().put(binding, original);
			});
		}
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
		NormalTask source = (NormalTask) project.getTaskList().stream().filter(t -> t.getId() == 6).findFirst().orElseThrow();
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

			var tips = ToolTipManager.sharedInstance();
			int originalInitial = SwingUiDispatcher.callAndWait(tips::getInitialDelay);
			int originalDismiss = SwingUiDispatcher.callAndWait(tips::getDismissDelay);
			var originalDates = List.of(source.getStart(), source.getEnd());
			var originalSplits = List.copyOf(source.getTaskSplitIntervals());
			boolean dirtyBeforeEscape = project.needsSaving();
			boolean undoBeforeEscape = SwingUiDispatcher.callAndWait(() -> project.getUndoController().canUndo());
			try {
				SwingUiDispatcher.runAndWait(() -> {
					tips.setInitialDelay(0);
					tips.setDismissDelay(20000);
					assertTrue(gantt.getInteractor().setSplitMode());
				});
				GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(gantt::isFocusOwner),
					"the Gantt itself must own native focus, not the task sheet or Ribbon");
				robot.mouseMove(aim.center().x - 50, aim.center().y);
				robot.mouseMove(aim.center().x, aim.center().y);
				GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "hover on compact bar while Split is armed");
				assertTrue(gantt.getInteractor().isSplitMode());
				assertEquals(before, bandPixels(robot, aim.upperEdge()), "Split mode must not show a link handle");
				String splitTip = tooltipAt(gantt, aim.center());
				assertTrue(splitTip.contains(source.getName()), "Split still shows ordinary task details");
				assertTrue(!splitTip.contains(japanese ? "バーの上端" : "upper edge"), "Split must not advertise linking");
				GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() -> hasLiveTooltip(gantt)),
					"the actual Swing tooltip must be showing before the native Escape");
				robot.keyPress(KeyEvent.VK_SHIFT);
				try {
					keyTap(robot, KeyEvent.VK_ESCAPE);
				} finally {
					robot.keyRelease(KeyEvent.VK_SHIFT);
				}
				GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "modified Escape");
				assertTrue(SwingUiDispatcher.callAndWait(() -> gantt.getInteractor().isSplitMode()
					&& hasLiveTooltip(gantt)), "Shift+Escape must not cancel the tool or dismiss the tooltip");
				keyTap(robot, KeyEvent.VK_ESCAPE);
				GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() -> !gantt.getInteractor().isSplitMode()
					&& !hasLiveTooltip(gantt)), "one Escape must dismiss the tooltip AND cancel Split, without a click");
				assertEquals(Cursor.DEFAULT_CURSOR, SwingUiDispatcher.callAndWait(() -> gantt.getCursor().getType()));
				assertEquals(originalDates, List.of(source.getStart(), source.getEnd()));
				assertEquals(originalSplits, source.getTaskSplitIntervals());
				assertEquals(dirtyBeforeEscape, project.needsSaving(), "canceling the tool must not dirty the project");
				assertEquals(undoBeforeEscape, SwingUiDispatcher.callAndWait(() -> project.getUndoController().canUndo()));

				robot.mouseMove(aim.center().x - 50, aim.center().y);
				robot.mouseMove(aim.center().x, aim.center().y);
				GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() -> hasLiveTooltip(gantt)),
					"ordinary Gantt tooltip must still open outside Split mode");
				keyTap(robot, KeyEvent.VK_ESCAPE);
				GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() -> !hasLiveTooltip(gantt)),
					"ordinary tooltip must still dismiss on Escape");

				var unrelatedEscape = new AtomicInteger();
				var localListener = new KeyAdapter() {
					@Override public void keyPressed(KeyEvent event) {
						if (event.getKeyCode() == KeyEvent.VK_ESCAPE && event.getModifiersEx() == 0) {
							unrelatedEscape.incrementAndGet();
							event.consume();
						}
					}
				};
				SwingUiDispatcher.runAndWait(() -> {
					assertTrue(gantt.getInteractor().setSplitMode());
					gantt.addKeyListener(localListener);
				});
				try {
					assertTrue(SwingUiDispatcher.callAndWait(() -> gantt.isFocusOwner() && !hasLiveTooltip(gantt)));
					keyTap(robot, KeyEvent.VK_ESCAPE);
					GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "another local handler's Escape");
					assertEquals(1, unrelatedEscape.get(), "the local consumer must receive the physical Esc");
					assertTrue(SwingUiDispatcher.callAndWait(() -> gantt.getInteractor().isSplitMode()),
						"an unrelated consumed Escape with no Gantt tooltip must not cancel Split");
				} finally {
					SwingUiDispatcher.runAndWait(() -> {
						gantt.removeKeyListener(localListener);
						gantt.getInteractor().cancelSplitMode();
					});
				}
			} finally {
				SwingUiDispatcher.runAndWait(() -> {
					tips.setInitialDelay(originalInitial);
					tips.setDismissDelay(originalDismiss);
				});
			}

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

	private static void keyTap(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
	}

	private static boolean hasLiveTooltip(Gantt chart) {
		for (Window window : Window.getWindows()) {
			if (window.isShowing() && UiComponentWalker.flatten(window).stream().anyMatch(component ->
					component instanceof JToolTip tip && tip.isShowing() && tip.getComponent() == chart)) return true;
		}
		return false;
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
			double top = ui.getBarY(sourceRow) + ui.getGanttRenderer().barShapeFor(sourceNode).offset();
			int centerY = (int) Math.round(top + ui.getGanttRenderer().barShapeFor(sourceNode).height() / 2.0d);
			int targetY = (int) Math.round(ui.getBarY(targetRow) + ui.getGanttRenderer().barShapeFor(targetNode).offset() + ui.getGanttRenderer().barShapeFor(targetNode).height() / 2.0d);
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

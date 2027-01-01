/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiJourney.InputMechanism;
import java.awt.Cursor;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.KeyEventDispatcher;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JMenuItem;
import javax.swing.JComponent;
import javax.swing.JSplitPane;
import javax.swing.JToolTip;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.KeyStroke;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.configuration.Dictionary;
import com.microproject.view.configuration.BarStyles;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.gantt.GanttInteractor;
import com.microproject.ui.view.gantt.GanttUI;
import com.microproject.ui.view.graph.GraphInteractor;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.view.views.GanttView;
import com.microproject.ui.view.graph.GraphZone;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.i18n.Messages;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.DateTime;
import com.microproject.util.Environment;

/** Robot coverage for moving a task bar and propagating an FS successor date. */
class GanttBarDateDragGuiAcceptanceTest {
	// GraphInteractor.scrollToVisible expands every drag point by 100 px in each direction.
	private static final int GRAPH_DRAG_SCROLL_RECT_MARGIN = 100;
	private JFrame frame;
	private Gantt gantt;
	private MainRibbonFrame projectWindow;
	private GraphicManager projectManager;
	private boolean previousNewLook;
	private boolean environmentCaptured;
	private RibbonDisplayMode previousRibbonDisplayMode;
	private boolean ribbonDisplayModeCaptured;
	private KeyEventDispatcher activeKeyObserver;

	@AfterEach
	void closeWindow() throws Exception {
		if (activeKeyObserver != null) {
			KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(activeKeyObserver);
			activeKeyObserver = null;
		}
		if (frame != null) SwingUtilities.invokeAndWait(() -> {
			frame.dispose();
			frame = null;
		});
		if (gantt != null) {
			gantt.cleanUp();
			gantt = null;
		}
		if (projectManager != null) SwingUtilities.invokeAndWait(() -> projectManager.cleanUp());
		if (projectWindow != null) SwingUtilities.invokeAndWait(() -> projectWindow.dispose());
		if (ribbonDisplayModeCaptured) RibbonDisplayPreferences.save(previousRibbonDisplayMode);
		if (environmentCaptured) {
			Environment.setNewLook(previousNewLook);
		}
	}

	@Test
	void robotReadOnlyProjectDisablesTaskSplitCommand() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		environmentCaptured = true;
		Environment.setNewLook(true);
		Fixture fixture = createFixture(DependencyType.FS, false);
		fixture.project.setReadOnly(true);
		DocumentFrame document = showRibbonFixture(fixture, "Read-only Gantt split GUI acceptance");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		projectWindow.toFront();
		projectWindow.requestFocus();
		com.microproject.ui.testsupport.RibbonGuiSupport.findVisibleOrExpand(robot,
			projectWindow.getRibbonPanel(), "RibbonTaskSplit");
		boolean[] splitEnabled = { true };
		GuiAcceptanceSupport.await(() -> {
			splitEnabled[0] = projectManager.getAction("TaskSplit").isEnabled();
			return !splitEnabled[0];
		},
			"read-only project must disable the Task Split ribbon command");
		javax.swing.AbstractButton splitButton = com.microproject.ui.testsupport.RibbonGuiSupport.findVisibleOrExpand(robot,
			projectWindow.getRibbonPanel(), "RibbonTaskSplit");
		boolean[] buttonEnabled = { true };
		boolean[] modeStarted = { true };
		SwingUtilities.invokeAndWait(() -> {
			buttonEnabled[0] = splitButton.isEnabled();
			modeStarted[0] = ((GanttView) document.getActiveTopView()).getGantt().getInteractor().setSplitMode();
		});
		assertFalse(buttonEnabled[0], "the user-visible Task Split ribbon control must be disabled");
		assertFalse(modeStarted[0], "the Gantt mode entry must reject read-only projects");
		assertEquals(List.of(), fixture.predecessor.getTaskSplitIntervals(),
			"disabled mode entry must not mutate split intervals");
	}

	@ParameterizedTest(name = "Split entry and every cancellation at requested width {0}")
	@ValueSource(ints = {1050, 1800})
	void robotSplitCursorEndsWithEveryExitThatDoesNotSplit(int width) throws Exception {
		// #1544: the split cursor must not stay on the chart after Split mode ends.
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		environmentCaptured = true;
		Environment.setNewLook(true);
		Fixture fixture = createFixture(DependencyType.FS, false);
		DocumentFrame document = showRibbonFixture(fixture, "Gantt split cursor exit GUI acceptance");
		SwingUtilities.invokeAndWait(() -> placeInUsableArea(projectWindow, width, 650));
		// The document re-activates its Gantt view from a queued EDT task after it is shown; read the view
		// on the EDT once that has run instead of racing the switch from the test thread.
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> document.getActiveTopView() instanceof GanttView),
			"the shown document did not keep the Gantt view active");
		GanttView[] activeView = new GanttView[1];
		GanttInteractor[] activeInteractor = new GanttInteractor[1];
		SwingUtilities.invokeAndWait(() -> {
			activeView[0] = (GanttView) document.getActiveTopView();
			activeInteractor[0] = activeView[0].getGantt().getInteractor();
		});
		GanttView view = activeView[0];
		GanttInteractor interactor = activeInteractor[0];
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		projectWindow.toFront();
		projectWindow.requestFocus();
		javax.swing.JTextField search = readHistoryState(() -> com.microproject.ui.menu.testsupport.UiComponentWalker.flatten(projectWindow).stream()
			.filter(component -> "officeChromeSearchField".equals(component.getName()))
			.map(component -> (javax.swing.JTextField) component).findFirst().orElseThrow());
		com.microproject.ui.testsupport.WindowAcceptanceAssertions.clickComponent(robot, search);
		GuiAcceptanceSupport.await(() -> onEdtValue(search::isFocusOwner), "search must own focus before invoking Split");
		Rectangle bar = barBounds(fixture);
		Point barPoint = new Point(bar.x + bar.width / 2, bar.y + bar.height / 2);
		Point[] whitespace = new Point[1];
		Point[] table = new Point[1];
		SwingUtilities.invokeAndWait(() -> {
			Point ganttOrigin = gantt.getLocationOnScreen();
			Rectangle visible = gantt.getVisibleRect();
			whitespace[0] = new Point(ganttOrigin.x + visible.x + visible.width - 30, barPoint.y);
			Point sheetOrigin = view.getSpreadSheet().getLocationOnScreen();
			table[0] = new Point(sheetOrigin.x + Math.max(20, view.getSpreadSheet().getWidth() / 2), barPoint.y);
		});

		robot.mouseMove(whitespace[0].x, whitespace[0].y);
		robot.waitForIdle();
		assertSplitCursor(interactor, false, "before the split command, over calendar whitespace");

		enterSplitMode(robot, interactor);
		robot.mouseMove(whitespace[0].x, whitespace[0].y);
		robot.waitForIdle();
		assertSplitCursor(interactor, true, "after the split command, over calendar whitespace of a task row");
		robot.mouseMove(barPoint.x, barPoint.y);
		robot.waitForIdle();
		assertSplitCursor(interactor, true, "after the split command, over a task bar");
		robot.mouseMove(table[0].x, table[0].y);
		robot.waitForIdle();
		int[] tableCursor = new int[1];
		SwingUtilities.invokeAndWait(() -> tableCursor[0] = view.getSpreadSheet().getCursor().getType());
		System.out.println("[#1544] after the split command, over the task table: tableCursorType=" + tableCursor[0]);
		assertTrue(tableCursor[0] != Cursor.CUSTOM_CURSOR, "the task table never shows the split cursor");

		robot.mouseMove(whitespace[0].x, whitespace[0].y);
		robot.keyPress(KeyEvent.VK_ESCAPE);
		robot.keyRelease(KeyEvent.VK_ESCAPE);
		robot.waitForIdle();
		assertSplitCursor(interactor, false, "after Escape");

		enterSplitMode(robot, interactor);
		robot.mouseMove(whitespace[0].x, whitespace[0].y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		assertSplitCursor(interactor, false, "after a left click on calendar whitespace of a task row");
		robot.mouseMove(barPoint.x, barPoint.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		assertEquals(List.of(), fixture.predecessor.getTaskSplitIntervals(),
			"a bar click after Split mode ended must not split the task");

		enterSplitMode(robot, interactor);
		robot.mouseMove(whitespace[0].x, whitespace[0].y);
		robot.mousePress(InputEvent.BUTTON3_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK);
		robot.waitForIdle();
		assertSplitCursor(interactor, false, "after a right click, before the pointer moves");
		robot.keyPress(KeyEvent.VK_ESCAPE);
		robot.keyRelease(KeyEvent.VK_ESCAPE);
		robot.waitForIdle();

		enterSplitMode(robot, interactor);
		robot.mouseMove(table[0].x, table[0].y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		robot.mouseMove(whitespace[0].x, whitespace[0].y);
		robot.waitForIdle();
		assertSplitCursor(interactor, false, "after moving to the task table and back to the chart");
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> view.getSpreadSheet().isFocusOwner()), "table should own focus");
		enterSplitMode(robot, interactor);
		GuiAcceptanceSupport.await(() -> onEdtValue(gantt::isFocusOwner), "Split needs chart focus after a table-originating command");
		com.microproject.ui.testsupport.WindowAcceptanceAssertions.clickComponent(robot, search);
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> search.isFocusOwner() && !interactor.isSplitMode()), "explicit search click must cancel Split");

		assertEquals(List.of(), fixture.predecessor.getTaskSplitIntervals(),
			"no exit may split the task");
	}

	@Test
	void splitAndOrdinaryRibbonFocusStayWithTheirOwnDocument() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "desktop required");
		previousNewLook = Environment.isNewLook();
		environmentCaptured = true;
		Environment.setNewLook(true);
		Fixture fixture = createFixture(DependencyType.FS, false);
		DocumentFrame first = showRibbonFixture(fixture, "First split focus document");
		var firstView = readHistoryState(() -> (GanttView) first.getActiveTopView());
		var robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		activateWindow(robot);
		clickCell(robot, firstView.getSpreadSheet(), 0, findColumn(firstView.getSpreadSheet(), "Field.name"));
		GuiAcceptanceSupport.await(() -> onEdtValue(firstView.getSpreadSheet()::isFocusOwner), "first table should own focus");

		var undo = new DataFactoryUndoController();
		var peer = Project.createProject(ResourcePool.createRourcePool("Peer split focus", undo), undo);
		peer.initialize(false, false);
		peer.createScriptedTask().setName("Peer task");
		peer.recalculate();
		DocumentFrame second = readHistoryState(() -> projectManager.addProjectFrame(peer));
		var owner = readHistoryState(() -> (MainRibbonFrame) SwingUtilities.getWindowAncestor(second));
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> owner != projectWindow && second.isActive() && second.isShowing()),
				"second document must have its own active window");
		var peerView = readHistoryState(() -> (GanttView) second.getActiveTopView());
		var peerSheet = peerView.getSpreadSheet();
		SwingUtilities.invokeAndWait(() -> {
			projectWindow.setAlwaysOnTop(false);
			owner.setAlwaysOnTop(true);
			owner.toFront();
			owner.requestFocus();
		});
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> owner.isActive() && owner.isFocused() && peerSheet.isShowing()), "peer desktop must be ready");
		clickCell(robot, peerSheet, 0, findColumn(peerSheet, "Field.name"));
		GuiAcceptanceSupport.await(() -> onEdtValue(peerSheet::isFocusOwner), "peer table should own focus");
		enterSplitMode(robot, owner, peerView.getGantt().getInteractor());
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> peerView.getGantt().isFocusOwner()
				&& !first.isActive() && !firstView.getGantt().getInteractor().isSplitMode()),
				"Split must own only the active peer chart");
		SwingUtilities.invokeAndWait(() -> {
			owner.setAlwaysOnTop(false);
			projectWindow.setAlwaysOnTop(true);
			projectWindow.toFront();
			projectWindow.requestFocus();
		});
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> projectWindow.isActive() && projectWindow.isFocused()
				&& firstView.getSpreadSheet().isShowing()), "first desktop must be ready again");
		clickCell(robot, firstView.getSpreadSheet(), 0, findColumn(firstView.getSpreadSheet(), "Field.name"));
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> first.isActive() && firstView.getSpreadSheet().isFocusOwner()
				&& !peerView.getGantt().getInteractor().isSplitMode()), "switching documents must cancel the peer Split");
		robot.keyPress(KeyEvent.VK_CONTROL);
		try {
			clickCell(robot, firstView.getSpreadSheet(), 1, findColumn(firstView.getSpreadSheet(), "Field.name"));
		} finally {
			robot.keyRelease(KeyEvent.VK_CONTROL);
		}
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> firstView.getSpreadSheet().getSelectedRowCount() == 2),
				"ordinary Link command requires both task rows selected");
		var link = RibbonGuiSupport.findVisibleOrExpand(robot, projectWindow.getRibbonPanel(), "RibbonLink");
		RibbonGuiSupport.clickSplitPrimary(robot, link);
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> fixture.successor.getPredecessorList().size() == 1
				&& first.isActive() && firstView.getSpreadSheet().isFocusOwner() && !peerSheet.isFocusOwner()),
				"ordinary Link must mutate and return focus only to the current document");
		assertTrue(readHistoryState(() -> peer.getTaskList().stream().allMatch(task -> task.getPredecessorList().isEmpty())),
				"ordinary Link must leave the peer task untouched");
	}

	private void enterSplitMode(Robot robot, GanttInteractor interactor) throws Exception {
		enterSplitMode(robot, projectWindow, interactor);
	}

	private void enterSplitMode(Robot robot, MainRibbonFrame owner, GanttInteractor interactor) throws Exception {
		javax.swing.AbstractButton splitButton = RibbonGuiSupport.findVisibleOrExpand(robot,
			owner.getRibbonPanel(), "RibbonTaskSplit");
		System.out.println("Split entry width=" + readHistoryState(owner::getWidth)
			+ " route=" + readHistoryState(() -> SwingUtilities.getAncestorOfClass(javax.swing.JPopupMenu.class, splitButton) == null
				? "direct ribbon" : "collapsed group"));
		RibbonGuiSupport.clickSplitPrimary(robot, splitButton);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> onEdtValue(interactor::isSplitMode),
			"the Task Split command did not start Split mode");
		// #2133: at this window width the Split command sits in a collapsed ribbon group. The group closes
		// after its command runs, so the first Escape belongs to Split mode.
		GuiAcceptanceSupport.await(
			() -> onEdtValue(() -> javax.swing.MenuSelectionManager.defaultManager().getSelectedPath().length == 0),
			"the collapsed ribbon group stayed open after its command");
		assertTrue(onEdtValue(interactor::isSplitMode), "closing the collapsed ribbon group must keep Split mode");
	}

	private void assertSplitCursor(GanttInteractor interactor, boolean expectedSplit, String when) throws Exception {
		boolean[] split = new boolean[1];
		int[] cursorType = new int[1];
		SwingUtilities.invokeAndWait(() -> {
			split[0] = interactor.isSplitMode();
			cursorType[0] = gantt.getCursor().getType();
		});
		System.out.println("[#1544] " + when + ": splitMode=" + split[0] + " cursorType=" + cursorType[0]);
		assertEquals(expectedSplit, split[0], "Split mode " + when);
		if (expectedSplit)
			assertTrue(cursorType[0] != Cursor.DEFAULT_CURSOR, "the split cursor shows " + when);
		else
			assertEquals(Cursor.DEFAULT_CURSOR, cursorType[0], "the chart cursor is the default " + when);
	}

	private static boolean onEdtValue(java.util.function.BooleanSupplier supplier) {
		boolean[] value = new boolean[1];
		try {
			SwingUtilities.invokeAndWait(() -> value[0] = supplier.getAsBoolean());
		} catch (Exception failure) {
			throw new AssertionError(failure);
		}
		return value[0];
	}

	@Test
	void robotCtrlNumpadDivideAndMultiplyZoomActiveGanttFromGanttAndSpreadsheetFocus() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		environmentCaptured = true;
		Environment.setNewLook(true);
		Fixture fixture = createFixture(DependencyType.FS, false);
		DocumentFrame[] document = new DocumentFrame[1];
		SwingUtilities.invokeAndWait(() -> {
			projectWindow = new MainRibbonFrame("Gantt keypad zoom GUI acceptance", null);
			projectManager = new GraphicManager(projectWindow);
			projectWindow.setGraphicManager(projectManager);
			projectManager.initView();
			document[0] = projectManager.addProjectFrame(fixture.project);
			placeInUsableArea(projectWindow, 1050, 650);
			projectWindow.setAlwaysOnTop(true);
			projectWindow.setVisible(true);
			document[0].activateGanttView();
		});
		GuiAcceptanceSupport.await(() -> projectWindow.isShowing() && document[0].isShowing(),
			"Gantt project window did not become visible");
		GanttView[] view = new GanttView[1];
		int[] initialScale = new int[1];
		int[] shortcutInvocations = new int[1];
		int[] divideScale = new int[1];
		Point[] tableViewportPosition = new Point[1];
		int[] ganttViewportY = new int[1];
		long[] initialStart = new long[1];
		long[] initialEnd = new long[1];
		SwingUtilities.invokeAndWait(() -> {
			view[0] = (GanttView) document[0].getActiveTopView();
			if (!view[0].canZoomIn())
				view[0].zoomOut();
			initialScale[0] = view[0].getScale();
			javax.swing.JViewport tableViewport = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(
				javax.swing.JViewport.class, view[0].getSpreadSheet());
			javax.swing.JViewport ganttViewport = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(
				javax.swing.JViewport.class, view[0].getGantt());
			assertTrue(tableViewport != null, "task table must be hosted by a viewport");
			assertTrue(ganttViewport != null, "Gantt must be hosted by a viewport");
			tableViewportPosition[0] = tableViewport.getViewPosition();
			ganttViewportY[0] = ganttViewport.getViewPosition().y;
			initialStart[0] = fixture.predecessor.getStart();
			initialEnd[0] = fixture.predecessor.getEnd();
			assertTrue(projectManager.isDocumentActive(), "project document must be the active frame");
			assertEquals(document[0], projectManager.getCurrentFrame());
			var divide = javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_DIVIDE, InputEvent.CTRL_DOWN_MASK);
			Object actionKey = projectWindow.getRootPane()
				.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW).get(divide);
			assertEquals("GanttKeypadZoomIn", actionKey);
			Action zoomAction = projectWindow.getRootPane().getActionMap().get(actionKey);
			projectWindow.getRootPane().getActionMap().put(actionKey, new AbstractAction() {
				private static final long serialVersionUID = 1L;
				@Override public void actionPerformed(java.awt.event.ActionEvent event) {
					shortcutInvocations[0]++;
					zoomAction.actionPerformed(event);
				}
			});
			var multiply = javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_MULTIPLY, InputEvent.CTRL_DOWN_MASK);
			Object multiplyActionKey = projectWindow.getRootPane()
				.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW).get(multiply);
			assertEquals("GanttKeypadZoomOut", multiplyActionKey);
			Action zoomOutAction = projectWindow.getRootPane().getActionMap().get(multiplyActionKey);
			projectWindow.getRootPane().getActionMap().put(multiplyActionKey, new AbstractAction() {
				private static final long serialVersionUID = 1L;
				@Override public void actionPerformed(java.awt.event.ActionEvent event) {
					shortcutInvocations[0]++;
					zoomOutAction.actionPerformed(event);
				}
			});
		});
		assertTrue(view[0].canZoomIn(), "fixture must allow zooming in");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		int[] observedDivideEvents = new int[1];
		int[] observedMultiplyEvents = new int[1];
		String[] observedMultiplyDetails = new String[1];
		KeyEventDispatcher keyObserver = event -> {
			if (event.getID() == KeyEvent.KEY_PRESSED) {
				if (event.getKeyCode() == KeyEvent.VK_DIVIDE) observedDivideEvents[0]++;
			if (event.getKeyCode() == KeyEvent.VK_MULTIPLY) {
				observedMultiplyEvents[0]++;
				javax.swing.KeyStroke stroke = javax.swing.KeyStroke.getKeyStrokeForEvent(event);
				Object resolved = projectWindow.getRootPane()
					.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW).get(stroke);
				javax.swing.InputMap focusedInputMap = view[0].getSpreadSheet()
					.getInputMap(javax.swing.JComponent.WHEN_FOCUSED);
				javax.swing.InputMap ancestorInputMap = view[0].getSpreadSheet()
					.getInputMap(javax.swing.JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
				observedMultiplyDetails[0] = "code=" + event.getKeyCode() + ", location=" + event.getKeyLocation()
					+ ", modifiersEx=" + event.getModifiersEx() + ", char=" + event.getKeyChar()
					+ ", source=" + event.getSource().getClass().getName() + ", stroke=" + stroke
					+ ", resolvedAction=" + resolved + ", spreadsheetFocusedBinding=" + focusedInputMap.get(stroke)
					+ ", spreadsheetAncestorBinding=" + ancestorInputMap.get(stroke);
			}
			}
			return false;
		};
		KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keyObserver);
		activeKeyObserver = keyObserver;
		projectWindow.toFront();
		projectWindow.requestFocus();
		robot.mouseMove(projectWindow.getX() + 35, projectWindow.getY() + 12);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(projectWindow::isActive, "Gantt project window did not become the active native window");
		Rectangle[] visibleGanttArea = new Rectangle[1];
		Point[] ganttClickPoint = new Point[1];
		SwingUtilities.invokeAndWait(() -> {
			javax.swing.JViewport ganttViewport = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(
				javax.swing.JViewport.class, view[0].getGantt());
			assertTrue(ganttViewport != null, "Gantt must remain hosted by a visible viewport");
			Rectangle viewportBounds = new Rectangle(ganttViewport.getLocationOnScreen(), ganttViewport.getSize());
			Rectangle ganttBounds = new Rectangle(view[0].getGantt().getLocationOnScreen(), view[0].getGantt().getSize());
			Rectangle windowBounds = new Rectangle(projectWindow.getLocationOnScreen(), projectWindow.getSize());
			Rectangle screenBounds = projectWindow.getGraphicsConfiguration().getBounds();
			visibleGanttArea[0] = viewportBounds.intersection(ganttBounds).intersection(windowBounds).intersection(screenBounds);
			assertTrue(visibleGanttArea[0].width > 0 && visibleGanttArea[0].height > 0,
				"Gantt has no visible on-screen viewport area: viewport=" + viewportBounds + ", gantt="
					+ ganttBounds + ", window=" + windowBounds + ", screen=" + screenBounds);
			ganttClickPoint[0] = new Point(visibleGanttArea[0].x + visibleGanttArea[0].width / 2,
				visibleGanttArea[0].y + visibleGanttArea[0].height / 2);
			assertTrue(visibleGanttArea[0].contains(ganttClickPoint[0]),
				"Gantt focus click must be inside visible viewport area: point=" + ganttClickPoint[0]
					+ ", visible=" + visibleGanttArea[0]);
		});
		robot.mouseMove(ganttClickPoint[0].x, ganttClickPoint[0].y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		try {
			GuiAcceptanceSupport.await(() -> projectWindow.isActive()
				&& KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() == view[0].getGantt(),
				"Gantt did not acquire keyboard focus from the physical viewport click");
		} catch (AssertionError failure) {
			String[] focusState = new String[1];
			SwingUtilities.invokeAndWait(() -> {
				Component focusOwner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
				focusState[0] = "active=" + projectWindow.isActive() + ", showing=" + projectWindow.isShowing()
					+ ", focusOwner=" + (focusOwner == null ? "null" : focusOwner.getClass().getName())
					+ ", visibleGantt=" + visibleGanttArea[0] + ", click=" + ganttClickPoint[0];
			});
			throw new AssertionError("Gantt focus acquisition failed after physical click: " + focusState[0], failure);
		}
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_DIVIDE);
		robot.keyRelease(KeyEvent.VK_DIVIDE);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> shortcutInvocations[0] > 0,
			"physical Ctrl+Numpad Divide did not dispatch through the document root pane (observed key events: "
				+ observedDivideEvents[0] + ")");
		assertEquals(1, shortcutInvocations[0], "physical shortcut must dispatch through the document root pane once");
		assertTrue(view[0].getScale() != initialScale[0], "Ctrl+Numpad Divide must move one step toward zoom in");
		assertViewportPositionsUnchanged(view[0], tableViewportPosition[0], ganttViewportY[0]);
		assertEquals(initialStart[0], fixture.predecessor.getStart(), "zoom changed the task start date");
		assertEquals(initialEnd[0], fixture.predecessor.getEnd(), "zoom changed the task end date");
		divideScale[0] = view[0].getScale();
		shortcutInvocations[0] = 0;
		SwingUtilities.invokeAndWait(() -> {
			view[0].getGantt().requestFocus();
			view[0].getGantt().requestFocusInWindow();
		});
		GuiAcceptanceSupport.await(() -> KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()
			== view[0].getGantt(), "Gantt did not retain keyboard focus before Ctrl+Numpad Multiply");
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_MULTIPLY);
		robot.keyRelease(KeyEvent.VK_MULTIPLY);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> shortcutInvocations[0] > 0,
			"physical Ctrl+Numpad Multiply did not dispatch through the document root pane (observed key events: "
				+ observedMultiplyEvents[0] + ", details=" + observedMultiplyDetails[0] + ")");
		assertEquals(1, shortcutInvocations[0], "physical Ctrl+Numpad Multiply must dispatch through the document root pane once");
		assertEquals(initialScale[0], view[0].getScale(), "Ctrl+Numpad Multiply must reverse the prior zoom-in step");
		assertTrue(view[0].getScale() != divideScale[0], "physical Ctrl+Numpad Multiply did not zoom out");
		assertViewportPositionsUnchanged(view[0], tableViewportPosition[0], ganttViewportY[0]);
		assertEquals(initialStart[0], fixture.predecessor.getStart(), "zoom out changed the task start date");
		assertEquals(initialEnd[0], fixture.predecessor.getEnd(), "zoom out changed the task end date");

		java.awt.Point sheetLocation = view[0].getSpreadSheet().getLocationOnScreen();
		robot.mouseMove(sheetLocation.x + Math.max(20, view[0].getSpreadSheet().getWidth() / 2),
			sheetLocation.y + Math.max(20, view[0].getSpreadSheet().getHeight() / 2));
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		SwingUtilities.invokeAndWait(() -> {
			view[0].getSpreadSheet().requestFocus();
			view[0].getSpreadSheet().requestFocusInWindow();
		});
		GuiAcceptanceSupport.await(() -> KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()
			== view[0].getSpreadSheet(), "task table did not acquire keyboard focus before keypad zoom");
		shortcutInvocations[0] = 0;
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_DIVIDE);
		robot.keyRelease(KeyEvent.VK_DIVIDE);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> shortcutInvocations[0] > 0,
			"Ctrl+Numpad Divide did not dispatch from spreadsheet focus");
		assertEquals(1, shortcutInvocations[0], "spreadsheet-focused Divide must dispatch exactly once");
		assertTrue(view[0].getScale() != initialScale[0], "spreadsheet-focused Divide must zoom in");
		assertViewportPositionsUnchanged(view[0], tableViewportPosition[0], ganttViewportY[0]);
		assertEquals(initialStart[0], fixture.predecessor.getStart(), "spreadsheet-focused zoom changed the task start date");
		assertEquals(initialEnd[0], fixture.predecessor.getEnd(), "spreadsheet-focused zoom changed the task end date");
		shortcutInvocations[0] = 0;
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_MULTIPLY);
		robot.keyRelease(KeyEvent.VK_MULTIPLY);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.waitForIdle();
		KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keyObserver);
		activeKeyObserver = null;
		GuiAcceptanceSupport.await(() -> shortcutInvocations[0] > 0,
			"Ctrl+Numpad Multiply did not dispatch from spreadsheet focus; " + observedMultiplyDetails[0]);
		assertEquals(1, shortcutInvocations[0], "spreadsheet-focused Multiply must dispatch exactly once");
		assertEquals(initialScale[0], view[0].getScale(), "spreadsheet-focused Multiply must reverse Divide");
		assertViewportPositionsUnchanged(view[0], tableViewportPosition[0], ganttViewportY[0]);
		assertEquals(initialStart[0], fixture.predecessor.getStart(), "spreadsheet-focused zoom changed the task start date");
		assertEquals(initialEnd[0], fixture.predecessor.getEnd(), "spreadsheet-focused zoom changed the task end date");
		// Start exactly one notch from the upper boundary. The keyboard must refresh the same
		// registered Action that supplies the ribbon button, with no intervening mouse event.
		var viewTab = GuiAcceptanceSupport.findShowingButtonByText(projectWindow,
			java.util.ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title"));
		clickZoomControl(robot, viewTab);
		var zoomIn = com.microproject.ui.testsupport.RibbonGuiSupport.findVisibleOrExpand(robot, projectWindow, "RibbonZoomIn");
		var zoomOut = com.microproject.ui.testsupport.RibbonGuiSupport.findVisibleOrExpand(robot, projectWindow, "RibbonZoomOut");
		var undoBeforeBoundary = fixture.project.getUndoController().getUndoNames(10);
		SwingUtilities.invokeAndWait(() -> {
			view[0].getSpreadSheet().requestFocusInWindow();
			for (int step = 0; step < 64 && view[0].canZoomIn(); step++) view[0].zoomIn();
			assertFalse(view[0].canZoomIn(), "fixture did not reach the upper boundary");
			view[0].zoomOut();
			projectManager.setZoomButtons();
			assertTrue(zoomIn.isEnabled());
		});
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_DIVIDE);
		robot.keyRelease(KeyEvent.VK_DIVIDE);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.waitForIdle();
		SwingUtilities.invokeAndWait(() -> {
			assertFalse(view[0].canZoomIn(), "keyboard did not reach the upper boundary");
			assertFalse(zoomIn.isEnabled(), "keyboard left the ribbon Zoom In enabled at the boundary");
		});
		clickZoomControl(robot, zoomOut);
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(view[0].canZoomIn() && zoomIn.isEnabled(), "the ribbon command did not leave the boundary");
			assertEquals(undoBeforeBoundary, fixture.project.getUndoController().getUndoNames(10));
		});
	}

	private static void clickZoomControl(Robot robot, javax.swing.AbstractButton button) throws Exception {
		Point[] center = new Point[1];
		SwingUtilities.invokeAndWait(() -> {
			Point origin = button.getLocationOnScreen();
			center[0] = new Point(origin.x + button.getWidth() / 2, origin.y + button.getHeight() / 2);
		});
		robot.mouseMove(center[0].x, center[0].y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	/** Physical wheel coverage from both synchronized panes; each gesture has one observable owner. */
	@Test
	void robotWheelModifiersHaveOneOwnerFromGanttAndTaskTable() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		environmentCaptured = true;
		Environment.setNewLook(true);
		Fixture fixture = createFixture(DependencyType.FS, false);
		for (int index = 0; index < 40; index++) task(fixture.project, "Wheel task " + index, 1L);
		fixture.project.recalculate();
		DocumentFrame[] document = new DocumentFrame[1];
		SwingUtilities.invokeAndWait(() -> {
			projectWindow = new MainRibbonFrame("Gantt wheel GUI acceptance", null);
			projectManager = new GraphicManager(projectWindow);
			projectWindow.setGraphicManager(projectManager);
			projectManager.initView();
			document[0] = projectManager.addProjectFrame(fixture.project);
			projectWindow.setSize(760, 650);
			projectWindow.setLocation(20, 20);
			projectWindow.setAlwaysOnTop(true);
			projectWindow.setVisible(true);
			document[0].activateGanttView();
		});
		GuiAcceptanceSupport.await(() -> projectWindow.isShowing() && document[0].isShowing(),
			"Gantt wheel project window did not become visible");
		GanttView[] view = new GanttView[1];
		javax.swing.JViewport[] tableViewport = new javax.swing.JViewport[1];
		javax.swing.JViewport[] ganttViewport = new javax.swing.JViewport[1];
		javax.swing.JScrollPane[] tableScroll = new javax.swing.JScrollPane[1];
		javax.swing.JScrollPane[] ganttScroll = new javax.swing.JScrollPane[1];
		long[] taskStart = new long[1];
		long[] taskEnd = new long[1];
		SwingUtilities.invokeAndWait(() -> {
			view[0] = (GanttView) document[0].getActiveTopView();
			tableViewport[0] = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(
				javax.swing.JViewport.class, view[0].getSpreadSheet());
			tableScroll[0] = (javax.swing.JScrollPane) SwingUtilities.getAncestorOfClass(
				javax.swing.JScrollPane.class, view[0].getSpreadSheet());
			ganttViewport[0] = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(
				javax.swing.JViewport.class, view[0].getGantt());
			ganttScroll[0] = (javax.swing.JScrollPane) SwingUtilities.getAncestorOfClass(
				javax.swing.JScrollPane.class, view[0].getGantt());
			assertTrue(tableViewport[0] != null && ganttViewport[0] != null, "both panes must have viewports");
			while (!view[0].canZoomIn()) view[0].zoomOut();
			assertTrue(ganttViewport[0].getViewSize().height > ganttViewport[0].getExtentSize().height,
				"fixture must provide vertical scroll range");
			assertTrue(tableScroll[0].getHorizontalScrollBar().getMaximum()
				> tableScroll[0].getHorizontalScrollBar().getVisibleAmount(),
				"fixture must provide task-table horizontal scroll range");
			taskStart[0] = fixture.predecessor.getStart();
			taskEnd[0] = fixture.predecessor.getEnd();
		});
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		projectWindow.toFront();
		projectWindow.requestFocus();
		robot.delay(250);
		for (boolean overGantt : new boolean[] { true, false }) {
			SwingUtilities.invokeAndWait(() -> {
				ganttViewport[0].setViewPosition(new Point(0, 0));
				tableViewport[0].setViewPosition(new Point(0, 0));
			});
			java.awt.Component target = overGantt ? view[0].getGantt() : view[0].getSpreadSheet();
			java.awt.Component hitRegion = overGantt ? ganttViewport[0] : tableViewport[0];
			Point location = hitRegion.getLocationOnScreen();
			int x = location.x + Math.max(15, hitRegion.getWidth() / 2);
			int y = location.y + Math.max(15, hitRegion.getHeight() / 2);
			robot.mouseMove(x, y);
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			SwingUtilities.invokeAndWait(() -> {
				target.requestFocus();
				target.requestFocusInWindow();
			});
			GuiAcceptanceSupport.await(target::isFocusOwner,
				(overGantt ? "Gantt" : "task table") + " did not acquire focus before wheel route");
			Point ganttLocation = ganttViewport[0].getLocationOnScreen();
			robot.mouseMove(ganttLocation.x + Math.max(15, ganttViewport[0].getWidth() / 2),
				ganttLocation.y + Math.max(15, ganttViewport[0].getHeight() / 2));
			int initialGanttX = ganttViewport[0].getViewPosition().x;
			int initialTableX = tableViewport[0].getViewPosition().x;
			int beforeY = ganttViewport[0].getViewPosition().y;
			int rowStep = view[0].getGantt().getRowHeight() * 5;
			robot.mouseWheel(1);
			GuiAcceptanceSupport.await(() -> ganttViewport[0].getViewPosition().y != beforeY,
				"plain wheel from " + (overGantt ? "Gantt" : "task table") + " did not scroll");
			assertEquals(beforeY + rowStep, ganttViewport[0].getViewPosition().y,
				"plain wheel must advance exactly one owner step");
			assertEquals(ganttViewport[0].getViewPosition().y, tableViewport[0].getViewPosition().y,
				"plain wheel must keep task table and Gantt vertically synchronized");
			assertEquals(initialGanttX, ganttViewport[0].getViewPosition().x, "plain wheel must preserve Gantt horizontal position");
			assertEquals(initialTableX, tableViewport[0].getViewPosition().x, "plain wheel must preserve table horizontal position");
			assertEquals(taskStart[0], fixture.predecessor.getStart(), "wheel must preserve task start");
			assertEquals(taskEnd[0], fixture.predecessor.getEnd(), "wheel must preserve task end");

			javax.swing.JScrollPane targetScroll = ganttScroll[0];
			javax.swing.JViewport targetViewport = ganttViewport[0];
			javax.swing.JViewport otherViewport = tableViewport[0];
			int beforeX = targetViewport.getViewPosition().x;
			int otherX = otherViewport.getViewPosition().x;
			int beforeVertical = ganttViewport[0].getViewPosition().y;
			int horizontalStep = targetScroll.getHorizontalScrollBar().getUnitIncrement(1);
			int beforeHorizontalWheel = beforeX;
			robot.keyPress(KeyEvent.VK_SHIFT);
			try { robot.mouseWheel(1); } finally { robot.keyRelease(KeyEvent.VK_SHIFT); }
			GuiAcceptanceSupport.await(() -> targetViewport.getViewPosition().x != beforeHorizontalWheel,
				"Shift+wheel from " + (overGantt ? "Gantt" : "task table") + " did not scroll horizontally");
			assertEquals(beforeX + horizontalStep, targetViewport.getViewPosition().x,
				"Shift+wheel must move one horizontal unit");
			assertEquals(otherX, otherViewport.getViewPosition().x, "Shift+wheel must not scroll the other pane horizontally");
			assertEquals(beforeVertical, ganttViewport[0].getViewPosition().y, "Shift+wheel must not scroll vertically");
			assertEquals(tableViewport[0].getViewPosition().y, ganttViewport[0].getViewPosition().y,
				"Shift+wheel must preserve synchronized vertical positions");

			int beforeScale = view[0].getScale();
			int direction = beforeScale == view[0].getScaleCount() - 1 ? -1 : 1;
			beforeVertical = ganttViewport[0].getViewPosition().y;
			Point tableBeforeZoom = tableViewport[0].getViewPosition();
			robot.keyPress(KeyEvent.VK_CONTROL);
			try { robot.mouseWheel(direction); } finally { robot.keyRelease(KeyEvent.VK_CONTROL); }
			GuiAcceptanceSupport.await(() -> view[0].getScale() != beforeScale,
				"Ctrl+wheel from " + (overGantt ? "Gantt" : "task table") + " did not zoom");
			assertEquals(beforeScale + direction, view[0].getScale(), "Ctrl+wheel must change zoom by one step");
			assertEquals(beforeVertical, ganttViewport[0].getViewPosition().y, "Ctrl+wheel must preserve vertical position");
			assertEquals(tableBeforeZoom, tableViewport[0].getViewPosition(), "Ctrl+wheel must preserve table viewport position");
			assertEquals(taskStart[0], fixture.predecessor.getStart(), "wheel zoom must preserve task start");
			assertEquals(taskEnd[0], fixture.predecessor.getEnd(), "wheel zoom must preserve task end");
		}
	}

	@Test
	void robotCtrlNumpadZoomIsNoOpWhenResourceViewIsActive() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		environmentCaptured = true;
		Environment.setNewLook(true);
		Fixture fixture = createFixture(DependencyType.FS, false);
		DocumentFrame[] document = new DocumentFrame[1];
		SwingUtilities.invokeAndWait(() -> {
			projectWindow = new MainRibbonFrame("Non-Gantt keypad zoom GUI acceptance", null);
			projectManager = new GraphicManager(projectWindow);
			projectWindow.setGraphicManager(projectManager);
			projectManager.initView();
			document[0] = projectManager.addProjectFrame(fixture.project);
			placeInUsableArea(projectWindow, 1050, 650);
			projectWindow.setAlwaysOnTop(true);
			projectWindow.setVisible(true);
			document[0].activateGanttView();
		});
		GuiAcceptanceSupport.await(() -> projectWindow.isShowing() && document[0].isShowing(),
			"project window did not become visible");
		GanttView[] ganttView = new GanttView[1];
		Point[] ganttViewportPosition = new Point[1];
		int[] scale = new int[1];
		long[] start = new long[1];
		long[] end = new long[1];
		long[] successorStart = new long[1];
		long[] successorEnd = new long[1];
		SwingUtilities.invokeAndWait(() -> {
			ganttView[0] = (GanttView) document[0].getActiveTopView();
			javax.swing.JViewport viewport = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(
				javax.swing.JViewport.class, ganttView[0].getGantt());
			assertTrue(viewport != null, "Gantt must have a viewport before switching views");
			ganttViewportPosition[0] = viewport.getViewPosition();
			scale[0] = ganttView[0].getScale();
			start[0] = fixture.predecessor.getStart();
			end[0] = fixture.predecessor.getEnd();
			successorStart[0] = fixture.successor.getStart();
			successorEnd[0] = fixture.successor.getEnd();
			document[0].activateResourceView();
			assertTrue(document[0].getActiveTopView() instanceof ResourceView,
				"Resource View must be the active non-Gantt view before keypad input");
		});
		GuiAcceptanceSupport.await(() -> document[0].getResourceView().getSpreadSheet().isShowing(),
			"Resource View spreadsheet did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		GuiAcceptanceSupport.activateAndAwaitRenderedWindow(projectWindow, projectWindow.getContentPane(), robot, true,
			"Resource View keypad fixture");
		assertTrue(document[0].getActiveTopView() instanceof ResourceView,
			"caption activation must not change the tested active view");
		for (int key : new int[] { KeyEvent.VK_DIVIDE, KeyEvent.VK_MULTIPLY }) {
			robot.keyPress(KeyEvent.VK_CONTROL);
			robot.keyPress(key);
			robot.keyRelease(key);
			robot.keyRelease(KeyEvent.VK_CONTROL);
			robot.waitForIdle();
		}
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(document[0].getActiveTopView() instanceof ResourceView,
				"keypad input must not switch away from Resource View");
			assertEquals(scale[0], ganttView[0].getScale(), "non-Gantt keypad zoom changed the Gantt scale");
			javax.swing.JViewport viewport = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(
				javax.swing.JViewport.class, ganttView[0].getGantt());
			assertEquals(ganttViewportPosition[0], viewport.getViewPosition(),
				"non-Gantt keypad zoom changed the hidden Gantt viewport");
			assertEquals(start[0], fixture.predecessor.getStart(), "non-Gantt keypad zoom changed predecessor start");
			assertEquals(end[0], fixture.predecessor.getEnd(), "non-Gantt keypad zoom changed predecessor end");
			assertEquals(successorStart[0], fixture.successor.getStart(), "non-Gantt keypad zoom changed successor start");
			assertEquals(successorEnd[0], fixture.successor.getEnd(), "non-Gantt keypad zoom changed successor end");
		});
	}

	private void assertViewportPositionsUnchanged(GanttView view, Point expectedTablePosition, int expectedGanttY)
			throws Exception {
		Point[] tablePosition = new Point[1];
		int[] ganttY = new int[1];
		SwingUtilities.invokeAndWait(() -> {
			javax.swing.JViewport tableViewport = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(
				javax.swing.JViewport.class, view.getSpreadSheet());
			javax.swing.JViewport ganttViewport = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(
				javax.swing.JViewport.class, view.getGantt());
			tablePosition[0] = tableViewport.getViewPosition();
			ganttY[0] = ganttViewport.getViewPosition().y;
		});
		assertEquals(expectedTablePosition, tablePosition[0], "zoom changed the non-target task-table viewport position");
		assertEquals(expectedGanttY, ganttY[0], "zoom changed the non-target Gantt vertical viewport position");
	}

	// Fixed dates for the Standard calendar, independent of the scheduling code. In this
	// fixture SF ends at the prior workday's close, with no working time until A starts.
	@ParameterizedTest(name = "{0}: task table edits update both Gantt bars")
	@CsvSource({ "FS,15,16,18", "SS,10,10,12", "FF,12,15,17", "SF,9,9,11" })
	void robotTaskTableEditsRecalculateLinkedBars(DependencyType.Kind kind, int afterStart,
			int afterDuration, int afterFinish) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		long monday = utc("2026-06-08T08:00:00Z");
		Fixture f = createFixture(kind.code(), true, false, monday, monday);
		Robot robot = showLinkedTable(f);
		SwingUtilities.invokeAndWait(() -> gantt.durationFeedback().bind(f.sheet));
		editLinkedCell(robot, f.sheet, f.predecessor, "Field.start", "2026/06/10");
		assertLinkedSchedule(f, kind, 10, 12, afterStart);
		editLinkedCell(robot, f.sheet, f.predecessor, "Field.duration", "4");
		SwingUtilities.invokeAndWait(() -> {
			assertFalse(gantt.durationFeedback().highlights(f.predecessor));
			var cue = gantt.durationFeedback();
			var metrics = f.sheet.getFontMetrics(f.sheet.getFont());
			assertEquals("", cue.labelFor(metrics, 1), "no clipped badge on a narrow chart");
			String label = cue.labelFor(metrics, 2000);
			if (afterStart != afterDuration) {
				assertTrue(label.contains("1"), "the cue reports exactly one moved successor");
				assertEquals(label, f.sheet.getAccessibleContext().getAccessibleDescription());
				String shorter = cue.labelFor(metrics, metrics.stringWidth(label) - 1);
				assertFalse(shorter.isEmpty());
				assertTrue(metrics.stringWidth(shorter) < metrics.stringWidth(label));
			} else {
				assertEquals("", label, "an unchanged successor must not produce a cue");
			}
			assertEquals(afterStart != afterDuration, gantt.durationFeedback().highlights(f.successor),
				"Only a successor whose dates actually moved should be marked");
		});
		assertLinkedSchedule(f, kind, 10, 15, afterDuration);
		// A Finish immediately after Duration keeps four working days and moves Start.
		editLinkedCell(robot, f.sheet, f.predecessor, "Field.finish", "2026/06/17");
		SwingUtilities.invokeAndWait(() -> assertFalse(gantt.durationFeedback().highlights(f.successor)));
		assertLinkedSchedule(f, kind, 12, 17, afterFinish);
	}

	@Test
	void robotPredecessorCellReplacesLinkAndLagWithoutLeavingStaleDates() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Fixture f = createFixture(DependencyType.FS, true, false, utc("2026-06-08T08:00:00Z"),
			utc("2026-06-10T08:00:00Z"));
		Robot robot = showLinkedTable(f);
		record Edit(DependencyType.Kind kind, String lag, int successorDay) { }
		for (Edit edit : List.of(new Edit(DependencyType.Kind.SS, "", 10), new Edit(DependencyType.Kind.FF, "", 12),
				new Edit(DependencyType.Kind.SF, "", 9), new Edit(DependencyType.Kind.FS, "", 15),
				new Edit(DependencyType.Kind.FS, "-1d", 12), new Edit(DependencyType.Kind.FS, "+1d", 16))) {
			editLinkedCell(robot, f.sheet, f.successor, "Field.predecessors", "1" + edit.kind.name() + edit.lag);
			assertLinkedSchedule(f, edit.kind, 10, 12, edit.successorDay);
		}
	}

	private Robot showLinkedTable(Fixture f) throws Exception {
		showChainFixture(f);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot);
		return robot;
	}

	private static void editLinkedCell(Robot robot, SpreadSheet sheet, NormalTask task, String field, String value)
			throws Exception {
		int row = findTaskRow(sheet, task.getName());
		int column = findColumn(sheet, field);
		SwingUtilities.invokeAndWait(() -> sheet.scrollRectToVisible(sheet.getCellRect(row, column, true)));
		robot.waitForIdle();
		clickCell(robot, sheet, row, column);
		robot.keyPress(KeyEvent.VK_F2);
		robot.keyRelease(KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> sheet.getEditingRow() == row && sheet.getEditingColumn() == column,
			"F2 did not edit " + field);
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		for (char c : value.toCharArray()) {
			int key = c == '+' ? KeyEvent.VK_ADD : KeyEvent.getExtendedKeyCodeForChar(c);
			robot.keyPress(key);
			robot.keyRelease(key);
		}
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), field + " did not commit " + value);
		robot.waitForIdle();
	}

	private void assertLinkedSchedule(Fixture f, DependencyType.Kind kind, int start, int finish, int successor)
			throws Exception {
		assertJuneDates(f.predecessor, start, finish);
		assertJuneDates(f.successor, successor, successor);
		assertEquals(1, f.successor.getPredecessorList().size());
		Dependency link = (Dependency) f.successor.getPredecessorList().iterator().next();
		assertEquals(kind, link.getDependencyKind());
		assertEquals(f.predecessor, link.getPredecessor());
		for (NormalTask task : List.of(f.predecessor, f.successor)) {
			assertRenderedTableSchedule(f, task, null, null);
			assertRenderedBarMatchesTask(f, task);
		}
		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		MpoFileImporter importer = new MpoFileImporter();
		assertTrue(importer.saveProject(f.project, saved));
		Project reopened = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		reopened.recalculate();
		for (NormalTask task : List.of(f.predecessor, f.successor)) {
			NormalTask restored = reopened.getTaskList().stream().map(NormalTask.class::cast)
				.filter(t -> t.getUniqueId() == task.getUniqueId()).findFirst().orElseThrow();
			assertEquals(task.getStart(), restored.getStart(), "MPO start: " + task.getName());
			assertEquals(task.getEnd(), restored.getEnd(), "MPO finish: " + task.getName());
			if (task == f.successor) {
				assertEquals(1, restored.getPredecessorList().size());
				Dependency restoredLink = (Dependency) restored.getPredecessorList().iterator().next();
				assertEquals(kind, restoredLink.getDependencyKind());
				assertEquals(link.getLag(), restoredLink.getLag());
			}
		}
	}

	private static void assertJuneDates(NormalTask task, int start, int finish) {
		assertEquals(java.time.LocalDate.of(2026, 6, start).atTime(8, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli(),
			task.getStart(), "Start: " + task.getName());
		assertEquals(java.time.LocalDate.of(2026, 6, finish).atTime(17, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli(),
			task.getEnd(), "Finish: " + task.getName());
	}

	@ParameterizedTest(name = "physical {0} then keyboard history without another click")
	@ValueSource(strings = { "move", "finish", "finish-manual", "link" })
	void robotGanttGestureImmediatelyReplaysHistoryWithoutRefocusing(String gesture) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		var workingDay = DateTime.calendarInstance(2026, java.util.Calendar.JUNE, 8);
		setStandardTime(workingDay, 8);
		Fixture fixture = createFixture(DependencyType.FS, !gesture.equals("link"), false, workingDay.getTimeInMillis());
		boolean finish = gesture.startsWith("finish");
		boolean manual = gesture.equals("finish-manual");
		if (manual) SwingUtilities.invokeAndWait(() -> fixture.predecessor.setManuallyScheduled(true));
		DocumentFrame document = showRibbonFixture(fixture, "Gantt keyboard history");
		// Keep the before and after dates visible even if dragging scrolls the pane at its edge.
		SwingUtilities.invokeAndWait(() -> placeInUsableArea(projectWindow, 1450, 650));
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(35);
		activateGantt(robot);
		long initialStart = readHistoryState(fixture.predecessor::getStart);
		long initialEnd = readHistoryState(fixture.predecessor::getEnd);
		long initialSuccessor = readHistoryState(fixture.successor::getStart);
		long duration = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		long requestedFinish = finish
			? fixture.predecessor.getEffectiveWorkCalendar().add(initialEnd, 2L * duration, true) : initialEnd;
		if (finish) {
			// A finish uses the earlier boundary (Friday 17:00), not the next work start on Monday.
			// The fixture is Monday 08:00 through Wednesday 17:00, with no holiday or DST change.
			assertEquals(utc("2026-06-08T08:00:00Z"), initialStart, "fixture initial Start");
			assertEquals(utc("2026-06-10T17:00:00Z"), initialEnd, "fixture initial Finish");
			assertEquals(utc("2026-06-12T17:00:00Z"), requestedFinish, "fixture intended Finish");
			assertEquals(initialEnd + 2L * 86_400_000L, requestedFinish, "fixture finish must advance two weekdays");
			assertEquals(2L * duration, fixture.predecessor.getEffectiveWorkCalendar()
				.compare(requestedFinish, initialEnd, false), "fixture finish must extend by exactly two working days");
		}
		SwingUtilities.invokeAndWait(() -> {
			var view = (GanttView) document.getActiveTopView();
			if (finish) {
				// This is interior resize/history coverage, not the separate edge auto-scroll journey.
				// Give even a 1024 px desktop enough calendar room for both drag-scroll margins.
				view.setDividerLocation(0.5d);
				projectWindow.validate();
			}
			if (view.canZoomOut()) view.zoomOut();
		});
		if (finish) {
			showTaskBarInViewport(fixture, initialStart, Math.max(requestedFinish, initialEnd + 3L * 86_400_000L),
				GRAPH_DRAG_SCROLL_RECT_MARGIN + 8);
		} else {
			showTaskBarInViewport(fixture, initialStart, initialEnd + 3L * 86_400_000L);
		}
		Rectangle bar = barBounds(fixture, fixture.predecessor);
		Point center = new Point(bar.x + bar.width / 2, bar.y + bar.height / 2);
		robot.waitForIdle();
		java.awt.Color fill = robot.getPixelColor(center.x, center.y);
		if (!gesture.equals("link"))
			assertFalse(fill.equals(robot.getPixelColor(center.x, center.y + gantt.getRowHeight() * 2)),
				"the tested bar center must not sample the background");
		Point successorOriginal = null;
		java.awt.Color successorFill = null;
		if (finish) {
			Rectangle successorBar = barBounds(fixture, fixture.successor);
			successorOriginal = new Point(successorBar.x + successorBar.width / 2, successorBar.y + successorBar.height / 2);
			assertScreenPointInGanttViewport(fixture, successorOriginal, "original successor paint");
			successorFill = robot.getPixelColor(successorOriginal.x, successorOriginal.y);
			assertFalse(successorFill.equals(robot.getPixelColor(successorOriginal.x, successorOriginal.y + gantt.getRowHeight() * 2)),
				"the successor probe must contain actual bar paint");
		}
		var observedScheduleFacts = new java.util.ArrayList<List<Long>>();
		com.microproject.schedule.ScheduleEventListener observer = event -> {
			if (com.microproject.schedule.ScheduleEvent.SCHEDULE.equals(event.getType()))
				observedScheduleFacts.add(List.of(event.getPublicationRevision(), fixture.predecessor.getEnd(), fixture.successor.getStart()));
		};
		SwingUtilities.invokeAndWait(() -> fixture.project.addScheduleListener(observer));
		long extensionProbeDate = 0;
		LinkPaintProbe linkPaint = null;
		if (gesture.equals("link")) {
			Rectangle destination = barBounds(fixture, fixture.successor);
			linkPaint = createLinkPaintProbe(center, destination);
			assertLinkPaint(robot, linkPaint, false, "before link");
			drag(robot, center, new Point(destination.x + destination.width / 2, destination.y + destination.height / 2));
		} else if (finish) {
			extensionProbeDate = initialEnd + (requestedFinish - initialEnd) / 2;
			assertBarInkAtDate(robot, fixture, fill, extensionProbeDate, false, "before resize");
			Point handle = findResizeHandle(robot, fixture, false, Cursor.E_RESIZE_CURSOR, "finish");
			assertTaskBarHit(fixture, handle);
			assertResizeCursor(robot, handle, Cursor.E_RESIZE_CURSOR, "finish history resize");
			// The cursor can hit slightly within the trailing edge. Express the drag as the desired
			// time delta from that actual physical press, rather than pretending it hit the exact date pixel.
			int delta = readHistoryState(() -> (int)Math.round(gantt.getCoord().toW(requestedFinish - initialEnd)));
			Point destination = new Point(handle.x + delta, handle.y);
			assertTrue(delta >= desktopDragThresholdPixels(), "resize must exceed the desktop drag threshold");
			assertScreenPointInGanttViewport(fixture, handle, "finish resize handle");
			assertScreenPointInGanttViewport(fixture, destination, "finish resize destination");
			assertNoHorizontalDragAutoScroll(handle, "finish resize handle");
			assertNoHorizontalDragAutoScroll(destination, "finish resize destination");
			long mappedDelta = taskDateAt(destination) - taskDateAt(handle);
			long pixelDuration = readHistoryState(() -> Math.max(1L, Math.round(gantt.getCoord().toDuration(1.0d))));
			assertTrue(Math.abs(mappedDelta - (requestedFinish - initialEnd)) <= pixelDuration,
				"physical resize must map to the requested calendar delta within one rendered pixel");
			javax.swing.JViewport viewport = readHistoryState(() -> (javax.swing.JViewport)
				SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, gantt));
			int priorX = viewportViewPosition(viewport).x;
			drag(robot, handle, destination);
			int afterX = viewportViewPosition(viewport).x;
			System.out.println("HISTORY-FINISH-GESTURE handle=" + handle + " destination=" + destination
				+ " viewport=" + viewportScreenBounds(viewport) + " viewX=" + priorX + "/" + afterX
				+ " requestedDelta=" + (requestedFinish - initialEnd) + " mappedDelta=" + mappedDelta
				+ " pixelDuration=" + pixelDuration);
			assertEquals(priorX, afterX, "interior finish resize must not move the horizontal viewport");
		} else {
			int delta = (int) Math.round(gantt.getCoord().toW(3L * 86_400_000L));
			dragWholeBar(robot, fixture.predecessor, center, new Point(center.x + delta, center.y));
		}

		var controller = document.getUndoController();
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> controller != null && controller.canUndo()
			&& (gesture.equals("link") ? !fixture.successor.getPredecessorList().isEmpty()
				: fixture.predecessor.getEnd() > initialEnd)), "gesture did not commit an undoable edit: " + gesture);
		long editedStart = readHistoryState(fixture.predecessor::getStart);
		long editedEnd = readHistoryState(fixture.predecessor::getEnd);
		long editedSuccessor = readHistoryState(fixture.successor::getStart);
		Point endPointer = java.awt.MouseInfo.getPointerInfo().getLocation();
		SwingUtilities.invokeAndWait(() -> fixture.project.removeScheduleListener(observer));
		if (!gesture.equals("link")) {
			System.out.println("HISTORY-SCHEDULE-FACTS " + gesture + " " + observedScheduleFacts);
			assertEquals(1, observedScheduleFacts.size(), "one final schedule publication for an interior unconstrained or already-resolved drag");
			assertEquals(List.of(editedEnd, editedSuccessor), observedScheduleFacts.getFirst().subList(1, 3),
				"the observer must see the fully calculated dates, not an intermediate state");
		}
		Point successorEdited = null;
		if (linkPaint != null) assertLinkPaint(robot, linkPaint, true, "link drag");
		long originalOnly = 0, movedOnly = 0;
		if (gesture.equals("move")) {
			assertTrue(editedStart > initialStart && editedEnd > initialEnd, "fixture must move the task to the right");
			originalOnly = initialStart + (Math.min(initialEnd, editedStart) - initialStart) / 2;
			long movedOnlyStart = Math.max(initialEnd, editedStart);
			movedOnly = movedOnlyStart + (editedEnd - movedOnlyStart) / 2;
			assertMovePaint(robot, fixture, fill, originalOnly, movedOnly, true, "drag");
		}
		if (finish) {
			assertEquals(initialStart, editedStart, "finish resize must preserve the start");
			assertEquals(requestedFinish, editedEnd, "interior resize must commit the intended two-workday finish");
			assertEquals(utc("2026-06-11T08:00:00Z"), initialSuccessor, "fixture initial FS successor");
			assertEquals(DependencyType.Kind.FS, fixture.dependency.getDependencyKind());
			assertEquals(0L, fixture.dependency.getLag());
			assertFalse(readHistoryState(fixture.successor::isManuallyScheduled));
			assertEquals(com.microproject.schedule.ConstraintType.Kind.ASAP, readHistoryState(fixture.successor::getConstraintTypeKind));
			assertEquals(manual, readHistoryState(fixture.predecessor::isManuallyScheduled));
			assertEquals(utc("2026-06-15T08:00:00Z"), editedSuccessor,
				"automatic FS successor must move to Monday immediately, without a click or project recalc");
			assertRenderedBarMatchesTask(fixture, fixture.successor);
			Rectangle successorBar = barBounds(fixture, fixture.successor);
			successorEdited = new Point(successorBar.x + successorBar.width / 2, successorBar.y + successorBar.height / 2);
			assertScreenPointInGanttViewport(fixture, successorEdited, "edited successor paint");
			assertSuccessorPaint(robot, successorFill, successorOriginal, successorEdited, true, "resize");
			System.out.println("HISTORY-FINISH-COMMIT initial=" + initialStart + ".." + initialEnd
				+ " edited=" + editedStart + ".." + editedEnd + " requested=" + requestedFinish
				+ " successor=" + initialSuccessor + "/" + editedSuccessor);
			assertTrue(editedEnd > extensionProbeDate, "finish resize must extend past the sampled date");
			assertBarInkAtDate(robot, fixture, fill, extensionProbeDate, true, "resize");
		}
		sendPhysicalHistoryKey(robot, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> controller.canRedo()
			&& fixture.predecessor.getStart() == initialStart && fixture.predecessor.getEnd() == initialEnd
			&& fixture.successor.getStart() == initialSuccessor), "one Ctrl+Z must work without a mouse click: "
				+ gesture + " focus=" + KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner());
		assertEquals(gesture.equals("link") ? 0 : 1, readHistoryState(() -> fixture.successor.getPredecessorList().size()));
		assertRenderedBarMatchesTask(fixture, fixture.predecessor);
		assertRenderedBarMatchesTask(fixture, fixture.successor);
		if (linkPaint != null) assertLinkPaint(robot, linkPaint, false, "Undo");
		if (gesture.equals("move")) assertMovePaint(robot, fixture, fill, originalOnly, movedOnly, false, "Undo");
		if (finish) {
			assertBarInkAtDate(robot, fixture, fill, extensionProbeDate, false, "Undo");
			assertSuccessorPaint(robot, successorFill, successorOriginal, successorEdited, false, "Undo");
		}
		sendPhysicalHistoryKey(robot, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> !controller.canRedo()
			&& fixture.predecessor.getStart() == editedStart && fixture.predecessor.getEnd() == editedEnd
			&& fixture.successor.getStart() == editedSuccessor), "one Ctrl+Y must work without a mouse click: " + gesture);
		assertEquals(1, readHistoryState(() -> fixture.successor.getPredecessorList().size()));
		assertRenderedBarMatchesTask(fixture, fixture.predecessor);
		assertRenderedBarMatchesTask(fixture, fixture.successor);
		if (linkPaint != null) assertLinkPaint(robot, linkPaint, true, "Redo");
		if (gesture.equals("move")) assertMovePaint(robot, fixture, fill, originalOnly, movedOnly, true, "Redo");
		if (finish) {
			assertBarInkAtDate(robot, fixture, fill, extensionProbeDate, true, "Redo");
			assertSuccessorPaint(robot, successorFill, successorOriginal, successorEdited, true, "Redo");
		}
		assertEquals(endPointer, java.awt.MouseInfo.getPointerInfo().getLocation(),
			"the pointer must remain fixed through both keyboard operations");
		if (finish) {
			// Save the already computed model, without another mouse click or a manual recalculate.
			MpoFileImporter importer = new MpoFileImporter();
			ByteArrayOutputStream saved = new ByteArrayOutputStream();
			assertTrue(importer.saveProject(fixture.project, saved));
			Project reopened = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
			assertNotNull(reopened);
			NormalTask reopenedPred = (NormalTask) reopened.findByUniqueId(fixture.predecessor.getUniqueId());
			NormalTask reopenedSucc = (NormalTask) reopened.findByUniqueId(fixture.successor.getUniqueId());
			assertNotNull(reopenedPred);
			assertNotNull(reopenedSucc);
			assertEquals(editedStart, reopenedPred.getStart());
			assertEquals(requestedFinish, reopenedPred.getEnd());
			assertEquals(manual, reopenedPred.isManuallyScheduled());
			assertEquals(utc("2026-06-15T08:00:00Z"), reopenedSucc.getStart());
			assertEquals(1, reopenedSucc.getPredecessorList().size());
			Dependency link = (Dependency) reopenedSucc.getPredecessorList().iterator().next();
			assertSame(reopenedPred, link.getPredecessor());
			assertEquals(DependencyType.Kind.FS, link.getDependencyKind());
			assertEquals(0L, link.getLag());
			reopened.recalculate();
			assertEquals(requestedFinish, reopenedPred.getEnd());
			assertEquals(utc("2026-06-15T08:00:00Z"), reopenedSucc.getStart());
		}
	}

	private static void assertSuccessorPaint(Robot robot, java.awt.Color fill, Point original, Point edited,
			boolean moved, String step) {
		robot.waitForIdle();
		assertEquals(!moved, matchesHistoryBarFill(fill, robot.getPixelColor(original.x, original.y)),
			step + " original successor bar ink");
		assertEquals(moved, matchesHistoryBarFill(fill, robot.getPixelColor(edited.x, edited.y)),
			step + " new successor bar ink");
	}

	private record LinkPaintProbe(javax.swing.JViewport viewport, Point viewPosition, Rectangle strip,
			java.awt.Color color) { }

	private LinkPaintProbe createLinkPaintProbe(Point predecessor, Rectangle successor)
			throws Exception {
		var viewport = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, gantt);
		assertTrue(viewport != null, "the Gantt link probe needs the live viewport");
		Rectangle visible = viewportScreenBounds(viewport);
		int successorCenter = successor.y + successor.height / 2;
		assertTrue(successorCenter - predecessor.y >= 16, "the bars must leave room for the connector probe");
		int middle = (predecessor.y + successorCenter) / 2;
		// Neither bar, endpoint nor pointer is in this strip. A real connector must cross it
		// to join the two rows, whether its arrow enters the successor from above or the side.
		Rectangle strip = new Rectangle(visible.x + 8, middle - 2, visible.width - 16, 5);
		assertTrue(visible.contains(strip), "the connector strip must be visible");
		var color = readHistoryState(() -> ((GanttUI) gantt.getUI()).getGanttRenderer().getPalette().getDependencyLinkColor());
		return new LinkPaintProbe(viewport, viewportViewPosition(viewport), strip, color);
	}

	private void assertLinkPaint(Robot robot, LinkPaintProbe probe, boolean expected, String step) throws Exception {
		assertEquals(probe.viewPosition(), viewportViewPosition(probe.viewport()),
			step + ": the connector probe must sample the same chart coordinates");
		robot.waitForIdle();
		BufferedImage image = robot.createScreenCapture(probe.strip());
		int rowsWithInk = 0;
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				if (matchesHistoryBarFill(probe.color(), new java.awt.Color(image.getRGB(x, y)))) {
					rowsWithInk++;
					break;
				}
			}
		}
		assertTrue(expected ? rowsWithInk >= 3 : rowsWithInk == 0,
			step + ": dependency connector pixels must " + (expected ? "be painted" : "be absent")
				+ " without extra input; rows with connector ink=" + rowsWithInk + " strip=" + probe.strip());
	}

	private void assertMovePaint(Robot robot, Fixture fixture, java.awt.Color fill, long originalOnly,
			long movedOnly, boolean moved, String step) throws Exception {
		// Positive ink alone cannot distinguish a correct repaint from two simultaneously visible bars.
		// Track exclusive calendar positions (not fixed desktop pixels) if dragging shifts the viewport.
		assertBarInkAtDate(robot, fixture, fill, originalOnly, !moved, step + " original location");
		assertBarInkAtDate(robot, fixture, fill, movedOnly, moved, step + " moved location");
	}

	private void assertBarInkAtDate(Robot robot, Fixture fixture, java.awt.Color fill, long date,
			boolean expected, String step) throws Exception {
		// Probe the same calendar date between the original and requested finish. The bar center can stay
		// filled in both states, so it cannot distinguish a stale painted finish after keyboard history.
		Point pixel = screenPointForTaskDate(fixture, date);
		assertScreenPointInGanttViewport(fixture, pixel, step);
		robot.waitForIdle();
		java.awt.Color observed = robot.getPixelColor(pixel.x, pixel.y);
		assertEquals(expected, matchesHistoryBarFill(fill, observed),
			() -> step + " Gantt bar ink must " + (expected ? "be painted" : "be cleared")
				+ " without extra input: fill=" + fill + " observed=" + observed + " at=" + pixel);
	}

	private static boolean matchesHistoryBarFill(java.awt.Color fill, java.awt.Color observed) {
		int distance = Math.abs(fill.getRed() - observed.getRed()) + Math.abs(fill.getGreen() - observed.getGreen())
			+ Math.abs(fill.getBlue() - observed.getBlue());
		return distance <= 18;
	}

	private static <T> T readHistoryState(java.util.function.Supplier<T> supplier) throws Exception {
		var result = new AtomicReference<T>();
		SwingUtilities.invokeAndWait(() -> result.set(supplier.get()));
		return result.get();
	}

	private static void sendPhysicalHistoryKey(Robot robot, int key) {
		int modifier = com.microproject.util.Environment.isMac() ? KeyEvent.VK_META : KeyEvent.VK_CONTROL;
		robot.keyPress(modifier);
		robot.keyPress(key);
		robot.keyRelease(key);
		robot.keyRelease(modifier);
		robot.waitForIdle();
	}

	@Test
	void robotDragMovesBarAndRecalculatesFsSuccessor() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = createFixture(DependencyType.FS, true, false,
			DateTime.calendarInstance(2026, java.util.Calendar.JUNE, 10).getTimeInMillis());
		dragBarAndAssertSuccessor(fixture, true);
	}

	@Test
	void robotDragAfterDurationEditKeepsAutomaticSuccessorDates() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		long projectStart = DateTime.calendarInstance(2026, java.util.Calendar.JUNE, 8).getTimeInMillis();
		Fixture fixture = createFixture(DependencyType.FS, true, false, projectStart, projectStart, true);
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		long twoDays = 2L * oneDay;
		long initialStart = fixture.successor.getStart();
		long initialFinish = fixture.successor.getEnd();
		long initialChildStart = fixture.dependent.getStart();
		long initialChildFinish = fixture.dependent.getEnd();
		long initialSummaryFinish = fixture.summary.calculateRollupSpan().getFinish();
		showChainFixture(fixture);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot);
		int successorRow = findTaskRow(fixture.sheet, fixture.successor.getName());
		int durationColumn = findColumn(fixture.sheet, "Field.duration");
		clickCell(robot, fixture.sheet, successorRow, durationColumn);
		robot.keyPress(KeyEvent.VK_F2);
		robot.keyRelease(KeyEvent.VK_F2);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(fixture.sheet::isEditing, "F2 did not start successor duration editing");
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_2);
		robot.keyRelease(KeyEvent.VK_2);
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> !fixture.sheet.isEditing(), "duration edit did not commit");
		assertEquals(twoDays, com.microproject.datatype.Duration.millis(fixture.successor.getDuration()));
		long durationEditedStart = fixture.successor.getStart();
		long durationEditedFinish = fixture.successor.getEnd();
		long durationEditedChildStart = fixture.dependent.getStart();
		long durationEditedChildFinish = fixture.dependent.getEnd();
		long durationEditedSummaryFinish = fixture.summary.calculateRollupSpan().getFinish();
		assertTrue(!fixture.successor.isManuallyScheduled(), "duration edit must retain automatic mode");
		assertEquals(utc("2026-06-11T08:00:00Z"), durationEditedStart);
		assertEquals(utc("2026-06-12T17:00:00Z"), durationEditedFinish);
		assertTrue(durationEditedChildStart > initialChildStart, "second FS successor must recalculate after duration edit");
		assertEquals(durationEditedChildFinish, durationEditedSummaryFinish, "summary P must roll up the dependent C finish");
		assertTrue(fixture.dependency.getDependencyType() == DependencyType.FS
			&& fixture.childDependency.getDependencyType() == DependencyType.FS, "both task links must be FS");
		assertTrue(fixture.successor.getPredecessorList().contains(fixture.dependency)
			&& fixture.dependent.getPredecessorList().contains(fixture.childDependency), "both FS links must remain attached");
		assertRenderedTableSchedule(fixture, fixture.successor, null, null);
		assertRenderedTableSchedule(fixture, fixture.dependent, null, null);
		assertRenderedTableSchedule(fixture, fixture.summary, null, null);
		assertGanttDateHitsTask(fixture, fixture.successor, durationEditedStart);
		assertGanttDateHitsTask(fixture, fixture.dependent, durationEditedChildStart);
		assertGanttDateHitsTask(fixture, fixture.summary, fixture.summary.calculateRollupSpan().getStart());
		assertGanttDateHitsTask(fixture, fixture.summary, fixture.summary.calculateRollupSpan().getFinish());

		SwingUtilities.invokeAndWait(() -> fixture.project.getUndoController().undo());
		assertEquals(initialStart, fixture.successor.getStart(), "one duration Undo must restore successor start");
		assertEquals(initialFinish, fixture.successor.getEnd(), "one duration Undo must restore successor finish");
		assertEquals(initialChildStart, fixture.dependent.getStart(), "one duration Undo must restore C");
		assertEquals(initialChildFinish, fixture.dependent.getEnd(), "one duration Undo must restore C finish");
		assertEquals(initialSummaryFinish, fixture.summary.calculateRollupSpan().getFinish(), "one duration Undo must restore P");
		assertTrue(!fixture.successor.isManuallyScheduled(), "duration Undo must preserve automatic mode");
		SwingUtilities.invokeAndWait(() -> fixture.project.getUndoController().redo());
		assertEquals(durationEditedStart, fixture.successor.getStart(), "one duration Redo must restore successor start");
		assertEquals(durationEditedFinish, fixture.successor.getEnd(), "one duration Redo must restore successor finish");
		assertEquals(durationEditedChildStart, fixture.dependent.getStart(), "one duration Redo must restore C");
		assertEquals(durationEditedChildFinish, fixture.dependent.getEnd(), "one duration Redo must restore C finish");
		assertEquals(durationEditedSummaryFinish, fixture.summary.calculateRollupSpan().getFinish(), "one duration Redo must restore P");
		assertEquals(twoDays, com.microproject.datatype.Duration.millis(fixture.successor.getDuration()));

		// Microsoft specifies that an automatic successor follows its predecessor and its duration
		// remains intact as the predecessor moves. This is document-derived compatibility evidence.
		// https://support.microsoft.com/en-us/project/how-project-schedules-tasks-behind-the-scenes
		dragBarAndAssertSuccessor(fixture, true, true);
		assertEquals(twoDays, fixture.successor.getDuration(), "Gantt drag must retain edited duration");
		assertTrue(!fixture.successor.isManuallyScheduled(), "Gantt drag must retain automatic mode");
		assertTrue(fixture.successor.getStart() > durationEditedStart,
			"moving the predecessor later must move the automatic FS successor");
		assertTrue(fixture.successor.getEnd() > durationEditedFinish,
			"moving the predecessor later must move the automatic FS finish");
		assertTrue(fixture.dependent.getStart() > durationEditedChildStart,
			"moving the predecessor later must propagate through B to C");
		assertEquals(fixture.dependent.getEnd(), fixture.summary.calculateRollupSpan().getFinish(),
			"summary P must roll up the recalculated C finish after the predecessor drag");
		assertRenderedTableSchedule(fixture, fixture.successor, null, null);
		assertRenderedTableSchedule(fixture, fixture.dependent, null, null);
		assertRenderedTableSchedule(fixture, fixture.summary, null, null);
		assertGanttDateHitsTask(fixture, fixture.successor, fixture.successor.getStart());
		assertGanttDateHitsTask(fixture, fixture.successor, fixture.successor.getEnd());
		assertGanttDateHitsTask(fixture, fixture.dependent, fixture.dependent.getStart());
		assertGanttDateHitsTask(fixture, fixture.dependent, fixture.dependent.getEnd());
		assertGanttDateHitsTask(fixture, fixture.summary, fixture.summary.calculateRollupSpan().getStart());
		assertGanttDateHitsTask(fixture, fixture.summary, fixture.summary.calculateRollupSpan().getFinish());
	}

	@ParameterizedTest(name = "dragging a successor across its {0} dependency boundary")
	@ValueSource(ints = { DependencyType.FS, DependencyType.SS, DependencyType.FF, DependencyType.SF })
	void robotDraggingSuccessorAcrossDependencyBoundaryKeepsCalculatedDates(int dependencyType) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = createFixture(dependencyType, true, false,
			DateTime.calendarInstance(2026, java.util.Calendar.JUNE, 10).getTimeInMillis());
		// Gantt views from earlier tests repaint on the EDT while they listen to schedule events, so the
		// fixture is rescheduled there too.
		SwingUtilities.invokeAndWait(() -> {
			fixture.successor.setDuration(10L * com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
			fixture.project.recalculate();
		});
		long originalStart = fixture.successor.getStart();
		long originalEnd = fixture.successor.getEnd();
		long duration = fixture.successor.getDuration();
		assertFalse(fixture.successor.isManuallyScheduled(), "fixture must use automatic scheduling");
		long dependencyBoundary = fixture.dependency.calcForwardDependencyDate(
			fixture.predecessor.getStart(), fixture.predecessor.getEnd(), true);
		// Microsoft documents that automatically scheduled dates account for links and calendars.
		// The drag expectation below is derived from that contract, not measured against MSP.
		// https://support.microsoft.com/en-us/project/how-project-schedules-tasks-behind-the-scenes
		showFixture(fixture);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot);
		Rectangle originalBar = barBounds(fixture, fixture.successor);
		Point dragStart = new Point(originalBar.x + originalBar.width / 2, originalBar.y + originalBar.height / 2);
		long dragStartDate = fixture.successor.getStart()
			+ (fixture.successor.getEnd() - fixture.successor.getStart()) / 2L;
		assertRenderedDateMapping(fixture, fixture.successor, dragStartDate, dragStart,
			DependencyType.toLongString(dependencyType) + " successor drag");
		long targetStart = fixture.successor.getEffectiveWorkCalendar().add(fixture.successor.getStart(),
			4L * com.microproject.options.CalendarOption.getInstance().getMillisPerDay(), false);
		int delta = (int) Math.round(gantt.getCoord().toX(targetStart) - gantt.getCoord().toX(fixture.successor.getStart()));
		assertTrue(delta > 0, "Gantt date axis must map a later start to a positive pixel delta");
		Point dragEnd = new Point(dragStart.x + delta, dragStart.y);
		assertTrue(viewportScreenBounds((javax.swing.JViewport) SwingUtilities.getAncestorOfClass(
			javax.swing.JViewport.class, gantt)).contains(dragEnd),
			"the physical destination must remain in the Gantt viewport: " + dragEnd);
		List<List<Long>> scheduleFacts = new ArrayList<>();
		com.microproject.schedule.ScheduleEventListener observer = event -> {
			if (com.microproject.schedule.ScheduleEvent.SCHEDULE.equals(event.getType()))
				scheduleFacts.add(List.of(event.getPublicationRevision(), fixture.successor.getStart(),
					fixture.successor.getEnd(), fixture.successor.getConstraintDate()));
		};
		SwingUtilities.invokeAndWait(() -> fixture.project.addScheduleListener(observer));
		dragWholeBar(robot, fixture.successor, dragStart, dragEnd);

		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "later successor drag");
		GuiAcceptanceSupport.await(() -> fixture.successor.getStart() > originalStart,
			"Gantt must commit the physically requested move of an automatically scheduled successor; requestedStart="
				+ targetStart + " actualStart=" + fixture.successor.getStart() + " originalStart=" + originalStart
				+ " press=" + dragStart + " release=" + dragEnd);
		SwingUtilities.invokeAndWait(() -> fixture.project.removeScheduleListener(observer));
		assertFinalConstraintPublication(fixture, scheduleFacts, "later drag");
		assertDependencyBoundary(fixture, dependencyType);
		assertEquals(duration, fixture.successor.getDuration(), "whole-bar move must preserve duration");
		assertTrue(fixture.successor.getPredecessorList().contains(fixture.dependency),
			"drag must preserve the dependency");
		assertEquals(fixture.successor.getStart(), fixture.successor.getCurrentSchedule().getStart(),
			"the visible bar must match the resolved schedule start");
		assertRenderedTableSchedule(fixture, fixture.successor, null, null);
		assertRenderedBarMatchesTask(fixture, fixture.successor);

		long movedLaterStart = fixture.successor.getStart();
		long movedLaterEnd = fixture.successor.getEnd();
		Rectangle movedLaterBar = barBounds(fixture, fixture.successor);
		SwingUtilities.invokeAndWait(() -> fixture.project.getUndoController().undo());
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "successor Undo repaint");
		GuiAcceptanceSupport.await(() -> fixture.successor.getStart() == originalStart
			&& fixture.successor.getEnd() == originalEnd, "Undo must settle the linked successor model");
		assertEquals(originalStart, fixture.successor.getStart(), "one Undo must restore successor start");
		assertEquals(originalEnd, fixture.successor.getEnd(), "one Undo must restore successor finish");
		assertEquals(originalBar, barBounds(fixture, fixture.successor), "Undo must redraw the original successor bar");
		assertRenderedTableSchedule(fixture, fixture.successor, null, null);
		assertRenderedBarMatchesTask(fixture, fixture.successor);
		SwingUtilities.invokeAndWait(() -> fixture.project.getUndoController().redo());
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "successor Redo repaint");
		GuiAcceptanceSupport.await(() -> fixture.successor.getStart() == movedLaterStart
			&& fixture.successor.getEnd() == movedLaterEnd, "Redo must settle the linked successor model");
		assertEquals(movedLaterStart, fixture.successor.getStart(), "one Redo must restore successor start");
		assertEquals(movedLaterEnd, fixture.successor.getEnd(), "one Redo must restore successor finish");
		assertEquals(movedLaterBar, barBounds(fixture, fixture.successor), "Redo must redraw the moved successor bar");
		assertRenderedTableSchedule(fixture, fixture.successor, null, null);
		assertRenderedBarMatchesTask(fixture, fixture.successor);

		Rectangle bar = barBounds(fixture, fixture.successor);
		Point currentBarCenter = new Point(bar.x + bar.width / 2, bar.y + bar.height / 2);
		long currentCenterDate = fixture.successor.getStart()
			+ (fixture.successor.getEnd() - fixture.successor.getStart()) / 2L;
		long requestedEarlierCenter = dependencyBoundary
			- 5L * com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		int earlierDelta = (int) Math.round(gantt.getCoord().toX(requestedEarlierCenter)
			- gantt.getCoord().toX(currentCenterDate));
		Point beforeBoundary = new Point(currentBarCenter.x + earlierDelta, currentBarCenter.y);
		assertTrue(taskDateAt(beforeBoundary) < dependencyBoundary,
			"second drag must request an endpoint before the dependency boundary: mapped="
				+ taskDateAt(beforeBoundary) + " boundary=" + dependencyBoundary + " target=" + requestedEarlierCenter
				+ " point=" + beforeBoundary + " currentCenter=" + currentCenterDate);
		scheduleFacts.clear();
		SwingUtilities.invokeAndWait(() -> fixture.project.addScheduleListener(observer));
		dragWholeBar(robot, fixture.successor, currentBarCenter, beforeBoundary);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "earlier successor drag");
		SwingUtilities.invokeAndWait(() -> fixture.project.removeScheduleListener(observer));
		assertFinalConstraintPublication(fixture, scheduleFacts, "earlier drag");
		assertDependencyBoundary(fixture, dependencyType);
		assertTrue(fixture.successor.getStart() < movedLaterStart,
			"a backward drag before the valid boundary must move earlier than the later valid drag");
		assertRenderedTableSchedule(fixture, fixture.successor, null, null);
		assertRenderedBarMatchesTask(fixture, fixture.successor);
		assertTrue(fixture.successor.getPredecessorList().contains(fixture.dependency),
			"backward drag must keep the dependency");

		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		MpoFileImporter importer = new MpoFileImporter();
		assertTrue(importer.saveProject(fixture.project, saved), "linked task dates must be serializable");
		Project reopened = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		assertTrue(reopened != null, "MPO must reopen the moved linked task");
		NormalTask reopenedSuccessor = reopened.getTaskList().stream().map(NormalTask.class::cast)
			.filter(task -> task.getUniqueId() == fixture.successor.getUniqueId()).findFirst().orElseThrow();
		assertEquals(fixture.successor.getStart(), reopenedSuccessor.getStart(), "MPO reload must preserve resolved start");
		assertEquals(fixture.successor.getEnd(), reopenedSuccessor.getEnd(), "MPO reload must preserve resolved finish");
		Dependency reopenedLink = reopenedSuccessor.getPredecessorList().stream().map(Dependency.class::cast)
			.filter(link -> ((NormalTask) link.getPredecessor()).getUniqueId() == fixture.predecessor.getUniqueId())
			.findFirst().orElseThrow();
		assertEquals(dependencyType, reopenedLink.getDependencyType(), "MPO reload must preserve the dependency type");
		NormalTask reopenedPredecessor = (NormalTask) reopenedLink.getPredecessor();
		assertTrue(reopenedPredecessor.getSuccessorList().contains(reopenedLink), "MPO reload must preserve reciprocal link ownership");
	}

	private void assertFinalConstraintPublication(Fixture fixture, List<List<Long>> facts, String step) {
		assertFalse(facts.isEmpty(), step + " must publish its calculated schedule");
		List<Long> expected = List.of(fixture.project.getMutationState().revision(), fixture.successor.getStart(),
			fixture.successor.getEnd(), fixture.successor.getConstraintDate());
		assertEquals(fixture.successor.getStart(), fixture.successor.getConstraintDate(),
			step + " must pin the fully resolved date");
		System.out.println("CONSTRAINT-PUBLICATION " + step + " " + facts);
		assertTrue(facts.stream().allMatch(expected::equals),
			step + " must never publish a tentative date, constraint, or revision: " + facts + " expected " + expected);
	}

	@Test
	void robotDragMovesBarAndRecalculatesFfSuccessor() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = createFixture(DependencyType.FF);
		prepareOutcomeDocument(fixture);
		dragBarAndAssertSuccessor(fixture);
	}

	private static void assertDependencyBoundary(Fixture fixture, int dependencyType) {
		long boundary = switch (dependencyType) {
			case DependencyType.FS -> fixture.predecessor.getEnd();
			case DependencyType.SS -> fixture.predecessor.getStart();
			case DependencyType.FF -> fixture.predecessor.getEnd();
			case DependencyType.SF -> fixture.predecessor.getStart();
			default -> throw new AssertionError("Unexpected dependency type " + dependencyType);
		};
		long dependentEndpoint = dependencyType == DependencyType.FS || dependencyType == DependencyType.SS
			? fixture.successor.getStart() : fixture.successor.getEnd();
		// a start-to-finish successor may finish where the predecessor starts, which is the end of the previous working period
		boolean honored = dependencyType == DependencyType.SF
			? fixture.successor.getEffectiveWorkCalendar().compare(boundary, dependentEndpoint, false) <= 0
			: dependentEndpoint >= boundary;
		assertTrue(honored,
			DependencyType.toLongString(dependencyType) + " successor endpoint must honor its minimum dependency boundary");
	}

	@Test
	void robotDragMovesBarAndRecalculatesSsSuccessor() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		dragBarAndAssertSuccessor(createFixture(DependencyType.SS));
	}

	@Test
	void robotDragMovesBarAndRecalculatesSfSuccessor() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		dragBarAndAssertSuccessor(createFixture(DependencyType.SF));
	}

	@Test
	@GuiJourney(InputMechanism.GANTT_DRAG)
	void robotDragBetweenBarsCreatesDependencyAndUndoRestoresModel() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = createFixture(DependencyType.FS, false);
		showFixture(fixture);
		prepareOutcomeDocument(fixture);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		SwingUtilities.invokeAndWait(() -> {
			frame.toFront();
			frame.requestFocus();
			gantt.requestFocusInWindow();
		});
		GuiAcceptanceSupport.await(gantt::isShowing, "Gantt was not visible");
		activateWindow(robot);
		Rectangle source = barBounds(fixture, fixture.predecessor);
		Rectangle target = barBounds(fixture, fixture.successor);
		int startX = source.x + source.width / 2;
		int startY = source.y + source.height / 2;
		int endX = target.x + target.width / 2;
		int endY = target.y + target.height / 2;
		assertTrue(fixture.successor.getPredecessorList().isEmpty(), "fixture must begin without a dependency");
		SwingUtilities.invokeAndWait(() -> {
			GraphZone sourceZone = gantt.getUI().getNodeAt(startX - gantt.getLocationOnScreen().x,
				startY - gantt.getLocationOnScreen().y);
			GraphZone targetZone = gantt.getUI().getNodeAt(endX - gantt.getLocationOnScreen().x,
				endY - gantt.getLocationOnScreen().y);
			assertTrue(sourceZone != null && sourceZone.getObject() instanceof GraphicNode sourceNode
				&& sourceNode.getNode().getImpl() == fixture.predecessor, "source point must hit predecessor bar");
			assertTrue(targetZone != null && targetZone.getObject() instanceof GraphicNode targetNode
				&& targetNode.getNode().getImpl() == fixture.successor, "target point must hit successor bar");
		});
		robot.mouseMove(startX, startY);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		for (int step = 1; step <= 10; step++)
			robot.mouseMove(startX + (endX - startX) * step / 10, startY + (endY - startY) * step / 10);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		// The command publishes its outcome at the end of the EDT action that creates the edge.
		var published = new AtomicReference<com.microproject.ribbon.RibbonCommandResult>();
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> {
			if (fixture.successor.getPredecessorList().isEmpty() || fixture.cache.getEdgesSize() != 1)
				return false;
			published.set(projectManager.getLastRibbonCommandResult());
			return published.get() != null;
		}), "Gantt drag did not publish its dependency, projected edge, and command outcome");
		var outcome = published.get();
		assertEquals("gantt.dependency.create", outcome.commandId());
		assertEquals(com.microproject.ribbon.RibbonCommandResult.Status.CHANGED, outcome.status());
		assertEquals(List.of(fixture.predecessor.getUniqueId(), fixture.successor.getUniqueId()),
			outcome.selectedTaskIds());
		assertEquals(List.of(fixture.predecessor.getUniqueId(), fixture.successor.getUniqueId()),
			outcome.affectedTaskIds());
		assertEquals("Gantt", outcome.activeViewId());
		assertEquals(fixture.predecessor,
			((Dependency) fixture.successor.getPredecessorList().iterator().next()).getPredecessor());
		assertEquals(DependencyType.FS,
			((Dependency) fixture.successor.getPredecessorList().iterator().next()).getDependencyType(),
			"Gantt drag must create a Finish-to-Start link");
		assertEquals(1, fixture.successor.getPredecessorList().size(), "drag must create exactly one link");
		// Physical Ctrl+Z / Ctrl+Y (Office Undo/Redo shortcuts) through the shared key route.
		// The document root pane owns Undo/Redo, so give the project window the native keyboard focus first.
		SwingUtilities.invokeAndWait(() -> {
			projectWindow.setSize(1050, 650);
			projectWindow.setLocation(frame.getX() + 30, frame.getY() + 30);
			projectWindow.setAlwaysOnTop(true);
			projectWindow.setVisible(true);
			projectWindow.toFront();
			projectWindow.requestFocus();
		});
		GuiAcceptanceSupport.await(projectWindow::isShowing, "project window was not visible for physical Undo");
		robot.mouseMove(projectWindow.getX() + 35, projectWindow.getY() + 12);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(projectWindow::isActive, "project window did not become the active native window");
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		robot.keyPress(java.awt.event.KeyEvent.VK_Z);
		robot.keyRelease(java.awt.event.KeyEvent.VK_Z);
		robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> fixture.successor.getPredecessorList().isEmpty(),
			"one Ctrl+Z must remove the Gantt-created dependency");
		GuiAcceptanceSupport.await(() -> fixture.cache.getEdgesSize() == 0, "Undo must remove the Gantt edge");
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		robot.keyPress(java.awt.event.KeyEvent.VK_Y);
		robot.keyRelease(java.awt.event.KeyEvent.VK_Y);
		robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> fixture.successor.getPredecessorList().size() == 1,
			"Ctrl+Y must restore the dependency");
		GuiAcceptanceSupport.await(() -> fixture.cache.getEdgesSize() == 1, "Redo must restore the Gantt edge");
		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		MpoFileImporter importer = new MpoFileImporter();
		assertTrue(importer.saveProject(fixture.project, saved), "the Gantt-created dependency must be serializable");
		Project reopened = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		assertEquals(1, reopened.getTaskList().stream().filter(task -> "Drag successor".equals(task.getName()))
			.findFirst().orElseThrow().getPredecessorList().size(), "the Gantt-created dependency must survive MPO reload");
		capture(robot);
	}

	/** A short resize well inside a narrow chart must not move the dates under the pointer. */
	@Test
	void robotShortResizeInANarrowChartKeepsTheViewInPlace() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Gantt gestures need a desktop.");
		// Monday through Wednesday leaves two working days for the short resize.
		// A Friday finish plus two calendar days snaps back to the same finish.
		Fixture fixture = createFixture(DependencyType.FS, true, false, utc("2026-06-08T08:00:00Z"));
		DocumentFrame document = showRibbonFixture(fixture, "Narrow chart resize");
		SwingUtilities.invokeAndWait(() -> placeInUsableArea(projectWindow, 1024, 650));
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(35);
		activateGantt(robot);
		SwingUtilities.invokeAndWait(() -> {
			var view = (GanttView) document.getActiveTopView();
			view.setDividerLocation(1.0d - 300.0d / view.getWidth());
			projectWindow.validate();
		});
		robot.waitForIdle();
		javax.swing.JViewport viewport = readHistoryState(() -> (javax.swing.JViewport)
			SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, gantt));
		long initialEnd = readHistoryState(fixture.predecessor::getEnd);
		int width = readHistoryState(() -> viewport.getExtentSize().width);
		assertTrue(width >= 220 && width <= 360, "the fixture needs a narrow chart: " + width);
		// The finish handle sits 90 px before the right edge: outside a margin that fits this chart.
		SwingUtilities.invokeAndWait(() -> viewport.setViewPosition(new Point(
			Math.max(0, (int) Math.round(gantt.getCoord().toX(initialEnd)) - (width - 90)), 0)));
		robot.waitForIdle();
		Point handle = findResizeHandle(robot, fixture, false, Cursor.E_RESIZE_CURSOR, "finish");
		int delta = readHistoryState(() -> (int) Math.round(gantt.getCoord().toW(2L * 86_400_000L)));
		assertTrue(delta >= desktopDragThresholdPixels(), "resize must exceed the desktop drag threshold");
		Point before = viewportViewPosition(viewport);
		drag(robot, handle, new Point(handle.x + delta, handle.y));
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> fixture.predecessor.getEnd() > initialEnd),
			"the finish resize did not commit");
		assertEquals(before, viewportViewPosition(viewport), "the chart scrolled during a resize away from its edges; width="
			+ width + " delta=" + delta);
	}

	@Test
	void robotDragToChartEdgeAutoScrollsAndPersistsMovedTaskDate() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = createFixture(DependencyType.FS, false);
		NormalTask viewportExtent = task(fixture.project, "Viewport extent", 180L);
		java.util.Calendar extentStart = java.util.Calendar.getInstance();
		extentStart.setTimeInMillis(fixture.predecessor.getStart());
		extentStart.add(java.util.Calendar.DAY_OF_MONTH, 45);
		viewportExtent.getCurrentSchedule().setStart(extentStart.getTimeInMillis());
		fixture.project.recalculate();
		SwingUtilities.invokeAndWait(() -> gantt.updateSize());
		showFixture(fixture);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateGantt(robot);
		javax.swing.JViewport viewport = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(
			javax.swing.JViewport.class, gantt);
		assertTrue(viewport != null, "Gantt must be hosted by a viewport for edge auto-scroll");
		assertTrue(gantt.getWidth() > viewport.getExtentSize().width,
			"fixture timeline must exceed the visible chart width to exercise horizontal auto-scroll");
		SwingUtilities.invokeAndWait(() -> {
			int taskStartX = (int) Math.round(gantt.getCoord().toX(fixture.predecessor.getStart()));
			viewport.setViewPosition(new Point(Math.max(0, taskStartX - 120), 0));
		});
		Rectangle initialBar = barBounds(fixture);
		Point origin = initialBar.getLocation();
		origin.translate(initialBar.width / 2, initialBar.height / 2);
		long originalStart = fixture.predecessor.getStart();
		int originalViewX = viewportViewPosition(viewport).x;
		Rectangle viewportBounds = viewportScreenBounds(viewport);
		int edgeX = viewportBounds.x + viewportBounds.width - 3;
		int edgeY = origin.y;
		assertTaskBarHit(fixture, origin);
		robot.mouseMove(origin.x, origin.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		for (int step = 1; step <= 12; step++) {
			int x = origin.x + (edgeX - origin.x) * step / 12;
			robot.mouseMove(x, edgeY);
		}
		for (int step = 0; step < 24; step++) {
			robot.mouseMove(edgeX - (step % 2 == 0 ? 8 : 0), edgeY);
			robot.delay(60);
		}
		robot.mouseMove(edgeX - 30, edgeY);
		robot.delay(60);
		int scrolledViewX = viewportViewPosition(viewport).x;
		assertTrue(scrolledViewX > originalViewX,
			"dragging at the visible chart edge must auto-scroll horizontally: before="
				+ originalViewX + " after=" + scrolledViewX);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> fixture.predecessor.getStart() > originalStart,
			"edge auto-scroll drag must move the task to a later date");
		long movedStart = fixture.predecessor.getStart();
		assertTrue(movedStart > originalStart,
			"the task model date must reflect the rightward edge drag: before=" + originalStart + " after=" + movedStart);
		Rectangle movedBar = barBounds(fixture);
		assertTrue(movedBar.width > 0, "the moved task bar must be rendered after edge auto-scroll");
		Rectangle visibleChart = viewportScreenBounds(viewport);
		assertTrue(visibleChart.intersects(movedBar),
			"the moved task bar must remain inside the visible chart after releasing at the edge: bar="
				+ movedBar + " viewport=" + visibleChart);
		SwingUtilities.invokeAndWait(() -> fixture.project.getUndoController().undo());
		assertEquals(originalStart, fixture.predecessor.getStart(), "one Undo must restore the original task date");
		SwingUtilities.invokeAndWait(() -> fixture.project.getUndoController().redo());
		assertEquals(movedStart, fixture.predecessor.getStart(), "one Redo must restore the auto-scrolled task date");
		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		MpoFileImporter importer = new MpoFileImporter();
		assertTrue(importer.saveProject(fixture.project, saved), "the auto-scrolled task move must be serializable");
		Project reopened = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		assertEquals(movedStart, reopened.getTaskList().stream()
			.filter(task -> "Drag predecessor".equals(task.getName())).findFirst().orElseThrow().getStart(),
			"the moved task date must survive MPO reload");
		capture(robot, "gantt-edge-auto-scroll.png");
	}

	@Test
	void robotResizeProgressUseStandaloneGanttWithUndoAndPersistence() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		long projectOrigin = DateTime.calendarInstance(2026, java.util.Calendar.JUNE, 1).getTimeInMillis();
		long taskStart = DateTime.calendarInstance(2026, java.util.Calendar.JUNE, 10).getTimeInMillis();
		Fixture fixture = createFixture(DependencyType.FS, false, true, projectOrigin, taskStart);
		long originalStart = fixture.predecessor.getStart();
		long originalEnd = fixture.predecessor.getEnd();
		java.util.Calendar earlierStartCalendar = java.util.Calendar.getInstance();
		earlierStartCalendar.setTimeInMillis(originalStart);
		earlierStartCalendar.add(java.util.Calendar.DAY_OF_MONTH, -3);
		long normalizedEarlierStart = fixture.predecessor.getEffectiveWorkCalendar()
			.adjustInsideCalendar(earlierStartCalendar.getTimeInMillis(), false);
		java.util.Calendar laterEndCalendar = java.util.Calendar.getInstance();
		laterEndCalendar.setTimeInMillis(originalEnd);
		laterEndCalendar.add(java.util.Calendar.DAY_OF_MONTH, 3);
		long requestedLaterEnd = laterEndCalendar.getTimeInMillis();
		showFixture(fixture);
		prepareOutcomeDocument(fixture);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateGantt(robot);
		showTaskBarInViewport(fixture, normalizedEarlierStart, requestedLaterEnd);
		capture(robot, "gantt-schedule-gestures-initial.png");

		int originalConstraintType = fixture.predecessor.getConstraintType();
		long originalConstraintDate = fixture.predecessor.getConstraintDate();
		Point startHandle = findResizeHandle(robot, fixture, true, Cursor.W_RESIZE_CURSOR, "start resize");
		assertTaskBarHit(fixture, startHandle);
		assertResizeCursor(robot, startHandle, Cursor.W_RESIZE_CURSOR, "start resize");
		logResizeHit("start", startHandle);
		assertTrue(normalizedEarlierStart < originalStart,
			"the resize destination must normalize to a working time before the original start");
		Point earlierDate = screenPointForTaskDate(fixture, normalizedEarlierStart);
		assertScreenPointInGanttViewport(fixture, earlierDate, "start-resize destination");
		drag(robot, startHandle, earlierDate);
		try {
			GuiAcceptanceSupport.await(() -> fixture.predecessor.getStart() < originalStart,
				"dragging the leading bar handle did not resize the task start");
		} catch (AssertionError failure) {
			throw new AssertionError("Gantt start resize did not commit: expectedBefore=" + originalStart
				+ " actualAfter=" + fixture.predecessor.getStart() + " pressPoint=" + startHandle
				+ " dragPoint=" + earlierDate, failure);
		}
		assertTrue(barBounds(fixture).width > 0, "the resized bar must remain visible after redraw");
		long resizedStart = fixture.predecessor.getStart();
		logScheduleState("after-start-resize", fixture);
		capture(robot, "gantt-resize-after-start.png");
		SwingUtilities.invokeAndWait(() -> fixture.project.getUndoController().undo());
		logScheduleState("after-start-undo", fixture);
		assertEquals(originalStart, fixture.predecessor.getStart(), "one Undo must restore the original start");
		assertEquals(originalConstraintType, fixture.predecessor.getConstraintType(),
			"one Undo must restore the original start constraint");
		assertEquals(originalConstraintDate, fixture.predecessor.getConstraintDate(),
			"one Undo must restore the original constraint date");
		SwingUtilities.invokeAndWait(() -> fixture.project.getUndoController().redo());
		logScheduleState("after-start-redo", fixture);
		capture(robot, "gantt-resize-after-start-redo.png");
		assertEquals(resizedStart, fixture.predecessor.getStart(), "one Redo must restore the resized start");
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET, fixture.predecessor.getConstraintTypeKind(),
			"start resize must retain its start constraint after Redo");
		assertEquals(resizedStart, fixture.predecessor.getConstraintDate(),
			"start resize must retain its constraint date after Redo");

		long resizedFinishBeforeEndDrag = fixture.predecessor.getEnd();
		int startConstraintType = fixture.predecessor.getConstraintType();
		long startConstraintDate = fixture.predecessor.getConstraintDate();
		Point endHandle = findResizeHandle(robot, fixture, false, Cursor.E_RESIZE_CURSOR, "finish resize");
		assertTaskBarHit(fixture, endHandle);
		assertResizeCursor(robot, endHandle, Cursor.E_RESIZE_CURSOR, "finish resize");
		logResizeHit("finish", endHandle);
		Point laterDate = screenPointForTaskDate(fixture, requestedLaterEnd);
		assertScreenPointInGanttViewport(fixture, laterDate, "finish-resize destination");
		assertTrue(laterDate.x - endHandle.x >= java.awt.dnd.DragSource.getDragThreshold(),
			"finish-resize gesture must exceed the desktop drag threshold: from=" + endHandle + " to=" + laterDate);
		drag(robot, endHandle, laterDate);
		try {
			GuiAcceptanceSupport.await(() -> fixture.predecessor.getEnd() > originalEnd,
				"dragging the trailing bar handle did not resize the task finish");
		} catch (AssertionError failure) {
			throw new AssertionError("Gantt finish resize did not commit: originalEnd=" + originalEnd
				+ " actualEnd=" + fixture.predecessor.getEnd() + " pressPoint=" + endHandle
				+ " dragPoint=" + laterDate + " bar=" + barBounds(fixture), failure);
		}
		long resizedEnd = fixture.predecessor.getEnd();
		logScheduleState("after-finish-resize", fixture);
		capture(robot, "gantt-resize-after-finish.png");
		assertEquals(resizedStart, fixture.predecessor.getStart(),
			"finish resize must retain the task start");
		assertEquals(startConstraintType, fixture.predecessor.getConstraintType(),
			"finish resize must preserve the existing start constraint");
		assertEquals(startConstraintDate, fixture.predecessor.getConstraintDate(),
			"finish resize must preserve the existing constraint date");
		SwingUtilities.invokeAndWait(() -> fixture.project.getUndoController().undo());
		logScheduleState("after-finish-undo", fixture);
		capture(robot, "gantt-resize-after-finish-undo.png");
		assertEquals(resizedFinishBeforeEndDrag, fixture.predecessor.getEnd(),
			"one Undo must restore the finish from immediately before the finish drag");
		assertEquals(startConstraintType, fixture.predecessor.getConstraintType(),
			"one Undo must preserve the start constraint after finish resize");
		SwingUtilities.invokeAndWait(() -> fixture.project.getUndoController().redo());
		assertEquals(resizedEnd, fixture.predecessor.getEnd(), "one Redo must restore the resized finish");
		assertEquals(startConstraintType, fixture.predecessor.getConstraintType(),
			"one Redo must preserve the start constraint after finish resize");

		SwingUtilities.invokeAndWait(() -> fixture.predecessor.setPercentComplete(0.4d));
		SwingUtilities.invokeAndWait(fixture.project::recalculate);
		long originalProgress = fixture.predecessor.getCompletedThrough();
		List<String> progressModes = new ArrayList<>();
		gantt.getInteractor().setModeListener(progressModes::add);
		Point progressHandle = screenPointForTaskDate(fixture, originalProgress);
		assertProgressBarHit(fixture, progressHandle);
		ProgressTarget laterProgressTarget = nextVisibleWorkingProgressTarget(fixture, progressHandle, originalProgress);
		long progressTarget = laterProgressTarget.mappedTime();
		Point laterProgress = laterProgressTarget.point();
		assertTrue(progressTarget > originalProgress && progressTarget < fixture.predecessor.getEnd(),
			"progress target must advance within the scheduled interval using working time: progress=" + originalProgress
				+ " end=" + fixture.predecessor.getEnd() + " target=" + progressTarget);
		assertTrue(laterProgress.x - progressHandle.x >= desktopDragThresholdPixels(),
			"progress gesture must exceed the desktop drag threshold: from=" + progressHandle + " to=" + laterProgress);
		drag(robot, progressHandle, laterProgress);
		try {
			GuiAcceptanceSupport.await(() -> fixture.predecessor.getCompletedThrough() > originalProgress,
				"dragging the progress handle did not update task progress: before=" + originalProgress
					+ " requested=" + progressTarget + " actual=" + fixture.predecessor.getCompletedThrough()
					+ " end=" + fixture.predecessor.getEnd() + " origin=" + progressHandle + " target=" + laterProgress);
		} catch (AssertionError failure) {
			capture(robot, "gantt-schedule-progress-drag-failure.png");
			throw new AssertionError(failure.getMessage() + " modes=" + progressModes
				+ " schedule=" + assignmentScheduleStates(fixture.predecessor)
				+ " taskIntervals=" + taskIntervals(fixture.predecessor), failure);
		}
		long updatedProgress = fixture.predecessor.getCompletedThrough();
		assertTrue(barBounds(fixture).width > 0, "the updated progress bar must be visible after redraw");
		SwingUtilities.invokeAndWait(() -> fixture.project.getUndoController().undo());
		assertEquals(originalProgress, fixture.predecessor.getCompletedThrough(), "one Undo must restore task progress");
		SwingUtilities.invokeAndWait(() -> fixture.project.getUndoController().redo());
		assertEquals(updatedProgress, fixture.predecessor.getCompletedThrough(), "one Redo must restore updated progress");

		List<String> persistedIntervals = assignmentIntervals(fixture.predecessor);
		long scheduleStartBeforeSave = fixture.predecessor.getStart();
		long scheduleFinishBeforeSave = fixture.predecessor.getEnd();
		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		MpoFileImporter importer = new MpoFileImporter();
		assertTrue(importer.saveProject(fixture.project, saved), "edited resize and progress schedule must be serializable");
		Project reopened = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		NormalTask reopenedTask = reopened.getTaskList().stream()
			.filter(task -> "Drag predecessor".equals(task.getName())).map(NormalTask.class::cast).findFirst().orElseThrow();
		assertEquals(scheduleStartBeforeSave, reopenedTask.getStart(), "resized task start must survive MPO reload");
		assertEquals(scheduleFinishBeforeSave, reopenedTask.getEnd(), "resized task finish must survive MPO reload");
		assertEquals(updatedProgress, reopenedTask.getCompletedThrough(), "progress must survive MPO reload");
		assertIntervalsMatchAtRenderedResolution(fixture, persistedIntervals, assignmentIntervals(reopenedTask),
			"assignment intervals must survive MPO reload");
		capture(robot, "gantt-schedule-gestures-final.png");
	}

	@Test
	void robotRibbonSplitUsesRenderedDateCoordinatesWithUndoAndPersistence() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		long projectOrigin = DateTime.calendarInstance(2026, java.util.Calendar.JUNE, 1).getTimeInMillis();
		long taskStart = DateTime.calendarInstance(2026, java.util.Calendar.JUNE, 10).getTimeInMillis();
		Fixture fixture = createFixture(DependencyType.FS, false, false, projectOrigin, taskStart);
		DocumentFrame document = showRibbonFixture(fixture, "Task split GUI acceptance");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateGantt(robot);
		long originalStart = fixture.predecessor.getStart();
		long originalEnd = fixture.predecessor.getEnd();
		long originalDuration = fixture.predecessor.getDurationMillis();
		List<com.microproject.model.task.TaskSplitInterval> originalSplits = fixture.predecessor.getTaskSplitIntervals();
		List<String> originalTaskIntervals = taskIntervals(fixture.predecessor);
		// Midnight is the SNET lower bound. Work begins at the first standard shift.
		assertEquals(taskStart, fixture.predecessor.getConstraintDate());
		assertEquals(java.time.Instant.parse("2026-06-10T08:00:00Z").toEpochMilli(), originalStart);
		assertEquals(java.time.Instant.parse("2026-06-12T17:00:00Z").toEpochMilli(), originalEnd);
		assertTrue(originalSplits.isEmpty(), "the three-day task must start unsplit");
		long splitAt = originalStart + (originalEnd - originalStart) / 3L;
		long resumeAt = fixture.predecessor.getEffectiveWorkCalendar().add(splitAt,
			com.microproject.options.CalendarOption.getInstance().getMillisPerDay(), false);
		long gapStart = java.time.Instant.parse("2026-06-11T08:00:00Z").toEpochMilli();
		long gapEnd = java.time.Instant.parse("2026-06-12T08:00:00Z").toEpochMilli();
		long expectedSplitFinish = java.time.Instant.parse("2026-06-15T17:00:00Z").toEpochMilli();
		assertTrue(splitAt > originalStart && resumeAt < originalEnd,
			"split gesture must fit inside the original task: " + originalStart + ".." + originalEnd
				+ " split=" + splitAt + " resume=" + resumeAt);
		// Use the document splitter to reserve room for a physical drag. At 100% in
		// English, the default table can leave less than the two auto-scroll margins.
		SwingUtilities.invokeAndWait(() -> {
			((GanttView) document.getActiveTopView()).setDividerLocation(0.5d);
			projectWindow.validate();
		});
		showTaskBarInViewport(fixture, splitAt, resumeAt);
		Point splitPoint = screenPointForTaskDate(fixture, splitAt);
		Point resumePoint = screenPointForTaskDate(fixture, resumeAt);
		capture(robot, "gantt-ribbon-split-coordinate-preflight.png");
		assertRenderedDateMapping(fixture, splitAt, splitPoint, "split point");
		assertRenderedDateMapping(fixture, resumeAt, resumePoint, "resume point");
		assertScreenPointInGanttViewport(fixture, splitPoint, "split point");
		assertScreenPointInGanttViewport(fixture, resumePoint, "resume point");
		assertNoHorizontalDragAutoScroll(splitPoint, "split point before mode entry");
		assertNoHorizontalDragAutoScroll(resumePoint, "resume point before mode entry");
		assertTaskBarHit(fixture, splitPoint);
		capture(robot, "gantt-ribbon-split-before.png");
		RibbonGuiSupport.clickSplitPrimary(robot,
			RibbonGuiSupport.findVisibleOrExpand(robot, projectWindow.getRibbonPanel(), "RibbonTaskSplit"));
		robot.waitForIdle();
		capture(robot, "gantt-ribbon-split-mode-entry.png");
		System.out.println("[GANTT_SPLIT_MODE_ENTRY] origin=" + gantt.getCoord().getOrigin()
			+ " viewport=" + viewportScreenBounds((javax.swing.JViewport)SwingUtilities.getAncestorOfClass(
				javax.swing.JViewport.class, gantt))
			+ " viewPosition=" + viewportViewPosition((javax.swing.JViewport)SwingUtilities.getAncestorOfClass(
				javax.swing.JViewport.class, gantt))
			+ " ganttScreen=" + gantt.getLocationOnScreen()
			+ " staleSplitDate=" + taskDateAt(splitPoint) + " staleResumeDate=" + taskDateAt(resumePoint));
		splitPoint = screenPointForTaskDate(fixture, splitAt);
		resumePoint = screenPointForTaskDate(fixture, resumeAt);
		assertRenderedDateMapping(fixture, splitAt, splitPoint, "split point after Split mode entry");
		assertRenderedDateMapping(fixture, resumeAt, resumePoint, "resume point after Split mode entry");
		assertScreenPointInGanttViewport(fixture, splitPoint, "split point after Split mode entry");
		assertScreenPointInGanttViewport(fixture, resumePoint, "resume point after Split mode entry");
		assertNoHorizontalDragAutoScroll(splitPoint, "split point after mode entry");
		assertNoHorizontalDragAutoScroll(resumePoint, "resume point after mode entry");
		assertTaskBarHit(fixture, splitPoint);
		capture(robot, "gantt-ribbon-split-mode-entry.png");
		Point splitOrigin = splitPoint;
		Point resumeDestination = resumePoint;
		javax.swing.JViewport splitViewport = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(
			javax.swing.JViewport.class, gantt);
		Point initialViewPosition = viewportViewPosition(splitViewport);
		drag(robot, splitPoint, resumePoint);
		System.out.println("[GANTT_SPLIT_DRAG_COMPLETE] viewport=" + viewportScreenBounds(splitViewport)
			+ " viewPositionBefore=" + initialViewPosition + " viewPositionAfter="
			+ viewportViewPosition(splitViewport) + " splitPoint=" + splitOrigin
			+ " resumePoint=" + resumeDestination + " mappedSplit=" + taskDateAt(splitOrigin)
			+ " mappedResume=" + taskDateAt(resumeDestination));
		assertEquals(initialViewPosition, viewportViewPosition(splitViewport),
			"the split drag must stay outside GraphInteractor's horizontal auto-scroll region");
		try {
			GuiAcceptanceSupport.await(() -> !originalSplits.equals(fixture.predecessor.getTaskSplitIntervals()),
				"the Ribbon Split command did not create a task split");
		} catch (AssertionError failure) {
			capture(robot, "gantt-ribbon-split-failure.png");
			throw new AssertionError(failure.getMessage() + " origin=" + gantt.getCoord().getOrigin()
				+ " viewport=" + viewportScreenBounds((javax.swing.JViewport)SwingUtilities.getAncestorOfClass(
					javax.swing.JViewport.class, gantt)) + " viewPosition=" + viewportViewPosition(
					(javax.swing.JViewport)SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, gantt))
				+ " ganttScreen=" + gantt.getLocationOnScreen() + " start=" + originalStart + " end=" + originalEnd
				+ " requestedSplit=" + splitAt + " mappedSplit=" + taskDateAt(splitPoint)
				+ " requestedResume=" + resumeAt + " mappedResume=" + taskDateAt(resumePoint)
				+ " taskIntervals=" + taskIntervals(fixture.predecessor), failure);
		}
		List<String> splitTaskIntervals = taskIntervals(fixture.predecessor);
		// Thu's eight working hours are interrupted; the displaced work ends on
		// Monday, not Saturday (the result of adding the 24 elapsed gap hours).
		assertEquals(List.of(new com.microproject.model.task.TaskSplitInterval(
			gapStart - originalStart, gapEnd - originalStart)), fixture.predecessor.getTaskSplitIntervals(),
			"the physical gesture must interrupt exactly the requested working day");
		assertEquals(originalStart, fixture.predecessor.getStart(), "splitting must preserve the task start");
		assertEquals(originalDuration, fixture.predecessor.getDurationMillis(),
			"splitting must preserve active task duration");
		assertEquals(expectedSplitFinish, fixture.predecessor.getEnd(),
			"one working day displaced past Friday must finish on Monday at 17:00");
		assertTrue(barBounds(fixture).width > 0, "the split task must remain rendered");
		SwingUtilities.invokeAndWait(() -> fixture.project.getUndoController().undo());
		assertEquals(originalSplits, fixture.predecessor.getTaskSplitIntervals(), "Undo must remove the task split");
		assertEquals(originalTaskIntervals, taskIntervals(fixture.predecessor), "Undo must restore the original rendered intervals");
		assertEquals(originalStart, fixture.predecessor.getStart(), "Undo must restore the original task start");
		assertEquals(originalEnd, fixture.predecessor.getEnd(), "Undo must restore the original task finish");
		assertEquals(originalDuration, fixture.predecessor.getDurationMillis(), "Undo must restore the original active duration");
		SwingUtilities.invokeAndWait(() -> fixture.project.getUndoController().redo());
		assertEquals(splitTaskIntervals, taskIntervals(fixture.predecessor), "Redo must restore the rendered split gap");
		assertEquals(originalStart, fixture.predecessor.getStart(), "Redo must preserve the task start");
		assertEquals(expectedSplitFinish, fixture.predecessor.getEnd(), "Redo must restore the split finish");
		assertEquals(originalDuration, fixture.predecessor.getDurationMillis(), "Redo must preserve active duration");
		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		MpoFileImporter importer = new MpoFileImporter();
		assertTrue(importer.saveProject(fixture.project, saved), "split schedule must be serializable");
		Project reopened = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		NormalTask reopenedTask = reopened.getTaskList().stream()
			.filter(task -> "Drag predecessor".equals(task.getName())).map(NormalTask.class::cast).findFirst().orElseThrow();
		assertEquals(fixture.predecessor.getTaskSplitIntervals(), reopenedTask.getTaskSplitIntervals(),
			"task split must survive MPO reload");
		assertEquals(splitTaskIntervals, taskIntervals(reopenedTask), "split intervals must survive MPO reload");
		assertEquals(originalStart, reopenedTask.getStart(), "MPO reload must preserve the split task start");
		assertEquals(expectedSplitFinish, reopenedTask.getEnd(), "MPO reload must preserve the split task finish");
		assertEquals(originalDuration, reopenedTask.getDurationMillis(), "MPO reload must preserve active duration");
		assertTrue(document.getActiveTopView() instanceof GanttView,
			"the physical command route must remain in the actual Gantt view");
		capture(robot, "gantt-ribbon-split-after.png");
	}

	private void dragBarAndAssertSuccessor(Fixture fixture) throws Exception {
		dragBarAndAssertSuccessor(fixture, false);
	}

	private void dragBarAndAssertSuccessor(Fixture fixture, boolean verifyDragFeedback) throws Exception {
		dragBarAndAssertSuccessor(fixture, verifyDragFeedback, false);
	}

	private void dragBarAndAssertSuccessor(Fixture fixture, boolean verifyDragFeedback, boolean alreadyVisible)
			throws Exception {
		long oldStart = fixture.predecessor.getStart();
		long oldEnd = fixture.predecessor.getEnd();
		long oldDuration = fixture.predecessor.getDuration();
		long oldSuccessorStart = fixture.successor.getStart();
		long oldSuccessorEnd = fixture.successor.getEnd();
		long oldDependentStart = fixture.dependent == null ? 0L : fixture.dependent.getStart();
		long oldDependentEnd = fixture.dependent == null ? 0L : fixture.dependent.getEnd();
		long oldSummaryFinish = fixture.summary == null ? 0L : fixture.summary.calculateRollupSpan().getFinish();
		if (!alreadyVisible) showFixture(fixture);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		SwingUtilities.invokeAndWait(() -> {
			frame.toFront();
			frame.requestFocus();
			gantt.requestFocusInWindow();
		});
		GuiAcceptanceSupport.await(gantt::isShowing, "Gantt was not visible");
		activateWindow(robot);
		Rectangle bar = barBounds(fixture);
		Rectangle oldPredecessorBar = fixture.fridayFsFixture ? barBounds(fixture, fixture.predecessor) : null;
		Rectangle oldSuccessorBar = fixture.fridayFsFixture ? barBounds(fixture, fixture.successor) : null;
		capture(robot);
		SwingUtilities.invokeAndWait(() -> assertTrue(gantt.getUI().getNodeAt(
			bar.x - gantt.getLocationOnScreen().x + bar.width / 2,
			bar.y - gantt.getLocationOnScreen().y + bar.height / 2) != null,
			"computed drag point must hit the visible Gantt bar: " + bar + " gantt=" + gantt.getBounds()));
		long twoDays = 2L * com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		int delta = (int) Math.round(gantt.getCoord().toW(twoDays));
		assertTrue(delta > 0, "Gantt scale must produce a positive drag distance");
		int startX = bar.x + Math.max(2, bar.width / 2);
		int targetX = startX + delta;
		int targetY = bar.y + bar.height / 2;
		dragWholeBar(robot, fixture.predecessor, new Point(startX, targetY), new Point(targetX, targetY),
			verifyDragFeedback);
		GuiAcceptanceSupport.await(() -> fixture.predecessor.getStart() > oldStart,
			"Gantt bar drag did not move the predecessor: oldStart=" + oldStart
				+ " actual=" + fixture.predecessor.getStart() + " delta=" + delta
				+ " bar=" + bar + " gantt=" + gantt.getBounds());
		if (projectManager != null) {
			var outcome = projectManager.getLastRibbonCommandResult();
			assertEquals(com.microproject.ribbon.RibbonCommandResult.Status.CHANGED, outcome.status());
			assertEquals(List.of(fixture.predecessor.getUniqueId()), outcome.selectedTaskIds());
			assertEquals(List.of(fixture.predecessor.getUniqueId()), outcome.affectedTaskIds());
			assertEquals("Gantt", outcome.activeViewId());
		}
		SwingUtilities.invokeAndWait(fixture.project::recalculate);
		if (fixture.dependency.getDependencyType() == DependencyType.FF) {
			assertEquals(fixture.predecessor.getEnd(), fixture.successor.getEnd(),
				"FF successor finish must match the dragged predecessor finish: pred="
					+ fixture.predecessor.getStart() + ".." + fixture.predecessor.getEnd()
					+ " successor=" + fixture.successor.getStart() + ".." + fixture.successor.getEnd()
					+ " early=" + fixture.successor.getEarlyStart() + ".." + fixture.successor.getEarlyFinish());
		} else if (fixture.dependency.getDependencyType() == DependencyType.SF) {
			// Microsoft defines SF as a successor that cannot finish until its
			// predecessor starts; it may finish later. This is the minimum finish
			// boundary, not a maximum. The separate upper bound below is only this
			// one-day fixture's Standard-calendar schedule expectation. Source:
			// https://support.microsoft.com/en-us/project/how-project-schedules-tasks-behind-the-scenes
			assertTrue(fixture.successor.getEffectiveWorkCalendar().compare(fixture.predecessor.getStart(),
					fixture.successor.getEnd(), false) <= 0,
				"SF successor must not finish before the dragged predecessor starts: predecessor="
					+ fixture.predecessor.getStart() + ".." + fixture.predecessor.getEnd() + " successor="
					+ fixture.successor.getStart() + ".." + fixture.successor.getEnd() + " mode="
					+ (fixture.successor.isManuallyScheduled() ? "manual" : "auto") + " calendar="
					+ fixture.successor.getEffectiveWorkCalendar().getName());
			long fixtureLatestFinish = addStandardWork(fixture.predecessor.getStart(), 8L * 60L * 60L * 1000L);
			assertTrue(fixture.successor.getEnd() <= fixtureLatestFinish,
				"one-day Standard-calendar successor should finish within one workday of the SF boundary: "
					+ "predecessor=" + fixture.predecessor.getStart() + ".." + fixture.predecessor.getEnd()
					+ " successor=" + fixture.successor.getStart() + ".." + fixture.successor.getEnd()
					+ " fixtureLatestFinish=" + fixtureLatestFinish);
		} else if (fixture.dependency.getDependencyType() == DependencyType.FS && fixture.fridayFsFixture) {
			long expected = fixture.dependency.calcForwardDependencyDate(fixture.predecessor.getStart(), fixture.predecessor.getEnd(), true);
			long expectedFinish = fixture.predecessor.getEffectiveWorkCalendar().add(
				fixture.predecessor.getStart(), oldDuration, true);
			// Microsoft defines whole-bar moves as preserving duration; FS is a
			// minimum start boundary, then the successor calendar finds its next
			// working instant. This is document-derived, not MSP-measured.
			// https://support.microsoft.com/en-us/project/how-project-schedules-tasks-behind-the-scenes
			assertEquals(oldDuration, fixture.predecessor.getDuration(), "whole-bar drag must keep predecessor duration");
			assertEquals(expectedFinish, fixture.predecessor.getEnd(),
				"dragged predecessor Finish must follow its moved Start and preserved duration");
			assertTrue(fixture.successor.getStart() >= expected,
				"FS successor must not start before the predecessor finish: boundary=" + expected
					+ " predecessor=" + fixture.predecessor.getStart() + ".." + fixture.predecessor.getEnd());
			assertEquals(fixture.successor.getEffectiveWorkCalendar().adjustInsideCalendar(expected, false),
				fixture.successor.getStart(), "ASAP successor must start at the next valid calendar time");
			if (fixture.dependent != null) {
				assertChainState(fixture, "after predecessor drag");
				assertRenderedBarMatchesTask(fixture, fixture.successor);
				assertRenderedBarMatchesTask(fixture, fixture.dependent);
				assertRenderedTableSchedule(fixture, fixture.successor, null, null);
				assertRenderedTableSchedule(fixture, fixture.dependent, null, null);
				assertRenderedTableSchedule(fixture, fixture.summary, null, null);
			}
			long movedStart = fixture.predecessor.getStart();
			long movedEnd = fixture.predecessor.getEnd();
			long movedSuccessorStart = fixture.successor.getStart();
			long movedSuccessorEnd = fixture.successor.getEnd();
			long movedDependentStart = fixture.dependent == null ? 0L : fixture.dependent.getStart();
			long movedDependentEnd = fixture.dependent == null ? 0L : fixture.dependent.getEnd();
			long movedSummaryFinish = fixture.summary == null ? 0L : fixture.summary.calculateRollupSpan().getFinish();
			Rectangle movedPredecessorBar = barBounds(fixture, fixture.predecessor);
			Rectangle movedSuccessorBar = barBounds(fixture, fixture.successor);
			long predecessorId = fixture.predecessor.getUniqueId();
			long successorId = fixture.successor.getUniqueId();
			assertTrue(predecessorId > 0 && successorId > 0,
				"the MPO replay check needs stable positive task IDs");
			assertTrue(fixture.dependency != null && fixture.dependency.getDependencyType() == DependencyType.FS,
				"the existing FS link must remain part of the dragged-date transaction");

			// The Robot above proves the physical drag route. Exercise its one history
			// entry through the project controller, matching the neighboring auto-scroll
			// test's history layer without inventing a separate keyboard binding path.
			SwingUtilities.invokeAndWait(() -> fixture.project.getUndoController().undo());
			assertEquals(oldStart, fixture.predecessor.getStart(), "one Undo must restore predecessor start");
			assertEquals(oldEnd, fixture.predecessor.getEnd(), "one Undo must restore predecessor finish");
			assertEquals(oldSuccessorStart, fixture.successor.getStart(), "one Undo must restore FS successor start");
			assertEquals(oldSuccessorEnd, fixture.successor.getEnd(), "one Undo must restore FS successor finish");
			if (fixture.dependent != null) {
				assertEquals(oldDependentStart, fixture.dependent.getStart(), "one drag Undo must restore C start");
				assertEquals(oldDependentEnd, fixture.dependent.getEnd(), "one drag Undo must restore C finish");
				assertEquals(oldSummaryFinish, fixture.summary.calculateRollupSpan().getFinish(), "one drag Undo must restore P");
			}
			assertTrue(fixture.predecessor.getSuccessorList().contains(fixture.dependency),
				"Undo of a date drag must keep the FS link attached to the predecessor");
			assertTrue(fixture.successor.getPredecessorList().contains(fixture.dependency),
				"Undo of a date drag must keep the FS link attached to the successor");
			SwingUtilities.invokeAndWait(() -> {
				gantt.updateSize();
				gantt.revalidate();
				gantt.repaint();
				frame.repaint();
			});
			SwingUtilities.invokeAndWait(() -> { });
			assertEquals(oldPredecessorBar, barBounds(fixture, fixture.predecessor),
				"redrawn predecessor bar must return to its original position after Undo");
			assertEquals(oldSuccessorBar, barBounds(fixture, fixture.successor),
				"redrawn FS successor bar must return to its original position after Undo");
			if (fixture.dependent != null) assertRenderedBarMatchesTask(fixture, fixture.dependent);
			SwingUtilities.invokeAndWait(() -> fixture.project.getUndoController().redo());
			assertEquals(movedStart, fixture.predecessor.getStart(), "one Redo must restore dragged predecessor start");
			assertEquals(movedEnd, fixture.predecessor.getEnd(), "one Redo must restore dragged predecessor finish");
			assertEquals(movedSuccessorStart, fixture.successor.getStart(), "one Redo must restore FS successor start");
			assertEquals(movedSuccessorEnd, fixture.successor.getEnd(), "one Redo must restore FS successor finish");
			if (fixture.dependent != null) {
				assertEquals(movedDependentStart, fixture.dependent.getStart(), "one drag Redo must restore C start");
				assertEquals(movedDependentEnd, fixture.dependent.getEnd(), "one drag Redo must restore C finish");
				assertEquals(movedSummaryFinish, fixture.summary.calculateRollupSpan().getFinish(), "one drag Redo must restore P");
				assertChainState(fixture, "after drag Redo");
			}
			assertTrue(fixture.predecessor.getSuccessorList().contains(fixture.dependency),
				"Redo must retain the FS link attached to the predecessor");
			assertTrue(fixture.successor.getPredecessorList().contains(fixture.dependency),
				"Redo must retain the FS link attached to the successor");
			SwingUtilities.invokeAndWait(() -> {
				gantt.updateSize();
				gantt.revalidate();
				gantt.repaint();
				frame.repaint();
			});
			SwingUtilities.invokeAndWait(() -> { });
			assertEquals(movedPredecessorBar, barBounds(fixture, fixture.predecessor),
				"redrawn predecessor bar must return to the dragged position after Redo");
			assertEquals(movedSuccessorBar, barBounds(fixture, fixture.successor),
				"redrawn FS successor bar must return to its recalculated position after Redo");
			if (fixture.dependent != null) {
				assertRenderedBarMatchesTask(fixture, fixture.dependent);
				assertRenderedTableSchedule(fixture, fixture.successor, null, null);
				assertRenderedTableSchedule(fixture, fixture.dependent, null, null);
				assertRenderedTableSchedule(fixture, fixture.summary, null, null);
			}

			ByteArrayOutputStream saved = new ByteArrayOutputStream();
			MpoFileImporter importer = new MpoFileImporter();
			assertTrue(importer.saveProject(fixture.project, saved), "dragged linked schedules must be serializable");
			Project reopened = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
			assertTrue(reopened != null, "MPO must reopen the dragged linked schedule");
			reopened.recalculate();
			NormalTask reopenedPredecessor = reopened.getTaskList().stream()
				.map(NormalTask.class::cast)
				.filter(task -> task.getUniqueId() == predecessorId).findFirst().orElseThrow();
			NormalTask reopenedSuccessor = reopened.getTaskList().stream()
				.map(NormalTask.class::cast)
				.filter(task -> task.getUniqueId() == successorId).findFirst().orElseThrow();
			assertEquals(movedStart, reopenedPredecessor.getStart(), "MPO reload must preserve dragged predecessor start");
			assertEquals(movedEnd, reopenedPredecessor.getEnd(), "MPO reload must preserve dragged predecessor finish");
			assertEquals(movedSuccessorStart, reopenedSuccessor.getStart(), "MPO reload must preserve FS successor start");
			assertEquals(movedSuccessorEnd, reopenedSuccessor.getEnd(), "MPO reload must preserve FS successor finish");
			if (fixture.dependent != null) {
				long dependentId = fixture.dependent.getUniqueId();
				long summaryId = fixture.summary.getUniqueId();
				NormalTask reopenedDependent = reopened.getTaskList().stream().map(NormalTask.class::cast)
					.filter(task -> task.getUniqueId() == dependentId).findFirst().orElseThrow();
				NormalTask reopenedSummary = reopened.getTaskList().stream().map(NormalTask.class::cast)
					.filter(task -> task.getUniqueId() == summaryId).findFirst().orElseThrow();
				assertEquals(movedDependentStart, reopenedDependent.getStart(), "MPO reload must preserve C start");
				assertEquals(movedDependentEnd, reopenedDependent.getEnd(), "MPO reload must preserve C finish");
				assertEquals(movedSummaryFinish, reopenedSummary.calculateRollupSpan().getFinish(), "MPO reload must preserve P");
				assertEquals(summaryId, reopenedDependent.getWbsParentTask().getUniqueId(),
					"MPO reload must preserve the C-to-P hierarchy");
				assertTrue(!reopenedSuccessor.isManuallyScheduled() && !reopenedDependent.isManuallyScheduled(),
					"MPO reload must preserve automatic schedule modes");
				Dependency reopenedChildLink = reopenedDependent.getPredecessorList().stream().map(Dependency.class::cast)
					.filter(link -> ((NormalTask) link.getPredecessor()).getUniqueId() == successorId)
					.findFirst().orElseThrow();
				assertEquals(DependencyType.FS, reopenedChildLink.getDependencyType(), "MPO reload must preserve B-to-C FS link");
				assertTrue(reopenedSuccessor.getSuccessorList().contains(reopenedChildLink),
					"MPO reload must retain the reciprocal B-to-C link");
			}
			Dependency reopenedLink = reopenedSuccessor.getPredecessorList().stream()
				.map(Dependency.class::cast)
				.filter(link -> ((NormalTask) link.getPredecessor()).getUniqueId() == predecessorId)
				.findFirst().orElseThrow();
			assertEquals(DependencyType.FS, reopenedLink.getDependencyType(),
				"MPO reload must preserve the predecessor endpoint and FS link type");
			assertTrue(reopenedPredecessor.getSuccessorList().contains(reopenedLink),
				"MPO reload must retain the reciprocal predecessor association");
			assertTrue(reopenedSuccessor.getPredecessorList().contains(reopenedLink),
				"MPO reload must retain the reciprocal successor association");
		} else {
			long expected = fixture.dependency.calcForwardDependencyDate(fixture.predecessor.getStart(), fixture.predecessor.getEnd(), true);
			assertEquals(expected, fixture.successor.getStart(), "Successor must match " + DependencyType.toLongString(fixture.dependency.getDependencyType())
				+ " date implied by the dragged bar");
		}
		capture(robot);
	}

	private static long addStandardWork(long start, long workMillis) {
		java.util.Calendar time = com.microproject.util.DateTime.calendarInstance();
		time.setTimeInMillis(start);
		long remaining = workMillis;
		while (remaining > 0L) {
			int day = time.get(java.util.Calendar.DAY_OF_WEEK);
			if (day == java.util.Calendar.SATURDAY || day == java.util.Calendar.SUNDAY) {
				time.add(java.util.Calendar.DAY_OF_MONTH, day == java.util.Calendar.SATURDAY ? 2 : 1);
				setStandardTime(time, 8);
				continue;
			}
			int hour = time.get(java.util.Calendar.HOUR_OF_DAY);
			if (hour < 8) setStandardTime(time, 8);
			else if (hour >= 17) {
				time.add(java.util.Calendar.DAY_OF_MONTH, 1);
				setStandardTime(time, 8);
			} else if (hour >= 12 && hour < 13) setStandardTime(time, 13);
			long sessionEnd = time.getTimeInMillis();
			time.set(java.util.Calendar.HOUR_OF_DAY, time.get(java.util.Calendar.HOUR_OF_DAY) < 12 ? 12 : 17);
			time.set(java.util.Calendar.MINUTE, 0);
			time.set(java.util.Calendar.SECOND, 0);
			time.set(java.util.Calendar.MILLISECOND, 0);
			long available = time.getTimeInMillis() - sessionEnd;
			long consumed = Math.min(remaining, available);
			time.setTimeInMillis(sessionEnd + consumed);
			remaining -= consumed;
		}
		return time.getTimeInMillis();
	}

	private static void setStandardTime(java.util.Calendar time, int hour) {
		time.set(java.util.Calendar.HOUR_OF_DAY, hour);
		time.set(java.util.Calendar.MINUTE, 0);
		time.set(java.util.Calendar.SECOND, 0);
		time.set(java.util.Calendar.MILLISECOND, 0);
	}

	private void activateWindow(Robot robot) throws Exception {
		java.awt.Window activeWindow = projectWindow != null && projectWindow.isShowing() ? projectWindow : frame;
		Rectangle bounds = new Rectangle(activeWindow.getLocationOnScreen(), activeWindow.getSize());
		robot.mouseMove(bounds.x + Math.min(40, bounds.width / 2), bounds.y + 12);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	/**
	 * Places a project window inside the usable desktop area at a fixed position. Platform
	 * placement depends on how many windows earlier tests placed, so on a small screen the
	 * window could start anywhere along the cascade.
	 */
	private static void placeInUsableArea(Window window, int width, int height) {
		Rectangle usableBounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
		window.setSize(Math.min(width, usableBounds.width), Math.min(height, usableBounds.height));
		window.setLocation(usableBounds.x, usableBounds.y);
	}

	private void showFixture(Fixture fixture) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			frame = new JFrame("Gantt bar date drag GUI acceptance");
			frame.add(new JScrollPane(gantt));
			frame.setPreferredSize(new Dimension(1100, 520));
			frame.pack();
			Rectangle usableBounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
			Dimension packedSize = frame.getSize();
			frame.setSize(Math.min(packedSize.width, usableBounds.width),
				Math.min(packedSize.height, usableBounds.height));
			frame.setLocation(usableBounds.x + (usableBounds.width - frame.getWidth()) / 2,
				usableBounds.y + (usableBounds.height - frame.getHeight()) / 2);
			frame.setAlwaysOnTop(true);
			frame.setVisible(true);
		});
	}

	private DocumentFrame showRibbonFixture(Fixture fixture, String title) throws Exception {
		if (!ribbonDisplayModeCaptured) {
			previousRibbonDisplayMode = RibbonDisplayPreferences.load();
			ribbonDisplayModeCaptured = true;
		}
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		DocumentFrame[] document = new DocumentFrame[1];
		SwingUtilities.invokeAndWait(() -> {
			if (gantt != null)
				gantt.cleanUp();
			projectWindow = new MainRibbonFrame(title, null);
			projectManager = new GraphicManager(projectWindow);
			projectWindow.setGraphicManager(projectManager);
			projectManager.initView();
			document[0] = projectManager.addProjectFrame(fixture.project);
			placeInUsableArea(projectWindow, 1050, 650);
			projectWindow.setAlwaysOnTop(true);
			projectWindow.setVisible(true);
			document[0].activateGanttView();
			gantt = ((GanttView) document[0].getActiveTopView()).getGantt();
		});
		GuiAcceptanceSupport.await(() -> projectWindow.isShowing() && document[0].isShowing(),
			title + " window did not become visible");
		return document[0];
	}

	private void showChainFixture(Fixture fixture) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			frame = new JFrame("Automatic schedule dependency chain");
			JComponent rootPane = frame.getRootPane();
			rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
				.put(KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0), "EditTaskCell");
			rootPane.getActionMap().put("EditTaskCell", new AbstractAction() {
				@Override public void actionPerformed(java.awt.event.ActionEvent event) {
					fixture.sheet.editActiveCell();
				}
			});
			JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT,
				new JScrollPane(fixture.sheet), new JScrollPane(gantt));
			split.setResizeWeight(0.36);
			frame.add(split);
			frame.setPreferredSize(new Dimension(1200, 720));
			frame.pack();
			Rectangle usableBounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
			frame.setSize(Math.min(frame.getWidth(), usableBounds.width), Math.min(frame.getHeight(), usableBounds.height));
			frame.setLocation(usableBounds.x + (usableBounds.width - frame.getWidth()) / 2,
				usableBounds.y + (usableBounds.height - frame.getHeight()) / 2);
			frame.setAlwaysOnTop(true);
			frame.setVisible(true);
		});
	}

	private static void clickCell(Robot robot, SpreadSheet sheet, int row, int column) throws Exception {
		Rectangle[] bounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			Rectangle cell = sheet.getCellRect(row, column, true);
			Point location = sheet.getLocationOnScreen();
			bounds[0] = new Rectangle(location.x + cell.x, location.y + cell.y, cell.width, cell.height);
		});
		robot.mouseMove(bounds[0].x + bounds[0].width / 2, bounds[0].y + bounds[0].height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private static int findColumn(SpreadSheet sheet, String fieldId) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int column = 0; column < model.getColumnCount(); column++) {
			var field = model.getFieldInColumn(column);
			if (field != null && fieldId.equals(field.getId())) return sheet.convertColumnIndexToView(column);
		}
		throw new IllegalArgumentException("Missing task-table field " + fieldId);
	}

	private static int findTaskRow(SpreadSheet sheet, String name) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		int nameColumn = -1;
		for (int column = 0; column < model.getColumnCount(); column++) {
			var field = model.getFieldInColumn(column);
			if (field != null && field.isNameField()) nameColumn = column;
		}
		assertTrue(nameColumn >= 0, "task table has no Name column");
		for (int row = 0; row < sheet.getRowCount(); row++) {
			try {
				if (name.equals(String.valueOf(model.getValueAt(row, nameColumn)))) return row;
			} catch (RuntimeException ignored) {
				// reserved rows past the final task do not have a model node
			}
		}
		throw new AssertionError("Task row not found in the task table: " + name);
	}

	private static String cellText(SpreadSheet sheet, int row, int column) throws Exception {
		String[] text = new String[1];
		SwingUtilities.invokeAndWait(() -> {
			Component renderer = sheet.prepareRenderer(sheet.getCellRenderer(row, column), row, column);
			text[0] = renderer instanceof javax.swing.JLabel label ? label.getText() : String.valueOf(renderer);
		});
		return text[0];
	}

	private void assertRenderedTableSchedule(Fixture fixture, NormalTask task, String expectedStart, String expectedFinish)
			throws Exception {
		int row = findTaskRow(fixture.sheet, task.getName());
		int startColumn = findColumn(fixture.sheet, "Field.start");
		int finishColumn = findColumn(fixture.sheet, "Field.finish");
		var model = (SpreadSheetModel) fixture.sheet.getModel();
		var startField = model.getFieldInColumn(fixture.sheet.convertColumnIndexToModel(startColumn));
		var finishField = model.getFieldInColumn(fixture.sheet.convertColumnIndexToModel(finishColumn));
		String startText = startField.getFormat(task).format(new java.util.Date(task.getStart()));
		String finishText = finishField.getFormat(task).format(new java.util.Date(task.getEnd()));
		assertTrue(cellText(fixture.sheet, row, startColumn).contains(expectedStart == null ? startText : expectedStart),
			"task table Start must match the model date for " + task.getName());
		assertTrue(cellText(fixture.sheet, row, finishColumn).contains(expectedFinish == null ? finishText : expectedFinish),
			"task table Finish must match the model date for " + task.getName());
	}

	private void assertRenderedBarMatchesTask(Fixture fixture, NormalTask task) throws Exception {
		assertGanttDateHitsTask(fixture, task, task.getStart());
		assertGanttDateHitsTask(fixture, task, task.getEnd());
	}

	private void assertGanttDateHitsTask(Fixture fixture, NormalTask task, long taskDate) throws Exception {
		Point datePoint = screenPointForTaskDate(fixture, taskDate);
		Rectangle taskHandle = barBounds(fixture, task);
		int[] localX = new int[1];
		boolean[] hitsTask = new boolean[1];
		SwingUtilities.invokeAndWait(() -> {
			Point ganttLocation = gantt.getLocationOnScreen();
			localX[0] = datePoint.x - ganttLocation.x;
			int localY = taskHandle.y + taskHandle.height / 2 - ganttLocation.y;
			for (int offset = -4; offset <= 4; offset++) {
				GraphZone hit = gantt.getUI().getNodeAt(localX[0] + offset, localY);
				if (hit != null && hit.getObject() instanceof GraphicNode node && node.getNode().getImpl() == task) {
					hitsTask[0] = true;
					return;
				}
			}
		});
		assertTrue(hitsTask[0], "Gantt bar does not hit the task at its table/model date: task=" + task.getName()
			+ " date=" + taskDate + " localX=" + localX[0] + " tolerance=4px");
	}

	private static void assertChainState(Fixture fixture, String stage) {
		assertFalse(fixture.successor.isManuallyScheduled(), stage + ": B must remain automatic");
		assertFalse(fixture.dependent.isManuallyScheduled(), stage + ": C must remain automatic");
		assertTrue(fixture.successor.getPredecessorList().contains(fixture.dependency), stage + ": A-to-B FS link must remain");
		assertTrue(fixture.dependent.getPredecessorList().contains(fixture.childDependency), stage + ": B-to-C FS link must remain");
		long boundary = fixture.childDependency.calcForwardDependencyDate(
			fixture.successor.getStart(), fixture.successor.getEnd(), true);
		assertEquals(fixture.dependent.getEffectiveWorkCalendar().adjustInsideCalendar(boundary, false),
			fixture.dependent.getStart(), stage + ": C must follow B's FS boundary");
		assertEquals(fixture.dependent.getEnd(), fixture.summary.calculateRollupSpan().getFinish(),
			stage + ": summary P must roll up C Finish");
	}

	private static long utc(String value) {
		return java.time.Instant.parse(value).toEpochMilli();
	}

	private void prepareOutcomeDocument(Fixture fixture) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			projectWindow = new MainRibbonFrame("Gantt schedule outcome GUI acceptance", null);
			projectManager = new GraphicManager(projectWindow);
			projectWindow.setGraphicManager(projectManager);
			projectManager.initView();
			DocumentFrame document = projectManager.addProjectFrame(fixture.project);
			document.activateGanttView();
		});
	}

	private Rectangle barBounds(Fixture fixture) throws Exception {
		return barBounds(fixture, fixture.predecessor);
	}

	private List<String> assignmentIntervals(NormalTask task) {
		AtomicReference<List<String>> snapshot = new AtomicReference<>();
		try {
			SwingUtilities.invokeAndWait(() -> {
				List<String> intervals = new ArrayList<>();
				if (task.getAssignments().isEmpty()) {
					snapshot.set(List.of());
					return;
				}
				((Assignment) task.getAssignments().get(0)).consumeIntervals(
					interval -> intervals.add(interval.getStart() + ":" + interval.getEnd()));
				snapshot.set(List.copyOf(intervals));
			});
		} catch (Exception exception) {
			throw new AssertionError("Could not snapshot task intervals on the EDT", exception);
		}
		return snapshot.get();
	}

	private List<String> taskIntervals(NormalTask task) {
		AtomicReference<List<String>> snapshot = new AtomicReference<>();
		try {
			SwingUtilities.invokeAndWait(() -> {
				List<String> intervals = new ArrayList<>();
				task.consumeIntervals(interval -> intervals.add(interval.getStart() + ":" + interval.getEnd()));
				snapshot.set(List.copyOf(intervals));
			});
		} catch (Exception exception) {
			throw new AssertionError("Could not snapshot rendered task intervals on the EDT", exception);
		}
		return snapshot.get();
	}

	private void logScheduleState(String stage, Fixture fixture) {
		NormalTask task = fixture.predecessor;
		System.out.println("[GANTT_SCHEDULE_STATE] stage=" + stage + " start=" + task.getStart()
			+ " end=" + task.getEnd() + " duration=" + task.getDurationMillis()
			+ " constraintType=" + task.getConstraintType() + " constraintDate=" + task.getConstraintDate()
			+ " intervals=" + taskIntervals(task) + " splits=" + task.getTaskSplitIntervals());
	}

	private void logResizeHit(String edge, Point screenPoint) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			try {
				Field stateField = GraphInteractor.class.getDeclaredField("state");
				stateField.setAccessible(true);
				Object state = stateField.get(gantt.getInteractor());
				Field selectedIntervalField = GanttInteractor.class.getDeclaredField("selectedInterval");
				selectedIntervalField.setAccessible(true);
				Object interval = selectedIntervalField.get(gantt.getInteractor());
				System.out.println("[GANTT_RESIZE_HIT] edge=" + edge + " point=" + screenPoint + " state=" + state
					+ " interval=" + interval + " cursor=" + gantt.getCursor().getType());
			} catch (ReflectiveOperationException failure) {
				throw new AssertionError("Could not inspect Gantt resize hit state", failure);
			}
		});
	}

	private boolean gapStartsAtPixel(Fixture fixture, List<String> intervals, int screenX) throws Exception {
		Long previousEnd = null;
		for (String interval : intervals) {
			String[] boundaries = interval.split(":", -1);
			long start = Long.parseLong(boundaries[0]);
			long end = Long.parseLong(boundaries[1]);
			if (previousEnd != null && previousEnd < start
				&& screenPointForTaskDate(fixture, previousEnd).x == screenX)
				return true;
			previousEnd = end;
		}
		return false;
	}

	private List<String> assignmentContours(NormalTask task) {
		AtomicReference<List<String>> snapshot = new AtomicReference<>();
		try {
			SwingUtilities.invokeAndWait(() -> {
				List<String> contours = new ArrayList<>();
				for (var association : task.getAssignments()) {
					Assignment assignment = (Assignment) association;
					contours.add(assignment.getWorkContour().getTypeKind() + ":"
						+ assignment.getWorkContour().toString(assignment.getDuration()));
				}
				snapshot.set(List.copyOf(contours));
			});
		} catch (Exception exception) {
			throw new AssertionError("Could not snapshot assignment work contours on the EDT", exception);
		}
		return snapshot.get();
	}

	private List<String> assignmentScheduleStates(NormalTask task) {
		AtomicReference<List<String>> snapshot = new AtomicReference<>();
		try {
			SwingUtilities.invokeAndWait(() -> {
				List<String> states = new ArrayList<>();
				states.add("task start=" + task.getStart() + ",progress=" + task.getCompletedThrough()
					+ ",resume=" + task.getResume() + ",end=" + task.getEnd());
				for (var association : task.getAssignments()) {
					Assignment assignment = (Assignment) association;
					states.add("start=" + assignment.getStart() + ",resume=" + assignment.getResume()
						+ ",stop=" + assignment.getStop() + ",end=" + assignment.getEnd()
						+ ",completed=" + assignment.getCompletedThrough());
				}
				snapshot.set(List.copyOf(states));
			});
		} catch (Exception exception) {
			throw new AssertionError("Could not snapshot assignment schedule state on the EDT", exception);
		}
		return snapshot.get();
	}

	private long taskDateAt(Point screenPoint) {
		AtomicReference<Long> date = new AtomicReference<>();
		try {
			SwingUtilities.invokeAndWait(() -> {
			Point local = new Point(screenPoint);
			SwingUtilities.convertPointFromScreen(local, gantt);
			int localX = local.x;
				date.set((long)gantt.getCoord().toTime(localX));
			});
		} catch (Exception exception) {
			throw new AssertionError("Could not resolve the Gantt split point on the EDT", exception);
		}
		return date.get();
	}

	private void activateGantt(Robot robot) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			if (projectWindow != null && projectWindow.isShowing()) {
				projectWindow.toFront();
				projectWindow.requestFocus();
			} else if (frame != null && frame.isShowing()) {
				frame.toFront();
				frame.requestFocus();
			}
			gantt.requestFocusInWindow();
		});
		GuiAcceptanceSupport.await(gantt::isShowing, "Gantt was not visible");
		activateWindow(robot);
	}

	private void showTaskBarInViewport(Fixture fixture, long requiredStart, long requiredEnd) throws Exception {
		showTaskBarInViewport(fixture, requiredStart, requiredEnd, 0);
	}

	private void showTaskBarInViewport(Fixture fixture, long requiredStart, long requiredEnd, int margin) throws Exception {
		javax.swing.JViewport viewport = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(
			javax.swing.JViewport.class, gantt);
		javax.swing.JScrollPane scrollPane = (javax.swing.JScrollPane) SwingUtilities.getAncestorOfClass(
			javax.swing.JScrollPane.class, gantt);
		assertTrue(viewport != null && scrollPane != null, "the ribbon Gantt must use its normal scroll pane");
		GuiAcceptanceSupport.await(() -> gantt.getWidth() > 0 && viewport.getExtentSize().width > 0,
			"the ribbon Gantt viewport did not finish layout");
		SwingUtilities.invokeAndWait(() -> {
			int contentStart = Math.min((int)Math.round(gantt.getCoord().toX(fixture.predecessor.getStart())),
				(int)Math.round(gantt.getCoord().toX(requiredStart)));
			int contentEnd = Math.max((int)Math.round(gantt.getCoord().toX(fixture.predecessor.getEnd())),
				(int)Math.round(gantt.getCoord().toX(requiredEnd)));
			int visibleWidth = viewport.getExtentSize().width;
			if (contentEnd - contentStart > visibleWidth - 4 - 2 * margin)
				throw new AssertionError("the gesture date range is wider than the visible Gantt viewport: start="
					+ contentStart + " end=" + contentEnd + " width=" + visibleWidth + " margin=" + margin);
			javax.swing.JScrollBar horizontal = scrollPane.getHorizontalScrollBar();
			int gestureCenter = margin == 0 ? (int)Math.round(gantt.getCoord().toX(requiredStart))
				: contentStart + (contentEnd - contentStart) / 2;
			int centeredViewStart = gestureCenter - visibleWidth / 2;
			horizontal.setValue(Math.max(horizontal.getMinimum(), Math.min(horizontal.getMaximum()
				- horizontal.getVisibleAmount(), centeredViewStart)));
		});
		GuiAcceptanceSupport.await(() -> isTaskAndGestureRangeVisible(viewport, fixture, requiredStart, requiredEnd),
			"the full task bar and requested gesture date range must fit in the Gantt viewport");
		if (margin > 0) {
			assertNoHorizontalDragAutoScroll(screenPointForTaskDate(fixture, requiredStart), "gesture envelope start");
			assertNoHorizontalDragAutoScroll(screenPointForTaskDate(fixture, requiredEnd), "gesture envelope end");
		}
	}

	private boolean isTaskAndGestureRangeVisible(javax.swing.JViewport viewport, Fixture fixture,
			long requiredStart, long requiredEnd) {
		try {
			Rectangle viewportBounds = viewportScreenBounds(viewport);
			return viewportBounds.contains(taskBarScreenBounds(fixture))
				&& viewportBounds.contains(screenPointForTaskDate(fixture, requiredStart))
				&& viewportBounds.contains(screenPointForTaskDate(fixture, requiredEnd));
		} catch (Exception exception) {
			throw new AssertionError("Could not verify that the task and gesture date range are visible", exception);
		}
	}

	private void assertScreenPointInGanttViewport(Fixture fixture, Point point, String gesture) throws Exception {
		javax.swing.JViewport viewport = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(
			javax.swing.JViewport.class, gantt);
		assertTrue(viewport != null, "the ribbon Gantt must use a viewport");
		Rectangle viewportBounds = viewportScreenBounds(viewport);
		assertTrue(viewportBounds.contains(point), gesture
			+ " must be inside the visible Gantt viewport to avoid edge auto-scroll: point=" + point
			+ " viewport=" + viewportBounds);
	}

	private void assertNoHorizontalDragAutoScroll(Point screenPoint, String gesture) throws Exception {
		javax.swing.JViewport viewport = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(
			javax.swing.JViewport.class, gantt);
		assertTrue(viewport != null, "the ribbon Gantt must use a viewport");
		SwingUtilities.invokeAndWait(() -> {
			Point local = new Point(screenPoint);
			SwingUtilities.convertPointFromScreen(local, gantt);
			Rectangle view = viewport.getViewRect();
			int requestLeft = local.x - GRAPH_DRAG_SCROLL_RECT_MARGIN;
			int requestRight = local.x + GRAPH_DRAG_SCROLL_RECT_MARGIN;
			if (requestLeft < view.x || requestRight > view.x + view.width)
				throw new AssertionError(gesture + " GraphInteractor.scrollRectToVisible request would move the horizontal viewport: "
					+ "point=" + screenPoint + " localX=" + local.x + " scrollRequestX=" + requestLeft
					+ ".." + requestRight + " viewRect=" + view + " margin=" + GRAPH_DRAG_SCROLL_RECT_MARGIN);
		});
	}

	private Rectangle taskBarScreenBounds(Fixture fixture) throws Exception {
		return taskBarScreenBounds(fixture, fixture.predecessor);
	}

	private Rectangle taskBarScreenBounds(Fixture fixture, NormalTask task) throws Exception {
		Rectangle[] result = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			var projection = fixture.cache.getVisibleNodes().getProjectionIndex();
			for (int row = 0; row < projection.size(); row++) {
				GraphicNode node = projection.nodeAt(row);
				if (node.getNode().getImpl() != task) continue;
				int left = (int)Math.round(gantt.getCoord().toX(task.getStart()));
				int right = (int)Math.round(gantt.getCoord().toX(task.getEnd()));
				int top = (int)Math.floor(((GanttUI)gantt.getUI()).getBarY(row)
					+ ((GanttUI) gantt.getUI()).getGanttRenderer().barShapeFor(node).offset());
				int height = (int)Math.ceil(((GanttUI) gantt.getUI()).getGanttRenderer().barShapeFor(node).height());
				Point location = gantt.getLocationOnScreen();
				result[0] = new Rectangle(location.x + left, location.y + top,
					Math.max(1, right - left), Math.max(1, height));
				return;
			}
			throw new AssertionError("the target task is absent from the Gantt projection");
		});
		return result[0];
	}

	private void drag(Robot robot, Point start, Point end) {
		robot.mouseMove(start.x, start.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		for (int step = 1; step <= 8; step++)
			robot.mouseMove(start.x + (end.x - start.x) * step / 8,
				start.y + (end.y - start.y) * step / 8);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private void dragWholeBar(Robot robot, NormalTask expectedTask, Point start, Point end) throws Exception {
		dragWholeBar(robot, expectedTask, start, end, false);
	}

	private void dragWholeBar(Robot robot, NormalTask expectedTask, Point start, Point end, boolean verifyDragFeedback)
			throws Exception {
		robot.mouseMove(start.x, start.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		SwingUtilities.invokeAndWait(() -> {
			try {
				Field stateField = GraphInteractor.class.getDeclaredField("state");
				stateField.setAccessible(true);
				Object selected = gantt.getInteractor().getSelectedObject();
				assertEquals(com.microproject.ui.view.graph.GestureState.BAR_MOVE, stateField.get(gantt.getInteractor()),
					"the press must resolve to a whole-bar move, not a resize handle");
				assertTrue(selected instanceof GraphicNode node && node.getNode().getImpl() == expectedTask,
					"the pressed bar must belong to the intended task");
			} catch (ReflectiveOperationException failure) {
				throw new AssertionError("Could not inspect the Gantt drag target", failure);
			}
		});
		for (int step = 1; step <= 8; step++) {
			robot.mouseMove(start.x + (end.x - start.x) * step / 8, start.y);
			if (verifyDragFeedback && step == 4)
				GuiAcceptanceSupport.await(GanttBarDateDragGuiAcceptanceTest::hasVisibleDragFeedback,
					"moving a Gantt bar while pressed must show its localized start/finish tooltip");
		}
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private static boolean hasVisibleDragFeedback() {
		AtomicReference<Boolean> visible = new AtomicReference<>(false);
		try {
			SwingUtilities.invokeAndWait(() -> {
				for (Window window : Window.getWindows()) {
					if (window.isVisible() && containsDragFeedback(window)) {
						visible.set(true);
						return;
					}
				}
			});
		} catch (Exception failure) {
			throw new AssertionError("Could not inspect the visible Gantt drag tooltip", failure);
		}
		return visible.get();
	}

	private static boolean containsDragFeedback(Component component) {
		if (component instanceof JToolTip tooltip && tooltip.getTipText() != null
				&& tooltip.getTipText().contains(Messages.getString("Field.start"))
				&& tooltip.getTipText().contains(Messages.getString("Field.finish")))
			return true;
		if (component instanceof Container container) {
			for (Component child : container.getComponents())
				if (containsDragFeedback(child)) return true;
		}
		return false;
	}

	private void click(Robot robot, Point point) {
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private void openPopupAndChoose(Robot robot, Point point, String itemText) throws Exception {
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON3_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK);
		robot.waitForIdle();
		JMenuItem[] target = new JMenuItem[1];
		GuiAcceptanceSupport.await(() -> findSelectedMenuItem(itemText, target),
			"Gantt popup item was not shown: " + itemText);
		Point[] itemCenter = new Point[1];
		SwingUtilities.invokeAndWait(() -> {
			Point itemLocation = target[0].getLocationOnScreen();
			itemCenter[0] = new Point(itemLocation.x + target[0].getWidth() / 2,
				itemLocation.y + target[0].getHeight() / 2);
		});
		robot.mouseMove(itemCenter[0].x, itemCenter[0].y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private boolean findSelectedMenuItem(String text, JMenuItem[] target) {
		boolean[] found = new boolean[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				for (MenuElement element : MenuSelectionManager.defaultManager().getSelectedPath()) {
					for (MenuElement child : element.getSubElements()) {
						if (child.getComponent() instanceof JMenuItem item && text.equals(item.getText())) {
							target[0] = item;
							found[0] = true;
							break;
						}
					}
					if (found[0]) break;
				}
			});
		} catch (Exception exception) {
			throw new AssertionError("Could not inspect the Gantt popup on the EDT", exception);
		}
		return found[0];
	}

	private Point viewportViewPosition(javax.swing.JViewport viewport) throws Exception {
		AtomicReference<Point> position = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> position.set(viewport.getViewPosition()));
		return position.get();
	}

	private Rectangle viewportScreenBounds(javax.swing.JViewport viewport) throws Exception {
		AtomicReference<Rectangle> bounds = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> bounds.set(
			new Rectangle(viewport.getLocationOnScreen(), viewport.getExtentSize())));
		return bounds.get();
	}

	private Point screenPointForTaskDate(Fixture fixture, long date) throws Exception {
		Point[] result = new Point[1];
		SwingUtilities.invokeAndWait(() -> {
			GraphicNode node = null;
			int row = -1;
			var cache = gantt.getModel().getCache();
			for (int candidate = 0; candidate < cache.getSize(); candidate++) {
				Object entry = cache.getElementAt(candidate);
				if (!(entry instanceof GraphicNode visible)) continue;
				if (visible.getNode().getImpl() == fixture.predecessor) {
					node = visible;
					row = candidate;
					break;
				}
			}
			if (node == null)
				throw new AssertionError("Gantt task is absent from its projection");
			int x = (int)Math.round(gantt.getCoord().toX(date));
			int y = (int)Math.round(((GanttUI)gantt.getUI()).getBarY(row)
				+ ((GanttUI) gantt.getUI()).getGanttRenderer().barShapeFor(node).offset() + ((GanttUI) gantt.getUI()).getGanttRenderer().barShapeFor(node).height() / 2.0d);
			Point local = new Point(x, y);
			Point screen = new Point(local);
			SwingUtilities.convertPointToScreen(screen, gantt);
			Point roundTrip = new Point(screen);
			SwingUtilities.convertPointFromScreen(roundTrip, gantt);
			if (!local.equals(roundTrip)) throw new AssertionError("Gantt local/screen transform did not round-trip: local="
				+ local + " screen=" + screen + " roundTrip=" + roundTrip);
			result[0] = screen;
		});
		return result[0];
	}

	private void assertRenderedDateMapping(Fixture fixture, long requestedDate, Point screenPoint, String gesture)
			throws Exception {
		assertRenderedDateMapping(fixture, fixture.predecessor, requestedDate, screenPoint, gesture);
	}

	private void assertRenderedDateMapping(Fixture fixture, NormalTask expectedTask, long requestedDate,
			Point screenPoint, String gesture) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Point local = new Point(screenPoint);
			SwingUtilities.convertPointFromScreen(local, gantt);
			var cache = gantt.getModel().getCache();
			GraphicNode target = null;
			int row = -1;
			for (int candidateRow = 0; candidateRow < cache.getSize(); candidateRow++) {
				Object entry = cache.getElementAt(candidateRow);
				if (!(entry instanceof GraphicNode candidate)) continue;
				if (candidate.getNode().getImpl() == expectedTask) {
					target = candidate;
					row = candidateRow;
					break;
				}
			}
			GraphZone hit = gantt.getUI().getNodeAt(local.x, local.y);
			GraphicNode hitNode = hit != null && hit.getObject() instanceof GraphicNode node ? node : null;
			int left = target == null ? -1 : (int)Math.round(gantt.getCoord().toX(expectedTask.getStart()));
			int right = target == null ? -1 : (int)Math.round(gantt.getCoord().toX(expectedTask.getEnd()));
			int top = target == null ? -1 : (int)Math.floor(((GanttUI)gantt.getUI()).getBarY(row)
				+ ((GanttUI) gantt.getUI()).getGanttRenderer().barShapeFor(target).offset());
			int height = target == null ? 0 : (int)Math.ceil(((GanttUI) gantt.getUI()).getGanttRenderer().barShapeFor(target).height());
			Rectangle renderedBounds = target == null ? new Rectangle() : new Rectangle(left, top,
				Math.max(1, right - left), Math.max(1, height));
			boolean taskHit = hitNode != null && hitNode.getNode().getImpl() == expectedTask;
			if (target == null || !taskHit || !renderedBounds.contains(local))
				throw new AssertionError(gesture + " point must hit the rendered target task bar: date=" + requestedDate
					+ " screen=" + screenPoint + " local=" + local + " hit=" + hit + " hitObject="
					+ (hit == null ? null : hit.getObject()) + " hitTaskId="
					+ (hitNode == null ? null : ((com.microproject.model.task.Task)hitNode.getNode().getImpl()).getUniqueId())
					+ " expectedTaskId=" + expectedTask.getUniqueId() + " row=" + row
					+ " renderedBounds=" + renderedBounds);
			long mappedDate = (long)gantt.getCoord().toTime(local.x);
			long onePixelDuration = Math.max(1L, Math.round(gantt.getCoord().toDuration(1.0d)));
			javax.swing.JViewport viewport = (javax.swing.JViewport)SwingUtilities.getAncestorOfClass(
				javax.swing.JViewport.class, gantt);
			if (Math.abs(mappedDate - requestedDate) > onePixelDuration)
				throw new AssertionError(gesture + " date-to-pixel/time mapping exceeds one rendered pixel: requested="
					+ requestedDate + " mapped=" + mappedDate + " tolerance=" + onePixelDuration
					+ " screen=" + screenPoint + " local=" + local + " viewport=" + viewport.getBounds()
					+ " viewPosition=" + viewport.getViewPosition());
		});
	}

	private ProgressTarget nextVisibleWorkingProgressTarget(Fixture fixture, Point progressHandle, long originalProgress)
			throws Exception {
		ProgressTarget[] result = new ProgressTarget[1];
		SwingUtilities.invokeAndWait(() -> {
			var calendar = fixture.predecessor.getEffectiveWorkCalendar();
			long start = fixture.predecessor.getStart();
			long originalWork = calendar.compare(originalProgress, start, false);
			int originX = progressHandle.x - gantt.getLocationOnScreen().x;
			int endX = (int)Math.round(gantt.getCoord().toX(fixture.predecessor.getEnd()));
			int threshold = desktopDragThresholdPixels();
			int y = progressHandle.y;
			for (int x = originX + threshold; x <= endX; x++) {
				long mappedTime = (long)gantt.getCoord().toTime(x);
				if (mappedTime < fixture.predecessor.getEnd()
						&& calendar.compare(mappedTime, start, false) > originalWork) {
					Point location = gantt.getLocationOnScreen();
					result[0] = new ProgressTarget(new Point(location.x + x, y), mappedTime);
					return;
				}
			}
		});
		if (result[0] == null)
			throw new AssertionError("No visible progress target advances completed working time before task end");
		return result[0];
	}

	private record ProgressTarget(Point point, long mappedTime) { }

	private static int desktopDragThresholdPixels() {
		try {
			int threshold = java.awt.dnd.DragSource.getDragThreshold();
			return threshold > 0 ? threshold : 4;
		} catch (RuntimeException | LinkageError unavailable) {
			return 4;
		}
	}

	private Point findResizeHandle(Robot robot, Fixture fixture, boolean leading, int expectedCursor, String gesture)
			throws Exception {
		int[] barRowAndY = new int[2];
		Point[] location = new Point[1];
		int[] range = new int[] {Integer.MAX_VALUE, Integer.MIN_VALUE};
		SwingUtilities.invokeAndWait(() -> {
			var projection = fixture.cache.getVisibleNodes().getProjectionIndex();
			for (int row = 0; row < projection.size(); row++) {
				GraphicNode node = projection.nodeAt(row);
				if (node.getNode().getImpl() == fixture.predecessor) {
					barRowAndY[0] = row;
					barRowAndY[1] = (int)Math.round(((GanttUI)gantt.getUI()).getBarY(row)
						+ ((GanttUI) gantt.getUI()).getGanttRenderer().barShapeFor(node).offset() + 1);
					location[0] = gantt.getLocationOnScreen();
					for (int x = 0; x < gantt.getWidth(); x++) {
						GraphZone zone = gantt.getUI().getNodeAt(x, barRowAndY[1]);
						if (zone != null && zone.getObject() instanceof GraphicNode hitNode
								&& hitNode.getNode().getImpl() == fixture.predecessor) {
							range[0] = Math.min(range[0], x);
							range[1] = Math.max(range[1], x);
						}
					}
					return;
				}
			}
			throw new AssertionError("Gantt task is absent from its projection");
		});
		if (range[0] > range[1])
			throw new AssertionError("No rendered Gantt bar hit region for " + gesture);

		int step = leading ? 1 : -1;
		for (int x = leading ? range[0] : range[1]; leading ? x <= range[1] : x >= range[0]; x += step) {
			robot.mouseMove(location[0].x + x, location[0].y + barRowAndY[1]);
			robot.waitForIdle();
			if (cursorTypeAt() == expectedCursor)
				return new Point(location[0].x + x, location[0].y + barRowAndY[1]);
		}
		throw new AssertionError(gesture + " did not expose cursor " + expectedCursor
			+ " in the rendered task hit range " + range[0] + ".." + range[1]);
	}

	private void assertTaskBarHit(Fixture fixture, Point screenPoint) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Point location = gantt.getLocationOnScreen();
			GraphZone hit = gantt.getUI().getNodeAt(screenPoint.x - location.x, screenPoint.y - location.y);
			assertTrue(hit != null && hit.getObject() instanceof GraphicNode hitNode
				&& hitNode.getNode().getImpl() == fixture.predecessor,
				"gesture origin must hit the task's rendered Gantt bar: " + screenPoint);
		});
	}

	private void assertProgressBarHit(Fixture fixture, Point screenPoint) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Point location = gantt.getLocationOnScreen();
			GraphZone hit = gantt.getUI().getNodeAt(screenPoint.x - location.x, screenPoint.y - location.y);
			assertTrue(hit != null && hit.getObject() instanceof GraphicNode hitNode
					&& hitNode.getNode().getImpl() == fixture.predecessor
					&& hit.getZoneId() == GanttUI.PROGRESS_BAR_ZONE_ID,
				"progress gesture origin must hit the task's rendered progress bar: " + screenPoint);
		});
	}

	private void assertResizeCursor(Robot robot, Point screenPoint, int cursorType, String gesture) throws Exception {
		robot.mouseMove(screenPoint.x, screenPoint.y);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> {
			int[] actualCursor = new int[1];
			try {
				SwingUtilities.invokeAndWait(() -> actualCursor[0] = gantt.getCursor().getType());
			} catch (Exception exception) {
				throw new AssertionError("Could not inspect Gantt resize cursor", exception);
			}
			return actualCursor[0] == cursorType;
		}, gesture + " handle did not expose the resize cursor at " + screenPoint
			+ " (expected=" + cursorType + ", actual=" + cursorTypeAt() + ")");
	}

	private int cursorTypeAt() {
		int[] actualCursor = new int[1];
		try {
			SwingUtilities.invokeAndWait(() -> actualCursor[0] = gantt.getCursor().getType());
		} catch (Exception exception) {
			throw new AssertionError("Could not inspect Gantt cursor after resize hit-test", exception);
		}
		return actualCursor[0];
	}

	private Rectangle barBounds(Fixture fixture, NormalTask task) throws Exception {
		Rectangle[] result = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			int rowHeight = gantt.getRowHeight();
			Point location = gantt.getLocationOnScreen();
			for (int y = 0; y < Math.min(gantt.getHeight(), rowHeight * 10) && result[0] == null; y += 2) {
				for (int x = 0; x < gantt.getWidth() && result[0] == null; x += 2) {
					GraphZone zone = gantt.getUI().getNodeAt(x, y);
					if (zone != null && zone.getObject() instanceof GraphicNode node
							&& node.getNode().getImpl() == task) {
						int row = gantt.getModel().getCache().getVisibleNodes().getProjectionIndex().rowForNode(node);
						int barY = (int) Math.round(((GanttUI) gantt.getUI()).getBarY(row)
							+ ((GanttUI) gantt.getUI()).getGanttRenderer().barShapeFor(node).offset() + ((GanttUI) gantt.getUI()).getGanttRenderer().barShapeFor(node).height() / 2.0d);
						int barCenter = (int) Math.round((gantt.getCoord().toX(task.getStart())
							+ gantt.getCoord().toX(task.getEnd())) / 2.0d);
						result[0] = new Rectangle(location.x + barCenter - 4,
							location.y + barY - 4, 8, 8);
					}
				}
			}
			if (result[0] == null)
				throw new AssertionError("no interactive Gantt bar was rendered; cacheSize=" + fixture.cache.getSize()
					+ " gantt=" + gantt.getSize());
		});
		return result[0];
	}

	private void capture(Robot robot) throws Exception {
		capture(robot, "gantt-bar-date-drag.png");
	}

	private void capture(Robot robot, String fileName) throws Exception {
		Rectangle[] bounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			javax.swing.JRootPane rootPane = projectWindow != null && projectWindow.isShowing()
				? projectWindow.getRootPane() : frame.getRootPane();
			bounds[0] = new Rectangle(rootPane.getLocationOnScreen(), rootPane.getSize());
		});
		BufferedImage image = robot.createScreenCapture(bounds[0]);
		Path directory = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"));
		Files.createDirectories(directory);
		javax.imageio.ImageIO.write(image, "png", directory.resolve(fileName).toFile());
	}

	@Test
	void robotBlankTaskInsertionKeepsNameSelectionWithoutAChartBand() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "desktop required");
		var date = DateTime.calendarInstance(2026, java.util.Calendar.JUNE, 8);
		setStandardTime(date, 8);
		Fixture f = createFixture(DependencyType.FS, true, false, date.getTimeInMillis());
		DocumentFrame doc = showRibbonFixture(f, "Task Table and Gantt physical selection colors");
		SwingUtilities.invokeAndWait(() -> placeInUsableArea(projectWindow, 1450, 650));
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(50);
		activateGantt(robot);
		SpreadSheet sheet = readHistoryState(() -> ((GanttView) doc.getActiveTopView()).getSpreadSheet());
		int row = readHistoryState(() -> findTaskRow(sheet, f.predecessor.getName()));
		int other = readHistoryState(() -> findTaskRow(sheet, f.successor.getName()));
		int col = readHistoryState(() -> findColumn(sheet, "Field.name"));
		clickCell(robot, sheet, row, col);
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> sheet.isCellSelected(row, col) && !sheet.isEditing()), "physical cell selection");
		int duration = readHistoryState(() -> findColumn(sheet, "Field.duration"));
		logInsertFocusPixels(robot, sheet, row, col, duration, "01-existing-selected");
		clickCell(robot, sheet, other, col);
		qaPress(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> onEdtValue(sheet::isEditing), "last task must edit before the real Enter");
		robot.keyPress(KeyEvent.VK_CONTROL); qaPress(robot,KeyEvent.VK_A); robot.keyRelease(KeyEvent.VK_CONTROL);
		for (int key : new int[] {68,79,67,85,77,69,78,84,65,84,73,79,78}) qaPress(robot,key);
		qaPress(robot,KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> !sheet.isEditing()
			&& f.successor.getName().equalsIgnoreCase("documentation")), "actual Enter must store Documentation");
		logInsertFocusPixels(robot, sheet, other + 1, col, duration, "02-after-Enter-no-click");
		int blank = other + 1;
		assertTrue(readHistoryState(() -> blank < sheet.getRowCount()), "first insert row must be physically present");
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> sheet.isCellSelected(blank,col)
			&& sheet.getSelectedColumnCount() == 1), "Enter must select the first insert Name cell without a click");
		qaPress(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> onEdtValue(sheet::isEditing), "empty Name cell must edit");
		for (int key : new int[] {78,69,87,84,65,83,75}) qaPress(robot,key);
		qaPress(robot,KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> !sheet.isEditing() && f.project.getTaskList().stream()
			.anyMatch(task -> task.getName().equalsIgnoreCase("newtask"))), "editing placeholder must create actual task");
		logInsertFocusPixels(robot, sheet, blank, col, duration, "04-new-task-after-Enter");
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> sheet.isCellSelected(blank + 1,col)
			&& sheet.getSelectedColumnCount() == 1), "committing the inserted task must advance to the next blank Name");
		logInsertFocusPixels(robot, sheet, blank + 1, col, duration, "05-next-empty-no-click");
		clickCell(robot,sheet,blank + 1,col);
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> sheet.isRowSelected(blank + 1)
			&& sheet.getSelectedColumnCount() == sheet.getColumnCount()), "mouse selects the full table row even for a placeholder");
		logInsertFocusPixels(robot, sheet, blank + 1, col, duration, "05b-next-empty-mouse");
		clickCell(robot,sheet,blank,col);
		logInsertFocusPixels(robot, sheet, blank, col, duration, "06-new-task-selected");
		Point chart = physicalChartProbe(sheet,blank,col);
		robot.mouseMove(chart.x,chart.y);
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.await(() -> onEdtValue(() -> gantt.isFocusOwner() && sheet.isRowSelected(blank)),
			"chart focus should preserve selected real task");
		logInsertFocusPixels(robot, sheet, blank, col, duration, "07-chart-focused-real-task");
	}

	private void qaPress(Robot robot,int key) {
		robot.keyPress(key);robot.keyRelease(key);robot.waitForIdle();
	}

	private void logInsertFocusPixels(Robot robot, SpreadSheet sheet, int row, int col, int next, String stage) throws Exception {
		robot.waitForIdle();
		assertTrue(readHistoryState(() -> row >= 0 && row < sheet.getRowCount()), "screen row must exist " + row);
		Point a = physicalSheetProbe(sheet,row,col), c = physicalChartProbe(sheet,row,col);
		// Duration text is right-aligned ("3 days" in English). Use its blank leading inset.
		Point b = readHistoryState(() -> {
			Rectangle r = sheet.getCellRect(row,next,false);
			assertTrue(r.width > 16, "Duration needs space for a blank leading probe");
			Point p = sheet.getLocationOnScreen();
			p.translate(r.x + 8, r.y + r.height / 2);
			return p;
		});
		Point header = readHistoryState(() -> {
			var container = (javax.swing.JScrollPane) SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane.class,sheet);
			var vp = container == null ? null : container.getRowHeader();
			if (vp == null || !vp.isShowing()) return null;
			Point p=vp.getLocationOnScreen(); return new Point(p.x+3,a.y);
		});
		var cache = readHistoryState(() -> gantt.getModel().getCache().getVisibleNodes().getProjectionIndex());
		String node = readHistoryState(() -> row < cache.size()
			? String.valueOf(cache.nodeAt(row).getNode().getImpl()) : "outside projection");
		System.out.println("INSERT-PIXELS " + stage + " name=" + robot.getPixelColor(a.x,a.y)
			+ " duration=" + robot.getPixelColor(b.x,b.y) + " chart=" + robot.getPixelColor(c.x,c.y)
			+ " rowHeader=" + (header == null ? "unavailable" : robot.getPixelColor(header.x,header.y))
			+ " points=" + a + "/" + b + "/" + c + "/" + header + " row=" + row + " projection=" + node
			+ " selection=" + readHistoryState(() -> java.util.Arrays.toString(sheet.getSelectedRows()) + "/"
				+ java.util.Arrays.toString(sheet.getSelectedColumns()) + " leadCol=" + sheet.getColumnModel().getSelectionModel().getLeadSelectionIndex()));
		capture(robot,"insert-" + stage + ".png");
		var highlight = com.microproject.ui.util.FlatUiSupport.spreadsheetRangeSelectionBackground();
		var name = robot.getPixelColor(a.x,a.y);
		var duration = robot.getPixelColor(b.x,b.y);
		var chart = robot.getPixelColor(c.x,c.y);
		if (stage.equals("04-new-task-after-Enter")) {
			assertFalse(highlight.equals(name), "Enter must advance beyond the newly committed task");
			assertFalse(highlight.equals(chart), "the no-longer-selected task must lose its band");
			assertFalse(chartBackgroundHistogram(robot, c).containsKey(highlight.getRGB()),
				"the no-longer-selected task must lose its visible band across the probe");
			return;
		}
		assertEquals(highlight, name, "left Name selection must remain visible");
		if (stage.equals("02-after-Enter-no-click") || stage.equals("05-next-empty-no-click")
				|| stage.equals("05b-next-empty-mouse")) {
			boolean mouse = stage.equals("05b-next-empty-mouse");
			assertTrue(readHistoryState(() -> cache.nodeAt(row).isVoid() && sheet.isCellSelected(row,col)
				&& sheet.getSelectedColumnCount() == (mouse ? sheet.getColumnCount() : 1)),
				"keyboard should select Name only; mouse should select the full empty table row: " + stage);
			assertEquals(mouse, highlight.equals(duration), "only mouse row selection also highlights Duration: " + stage);
			assertTrue(readHistoryState(() -> row > 0 && !cache.nodeAt(row - 1).isVoid()
				&& !sheet.isRowSelected(row - 1)), "calendar background control must be an unselected real task");
			Point control = physicalChartProbe(sheet,row - 1,col);
			assertEquals(control.x, c.x, "calendar texture probes must cover the same date columns");
			var expectedColors = chartBackgroundHistogram(robot, control);
			var actualColors = chartBackgroundHistogram(robot, c);
			System.out.println("INSERT-HISTOGRAM " + stage + " real-control=" + expectedColors + " blank=" + actualColors);
			assertFalse(expectedColors.containsKey(highlight.getRGB()), "real unselected control must have no band");
			assertFalse(actualColors.containsKey(highlight.getRGB()), "blank insert must not paint a calendar selection band");
			assertEquals(expectedColors, actualColors,
				"blank insert and unselected real task must retain the same-date calendar background colors");
		} else {
			assertTrue(readHistoryState(() -> !cache.nodeAt(row).isVoid() && sheet.isRowSelected(row)),
				"the selected row must contain a real task");
			assertEquals(highlight, duration, "real-task selection still spans the task table row");
			assertEquals(highlight, chart, "real-task selection still spans the calendar row");
			assertTrue(chartBackgroundHistogram(robot, c).getOrDefault(highlight.getRGB(), 0) >= 32,
				"real-task selection must visibly fill most of the same calendar probe, not just one pixel");
		}

	}

	/** The nonworking-day DOT_LINE texture repeats every four pixels in both axes. An 8-by-8
	 * interior patch covers complete repeats regardless of row parity (a single pixel does not). */
	private java.util.Map<Integer, Integer> chartBackgroundHistogram(Robot robot, Point center) throws Exception {
		Rectangle sample = new Rectangle(center.x - 4, center.y - 4, 8, 8);
		javax.swing.JViewport viewport = readHistoryState(() -> (javax.swing.JViewport)
			SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, gantt));
		assertTrue(viewportScreenBounds(viewport).contains(sample), "calendar probe patch must be inside live viewport");
		assertTrue(readHistoryState(gantt::getRowHeight) > 8, "calendar probe patch must fit within a row");
		BufferedImage image = robot.createScreenCapture(sample);
		java.util.Map<Integer, Integer> histogram = new java.util.TreeMap<>();
		for (int y = 0; y < image.getHeight(); y++)
			for (int x = 0; x < image.getWidth(); x++)
				histogram.merge(image.getRGB(x, y), 1, Integer::sum);
		return histogram;
	}

	private Point physicalSheetProbe(SpreadSheet sheet, int row, int col) throws Exception {
		return readHistoryState(() -> {
			Rectangle r = sheet.getCellRect(row, col, false);
			Point p = sheet.getLocationOnScreen();
			p.translate(r.x + r.width - 10, r.y + r.height / 2);
			return p;
		});
	}

	private Point physicalChartProbe(SpreadSheet sheet, int row, int col) throws Exception {
		Point table = physicalSheetProbe(sheet, row, col);
		javax.swing.JViewport vp = readHistoryState(() -> (javax.swing.JViewport)
			SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, gantt));
		Rectangle r = viewportScreenBounds(vp);
		Point p = new Point(r.x + r.width - 26, table.y);
		assertTrue(r.contains(p), "chart sample must be physically inside viewport " + r + " " + p);
		return p;
	}

	private Fixture createFixture(int dependencyType) throws Exception {
		return createFixture(dependencyType, true);
	}

	private Fixture createFixture(int dependencyType, boolean includeDependency) throws Exception {
		return createFixture(dependencyType, includeDependency, false);
	}

	private Fixture createFixture(int dependencyType, boolean includeDependency, boolean assignPredecessor)
			throws Exception {
		return createFixture(dependencyType, includeDependency, assignPredecessor, null);
	}

	private Fixture createFixture(int dependencyType, boolean includeDependency, boolean assignPredecessor,
			Long projectStart) throws Exception {
		return createFixture(dependencyType, includeDependency, assignPredecessor, projectStart, projectStart);
	}

	private Fixture createFixture(int dependencyType, boolean includeDependency, boolean assignPredecessor,
			Long projectStart, Long predecessorStartOverride) throws Exception {
		return createFixture(dependencyType, includeDependency, assignPredecessor, projectStart,
			predecessorStartOverride, false);
	}

	private Fixture createFixture(int dependencyType, boolean includeDependency, boolean assignPredecessor,
			Long projectStart, Long predecessorStartOverride, boolean includeChain) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("gui-gantt-date-drag", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		if (projectStart != null) {
			project.setStart(projectStart);
			project.setStartConstraint(projectStart);
		}
		NormalTask predecessor = task(project, "Drag predecessor", 3L);
		NormalTask successor = task(project, "Drag successor", 1L);
		NormalTask dependent = includeChain ? task(project, "Drag dependent C", 1L) : null;
		NormalTask summary = includeChain ? task(project, "Summary P", 0L) : null;
		if (includeChain) {
			var taskModel = project.getTaskModel();
			var summaryNode = taskModel.search(summary);
			assertTrue(taskModel.relocate(List.of(taskModel.search(dependent)), summaryNode, 0,
				com.microproject.node.model.NodeModel.SILENT), "C must be placed under summary P in the task hierarchy");
			dependent.setWbsParent(summary);
			summary.setWbsChildrenNodes(taskModel.getHierarchy().getChildren(summaryNode));
		}
		long predecessorStart = predecessorStartOverride != null ? predecessorStartOverride
			: DateTime.calendarInstance(2026, java.util.Calendar.JUNE, 8).getTimeInMillis();
		predecessor.getCurrentSchedule().setStart(predecessorStart);
		if (predecessorStartOverride != null) predecessor.setScheduleConstraint(
			com.microproject.schedule.ConstraintType.Kind.SNET, predecessorStart);
		predecessor.setDuration(3L * com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		if (assignPredecessor) {
			var resource = project.getResourcePool().newResourceInstance();
			AssignmentService.getInstance().newAssignment(predecessor, resource, 1.0D, 0L, this);
		}
		Dependency dependency = includeDependency
			? DependencyService.getInstance().newDependency(predecessor, successor, dependencyType, 0L, project) : null;
		Dependency childDependency = includeChain
			? DependencyService.getInstance().newDependency(successor, dependent, DependencyType.FS, 0L, project) : null;
		project.recalculate();
		final Fixture[] result = new Fixture[1];
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = new SpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "gui-gantt-date-drag", null);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory, "Spreadsheet.Task.entry", true);
			gantt = new Gantt(project, "Gantt");
			gantt.setCache(cache);
			gantt.setCoord(new CoordinatesConverter(project));
			gantt.setBarStyles((BarStyles) Dictionary.get(BarStyles.category, "standard"));
			gantt.updateSize();
			result[0] = new Fixture(project, predecessor, successor, dependency, cache, projectStart != null,
				sheet, dependent, summary, childDependency);
		});
		return result[0];
	}

	private static NormalTask task(Project project, String name, long days) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(days * com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		return task;
	}

	private static byte[] projectXmlEntry(byte[] mpo) throws Exception {
		try (java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(new ByteArrayInputStream(mpo))) {
			java.util.zip.ZipEntry entry;
			while ((entry = zip.getNextEntry()) != null) {
				if ("content.xml".equals(entry.getName())) return zip.readAllBytes();
			}
		}
		throw new AssertionError("MPO snapshot is missing its MSPDI project entry");
	}

	private void assertIntervalsMatchAtRenderedResolution(Fixture fixture, List<String> expected,
			List<String> actual, String message) throws Exception {
		assertEquals(expected.size(), actual.size(), message + " interval count");
		for (int index = 0; index < expected.size(); index++) {
			String[] expectedBounds = expected.get(index).split(":");
			String[] actualBounds = actual.get(index).split(":");
			for (int bound = 0; bound < 2; bound++) {
				long expectedDate = Long.parseLong(expectedBounds[bound]);
				long actualDate = Long.parseLong(actualBounds[bound]);
				int expectedPixel = screenPointForTaskDate(fixture, expectedDate).x;
				int actualPixel = screenPointForTaskDate(fixture, actualDate).x;
				assertTrue(Math.abs(expectedPixel - actualPixel) <= 1,
					message + " interval=" + index + " bound=" + bound + " expected=" + expectedDate
						+ " actual=" + actualDate + " expectedPixel=" + expectedPixel + " actualPixel=" + actualPixel);
			}
		}
	}

	private record Fixture(Project project, NormalTask predecessor, NormalTask successor, Dependency dependency,
		NodeModelCache cache, boolean fridayFsFixture, SpreadSheet sheet, NormalTask dependent,
		NormalTask summary, Dependency childDependency) { }
}

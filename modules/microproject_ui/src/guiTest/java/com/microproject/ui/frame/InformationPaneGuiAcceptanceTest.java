/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.function.Supplier;

import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicSplitPaneUI;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.workspace.SavableToWorkspace;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.dialog.TaskInformationDialog;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.undo.DataFactoryUndoController;

/** Issue #1259: the information pane beside other documents, in a small window, and beside the older editors. */
class InformationPaneGuiAcceptanceTest {
	private static final String TASK = "Selected task";

	@Test
	void clickingAnotherDocumentAsksAboutTheUnappliedName() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		var undo = new DataFactoryUndoController();
		var otherUndo = new DataFactoryUndoController();
		Project project = project("Pane document", undo);
		Project other = project("Other document", otherUndo);
		NormalTask task = firstTask(project);
		try (GuiProjectWindow window = GuiProjectWindow.open(project)) {
			Robot robot = window.robot();
			GraphicManager manager = window.manager();
			DocumentFrame first = onEdt(manager::getCurrentFrame);
			DocumentFrame second = onEdt(() -> manager.addProjectFrame(other));
			GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame() == second
				&& second.isShowing() && second.getTopSpreadSheet() != null), "the second document did not open");
			Window secondWindow = onEdt(() -> SwingUtilities.getWindowAncestor(second));
			assertNotSame(window.window(), secondWindow, "each document needs its own window");
			placeSideBySide(secondWindow, window.window());
			window.activate();
			awaitCurrent(manager, first, "the first document did not become active");
			selectTask(robot, first, project, task);
			markClean(project, undo);
			markClean(other, otherUndo);
			JTextField input = openPane(robot, first);

			// Cancel: the draft and its document stay in front.
			type(robot, input, KeyEvent.VK_X);
			String draft = onEdt(input::getText);
			click(robot, otherTaskCell(second, other, window.window()));
			JDialog prompt = awaitPrompt("clicking the other document must ask about the name");
			assertSame(first, onEdt(manager::getCurrentFrame), "the other document must not become current before the answer");
			press(robot, KeyEvent.VK_ESCAPE);
			awaitClosed(prompt);
			awaitBackInDraft(robot, manager, first, window.window(), input);
			assertEquals(draft, onEdt(input::getText), "cancel must keep the draft");
			assertEquals(TASK, onEdt(task::getName), "cancel must not rename the task");
			assertUntouched(project, undo, "cancel");

			// Discard: the other document opens and the task keeps its name.
			click(robot, otherTaskCell(second, other, window.window()));
			answer(robot, awaitPrompt("the second switch must ask again"), "discard");
			awaitCurrent(manager, second, "discard must open the other document");
			GuiAcceptanceSupport.await(() -> onEdt(secondWindow::isActive), "discard must bring the other window forward");
			assertFalse(onEdt(first::hasInformationDraft), "discard must drop the draft");
			assertEquals(TASK, onEdt(task::getName), "discard must not rename the task");
			assertUntouched(project, undo, "discard");

			// Apply: only the first document changes, and only it can undo the change.
			window.activate();
			awaitCurrent(manager, first, "the first document did not become active again");
			assertNull(onEdt(() -> dialog(InformationPane.text("title"))), "nothing is pending any more");
			GuiAcceptanceSupport.await(() -> onEdt(() -> TASK.equals(input.getText())), "the pane must show the task again");
			type(robot, input, KeyEvent.VK_Y);
			String applied = onEdt(input::getText);
			click(robot, otherTaskCell(second, other, window.window()));
			answer(robot, awaitPrompt("the third switch must ask again"), "apply");
			awaitCurrent(manager, second, "apply must open the other document");
			assertEquals(applied, onEdt(task::getName), "apply must rename the task it was typed for");
			assertEquals(TASK, onEdt(firstTask(other)::getName), "the other document must keep its own name");
			assertTrue(onEdt(undo::canUndo));
			assertUntouched(other, otherUndo, "apply in the first document");
			window.activate();
			awaitCurrent(manager, first, "the first document did not become active for Undo");
			selectTask(robot, first, project, task);
			control(robot, KeyEvent.VK_Z);
			GuiAcceptanceSupport.await(() -> onEdt(() -> TASK.equals(task.getName()) && TASK.equals(input.getText())),
				"one Undo must restore the name in the task and in the pane");
			assertFalse(onEdt(undo::canUndo), "the rename must be one step");
		}
	}

	@Test
	void aDraftInTheSecondWindowSurvivesMinimizingAndARefusedName() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		var undo = new DataFactoryUndoController();
		Project other = project("Other document", new DataFactoryUndoController());
		Project project = project("Pane document", undo);
		NormalTask task = firstTask(project);
		try (GuiProjectWindow window = GuiProjectWindow.open(other)) {
			Robot robot = window.robot();
			GraphicManager manager = window.manager();
			DocumentFrame first = onEdt(manager::getCurrentFrame);
			DocumentFrame second = onEdt(() -> manager.addProjectFrame(project));
			GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame() == second
				&& second.isShowing() && second.getTopSpreadSheet() != null), "the second document did not open");
			var secondWindow = (java.awt.Frame) onEdt(() -> SwingUtilities.getWindowAncestor(second));
			placeSideBySide(window.window(), secondWindow);
			GuiAcceptanceSupport.await(() -> onEdt(secondWindow::isActive), "the second window did not become active");
			selectTask(robot, second, project, task);
			markClean(project, undo);
			JTextField input = openPane(robot, second);
			type(robot, input, KeyEvent.VK_X);
			String draft = onEdt(input::getText);

			// Minimizing the window hands the desktop focus to the other document. Cancel brings the window back.
			onEdt(() -> {
				secondWindow.setExtendedState(java.awt.Frame.ICONIFIED);
				return null;
			});
			GuiAcceptanceSupport.await(() -> onEdt(() -> (secondWindow.getExtendedState() & java.awt.Frame.ICONIFIED) != 0),
				"the window with the draft did not minimize");
			robot.delay(500);
			if (onEdt(() -> dialog(InformationPane.text("title"))) == null) window.activate();
			JDialog prompt = awaitPrompt("the other document must ask about the name");
			press(robot, KeyEvent.VK_ESCAPE);
			awaitClosed(prompt);
			awaitBackInDraft(robot, manager, second, secondWindow, input);
			assertEquals(0, onEdt(secondWindow::getExtendedState) & java.awt.Frame.ICONIFIED, "cancel must restore the window");
			assertEquals(draft, onEdt(input::getText));

			// Apply with an empty name is refused; the draft and its window stay in front.
			click(robot, screenBounds(input));
			control(robot, KeyEvent.VK_A);
			press(robot, KeyEvent.VK_DELETE);
			GuiAcceptanceSupport.await(() -> onEdt(() -> input.getText().isEmpty()), "the name was not emptied");
			click(robot, otherTaskCell(first, other, secondWindow));
			answer(robot, awaitPrompt("the switch must ask about the empty name"), "apply");
			JDialog refused = awaitPrompt("an empty name must be refused");
			press(robot, KeyEvent.VK_ESCAPE);
			awaitClosed(refused);
			awaitBackInDraft(robot, manager, second, secondWindow, input);
			assertEquals("", onEdt(input::getText), "a refused name must stay for correction");
			assertEquals(TASK, onEdt(task::getName));
			assertUntouched(project, undo, "a refused name");
			click(robot, screenBounds(button(second, "discard")));
			GuiAcceptanceSupport.await(() -> onEdt(() -> TASK.equals(input.getText())), "Discard must show the current name");
		}
	}

	@Test
	void theSmallestWindowKeepsEveryControlWithinReach() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		var undo = new DataFactoryUndoController();
		Project project = project("Small window", undo);
		NormalTask task = firstTask(project);
		try (GuiProjectWindow window = GuiProjectWindow.open(project)) {
			Robot robot = window.robot();
			DocumentFrame frame = onEdt(window.manager()::getCurrentFrame);
			onEdt(() -> {
				window.window().setSize(MainRibbonFrame.MINIMUM_SIZE);
				window.window().setLocation(40, 40);
				return null;
			});
			window.activate();
			selectTask(robot, frame, project, task);
			markClean(project, undo);
			JTextField input = openPane(robot, frame);
			var viewport = (JViewport) onEdt(() -> SwingUtilities.getAncestorOfClass(JViewport.class, input));
			assertUsable(input, "the name");
			assertTrue(onEdt(() -> frame.getTopSpreadSheet().getVisibleRect().width) > 0, "the table must stay visible");

			// Drag the divider both ways; a change of width is not a change of the document.
			var split = (JSplitPane) onEdt(() -> frame.getMainView().getParent());
			int before = onEdt(viewport::getWidth);
			dragDivider(robot, split, -60);
			GuiAcceptanceSupport.await(() -> onEdt(viewport::getWidth) > before, "dragging left must widen the pane");
			int wide = onEdt(viewport::getWidth);
			dragDivider(robot, split, 400);
			GuiAcceptanceSupport.await(() -> onEdt(viewport::getWidth) < wide, "dragging right must narrow the pane");
			assertUsable(input, "the name in the narrowest pane");
			assertEquals(0, onEdt(() -> viewport.getViewPosition().x));
			assertTrue(onEdt(() -> viewport.getView().getWidth() <= viewport.getWidth()),
				"the narrowest pane must not hide the right side of its controls");
			assertWholeCaptions(frame);
			assertUntouched(project, undo, "resizing");

			// At the narrowest width the whole edit still works with the mouse.
			type(robot, input, KeyEvent.VK_X);
			String draft = onEdt(input::getText);
			click(robot, scrollTo(robot, viewport, button(frame, "apply")));
			GuiAcceptanceSupport.await(() -> onEdt(() -> draft.equals(task.getName())), "Apply must work at the narrowest width");
			click(robot, scrollTo(robot, viewport, button(frame, "close")));
			GuiAcceptanceSupport.await(() -> onEdt(() -> !input.isShowing()), "Close must hide the pane");
			assertSame(frame.getMainView(), onEdt(() -> ((JSplitPane) frame.getMainView().getParent()).getRightComponent()),
				"the document must get the whole width back");
		}
	}

	@Test
	void openingBesideTheTaskInspectorLeavesRoomForThePane() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		var undo = new DataFactoryUndoController();
		Project project = project("Pane beside the inspector", undo);
		NormalTask task = firstTask(project);
		try (GuiProjectWindow window = GuiProjectWindow.open(project)) {
			Robot robot = window.robot();
			DocumentFrame frame = onEdt(window.manager()::getCurrentFrame);
			onEdt(() -> {
				window.window().setSize(MainRibbonFrame.MINIMUM_SIZE);
				window.window().setLocation(40, 40);
				return null;
			});
			window.activate();
			selectTask(robot, frame, project, task);
			onEdt(() -> {
				frame.showTaskInspector(true);
				return null;
			});
			GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getTaskInspectorPanel().isShowing()), "the inspector did not open");
			var host = frame.getTaskInspectorSplit();
			int opened = onEdt(host::getDividerLocation);
			dragDivider(robot, host, -60);
			GuiAcceptanceSupport.await(() -> onEdt(host::getDividerLocation) < opened, "dragging must narrow the inspector");
			int inspector = onEdt(host::getDividerLocation);
			JTextField input = openPane(robot, frame);
			assertUsable(input, "the name beside the inspector");
			assertWholeCaptions(frame);
			var viewport = (JViewport) onEdt(() -> SwingUtilities.getAncestorOfClass(JViewport.class, input));
			assertEquals(inspector, onEdt(host::getDividerLocation), "opening the pane must not move the inspector");

			// In a wide window the user can give the pane more than half of the room; it comes back with that width.
			onEdt(() -> {
				window.window().setBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
				return null;
			});
			var split = (JSplitPane) onEdt(() -> frame.getMainView().getParent());
			settled(() -> onScreen(split, new Rectangle(split.getSize())), "the wide window did not settle");
			int first = onEdt(viewport::getWidth);
			dragDivider(robot, split, -(onEdt(split::getWidth) / 2 + 20 - first));
			GuiAcceptanceSupport.await(() -> onEdt(viewport::getWidth) > first, "dragging must widen the pane");
			assertTrue(onEdt(() -> viewport.getWidth() * 2 > split.getWidth()));
			int width = onEdt(viewport::getWidth);
			click(robot, scrollTo(robot, viewport, button(frame, "close")));
			GuiAcceptanceSupport.await(() -> onEdt(() -> !input.isShowing()), "Close must hide the pane");
			JTextField reopened = openPane(robot, frame);
			assertUsable(reopened, "the name in the reopened pane");
			assertEquals(width, onEdt(() -> SwingUtilities.getAncestorOfClass(JViewport.class, reopened).getWidth()),
				"closing and opening must keep the width");
			assertEquals(inspector, onEdt(host::getDividerLocation), "closing the pane must not move the inspector");
		}
	}

	@Test
	void theDialogAndTheLowerFormKeepWorkingBesideThePane() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		var undo = new DataFactoryUndoController();
		Project project = project("Dialog and form", undo);
		NormalTask task = firstTask(project);
		try (GuiProjectWindow window = GuiProjectWindow.open(project)) {
			window.activate();
			Robot robot = window.robot();
			var form = TaskFormFormatGuiAcceptanceTest.openTaskForm(window, project, task, undo);
			DocumentFrame frame = onEdt(window.manager()::getCurrentFrame);
			JTextField input = openPane(robot, frame);
			var formName = (JTextField) onEdt(() -> TaskFormFormatGuiAcceptanceTest.findField(form, "Field.name"));
			assertSame(form, onEdt(frame::getActiveBottomView), "the pane must not replace the lower form");
			assertTrue(onEdt(formName::isShowing));

			// Double-click still opens the dialog; its change reaches the pane and the form.
			JDialog dialog = openTaskInformation(robot, frame, project, task);
			renameIn(robot, dialog, TASK, KeyEvent.VK_D);
			String renamed = onEdt(task::getName);
			assertNotEquals(TASK, renamed);
			GuiAcceptanceSupport.await(() -> onEdt(() -> renamed.equals(input.getText()) && renamed.equals(formName.getText())),
				"the pane and the form must show the name set in the dialog");

			// A name that the dialog changed meanwhile is not overwritten by an older draft.
			type(robot, input, KeyEvent.VK_X);
			String draft = onEdt(input::getText);
			dialog = openTaskInformation(robot, frame, project, task);
			renameIn(robot, dialog, renamed, KeyEvent.VK_E);
			String latest = onEdt(task::getName);
			assertNotEquals(renamed, latest);
			assertEquals(draft, onEdt(input::getText), "the dialog must not drop the draft of the pane");
			click(robot, screenBounds(button(frame, "apply")));
			JDialog refused = awaitPrompt("applying an outdated draft must be refused");
			assertEquals(latest, onEdt(task::getName), "an outdated draft must not overwrite the newer name");
			press(robot, KeyEvent.VK_ESCAPE);
			awaitClosed(refused);
			assertEquals(draft, onEdt(input::getText), "a refused draft must stay");
			click(robot, screenBounds(button(frame, "discard")));
			GuiAcceptanceSupport.await(() -> onEdt(() -> latest.equals(input.getText())), "Discard must show the current name");

			// The pane's own change reaches the lower form.
			type(robot, input, KeyEvent.VK_Y);
			String applied = onEdt(input::getText);
			press(robot, KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> onEdt(() -> applied.equals(task.getName()) && applied.equals(formName.getText())),
				"Enter in the pane must rename the task and refresh the form");
			assertSame(form, onEdt(frame::getActiveBottomView), "the lower form must still be open");
		}
	}

	@Test
	void rebuildingTheDocumentScreenKeepsThePaneAndItsWidth() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		var undo = new DataFactoryUndoController();
		Project project = project("Rebuilt screen", undo);
		NormalTask task = firstTask(project);
		try (GuiProjectWindow window = GuiProjectWindow.open(project)) {
			window.activate();
			Robot robot = window.robot();
			DocumentFrame frame = onEdt(window.manager()::getCurrentFrame);
			selectTask(robot, frame, project, task);
			JTextField input = openPane(robot, frame);
			var split = (JSplitPane) onEdt(() -> frame.getMainView().getParent());
			settled(() -> onScreen(split, new Rectangle(split.getSize())), "the pane did not settle");
			int opened = onEdt(() -> split.getRightComponent().getWidth());
			dragDivider(robot, split, -80);
			GuiAcceptanceSupport.await(() -> onEdt(() -> split.getRightComponent().getWidth()) > opened,
				"dragging must widen the pane");
			int width = onEdt(() -> split.getRightComponent().getWidth());

			// What a collaboration restore does: the screen is built again while the pane is open.
			onEdt(() -> {
				frame.restoreWorkspace(frame.createWorkspace(SavableToWorkspace.VIEW), SavableToWorkspace.VIEW);
				return null;
			});
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "screen rebuilt");
			var rebuilt = (JSplitPane) onEdt(() -> frame.getMainView().getParent());
			assertNotSame(split, rebuilt, "the screen must have been built again");
			settled(() -> onScreen(rebuilt, new Rectangle(rebuilt.getSize())), "the rebuilt screen did not settle");
			assertEquals(width, onEdt(() -> rebuilt.getRightComponent().getWidth()), "the pane must keep its width");
			assertTrue(onEdt(() -> frame.getTopSpreadSheet().getVisibleRect().width > 0), "the task table must be visible");
			assertTrue(onEdt(input::isShowing), "the pane must stay open");
		}
	}

	/** The left edge of one document stays visible beside the document with the pane. */
	private static void placeSideBySide(Window left, Window withPane) {
		Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
		int strip = Math.min(280, screen.width / 4);
		onEdt(() -> {
			left.setBounds(screen.x, screen.y, screen.width - strip, screen.height);
			withPane.setBounds(screen.x + strip, screen.y, screen.width - strip, screen.height);
			return null;
		});
	}

	private static void awaitBackInDraft(Robot robot, GraphicManager manager, DocumentFrame frame, Window window,
			JTextField input) throws Exception {
		awaitCurrent(manager, frame, "the document with the draft must stay current");
		GuiAcceptanceSupport.await(() -> onEdt(window::isActive), "the window with the draft must come back");
		GuiAcceptanceSupport.await(() -> onEdt(input::isFocusOwner), "the keyboard must return to the draft");
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "back in the draft");
		assertNull(onEdt(() -> dialog(InformationPane.text("title"))), "one switch must ask only once");
	}

	private static Project project(String name, DataFactoryUndoController undo) {
		var pool = ResourcePool.createRourcePool(name, undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setLocal(true);
		project.setName(name);
		project.initialize(false, false);
		((NormalTask) project.createLocalTaskNode(null).getImpl()).setName(TASK);
		((NormalTask) project.createLocalTaskNode(null).getImpl()).setName("Another task");
		project.recalculate();
		return project;
	}

	private static NormalTask firstTask(Project project) {
		return (NormalTask) project.getTaskOutlineIterator().next();
	}

	private static void markClean(Project project, DataFactoryUndoController undo) {
		onEdt(() -> {
			undo.discardAllEdits();
			project.setDirty(false);
			project.setGroupDirty(false);
			return null;
		});
	}

	private static void assertUntouched(Project project, DataFactoryUndoController undo, String after) {
		assertFalse(onEdt(undo::canUndo), after + " must not add an Undo step");
		assertFalse(onEdt(project::needsSaving), after + " must not make the document unsaved");
	}

	private static void selectTask(Robot robot, DocumentFrame frame, Project project, NormalTask task) throws Exception {
		click(robot, taskCell(frame, project, task));
		GuiAcceptanceSupport.await(() -> onEdt(() -> {
			var node = frame.getTopSpreadSheet().singleSelectedNode();
			return node != null && node.getImpl() == task;
		}), "the click did not select the task");
	}

	/** The task's cell once the window stopped moving it: a new window lays itself out in several steps. */
	private static Rectangle taskCell(DocumentFrame frame, Project project, NormalTask task) throws Exception {
		return settled(() -> {
			SpreadSheet sheet = frame.getTopSpreadSheet();
			int row = sheet.taskNodeToViewRow(project.getTaskModel().search(task));
			return row < 0 ? new Rectangle() : onScreen(sheet, sheet.getCellRect(row, 1, true));
		}, "the task cell did not settle");
	}

	/** The part of the other document's first row that the document in front leaves uncovered. */
	private static Rectangle otherTaskCell(DocumentFrame frame, Project project, Window inFront) throws Exception {
		Rectangle cell = taskCell(frame, project, firstTask(project));
		Rectangle part = new Rectangle(cell.x + Math.min(30, cell.width / 4), cell.y, 4, cell.height);
		assertFalse(onEdt(inFront::getBounds).intersects(part), "the other document's task is covered: " + part);
		return part;
	}

	private static JTextField openPane(Robot robot, DocumentFrame frame) throws Exception {
		JButton toggle = (JButton) named(frame, "informationPane.toggle");
		assertUsable(toggle, "the information pane button");
		click(robot, screenBounds(toggle));
		GuiAcceptanceSupport.await(() -> onEdt(() -> named(frame, "informationPane.name") instanceof JTextField field
			&& field.isShowing() && TASK.equals(field.getText())), "the pane did not show the selected task");
		return (JTextField) named(frame, "informationPane.name");
	}

	private static JButton button(DocumentFrame frame, String key) {
		return (JButton) named(frame, "informationPane." + key);
	}

	private static void assertWholeCaptions(DocumentFrame frame) {
		for (String key : new String[] { "apply", "discard", "close" }) {
			JButton button = button(frame, key);
			assertTrue(onEdt(() -> button.getWidth() >= button.getPreferredSize().width),
				"the pane must show the whole caption: " + button.getText());
		}
	}

	private static Component named(DocumentFrame frame, String name) {
		return onEdt(() -> UiComponentWalker.flatten(frame).stream().filter(c -> name.equals(c.getName())).findFirst().orElse(null));
	}

	/** At least half of the control can be seen and is really on top there. */
	private static void assertUsable(Component control, String what) throws Exception {
		Rectangle seen = settled(() -> onScreen((javax.swing.JComponent) control, new Rectangle(control.getSize())),
			what + " is not visible");
		assertTrue(seen.width * 2 >= control.getWidth() && seen.height * 2 >= control.getHeight(),
			what + " is mostly hidden: " + seen + " of " + control.getSize());
		assertTrue(seen.width >= 40, what + " is too narrow to use: " + seen);
		Component hit = onEdt(() -> {
			Window window = SwingUtilities.getWindowAncestor(control);
			Point point = new Point((int) seen.getCenterX(), (int) seen.getCenterY());
			SwingUtilities.convertPointFromScreen(point, window);
			return SwingUtilities.getDeepestComponentAt(window, point.x, point.y);
		});
		assertSame(control, hit, what + " is covered at " + seen);
	}

	/** Turns the wheel over the pane until the control shows, as a user would, and returns its place. */
	private static Rectangle scrollTo(Robot robot, JViewport viewport, JButton control) throws Exception {
		Rectangle pane = screenBounds(viewport);
		robot.mouseMove(pane.x + pane.width / 2, pane.y + pane.height / 2);
		for (int turn = 0; turn < 40 && onEdt(() -> control.getVisibleRect().height < control.getHeight()); turn++) {
			robot.mouseWheel(1);
			robot.waitForIdle();
		}
		assertUsable(control, control.getText());
		return onEdt(() -> onScreen(control, new Rectangle(control.getSize())));
	}

	private static void dragDivider(Robot robot, JSplitPane split, int distance) throws Exception {
		Rectangle line = screenBounds(onEdt(() -> ((BasicSplitPaneUI) split.getUI()).getDivider()));
		int y = line.y + line.height / 3;
		int x = line.x + line.width / 2;
		robot.mouseMove(x, y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		try {
			for (int step = 1; step <= 4; step++) robot.mouseMove(x + distance * step / 4, y);
		} finally {
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		}
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "divider drag");
	}

	private static JDialog openTaskInformation(Robot robot, DocumentFrame frame, Project project, NormalTask task) throws Exception {
		Rectangle cell = taskCell(frame, project, task);
		GuiAcceptanceSupport.awaitMultiClickIntervalElapsed(robot);
		robot.mouseMove(cell.x + cell.width / 2, cell.y + cell.height / 2);
		for (int press = 0; press < 2; press++) {
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		}
		GuiAcceptanceSupport.await(() -> onEdt(() -> taskInformation() != null), "double-click must open Task Information");
		return onEdt(InformationPaneGuiAcceptanceTest::taskInformation);
	}

	private static TaskInformationDialog taskInformation() {
		for (Window window : Window.getWindows())
			if (window instanceof TaskInformationDialog dialog && dialog.isShowing()) return dialog;
		return null;
	}

	private static void renameIn(Robot robot, JDialog dialog, String current, int key) throws Exception {
		var name = (JTextField) onEdt(() -> UiComponentWalker.flatten(dialog).stream()
			.filter(c -> c instanceof JTextField field && field.isShowing() && field.isEditable()
				&& current.equals(field.getText())).findFirst().orElseThrow());
		type(robot, name, key);
		click(robot, screenBounds(GuiAcceptanceSupport.findShowingButtonByText(dialog, Messages.getString("ButtonText.OK"))));
		awaitClosed(dialog);
	}

	private static JDialog awaitPrompt(String message) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> dialog(InformationPane.text("title")) != null), message);
		JDialog prompt = onEdt(() -> dialog(InformationPane.text("title")));
		GuiAcceptanceSupport.await(() -> onEdt(prompt::isFocused), "the question did not get the keyboard");
		return prompt;
	}

	private static JDialog dialog(String title) {
		for (Window window : Window.getWindows())
			if (window instanceof JDialog dialog && dialog.isShowing() && title.equals(dialog.getTitle())) return dialog;
		return null;
	}

	private static void answer(Robot robot, JDialog prompt, String key) throws Exception {
		click(robot, screenBounds(GuiAcceptanceSupport.findShowingButtonByText(prompt, InformationPane.text(key))));
		awaitClosed(prompt);
	}

	private static void awaitClosed(JDialog dialog) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> !dialog.isShowing()), "the dialog did not close");
	}

	private static void awaitCurrent(GraphicManager manager, DocumentFrame frame, String message) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame() == frame), message);
	}

	private static void type(Robot robot, JTextField field, int key) throws Exception {
		String before = onEdt(field::getText);
		click(robot, screenBounds(field));
		GuiAcceptanceSupport.await(() -> onEdt(field::isFocusOwner), "the click did not focus the name");
		control(robot, KeyEvent.VK_A);
		press(robot, key);
		GuiAcceptanceSupport.await(() -> onEdt(() -> field.getText().length() == 1), "typing did not replace " + before);
	}

	private static void control(Robot robot, int key) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		press(robot, key);
		robot.keyRelease(KeyEvent.VK_CONTROL);
	}

	private static void press(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
		robot.waitForIdle();
	}

	private static Rectangle onScreen(javax.swing.JComponent component, Rectangle part) {
		if (!component.isShowing()) return new Rectangle();
		Rectangle visible = part.intersection(component.getVisibleRect());
		if (visible.isEmpty()) return new Rectangle();
		Point origin = component.getLocationOnScreen();
		visible.translate(origin.x, origin.y);
		return visible;
	}

	private static Rectangle settled(Supplier<Rectangle> place, String message) throws Exception {
		var last = new Rectangle[1];
		var since = new long[1];
		GuiAcceptanceSupport.await(() -> {
			Rectangle now = onEdt(place);
			if (!now.equals(last[0])) {
				last[0] = now;
				since[0] = System.nanoTime();
			}
			return !now.isEmpty() && System.nanoTime() - since[0] > 500_000_000L;
		}, message);
		return last[0];
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.awt.Dialog;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.Set;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JTextArea;
import javax.swing.JTextField;

import org.junit.jupiter.api.Test;

import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiJourney;

/** Set a WIP limit, see a move refused, try a delay and undo (#4069). */
class TaskBoardLimitsGuiAcceptanceTest {
	private static String text(String key) {
		return java.util.ResourceBundle.getBundle("com.microproject.ui.taskboard.BoardLimits").getString(key);
	}

	@GuiJourney(GuiJourney.InputMechanism.DIALOG)
	@Test void limitRefusesASecondCardAndADelayTrialLeavesThePlan() throws Exception {
		try (var f = RibbonCommandGuiFixture.open(2)) {
			f.activateWindow();
			var project = f.onEdt(() -> f.manager.getCurrentFrame().getProject());
			Set<Window> original = f.showingWindows();
			f.click(f.showCommand("RibbonTaskBoard"));
			Dialog board = dialog(f, original);
			Set<Window> withBoard = f.showingWindows();

			f.click(named(f, board, "taskBoardWipLimit", JButton.class));
			Dialog limit = dialog(f, withBoard);
			f.click(named(f, limit, "taskBoardLimitColumn", JComboBox.class));
			f.pressKey(KeyEvent.VK_DOWN);
			f.pressKey(KeyEvent.VK_ENTER);
			f.click(named(f, limit, "taskBoardLimitValue", JTextField.class));
			f.pressKey(KeyEvent.VK_1);
			DialogScreenshotArtifacts.capture(limit, "issue-4069-wip-limit");
			ok(f, limit);

			select(f, named(f, board, "taskBoardCards-todo", JList.class), 0);
			f.pressKey(KeyEvent.VK_RIGHT);
			assertEquals(1, size(f, board, "taskBoardCards-doing"));
			// A second click at the same spot right away would open the card.
			f.robot.delay(multiClickMillis());
			select(f, named(f, board, "taskBoardCards-todo", JList.class), 0);
			f.pressKey(KeyEvent.VK_RIGHT);
			Dialog refusal = dialog(f, withBoard);
			DialogScreenshotArtifacts.capture(refusal, "issue-4069-wip-refused");
			ok(f, refusal);
			assertEquals(1, size(f, board, "taskBoardCards-doing"));
			assertEquals(1, size(f, board, "taskBoardCards-todo"));
			assertNotNull(named(f, board, "taskBoardColumnLimit-doing", javax.swing.JLabel.class));

			long finish = f.onEdt(project::getEnd);
			long revision = f.onEdt(() -> project.getMutationState().revision());
			select(f, named(f, board, "taskBoardCards-doing", JList.class), 0);
			f.click(named(f, board, "taskBoardDelay-doing", JButton.class));
			Dialog days = dialog(f, withBoard);
			ok(f, days);
			Dialog result = dialog(f, withBoard);
			var report = named(f, result, "taskBoardDelayReport", JTextArea.class);
			assertTrue(f.onEdt(report::getText).startsWith(text("delayNothing")));
			DialogScreenshotArtifacts.capture(result, "issue-4069-delay-trial");
			ok(f, result);
			assertEquals(finish, (long) f.onEdt(project::getEnd));
			assertEquals(revision, (long) f.onEdt(() -> project.getMutationState().revision()));
			DialogScreenshotArtifacts.capture(board, "issue-4069-board-limit");

			// The card move, then the limit, are undone one step each.
			f.click(named(f, board, "taskBoardUndo", JButton.class));
			assertEquals(2, size(f, board, "taskBoardCards-todo"));
			DialogScreenshotArtifacts.capture(board, "issue-4069-board-undo");
			f.click(named(f, board, "taskBoardClose", JButton.class));
		}
	}

	private static int multiClickMillis() {
		return java.awt.Toolkit.getDefaultToolkit().getDesktopProperty("awt.multiClickInterval") instanceof Integer millis
				? millis + 100 : 600;
	}

	private static int size(RibbonCommandGuiFixture f, Window w, String name) throws Exception {
		var list = named(f, w, name, JList.class);
		return f.onEdt(() -> list.getModel().getSize());
	}

	/** Presses the OK button of an option pane. */
	private static void ok(RibbonCommandGuiFixture f, Dialog dialog) throws Exception {
		String label = f.onEdt(() -> javax.swing.UIManager.getString("OptionPane.okButtonText", dialog.getLocale()));
		var button = f.onEdt(() -> UiComponentWalker.flatten(dialog).stream()
				.filter(c -> c instanceof JButton b && b.isShowing() && label.equals(b.getText()))
				.map(JButton.class::cast).findFirst().orElseThrow(() -> new AssertionError(label)));
		f.click(button);
		GuiAcceptanceSupport.await(() -> {
			try { return !f.isShowing(dialog); }
			catch (Exception failure) { throw new AssertionError(failure); }
		}, "The dialog must close");
	}

	private static Dialog dialog(RibbonCommandGuiFixture f, Set<Window> before) throws Exception {
		GuiAcceptanceSupport.await(() -> {
			try { return f.newWindow(before) instanceof Dialog; }
			catch (Exception failure) { throw new AssertionError(failure); }
		}, "Expected a new foreground dialog");
		return (Dialog) f.newWindow(before);
	}

	private static <T extends Component> T named(RibbonCommandGuiFixture f, Window w, String name, Class<T> type)
			throws Exception {
		return f.onEdt(() -> UiComponentWalker.flatten(w).stream().filter(c -> c.isShowing() && name.equals(c.getName()))
				.filter(type::isInstance).map(type::cast).findFirst().orElseThrow(() -> new AssertionError(name)));
	}

	private static void select(RibbonCommandGuiFixture f, JList<?> list, int index) throws Exception {
		var cell = f.onEdt(() -> GuiAcceptanceSupport.visibleListCellOnScreen(list, index));
		f.robot.mouseMove(cell.x + cell.width / 2, cell.y + cell.height / 2);
		f.robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		f.robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		f.robot.waitForIdle();
		assertEquals(index, (int) f.onEdt(list::getSelectedIndex));
	}
}

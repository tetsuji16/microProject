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
import javax.swing.JList;
import javax.swing.JTextArea;
import javax.swing.JTextField;

import org.junit.jupiter.api.Test;

import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;

/** Physical route from View through two modal windows. The MPO contract is tested separately. */
class TaskDiscussionGuiAcceptanceTest {
	private static String expected(String key) {
		return java.util.ResourceBundle.getBundle("com.microproject.ui.taskboard.TaskDiscussionLabels").getString(key);
	}
	@Test void unreadableBoardExplainsWhyEditingIsUnavailable() throws Exception {
		try (var f = RibbonCommandGuiFixture.open(2)) {
			f.activateWindow();
			var project = f.onEdt(() -> f.manager.getCurrentFrame().getProject());
			f.onEdt(() -> {
				com.microproject.exchange.WorkBoardCodec.restore(project, new byte[] { 0 });
				return null;
			});
			Set<Window> original = f.showingWindows();
			f.click(f.showCommand("RibbonTaskBoard"));
			Dialog board = dialog(f, original);
			assertOnScreen(f, board);
			var reason = named(f, board, "taskBoardUnreadable", javax.swing.JLabel.class);
			assertTrue(f.onEdt(reason::isShowing));
			assertEquals(com.microproject.i18n.Messages.getString("TaskBoard.unreadable"), f.onEdt(reason::getText));
			assertNull(f.onEdt(project::findWorkBoardData));
			f.click(named(f, board, "taskBoardClose", JButton.class));
			assertFalse(f.isShowing(board));
		}
	}

	@Test void commentOnSelectedCardThenReturnToBoardAndUndo() throws Exception {
		try (var f = RibbonCommandGuiFixture.open(2)) {
			f.activateWindow();
			Set<Window> original = f.showingWindows();
			var boardCommand = f.showCommand("RibbonTaskBoard");
			assertNotNull(boardCommand);
			f.click(boardCommand);
			Dialog board = dialog(f, original);
            assertOnScreen(f,board);
			var comments = named(f, board, "taskBoardDiscussion-todo", JButton.class);
			assertFalse(f.isEnabled(comments));
			select(f, named(f, board, "taskBoardCards-todo", JList.class), 0);
			assertTrue(f.isEnabled(comments));
			Set<Window> before = f.showingWindows();
			f.click(comments);
			Dialog discussion = dialog(f, before);
            assertOnScreen(f, discussion);
			var history = named(f, discussion, "discussionHistory", JTextArea.class);
			assertEquals(expected("empty"), f.onEdt(history::getText));
			DialogScreenshotArtifacts.capture(discussion, "issue-4070-task-discussion-before");
			select(f, named(f, discussion, "discussionMentions", JList.class), 1);
			f.click(named(f, discussion, "discussionText", JTextArea.class));
			type(f, "ready");
			f.click(named(f, discussion, "discussionAttachment", JTextField.class));
			type(f, "absent.pdf");
			f.click(named(f, discussion, "discussionPost", JButton.class));
			var transcript = f.onEdt(history::getText);
			assertTrue(transcript.contains(": ready"), transcript);
			assertTrue(transcript.contains("@Ribbon acceptance resource 2 (#"), transcript);
			assertTrue(transcript.contains("absent.pdf [" + expected("unchecked") + "]"), transcript);
			f.click(named(f, discussion, "discussionCheck", JButton.class));
			var missing = "absent.pdf [" + expected("missing") + "]";
			GuiAcceptanceSupport.await(() -> {
				try { return f.onEdt(history::getText).contains(missing); }
				catch (Exception failure) { throw new AssertionError(failure); }
			}, "Missing local reference must be shown without opening any file");
			DialogScreenshotArtifacts.capture(discussion, "issue-4070-task-discussion");
			f.pressKey(KeyEvent.VK_ESCAPE);
			assertFalse(f.isShowing(discussion));
			assertTrue(f.isShowing(board));
			f.click(named(f, board, "taskBoardUndo", JButton.class));
			var same = named(f, board, "taskBoardCards-todo", JList.class);
			assertEquals(0, (int) f.onEdt(same::getSelectedIndex));
			f.click(named(f, board, "taskBoardDiscussion-todo", JButton.class));
			Dialog afterUndo = dialog(f, before);
			assertEquals(expected("empty"),
					f.onEdt(named(f, afterUndo, "discussionHistory", JTextArea.class)::getText));
			DialogScreenshotArtifacts.capture(afterUndo, "issue-4070-task-discussion-undo");
			f.pressKey(KeyEvent.VK_ESCAPE);
			f.click(named(f, board, "taskBoardClose", JButton.class));
		}
	}

	@Test void maskingBeforeOpeningBoardHidesCardAndDiscussionUntilUnmasked() throws Exception {
		try (var f = RibbonCommandGuiFixture.open(2)) {
			f.activateWindow();
			var project = f.onEdt(() -> f.manager.getCurrentFrame().getProject());
			Set<Window> original = f.showingWindows();
			f.click(f.showCommand("RibbonPrivacyMask"));
			assertTrue(f.onEdt(() -> com.microproject.ui.privacy.PrivacyDisplayMode.isMasked(project)));
			f.click(f.showCommand("RibbonTaskBoard"));
			Dialog masked = dialog(f, original);
			assertEquals(Dialog.ModalityType.APPLICATION_MODAL, masked.getModalityType());
			var cards = named(f, masked, "taskBoardCards-todo", JList.class);
			var value = f.onEdt(() -> cards.getModel().getElementAt(0).toString());
			assertFalse(value.contains("Ribbon acceptance task"));
			assertTrue(value.contains(f.onEdt(() -> com.microproject.ui.privacy.PrivacyDisplayMode.taskName(project,
					project.getTaskList().getFirst()))));
			select(f, cards, 0);
			Set<Window> before = f.showingWindows();
			f.click(named(f, masked, "taskBoardDiscussion-todo", JButton.class));
			Dialog hidden = dialog(f,before);
			assertFalse(hidden.getTitle().contains("Ribbon acceptance task"));
			assertNotNull(named(f,hidden,"discussionMasked",javax.swing.JLabel.class));
			DialogScreenshotArtifacts.capture(hidden,"issue-4193-discussion-masked");
			f.pressKey(KeyEvent.VK_ESCAPE);
			f.click(named(f,masked,"taskBoardClose",JButton.class));
			f.click(f.showCommand("RibbonPrivacyMask"));
			assertFalse(f.onEdt(() -> com.microproject.ui.privacy.PrivacyDisplayMode.isMasked(project)));
			f.click(f.showCommand("RibbonTaskBoard"));
			Dialog restored = dialog(f,original);
			var unmasked = named(f,restored,"taskBoardCards-todo",JList.class);
			assertTrue(f.onEdt(() -> unmasked.getModel().getElementAt(0).toString().contains("Ribbon acceptance task")));
			f.click(named(f,restored,"taskBoardClose",JButton.class));
		}
	}

    private static void assertOnScreen(RibbonCommandGuiFixture f, Dialog dialog) throws Exception {
            var usable = f.onEdt(() -> {
                var configuration = dialog.getGraphicsConfiguration();
                var bounds = new java.awt.Rectangle(configuration.getBounds());
                var insets = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(configuration);
                return new java.awt.Rectangle(bounds.x + insets.left, bounds.y + insets.top,
                        bounds.width - insets.left - insets.right, bounds.height - insets.top - insets.bottom);
            });
            var boardBounds = f.onEdt(dialog::getBounds);
            assertTrue(usable.contains(boardBounds), () -> "Dialog exceeds its monitor work area: " + boardBounds + " / " + usable);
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

	private static void type(RibbonCommandGuiFixture f, String text) {
		for (char c : text.toCharArray()) f.pressKey(KeyEvent.getExtendedKeyCodeForChar(c));
	}
}

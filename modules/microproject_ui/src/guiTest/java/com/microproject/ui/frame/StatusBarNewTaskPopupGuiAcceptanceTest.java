/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

import javax.swing.JButton;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.ui.testsupport.GuiRunRecorder;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.undo.DataFactoryUndoController;

class StatusBarNewTaskPopupGuiAcceptanceTest {
	@Test
	void actualStatusBarModePopupTogglesAndKeepsItsOwner() throws Exception {
		assertFalse(GraphicsEnvironment.isHeadless(), "real desktop required");
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("Mode popup fixture", undo), undo);
		project.initialize(false, false);
		project.setNewTasksManual(false);
		project.createScriptedTask().setName("First task");
		project.recalculate();
		undo.clear();
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			var screen = app.window().getGraphicsConfiguration().getBounds();
			SwingUtilities.invokeAndWait(() -> app.window().setBounds(screen.x, screen.y, Math.min(1600,screen.width), Math.min(900,screen.height)));
			app.activate();
			DocumentFrame frame = app.manager().getCurrentFrame();
			JButton button = frame.statusBar.newTaskModeButton();
			GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(button::isShowing), "status task mode button visible");
			boolean dirty = project.needsSaving();
			long revision = project.getMutationState().revision();
			var history = undo.getUndoNames(50);
			var redo = undo.getRedoNames(50);
			click(app, button);
			GuiAcceptanceSupport.await(() -> popup(button) != null, "first status click opens one popup");
			JPopupMenu first = popup(button);
			DialogScreenshotArtifacts.captureScreen(SwingUiDispatcher.callAndWait(app.window()::getBounds), "statusbar-mode-first");
			GuiRunRecorder.step("statusbar-mode-click", receipt(1, button, first, frame, app));
			assertTrue(SwingUiDispatcher.callAndWait(() -> ((JRadioButtonMenuItem)first.getComponent(1)).isSelected()));
			GuiAcceptanceSupport.awaitMultiClickIntervalElapsed(app.robot());
			click(app, button);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(app.robot(), "second click must close");
			boolean visibleAfterSecond = popup(button) != null;
			boolean originalVisible = SwingUiDispatcher.callAndWait(first::isVisible);
			DialogScreenshotArtifacts.captureScreen(SwingUiDispatcher.callAndWait(app.window()::getBounds), "statusbar-mode-second");
			GuiRunRecorder.step("statusbar-mode-click", receipt(2, button, first, frame, app));
			System.out.println("firstPopup=" + originalVisible + " currentPopup=" + visibleAfterSecond + " activeOwner=" + (frame == app.manager().getCurrentFrame()));
			assertNull(popup(button), "same physical opener's second click should close, not create a replacement popup");
			assertFalse(originalVisible, "the original popup must also be closed");
			assertEquals(dirty, project.needsSaving());
			assertEquals(revision, project.getMutationState().revision());
			assertEquals(history, undo.getUndoNames(50));
			assertEquals(redo, undo.getRedoNames(50));
			assertSame(frame, app.manager().getCurrentFrame());
			click(app, button);
			GuiAcceptanceSupport.await(() -> popup(button) != null, "third status click opens");
			app.robot().keyPress(KeyEvent.VK_ESCAPE);
			app.robot().keyRelease(KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> popup(button) == null, "Escape closes the popup");
			assertEquals(revision, project.getMutationState().revision());
			click(app, button);
			GuiAcceptanceSupport.await(() -> popup(button) != null, "reopen after Escape");
			JPopupMenu choice = popup(button);
			click(app, choice.getComponent(0));
			GuiAcceptanceSupport.await(project::isNewTasksManual, "manual mode selected");
			assertNull(popup(button));
			click(app, button);
			GuiAcceptanceSupport.await(() -> popup(button) != null, "reopen after mode choice");
			assertTrue(SwingUiDispatcher.callAndWait(() -> ((JRadioButtonMenuItem)popup(button).getComponent(0)).isSelected()));
			click(app, popup(button).getComponent(1));
			GuiAcceptanceSupport.await(() -> !project.isNewTasksManual(), "auto mode restored");
			assertNull(popup(button));
		}
	}
	private static JPopupMenu popup(JButton button) {
		return SwingUiDispatcher.callAndWait(() -> {
			var visible = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<JPopupMenu, Boolean>());
			for (var element : MenuSelectionManager.defaultManager().getSelectedPath())
				if (element instanceof JPopupMenu p && p.isShowing() && p.getInvoker() == button) visible.add(p);
			for (var window : Window.getWindows()) if (window.isShowing())
				for (var component : UiComponentWalker.flatten(window))
					if (component instanceof JPopupMenu p && p.isShowing() && p.getInvoker() == button) visible.add(p);
			assertTrue(visible.size() <= 1, "the same opener must never own multiple visible menus");
			return visible.stream().findFirst().orElse(null);
		});
	}

	private static java.util.Map<String, Object> receipt(int clicks, JButton button, JPopupMenu first,
			DocumentFrame owner, GuiProjectWindow app) {
		return SwingUiDispatcher.callAndWait(() -> {
			JPopupMenu current = popup(button);
			var focus = KeyboardFocusManager.getCurrentKeyboardFocusManager();
			Component focused = focus.getFocusOwner();
			return java.util.Map.of("click", clicks, "popupVisible", current != null,
				"popupIdentity", current == null ? 0 : System.identityHashCode(current),
				"originalIdentity", System.identityHashCode(first), "originalVisible", first.isVisible(),
				"sameDocument", owner == app.manager().getCurrentFrame(),
				"focusOwner", focused == null ? "none" : focused.getClass().getName() + ":" + String.valueOf(focused.getName()),
				"sameActiveWindow", focus.getActiveWindow() == app.window());
		});
	}
	private static void click(GuiProjectWindow app, Component component) {
		Rectangle r = SwingUiDispatcher.callAndWait(() -> {
			var p = component.getLocationOnScreen();
			return new Rectangle(p.x, p.y, component.getWidth(), component.getHeight());
		});
		app.robot().mouseMove(r.x+r.width/2,r.y+r.height/2);
		app.robot().mousePress(InputEvent.BUTTON1_DOWN_MASK);
		app.robot().mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		app.robot().waitForIdle();
	}
}

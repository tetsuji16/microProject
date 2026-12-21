/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.util;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;

/** Promotes one reserved shortcut before Swing's tooltip KeyListener on document views. */
public final class WorkspaceRibbonShortcut {
	public static final String ACTION_ID = "ToggleRibbonDisplayMode";
	private static final KeyStroke STROKE = KeyStroke.getKeyStroke(KeyEvent.VK_F1, InputEvent.CTRL_DOWN_MASK);

	private WorkspaceRibbonShortcut() { }

	public static boolean dispatchBeforeTooltip(JComponent view, KeyEvent event) {
		if (event.isConsumed() || event.getID() != KeyEvent.KEY_PRESSED
				|| !STROKE.equals(KeyStroke.getKeyStrokeForEvent(event)) || !view.isFocusOwner())
			return false;
		var window = SwingUtilities.getWindowAncestor(view);
		if (!(window instanceof RootPaneContainer container) || !window.isActive()) return false;
		var root = container.getRootPane();
		var key = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(STROKE);
		if (!ACTION_ID.equals(key)) return false;
		var action = root.getActionMap().get(key);
		// Do not install another binding: use the existing active window Action.
		if (!SwingUtilities.notifyAction(action, STROKE, event, root, event.getModifiersEx())) return false;
		event.consume();
		return true;
	}
}

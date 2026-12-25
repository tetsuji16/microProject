/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import java.awt.HeadlessException;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.KeyStroke;

/** Keys of a multi-line text that would otherwise fall through to the window's task commands. */
public final class TextEntryShortcuts {
	private TextEntryShortcuts() {}

	private static final String KEEP = "microproject.keepInText";

	/** Stops the keys that insert a task or move it in the outline while {@code text} has the focus. */
	public static void keepTaskCommandKeys(JComponent text) {
		int hierarchy = InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK;
		int menu = menuShortcutMask();
		var keys = new KeyStroke[] {
			KeyStroke.getKeyStroke(KeyEvent.VK_INSERT, 0),
			KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, hierarchy), KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, hierarchy),
			KeyStroke.getKeyStroke(KeyEvent.VK_UP, hierarchy), KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, hierarchy),
			KeyStroke.getKeyStroke(KeyEvent.VK_I, menu),
			KeyStroke.getKeyStroke(KeyEvent.VK_PERIOD, menu), KeyStroke.getKeyStroke(KeyEvent.VK_COMMA, menu) };
		for (var key : keys) text.getInputMap().put(key, KEEP);
		text.getActionMap().put(KEEP, new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) { /* The key ends here. */ }
		});
	}

	/** Ctrl on Windows and Linux, Command on macOS. */
	public static int menuShortcutMask() {
		try {
			return Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
		} catch (HeadlessException e) {
			return InputEvent.CTRL_DOWN_MASK;
		}
	}
}

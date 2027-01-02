/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.util;

import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

import javax.swing.Icon;
import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.JRootPane;
import javax.swing.KeyStroke;

import com.microproject.ui.i18n.UsabilityText;

public final class PopupDialogSupport {
	static final String ESCAPE_ACTION_KEY = "microproject.closeOnEscape";

	private PopupDialogSupport() {
	}

	public static void bindEscapeToDispose(JDialog dialog) {
		bindRootPaneAction(dialog.getRootPane(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), ESCAPE_ACTION_KEY, event -> {
			// A dialog root binding can precede the look-and-feel menu binding. Let Esc dismiss
			// only this dialog's transient popup; the next Esc can still cancel the dialog.
			if (dismissOwnedPopup(dialog)) return;
			dialog.setVisible(false);
			dialog.dispose();
		});
	}

	/** Bind a direct command menu in a dialog which normally closes on Escape. */
	public static void bindDirectMenu(javax.swing.JButton opener, javax.swing.JPopupMenu menu, Runnable show) {
		menu.putClientProperty("microproject.directDialogMenu", Boolean.TRUE);
		LocaleOrientation.followPopup(menu);
		opener.addActionListener(com.microproject.ui.ribbon.SwingRibbonFactory.createPopupToggle(opener, menu, show));
	}

	public static boolean dismissOwnedPopup(JDialog dialog) {
		javax.swing.MenuSelectionManager menus = javax.swing.MenuSelectionManager.defaultManager();
		javax.swing.MenuElement[] path = menus.getSelectedPath();
		for (int index = path.length - 1; index >= 0; index--) {
			if (!(path[index] instanceof javax.swing.JPopupMenu popup)) continue;
			// Never intercept a combo, a submenu or another window's popup.
			if (!Boolean.TRUE.equals(popup.getClientProperty("microproject.directDialogMenu"))
				|| !popup.isShowing() || popup.getInvoker() == null
				|| javax.swing.SwingUtilities.getWindowAncestor(popup.getInvoker()) != dialog) return false;
			menus.clearSelectedPath();
			return true;
		}
		return false;
	}

	public static void bindEscapeToOptionPane(JDialog dialog, JOptionPane optionPane, int escapeResult) {
		bindRootPaneAction(dialog.getRootPane(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), ESCAPE_ACTION_KEY, event -> {
			if (dismissOwnedPopup(dialog)) return;
			optionPane.setValue(Integer.valueOf(escapeResult));
			dialog.setVisible(false);
			dialog.dispose();
		});
	}

	public static int showConfirmDialog(Component parentComponent, Object message, String title, int optionType) {
		return showConfirmDialog(parentComponent, message, title, optionType, JOptionPane.QUESTION_MESSAGE, JOptionPane.CLOSED_OPTION);
	}

	public static int showConfirmDialog(Component parentComponent, Object message, String title, int optionType, int messageType) {
		return showConfirmDialog(parentComponent, message, title, optionType, messageType, JOptionPane.CLOSED_OPTION);
	}

	public static int showConfirmDialog(Component parentComponent, Object message, String title, int optionType, int messageType, int escapeResult) {
		Object[] options = createConfirmationOptions(optionType);
		if (options != null) {
			// Preserve the established safe default: confirmation dialogs focus No rather
			// than accepting a destructive action when Enter is pressed.
			return showOptionDialog(parentComponent, message, title, optionType, messageType, null, options, options[1], escapeResult);
		}
		return showOptionDialog(parentComponent, message, title, optionType, messageType, null, null, null, escapeResult);
	}

	static Object[] createConfirmationOptions(int optionType) {
		if (optionType != JOptionPane.YES_NO_OPTION && optionType != JOptionPane.YES_NO_CANCEL_OPTION) {
			return null;
		}
		JButton yes = confirmationButton("dialog.yes", "Yes", KeyEvent.VK_Y);
		JButton no = confirmationButton("dialog.no", "No", KeyEvent.VK_N);
		if (optionType == JOptionPane.YES_NO_CANCEL_OPTION) {
			return new Object[] { yes, no, confirmationButton("dialog.cancel", "Cancel", KeyEvent.VK_C) };
		}
		return new Object[] { yes, no };
	}

	private static JButton confirmationButton(String key, String fallback, int mnemonic) {
		JButton button = new JButton(localized(key, fallback));
		button.setMnemonic(mnemonic);
		return button;
	}

	private static String localized(String key, String fallback) {
		return UsabilityText.text(key, fallback);
	}

	/**
	 * Detaches a dialog's content panel and disposes the dialog, so the panel (with all its
	 * listeners and state) can be adopted by a document view.
	 */
	public static javax.swing.JPanel detachContentPanel(javax.swing.JDialog dialog, String description) {
		java.awt.Container content = dialog.getContentPane();
		if (!(content instanceof javax.swing.JPanel panel)) {
			dialog.dispose();
			throw new IllegalStateException(description + " content is not a Swing panel");
		}
		dialog.getRootPane().setContentPane(new javax.swing.JPanel(new java.awt.BorderLayout()));
		// The adopting view belongs to the main window, which stays left to right.
		LocaleOrientation.release(panel);
		dialog.dispose();
		return panel;
	}

	public static int showOptionDialog(Component parentComponent, Object message, String title, int optionType, int messageType,
		Icon icon, Object[] options, Object initialValue) {
		return showOptionDialog(parentComponent, message, title, optionType, messageType, icon, options, initialValue, JOptionPane.CLOSED_OPTION);
	}

	public static int showOptionDialog(Component parentComponent, Object message, String title, int optionType, int messageType,
		Icon icon, Object[] options, Object initialValue, int escapeResult) {
		JOptionPane optionPane = new JOptionPane(message, messageType, optionType, icon, options, initialValue);
		JDialog dialog = optionPane.createDialog(parentComponent, title);
		Runnable detach = bindOptionButtons(optionPane, options);
		try {
			if (initialValue instanceof JButton button) dialog.getRootPane().setDefaultButton(button);
			bindEscapeToOptionPane(dialog, optionPane, escapeResult);
			bindConfirmationMnemonics(dialog.getRootPane(), options);
			dialog.setVisible(true);
			return normalizeOptionPaneValue(optionPane.getValue(), options, escapeResult);
		} finally {
			detach.run();
			dialog.dispose();
		}
	}

	/** The caller runs the returned cleanup when the modal dialog ends. */
	static Runnable bindOptionButtons(JOptionPane pane, Object[] options) {
		ActionListener selection = event -> pane.setValue(event.getSource());
		if (options != null) for (Object option : options)
			if (option instanceof JButton button) button.addActionListener(selection);
		return () -> {
			if (options != null) for (Object option : options)
				if (option instanceof JButton button) button.removeActionListener(selection);
		};
	}

	/**
	 * Makes the conventional Windows/MS Project confirmation keys available at the
	 * dialog root. JButton mnemonics normally supply these bindings, but installing
	 * them here keeps Alt+Y/Alt+N reliable across look-and-feels and custom option
	 * panes that place the buttons in a nested container. The unmodified key is
	 * also accepted, matching the traditional Windows/MS Project confirmation
	 * behavior shown by the underlined key of {@code Yes} and {@code No}.
	 */
	static void bindConfirmationMnemonics(JRootPane rootPane, Object[] options) {
		if (options == null) return;
		for (Object option : options) {
			if (!(option instanceof JButton)) continue;
			JButton button = (JButton) option;
			int mnemonic = button.getMnemonic();
			if (mnemonic == KeyEvent.VK_UNDEFINED) continue;
			String actionKey = "microproject.option." + mnemonic;
			rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(
				KeyStroke.getKeyStroke(mnemonic, 0), actionKey);
			rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(
				KeyStroke.getKeyStroke(mnemonic, InputEvent.ALT_DOWN_MASK), actionKey);
			rootPane.getActionMap().put(actionKey, new javax.swing.AbstractAction() {
				private static final long serialVersionUID = 1L;

				public void actionPerformed(ActionEvent event) {
					if (button.isEnabled()) button.doClick();
				}
			});
		}
	}

	public static void showMessageDialog(Component parentComponent, Object message, String title, int messageType) {
		JButton ok = new JButton(localized("dialog.ok", "OK"));
		Object[] options = { ok };
		JOptionPane optionPane = new JOptionPane(message, messageType, JOptionPane.DEFAULT_OPTION, null, options, ok);
		JDialog dialog = optionPane.createDialog(parentComponent, title);
		ok.addActionListener(event -> {
			optionPane.setValue(Integer.valueOf(JOptionPane.OK_OPTION));
			dialog.setVisible(false);
			dialog.dispose();
		});
		dialog.getRootPane().setDefaultButton(ok);
		bindEscapeToOptionPane(dialog, optionPane, JOptionPane.CLOSED_OPTION);
		// Keep the modal owner above lightweight fixture/application windows while
		// it is active; otherwise a visible owner can still cover the button.
		dialog.setAlwaysOnTop(true);
		dialog.setVisible(true);
		dialog.setAlwaysOnTop(false);
		dialog.dispose();
	}

	/** Escape for a panel embedded in a document: it acts only while the focus is inside that panel. */
	public static void bindEscapeWithin(JComponent panel, Runnable action) {
		panel.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
			.put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), ESCAPE_ACTION_KEY);
		panel.getActionMap().put(ESCAPE_ACTION_KEY, new AbstractAction() {
			private static final long serialVersionUID = 1L;

			public void actionPerformed(ActionEvent e) {
				action.run();
			}
		});
	}

	public static void bindRootPaneAction(JRootPane rootPane, KeyStroke keyStroke, String actionKey,
			ActionListener listener) {
		rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(keyStroke, actionKey);
		rootPane.getActionMap().put(actionKey, new AbstractAction() {
			private static final long serialVersionUID = 1L;

			public void actionPerformed(ActionEvent e) {
				listener.actionPerformed(e);
			}
		});
	}

	static int normalizeOptionPaneValue(Object value, Object[] options, int escapeResult) {
		if (value == null || value == JOptionPane.UNINITIALIZED_VALUE) {
			return escapeResult;
		}
		if (value instanceof Integer) {
			return ((Integer) value).intValue();
		}
		if (options != null) {
			for (int i = 0; i < options.length; i++) {
				Object option = options[i];
				if (value == option || (value != null && value.equals(option))) {
					return i;
				}
			}
		}
		return escapeResult;
	}
}

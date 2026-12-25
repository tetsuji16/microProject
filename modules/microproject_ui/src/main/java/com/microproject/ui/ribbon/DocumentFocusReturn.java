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
package com.microproject.ui.ribbon;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.EventQueue;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JPopupMenu;
import javax.swing.JRootPane;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;

/**
 * Gives the keyboard focus back to the table or view after a ribbon command was chosen with the mouse, from a button or
 * from a menu, so that the arrow keys work on the selection again. Choosing with the keyboard, selecting a tab and
 * closing a menu with its own button leave the focus alone.
 */
final class DocumentFocusReturn {
	private static final Map<Window, WeakReference<Component>> LAST_DOCUMENT_FOCUS = new WeakHashMap<>();
	private static final Set<Window> waitingForMenus = Collections.newSetFromMap(new WeakHashMap<>());
	private static boolean installed;

	private DocumentFocusReturn() {
	}

	/** Starts remembering which component outside the ribbon had the focus. */
	static void install() {
		if (installed) return;
		installed = true;
		KeyboardFocusManager.getCurrentKeyboardFocusManager().addPropertyChangeListener("permanentFocusOwner", event -> {
			if (event.getNewValue() instanceof Component owner && !isRibbonOrBareWindow(owner)) {
				Window window = SwingUtilities.getWindowAncestor(owner);
				if (window != null) LAST_DOCUMENT_FOCUS.put(window, new WeakReference<>(owner));
			}
		});
	}

	/** Watches a command button of the ribbon. */
	static void watch(AbstractButton button) {
		install();
		button.addActionListener(event -> {
			boolean opensMenuOnly = button.getClientProperty(RibbonControlPopups.POPUP_PROPERTY) != null
				&& button.getClientProperty(RibbonControlPopups.ARROW_BUTTON_PROPERTY) == null;
			if (!opensMenuOnly) commandChosen(button);
		});
	}

	/** Called when {@code source}, a button of the ribbon or of one of its menus, is about to run its command. */
	static void commandChosen(Component source) {
		if (EventQueue.getCurrentEvent() instanceof MouseEvent) returnFocusLater(source);
	}

	/** Called while the menu of {@code trigger} closes. */
	static void menuClosing(AbstractButton trigger) {
		AWTEvent current = EventQueue.getCurrentEvent();
		if (!(current instanceof MouseEvent mouse) || mouse.getID() != MouseEvent.MOUSE_RELEASED
				|| mouse.getComponent() == trigger) return;
		returnFocusLater(trigger);
	}

	/** The command may still have to run; it may move the focus itself or open a dialog. */
	private static void returnFocusLater(Component trigger) {
		Window window = owningWindow(trigger);
		if (window != null) SwingUtilities.invokeLater(() -> returnFocus(window));
	}

	private static void returnFocus(Window window) {
		if (!window.isShowing()) return;
		if (window.isFocused()) requestDocumentFocus(window);
		new AfterDialog(window).install();
	}

	/** Returns the focus once more when a dialog of the command closes, unless the user has gone on in the window. */
	private static final class AfterDialog extends WindowAdapter implements AWTEventListener {
		private static AfterDialog pending;
		private final Window window;

		private AfterDialog(Window window) {
			this.window = window;
		}

		private void install() {
			if (pending != null) pending.remove();
			pending = this;
			window.addWindowFocusListener(this);
			Toolkit.getDefaultToolkit().addAWTEventListener(this, AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK);
		}

		private void remove() {
			if (pending == this) pending = null;
			window.removeWindowFocusListener(this);
			Toolkit.getDefaultToolkit().removeAWTEventListener(this);
		}

		@Override
		public void windowGainedFocus(WindowEvent event) {
			remove();
			SwingUtilities.invokeLater(() -> requestDocumentFocus(window));
		}

		@Override
		public void eventDispatched(AWTEvent event) {
			if ((event.getID() == MouseEvent.MOUSE_PRESSED || event.getID() == KeyEvent.KEY_PRESSED)
					&& event.getSource() instanceof Component source
					&& (source == window || SwingUtilities.getWindowAncestor(source) == window)) remove();
		}
	}

	private static void requestDocumentFocus(Window window) {
		Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
		if (MenuSelectionManager.defaultManager().getSelectedPath().length != 0) {
			returnWhenMenusClose(window);
			return;
		}
		if (owner != null && !isRibbonOrBareWindow(owner)) return;
		WeakReference<Component> remembered = LAST_DOCUMENT_FOCUS.get(window);
		Component document = remembered == null ? null : remembered.get();
		if (document != null && document.isShowing() && SwingUtilities.getWindowAncestor(document) == window)
			document.requestFocusInWindow();
	}

	/**
	 * The menu of a collapsed group stays open after a toggle such as Bold, and closing it with Esc afterwards would leave
	 * the focus on the ribbon. A click that closes the menu chooses the next place itself; its focus change is still under
	 * way here and must not be overtaken.
	 */
	private static void returnWhenMenusClose(Window window) {
		if (!waitingForMenus.add(window)) return;
		MenuSelectionManager menus = MenuSelectionManager.defaultManager();
		menus.addChangeListener(new ChangeListener() {
			@Override
			public void stateChanged(ChangeEvent event) {
				if (menus.getSelectedPath().length != 0) return;
				menus.removeChangeListener(this);
				waitingForMenus.remove(window);
				if (EventQueue.getCurrentEvent() instanceof KeyEvent)
					SwingUtilities.invokeLater(() -> requestDocumentFocus(window));
			}
		});
	}

	static boolean isRibbonOrBareWindow(Component component) {
		return component instanceof Window || component instanceof JRootPane
			|| SwingUtilities.getAncestorOfClass(ModernRibbonPanel.class, component) != null
			// The buttons of the title bar, such as Undo, take the focus when a command's button goes away.
			|| isInWindowChrome(component)
			|| component instanceof JPopupMenu || SwingUtilities.getAncestorOfClass(JPopupMenu.class, component) != null;
	}

	private static boolean isInWindowChrome(Component component) {
		for (Component current = component; current != null; current = current.getParent())
			if (current instanceof JComponent part && Boolean.TRUE.equals(part.getClientProperty(ModernRibbonPanel.WINDOW_CHROME_PROPERTY)))
				return true;
		return false;
	}

	/** The window of the ribbon, also for a trigger that is itself inside a ribbon menu. */
	private static Window owningWindow(Component trigger) {
		Component component = trigger;
		while (component != null) {
			JPopupMenu menu = component instanceof JPopupMenu self ? self
				: (JPopupMenu) SwingUtilities.getAncestorOfClass(JPopupMenu.class, component);
			if (menu == null) return SwingUtilities.getWindowAncestor(component);
			component = menu.getInvoker();
		}
		return null;
	}
}

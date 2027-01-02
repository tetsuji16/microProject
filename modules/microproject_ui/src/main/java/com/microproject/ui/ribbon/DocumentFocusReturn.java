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
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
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
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JRootPane;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;

import com.microproject.ui.frame.DocumentFrame;

/**
 * Gives the keyboard focus back to the table or view after a ribbon command was chosen with the mouse, from a button or
 * from a menu, so that the arrow keys work on the selection again. Choosing with the keyboard, selecting a tab and
 * closing a menu with its own button leave the focus alone.
 */
public final class DocumentFocusReturn {
	private static final Map<Window, WeakReference<Component>> LAST_DOCUMENT_FOCUS = new WeakHashMap<>();
	private static final Set<Window> WAITING_FOR_MENUS = Collections.newSetFromMap(new WeakHashMap<>());
	private static boolean installed;
	private static WeakReference<AWTEvent> explicitlyOwnedGesture = new WeakReference<>(null);
	private static WeakReference<Window> explicitOwnerWindow = new WeakReference<>(null);

	private DocumentFocusReturn() {
	}

	/** Starts remembering which component outside the ribbon had the focus. */
	static void install() {
		if (installed) return;
		installed = true;
		KeyboardFocusManager.getCurrentKeyboardFocusManager().addPropertyChangeListener("permanentFocusOwner", event -> {
			if (event.getNewValue() instanceof Component owner && isDocumentComponent(owner)) {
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

	/** Watches an item of a ribbon menu, whether that menu opens from the ribbon or from a collapsed group. */
	static void watchChoice(JMenuItem item) {
		install();
		item.addActionListener(new ChoiceListener());
	}

	/** Runs before the command of the item, because Swing notifies the listener that was added last first. */
	static final class ChoiceListener implements ActionListener {
		@Override
		public void actionPerformed(ActionEvent event) {
			if (event.getSource() instanceof Component item) commandChosen(item);
		}
	}

	/** Called when {@code source}, a button of the ribbon or of one of its menus, is about to run its command. */
	static void commandChosen(Component source) {
		if (EventQueue.getCurrentEvent() instanceof MouseEvent) returnFocusLater(source);
	}

	/**
	 * A popup command which synchronously opens a modal chooser returns only after
	 * that chooser's nested event loop. The original menu-close restoration can
	 * run inside that loop; repeat it after the actual command completes, provided
	 * the user has not moved on in the owning document window.
	 */
	static Runnable afterModalMouseCommand(Component source) {
		if (!(EventQueue.getCurrentEvent() instanceof MouseEvent)) return () -> { };
		Window owner = owningWindow(source);
		if (owner == null) return () -> { };
		WeakReference<Component> expected = LAST_DOCUMENT_FOCUS.get(owner);
		if (expected == null || expected.get() == null) return () -> { };
		class Completion extends WindowAdapter implements AWTEventListener {
			private boolean completed;
			private boolean queued;
			private boolean removed;
			// A focus gain normally follows dialog dismissal immediately. This timer
			// only releases the temporary listeners if the user stays in another window.
			private final javax.swing.Timer deadline = new javax.swing.Timer(2000, event -> remove());
			private final java.beans.PropertyChangeListener focusSettled = event -> schedule();
			void install() {
				deadline.setRepeats(false);
				owner.addWindowListener(this);
				owner.addWindowFocusListener(this);
				KeyboardFocusManager.getCurrentKeyboardFocusManager()
					.addPropertyChangeListener("permanentFocusOwner", focusSettled);
				Toolkit.getDefaultToolkit().addAWTEventListener(this, AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK);
			}
			void remove() {
				if (removed) return;
				removed = true;
				deadline.stop();
				owner.removeWindowListener(this);
				owner.removeWindowFocusListener(this);
				KeyboardFocusManager.getCurrentKeyboardFocusManager()
					.removePropertyChangeListener("permanentFocusOwner", focusSettled);
				Toolkit.getDefaultToolkit().removeAWTEventListener(this);
			}
			@Override public void eventDispatched(AWTEvent event) {
				if ((event.getID() != MouseEvent.MOUSE_PRESSED && event.getID() != KeyEvent.KEY_PRESSED)
						|| !(event.getSource() instanceof Component input)) return;
				Window inputWindow = input instanceof Window w ? w : SwingUtilities.getWindowAncestor(input);
				if (inputWindow == null) return;
				// Input in the modal chooser itself is part of this command, not a
				// subsequent gesture. Any other application window cancels the return.
				if (!completed && inputWindow instanceof java.awt.Dialog) {
					for (Window parent = inputWindow.getOwner(); parent != null; parent = parent.getOwner())
						if (parent == owner) return;
				}
				remove();
			}
			@Override public void windowGainedFocus(WindowEvent event) { schedule(); }
			@Override public void windowClosed(WindowEvent event) { remove(); }
			void finish() {
				if (removed) return;
				completed = true;
				deadline.start();
				schedule();
			}
			void schedule() {
				if (removed || !completed || queued || !owner.isFocused()) return;
				queued = true;
				SwingUtilities.invokeLater(() -> {
					queued = false;
					if (removed || !owner.isFocused()) return;
					Component target = expected.get();
					WeakReference<Component> latest = LAST_DOCUMENT_FOCUS.get(owner);
					if (target == null || latest == null || latest.get() != target
							|| !target.isShowing() || !isDocumentComponent(target)
							|| SwingUtilities.getWindowAncestor(target) != owner) {
						remove();
						return;
					}
					Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
					// Native focus transfer may briefly publish the still-showing chooser
					// component even though the owner reports focus. Wait for its handoff.
					if (focus != null && focus.isShowing()
							&& SwingUtilities.getWindowAncestor(focus) != owner && focus != owner) return;
					remove();
					requestDocumentFocus(owner, true);
				});
			}
		}
		Completion completion = new Completion();
		completion.install();
		return completion::finish;
	}

	/**
	 * Called while {@code popup}, the menu of {@code trigger}, closes. In a collapsed group the trigger is not on the
	 * screen, because a submenu stands in for it, so the window is found through the invoker of the popup.
	 */
	static void menuClosing(AbstractButton trigger, JPopupMenu popup) {
		AWTEvent current = EventQueue.getCurrentEvent();
		if (!(current instanceof MouseEvent mouse) || mouse.getID() != MouseEvent.MOUSE_RELEASED
				|| mouse.getComponent() == trigger) return;
		returnFocusLater(popup.getInvoker() == null ? trigger : popup);
	}

	/** The command may still have to run; it may move the focus itself or open a dialog. */
	private static void returnFocusLater(Component trigger) {
		Window window = owningWindow(trigger);
		AWTEvent gesture = EventQueue.getCurrentEvent();
		if (window != null) SwingUtilities.invokeLater(() -> {
			// Some commands deliberately move focus (for example a chart editing mode).
			// Their own destination must win over every queued generic restoration
			// from the same physical release, including the closing overflow group.
			if (gesture != explicitlyOwnedGesture.get() || window != explicitOwnerWindow.get()) returnFocus(window);
		});
	}

	/** Declares that this command handles the focus itself, not the generic ribbon fallback. */
	public static void commandOwnsFocus(Component target) {
		Window window = SwingUtilities.getWindowAncestor(target);
		if (window == null) return;
		explicitOwnerWindow = new WeakReference<>(window);
		explicitlyOwnedGesture = new WeakReference<>(EventQueue.getCurrentEvent());
		if (AfterDialog.pending != null && AfterDialog.pending.window == window) AfterDialog.pending.remove();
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
		requestDocumentFocus(window, false);
	}

	private static void requestDocumentFocus(Window window, boolean afterModal) {
		if (!window.isShowing() || !window.isFocused()) return;
		if (MenuSelectionManager.defaultManager().getSelectedPath().length != 0) {
			returnWhenEscapeClosesMenus(window);
			return;
		}
		Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
		if (owner != null && !isRibbonOrBareWindow(owner) && !(afterModal && !owner.isShowing())) return;
		WeakReference<Component> remembered = LAST_DOCUMENT_FOCUS.get(window);
		Component document = remembered == null ? null : remembered.get();
		if (document != null && document.isShowing() && isDocumentComponent(document)
				&& SwingUtilities.getWindowAncestor(document) == window)
			document.requestFocusInWindow();
	}

	/**
	 * A command chosen with the mouse can leave its menu open, as the toggles of a collapsed group do. When Esc then
	 * closes the menus, the focus still has to return. A mouse press that closes them places the focus itself.
	 */
	private static void returnWhenEscapeClosesMenus(Window window) {
		if (!WAITING_FOR_MENUS.add(window)) return;
		MenuSelectionManager menus = MenuSelectionManager.defaultManager();
		menus.addChangeListener(new ChangeListener() {
			@Override
			public void stateChanged(ChangeEvent event) {
				if (menus.getSelectedPath().length != 0) return;
				menus.removeChangeListener(this);
				WAITING_FOR_MENUS.remove(window);
				if (EventQueue.getCurrentEvent() instanceof KeyEvent key && key.getKeyCode() == KeyEvent.VK_ESCAPE)
					SwingUtilities.invokeLater(() -> requestDocumentFocus(window));
			}
		});
	}

	/** The title-bar search and Backstage controls live outside the document;
	 * remembering one of them can undo a command's own focus request after a popup closes. */
	private static boolean isDocumentComponent(Component component) {
		DocumentFrame frame = component instanceof DocumentFrame document ? document
			: (DocumentFrame) SwingUtilities.getAncestorOfClass(DocumentFrame.class, component);
		return frame != null && frame.isActive() && frame.isShowing();
	}

	private static boolean isRibbonOrBareWindow(Component component) {
		return component instanceof Window || component instanceof JRootPane
			|| SwingUtilities.getAncestorOfClass(ModernRibbonPanel.class, component) != null
			|| component instanceof JPopupMenu || SwingUtilities.getAncestorOfClass(JPopupMenu.class, component) != null;
	}

	/** The window of the ribbon, also for a trigger that is itself inside a ribbon menu. */
	private static Window owningWindow(Component trigger) {
		Component anchor = menuAnchor(trigger);
		return anchor == null ? null : SwingUtilities.getWindowAncestor(anchor);
	}

	/** The component outside every menu from which the menus around {@code source} were opened. */
	static Component menuAnchor(Component source) {
		Component component = source;
		while (component != null) {
			JPopupMenu menu = component instanceof JPopupMenu self ? self
				: (JPopupMenu) SwingUtilities.getAncestorOfClass(JPopupMenu.class, component);
			if (menu == null) return component;
			component = menu.getInvoker();
		}
		return null;
	}
}

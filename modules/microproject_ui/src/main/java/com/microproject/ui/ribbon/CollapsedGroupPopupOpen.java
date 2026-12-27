/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.ui.ribbon;

import java.awt.AWTEvent;
import java.awt.EventQueue;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;

import javax.swing.JButton;
import javax.swing.JPopupMenu;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;

/** Orders a collapsed group's mouse activation against native focus transfer, on the EDT.
 * Once visible the popup still follows the common ribbon toggle policy. */
final class CollapsedGroupPopupOpen extends FocusAdapter implements Runnable, AWTEventListener, HierarchyListener {
	private final JButton trigger;
	private final JPopupMenu popup;
	private Window owner;
	private boolean secondPress;
	private MouseEvent canceledRelease;

	CollapsedGroupPopupOpen(JButton trigger, JPopupMenu popup) {
		this.trigger = trigger;
		this.popup = popup;
	}

	private void trace(String phase, AWTEvent event) {
		if (RibbonPopupDiagnosticTrace.active())
			RibbonPopupDiagnosticTrace.record("Group." + phase, trigger, popup, event,
				"owner=" + RibbonPopupDiagnosticTrace.id(owner) + " secondPress=" + secondPress
					+ " canceledRelease=" + RibbonPopupDiagnosticTrace.id(canceledRelease));
	}

	@Override public void run() {
		AWTEvent current = EventQueue.getCurrentEvent();
		trace("run", current);
		if (canceledRelease != null && current == canceledRelease) {
			canceledRelease = null;
			trace("suppressCanceledRelease", current);
			return;
		}
		detach();
		Window window = SwingUtilities.getWindowAncestor(trigger);
		if (!(current instanceof MouseEvent mouse) || mouse.getID() != MouseEvent.MOUSE_RELEASED
				|| !leftOnTrigger(mouse) || trigger.isFocusOwner() || !trigger.isFocusable()
				|| window == null || window != focusedWindow()) {
			trace("immediateShow", current);
			showPopup();
			return;
		}
		// Opening before focus transfer makes Swing remember a different ribbon button.
		owner = window;
		trigger.addFocusListener(this);
		trigger.addHierarchyListener(this);
		Toolkit.getDefaultToolkit().addAWTEventListener(this,
			AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK | AWTEvent.WINDOW_FOCUS_EVENT_MASK);
		boolean accepted = trigger.requestFocusInWindow();
		trace(accepted ? "focusRequested" : "focusRejected", current);
		if (!accepted) {
			detach(); // Respect a veto from the previous editor; no delayed open.
		}
	}

	@Override public void focusGained(FocusEvent event) {
		trace("focusGained", event);
		if (owner == null || secondPress || event.isTemporary()) return;
		boolean canOpen = trigger.isShowing() && trigger.isEnabled() && trigger.isFocusOwner()
			&& !trigger.getVisibleRect().isEmpty() && SwingUtilities.getWindowAncestor(trigger) == owner
			&& focusedWindow() == owner && !popup.isShowing()
			&& MenuSelectionManager.defaultManager().getSelectedPath().length == 0;
		trace(canOpen ? "focusCanOpen" : "focusCannotOpen", event);
		detach();
		if (canOpen) showPopup();
	}

	@Override public void eventDispatched(AWTEvent event) {
		trace("eventDispatched", event);
		if (event instanceof MouseEvent mouse) {
			if (mouse.getID() == MouseEvent.MOUSE_PRESSED) {
				if (!secondPress && leftOnTrigger(mouse)) {
					// The original open is still pending: this gesture closes it, even if
					// focus arrives between this press and the corresponding release.
					secondPress = true;
					trace("secondPress", event);
				} else {
					detach();
				}
			} else if (secondPress && mouse.getID() == MouseEvent.MOUSE_RELEASED) {
				detach();
				if (leftOnTrigger(mouse)) {
					canceledRelease = mouse;
					trace("cancelSecondRelease", event);
					// A drag outside or a disabled opener may produce no Action on release.
					EventQueue.invokeLater(() -> { if (canceledRelease == mouse) canceledRelease = null; });
				}
			}
		} else if (event instanceof KeyEvent key && key.getID() == KeyEvent.KEY_PRESSED
				|| event instanceof WindowEvent window && window.getWindow() == owner
					&& window.getID() == WindowEvent.WINDOW_LOST_FOCUS) {
			detach();
		}
	}

	@Override public void hierarchyChanged(HierarchyEvent event) {
		trace("hierarchyChanged", event);
		if (!trigger.isShowing() || SwingUtilities.getWindowAncestor(trigger) != owner) detach();
	}

	private void detach() {
		if (owner == null) return;
		trace("detach", EventQueue.getCurrentEvent());
		owner = null;
		secondPress = false;
		trigger.removeFocusListener(this);
		trigger.removeHierarchyListener(this);
		Toolkit.getDefaultToolkit().removeAWTEventListener(this);
	}

	private boolean leftOnTrigger(MouseEvent event) {
		return event.getComponent() == trigger && SwingUtilities.isLeftMouseButton(event);
	}

	private static Window focusedWindow() {
		return KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusedWindow();
	}

	private void showPopup() {
		trace("showBefore", EventQueue.getCurrentEvent());
		popup.show(trigger, 0, trigger.getHeight());
		trace("showAfter", EventQueue.getCurrentEvent());
	}
}

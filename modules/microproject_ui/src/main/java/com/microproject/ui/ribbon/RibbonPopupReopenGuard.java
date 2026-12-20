/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.ribbon;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.EventQueue;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

/**
 * Makes a second click on the control that opened a ribbon popup close the popup, as in
 * Microsoft Project, instead of closing and immediately reopening it.
 *
 * <p>Swing cancels a showing popup on any mouse press outside it, the press on its own
 * invoker included, and the click that completes that press then runs the invoker's
 * action, which would show the popup again. The guard remembers the press that closed the
 * popup over the invoker and tells the opener not to show the popup for the click of that
 * same press. A later press, a press elsewhere and keyboard activation open it as before.</p>
 */
final class RibbonPopupReopenGuard extends MouseAdapter implements PopupMenuListener {
	private static final long NO_PRESS = Long.MIN_VALUE;

	private final Component invoker;
	/** {@link MouseEvent#getWhen()} of the press over the invoker that closed the popup. */
	private long closingPress = NO_PRESS;
	/** Set while the current press is the one that closed the popup. */
	private boolean suppressOpen;

	private RibbonPopupReopenGuard(Component invoker) {
		this.invoker = invoker;
	}

	/**
	 * Installs the guard for {@code popup}, opened by a click on {@code invoker}.
	 *
	 * @return the guard; the opener asks {@link #allowsOpen()} before showing the popup
	 */
	static RibbonPopupReopenGuard install(Component invoker, JPopupMenu popup) {
		RibbonPopupReopenGuard guard = new RibbonPopupReopenGuard(invoker);
		popup.addPopupMenuListener(guard);
		invoker.addMouseListener(guard);
		return guard;
	}

	/** Whether the click being handled may show the popup. */
	boolean allowsOpen() {
		return !suppressOpen;
	}

	@Override
	public void popupMenuWillBecomeVisible(PopupMenuEvent event) {
		closingPress = NO_PRESS;
		suppressOpen = false;
	}

	@Override
	public void popupMenuWillBecomeInvisible(PopupMenuEvent event) {
		popupClosedDuring(EventQueue.getCurrentEvent());
	}

	@Override
	public void popupMenuCanceled(PopupMenuEvent event) {
		popupClosedDuring(EventQueue.getCurrentEvent());
	}

	/** Records {@code event} when it is the mouse press over the invoker that closes the popup. */
	void popupClosedDuring(AWTEvent event) {
		if (event instanceof MouseEvent mouse && mouse.getID() == MouseEvent.MOUSE_PRESSED && isOverInvoker(mouse)) {
			closingPress = mouse.getWhen();
		}
	}

	private boolean isOverInvoker(MouseEvent mouse) {
		if (mouse.getSource() instanceof Component source
			&& (source == invoker || SwingUtilities.isDescendingFrom(source, invoker))) {
			return true;
		}
		// The event the queue is dispatching names the window, not the lightweight
		// control under the pointer, so compare screen positions.
		if (!invoker.isShowing()) {
			return false;
		}
		Point point = new Point(mouse.getXOnScreen(), mouse.getYOnScreen());
		SwingUtilities.convertPointFromScreen(point, invoker);
		return invoker.contains(point);
	}

	@Override
	public void mousePressed(MouseEvent event) {
		suppressOpen = closingPress != NO_PRESS && event.getWhen() == closingPress;
		closingPress = NO_PRESS;
	}

	@Override
	public void mouseReleased(MouseEvent event) {
		if (suppressOpen) {
			// The click runs the action on this release; clear afterwards so that keyboard
			// activation and the next click open the popup again.
			SwingUtilities.invokeLater(() -> suppressOpen = false);
		}
	}
}

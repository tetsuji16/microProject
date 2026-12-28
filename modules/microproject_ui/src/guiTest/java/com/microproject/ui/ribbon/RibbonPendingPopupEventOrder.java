/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.BorderLayout;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

import com.microproject.ui.testsupport.GuiAcceptanceSupport;

/**
 * Deterministic delivered Java events, not native-input evidence. A real focused
 * window supplies the owner, while a controlled focus request keeps the group
 * opening pending until the exact cancellation sequence has been delivered.
 */
final class RibbonPendingPopupEventOrder {
    private RibbonPendingPopupEventOrder() {}

    static void verify() throws Exception {
        Fixture fixture = onEdt(Fixture::new);
        try {
            GuiAcceptanceSupport.await(() -> KeyboardFocusManager.getCurrentKeyboardFocusManager()
                    .getFocusedWindow() == fixture.frame,
                "pending-order fixture did not acquire its own window focus");
            onEdt(() -> {
                if (!fixture.old.isFocusOwner()) assertTrue(fixture.old.requestFocusInWindow());
                return null;
            });
            GuiAcceptanceSupport.await(fixture.old::isFocusOwner,
                "pending-order fixture did not acquire its own previous focus");

            // Second press before focus, focus arrives before second release.
            fixture.firstClick();
            fixture.press(fixture.trigger, 2);
            onEdt(() -> {
                fixture.trigger.granted = true;
                fixture.policy.focusGained(new FocusEvent(fixture.trigger, FocusEvent.FOCUS_GAINED));
                assertTrue(fixture.pending(), "focus between second press and release must not reopen");
                assertEquals(0, fixture.popup.shows);
                return null;
            });
            fixture.release(fixture.trigger, 2);
            fixture.assertCanceledAndReopen("second delivered release");

            // Escape is delivered to the existing focus owner while the open is pending.
            fixture.firstClick();
            fixture.keyEscape();
            fixture.assertCanceledAndReopen("delivered Escape");

            // An outside press also invalidates the pending open, with no stale focus callback.
            fixture.firstClick();
            fixture.press(fixture.old, 1);
            fixture.release(fixture.old, 1);
            fixture.assertCanceledAndReopen("delivered outside click");
        } finally {
            onEdt(() -> {
                fixture.popup.setVisible(false);
                // Disposing the owner also exercises production listener cleanup if
                // a test assertion failed before the normal cancelling event.
                fixture.frame.dispose();
                return null;
            });
        }
    }

    private static final class Fixture {
        final JFrame frame = new JFrame("Delivered group popup order");
        final JButton old = new JButton("Previous focus");
        final DeferredFocusButton trigger = new DeferredFocusButton();
        final RecordedPopup popup = new RecordedPopup();
        final CollapsedGroupPopupOpen policy = new CollapsedGroupPopupOpen(trigger, popup);

        Fixture() {
            frame.add(old, BorderLayout.WEST);
            frame.add(trigger, BorderLayout.EAST);
            // Remove native focus/button UI side effects from the synthetic input
            // fixture. The tested production toggle receives exactly one Action on
            // each delivered release, while EventQueue still supplies that release
            // as the current event and global AWT listeners observe both edges.
            for (var listener : trigger.getMouseListeners()) trigger.removeMouseListener(listener);
            trigger.addActionListener(RibbonControlPopups.popupToggle(trigger, popup, policy));
            trigger.addMouseListener(new MouseAdapter() {
                @Override public void mouseReleased(MouseEvent event) { trigger.doClick(0); }
            });
            frame.pack();
            frame.setLocationRelativeTo(null);
            frame.setAlwaysOnTop(true);
            frame.setVisible(true);
            frame.toFront();
            frame.requestFocus();
        }

        boolean pending() {
            return Arrays.asList(trigger.getFocusListeners()).contains(policy);
        }

        void firstClick() throws Exception {
            int requests = onEdt(() -> {
                assertFalse(pending());
                assertFalse(popup.isShowing());
                trigger.granted = false;
                popup.shows = 0;
                assertTrue(old.isFocusOwner(), "the actual previous focus must still belong to the fixture");
                return trigger.requests;
            });
            press(trigger, 1);
            release(trigger, 1);
            onEdt(() -> {
                assertEquals(requests + 1, trigger.requests, "first release must defer for focus");
                assertTrue(pending(), "production pending listener was not installed");
                assertEquals(0, popup.shows, "opening was supposed to be pending");
                return null;
            });
        }

        void assertCanceledAndReopen(String reason) throws Exception {
            onEdt(() -> {
                assertFalse(pending(), reason + " must remove the production pending listener");
                assertEquals(0, popup.shows, reason + " must not open the pending group");
                trigger.granted = true;
                policy.focusGained(new FocusEvent(trigger, FocusEvent.FOCUS_GAINED));
                assertEquals(0, popup.shows, reason + " must also ignore a stale focus callback");
                return null;
            });
            press(trigger, 1);
            release(trigger, 1);
            onEdt(() -> {
                assertTrue(popup.isShowing(), reason + " must not swallow the next distinct click");
                assertEquals(1, popup.shows);
                popup.setVisible(false);
                return null;
            });
        }

        void press(JButton button, int count) throws Exception {
            mouse(button, MouseEvent.MOUSE_PRESSED, count);
        }

        void release(JButton button, int count) throws Exception {
            mouse(button, MouseEvent.MOUSE_RELEASED, count);
        }

        private void mouse(JButton button, int type, int count) throws Exception {
            var event = new MouseEvent(button, type, System.currentTimeMillis(), 0,
                10, 10, 10, 10, count, false, MouseEvent.BUTTON1);
            deliver(event);
        }

        void keyEscape() throws Exception {
            deliver(new KeyEvent(old, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0,
                KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED));
            deliver(new KeyEvent(old, KeyEvent.KEY_RELEASED, System.currentTimeMillis(), 0,
                KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED));
        }

        private void deliver(java.awt.AWTEvent event) throws Exception {
            Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(event);
            SwingUtilities.invokeAndWait(() -> {});
        }
    }

    private static final class DeferredFocusButton extends JButton {
        boolean granted;
        int requests;
        DeferredFocusButton() { super("Open group"); }
        @Override public boolean isFocusOwner() { return granted; }
        @Override public boolean requestFocusInWindow() { requests++; return true; }
    }

    /** Only the visual show/cancel surface is replaced, not the pending/toggle policy. */
    private static final class RecordedPopup extends JPopupMenu {
        boolean shown;
        int shows;
        @Override public boolean isVisible() { return shown; }
        @Override public boolean isShowing() { return shown; }
        @Override public void show(java.awt.Component opener, int x, int y) { setVisible(true); }
        @Override public void setVisible(boolean value) {
            if (shown == value) return;
            if (value) { firePopupMenuWillBecomeVisible(); shown = true; shows++; }
            else { firePopupMenuWillBecomeInvisible(); shown = false; }
        }
    }

    private static <T> T onEdt(Callable<T> operation) throws Exception {
        FutureTask<T> result = new FutureTask<>(operation);
        SwingUtilities.invokeAndWait(result);
        return result.get();
    }
}

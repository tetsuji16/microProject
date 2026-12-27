/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.ribbon;

import java.awt.AWTEvent;
import java.awt.EventQueue;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.util.ArrayDeque;

import javax.swing.AbstractButton;
import javax.swing.JPopupMenu;
import javax.swing.MenuSelectionManager;

/** Temporary, opt-in synthetic CI trace; no I/O or user data while gestures dispatch. */
final class RibbonPopupDiagnosticTrace {
    private static final boolean requested = "true".equals(System.getenv("GUI_RIBBON_POPUP_TRACE"));
    private static final ArrayDeque<String> lines = new ArrayDeque<>();
    private static final AWTEventListener listener = event -> record("AWT", null, null, event, "");
    private static boolean active;
    private static long started;
    private static int sequence;

    static boolean active() { return active; }

    static void start() {
        if (!requested) return;
        if (!EventQueue.isDispatchThread() || active) throw new IllegalStateException("trace must start on EDT once");
        lines.clear();
        sequence = 0;
        started = System.nanoTime();
        active = true;
        Toolkit.getDefaultToolkit().addAWTEventListener(listener, AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK
            | AWTEvent.FOCUS_EVENT_MASK | AWTEvent.WINDOW_FOCUS_EVENT_MASK);
    }

    static String stop() {
        if (!active) return null;
        if (!EventQueue.isDispatchThread()) throw new IllegalStateException("trace must stop on EDT");
        active = false;
        Toolkit.getDefaultToolkit().removeAWTEventListener(listener);
        return String.join("\n", lines) + "\n";
    }

    static String id(Object value) {
        return value == null ? "-" : value.getClass().getSimpleName() + "@" + Integer.toHexString(System.identityHashCode(value));
    }

    static void record(String phase, AbstractButton trigger, JPopupMenu popup, AWTEvent event, String detail) {
        if (!active) return;
        if (lines.size() == 512) lines.removeFirst();
        var focus = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        String source = event == null ? "-" : id(event.getSource());
        String info = "";
        if (event instanceof MouseEvent mouse)
            info = " when=" + mouse.getWhen() + " button=" + mouse.getButton()
                + " count=" + mouse.getClickCount() + " at=" + mouse.getXOnScreen() + "," + mouse.getYOnScreen()
                + " consumed=" + mouse.isConsumed();
        else if (event instanceof FocusEvent f)
            info = " temporary=" + f.isTemporary() + " opposite=" + id(f.getOppositeComponent());
        else if (event instanceof KeyEvent k) info = " keyCode=" + k.getKeyCode() + " consumed=" + k.isConsumed();
        else if (event instanceof WindowEvent w) info = " opposite=" + id(w.getOppositeWindow());
        lines.addLast(++sequence + " +" + (System.nanoTime() - started) / 1000 + "us " + phase
            + " event=" + id(event) + "/" + (event == null ? "-" : String.valueOf(event.getID()))
            + " source=" + source + " current=" + id(EventQueue.getCurrentEvent()) + info
            + " trigger=" + id(trigger) + " popup=" + id(popup)
            + " visible=" + (popup != null && popup.isVisible()) + " showing=" + (popup != null && popup.isShowing())
            + " focus=" + id(focus.getFocusOwner()) + " focusedWindow=" + id(focus.getFocusedWindow())
            + " menuDepth=" + MenuSelectionManager.defaultManager().getSelectedPath().length
            + " " + detail);
    }

    private RibbonPopupDiagnosticTrace() {}
}

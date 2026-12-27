/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.testsupport;

import java.awt.AWTEvent;
import java.awt.Dialog;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.WindowEvent;
import java.time.Duration;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;

/** A bounded receipt for a newly opened modal test fixture, not a physical-input retry. */
public final class ModalDialogReadiness {
    private ModalDialogReadiness() {}

    public static <T extends Dialog> T open(Class<T> dialogType, Runnable opener, Duration budget) throws Exception {
        CompletableFuture<T> opened = new CompletableFuture<>();
        Set<Window> existing = Collections.newSetFromMap(new IdentityHashMap<>());
        AtomicBoolean armed = new AtomicBoolean();
        Toolkit toolkit = Toolkit.getDefaultToolkit();
        AWTEventListener listener = event -> {
            if (armed.get() && event instanceof WindowEvent windowEvent && windowEvent.getID() == WindowEvent.WINDOW_OPENED
                    && windowEvent.getWindow().getClass() == dialogType && !existing.contains(windowEvent.getWindow())) {
                T dialog = dialogType.cast(windowEvent.getWindow());
                if (dialog.isDisplayable() && dialog.isShowing() && dialog.isModal()) opened.complete(dialog);
                else opened.completeExceptionally(new AssertionError("The new dialog is not a showing modal window"));
            }
        };
        toolkit.addAWTEventListener(listener, AWTEvent.WINDOW_EVENT_MASK);
        try {
            SwingUtilities.invokeLater(() -> {
                if (opened.isDone()) return; // The bounded wait expired before the EDT could start.
                try {
                    for (Window window : Window.getWindows()) {
                        if (window.getClass() == dialogType && window.isShowing())
                            throw new AssertionError("A previous " + dialogType.getSimpleName() + " is still open");
                        existing.add(window);
                    }
                    armed.set(true);
                    if (opened.isDone()) return;
                    opener.run(); // A modal show returns only when the dialog closes.
                    if (!opened.isDone()) opened.completeExceptionally(
                        new AssertionError("The modal opener returned without opening its dialog"));
                } catch (RuntimeException | Error failure) {
                    opened.completeExceptionally(failure);
                    throw failure;
                }
            });
            return await(opened, budget, dialogType.getSimpleName() + " WINDOW_OPENED");
        } finally {
            armed.set(false);
            opened.cancel(false); // Do not start an unprocessed opener after a timeout.
            toolkit.removeAWTEventListener(listener);
        }
    }

    /** Wait for the actual receipt, distinguishing no opening from a thrown constructor. */
    static <T> T await(CompletableFuture<T> receipt, Duration budget, String description) throws InterruptedException {
        try {
            return receipt.get(budget.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException timeout) {
            throw new AssertionError("Timed out after " + budget + " waiting for " + description, timeout);
        } catch (ExecutionException failure) {
            throw new AssertionError("Failed while opening " + description, failure.getCause());
        }
    }
}

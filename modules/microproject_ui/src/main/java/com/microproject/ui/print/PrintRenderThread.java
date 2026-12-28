/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.print;

import java.awt.EventQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.function.Supplier;

/**
 * Serializes Swing-backed page preparation and painting on the EDT.
 * The caller owns its graphics until the operation has actually completed.
 */
final class PrintRenderThread {
    private PrintRenderThread() { }

    static <T> T call(Supplier<T> operation) {
        if (EventQueue.isDispatchThread()) return operation.get();
        var task = new FutureTask<>(operation::get);
        EventQueue.invokeLater(task);
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    return task.get();
                } catch (InterruptedException interruption) {
                    // A queued or executing paint still owns the graphics; do not let the
                    // waiting writer dispose them until the EDT operation has returned.
                    interrupted = true;
                } catch (ExecutionException failure) {
                    Throwable cause = failure.getCause();
                    if (cause instanceof RuntimeException exception) throw exception;
                    if (cause instanceof Error error) throw error;
                    throw new IllegalStateException(cause);
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    static void run(Runnable operation) {
        call(() -> { operation.run(); return null; });
    }
}

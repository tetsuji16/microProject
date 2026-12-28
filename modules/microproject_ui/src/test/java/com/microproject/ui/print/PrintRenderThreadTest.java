/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.print;

import static org.junit.jupiter.api.Assertions.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class PrintRenderThreadTest {
    @Test
    void interruptedWriterCannotDisposeGraphicsBeforeItsPagePaintCompletes() throws Exception {
        var entered = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        var returned = new CountDownLatch(1);
        var interrupted = new AtomicBoolean();
        var painted = new AtomicBoolean();
        var failure = new AtomicReference<Throwable>();
        Thread writer = Thread.ofPlatform().daemon().start(() -> {
            try {
                PrintRenderThread.run(() -> {
                    assertTrue(SwingUtilities.isEventDispatchThread());
                    entered.countDown();
                    try {
                        assertTrue(finish.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException e) {
                        throw new AssertionError(e);
                    }
                    painted.set(true);
                });
                assertTrue(painted.get());
                interrupted.set(Thread.currentThread().isInterrupted());
            } catch (Throwable t) {
                failure.set(t);
            } finally { returned.countDown(); }
        });
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            writer.interrupt();
            assertFalse(returned.await(200, TimeUnit.MILLISECONDS), "writer released graphics while EDT still owns them");
        } finally { finish.countDown(); }
        assertTrue(returned.await(5, TimeUnit.SECONDS));
        assertNull(failure.get());
        assertTrue(interrupted.get(), "interruption receipt was lost");
    }

    @Test
    void uncheckedFailureRetainsIdentityAndNestedRenderingRunsInline() {
        var failure = new IllegalStateException("paint failed");
        assertSame(failure, assertThrows(IllegalStateException.class, () ->
            PrintRenderThread.run(() -> PrintRenderThread.run(() -> { throw failure; }))));
    }
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.testsupport;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Dialog;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class ModalDialogReadinessTest {
    @Test
    void delayedEdtReceiptCanOutliveTheInteractionPollWithoutBeingLost() throws Exception {
        // Scale the two budgets down for a fast unit test. Keep EDT delivery
        // deterministically blocked by a latch, not by an assumed sleep.
        // The headful Preferences test separately verifies the real WindowEvent.
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch waiting = new CountDownLatch(1);
        CompletableFuture<String> receipt = new CompletableFuture<>();
        try (var worker = Executors.newSingleThreadExecutor()) {
            SwingUtilities.invokeLater(() -> {
                held.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("EDT release was not delivered");
                    receipt.complete("opened");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    receipt.completeExceptionally(error);
                } catch (AssertionError failure) {
                    receipt.completeExceptionally(failure);
                }
            });
            try {
                assertTrue(held.await(5, TimeUnit.SECONDS));
                assertThrows(AssertionError.class, () -> TestAwait.awaitTrue(receipt::isDone,
                    Duration.ofMillis(30), "old interaction poll"));
                assertFalse(receipt.isDone());
                var ready = worker.submit(() -> {
                    waiting.countDown();
                    return ModalDialogReadiness.await(receipt, Duration.ofSeconds(5), "modal fixture");
                });
                assertTrue(waiting.await(5, TimeUnit.SECONDS));
                assertFalse(ready.isDone(), "initialization must not be treated as readiness");
                release.countDown();
                assertEquals("opened", ready.get(5, TimeUnit.SECONDS));
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void aTimedOutQueuedEdtOpenerDoesNotStartLater() throws Exception {
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean invoked = new AtomicBoolean();
        SwingUtilities.invokeLater(() -> {
            held.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("EDT release was not delivered");
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            assertTrue(held.await(5, TimeUnit.SECONDS));
            AssertionError timeout = assertThrows(AssertionError.class, () -> ModalDialogReadiness.open(
                Dialog.class, () -> invoked.set(true), Duration.ofMillis(30)));
            assertInstanceOf(TimeoutException.class, timeout.getCause());
        } finally {
            release.countDown();
        }
        SwingUtilities.invokeAndWait(() -> {});
        assertFalse(invoked.get(), "a fixture that timed out before the EDT started must not open later");
    }

    @Test
    void missingOrFailedReceiptStillFailsClosed() {
        AssertionError timeout = assertThrows(AssertionError.class, () -> ModalDialogReadiness.await(
            new CompletableFuture<>(), Duration.ofMillis(30), "modal fixture"));
        assertInstanceOf(TimeoutException.class, timeout.getCause());

        var failed = new CompletableFuture<String>();
        IllegalStateException construction = new IllegalStateException("fixture construction failed");
        failed.completeExceptionally(construction);
        AssertionError error = assertThrows(AssertionError.class, () ->
            ModalDialogReadiness.await(failed, Duration.ofSeconds(1), "modal fixture"));
        assertSame(construction, error.getCause());
    }
}

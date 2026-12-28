/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JButton;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;

import org.junit.jupiter.api.Test;

class TestAwaitEdtTest {
    @Test
    void modelOnlyObservationCanSeeTheMiddleOfAnEdtTransactionButSettledObservationCannot() throws Exception {
        AtomicBoolean dependencyPresent = new AtomicBoolean(true);
        AtomicReference<JTable> grid = new AtomicReference<>();
        AtomicReference<JButton> remove = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            grid.set(new JTable(new DefaultTableModel(new Object[][]{{"linked task"}}, new Object[]{"Predecessor"})));
            remove.set(new JButton("Remove"));
        });
        CountDownLatch modelRemoved = new CountDownLatch(1);
        CountDownLatch finishRefresh = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            dependencyPresent.set(false);
            modelRemoved.countDown();
            awaitLatch(finishRefresh);
            ((DefaultTableModel) grid.get().getModel()).setRowCount(0);
            remove.get().setEnabled(false);
        });
        try {
            assertTrue(modelRemoved.await(5, TimeUnit.SECONDS));
            // Deliberately reproduce the old cross-thread oracle, while the EDT
            // transaction is held between model mutation and component refresh.
            TestAwait.awaitTrue(() -> !dependencyPresent.get(), Duration.ofSeconds(1), "model gone");
            assertThrows(AssertionError.class, () -> assertEquals(0, grid.get().getRowCount()));
            assertTrue(remove.get().isEnabled());
        } finally {
            finishRefresh.countDown();
        }
        TestAwait.awaitTrueOnEdt(() -> {
            assertTrue(SwingUtilities.isEventDispatchThread());
            return !dependencyPresent.get() && grid.get().getRowCount() == 0 && !remove.get().isEnabled();
        }, Duration.ofSeconds(5), "settled delete");
    }

    @Test
    void permanentStaleRowAndWrongButtonStateFailClosed() throws Exception {
        AtomicReference<JTable> grid = new AtomicReference<>();
        AtomicReference<JButton> remove = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            grid.set(new JTable(new DefaultTableModel(new Object[][]{{"link"}}, new Object[]{"Predecessor"})));
            remove.set(new JButton("Remove"));
        });
        var settled = (java.util.function.BooleanSupplier) () -> grid.get().getRowCount() == 0 && !remove.get().isEnabled();
        assertThrows(AssertionError.class, () -> TestAwait.awaitTrueOnEdt(settled, Duration.ofMillis(100), "stale row"));
        SwingUtilities.invokeAndWait(() -> ((DefaultTableModel) grid.get().getModel()).setRowCount(0));
        assertThrows(AssertionError.class, () -> TestAwait.awaitTrueOnEdt(settled, Duration.ofMillis(100), "enabled Remove"));
        SwingUtilities.invokeAndWait(() -> remove.get().setEnabled(false));
        TestAwait.awaitTrueOnEdt(settled, Duration.ofSeconds(5), "settled row and button");
    }

    @Test
    void blockedEdtDoesNotRunAnExpiredQueuedObservation() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean sampled = new AtomicBoolean();
        SwingUtilities.invokeLater(() -> {
            entered.countDown();
            awaitLatch(release);
        });
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertThrows(AssertionError.class, () -> TestAwait.awaitTrueOnEdt(
                    () -> { sampled.set(true); return true; }, Duration.ofMillis(100), "blocked EDT"));
        } finally {
            release.countDown();
        }
        SwingUtilities.invokeAndWait(() -> {});
        assertFalse(sampled.get(), "expired callback must not run after the test has failed");
    }

    @Test
    void observationFailureIsNotRetried() throws Exception {
        AssertionError cause = new AssertionError("bad component");
        assertSame(cause, assertThrows(AssertionError.class, () -> TestAwait.awaitTrueOnEdt(
                () -> { throw cause; }, Duration.ofSeconds(5), "failed assertion")));
        SwingUtilities.invokeAndWait(() -> assertThrows(IllegalStateException.class, () ->
                TestAwait.awaitTrueOnEdt(() -> true, Duration.ofSeconds(1), "nested EDT await")));
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS), "controlled EDT transaction did not finish");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }
}

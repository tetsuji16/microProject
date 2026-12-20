package com.microproject.job;

import static org.junit.jupiter.api.Assertions.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class JobQueuePendingCancellationTest {
    @Test void closingQueueCancelsAdmittedWorkBeforeItsWorkerStarts() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        JobQueue queue = new JobQueue("document-close", true) {
            @Override public boolean tryBeginCriticalSection(Job job) {
                if ("pending".equals(job.getName())) entered.countDown();
                return super.tryBeginCriticalSection(job);
            }
        };
        Job owner = new Job(queue, "owner", "Owner", false);
        Job waiting = new Job(queue, "pending", "Pending", false);
        AtomicInteger calls = new AtomicInteger(), completions = new AtomicInteger();
        CountDownLatch done = new CountDownLatch(1);
        waiting.addRunnable(new JobRunnable("must not run after close") {
            @Override public Object run() { calls.incrementAndGet(); return null; }
        });
        waiting.addCompletionRunnable(() -> { completions.incrementAndGet(); done.countDown(); });
        queue.beginCriticalSection(owner);
        Thread scheduler = new Thread(() -> queue.schedule(waiting));
        try {
            scheduler.start();
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertEquals(Thread.State.NEW, waiting.getState());
            assertTrue(queue.hasExecutingJobs());
            queue.cancel();
            queue.cancel();
        } finally {
            queue.endCriticalSection(owner);
            scheduler.join(5000);
        }
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals(0, calls.get(), "closed document queue must not run pending work");
        assertEquals(1, completions.get());
        assertFalse(queue.hasExecutingJobs());
    }
}

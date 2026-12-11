/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package com.microproject.job;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

class MutexInterruptTest {
	@Test
	void lockIsNotReentrantAndOneUnlockWakesOneWaiter() throws Exception {
		Mutex mutex = new Mutex();
		assertTrue(mutex.lock());
		assertFalse(mutex.lock(), "the mutex is a one-value latch; a second lock reports that it was already locked");
		assertTrue(mutex.isLocked());

		CountDownLatch acquired = new CountDownLatch(1);
		Thread waiter = new Thread(() -> {
			mutex.waitAndLock();
			acquired.countDown();
		});
		waiter.start();
		assertFalse(acquired.await(200, TimeUnit.MILLISECONDS), "a waiter must stay blocked while the latch is locked");

		mutex.unlock();
		assertTrue(acquired.await(5000, TimeUnit.MILLISECONDS), "one unlock must wake the waiter");
		waiter.join(5000);
		assertFalse(waiter.isAlive());
		assertTrue(mutex.isLocked(), "waitAndLock takes the latch, so it stays locked after the waiter returns");
		mutex.unlock();
		assertFalse(mutex.isLocked());
	}

	@Test
	void unlockWithoutLockingIsIgnored() {
		Mutex mutex = new Mutex();
		mutex.unlock();
		assertFalse(mutex.isLocked());
	}

	@Test
	void waitUntilUnlockedReturnsImmediatelyWhenUnlocked() {
		Mutex mutex = new Mutex();
		mutex.waitUntilUnlocked();
		assertFalse(mutex.isLocked(), "waitUntilUnlocked must not take the latch");
		assertTrue(mutex.lock(), "the latch stays available after waitUntilUnlocked returns");
	}

	@Test
	void waitUntilUnlockedKeepsWaitingThroughInterruptAndDoesNotTakeTheLatch() throws Exception {
		Mutex mutex = new Mutex();
		mutex.lock();
		AtomicBoolean interruptedAfter = new AtomicBoolean();
		CountDownLatch returned = new CountDownLatch(1);
		Thread waiter = new Thread(() -> {
			mutex.waitUntilUnlocked();
			interruptedAfter.set(Thread.currentThread().isInterrupted());
			returned.countDown();
		});
		waiter.start();
		waiter.join(200);
		waiter.interrupt();
		waiter.join(200);
		assertTrue(waiter.isAlive(), "interrupt must not release the wait");
		assertFalse(returned.await(200, TimeUnit.MILLISECONDS));
		mutex.unlock();
		assertTrue(returned.await(5000, TimeUnit.MILLISECONDS));
		waiter.join(5000);
		assertTrue(interruptedAfter.get(), "the interrupt flag is restored once the wait ends");
		assertFalse(mutex.isLocked(), "waitUntilUnlocked must not take the latch");
	}

	@Test
	void waitAndLockRestoresInterruptStatusAfterAcquiring() throws Exception {
		Mutex mutex = new Mutex();
		mutex.lock();
		AtomicBoolean interruptedAfter = new AtomicBoolean();
		Thread waiter = new Thread(() -> {
			mutex.waitAndLock();
			interruptedAfter.set(Thread.currentThread().isInterrupted());
		});
		waiter.start();
		waiter.join(200);
		waiter.interrupt();
		waiter.join(200);
		assertTrue(waiter.isAlive(), "interrupt must not release the wait");
		mutex.unlock();
		waiter.join(5000);
		assertFalse(waiter.isAlive());
		assertTrue(interruptedAfter.get());
	}
}

/*******************************************************************************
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
 *******************************************************************************/
package com.microproject.job;

import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * A binary latch used to hand work between threads: it holds one value, it is not
 * reentrant, and it has no owner, so any thread may {@link #unlock()} it.
 * {@link #lock()} does not wait; it reports whether this call changed the state.
 * Use {@link #waitAndLock()} to wait for and take the latch (#1891).
 *
 * <p>The internal mutual exclusion is a {@link ReentrantLock} with a
 * {@link Condition} (#2022). The latch itself stays a one-value semaphore: a
 * second {@link #lock()} on a thread that already holds it reports
 * {@code false} instead of reentering, and releasing the latch does not release
 * it once per nested {@code lock()} call because no nesting is counted.
 */
public class Mutex {
	private final ReentrantLock lock = new ReentrantLock();
	private final Condition unlocked = lock.newCondition();
	private final String name;
	private boolean locked = false;

	public Mutex(){
		this("Mutex");
	}
	public Mutex(String name){
		this.name=name;
	}

	public String getName(){
		return name;
	}

	public void waitUntilUnlocked(){
		lock.lock();
		try {
			while (locked)
				unlocked.await(); // respects interrupt; on interrupt, preserve flag and return
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return;
		} finally {
			lock.unlock();
		}
	}

	public void waitAndLock(){
		lock.lock();
		try {
			while (locked)
				unlocked.awaitUninterruptibly();
			locked=true;
		} finally {
			lock.unlock();
		}
	}

	/**
	 * Sets the latch without waiting.
	 *
	 * @return {@code true} if this call locked it, {@code false} if it was already locked
	 */
	public boolean lock(){
		lock.lock();
		try {
			if (locked)
				return false;
			locked=true;
			return true;
		} finally {
			lock.unlock();
		}
	}

	public void unlock(){
		lock.lock();
		try {
			if (locked){
				locked=false;
				unlocked.signalAll();
			}
		} finally {
			lock.unlock();
		}
	}

	public boolean isLocked(){
		lock.lock();
		try {
			return locked;
		} finally {
			lock.unlock();
		}
	}

}

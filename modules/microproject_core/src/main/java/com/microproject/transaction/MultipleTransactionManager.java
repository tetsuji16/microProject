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
package com.microproject.transaction;

import java.util.concurrent.atomic.AtomicInteger;

import com.microproject.document.Document;
import com.microproject.util.ListenerRegistry;


/**
 * Takes care of notifying the creation or deletion of objects.
 * <p>
 * Each manager belongs to one document (project, resource pool or calendar catalog) and keeps
 * the nesting depth of that document's transactions. The depth used to be one unsynchronized
 * static counter shared by every document and thread (#1889): a transaction left open on one
 * document hid another document's final end, so its suspended schedule never recalculated, and
 * concurrent fires from the EDT and worker jobs lost updates. The only depth-sensitive listener
 * is the project's {@code CriticalPath}, registered on its own project's manager; the intended
 * project and resource-pool nesting (for example in {@code AssignmentService}) brackets each
 * document with its own begin/end pair, so that project still reaches its final end only when its
 * outermost end fires. The depth and the id counter are updated under a lock; listeners are
 * notified outside it so a listener cannot block another document's transaction.
 */
public class MultipleTransactionManager {
	private static final AtomicInteger counter = new AtomicInteger();
	private int depth;
	private final ListenerRegistry<MultipleTransaction.Listener> listeners = new ListenerRegistry<>();

	/** Returns this document's open transaction nesting depth. */
	public synchronized int getDepth() {
		return depth;
	}

    // This methods allows classes to register for MultipleTransactions
    public void addListener(MultipleTransaction.Listener listener) {
		listeners.add(listener);
    }

    // This methods allows classes to unregister for MultipleTransactions
    public void removeListener(MultipleTransaction.Listener listener) {
		listeners.remove(listener);
    }
    
/**
 * Fire either the beginning or the end of a long transaction
 * @param source the source of the event
 * @param id if 0 an new one will be generated and returned
 * @param begin true if transaction start
 * @return id generated if begin, or same is input
 */    
    public int fire(Document source, int id, boolean begin) {
    	if (id == 0)
			id = counter.incrementAndGet();
		int eventDepth;
		synchronized (this) {
			eventDepth = begin ? ++depth : --depth;
		}
		MultipleTransaction evt = MultipleTransaction.getInstance(source,id, begin, eventDepth);
		java.util.List<MultipleTransaction.Listener> snapshot = listeners.snapshot();
		Throwable failure = notifyListeners(snapshot, evt);
		if (failure != null && begin) {
			int rollbackDepth;
			synchronized (this) {
				rollbackDepth = --depth;
			}
			MultipleTransaction rollback = MultipleTransaction.getInstance(source, id, false, rollbackDepth);
			failure = appendFailure(failure, notifyListeners(snapshot, rollback));
		}
		if (failure instanceof Error error) throw error;
		if (failure instanceof RuntimeException runtime) throw runtime;
		if (failure != null) throw new IllegalStateException("Multiple transaction observer failed", failure);
        return id;
    }

	private Throwable notifyListeners(java.util.List<MultipleTransaction.Listener> snapshot, MultipleTransaction event) {
		Throwable failure = null;
		for (MultipleTransaction.Listener listener : snapshot) {
			try { listener.multipleTransaction(event); }
			catch (RuntimeException | Error current) { failure = appendFailure(failure, current); }
		}
		return failure;
	}

	private Throwable appendFailure(Throwable current, Throwable next) {
		if (next == null) return current;
		if (current == null) return next;
		if (current != next) current.addSuppressed(next);
		return current;
	}
}

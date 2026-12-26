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
package com.microproject.document;

import com.microproject.association.Association;
import com.microproject.field.Field;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.NormalTask;
import com.microproject.undo.NodeUndoInfo;
import com.microproject.util.DeferredEventBatch;
import com.microproject.util.ListenerRegistry;
import java.util.List;
import java.util.function.Predicate;


/**
 *
 */
public class ObjectEventManager {
    private final ListenerRegistry<ObjectEvent.Listener> listeners = new ListenerRegistry<>();
    private final DeferredEventBatch<EventFacts> batch = new DeferredEventBatch<>(
        "No object-event batch is active", "Invalid object-event checkpoint");

    private volatile Predicate<Runnable> unbatchedPublication;

    /**
     * Installs the owner's boundary for facts fired outside its commands. The boundary runs the
     * given notification inside a command of its own and returns true, or returns false when the
     * calling thread already owns a batch or no command can be run yet.
     */
    public void setUnbatchedPublication(Predicate<Runnable> unbatchedPublication) {
        this.unbatchedPublication = unbatchedPublication;
    }

    /** Defers observer callbacks until a surrounding model transaction commits. */
    public void beginBatch() {
        batch.begin();
    }

    /** Number of deferred facts currently waiting in this nested batch stack. */
    public int pendingEventCount() {
        return batch.pendingCount();
    }

    /** Discards facts added after an atomic command's checkpoint without affecting its parent batch. */
    public void discardPendingEventsAfter(int checkpoint) {
        batch.discardAfter(checkpoint);
    }

    /** Whether this batch contains a fact for the exact object identity after the supplied checkpoint. */
    public boolean hasPendingEventFor(Object object, int afterCount) {
        return batch.anyFrom(afterCount, facts -> facts.object == object);
    }

    /** Publishes deferred events on commit, or releases them without notifying observers on rollback. */
    public void endBatch(boolean publish) {
        publishBatch(detachBatch(publish));
    }

    /** Detaches one completed outer batch without invoking observer callbacks. */
    public PendingBatch detachBatch(boolean publish) {
        DeferredEventBatch.Detached<EventFacts> detached = batch.detach(publish, facts -> facts);
        return detached == null ? null : new PendingBatch(detached.events(), detached.publish());
    }

    /** Publishes a batch detached after its model revision was committed. */
    public void publishBatch(PendingBatch batch) {
        publishBatch(batch, -1L);
    }

    /** Publishes detached facts with the exact revision committed with their event batch. */
    public void publishBatch(PendingBatch batch, long publicationRevision) {
        publishBatch(batch, publicationRevision, null);
    }

    /** Publishes detached facts together with the complete change set of their command. */
    public void publishBatch(PendingBatch batch, long publicationRevision, DomainChangeSet changeSet) {
        if (batch == null) return;
        if (!batch.publish) return;
        Throwable failure = null;
        for (EventFacts facts : batch.events) {
            try {
                ObjectEvent event = ObjectEvent.getInstance(facts.source, facts.object,
                    facts.eventType, facts.info);
                if (event == null) throw new IllegalStateException("Could not allocate an object event");
                event.setField(facts.field);
                event.setPublicationRevision(publicationRevision);
                event.setChangeSet(changeSet);
                dispatch(event, facts.reconciledBy, facts.followed);
            } catch (Throwable current) {
                if (failure == null) failure = current;
                else failure.addSuppressed(current);
            }
        }
        if (failure instanceof Error error) throw error;
        if (failure instanceof RuntimeException runtime) throw runtime;
        if (failure != null) throw new IllegalStateException("Deferred object-event publication failed", failure);
    }

    public static final class PendingBatch {
        private final List<EventFacts> events;
        private final boolean publish;

        private PendingBatch(List<EventFacts> events, boolean publish) {
            this.events = events;
            this.publish = publish;
        }

        public boolean isPublishable() {
            return publish;
        }

        public boolean needsScheduling(ObjectEvent.Listener scheduler) {
            return events.stream().anyMatch(f -> scheduler == null || f.reconciledBy != scheduler);
        }

        public boolean hasEvents() {
            return !events.isEmpty();
        }

        /** The changed objects of this batch, in the order their facts were recorded. */
        public List<DomainChangeSet.Change> changes() {
            return events.stream().map(f -> new DomainChangeSet.Change(f.object, f.eventType, f.field)).toList();
        }
    }

    private record EventFacts(Object source, Object object, int eventType,
        NodeUndoInfo info, Field field, ObjectEvent.Listener reconciledBy, boolean followed) { }

    /** Whether a deferred fact still waits for the owning scheduler. */
    public boolean needsScheduling(ObjectEvent.Listener scheduler) {
        return batch.anyFrom(0, f -> f.reconciledBy != scheduler);
    }

    /** Replay this command's deferred facts only to the owning scheduler, outside the batch monitor. */
    public void replayForScheduling(int checkpoint, ObjectEvent.Listener scheduler) {
        var pending = new java.util.ArrayList<EventFacts>();
        batch.rewriteAfter(checkpoint, f -> { pending.add(f); return f; });
        for (var f : pending) {
            if (f.reconciledBy == scheduler) continue;
            var event = ObjectEvent.getInstance(f.source, f.object, f.eventType, f.info);
            event.setField(f.field);
            scheduler.objectChanged(event);
        }
    }

    /**
     * Lets the model listeners follow every deferred fact, including the facts they add themselves.
     * Publication skips them for these facts. A fact whose listener fails stays open for publication.
     */
    public void settleModelListeners() {
        var followers = listeners.snapshot().stream().filter(ObjectEvent.ModelListener.class::isInstance).toList();
        if (followers.isEmpty()) return;
        EventFacts f;
        for (int next = 0; (f = batch.pendingAt(next)) != null; next++) {
            if (f.followed) continue;
            var event = ObjectEvent.getInstance(f.source, f.object, f.eventType, f.info);
            event.setField(f.field);
            for (ObjectEvent.Listener follower : followers) follower.objectChanged(event);
            batch.replacePendingAt(next, f,
                new EventFacts(f.source, f.object, f.eventType, f.info, f.field, f.reconciledBy, true));
        }
    }

    /** A complete pre-commit recalculation already consumed these facts for this scheduler only. */
    public void markReconciledAfter(int checkpoint, ObjectEvent.Listener scheduler) {
        markReconciled(checkpoint, Integer.MAX_VALUE, scheduler);
    }

    /** As {@link #markReconciledAfter}, but leaves facts recorded at or after {@code end} to their own pass. */
    public void markReconciled(int checkpoint, int end, ObjectEvent.Listener scheduler) {
        int[] index = { checkpoint };
        batch.rewriteAfter(checkpoint, f -> index[0]++ >= end ? f
            : new EventFacts(f.source, f.object, f.eventType, f.info, f.field, scheduler, f.followed));
    }

    // This methods allows classes to register for ObjectEvents
    public void addListener(ObjectEvent.Listener listener) {
        listeners.add(listener);
    }

    // This methods allows classes to unregister for ObjectEvents
    public void removeListener(ObjectEvent.Listener listener) {
        listeners.remove(listener);
    }



    public void fireCreateEvent(Object source, Object object) {
    	fire(source,object,ObjectEvent.CREATE,null);
    }
	
    public void fireCreateEvent(Object source, Object object, NodeUndoInfo info) {
    	fire(source,object,ObjectEvent.CREATE,info);
    }
    
    public void fireDeleteEvent(Object source, Object object) {
    	fire(source,object,ObjectEvent.DELETE,null);
    }

    public void fireDeleteEvent(Object source, Object object, NodeUndoInfo info) {
    	fire(source,object,ObjectEvent.DELETE,info);
    }

    
    public void fireUpdateEvent(Object source, Object object) {
    	fire(source,object,ObjectEvent.UPDATE,null);
    }
    
    public void fireUpdateEvent(Object source, Object object, NodeUndoInfo info) {
    	fire(source,object,ObjectEvent.UPDATE,info);
    }

    public void fireUpdateEvent(Object source, Object object, Field field) {
    	ObjectEvent evt = ObjectEvent.getInstance(source,object,ObjectEvent.UPDATE,null);
    	evt.setField(field);
    	fire(evt);
    	
		if (object instanceof NormalTask task && field.isApplicable(Assignment.class)) { // fix for bug 258
			for (Association assignment : task.getAssignments()) {
				fireUpdateEvent(source, assignment, field);
			}
		}
    }
	
	
    
    private void fire(Object source, Object object, int eventType, NodeUndoInfo info) {
    	ObjectEvent evt = ObjectEvent.getInstance(source,object,eventType,info);
    	fire(evt);
    }
    
    public void fire(ObjectEvent evt) {
        Predicate<Runnable> boundary = unbatchedPublication;
        if (boundary == null || !boundary.test(() -> deferOrDispatch(evt))) deferOrDispatch(evt);
    }

    private void deferOrDispatch(ObjectEvent evt) {
        boolean deferred = batch.tryDefer(() -> new EventFacts(evt.getSource(), evt.getObject(), evt.getType(),
            evt.getInfo(), evt.getField(), null, false));
        if (!deferred) dispatch(evt, null, false);
    }

    private void dispatch(ObjectEvent evt, ObjectEvent.Listener reconciledBy, boolean followed) {
        for (ObjectEvent.Listener listener : listeners.snapshot())
            if (listener != reconciledBy && !(followed && listener instanceof ObjectEvent.ModelListener))
                listener.objectChanged(evt);
    }
}

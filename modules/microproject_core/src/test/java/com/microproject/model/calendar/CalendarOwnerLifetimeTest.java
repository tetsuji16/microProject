/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.calendar;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.document.Document;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.transaction.ModelMemento;
import com.microproject.undo.DataFactoryUndoController;

class CalendarOwnerLifetimeTest {
    @Test
    void liveBacklinksAreIdentityDistinctAndARejectedMutationRestoresThem() {
        WorkingCalendar calendar = WorkingCalendar.getInstance();
        var first = new EqualUser();
        var second = new EqualUser();
        assertEquals(first, second);
        assertNotSame(first, second);
        calendar.addObjectUsing(first);
        calendar.addObjectUsing(first);
        calendar.addObjectUsing(second);
        assertEquals(2, calendar.getObjectsUsing().size());
        var before = ModelMemento.capture(List.of(calendar), 32);
        calendar.removeObjectUsing(first);
        assertEquals(1, calendar.getObjectsUsing().size());
        assertTrue(calendar.getObjectsUsing().contains(second));
        assertFalse(calendar.getObjectsUsing().contains(first));
        before.restore();
        assertEquals(2, calendar.getObjectsUsing().size());
        assertTrue(calendar.getObjectsUsing().contains(first));
        assertTrue(calendar.getObjectsUsing().contains(second));
        calendar.removeObjectUsing(second);
        assertTrue(calendar.getObjectsUsing().contains(first));
        assertFalse(calendar.getObjectsUsing().contains(second));
    }

    @Test
    void sharedDefaultCalendarDoesNotOwnAbandonedProjectsOrDerivedCalendars() throws Exception {
        var service = CalendarService.getInstance();
        WorkingCalendar base = service.getDefaultInstance();
        ReferenceQueue<Object> collected = new ReferenceQueue<>();
        List<WeakReference<Object>> abandoned = new ArrayList<>();
        for (int i = 0; i < 32; i++) addAbandoned(base, collected, abandoned);

        // The current resource pool and live project remain strongly owned. The
        // old default calendar used to retain every discarded fixture.
        Project live = project("live calendar owner");
        WorkingCalendar liveDerived = WorkingCalendar.getInstanceBasedOn(base);
        var liveUser = new EqualUser();
        liveDerived.addObjectUsing(liveUser);
        assertTrue(base.getObjectsUsing().contains(live));
        assertTrue(service.getDerivedCalendars().stream().anyMatch(calendar -> calendar == liveDerived));

        awaitCollected(abandoned, collected);
        assertTrue(base.getObjectsUsing().contains(live));
        assertTrue(service.getDerivedCalendars().stream().anyMatch(calendar -> calendar == liveDerived));
        assertTrue(liveDerived.getObjectsUsing().contains(liveUser));
        // Keep these objects alive throughout collection, even under an optimizing JIT.
        Reference.reachabilityFence(live);
        Reference.reachabilityFence(liveDerived);
        Reference.reachabilityFence(liveUser);
    }

    private static void addAbandoned(WorkingCalendar base, ReferenceQueue<Object> queue,
            List<WeakReference<Object>> references) {
        Project abandoned = project("discarded calendar owner");
        assertTrue(base.getObjectsUsing().contains(abandoned));
        WorkingCalendar derived = WorkingCalendar.getInstanceBasedOn(base);
        var user = new EqualUser();
        derived.addObjectUsing(user);
        assertTrue(derived.getObjectsUsing().contains(user));
        references.add(new WeakReference<>(abandoned, queue));
        references.add(new WeakReference<>(derived, queue));
        references.add(new WeakReference<>(user, queue));
        abandoned.dispose();
    }

    private static Project project(String name) {
        var undo = new DataFactoryUndoController();
        Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
        project.initialize(false, false);
        return project;
    }

    private static void awaitCollected(List<? extends WeakReference<?>> references,
            ReferenceQueue<?> queue) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (references.stream().anyMatch(reference -> reference.get() != null) && System.nanoTime() < deadline) {
            System.gc();
            queue.remove(100);
        }
        long remaining = references.stream().filter(reference -> reference.get() != null).count();
        assertEquals(0L, remaining, "calendar registries still retain abandoned owners/derived calendars");
    }

    /** Two user objects with intentionally equal value semantics but different ownership identities. */
    private static final class EqualUser implements HasCalendar {
        @Override public void setWorkCalendar(WorkCalendar calendar) { }
        @Override public WorkCalendar getWorkCalendar() { return null; }
        @Override public WorkCalendar getEffectiveWorkCalendar() { return null; }
        @Override public Document invalidateCalendar() { return null; }
        @Override public boolean equals(Object other) { return other instanceof EqualUser; }
        @Override public int hashCode() { return 1; }
    }
}

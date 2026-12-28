/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.model.resource.ResourcePool;
import com.microproject.node.model.NodeModel;
import com.microproject.schedule.ScheduleEvent;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.undo.EditSupport;
import com.microproject.util.Environment;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;

/** #3783: one broken withdrawal cannot strand another owner or the mutation coordinator. */
class CommandWithdrawalFailureTest {
    private record Entry(Project project, NormalTask task, DataFactoryUndoController history, long revision) { }

    private static Entry document(String name) {
        var undo = new DataFactoryUndoController();
        Project p = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
        p.initialize(false, false);
        p.setName(name);
        p.setFileName(name + ".mpo");
        NormalTask task = p.createScriptedTask();
        task.setName(name);
        p.recalculate();
        p.markSaved();
        undo.clear();
        return new Entry(p, task, undo, p.getMutationState().revision());
    }

    private void rename(Entry entry, String name) {
        var model = entry.project().getTaskModel();
        try {
            model.setFieldValue(Configuration.getFieldFromId("Field.name"), model.search(entry.task()),
                this, name, null, NodeModel.NORMAL);
        } catch (com.microproject.field.FieldParseException unexpected) {
            throw new AssertionError(unexpected);
        }
    }

    /** Inject the actual EditSupport.withdraw failure at the already-reserved, exact live group. */
    private static void poisonWithdrawal(Entry entry) {
        try {
            var queueField = EditSupport.class.getDeclaredField("committed");
            queueField.setAccessible(true);
            var support = entry.history().getEditSupport();
            var queue = (Deque<?>) queueField.get(support);
            assertEquals(1, queue.size(), "one deferred real edit group");
            Object group = queue.getFirst();
            var publications = group.getClass().getDeclaredField("publications");
            publications.setAccessible(true);
            assertEquals(1, publications.getInt(group), "inject only a failed withdrawal, not a missing group");
            publications.setInt(group, 0);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    @Test
    void rollbackContinuesAcrossRepeatedFailuresAndIndependentRevisionRestore() {
        var previous = new java.util.concurrent.atomic.AtomicLong();
        var broken = new java.util.concurrent.atomic.AtomicLong();
        var sound = new java.util.concurrent.atomic.AtomicLong();
        var actions = new ArrayList<String>();
        RuntimeException repeated = new IllegalStateException("repeated withdrawal failure");
        RuntimeException restoreFailure = new IllegalStateException("revision restore failure");
        ProjectMutationState.coordinated(() -> {
            ProjectMutationState.coordinatedRevision(previous, previous::incrementAndGet, previous::set);
            ProjectMutationState.publishAfterAllScopes(() -> actions.add("previous"));
            var checkpoint = ProjectMutationState.checkpoint();
            ProjectMutationState.coordinatedRevision(broken, broken::incrementAndGet, ignored -> { throw restoreFailure; });
            ProjectMutationState.coordinatedRevision(sound, sound::incrementAndGet, sound::set);
            ProjectMutationState.publishAfterAllScopes(() -> actions.add("not published"), () -> actions.add("withdraw first"));
            ProjectMutationState.publishAfterAllScopes(() -> actions.add("not published"), () -> {
                actions.add("withdraw second");
                throw repeated;
            });
            ProjectMutationState.publishAfterAllScopes(() -> actions.add("not published"), () -> {
                actions.add("withdraw third");
                throw repeated;
            });
            Throwable actual = assertThrows(RuntimeException.class, () -> ProjectMutationState.rollback(checkpoint));
            assertSame(repeated, actual);
            assertEquals(List.of(restoreFailure), List.of(actual.getSuppressed()));
            assertEquals(List.of("withdraw third", "withdraw second", "withdraw first"), actions);
            assertEquals(1L, previous.get(), "owner committed before checkpoint stays untouched");
            assertEquals(0L, sound.get(), "other rollback revision restores despite failure");
            assertEquals(1L, broken.get(), "a failed restoration is not reported as successful");
        });
        assertEquals(List.of("withdraw third", "withdraw second", "withdraw first", "previous"), actions);
        assertFalse(ProjectMutationState.isCoordinatorHeldByCurrentThread());
    }

    @Test
    void nestedUndoWithdrawalFailureStillReleasesOtherGroupsAndTheCoordinator() throws Exception {
        Entry a = document("A"), b = document("B"), d = document("D");
        Entry priorC = document("C");
        rename(priorC, "C-preexisting");
        Entry c = new Entry(priorC.project(), priorC.task(), priorC.history(), priorC.project().getMutationState().revision());
        assertTrue(c.history().canUndo());
        int oldCEditCount = c.history().getEditNames().size();
        var participants = List.of(a, b, c);
        List<String> published = new ArrayList<>();
        Object marker = new Object();
        for (Entry entry : List.of(a, b, c, d)) {
            entry.project().addScheduleListener(event -> {
                if (event.getSource() == marker) published.add(entry.task().getName());
            });
        }
        // D is a prior independent committed edit in the same outer coordinator, outside A's checkpoint.
        RuntimeException primary = new IllegalStateException("outer command refused");
        boolean oldBatch = Environment.isBatchMode();
        boolean oldClient = Environment.isClientSide();
        var presenterField = Alert.class.getDeclaredField("presenter");
        presenterField.setAccessible(true);
        var oldPresenter = (AlertPresenter) presenterField.get(null);
        List<String> warnings = new ArrayList<>();
        Alert.setPresenter(new AlertPresenter() {
            @Override public void warn(Object message, Object parent) { }
            @Override public void error(Object message, Object parent) { warnings.add(String.valueOf(message)); }
            @Override public int confirmYesNo(Object message) { return Alert.NO_OPTION; }
            @Override public int confirm(Object message) { return Alert.CANCEL_OPTION; }
            @Override public boolean okCancel(Object message) { return false; }
            @Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
        });
        Environment.setClientSide(true);
        Environment.setBatchMode(false);
        try {
            Throwable received = assertThrows(RuntimeException.class, () -> ProjectMutationState.coordinated(() -> {
                d.project().runModelMutation(mark -> {
                    mark.run();
                    rename(d, "D-committed");
                    d.project().fireScheduleChanged(marker, ScheduleEvent.SCHEDULE);
                    return true;
                });
                a.project().runModelMutation(mark -> {
                    mark.run();
                    rename(a, "A-rejected");
                    c.project().runModelMutation(inner -> {
                        inner.run();
                        rename(c, "C-rejected");
                        c.project().fireScheduleChanged(marker, ScheduleEvent.SCHEDULE);
                        return true;
                    });
                    b.project().runModelMutation(inner -> {
                        inner.run();
                        rename(b, "B-rejected");
                        b.project().fireScheduleChanged(marker, ScheduleEvent.SCHEDULE);
                        return true;
                    });
                    assertTrue(c.history().getEditSupport().hasPendingHistory());
                    assertTrue(b.history().getEditSupport().hasPendingHistory());
                    poisonWithdrawal(b); // B runs before C during reverse withdrawal.
                    throw primary;
                });
            }));

            assertSame(primary, received, "keep the original command failure");
            assertTrue(List.of(received.getSuppressed()).stream().anyMatch(error ->
                "Undo publication already completed".equals(error.getMessage())), "report exact withdrawal failure");
            assertFalse(ProjectMutationState.isCoordinatorHeldByCurrentThread(), "outer mutation lock must be released");
            assertEquals(List.of("D-committed"), published);
            for (Entry entry : participants) {
                String name = entry.project().getFileName().replace(".mpo", "");
                assertEquals(entry == c ? "C-preexisting" : name, entry.task().getName());
                assertEquals(entry.revision(), entry.project().getMutationState().revision());
                // A failed withdrawal makes the affected command uncertain, as with an incomplete memento restore.
                assertTrue(entry.project().isContentUncertain());
                assertTrue(entry.project().isReadOnly());
                assertTrue(entry.project().keepsLastGoodState(entry.project().getFileName()));
            }
            assertEquals(3, warnings.size(), "the affected participants each receive one uncertainty notification");
            for (Entry entry : participants)
                assertTrue(warnings.contains(com.microproject.i18n.Messages.format("Message.contentUncertain",
                    entry.project().getName())));
            assertFalse(c.history().getEditSupport().hasPendingHistory(), "the later withdrawal must complete");
            assertEquals(oldCEditCount, c.history().getEditNames().size(), "the earlier history survives without the rejected nested edit");
            assertFalse(d.project().isContentUncertain());
            assertFalse(d.history().getEditSupport().hasPendingHistory());
            assertEquals(d.revision() + 1, d.project().getMutationState().revision());
            assertEquals("D-committed", d.task().getName());
            assertTrue(d.history().canUndo());
            try (var worker = Executors.newSingleThreadExecutor()) {
                worker.submit(() -> {
                    d.history().undo();
                    assertEquals("D", d.task().getName());
                    d.history().redo();
                    assertEquals("D-committed", d.task().getName());
                }).get(5, TimeUnit.SECONDS);
            }
        } finally {
            Environment.setBatchMode(oldBatch);
            Environment.setClientSide(oldClient);
            Alert.setPresenter(oldPresenter);
        }
    }
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.transaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.configuration.Configuration;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.model.NodeModel;
import com.microproject.schedule.ScheduleEvent;
import com.microproject.undo.DataFactoryUndoController;

/** #3778: an observer's repeated exception cannot strand another document's committed history. */
class CoordinatedPublicationFailureTest {
    private record Entry(Project project, NormalTask task, DataFactoryUndoController history, long initialRevision) { }

    private static Entry document(String name) {
        var history = new DataFactoryUndoController();
        var project = Project.createProject(ResourcePool.createRourcePool(name, history), history);
        project.initialize(false, false);
        var task = project.createScriptedTask();
        task.setName(name);
        project.recalculate();
        history.clear();
        return new Entry(project, task, history, project.getMutationState().revision());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void committedDocumentsFinishPublicationAndUndoEvenWhenTwoObserversFail(boolean sameInstance) throws Exception {
        var documents = List.of(document("A"), document("B"), document("C"));
        RuntimeException first = new IllegalStateException("first observer");
        RuntimeException second = sameInstance ? first : new IllegalStateException("second observer");
        var delivered = new ArrayList<String>();
        Object publicationMarker = new Object();
        var observers = new ArrayList<com.microproject.schedule.ScheduleEventListener>();
        for (int i = 0; i < documents.size(); i++) {
            int index = i;
            com.microproject.schedule.ScheduleEventListener observer = event -> {
                if (event.getSource() != publicationMarker) return;
                delivered.add(List.of("A", "B", "C").get(index));
                if (index == 0) throw first;
                if (index == 1) throw second;
            };
            observers.add(observer);
            documents.get(i).project().addScheduleListener(observer);
        }
        try {
            RuntimeException actual = assertThrows(RuntimeException.class, () ->
                ProjectMutationState.coordinated(() -> {
                    for (Entry entry : documents) {
                        try {
                            entry.project().runModelCommand(markApplied -> {
                                var model = entry.project().getTaskModel();
                                markApplied.run();
                                model.setFieldValue(Configuration.getFieldFromId("Field.name"), model.search(entry.task()),
                                    this, "changed-" + entry.task().getName(), null, NodeModel.NORMAL);
                                entry.project().fireScheduleChanged(publicationMarker, ScheduleEvent.SCHEDULE);
                                return true;
                            }, Boolean.TRUE::equals, changed -> changed);
                        } catch (com.microproject.field.FieldParseException impossible) {
                            throw new AssertionError(impossible);
                        }
                    }
                }));
            assertSame(first, actual);
            assertEquals(sameInstance ? List.of() : List.of(second), List.of(actual.getSuppressed()));
            assertEquals(List.of("A", "B", "C"), delivered);
            for (int i = 0; i < documents.size(); i++) {
                Entry entry = documents.get(i);
                assertEquals(entry.initialRevision() + 1, entry.project().getMutationState().revision());
                assertEquals("changed-" + List.of("A", "B", "C").get(i), entry.task().getName());
                assertFalse(entry.history().getEditSupport().hasPendingHistory());
                assertTrue(entry.history().canUndo());
            }
        } finally {
            for (int i = 0; i < documents.size(); i++)
                documents.get(i).project().removeScheduleListener(observers.get(i));
        }
        // Re-enter from a different thread after the failing publication, and exercise actual Undo/Redo.
        try (var worker = Executors.newSingleThreadExecutor()) {
            worker.submit(() -> {
                for (int i = 0; i < documents.size(); i++) {
                    Entry entry = documents.get(i);
                    String name = List.of("A", "B", "C").get(i);
                    entry.history().undo();
                    assertEquals(name, entry.task().getName());
                    entry.history().redo();
                    assertEquals("changed-" + name, entry.task().getName());
                    assertEquals(entry.initialRevision() + 3, entry.project().getMutationState().revision());
                }
            }).get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void repeatedPublicationFactoryFailurePreservesOtherFactoryAndQueuedWork() {
        var state = new ProjectMutationState();
        var received = new ArrayList<String>();
        RuntimeException first = new IllegalStateException("same factory failure");
        try (var scope = state.begin()) {
            scope.publishAfterAllScopes(() -> received.add("already queued"));
            scope.afterCommitRevision(revision -> { throw first; });
            scope.afterCommitRevision(revision -> { throw first; });
            scope.afterCommitRevision(revision -> () -> received.add("last factory"));
            scope.commit(true);
            assertSame(first, assertThrows(RuntimeException.class, scope::close));
        }
        assertEquals(List.of("already queued", "last factory"), received);
        assertEquals(1L, state.revision());
        assertFalse(ProjectMutationState.isCoordinatorHeldByCurrentThread());
    }
}

/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;
import java.lang.reflect.Field;
import com.microproject.document.ObjectSelectionEventManager;
import com.microproject.model.task.Project;
import com.microproject.util.ListenerRegistry;
import org.junit.jupiter.api.Test;

class DocumentFrameSelectionLifetimeTest {
    private static boolean registered(Project project, DocumentFrame frame) throws Exception {
        Field field = ObjectSelectionEventManager.class.getDeclaredField("listeners");
        field.setAccessible(true);
        var registry = (ListenerRegistry<?>) field.get(project.getObjectSelectionEventManager());
        return registry.snapshot().stream().anyMatch(listener -> listener == frame);
    }

    @Test
    void committedCloseReleasesOnlyTheRetiredFrame() throws Exception {
        try (var owner = new HeadlessDocumentFixture("Owner A", "Owner B");
             var other = new HeadlessDocumentFixture("Other A", "Other B")) {
            HeadlessDocumentFixture.onEdt(() -> {
                assertTrue(registered(owner.project, owner.frame));
                assertTrue(registered(other.project, other.frame));
                owner.manager.closeProjectFrame(owner.project);
                assertNull(owner.frame.getProject());
                assertFalse(registered(owner.project, owner.frame));
                assertTrue(registered(other.project, other.frame));
                other.project.getObjectSelectionEventManager().fire(this, other.task(1));
                assertTrue(other.frame.getActiveSpreadSheet().getSelectedNodes().stream()
                    .anyMatch(node -> node.getImpl() == other.task(1)));
            });
        }
    }

    @Test
    void workspaceRebuildReleasesOldRegistrationAndPreservesReplacement() throws Exception {
        try (var owner = new HeadlessDocumentFixture("First", "Second")) {
            owner.close();
            var manager = new java.util.concurrent.atomic.AtomicReference<GraphicManager>();
            var replacement = new java.util.concurrent.atomic.AtomicReference<DocumentFrame>();
            boolean oldLook = com.microproject.util.Environment.isNewLook();
            com.microproject.util.Environment.setNewLook(true);
            try {
                HeadlessDocumentFixture.onEdt(() -> {
                    assertFalse(registered(owner.project, owner.frame));
                    assertNull(owner.frame.getProject());
                    var created = new GraphicManager(new javax.swing.JPanel());
                    manager.set(created);
                    created.setFrameManager(new com.microproject.ui.frame.workspace.DefaultFrameManager(
                        new javax.swing.JPanel(), new javax.swing.JPanel(), created));
                    var frame = created.addProjectFrame(owner.project);
                    replacement.set(frame);
                    frame.activateGanttView();
                });
                // Complete the normal deferred view activation before exercising or retiring it.
                HeadlessDocumentFixture.onEdt(() -> {
                    var frame = replacement.get();
                    assertTrue(registered(owner.project, frame));
                    owner.project.getObjectSelectionEventManager().fire(this, owner.task(1));
                    assertTrue(frame.getActiveSpreadSheet().getSelectedNodes().stream()
                        .anyMatch(node -> node.getImpl() == owner.task(1)));
                });
            } finally {
                try {
                    if (manager.get() != null)
                        HeadlessDocumentFixture.onEdt(() -> manager.get().cleanUpForWorkspaceRebuild());
                } finally {
                    com.microproject.util.Environment.setNewLook(oldLook);
                }
            }
        }
    }
}

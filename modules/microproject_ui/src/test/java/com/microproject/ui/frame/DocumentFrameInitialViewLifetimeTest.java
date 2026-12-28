/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JPanel;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.frame.workspace.DefaultFrameManager;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;
import org.junit.jupiter.api.Test;

class DocumentFrameInitialViewLifetimeTest {
    @Test
    void committedCloseBeforeInitialViewDeliveryNeverActivatesRetiredFrame() throws Exception {
        boolean previousLook = Environment.isNewLook();
        var manager = new AtomicReference<GraphicManager>();
        var retired = new AtomicReference<DocumentFrame>();
        var replacement = new AtomicReference<DocumentFrame>();
        var failure = new AtomicReference<Throwable>();
        var previousHandler = new AtomicReference<Thread.UncaughtExceptionHandler>();
        Environment.setNewLook(true);
        try {
            var undo = new DataFactoryUndoController();
            var project = Project.createProject(ResourcePool.createRourcePool("owner", undo), undo);
            project.initialize(false, false);
            project.createScriptedTask().setName("Task");
            project.recalculate();
            HeadlessDocumentFixture.onEdt(() -> {
                previousHandler.set(Thread.currentThread().getUncaughtExceptionHandler());
                Thread.currentThread().setUncaughtExceptionHandler((thread, error) -> failure.compareAndSet(null, error));
                JPanel host = new JPanel();
                var owner = new GraphicManager(host);
                manager.set(owner);
                owner.setFrameManager(new DefaultFrameManager(host, new JPanel(), owner));
                var frame = owner.addProjectFrame(project);
                retired.set(frame);
                // This is the committed-close endpoint, after admission/close approval.
                owner.closeProjectFrame(project);
                assertNull(frame.getProject());
                assertNull(frame.getGanttViewIfInitialized());
                var next = owner.addProjectFrame(project);
                replacement.set(next);
                assertNotSame(frame, next);
                assertSame(project, next.getProject());
                // Both queued initial activations must run after this EDT transaction.
            });
            HeadlessDocumentFixture.onEdt(() -> {
                assertNull(failure.get(), "retired initial view threw on the EDT");
                assertNull(retired.get().getGanttViewIfInitialized());
                assertNotNull(replacement.get().getGanttViewIfInitialized());
                assertTrue(replacement.get().isStandardGanttViewActive());
                assertSame(replacement.get(), manager.get().getCurrentFrame());
            });
        } finally {
            try {
                HeadlessDocumentFixture.onEdt(() -> {
                    if (manager.get() != null) manager.get().cleanUpForWorkspaceRebuild();
                });
            } finally {
                HeadlessDocumentFixture.onEdt(() -> {
                    Thread.currentThread().setUncaughtExceptionHandler(previousHandler.get());
                    Environment.setNewLook(previousLook);
                });
            }
        }
    }
}

/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JComboBox;
import javax.swing.UIManager;
import javax.swing.plaf.metal.MetalLookAndFeel;
import org.junit.jupiter.api.Test;
import com.microproject.ui.frame.workspace.DefaultFrameManager;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class ProjectSelectorLifetimeTest {
    /** Let ordinary queued view activation settle before the next simulated user action. */
    private static void settle() throws Exception {
        HeadlessDocumentFixture.onEdt(() -> {});
        HeadlessDocumentFixture.onEdt(() -> {});
    }

    private static final class EdtFailureGuard implements AutoCloseable {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        final CopyOnWriteArrayList<Throwable> failures = new CopyOnWriteArrayList<>();
        EdtFailureGuard() {
            Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
                if (thread.getName().startsWith("AWT-EventQueue")) failures.add(error);
                if (previous != null) previous.uncaughtException(thread, error);
            });
        }
        @Override public void close() throws Exception {
            try { settle(); }
            finally { Thread.setDefaultUncaughtExceptionHandler(previous); }
            assertTrue(failures.isEmpty(), () -> "Unexpected deferred EDT errors: " + failures);
        }
    }

    @Test
    void closingSelectedFrameKeepsReplacementAndReopeningDoesNotChangeComboSemantics() throws Exception {
        try (var guard = new EdtFailureGuard(); var fx = new HeadlessDocumentFixture("First")) {
            var manager = (DefaultFrameManager) fx.manager.getFrameManager();
            var first = fx.frame;
            var secondRef = new AtomicReference<DocumentFrame>();
            var thirdRef = new AtomicReference<DocumentFrame>();
            settle();
            HeadlessDocumentFixture.onEdt(() -> secondRef.set(fx.manager.addProjectFrame(project("Second"))));
            settle();
            var second = secondRef.get();
            HeadlessDocumentFixture.onEdt(() -> {
                var combo = (JComboBox<?>) manager.getProjectComboPanel().getComponent(0);
                assertSame(second, combo.getSelectedItem());
                manager.removeFrame(second);
                assertSame(first, combo.getSelectedItem());
                assertSame(first, manager.getActiveFrame());
                assertNotSame(second, combo.getEditor().getItem());
            });
            settle();
            HeadlessDocumentFixture.onEdt(() -> thirdRef.set(fx.manager.addProjectFrame(project("Third"))));
            settle();
            var third = thirdRef.get();
            HeadlessDocumentFixture.onEdt(() -> {
                var combo = (JComboBox<?>) manager.getProjectComboPanel().getComponent(0);
                assertSame(third, combo.getSelectedItem());
                combo.setSelectedItem(first);
                assertSame(first, manager.getActiveFrame());
            });
            settle();
            HeadlessDocumentFixture.onEdt(() -> {
                var combo = (JComboBox<?>) manager.getProjectComboPanel().getComponent(0);
                manager.removeFrame(third);
                assertSame(first, combo.getSelectedItem());
                assertSame(first, manager.getActiveFrame());
                assertNotSame(third, combo.getEditor().getItem());
            });
            settle();
        }
    }

    private static Project project(String name) {
        var undo = new DataFactoryUndoController();
        var result = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
        result.initialize(false, false);
        result.setName(name);
        return result;
    }

    @Test
    void closingLastFrameReleasesNoneditableMetalComboEditorItem() throws Exception {
        var oldLaf = UIManager.getLookAndFeel();
        try (var guard = new EdtFailureGuard()) {
            HeadlessDocumentFixture.onEdt(() -> UIManager.setLookAndFeel(new MetalLookAndFeel()));
            try (var fx = new HeadlessDocumentFixture("Only")) {
                settle();
                HeadlessDocumentFixture.onEdt(() -> {
                    var manager = (DefaultFrameManager) fx.manager.getFrameManager();
                    var combo = (JComboBox<?>) manager.getProjectComboPanel().getComponent(0);
                    assertFalse(combo.isEditable());
                    assertSame(fx.frame, combo.getSelectedItem());
                    assertSame(fx.frame, combo.getEditor().getItem());
                    manager.removeFrame(fx.frame);
                    assertEquals(0, combo.getItemCount());
                    assertNull(combo.getSelectedItem());
                    assertNotSame(fx.frame, combo.getEditor().getItem());
                    assertEquals("", combo.getEditor().getItem());
                });
                settle();
            }
        } finally {
            HeadlessDocumentFixture.onEdt(() -> UIManager.setLookAndFeel(oldLaf));
        }
    }
}

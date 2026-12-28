/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog.assignment;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.field.FieldParseException;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.undo.DataFactoryUndoController;

class ReplacementPaneLifecycleTest {
    @Test
    void oneShotPaneRebuildsWhileOpenAndReleasesOnlyItsOwnListenersAndCaches() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var undo = new DataFactoryUndoController();
            var pool = ResourcePool.createRourcePool("Replacement lifecycle", undo);
            var project = Project.createProject(pool, undo);
            project.initialize(false, false);
            AssignmentEntryPane reusable = null;
            AssignmentEntryPane oneShot = null;
            AssignmentEntryPane reopened = null;
            List<NodeModelCache> reusableCaches = new ArrayList<>();
            try {
                pool.createScriptedResource().setName("Initial");
                reusable = pane(project, false);
                oneShot = pane(project, true);
                assertTrue(subscribed(pool, reusable));
                assertTrue(subscribed(pool, oneShot));
                NodeModelCache firstCache = oneShot.cache;
                NodeModel initialModel = oneShot.assignmentModel;
                NodeModelCache reusableOld = reusable.cache;
                reusableCaches.add(reusableOld);
                insert(pool, "Open control");
                assertNotSame(initialModel, oneShot.assignmentModel, "live replacement pane must rebuild on insertion");
                assertNotSame(reusableOld, reusable.cache, "reusable assignment pane remains subscribed");
                reusableCaches.add(reusable.cache);
                assertTrue(subscribed(pool, oneShot));
                assertReleased(firstCache);
                NodeModel closedModel = oneShot.assignmentModel;
                NodeModelCache closedCache = oneShot.cache;
                NodeModel reusableModel = reusable.assignmentModel;
                oneShot.setVisible(false);
                oneShot.getParent().remove(oneShot);
                oneShot.closeReplacement();
                oneShot.closeReplacement(); // the static finally and direct dispose can both run
                assertFalse(subscribed(pool, oneShot));
                assertReleased(closedCache);
                assertTrue(subscribed(pool, reusable));
                insert(pool, "Added after close");
                assertSame(closedModel, oneShot.assignmentModel, "a closed replacement must never rebuild");
                assertNotSame(reusableModel, reusable.assignmentModel, "a reusable pane still follows actual resource insertion");
                reusableCaches.add(reusable.cache);
                // Even an already queued callback cannot resurrect the one-shot listener.
                oneShot.nodesInserted(null);
                assertSame(closedModel, oneShot.assignmentModel);
                assertFalse(subscribed(pool, oneShot));
                reopened = pane(project, true);
                assertTrue(subscribed(pool, reopened));
                NodeModel reopenedModel = reopened.assignmentModel;
                insert(pool, "Reopened control");
                assertNotSame(reopenedModel, reopened.assignmentModel);
                reusableCaches.add(reusable.cache);
                assertSame(closedModel, oneShot.assignmentModel);
                assertTrue(subscribed(pool, reusable));
                NodeModelCache reopenedCache = reopened.cache;
                reopened.closeReplacement();
                assertFalse(subscribed(pool, reopened));
                assertReleased(reopenedCache);
                assertTrue(subscribed(pool, reusable));
            } finally {
                if (reopened != null) reopened.closeReplacement();
                if (oneShot != null) oneShot.closeReplacement();
                // The test deliberately owns this standalone reusable fixture as well.
                if (reusable != null) {
                    pool.getResourceOutline().getHierarchy().removeHierarchyListener(reusable);
                    reusable.getSpreadSheet().cleanUp();
                    reusable.cache.close();
                }
                reusableCaches.forEach(NodeModelCache::close);
                project.dispose();
            }
        });
    }

    @Test
    void failedReplacementCacheConstructionReleasesTheAttachedHierarchyAndFreshReference() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var undo = new DataFactoryUndoController();
            var pool = ResourcePool.createRourcePool("Failed replacement", undo);
            var project = Project.createProject(pool, undo);
            project.initialize(false, false);
            JRootPane root = new JRootPane();
            CommonAssignmentDialog dialog = new CommonAssignmentDialog() {
                public JRootPane getRootPane() { return root; }
                public void setEditorButtonsVisible(boolean visible) { }
            };
            RuntimeException failure = new IllegalStateException("test transformer initialization failure");
            var pane = new AssignmentEntryPane(dialog, project, null, true, ignored -> { throw failure; });
            try {
                pool.createScriptedResource().setName("Initial");
                assertSame(failure, assertThrows(IllegalStateException.class, () -> pane.setProject(project)));
                // The one-shot modal finally still runs even when pack() fails partway through.
                pane.closeReplacement();
                assertFalse(subscribed(pool, pane));
                assertNotNull(pane.assignmentModel);
                assertTrue(Arrays.stream(pane.assignmentModel.getHierarchy().getHierarchyListeners())
                    .noneMatch(ReferenceNodeModelCache.class::isInstance), "failed creation must release the fresh owned reference too");
                NodeModel abandoned = pane.assignmentModel;
                insert(pool, "After failed creation");
                assertSame(abandoned, pane.assignmentModel);
            } finally {
                pane.closeReplacement();
                // If this test is run against an older version, clean up the leaked fixture reference.
                if (pane.assignmentModel != null) for (var listener : pane.assignmentModel.getHierarchy().getHierarchyListeners())
                    if (listener instanceof ReferenceNodeModelCache reference) reference.close();
                project.dispose();
            }
        });
    }

    private static AssignmentEntryPane pane(Project project, boolean replace) {
        JRootPane root = new JRootPane();
        CommonAssignmentDialog dialog = new CommonAssignmentDialog() {
            public JRootPane getRootPane() { return root; }
            public void setEditorButtonsVisible(boolean visible) { }
        };
        AssignmentEntryPane pane = new AssignmentEntryPane(dialog, project, null, replace, null);
        root.getContentPane().add(pane);
        pane.setProject(project);
        return pane;
    }

    static boolean subscribed(ResourcePool pool, AssignmentEntryPane pane) {
        return Arrays.stream(pool.getResourceOutline().getHierarchy().getHierarchyListeners()).anyMatch(listener -> listener == pane);
    }

    private static void assertReleased(NodeModelCache cache) {
        assertEquals(0, cache.getNodeModelListeners().length, "closed view listeners");
        assertTrue(Arrays.stream(cache.getModel().getHierarchy().getHierarchyListeners())
            .noneMatch(ReferenceNodeModelCache.class::isInstance), "closed owned reference must leave its replica hierarchy");
    }

    static void insert(ResourcePool pool, String name) {
        var model = pool.getResourceOutline();
        var node = model.newNode((Node) model.getRoot(), 1, NodeModel.NORMAL);
        try {
            model.replaceImplAndSetFieldValue(node, null, Configuration.getFieldFromId("Field.name"),
                ReplacementPaneLifecycleTest.class, name, null, NodeModel.NORMAL);
        } catch (FieldParseException ex) {
            throw new AssertionError(ex);
        }
        assertTrue(pool.getResourceList().stream().anyMatch(resource -> name.equals(resource.getName())));
    }
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2027 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.ui.view.views.GanttView;

/** The ribbon may rebuild during a document/view transition; it must not resurrect or query the old chart. */
class GanttCommandLifetimeTest {
    @Test
    void retiredChartIsNotACommandTargetAndTheNextDocumentStillWorks() throws Exception {
        try (var fixture = new HeadlessDocumentFixture("First")) {
            HeadlessDocumentFixture.onEdt(() -> {
                var manager = fixture.manager;
                var dropdown = new RibbonDropDownLists(manager);
                var first = fixture.frame;
                GanttView view = first.getGanttViewIfInitialized();
                assertSame(view, manager.getActiveGanttView());
                assertFalse(dropdown.choices(GraphicManager.RIBBON_TIMESCALE_ID).isEmpty());
                assertNotNull(dropdown.currentValue(GraphicManager.RIBBON_TIMESCALE_ID));
                try {
                    view.cleanUp();
                    // This is the interval in DocumentFrame.cleanUp: each hosted view is cleaned
                    // before the frame's slots are cleared and the frame is removed from the manager.
                    assertSame(first, manager.getCurrentFrame());
                    assertSame(view, first.getGanttViewIfInitialized());
                    assertNull(dropdown.currentValue(GraphicManager.RIBBON_TIMESCALE_ID));
                    assertTrue(dropdown.choices(GraphicManager.RIBBON_TIMESCALE_ID).isEmpty());
                    dropdown.select(GraphicManager.RIBBON_TIMESCALE_ID, 0);
                    assertNull(manager.getActiveGanttView());
                    assertFalse(first.canZoomIn());
                    assertFalse(first.canZoomOut());
                    assertEquals(-1, first.getScale());
                    assertSame(view, first.getGanttViewIfInitialized(), "ribbon observation cannot rebuild the retired Gantt");
                } finally {
                    // The fixture's normal teardown must not clean the already-retired view twice.
                    first.ganttView = null;
                    first.activeTopView = null;
                }
                var secondUndo = new DataFactoryUndoController();
                var secondProject = Project.createProject(ResourcePool.createRourcePool("second", secondUndo), secondUndo);
                secondProject.initialize(false, false);
                secondProject.createScriptedTask().setName("Second");
                secondProject.recalculate();
                var second = manager.addProjectFrame(secondProject);
                second.activateGanttView();
                assertSame(second, manager.getCurrentFrame());
                GanttView live = second.getGanttViewIfInitialized();
                assertSame(live, manager.getActiveGanttView());
                var labels = dropdown.choices(GraphicManager.RIBBON_TIMESCALE_ID);
                assertTrue(labels.size() > 1);
                secondProject.markSaved();
                secondUndo.clear();
                long revision = secondProject.getMutationState().revision();
                int original = live.getScale();
                int next = original == 0 ? 1 : original - 1;
                dropdown.select(GraphicManager.RIBBON_TIMESCALE_ID, next);
                assertEquals(next, live.getScale());
                assertEquals(labels.get(next), dropdown.currentValue(GraphicManager.RIBBON_TIMESCALE_ID));
                assertFalse(secondProject.needsSaving());
                assertFalse(secondUndo.canUndo());
                assertEquals(revision, secondProject.getMutationState().revision());
            });
        }
    }

    @Test
    void inactiveHostedChartIsNotQueriedOrCreatedFromAStaleViewId() throws Exception {
        try (var fixture = new HeadlessDocumentFixture("Task")) {
            HeadlessDocumentFixture.onEdt(() -> {
                var dropdown = new RibbonDropDownLists(fixture.manager);
                var chart = fixture.frame.getGanttViewIfInitialized();
                assertSame(chart, fixture.manager.getActiveGanttView());
                fixture.frame.deactivateTopView();
                assertNull(fixture.frame.getActiveTopView());
                assertTrue(GraphicManager.isGanttView(fixture.frame), "the retained view ID alone says Gantt");
                assertNull(dropdown.currentValue(GraphicManager.RIBBON_TIMESCALE_ID));
                assertTrue(dropdown.choices(GraphicManager.RIBBON_TIMESCALE_ID).isEmpty());
                assertSame(chart, fixture.frame.getGanttViewIfInitialized(), "the hidden chart is cached, not active");
                fixture.frame.activateGanttView();
                assertSame(chart, fixture.manager.getActiveGanttView());
                assertFalse(dropdown.choices(GraphicManager.RIBBON_TIMESCALE_ID).isEmpty());
            });
        }
    }
}

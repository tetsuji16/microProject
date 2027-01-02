/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;
import static com.microproject.ui.menu.MenuActionConstants.*;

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
                var command = new TimescaleCommands(manager);
                var first = fixture.frame;
                GanttView view = first.getGanttViewIfInitialized();
                assertSame(view, manager.getActiveGanttView());
                manager.setZoomButtons();
                assertTrue(enabled(manager, ACTION_SCROLL_TO_TODAY));
                assertTrue(enabled(manager, ACTION_FOLLOW_SELECTED_TASK));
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
                    assertFalse(command.chooseGanttScale(view, 0), "a modal result cannot use the retired chart");
                    assertNull(manager.getActiveGanttView());
                    assertFalse(first.canZoomIn());
                    assertFalse(first.canZoomOut());
                    assertEquals(-1, first.getScale());
                    assertZoomUnavailable(manager);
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
                manager.setZoomButtons();
                assertTrue(enabled(manager, ACTION_SCROLL_TO_TODAY));
                assertTrue(enabled(manager, ACTION_FOLLOW_SELECTED_TASK));
                var labels = dropdown.choices(GraphicManager.RIBBON_TIMESCALE_ID);
                assertTrue(labels.size() > 1);
                secondProject.markSaved();
                secondUndo.clear();
                long revision = secondProject.getMutationState().revision();
                int original = live.getScale();
                assertEquals(original > 2, live.canZoomIn(), "the supported finest zoom-in index is 2");
                assertEquals(original < live.getScaleCount() - 1, live.canZoomOut());
                assertTrue(live.canZoomOut() || live.canZoomIn());
                int next = live.canZoomOut() ? original + 1 : original - 1;
                assertNotEquals(original, next);
                assertFalse(command.chooseGanttScale(view, next), "a stale modal result must not edit the next document");
                assertEquals(original, live.getScale());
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
                var command = new TimescaleCommands(fixture.manager);
                var chart = fixture.frame.getGanttViewIfInitialized();
                assertSame(chart, fixture.manager.getActiveGanttView());
                fixture.frame.deactivateTopView();
                assertNull(fixture.frame.getActiveTopView());
                assertZoomUnavailable(fixture.manager);
                assertTrue(GraphicManager.isGanttView(fixture.frame), "the retained view ID alone says Gantt");
                assertNull(dropdown.currentValue(GraphicManager.RIBBON_TIMESCALE_ID));
                assertTrue(dropdown.choices(GraphicManager.RIBBON_TIMESCALE_ID).isEmpty());
                assertSame(chart, fixture.frame.getGanttViewIfInitialized(), "the hidden chart is cached, not active");
                assertFalse(command.chooseGanttScale(chart, 2));
                fixture.frame.activateGanttView();
                assertSame(chart, fixture.manager.getActiveGanttView());
                assertFalse(dropdown.choices(GraphicManager.RIBBON_TIMESCALE_ID).isEmpty());
                int original = chart.getScale();
                int next = chart.canZoomOut() ? original + 1 : original - 1;
                assertTrue(command.chooseGanttScale(chart, next));
                assertEquals(next, chart.getScale());
            });
        }
    }
    @Test
    void modalScaleChoiceCannotAffectAnotherLiveDocument() throws Exception {
        try (var fixture = new HeadlessDocumentFixture("First")) {
            HeadlessDocumentFixture.onEdt(() -> {
                var manager = fixture.manager;
                var command = new TimescaleCommands(manager);
                GanttView owner = fixture.frame.getGanttViewIfInitialized();
                int original = owner.getScale();
                int next = owner.canZoomOut() ? original + 1 : original - 1;

                var undo = new DataFactoryUndoController();
                var project = Project.createProject(ResourcePool.createRourcePool("second", undo), undo);
                project.initialize(false, false);
                project.createScriptedTask().setName("Second");
                project.recalculate();
                var other = manager.addProjectFrame(project);
                other.activateGanttView();
                GanttView otherView = other.getGanttViewIfInitialized();
                int otherScale = otherView.getScale();
                assertSame(other, manager.getCurrentFrame());
                assertFalse(command.chooseGanttScale(owner, next));
                assertEquals(original, owner.getScale());
                assertEquals(otherScale, otherView.getScale());

                manager.setCurrentFrame(fixture.frame);
                assertSame(owner, manager.getActiveGanttView());
                assertTrue(command.chooseGanttScale(owner, next));
                assertEquals(next, owner.getScale());
                assertEquals(otherScale, otherView.getScale());
            });
        }
    }

    @Test
    void zoomButtonsFollowTheActualGanttAndUpperLowerUsageStates() throws Exception {
        try (var fixture = new HeadlessDocumentFixture("Task")) {
            HeadlessDocumentFixture.onEdt(() -> {
                var manager = fixture.manager;
                var chart = fixture.frame.getGanttViewIfInitialized();
                manager.setZoomButtons();
                assertTrue(enabled(manager, ACTION_SCROLL_TO_TODAY));
                assertEquals(chart.canZoomIn(), enabled(manager, ACTION_ZOOM_IN));
                assertEquals(chart.canZoomOut(), enabled(manager, ACTION_ZOOM_OUT));
                fixture.frame.activateView(ACTION_TASK_USAGE);
                assertSame(chart, fixture.frame.getActiveTopView(), "lower Usage pane preserves the upper Gantt");
                assertInstanceOf(com.microproject.ui.view.views.UsageDetailView.class, fixture.frame.getActiveBottomView());
                manager.setZoomButtons();
                assertTrue(enabled(manager, ACTION_SCROLL_TO_TODAY));
                fixture.frame.activateView(ACTION_TASK_USAGE_DETAIL);
                var usage = assertInstanceOf(com.microproject.ui.view.views.UsageDetailView.class,
                    fixture.frame.getActiveTopView());
                manager.setZoomButtons();
                assertEquals(usage.canZoomIn(), enabled(manager, ACTION_ZOOM_IN));
                assertEquals(usage.canZoomOut(), enabled(manager, ACTION_ZOOM_OUT));
                assertEquals(usage.canZoomToProject(), enabled(manager, ACTION_ZOOM_ENTIRE_PROJECT));
                assertEquals(usage.canZoomToSelectedTasks(), enabled(manager, ACTION_ZOOM_SELECTED_TASKS));
                assertFalse(enabled(manager, ACTION_SCROLL_TO_TODAY));
                assertFalse(enabled(manager, ACTION_FOLLOW_SELECTED_TASK));
                assertNull(manager.getActiveGanttView());
                fixture.frame.activateGanttView();
                manager.setZoomButtons();
                assertSame(chart, manager.getActiveGanttView());
                assertTrue(enabled(manager, ACTION_SCROLL_TO_TODAY));
            });
        }
    }

    static void assertZoomUnavailable(GraphicManager manager) {
        manager.setZoomButtons();
        for (String action : java.util.List.of(ACTION_ZOOM_IN, ACTION_ZOOM_OUT, ACTION_ZOOM_SELECTED_TASKS,
                ACTION_ZOOM_ENTIRE_PROJECT, ACTION_SCROLL_TO_TODAY, ACTION_FOLLOW_SELECTED_TASK))
            assertFalse(enabled(manager, action), "retired or undisplayed view cannot enable " + action);
    }

    private static boolean enabled(GraphicManager manager, String action) {
        var target = manager.getMenuManager().getActionFromId(action);
        assertNotNull(target, "registered ribbon action " + action);
        return target.isEnabled();
    }

    @Test
    void queuedTimescalePopupChoiceStillBelongsToTheDocumentThatOpenedIt() throws Exception {
        try (var fixture = new HeadlessDocumentFixture("First")) {
            HeadlessDocumentFixture.onEdt(() -> {
                var manager = fixture.manager;
                var source = new RibbonDropDownLists(manager);
                GanttView owner = fixture.frame.getGanttViewIfInitialized();
                int firstScale = owner.getScale();
                int choice = owner.canZoomOut() ? firstScale + 1 : firstScale - 1;
                // Build the actual radio-menu-item callback before the document changes,
                // and retain it as an event that was already queued for delivery on the EDT.
                var oldItem = popupChoice(source, choice);

                var undo = new DataFactoryUndoController();
                var project = Project.createProject(ResourcePool.createRourcePool("second", undo), undo);
                project.initialize(false, false);
                project.createScriptedTask().setName("Second");
                project.recalculate();
                var other = manager.addProjectFrame(project);
                other.activateGanttView();
                GanttView otherChart = other.getGanttViewIfInitialized();
                int otherScale = otherChart.getScale();
                assertSame(other, manager.getCurrentFrame());
                assertNotEquals(choice, otherScale, "the stale menu item must be capable of changing the next chart");
                assertTrue(choice > otherScale ? otherChart.canZoomOut() : otherChart.canZoomIn());
                fixture.project.markSaved();
                project.markSaved();
                fixture.undo.clear();
                undo.clear();
                long firstRevision = fixture.project.getMutationState().revision();
                long secondRevision = project.getMutationState().revision();

                oldItem.doClick(0);
                assertEquals(firstScale, owner.getScale(), "inactive document unchanged");
                assertEquals(otherScale, otherChart.getScale(), "originating popup must not change the next document");
                assertFalse(fixture.project.needsSaving());
                assertFalse(project.needsSaving());
                assertFalse(fixture.undo.canUndo());
                assertFalse(undo.canUndo());
                assertEquals(firstRevision, fixture.project.getMutationState().revision());
                assertEquals(secondRevision, project.getMutationState().revision());
                // Positive control: a new popup opened for the second owner can select its own scale.
                popupChoice(source, choice).doClick(0);
                assertEquals(choice, otherChart.getScale());
                assertEquals(firstScale, owner.getScale());
                manager.setCurrentFrame(fixture.frame);
                assertSame(owner, manager.getActiveGanttView());
                popupChoice(source, choice).doClick(0);
                assertEquals(choice, owner.getScale(), "a newly opened popup for the original owner still works");
                assertEquals(choice, otherChart.getScale(), "returning to the first owner does not update the second");
            });
        }
    }

    private static javax.swing.JMenuItem popupChoice(RibbonDropDownLists source, int index) throws Exception {
        var popup = new javax.swing.JPopupMenu();
        popup.setName("timescale-owner-test");
        // Use the real renderer callback (not a second implementation of its selection logic).
        var renderer = Class.forName("com.microproject.ui.ribbon.RibbonControlPopups");
        var rebuild = renderer.getDeclaredMethod("rebuildChoices", javax.swing.JPopupMenu.class,
            String.class, com.microproject.ui.ribbon.RibbonDropDownSource.class, Runnable.class);
        rebuild.setAccessible(true);
        rebuild.invoke(null, popup, GraphicManager.RIBBON_TIMESCALE_ID, source, (Runnable) () -> { });
        for (var component : popup.getComponents())
            if (component instanceof javax.swing.JMenuItem item && ("timescale-owner-test.choice." + index).equals(item.getName()))
                return item;
        throw new AssertionError("timescale choice was not rendered: " + index);
    }

}

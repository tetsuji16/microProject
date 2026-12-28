/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;
import java.util.concurrent.atomic.AtomicReference;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ribbon.CommandId;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.undo.DataFactoryUndoController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class UndoRibbonOwnershipTest {
    @ParameterizedTest
    @CsvSource({"false,false", "true,false", "false,true", "true,true"})
    void deferredHistoryCannotDisableAnotherDocumentsShowAllTasks(boolean redo, boolean close) throws Exception {
        try (var fixture = new HeadlessDocumentFixture("Visible A")) {
            var undo = new DataFactoryUndoController();
            var other = Project.createProject(ResourcePool.createRourcePool("other", undo), undo);
            other.initialize(false, false);
            var hidden = other.createScriptedTask();
            hidden.setName("Hidden B");
            hidden.setHiddenTask(true);
            other.recalculate();
            var second = new AtomicReference<DocumentFrame>();
            HeadlessDocumentFixture.onEdt(() -> {
                var frame = fixture.manager.addProjectFrame(other);
                second.set(frame);
                frame.activateGanttView();
                assertTrue(TaskVisibilityService.hasHiddenTasks(other));
                assertFalse(TaskVisibilityService.hasHiddenTasks(fixture.project));
                fixture.manager.setCurrentFrame(fixture.frame);
            });
            fixture.select(fixture.task(0));
            assertEquals(RibbonCommandResult.Status.CHANGED, fixture.run(CommandId.TASK_MODE_MANUAL).status());
            assertTrue(fixture.task(0).isManuallyScheduled());
            if (redo) {
                HeadlessDocumentFixture.onEdt(() -> fixture.manager.doUndoRedo(true));
                HeadlessDocumentFixture.onEdt(() -> assertFalse(fixture.task(0).isManuallyScheduled()));
            }
            HeadlessDocumentFixture.onEdt(() -> {
                fixture.manager.doUndoRedo(!redo);
                assertEquals(redo, fixture.task(0).isManuallyScheduled());
                if (close) {
                    fixture.manager.closeProjectFrame(fixture.project);
                    assertNull(fixture.frame.getProject());
                } else {
                    fixture.manager.setCurrentFrame(second.get());
                }
                assertSame(other, fixture.manager.getCurrentFrame().getProject());
                assertTrue(fixture.manager.getAction(MenuActionConstants.ACTION_SHOW_ALL_TASKS).isEnabled(),
                    "B owns a hidden task and Show All must be enabled immediately after switching");
            });
            HeadlessDocumentFixture.onEdt(() -> {
                assertSame(other, fixture.manager.getCurrentFrame().getProject());
                assertTrue(hidden.isHiddenTask());
                assertTrue(fixture.manager.getAction(MenuActionConstants.ACTION_SHOW_ALL_TASKS).isEnabled(),
                    "A's later history refresh must not disable B's Show All Tasks command");
            });
        }
    }
    @Test
    void sameDocumentHistoryStillUpdatesItsVisibilityAction() throws Exception {
        try (var fixture = new HeadlessDocumentFixture("Task")) {
            fixture.select(fixture.task(0));
            HeadlessDocumentFixture.onEdt(() -> {
                var action = fixture.manager.getAction(MenuActionConstants.ACTION_HIDE_SELECTED_TASKS);
                assertTrue(action.isEnabled());
                action.actionPerformed(new java.awt.event.ActionEvent(fixture.frame, 0, MenuActionConstants.ACTION_HIDE_SELECTED_TASKS));
                assertTrue(fixture.task(0).isHiddenTask());
                assertTrue(fixture.manager.getAction(MenuActionConstants.ACTION_SHOW_ALL_TASKS).isEnabled());
                fixture.manager.doUndoRedo(true);
            });
            HeadlessDocumentFixture.onEdt(() -> {
                assertFalse(fixture.task(0).isHiddenTask());
                assertFalse(fixture.manager.getAction(MenuActionConstants.ACTION_SHOW_ALL_TASKS).isEnabled());
                fixture.manager.doUndoRedo(false);
            });
            HeadlessDocumentFixture.onEdt(() -> {
                assertTrue(fixture.task(0).isHiddenTask());
                assertTrue(fixture.manager.getAction(MenuActionConstants.ACTION_SHOW_ALL_TASKS).isEnabled());
            });
        }
    }
}

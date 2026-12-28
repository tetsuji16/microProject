/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog.assignment;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Point;
import java.awt.event.InputEvent;
import java.awt.event.WindowEvent;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.swing.JButton;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.model.assignment.AssignmentEntry;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.undo.DataFactoryUndoController;

/** Real modal replacement lifecycle: closed panes must not follow later resource edits (#3699). */
class ReplacementAssignmentLifecycleGuiAcceptanceTest {
    @Test
    void replaceAcceptCancelAndWindowCloseReleaseTheOneShotPane() throws Exception {
        var undo = new DataFactoryUndoController();
        var pool = ResourcePool.createRourcePool("Replacement lifetime", undo);
        var project = Project.createProject(pool, undo);
        project.initialize(false, false);
        project.createScriptedTask().setName("Design");
        Resource source = pool.createScriptedResource();
        source.setName("Original");
        Resource replacement = pool.createScriptedResource();
        replacement.setName("Replacement");
        project.recalculate();
        try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
            var document = SwingUiDispatcher.callAndWait(() -> app.manager().getCurrentFrame());
            AssignmentDialog owner = SwingUiDispatcher.callAndWait(() -> new AssignmentDialog(document));
            try {
                for (String route : List.of("cancel", "accept", "window-close", "dispose")) {
                    long before = SwingUiDispatcher.callAndWait(() -> paneListenerCount(pool));
                    CompletableFuture<List<Resource>> result = new CompletableFuture<>();
                    SwingUtilities.invokeLater(() -> {
                        try { result.complete(ReplaceAssignmentDialog.getReplacementFromDialog(document, owner, source)); }
                        catch (Throwable failure) { result.completeExceptionally(failure); }
                    });
                    ReplaceAssignmentDialog dialog = awaitDialog(owner);
                    AssignmentEntryPane pane = SwingUiDispatcher.callAndWait(() -> dialog.spreadSheetPane);
                    try {
                        // The constructor and doModal/pack must not create duplicate listeners.
                        assertEquals(before + 1, SwingUiDispatcher.callAndWait(() -> paneListenerCount(pool)));
                        assertTrue(SwingUiDispatcher.callAndWait(() -> ReplacementPaneLifecycleTest.subscribed(pool, pane)));
                        if ("cancel".equals(route)) {
                            SwingUtilities.invokeAndWait(dialog::pack);
                            assertSame(pane, SwingUiDispatcher.callAndWait(() -> dialog.spreadSheetPane));
                            assertEquals(before + 1, SwingUiDispatcher.callAndWait(() -> paneListenerCount(pool)));
                        }
                        Object openModel = SwingUiDispatcher.callAndWait(() -> pane.assignmentModel);
                        SwingUtilities.invokeAndWait(() -> ReplacementPaneLifecycleTest.insert(pool, "While open " + route));
                        Object closingModel = SwingUiDispatcher.callAndWait(() -> pane.assignmentModel);
                        assertNotSame(openModel, closingModel, "the live pane must rebuild before it closes");
                        if ("accept".equals(route)) {
                            clickReplacement(app, dialog, replacement);
                            assertEquals(List.of(replacement), SwingUiDispatcher.callAndWait(dialog::getSelectedResources));
                            clickButton(app, dialog, Messages.getString("ButtonText.OK"));
                            assertEquals(List.of(replacement), result.get(15, TimeUnit.SECONDS), "read selected resources before disposal");
                        } else {
                            if ("cancel".equals(route)) clickButton(app, dialog, Messages.getString("ButtonText.Cancel"));
                            else if ("window-close".equals(route)) SwingUtilities.invokeAndWait(() -> dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING)));
                            else SwingUtilities.invokeAndWait(dialog::dispose);
                            assertNull(result.get(15, TimeUnit.SECONDS), route);
                        }
                        assertFalse(SwingUiDispatcher.callAndWait(dialog::isDisplayable), route + " must dispose the actual modal window");
                        assertEquals(before, SwingUiDispatcher.callAndWait(() -> paneListenerCount(pool)), route);
                        assertFalse(SwingUiDispatcher.callAndWait(() -> ReplacementPaneLifecycleTest.subscribed(pool, pane)));
                        assertEquals(0, SwingUiDispatcher.callAndWait(() -> pane.cache.getNodeModelListeners().length));
                        SwingUtilities.invokeAndWait(() -> ReplacementPaneLifecycleTest.insert(pool, "After close " + route));
                        assertSame(closingModel, SwingUiDispatcher.callAndWait(() -> pane.assignmentModel), route + " must not rebuild the old pane");
                    } finally {
                        SwingUtilities.invokeAndWait(dialog::dispose);
                    }
                }
            } finally { SwingUtilities.invokeAndWait(owner::dispose); }
        }
    }

    private static long paneListenerCount(ResourcePool pool) {
        return Arrays.stream(pool.getResourceOutline().getHierarchy().getHierarchyListeners())
            .filter(AssignmentEntryPane.class::isInstance).count();
    }

    private static ReplaceAssignmentDialog awaitDialog(AssignmentDialog owner) throws Exception {
        var result = new java.util.concurrent.atomic.AtomicReference<ReplaceAssignmentDialog>();
        GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() -> {
            for (var window : owner.getOwnedWindows()) {
                if (window instanceof ReplaceAssignmentDialog dialog && dialog.isShowing() && dialog.isActive()) {
                    result.set(dialog);
                    return true;
                }
            }
            return false;
        }), "actual replacement dialog must open and own focus");
        return result.get();
    }

    private static void clickReplacement(GuiProjectWindow app, ReplaceAssignmentDialog dialog, Resource resource) {
        Point point = SwingUiDispatcher.callAndWait(() -> {
            var sheet = dialog.spreadSheetPane.getSpreadSheet();
            var model = (SpreadSheetModel) sheet.getModel();
            for (int row = 0; row < sheet.getRowCount(); row++) {
                var node = model.getNode(row).getNode();
                if (!(node.getImpl() instanceof AssignmentEntry entry) || entry.getResource() != resource) continue;
                for (int column = 0; column < sheet.getColumnCount(); column++) {
                    if (!"Field.assignmentEntryName".equals(model.getFieldInViewColumn(column).getId())) continue;
                    var cell = sheet.getCellRect(row, column, true);
                    sheet.scrollRectToVisible(cell);
                    assertTrue(sheet.getVisibleRect().contains(cell.x + cell.width / 2, cell.y + cell.height / 2));
                    Point location = sheet.getLocationOnScreen();
                    location.translate(cell.x + cell.width / 2, cell.y + cell.height / 2);
                    return location;
                }
            }
            throw new AssertionError("replacement resource is not visible");
        });
        click(app, point);
    }

    private static void clickButton(GuiProjectWindow app, ReplaceAssignmentDialog dialog, String text) {
        Point point = SwingUiDispatcher.callAndWait(() -> {
            JButton button = UiComponentWalker.flatten(dialog).stream().filter(JButton.class::isInstance).map(JButton.class::cast)
                .filter(b -> b.isShowing() && b.isEnabled() && text.equals(b.getText())).findFirst().orElseThrow();
            Point location = button.getLocationOnScreen();
            location.translate(button.getWidth() / 2, button.getHeight() / 2);
            return location;
        });
        click(app, point);
    }

    private static void click(GuiProjectWindow app, Point point) {
        app.robot().mouseMove(point.x, point.y);
        app.robot().mousePress(InputEvent.BUTTON1_DOWN_MASK);
        app.robot().mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        app.robot().waitForIdle();
    }
}

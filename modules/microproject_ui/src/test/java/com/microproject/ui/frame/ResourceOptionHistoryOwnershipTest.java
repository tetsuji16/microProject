/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.JComboBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.undo.EditSupport;
import com.microproject.undo.FieldEdit;
import com.microproject.ui.dialog.util.FieldComponentMap;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;

@Isolated("headless document factory")
class ResourceOptionHistoryOwnershipTest {
    @Test void sourceUndoCannotOverwriteCurrentOwnerOptionAndRetainsTaskHistory(@TempDir Path folder) throws Exception {
        try (var f = new PoolFixture(folder)) {
            HeadlessDocumentFixture.onEdt(() -> {
                editTaskName(f.source.frame.getActiveSpreadSheet(), "Task changed");
                f.selectSourceOption("ResourceType.Material", 0);
                assertInstanceOf(FieldEdit.class, f.source.undo.nextEdit(true));
            });
            save(f.source.project); save(f.peer);
            byte[] sourceBefore = Files.readAllBytes(Path.of(f.source.project.getFileName()));
            HeadlessDocumentFixture.onEdt(() -> {
                f.share();
                f.selectCurrentOption("ResourceType.Cost", 5);
                var peerStep = f.peerUndo.nextEdit(true);
                assertInstanceOf(FieldEdit.class, peerStep);
                var targetRevision = f.peer.getMutationState().revision();
                var targetDirty = f.peer.captureDirtyState();
                f.source.frame.activateGanttView();
                assertSame(f.source.undo, f.source.frame.getUndoController());
                assertTrue(f.source.manager.replayHistoryStep(f.source.frame, true));
                assertAll(() -> assertEquals(5, f.resource.getResourceType(), "source history must not overwrite current owner"),
                    () -> assertEquals("Task original", f.source.task(0).getName()),
                    () -> assertSame(peerStep, f.peerUndo.nextEdit(true)),
                    () -> assertEquals(targetRevision, f.peer.getMutationState().revision()),
                    () -> assertEquals(targetDirty, f.peer.captureDirtyState()));
                assertTrue(f.source.manager.replayHistoryStep(f.source.frame, false));
                assertEquals("Task changed", f.source.task(0).getName());
                assertEquals(5, f.resource.getResourceType());
                f.source.frame.activateResourceView();
                assertSame(f.peerUndo, f.source.frame.getUndoController());
                assertTrue(f.source.manager.replayHistoryStep(f.source.frame, true));
                assertEquals(0, f.resource.getResourceType());
                assertTrue(f.source.manager.replayHistoryStep(f.source.frame, false));
                assertEquals(5, f.resource.getResourceType());
            });
            assertArrayEquals(sourceBefore, Files.readAllBytes(Path.of(f.source.project.getFileName())));
            save(f.peer);
            byte[] bytes = Files.readAllBytes(Path.of(f.peer.getFileName()));
            Project reopened = new MpoFileImporter().loadProject(new java.io.ByteArrayInputStream(bytes));
            try {
                var restored = reopened.getResourcePool().getResourceList().stream()
                    .filter(r -> r.getUniqueId() == 901L).findFirst().orElseThrow();
                assertEquals(5, ((ResourceImpl) restored).getResourceType(), "saved current owner retains exact Cost type");
            } finally { reopened.dispose(); }
        }
    }

    @Test void reusableOptionMapDoesNotRetargetAnExistingEdit() throws Exception {
        try (var f = new HeadlessDocumentFixture("Task original")) {
            var pool = f.project.getResourcePool();
            var first = (ResourceImpl) pool.createScriptedResource();
            var second = (ResourceImpl) pool.createScriptedResource();
            first.setName("First"); second.setName("Second"); second.setResourceType(5);
            HeadlessDocumentFixture.onEdt(() -> {
                var map = new FieldComponentMap(first);
                selectOption(map, first, "ResourceType.Material", 0);
                var step = f.undo.nextEdit(true);
                assertInstanceOf(FieldEdit.class, step);
                map.setObject(second); // same modeless control reused for another resource
                assertTrue(f.manager.replayHistoryStep(f.frame, true));
                assertAll(() -> assertEquals(1, first.getResourceType(), "undo follows original resource"),
                    () -> assertEquals(5, second.getResourceType(), "rebound resource unchanged"),
                    () -> assertSame(step, f.undo.nextEdit(false)));
                assertTrue(f.manager.replayHistoryStep(f.frame, false));
                assertEquals(0, first.getResourceType());
                assertEquals(5, second.getResourceType());
            });
        }
    }

    @Test void canceledPoolTransferDoesNotRetireValidOptionUndoAndRedo(@TempDir Path folder) throws Exception {
        try (var f = new PoolFixture(folder)) {
            HeadlessDocumentFixture.onEdt(() -> {
                f.selectSourceOption("ResourceType.Material", 0);
                var step = f.source.undo.nextEdit(true);
                var oldPool = f.resource.getResourcePool();
                try (var scope = SharedResourcePoolService.getInstance().beginResolutionTransaction()) {
                    f.share();
                    assertSame(step, f.source.undo.nextEdit(true));
                    scope.rollback();
                }
                assertSame(oldPool, f.resource.getResourcePool());
                assertSame(step, f.source.undo.nextEdit(true));
                f.source.undo.undo();
                assertEquals(1, f.resource.getResourceType());
                assertSame(step, f.source.undo.nextEdit(false));
                f.source.undo.redo();
                assertEquals(0, f.resource.getResourceType());
            });
        }
    }

    @Test void dialogCancelRestoresCurrentOptionButRefusesRetiredAppliedOption(@TempDir Path folder) throws Exception {
        try (var f = new PoolFixture(folder)) {
            HeadlessDocumentFixture.onEdt(() -> {
                var normal = f.source.undo.beginSession();
                f.selectSourceOption("ResourceType.Material", 0);
                assertTrue(normal.hasEdits());
                assertTrue(normal.rollback());
                assertEquals(1, f.resource.getResourceType());
                assertFalse(f.source.undo.canRedo());
                var pending = f.source.undo.beginSession();
                f.selectSourceOption("ResourceType.Material", 0);
                assertTrue(pending.hasEdits());
                f.share();
                assertFalse(f.source.undo.canUndo());
                assertTrue(pending.hasEdits(), "retired applied value was not rolled back");
                f.selectCurrentOption("ResourceType.Cost", 5);
                var targetStep = f.peerUndo.nextEdit(true);
                var sourceRevision = f.source.project.getMutationState().revision();
                var targetRevision = f.peer.getMutationState().revision();
                var sourceDirty = f.source.project.captureDirtyState();
                var targetDirty = f.peer.captureDirtyState();
                assertFalse(pending.rollback());
                assertFalse(pending.hasEdits());
                assertEquals(5, f.resource.getResourceType());
                assertSame(targetStep, f.peerUndo.nextEdit(true));
                assertEquals(sourceRevision, f.source.project.getMutationState().revision());
                assertEquals(targetRevision, f.peer.getMutationState().revision());
                assertEquals(sourceDirty, f.source.project.captureDirtyState());
                assertEquals(targetDirty, f.peer.captureDirtyState());
            });
        }
    }

    @Test void transferredOptionRedoIsRetiredButEarlierTaskStepRemains(@TempDir Path folder) throws Exception {
        try (var f = new PoolFixture(folder)) {
            HeadlessDocumentFixture.onEdt(() -> {
                editTaskName(f.source.frame.getActiveSpreadSheet(), "Task changed");
                f.selectSourceOption("ResourceType.Material", 0);
                f.source.undo.undo();
                assertEquals(1, f.resource.getResourceType());
                assertTrue(f.source.undo.canRedo());
                var taskStep = f.source.undo.nextEdit(true);
                f.share();
                assertFalse(f.source.undo.canRedo());
                assertSame(taskStep, f.source.undo.nextEdit(true));
                f.selectCurrentOption("ResourceType.Cost", 5);
                f.source.undo.undo();
                assertEquals("Task original", f.source.task(0).getName());
                assertEquals(5, f.resource.getResourceType());
            });
        }
    }

    @Test void mixedOptionAndTaskCommandRetainsAtomicRefusal(@TempDir Path folder) throws Exception {
        try (var f = new PoolFixture(folder)) {
            HeadlessDocumentFixture.onEdt(() -> {
                f.source.undo.beginUpdate();
                try {
                    editTaskName(f.source.frame.getActiveSpreadSheet(), "Task mixed");
                    f.selectSourceOption("ResourceType.Material", 0);
                } finally { f.source.undo.endUpdate(); }
                var mixed = f.source.undo.nextEdit(true);
                assertNotNull(mixed);
                f.share();
                assertSame(mixed, f.source.undo.nextEdit(true));
                f.selectCurrentOption("ResourceType.Cost", 5);
                var targetStep = f.peerUndo.nextEdit(true);
                var sourceRevision = f.source.project.getMutationState().revision();
                var sourceDirty = f.source.project.captureDirtyState();
                var guard = EditSupport.userReplayGuard(mixed);
                assertNotNull(guard);
                assertFalse(guard.permitsReplay(true));
                f.source.undo.undo();
                assertSame(mixed, f.source.undo.nextEdit(true));
                assertNull(f.source.undo.nextEdit(false));
                assertEquals("Task mixed", f.source.task(0).getName());
                assertEquals(5, f.resource.getResourceType());
                assertSame(targetStep, f.peerUndo.nextEdit(true));
                assertEquals(sourceRevision, f.source.project.getMutationState().revision());
                assertEquals(sourceDirty, f.source.project.captureDirtyState());
            });
        }
    }

    private static void selectOption(FieldComponentMap map, ResourceImpl resource, String key, int expected) {
        var combo = assertInstanceOf(JComboBox.class, map.getComponent("Field.resourceType", 0));
        combo.setSelectedItem(com.microproject.i18n.Messages.getString(key));
        assertNotNull(combo.getInputVerifier());
        assertTrue(combo.getInputVerifier().verify(combo));
        assertEquals(expected, resource.getResourceType(), "actual option verifier changed model");
    }
    private static void editTaskName(SpreadSheet sheet, String name) {
        var model = (SpreadSheetModel) sheet.getModel();
        int column = -1;
        for (int c = 0; c < sheet.getColumnCount(); c++) {
            var field = model.getFieldInColumn(sheet.convertColumnIndexToModel(c));
            if (field != null && "Field.name".equals(field.getId())) column = c;
        }
        assertTrue(column >= 0 && sheet.editCellAt(0, column));
        assertInstanceOf(NameCellComponent.class, sheet.getEditorComponent()).setText(name);
        assertTrue(sheet.getCellEditor().stopCellEditing());
    }
    private static void save(Project project) throws Exception {
        var output = new ByteArrayOutputStream();
        assertTrue(new MpoFileImporter().saveProject(project, output));
        Files.write(Path.of(project.getFileName()), output.toByteArray());
    }

    private static final class PoolFixture implements AutoCloseable {
        final HeadlessDocumentFixture source = new HeadlessDocumentFixture("Task original");
        final DataFactoryUndoController peerUndo = new DataFactoryUndoController();
        final ResourcePool target = ResourcePool.createRourcePool("Pool owner", peerUndo);
        final Project peer = Project.createProject(target, peerUndo);
        final ResourceImpl resource;
        PoolFixture(Path folder) throws Exception {
            peer.initialize(false, false);
            peer.setName("Pool owner");
            var local = source.project.getResourcePool();
            resource = (ResourceImpl) local.createScriptedResource();
            resource.setName("Local original");
            local.setResourceUniqueId(resource, 901L);
            source.project.setFileName(folder.resolve("sharer.mpo").toString());
            peer.setFileName(folder.resolve("pool.mpo").toString());
        }
        void selectSourceOption(String key, int expected) {
            selectOption(new FieldComponentMap(resource), resource, key, expected);
        }
        void selectCurrentOption(String key, int expected) {
            assertSame(target, resource.getResourcePool());
            selectOption(new FieldComponentMap(resource), resource, key, expected);
        }
        void share() {
            SharedResourcePoolService.getInstance().share(source.project, peer,
                SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
            assertSame(target, resource.getResourcePool());
        }
        @Override public void close() throws Exception {
            try { source.close(); } finally { peer.dispose(); }
        }
    }
}

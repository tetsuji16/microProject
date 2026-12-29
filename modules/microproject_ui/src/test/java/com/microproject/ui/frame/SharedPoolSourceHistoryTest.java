/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.model.task.Project;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.undo.DataFactoryUndoController;

@Isolated("headless document factory")
class SharedPoolSourceHistoryTest {
    @Test void sourceGanttUndoKeepsCurrentPoolResourceAndUnrelatedTaskHistory(@TempDir Path folder) throws Exception {
        try (var f = new HeadlessDocumentFixture("Task original")) {
            var undo = new DataFactoryUndoController();
            var peer = Project.createProject(ResourcePool.createRourcePool("Pool owner", undo), undo);
            peer.initialize(false, false);
            peer.setName("Pool owner");
            var source = f.project.getResourcePool();
            var target = peer.getResourcePool();
            var local = source.createScriptedResource();
            local.setName("Local original");
            source.setResourceUniqueId(local, 901L);
            var remote = target.createScriptedResource();
            remote.setName("Pool engineer");
            target.setResourceUniqueId(remote, 902L);
            f.project.setFileName(folder.resolve("sharer.mpo").toString());
            peer.setFileName(folder.resolve("pool.mpo").toString());
            var ref = new AtomicReference<DocumentFrame>();
            HeadlessDocumentFixture.onEdt(() -> {
                editName(f.frame.getActiveSpreadSheet(), f.task(0), "Task changed");
                ref.set(f.manager.addProjectFrame(peer));
            });
            HeadlessDocumentFixture.onEdt(() -> {
                ref.get().activateResourceView();
                f.manager.setCurrentFrame(f.frame);
                f.frame.activateResourceView();
            });
            HeadlessDocumentFixture.onEdt(() ->
                editName(f.frame.getActiveSpreadSheet(), local, "Before transfer"));
            save(f.project);
            save(peer);
            f.project.setGroupDirty(false);
            f.project.setDirty(false);
            peer.setGroupDirty(false);
            peer.setDirty(false);
            HeadlessDocumentFixture.onEdt(() -> SharedResourcePoolService.getInstance()
                .share(f.project, peer, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE));
            HeadlessDocumentFixture.onEdt(() -> {});
            HeadlessDocumentFixture.onEdt(() -> {
                assertSame(target, ((com.microproject.model.resource.ResourceImpl) local).getResourcePool());
                assertSame(undo, f.frame.getUndoController());
                editName(f.frame.getActiveSpreadSheet(), local, "Newer shared name");
                assertEquals("Newer shared name", local.getName());
                f.frame.activateGanttView();
                assertSame(f.project.getUndoController(), f.frame.getUndoController());
            });
            HeadlessDocumentFixture.onEdt(() -> {
                var currentPoolStep = undo.nextEdit(true);
                assertNotNull(currentPoolStep);
                assertTrue(f.manager.replayHistoryStep(f.frame, true));
                assertEquals("Task original", f.task(0).getName());
                assertEquals("Newer shared name", local.getName());
                assertSame(currentPoolStep, undo.nextEdit(true));
                assertTrue(f.manager.replayHistoryStep(f.frame, false));
                assertEquals("Task changed", f.task(0).getName());
                assertEquals("Newer shared name", local.getName());
                f.frame.activateResourceView();
            });
            HeadlessDocumentFixture.onEdt(() -> {
                assertSame(undo, f.frame.getUndoController());
                assertTrue(f.manager.replayHistoryStep(f.frame, true));
                assertEquals("Before transfer", local.getName());
                assertTrue(f.manager.replayHistoryStep(f.frame, false));
                assertEquals("Newer shared name", local.getName());
            });
        }
    }

    private static void editName(SpreadSheet sheet, Object value, String name) {
        int row = -1, col = -1;
        for (int r = 0; r < sheet.getRowCount(); r++) {
            var node = sheet.getNodeAtViewRow(r);
            if (node != null && node.getImpl() == value) row = r;
        }
        var model = (SpreadSheetModel) sheet.getModel();
        for (int c = 0; c < sheet.getColumnCount(); c++) {
            var field = model.getFieldInColumn(sheet.convertColumnIndexToModel(c));
            if (field != null && "Field.name".equals(field.getId())) col = c;
        }
        assertTrue(row >= 0 && col >= 0);
        assertTrue(sheet.editCellAt(row, col));
        assertInstanceOf(NameCellComponent.class, sheet.getEditorComponent()).setText(name);
        assertTrue(sheet.getCellEditor().stopCellEditing());
    }

    private static void save(Project project) throws Exception {
        var output = new ByteArrayOutputStream();
        assertTrue(new MpoFileImporter().saveProject(project, output));
        Files.write(Path.of(project.getFileName()), output.toByteArray());
    }
}

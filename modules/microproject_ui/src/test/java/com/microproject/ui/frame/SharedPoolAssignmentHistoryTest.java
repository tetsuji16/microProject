/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.Configuration;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.model.task.Project;
import com.microproject.node.model.NodeModel;
import com.microproject.undo.DataFactoryUndoController;

@Isolated("headless document factory")
class SharedPoolAssignmentHistoryTest {
    private static final long HOUR = 3_600_000L;

    @ParameterizedTest
    @CsvSource({"false,false", "true,false", "false,true", "true,true"})
    void oldPoolHistoryCannotRewriteLiveTransferredAssignment(boolean redo, boolean mixed, @TempDir Path dir) throws Exception {
        try (var f = new HeadlessDocumentFixture("Original")) {
            var source = f.project.getResourcePool();
            var sourceHistory = f.project.getUndoController();
            var targetHistory = new DataFactoryUndoController();
            var peer = Project.createProject(ResourcePool.createRourcePool("Destination", targetHistory), targetHistory);
            peer.initialize(false, false);
            peer.setName("Destination");
            var destination = peer.getResourcePool();
            var resource = (ResourceImpl) source.createScriptedResource();
            resource.setName("Engineer");
            source.setResourceUniqueId(resource, 901L);
            var assignment = AssignmentService.getInstance().newAssignment(f.task(0), resource, 1D, 0L, this);
            f.project.recalculate();
            assertEquals(8 * HOUR, assignment.getWork(null));
            f.project.setFileName(dir.resolve("source.mpo").toString());
            peer.setFileName(dir.resolve("destination.mpo").toString());
            HeadlessDocumentFixture.onEdt(() -> f.manager.addProjectFrame(peer));
            HeadlessDocumentFixture.onEdt(() -> {
                sourceHistory.clear();
                if (mixed) sourceHistory.getEditSupport().beginUpdate();
                try {
                    write(f.project, assignment, "4h");
                    if (mixed) {
                        var model = f.project.getTaskModel();
                        model.setFieldValue(Configuration.getFieldFromId("Field.name"), model.search(f.task(0)),
                            this, "Changed", new FieldContext(), NodeModel.NORMAL);
                    }
                } catch (FieldParseException e) { throw new AssertionError(e); }
                finally { if (mixed) sourceHistory.getEditSupport().endUpdate(); }
                assertEquals(1, sourceHistory.getEditNames().size());
                assertEquals(4 * HOUR, assignment.getWork(null));
                assertEquals(mixed ? "Changed" : "Original", f.task(0).getName());
                // Positive control: the exact original edit is valid before rebind, in either direction.
                sourceHistory.undo();
                assertEquals(8 * HOUR, assignment.getWork(null));
                assertEquals("Original", f.task(0).getName());
                sourceHistory.redo();
                assertEquals(4 * HOUR, assignment.getWork(null));
                if (redo) sourceHistory.undo();
            });
            var oldStep = sourceHistory.nextEdit(!redo);
            assertNotNull(oldStep);
            byte[] sourceBytes = save(f.project);
            byte[] destinationBytes = save(peer);
            f.project.setGroupDirty(false);
            peer.setGroupDirty(false);
            HeadlessDocumentFixture.onEdt(() -> SharedResourcePoolService.getInstance().share(f.project, peer,
                SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE));
            HeadlessDocumentFixture.onEdt(() -> {});
            HeadlessDocumentFixture.onEdt(() -> {
                assertSame(f.project, assignment.getOwningProject());
                assertSame(destination, resource.getResourcePool());
                assertFalse(sourceHistory.isOwnerRetired());
                assertSame(resource, assignment.getResource());
                long previous = assignment.getWork(null);
                try { write(f.project, assignment, "6h"); }
                catch (FieldParseException e) { throw new AssertionError(e); }
                assertEquals(6 * HOUR, assignment.getWork(null));
                assertTrue(targetHistory.canUndo());
                var targetStep = targetHistory.nextEdit(true);
                var sourceName = f.task(0).getName();
                long sourceRevision = f.project.getMutationState().revision();
                long targetRevision = peer.getMutationState().revision();
                boolean sourceDirty = f.project.isGroupDirty(), targetDirty = peer.isGroupDirty();
                f.manager.setCurrentFrame(f.frame);
                f.frame.activateGanttView();
                assertSame(sourceHistory, f.frame.getUndoController());
                // Stale standalone edits are retired by exact receipt. Mixed steps stay visible
                // and refuse atomically because an unrelated task edit must not be silently discarded.
                if (mixed) {
                    assertSame(oldStep, sourceHistory.nextEdit(!redo));
                    assertFalse(f.manager.replayHistoryStep(f.frame, !redo));
                    assertSame(oldStep, sourceHistory.nextEdit(!redo));
                } else {
                    assertNull(sourceHistory.nextEdit(!redo), "The old pool's standalone assignment step was not retired");
                }
                assertEquals(6 * HOUR, assignment.getWork(null));
                assertEquals(sourceName, f.task(0).getName());
                assertSame(targetStep, targetHistory.nextEdit(true));
                assertEquals(sourceRevision, f.project.getMutationState().revision());
                assertEquals(targetRevision, peer.getMutationState().revision());
                assertEquals(sourceDirty, f.project.isGroupDirty());
                assertEquals(targetDirty, peer.isGroupDirty());
                // Current pool edit must still be valid and retain exact ownership.
                targetHistory.undo();
                assertEquals(previous, assignment.getWork(null));
                targetHistory.redo();
                assertEquals(6 * HOUR, assignment.getWork(null));
                assertSame(resource, assignment.getResource());
                assertSame(f.project, assignment.getOwningProject());
            });
            assertArrayEquals(sourceBytes, Files.readAllBytes(Path.of(f.project.getFileName())));
            assertArrayEquals(destinationBytes, Files.readAllBytes(Path.of(peer.getFileName())));
        }
    }

    private void write(Project project, Assignment assignment, String input) throws FieldParseException {
        var model = project.getResourceModel();
        var row = model.search(assignment);
        assertNotNull(row);
        model.setFieldValue(Configuration.getFieldFromId("Field.work"), row, this, input,
            new FieldContext(), NodeModel.NORMAL);
    }

    private static byte[] save(Project project) throws Exception {
        var bytes = new ByteArrayOutputStream();
        assertTrue(new MpoFileImporter().saveProject(project, bytes));
        Files.write(Path.of(project.getFileName()), bytes.toByteArray());
        return bytes.toByteArray();
    }
}

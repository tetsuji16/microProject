/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiDispatcher;
import com.microproject.ui.util.SwingUiDispatcher;

@org.junit.jupiter.api.parallel.Isolated("Real native save and EDT dispatcher")
class SharedPoolResolutionSaveAdmissionTest {
    @TempDir Path folder;
    @Test void nullSnapshotRefusalRetainsCauseAndWritesNothingOnEitherThread() throws Exception {
        var bytes=new ByteArrayOutputStream();
        var failure=assertThrows(IOException.class,()->new MpoFileImporter().saveProject(null,bytes));
        assertInstanceOf(NullPointerException.class,failure.getCause());
        assertEquals(0,bytes.size());
        HeadlessDocumentFixture.onEdt(()->{
            var onEdtBytes=new ByteArrayOutputStream();
            var onEdtFailure=assertThrows(IOException.class,()->new MpoFileImporter().saveProject(null,onEdtBytes));
            assertInstanceOf(NullPointerException.class,onEdtFailure.getCause());
            assertEquals(0,onEdtBytes.size());
        });
    }
    @Test void speculativeOwnerCannotWriteAnyNativeBytesButSeparateDocumentAndAcceptedShareCanSave() throws Exception {
        var dispatcherField = UiDispatch.class.getDeclaredField("dispatcher");
        dispatcherField.setAccessible(true);
        var previous=(UiDispatcher)dispatcherField.get(null);
        var poolField=ResourcePool.class.getDeclaredField("globalPool");
        poolField.setAccessible(true);
        var previousPool=poolField.get(null);
        UiDispatch.setDispatcher(new SwingUiDispatcher());
        try {
            HeadlessDocumentFixture.onEdt(() -> {
                Path ownerFile=folder.resolve("owner.mpo"), sharerFile=folder.resolve("sharer.mpo");
                Path otherFile=folder.resolve("other.mpo"), asFile=folder.resolve("not-created").resolve("copy.mpo");
                Path asyncFile=folder.resolve("not-created-async").resolve("copy.mpo");
                Project owner=project("Owner",ownerFile), sharer=project("Sharer",sharerFile), other=project("Other",otherFile);
                try {
                    var target=owner.getResourcePool().createScriptedResource();
                    var original=sharer.getResourcePool().createScriptedResource();
                    target.setName("Engineer"); original.setName("Engineer"); target.setUniqueId(9301); original.setUniqueId(9301);
                    var task=sharer.createScriptedTask(); task.setName("Task"); task.setDuration(28_800_000L);
                    var assignment=AssignmentService.getInstance().newAssignment(task,original,1D,0L,this,false);
                    var separate=other.createScriptedTask(); separate.setName("Before");
                    sharer.recalculate();
                    for (Project p:List.of(owner,sharer,other)) save(p,Path.of(p.getFileName()));
                    // Reuse an importer that already completed a real archive transaction.
                    var reused=writer(sharer,sharerFile);
                    reused.exportFile();
                    assertTrue(reused.confirmSavedState());
                    assertNotNull(reused.getCommittedNativeArchive());
                    var service=SharedResourcePoolService.getInstance();
                    var ownerState=owner.getMutationState();
                    var sharerState=sharer.getMutationState();
                    var otherState=other.getMutationState();
                    assertEquals(0L,ownerState.committedSnapshotGeneration());
                    assertEquals(0L,sharerState.committedSnapshotGeneration());
                    assertEquals(0L,otherState.committedSnapshotGeneration());
                    // Generation, not merely the final model values, invalidates a pre-resolution receipt.
                    try (var scope=service.beginResolutionTransaction()) {
                        service.share(sharer,owner,SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
                        assertThrows(IllegalStateException.class,ownerState::committedSnapshotGeneration);
                        assertThrows(IllegalStateException.class,sharerState::committedSnapshotGeneration);
                        assertEquals(0L,otherState.committedSnapshotGeneration());
                        assertFalse(reused.confirmSavedState()); assertFalse(reused.markSavedAfterConfirmation(sharer));
                        scope.rollback();
                    }
                    assertEquals(2L,ownerState.committedSnapshotGeneration());
                    assertEquals(2L,sharerState.committedSnapshotGeneration());
                    assertEquals(0L,otherState.committedSnapshotGeneration());
                    assertFalse(reused.confirmSavedState(),"old successful receipt cannot acknowledge after a later retained operation");
                    assertFalse(reused.markSavedAfterConfirmation(sharer));
                    reused.exportFile(); assertTrue(reused.confirmSavedState());
                    byte[] ownerBytes=Files.readAllBytes(ownerFile), sharerBytes=Files.readAllBytes(sharerFile);
                    var oldPool=sharer.getResourcePool();
                    var settlementHit = new java.util.concurrent.atomic.AtomicBoolean();
                    com.microproject.document.ObjectEvent.ModelListener settlement = event -> {
                        if (sharer.getResourcePool() != owner.getResourcePool() || !settlementHit.compareAndSet(false,true)) return;
                        var captured = new ByteArrayOutputStream(); var separateOut = new ByteArrayOutputStream();
                        assertTrue(com.microproject.transaction.ProjectMutationState.isCoordinatorHeldByCurrentThread());
                        assertThrows(IOException.class, () -> new MpoFileImporter().saveProject(sharer,captured));
                        assertThrows(IOException.class, () -> new MpoFileImporter().saveProject(other,separateOut));
                        assertEquals(0,captured.size()); assertEquals(0,separateOut.size());
                    };
                    owner.getResourcePool().addObjectListener(settlement);
                    try (var scope=service.beginResolutionTransaction()) {
                        service.share(sharer,owner,SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
                        assertTrue(settlementHit.get(), "a real model settlement callback was reached");
                        assertSame(target,assignment.getResource());
                        assertNotNull(sharer.getSharedResourcePoolFile());
                        var out=new ByteArrayOutputStream();
                        assertThrows(IOException.class,()->new MpoFileImporter().saveProject(sharer,out));
                        assertEquals(0,out.size());
                        assertFalse(reused.confirmSavedState(),"a prior receipt cannot acknowledge a speculative model");
                        assertFalse(reused.markSavedAfterConfirmation(sharer));
                        assertThrows(IOException.class,reused::exportFile);
                        assertNull(reused.getCommittedNativeArchive(),"refusal clears the previous native write receipt");
                        assertFalse(reused.confirmSavedState());
                        assertThrows(IOException.class,()->writer(sharer,sharerFile).exportFile());
                        assertThrows(IOException.class,()->writer(sharer,asFile).exportFile());
                        assertThrows(IOException.class,()->writer(owner,ownerFile).exportFile());
                        assertThrows(IOException.class,()->writer(sharer,asFile).preflightSaveCandidate());
                        assertFalse(Files.exists(asFile.getParent()),"refusal must precede even destination directory creation");
                        var worker=java.util.concurrent.Executors.newSingleThreadExecutor();
                        try {
                            assertTrue(worker.submit(()-> {
                                assertThrows(IllegalStateException.class,ownerState::committedSnapshotGeneration);
                                assertThrows(IllegalStateException.class,sharerState::committedSnapshotGeneration);
                                assertEquals(0L,otherState.committedSnapshotGeneration());
                                return true;
                            }).get(3,java.util.concurrent.TimeUnit.SECONDS));
                            assertTrue(worker.submit(()-> {
                                try { writer(sharer,asyncFile).exportFile(); return false; }
                                catch (IOException refused) { return true; }
                            }).get(3,java.util.concurrent.TimeUnit.SECONDS));
                        } finally { worker.shutdownNow(); }
                        assertFalse(Files.exists(asyncFile.getParent()));
                        // A genuine unrelated document is outside the retained graph and can save normally.
                        other.runModelMutation(mark->{mark.run(); separate.setName("After");return true;});
                        save(other,otherFile);
                        assertFalse(other.needsSaving());
                        var independent=new MpoFileImporter().loadProject(new ByteArrayInputStream(Files.readAllBytes(otherFile)));
                        try { assertTrue(independent.getTaskList().stream().anyMatch(t->"After".equals(t.getName()))); }
                        finally { independent.dispose(); }
                        scope.rollback();
                    } finally { owner.getResourcePool().removeObjectListener(settlement); }
                    assertSame(sharerState,sharer.getMutationState());
                    assertSame(ownerState,owner.getMutationState());
                    assertEquals(4L,ownerState.committedSnapshotGeneration());
                    assertEquals(4L,sharerState.committedSnapshotGeneration());
                    assertEquals(0L,otherState.committedSnapshotGeneration());
                    assertSame(oldPool,sharer.getResourcePool()); assertSame(original,assignment.getResource());
                    assertNull(sharer.getSharedResourcePoolFile());
                    assertArrayEquals(ownerBytes,Files.readAllBytes(ownerFile)); assertArrayEquals(sharerBytes,Files.readAllBytes(sharerFile));
                    assertFalse(Files.exists(asFile)); assertEquals("After",separate.getName());
                    assertFalse(reused.confirmSavedState());
                    assertFalse(reused.markSavedAfterConfirmation(sharer));
                    var staged=new MpoFileImporter() {
                        @Override protected java.io.File createTemporaryFile(java.io.File target) throws IOException {
                            try (var scope=service.beginResolutionTransaction()) {
                                service.share(sharer,owner,SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
                                scope.rollback();
                            }
                            return super.createTemporaryFile(target);
                        }
                    };
                    staged.setProject(sharer); staged.setFileName(sharerFile.toString());
                    assertThrows(IOException.class,staged::exportFile,"a captured generation invalidated during staging cannot replace the original");
                    assertFalse(staged.confirmSavedState()); assertNull(staged.getCommittedNativeArchive());
                    assertArrayEquals(sharerBytes,Files.readAllBytes(sharerFile));
                    // The rejection is not a permanent Save ban.
                    save(sharer,asFile);
                    var standalone=new MpoFileImporter().loadProject(new ByteArrayInputStream(Files.readAllBytes(asFile)));
                    try { assertNull(standalone.getSharedResourcePoolFile()); assertEquals(0L,standalone.getSharedResourcePoolProjectId()); }
                    finally { standalone.dispose(); }
                    service.share(sharer,owner,SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
                    var out=new ByteArrayOutputStream(); assertTrue(new MpoFileImporter().saveProject(sharer,out)); assertTrue(out.size()>0);
                    var committed=new MpoFileImporter().loadProject(new ByteArrayInputStream(out.toByteArray()));
                    try { assertEquals(owner.getUniqueId(),committed.getSharedResourcePoolProjectId()); }
                    finally { committed.dispose(); }
                } finally {
                    other.dispose(); sharer.dispose(); owner.dispose();
                }
            });
        } finally {
            UiDispatch.setDispatcher(previous);
            poolField.set(null,previousPool);
        }
    }
    private static Project project(String name,Path file) {
        var undo=new DataFactoryUndoController();
        var project=Project.createProject(ResourcePool.createRourcePool(name,undo),undo);
        project.initialize(false,false); project.setName(name); project.setFileName(file.toString());
        return project;
    }
    private static MpoFileImporter writer(Project project,Path file) {
        var writer=new MpoFileImporter(); writer.setProject(project); writer.setFileName(file.toString()); return writer;
    }
    private static void save(Project project,Path file) throws Exception {
        var writer=writer(project,file); writer.setReplaceDifferentDocument(true); writer.exportFile();
        assertTrue(writer.markSavedAfterConfirmation(project));
    }
}

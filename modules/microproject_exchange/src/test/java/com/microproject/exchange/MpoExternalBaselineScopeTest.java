/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.microproject.model.task.*;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.dependency.DependencyService;
import com.microproject.node.NodeFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.testsupport.OpenedProjectContext;

class MpoExternalBaselineScopeTest {
    @RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
    @TempDir Path folder;
    private static final Integer SLOT = 2;

    @ParameterizedTest
    @ValueSource(strings = {"standalone", "master", "pool"})
    void wholeProjectBaselinePreservesExternalPredecessorAcrossActualSaves(String scope) throws Exception {
        var fixture = setup(scope);
        Project host = fixture.project();
        Task target = target(host);
        Task stub = external(host);
        assertNull(stub.getSnapshot(SLOT));
        var change = host.saveCurrentToSnapshot(SLOT, true, null);
        assertTrue(change.hasChanged());
        assertNotNull(target.getSnapshot(SLOT));
        // The actual old failure is a refused standalone save or a flattened link on linked files.
        Path copy = folder.resolve("copy.mpo");
        save(host, copy);
        verifyReopen(fixture, copy);
        assertNull(stub.getSnapshot(SLOT), "a read-only reference may not receive a local baseline");
        change.undo();
        assertNull(target.getSnapshot(SLOT));
        assertNull(stub.getSnapshot(SLOT));
        assertFalse(host.hasBaselineData(SLOT, true, null));
        change.redo();
        assertNotNull(target.getSnapshot(SLOT));
        assertNull(stub.getSnapshot(SLOT));
        assertTrue(host.hasBaselineData(SLOT, true, null));
        var clear = host.clearSnapshot(SLOT, true, null);
        assertTrue(clear.hasChanged());
        assertNull(target.getSnapshot(SLOT));
        assertNull(stub.getSnapshot(SLOT));
        clear.undo();
        assertNotNull(target.getSnapshot(SLOT));
        assertNull(stub.getSnapshot(SLOT));
        clear.redo();
        assertNull(target.getSnapshot(SLOT));
        assertNull(stub.getSnapshot(SLOT));
        clear.undo();
        assertNotNull(target.getSnapshot(SLOT));
        save(host, fixture.file());
        verifyReopen(fixture, fixture.file());
        assertArrayEquals(fixture.peerBytes(), Files.readAllBytes(fixture.peer()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"standalone", "master", "pool"})
    void previouslyCreatedPhantomBaselineDoesNotFlattenAReference(String scope) throws Exception {
        var fixture = setup(scope);
        Project host = fixture.project();
        Task target = target(host);
        NormalTask stub = (NormalTask) external(host);
        target.saveCurrentToSnapshot(SLOT);
        // Reconstruct the old erroneous current-to-baseline operation on the synthetic display row.
        stub.saveCurrentToSnapshot(SLOT);
        assertNotNull(stub.getSnapshot(SLOT));
        Path copy = folder.resolve("legacy-phantom-copy.mpo");
        save(host, copy);
        verifyReopen(fixture, copy);
        assertNotNull(stub.getSnapshot(SLOT), "serialization must not mutate the live model");
        assertArrayEquals(fixture.peerBytes(), Files.readAllBytes(fixture.peer()));
    }

    @Test
    void phantomBaselineRepairDoesNotDiscardOtherLocalData() throws Exception {
        var fixture = setup("standalone");
        NormalTask stub = (NormalTask) external(fixture.project());
        stub.saveCurrentToSnapshot(SLOT);
        stub.setNotes("Retain explicitly supplied local data");
        assertEquals("Retain explicitly supplied local data", stub.getNotes());
        byte[] before = Files.readAllBytes(fixture.file());
        Exception refusal = assertThrows(Exception.class, () -> save(fixture.project(), fixture.file()));
        Throwable cause = refusal;
        while (cause != null && !(cause instanceof MpoExternalPredecessors.Refusal)) cause = cause.getCause();
        assertNotNull(cause, "refusal must concern the remembered external reference, not unrelated save failure");
        assertArrayEquals(before, Files.readAllBytes(fixture.file()));
        assertNotNull(stub.getSnapshot(SLOT));
        assertEquals("Retain explicitly supplied local data", stub.getNotes());
    }

    @ParameterizedTest
    @ValueSource(strings = {"master", "pool"})
    void materializedExternalRowWithOtherLocalDataKeepsItsBaseline(String scope) throws Exception {
        var fixture = setup(scope);
        NormalTask stub = (NormalTask) external(fixture.project());
        stub.saveCurrentToSnapshot(SLOT);
        stub.setNotes("Explicit local note");
        Path copy = folder.resolve("materialized.mpo");
        save(fixture.project(), copy);
        Project read = load(copy);
        Task restored = read.getTaskList().stream().filter(t -> "Explicit local note".equals(t.getNotes())).findFirst().orElseThrow();
        assertEquals(stub.getName(), restored.getName());
        assertEquals("Explicit local note", restored.getNotes());
        assertNotNull(restored.getSnapshot(SLOT), "a genuinely materialized row still owns its baseline");
        assertEquals(1, target(read).getPredecessorList().size());
        assertSame(restored, ((Dependency) target(read).getPredecessorList().iterator().next()).getPredecessor());
    }

    @Test
    void staleExternalBaselineAloneDoesNotCountAsProjectBaselineOrEnterClearHistory() throws Exception {
        Project host = setup("standalone").project();
        NormalTask stub = (NormalTask) external(host);
        stub.saveCurrentToSnapshot(SLOT);
        assertNotNull(stub.getSnapshot(SLOT));
        assertFalse(host.hasBaselineData(SLOT, true, null));
        assertFalse(host.clearSnapshot(SLOT, true, null).hasChanged());
        assertNotNull(stub.getSnapshot(SLOT));
        assertNull(target(host).getSnapshot(SLOT));
    }

    private record Fixture(Project project, Path file, Path peer, byte[] peerBytes,
        long foreignStart, long foreignFinish, long targetStart, long targetFinish) {}

    private Fixture setup(String scope) throws Exception {
        Project peer = document("Foreign", 321, "2030-06-10T08:00:00Z");
        Task foreign = first(peer);
        foreign.setProjectId(321);
        Path peerFile = folder.resolve("peer.mpo");
        peer.setFileName(peerFile.toString());
        save(peer, peerFile);
        foreign.setId(1);
        foreign.setExternalProjectFile(peerFile.toString());
        Project host = document("Target", 888, "2030-06-03T08:00:00Z");
        if (!scope.equals("standalone")) {
            Project other = document("Other", 700, "2030-06-03T08:00:00Z");
            Path otherFile = folder.resolve("other.mpo");
            save(other, otherFile);
            if (scope.equals("master")) {
                DefaultSubProj reference = new DefaultSubProj(host, other.getUniqueId());
                reference.setSubprojectFile(otherFile.toAbsolutePath().toString());
                host.connectTask(reference);
                host.addToDefaultOutline(null, NodeFactory.getInstance().createNode(reference));
            } else host.setSharedResourcePoolFile(otherFile.toString());
        }
        DependencyService.getInstance().newDependency(foreign, target(host), DependencyType.Kind.FS, 0L, this);
        host.recalculate();
        long targetStart = target(host).getStart(), targetFinish = target(host).getEnd();
        assertTrue(targetStart >= foreign.getEnd());
        Path file = folder.resolve("host.mpo");
        host.setFileName(file.toString());
        save(host, file);
        Project reopened = load(file);
        assertEquals(List.of(), reopened.takeLoadWarnings());
        assertEquals(foreign.getStart(), external(reopened).getStart());
        assertEquals(foreign.getEnd(), external(reopened).getEnd());
        assertEquals(targetStart, target(reopened).getStart());
        assertEquals(targetFinish, target(reopened).getEnd());
        return new Fixture(reopened, file, peerFile, Files.readAllBytes(peerFile),
            foreign.getStart(), foreign.getEnd(), targetStart, targetFinish);
    }

    private void verifyReopen(Fixture fixture, Path file) throws Exception {
        try (ZipFile zip = new ZipFile(file.toFile()); var in = zip.getInputStream(zip.getEntry(MpoFileImporter.PROJECT_ENTRY))) {
            String xml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(xml.contains("\\1</CrossProjectName>"), "archive must contain a foreign link, not a local task edge");
        }
        Project read = load(file);
        assertEquals(List.of(), read.takeLoadWarnings());
        Task stub = external(read), target = target(read);
        assertEquals(fixture.foreignStart(), stub.getStart());
        assertEquals(fixture.foreignFinish(), stub.getEnd());
        assertNull(stub.getSnapshot(SLOT));
        assertNotNull(target.getSnapshot(SLOT));
        assertEquals(fixture.targetStart(), ((NormalTask) target).getBaselineStart(SLOT));
        assertEquals(fixture.targetFinish(), ((NormalTask) target).getBaselineFinish(SLOT));
        assertEquals(1, target.getPredecessorList().size());
        Dependency link = (Dependency) target.getPredecessorList().iterator().next();
        assertSame(stub, link.getPredecessor());
        assertEquals(DependencyType.Kind.FS, link.getDependencyKind());
        read.recalculate();
        assertEquals(fixture.targetStart(), target.getStart());
        assertEquals(fixture.targetFinish(), target.getEnd());
    }

    private Project load(Path file) throws Exception {
        var reader = new MpoFileImporter(); reader.setFileName(file.toString());
        reader.setProjectFactory(ProjectFactory.getInstance()); reader.importFile();
        return opened.open(reader.getProject());
    }
    private static void save(Project project, Path file) throws Exception {
        var writer = new MpoFileImporter(); writer.setFileName(file.toString());
        writer.setProject(project); writer.exportFile();
    }
    private static Project document(String name, long id, String start) {
        var undo = new DataFactoryUndoController();
        Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
        project.initialize(false, false); project.setUniqueId(id); project.setMaster(true);
        project.setStartDate(Instant.parse(start).toEpochMilli());
        NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
        task.setName(name); task.setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
        project.recalculate(); return project;
    }
    private static Task first(Project project) { return project.getTaskOutlineIterator().next(); }
    private static Task target(Project project) { return project.getTaskList().stream().filter(t -> "Target".equals(t.getName())).findFirst().orElseThrow(); }
    private static Task external(Project project) {
        var tasks = project.getTaskList().stream().filter(Task::isExternal).toList();
        assertEquals(1, tasks.size()); return tasks.getFirst();
    }
}

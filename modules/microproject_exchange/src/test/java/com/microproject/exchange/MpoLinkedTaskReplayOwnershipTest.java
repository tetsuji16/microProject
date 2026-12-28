/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.collaboration.MpoTaskOperationService;
import com.microproject.collaboration.OperationLog;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.node.NodeFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

class MpoLinkedTaskReplayOwnershipTest {
    @RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
    @TempDir Path folder;
    private java.lang.reflect.Field factoryField;
    private Object previousFactory;
    private ProjectFactory factory;

    @BeforeEach void installFactory() throws Exception {
        factoryField = ProjectFactory.class.getDeclaredField("projectFactory");
        factoryField.setAccessible(true);
        previousFactory = factoryField.get(null);
        factory = ProjectFactory.createInstance();
        factoryField.set(null, factory);
    }

    @AfterEach void restoreFactory() throws Exception { factoryField.set(null, previousFactory); }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void actualSecondEditorSaveChangesOnlyItsOwnLiveTask(boolean sameUid) throws Exception {
        var f = fixture(sameUid);
        Project remote = load(f.masterFile());
        assertSame(f.child(), factory.openSubproject(f.live(), f.referenceNode(), false));
        assertSame(sameUid ? f.childTask() : f.one(), f.live().findByUniqueId(f.one().getUniqueId()));
        var childState = childState(f);
        byte[] childBytes = Files.readAllBytes(f.childFile());

        Task remoteOwn = named(remote, "Own one");
        remoteOwn.setName("Remote renamed own one");
        remoteOwn.setNotes("Remote task note");
        remote.recalculate();
        save(remote, f.masterFile());
        f.live().findByUniqueId(100L).setNotes("Another user's independent local note");
        save(f.live(), f.masterFile());

        Project reopened = load(f.masterFile());
        assertEquals("Remote renamed own one", f.one().getName());
        assertEquals("Remote task note", f.one().getNotes());
        assertEquals("Another user's independent local note", reopened.findByUniqueId(100L).getNotes());
        assertEquals(named(reopened, "Remote renamed own one").getStart(), f.one().getStart());
        assertEquals(named(reopened, "Remote renamed own one").getEnd(), f.one().getEnd());
        assertEquals(childState, childState(f), "the independent child model and its history did not change");
        assertArrayEquals(childBytes, Files.readAllBytes(f.childFile()));

        Path copy = folder.resolve("child copy.mpo");
        save(f.child(), copy);
        assertArrayEquals(childBytes, Files.readAllBytes(f.childFile()));
        assertEquals("Child", named(load(copy), "Child").getName());
    }

    @ParameterizedTest
    @ValueSource(strings = {"dependency", "assignment", "move", "delete", "create", "unknown", "ambiguous", "child-owner"})
    void replayOperationsResolveOnlyWrittenTaskOwner(String route) throws Exception {
        var f = fixture(true);
        assertSame(f.child(), factory.openSubproject(f.live(), f.referenceNode(), false));
        assertSame(f.childTask(), f.live().findByUniqueId(101));
        var childState = childState(f);
        byte[] childBytes = Files.readAllBytes(f.childFile());
        var service = new MpoTaskOperationService();
        switch (route) {
            case "dependency" -> {
                var payload = Map.<String,Object>of("predecessorLegacyUniqueId", 101L, "successorLegacyUniqueId", 102L,
                    "dependencyType", DependencyType.Kind.FS.code(), "lag", 0L);
                apply(service, f.live(), "dependency.add", payload);
                assertEquals(1, f.two().getPredecessorList().size());
                assertSame(f.one(), ((Dependency) f.two().getPredecessorList().iterator().next()).getPredecessor());
                apply(service, f.live(), "dependency.delete", payload);
                assertTrue(f.two().getPredecessorList().isEmpty());
            }
            case "assignment" -> {
                var resource = f.live().getResourcePool().newResourceInstance();
                resource.setName("Master resource");
                var payload = Map.<String,Object>of("taskLegacyUniqueId", 101L, "resourceUniqueId", resource.getUniqueId(),
                    "resourceName", resource.getName(), "units", 0.75D, "delay", 0L);
                apply(service, f.live(), "assignment.add", payload);
                var assignment = f.one().findAssignment(resource);
                assertNotNull(assignment);
                assertEquals(0.75D, assignment.getUnits(), 0.00001D);
                apply(service, f.live(), "assignment.delete", payload);
                assertNull(f.one().findAssignment(resource));
            }
            case "move" -> {
                apply(service, f.live(), "task.move", Map.of("legacyUniqueId", 102L, "parentLegacyUniqueId", 101L));
                assertSame(f.one(), f.two().getWbsParentTask());
            }
            case "delete" -> {
                apply(service, f.live(), "task.delete", Map.of("legacyUniqueId", 101L));
                assertFalse(f.live().getTaskList().contains(f.one()));
                assertTrue(f.child().getTaskList().contains(f.childTask()));
            }
            case "create" -> {
                apply(service, f.live(), "task.create", Map.of("legacyUniqueId", 303L, "name", "New local"));
                Task created = named(f.live(), "New local");
                assertNotSame(f.childOther(), created);
                assertSame(f.live(), created.getOwningProject());
                assertEquals(303L, created.getUniqueId());
            }
            case "unknown" -> {
                assertThrows(IOException.class, () -> apply(service, f.live(), "task.update",
                    Map.of("legacyUniqueId", 303L, "name", "Incorrect foreign update")));
                apply(service, f.live(), "task.delete", Map.of("legacyUniqueId", 303L));
                assertTrue(f.child().getTaskList().contains(f.childOther()));
            }
            case "ambiguous" -> {
                f.two().setUniqueId(101);
                var failure = assertThrows(IOException.class, () -> apply(service, f.live(), "task.update",
                    Map.of("legacyUniqueId", 101L, "name", "Incorrect ambiguous update")));
                assertTrue(failure.getMessage().contains("Ambiguous local task identity"));
                assertEquals("Own one", f.one().getName());
                assertEquals("Own two", f.two().getName());
            }
            case "child-owner" -> {
                apply(service, f.child(), "task.update", Map.of("legacyUniqueId", 101L, "name", "Child own edit"));
                assertEquals("Child own edit", f.childTask().getName());
                assertEquals("Own one", f.one().getName());
                assertArrayEquals(childBytes, Files.readAllBytes(f.childFile()));
                return;
            }
            default -> throw new AssertionError(route);
        }
        assertEquals(childState, childState(f));
        assertArrayEquals(childBytes, Files.readAllBytes(f.childFile()));
    }

    private static void apply(MpoTaskOperationService service, Project project, String kind, Map<String,Object> payload)
            throws IOException {
        service.apply(project, List.of(new OperationLog.Operation(UUID.randomUUID().toString(), UUID.randomUUID().toString(),
            1L, Set.of(), kind, UUID.randomUUID().toString(), payload)));
    }

    private static List<Object> childState(Fixture f) {
        return List.of(f.child().getTaskList().stream().map(Task::getUniqueId).toList(),
            taskState(f.childTask()), taskState(f.childOther()), f.child().captureDirtyState(),
            f.child().getUndoController().canUndo(), f.child().getUndoController().canRedo());
    }

    private static List<Object> taskState(NormalTask task) {
        return List.of(task.getName(), String.valueOf(task.getNotes()), task.getStart(), task.getEnd(),
            task.getPredecessorList().size(), task.getSuccessorList().size(), task.hasRealAssignments(), task.isDirty());
    }

    private record Fixture(Project live, Project child, NormalTask childTask, NormalTask childOther,
                           NormalTask one, NormalTask two, com.microproject.node.Node referenceNode,
                           Path masterFile, Path childFile) { }

    private Fixture fixture(boolean sameUid) throws Exception {
        Project child = document("Child", 4201);
        NormalTask childTask = (NormalTask) child.getTasks().getFirst();
        childTask.setUniqueId(101);
        NormalTask childOther = (NormalTask) child.createScriptedTask();
        childOther.setName("Child other");
        childOther.setUniqueId(303);
        Path childFile = folder.resolve("child.mpo");
        child.setFileName(childFile.toString());
        save(child, childFile);
        factory.addProject(child, false, false);

        Project live = document("Master", 888);
        live.setMaster(true);
        Path masterFile = folder.resolve("master.mpo");
        live.setFileName(masterFile.toString());
        factory.addProject(live, false, false);
        live.getTasks().getFirst().setUniqueId(100);
        var reference = new DefaultSubProj(live, child.getUniqueId());
        reference.setSubprojectFile(childFile.toString());
        live.connectTask(reference);
        var node = NodeFactory.getInstance().createNode(reference);
        live.addToDefaultOutline(null, node);
        NormalTask one = (NormalTask) live.createScriptedTask();
        one.setName("Own one");
        one.setUniqueId(sameUid ? 101 : 201);
        NormalTask two = (NormalTask) live.createScriptedTask();
        two.setName("Own two");
        two.setUniqueId(102);
        live.recalculate();
        save(live, masterFile);
        return new Fixture(live, child, childTask, childOther, one, two, node, masterFile, childFile);
    }

    private static Project document(String name, long id) {
        var undo = new DataFactoryUndoController();
        var project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
        project.initialize(false, false);
        project.setUniqueId(id);
        ((NormalTask) project.createLocalTaskNode(null).getImpl()).setName(name);
        return project;
    }

    private static void save(Project project, Path file) throws Exception {
        var writer = new MpoFileImporter();
        writer.setProject(project);
        writer.setFileName(file.toString());
        writer.exportFile();
    }

    private Project load(Path file) throws Exception {
        var reader = new MpoFileImporter();
        reader.setProjectFactory(factory);
        reader.setFileName(file.toString());
        reader.importFile();
        return opened.open(reader.getProject());
    }

    private static Task named(Project project, String name) {
        return project.getTaskList().stream().filter(task -> name.equals(task.getName())).findFirst().orElseThrow();
    }
}

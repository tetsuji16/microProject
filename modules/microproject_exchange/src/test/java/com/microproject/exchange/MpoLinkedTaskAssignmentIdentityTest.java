/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.collaboration.OperationLog;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.node.NodeFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.testsupport.ProjectInvariants;
import com.microproject.undo.DataFactoryUndoController;

class MpoLinkedTaskAssignmentIdentityTest {
    @RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
    @TempDir Path folder;

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void assignedLocalRowAfterOpenedChildSaves(boolean sameUid) throws Exception {
        var field = ProjectFactory.class.getDeclaredField("projectFactory");
        field.setAccessible(true);
        var prior = field.get(null);
        var factory = ProjectFactory.createInstance();
        field.set(null, factory);
        try {
            Project child = document("Child", 4201);
            Task childTask = child.getTasks().getFirst();
            childTask.setUniqueId(101);
            Path childFile = folder.resolve("child.mpo");
            child.setFileName(childFile.toString());
            save(child, childFile);
            byte[] childBytes = Files.readAllBytes(childFile);
            factory.addProject(child, false, false);

            Project master = document("Master", 888);
            master.setMaster(true);
            Path masterFile = folder.resolve("master.mpo");
            master.setFileName(masterFile.toString());
            factory.addProject(master, false, false);
            master.getTasks().getFirst().setUniqueId(100);
            var reference = new DefaultSubProj(master, child.getUniqueId());
            reference.setSubprojectFile(childFile.toString());
            master.connectTask(reference);
            var node = NodeFactory.getInstance().createNode(reference);
            master.addToDefaultOutline(null, node);
            NormalTask local = (NormalTask) master.createScriptedTask();
            local.setName("Below local");
            local.setUniqueId(sameUid ? 101 : 201);
            master.recalculate();
            save(master, masterFile);
            byte[] masterBytes = Files.readAllBytes(masterFile);

            assertSame(child, factory.openSubproject(master, node, false));
            assertSame(sameUid ? childTask : local, master.findByUniqueId(local.getUniqueId()),
                "fixture must exercise the ordinary consolidated outline order");
            var resource = master.getResourcePool().newResourceInstance();
            resource.setName("Own assigned resource");
            var assignment = AssignmentService.getInstance().newAssignment(local, resource, 0.75D, 0L, this);
            assertNotNull(assignment);
            master.recalculate();

            Path copy = folder.resolve("copy.mpo");
            save(master, copy);
            assertArrayEquals(childBytes, Files.readAllBytes(childFile));
            assertArrayEquals(masterBytes, Files.readAllBytes(masterFile));
            var reader = new MpoFileImporter();
            reader.setFileName(copy.toString());
            reader.setProjectFactory(factory);
            reader.importFile();
            Project restored = opened.open(reader.getProject());
            ProjectInvariants.assertConsistent(restored);
            NormalTask restoredLocal = (NormalTask) restored.getTaskList().stream()
                .filter(task -> "Below local".equals(task.getName())).findFirst().orElseThrow();
            List<Assignment> assignments = new ArrayList<>();
            for (Object value : restoredLocal.getAssignments()) {
                Assignment saved = (Assignment) value;
                if (!saved.isDefault()) assignments.add(saved);
            }
            assertEquals(1, assignments.size());
            assertEquals("Own assigned resource", assignments.getFirst().getResource().getName());
            assertEquals(0.75D, assignments.getFirst().getUnits(), 0.00001D);
            try (ZipFile zip = new ZipFile(copy.toFile());
                 var input = zip.getInputStream(zip.getEntry(MpoFileImporter.OPERATIONS_ENTRY))) {
                var operations = new OperationLog().readJsonl(input.readAllBytes()).operations().stream()
                    .filter(operation -> "assignment.add".equals(operation.kind())).toList();
                assertEquals(1, operations.size());
                var payload = operations.getFirst().payload();
                assertEquals("Own assigned resource", payload.get("resourceName"));
                assertEquals(0.75D, ((Number) payload.get("units")).doubleValue(), 0.00001D);
                assertEquals(restoredLocal.getUniqueId(), ((Number) payload.get("taskLegacyUniqueId")).longValue());
            }
        } finally {
            field.set(null, prior);
        }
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
}

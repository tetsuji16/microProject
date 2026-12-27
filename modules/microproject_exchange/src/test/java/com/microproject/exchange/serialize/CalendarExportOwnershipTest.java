/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.serialize;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.task.Project;
import com.microproject.testsupport.OpenedProjectContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mpxj.ProjectFile;

class CalendarExportOwnershipTest {
    @RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();

    private Project readSample() throws Exception {
        byte[] bytes = Files.readAllBytes(Path.of("..", "..", "samples", "CCPM sample English.mpo"));
        return opened.open(new MpoFileImporter().loadProject(new ByteArrayInputStream(bytes)));
    }

    @Test
    void simultaneousExportContextsKeepTheirOwnCalendarIdentity() throws Exception {
        Project project = readSample();
        WorkingCalendar source = (WorkingCalendar) project.getWorkCalendar();
        CyclicBarrier registrations = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> checkMapping(project, source, registrations));
            var second = executor.submit(() -> checkMapping(project, source, registrations));
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        }
        assertNull(MPXConverter.findExportedCalendar(source));
    }

    private Void checkMapping(Project project, WorkingCalendar source, CyclicBarrier registrations) throws Exception {
        var converted = new ProjectFile().addCalendar();
        MPXConverter.beginExport(project);
        try {
            assertNull(MPXConverter.findExportedCalendar(source));
            MPXConverter.registerExportedCalendar(converted, source);
            registrations.await(5, TimeUnit.SECONDS);
            assertSame(converted, MPXConverter.findExportedCalendar(source));
        } finally {
            MPXConverter.endExport();
        }
        assertNull(MPXConverter.findExportedCalendar(source));
        return null;
    }

    @Test
    void nestedSerializerAndIdentityLookupPreserveOuterCalendarAndAssignmentAliases() throws Exception {
        var undo = new com.microproject.undo.DataFactoryUndoController();
        var pool = com.microproject.model.resource.ResourcePool.createRourcePool("nested export", undo);
        Project project = Project.createProject(pool, undo);
        project.initialize(false, false);
        pool.addProject(project);
        opened.open(project);
        WorkingCalendar source = WorkingCalendar.getInstanceBasedOn(
                com.microproject.model.calendar.CalendarService.getInstance().getStandardInstance());
        source.setName("Nested export calendar");
        project.setWorkCalendar(source);
        var task = (com.microproject.model.task.NormalTask) project.createLocalTaskNode(null).getImpl();
        project.getSchedulingAlgorithm().addObject(task);
        task.setName("Nested task");
        task.setWorkCalendar(source);
        ResourceImpl resource = pool.newResourceInstance();
        resource.setName("Nested resource");
        resource.setWorkCalendar(source);
        com.microproject.model.assignment.AssignmentService.getInstance().newAssignment(task, resource, 1.0d, 0L, this);
        ProjectFile baseline = new MSPDISerializer().serializeProject(project);
        var expectedTask = baseline.getTasks().stream().filter(t -> "Nested task".equals(t.getName())).findFirst().orElseThrow();
        var expectedResource = baseline.getResources().stream().filter(r -> "Nested resource".equals(r.getName())).findFirst().orElseThrow();
        assertNotNull(expectedTask.getCalendar());
        assertNotNull(expectedResource.getCalendar());
        assertSame(baseline.getProjectProperties().getDefaultCalendar(), expectedTask.getCalendar());
        assertSame(expectedTask.getCalendar(), expectedResource.getCalendar());

        MSPDISerializer outer = new MSPDISerializer() {
            @Override protected Map<ResourceImpl, org.mpxj.Resource> saveResources(
                    Project owner, ProjectFile converted) throws Exception {
                var outerCalendar = converted.getProjectProperties().getDefaultCalendar();
                assertSame(outerCalendar, MPXConverter.findExportedCalendar(source));
                ProjectFile inner = new MSPDISerializer().serializeProject(owner);
                assertNotSame(outerCalendar, inner.getProjectProperties().getDefaultCalendar());
                assertSame(outerCalendar, MPXConverter.findExportedCalendar(source));
                assertEquals(expectedResource.getUniqueID().longValue(),
                        MPXConverter.exportedResourceIdentities(owner).get(resource.getUniqueId()));
                assertSame(outerCalendar, MPXConverter.findExportedCalendar(source));
                MSPDISerializer failingInner = new MSPDISerializer() {
                    @Override protected Map<ResourceImpl, org.mpxj.Resource> saveResources(
                            Project nestedOwner, ProjectFile nestedFile) throws Exception {
                        assertNotSame(outerCalendar, MPXConverter.findExportedCalendar(source));
                        throw new IOException("intentional nested failure");
                    }
                };
                assertThrows(IOException.class, () -> failingInner.serializeProject(owner));
                assertSame(outerCalendar, MPXConverter.findExportedCalendar(source));
                return super.saveResources(owner, converted);
            }
        };
        ProjectFile result = outer.serializeProject(project);
        var resultTask = result.getTasks().stream().filter(t -> "Nested task".equals(t.getName())).findFirst().orElseThrow();
        var resultResource = result.getResources().stream().filter(r -> "Nested resource".equals(r.getName())).findFirst().orElseThrow();
        assertEquals(expectedTask.getUniqueID(), resultTask.getUniqueID());
        assertEquals(expectedResource.getUniqueID(), resultResource.getUniqueID());
        assertSame(result.getProjectProperties().getDefaultCalendar(), resultTask.getCalendar());
        assertSame(resultTask.getCalendar(), resultResource.getCalendar());
        assertTrue(result.getResourceAssignments().stream().anyMatch(a ->
                resultTask.getUniqueID().equals(a.getTaskUniqueID())
                        && resultResource.getUniqueID().equals(a.getResourceUniqueID())));
        assertNull(MPXConverter.findExportedCalendar(source));
    }

    @Test
    void serializerReleasesCalendarContextOnSuccessAndFailure() throws Exception {
        Project project = readSample();
        WorkingCalendar source = (WorkingCalendar) project.getWorkCalendar();
        ProjectFile first = new MSPDISerializer().serializeProject(project);
        assertNotNull(first.getProjectProperties().getDefaultCalendar());
        assertNull(MPXConverter.findExportedCalendar(source));
        MSPDISerializer failed = new MSPDISerializer() {
            @Override protected Map<ResourceImpl, org.mpxj.Resource> saveResources(
                    Project owner, ProjectFile converted) throws Exception {
                assertSame(converted.getProjectProperties().getDefaultCalendar(),
                        MPXConverter.findExportedCalendar(source));
                throw new IOException("test failure after calendar registration");
            }
        };
        assertThrows(IOException.class, () -> failed.serializeProject(project));
        assertNull(MPXConverter.findExportedCalendar(source));
        ProjectFile second = new MSPDISerializer().serializeProject(project);
        assertNotNull(second.getProjectProperties().getDefaultCalendar());
        assertNotSame(first.getProjectProperties().getDefaultCalendar(),
                second.getProjectProperties().getDefaultCalendar());
        assertEquals(first.getProjectProperties().getDefaultCalendar().getName(),
                second.getProjectProperties().getDefaultCalendar().getName());
        assertNull(MPXConverter.findExportedCalendar(source));
    }
}

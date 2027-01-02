/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.exchange.mpx.converter.MpxImportState;
import org.mpxj.ProjectFile;
import com.microproject.testsupport.OpenedProjectContext;

/** The exchange runner opens many independent native documents in one worker JVM. */
class MpoProjectLifetimeTest {
    @RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();

    @Test
    void discardedNativeReadsDoNotStayInCalendarBacklinkRegistries() throws Exception {
        Path sample = Path.of("..", "..", "samples", "CCPM sample English.mpo");
        byte[] bytes = Files.readAllBytes(sample);
        ReferenceQueue<Project> collected = new ReferenceQueue<>();
        List<WeakReference<Project>> abandoned = new ArrayList<>();
        for (int i = 0; i < 32; i++) abandoned.add(readAndRelease(bytes, collected));
        // The current project remains in use (including any current-pool singleton).
        Project live = opened.open(new MpoFileImporter().loadProject(new ByteArrayInputStream(bytes)));
        assertNotNull(live);
        assertFalse(live.getTasks().isEmpty());
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (abandoned.stream().anyMatch(reference -> reference.get() != null)
                && System.nanoTime() < deadline) {
            System.gc();
            collected.remove(100);
        }
        long remaining = abandoned.stream().filter(reference -> reference.get() != null).count();
        assertEquals(0L, remaining, "a standalone MPO read must not own a previously discarded project");
        assertFalse(live.getTasks().isEmpty());
        Reference.reachabilityFence(live);
    }

    @Test
    void discardedNativeReadsDoNotStayInCalendarConversionMaps() throws Exception {
        byte[] bytes = Files.readAllBytes(Path.of("..", "..", "samples", "CCPM sample English.mpo"));
        Project live = openAndRegister(bytes);
        CalendarService calendarService = CalendarService.getInstance();
        List<WorkingCalendar> existing = calendarService.getDerivedCalendars();
        ReferenceQueue<WorkingCalendar> queue = new ReferenceQueue<>();
        List<WeakReference<WorkingCalendar>> abandoned = new ArrayList<>();
        for (int i = 0; i < 32; i++) {
            collectCalendarReferences(bytes, calendarService, abandoned, queue);
        }
        // A subsequent current document replaces the previous current-pool owner.
        Project current = openAndRegister(bytes);
        assertNotSame(live, current);
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (abandoned.stream().anyMatch(reference -> reference.get() != null)
                && System.nanoTime() < deadline) {
            System.gc();
            queue.remove(100);
        }
        assertEquals(0L, abandoned.stream().filter(reference -> reference.get() != null).count(),
                "releasing a document must release its private conversion calendars");
        assertFalse(live.getTasks().isEmpty());
        Reference.reachabilityFence(live);
        Reference.reachabilityFence(existing);
        Reference.reachabilityFence(current);
        close(live);
        close(current);
    }

    /** Only opening a document registers its calendars. */
    private Project openAndRegister(byte[] bytes) throws Exception {
        Project project = opened.open(new MpoFileImporter().loadProject(new ByteArrayInputStream(bytes)));
        assertTrue(ProjectFactory.createInstance().addProject(project, false, false));
        return project;
    }

    private static void close(Project project) {
        ResourcePool pool = project.getResourcePool();
        pool.removeProject(project);
        ResourcePoolFactory.getInstance().retireClosedPool(pool);
        project.dispose();
    }

    private void collectCalendarReferences(byte[] bytes, CalendarService service,
            List<WeakReference<WorkingCalendar>> abandoned, ReferenceQueue<WorkingCalendar> queue) throws Exception {
        List<WorkingCalendar> before = service.getDerivedCalendars();
        Project project = openAndRegister(bytes);
        List<WorkingCalendar> newCalendars = service.getDerivedCalendars();
        newCalendars.removeAll(before);
        assertFalse(newCalendars.isEmpty(), "fixture imports document-local calendars");
        for (WorkingCalendar calendar : newCalendars) {
            abandoned.add(new WeakReference<>(calendar, queue));
        }
        close(project);
    }

    @Test
    void separateImportStatesDoNotShareSourceCalendarMappings() {
        var source = new ProjectFile().addCalendar();
        source.setName("Shared source");
        var first = WorkingCalendar.getInstanceBasedOn(CalendarService.getInstance().getStandardInstance());
        var second = WorkingCalendar.getInstanceBasedOn(CalendarService.getInstance().getStandardInstance());
        first.setName("First converted");
        second.setName("Second converted");
        var stateA = new MpxImportState();
        var stateB = new MpxImportState();
        stateA.registerImportedCalendar(first, source);
        assertSame(first, stateA.getImportedCalendar(source));
        assertNull(stateB.getImportedCalendar(source));
        stateB.registerImportedCalendar(second, source);
        assertSame(first, stateA.getImportedCalendar(source));
        assertSame(second, stateB.getImportedCalendar(source));
        assertSame(first, stateA.getMappedBaseCalendar(first.getName()));
        assertSame(second, stateB.getMappedBaseCalendar(second.getName()));
    }

    @Test
    void reusedImporterClearsPriorCalendarLookupsEvenWhenNextParseFails() throws Exception {
        byte[] bytes = Files.readAllBytes(Path.of("..", "..", "samples", "CCPM sample English.mpo"));
        Project sample = opened.open(new MpoFileImporter().loadProject(new ByteArrayInputStream(bytes)));
        var xml = new java.io.ByteArrayOutputStream();
        new com.microproject.exchange.serialize.MSPDISerializer().saveProjectOrThrow(sample, xml);
        class InspectableImporter extends com.microproject.exchange.mpx.MspImporter {
            org.mpxj.ProjectCalendar mappedSource() {
                return mpxProjectFile.getCalendars().stream()
                        .filter(calendar -> state.getImportedCalendar(calendar) != null)
                        .findFirst().orElseThrow();
            }
            com.microproject.model.calendar.WorkCalendar mapped(org.mpxj.ProjectCalendar calendar) {
                return state.getImportedCalendar(calendar);
            }
        }
        var importer = new InspectableImporter();
        Project first = opened.open(importer.importProject(new ByteArrayInputStream(xml.toByteArray()), "xml", (p, m) -> {}));
        var oldSource = importer.mappedSource();
        var oldTarget = importer.mapped(oldSource);
        assertNotNull(oldTarget);
        assertThrows(Exception.class, () -> importer.parseProject(
                new ByteArrayInputStream("<invalid".getBytes(java.nio.charset.StandardCharsets.UTF_8)), "xml"));
        assertNull(importer.mapped(oldSource), "failed next parse must not expose prior input calendars");
        Project second = opened.open(importer.importProject(new ByteArrayInputStream(xml.toByteArray()), "xml", (p, m) -> {}));
        assertNotSame(first, second);
        var newSource = importer.mappedSource();
        assertNotSame(oldSource, newSource);
        assertNull(importer.mapped(oldSource));
        assertNotNull(importer.mapped(newSource));
        assertFalse(first.getTasks().isEmpty());
        assertFalse(second.getTasks().isEmpty());
        Reference.reachabilityFence(oldTarget);
    }

    private WeakReference<Project> readAndRelease(byte[] bytes, ReferenceQueue<Project> queue) throws Exception {
        Project project = opened.open(new MpoFileImporter().loadProject(new ByteArrayInputStream(bytes)));
        assertNotNull(project);
        assertFalse(project.getTasks().isEmpty());
        WeakReference<Project> reference = new WeakReference<>(project, queue);
        project.dispose();
        return reference;
    }
}

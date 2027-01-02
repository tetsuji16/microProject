/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mpxj.Duration;
import org.mpxj.LocalTimeRange;
import org.mpxj.ProjectCalendar;
import org.mpxj.ProjectFile;
import org.mpxj.Task;
import org.mpxj.TimeUnit;
import org.mpxj.mpp.MPPReader;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.model.calendar.WorkingCalendar;

/**
 * MPP14 task calendar references must resolve after actual MPP encoding and
 * independent MPXJ reading. A task calendar is not a resource-calendar alias.
 */
class Mpp14TaskCalendarTest {
    private static final LocalDateTime MONDAY = LocalDateTime.of(2026, 11, 23, 8, 0);
    private static final LocalDate HOLIDAY = LocalDate.of(2026, 12, 24);
    private static final LocalDate PARENT_HOLIDAY = LocalDate.of(2026, 11, 30);

    @org.junit.jupiter.api.BeforeAll
    static void recordEnvironment() {
        String actual = java.util.Locale.getDefault().getLanguage();
        String expected = System.getProperty("qa.expectedLocale");
        if (expected != null) assertEquals(expected, actual);
        System.out.println("QA4254 locale=" + actual + " testTimeZone=" + System.getProperty("microproject.testTimeZone"));
    }

    @Test
    void aTaskOnlyDerivedCalendarMustNotDisappearSilently(@TempDir Path folder) throws Exception {
        var project = project();
        var parent = project.getDefaultCalendar();
        var calendar = specificCalendar(project, parent);
        var task = task(project, calendar);
        assertSame(calendar, task.getCalendar());
        assertSame(parent, calendar.getParent());
        assertFalse(calendar.isWorkingDate(HOLIDAY));
        assertFalse(calendar.isWorkingDate(PARENT_HOLIDAY));
        var writer = new Mpp14Writer();
        Path absent = folder.resolve("new.mpp");
        Path existing = folder.resolve("existing.mpp");
        byte[] original = {7, 8, 9, 10};
        Files.write(existing, original);
        assertThrows(FileAlreadyExistsException.class, () -> writer.write(project, existing.toFile()));

        // This is a real encode, not a mocked read-back: the original writer
        // silently returns OLE bytes even though MPXJ prunes this calendar.
        var stream = new ByteArrayOutputStream();
        stream.write(original);
        IOException failure = null;
        try {
            writer.write(project, stream);
        } catch (IOException ex) {
            failure = ex;
        }
        if (failure == null) {
            // Read the actual bytes accepted by the old writer, excluding the
            // pre-existing stream prefix, to distinguish silent loss from another error.
            byte[] appended = java.util.Arrays.copyOfRange(stream.toByteArray(), original.length, stream.size());
            var reopened = new MPPReader().read(new ByteArrayInputStream(appended));
            assertEquals(List.of(), reopened.getIgnoredErrors());
            var lost = reopened.getTaskByUniqueID(task.getUniqueID());
            assertNotNull(lost, "the task itself remains");
            System.out.println("B4254 direct MPP read: source calendar=" + calendar.getUniqueID()
                + " destination stored UID=" + lost.getCalendarUniqueID() + " resolved=" + lost.getCalendar());
            assertNull(lost.getCalendar(), "this fixture witnesses MPXJ pruning a non-resource derived calendar");
            fail("writer silently emitted a task whose calendar cannot resolve");
        }
        assertNotNull(failure);
        assertTrue(failure.getMessage().contains("task " + task.getUniqueID() + " calendar"), failure.getMessage());
        var fileFailure = assertThrows(IOException.class, () -> writer.write(project, absent.toFile()));
        assertTrue(fileFailure.getMessage().contains("task " + task.getUniqueID() + " calendar"), fileFailure.getMessage());
        assertArrayEquals(original, stream.toByteArray());
        assertFalse(Files.exists(absent));
        assertArrayEquals(original, Files.readAllBytes(existing));
        assertSame(calendar, task.getCalendar());
        assertSame(parent, calendar.getParent());
        assertFalse(calendar.isWorkingDate(HOLIDAY));
        assertFalse(calendar.isWorkingDate(PARENT_HOLIDAY));
        assertEquals(MONDAY, task.getStart());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void baseOrResourceOwnedDerivedTaskCalendarSurvives(boolean derived) throws Exception {
        var project = project();
        var standard = project.getDefaultCalendar();
        var calendar = specificCalendar(project, derived ? standard : null);
        var task = task(project, calendar);
        if (derived) {
            task.setIgnoreResourceCalendar(true);
            // Resource UID projection and task calendar identity are distinct;
            // also check the boundary covered by #4268.
            var resource = project.addResource();
            resource.setName("Shared worker");
            resource.setID(1);
            resource.setUniqueID(65536);
            resource.setCalendar(calendar);
            var assignment = task.addResourceAssignment(resource);
            assignment.setStart(task.getStart());
            assignment.setFinish(task.getFinish());
            assignment.setUnits(100);
            assignment.setWork(Duration.getInstance(8, TimeUnit.HOURS));
            assignment.setActualWork(Duration.getInstance(0, TimeUnit.HOURS));
            assignment.setRemainingWork(Duration.getInstance(8, TimeUnit.HOURS));
        }
        var bytes = new ByteArrayOutputStream();
        new Mpp14Writer().write(project, bytes);
        var restored = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray()));
        assertEquals(List.of(), restored.getIgnoredErrors());
        var copy = restored.getTaskByUniqueID(task.getUniqueID());
        assertNotNull(copy);
        var actual = copy.getCalendar();
        assertNotNull(actual);
        assertEquals(calendar.getUniqueID(), actual.getUniqueID());
        assertEquals(derived ? "Shared worker" : calendar.getName(), actual.getName());
        assertEquals(calendar.isDerived(), actual.isDerived());
        assertEquals(calendar.getParentUniqueID(), actual.getParentUniqueID());
        assertEquals(calendar.getHours(DayOfWeek.MONDAY), actual.getHours(DayOfWeek.MONDAY));
        assertEquals(LocalTime.of(11, 0), actual.getHours(DayOfWeek.MONDAY).getFirst().getEnd());
        assertEquals(LocalTime.NOON, actual.getHours(DayOfWeek.MONDAY).getLast().getStart());
        assertEquals(calendar.getHours(DayOfWeek.TUESDAY), actual.getHours(DayOfWeek.TUESDAY));
        assertFalse(actual.isWorkingDate(HOLIDAY));
        assertEquals("Task holiday", actual.getException(HOLIDAY).getName());
        assertEquals(!derived, actual.isWorkingDate(PARENT_HOLIDAY));
        if (derived) assertEquals("Parent holiday", actual.getException(PARENT_HOLIDAY).getName());
        assertEquals(task.getStart(), copy.getStart());
        assertEquals(task.getFinish(), copy.getFinish());
        assertEquals(task.getIgnoreResourceCalendar(), copy.getIgnoreResourceCalendar());
        assertSame(calendar, task.getCalendar());
        if (derived) {
            assertEquals(65536, project.getResources().getFirst().getUniqueID());
            var worker = restored.getResources().stream().filter(r -> "Shared worker".equals(r.getName())).findFirst().orElseThrow();
            assertTrue(worker.getUniqueID() > 0 && worker.getUniqueID() <= 65535);
            assertEquals(actual.getUniqueID(), worker.getCalendar().getUniqueID());
            var assignment = restored.getResourceAssignments().getFirst();
            assertEquals(worker, assignment.getResource());
            assertEquals(copy.getUniqueID(), assignment.getTaskUniqueID());
            assertEquals(task.getStart(), assignment.getStart());
            assertEquals(task.getFinish(), assignment.getFinish());
            assertEquals(8D, assignment.getWork().convertUnits(TimeUnit.HOURS, restored.getProjectProperties()).getDuration(), 0.001);
            assertEquals(0D, assignment.getActualWork().getDuration(), 0.001);
        }
    }

    @Test
    void independentReadBackDetectsWrongTaskCalendarIdentity() throws Exception {
        var project = project();
        var calendarA = specificCalendar(project, null);
        var calendarB = specificCalendar(project, null);
        var task = task(project, calendarA);
        var bytes = new ByteArrayOutputStream();
        new Mpp14Writer().write(project, bytes);
        var independentlyRead = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray()));
        assertEquals(calendarA.getUniqueID(), independentlyRead.getTaskByUniqueID(task.getUniqueID()).getCalendar().getUniqueID());
        // Change only the source task reference. Both calendars have the same effective
        // schedule, so a dates-only oracle cannot distinguish this identity mismatch.
        task.setCalendar(calendarB);
        var failure = assertThrows(IOException.class, () -> Mpp14ReadBack.verify(project, bytes.toByteArray()));
        assertTrue(failure.getMessage().contains("task " + task.getUniqueID() + " calendar"), failure.getMessage());
        assertSame(calendarB, task.getCalendar());
        task.setCalendar(null);
        assertThrows(IOException.class, () -> Mpp14ReadBack.verify(project, bytes.toByteArray()));
    }

    @Test
    void importedTaskDerivedCalendarKeepsEffectiveCalendarInApplicationSnapshot(@TempDir Path folder) throws Exception {
        // The application's model has an inherited task-only calendar. Its existing
        // export contract deliberately flattens effective working time into a base
        // calendar, instead of handing an unowned derived calendar to the MPP writer.
        Path input = folder.resolve("task-calendar.xml");
        Files.writeString(input, taskCalendarXml());
        byte[] original = Files.readAllBytes(input);
        var project = new MspImporter().importProject(input.toString(), (progress, label) -> {});
        var modelTask = project.findByUniqueId(1L);
        assertNotNull(modelTask);
        var modelCalendar = (WorkingCalendar) modelTask.getWorkCalendar();
        assertEquals("Task only", modelCalendar.getName());
        var modelParent = modelCalendar.getBaseCalendar();
        assertNotNull(modelParent);
        var snapshot = Mpp14Export.snapshot(project);
        var snapshotTask = snapshot.getTasks().stream().filter(t -> "Design".equals(t.getName())).findFirst().orElseThrow();
        assertNotNull(snapshotTask.getCalendar());
        assertFalse(snapshotTask.getCalendar().isDerived());
        assertFalse(snapshotTask.getCalendar().isWorkingDate(HOLIDAY));
        assertFalse(snapshotTask.getCalendar().isWorkingDate(PARENT_HOLIDAY));
        assertEquals(LocalTime.of(8, 0), snapshotTask.getCalendar().getHours(DayOfWeek.MONDAY).getFirst().getStart());

        Path output = folder.resolve("task-calendar.mpp");
        new Mpp14Writer().write(snapshot, output.toFile());
        var reopened = new MPPReader().read(output.toFile());
        assertEquals(List.of(), reopened.getIgnoredErrors());
        var saved = reopened.getTaskByUniqueID(snapshotTask.getUniqueID());
        assertNotNull(saved.getCalendar());
        assertEquals(snapshotTask.getCalendar().getUniqueID(), saved.getCalendar().getUniqueID());
        assertFalse(saved.getCalendar().isWorkingDate(HOLIDAY));
        assertFalse(saved.getCalendar().isWorkingDate(PARENT_HOLIDAY));
        assertEquals(snapshotTask.getCalendar().getHours(DayOfWeek.MONDAY), saved.getCalendar().getHours(DayOfWeek.MONDAY));
        assertSame(modelCalendar, modelTask.getWorkCalendar());
        assertSame(modelParent, modelCalendar.getBaseCalendar());
        assertArrayEquals(original, Files.readAllBytes(input));
        byte[] existing = Files.readAllBytes(output);
        assertThrows(FileAlreadyExistsException.class, () -> new Mpp14Writer().write(snapshot, output.toFile()));
        assertArrayEquals(existing, Files.readAllBytes(output));
    }

    @ParameterizedTest
    @ValueSource(strings = {"weekday", "childException", "parentException", "datedWeek"})
    void independentReadBackDetectsWorkingTimeChangeEvenWithSameUid(String field) throws Exception {
        var project = project();
        var parent = project.getDefaultCalendar();
        var calendar = specificCalendar(project, parent);
        var task = task(project, calendar);
        var owner = project.addResource();
        owner.setName("Calendar owner");
        owner.setID(1);
        owner.setUniqueID(7);
        owner.setCalendar(calendar);
        var bytes = new ByteArrayOutputStream();
        new Mpp14Writer().write(project, bytes);
        byte[] original = bytes.toByteArray();
        var read = new MPPReader().read(new ByteArrayInputStream(original));
        assertEquals(calendar.getUniqueID(), read.getTaskByUniqueID(task.getUniqueID()).getCalendar().getUniqueID());
        switch (field) {
            case "weekday" -> {
                var hours = calendar.getCalendarHours(DayOfWeek.MONDAY);
                hours.clear();
                hours.add(new LocalTimeRange(LocalTime.of(9, 0), LocalTime.NOON));
                hours.add(new LocalTimeRange(LocalTime.of(13, 0), LocalTime.of(18, 0)));
            }
            case "childException" -> calendar.addCalendarException(LocalDate.of(2026, 12, 25)).setName("Child");
            case "parentException" -> parent.addCalendarException(LocalDate.of(2026, 12, 28)).setName("Parent");
            case "datedWeek" -> {
                var week = calendar.addWorkWeek();
                week.setName("Restricted week");
                week.setDateRange(new org.mpxj.LocalDateRange(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 29)));
                week.setCalendarDayType(DayOfWeek.MONDAY, org.mpxj.DayType.NON_WORKING);
            }
            default -> fail("invalid test case");
        }
        var failure = assertThrows(IOException.class, () -> Mpp14ReadBack.verify(project, original));
        assertTrue(failure.getMessage().contains("task " + task.getUniqueID() + " calendar"), failure.getMessage());
        assertSame(calendar, task.getCalendar());
        assertEquals(calendar.getUniqueID(), read.getTaskByUniqueID(task.getUniqueID()).getCalendar().getUniqueID());
        assertArrayEquals(bytes.toByteArray(), original);
    }

    @Test
    void unresolvedPositiveTaskCalendarIsRefusedBeforeWriting() throws Exception {
        var project = project();
        var task = task(project, null);
        task.setCalendarUniqueID(9999);
        assertNull(task.getCalendar());
        var stream = new ByteArrayOutputStream();
        var failure = assertThrows(IOException.class, () -> new Mpp14Writer().write(project, stream));
        assertTrue(failure.getMessage().contains("task " + task.getUniqueID() + " calendar"), failure.getMessage());
        assertEquals(0, stream.size());
        assertEquals(9999, task.getCalendarUniqueID());
    }

    @Test
    void aTaskWithoutExplicitCalendarStillUsesProjectDefault() throws Exception {
        var project = project();
        var task = task(project, null);
        var bytes = new ByteArrayOutputStream();
        new Mpp14Writer().write(project, bytes);
        var copy = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray()));
        assertNull(copy.getTaskByUniqueID(task.getUniqueID()).getCalendar());
        assertEquals(project.getDefaultCalendar().getUniqueID(), copy.getDefaultCalendar().getUniqueID());
        assertFalse(copy.getDefaultCalendar().isWorkingDate(PARENT_HOLIDAY));
    }

    @Test
    void baseCalendarNameIsNotSubjectToResourceNameNormalization() throws Exception {
        var project = project();
        var calendar = specificCalendar(project, null);
        var task = task(project, calendar);
        var bytes = new ByteArrayOutputStream();
        new Mpp14Writer().write(project, bytes);
        calendar.setName("Different base calendar");
        var failure = assertThrows(IOException.class, () -> Mpp14ReadBack.verify(project, bytes.toByteArray()));
        assertTrue(failure.getMessage().contains("task " + task.getUniqueID() + " calendar name"), failure.getMessage());
    }

    @Test
    void resourceNameNormalizationRequiresSameOwner() throws Exception {
        var project = project();
        var calendar = specificCalendar(project, project.getDefaultCalendar());
        var task = task(project, calendar);
        var first = project.addResource();
        first.setUniqueID(7);
        first.setID(1);
        first.setName("First owner");
        first.setCalendar(calendar);
        var second = project.addResource();
        second.setUniqueID(8);
        second.setID(2);
        second.setName("Second owner");
        var bytes = new ByteArrayOutputStream();
        new Mpp14Writer().write(project, bytes);
        first.setCalendar(null);
        second.setCalendar(calendar);
        var failure = assertThrows(IOException.class, () -> Mpp14ReadBack.verify(project, bytes.toByteArray()));
        assertTrue(failure.getMessage().contains("task " + task.getUniqueID() + " calendar name"), failure.getMessage());
    }

    @Test
    void aNamedExceptionChangeCannotHideBehindIdenticalWorkingHours() throws Exception {
        var project = project();
        var calendar = specificCalendar(project, null);
        var task = task(project, calendar);
        var bytes = new ByteArrayOutputStream();
        new Mpp14Writer().write(project, bytes);
        calendar.getException(HOLIDAY).setName("Changed holiday label");
        var failure = assertThrows(IOException.class, () -> Mpp14ReadBack.verify(project, bytes.toByteArray()));
        assertTrue(failure.getMessage().contains("task " + task.getUniqueID() + " calendar exception names"), failure.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"daily", "weekly", "multiYear"})
    void taskRecurringExceptionNamesSurviveNativeEncodingAndExplicitExpansion(String kind) throws Exception {
        var project = project();
        var calendar = specificCalendar(project, null);
        var task = task(project, calendar);
        var rule = new org.mpxj.RecurringData();
        rule.setUseEndDate(true);
        if ("daily".equals(kind)) {
            rule.setRecurrenceType(org.mpxj.RecurrenceType.DAILY);
            rule.setStartDate(LocalDate.of(2026, 1, 5));
            rule.setFinishDate(LocalDate.of(2026, 1, 9));
            rule.setFrequency(1);
        } else if ("weekly".equals(kind)) {
            rule.setRecurrenceType(org.mpxj.RecurrenceType.WEEKLY);
            rule.setStartDate(LocalDate.of(2026, 1, 5));
            rule.setFinishDate(LocalDate.of(2026, 1, 30));
            rule.setFrequency(2);
            rule.setWeeklyDay(DayOfWeek.MONDAY, true);
        } else {
            // MPP14 cannot encode a multi-year interval; the writer deliberately
            // emits named individual dated occurrences instead.
            rule.setRecurrenceType(org.mpxj.RecurrenceType.YEARLY);
            rule.setStartDate(LocalDate.of(2026, 1, 1));
            rule.setFinishDate(LocalDate.of(2028, 12, 31));
            rule.setFrequency(2);
            rule.setDayNumber(15);
            rule.setMonthNumber(3);
        }
        calendar.addCalendarException(rule).setName("Periodic holiday");
        var bytes = new ByteArrayOutputStream();
        new Mpp14Writer().write(project, bytes);
        var read = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray()));
        var saved = read.getTaskByUniqueID(task.getUniqueID()).getCalendar();
        assertNotNull(saved);
        var dates = rule.getDates();
        assertTrue(dates.length > 0);
        for (LocalDate day : dates) {
            assertFalse(saved.isWorkingDate(day));
            assertTrue(saved.getCalendarExceptions().stream().anyMatch(e ->
                "Periodic holiday".equals(e.getName()) && (e.getRecurring() == null
                    ? !day.isBefore(e.getFromDate()) && !day.isAfter(e.getToDate())
                    : java.util.Arrays.asList(e.getRecurring().getDates()).contains(day))));
        }
    }

    @Test
    void noExplicitTaskCalendarStillVerifiesIgnoreResourceCalendarFlag() throws Exception {
        var project = project();
        var task = task(project, null);
        task.setIgnoreResourceCalendar(true);
        var resource = project.addResource();
        resource.setUniqueID(7);
        resource.setID(1);
        resource.setName("Worker");
        resource.setCalendar(specificCalendar(project, null));
        var allocation = task.addResourceAssignment(resource);
        allocation.setStart(task.getStart());
        allocation.setFinish(task.getFinish());
        allocation.setUnits(100);
        allocation.setWork(Duration.getInstance(8, TimeUnit.HOURS));
        allocation.setActualWork(Duration.getInstance(0, TimeUnit.HOURS));
        allocation.setRemainingWork(Duration.getInstance(8, TimeUnit.HOURS));
        var bytes = new ByteArrayOutputStream();
        new Mpp14Writer().write(project, bytes);
        var read = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray()));
        assertNull(read.getTaskByUniqueID(task.getUniqueID()).getCalendar());
        assertTrue(read.getTaskByUniqueID(task.getUniqueID()).getIgnoreResourceCalendar());
        task.setIgnoreResourceCalendar(false);
        var failure = assertThrows(IOException.class, () -> Mpp14ReadBack.verify(project, bytes.toByteArray()));
        assertTrue(failure.getMessage().contains("task " + task.getUniqueID() + " calendar ignore resource calendar"), failure.getMessage());
    }

    @Test
    void implicitTaskCalendarStillVerifiesDeclaredProjectDefaultIdentity() throws Exception {
        var project = project();
        var task = task(project, null);
        var alternate = specificCalendar(project, null);
        var bytes = new ByteArrayOutputStream();
        new Mpp14Writer().write(project, bytes);
        project.setDefaultCalendar(alternate);
        var failure = assertThrows(IOException.class, () -> Mpp14ReadBack.verify(project, bytes.toByteArray()));
        assertTrue(failure.getMessage().contains("task " + task.getUniqueID() + " calendar project default"), failure.getMessage());
    }

    @Test
    void checkedUidCannotHideForeignParentReference() throws Exception {
        var project = project();
        var parent = project.getDefaultCalendar();
        task(project, parent); // The first task caches this valid calendar.
        var calendar = specificCalendar(project, parent);
        var second = task(project, calendar);
        var owner = project.addResource();
        owner.setName("Owner");
        owner.setUniqueID(7);
        owner.setID(1);
        owner.setCalendar(calendar);
        var bytes = new ByteArrayOutputStream();
        new Mpp14Writer().write(project, bytes);
        var foreign = project().getDefaultCalendar();
        foreign.setUniqueID(parent.getUniqueID()); // Same UID and working definition, different container.
        calendar.setParent(foreign);
        var failure = assertThrows(IOException.class, () -> Mpp14ReadBack.verify(project, bytes.toByteArray()));
        assertTrue(failure.getMessage().contains("task " + second.getUniqueID() + " calendar parent"), failure.getMessage());
    }

    @Test
    void excessiveWorkingDaysOnlyRecurrenceIsRejectedBeforeWriterExpansion(@TempDir Path folder) throws Exception {
        var project = project();
        var calendar = project.addDefaultBaseCalendar(); // one declaration: no upstream sorting expansion
        calendar.setName("Bounded exception calendar");
        var task = task(project, calendar);
        var rule = new org.mpxj.RecurringData() {
            @Override public LocalDate[] getDates() {
                throw new AssertionError("writer reached getDates before checking the recurrence record bound");
            }
        };
        rule.setRecurrenceType(org.mpxj.RecurrenceType.DAILY);
        rule.setFrequency(1);
        rule.setWorkingDaysOnly(true);
        rule.setUseEndDate(true);
        rule.setStartDate(LocalDate.of(2027, 1, 1));
        rule.setFinishDate(LocalDate.of(2137, 1, 1));
        calendar.addCalendarException(rule).setName("Unsupported oversized span");
        var writer = new Mpp14Writer();
        byte[] prefix = {2, 4, 6};
        var stream = new ByteArrayOutputStream();
        stream.write(prefix);
        var error = assertThrows(IOException.class, () -> writer.write(project, stream));
        assertTrue(error.getMessage().contains("before recurrence expansion"), error.getMessage());
        Path absent = folder.resolve("oversized.mpp");
        assertThrows(IOException.class, () -> writer.write(project, absent.toFile()));
        Path existing = folder.resolve("existing.mpp");
        Files.write(existing, prefix);
        assertThrows(FileAlreadyExistsException.class, () -> writer.write(project, existing.toFile()));
        assertFalse(Files.exists(absent));
        assertArrayEquals(prefix, Files.readAllBytes(existing));
        assertArrayEquals(prefix, stream.toByteArray());
        assertSame(calendar, task.getCalendar());
        assertSame(rule, calendar.getCalendarExceptions().getFirst().getRecurring());
    }

    @Test
    void longContiguousDailySpanIsOneSupportedRecord() throws Exception {
        var project = project();
        var calendar = project.addDefaultBaseCalendar();
        calendar.setName("Long contiguous calendar");
        var task = task(project, calendar);
        var rule = new org.mpxj.RecurringData();
        rule.setRecurrenceType(org.mpxj.RecurrenceType.DAILY);
        rule.setFrequency(1);
        rule.setUseEndDate(true);
        var first = LocalDate.of(2027, 1, 1);
        var last = LocalDate.of(2137, 1, 1);
        rule.setStartDate(first);
        rule.setFinishDate(last);
        calendar.addCalendarException(rule).setName("Long holiday span");
        var bytes = new ByteArrayOutputStream();
        new Mpp14Writer().write(project, bytes);
        var read = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray()));
        assertEquals(List.of(), read.getIgnoredErrors());
        var saved = read.getTaskByUniqueID(task.getUniqueID()).getCalendar();
        assertNotNull(saved);
        var exception = saved.getCalendarExceptions().getFirst();
        assertEquals("Long holiday span", exception.getName());
        assertEquals(first, exception.getFromDate());
        assertEquals(last, exception.getToDate());
        assertFalse(saved.isWorkingDate(first));
        assertFalse(saved.isWorkingDate(last));
    }

    private static ProjectFile project() {
        var project = new ProjectFile();
        var standard = project.addDefaultBaseCalendar();
        standard.setName("Standard");
        standard.addCalendarException(PARENT_HOLIDAY).setName("Parent holiday");
        project.setDefaultCalendar(standard);
        return project;
    }

    private static ProjectCalendar specificCalendar(ProjectFile project, ProjectCalendar parent) {
        var calendar = parent == null ? project.addDefaultBaseCalendar() : project.addDefaultDerivedCalendar();
        if (calendar.getUniqueID() == null) calendar.setUniqueID(100 + project.getCalendars().size());
        calendar.setName("Task calendar " + calendar.getUniqueID());
        calendar.setParent(parent);
        var hours = calendar.addCalendarHours(DayOfWeek.MONDAY);
        hours.clear();
        hours.add(new LocalTimeRange(LocalTime.of(8, 0), LocalTime.of(11, 0)));
        hours.add(new LocalTimeRange(LocalTime.NOON, LocalTime.of(17, 0)));
        calendar.setWorkingDay(DayOfWeek.MONDAY, true);
        calendar.addCalendarException(HOLIDAY).setName("Task holiday");
        return calendar;
    }

    private static Task task(ProjectFile project, ProjectCalendar calendar) {
        var task = project.addTask();
        task.setName("Design");
        task.setStart(MONDAY);
        task.setFinish(MONDAY.plusHours(9));
        task.setDuration(Duration.getInstance(1, TimeUnit.DAYS));
        task.setPercentageComplete(0);
        task.setCalendar(calendar);
        return task;
    }

    private static String taskCalendarXml() {
        StringBuilder days = new StringBuilder();
        for (int day = 1; day <= 7; day++)
            days.append("<WeekDay><DayType>").append(day).append("</DayType><DayWorking>").append(day > 1 && day < 7 ? 1 : 0)
                .append("</DayWorking>").append(day > 1 && day < 7 ? "<WorkingTimes><WorkingTime><FromTime>08:00:00</FromTime>"
                    + "<ToTime>16:00:00</ToTime></WorkingTime></WorkingTimes>" : "").append("</WeekDay>");
        days.append("<WeekDay><DayType>0</DayType><DayWorking>0</DayWorking><TimePeriod><FromDate>2026-11-30T00:00:00</FromDate>"
            + "<ToDate>2026-11-30T23:59:00</ToDate></TimePeriod></WeekDay>");
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <Project xmlns="http://schemas.microsoft.com/project">
            <SaveVersion>14</SaveVersion><StartDate>2026-11-23T08:00:00</StartDate><CalendarUID>1</CalendarUID>
            <MinutesPerDay>480</MinutesPerDay><MinutesPerWeek>2400</MinutesPerWeek>
            <Calendars><Calendar><UID>1</UID><Name>Standard</Name><IsBaseCalendar>1</IsBaseCalendar><WeekDays>%s</WeekDays></Calendar>
            <Calendar><UID>2</UID><Name>Task only</Name><IsBaseCalendar>0</IsBaseCalendar><BaseCalendarUID>1</BaseCalendarUID>
            <WeekDays><WeekDay><DayType>0</DayType><DayWorking>0</DayWorking><TimePeriod><FromDate>2026-12-24T00:00:00</FromDate>
            <ToDate>2026-12-24T23:59:00</ToDate></TimePeriod></WeekDay></WeekDays></Calendar></Calendars>
            <Tasks><Task><UID>1</UID><ID>1</ID><Name>Design</Name><OutlineLevel>1</OutlineLevel><CalendarUID>2</CalendarUID>
            <Start>2026-11-23T08:00:00</Start><Finish>2026-11-23T16:00:00</Finish><Duration>PT8H0M0S</Duration>
            </Task></Tasks><Resources/><Assignments/></Project>
            """.formatted(days);
    }
}

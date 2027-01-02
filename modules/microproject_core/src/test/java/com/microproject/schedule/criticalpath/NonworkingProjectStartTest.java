/*******************************************************************************
 * MIT License
 * Copyright (c) 2027 microProject
 *******************************************************************************/
package com.microproject.schedule.criticalpath;

import static org.junit.jupiter.api.Assertions.*;
import java.time.Instant;
import com.microproject.datatype.Duration;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ConstraintType;
import com.microproject.undo.DataFactoryUndoController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Regression candidate for #4256/#4106. Fixture dates follow the same
 * fixed UTC project calendar convention as NonworkingProjectStartImportTest.
 * The assertions describe planned behavior, not native MSP measurements.
 */
class NonworkingProjectStartTest {
    private static final long SUNDAY = at("2026-06-07T18:00:00Z");
    private static final long MONDAY = at("2026-06-08T08:00:00Z");
    private static final long HOUR = 3_600_000L;
    private static long at(String text) { return Instant.parse(text).toEpochMilli(); }

    private static Project project(long start) {
        var history = new DataFactoryUndoController();
        var pool = ResourcePool.createRourcePool("planned-boundary", history);
        pool.setLocal(true);
        var project = Project.createProject(pool, history);
        project.initialize(false, false);
        project.setStart(start);
        project.setStartConstraint(start);
        return project;
    }

    private static NormalTask task(Project project, String name, long duration) {
        var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
        task.setName(name);
        task.setDuration(duration);
        return task;
    }

    @ParameterizedTest
    @CsvSource({"SNLT,false","FNLT,false",
                "ASAP,true","SNLT,true","FNLT,true"})
    void feasibleDeadlineDoesNotMakeTheFirstWorkingStartNonworking(
            ConstraintType.Kind kind, boolean dependent) throws Exception {
        var project = project(SUNDAY);
        try {
            var first = dependent ? task(project, "Predecessor", HOUR) : null;
            var target = task(project, "Target", HOUR);
            long limit = at("2026-06-09T17:00:00Z");
            target.setScheduleConstraint(kind.code(), kind == ConstraintType.Kind.ASAP ? 0L : limit);
            if (dependent)
                DependencyService.getInstance().newDependency(first, target,
                    DependencyType.Kind.FS, 0L, project);
            project.recalculate();
            long start = MONDAY + (dependent ? HOUR : 0);
            assertAll(
                () -> assertEquals(start, target.getStart()),
                () -> assertEquals(start + HOUR, target.getEnd()),
                () -> assertEquals(HOUR, target.getDurationMillis()),
                () -> assertEquals(0L, target.getActualStart()),
                () -> assertEquals(kind, target.getConstraintTypeKind()),
                () -> assertEquals(kind == ConstraintType.Kind.ASAP ? 0L : limit, target.getConstraintDate()),
                () -> assertEquals(SUNDAY, project.getStartConstraint()));
            if (dependent) assertEquals(start, first.getEnd());
            project.recalculate();
            assertEquals(start, target.getStart(), "recalculation must not reintroduce the nonworking boundary");
        } finally { project.dispose(); }
    }

    @ParameterizedTest
    @EnumSource(value=ConstraintType.Kind.class, names={"ASAP","SNLT","FNLT"})
    void alreadyWorkingStartIsNotShifted(ConstraintType.Kind kind) {
        var project = project(MONDAY);
        try {
            var target = task(project, "Working start", HOUR);
            long limit = at("2026-06-09T17:00:00Z");
            target.setScheduleConstraint(kind.code(), kind == ConstraintType.Kind.ASAP ? 0L : limit);
            project.recalculate();
            assertEquals(MONDAY, target.getStart());
            assertEquals(MONDAY + HOUR, target.getEnd());
            assertEquals(kind, target.getConstraintTypeKind());
        } finally { project.dispose(); }
    }

    @Test
    void aTaskCalendarWorkingOnSundayIsAuthoritative() throws Exception {
        var project = project(SUNDAY);
        try {
            var task = task(project, "Sunday work", HOUR);
            var calendar = com.microproject.model.calendar.WorkingCalendar.getStandardBasedInstance();
            var day = new com.microproject.model.calendar.WorkDay();
            var hours = new com.microproject.model.calendar.WorkingHours();
            hours.setInterval(0, com.microproject.model.calendar.WorkingHours.hourTime(17),
                com.microproject.model.calendar.WorkingHours.hourTime(23));
            day.setWorkingHours(hours);
            calendar.setWeekDay(0, day);
            task.setWorkCalendar(calendar);
            task.setScheduleConstraint(ConstraintType.Kind.FNLT.code(), at("2026-06-09T17:00:00Z"));
            project.recalculate();
            assertEquals(SUNDAY, task.getStart());
            assertEquals(SUNDAY + HOUR, task.getEnd());
        } finally { project.dispose(); }
    }

    @ParameterizedTest
    @EnumSource(value=ConstraintType.Kind.class, names={"SNLT","FNLT"})
    void markingPositiveDurationAsMilestoneDoesNotTurnWorkIntoAZeroPoint(ConstraintType.Kind kind) {
        var project = project(SUNDAY);
        try {
            var target = task(project, "Marked positive duration", HOUR);
            target.setMarkTaskAsMilestone(true);
            assertTrue(target.isMilestone());
            assertEquals(HOUR, target.getDurationMillis());
            long limit = at("2026-06-09T17:00:00Z");
            target.setScheduleConstraint(kind.code(), kind == ConstraintType.Kind.ASAP ? 0L : limit);
            project.recalculate();
            assertTrue(target.isMarkTaskAsMilestone());
            assertEquals(HOUR, target.getDurationMillis());
            assertEquals(MONDAY, target.getStart());
            assertEquals(MONDAY + HOUR, target.getEnd());
            assertEquals(kind, target.getConstraintTypeKind());
        } finally { project.dispose(); }
    }

    @Test
    void explicitManualDatesAreNotMoved() {
        var project = project(SUNDAY);
        try {
            var manual = task(project, "Manual", HOUR);
            manual.setManuallyScheduled(true);
            manual.setScheduleConstraint(ConstraintType.Kind.FNLT.code(), at("2026-06-09T17:00:00Z"));
            manual.setManualDates(SUNDAY, SUNDAY + HOUR);
            project.recalculate();
            assertEquals(SUNDAY, manual.getStart());
            assertEquals(SUNDAY + HOUR, manual.getEnd());
        } finally { project.dispose(); }
    }

    @ParameterizedTest
    @CsvSource({"2026-06-07T18:00:00Z","2026-06-08T09:00:00Z"})
    void fixedStartIsNotReinterpretedAsAnAutomaticDeadline(String authored) {
        var project = project(SUNDAY);
        try {
            var fixed = task(project, "Fixed", HOUR);
            long date = at(authored);
            fixed.setScheduleConstraint(ConstraintType.Kind.MSO.code(), date);
            project.recalculate();
            assertEquals(date, fixed.getStart());
            assertEquals(date, fixed.getConstraintDate());
            assertEquals(ConstraintType.Kind.MSO, fixed.getConstraintTypeKind());
        } finally { project.dispose(); }
    }

    @ParameterizedTest
    @EnumSource(value=ConstraintType.Kind.class, names={"SNLT","FNLT"})
    void impossibleDeadlineIsNotSilentlyMovedToTheNextWorkingDay(ConstraintType.Kind kind) {
        var project = project(SUNDAY);
        try {
            var target = task(project, "Infeasible", HOUR);
            long limit = SUNDAY + HOUR;
            target.setScheduleConstraint(kind.code(), limit);
            project.recalculate();
            // This is the existing required-date priority of the scheduler,
            // not a promise that an impossible task is feasible.
            assertEquals(kind, target.getConstraintTypeKind());
            assertEquals(limit, target.getConstraintDate());
            assertTrue((kind == ConstraintType.Kind.SNLT ? target.getStart() : target.getEnd()) <= limit);
        } finally { project.dispose(); }
    }

    @Test
    void recordedActualStartIsNotMoved() {
        var project = project(SUNDAY);
        try {
            var actual = task(project, "Started", 2 * HOUR);
            actual.setScheduleConstraint(ConstraintType.Kind.SNLT.code(), at("2026-06-09T17:00:00Z"));
            actual.setActualStart(MONDAY + HOUR);
            project.recalculate();
            assertEquals(MONDAY + HOUR, actual.getActualStart());
            assertEquals(MONDAY + HOUR, actual.getStart());
        } finally { project.dispose(); }
    }

    @Test
    void zeroAndElapsedDoNotEnterThePositiveWorkingDurationPolicy() {
        var project = project(SUNDAY);
        try {
            var point = task(project, "Point", 0L);
            var elapsed = task(project, "Elapsed", Duration.setAsElapsedHours(HOUR));
            long limit = at("2026-06-09T17:00:00Z");
            point.setScheduleConstraint(ConstraintType.Kind.SNLT.code(), limit);
            elapsed.setScheduleConstraint(ConstraintType.Kind.FNLT.code(), limit);
            project.recalculate();
            assertEquals(SUNDAY, point.getStart());
            assertEquals(com.microproject.datatype.TimeUnit.ELAPSED_HOURS, elapsed.getDurationDisplayUnit());
            assertEquals(SUNDAY, elapsed.getStart());
            // The independent elapsed-end assertion is a separate RED on the
            // unmodified master (#4316). This contract is only that working-start
            // normalization does not move the elapsed or zero boundary.
        } finally { project.dispose(); }
    }
}

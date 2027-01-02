/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.IOException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.mpxj.DayType;
import org.mpxj.LocalTimeRange;
import org.mpxj.ProjectCalendar;
import org.mpxj.ProjectCalendarHours;
import org.mpxj.ProjectFile;
import org.mpxj.RecurrenceType;
import org.mpxj.Task;

/**
 * A calendar UID in a task record is not sufficient: the independent MPP
 * reader can discard a derived calendar which is not owned by a resource.
 * Verify resolved identity and its working-time definition before any
 * output is published. Calendar comparisons are shared by all referring tasks.
 */
final class Mpp14TaskCalendarReadBack {
    // Bound proof expansion of recurring exceptions; huge unprovable calendars
    // must not lead to unbounded repeated work for every referencing task.
    private static final long MAX_EXCEPTION_PROOF = 131_072;
    private final ProjectFile source;
    private final ProjectFile read;
    private final Mpp14ResourceIds resourceIds;
    private final Set<Integer> checked = new HashSet<>();

    Mpp14TaskCalendarReadBack(ProjectFile source, ProjectFile read, Mpp14ResourceIds resourceIds) {
        this.source = source;
        this.read = read;
        this.resourceIds = resourceIds;
    }

    void verify(String taskKey, Task before, Task after) throws IOException {
        String key = taskKey + " calendar";
        ProjectCalendar expected = before.getCalendar();
        ProjectCalendar saved = after.getCalendar();
        Integer declared = before.getCalendarUniqueID();
        if (expected == null && declared != null && declared != 0 && declared != -1) {
            throw new IOException("Unresolved MPP14 " + key + " UID " + declared);
        }
        if (!Objects.equals(uid(expected), uid(saved))) {
            throw new IOException("MPP14 read-back mismatch for " + key + " (expected resolved UID "
                + uid(expected) + ", got " + uid(saved) + ")");
        }
        compare(key + " ignore resource calendar", before.getIgnoreResourceCalendar(), after.getIgnoreResourceCalendar());
        if (expected == null) {
            // Even without an explicit calendar, this task uses the document default.
            // A source without a declared default can have one synthesized by the reader.
            var defaultCalendar = source.getDefaultCalendar();
            if (defaultCalendar != null)
                verifyCalendar(key + " project default", defaultCalendar, read.getDefaultCalendar(), new HashSet<>());
            return;
        }
        verifyCalendar(key, expected, saved, new HashSet<>());
    }

    private void verifyCalendar(String key, ProjectCalendar expected, ProjectCalendar saved,
            Set<Integer> visiting) throws IOException {
        Integer identity = expected.getUniqueID();
        compare(key + " identity", identity, uid(saved));
        // Validate the particular reference before reusing a previously checked UID.
        // Parent references are direct object references, unlike task UID lookups.
        if (identity == null || source.getCalendars().getByUniqueID(identity) != expected
                || read.getCalendars().getByUniqueID(identity) != saved) {
            throw new IOException("Unresolved MPP14 " + key + " UID " + identity);
        }
        if (checked.contains(identity)) return;
        if (!visiting.add(identity)) {
            throw new IOException("Invalid parent graph for MPP14 " + key);
        }

        verifyName(key, expected, saved);
        compare(key + " parent", uid(expected.getParent()), uid(saved.getParent()));
        if (expected.getParent() != null) {
            verifyCalendar(key + " parent", expected.getParent(), saved.getParent(), visiting);
        }

        // Effective inherited weekdays are compared in addition to the parent
        // relationship. Dated weeks retain their override/default distinction.
        for (DayOfWeek day : DayOfWeek.values()) {
            compare(key + " " + day + " working status", expected.isWorkingDay(day), saved.isWorkingDay(day));
            compare(key + " " + day + " hours", ranges(expected.getHours(day)), ranges(saved.getHours(day)));
        }
        compare(key + " dated weeks", weeks(expected), weeks(saved));
        // Expanded exception ranges compare schedule meaning even when the
        // writer represents a recurrence with individual dated exceptions.
        compare(key + " exceptions", exceptions(key, expected), exceptions(key, saved));
        compare(key + " exception names", exceptionNames(key, expected), exceptionNames(key, saved));

        visiting.remove(identity);
        checked.add(identity);
    }

    private void verifyName(String key, ProjectCalendar expected, ProjectCalendar saved) throws IOException {
        if (Objects.equals(text(expected.getName()), text(saved.getName()))) return;
        // MPXJ MPPReader supplies the resource name for a derived resource
        // calendar: AbstractCalendarFactory names only base calendar records.
        // This is a known reader normalization, not proof of another calendar.
        // Permit it only with the same resolved resource owner (after UID projection).
        if (expected.isDerived() && saved.isDerived()) {
            var owners = source.getResources().stream().filter(r -> r.getCalendar() == expected).toList();
            if (owners.size() == 1) {
                var owner = read.getResourceByUniqueID(resourceIds.get(owners.getFirst().getUniqueID()));
                if (owner != null && owner.getCalendar() == saved) {
                    String fallback = owner.getName();
                    if (fallback == null || fallback.isEmpty()) fallback = "Unnamed Resource";
                    if (Objects.equals(fallback, saved.getName())) return;
                }
            }
        }
        compare(key + " name", text(expected.getName()), text(saved.getName()));
    }

    private static Integer uid(ProjectCalendar calendar) {
        return calendar == null ? null : calendar.getUniqueID();
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }

    private static List<LocalTimeRange> ranges(ProjectCalendarHours hours) {
        return hours == null ? List.of() : List.copyOf(hours);
    }

    private record Day(DayType type, List<LocalTimeRange> hours) {}
    private record Week(String name, LocalDate from, LocalDate through, List<Day> days) {}

    private static List<Week> weeks(ProjectCalendar calendar) {
        var result = new ArrayList<Week>();
        for (var week : calendar.getWorkWeeks()) {
            var days = new ArrayList<Day>(7);
            for (DayOfWeek day : DayOfWeek.values()) {
                var type = week.getCalendarDayType(day);
                days.add(new Day(type, type == DayType.DEFAULT ? List.of() : ranges(week.getCalendarHours(day))));
            }
            var dates = week.getDateRange();
            result.add(new Week(text(week.getName()), dates == null ? null : dates.getStart(),
                dates == null ? null : dates.getEnd(), List.copyOf(days)));
        }
        return List.copyOf(result);
    }

    private record ExceptionPeriod(LocalDate from, LocalDate through, List<LocalTimeRange> hours) {}

    private static List<ExceptionPeriod> exceptions(String key, ProjectCalendar calendar) throws IOException {
        // Limit expansion before invoking MPXJ's expansion API, since a compact
        // declaration can otherwise represent many thousands of occurrences.
        long estimate = 0;
        for (var exception : calendar.getCalendarExceptions()) {
            var rule = exception.getRecurring();
            if (rule == null || rule.getRecurrenceType() == RecurrenceType.DAILY && Integer.valueOf(1).equals(rule.getFrequency())) {
                estimate++;
            } else {
                LocalDate first = rule.getStartDate();
                LocalDate last = rule.getFinishDate();
                long span = first == null || last == null ? 0L : Math.max(0L, ChronoUnit.DAYS.between(first, last) + 1);
                long count = rule.getOccurrences() == null ? 0L : Math.max(0L, rule.getOccurrences());
                if (span == 0L && count == 0L) {
                    throw new IOException("Cannot prove recurring exceptions for MPP14 " + key);
                }
                estimate += Math.max(span, count);
            }
            if (estimate > MAX_EXCEPTION_PROOF) {
                throw new IOException("Too many recurring exception dates to verify MPP14 " + key);
            }
        }
        return calendar.getExpandedCalendarExceptions().stream()
            .map(e -> new ExceptionPeriod(e.getFromDate(), e.getToDate(), List.copyOf(e))).toList();
    }

    private record NamedException(LocalDate from, LocalDate through, String name) {}

    /** Expanded MPXJ exception objects omit the label. Compare labels from the
     * original declarations, using dates rather than the recurrence encoding. */
    private static List<NamedException> exceptionNames(String key, ProjectCalendar calendar) throws IOException {
        var names = new ArrayList<NamedException>();
        for (var exception : calendar.getCalendarExceptions()) {
            String name = text(exception.getName());
            var rule = exception.getRecurring();
            // Ordinary daily spans are kept by the writer. Other recurrence forms
            // can be encoded as individual occurrences; their labels must survive.
            if (rule == null || rule.getRecurrenceType() == RecurrenceType.DAILY
                    && Integer.valueOf(1).equals(rule.getFrequency()) && !rule.getWorkingDaysOnly()) {
                var from = exception.getFromDate();
                var through = exception.getToDate();
                if (from == null || through == null) throw new IOException("Invalid exception dates for MPP14 " + key);
                names.add(new NamedException(from, through, name));
            } else {
                for (LocalDate day : rule.getDates()) names.add(new NamedException(day, day, name));
            }
            if (names.size() > MAX_EXCEPTION_PROOF)
                throw new IOException("Too many exception labels to verify MPP14 " + key);
        }
        names.sort(java.util.Comparator.comparing(NamedException::from)
            .thenComparing(NamedException::through).thenComparing(NamedException::name));
        return List.copyOf(names);
    }

    private static void compare(String key, Object expected, Object actual) throws IOException {
        if (!Objects.equals(expected, actual)) {
            throw new IOException("MPP14 read-back mismatch for " + key);
        }
    }
}

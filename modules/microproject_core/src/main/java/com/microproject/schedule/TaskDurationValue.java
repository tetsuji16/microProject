/*
 * MIT License
 * Copyright (c) 2027 microProject
 */
package com.microproject.schedule;

import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.calendar.WorkCalendar;
import java.util.Objects;

/**
 * Prototype immutable view of the task's single entered duration. The existing
 * encoded value is the whole fact (amount, unit, estimated and elapsed flags);
 * there is no independently writable elapsed amount or display-only unit.
 *
 * <p>Working duration continues to use the supplied task calendar. Elapsed
 * duration never consults a work calendar. This primitive does not own task
 * dates, labor, actuals, assignment projections, or persistence.
 */
public record TaskDurationValue(long encoded) {
    public TaskDurationValue {
        if (encoded < 0 || Duration.millis(encoded) < 0)
            throw new IllegalArgumentException("Task duration must be non-negative");
        int unit = Duration.getType(encoded);
        if (unit == TimeUnit.PERCENT || unit == TimeUnit.ELAPSED_PERCENT || unit == TimeUnit.NON_TEMPORAL)
            throw new IllegalArgumentException("A task interval needs a temporal duration unit");
    }

    public long millis() {
        return Duration.millis(encoded);
    }

    public boolean elapsed() {
        return Duration.isElapsed(encoded);
    }

    public int unit() {
        return Duration.getType(encoded);
    }

    public boolean estimated() {
        return Duration.isEstimated(encoded);
    }

    /**
     * Retain the unit and estimate even when the edited span becomes zero.
     * The existing encoding is reused without adding another field.
     */
    public TaskDurationValue withMillis(long value) {
        if (value < 0 || value > Duration.millis(Long.MAX_VALUE))
            throw new IllegalArgumentException("Task duration outside encoded range");
        return new TaskDurationValue(Duration.setAsEstimated(
            Duration.clear(encoded) | value, estimated()));
    }

    /**
     * The scheduler uses nonzero signed date anchors, negative on reverse
     * passes. Ahead is addition in that signed coordinate; behind subtraction.
     * A zero elapsed span is an exact point, not a calendar-normalized date.
     */
    public long offset(long signedAnchor, boolean ahead, WorkCalendar calendar, boolean preferSooner) {
        long delta = ahead ? millis() : -millis();
        if (!elapsed()) return Objects.requireNonNull(calendar, "calendar").add(signedAnchor, delta, preferSooner);
        if (signedAnchor == 0L)
            throw new IllegalArgumentException("Elapsed interval needs a resolved date");
        long result = Math.addExact(signedAnchor, delta);
        if (result == 0L || (result < 0L) != (signedAnchor < 0L))
            throw new ArithmeticException("Elapsed interval crosses the scheduler's signed date boundary");
        return result;
    }

    /** Recalculate the typed duration from two resolved physical dates. */
    public TaskDurationValue withSpan(long start, long finish, WorkCalendar calendar) {
        if (start <= 0L || finish < start)
            throw new IllegalArgumentException("Invalid task date interval");
        long length = elapsed() ? Math.subtractExact(finish, start)
            : Objects.requireNonNull(calendar, "calendar").compare(finish, start, false);
        return withMillis(length);
    }
}

/*
 * MIT License
 * Copyright (c) 2027 microProject
 */
package com.microproject.schedule;

import static org.junit.jupiter.api.Assertions.*;
import java.time.Instant;
import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.calendar.WorkingCalendar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TaskDurationValueTest {
    private static final long HOUR = 3_600_000L;
    private static long at(String text) {
        return Instant.parse(text).toEpochMilli();
    }

    @ParameterizedTest
    @CsvSource({"2030-06-07T17:00:00Z,1","2030-06-09T18:00:00Z,12",
        "2030-06-07T17:00:00Z,24","2030-06-07T17:00:00Z,72"})
    void elapsedSpanUsesNeitherWorkCalendarNorRounding(String text, long hours) {
        long start=at(text);
        long finish=start+hours*HOUR;
        var typed=new TaskDurationValue(Duration.setAsElapsedHours(hours*HOUR));
        assertAll(
            () -> assertTrue(typed.elapsed()),
            () -> assertEquals(TimeUnit.ELAPSED_HOURS,typed.unit()),
            () -> assertEquals(finish,typed.offset(start,true,null,false)),
            () -> assertEquals(start,typed.offset(finish,false,null,true)),
            () -> assertEquals(-start,typed.offset(-finish,true,null,false)),
            () -> assertEquals(-finish,typed.offset(-start,false,null,true)),
            () -> assertEquals(typed,typed.withSpan(start,finish,null)));
    }

    @Test
    void workingOffsetAndSpanDelegateExactlyToExistingCalendar() {
        long start=at("2030-06-07T16:00:00Z");
        var calendar=WorkingCalendar.getStandardBasedInstance();
        var typed=new TaskDurationValue(Duration.setAsEstimated(Duration.setAsHours(8*HOUR),true));
        long finish=calendar.add(start,8*HOUR,true);
        assertFalse(typed.elapsed());
        assertEquals(finish,typed.offset(start,true,calendar,true));
        assertEquals(calendar.add(finish,-8*HOUR,false),typed.offset(finish,false,calendar,false));
        assertEquals(calendar.add(-finish,8*HOUR,true),typed.offset(-finish,true,calendar,true));
        assertEquals(calendar.compare(finish,start,false),typed.withSpan(start,finish,calendar).millis());
        assertTrue(typed.withSpan(start,finish,calendar).estimated());
        assertEquals(TimeUnit.HOURS,typed.withSpan(start,finish,calendar).unit());
    }

    @Test
    void zeroIsExplicitAndKeepsTypeAndEstimate() {
        long start=at("2030-06-09T18:00:00Z");
        var typed=new TaskDurationValue(Duration.setAsEstimated(Duration.setAsElapsedDays(24*HOUR),true));
        var zero=typed.withMillis(0L);
        assertEquals(0L,zero.millis());
        assertTrue(zero.elapsed());
        assertTrue(zero.estimated());
        assertEquals(TimeUnit.ELAPSED_DAYS,zero.unit());
        assertEquals(start,zero.offset(start,true,null,false));
        assertEquals(-start,zero.offset(-start,false,null,true));
        assertEquals(typed,zero.withMillis(24*HOUR));
        assertEquals(Duration.setAsElapsed(0L),new TaskDurationValue(Duration.setAsElapsed(24*HOUR)).withMillis(0L).encoded());
    }

    @Test
    void invalidSpanCannotOverflowOrBecomeSchedulerSentinel() {
        var typed=new TaskDurationValue(Duration.setAsElapsedHours(HOUR));
        assertThrows(ArithmeticException.class,() -> typed.offset(Long.MAX_VALUE,true,null,true));
        assertThrows(ArithmeticException.class,() -> typed.offset(Long.MIN_VALUE,false,null,true));
        assertThrows(ArithmeticException.class,() -> typed.offset(HOUR,false,null,true));
        assertThrows(IllegalArgumentException.class,() -> typed.offset(0L,true,null,true));
        assertThrows(IllegalArgumentException.class,() -> typed.withSpan(HOUR,1L,null));
        assertThrows(IllegalArgumentException.class,() -> typed.withMillis(-1L));
        assertThrows(IllegalArgumentException.class,() -> typed.withMillis(Long.MAX_VALUE));
        assertThrows(IllegalArgumentException.class,() -> new TaskDurationValue(Duration.setAsHours(-1L)));
        assertThrows(IllegalArgumentException.class,() -> new TaskDurationValue(Duration.setAsElapsedPercent(1L)));
    }
}

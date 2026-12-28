/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.script.object;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.time.Instant;
import java.util.List;
import java.util.LinkedList;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

class TimeIntervalsTest {
    private static final long REFERENCE = Instant.parse("2026-01-15T00:00:00Z").toEpochMilli();

    @Test
    void translationSupportsBothDirectionsAndReusesHistory() {
        TimeIntervals intervals = new TimeIntervals();
        intervals.update(REFERENCE, Long.MAX_VALUE, 3);
        List<TimeWindow> original = List.copyOf(intervals.getWin());

        TimeIntervals forward = intervals.translate(2);
        assertEquals(2, forward.getTranslation());
        assertEquals(2, forward.getWin().size());
        assertContiguous(intervals.getWin());

        TimeIntervals backward = intervals.translate(-2);
        assertEquals(-2, backward.getTranslation());
        assertEquals(original, intervals.getWin());
        assertEquals(original.subList(0, 2), backward.getWin());
    }

    @Test
    void translationCanGenerateWindowsBeforeKnownHistory() {
        TimeIntervals intervals = new TimeIntervals();
        intervals.update(REFERENCE, Long.MAX_VALUE, 3);
        long originalStart = intervals.getStart();

        TimeIntervals generated = intervals.translate(-5);

        assertEquals(-5, generated.getTranslation());
        assertEquals(5, generated.getWin().size());
        assertTrue(intervals.getStart() < originalStart);
        assertContiguous(intervals.getWin());
    }

    // Characterized against the previous implementation with a leap-day reference.
    // Both directions use the next generated boundary, not just the approximate 50 slots.
    @ParameterizedTest
    @CsvSource({
        "1, 2023-11-05, 2023-12-31, 2024-02-25, 2024-04-14, 2024-06-02",
        "2, 2022-02-06, 2023-02-05, 2024-02-04, 2025-01-05, 2025-12-07",
        "3, 2015-07-01, 2019-10-01, 2024-01-01, 2028-01-01, 2032-01-01",
        "4, 1998-01-01, 2011-01-01, 2024-01-01, 2036-01-01, 2048-01-01",
        "5, 1924-01-01, 1974-01-01, 2024-01-01, 2074-01-01, 2124-01-01"
    })
    void generatedRangesRetainExactBoundariesAndExistingEntries(
            int scale, String a, String b, String c, String d, String e) {
        long reference = Instant.parse("2024-02-29T17:36:00Z").toEpochMilli();
        TimeWindow marker = new TimeWindow();
        marker.setId(77);
        marker.setS(1);
        marker.setE(2);
        var backward = new LinkedList<>(List.of(marker));
        assertEquals(-2, TimeIntervals.generateWindows(scale, reference, 0, Long.MAX_VALUE, -2, backward));
        assertEquals(3, backward.size());
        assertRange(backward.get(0), a, b);
        assertRange(backward.get(1), b, c);
        assertSame(marker, backward.getLast());

        var forward = new LinkedList<>(List.of(marker));
        assertEquals(2, TimeIntervals.generateWindows(scale, reference, 0, Long.MAX_VALUE, 2, forward));
        assertEquals(3, forward.size());
        assertSame(marker, forward.getFirst());
        assertRange(forward.get(1), c, d);
        assertRange(forward.get(2), d, e);
        assertEquals(0, TimeIntervals.generateWindows(scale, reference, 0, Long.MAX_VALUE, 0, forward));
        assertEquals(3, forward.size());
        assertSame(marker, forward.getFirst());
        assertEquals(77, marker.getId());
        assertEquals(1L, marker.getS());
        assertEquals(2L, marker.getE());
    }

    private static void assertRange(TimeWindow window, String start, String end) {
        assertEquals(0, window.getId());
        assertEquals(Instant.parse(start + "T00:00:00Z").toEpochMilli(), window.getS());
        assertEquals(Instant.parse(end + "T00:00:00Z").toEpochMilli(), window.getE());
    }

    private static void assertContiguous(List<TimeWindow> windows) {
        for (int index = 1; index < windows.size(); index++)
            assertEquals(windows.get(index - 1).getE(), windows.get(index).getS());
    }
}

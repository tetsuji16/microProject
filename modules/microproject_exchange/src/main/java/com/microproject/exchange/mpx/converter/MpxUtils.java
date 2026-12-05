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
package com.microproject.exchange.mpx.converter;

import java.math.BigInteger;

import com.microproject.core.time.TimephasedType;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.TimeUnit;
import org.mpxj.Duration;

/**
 * Utility class for safe handling of MPXJ nullable wrapper types.
 * MPXJ library methods often return nullable wrapper types (Integer, Long, BigInteger)
 * which can be null for incomplete or malformed .mpp files. This class provides 
 * null-safe unboxing operations.
 * 
 * @author ProjectLibre
 */
public class MpxUtils {

    /**
     * Safely unbox a BigInteger to int, returning 0 for null.
     */
    public static int safeIntValue(BigInteger value) {
        return value != null ? value.intValue() : 0;
    }

    /**
     * Safely unbox an Integer to int, returning 0 for null.
     * Use when null should be treated as zero.
     */
    public static int safeIntValue(Integer value) {
        return value != null ? value : 0;
    }

    /**
     * Safely unbox an Integer to int, returning a default value for null.
     */
    public static int safeIntValue(Integer value, int defaultValue) {
        return value != null ? value : defaultValue;
    }

    /**
     * Safely unbox a Long to long, returning 0L for null.
     */
    public static long safeLongValue(Long value) {
        return value != null ? value : 0L;
    }

    /**
     * Safely unbox a Long to long, returning a default value for null.
     */
    public static long safeLongValue(Long value, long defaultValue) {
        return value != null ? value : defaultValue;
    }

    /**
     * Safely get TimephasedType from a BigInteger type ID (MPXJ's getType() returns BigInteger).
     * Returns null if typeId is null or if the ID is not recognized.
     */
    public static TimephasedType safeGetTimephasedType(BigInteger typeId) {
        if (typeId == null) {
            return null;
        }
        return TimephasedType.getInstance(typeId.intValue());
    }

    /**
     * Safely get TimephasedType from an Integer type ID.
     * Returns null if typeId is null or if the ID is not recognized.
     */
    public static TimephasedType safeGetTimephasedType(Integer typeId) {
        if (typeId == null) {
            return null;
        }
        return TimephasedType.getInstance(typeId);
    }

    /**
     * Safely get TimephasedType, defaulting to REMAINING_WORK if null.
     * Use when a default type is acceptable for malformed data.
     */
    public static TimephasedType safeGetTimephasedTypeOrDefault(Integer typeId) {
        TimephasedType result = safeGetTimephasedType(typeId);
        return result != null ? result : TimephasedType.REMAINING_WORK;
    }

    /**
     * Number of minutes represented by one unit of the given MPXJ TimeUnit value
     * (see {@code org.mpxj.TimeUnit.getValue()}).
     *
     * MPXJ TimeUnit is 0-based: MINUTES=0, HOURS=1, DAYS=2, WEEKS=3, MONTHS=4,
     * PERCENT=5, YEARS=6, ELAPSED_MINUTES=7 ... ELAPSED_YEARS=12, ELAPSED_PERCENT=13,
     * NULL=14. Elapsed variants use the same multipliers as their non-elapsed forms.
     * PERCENT, NULL and unknown values fall back to minutes (1.0) so that malformed
     * data never indexes out of bounds.
     *
     * @param timeUnitValue MPXJ TimeUnit value (0-based)
     * @return minutes per unit
     */
    public static double minutesPerUnit(int timeUnitValue) {
        switch (timeUnitValue) {
            case 1:  // HOURS
            case 8:  // ELAPSED_HOURS
                return 60.0;
            case 2:  // DAYS
            case 9:  // ELAPSED_DAYS
                return 1440.0;
            case 3:  // WEEKS
            case 10: // ELAPSED_WEEKS
                return 10080.0;
            case 4:  // MONTHS
            case 11: // ELAPSED_MONTHS
                return 43200.0;
            case 6:  // YEARS
            case 12: // ELAPSED_YEARS
                return 518400.0;
            default: // MINUTES(0), ELAPSED_MINUTES(7), PERCENT(5), ELAPSED_PERCENT(13), NULL(14), unknown
                return 1.0;
        }
    }

    /**
     * Convert an MPXJ Duration to milliseconds, returning 0L for null.
     */
    public static long toMillis(Duration d) {
        if (d == null)
            return 0L;
        return (long) (d.getDuration() * minutesPerUnit(d.getUnits().getValue()) * 60000.0);
    }

    private static final org.mpxj.TimeUnitDefaultsContainer MPXJ_DEFAULTS = new org.mpxj.ProjectFile().getProjectProperties();

    /**
     * Returns the time-unit defaults (MinutesPerDay, MinutesPerWeek, DaysPerMonth) declared by the
     * source project, or MPXJ's defaults (480 minutes per day) when no source project is known.
     * Working days and weeks in leveling delays and lags must use these, not a 24-hour day.
     */
    public static org.mpxj.TimeUnitDefaultsContainer timeUnitDefaults(org.mpxj.ProjectFile source) {
        return source == null ? MPXJ_DEFAULTS : source.getProjectProperties();
    }

    /**
     * Convert a project duration using the source project's declared time-unit
     * defaults. In MPXJ, a non-elapsed day or week depends on MinutesPerDay or
     * MinutesPerWeek; elapsed units retain their wall-clock length.
     */
    public static long toMillis(Duration duration, org.mpxj.TimeUnitDefaultsContainer defaults) {
        if (duration == null)
            return 0L;
        org.mpxj.TimeUnit unit = duration.getUnits();
        if (unit == org.mpxj.TimeUnit.PERCENT || unit == org.mpxj.TimeUnit.ELAPSED_PERCENT)
            throw new IllegalArgumentException("Percent durations must be converted as percentages");
        double millisValue;
        if (defaults == null) {
            millisValue = duration.getDuration() * minutesPerUnit(unit.getValue()) * 60_000.0d;
        } else {
            org.mpxj.Duration minutes = duration.convertUnits(org.mpxj.TimeUnit.MINUTES, defaults);
            millisValue = minutes.getDuration() * 60_000.0d;
        }
        long millis = checkedDurationMillis(millisValue);
        return unit != null && unit.isElapsed()
            ? com.microproject.datatype.Duration.setAsElapsed(millis) : millis;
    }

    /**
     * Converts a delay-like duration (task or assignment leveling delay). A percent delay has no
     * meaning as a time span, so it is imported as no delay instead of failing the whole import.
     */
    public static long toDelayMillis(Duration duration, org.mpxj.TimeUnitDefaultsContainer defaults) {
        if (duration != null && (duration.getUnits() == org.mpxj.TimeUnit.PERCENT
                || duration.getUnits() == org.mpxj.TimeUnit.ELAPSED_PERCENT))
            return 0L;
        return toMillis(duration, defaults);
    }

    private static long checkedDurationMillis(double value) {
        long maximum = (1L << 57) - 1L;
        if (!Double.isFinite(value) || value < -maximum || value > maximum)
            throw new IllegalArgumentException("MPXJ duration is outside the supported millisecond range");
        return Math.round(value);
    }

    /**
     * Converts an MPXJ duration to the encoded duration representation required by
     * task schedules. Raw millisecond values can overlap the internal unit bits and
     * are therefore not safe to pass to {@code Task.setDuration} directly.
     */
    public static long toProjectDuration(org.mpxj.Duration duration) {
		return toProjectDuration(duration, DurationDefaults.PRODUCT_DEFAULTS);
	}

	/** Encodes an MPXJ duration using the owning project's unit defaults. */
	public static long toProjectDuration(org.mpxj.Duration duration, DurationDefaults defaults) {
        if (duration == null)
            return 0L;
        return com.microproject.datatype.Duration.getInstance(duration.getDuration(), toProjectTimeUnit(duration.getUnits()), defaults);
    }

    static int toProjectTimeUnit(org.mpxj.TimeUnit unit) {
        if (unit == null)
            return TimeUnit.MINUTES;
        return switch (unit) {
            case MINUTES -> TimeUnit.MINUTES;
            case HOURS -> TimeUnit.HOURS;
            case DAYS -> TimeUnit.DAYS;
            case WEEKS -> TimeUnit.WEEKS;
            case MONTHS -> TimeUnit.MONTHS;
            case YEARS -> TimeUnit.YEARS;
            case PERCENT -> TimeUnit.PERCENT;
            case ELAPSED_MINUTES -> TimeUnit.ELAPSED_MINUTES;
            case ELAPSED_HOURS -> TimeUnit.ELAPSED_HOURS;
            case ELAPSED_DAYS -> TimeUnit.ELAPSED_DAYS;
            case ELAPSED_WEEKS -> TimeUnit.ELAPSED_WEEKS;
            case ELAPSED_MONTHS -> TimeUnit.ELAPSED_MONTHS;
            case ELAPSED_YEARS -> TimeUnit.ELAPSED_YEARS;
            case ELAPSED_PERCENT -> TimeUnit.ELAPSED_PERCENT;
            default -> TimeUnit.MINUTES;
        };
    }

    /** Maps one project unit to MPXJ without relying on coincidental enum ordinals. */
    public static org.mpxj.TimeUnit toMpxTimeUnit(int unit) {
        return switch (unit) {
            case TimeUnit.MINUTES -> org.mpxj.TimeUnit.MINUTES;
            case TimeUnit.HOURS -> org.mpxj.TimeUnit.HOURS;
            case TimeUnit.DAYS -> org.mpxj.TimeUnit.DAYS;
            case TimeUnit.WEEKS -> org.mpxj.TimeUnit.WEEKS;
            case TimeUnit.MONTHS -> org.mpxj.TimeUnit.MONTHS;
            case TimeUnit.YEARS -> org.mpxj.TimeUnit.YEARS;
            case TimeUnit.PERCENT -> org.mpxj.TimeUnit.PERCENT;
            case TimeUnit.ELAPSED_MINUTES -> org.mpxj.TimeUnit.ELAPSED_MINUTES;
            case TimeUnit.ELAPSED_HOURS -> org.mpxj.TimeUnit.ELAPSED_HOURS;
            case TimeUnit.ELAPSED_DAYS -> org.mpxj.TimeUnit.ELAPSED_DAYS;
            case TimeUnit.ELAPSED_WEEKS -> org.mpxj.TimeUnit.ELAPSED_WEEKS;
            case TimeUnit.ELAPSED_MONTHS -> org.mpxj.TimeUnit.ELAPSED_MONTHS;
            case TimeUnit.ELAPSED_YEARS -> org.mpxj.TimeUnit.ELAPSED_YEARS;
            case TimeUnit.ELAPSED_PERCENT -> org.mpxj.TimeUnit.ELAPSED_PERCENT;
            default -> throw new IllegalArgumentException("Unsupported project duration unit: " + unit);
        };
    }
}

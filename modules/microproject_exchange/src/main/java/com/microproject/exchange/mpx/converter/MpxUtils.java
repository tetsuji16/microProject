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
import com.microproject.exchange.normalize.ExternalDuration;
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
        return ExternalDuration.toMillis(duration, defaults);
    }

    /**
     * Converts a delay-like duration (task or assignment leveling delay). A percent delay has no
     * meaning as a time span, so it is imported as no delay instead of failing the whole import.
     */
    public static long toDelayMillis(Duration duration, org.mpxj.TimeUnitDefaultsContainer defaults) {
        return ExternalDuration.toDelayMillis(duration, defaults);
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
        return ExternalDuration.toProjectDuration(duration, defaults);
    }

    static int toProjectTimeUnit(org.mpxj.TimeUnit unit) {
        return ExternalDuration.projectTimeUnit(unit);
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

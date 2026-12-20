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
package com.microproject.field;

import java.text.Format;
import java.util.function.Supplier;

import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationFormat;
import com.microproject.datatype.Hyperlink;
import com.microproject.datatype.Rate;
import com.microproject.datatype.RateFormat;

/**
 * Formats a {@link Field} value for display and export. Every method takes the field's flags and
 * formats as arguments, so it can be exercised without building a model. The parsing counterpart is
 * {@link FieldTextParser}.
 */
public final class FieldTextFormat {
	private static final String EMPTY_STRING = "";

	private FieldTextFormat() {
	}

	/**
	 * Displays {@code value}. {@code displayDuration} supplies the duration to show instead of
	 * {@code value} when the field is a task's own duration; it may be null.
	 */
	public static String toText(Object value, Format format, Object defaultValue, boolean hideZeroValues,
			boolean hyperlink, String fieldId, Class<?> displayType, Supplier<Duration> displayDuration,
			FieldContext context) {
		if (value == null)
			return EMPTY_STRING;
		if (defaultValue != null && hideZeroValues && defaultValue.equals(value))
			return EMPTY_STRING;
		if (format != null) {
			if (context != null && context.getDurationDefaults() != null
					&& format instanceof DurationFormat durationFormat && value instanceof Duration duration) {
				if (displayDuration != null)
					duration = displayDuration.get();
				return durationFormat.format(duration, context.getDurationDefaults());
			}
			if (context != null && context.getDurationDefaults() != null
					&& format instanceof RateFormat rateFormat && value instanceof Rate rate)
				return rateFormat.format(rate, new StringBuffer(), new java.text.FieldPosition(0),
					context.getDurationDefaults()).toString();
			return format.format(value);
		}
		if (hyperlink)
			return ((Hyperlink) value).toString();
		if (value instanceof Boolean bool)
			return BooleanText.label(fieldId, bool); // Yes/No as Microsoft Project shows it
		return FieldConverter.toString(value, displayType, null);
	}

	/** The label of a choice, {@code noChoice} for an unknown value of a field limited to its choices. */
	public static String convertValueToStringUsingOptions(Select select, boolean dontLimitToChoices, Object value,
			String noChoice) {
		String result = (String) select.getKey(value);
		if (result != null)
			return result;
		else if (value instanceof String)
			return value.toString();
		if (!dontLimitToChoices)
			return noChoice;
		return value.toString();
	}

	/** Durations are exported as days; any other value is exported unchanged. */
	public static Object convertValueForExport(Object value) {
		if (value instanceof Duration duration)
			value = Double.valueOf(duration.getAsDays());
		return value;
	}
}

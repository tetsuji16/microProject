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
package com.microproject.reports.adapter;

import com.microproject.configuration.Configuration;
import com.microproject.field.Field;

/** Parses the encoded field names used by legacy report definitions. */
public final class DecoratedField {
	private static final String FIELD_MARKER = "FIELD";
	private static final String TEXT_MARKER = "MODText";
	private static final String TIME_MARKER = "TIME";

	private final String fieldName;
	private final boolean textField;
	private long start;
	private long end;
	private boolean timeBased;
	private final String method;

	public DecoratedField(String name) {
		textField = name.contains(TEXT_MARKER);
		fieldName = valueAfter(name, FIELD_MARKER, name);
		method = parseMethod(name);
		TimeRange range = parseTimeRange(name);
		timeBased = range != null;
		start = range == null ? 0 : range.start();
		end = range == null ? 0 : range.end();
	}

	public String getFieldName() { return fieldName; }
	public boolean isSubField() { return false; }
	public boolean isTextField() { return textField; }
	public boolean isTimeBased() { return timeBased; }
	public void setTimeBased(boolean timeBased) { this.timeBased = timeBased; }
	public void setStart(long start) { this.start = start; }
	public void setEnd(long end) { this.end = end; }
	public long getStart() { return start; }
	public long getEnd() { return end; }
	public String getMethod() { return method; }
	public Class<?> getClazz() { return null; }

	Field fieldForReportField() {
		return Configuration.getFieldFromId("Field." + fieldName);
	}

	private static String parseMethod(String name) {
		int marker = name.indexOf("METHOD");
		if (marker < 0) return "";
		String value = name.substring(marker + "METHOD".length());
		return value.substring(0, value.indexOf('_'));
	}

	private static TimeRange parseTimeRange(String name) {
		int marker = name.indexOf(TIME_MARKER);
		if (marker < 0) return null;
		String timeString = name.substring(marker + TIME_MARKER.length());
		String startString = timeString.substring(0, timeString.indexOf('_'));
		String endString = timeString.substring(timeString.indexOf('_') + 1);
		endString = endString.substring(0, endString.indexOf('_'));
		return new TimeRange(Long.parseLong(startString), Long.parseLong(endString));
	}

	private static String valueAfter(String name, String marker, String fallback) {
		int index = name.indexOf(marker);
		return index < 0 ? fallback : name.substring(index + marker.length());
	}

	private record TimeRange(long start, long end) { }
}

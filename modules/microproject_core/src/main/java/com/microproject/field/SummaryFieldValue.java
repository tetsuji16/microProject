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

import java.util.Map;
import java.util.function.Function;

import com.microproject.datatype.Duration;
import com.microproject.datatype.Money;
import com.microproject.datatype.Work;

/** Converts numeric visitor results to the configured field's display value. */
final class SummaryFieldValue {
	private SummaryFieldValue() { }

	// Field.build normalizes primitives to boxed classes. Retain the domain factories:
	// Duration and Work interpret the numeric input as encoded milliseconds.
	private static final Map<Class<?>, Function<Double, ?>> CONVERTERS = Map.of(
			Boolean.class, value -> value.doubleValue() != 0.0,
			Byte.class, Double::byteValue,
			Short.class, Double::shortValue,
			Integer.class, Double::intValue,
			Long.class, Double::longValue,
			Float.class, Double::floatValue,
			Double.class, Function.identity(),
			Money.class, value -> Money.getInstance(value.doubleValue()),
			Duration.class, Duration::getInstanceFromDouble,
			Work.class, Work::getWorkInstanceFromDouble);

	static Object materialize(Double value, Class<?> type) {
		var converter = type == null ? null : CONVERTERS.get(type);
		if (converter == null)
			throw new IllegalArgumentException("Class " + type + " cannot be converted from a Double");
		return converter.apply(value);
	}
}

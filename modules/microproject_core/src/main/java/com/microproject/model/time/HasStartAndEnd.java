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
package com.microproject.model.time;


/**
 * A range exposed as a start and an end instant.
 * <p>
 * Both values are GMT-read milliseconds (see ADR-0003). Callers must compare the two values
 * directly instead of converting them to a local {@code Date} or {@code LocalDateTime}.
 * <p>
 * The duration covered by the pair is {@code getEnd() - getStart()}, so the end instant itself
 * is not part of that duration; a range whose start and end are equal has a zero duration and is
 * still a valid range (an empty range is expressed separately, for example by
 * {@link MutableInterval#clear()}).
 * <p>
 * This interface only reads the range. Mutable implementations keep their own setters, and range
 * arithmetic ({@code union}, {@code inter}) belongs to {@link MutableInterval}.
 */
public interface HasStartAndEnd {
	/** @return the inclusive start instant, in GMT-read milliseconds */
	public long getStart();

	/** @return the end instant, in GMT-read milliseconds; not included in {@code getEnd() - getStart()} */
	public long getEnd();
}

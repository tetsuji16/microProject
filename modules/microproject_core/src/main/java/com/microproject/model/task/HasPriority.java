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
package com.microproject.model.task;
/**
 * Contract for objects with a Microsoft Project priority value.
 *
 * <p>{@code priority} backs {@code Field.priority}, declared in
 * {@code configuration.xml} with {@code range minimum="0" maximum="1000" step="20"}.
 * Tasks and projects default to {@code 500}. The setter clamps a value outside
 * {@link #MIN_PRIORITY}..{@link #MAX_PRIORITY} to the nearest bound and does not round
 * values inside it (#1903). Microsoft Project only accepts priorities from 0 to 1000 and
 * gives 1000 the "never level" meaning; values that reach the setter from a file or a program
 * are clamped rather than rejected so a slightly malformed file still opens, and an
 * out-of-range value cannot take on or lose the 1000 meaning by accident. The field editor
 * keeps its own declared range.
 *
 * <p>Resource leveling reads the value. A task at {@code 1000} is never delayed by
 * leveling; the priority-based order protects higher-priority work ahead of lower-priority
 * work. Setting a priority does not change dates by itself.
 */
public interface HasPriority {
	/** The lowest Microsoft Project priority. */
	int MIN_PRIORITY = 0;
	/** The highest Microsoft Project priority; a task at this priority is never leveled. */
	int MAX_PRIORITY = 1000;

	/** Clamps {@code priority} to {@link #MIN_PRIORITY}..{@link #MAX_PRIORITY}. */
	static int clampPriority(int priority) {
		return Math.max(MIN_PRIORITY, Math.min(MAX_PRIORITY, priority));
	}

	/**
	 * @return the stored priority, {@code 500} by default
	 */
	int getPriority();

	/**
	 * @param priority the priority to store; clamped to 0..1000
	 */
	void setPriority(int priority);
}

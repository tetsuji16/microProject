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
 * Tasks and projects default to {@code 500}. The setter stores the value unchanged and
 * neither clamps nor rounds it: the field and UI layers own range validation, and a
 * value read from a file must survive a load and save cycle as it was stored.
 *
 * <p>Resource leveling reads the value. A task at {@code 1000} is never delayed by
 * leveling, and higher priorities are leveled later than lower ones. Priority never
 * changes dates on its own.
 */
public interface HasPriority {
	/**
	 * @return the stored priority, {@code 500} by default
	 */
	int getPriority();

	/**
	 * @param priority the priority to store; stored unchanged
	 */
	void setPriority(int priority);
}

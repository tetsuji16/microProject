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
package com.microproject.schedule;

import java.io.Serializable;

/**
 * Contract for objects that carry a user delay plus a leveling delay.
 *
 * <p>{@code delay} is the user-entered delay, exposed as {@code Field.delay}
 * ({@code duration="true"}); {@code levelingDelay} comes from {@link CanBeLeveled}.
 * Both are milliseconds and both are persisted.
 *
 * <p>{@link #calcTotalDelay()} returns the sum that scheduling applies, so callers
 * that need the effective shift must use it rather than reading either field alone.
 *
 * <p>The interface extends {@link Serializable} because implementations are stored in
 * MPO and POD streams. {@code DelayableImpl} keeps its class name,
 * {@code serialVersionUID}, and the {@code delay} / {@code levelingDelay} field names,
 * and the old {@code com.microproject.pm.scheduling.DelayableImpl} name stays in
 * {@code ClassRelocations} so older streams still resolve.
 */
public interface Delayable extends Serializable, CanBeLeveled {
    long getDelay();
    void setDelay(long delay);
    long calcTotalDelay();
}

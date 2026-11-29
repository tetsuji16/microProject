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

/**
 * Contract for objects that resource leveling can delay.
 *
 * <p>{@code levelingDelay} is the delay leveling adds on top of the task's own
 * {@code delay}. It is stored in milliseconds and is exposed as
 * {@code Field.levelingDelay} ({@code duration="true"}) by {@code configuration.xml}.
 * Leveling owns this value: it is written when a leveling result is applied and
 * cleared when the result is cleared, so ordinary editing code must not treat it as a
 * user-entered field.
 *
 * <p>Task scheduling applies this value directly as a work-calendar shift. Consumers
 * that combine it with the user delay use {@link Delayable#calcTotalDelay()}.
 */
public interface CanBeLeveled {
    long getLevelingDelay();
    void setLevelingDelay(long levelingDelay);

}

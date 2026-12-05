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
package com.microproject.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class DisplayMathTest {
	@Test
	void progressWidthIsProportionalToRatio() {
		assertEquals(50.0d, DisplayMath.progressWidth(100.0d, 0.5d), 0.00001d);
		assertEquals(10.0d, DisplayMath.progressWidth(100.0d, 0.1d), 0.00001d);
	}

	@Test
	void clampProgressValueClampsOutOfRangeAndNaN() {
		assertEquals(0.0d, DisplayMath.clampProgressValue(-0.20d), 0.00001d);
		assertEquals(1.0d, DisplayMath.clampProgressValue(1.50d), 0.00001d);
		assertEquals(0.0d, DisplayMath.clampProgressValue(Double.NaN), 0.00001d);
		assertEquals(0.44d, DisplayMath.clampProgressValue(0.44d), 0.00001d);
	}
}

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

import java.math.RoundingMode;

import org.apache.commons.lang3.math.NumberUtils;

/** Numeric helpers shared by the editors and the file exchange. */
public class MathUtils {
	private static final int DECENT_SCALE = 6;

	/** Rounds to six decimal places, halves away from zero, which removes binary floating-point residue. */
	public static double roundToDecentPrecision(double value) {
		// BigDecimal has no NaN or infinity, but typed text such as an infinity sign can parse to one. The cast
		// turns NaN into 0 and infinity into a value that the range check of every percent editor rejects.
		double finite = Double.isFinite(value) ? value : (long) value;
		return NumberUtils.toScaledBigDecimal(Double.valueOf(finite), DECENT_SCALE, RoundingMode.HALF_UP).doubleValue();
	}
}

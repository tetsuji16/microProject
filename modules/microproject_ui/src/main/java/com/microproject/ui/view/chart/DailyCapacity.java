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
package com.microproject.ui.view.chart;

import java.text.NumberFormat;
import java.util.Locale;

/** Hours for one displayed resource graph interval, including nonworking days. */
record DailyCapacity(double work, double available) {
	double remaining() {
		return Math.max(0, available - work);
	}

	double excess() {
		return Math.max(0, work - available);
	}

	String describe(Locale locale) {
		var format = NumberFormat.getNumberInstance(locale);
		String[] labels = switch (locale.getLanguage()) {
			case "ja" -> new String[]{"割当", "稼働可能", "余力", "超過"};
			case "de" -> new String[]{"Arbeit", "Kapazität", "Frei", "Überlastung"};
			default -> new String[]{"Work", "Capacity", "Remaining", "Overload"};
		};
		return (excess() > 0 ? "⚠ " : "") + labels[0] + " " + format.format(work) + " h · "
				+ labels[1] + " " + format.format(available) + " h · "
				+ (excess() > 0 ? labels[3] + " " + format.format(excess())
						: labels[2] + " " + format.format(remaining())) + " h";
	}
}

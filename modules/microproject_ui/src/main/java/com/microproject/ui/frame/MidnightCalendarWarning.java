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
package com.microproject.ui.frame;

import java.util.ResourceBundle;
import java.util.function.Consumer;

import com.microproject.application.ProjectLoadWorkflow;
import com.microproject.util.Alert;

/**
 * Warns once after a standalone open when the file's calendars have working times that cross
 * midnight, as the CCPM samples distributed before 2026-12-07 do (#2167). The project is never changed.
 */
final class MidnightCalendarWarning {
	private MidnightCalendarWarning() {
	}

	/** @return whether a warning was shown */
	static boolean warnIfWorkingTimeCrossesMidnight(String fileName) {
		return warnIfWorkingTimeCrossesMidnight(fileName, Alert::warn);
	}

	static boolean warnIfWorkingTimeCrossesMidnight(String fileName, Consumer<String> warning) {
		if (!ProjectLoadWorkflow.inspection().crossesMidnight(fileName))
			return false;
		warning.accept(ResourceBundle.getBundle("com.microproject.ui.frame.loadwarnings")
			.getString("midnightCalendar.warning"));
		return true;
	}
}

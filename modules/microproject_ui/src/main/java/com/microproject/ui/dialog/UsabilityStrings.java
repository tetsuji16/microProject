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
package com.microproject.ui.dialog;

import java.text.MessageFormat;
import java.time.Duration;
import java.util.StringJoiner;

import com.microproject.model.resource.ResourceLevelingService.ConflictReason;
import com.microproject.schedule.ccpm.CriticalChainService.BufferStatus;
import com.microproject.ui.i18n.UsabilityText;

/** Localized text shared by the modern usability dialogs. */
public final class UsabilityStrings {
	private UsabilityStrings() { }
	public static String text(String key) {
		return text(key, key);
	}
	/** The bundle text, or {@code fallback} when the key is missing. */
	public static String text(String key, String fallback) {
		return UsabilityText.text(key, fallback);
	}

	public static String conflictReason(ConflictReason reason) {
		return text("leveling.conflict." + reason.name().toLowerCase(java.util.Locale.ROOT));
	}

	public static String ccpmBufferStatus(BufferStatus status) {
		return text(switch (status) {
			case GREEN -> "ccpm.bufferChartGreen";
			case AMBER -> "ccpm.bufferChartAmber";
			case RED -> "ccpm.bufferChartRed";
		});
	}

	// A working day depends on the calendar. Show exact working time, including sub-minute buffers.
	public static String ccpmDuration(long millis) {
		Duration time = Duration.ofMillis(millis);
		StringJoiner units = new StringJoiner(" ");
		if (time.toHours() > 0) units.add(time.toHours() + text("ccpm.summary.hour"));
		if (time.toMinutesPart() > 0) units.add(time.toMinutesPart() + text("ccpm.summary.minute"));
		if (millis == 0 || time.toSecondsPart() > 0 || time.toMillisPart() > 0) {
			units.add(MessageFormat.format(text("ccpm.summary.seconds"), (millis % 60000) / 1000.0));
		}
		return units.toString();
	}
}

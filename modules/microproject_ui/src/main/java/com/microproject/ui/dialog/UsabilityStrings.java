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

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.MessageFormat;
import java.util.Locale;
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
		// The locale MessageFormat uses for the seconds, so every number has the same digits.
		DecimalFormat whole = new DecimalFormat("0",
			DecimalFormatSymbols.getInstance(Locale.getDefault(Locale.Category.FORMAT)));
		// Split before dropping the sign: Long.MIN_VALUE has no positive counterpart.
		long hours = Math.abs(millis / 3_600_000L);
		long minutes = Math.abs(millis / 60_000L % 60);
		long secondMillis = Math.abs(millis % 60_000L);
		StringJoiner units = new StringJoiner(" ");
		if (hours > 0) units.add(whole.format(hours) + text("ccpm.summary.hour"));
		if (minutes > 0) units.add(whole.format(minutes) + text("ccpm.summary.minute"));
		if (millis == 0 || secondMillis > 0) {
			units.add(MessageFormat.format(text("ccpm.summary.seconds"), secondMillis / 1000.0));
		}
		return millis < 0 ? whole.getNegativePrefix() + units : units.toString();
	}
}

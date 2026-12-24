package com.microproject.ui.view.spreadsheet.time;

import com.microproject.timescale.TimeScaleListener;
import com.microproject.ui.view.timescale.CoordinatesConverter;

/** One grid-owned subscription; removal always uses its actual registration source. */
final class UsageTimeScaleSubscription {
	private CoordinatesConverter source;

	void bind(CoordinatesConverter next, TimeScaleListener listener) {
		if (source == next) return;
		if (source != null) source.removeTimeScaleListener(listener);
		source = next;
		if (source != null) source.addTimeScaleListener(listener);
	}
}

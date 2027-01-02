/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One live document's Timeline appearance; survives Swing view recreation. */
final class TimelineStyleStore {
	final Map<Long,TimelineTaskStyle> styles = new LinkedHashMap<>();
	int barCount = 1;
	long rangeStart, rangeEnd;
	final Map<Long,Integer> barOfTask = new LinkedHashMap<>();
	final Map<Integer,TimelineViewSettings.BarRange> ranges = new LinkedHashMap<>();
	private final List<WeakReference<Runnable>> listeners = new ArrayList<>();
	void listen(Runnable observer) { listeners.add(new WeakReference<>(observer)); }
	void refresh() {
		listeners.removeIf(listener -> listener.get() == null);
		for (var listener : List.copyOf(listeners)) {
			var observer = listener.get();
			if (observer != null) observer.run();
		}
	}
}

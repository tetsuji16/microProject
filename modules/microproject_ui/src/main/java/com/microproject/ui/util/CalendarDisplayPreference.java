/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import java.awt.event.HierarchyEvent;
import java.beans.PropertyChangeListener;
import java.time.chrono.Chronology;
import java.time.chrono.HijrahChronology;
import java.time.chrono.IsoChronology;
import java.time.chrono.JapaneseChronology;
import java.time.chrono.MinguoChronology;
import java.time.chrono.ThaiBuddhistChronology;
import java.util.Objects;
import java.util.prefs.Preferences;
import javax.swing.JComponent;
import javax.swing.event.SwingPropertyChangeSupport;

/** An application-user display preference; never a project setting or a date parser. */
public enum CalendarDisplayPreference {
	SYSTEM(null), GREGORIAN(IsoChronology.INSTANCE), JAPANESE(JapaneseChronology.INSTANCE),
	UMM_AL_QURA(HijrahChronology.INSTANCE), MINGUO(MinguoChronology.INSTANCE), THAI_BUDDHIST(ThaiBuddhistChronology.INSTANCE),
	CHINESE_LUNISOLAR(null);

	private static final Preferences STORE = Preferences.userNodeForPackage(CalendarDisplayPreference.class);
	private static final String KEY = "secondaryCalendar";
	private static final SwingPropertyChangeSupport CHANGES = new SwingPropertyChangeSupport(SYSTEM, true);
	private static volatile CalendarDisplayPreference current = read(STORE);
	final Chronology chronology;

	CalendarDisplayPreference(Chronology chronology) { this.chronology = chronology; }
	public static CalendarDisplayPreference current() { return current; }

	static CalendarDisplayPreference read(Preferences settings) {
		try { return valueOf(settings.get(KEY, SYSTEM.name())); }
		catch (IllegalArgumentException unknown) { return SYSTEM; }
	}

	public static void select(CalendarDisplayPreference next) {
		Objects.requireNonNull(next);
		CalendarDisplayPreference old = current;
		if (old == next) return;
		if (next == SYSTEM) STORE.remove(KEY); else STORE.put(KEY, next.name());
		current = next;
		CHANGES.firePropertyChange(KEY, old, next);
	}

	/** Keep live views in sync, including embedded views whose owning dialog was never shown. */
	public static void refreshWhileShowing(JComponent component, Runnable refresh) {
		PropertyChangeListener listener = event -> refresh.run();
		component.addHierarchyListener(event -> {
			if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) == 0) return;
			if (component.isShowing()) {
				CHANGES.addPropertyChangeListener(listener);
				refresh.run();
			} else {
				CHANGES.removePropertyChangeListener(listener);
			}
		});
		if (component.isShowing()) {
			CHANGES.addPropertyChangeListener(listener);
			refresh.run();
		}
	}
}

/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.calendar;

/** Shared test-only observation of calendar registrations, unaffected by collection. */
public final class CalendarRegistryTestProbe {
    private CalendarRegistryTestProbe() { }

    public static long derivedRegistrations() {
        return CalendarService.getInstance().derivedRegistrationCount();
    }
}

/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.FutureTask;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.function.Executable;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.options.CalendarOption;
import com.microproject.options.EditOption;

/** Test-only locale and formatter isolation. No production date formatter is used as an oracle. */
final class GregorianPrimaryDateTestSupport {
    private GregorianPrimaryDateTestSupport() {}

    static java.lang.reflect.Field privateStaticField(Class<?> type, String name) throws ReflectiveOperationException {
        var field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    static void withLocale(Locale locale, Executable action) throws Exception {
        var future = new FutureTask<Void>(() -> {
            Locale original = Locale.getDefault();
            Locale display = Locale.getDefault(Locale.Category.DISPLAY);
            Locale format = Locale.getDefault(Locale.Category.FORMAT);
            TimeZone zone = TimeZone.getDefault();
            CalendarDisplayPreference previous = CalendarDisplayPreference.current();
            var singleton = privateStaticField(EditOption.class, "instance");
            Object originalEditOption = singleton.get(null);
            var calendarSingleton = privateStaticField(CalendarOption.class, "instance");
            CalendarOption originalCalendarOption = (CalendarOption) calendarSingleton.get(null);
            var poolSingleton = privateStaticField(ResourcePool.class, "globalPool");
            Object originalPool = poolSingleton.get(null);
            try {
                Locale.setDefault(locale);
                TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
                Messages.reset();
                singleton.set(null, new EditOption());
                // Work against a private option instead of mutating a previously active project's
                // singleton. Native import may replace this option and the resource-pool singleton.
                CalendarOption.setInstance(CalendarOption.getNewInstance());
                CalendarDisplayPreference.select(CalendarDisplayPreference.GREGORIAN);
                action.execute();
            } catch (Exception e) {
                throw e;
            } catch (Error e) {
                throw e;
            } catch (Throwable t) {
                throw new AssertionError(t);
            } finally {
                Locale.setDefault(original);
                Locale.setDefault(Locale.Category.DISPLAY, display);
                Locale.setDefault(Locale.Category.FORMAT, format);
                TimeZone.setDefault(zone);
                try {
                    singleton.set(null, originalEditOption);
                } finally {
                    try {
                        CalendarOption.setInstance(originalCalendarOption);
                    } finally {
                        poolSingleton.set(null, originalPool);
                    }
                }
                Messages.reset();
                CalendarDisplayPreference.select(previous);
            }
            return null;
        });
        if (SwingUtilities.isEventDispatchThread()) future.run();
        else SwingUtilities.invokeAndWait(future);
        future.get();
    }
}

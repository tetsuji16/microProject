/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.*;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import com.microproject.model.resource.ResourcePool;
import com.microproject.options.CalendarOption;
import com.microproject.options.EditOption;
import com.microproject.undo.DataFactoryUndoController;

@ResourceLock(Resources.LOCALE)
class LocaleOracleFixtureTest {
    @Test
    void restoresExactPriorOwnersAndLocaleWhenAProjectIsCreatedAndAssertionFails() {
        try (var outer = LocaleOracleFixture.use("en-US")) {
            var pool = ResourcePool.createRourcePool("prior-owner", new DataFactoryUndoController());
            var calendar = CalendarOption.getInstance();
            calendar.setShowTimeInDates(true);
            var edit = EditOption.getInstance();
            Locale.setDefault(Locale.Category.DISPLAY, Locale.JAPAN);
            Locale.setDefault(Locale.Category.FORMAT, Locale.GERMANY);
            var thrown = assertThrows(AssertionError.class, () -> {
                try (var inner = LocaleOracleFixture.use("ar-SA")) {
                    ResourcePool.createRourcePool("temporary-owner", new DataFactoryUndoController());
                    CalendarOption.getInstance().setShowTimeInDates(false);
                    EditOption.getInstance().setAddSpaceBeforeLabel(false);
                    throw new AssertionError("deliberate failure");
                }
            });
            assertEquals("deliberate failure", thrown.getMessage());
            assertSame(pool, LocaleOracleFixture.get(LocaleOracleFixture.field(ResourcePool.class, "globalPool")));
            assertSame(calendar, CalendarOption.getInstance());
            assertTrue(calendar.isShowTimeInDates());
            assertSame(edit, EditOption.getInstance());
            assertTrue(edit.isAddSpaceBeforeLabel());
            assertEquals(Locale.US, Locale.getDefault());
            assertEquals(Locale.JAPAN, Locale.getDefault(Locale.Category.DISPLAY));
            assertEquals(Locale.GERMANY, Locale.getDefault(Locale.Category.FORMAT));
        }
    }

    @Test
    void restoresUninitializedOwnersAndOnlyChangesFormatLocale() {
        var pool = LocaleOracleFixture.field(ResourcePool.class, "globalPool");
        var calendar = LocaleOracleFixture.field(CalendarOption.class, "instance");
        var edit = LocaleOracleFixture.field(EditOption.class, "instance");
        try (var outer = LocaleOracleFixture.use("ja-JP")) {
            LocaleOracleFixture.set(pool, null);
            LocaleOracleFixture.set(calendar, null);
            LocaleOracleFixture.set(edit, null);
            try (var inner = LocaleOracleFixture.formatOnly("ar-SA")) {
                assertEquals(Locale.JAPAN, Locale.getDefault());
                assertEquals(Locale.JAPAN, Locale.getDefault(Locale.Category.DISPLAY));
                assertEquals(Locale.forLanguageTag("ar-SA"), Locale.getDefault(Locale.Category.FORMAT));
                ResourcePool.createRourcePool("temporary-owner", new DataFactoryUndoController());
                assertNotNull(CalendarOption.getInstance());
                assertNotNull(EditOption.getInstance());
            }
            assertNull(LocaleOracleFixture.get(pool));
            assertNull(LocaleOracleFixture.get(calendar));
            assertNull(LocaleOracleFixture.get(edit));
            assertEquals(Locale.JAPAN, Locale.getDefault(Locale.Category.FORMAT));
        }
    }
}

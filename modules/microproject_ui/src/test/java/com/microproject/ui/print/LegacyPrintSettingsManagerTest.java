/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.print;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.print.GanttSettings;
import com.microproject.print.PrintSettings;
import com.microproject.print.ScaleToSettings;
import com.microproject.print.ScalingSettings;
import com.microproject.print.ViewSettings;

class LegacyPrintSettingsManagerTest {
	private static final Preferences PREFERENCES = Preferences.userNodeForPackage(PrintSettings.class);
	private static final String PREFERENCE_KEY = "printSettings";
	private static final Field CACHE_FIELD = cacheField();

	private byte[] originalPreferences;
	private PrintSettings originalCache;

	@BeforeEach
	void preserveExistingState() throws Exception {
		originalPreferences = PREFERENCES.getByteArray(PREFERENCE_KEY, null);
		originalCache = (PrintSettings) CACHE_FIELD.get(null);
	}

	@AfterEach
	void restoreExistingState() throws Exception {
		if (originalPreferences == null)
			PREFERENCES.remove(PREFERENCE_KEY);
		else
			PREFERENCES.putByteArray(PREFERENCE_KEY, originalPreferences);
		CACHE_FIELD.set(null, originalCache);
	}

	@Test
	void managerLoadsLegacyFixtureAndReloadsSavedSettingsAfterCacheClear() throws Exception {
		try (InputStream fixture = getClass().getResourceAsStream("/com/microproject/print/legacy-print-settings.bin")) {
			if (fixture == null)
				throw new IllegalStateException("Legacy print settings fixture is missing");
			PREFERENCES.putByteArray(PREFERENCE_KEY, fixture.readAllBytes());
		}
		CACHE_FIELD.set(null, null);

		PrintSettings loaded = PrintSettingsManager.getSettings(null);
		assertLegacyValues(loaded);

		PrintSettingsManager.saveSettings(loaded, null, true);
		CACHE_FIELD.set(null, null);
		PrintSettings reloaded = PrintSettingsManager.getSettings(null);
		assertNotSame(loaded, reloaded, "clearing the manager cache must deserialize a new instance");
		assertLegacyValues(reloaded);
	}

	private static void assertLegacyValues(PrintSettings settings) {
		assertEquals(true, settings.isPdfService());
		assertEquals(2, settings.getScalingIndex());
		assertEquals(2, settings.getViewSettings().size());
		GanttSettings gantt = assertInstanceOf(GanttSettings.class, settings.getViewSettings().get(0));
		assertEquals(false, gantt.isGanttVisible());
		assertEquals(true, gantt.isSpreadSheetVisible());
		assertEquals(ViewSettings.class, settings.getViewSettings().get(1).getClass());

		assertEquals(2, settings.getScalingSettings().size());
		ScaleToSettings scale = assertInstanceOf(ScaleToSettings.class, settings.getScalingSettings().get(0));
		assertEquals(false, scale.isConstrainProportions());
		assertEquals(0.75, scale.getWidth());
		assertEquals(1.5, scale.getHeight());
		assertInstanceOf(ScalingSettings.class, settings.getScalingSettings().get(1));
	}

	private static Field cacheField() {
		try {
			Field field = PrintSettingsManager.class.getDeclaredField("tmpLocalSettings");
			field.setAccessible(true);
			return field;
		} catch (ReflectiveOperationException e) {
			throw new ExceptionInInitializerError(e);
		}
	}
}

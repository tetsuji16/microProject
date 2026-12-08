/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.awt.Panel;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.preference.GlobalPreferences;
import com.microproject.user.ApplicationUser;
import com.microproject.user.DefaultUser;
import com.microproject.util.Environment;

class GraphicManagerNewProjectManagerNameTest {
	private static final Preferences STORE = Preferences.userNodeForPackage(GlobalPreferences.class).node("ui");
	private static final String KEY = "userName";
	private String originalUserName;
	private ApplicationUser originalUser;
	private GraphicManager manager;

	@BeforeEach
	void saveOriginalState() {
		originalUserName = STORE.get(KEY, null);
		originalUser = Environment.getUser();
		Environment.setUser(new DefaultUser());
	}

	@AfterEach
	void restoreOriginalState() {
		try {
			if (manager != null) manager.cleanUp();
		} finally {
			if (originalUserName == null) STORE.remove(KEY);
			else STORE.put(KEY, originalUserName);
			Environment.setUser(originalUser);
		}
	}

	@Test
	void coldManagerUsesStoredPreferencesWithoutPrewarmingOptions() {
		new GlobalPreferences().setUserName("Preferences User");
		manager = new GraphicManager(new Panel());
		assertNull(manager.preferences, "fixture must exercise the first New command before preferences are loaded");
		assertEquals("Preferences User", manager.determineNewProjectManagerName());
		assertEquals("Preferences User", STORE.get(KEY, null));
	}

	@Test
	void absentPreferenceFallsBackWithoutSavingTheOsOrEnvironmentDefault() {
		STORE.remove(KEY);
		Environment.setUser(new DefaultUser() {
			@Override public boolean isExternal() { return true; }
			@Override public String getName() { return "External host user"; }
		});
		manager = new GraphicManager(new Panel());
		assertEquals(System.getProperty("user.name", ""), manager.getPreferences().getUserName(),
			"the existing Options user-name presentation still uses the OS default");
		// Options Apply passes the displayed value even when the name field was untouched.
		GlobalPreferences preferences = manager.getPreferences();
		preferences.setUserName(preferences.getUserName());
		assertEquals("External host user", manager.determineNewProjectManagerName());
		assertNull(STORE.get(KEY, null), "applying the unchanged OS default must not save it or replace the fallback");
	}

	@Test
	void clearingAnAlreadyLoadedPreferenceUsesTheEnvironmentFallback() {
		STORE.put(KEY, "Preferences User");
		manager = new GraphicManager(new Panel());
		assertEquals("Preferences User", manager.determineNewProjectManagerName());
		manager.getPreferences().setUserName("   ");
		assertEquals(DefaultUser.DEFAULT_NAME, manager.determineNewProjectManagerName());
		assertEquals("", STORE.get(KEY, null), "fallback must not replace the saved empty preference");
	}

	@Test
	void hostWithoutAUserRemainsBlankEvenWithAStoredDesktopName() {
		STORE.put(KEY, "Preferences User");
		Environment.setUser(null);
		manager = new GraphicManager(new Panel());
		assertEquals("", manager.determineNewProjectManagerName());
		assertNull(manager.preferences, "a cold host without a user must not load desktop preferences for New");
		manager.getPreferences(); // A host is allowed to have opened Options before New.
		assertEquals("", manager.determineNewProjectManagerName());
		assertEquals("Preferences User", STORE.get(KEY, null));
	}

	@Test
	void unavailablePreferencesFallBackToEnvironmentUser() {
		manager = new GraphicManager(new Panel()) {
			@Override public GlobalPreferences getPreferences() { return null; }
		};
		assertEquals(DefaultUser.DEFAULT_NAME, manager.determineNewProjectManagerName());
	}
}

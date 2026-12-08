/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.preference.GlobalPreferences;
import com.microproject.user.ApplicationUser;
import com.microproject.user.DefaultUser;
import com.microproject.util.Environment;

class GraphicManagerNewProjectManagerNameTest {

	private static final Preferences TEST_STORE = Preferences.userNodeForPackage(GlobalPreferences.class).node("ui");
	private String originalUserName;
	private GlobalPreferences preferences;

	@BeforeEach
	void setUp() {
		originalUserName = TEST_STORE.get("userName", "");
		TEST_STORE.remove("userName");
		preferences = new GlobalPreferences();
		// Ensure clean state: explicitly set to empty so getUserName() returns ""
		preferences.setUserName("");
		Environment.setUser(null);
	}

	@AfterEach
	void tearDown() {
		if (originalUserName.isEmpty()) {
			TEST_STORE.remove("userName");
		} else {
			TEST_STORE.put("userName", originalUserName);
		}
		Environment.setUser(null);
	}

	@Test
	void resolveNewProjectManagerName_usesPreferenceUserNameWhenSet() {
		preferences.setUserName("Preference User");

		String result = GraphicManager.resolveNewProjectManagerName(preferences);

		assertEquals("Preference User", result);
	}

	@Test
	void resolveNewProjectManagerName_fallsBackToEnvironmentUserWhenPreferenceEmpty() {
		preferences.setUserName("");
		Environment.setUser(new DefaultUser());

		String result = GraphicManager.resolveNewProjectManagerName(preferences);

		assertEquals(DefaultUser.DEFAULT_NAME, result);
	}

	@Test
	void resolveNewProjectManagerName_fallsBackToEnvironmentUserWhenPreferenceBlank() {
		preferences.setUserName("   ");
		Environment.setUser(new DefaultUser());

		String result = GraphicManager.resolveNewProjectManagerName(preferences);

		assertEquals(DefaultUser.DEFAULT_NAME, result);
	}

	@Test
	void resolveNewProjectManagerName_returnsEmptyWhenNoUserAndPreferenceEmpty() {
		preferences.setUserName("");
		Environment.setUser(null);

		String result = GraphicManager.resolveNewProjectManagerName(preferences);

		assertTrue(result == null || result.isBlank(), "should be null or blank when no user and preference empty");
	}

	@Test
	void resolveNewProjectManagerName_returnsEmptyWhenNoUserAndPreferenceBlank() {
		preferences.setUserName("   ");
		Environment.setUser(null);

		String result = GraphicManager.resolveNewProjectManagerName(preferences);

		assertTrue(result == null || result.isBlank(), "should be null or blank when no user and preference blank");
	}

	@Test
	void resolveNewProjectManagerName_preferenceTakesPrecedenceOverEnvironmentUser() {
		preferences.setUserName("Preference User");
		Environment.setUser(new DefaultUser());

		String result = GraphicManager.resolveNewProjectManagerName(preferences);

		assertEquals("Preference User", result);
	}

	@Test
	void resolveNewProjectManagerName_customEnvironmentUserIsUsedWhenPreferenceEmpty() {
		preferences.setUserName("");
		
		ApplicationUser customUser = new ApplicationUser() {
			@Override public long getResourceId() { return 1L; }
			@Override public long getUniqueId() { return 1L; }
			@Override public boolean isAdministrator() { return false; }
			@Override public boolean isExternal() { return false; }
			@Override public String getName() { return "Custom User"; }
		};
		Environment.setUser(customUser);

		String result = GraphicManager.resolveNewProjectManagerName(preferences);

		assertEquals("Custom User", result);
	}
}
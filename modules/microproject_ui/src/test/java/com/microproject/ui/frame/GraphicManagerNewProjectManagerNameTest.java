/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.preference.GlobalPreferences;
import com.microproject.user.DefaultUser;
import com.microproject.util.Environment;

class GraphicManagerNewProjectManagerNameTest {

	private String originalUserName;
	private GraphicManager manager;

	@BeforeEach
	void setUp() {
		// Save original user name via a temporary GlobalPreferences instance
		originalUserName = new GlobalPreferences().getUserName();
		// Create a GraphicManager that uses a fresh GlobalPreferences (reading from STORE)
		manager = new GraphicManager(new java.awt.Panel()) {
			@Override
			public com.microproject.preference.GlobalPreferences getPreferences() {
				if (preferences == null) {
					preferences = new GlobalPreferences();
				}
				return preferences;
			}
		};
		// Ensure Environment.getUser() returns a DefaultUser for fallback testing
		Environment.setUser(new DefaultUser());
	}

	@AfterEach
	void tearDown() {
		// Restore original user name
		GlobalPreferences prefs = new GlobalPreferences();
		if (originalUserName.isEmpty()) {
			prefs.setUserName("");
		} else {
			prefs.setUserName(originalUserName);
		}
		Environment.setUser(null);
	}

	@Test
	void preferencesUserNameTakesPriorityOverEnvironmentUser() {
		new GlobalPreferences().setUserName("Preferences User");
		// Initialize the preferences field by calling getPreferences()
		manager.getPreferences();
		assertEquals("Preferences User", manager.determineNewProjectManagerName());
	}

	@Test
	void emptyPreferencesFallsBackToEnvironmentUser() {
		new GlobalPreferences().setUserName("");
		manager.getPreferences();
		assertEquals(DefaultUser.DEFAULT_NAME, manager.determineNewProjectManagerName());
	}

	@Test
	void emptyPreferencesAndNoEnvironmentUserReturnsEmpty() {
		new GlobalPreferences().setUserName("");
		manager.getPreferences();
		Environment.setUser(null);
		assertEquals("", manager.determineNewProjectManagerName());
	}

	@Test
	void nullPreferencesFallsBackToEnvironmentUser() {
		GraphicManager nullPrefsManager = new GraphicManager(new java.awt.Panel()) {
			@Override
			public com.microproject.preference.GlobalPreferences getPreferences() {
				return null;
			}
		};
		assertEquals(DefaultUser.DEFAULT_NAME, nullPrefsManager.determineNewProjectManagerName());
	}
}

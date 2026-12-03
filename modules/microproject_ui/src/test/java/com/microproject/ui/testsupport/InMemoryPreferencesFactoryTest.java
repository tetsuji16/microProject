/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.testsupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.prefs.Preferences;

import org.junit.jupiter.api.Test;

class InMemoryPreferencesFactoryTest {
	@Test
	void configuredRootsAreProcessLocalAndUserAndSystemTreesAreSeparate() {
		InMemoryPreferencesFactory factory = new InMemoryPreferencesFactory();
		Preferences userRoot = Preferences.userRoot();
		Preferences systemRoot = Preferences.systemRoot();

		assertSame(factory.userRoot(), userRoot);
		assertSame(factory.systemRoot(), systemRoot);
		assertNotSame(userRoot, systemRoot);
		String key = "isolation-probe";
		userRoot.put(key, "user-only");
		assertEquals("user-only", userRoot.get(key, null));
		assertNull(systemRoot.get(key, null));
		userRoot.remove(key);
	}
}

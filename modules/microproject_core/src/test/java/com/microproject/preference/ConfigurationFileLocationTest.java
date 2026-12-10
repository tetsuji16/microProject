/* MIT License — Copyright (c) 2026 microProject */
package com.microproject.preference;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigurationFileLocationTest {
	@TempDir Path home;

	@Test void canonicalSettingsOverrideLegacyWithoutModifyingThem() throws Exception {
		Path legacy = home.resolve(".projectlibre/projectlibre.conf");
		Files.createDirectories(legacy.getParent());
		Files.writeString(legacy, "locale=ja");
		assertEquals(legacy.toFile(), ConfigurationFile.findConfigurationFile(home.toFile(), "microproject.conf"));
		Path canonical = home.resolve(".microproject/microproject.conf");
		Files.createDirectories(canonical.getParent());
		Files.writeString(canonical, "locale=en");
		assertEquals(canonical.toFile(), ConfigurationFile.findConfigurationFile(home.toFile(), "microproject.conf"));
		assertEquals("locale=ja", Files.readString(legacy));
	}

	@Test void emptyCanonicalDirectoryDoesNotHideLegacyRuntimeConfiguration() throws Exception {
		Files.createDirectories(home.resolve(".microproject"));
		Path legacy = home.resolve("ProjectLibre/run.conf");
		Files.createDirectories(legacy.getParent());
		Files.writeString(legacy, "memory=512");
		assertEquals(legacy.toFile(), ConfigurationFile.findConfigurationFile(home.toFile(), "run.conf"));
		assertNull(ConfigurationFile.findConfigurationFile(home.toFile(), "missing.conf"));
	}

	@Test void systemDefaultAndLanguageOnlyResolveAgainstTheOriginalProcessLocale() {
		for (String stored : new String[] { null, "", "default", "default_JP", "default-US" }) {
			assertEquals("default", ConfigurationFile.canonicalLocaleChoice(stored));
			assertEquals(Locale.US, ConfigurationFile.resolveLocale(stored, Locale.US));
			assertEquals(Locale.JAPAN, ConfigurationFile.resolveLocale(stored, Locale.JAPAN));
		}
		assertEquals(Locale.of("ja", "US"), ConfigurationFile.resolveLocale("ja", Locale.US));
		assertEquals(Locale.of("en", "JP"), ConfigurationFile.resolveLocale("en", Locale.JAPAN));
		assertEquals(Locale.JAPAN, ConfigurationFile.resolveLocale("ja_JP", Locale.US));
		assertEquals(Locale.of("en", "US", "POSIX"),
			ConfigurationFile.resolveLocale("en_US_POSIX", Locale.JAPAN));
	}

	@Test void localeCodesParseWithoutReplacingTheCachedLocale() {
		java.util.Locale cached = ConfigurationFile.getLocale("fr_CA");
		assertEquals(cached, ConfigurationFile.getLocale("fr_CA"));
		assertArrayEquals(new String[] { "ja", null, null }, ConfigurationFile.getLocaleCodes("ja"));
		assertArrayEquals(new String[] { "en", "US", null }, ConfigurationFile.getLocaleCodes("en-US"));
		assertArrayEquals(new String[] { "en", "US", "POSIX" }, ConfigurationFile.getLocaleCodes("en_US_POSIX"));
		assertArrayEquals(new String[] { null, null, null }, ConfigurationFile.getLocaleCodes(""));
		assertEquals(cached, ConfigurationFile.getLocale(), "getLocaleCodes must not overwrite the cached locale");
		assertEquals(new java.util.Locale("en", "US", "POSIX"), ConfigurationFile.getLocale("en_US_POSIX"));
		ConfigurationFile.getLocale(java.util.Locale.getDefault().toLanguageTag());
	}
}

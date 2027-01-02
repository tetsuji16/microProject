/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.i18n;

import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.io.IOException;

/** Shared UI text resolved for the current default locale, or for a locale the caller names. */
public final class UsabilityText {
	private static final String BUNDLE_NAME = "com.microproject.ui.dialog.usability";
	private static final ResourceBundle.Control DIRECT = ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);
	private static final ConcurrentHashMap<Locale, Optional<ResourceBundle>> DIRECT_BUNDLES = new ConcurrentHashMap<>();
	private UsabilityText() { }
	/** The bundle text, or {@code fallback} when the key is missing. */
	public static String text(String key, String fallback) {
		// The JDK caches bundles per locale and class loader. Resolve again after an in-process language change.
		try { return ResourceBundle.getBundle(BUNDLE_NAME).getString(key); }
		catch (MissingResourceException error) { return fallback; }
	}
	/**
	 * Returns wording owned by the selected language, or null so a platform
	 * component can preserve its own fallback. A region can inherit its
	 * language, but only English can inherit the root dictionary.
	 */
	public static String applicationWording(String key, Locale locale) {
		return applicationWording(key, locale, candidate -> DIRECT_BUNDLES.computeIfAbsent(candidate,
			UsabilityText::loadDirectBundle).orElse(null));
	}

	/** The loader supplies direct bundles with no parent or default-locale fallback. */
	static String applicationWording(String key, Locale locale, Function<Locale, ResourceBundle> loader) {
		for (Locale candidate : DIRECT.getCandidateLocales(BUNDLE_NAME, locale)) {
			if (candidate.equals(Locale.ROOT) && !Locale.ENGLISH.getLanguage().equals(locale.getLanguage()))
				break;
			ResourceBundle direct = loader.apply(candidate);
			if (direct != null && direct.containsKey(key))
				return direct.getString(key);
		}
		return null;
	}

	private static Optional<ResourceBundle> loadDirectBundle(Locale locale) {
		try {
			// newBundle loads only the specified properties file without installing a parent.
			return Optional.ofNullable(DIRECT.newBundle(BUNDLE_NAME, locale, "java.properties",
				UsabilityText.class.getClassLoader(), false));
		} catch (IOException | IllegalAccessException | InstantiationException error) {
			return Optional.empty();
		}
	}
	/** As {@link #text(String, String)} for {@code locale}; a language without a dictionary gets English. */
	public static String text(String key, String fallback, Locale locale) {
		// No default-locale fallback: the host language must not leak into the requested one.
		try {
			return ResourceBundle.getBundle(BUNDLE_NAME, locale,
				ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES)).getString(key);
		} catch (MissingResourceException error) { return fallback; }
	}
}

/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.testsupport;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import java.util.prefs.PreferencesFactory;

/** Test-only process-local Preferences roots with no filesystem or registry backing. */
public final class InMemoryPreferencesFactory implements PreferencesFactory {
	private static final Preferences USER_ROOT = new MemoryNode(null, "");
	private static final Preferences SYSTEM_ROOT = new MemoryNode(null, "");

	public InMemoryPreferencesFactory() { }

	@Override public Preferences userRoot() { return USER_ROOT; }
	@Override public Preferences systemRoot() { return SYSTEM_ROOT; }

	private static final class MemoryNode extends AbstractPreferences {
		private final Map<String, String> values = new ConcurrentHashMap<>();
		private final Map<String, MemoryNode> children = new ConcurrentHashMap<>();

		MemoryNode(MemoryNode parent, String name) { super(parent, name); }

		@Override protected void putSpi(String key, String value) { values.put(key, value); }
		@Override protected String getSpi(String key) { return values.get(key); }
		@Override protected void removeSpi(String key) { values.remove(key); }
		@Override protected void removeNodeSpi() throws BackingStoreException {
			if (parent() instanceof MemoryNode parentNode) parentNode.children.remove(name());
		}
		@Override protected String[] keysSpi() { return values.keySet().toArray(String[]::new); }
		@Override protected String[] childrenNamesSpi() { return children.keySet().toArray(String[]::new); }
		@Override protected AbstractPreferences childSpi(String name) {
			return children.computeIfAbsent(name, key -> new MemoryNode(this, key));
		}
		@Override protected void syncSpi() { }
		@Override protected void flushSpi() { }
	}
}

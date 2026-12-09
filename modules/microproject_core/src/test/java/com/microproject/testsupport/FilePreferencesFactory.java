/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.testsupport;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import java.util.prefs.PreferencesFactory;

/** Isolated, disk-backed preference store for sequential restart tests on any OS. */
public final class FilePreferencesFactory implements PreferencesFactory {
	public static final String ROOT_PROPERTY = "microproject.test.preferencesDirectory";
	private final Preferences user = root("user.properties");
	private final Preferences system = root("system.properties");

	@Override public Preferences userRoot() { return user; }
	@Override public Preferences systemRoot() { return system; }

	private static Preferences root(String filename) {
		Path isolated = Path.of(System.getProperty(ROOT_PROPERTY));
		if (!Files.isDirectory(isolated)) throw new IllegalArgumentException("Missing isolated test preferences directory");
		return new Node(null, "", new Store(isolated.resolve(filename)));
	}

	private static final class Store {
		final Path file;
		final Properties data = new Properties();
		boolean dirty;

		Store(Path file) {
			this.file = file;
			if (Files.isRegularFile(file)) {
				try (var input = Files.newInputStream(file)) {
					data.load(input);
				} catch (IOException failure) {
					throw new IllegalStateException(failure);
				}
			}
		}

		synchronized void write() throws BackingStoreException {
			if (!dirty) return;
			try {
				Path temp = Files.createTempFile(file.getParent(), "prefs", ".tmp");
				try {
					try (var out = Files.newOutputStream(temp)) { data.store(out, null); }
					Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
					dirty = false;
				} finally {
					Files.deleteIfExists(temp);
				}
			} catch (IOException failure) {
				throw new BackingStoreException(failure);
			}
		}
	}

	private static final class Node extends AbstractPreferences {
		final Store store;
		final String separator;
		final String descendants;

		Node(Node parent, String name, Store store) {
			super(parent, name);
			this.store = store;
			separator = absolutePath() + '\0';
			descendants = parent == null ? "/" : absolutePath() + "/";
		}

		@Override protected void putSpi(String key, String value) {
			synchronized (store) {
				String old = (String) store.data.setProperty(separator + key, value);
				if (!value.equals(old)) store.dirty = true;
			}
		}

		@Override protected String getSpi(String key) { return store.data.getProperty(separator + key); }

		@Override protected void removeSpi(String key) {
			synchronized (store) {
				if (store.data.remove(separator + key) != null) store.dirty = true;
			}
		}

		@Override protected void removeNodeSpi() {
			for (String key : keysSpi()) removeSpi(key);
		}

		@Override protected String[] keysSpi() {
			return store.data.stringPropertyNames().stream().filter(key -> key.startsWith(separator))
				.map(key -> key.substring(separator.length())).toArray(String[]::new);
		}

		@Override protected String[] childrenNamesSpi() {
			Set<String> children = new TreeSet<>();
			for (String key : store.data.stringPropertyNames()) {
				if (!key.startsWith(descendants)) continue;
				String next = key.substring(descendants.length());
				int boundary = next.indexOf('\0');
				int deeper = next.indexOf('/');
				if (deeper >= 0 && deeper < boundary) boundary = deeper;
				if (boundary > 0) children.add(next.substring(0, boundary));
			}
			return children.toArray(String[]::new);
		}

		@Override protected AbstractPreferences childSpi(String name) { return new Node(this, name, store); }
		@Override protected void syncSpi() throws BackingStoreException { flushSpi(); }
		@Override protected void flushSpi() throws BackingStoreException { store.write(); }
	}
}

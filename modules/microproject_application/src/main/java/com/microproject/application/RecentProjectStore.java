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
package com.microproject.application;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import com.microproject.session.FileHelper;
import com.microproject.util.FilePathUtils;

/** Persistent recent/pinned projects and the last multi-document desktop session. */
public final class RecentProjectStore {
	public record Entry(Path path, long lastOpened, boolean pinned, boolean exists, Path resolvedPath, String openExtension) {
		public Entry(Path path, long lastOpened, boolean pinned, boolean exists) {
			this(path, lastOpened, pinned, exists, fileIdentity(path), extension(path));
		}

		/** The file captured by this list row, even if its displayed alias now points elsewhere. */
		public Path availableOpenPath() {
			if (resolvedPath == null || path == null) return null;
			// Keep the selected filename for the existing import and sidecar policy when it is still valid.
			if (extension(path).equals(openExtension) && resolvedPath.equals(fileIdentity(path))) return path;
			// Do not silently choose a different format based on the replacement filename.
			return extension(resolvedPath).equals(openExtension) && resolvedPath.equals(fileIdentity(resolvedPath))
				? resolvedPath : null;
		}
	}

	private record StoredEntry(Preferences node, Entry entry) { }

	private static final int MAX_UNPINNED = 20;
	private static final String RESOLVED_PATH = "resolvedPath";
	private static final String OPEN_EXTENSION = "openExtension";
	private static final Comparator<Entry> ORDER = Comparator.comparing(Entry::pinned).reversed()
		.thenComparing(Comparator.comparingLong(Entry::lastOpened).reversed());

	private final Preferences root;

	public RecentProjectStore() {
		this(Preferences.userNodeForPackage(RecentProjectStore.class).node("recentProjects"));
	}

	RecentProjectStore(Preferences root) { this.root = root; }

	public void recordOpened(String fileName) {
		Path path = absolutePath(fileName);
		Path identity = fileIdentity(path);
		if (identity == null) return;
		synchronized (root) {
			Map<Path, StoredEntry> stored = reconcileEntries();
			StoredEntry previous = stored.get(identity);
			Preferences node = previous == null ? newItem() : previous.node();
			String openExtension = extension(path);
			Path display = previous != null && extension(previous.entry().path()).equals(openExtension)
				? previous.entry().path() : displayPath(path, identity);
			Entry entry = new Entry(display, System.currentTimeMillis(), previous != null && previous.entry().pinned(),
				true, identity, openExtension);
			write(node, identity, entry);
			stored.put(identity, new StoredEntry(node, entry));
			stored.values().stream()
				.filter(item -> !item.entry().pinned())
				.sorted(Comparator.comparing(StoredEntry::entry, ORDER))
				.skip(MAX_UNPINNED)
				.forEach(item -> removeNode(item.node()));
		}
	}

	public List<Entry> entries() {
		synchronized (root) {
			return reconcileEntries().values().stream().map(StoredEntry::entry).sorted(ORDER).toList();
		}
	}

	public void setPinned(Path path, boolean pinned) {
		Path absolute = path == null ? null : absolutePath(path.toString());
		Path identity = fileIdentity(absolute);
		if (identity == null) return;
		synchronized (root) {
			StoredEntry previous = reconcileEntries().get(identity);
			if (previous == null) {
				write(newItem(), identity, new Entry(displayPath(absolute, identity), 0L, pinned, true, identity, extension(absolute)));
			} else {
				previous.node().putBoolean("pinned", pinned);
			}
		}
	}

	public void remove(Path path) {
		Path absolute = path == null ? null : absolutePath(path.toString());
		if (absolute == null) return;
		Path identity = fileIdentity(absolute);
		synchronized (root) {
			StoredEntry previous = reconcileEntries().get(identity);
			if (previous != null) removeNode(previous.node());
		}
	}

	/** Pin the document represented by a captured row, never a reused display alias. */
	public void setPinnedEntry(Entry selected, boolean pinned) {
		if (selected == null) return;
		synchronized (root) {
			StoredEntry current = reconcileEntries().get(selected.resolvedPath());
			if (current != null) current.node().putBoolean("pinned", pinned);
		}
	}

	/** Remove the captured document even when an alias has since been redirected. */
	public void removeEntry(Entry selected) {
		if (selected == null) return;
		synchronized (root) {
			StoredEntry current = reconcileEntries().get(selected.resolvedPath());
			if (current != null) removeNode(current.node());
		}
	}

	/** Resolve each legacy path once and join by document identity, not by the path used to display it. */
	private Map<Path, StoredEntry> reconcileEntries() {
		Map<Path, StoredEntry> result = new LinkedHashMap<>();
		Preferences items = root.node("items");
		try {
			for (String child : items.childrenNames()) {
				Preferences node = items.node(child);
				Path display = absolutePath(node.get("path", null));
				String recordedExtension = node.get(OPEN_EXTENSION, null);
				String openExtension = recordedExtension == null ? extension(display) : recordedExtension;
				Path displayIdentity = fileIdentity(display);
				String recordedPath = node.get(RESOLVED_PATH, null);
				Path identity = recordedPath == null ? displayIdentity : absolutePath(recordedPath);
				if (identity == null) {
					removeNode(node);
					continue;
				}
				if (identity.equals(displayIdentity)) {
					display = displayPath(display, identity);
				} else if (identity.equals(fileIdentity(identity))) {
					// An alias can disappear or point to a different project later. Do not move its pin.
					display = identity;
				} else {
					removeNode(node);
					continue;
				}

				Entry entry = new Entry(display, node.getLong("opened", 0L), node.getBoolean("pinned", false),
					true, identity, openExtension);
				StoredEntry previous = result.get(identity);
				if (previous == null) {
					if (recordedPath == null || recordedExtension == null || !display.toString().equals(node.get("path", null))) {
						write(node, identity, entry);
					}
					result.put(identity, new StoredEntry(node, entry));
				} else {
					boolean currentIsNewer = entry.lastOpened() > previous.entry().lastOpened();
					Entry newer = currentIsNewer ? entry : previous.entry();
					Preferences keep = currentIsNewer ? node : previous.node();
					Entry merged = new Entry(newer.path(), newer.lastOpened(), entry.pinned() || previous.entry().pinned(),
						true, identity, newer.openExtension());
					write(keep, identity, merged);
					result.put(identity, new StoredEntry(keep, merged));
					removeNode(currentIsNewer ? previous.node() : node);
				}
			}
		} catch (BackingStoreException ignored) { }
		return result;
	}

	private Preferences newItem() {
		// Preference node names must not depend on an alias another project could later reuse.
		return root.node("items").node(UUID.randomUUID().toString());
	}

	private static void write(Preferences node, Path identity, Entry entry) {
		node.put(RESOLVED_PATH, identity.toString());
		node.put(OPEN_EXTENSION, entry.openExtension());
		node.put("path", entry.path().toString());
		node.putLong("opened", entry.lastOpened());
		node.putBoolean("pinned", entry.pinned());
	}

	private static void removeNode(Preferences node) {
		try { node.removeNode(); } catch (BackingStoreException ignored) { }
	}

	private static String extension(Path path) {
		return FileHelper.getFileExtension(path == null ? null : path.toString(), "");
	}

	private static Path fileIdentity(Path path) {
		return path == null || !Files.isRegularFile(path)
			? null : absolutePath(FilePathUtils.canonicalPath(path.toString()));
	}

	private static Path absolutePath(String fileName) {
		if (fileName == null || fileName.isBlank()) return null;
		try { return Path.of(fileName).toAbsolutePath(); } catch (RuntimeException error) { return null; }
	}

	private static Path displayPath(Path absolute, Path identity) {
		Path normalized = absolute.normalize();
		// Lexical normalization of symlink/.. can point at another document.
		return normalized.equals(absolute) || identity.equals(fileIdentity(normalized)) ? normalized : absolute;
	}
}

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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RecentProjectStoreTest {
	@TempDir java.nio.file.Path temp;
	/** MS Project conformance: pinned items sort above unpinned ones regardless of
	 *  recency, keep their pin across re-open, and are never evicted by trimming. */
	@Test void pinnedEntriesSortFirstSurviveTrimAndKeepPinOnReopen() throws Exception {
		Preferences prefs = Preferences.userRoot().node("projectlibre-test-" + UUID.randomUUID());
		try {
			RecentProjectStore store = new RecentProjectStore(prefs);
			var old = Files.createFile(temp.resolve("old.pod"));
			var newer = Files.createFile(temp.resolve("newer.pod"));
			store.recordOpened(old.toString());
			store.setPinned(old, true);
			store.recordOpened(newer.toString()); // more recent but NOT pinned
			List<RecentProjectStore.Entry> entries = store.entries();
			assertEquals(old.toAbsolutePath(), entries.getFirst().path(), "pinned item must sort above the more recent unpinned one");
			assertTrue(entries.getFirst().pinned());
			// re-opening a pinned file keeps the pin (MSP never unpins on open)
			store.recordOpened(old.toString());
			assertTrue(store.entries().stream().filter(e -> e.path().equals(old)).findFirst().orElseThrow().pinned());
			// trimming keeps pinned entries even when they would fall off the tail
			for (int i = 0; i < 25; i++) store.recordOpened(Files.createFile(temp.resolve("filler" + i + ".pod")).toString());
			final Path oldPath = old;
			assertTrue(store.entries().stream().anyMatch(e -> e.path().equals(oldPath)), "pinned entry must survive trim");
			assertEquals(1, store.entries().stream().filter(RecentProjectStore.Entry::pinned).count());
		} finally { prefs.removeNode(); }
	}

	@Test void excludesAndPurgesMissingRecentFilesIncludingPinnedEntries() throws Exception {
		Preferences prefs = Preferences.userRoot().node("projectlibre-test-" + UUID.randomUUID());
		try {
			RecentProjectStore store = new RecentProjectStore(prefs);
			Path existing = Files.createFile(temp.resolve("existing.pod"));
			store.recordOpened(existing.toString());
			Preferences stale = prefs.node("items").node("stale");
			stale.put("path", temp.resolve("missing.pod").toString());
			stale.putBoolean("pinned", true);

			assertEquals(List.of(existing.toAbsolutePath()), store.entries().stream().map(RecentProjectStore.Entry::path).toList());
			assertEquals(1, prefs.node("items").childrenNames().length, "stale preferences must be removed");
		} finally { prefs.removeNode(); }
	}

	@Test void aliasesCanUnpinAndRemoveAfterReopeningTheStore() throws Exception {
		Preferences prefs = Preferences.userRoot().node("recent-alias-test-" + UUID.randomUUID());
		try {
			Path original = Files.createFile(temp.resolve("original.mpo"));
			Path alias = link(temp.resolve("alias.mpo"), original);
			Path cwd = Path.of(".").toAbsolutePath().normalize();
			Path relative = cwd.getRoot().equals(original.getRoot())
				? cwd.relativize(original) : original.getParent().resolve(".").resolve(original.getFileName());
			RecentProjectStore store = new RecentProjectStore(prefs);
			store.recordOpened(original.toString());
			store.setPinned(alias, true);
			store.recordOpened(relative.toString());
			RecentProjectStore reopened = new RecentProjectStore(prefs);
			assertEquals(1, reopened.entries().size());
			assertTrue(reopened.entries().getFirst().pinned());
			reopened.setPinned(relative, false);
			assertFalse(reopened.entries().getFirst().pinned());
			reopened.remove(alias);
			assertTrue(new RecentProjectStore(prefs).entries().isEmpty());
		} finally { prefs.removeNode(); }
	}

	@Test void legacyDuplicateEntriesKeepNewestDisplayPathAndEitherPin() throws Exception {
		Preferences prefs = Preferences.userRoot().node("recent-legacy-test-" + UUID.randomUUID());
		try {
			Path original = Files.createFile(temp.resolve("original.mpo"));
			Path alias = link(temp.resolve("alias.mpo"), original);
			Preferences old = prefs.node("items/old");
			old.put("path", original.toString());
			old.putLong("opened", 100);
			old.putBoolean("pinned", true);
			Preferences recent = prefs.node("items/recent");
			recent.put("path", alias.toString());
			recent.putLong("opened", 200);

			RecentProjectStore store = new RecentProjectStore(prefs);
			assertEquals(List.of(new RecentProjectStore.Entry(alias, 200, true, true)), store.entries());
			assertEquals(1, prefs.node("items").childrenNames().length);
			store.setPinned(original, false);
			assertEquals(List.of(new RecentProjectStore.Entry(alias, 200, false, true)),
				new RecentProjectStore(prefs).entries());

			Path other = Files.createFile(temp.resolve("other.mpo"));
			Files.delete(alias);
			link(alias, other);
			assertEquals(List.of(new RecentProjectStore.Entry(original.toRealPath(), 200, false, true)),
				new RecentProjectStore(prefs).entries(), "Migration persisted the original resolved identity");
		} finally { prefs.removeNode(); }
	}

	@Test void retargetedDisplayAliasCannotTransferAPinOrRemoveTheOriginal() throws Exception {
		Preferences prefs = Preferences.userRoot().node("recent-retarget-test-" + UUID.randomUUID());
		try {
			Path first = Files.createFile(temp.resolve("first.mpo"));
			Path second = Files.createFile(temp.resolve("second.mpo"));
			Path alias = link(temp.resolve("alias.mpo"), first);
			RecentProjectStore store = new RecentProjectStore(prefs);
			store.recordOpened(alias.toString());
			store.setPinned(first, true);
			store.recordOpened(first.toString());
			store.recordOpened(second.toString());
			assertEquals(alias, store.entries().getFirst().path());
			long firstOpened = store.entries().getFirst().lastOpened();

			Files.delete(alias);
			link(alias, second);
			RecentProjectStore reopened = new RecentProjectStore(prefs);
			List<RecentProjectStore.Entry> entries = reopened.entries();
			assertEquals(2, entries.size());
			assertEquals(new RecentProjectStore.Entry(first.toRealPath(), firstOpened, true, true), entries.getFirst());
			assertEquals(second, entries.get(1).path());
			assertFalse(entries.get(1).pinned());

			reopened.remove(alias);
			assertEquals(List.of(new RecentProjectStore.Entry(first.toRealPath(), firstOpened, true, true)),
				new RecentProjectStore(prefs).entries());
			reopened.recordOpened(alias.toString());
			assertEquals(2, reopened.entries().size());
			assertFalse(reopened.entries().get(1).pinned(), "Opening the retargeted alias is a different project");
		} finally { prefs.removeNode(); }
	}

	@Test void missingDisplayAliasFallsBackUntilPhysicalProjectIsMissing() throws Exception {
		Preferences prefs = Preferences.userRoot().node("recent-unlink-test-" + UUID.randomUUID());
		try {
			Path original = Files.createFile(temp.resolve("original.mpo"));
			Path alias = link(temp.resolve("alias.mpo"), original);
			RecentProjectStore store = new RecentProjectStore(prefs);
			store.recordOpened(alias.toString());
			store.setPinned(alias, true);
			long opened = store.entries().getFirst().lastOpened();
			Files.delete(alias);
			assertEquals(List.of(new RecentProjectStore.Entry(original.toRealPath(), opened, true, true)),
				new RecentProjectStore(prefs).entries());

			Files.delete(original);
			assertTrue(new RecentProjectStore(prefs).entries().isEmpty());
			assertEquals(0, prefs.node("items").childrenNames().length);
		} finally { prefs.removeNode(); }
	}

	@Test void retargetedPhysicalPathIsNotAnExistingOriginalProject() throws Exception {
		Preferences prefs = Preferences.userRoot().node("recent-replaced-test-" + UUID.randomUUID());
		try {
			Path original = Files.createFile(temp.resolve("original.mpo"));
			Path other = Files.createFile(temp.resolve("other.mpo"));
			Path alias = link(temp.resolve("alias.mpo"), original);
			RecentProjectStore store = new RecentProjectStore(prefs);
			store.recordOpened(alias.toString());
			store.setPinned(original, true);
			Files.delete(original);
			link(original, other);
			assertTrue(new RecentProjectStore(prefs).entries().isEmpty(),
				"The old physical filename now also points to a different project");
			assertEquals(0, prefs.node("items").childrenNames().length);
		} finally { prefs.removeNode(); }
	}

	@Test void staleRowOpensPinsAndRemovesOnlyTheCapturedDocument() throws Exception {
		Preferences prefs = Preferences.userRoot().node("recent-snapshot-test-" + UUID.randomUUID());
		try {
			Path original = Files.createFile(temp.resolve("original.mpo"));
			Path other = Files.createFile(temp.resolve("other.mpo"));
			Path alias = link(temp.resolve("alias.mpo"), original);
			RecentProjectStore store = new RecentProjectStore(prefs);
			store.recordOpened(alias.toString());
			store.recordOpened(other.toString());
			RecentProjectStore.Entry selected = store.entries().stream()
				.filter(entry -> alias.equals(entry.path())).findFirst().orElseThrow();

			Files.delete(alias);
			link(alias, other);
			assertEquals(original.toRealPath(), selected.availableOpenPath());
			store.setPinnedEntry(selected, true);
			List<RecentProjectStore.Entry> entries = store.entries();
			assertEquals(original.toRealPath(), entries.getFirst().resolvedPath());
			assertTrue(entries.getFirst().pinned());
			assertEquals(other.toRealPath(), entries.get(1).resolvedPath());
			assertFalse(entries.get(1).pinned());
			store.removeEntry(selected);
			assertEquals(List.of(other), store.entries().stream().map(RecentProjectStore.Entry::path).toList());

			Files.delete(original);
			assertNull(selected.availableOpenPath(), "A stale selection may never open the alias's new target");
			store.setPinnedEntry(selected, true);
			assertFalse(store.entries().getFirst().pinned());
			assertEquals(1, store.entries().size());
		} finally { prefs.removeNode(); }
	}

	@Test void validAliasRetainsItsImportFilenameAndStaleAliasDoesNotSwitchFormat() throws Exception {
		Preferences prefs = Preferences.userRoot().node("recent-format-test-" + UUID.randomUUID());
		try {
			Path original = Files.createFile(temp.resolve("original.data"));
			Path other = Files.createFile(temp.resolve("other.data"));
			Path alias = link(temp.resolve("identified-as-project.mpo"), original);
			RecentProjectStore store = new RecentProjectStore(prefs);
			store.recordOpened(alias.toString());
			RecentProjectStore.Entry selected = store.entries().getFirst();
			assertEquals(alias, selected.availableOpenPath(), "Import and sidecar policy still get the chosen alias");
			Files.delete(alias);
			link(alias, other);
			assertNull(selected.availableOpenPath(), "Falling back to a different suffix would change import routing");
			RecentProjectStore.Entry refreshed = new RecentProjectStore(prefs).entries().getFirst();
			assertEquals(original.toRealPath(), refreshed.path(), "The display identifies the original project");
			assertNull(refreshed.availableOpenPath(), "Rebuilding the row must not change the recorded import routing");
		} finally { prefs.removeNode(); }
	}

	@Test void dotDotAfterDirectoryLinkSelectsTheFileResolvedByTheFilesystem() throws Exception {
		Preferences prefs = Preferences.userRoot().node("recent-dotdot-test-" + UUID.randomUUID());
		try {
			Path sub = Files.createDirectories(temp.resolve("outer/sub"));
			Path target = Files.createFile(sub.getParent().resolve("project.mpo"));
			Path other = Files.createFile(temp.resolve("project.mpo"));
			Path alias = link(temp.resolve("alias"), sub).resolve("../project.mpo");
			Path remaining = alias.toRealPath().equals(target.toRealPath()) ? other : target;
			RecentProjectStore store = new RecentProjectStore(prefs);
			store.recordOpened(other.toString());
			store.recordOpened(alias.toString());
			store.recordOpened(target.toString());
			assertEquals(2, store.entries().size());
			store.remove(alias);
			assertEquals(List.of(remaining), store.entries().stream().map(RecentProjectStore.Entry::path).toList());
		} finally { prefs.removeNode(); }
	}

	private static Path link(Path alias, Path target) {
		try {
			return Files.createSymbolicLink(alias, target);
		} catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
			assumeTrue(false, "Symbolic links unavailable here: " + unavailable.getMessage());
			throw new AssertionError(unavailable);
		}
	}

}

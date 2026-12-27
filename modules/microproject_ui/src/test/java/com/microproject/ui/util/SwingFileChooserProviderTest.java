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
package com.microproject.ui.util;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.formdev.flatlaf.util.SystemFileChooser;
import com.formdev.flatlaf.util.SystemFileChooser.FileNameExtensionFilter;
import com.microproject.session.FileHelper;
import com.microproject.ui.frame.ApplicationStartupFactory;
import com.microproject.util.UiServices;

class SwingFileChooserProviderTest {
	@TempDir
	Path userHome;

	@Test
	void initialDirectoryKeepsTheUsersLastDirectory() throws Exception {
		Path canonical = Files.createDirectories(userHome.resolve("microProject"));
		Path lastDirectory = Files.createDirectories(userHome.resolve("last-selected"));

		assertEquals(lastDirectory.toFile(),
			SwingFileChooserProvider.initialProjectDirectory(userHome.toFile(), lastDirectory.toString()));
		assertTrue(Files.isDirectory(canonical));
	}

	@Test
	void initialDirectoryPrefersExistingCanonicalFolderToLegacyFolder() throws Exception {
		Path canonical = Files.createDirectories(userHome.resolve("microProject"));
		Files.createDirectories(userHome.resolve("ProjectLibre"));

		assertEquals(canonical.toFile(), SwingFileChooserProvider.initialProjectDirectory(userHome.toFile(), null));
	}

	@Test
	void initialDirectoryUsesExistingLegacyFolderAsReadOnlyFallback() throws Exception {
		Path legacy = Files.createDirectories(userHome.resolve("ProjectLibre"));

		assertEquals(legacy.toFile(), SwingFileChooserProvider.initialProjectDirectory(userHome.toFile(), null));
	}

	@Test
	void initialDirectoryFallsBackToHomeWithoutCreatingApplicationFolders() {
		assertEquals(userHome.toFile(), SwingFileChooserProvider.initialProjectDirectory(userHome.toFile(), null));
		assertFalse(Files.exists(userHome.resolve("microProject")));
		assertFalse(Files.exists(userHome.resolve("ProjectLibre")));
	}

	private static final String ORDINARY = SwingFileChooserProvider.ORDINARY_DIRECTORY_KEY;
	private static final String LEGACY = "lastDirectory";
	private final Preferences history = Preferences.userRoot().node("chooser-test-" + UUID.randomUUID());

	@AfterEach
	void releaseHistory() throws Exception { history.removeNode(); }

	@Test
	void approvedRealProviderRoutesShareFreshHistoryAndKeepBatchOrder() throws Exception {
		Path canonical = Files.createDirectories(userHome.resolve("microProject"));
		Path first = Files.createDirectories(userHome.resolve("first"));
		Path batch = Files.createDirectories(userHome.resolve("batch"));
		var chooser = new SelectionChooser();
		var provider = provider(chooser);
		chooser.approve(first.resolve("one.mpo").toFile());
		assertEquals(first.resolve("one.mpo").toString(), provider.chooseFileName(false, null, null));
		assertEquals(canonical.toFile(), chooser.start);
		assertEquals(first.toString(), history.get(ORDINARY, null));
		assertEquals(first.toString(), history.get(LEGACY, null));

		// Native-shaped single selection fallback: getSelectedFiles is empty.
		chooser.approve(batch.resolve("two.mpo").toFile());
		assertEquals(List.of(batch.resolve("two.mpo").toString()), provider.chooseFileNames(false, null, null));
		assertEquals(first.toFile(), chooser.start);
		assertTrue(chooser.multi);
		assertEquals(batch.toString(), history.get(ORDINARY, null));

		chooser.approveBatch(null, first.resolve("three.mpo").toFile(), first.resolve("four.mpo").toFile());
		assertEquals(List.of(first.resolve("three.mpo").toString(), first.resolve("four.mpo").toString()),
			provider.chooseFileNames(false, null, null));
		assertEquals(batch.toFile(), chooser.start);
		assertEquals(first.toString(), history.get(ORDINARY, null));
		assertEquals(first.toString(), history.get(LEGACY, null));
	}

	@Test
	void staleOrInvalidHistoryFallsBackWithoutUsingTheExportLocation() throws Exception {
		Path canonical = Files.createDirectories(userHome.resolve("microProject"));
		Path legacy = Files.createDirectories(userHome.resolve("ProjectLibre"));
		Path export = Files.createDirectories(userHome.resolve("export"));
		Path file = Files.createFile(userHome.resolve("not-directory.mpo"));
		var chooser = new SelectionChooser();
		var provider = provider(chooser);
		history.put(LEGACY, export.toString());
		assertEquals(canonical.toFile(), SwingFileChooserProvider.initialProjectDirectory(userHome.toFile(), "\0invalid"));
		for (String stale : List.of(userHome.resolve("deleted").toString(), file.toString(), "relative")) {
			history.put(ORDINARY, stale);
			assertEquals(List.of(), provider.chooseFileNames(false, null, null));
			assertEquals(canonical.toFile(), chooser.start);
			assertEquals(stale, history.get(ORDINARY, null), "initialization/cancel must not write");
		}
		Files.delete(canonical);
		assertNull(provider.chooseFileName(false, null, null));
		assertEquals(legacy.toFile(), chooser.start);
		Files.delete(legacy);
		assertNull(provider.chooseFileName(false, null, null));
		assertEquals(userHome.toFile(), chooser.start);
	}

	@Test
	void explicitSuggestionDoesNotReadHistoryAndTheSharedChooserReconfiguresMode() throws Exception {
		Path suggested = Files.createDirectories(userHome.resolve("suggested"));
		Path other = Files.createDirectories(userHome.resolve("other"));
		history.put(ORDINARY, other.toString());
		var lookups = new AtomicInteger();
		var chooser = new SelectionChooser();
		var provider = new SwingFileChooserProvider(() -> chooser, () -> {
			lookups.incrementAndGet();
			return history;
		}, userHome::toFile, (parent, path) -> false);
		assertNull(provider.chooseFileName(true, suggested.resolve("draft.mpp").toString(), null));
		assertEquals(suggested.resolve("draft.mpo").toFile(), chooser.preselected);
		assertEquals(suggested.toFile(), chooser.start);
		assertFalse(chooser.multi);
		assertEquals(0, lookups.get());
		assertEquals(List.of(), provider.chooseFileNames(false, null, null));
		assertEquals(other.toFile(), chooser.start);
		assertNull(chooser.preselected);
		assertTrue(chooser.multi);
		assertEquals(1, lookups.get());
	}

	@Test
	void ordinaryApprovedParentSpellingIsStoredWithoutRewriting() throws Exception {
		Path nested = Files.createDirectories(userHome.resolve("parent").resolve("nested"));
		File chosen = nested.resolve("..").resolve("project.mpo").toFile();
		File initial = assertApprovedParentSpelling(chosen);
		assertTrue(Files.isSameFile(initial.toPath(), nested.getParent()));
	}

	@Test
	void approvedSymlinkParentRetainsItsPhysicalDestinationWhenThePlatformSupportsIt() throws Exception {
		Path base = Files.createDirectories(userHome.resolve("base"));
		Path actual = Files.createDirectories(userHome.resolve("different-parent").resolve("nested"));
		Path alias = base.resolve("alias");
		try {
			Files.createSymbolicLink(alias, actual);
		} catch (UnsupportedOperationException | java.io.IOException unavailable) {
			org.junit.jupiter.api.Assumptions.assumeTrue(false, "directory symlinks unavailable");
		}
		Path rawParent = alias.resolve("..");
		org.junit.jupiter.api.Assumptions.assumeTrue(Files.isSameFile(rawParent, actual.getParent())
			&& !Files.isSameFile(rawParent, base), "this filesystem must traverse the symlink before dot-dot");
		File initial = assertApprovedParentSpelling(rawParent.resolve("project.mpo").toFile());
		assertTrue(Files.isSameFile(initial.toPath(), actual.getParent()));
		assertFalse(Files.isSameFile(initial.toPath(), base));
	}

	private File assertApprovedParentSpelling(File chosen) {
		var chooser = new SelectionChooser();
		chooser.approve(chosen);
		assertEquals(chosen.toString(), provider(chooser).chooseFileName(false, null, null));
		String recorded = chosen.getParent();
		assertEquals(recorded, history.get(ORDINARY, null));
		assertEquals(recorded, history.get(LEGACY, null));
		File initial = SwingFileChooserProvider.initialProjectDirectory(userHome.toFile(), recorded);
		assertEquals(new File(recorded), initial);
		return initial;
	}

	@Test
	void cancelNullAndSecondOverwriteRefusalLeaveBothKeysUntouched() throws Exception {
		Path old = Files.createDirectories(userHome.resolve("old"));
		Path selected = Files.createDirectories(userHome.resolve("selected"));
		Path target = Files.createFile(selected.resolve("exists.mpo"));
		history.put(ORDINARY, old.toString());
		history.put(LEGACY, old.toString());
		var chooser = new SelectionChooser();
		var confirmations = new AtomicInteger();
		var overwrite = new AtomicBoolean();
		var provider = new SwingFileChooserProvider(() -> chooser, () -> history, userHome::toFile, (parent, path) -> {
			assertEquals(target.toString(), path);
			confirmations.incrementAndGet();
			return overwrite.get();
		});
		chooser.single = selected.resolve("cancelled.mpo").toFile();
		assertNull(provider.chooseFileName(false, null, null));
		assertEquals(List.of(), provider.chooseFileNames(false, null, null));
		chooser.approve(null);
		assertNull(provider.chooseFileName(true, null, null));
		assertEquals(List.of(), provider.chooseFileNames(false, null, null));
		chooser.approve(selected.resolve("exists").toFile());
		assertNull(provider.chooseFileName(true, null, null));
		assertEquals(1, confirmations.get());
		assertEquals(old.toString(), history.get(ORDINARY, null));
		assertEquals(old.toString(), history.get(LEGACY, null));

		overwrite.set(true);
		assertEquals(target.toString(), provider.chooseFileName(true, null, null));
		assertEquals(2, confirmations.get());
		assertEquals(selected.toString(), history.get(ORDINARY, null));
		assertEquals(selected.toString(), history.get(LEGACY, null));
	}

	@Test
	void firstSpecializedApprovalPreservesOrdinaryStartAndLegacyDescriptorHistory() throws Exception {
		Path inherited = Files.createDirectories(userHome.resolve("inherited"));
		Path export = Files.createDirectories(userHome.resolve("export"));
		history.put(LEGACY, inherited.toString());
		var chooser = new SelectionChooser();
		var provider = provider(chooser);
		assertEquals(List.of(), provider.chooseFileNames(false, null, null));
		assertEquals(inherited.toFile(), chooser.start);
		assertNull(history.get(ORDINARY, null));
		chooser.single = export.resolve("cancelled.csv").toFile();
		assertNull(provider.chooseFileName(reportExport(), null));
		chooser.approve(null);
		assertNull(provider.chooseFileName(reportExport(), null));
		assertNull(history.get(ORDINARY, null));
		assertEquals(inherited.toString(), history.get(LEGACY, null));

		chooser.approve(export.resolve("report.csv").toFile());
		assertEquals(export.resolve("report.csv").toString(), provider.chooseFileName(reportExport(), null));
		assertFalse(chooser.multi);
		assertEquals(inherited.toString(), history.get(ORDINARY, null));
		assertEquals(export.toString(), history.get(LEGACY, null));
		var reopened = new SelectionChooser();
		assertEquals(List.of(), provider(reopened).chooseFileNames(false, null, null));
		assertEquals(inherited.toFile(), reopened.start);
	}

	@Test
	void specializedFirstOnFreshProfileDoesNotBecomeOrdinaryHistory() throws Exception {
		Path canonical = Files.createDirectories(userHome.resolve("microProject"));
		Path export = Files.createDirectories(userHome.resolve("export"));
		Path project = Files.createDirectories(userHome.resolve("project"));
		var chooser = new SelectionChooser();
		var provider = provider(chooser);
		chooser.approve(export.resolve("report.csv").toFile());
		provider.chooseFileName(reportExport(), null);
		assertEquals("", history.get(ORDINARY, null));
		assertEquals(export.toString(), history.get(LEGACY, null));
		chooser.approve(project.resolve("approved.mpo").toFile());
		assertEquals(project.resolve("approved.mpo").toString(), provider.chooseFileName(false, null, null));
		assertEquals(canonical.toFile(), chooser.start);
		chooser.approve(export.resolve("next-report.csv").toFile());
		provider.chooseFileName(reportExport(), null);
		assertEquals(project.toString(), history.get(ORDINARY, null));
		assertEquals(export.toString(), history.get(LEGACY, null));
	}

	@Test
	void unavailableChooserPreferencesDoNotRejectApprovedSelection() throws Exception {
		Path canonical = Files.createDirectories(userHome.resolve("microProject"));
		Path selected = Files.createDirectories(userHome.resolve("selected")).resolve("open.mpo");
		var chooser = new SelectionChooser();
		chooser.approve(selected.toFile());
		var provider = new SwingFileChooserProvider(() -> chooser, () -> {
			throw new SecurityException("isolated denied preference");
		}, userHome::toFile, (parent, path) -> false);
		assertEquals(selected.toString(), provider.chooseFileName(false, null, null));
		assertEquals(canonical.toFile(), chooser.start);
		chooser.approve(selected.toFile());
		assertEquals(List.of(selected.toString()), provider.chooseFileNames(false, null, null));
	}

	private SwingFileChooserProvider provider(SelectionChooser chooser) {
		return new SwingFileChooserProvider(() -> chooser, () -> history, userHome::toFile, (parent, path) -> false);
	}

	private static UiServices.FileChooserOptions reportExport() {
		return new UiServices.FileChooserOptions(true, "report.csv", "Export report", "CSV (*.csv)", "csv");
	}

	@Test
	void explicitFolderIsSetAsTheNativeDialogDirectoryAndBareNameUsesHistory() throws Exception {
		Path requested = Files.createDirectories(userHome.resolve("requested"));
		Path recent = Files.createDirectories(userHome.resolve("recent"));
		history.put(ORDINARY, recent.toString());
		var chooser = new SelectionChooser();
		var provider = provider(chooser);
		chooser.directoryCalls = 0;
		provider.chooseFileName(true, requested.resolve("project.mpo").toString(), null);
		assertTrue(chooser.directoryCalls > 0, "native dialogs need an explicit starting directory");
		assertEquals(requested.toFile(), chooser.lastDirectory);

		chooser.directoryCalls = 0;
		provider.chooseFileName(true, "project.mpo", null);
		assertTrue(chooser.directoryCalls > 0);
		assertEquals(recent.toFile(), chooser.lastDirectory);
		assertEquals(recent.resolve("project.mpo").toFile(), chooser.preselected);
	}

	@Test
	void explicitExistingAndNewSaveHintsSupplyNativeFolderWithoutLeakingToOtherRoutes() throws Exception {
		Path requested = Files.createDirectories(userHome.resolve("requested-native"));
		Path recent = Files.createDirectories(userHome.resolve("recent-native"));
		Path existing = Files.createFile(requested.resolve("project.mpo"));
		history.put(ORDINARY, recent.toString());
		var chooser = new SelectionChooser();
		var provider = provider(chooser);
		for (Path target : List.of(existing, requested.resolve("new.mpo"))) {
			assertNull(provider.chooseFileName(true, target.toString(), null));
			assertEquals(requested.toFile(), chooser.start);
			assertEquals(target.toFile(), chooser.preselected);
			assertEquals(requested.toString(), chooser.nativeDefaultFolder);
		}
		assertNull(provider.chooseFileName(true, "project.mpo", null));
		assertEquals(recent.toFile(), chooser.start);
		assertEquals(recent.resolve("project.mpo").toFile(), chooser.preselected);
		assertEquals(recent.toString(), chooser.nativeDefaultFolder);
		assertNull(provider.chooseFileName(false, null, null));
		assertNull(chooser.nativeDefaultFolder, "open must not inherit save folder hint");
		assertNull(provider.chooseFileName(new UiServices.FileChooserOptions(true, requested.resolve("report.csv").toString(),
			"Export report", "CSV (*.csv)", "csv"), null));
		assertEquals(requested.toFile(), chooser.start);
		assertEquals(requested.toString(), chooser.nativeDefaultFolder);
		assertNull(provider.chooseFileName(reportExport(), null));
		assertNull(chooser.nativeDefaultFolder, "bare specialized suggestion retains its old directory policy");
		assertEquals(recent.toString(), history.get(ORDINARY, null), "cancellation does not write ordinary history");
	}

	private static final class SelectionChooser extends SystemFileChooser {
		File start;
		File lastDirectory;
		int directoryCalls;
		File preselected;
		String nativeDefaultFolder;
		boolean multi;
		int outcome = CANCEL_OPTION;
		File single;
		File[] batch;

		@Override public void setCurrentDirectory(File directory) {
			super.setCurrentDirectory(directory);
			lastDirectory = directory;
			directoryCalls++;
		}

		void approve(File file) {
			outcome = APPROVE_OPTION;
			single = file;
			batch = null;
		}

		void approveBatch(File... files) {
			outcome = APPROVE_OPTION;
			single = null;
			batch = files;
		}

		@Override public int showOpenDialog(Component parent) { return show(); }
		@Override public int showSaveDialog(Component parent) { return show(); }

		private int show() {
			start = getCurrentDirectory();
			preselected = getSelectedFile();
			nativeDefaultFolder = getPlatformProperty(SystemFileChooser.WINDOWS_DEFAULT_FOLDER);
			multi = isMultiSelectionEnabled();
			setSelectedFiles(batch);
			if (single != null) setSelectedFile(single);
			return outcome;
		}
	}

	@Test
	void fileDialogsDefaultToNativeSystemDialogsUnlessDisabled() {
		new SwingFileChooserProvider();
		String override = System.getProperty(SwingFileChooserProvider.USE_SYSTEM_FILE_CHOOSER_PROPERTY);
		assertTrue(override == null || Boolean.parseBoolean(override),
				"the provider must not force the Swing fallback; native dialogs are the default");
	}

	@Test
	void openDialogWithoutSuggestedNameClearsThePreviousSelection() {
		assertNull(SwingFileChooserProvider.initialSelectedFile(null));
		assertEquals(new File("C:\\projects\\plan.pod"),
			SwingFileChooserProvider.initialSelectedFile("C:\\projects\\plan.pod"));
	}

	@Test
	void specializedChooserUsesOnePurposeFilterAndNormalizesItsSaveExtension() {
		SwingFileChooserProvider provider = new SwingFileChooserProvider();
		SystemFileChooser chooser = new SystemFileChooser();
		UiServices.FileChooserOptions options = new UiServices.FileChooserOptions(true, "ccpm-report.csv",
			"Export CCPM report", "CSV (*.csv)", "csv");
		provider.configureSpecializedChooser(chooser, options);
		assertTrue(!chooser.isMultiSelectionEnabled(), "specialized file selection must select one file");
		assertEquals(2, chooser.getChoosableFileFilters().length, "only the purpose filter and All Files should be shown");
		assertTrue(chooser.getFileFilter().getDescription().contains("*.csv"));
		SystemFileChooser saveChooser = provider.prepareFileChooser(true, options.selectedFileName());
		provider.configureSpecializedChooser(saveChooser, options);
		saveChooser.setSelectedFile(SwingFileChooserProvider.initialSelectedFile(options.selectedFileName()));
		assertEquals(new File("ccpm-report.csv"), saveChooser.getSelectedFile(),
			"specialized save must keep its report filename instead of the project's default format");
		assertEquals("C:\\reports\\ccpm-report.csv",
			provider.normalizeSpecializedSaveFileName("C:\\reports\\ccpm-report", "csv"));
		assertEquals("C:\\reports\\ccpm-report.csv",
			provider.normalizeSpecializedSaveFileName("C:\\reports\\ccpm-report.csv", "csv"));
	}

	@Test
	void openDialogDefaultsToMicroProjectAndKeepsOtherFormatsAvailable() {
		SwingFileChooserProvider provider = new SwingFileChooserProvider();
		SystemFileChooser chooser = new SystemFileChooser();
		provider.configureFileChooser(chooser, false);
		provider.selectOpenFileFilter(chooser);

		assertTrue(chooser.isMultiSelectionEnabled(), "open dialogs must allow selecting multiple projects");
		assertTrue(chooser.getFileFilter().getDescription().contains("*.mpo"));
		assertArrayEquals(new String[] { "mpo" },
			((FileNameExtensionFilter) chooser.getFileFilter()).getExtensions());
		assertTrue(chooser.isAcceptAllFileFilterUsed());
		assertEquals(8, chooser.getChoosableFileFilters().length);
		assertTrue(findFilter(chooser, "pod").getDescription().contains("*.pod"));

		chooser.setFileFilter(chooser.getAcceptAllFileFilter());
		provider.selectOpenFileFilter(chooser);
		assertTrue(chooser.getFileFilter().getDescription().contains("*.mpo"));
	}

	@Test
	void eachOrdinaryOpenFormatMatchesTheActualChooserSelectionBoundary() {
		var chooser = new SelectionChooser();
		var provider = provider(chooser);
		provider.configureFileChooser(chooser, false);
		var filters = java.util.Arrays.stream(chooser.getChoosableFileFilters())
			.filter(FileNameExtensionFilter.class::isInstance)
			.map(FileNameExtensionFilter.class::cast).toList();
		var advertised = List.of("mpo", "pod", "xml", "xlsx", "planner", "mpp", "mpx");
		var aggregate = filters.stream()
			.filter(filter -> filter.getExtensions().length == advertised.size()).findFirst().orElseThrow();
		assertEquals(advertised, List.of(aggregate.getExtensions()));
		assertEquals(java.util.Set.copyOf(advertised), filters.stream()
			.flatMap(filter -> java.util.Arrays.stream(filter.getExtensions()))
			.collect(java.util.stream.Collectors.toSet()));
		for (String extension : advertised) {
			File one = new File("C:\\workspace\\First plan." + extension);
			File two = new File("C:\\workspace\\Second plan." + extension);
			assertTrue(FileHelper.isFileNameAllowed(one.toString(), false));
			chooser.approveBatch(null, one, two);
			var selected = provider.chooseFileNames(false, null, null);
			assertEquals(List.of(one.toString(), two.toString()), selected);
			assertEquals(selected, ApplicationStartupFactory.extractOpts(new String[] {
				"--font", "Monospaced", "--fileNames", "C:\\workspace\\First", "plan." + extension,
				"C:\\workspace\\Second", "plan." + extension, "--other", "kept" }).get("fileNames"));
			assertEquals(selected, ApplicationStartupFactory.extractOpts(new String[] {
				"--fileNames", one.toString(), two.toString(), "--font", "Monospaced" }).get("fileNames"));
		}
	}

	@Test
	void podFilterRemainsAvailableForOpenAndIsAbsentFromSave() {
		SwingFileChooserProvider provider = new SwingFileChooserProvider();
		SystemFileChooser openChooser = new SystemFileChooser();
		provider.configureFileChooser(openChooser, false);
		assertTrue(findFilter(openChooser, "pod").getDescription().contains("*.pod"));

		SystemFileChooser saveChooser = new SystemFileChooser();
		provider.configureFileChooser(saveChooser, true);
		assertFalse(java.util.Arrays.stream(saveChooser.getChoosableFileFilters())
			.filter(FileNameExtensionFilter.class::isInstance)
			.map(FileNameExtensionFilter.class::cast)
			.anyMatch(filter -> java.util.Arrays.asList(filter.getExtensions()).contains("pod")));
		assertEquals(5, saveChooser.getChoosableFileFilters().length,
			"Save should show MPO, XML, XLSX, MPP and All Files filters");
		java.util.Set<String> saveExtensions = java.util.Arrays.stream(saveChooser.getChoosableFileFilters())
			.filter(FileNameExtensionFilter.class::isInstance)
			.map(FileNameExtensionFilter.class::cast)
			.flatMap(filter -> java.util.Arrays.stream(filter.getExtensions()))
			.collect(java.util.stream.Collectors.toSet());
		assertTrue(findFilter(saveChooser, "mpp").getDescription().contains("MPP14"));
		assertEquals(java.util.Set.of("mpo", "xml", "xlsx", "mpp"), saveExtensions,
			"internal MPX, Planner, PMXML, JSON, and SDEF writers must not become Save formats");
		assertEquals(new File("C:\\projects\\source.mpo"),
			provider.prepareFileChooser(true, "C:\\projects\\source.pod").getSelectedFile());
	}

	private static FileNameExtensionFilter findFilter(SystemFileChooser chooser, String extension) {
		return java.util.Arrays.stream(chooser.getChoosableFileFilters())
			.filter(FileNameExtensionFilter.class::isInstance)
			.map(FileNameExtensionFilter.class::cast)
			.filter(filter -> java.util.Arrays.asList(filter.getExtensions()).contains(extension))
			.findFirst()
			.orElseThrow(() -> new AssertionError("Missing filter for *." + extension));
	}

	@Test
	void openKeepsTheSelectedFileNameWhileSaveAsUsesTheDefaultMpoFormat() {
		SwingFileChooserProvider provider = new SwingFileChooserProvider();

		SystemFileChooser openChooser = provider.prepareFileChooser(false, "C:\\projects\\imported.mpp");
		assertEquals(new File("C:\\projects\\imported.mpp"), openChooser.getSelectedFile());
		assertTrue(openChooser.getFileFilter().getDescription().contains("*.mpo"));

		SystemFileChooser saveChooser = provider.prepareFileChooser(true, "C:\\projects\\imported.mpp");
		assertEquals(new File("C:\\projects\\imported.mpo"), saveChooser.getSelectedFile());
		assertTrue(!saveChooser.isMultiSelectionEnabled(), "save dialogs must remain single-selection");
		assertTrue(saveChooser.getFileFilter().getDescription().contains("*.mpo"));
	}

	@Test
	void saveAsDefaultsLegacyPodSourcesToMpoAndKeepsExplicitExchangeFormats() {
		assertEquals("mpo", SwingFileChooserProvider.preferredSaveExtension("original.pod"));
		assertEquals("mpo", SwingFileChooserProvider.preferredSaveExtension("original.POD"));
		assertEquals("xml", SwingFileChooserProvider.preferredSaveExtension("original.xml"));
		assertEquals("xlsx", SwingFileChooserProvider.preferredSaveExtension("original.xlsx"));
	}

	@Test
	void saveAsFallsBackToAnEditableFormat() {
		assertEquals("mpo", SwingFileChooserProvider.preferredSaveExtension("imported.mpp"));
		assertEquals("mpo", SwingFileChooserProvider.preferredSaveExtension("project.mpo"));
		assertEquals("mpo", SwingFileChooserProvider.preferredSaveExtension("project.pod"));
	}

	@Test
	void openSelectionPreservesEveryNonNullFileInOrder() {
		assertEquals(List.of("C:\\projects\\first.mpo", "C:\\projects\\second.mpp"),
			SwingFileChooserProvider.selectedFileNames(new File[] {
				new File("C:\\projects\\first.mpo"), null, new File("C:\\projects\\second.mpp")
			}));
		assertTrue(SwingFileChooserProvider.selectedFileNames(new File[0]).isEmpty());
	}
}

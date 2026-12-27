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

import java.awt.Component;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiPredicate;
import java.util.function.Supplier;
import java.util.prefs.Preferences;

import javax.swing.JOptionPane;

import com.formdev.flatlaf.util.SystemFileChooser;
import com.formdev.flatlaf.util.SystemFileChooser.FileFilter;
import com.formdev.flatlaf.util.SystemFileChooser.FileNameExtensionFilter;
import com.microproject.session.FileHelper;
import com.microproject.preference.ConfigurationFile;
import com.microproject.i18n.Messages;
import com.microproject.util.UiServices;

public final class SwingFileChooserProvider implements UiServices.FileChooserProvider {
	private static final String DEFAULT_FILE_EXTENSION = FileHelper.DEFAULT_FILE_EXTENSION;
	private static final String LEGACY_POD_FILE_EXTENSION = FileHelper.POD_FILE_EXTENSION;
	private static final String LEGACY_DIRECTORY_KEY = "lastDirectory"; // Also read by local descriptor discovery.
	static final String ORDINARY_DIRECTORY_KEY = "lastOrdinaryProjectDirectory";
	/** FlatLaf allows a caller to explicitly select its Swing chooser fallback. */
	static final String USE_SYSTEM_FILE_CHOOSER_PROPERTY = "flatlaf.useSystemFileChooser";

	static {
		SystemFileChooser.setStateStore(new SystemFileChooser.StateStore() {
			private static final String KEY_PREFIX = "fileChooser.";
			private final java.util.prefs.Preferences state = Preferences.userNodeForPackage(SwingFileChooserProvider.class);

			@Override
			public String get(String key, String def) {
				return state.get(KEY_PREFIX + key, def);
			}

			@Override
			public void put(String key, String value) {
				if (value != null)
					state.put(KEY_PREFIX + key, value);
				else
					state.remove(KEY_PREFIX + key);
			}
		});
	}

	/** Makes sure the app-wide file chooser state store is installed before another class opens a chooser. */
	public static void installStateStore() {
		// Calling this runs the static initializer above.
	}

	private final Supplier<SystemFileChooser> chooserFactory;
	private final Supplier<Preferences> directoryPreferences;
	private final Supplier<File> homeDirectory;
	private final BiPredicate<Component, String> confirmOverwrite;
	private SystemFileChooser fileChooser;
	private String chooserConfigurationSignature;
	private Boolean chooserConfigurationSaveMode;
	private FileFilter nativeProjectFilter;
	private FileFilter legacyPodFilter;
	private FileFilter microsoftFilter;
	private FileFilter microsoftXMLFilter;
	private FileFilter microsoftXlsxFilter;
	private FileFilter microsoftMppFilter;
	private FileFilter plannerFilter;
	private FileFilter projectFilter;

	public SwingFileChooserProvider() {
		this(NativeFileDialogs::create, () -> Preferences.userNodeForPackage(FileHelper.class),
			SwingFileChooserProvider::userHome, SwingFileChooserProvider::confirmExistingSaveTarget);
	}

	SwingFileChooserProvider(Supplier<SystemFileChooser> chooserFactory, Supplier<Preferences> directoryPreferences,
			Supplier<File> homeDirectory, BiPredicate<Component, String> confirmOverwrite) {
		this.chooserFactory = chooserFactory;
		this.directoryPreferences = directoryPreferences;
		this.homeDirectory = homeDirectory;
		this.confirmOverwrite = confirmOverwrite;
	}

	@Override
	public synchronized String chooseFileName(boolean save, String selectedFileName, Object parent) {
		Component fileChooserParent = parent instanceof Component ? (Component) parent : null;
		SystemFileChooser chooser = prepareOrdinaryFileChooser(save, selectedFileName);
		int result = save ? chooser.showSaveDialog(fileChooserParent) : chooser.showOpenDialog(fileChooserParent);
		if (result != SystemFileChooser.APPROVE_OPTION) {
			return null;
		}
		File file = chooser.getSelectedFile();
		if (file == null) return null;
		String fileName = file.toString();
		FileFilter currentFilter = chooser.getFileFilter();
		if (save) {
			fileName = normalizeSelectedSaveFileName(fileName, currentFilter);
			if ("mpp".equals(FileHelper.getFileExtension(fileName))) {
				if (!confirmMppExport(fileChooserParent, fileName)) return null;
			}
			boolean normalizedToDifferentTarget = !new File(file.toString()).getAbsoluteFile()
				.equals(new File(fileName).getAbsoluteFile());
			if (normalizedToDifferentTarget && new File(fileName).exists()
					&& !confirmOverwrite.test(fileChooserParent, fileName)) {
				return null;
			}
		}
		rememberProjectDirectory(file);
		return fileName;
	}

	private static boolean confirmMppExport(Component parent, String fileName) {
		if (new File(fileName).exists()) {
			JOptionPane.showMessageDialog(parent, Messages.format("Message.mppExportExists", fileName),
				Messages.getString("Text.experimentalMppExport"), JOptionPane.WARNING_MESSAGE);
			return false;
		}
		return JOptionPane.showOptionDialog(parent, Messages.format("Message.experimentalMppExport", fileName),
			Messages.getString("Text.experimentalMppExport"), JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE,
			null, new Object[] { Messages.getString("Text.Yes"), Messages.getString("Text.Cancel") },
			Messages.getString("Text.Cancel")) == 0;
	}

	private static boolean confirmExistingSaveTarget(Component parent, String fileName) {
		return confirmReplace(parent, Messages.format("Message.overwriteFileConfirmation", fileName),
			Messages.getString("Text.confirmOverwrite"));
	}

	/** The app's overwrite question: Replace or Cancel, with Cancel as the default. */
	public static boolean confirmReplace(Component parent, String message, String title) {
		return JOptionPane.showOptionDialog(parent, message, title, JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE,
			null, new Object[] { Messages.getString("Text.Replace"), Messages.getString("Text.Cancel") },
			Messages.getString("Text.Cancel")) == 0;
	}

	private static File userHome() {
		String home = System.getProperty("user.home");
		return home == null || home.isBlank() ? new File(".") : new File(home);
	}

	private SystemFileChooser prepareOrdinaryFileChooser(boolean save, String selectedFileName) {
		String suggested = selectedFileName == null || selectedFileName.isBlank() ? null : selectedFileName;
		boolean bareSaveName = save && suggested != null && new File(suggested).getParentFile() == null;
		getFileChooser().setSelectedFiles(null);
		SystemFileChooser chooser = prepareFileChooser(save, suggested);
		if (suggested == null || bareSaveName)
			chooser.setCurrentDirectory(initialProjectDirectory(homeDirectory.get(), lastProjectDirectory()));
		if (bareSaveName) {
			chooser.setSelectedFile(new File(chooser.getCurrentDirectory(), chooser.getSelectedFile().getName()));
			applySaveStartDirectory(chooser, chooser.getSelectedFile());
		}
		return chooser;
	}

	private String lastProjectDirectory() {
		try {
			Preferences preferences = directoryPreferences.get();
			String ordinary = preferences.get(ORDINARY_DIRECTORY_KEY, null);
			// Empty is a deliberate snapshot of no legacy history, not a missing key.
			return ordinary != null ? ordinary : preferences.get(LEGACY_DIRECTORY_KEY, null);
		} catch (IllegalArgumentException | IllegalStateException | SecurityException ignored) {
			return null;
		}
	}

	private void rememberProjectDirectory(File selectedFile) {
		String parent = selectedFile == null ? null : selectedFile.getParent();
		if (parent == null) return;
		try {
			if (!Path.of(parent).isAbsolute()) return;
			Preferences preferences = directoryPreferences.get();
			// Keep the approved spelling; symlinks followed by .. need not
			// identify the same directory after lexical normalization.
			preferences.put(ORDINARY_DIRECTORY_KEY, parent);
			preferences.put(LEGACY_DIRECTORY_KEY, parent);
		} catch (IllegalArgumentException | IllegalStateException | SecurityException ignored) {
			// An approved selection remains usable when preferences cannot be stored.
		}
	}

	private void rememberSpecializedDirectory(File selectedFile) {
		String parent = selectedFile.getParent();
		if (parent == null) return;
		try {
			Preferences preferences = directoryPreferences.get();
			// Preserve the legacy descriptor root and the specialized chooser's
			// behavior without letting a newly chosen export become ordinary history.
			if (preferences.get(ORDINARY_DIRECTORY_KEY, null) == null)
				preferences.put(ORDINARY_DIRECTORY_KEY, preferences.get(LEGACY_DIRECTORY_KEY, ""));
			preferences.put(LEGACY_DIRECTORY_KEY, parent);
		} catch (IllegalArgumentException | IllegalStateException | SecurityException ignored) {
			// Do not partially migrate the shared key if the snapshot fails.
		}
	}

	static File initialProjectDirectory(File userHome, String lastDirectory) {
		File remembered = usableProjectDirectory(lastDirectory);
		if (remembered != null) return remembered;
		File canonical = usableProjectDirectory(new File(userHome, "microProject").getAbsolutePath());
		if (canonical != null) return canonical;
		File legacy = new File(userHome, "ProjectLibre");
		File usableLegacy = usableProjectDirectory(legacy.getAbsolutePath());
		return usableLegacy != null ? usableLegacy : userHome;
	}

	private static File usableProjectDirectory(String directory) {
		if (directory == null || directory.isBlank()) return null;
		try {
			Path path = Path.of(directory);
			return path.isAbsolute() && Files.isDirectory(path) && Files.isReadable(path) ? path.toFile() : null;
		} catch (InvalidPathException | SecurityException ignored) {
			return null;
		}
	}

	@Override
	public synchronized String chooseFileName(UiServices.FileChooserOptions options, Object parent) {
		if (options == null || options.filterExtensions().isEmpty()
				|| (options.save() && (options.extension() == null || options.extension().isBlank())))
			throw new IllegalArgumentException("A file extension filter is required for a specialized chooser");
		SystemFileChooser chooser = prepareFileChooser(options.save(), options.selectedFileName());
		String previousDialogTitle = chooser.getDialogTitle();
		configureSpecializedChooser(chooser, options);
		chooser.setSelectedFile(initialSelectedFile(options.selectedFileName()));
		if (options.save()) applySaveStartDirectory(chooser, chooser.getSelectedFile());
		if (options.dialogTitle() != null)
			chooser.setDialogTitle(options.dialogTitle());
		try {
			Component fileChooserParent = parent instanceof Component ? (Component) parent : null;
			int result = options.save() ? chooser.showSaveDialog(fileChooserParent) : chooser.showOpenDialog(fileChooserParent);
			if (result != SystemFileChooser.APPROVE_OPTION || chooser.getSelectedFile() == null)
				return null;
			File selected = chooser.getSelectedFile();
			String fileName = options.save()
				? normalizeSpecializedSaveFileName(selected.toString(), options.extension()) : selected.toString();
			if (options.save()) rememberSpecializedDirectory(selected);
			return fileName;
		} finally {
			// The shared native chooser is reused; force project filters to be rebuilt
			// before the next ordinary project open/save operation and do not leak a
			// purpose-specific title into that later dialog.
			chooser.setDialogTitle(previousDialogTitle);
			chooserConfigurationSignature = null;
		}
	}

	void configureSpecializedChooser(SystemFileChooser chooser, UiServices.FileChooserOptions options) {
		chooser.setMultiSelectionEnabled(false);
		chooser.resetChoosableFileFilters();
		chooser.setAcceptAllFileFilterUsed(true);
		FileNameExtensionFilter filter = new FileNameExtensionFilter(options.filterDescription(),
			options.filterExtensions().toArray(String[]::new));
		chooser.addChoosableFileFilter(filter);
		chooser.setFileFilter(filter);
	}

	String normalizeSpecializedSaveFileName(String fileName, String extension) {
		if (fileName == null || extension == null || extension.isBlank())
			return fileName;
		return extension.equalsIgnoreCase(FileHelper.getFileExtension(fileName))
			? fileName : FileHelper.changeFileExtension(fileName, extension);
	}

	@Override
	public synchronized List<String> chooseFileNames(boolean save, String selectedFileName, Object parent) {
		if (save) {
			String selected = chooseFileName(true, selectedFileName, parent);
			return selected == null ? List.of() : List.of(selected);
		}
		SystemFileChooser chooser = prepareOrdinaryFileChooser(false, selectedFileName);
		Component fileChooserParent = parent instanceof Component ? (Component) parent : null;
		int result = chooser.showOpenDialog(fileChooserParent);
		if (result != SystemFileChooser.APPROVE_OPTION) {
			return List.of();
		}
		List<String> selected = selectedFileNames(chooser.getSelectedFiles());
		if (!selected.isEmpty()) {
			rememberProjectDirectory(new File(selected.getFirst()));
			return selected;
		}
		File single = chooser.getSelectedFile();
		if (single == null) return List.of();
		rememberProjectDirectory(single);
		return List.of(single.toString());
	}

	static List<String> selectedFileNames(File[] files) {
		if (files == null || files.length == 0) return List.of();
		List<String> names = new ArrayList<>(files.length);
		for (File file : files) {
			if (file != null) names.add(file.toString());
		}
		return List.copyOf(names);
	}

	SystemFileChooser prepareFileChooser(boolean save, String selectedFileName) {
		SystemFileChooser chooser = getFileChooser();
		// This chooser is shared. A native save-folder hint must never leak into the next open/save.
		chooser.putPlatformProperty(SystemFileChooser.WINDOWS_DEFAULT_FOLDER, null);
		chooser.setSelectedFile(initialSelectedFile(selectedFileName));
		ensureFileChooserConfigured(save);
		if (save) {
			selectSaveFileFilter(chooser, selectedFileName);
			applySaveFileFilterDefaults(chooser);
			if (selectedFileName != null) {
				chooser.setSelectedFile(new File(getSuggestedSaveFileName(selectedFileName, chooser.getFileFilter())));
			}
			applySaveStartDirectory(chooser, chooser.getSelectedFile());
		} else {
			selectOpenFileFilter(chooser);
		}
		return chooser;
	}

	/** A path-bearing Save As suggestion is an intentional folder choice, including an existing target. */
	private static void applySaveStartDirectory(SystemFileChooser chooser, File suggested) {
		File parent = suggested == null ? null : suggested.getParentFile();
		File directory = parent == null ? null : usableProjectDirectory(parent.getAbsolutePath());
		if (directory != null) {
			chooser.setCurrentDirectory(directory);
			// FlatLaf's Windows existing-file route uses SetSaveAsItem rather than SetFolder.
			// Also provide the native default-folder hint independently of that selected file.
		}
		chooser.putPlatformProperty(SystemFileChooser.WINDOWS_DEFAULT_FOLDER,
			directory == null ? null : directory.getAbsolutePath());
	}

	static File initialSelectedFile(String selectedFileName) {
		return selectedFileName == null ? null : new File(selectedFileName);
	}

	private SystemFileChooser getFileChooser() {
		if (fileChooser == null) {
			fileChooser = chooserFactory.get();
			fileChooser.setFileSelectionMode(SystemFileChooser.FILES_ONLY);
			fileChooser.setAcceptAllFileFilterUsed(true);
		}
		return fileChooser;
	}

	private String getChooserConfigurationSignature() {
		Preferences pref = Preferences.userNodeForPackage(ConfigurationFile.class);
		boolean useExternalLocales = pref.getBoolean("useExternalLocales", false);
		String externalLocalesDirectory = pref.get("externalLocalesDirectory", "");
		return Locale.getDefault().toString() + "|" + useExternalLocales + "|" + externalLocalesDirectory;
	}

	void configureFileChooser(SystemFileChooser chooser, final boolean save) {
		chooser.setMultiSelectionEnabled(!save);
		nativeProjectFilter = new FileNameExtensionFilter(
			formatFilterLabel(Messages.getString("File.nativeProject"), "*." + DEFAULT_FILE_EXTENSION),
			DEFAULT_FILE_EXTENSION);
		legacyPodFilter = new FileNameExtensionFilter(
			formatFilterLabel(Messages.getString("File.LegacyPod"), "*." + LEGACY_POD_FILE_EXTENSION),
			LEGACY_POD_FILE_EXTENSION);
		microsoftFilter = new FileNameExtensionFilter(
			formatFilterLabel(Messages.getString("File.microsoft"), "*.mpp, *.mpx"),
			"mpp", "mpx");
		microsoftXMLFilter = new FileNameExtensionFilter(
			formatFilterLabel(Messages.getString("File.microsoftXML"), "*.xml"),
			"xml");
		microsoftXlsxFilter = new FileNameExtensionFilter(
			"Excel Workbook (*.xlsx)",
			"xlsx");
		microsoftMppFilter = new FileNameExtensionFilter("Microsoft Project MPP14 (*.mpp) — " + Messages.getString("Text.experimentalMppExport"), "mpp");
		plannerFilter = new FileNameExtensionFilter(
			formatFilterLabel(Messages.getString("File.planner"), "*.planner"),
			"planner");
		projectFilter = new FileNameExtensionFilter(
			Messages.getString("File.projects"),
			FileHelper.projectOpenExtensions().toArray(String[]::new));

		chooser.resetChoosableFileFilters();
		chooser.setAcceptAllFileFilterUsed(true);
		if (save) {
			chooser.addChoosableFileFilter(nativeProjectFilter);
			chooser.addChoosableFileFilter(microsoftXMLFilter);
			chooser.addChoosableFileFilter(microsoftXlsxFilter);
			chooser.addChoosableFileFilter(microsoftMppFilter);
		} else {
			chooser.addChoosableFileFilter(nativeProjectFilter);
			chooser.addChoosableFileFilter(legacyPodFilter);
			chooser.addChoosableFileFilter(microsoftFilter);
			chooser.addChoosableFileFilter(microsoftXMLFilter);
			chooser.addChoosableFileFilter(microsoftXlsxFilter);
			chooser.addChoosableFileFilter(plannerFilter);
			chooser.addChoosableFileFilter(projectFilter);
		}
	}

	static String formatFilterLabel(String label, String extensionPattern) {
		return Messages.format("Format.fileFilter", label, extensionPattern);
	}

	void selectOpenFileFilter(SystemFileChooser chooser) {
		chooser.setFileFilter(nativeProjectFilter);
	}

	private void selectSaveFileFilter(SystemFileChooser chooser, String selectedFileName) {
		String extension = preferredSaveExtension(selectedFileName);
		if (DEFAULT_FILE_EXTENSION.equals(extension) && nativeProjectFilter != null) {
			chooser.setFileFilter(nativeProjectFilter);
		} else if ("xlsx".equals(extension)) {
			chooser.setFileFilter(microsoftXlsxFilter);
		} else {
			chooser.setFileFilter(microsoftXMLFilter);
		}
	}

	static String preferredSaveExtension(String selectedFileName) {
		String extension = selectedFileName == null ? null : FileHelper.getFileExtension(selectedFileName);
		if ("xlsx".equals(extension)) {
			return "xlsx";
		}
		if ("xml".equals(extension)) {
			return "xml";
		}
		if (DEFAULT_FILE_EXTENSION.equals(extension)) {
			return DEFAULT_FILE_EXTENSION;
		}
		return DEFAULT_FILE_EXTENSION;
	}

	private void ensureFileChooserConfigured(final boolean save) {
		String signature = getChooserConfigurationSignature();
		if (chooserConfigurationSignature == null
				|| chooserConfigurationSaveMode == null
				|| chooserConfigurationSaveMode.booleanValue() != save
				|| !chooserConfigurationSignature.equals(signature)) {
			configureFileChooser(getFileChooser(), save);
			chooserConfigurationSignature = signature;
			chooserConfigurationSaveMode = Boolean.valueOf(save);
		}
	}

	private String getSuggestedSaveFileName(String baseFileName, FileFilter filter) {
		if (baseFileName == null) {
			return null;
		}
		if (filter == microsoftMppFilter) {
			return FileHelper.changeFileExtension(baseFileName, "mpp");
		}
		if (filter == microsoftXlsxFilter) {
			return FileHelper.changeFileExtension(baseFileName, "xlsx");
		}
		if (filter == microsoftXMLFilter) {
			return FileHelper.changeFileExtension(baseFileName, "xml");
		}
		if (filter == nativeProjectFilter) {
			return FileHelper.changeFileExtension(baseFileName, DEFAULT_FILE_EXTENSION);
		}
		return baseFileName;
	}

	private String normalizeSelectedSaveFileName(String fileName, FileFilter filter) {
		String extension = getSaveExtension(filter);
		if (extension == null) {
			return FileHelper.isFileNameAllowed(fileName, true) ? fileName : FileHelper.changeFileExtension(fileName, DEFAULT_FILE_EXTENSION);
		}
		String currentExtension = FileHelper.getFileExtension(fileName);
		if (extension.equals(currentExtension)) {
			return fileName;
		}
		return FileHelper.changeFileExtension(fileName, extension);
	}

	private String getSaveExtension(FileFilter filter) {
		if (filter == microsoftMppFilter) {
			return "mpp";
		}
		if (filter == microsoftXlsxFilter) {
			return "xlsx";
		}
		if (filter == microsoftXMLFilter) {
			return "xml";
		}
		if (filter == nativeProjectFilter) {
			return DEFAULT_FILE_EXTENSION;
		}
		return null;
	}

	private void applySaveFileFilterDefaults(SystemFileChooser chooser) {
		String extension = getSaveExtension(chooser.getFileFilter());
		chooser.putPlatformProperty(SystemFileChooser.WINDOWS_DEFAULT_EXTENSION, extension);
	}
}

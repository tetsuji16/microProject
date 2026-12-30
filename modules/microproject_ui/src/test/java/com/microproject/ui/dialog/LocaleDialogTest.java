/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.PropertyResourceBundle;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.i18n.Messages;

class LocaleDialogTest {
	@Test
	void localeSettingsHaveTranslationsInEveryBundledLanguage() throws IOException {
		var keys = List.of("Message.localeChange", "Message.badLocaleDirectory", "Text.Language",
			"Text.Locales", "Text.Country", "Text.DefaultLocale", "Text.ExternalLocale", "Text.ExternalLocaleUse",
			"Text.ExternalLocaleDirectory", "Text.ExternalLocaleDirectorySet", "Text.ExternalLocaleDirectoryUpdate",
			"Text.ExternalLocaleDirectoryExport", "LocaleDialog.ColumnCode", "LocaleDialog.ColumnClient",
			"LocaleDialog.ColumnMenu", "LocaleDialog.FileStatusOk", "LocaleDialog.FileStatusFormatError",
			"LocaleDialog.FileStatusMissing", "Text.LocaleDialog");
		for (String language : "ar cs da de el es fa fi fr gl hi it ja kh km ko nl pt ru sk sv ta th tr uk ur vi zh zh_TW".split(" ")) {
			String path = "/com/microproject/i18n/client_" + language + ".properties";
			try (InputStream input = Messages.class.getResourceAsStream(path)) {
				var bundle = new PropertyResourceBundle(input);
				for (String key : keys)
					assertFalse(bundle.getString(key).isBlank(), language + " " + key);
			}
		}
	}

	@Test
	void languageNamesKeepTheirCodesAndUseTheirOwnLanguage() {
		assertEquals("日本語 (ja)", LocaleDialog.languageLabel("ja"));
		assertEquals("Deutsch (de)", LocaleDialog.languageLabel("de"));
		assertEquals("ខ្មែរ (kh)", LocaleDialog.languageLabel("kh"));
	}

	@Test
	void countryAndFileStatusFollowDisplayLanguageChanges() {
		Locale original = Locale.getDefault();
		Locale display = Locale.getDefault(Locale.Category.DISPLAY);
		Locale format = Locale.getDefault(Locale.Category.FORMAT);
		try {
			Locale.setDefault(Locale.ENGLISH);
			Messages.reset();
			assertEquals("Missing file", LocaleDialog.FileStatus.MISSING.toString());
			assertEquals("Japan", LocaleDialog.countryLabel("JP"));
			Locale.setDefault(Locale.JAPANESE);
			Messages.reset();
			assertEquals("ファイルがありません", LocaleDialog.FileStatus.MISSING.toString());
			assertEquals("フォーマットエラー", LocaleDialog.FileStatus.ERROR.toString());
			assertEquals("日本", LocaleDialog.countryLabel("JP"));
		} finally {
			Locale.setDefault(original);
			Locale.setDefault(Locale.Category.DISPLAY, display);
			Locale.setDefault(Locale.Category.FORMAT, format);
			Messages.reset();
		}
	}

	@Test
	void countryIsAppendedOnlyToBareLanguages() {
		assertEquals("default", LocaleDialog.localeChoice("default", "DE"));
		assertEquals("de", LocaleDialog.localeChoice("de", ""));
		assertEquals("de_DE", LocaleDialog.localeChoice("de", "DE"));
		assertEquals("zh_TW", LocaleDialog.localeChoice("zh_TW", "JP"));
		assertEquals("en_US_POSIX", LocaleDialog.localeChoice("en_US_POSIX", "DE"));
	}

	@Test
	void identicalLabelsNeverChangeTheSelectedCode() throws Exception {
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			var combo = LocaleDialog.codeCombo(code -> "Same");
			combo.addItem("US");
			combo.addItem("DE");
			combo.setSelectedIndex(1);
			assertEquals("DE", combo.getSelectedItem());
			var component = combo.getRenderer().getListCellRendererComponent(
				new javax.swing.JList<String>(), "DE", -1, false, false);
			assertEquals("Same", ((javax.swing.JLabel) component).getText());
		});
	}

	@Test
	void copyResourceWritesAllBytesWhenStreamReturnsShortReads(@TempDir Path dir) throws IOException {
		byte[] data = new byte[10_000];
		for (int i = 0; i < data.length; i++)
			data[i] = (byte) i;
		InputStream shortReads = new ByteArrayInputStream(data) {
			@Override
			public synchronized int read(byte[] b, int off, int len) {
				return super.read(b, off, Math.min(len, 7));
			}

			@Override
			public synchronized int available() {
				return 7;
			}
		};
		File target = dir.resolve("client.properties").toFile();

		LocaleDialog.copyResource(shortReads, target);

		assertArrayEquals(data, Files.readAllBytes(target.toPath()));
	}

	@Test
	void copyResourceReportsFailureWhenTargetCannotBeCreated(@TempDir Path dir) {
		File target = dir.resolve("missing-dir").resolve("client.properties").toFile();

		assertThrows(IOException.class,
				() -> LocaleDialog.copyResource(new ByteArrayInputStream(new byte[] { 1 }), target));
		assertThrows(FileNotFoundException.class, () -> LocaleDialog.copyResource(null, dir.resolve("x").toFile()));
	}
}

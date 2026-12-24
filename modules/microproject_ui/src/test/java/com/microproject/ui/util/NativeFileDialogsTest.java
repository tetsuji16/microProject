/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

class NativeFileDialogsTest {
	private static final Pattern DIRECT_CREATION = Pattern.compile("new SystemFileChooser\\(|SystemFileChooser::new");

	@Test
	@EnabledOnOs(OS.WINDOWS)
	void windowsKeepsTheDialogLibraryLoaded() {
		assertTrue(NativeFileDialogs.keepExplorerFrameLoaded());
	}

	@Test
	@DisabledOnOs(OS.WINDOWS)
	void otherSystemsLoadNothing() {
		assertEquals(false, NativeFileDialogs.keepExplorerFrameLoaded());
	}

	@Test
	void everyNativeDialogIsCreatedHere() throws Exception {
		Path sources = Path.of("src/main/java");
		assertTrue(Files.isDirectory(sources), "run from the module directory: " + sources.toAbsolutePath());
		try (var files = Files.walk(sources)) {
			List<String> direct = files.filter(file -> file.toString().endsWith(".java"))
				.filter(file -> !file.endsWith("NativeFileDialogs.java"))
				.filter(file -> DIRECT_CREATION.matcher(read(file)).find())
				.map(file -> file.getFileName().toString()).toList();
			assertEquals(List.of(), direct, "use NativeFileDialogs.create so that closing the dialog cannot end the application");
		}
	}

	private static String read(Path file) {
		try {
			return Files.readString(file);
		} catch (java.io.IOException failure) {
			throw new java.io.UncheckedIOException(failure);
		}
	}
}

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
package com.microproject.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.Serializable;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.microproject.workspace.WorkspaceSetting;

/**
 * Every workspace setting can be written to a per-user workspace or a POD, so each one
 * must be on the persisted-class allow list read by {@link SafeObjectInput} (#1881).
 * Runs in the UI module because most workspace settings are UI classes.
 */
class PersistedAllowListCoversWorkspaceSettingsTest {
	@Test
	void everyConcreteWorkspaceSettingIsAllowed() throws Exception {
		List<String> classNames = new ArrayList<>();
		for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
			Path path = Path.of(entry);
			if (!path.toString().contains("microproject") || isTestOutput(path))
				continue;
			collectClassNames(path, classNames);
		}
		TreeSet<String> settings = new TreeSet<>();
		ClassLoader loader = getClass().getClassLoader();
		for (String name : classNames) {
			Class<?> type;
			try {
				type = Class.forName(name, false, loader);
			} catch (ClassNotFoundException | LinkageError e) {
				continue;
			}
			if (WorkspaceSetting.class.isAssignableFrom(type) && !type.isInterface()
					&& !Modifier.isAbstract(type.getModifiers()) && Serializable.class.isAssignableFrom(type))
				settings.add(name);
		}
		assertTrue(settings.size() >= 20, "expected the product workspace settings but found " + settings);
		TreeSet<String> missing = new TreeSet<>(settings);
		missing.removeAll(SafeObjectInput.allowedClasses());
		assertEquals(new TreeSet<String>(), missing,
				"add these classes to " + SafeObjectInput.ALLOWED_CLASSES_RESOURCE);
	}

	private static boolean isTestOutput(Path path) {
		String normalized = path.toString().replace('\\', '/');
		return normalized.contains("/build/classes/java/test") || normalized.contains("/build/resources/test");
	}

	private static void collectClassNames(Path path, List<String> out) throws IOException {
		if (Files.isDirectory(path)) {
			try (Stream<Path> files = Files.walk(path)) {
				files.filter(file -> file.toString().endsWith(".class")).forEach(file -> {
					String relative = path.relativize(file).toString().replace('\\', '/');
					if (relative.startsWith("com/microproject/"))
						out.add(relative.substring(0, relative.length() - 6).replace('/', '.'));
				});
			}
		} else if (path.toString().endsWith(".jar") && Files.isRegularFile(path)) {
			try (JarFile jar = new JarFile(path.toFile())) {
				jar.stream().map(e -> e.getName())
						.filter(n -> n.startsWith("com/microproject/") && n.endsWith(".class"))
						.forEach(n -> out.add(n.substring(0, n.length() - 6).replace('/', '.')));
			}
		}
	}
}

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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.ObjectInputFilter;
import java.io.ObjectStreamClass;
import java.io.ObjectInputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * Creates object streams for persisted ProjectLibre data with an explicit class
 * boundary and resource limits.
 */
public final class SafeObjectInput {
	private static final Logger logger = Logger.getLogger(SafeObjectInput.class.getName());
	static final long MAX_DEPTH = 256;
	static final long MAX_REFERENCES = 1_000_000;
	static final long MAX_ARRAY_LENGTH = 1_000_000;
	static final long MAX_STREAM_BYTES = 256L * 1024L * 1024L;

	/**
	 * Classpath resource that lists, one binary class name per line, every class a
	 * persisted stream may resolve (#1881). Every copy on the classpath is read, so a
	 * test source set can add its own fixture classes with a file of the same name.
	 */
	static final String ALLOWED_CLASSES_RESOURCE = "com/microproject/util/persisted-allowed-classes.txt";

	private static final Set<String> ALLOWED_CLASSES = loadAllowedClasses();

	private static final ObjectInputFilter PERSISTED_DATA_FILTER = SafeObjectInput::checkInput;

	private static final ThreadLocal<Consumer<Class<?>>> RESOLVED_CLASS_OBSERVER = new ThreadLocal<>();

	private SafeObjectInput() {
	}

	/**
	 * Registers a per-thread observer that receives every class resolved by the
	 * persisted-data filter (array component types unwrapped, primitives skipped),
	 * including superclass descriptors. Used to inventory classes in stored files.
	 * Closing the returned handle restores the previously registered observer.
	 */
	public static AutoCloseable observeResolvedClasses(Consumer<Class<?>> observer) {
		Consumer<Class<?>> previous = RESOLVED_CLASS_OBSERVER.get();
		RESOLVED_CLASS_OBSERVER.set(observer);
		return () -> {
			if (previous == null)
				RESOLVED_CLASS_OBSERVER.remove();
			else
				RESOLVED_CLASS_OBSERVER.set(previous);
		};
	}

	public static ObjectInputStream create(InputStream input) throws IOException {
		ObjectInputStream stream = new RemappingObjectInputStream(input);
		stream.setObjectInputFilter(PERSISTED_DATA_FILTER);
		return stream;
	}

	/**
	 * ObjectInputStream that rewrites legacy serialized class names to the
	 * renamed {@code com.microproject.*} package during deserialization, so POD files written
	 * by older ProjectLibre releases can still be loaded (see issue #154).
	 */
	private static final class RemappingObjectInputStream extends ObjectInputStream {

		RemappingObjectInputStream(InputStream input) throws IOException {
			super(input);
		}

		@Override
		protected Class<?> resolveClass(ObjectStreamClass desc) throws IOException, ClassNotFoundException {
			String name = desc.getName();
			String remapped = com.microproject.persistence.PodFormatIdentifiers.remapClassName(name);
			if (!remapped.equals(name)) {
				try {
					return Class.forName(remapped, false, RemappingObjectInputStream.class.getClassLoader());
				} catch (ClassNotFoundException ignored) {
					// fall through to the original name so the filter reports a clear rejection
				}
			}
			return super.resolveClass(desc);
		}
	}

	private static ObjectInputFilter.Status checkInput(ObjectInputFilter.FilterInfo info) {
		if (info.depth() > MAX_DEPTH
				|| info.references() > MAX_REFERENCES
				|| info.streamBytes() > MAX_STREAM_BYTES
				|| info.arrayLength() > MAX_ARRAY_LENGTH) {
			return ObjectInputFilter.Status.REJECTED;
		}

		Class<?> type = info.serialClass();
		if (type == null)
			return ObjectInputFilter.Status.UNDECIDED;
		while (type.isArray())
			type = type.getComponentType();
		if (type.isPrimitive())
			return ObjectInputFilter.Status.ALLOWED;
		Consumer<Class<?>> observer = RESOLVED_CLASS_OBSERVER.get();
		if (observer != null)
			observer.accept(type);

		String className = type.getName();
		if (com.microproject.persistence.PodFormatIdentifiers.isAllowedLegacyClass(className))
			return ObjectInputFilter.Status.ALLOWED;
		if (ALLOWED_CLASSES.contains(className))
			return ObjectInputFilter.Status.ALLOWED;
		logger.warning("Rejected serialized class: " + className + " (not listed in " + ALLOWED_CLASSES_RESOURCE + ")");
		return ObjectInputFilter.Status.REJECTED;
	}

	/** The classes the filter accepts by name, for tests and diagnostics. */
	static Set<String> allowedClasses() {
		return ALLOWED_CLASSES;
	}

	private static Set<String> loadAllowedClasses() {
		Set<String> names = new TreeSet<>();
		try {
			ClassLoader loader = SafeObjectInput.class.getClassLoader();
			Enumeration<URL> resources = loader.getResources(ALLOWED_CLASSES_RESOURCE);
			while (resources.hasMoreElements())
				readAllowedClasses(resources.nextElement(), names);
		} catch (IOException e) {
			throw new UncheckedIOException("Cannot read " + ALLOWED_CLASSES_RESOURCE, e);
		}
		if (names.isEmpty())
			throw new IllegalStateException("Missing or empty " + ALLOWED_CLASSES_RESOURCE);
		return Collections.unmodifiableSet(names);
	}

	private static void readAllowedClasses(URL resource, Set<String> names) throws IOException {
		try (BufferedReader reader = new BufferedReader(
				new InputStreamReader(resource.openStream(), StandardCharsets.UTF_8))) {
			String line;
			while ((line = reader.readLine()) != null) {
				String name = line.strip();
				if (!name.isEmpty() && !name.startsWith("#"))
					names.add(name);
			}
		}
	}
}

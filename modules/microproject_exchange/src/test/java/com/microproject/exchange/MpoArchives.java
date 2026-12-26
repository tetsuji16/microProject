/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Reads and alters MPO archives for tests. */
final class MpoArchives {
	private MpoArchives() {
	}

	static Map<String, byte[]> entries(Path file) throws Exception {
		Map<String, byte[]> entries = new LinkedHashMap<>();
		try (var zip = new ZipInputStream(Files.newInputStream(file))) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
				entries.put(entry.getName(), zip.readAllBytes());
		}
		return entries;
	}

	/** Copies an archive with one entry replaced, or removed when {@code content} is null. */
	static void rewrite(Path source, Path target, String name, byte[] content) throws Exception {
		Map<String, byte[]> entries = entries(source);
		String manifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		// The manifest digests have to follow, as they would in a file an application wrote.
		if (content == null) {
			entries.remove(name);
			manifest = manifest.replaceFirst("<[^<>]*path=\"" + Pattern.quote(name) + "\"[^<>]*/>", "");
		} else {
			manifest = manifest.replace(MpoFileImporter.sha256(entries.get(name)), MpoFileImporter.sha256(content));
			entries.put(name, content);
		}
		entries.put(MpoFileImporter.MANIFEST_ENTRY, manifest.getBytes(StandardCharsets.UTF_8));
		try (var zip = new ZipOutputStream(Files.newOutputStream(target))) {
			for (var entry : entries.entrySet()) {
				zip.putNextEntry(new ZipEntry(entry.getKey()));
				zip.write(entry.getValue());
				zip.closeEntry();
			}
		}
	}

	/** The XML without the white space between its tags, except inside an element that holds nothing else. */
	static String withoutIndentation(String xml) {
		return xml.replaceAll("(</[^<>]*>|<[^<>]*/>|<\\?[^<>]*\\?>)\\s+(?=<)", "$1")
			.replaceAll("(<[^<>/?][^<>]*>)\\s+(?=<[^/])", "$1").strip();
	}
}

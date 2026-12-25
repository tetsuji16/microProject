/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.menu;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/** Each view and state has one Japanese name (#3236). */
class JapaneseViewTermsTest {
	@Test
	void noJapaneseTextUsesTheRetiredNames() throws IOException {
		List<String> retired = List.of("使用状況", "割り当て過剰", "過剰割り当て");
		List<String> found = new ArrayList<>();
		try (Stream<Path> files = Files.walk(Path.of(".."))) {
			files.filter(path -> path.toString().endsWith("_ja.properties")
					&& path.toString().replace('\\', '/').contains("/src/main/"))
				.forEach(path -> {
					// Every line counts, also one that a later duplicate key hides.
					try (Stream<String> lines = Files.lines(path, StandardCharsets.UTF_8)) {
						lines.forEach(line -> {
							Properties one = new Properties();
							try (Reader reader = new java.io.StringReader(line)) {
								one.load(reader);
							} catch (IOException exception) {
								throw new UncheckedIOException(exception);
							}
							one.forEach((key, value) -> {
								if (retired.stream().anyMatch(value.toString()::contains))
									found.add(path.getFileName() + " " + key + "=" + value);
							});
						});
					} catch (IOException exception) {
						throw new UncheckedIOException(exception);
					}
				});
		}
		assertEquals(List.of(), found);
	}
}
